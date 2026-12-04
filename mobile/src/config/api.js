import axios from 'axios';
import { applyHeaders, createRefreshCoordinator, ensureRequestContext } from './authStorage.mjs';
import { sessionStorage } from './sessionStorage.js';
import { describeApiRequest } from './apiDiagnostics.mjs';
import { requireApiRoute } from './apiRoute.mjs';

// Supplied by the deployment owner; no embedded production host or merchant keys.
export const API_BASE_URL = (process.env.EXPO_PUBLIC_API_BASE_URL || '').trim().replace(/\/$/, '');

export let lastApiLog = {
  timestamp: new Date().toISOString(),
  url: null,
  method: null,
  status: null,
  error: null,
};

export const api = axios.create({
  baseURL: API_BASE_URL,
  timeout: 30000,
  headers: {
    'Accept': 'application/json',
    'Content-Type': 'application/json',
  },
});

function configuredApiBase() {
  if (!API_BASE_URL) throw new Error('API adresi yapılandırılmamış (EXPO_PUBLIC_API_BASE_URL).');
  const endpoint = new URL(API_BASE_URL);
  const dev = typeof __DEV__ !== 'undefined' && __DEV__;
  if (endpoint.username || endpoint.password || endpoint.search || endpoint.hash || endpoint.protocol !== 'https:' && !(dev && endpoint.protocol === 'http:')) throw new Error('Geçerli HTTPS API adresi gerekli.');
  return API_BASE_URL;
}
const authEndpoint = action => `${configuredApiBase()}/auth/${action}`;

const refreshForRequest = createRefreshCoordinator(sessionStorage, async (refreshToken) => {
  const { data } = await axios.post(authEndpoint('refresh'), { refresh_token: refreshToken }, { timeout: 15000 });
  return data?.data || data;
});

// Send only the captured, locally detached session. A normal interceptor would
// attach whichever account is now active and could revoke the wrong session.
export async function revokeCapturedSession({ token, refreshToken }) {
  const body = refreshToken ? { refresh_token: refreshToken } : undefined;
  const { data } = await axios.post(authEndpoint('logout'), body, {
    timeout: 5000,
    headers: { Authorization: `Bearer ${token}` },
  });
  return data?.success === true;
}

// Centralized Request Interceptor
api.interceptors.request.use(
  async (config) => {
    try {
      requireApiRoute(config.url, config.baseURL, configuredApiBase());
      await applyHeaders(config, sessionStorage);
    } catch (error) {
      return Promise.reject(error);
    }

    return config;
  },
  (error) => Promise.reject(error)
);

// Centralized Response Interceptor for data unwrapping, 401 token refresh and error handling
api.interceptors.response.use(
  async (response) => {
    await ensureRequestContext(response.config, sessionStorage);
    lastApiLog = {
      ...describeApiRequest(response.config, response.status),
      error: null,
    };

    // Transparently unpack FastAPI success_response({ success: true, data: ... })
    if (
      response.data &&
      typeof response.data === 'object' &&
      response.data.success === true &&
      response.data.data !== undefined
    ) {
      const inner = response.data.data;
      if (inner && typeof inner === 'object') {
        if (!Array.isArray(inner)) {
          Object.assign(response.data, inner);
        } else {
          response.data.items = inner;
        }
      }
    }
    return response;
  },
  async (error) => {
    await ensureRequestContext(error.config, sessionStorage);
    lastApiLog = {
      ...describeApiRequest(error.config, error.response?.status),
      error: 'İstek başarısız',
    };

    const originalRequest = error.config;

    // Protected requests may recover once, within the same account and workspace.
    if (
      error.response?.status === 401 &&
      originalRequest?._scs360Session?.sessionId &&
      !originalRequest._retry &&
      !originalRequest.url?.includes('/auth/login') &&
      !originalRequest.url?.includes('/auth/refresh') &&
      !originalRequest.url?.includes('/auth/logout')
    ) {
      originalRequest._retry = true;
      try {
        const sentAuthorization = originalRequest.headers?.get?.('Authorization') ?? originalRequest.headers?.Authorization;
        await refreshForRequest(originalRequest._scs360Session, sentAuthorization);
        return api(originalRequest);
      } catch (refreshError) {
        return Promise.reject(refreshError);
      }
    }

    return Promise.reject(error);
  }
);

/**
 * Health check helper querying public endpoint /ready
 */
export async function checkBackend() {
  const response = await api.get('/ready');
  return response.data;
}

/**
 * User-friendly Turkish error message formatter for network and API responses
 */
export function formatApiError(error) {
  if (!error) return 'Bilinmeyen bir hata oluştu.';
  if (error.response) {
    const status = error.response.status;
    const data = error.response.data;
    
    // FastAPI custom error response: { success: false, message: "...", errors: [...] }
    const message = data?.message || data?.detail;
    const errorsList = data?.errors;
    let extraDetail = '';
    if (Array.isArray(errorsList) && errorsList.length > 0) {
      extraDetail = errorsList.map((e) => e.msg || e.message || JSON.stringify(e)).join(', ');
    } else if (Array.isArray(message)) {
      extraDetail = message.map((d) => d.msg || JSON.stringify(d)).join(', ');
    }

    if (message && typeof message === 'string') {
      return extraDetail ? `${message} (${extraDetail})` : message;
    }
    if (extraDetail) return extraDetail;

    switch (status) {
      case 400: return 'Gönderilen istek formatı geçersiz (HTTP 400).';
      case 401: return 'E-posta veya şifre hatalı (HTTP 401).';
      case 403: return 'Bu işlem için yetkiniz bulunmamaktadır (HTTP 403).';
      case 404: return 'İstenen API servisi bulunamadı (HTTP 404).';
      case 422: return 'Lütfen geçerli bir e-posta adresi ve şifre giriniz (HTTP 422).';
      case 429: return 'Çok fazla giriş denemesi yapıldı. Güvenlik nedeniyle lütfen 1 dakika bekleyin (HTTP 429).';
      case 500:
      case 502:
      case 503: return 'Sunucu geçici olarak yanıt vermiyor (HTTP ' + status + '). Lütfen daha sonra tekrar deneyin.';
      default: return `Sunucu hatası (${status}).`;
    }
  } else if (error.code === 'ECONNABORTED' || error.message?.includes('timeout')) {
    return 'Bağlantı zaman aşımına uğradı (Timeout 30s). Sunucuya ulaşılamıyor.';
  } else if (error.request) {
    return 'Sunucuya bağlanılamadı. Lütfen telefonunuzun internet bağlantısını kontrol edin.';
  }
  return error.message || 'İşlem gerçekleştirilemedi.';
}

export default api;
