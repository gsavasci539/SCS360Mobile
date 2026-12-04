const credentialKey = 'scs360.auth.credentials.v1';
const legacyKeys = ['token', 'refreshToken'];
const profileKeys = ['user', 'workspaceOrganizationId'];
const emptySession = { sessionId: null, token: null, refreshToken: null, user: null, workspace: null };

let queue = Promise.resolve();
export function sessionUpdate(action) {
  const next = queue.then(action, action);
  queue = next.catch(() => {});
  return next;
}

function parseRecord(value) {
  try {
    const record = JSON.parse(value);
    return record && typeof record === 'object' && !Array.isArray(record) ? record : null;
  } catch {
    return null;
  }
}

const presentString = value => typeof value === 'string' && value.trim() && value !== 'undefined' && value !== 'null' ? value : null;

export function createAuthStorage(legacy, secure, newSessionId, metadata = legacy) {
  let legacyPurged = false;
  let workspaceVersion = 0;
  const clearListeners = new Set();
  async function purgeLegacyTokens() {
    if (legacyPurged) return;
    await legacy.multiRemove(metadata === legacy ? legacyKeys : [...legacyKeys, ...profileKeys]);
    legacyPurged = true;
  }

  // One protected value keeps the rotated access and refresh tokens together.
  const writeCredentials = credentials => secure.setItemAsync(credentialKey, JSON.stringify(credentials));
  const writeProfile = (sessionId, user) => metadata.setItem('user', JSON.stringify({ sessionId, user }));

  async function read() {
    const saved = await secure.getItemAsync(credentialKey);
    const profile = parseRecord(await metadata.getItem('user'));
    const workspace = await metadata.getItem('workspaceOrganizationId') ?? null;
    if (saved == null) {
      const token = presentString(await legacy.getItem('token'));
      if (token && profile && !profile.sessionId && !legacyPurged) {
        const credentials = { sessionId: newSessionId(), token, refreshToken: presentString(await legacy.getItem('refreshToken')) };
        await writeCredentials(credentials);
        await writeProfile(credentials.sessionId, profile);
        await purgeLegacyTokens();
        return { ...credentials, user: profile, workspace, workspaceVersion };
      }
      // A persisted empty record prevents an old backup from becoming a session later.
      await writeCredentials(null);
      await purgeLegacyTokens();
      return { ...emptySession, workspaceVersion };
    }

    await purgeLegacyTokens();
    const credentials = parseRecord(saved);
    if (!credentials?.sessionId || credentials.sessionId !== profile?.sessionId ||
        !presentString(credentials.token) || !profile.user) return { ...emptySession, workspaceVersion };
    return { ...credentials, user: profile.user, workspace, workspaceVersion };
  }

  async function setWorkspace(id) {
    if (id) await metadata.setItem('workspaceOrganizationId', id);
    else await metadata.removeItem('workspaceOrganizationId');
    workspaceVersion += 1;
  }

  return {
    read,
    writeCredentials,
    writeProfile,
    removeWorkspace: () => setWorkspace(null),
    setWorkspace,
    onClear(listener) {
      clearListeners.add(listener);
    },
    async login(user, token, refreshToken) {
      if (!presentString(token) || !user) throw new Error('Geçerli oturum bilgisi alınamadı.');
      const credentials = { sessionId: newSessionId(), token, refreshToken: presentString(refreshToken) };
      await purgeLegacyTokens();
      await metadata.removeItem('workspaceOrganizationId');
      await writeCredentials(credentials);
      await writeProfile(credentials.sessionId, user);
      return { ...credentials, user, workspace: null };
    },
    async clear() {
      // Replace secure credentials first so interrupted cleanup cannot resurrect them.
      await writeCredentials(null);
      try {
        await purgeLegacyTokens();
        await metadata.multiRemove(profileKeys);
      } finally {
        clearListeners.forEach(listener => listener());
      }
    },
  };
}

export const readSession = storage => sessionUpdate(() => storage.read());

function sameContext(expected, current) {
  return Boolean(expected && expected.sessionId === current.sessionId &&
    expected.workspace === current.workspace && expected.workspaceVersion === current.workspaceVersion);
}

const contextChanged = () => new Error('Oturum değişti; önceki kurum veya oturum yanıtı kullanılmadı.');

export async function ensureRequestContext(config, storage) {
  if (config?._scs360Session && !sameContext(config._scs360Session, await readSession(storage))) {
    throw contextChanged();
  }
}

function sameCredentials(expected, current) {
  return Boolean(expected?.sessionId && expected.sessionId === current.sessionId &&
    expected.token === current.token && expected.refreshToken === current.refreshToken);
}

export async function applyHeaders(config, storage) {
  const current = await readSession(storage);
  const previous = config._scs360Session;
  if (config._retry && (!current.sessionId || !sameContext(previous, current))) throw contextChanged();
  config._scs360Session = {
    sessionId: current.sessionId, workspace: current.workspace, workspaceVersion: current.workspaceVersion,
  };
  if (current.token) config.headers.Authorization = `Bearer ${current.token}`;
  else delete config.headers.Authorization;
  if (current.workspace) config.headers['X-SCS360-Organization-Id'] = current.workspace;
  else delete config.headers['X-SCS360-Organization-Id'];
  return config;
}
export const commitRefresh = (storage, expected, access, refresh) => sessionUpdate(async () => {
  const current = await storage.read();
  if (!expected?.refreshToken || !sameCredentials(expected, current)) return false;
  await storage.writeCredentials({ sessionId: current.sessionId, token: access, refreshToken: presentString(refresh) ?? current.refreshToken });
  return true;
});
export const clearRefresh = (storage, expected) => sessionUpdate(async () => {
  const current = await storage.read();
  if (!sameCredentials(expected, current)) return false;
  await storage.clear();
  return true;
});

export const detachSession = (storage, expectedSessionId) => sessionUpdate(async () => {
  const current = await storage.read();
  if (!expectedSessionId || expectedSessionId !== current.sessionId) return null;
  await storage.clear();
  return { token: current.token, refreshToken: current.refreshToken };
});

export function createRefreshCoordinator(storage, requestRefresh) {
  const flights = new Map();
  return async (context, sentAuthorization) => {
    const current = await readSession(storage);
    if (!current.sessionId || !sameContext(context, current)) throw contextChanged();
    if (sentAuthorization !== `Bearer ${current.token}`) return;
    if (!current.refreshToken) {
      await clearRefresh(storage, current);
      throw new Error('Oturum sona erdi. Yeniden giriş yapın.');
    }
    const existing = flights.get(current.sessionId);
    if (existing) return existing;

    const flight = (async () => {
      try {
        const payload = await Promise.resolve().then(() => requestRefresh(current.refreshToken));
        const access = presentString(payload?.access_token ?? payload?.token);
        if (!access) throw new Error('Sunucu geçerli oturum bilgisi döndürmedi.');
        if (!await commitRefresh(storage, current, access, payload.refresh_token)) {
          throw new Error('Oturum değişti; eski yenileme yanıtı kullanılmadı.');
        }
      } catch (error) {
        if (error?.response?.status === 401 || error?.response?.status === 403) await clearRefresh(storage, current);
        throw error;
      } finally {
        flights.delete(current.sessionId);
      }
    })();
    flights.set(current.sessionId, flight);
    return flight;
  };
}
