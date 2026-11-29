const visibleRoutes = new Set([
  '/ready',
  '/auth/login',
  '/auth/me',
  '/auth/refresh',
  '/auth/forgot-password',
]);
const methods = new Set(['GET', 'POST', 'PUT', 'PATCH', 'DELETE', 'HEAD', 'OPTIONS']);

export function describeApiRequest(config, status) {
  const path = typeof config?.url === 'string' ? config.url.split(/[?#]/, 1)[0] : '';
  const method = typeof config?.method === 'string' ? config.method.toUpperCase() : '';
  return {
    timestamp: new Date().toLocaleTimeString('tr-TR'),
    url: visibleRoutes.has(path) ? path : 'API uç noktası',
    method: methods.has(method) ? method : 'İstek',
    status: Number.isInteger(status) && status >= 100 && status <= 599 ? status : 'AĞ HATASI',
  };
}
