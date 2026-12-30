// SPDX-License-Identifier: GPL-3.0-only
// 软件下载：网页端下载信息以仓库根目录的 downloads.json 为准（静态文件读取，
// 不受 GitHub API 限流影响）；读取失败时使用本地磁盘缓存，最后兜底回退到
// Releases API / Atom 解析（兼容历史发布）。同时生成固定下载地址的二维码 SVG。
const fs = require('node:fs');
const path = require('node:path');
const QRCode = require('./qrcode');
const QRErrorCorrectLevel = require('./qrcode/QRErrorCorrectLevel');

const REPO_SLUG = 'bxwjn521/hongguo';
const REPO_URL = `https://github.com/${REPO_SLUG}`;
const GITHUB_RELEASES_API = `https://api.github.com/repos/${REPO_SLUG}/releases?per_page=100`;
const RELEASES_ATOM_URL = `${REPO_URL}/releases.atom`;
const RELEASE_PAGE_URL = `${REPO_URL}/releases`;
const FETCH_TIMEOUT_MS = 10 * 1000;
const DOWNLOADS_MANIFEST_PATH = 'downloads.json';
const DOWNLOADS_MANIFEST_URLS = Object.freeze([
  `https://raw.githubusercontent.com/${REPO_SLUG}/main/${DOWNLOADS_MANIFEST_PATH}`,
  `https://cdn.jsdelivr.net/gh/${REPO_SLUG}@main/${DOWNLOADS_MANIFEST_PATH}`,
  `https://fastly.jsdelivr.net/gh/${REPO_SLUG}@main/${DOWNLOADS_MANIFEST_PATH}`,
]);
const DATA_DIR = process.env.HONGGUO_DATA_DIR || path.join(__dirname, '../../data');
const DEFAULT_CACHE_FILE = path.join(DATA_DIR, 'downloads-cache.json');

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

async function fetchDownloadInfoFromReleases(fetchImpl = fetch) {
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

function entryFromManifest(platform, rawPlatforms) {
  const entry = rawPlatforms && typeof rawPlatforms === 'object' ? rawPlatforms[platform.id] : null;
  if (!entry || typeof entry !== 'object') return unavailableEntry(platform);
  const version = parseVersion(entry.version) || parseVersion(entry.tag);
  const apkUrl = String(entry.apkUrl || '').trim();
  const tag = String(entry.tag || '').trim();
  if (!version || !apkUrl.startsWith('https://') || !tag) return unavailableEntry(platform);
  return {
    id: platform.id,
    label: platform.label,
    available: true,
    version: version.text,
    versionCode: Number(entry.versionCode) || 0,
    tag,
    apkName: String(entry.apkName || '').trim(),
    downloadUrl: apkUrl,
    releaseUrl: `${REPO_URL}/releases/tag/${encodeURIComponent(tag)}`,
    publishedAt: typeof entry.publishedAt === 'string' && entry.publishedAt ? entry.publishedAt : null,
    sha256: String(entry.sha256 || '').trim(),
    notes: typeof entry.notes === 'string' ? entry.notes : '',
  };
}

function manifestHasAnyPlatform(manifest) {
  if (!manifest || typeof manifest !== 'object' || !manifest.platforms || typeof manifest.platforms !== 'object') return false;
  return PLATFORMS.some(platform => {
    const entry = manifest.platforms[platform.id];
    if (!entry || typeof entry !== 'object') return false;
    return Boolean(parseVersion(entry.version) && String(entry.apkUrl || '').trim().startsWith('https://') && String(entry.tag || '').trim());
  });
}

function downloadInfoFromManifest(manifest, source = 'manifest') {
  const rawPlatforms = manifest && typeof manifest === 'object' && manifest.platforms && typeof manifest.platforms === 'object'
    ? manifest.platforms
    : {};
  return {
    success: true,
    source,
    repo: REPO_URL,
    releasesUrl: RELEASE_PAGE_URL,
    updatedAt: typeof manifest?.updatedAt === 'string' ? manifest.updatedAt : null,
    platforms: PLATFORMS.map(platform => entryFromManifest(platform, rawPlatforms)),
  };
}

async function fetchDownloadsManifest(fetchImpl) {
  let lastError = null;
  for (const url of DOWNLOADS_MANIFEST_URLS) {
    try {
      const response = await fetchImpl(`${url}?t=${Date.now()}`, {
        headers: { 'User-Agent': 'hongguo-player-downloads', Accept: 'application/json', 'Cache-Control': 'no-cache' },
        signal: AbortSignal.timeout(FETCH_TIMEOUT_MS),
      });
      if (!response || !response.ok) throw new Error(`下载清单请求失败（HTTP ${response?.status || 0}）`);
      const manifest = JSON.parse(await readResponseText(response));
      if (!manifestHasAnyPlatform(manifest)) throw new Error('下载清单内容无效');
      return manifest;
    } catch (error) {
      lastError = error;
    }
  }
  throw lastError || new Error('下载清单读取失败');
}

function readCachedManifest(cacheFile) {
  try {
    const manifest = JSON.parse(fs.readFileSync(cacheFile, 'utf8'));
    return manifestHasAnyPlatform(manifest) ? manifest : null;
  } catch {
    return null;
  }
}

function writeCachedManifest(cacheFile, manifest) {
  try {
    fs.mkdirSync(path.dirname(cacheFile), { recursive: true });
    const temp = `${cacheFile}.${process.pid}.tmp`;
    fs.writeFileSync(temp, JSON.stringify(manifest, null, 2) + '\n', 'utf8');
    fs.renameSync(temp, cacheFile);
  } catch {}
}

/**
 * 获取三端最新下载信息：优先读取 downloads.json（raw + jsDelivr 镜像），
 * 失败时使用本地缓存，最后兜底回退到旧的 GitHub Releases 解析逻辑。
 */
async function fetchDownloadInfo(fetchImpl = fetch, options = {}) {
  if (typeof fetchImpl !== 'function') throw new Error('当前运行环境不支持 fetch');
  const cacheFile = typeof options?.cacheFile === 'string' && options.cacheFile ? options.cacheFile : DEFAULT_CACHE_FILE;
  try {
    const manifest = await fetchDownloadsManifest(fetchImpl);
    writeCachedManifest(cacheFile, manifest);
    return downloadInfoFromManifest(manifest, 'manifest');
  } catch (manifestError) {
    const warning = String(manifestError?.message || manifestError || '下载清单读取失败');
    const cached = readCachedManifest(cacheFile);
    if (cached) return { ...downloadInfoFromManifest(cached, 'cache'), warning };
    const legacy = await fetchDownloadInfoFromReleases(fetchImpl);
    return { ...legacy, source: 'releases', warning };
  }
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
  DOWNLOADS_MANIFEST_PATH,
  DOWNLOADS_MANIFEST_URLS,
  DEFAULT_CACHE_FILE,
  PLATFORMS,
  parseVersion,
  parseReleasesAtom,
  assetMatchesPlatform,
  pickLatestPlatformAsset,
  fetchReleases,
  fetchDownloadsManifest,
  downloadInfoFromManifest,
  fetchDownloadInfoFromReleases,
  fetchDownloadInfo,
  stableDownloadPath,
  renderQrSvg,
};
