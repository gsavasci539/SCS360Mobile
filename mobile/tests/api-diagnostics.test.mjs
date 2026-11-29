import assert from 'node:assert/strict';
import test from 'node:test';
import { describeApiRequest } from '../src/config/apiDiagnostics.mjs';

test('diagnostics retain only a known route and status without request details', () => {
  const entry = describeApiRequest({
    url: '/auth/login?private=query#fragment',
    method: 'post',
    headers: { Authorization: 'sensitive header' },
    data: { password: 'sensitive body' },
  }, 401);
  assert.deepEqual(Object.keys(entry).sort(), ['method', 'status', 'timestamp', 'url']);
  assert.equal(entry.url, '/auth/login');
  assert.equal(entry.method, 'POST');
  assert.equal(entry.status, 401);
});

test('diagnostics omit paths with record identifiers and unexpected method or status values', () => {
  const entry = describeApiRequest({ url: '/students/private-id', method: 'private-method' }, 'private-status');
  assert.equal(entry.url, 'API uç noktası');
  assert.equal(entry.method, 'İstek');
  assert.equal(entry.status, 'AĞ HATASI');
});
