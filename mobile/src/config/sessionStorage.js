import AsyncStorage from '@react-native-async-storage/async-storage';
import { randomUUID } from 'expo-crypto';
import * as SecureStore from 'expo-secure-store';
import { Platform } from 'react-native';
import { createAuthStorage } from './authStorage.mjs';

// Keep the session and its profile together in tab memory on Expo Web.
const webSession = new Map();
const browserMetadata = {
  getItem: async key => webSession.get(key) ?? null,
  setItem: async (key, value) => { webSession.set(key, value); },
  removeItem: async key => { webSession.delete(key); },
  multiRemove: async keys => keys.forEach(key => webSession.delete(key)),
};
const browserStorage = {
  getItemAsync: browserMetadata.getItem,
  setItemAsync: browserMetadata.setItem,
};
const nativeOptions = { keychainAccessible: SecureStore.WHEN_UNLOCKED_THIS_DEVICE_ONLY };
const nativeStorage = {
  getItemAsync: key => SecureStore.getItemAsync(key, nativeOptions),
  setItemAsync: (key, value) => SecureStore.setItemAsync(key, value, nativeOptions),
};

export const sessionStorage = Platform.OS === 'web'
  ? createAuthStorage(AsyncStorage, browserStorage, randomUUID, browserMetadata)
  : createAuthStorage(AsyncStorage, nativeStorage, randomUUID);
