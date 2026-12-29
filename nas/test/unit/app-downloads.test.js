const { test } = require('node:test');
const assert = require('node:assert/strict');
const {
  GITHUB_RELEASES_API,
  RELEASES_ATOM_URL,
  RELEASE_PAGE_URL,
  parseVersion,
  parseReleasesAtom,
  pickLatestRelease,
  fetchDownloadInfo,
  stableDownloadPath,
  renderQrSvg,
} = require('../../src/server/native/app-downloads');

test('parseVersion 解析各端 tag 并生成三段版本号', () => {
  assert.equal(parseVersion('tv-v0.3.5').text, '0.3.5');
  assert.equal(parseVersion('phone-v1.2.3').text, '1.2.3');
  assert.equal(parseVersion('tablet-v0.10.0').text, '0.10.0');
  assert.equal(parseVersion('v0.3.4').text, '0.3.4');
  assert.equal(parseVersion('bad'), null);
});

test('pickLatestRelease 按端选择且忽略 NAS 与草稿版本', () => {
  const releases = [
    { tag_name: 'v0.3.4', name: '红果 TV v0.3.4', assets: [{ name: 'hongguo-tv-0.3.4.apk' }] },
    { tag_name: 'tv-v0.3.5', name: '红果 TV v0.3.5', assets: [{ name: 'hongguo-tv-0.3.5.apk' }] },
    { tag_name: 'phone-v0.1.2', name: '手机端 v0.1.2' },
    { tag_name: 'phone-v0.2.0', name: '手机端草稿', draft: true },
    { tag_name: 'tablet-v0.1.3', name: '平板端 v0.1.3' },
    { tag_name: 'nas-v1.0.3', name: 'NAS v1.0.3' },
  ];
  assert.equal(pickLatestRelease(releases, 'tv').tag_name, 'tv-v0.3.5');
  assert.equal(pickLatestRelease(releases, 'phone').tag_name, 'phone-v0.1.2');
  assert.equal(pickLatestRelease(releases, 'tablet').tag_name, 'tablet-v0.1.3');
  assert.equal(pickLatestRelease(releases.filter(item => item.tag_name !== 'tv-v0.3.5'), 'tv').tag_name, 'v0.3.4');
});

test('fetchDownloadInfo 优先使用 Release 里的 APK 资产地址', async () => {
  const info = await fetchDownloadInfo(async (url) => {
    assert.equal(url, GITHUB_RELEASES_API);
    return {
      ok: true,
      json: async () => [
        {
          tag_name: 'v0.3.4',
          name: '红果 TV v0.3.4',
          html_url: 'https://github.com/bxwjn521/hongguo/releases/tag/v0.3.4',
          published_at: '2026-12-28T20:13:11Z',
          assets: [{
            name: 'hongguo-tv-0.3.4.apk',
            browser_download_url: 'https://github.com/bxwjn521/hongguo/releases/download/v0.3.4/hongguo-tv-0.3.4.apk',
          }, { name: 'latest.json', browser_download_url: 'https://github.com/bxwjn521/hongguo/releases/download/v0.3.4/latest.json' }],
        },
        { tag_name: 'phone-v0.1.2', name: '红果手机端 v0.1.2' },
      ],
    };
  });
  const tv = info.platforms.find(item => item.id === 'tv');
  assert.equal(tv.available, true);
  assert.equal(tv.version, '0.3.4');
  assert.equal(tv.downloadUrl, 'https://github.com/bxwjn521/hongguo/releases/download/v0.3.4/hongguo-tv-0.3.4.apk');
  const phone = info.platforms.find(item => item.id === 'phone');
  assert.equal(phone.available, true);
  assert.equal(phone.downloadUrl, 'https://github.com/bxwjn521/hongguo/releases/download/phone-v0.1.2/hongguo-phone-0.1.2.apk');
  const tablet = info.platforms.find(item => item.id === 'tablet');
  assert.equal(tablet.available, false);
  assert.equal(tablet.downloadUrl, RELEASE_PAGE_URL);
});

test('GitHub API 限流时从 Atom 回退并按约定拼下载地址', async () => {
  const atom = `<feed>
    <entry><title>红果 TV v0.3.4</title><link rel="alternate" href="https://github.com/bxwjn521/hongguo/releases/tag/v0.3.4"/></entry>
    <entry><title>红果平板端 v0.1.3</title><link rel="alternate" href="https://github.com/bxwjn521/hongguo/releases/tag/tablet-v0.1.3"/></entry>
  </feed>`;
  const info = await fetchDownloadInfo(async (url) => {
    if (url === GITHUB_RELEASES_API) return { ok: false, status: 403 };
    assert.equal(url, RELEASES_ATOM_URL);
    return { ok: true, text: async () => atom };
  });
  const tv = info.platforms.find(item => item.id === 'tv');
  const tablet = info.platforms.find(item => item.id === 'tablet');
  assert.equal(tv.version, '0.3.4');
  assert.equal(tv.downloadUrl, 'https://github.com/bxwjn521/hongguo/releases/download/v0.3.4/hongguo-tv-0.3.4.apk');
  assert.equal(tablet.version, '0.1.3');
  assert.equal(tablet.downloadUrl, 'https://github.com/bxwjn521/hongguo/releases/download/tablet-v0.1.3/hongguo-tablet-0.1.3.apk');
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
