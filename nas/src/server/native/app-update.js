// SPDX-License-Identifier: GPL-3.0-only
// 应用更新检查：对比 GitHub Releases 中 NAS 端的最新版本与本地 package.json 版本。
// 仅提供版本信息供用户手工下载决策，不代为下载或安装。
// 解析逻辑为纯函数独立导出，便于单测；GitHub 请求封装为可注入 fetch 实现。
const REPO_SLUG = 'bxwjn521/hongguo';
const GITHUB_RELEASES_API = `https://api.github.com/repos/${REPO_SLUG}/releases?per_page=100`;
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

// 从混合了 TV / NAS / 手机端的 Releases 列表中挑选最新的 NAS 端正式发布。
function pickLatestNasRelease(payloads) {
  if (!Array.isArray(payloads)) return null;
  return payloads.find(item => {
    if (!item || typeof item !== 'object' || item.draft) return false;
    const tag = typeof item.tag_name === 'string' ? item.tag_name.trim() : '';
    return NAS_RELEASE_TAG_RE.test(tag);
  }) || null;
}

// 把 GitHub releases 响应裁剪为前端所需的版本信息
function parseLatestRelease(payload, currentVersion) {
  const tag = typeof payload?.tag_name === 'string' ? payload.tag_name.trim() : '';
  if (!normalizeVersion(tag)) throw new Error('Release 响应缺少有效版本号');
  return {
    latest: tag.replace(/^(?:nas-)?v/i, ''),
    tag,
    hasUpdate: compareVersions(tag, currentVersion) > 0,
    releaseUrl: typeof payload?.html_url === 'string' && payload.html_url ? payload.html_url : RELEASE_PAGE_URL,
    publishedAt: typeof payload?.published_at === 'string' ? payload.published_at : null,
  };
}

// 请求 GitHub Releases 列表，挑选 NAS 端最新发布（GitHub API 要求携带 User-Agent）
async function fetchLatestRelease(fetchImpl = fetch, currentVersion = '') {
  if (typeof fetchImpl !== 'function') throw Object.assign(new Error('当前运行环境不支持 fetch'), { code: 'UPDATE_CHECK_FAILED' });
  const response = await fetchImpl(GITHUB_RELEASES_API, {
    headers: {
      'User-Agent': 'hongguo-player-update-check',
      Accept: 'application/vnd.github+json',
    },
    signal: AbortSignal.timeout(FETCH_TIMEOUT_MS),
  });
  if (!response.ok) {
    throw Object.assign(new Error(`GitHub Releases 请求失败（HTTP ${response.status}）`), { code: 'UPDATE_CHECK_FAILED' });
  }
  const releases = await response.json();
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
  RELEASE_PAGE_URL,
  NAS_RELEASE_TAG_RE,
  normalizeVersion,
  compareVersions,
  parseLatestRelease,
  pickLatestNasRelease,
  fetchLatestRelease,
};
