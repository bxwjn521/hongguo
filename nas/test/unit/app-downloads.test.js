const { test } = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const os = require('node:os');
const path = require('node:path');
const {
  GITHUB_RELEASES_API,
  RELEASES_ATOM_URL,
  RELEASE_PAGE_URL,
  DOWNLOADS_MANIFEST_URLS,
  parseVersion,
  assetMatchesPlatform,
  fetchDownloadInfo,
  stableDownloadPath,
  renderQrSvg,
} = require('../../src/server/native/app-downloads');

const TMP_ROOT = fs.existsSync('/vol1/docker/tmp/opencode') ? '/vol1/docker/tmp/opencode' : os.tmpdir();
function tempCache(t, name = 'downloads-cache.json') {
  const dir = fs.mkdtempSync(path.join(TMP_ROOT, 'hongguo-downloads-test-'));
  t.after(() => fs.rmSync(dir, { recursive: true, force: true }));
  return path.join(dir, name);
}

const DOWNLOADS_MANIFEST = {
  schema: 1,
  updatedAt: '2026-12-30T08:00:00Z',
  platforms: {
    tv: {
      label: 'TV端',
      version: '0.3.5',
      versionCode: 8,
      tag: 'tv-v0.3.5',
      apkName: 'Hongguo-TV-v0.3.5.apk',
      apkUrl: 'https://github.com/bxwjn521/hongguo/releases/download/tv-v0.3.5/Hongguo-TV-v0.3.5.apk',
      sha256: 't'.repeat(64),
      notes: 'TV端更新内容',
      publishedAt: '2026-12-29T22:50:54Z',
    },
    phone: {
      label: '手机端',
      version: '0.1.5',
      versionCode: 6,
      tag: 'phone-v0.1.5',
      apkName: 'Hongguo-Phone-v0.1.5.apk',
      apkUrl: 'https://github.com/bxwjn521/hongguo/releases/download/phone-v0.1.5/Hongguo-Phone-v0.1.5.apk',
      sha256: 'p'.repeat(64),
      notes: '手机端更新内容',
      publishedAt: '2026-12-30T07:59:10Z',
    },
    tablet: {
      label: '平板端',
      version: '0.1.5',
      versionCode: 6,
      tag: 'tablet-v0.1.5',
      apkName: 'Hongguo-Tablet-v0.1.5.apk',
      apkUrl: 'https://github.com/bxwjn521/hongguo/releases/download/tablet-v0.1.5/Hongguo-Tablet-v0.1.5.apk',
      sha256: 'b'.repeat(64),
      notes: '平板端更新内容',
      publishedAt: '2026-12-30T07:59:10Z',
    },
  },
};
const MANIFEST_TEXT = JSON.stringify(DOWNLOADS_MANIFEST);
const failedResponse = { ok: false, status: 503, text: async () => '', json: async () => ({}) };
const okText = text => ({ ok: true, status: 200, text: async () => text });

test('parseVersion 解析合并 Release 中文资产名与旧版 tag 的版本号', () => {
  assert.equal(parseVersion('Hongguo-TV-v0.3.5.apk').text, '0.3.5');
  assert.equal(parseVersion('红果-手机端-v1.2.3.apk').text, '1.2.3');
  assert.equal(parseVersion('红果-平板端-v0.10.0.apk').text, '0.10.0');
  assert.equal(parseVersion('v0.3.4').text, '0.3.4');
  assert.equal(parseVersion('bad'), null);
});

test('assetMatchesPlatform 识别中文端名与旧版资产名', () => {
  assert.equal(assetMatchesPlatform('Hongguo-TV-v0.3.5.apk', 'tv'), true);
  assert.equal(assetMatchesPlatform('hongguo-tv-0.3.4.apk', 'tv'), true);
  assert.equal(assetMatchesPlatform('Hongguo-Phone-v0.1.0.apk', 'phone'), true);
  assert.equal(assetMatchesPlatform('hongguo-phone-0.1.2.apk', 'phone'), true);
  assert.equal(assetMatchesPlatform('Hongguo-Tablet-v0.1.0.apk', 'tablet'), true);
  assert.equal(assetMatchesPlatform('红果-NAS服务端-v1.0.3.fpk', 'tablet'), false);
  assert.equal(assetMatchesPlatform('Hongguo-TV-update.json', 'tv'), true);
});

test('fetchDownloadInfo 优先读取根目录 downloads.json 并返回三端最新下载信息', async t => {
  const calls = [];
  const info = await fetchDownloadInfo(async url => {
    calls.push(String(url));
    return okText(MANIFEST_TEXT);
  }, { cacheFile: tempCache(t) });
  assert.equal(calls.length, 1, '只需请求 downloads.json 主地址，不依赖 GitHub Releases API');
  assert.ok(calls[0].startsWith(DOWNLOADS_MANIFEST_URLS[0]));
  assert.equal(info.source, 'manifest');
  const tv = info.platforms.find(item => item.id === 'tv');
  assert.equal(tv.available, true);
  assert.equal(tv.version, '0.3.5');
  assert.equal(tv.versionCode, 8);
  assert.equal(tv.tag, 'tv-v0.3.5');
  assert.equal(tv.downloadUrl, DOWNLOADS_MANIFEST.platforms.tv.apkUrl);
  assert.equal(tv.releaseUrl, 'https://github.com/bxwjn521/hongguo/releases/tag/tv-v0.3.5');
  assert.equal(tv.sha256, 't'.repeat(64));
  assert.equal(tv.notes, 'TV端更新内容');
  assert.equal(info.platforms.find(item => item.id === 'phone').version, '0.1.5');
  assert.equal(info.platforms.find(item => item.id === 'tablet').downloadUrl, DOWNLOADS_MANIFEST.platforms.tablet.apkUrl);
});

test('downloads.json 主地址失败时依次尝试 jsDelivr 镜像', async t => {
  const calls = [];
  const info = await fetchDownloadInfo(async url => {
    calls.push(String(url));
    if (calls.length === 1) return failedResponse;
    return okText(MANIFEST_TEXT);
  }, { cacheFile: tempCache(t) });
  assert.equal(calls.length, 2);
  assert.ok(calls[0].startsWith(DOWNLOADS_MANIFEST_URLS[0]));
  assert.ok(calls[1].startsWith(DOWNLOADS_MANIFEST_URLS[1]));
  assert.equal(info.source, 'manifest');
  assert.equal(info.platforms.find(item => item.id === 'tv').version, '0.3.5');
});

test('下载清单全部失败时使用本地磁盘缓存', async t => {
  const cacheFile = tempCache(t);
  fs.writeFileSync(cacheFile, JSON.stringify(DOWNLOADS_MANIFEST), 'utf8');
  const calls = [];
  const info = await fetchDownloadInfo(async url => {
    calls.push(String(url));
    return failedResponse;
  }, { cacheFile });
  assert.equal(info.source, 'cache');
  assert.ok(info.warning);
  assert.equal(info.platforms.find(item => item.id === 'phone').version, '0.1.5');
  assert.equal(calls.length, DOWNLOADS_MANIFEST_URLS.length, '有缓存时不应回退请求 GitHub API');
  assert.ok(!calls.includes(GITHUB_RELEASES_API));
});

test('成功读取 downloads.json 后写入本地缓存，供后续离线兜底', async t => {
  const cacheFile = tempCache(t);
  const first = await fetchDownloadInfo(async () => okText(MANIFEST_TEXT), { cacheFile });
  assert.equal(first.source, 'manifest');
  assert.equal(fs.existsSync(cacheFile), true);
  const second = await fetchDownloadInfo(async () => failedResponse, { cacheFile });
  assert.equal(second.source, 'cache');
  assert.equal(second.platforms.find(item => item.id === 'tablet').version, '0.1.5');
});

test('下载清单与缓存都不可用时回退旧的 Releases API 解析逻辑', async t => {
  const calls = [];
  const info = await fetchDownloadInfo(async url => {
    calls.push(String(url));
    if (String(url).startsWith('https://raw.githubusercontent.com') ||
        String(url).startsWith('https://cdn.jsdelivr.net') ||
        String(url).startsWith('https://fastly.jsdelivr.net')) {
      return failedResponse;
    }
    if (url === GITHUB_RELEASES_API) {
      return {
        ok: true,
        status: 200,
        json: async () => [
          {
            tag_name: 'tv-v0.3.5',
            html_url: 'https://github.com/bxwjn521/hongguo/releases/tag/tv-v0.3.5',
            published_at: '2026-12-30T08:00:00Z',
            assets: [
              { name: 'Hongguo-TV-v0.3.5.apk', browser_download_url: 'https://github.com/bxwjn521/hongguo/releases/download/tv-v0.3.5/Hongguo-TV-v0.3.5.apk' },
            ],
          },
          {
            tag_name: 'phone-v0.1.5',
            html_url: 'https://github.com/bxwjn521/hongguo/releases/tag/phone-v0.1.5',
            assets: [
              { name: 'Hongguo-Phone-v0.1.5.apk', browser_download_url: 'https://github.com/bxwjn521/hongguo/releases/download/phone-v0.1.5/Hongguo-Phone-v0.1.5.apk' },
            ],
          },
        ],
      };
    }
    return failedResponse;
  }, { cacheFile: tempCache(t) });
  assert.equal(info.source, 'releases');
  assert.ok(calls.includes(GITHUB_RELEASES_API));
  assert.equal(info.platforms.find(item => item.id === 'tv').version, '0.3.5');
  assert.equal(info.platforms.find(item => item.id === 'phone').version, '0.1.5');
  assert.equal(info.platforms.find(item => item.id === 'tablet').available, false);
});

test('旧版 Atom 回退仍可在下载清单不可用时按端读取更新清单', async t => {
  const atom = `<feed>
    <entry><title>红果 手机端 v0.1.5</title><link rel="alternate" href="https://github.com/bxwjn521/hongguo/releases/tag/phone-v0.1.5"/></entry>
    <entry><title>红果 TV端 v0.3.5</title><link rel="alternate" href="https://github.com/bxwjn521/hongguo/releases/tag/tv-v0.3.5"/></entry>
  </feed>`;
  const manifests = {
    'Hongguo-TV-update.json': { version: '0.3.5', versionCode: 8, apkUrl: 'https://github.com/bxwjn521/hongguo/releases/download/tv-v0.3.5/tv.apk' },
    'Hongguo-Phone-update.json': { version: '0.1.5', versionCode: 6, apkUrl: 'https://github.com/bxwjn521/hongguo/releases/download/phone-v0.1.5/phone.apk' },
  };
  const info = await fetchDownloadInfo(async url => {
    if (String(url).startsWith('https://raw.githubusercontent.com')) return failedResponse;
    if (url === GITHUB_RELEASES_API) return { ok: false, status: 403 };
    if (url === RELEASES_ATOM_URL) return okText(atom);
    for (const [name, body] of Object.entries(manifests)) {
      if (decodeURIComponent(String(url)).includes(name)) return okText(JSON.stringify(body));
    }
    return { ok: false, status: 404 };
  }, { cacheFile: tempCache(t) });
  assert.equal(info.source, 'releases');
  const tv = info.platforms.find(item => item.id === 'tv');
  const phone = info.platforms.find(item => item.id === 'phone');
  assert.equal(tv.version, '0.3.5');
  assert.equal(tv.downloadUrl, 'https://github.com/bxwjn521/hongguo/releases/download/tv-v0.3.5/tv.apk');
  assert.equal(phone.version, '0.1.5');
});

test('downloads.json 缺少某一端时该端返回 Releases 页面占位', async t => {
  const partial = {
    schema: 1,
    platforms: {
      tv: DOWNLOADS_MANIFEST.platforms.tv,
    },
  };
  const info = await fetchDownloadInfo(async () => okText(JSON.stringify(partial)), { cacheFile: tempCache(t) });
  assert.equal(info.source, 'manifest');
  assert.equal(info.platforms.find(item => item.id === 'tv').available, true);
  const phone = info.platforms.find(item => item.id === 'phone');
  assert.equal(phone.available, false);
  assert.equal(phone.downloadUrl, RELEASE_PAGE_URL);
});

test('renderQrSvg 生成可嵌入的 SVG 二维码', () => {
  const svg = renderQrSvg('https://github.com/bxwjn521/hongguo/releases');
  assert.match(svg, /^<svg xmlns="http:\/\/www\.w3\.org\/2000\/svg"/);
  assert.match(svg, /<path d="M/);
  assert.throws(() => renderQrSvg(''), /二维码内容为空/);
});

test('stableDownloadPath 生成不随版本变化的固定下载路径', () => {
  assert.equal(stableDownloadPath('tv'), '/api/download/tv');
  assert.equal(stableDownloadPath('phone'), '/api/download/phone');
  assert.equal(stableDownloadPath('tablet'), '/api/download/tablet');
  assert.equal(stableDownloadPath('unknown'), '');
});
