export function requireApiRoute(url, requestBase, configuredBase) {
  const path = typeof url === 'string' ? url.split('?', 1)[0] : '';
  if (requestBase !== configuredBase || !path.startsWith('/') || path.startsWith('//') ||
      /[\\\u0000-\u0020\u007f#]|%2f|%5c/i.test(path) || /(?:^|\/)(?:\.|%2e){1,2}(?:\/|$)/i.test(path)) {
    throw new Error('Uygulama yalnızca yapılandırılan API yoluna istek gönderebilir.');
  }
}
