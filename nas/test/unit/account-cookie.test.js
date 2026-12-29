process.env.HONGGUO_PUBLIC_ACCESS = '1';
const { test } = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const vm = require('node:vm');
const accountService = require('../../src/server/services/accountService');
const { startServer } = require('../../src/server');

const TOKEN = 'a'.repeat(43);

test('extractToken 优先读取 Authorization，并支持从 HttpOnly Cookie 读取网页登录态', () => {
  const bearer = 'b'.repeat(43);
  assert.equal(accountService.extractToken({ headers: { authorization: `Bearer ${bearer}` } }), bearer);
  assert.equal(accountService.extractToken({
    headers: {
      authorization: `Bearer ${bearer}`,
      cookie: `hongguo_device_id=HG-TEST; hongguo_account_token=${TOKEN}`,
    },
  }), bearer, 'Authorization 应优先于 Cookie');
  assert.equal(accountService.extractToken({
    headers: { cookie: `hongguo_device_id=HG-TEST; hongguo_account_token=${TOKEN}` },
  }), TOKEN);
  assert.equal(accountService.extractToken({
    headers: { cookie: `hongguo_account_token=${encodeURIComponent(TOKEN)}` },
  }), TOKEN);
  assert.equal(accountService.extractToken({
    headers: { cookie: 'hongguo_account_token=short' },
  }), '');
  assert.equal(accountService.extractToken({ headers: {} }), '');
});

test('登录成功写入账号 Cookie，/api/auth/me 可凭 Cookie 恢复并在退出时清除', async t => {
  const originalPoll = accountService.pollQrLogin;
  const originalGetStatus = accountService.getStatus;
  const originalLogout = accountService.logout;
  const statusCalls = [];
  accountService.pollQrLogin = async () => ({
    success: true, status: 'signed-in', token: TOKEN, account: { id: '10001', nickname: '测试账号' },
  });
  accountService.getStatus = async (token) => {
    statusCalls.push(token);
    return { success: true, signedIn: token === TOKEN, account: { id: '10001', nickname: '测试账号' } };
  };
  accountService.logout = async () => ({ success: true });

  const { server, port } = await startServer(0);
  t.after(async () => {
    accountService.pollQrLogin = originalPoll;
    accountService.getStatus = originalGetStatus;
    accountService.logout = originalLogout;
    await new Promise(resolve => server.close(resolve));
  });
  const base = `http://127.0.0.1:${port}`;

  const loginRes = await fetch(`${base}/api/auth/qr/poll?loginId=test-login`);
  assert.equal(loginRes.status, 200);
  const loginCookie = loginRes.headers.get('set-cookie') || '';
  assert.match(loginCookie, new RegExp(`hongguo_account_token=${TOKEN}`));
  assert.match(loginCookie, /HttpOnly/i);
  assert.match(loginCookie, /SameSite=Lax/i);
  assert.match(loginCookie, /Path=\//);
  const loginData = await loginRes.json();
  assert.equal(loginData.token, TOKEN, '安卓客户端仍通过响应 token 使用');

  const meRes = await fetch(`${base}/api/auth/me`, {
    headers: { Cookie: `hongguo_account_token=${TOKEN}`, 'X-Device-Id': 'HG-TEST-0001' },
  });
  assert.equal(meRes.status, 200);
  assert.match(meRes.headers.get('set-cookie') || '', new RegExp(`hongguo_account_token=${TOKEN}`));
  const meData = await meRes.json();
  assert.equal(meData.signedIn, true);
  assert.equal(meData.account.id, '10001');
  assert.deepEqual(statusCalls, [TOKEN], '/api/auth/me 应通过 Cookie 读取 token');

  const logoutRes = await fetch(`${base}/api/auth/logout`, {
    method: 'POST',
    headers: { Cookie: `hongguo_account_token=${TOKEN}` },
  });
  assert.equal(logoutRes.status, 200);
  assert.match(logoutRes.headers.get('set-cookie') || '', /hongguo_account_token=;/);
});

test('网页端刷新后凭 Cookie 恢复登录，旧 localStorage token 迁移后清除', async () => {
  const stored = new Map([['hongguo_account_token', 'c'.repeat(43)]]);
  const localStorage = {
    getItem: key => stored.has(key) ? stored.get(key) : null,
    setItem: (key, value) => stored.set(key, String(value)),
    removeItem: key => stored.delete(key),
    clear: () => stored.clear(),
  };
  const requests = [];
  const state = (() => {
    let mounted = null;
    const mountedFns = [];
    vm.runInNewContext(fs.readFileSync(require.resolve('../../src/client/js/app.js'), 'utf8'), {
      Vue: {
        ref: value => ({ value }),
        computed: fn => ({ get value() { return fn(); } }),
        nextTick: async fn => { if (fn) fn(); },
        watch() {},
        onMounted(fn) { mountedFns.push(fn); },
        onUnmounted() {},
        createApp: options => ({ mount() { mounted = options.setup(); } }),
      },
      localStorage,
      navigator: { userAgent: '' },
      document: { documentElement: { classList: { add() {} } } },
      fetch: async (url, options) => {
        requests.push({ url: String(url), headers: options?.headers || {} });
        if (url === '/api/auth/me') {
          return { ok: true, status: 200, json: async () => ({ success: true, signedIn: true, account: { id: '10001', nickname: '测试账号' } }) };
        }
        return { ok: true, status: 200, json: async () => ({ success: true }) };
      },
      console,
      setTimeout: () => 1, clearTimeout() {}, setInterval: () => 1, clearInterval() {},
      window: { addEventListener() {}, removeEventListener() {} },
    });
    return mounted;
  })();

  await state.restoreAccount();
  const meReq = requests.find(req => req.url === '/api/auth/me');
  assert.ok(meReq, '刷新后应主动调用 /api/auth/me 查询 Cookie 登录态');
  assert.equal(meReq.headers.Authorization, `Bearer ${'c'.repeat(43)}`, '旧 localStorage token 应仅用于迁移');
  assert.equal(state.account.value?.id, '10001');
  assert.equal(stored.has('hongguo_account_token'), false, '迁移成功后应清除 localStorage 中的旧 token');

  requests.length = 0;
  await state.restoreAccount();
  const cookieOnlyReq = requests.find(req => req.url === '/api/auth/me');
  assert.ok(cookieOnlyReq);
  assert.equal(cookieOnlyReq.headers.Authorization, undefined, '纯 Cookie 登录态不依赖前端 token');
  assert.equal(state.account.value?.id, '10001');
});
