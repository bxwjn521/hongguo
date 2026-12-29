// SPDX-License-Identifier: GPL-3.0-only
// 软件下载：从单仓库 Releases 中挑选 TV / 手机 / 平板三端各自的最新正式版，
// 返回下载地址与对应二维码 SVG，供网页端设置菜单展示。
// 兼容合并 Release（资产名带中文端标记）与早期分端 Release。
const QRCode = require('./qrcode');
const QRErrorCorrectLevel = require('./qrcode/QRErrorCorrectLevel');

const REPO_SLUG = 'bxwjn521/hongguo';
const REPO_URL = `https://github.com/${REPO_SLUG}`;
const GITHUB_RELEASES_API = `https://api.github.com/repos/${REPO_SLUG}/releases?per_page=100`;
const RELEASES_ATOM_URL = `${REPO_URL}/releases.atom`;
const RELEASE_PAGE_URL = `${REPO_URL}/releases`;
const FETCH_TIMEOUT_MS = 10 * 1000;

const PLATFORMS = [
  { id: 'tv', label: 'TV端', manifestName: 'Hongguo-TV-update.json' },
  { id: 'phone', label: '手机端', manifestName: 'Hongguo-Phone-update.json' },
  { id: 'tablet', label: '平板端', manifestName: 'Hongguo-Tablet-update.json' },
];

function parseVersion(value) {
  const match = /v?(\d+)\.(\d+)\.(\d+)/i.exec(String(value || '').trim());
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

function assetMatchesPlatform(name, platformId) {
  const value = String(name || '').trim();
  if (!value) return false;
  if (platformId === 'tv') return /TV端/i.test(value) || /^hongguo-tv-/i.test(value);
  if (platformId === 'phone') return value.includes('手机端') || value.toLowerCase().includes('phone');
  if (platformId === 'tablet') return value.includes('平板端') || value.toLowerCase().includes('tablet');
  return false;
}

function isCandidateRelease(release) {
  if (!release || typeof release !== 'object' || release.draft || release.prerelease) return false;
  return true;
}

function pickLatestPlatformAsset(releases, platformId) {
  if (!Array.isArray(releases)) return null;
  let best = null;
  for (const release of releases) {
    if (!isCandidateRelease(release)) continue;
    const assets = Array.isArray(release.assets) ? release.assets : [];
    for (const asset of assets) {
      const name = String(asset?.name || '').trim();
      if (!/\.apk$/i.test(name)) continue;
      if (!assetMatchesPlatform(name, platformId)) continue;
      const url = String(asset?.browser_download_url || '').trim();
      if (!url) continue;
      const version = parseVersion(name) || parseVersion(release.tag_name);
      if (!version) continue;
      if (!best || compareParts(version.parts, best.version.parts) > 0) {
        best = { release, asset, name, url, version };
      }
    }
  }
  return best;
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

async function readResponseText(response) {
  if (typeof response.text === 'function') return response.text();
  if (typeof response.json === 'function') return JSON.stringify(await response.json());
  return '';
}

async function fetchManifestEntry(fetchImpl, tag, platform, release) {
  const names = [platform.manifestName];
  if (platform.id === 'tv') names.push('latest.json');
  for (const name of names) {
    const url = `${REPO_URL}/releases/download/${encodeURIComponent(tag)}/${encodeURIComponent(name)}`;
    try {
      const response = await fetchImpl(`${url}?t=${Date.now()}`, {
        headers: { 'User-Agent': 'hongguo-player-downloads' },
        signal: AbortSignal.timeout(FETCH_TIMEOUT_MS),
      });
      if (!response.ok) continue;
      let json;
      try { json = JSON.parse(await readResponseText(response)); } catch { continue; }
      const versionText = String(json?.version || '').trim() || String(parseVersion(tag)?.text || '');
      const version = parseVersion(versionText);
      const apkUrl = String(json?.apkUrl || '').trim();
      if (!version || !apkUrl.startsWith('https://')) continue;
      const releaseUrl = typeof release?.html_url === 'string' && release.html_url
        ? release.html_url
        : `${REPO_URL}/releases/tag/${encodeURIComponent(tag)}`;
      return {
        id: platform.id,
        label: platform.label,
        available: true,
        version: version.text,
        tag,
        downloadUrl: apkUrl,
        releaseUrl,
        publishedAt: typeof release?.published_at === 'string' ? release.published_at : null,
      };
    } catch {}
  }
  return null;
}

function unavailableEntry(platform) {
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

function entryFromPlatformAsset(platform, picked) {
  const release = picked.release;
  const tag = String(release?.tag_name || '').trim();
  const releaseUrl = typeof release?.html_url === 'string' && release.html_url
    ? release.html_url
    : `${REPO_URL}/releases/tag/${encodeURIComponent(tag)}`;
  return {
    id: platform.id,
    label: platform.label,
    available: true,
    version: picked.version.text,
    tag,
    downloadUrl: picked.url,
    releaseUrl,
    publishedAt: typeof release?.published_at === 'string' ? release.published_at : null,
  };
}

async function fetchDownloadInfo(fetchImpl = fetch) {
  const releases = await fetchReleases(fetchImpl);
  const hasAssets = releases.some(release => isCandidateRelease(release) && Array.isArray(release.assets) && release.assets.length > 0);
  const platforms = [];
  if (hasAssets) {
    for (const platform of PLATFORMS) {
      const picked = pickLatestPlatformAsset(releases, platform.id);
      platforms.push(picked ? entryFromPlatformAsset(platform, picked) : unavailableEntry(platform));
    }
  } else {
    // GitHub API 限流走 Atom 时没有资产列表，按 Release 顺序读取各端更新清单。
    const candidates = releases.filter(isCandidateRelease).slice(0, 20);
    for (const platform of PLATFORMS) {
      let found = null;
      for (const release of candidates) {
        const tag = String(release?.tag_name || '').trim();
        if (!tag) continue;
        const entry = await fetchManifestEntry(fetchImpl, tag, platform, release);
        if (entry) {
          found = entry;
          break;
        }
      }
      platforms.push(found || unavailableEntry(platform));
    }
  }
  return {
    success: true,
    repo: REPO_URL,
    releasesUrl: RELEASE_PAGE_URL,
    platforms,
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
  assetMatchesPlatform,
  pickLatestPlatformAsset,
  fetchReleases,
  fetchDownloadInfo,
  stableDownloadPath,
  renderQrSvg,
};
