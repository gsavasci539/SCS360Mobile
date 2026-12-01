import api, { revokeCapturedSession } from '../config/api';
import { detachSession, sessionUpdate } from '../config/authStorage.mjs';
import { sessionStorage } from '../config/sessionStorage.js';
import { Alert } from 'react-native';
import { create } from 'zustand';

const signedOut = { sessionId: null, user: null, isAuthenticated: false, workspace: null };
const useAuthStore = create((set, get) => ({
  ...signedOut,
  setWorkspace: (workspace) => {
    const sessionId = get().sessionId;
    return sessionUpdate(async () => {
      if (!sessionId || get().sessionId !== sessionId) return;
      await sessionStorage.setWorkspace(workspace?.id);
      set({ workspace });
    });
  },

  login: async (userData, token, refreshToken = null) => sessionUpdate(async () => {
    try {
      const session = await sessionStorage.login(userData, token, refreshToken);
      set({ sessionId: session.sessionId, user: session.user, workspace: null, isAuthenticated: true });
      return session.sessionId;
    } catch {
      throw new Error('Oturum güvenli biçimde saklanamadı.');
    }
  }),

  logout: async () => {
    const expectedSessionId = get().sessionId;
    let detached;
    try {
      detached = await detachSession(sessionStorage, expectedSessionId);
    } catch {
      if (expectedSessionId && get().sessionId === expectedSessionId) {
        Alert.alert('Çıkış tamamlanamadı', 'Oturum güvenli biçimde temizlenemedi.');
      } else if (!get().isAuthenticated) {
        Alert.alert('Bu cihazda çıkış yapıldı', 'Sunucudaki oturum kapatma doğrulanamadı.');
      }
      return;
    }
    if (!detached) return;
    let confirmed = false;
    try {
      confirmed = await revokeCapturedSession(detached);
    } catch { /* The local session is already cleared. */ }
    if (!confirmed && !get().isAuthenticated) {
      Alert.alert('Bu cihazda çıkış yapıldı', 'Sunucudaki oturum kapatma doğrulanamadı.');
    }
  },

  setUser: (userData, expectedSessionId = get().sessionId) => sessionUpdate(async () => {
    if (!expectedSessionId || get().sessionId !== expectedSessionId) return;
    await sessionStorage.writeProfile(expectedSessionId, userData);
    set({ user: userData });
  }),

  loadUser: async () => {
    let sessionId;
    try {
      sessionId = await sessionUpdate(async () => {
        // A login that completed while startup was waiting owns the workspace.
        if (get().sessionId) return null;
        const session = await sessionStorage.read();
        if (!session.token || !session.user) return null;
        await sessionStorage.removeWorkspace();
        set({ sessionId: session.sessionId, user: session.user, workspace: null, isAuthenticated: true });
        return session.sessionId;
      });
      if (sessionId) {
        const response = await api.get('/auth/me');
        await get().setUser(response.data?.data || response.data, sessionId);
      }
    } catch (error) {
      if (sessionId && error.response?.status === 403) {
        try {
          await detachSession(sessionStorage, sessionId);
        } catch {
          console.error('Denied session cleanup error');
        }
        return;
      }
      console.error('Load user storage error');
    }
  },
}));

sessionStorage.onClear(() => useAuthStore.setState(signedOut));

export default useAuthStore;
