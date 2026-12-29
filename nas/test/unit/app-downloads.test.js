const { test } = require('node:test');
const assert = require('node:assert/strict');
const {
  GITHUB_RELEASES_API,
  RELEASES_ATOM_URL,
  RELEASE_PAGE_URL,
  parseVersion,
  assetMatchesPlatform,
  fetchDownloadInfo,
  stableDownloadPath,
  renderQrSvg,
} = require('../../src/server/native/app-downloads');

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

test('fetchDownloadInfo 从合并 Release 的明确端名资产中取三端下载地址', async () => {
  const info = await fetchDownloadInfo(async (url) => {
    assert.equal(url, GITHUB_RELEASES_API);
    return {
      ok: true,
      json: async () => [
        {
          tag_name: 'tv-v0.3.5',
          name: '红果多端 v1.0.3（TV端 v0.3.5 / 手机端 v0.1.0 / 平板端 v0.1.0 / NAS服务端 v1.0.3）',
          html_url: 'https://github.com/bxwjn521/hongguo/releases/tag/tv-v0.3.5',
          published_at: '2026-12-30T08:00:00Z',
          assets: [
            { name: 'Hongguo-TV-v0.3.5.apk', browser_download_url: 'https://github.com/bxwjn521/hongguo/releases/download/tv-v0.3.5/%E7%BA%A2%E6%9E%9C-TV%E7%AB%AF-v0.3.5.apk' },
            { name: 'Hongguo-Phone-v0.1.0.apk', browser_download_url: 'https://github.com/bxwjn521/hongguo/releases/download/tv-v0.3.5/a.apk' },
            { name: 'Hongguo-Tablet-v0.1.0.apk', browser_download_url: 'https://github.com/bxwjn521/hongguo/releases/download/tv-v0.3.5/b.apk' },
            { name: '红果-NAS服务端-v1.0.3.fpk', browser_download_url: 'https://github.com/bxwjn521/hongguo/releases/download/tv-v0.3.5/c.fpk' },
            { name: 'latest.json', browser_download_url: 'https://github.com/bxwjn521/hongguo/releases/download/tv-v0.3.5/latest.json' },
          ],
        },
      ],
    };
  });
  const tv = info.platforms.find(item => item.id === 'tv');
  assert.equal(tv.available, true);
  assert.equal(tv.version, '0.3.5');
  assert.equal(tv.downloadUrl, 'https://github.com/bxwjn521/hongguo/releases/download/tv-v0.3.5/%E7%BA%A2%E6%9E%9C-TV%E7%AB%AF-v0.3.5.apk');
  assert.equal(info.platforms.find(item => item.id === 'phone').version, '0.1.0');
  assert.equal(info.platforms.find(item => item.id === 'tablet').version, '0.1.0');
});

test('GitHub API 限流时从 Atom 回退并按端读取更新清单', async () => {
  const atom = `<feed>
    <entry><title>红果多端 v1.0.3（TV端 v0.3.5 / 手机端 v0.1.0 / 平板端 v0.1.0 / NAS服务端 v1.0.3）</title><link rel="alternate" href="https://github.com/bxwjn521/hongguo/releases/tag/tv-v0.3.5"/></entry>
    <entry><title>红果 TV v0.3.4</title><link rel="alternate" href="https://github.com/bxwjn521/hongguo/releases/tag/v0.3.4"/></entry>
  </feed>`;
  const manifests = {
    'Hongguo-TV-update.json': { version: '0.3.5', versionCode: 8, apkUrl: 'https://github.com/bxwjn521/hongguo/releases/download/tv-v0.3.5/tv.apk' },
    'Hongguo-Phone-update.json': { version: '0.1.0', versionCode: 1, apkUrl: 'https://github.com/bxwjn521/hongguo/releases/download/tv-v0.3.5/phone.apk' },
    'Hongguo-Tablet-update.json': { version: '0.1.0', versionCode: 1, apkUrl: 'https://github.com/bxwjn521/hongguo/releases/download/tv-v0.3.5/tablet.apk' },
  };
  const info = await fetchDownloadInfo(async (url) => {
    if (url === GITHUB_RELEASES_API) return { ok: false, status: 403 };
    if (url === RELEASES_ATOM_URL) return { ok: true, text: async () => atom };
    for (const [name, body] of Object.entries(manifests)) {
      if (decodeURIComponent(url).includes(name)) return { ok: true, text: async () => JSON.stringify(body) };
    }
    return { ok: false, status: 404 };
  });
  const tv = info.platforms.find(item => item.id === 'tv');
  const phone = info.platforms.find(item => item.id === 'phone');
  const tablet = info.platforms.find(item => item.id === 'tablet');
  assert.equal(tv.version, '0.3.5');
  assert.equal(tv.downloadUrl, 'https://github.com/bxwjn521/hongguo/releases/download/tv-v0.3.5/tv.apk');
  assert.equal(phone.version, '0.1.0');
  assert.equal(tablet.downloadUrl, 'https://github.com/bxwjn521/hongguo/releases/download/tv-v0.3.5/tablet.apk');
});

test('未发布对应端时返回 Releases 页面作为占位', async () => {
  const info = await fetchDownloadInfo(async () => ({
    ok: true,
    json: async () => [{
      tag_name: 'v0.3.4',
      name: '红果 TV v0.3.4',
      assets: [{ name: 'hongguo-tv-0.3.4.apk', browser_download_url: 'https://github.com/bxwjn521/hongguo/releases/download/v0.3.4/hongguo-tv-0.3.4.apk' }],
    }],
  }));
  assert.equal(info.platforms.find(item => item.id === 'tv').available, true);
  assert.equal(info.platforms.find(item => item.id === 'phone').available, false);
  assert.equal(info.platforms.find(item => item.id === 'phone').downloadUrl, RELEASE_PAGE_URL);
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
