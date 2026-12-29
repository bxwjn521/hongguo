// SPDX-License-Identifier: GPL-3.0-only
// 软件下载：从单仓库 Releases 中挑选 TV / 手机 / 平板三端各自的最新正式版，
// 返回下载地址与对应二维码 SVG，供网页端设置菜单展示。
const QRCode = require('./qrcode');
const QRErrorCorrectLevel = require('./qrcode/QRErrorCorrectLevel');

const REPO_SLUG = 'bxwjn521/hongguo';
const REPO_URL = `https://github.com/${REPO_SLUG}`;
const GITHUB_RELEASES_API = `https://api.github.com/repos/${REPO_SLUG}/releases?per_page=100`;
const RELEASES_ATOM_URL = `${REPO_URL}/releases.atom`;
const RELEASE_PAGE_URL = `${REPO_URL}/releases`;
const FETCH_TIMEOUT_MS = 10 * 1000;

const PLATFORMS = [
  { id: 'tv', label: 'TV端', apkPrefix: 'hongguo-tv-' },
  { id: 'phone', label: '手机端', apkPrefix: 'hongguo-phone-' },
  { id: 'tablet', label: '平板端', apkPrefix: 'hongguo-tablet-' },
];

function parseVersion(value) {
  const match = /^(?:[a-z]+-)?v?(\d+)\.(\d+)\.(\d+)/i.exec(String(value || '').trim());
  if (!match) return null;
  const parts = [Number(match[1]), Number(match[2]), Number(match[3])];
  return { text: parts.join('.'), parts };
}

function compareParts(a, b) {
  for (let i = 0; i < 3; i++) {
    if (a[i] !== b[i]) return a[i] > b[i] ? 1 : -1;
  }
  return 0;
}

function isTvRelease(release) {
  const tag = String(release?.tag_name || '').trim();
  if (/^tv-v\d/i.test(tag)) return true;
  // 兼容单仓库早期 TV 发布：tag 为 vX.Y.Z，标题/资产为红果 TV。
  if (!/^v\d/i.test(tag)) return false;
  const name = String(release?.name || '').trim();
  if (/^红果\s*TV/i.test(name)) return true;
  const assets = Array.isArray(release?.assets) ? release.assets : [];
  return assets.some(asset => /^hongguo-tv-.*\.apk$/i.test(String(asset?.name || '').trim()));
}

function matchesPlatform(release, platformId) {
  if (!release || typeof release !== 'object' || release.draft || release.prerelease) return false;
  const tag = String(release.tag_name || '').trim();
  if (platformId === 'tv') return isTvRelease(release);
  if (platformId === 'phone') return /^phone-v\d/i.test(tag);
  if (platformId === 'tablet') return /^tablet-v\d/i.test(tag);
  return false;
}

function pickLatestRelease(releases, platformId) {
  if (!Array.isArray(releases)) return null;
  let best = null;
  let bestParts = null;
  for (const release of releases) {
    if (!matchesPlatform(release, platformId)) continue;
    const version = parseVersion(release.tag_name);
    if (!version) continue;
    if (!best || compareParts(version.parts, bestParts) > 0) {
      best = release;
      bestParts = version.parts;
    }
  }
  return best;
}

function findDownloadUrl(release, platform) {
  const tag = String(release?.tag_name || '').trim();
  const assets = Array.isArray(release?.assets) ? release.assets : [];
  for (const asset of assets) {
    const name = String(asset?.name || '').trim();
    if (!/\.apk$/i.test(name)) continue;
    const matched = platform.id === 'tv'
      ? /^hongguo-tv-/i.test(name)
      : name.toLowerCase().includes(platform.id);
    if (!matched) continue;
    const url = String(asset?.browser_download_url || '').trim();
    if (url) return url;
  }
  const version = parseVersion(tag);
  if (!tag || !version) return RELEASE_PAGE_URL;
  return `${REPO_URL}/releases/download/${encodeURIComponent(tag)}/${platform.apkPrefix}${version.text}.apk`;
}

function decodeXmlEntities(value) {
  return String(value || '')
    .replace(/&amp;/g, '&')
    .replace(/&lt;/g, '<')
    .replace(/&gt;/g, '>')
    .replace(/&quot;/g, '"')
    .replace(/&#39;|&apos;/g, "'");
}

function parseReleasesAtom(xml) {
  const entries = [];
  const entryRe = /<entry>([\s\S]*?)<\/entry>/g;
  let match;
  while ((match = entryRe.exec(String(xml || ''))) !== null) {
    const block = match[1];
    const hrefMatch = /<link[^>]+href="([^"]+)"/.exec(block);
    if (!hrefMatch) continue;
    const htmlUrl = decodeXmlEntities(hrefMatch[1]);
    const tagMatch = /\/releases\/tag\/([^/?#]+)/.exec(htmlUrl);
    if (!tagMatch) continue;
    let tag = tagMatch[1];
    try { tag = decodeURIComponent(tag); } catch {}
    const titleMatch = /<title>([\s\S]*?)<\/title>/.exec(block);
    const updatedMatch = /<updated>([^<]+)<\/updated>/.exec(block);
    entries.push({
      tag_name: tag,
      name: titleMatch ? decodeXmlEntities(titleMatch[1]).trim() : '',
      html_url: htmlUrl,
      published_at: updatedMatch ? updatedMatch[1].trim() : null,
    });
  }
  return entries;
}

async function fetchReleases(fetchImpl = fetch) {
  if (typeof fetchImpl !== 'function') throw new Error('当前运行环境不支持 fetch');
  let apiError = null;
  try {
    const response = await fetchImpl(GITHUB_RELEASES_API, {
      headers: {
        'User-Agent': 'hongguo-player-downloads',
        Accept: 'application/vnd.github+json',
      },
      signal: AbortSignal.timeout(FETCH_TIMEOUT_MS),
    });
    if (response.ok) {
      const payload = await response.json();
      if (Array.isArray(payload)) return payload;
    } else {
      apiError = new Error(`GitHub Releases 请求失败（HTTP ${response.status}）`);
    }
  } catch (error) {
    apiError = error;
  }
  try {
    const response = await fetchImpl(RELEASES_ATOM_URL, {
      headers: { 'User-Agent': 'hongguo-player-downloads' },
      signal: AbortSignal.timeout(FETCH_TIMEOUT_MS),
    });
    if (!response.ok) throw new Error(`GitHub Releases 请求失败（HTTP ${response.status}）`);
    return parseReleasesAtom(await response.text());
  } catch (atomError) {
    throw apiError || atomError;
  }
}

function buildPlatformEntry(platform, release) {
  if (!release) {
    return {
      id: platform.id,
      label: platform.label,
      available: false,
      version: null,
      tag: null,
      downloadUrl: RELEASE_PAGE_URL,
      releaseUrl: RELEASE_PAGE_URL,
      publishedAt: null,
    };
  }
  const version = parseVersion(release.tag_name);
  const tag = String(release.tag_name || '').trim();
  const releaseUrl = typeof release.html_url === 'string' && release.html_url
    ? release.html_url
    : RELEASE_PAGE_URL;
  return {
    id: platform.id,
    label: platform.label,
    available: true,
    version: version ? version.text : tag,
    tag,
    downloadUrl: findDownloadUrl(release, platform),
    releaseUrl,
    publishedAt: typeof release.published_at === 'string' ? release.published_at : null,
  };
}

async function fetchDownloadInfo(fetchImpl = fetch) {
  const releases = await fetchReleases(fetchImpl);
  return {
    success: true,
    repo: REPO_URL,
    releasesUrl: RELEASE_PAGE_URL,
    platforms: PLATFORMS.map(platform => buildPlatformEntry(platform, pickLatestRelease(releases, platform.id))),
  };
}

function stableDownloadPath(platformId) {
  const id = String(platformId || '').trim().toLowerCase();
  if (!PLATFORMS.some(platform => platform.id === id)) return '';
  return `/api/download/${id}`;
}

function renderQrSvg(text, options = {}) {
  const value = String(text || '');
  if (!value) throw new Error('二维码内容为空');
  const qr = new QRCode(-1, QRErrorCorrectLevel.M);
  qr.addData(value);
  qr.make();
  const count = qr.getModuleCount();
  const margin = Math.max(0, Math.min(8, Number.isFinite(Number(options.margin)) ? Math.floor(Number(options.margin)) : 4));
  const size = count + margin * 2;
  let path = '';
  for (let row = 0; row < count; row++) {
    for (let col = 0; col < count; col++) {
      if (qr.isDark(row, col)) path += `M${col + margin} ${row + margin}h1v1h-1z`;
    }
  }
  return `<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 ${size} ${size}" shape-rendering="crispEdges" role="img" aria-label="下载二维码"><rect width="${size}" height="${size}" fill="#ffffff"/><path d="${path}" fill="#000000"/></svg>`;
}

module.exports = {
  REPO_SLUG,
  REPO_URL,
  GITHUB_RELEASES_API,
  RELEASES_ATOM_URL,
  RELEASE_PAGE_URL,
  PLATFORMS,
  parseVersion,
  parseReleasesAtom,
  matchesPlatform,
  pickLatestRelease,
  findDownloadUrl,
  fetchReleases,
  fetchDownloadInfo,
  stableDownloadPath,
  renderQrSvg,
};
