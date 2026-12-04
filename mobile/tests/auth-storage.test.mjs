import { test } from 'node:test';
import assert from 'node:assert/strict';
import { applyHeaders, commitRefresh, clearRefresh, createAuthStorage, createRefreshCoordinator, detachSession, ensureRequestContext, readSession, sessionUpdate } from '../src/config/authStorage.mjs';
import { requireApiRoute } from '../src/config/apiRoute.mjs';

const schoolUser = { id: 'school-user', roles: ['teacher'] };
const nextUser = { id: 'other-user', roles: ['parent'] };

test('credentials stay on relative configured API routes', () => {
  const base = 'https://school.example/api';
  assert.doesNotThrow(() => requireApiRoute('/students/record?filter=a%2Fb', base, base));
  for (const path of ['https://other.example/api/ready', '//other.example/ready', '/outside/../ready']) {
    assert.throws(() => requireApiRoute(path, base, base), /yapılandırılan API yoluna/);
  }
  assert.throws(() => requireApiRoute('/ready', 'https://other.example', base), /yapılandırılan API yoluna/);
});

function memory(values = new Map()) {
  return {
    getItem: async key => values.get(key) ?? null,
    setItem: async (key, value) => values.set(key, value),
    removeItem: async key => values.delete(key),
    multiRemove: async keys => keys.forEach(key => values.delete(key)),
  };
}

function fixture() {
  const legacyValues = new Map([
    ['token', 'old-access'],
    ['refreshToken', 'old-refresh'],
    ['workspaceOrganizationId', 'selected-school'],
    ['user', JSON.stringify(schoolUser)],
  ]);
  const secureValues = new Map();
  let sequence = 0;
  const legacy = memory(legacyValues);
  const secure = {
    getItemAsync: async key => secureValues.get(key) ?? null,
    setItemAsync: async (key, value) => secureValues.set(key, value),
  };
  const restart = () => createAuthStorage(legacy, secure, () => `session-${++sequence}`);
  return { storage: restart(), restart, legacy, legacyValues, secureValues, secure };
}

test('migrates the legacy session before sending headers and removes both plaintext tokens', async () => {
  const f = fixture(), config = { headers: { Authorization: 'Bearer previous-default' } };
  await Promise.all([applyHeaders(config, f.storage), readSession(f.storage)]);
  assert.equal(config.headers.Authorization, 'Bearer old-access');
  assert.equal(config.headers['X-SCS360-Organization-Id'], 'selected-school');
  assert.equal(f.legacyValues.has('token'), false);
  assert.equal(f.legacyValues.has('refreshToken'), false);
  assert.equal(f.secureValues.size, 1);
  const restored = await readSession(f.restart());
  assert.equal(restored.refreshToken, 'old-refresh');
  assert.deepEqual(restored.user, schoolUser);

  await sessionUpdate(() => f.storage.clear());
  await applyHeaders(config, f.storage);
  assert.equal(config.headers.Authorization, undefined);
  assert.equal(config.headers['X-SCS360-Organization-Id'], undefined);
});

test('a secure storage write error prevents legacy credentials being used or deleted', async () => {
  const f = fixture(), config = { headers: {} };
  f.secure.setItemAsync = async () => { throw new Error('secure storage unavailable'); };
  await assert.rejects(applyHeaders(config, f.storage), /secure storage unavailable/);
  assert.equal(config.headers.Authorization, undefined);
  assert.equal(f.legacyValues.get('token'), 'old-access');
  assert.equal(f.legacyValues.get('refreshToken'), 'old-refresh');
});

test('a late refresh cannot replace or clear a newly signed-in account', async () => {
  const { storage } = fixture();
  const oldSession = await readSession(storage);
  const oldRequest = await applyHeaders({ headers: {} }, storage);
  await sessionUpdate(() => storage.login(nextUser, 'new-access', 'new-refresh'));
  assert.equal(await commitRefresh(storage, oldSession, 'late-old-access', 'late-old-refresh'), false);
  assert.equal(await clearRefresh(storage, oldSession), false);
  assert.equal((await readSession(storage)).token, 'new-access');
  await assert.rejects(applyHeaders({ ...oldRequest, _retry: true }, storage), /Oturum değişti/);
});

test('refresh rotation and logout serialize without resurrecting a session', async () => {
  const f = fixture();
  const oldSession = await readSession(f.storage);
  await Promise.all([
    commitRefresh(f.storage, oldSession, 'rotated-access', 'rotated-refresh'),
    sessionUpdate(() => f.storage.clear()),
  ]);
  assert.equal(await commitRefresh(f.storage, { ...oldSession, refreshToken: 'rotated-refresh' }, 'late-access', 'late-refresh'), false);

  f.legacyValues.set('token', 'old-access');
  f.legacyValues.set('refreshToken', 'old-refresh');
  f.legacyValues.set('user', JSON.stringify(schoolUser));
  assert.equal((await readSession(f.restart())).token, null);
  assert.equal(f.legacyValues.has('token'), false);
});

test('retained iOS credentials cannot attach to a missing or mismatched profile', async () => {
  const f = fixture();
  await readSession(f.storage);
  f.legacyValues.delete('user');
  assert.equal((await readSession(f.restart())).token, null);
  f.legacyValues.set('user', JSON.stringify({ sessionId: 'new-install', user: nextUser }));
  assert.equal((await readSession(f.restart())).token, null);
});

test('a request cannot be automatically replayed after switching workspace', async () => {
  const { storage } = fixture();
  const previous = await applyHeaders({ headers: {} }, storage);
  await sessionUpdate(() => storage.setWorkspace('other-school'));
  await assert.rejects(applyHeaders({ ...previous, _retry: true }, storage), /Oturum değişti/);
});

test('only the original session and workspace selection can consume a response', async () => {
  const { storage } = fixture();
  const first = await applyHeaders({ headers: {} }, storage);
  await ensureRequestContext(first, storage);

  await sessionUpdate(() => storage.setWorkspace('other-school'));
  const second = await applyHeaders({ headers: {} }, storage);
  await assert.rejects(ensureRequestContext(first, storage), /Oturum değişti/);
  await ensureRequestContext(second, storage);

  await sessionUpdate(() => storage.setWorkspace('selected-school'));
  await assert.rejects(ensureRequestContext(first, storage), /Oturum değişti/);
  await assert.rejects(applyHeaders({ ...first, _retry: true }, storage), /Oturum değişti/);
  const third = await applyHeaders({ headers: {} }, storage);
  await ensureRequestContext(third, storage);

  await sessionUpdate(() => storage.clear());
  await assert.rejects(ensureRequestContext(third, storage), /Oturum değişti/);
  const login = await applyHeaders({ headers: {} }, storage);
  await ensureRequestContext(login, storage);
  await sessionUpdate(() => storage.login(nextUser, 'new-access', 'new-refresh'));
  await assert.rejects(ensureRequestContext(login, storage), /Oturum değişti/);
});

test('logout detaches only the expected account and captures its real revocation credentials', async () => {
  const f = fixture();
  const old = await readSession(f.storage);
  const current = await sessionUpdate(() => f.storage.login(nextUser, 'new-access', 'new-refresh'));
  assert.equal(await detachSession(f.storage, old.sessionId), null);
  assert.equal((await readSession(f.storage)).token, 'new-access');
  const detached = await detachSession(f.storage, current.sessionId);
  assert.deepEqual(detached, { token: 'new-access', refreshToken: 'new-refresh' });
  assert.equal((await readSession(f.restart())).sessionId, null);
});

test('concurrent and late 401 responses for the same access token rotate only once', async () => {
  const { storage } = fixture();
  const sent = await applyHeaders({ headers: {} }, storage);
  let calls = 0;
  const refresh = createRefreshCoordinator(storage, async token => {
    assert.equal(token, 'old-refresh');
    calls++;
    return { access_token: 'rotated-access', refresh_token: 'rotated-refresh' };
  });
  await Promise.all([
    refresh(sent._scs360Session, sent.headers.Authorization),
    refresh(sent._scs360Session, sent.headers.Authorization),
  ]);
  await refresh(sent._scs360Session, sent.headers.Authorization);
  assert.equal(calls, 1);
  const replay = await applyHeaders({ ...sent, _retry: true }, storage);
  assert.equal(replay.headers.Authorization, 'Bearer rotated-access');
});

test('a different session does not join an in-flight previous account refresh', async () => {
  const { storage } = fixture();
  const first = await applyHeaders({ headers: {} }, storage);
  let started, release;
  const ready = new Promise(resolve => { started = resolve; });
  const pending = new Promise(resolve => { release = resolve; });
  const refresh = createRefreshCoordinator(storage, async token => {
    if (token === 'old-refresh') {
      started();
      return pending;
    }
    assert.equal(token, 'next-refresh');
    return { access_token: 'next-rotated-access', refresh_token: 'next-rotated-refresh' };
  });
  const previousFlight = refresh(first._scs360Session, first.headers.Authorization);
  const previousCheck = assert.rejects(previousFlight, /Oturum değişti/);
  await ready;
  await sessionUpdate(() => storage.login(nextUser, 'next-access', 'next-refresh'));
  const second = await applyHeaders({ headers: {} }, storage);
  await refresh(second._scs360Session, second.headers.Authorization);
  release({ access_token: 'old-rotated-access', refresh_token: 'old-rotated-refresh' });
  await previousCheck;
  assert.equal((await readSession(storage)).token, 'next-rotated-access');
});

test('transient refresh failure preserves the session and terminal rejection clears it', async () => {
  const { storage } = fixture();
  const sent = await applyHeaders({ headers: {} }, storage);
  let status;
  const refresh = createRefreshCoordinator(storage, () => {
    const error = new Error('refresh failed');
    if (status) error.response = { status };
    throw error;
  });
  await assert.rejects(refresh(sent._scs360Session, sent.headers.Authorization), /refresh failed/);
  assert.equal((await readSession(storage)).token, 'old-access');
  status = 401;
  await assert.rejects(refresh(sent._scs360Session, sent.headers.Authorization), /refresh failed/);
  assert.equal((await readSession(storage)).token, null);
});

test('Expo Web tab metadata does not replace or clear another tab session', async () => {
  const { legacy, legacyValues } = fixture();
  const createTab = () => {
    const tab = memory();
    const sensitive = { getItemAsync: tab.getItem, setItemAsync: tab.setItem };
    return createAuthStorage(legacy, sensitive, () => 'tab-session', tab);
  };
  const first = createTab(), second = createTab();
  assert.equal((await readSession(first)).token, null);
  assert.equal(legacyValues.size, 0);
  const a = await sessionUpdate(() => first.login(schoolUser, 'first-access', 'first-refresh'));
  const b = await sessionUpdate(() => second.login(nextUser, 'second-access', 'second-refresh'));
  await sessionUpdate(() => first.setWorkspace('first-school'));
  assert.equal((await readSession(first)).workspace, 'first-school');
  assert.equal((await readSession(second)).workspace, null);
  assert.notEqual(a.token, b.token);
  await detachSession(second, b.sessionId);
  assert.equal((await readSession(first)).token, 'first-access');
  assert.equal((await readSession(createTab())).token, null);
});
