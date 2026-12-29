const { test } = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const os = require('node:os');
const path = require('node:path');

const dataDir = fs.mkdtempSync(path.join(os.tmpdir(), 'hongguo-account-test-'));
process.env.HONGGUO_DATA_DIR = dataDir;

const nativePath = require.resolve('../../src/server/native/account-session');
const servicePath = require.resolve('../../src/server/services/accountService');
const fakeNative = {
  createAccountService(options) {
    const profile = { id: '10001', nickname: '测试账号' };
    return {
      cancelLogin() {},
      cancelSmsLogin() {},
      async sendSmsCode() { return { success: true, retryAfter: 60 }; },
      async loginWithSms() {
        return { success: true, status: 'mfa_required', verification: { kind: 'upsms', destination: '9515211003', content: 'YZ' } };
      },
      async verifySmsMfa() {
        options.sessionAdapter.save({ cookie: 'sessionid=test-cookie', profile });
        return { success: true, status: 'signed-in', account: profile };
      },
      async status() { return { signedIn: true, account: profile }; },
    };
  },
  safeMessage(error, fallback) { return error?.message || fallback || ''; },
};
require.cache[nativePath] = { id: nativePath, filename: nativePath, loaded: true, exports: fakeNative };
const accountService = require(servicePath);

test('first SMS login after server restart persists session even when session map has not been loaded', async () => {
  const sent = await accountService.sendSmsCode({ regionCode: '86', phone: '13800000000' });
  assert.equal(sent.success, true);
  assert.ok(sent.loginId);
  const step = await accountService.loginWithSms({ loginId: sent.loginId, regionCode: '86', phone: '13800000000', code: '1234' });
  assert.equal(step.status, 'mfa_required');
  const result = await accountService.verifySmsMfa({ loginId: sent.loginId });
  assert.equal(result.status, 'signed-in');
  assert.ok(result.token);
  const sessions = accountService.listSessions(result.token);
  assert.equal(sessions.length, 1);
  assert.equal(sessions[0].current, true);
});
