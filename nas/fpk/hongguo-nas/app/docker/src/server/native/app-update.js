// SPDX-License-Identifier: GPL-3.0-only
// 应用更新检查：对比 GitHub Releases 中 NAS 端的最新版本与本地 package.json 版本。
// 仅提供版本信息供用户手工下载决策，不代为下载或安装。
// 解析逻辑为纯函数独立导出，便于单测；GitHub 请求封装为可注入 fetch 实现。
const REPO_SLUG = 'bxwjn521/hongguo';
const GITHUB_RELEASES_API = `https://api.github.com/repos/${REPO_SLUG}/releases?per_page=100`;
const RELEASES_ATOM_URL = `https://github.com/${REPO_SLUG}/releases.atom`;
const RELEASE_PAGE_URL = `https://github.com/${REPO_SLUG}/releases`;
// 单仓库内 NAS 端发布 tag 统一使用 nas-vX.Y.Z，与 TV 端 tv-vX.Y.Z 区分。
const NAS_RELEASE_TAG_RE = /^nas-v\d+\.\d+\.\d+/i;
const FETCH_TIMEOUT_MS = 10 * 1000;

// 从 "v1.2.3" / "nas-v1.2.3" / "1.2.3-rc.1" 等字符串中提取三段数字版本，无法解析返回 null
function normalizeVersion(value) {
  const match = /^(?:[a-z]+-)?v?(\d+)\.(\d+)\.(\d+)/i.exec(String(value || '').trim());
  if (!match) return null;
  return [Number(match[1]), Number(match[2]), Number(match[3])];
}

// 语义化版本三段比较：a > b 返回 1，a < b 返回 -1，相等或无法比较返回 0
function compareVersions(a, b) {
  const sa = normalizeVersion(a);
  const sb = normalizeVersion(b);
  if (!sa || !sb) return 0;
  for (let i = 0; i < 3; i++) {
    if (sa[i] !== sb[i]) return sa[i] > sb[i] ? 1 : -1;
  }
  return 0;
}

// 从 Releases 列表中挑选包含 NAS 服务端资产的最新正式发布（兼容分端与合并 Release）。
function pickLatestNasRelease(payloads) {
  if (!Array.isArray(payloads)) return null;
  return payloads.find(item => {
    if (!item || typeof item !== 'object' || item.draft || item.prerelease) return false;
    const tag = typeof item.tag_name === 'string' ? item.tag_name.trim() : '';
    if (NAS_RELEASE_TAG_RE.test(tag)) return true;
    const assets = Array.isArray(item.assets) ? item.assets : [];
    if (assets.some(asset => /NAS服务端/i.test(String(asset?.name || '')) || /^hongguo-nas-(?:server|core)-/i.test(String(asset?.name || '')))) return true;
    if (!assets.length) {
      const name = typeof item.name === 'string' ? item.name.trim() : '';
      if (/多端/i.test(name) || /NAS服务端/i.test(name)) return true;
    }
    return false;
  }) || null;
}

function findNasVersion(payload) {
  const assets = Array.isArray(payload?.assets) ? payload.assets : [];
  for (const asset of assets) {
    const name = String(asset?.name || '').trim();
    if (!/NAS服务端/i.test(name) && !/^hongguo-nas-(?:server|core)-/i.test(name)) continue;
    const match = /v?(\d+\.\d+\.\d+)/i.exec(name);
    if (match) return match[1];
  }
  const name = typeof payload?.name === 'string' ? payload.name.trim() : '';
  const nameMatch = /NAS服务端\s*v?(\d+\.\d+\.\d+)/i.exec(name);
  if (nameMatch) return nameMatch[1];
  const tag = typeof payload?.tag_name === 'string' ? payload.tag_name.trim() : '';
  const tagVersion = normalizeVersion(tag);
  return tagVersion ? tagVersion.join('.') : '';
}

// 把 GitHub releases 响应裁剪为前端所需的版本信息
function parseLatestRelease(payload, currentVersion) {
  const tag = typeof payload?.tag_name === 'string' ? payload.tag_name.trim() : '';
  const latest = findNasVersion(payload);
  if (!latest) throw new Error('Release 响应缺少有效版本号');
  return {
    latest,
    tag,
    hasUpdate: compareVersions(latest, currentVersion) > 0,
    releaseUrl: typeof payload?.html_url === 'string' && payload.html_url ? payload.html_url : RELEASE_PAGE_URL,
    publishedAt: typeof payload?.published_at === 'string' ? payload.published_at : null,
  };
}

function decodeXmlEntities(value) {
  return String(value || '')
    .replace(/&amp;/g, '&')
    .replace(/&lt;/g, '<')
    .replace(/&gt;/g, '>')
    .replace(/&quot;/g, '"')
    .replace(/&#39;|&apos;/g, "'");
}

// 解析 GitHub Releases Atom 订阅，API 限流时作为无配额兜底。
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

// 请求 GitHub Releases 列表，挑选 NAS 端最新发布（GitHub API 要求携带 User-Agent）
async function fetchLatestRelease(fetchImpl = fetch, currentVersion = '') {
  if (typeof fetchImpl !== 'function') throw Object.assign(new Error('当前运行环境不支持 fetch'), { code: 'UPDATE_CHECK_FAILED' });
  let releases = null;
  let apiError = null;
  try {
    const response = await fetchImpl(GITHUB_RELEASES_API, {
      headers: {
        'User-Agent': 'hongguo-player-update-check',
        Accept: 'application/vnd.github+json',
      },
      signal: AbortSignal.timeout(FETCH_TIMEOUT_MS),
    });
    if (response.ok) {
      const payload = await response.json();
      if (Array.isArray(payload)) releases = payload;
    } else {
      apiError = Object.assign(new Error(`GitHub Releases 请求失败（HTTP ${response.status}）`), { code: 'UPDATE_CHECK_FAILED' });
    }
  } catch (error) {
    apiError = error;
  }
  if (!Array.isArray(releases)) {
    try {
      const response = await fetchImpl(RELEASES_ATOM_URL, {
        headers: { 'User-Agent': 'hongguo-player-update-check' },
        signal: AbortSignal.timeout(FETCH_TIMEOUT_MS),
      });
      if (!response.ok) throw Object.assign(new Error(`GitHub Releases 请求失败（HTTP ${response.status}）`), { code: 'UPDATE_CHECK_FAILED' });
      releases = parseReleasesAtom(await response.text());
    } catch (atomError) {
      throw apiError || atomError;
    }
  }
  const latest = pickLatestNasRelease(releases);
  if (latest) return latest;
  // 单仓库刚完成迁移、尚未发布首个 nas-vX.Y.Z Release 时，按当前版本返回无更新，避免检查更新报错。
  const fallbackVersion = String(currentVersion || '').trim().replace(/^v/i, '') || '0.0.0';
  return {
    tag_name: `nas-v${fallbackVersion}`,
    html_url: RELEASE_PAGE_URL,
    published_at: null,
    no_published_release: true,
  };
}

module.exports = {
  REPO_SLUG,
  GITHUB_RELEASES_API,
  RELEASES_ATOM_URL,
  RELEASE_PAGE_URL,
  NAS_RELEASE_TAG_RE,
  normalizeVersion,
  compareVersions,
  parseLatestRelease,
  pickLatestNasRelease,
  parseReleasesAtom,
  fetchLatestRelease,
};
