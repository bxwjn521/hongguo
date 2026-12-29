const { test } = require('node:test');
const assert = require('node:assert/strict');
const crypto = require('node:crypto');
const fs = require('node:fs');
const os = require('node:os');
const path = require('node:path');
const { spawnSync } = require('node:child_process');
const updater = require('../../src/server/native/app-updater');

test('app updater verifies Ed25519 manifest signatures and compares versions', () => {
  const { publicKey, privateKey } = crypto.generateKeyPairSync('ed25519');
  const spki = publicKey.export({ format: 'der', type: 'spki' });
  const pubHex = Buffer.from(spki).subarray(-32).toString('hex');
  const raw = Buffer.from('{"projects":{"hongguo":{"version":"1.0.1"}}}');
  const signature = crypto.sign(null, raw, privateKey).toString('hex');
  assert.equal(updater.verifyEd25519(raw, signature, pubHex), true);
  assert.equal(updater.verifyEd25519(Buffer.from('tampered'), signature, pubHex), false);
  assert.equal(updater.compareVersions('1.0.1', '1.0.0'), 1);
  assert.equal(updater.compareVersions('v1.0.0', '1.0.0'), 0);
  assert.equal(updater.compareVersions('0.9.9', '1.0.0'), -1);
});

test('app updater tar validation only allows src/, package.json and VERSION', () => {
  const dir = fs.mkdtempSync(path.join(os.tmpdir(), 'hongguo-updater-test-'));
  const srcDir = path.join(dir, 'src', 'server');
  fs.mkdirSync(srcDir, { recursive: true });
  fs.writeFileSync(path.join(srcDir, 'index.js'), '// entry');
  fs.writeFileSync(path.join(dir, 'package.json'), '{"version":"1.0.1"}');
  const goodTar = path.join(dir, 'good.tar.gz');
  const built = spawnSync('tar', ['-czf', goodTar, '-C', dir, 'src', 'package.json']);
  assert.equal(built.status, 0);
  const entries = updater.validateTarEntries(goodTar);
  assert.ok(entries.includes('package.json'));
  assert.ok(entries.some(name => name.startsWith('src/')));

  const badRoot = path.join(dir, 'bad');
  fs.mkdirSync(path.join(badRoot, 'etc'), { recursive: true });
  fs.writeFileSync(path.join(badRoot, 'etc', 'evil'), 'x');
  const badTar = path.join(dir, 'bad.tar.gz');
  const builtBad = spawnSync('tar', ['-czf', badTar, '-C', badRoot, 'etc']);
  assert.equal(builtBad.status, 0);
  assert.throws(() => updater.validateTarEntries(badTar), /未允许的路径/);
});

test('signedMetadataRequest supports account identity and login cookie headers', () => {
  const { signedMetadataRequest } = require('../../src/server/native/app-source');
  const signed = signedMetadataRequest('/reading/bookapi/bookmall/tab/v1/', { tab_type: '16', user_is_login: '1' }, null, {
    host: 'api5-normal-sinfonlinea.fqnovel.com',
    identity: { device_id: '1234567890123456', iid: '6543210987654321', cdid: '11111111-2222-3333-4444-555555555555' },
    cookie: 'sessionid=abc; passport_csrf_token=csrf123',
    token: 'tok123',
    csrfToken: 'csrf123',
  });
  const url = new URL(signed.url);
  assert.equal(url.searchParams.get('device_id'), '1234567890123456');
  assert.equal(url.searchParams.get('iid'), '6543210987654321');
  assert.equal(url.searchParams.get('user_is_login'), '1');
  assert.equal(signed.headers.Cookie, 'sessionid=abc; passport_csrf_token=csrf123');
  assert.equal(signed.headers['x-tt-token'], 'tok123');
  assert.equal(signed.headers['x-tt-passport-csrf-token'], 'csrf123');
});
