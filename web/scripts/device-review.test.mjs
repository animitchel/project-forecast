import assert from 'node:assert/strict';
import test from 'node:test';
import { reviewOptions } from './device-review.mjs';

test('review uses a fixed loopback preview and the selected local API only', async () => {
  const options = await reviewOptions('8081', async (url, init) => {
    assert.equal(url, 'http://127.0.0.1:8081/api/pilot');
    assert.equal(init.redirect, 'error');
    assert.equal(init.credentials, 'omit');
    assert.ok(init.signal instanceof AbortSignal);
    return Response.json({ configured: false, enrollmentOpen: false });
  });
  assert.deepEqual(options, {
    configFile: false,
    preview: { host: '127.0.0.1', port: 4173, strictPort: true, open: false, cors: false,
      proxy: { '/api': 'http://127.0.0.1:8081' } },
  });
});

test('invalid ports are rejected before contacting any service', async () => {
  for (const port of ['', '0', '4173', '65536', '8080/path', 'localhost', '08080'])
    await assert.rejects(reviewOptions(port, () => assert.fail('Unexpected request')), /Invalid API port/);
});

test('no preview on an outage, redirect, invalid response, pilot or open enrollment', async () => {
  for (const status of [302, 403, 503])
    await assert.rejects(reviewOptions('8080', async () => new Response(null, { status })));
  await assert.rejects(reviewOptions('8080', async () => { throw new Error('offline'); }));
  await assert.rejects(reviewOptions('8080', async () => new Response('invalid')));
  for (const state of [null, {}, { configured: false }, { configured: true, enrollmentOpen: false },
    { configured: false, enrollmentOpen: true }, { configured: 'false', enrollmentOpen: false }])
    await assert.rejects(reviewOptions('8080', async () => Response.json(state)), /synthetic exchange/);
});
