const { test } = require('node:test');
const assert = require('node:assert/strict');
const {
  GITHUB_RELEASES_API,
  RELEASES_ATOM_URL,
  pickLatestNasRelease,
  normalizeVersion,
  compareVersions,
  parseLatestRelease,
  fetchLatestRelease,
} = require('../../src/server/native/app-update');

test('GITHUB_RELEASES_API 指向单仓库 Releases 列表', () => {
  assert.equal(GITHUB_RELEASES_API, 'https://api.github.com/repos/bxwjn521/hongguo/releases?per_page=100');
});

test('normalizeVersion 提取三段数字并容忍 v 前缀与预发布段', () => {
  assert.deepEqual(normalizeVersion('v1.2.3'), [1, 2, 3]);
  assert.deepEqual(normalizeVersion('1.2.3-rc.1'), [1, 2, 3]);
  assert.deepEqual(normalizeVersion(' v10.0.2 '), [10, 0, 2]);
  assert.equal(normalizeVersion('abc'), null);
  assert.equal(normalizeVersion(''), null);
  assert.equal(normalizeVersion(null), null);
});

test('compareVersions 按三段语义比较', () => {
  assert.equal(compareVersions('1.0.2', '1.0.1'), 1);
  assert.equal(compareVersions('v1.1.0', '1.0.9'), 1);
  assert.equal(compareVersions('1.0.1', '1.0.1'), 0);
  assert.equal(compareVersions('0.9.9', '1.0.0'), -1);
  assert.equal(compareVersions('bad', '1.0.0'), 0);
});

const releasePayload = {
  tag_name: 'nas-v1.13.0',
  body: '## 更新内容\n- 修复切集卡顿',
  html_url: 'https://github.com/bxwjn521/hongguo/releases/tag/nas-v1.13.0',
  published_at: '2026-12-01T00:00:00Z',
  assets: [],
};

test('parseLatestRelease 输出版本信息并判定 hasUpdate', () => {
  const info = parseLatestRelease(releasePayload, '1.12.3');
  assert.equal(info.latest, '1.13.0');
  assert.equal(info.tag, 'nas-v1.13.0');
  assert.equal(info.hasUpdate, true);
  assert.equal(info.releaseUrl, releasePayload.html_url);
  assert.equal(info.publishedAt, releasePayload.published_at);
});

test('parseLatestRelease 同版本与降级均判定无更新', () => {
  assert.equal(parseLatestRelease(releasePayload, '1.13.0').hasUpdate, false);
  assert.equal(parseLatestRelease(releasePayload, '1.14.0').hasUpdate, false);
});

test('parseLatestRelease 缺少有效 tag 时抛错', () => {
  assert.throws(() => parseLatestRelease({ tag_name: 'not-a-version' }, '1.0.1'), /有效版本号/);
});

test('pickLatestNasRelease 只选择 NAS 端 release 并忽略 TV 端', () => {
  const picked = pickLatestNasRelease([
    { tag_name: 'tv-v0.3.5', draft: false },
    { tag_name: 'nas-v1.0.2', draft: false },
    { tag_name: 'nas-v1.0.3', draft: true },
  ]);
  assert.equal(picked.tag_name, 'nas-v1.0.2');
});

test('fetchLatestRelease 从单仓库列表中返回 NAS 端最新发布', async () => {
  const payload = await fetchLatestRelease(async (url) => {
    assert.equal(url, GITHUB_RELEASES_API);
    return {
      ok: true,
      json: async () => [
        { tag_name: 'tv-v0.3.5', html_url: 'https://github.com/bxwjn521/hongguo/releases/tag/tv-v0.3.5' },
        { tag_name: 'nas-v1.0.2', html_url: 'https://github.com/bxwjn521/hongguo/releases/tag/nas-v1.0.2' },
      ],
    };
  });
  assert.equal(payload.tag_name, 'nas-v1.0.2');
});

test('parseLatestRelease 缺少 html_url 时回退到仓库 Releases 页面', () => {
  const info = parseLatestRelease({ tag_name: 'v1.13.0' }, '1.0.0');
  assert.equal(info.releaseUrl, 'https://github.com/bxwjn521/hongguo/releases');
});

test('fetchLatestRelease 尚未发布 NAS 端版本时按当前版本返回无更新', async () => {
  const payload = await fetchLatestRelease(async () => ({
    ok: true,
    json: async () => [{ tag_name: 'tv-v0.3.5', html_url: 'https://github.com/bxwjn521/hongguo/releases/tag/tv-v0.3.5' }],
  }), '1.0.2');
  assert.equal(payload.tag_name, 'nas-v1.0.2');
  const info = parseLatestRelease(payload, '1.0.2');
  assert.equal(info.releaseUrl, 'https://github.com/bxwjn521/hongguo/releases');
  assert.equal(info.hasUpdate, false);
});

test('fetchLatestRelease 遇到 GitHub API 限流时回退释放 Atom 订阅', async () => {
  const atom = `<?xml version="1.0" encoding="UTF-8"?><feed>
    <entry><title>红果 TV v0.3.5</title><updated>2026-12-30T00:00:00Z</updated><link rel="alternate" href="https://github.com/bxwjn521/hongguo/releases/tag/tv-v0.3.5"/></entry>
    <entry><title>红果短剧 NAS 1.0.2</title><updated>2026-12-29T00:00:00Z</updated><link rel="alternate" href="https://github.com/bxwjn521/hongguo/releases/tag/nas-v1.0.2"/></entry>
  </feed>`;
  const payload = await fetchLatestRelease(async (url) => {
    if (url.includes('api.github.com')) return { ok: false, status: 403 };
    assert.equal(url, RELEASES_ATOM_URL);
    return { ok: true, text: async () => atom };
  }, '1.0.1');
  assert.equal(payload.tag_name, 'nas-v1.0.2');
  assert.equal(parseLatestRelease(payload, '1.0.1').hasUpdate, true);
});

test('fetchLatestRelease 非 200 响应抛出 UPDATE_CHECK_FAILED', async () => {
  await assert.rejects(
    fetchLatestRelease(async () => ({ ok: false, status: 403 })),
    /HTTP 403/,
  );
});

test('fetchLatestRelease 注入的 fetch 缺失时报错', async () => {
  // null 不触发默认参数（undefined 才会回退到全局 fetch），用于验证无 fetch 环境的报错
  await assert.rejects(fetchLatestRelease(null), /fetch/);
});

