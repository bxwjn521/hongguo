// SPDX-License-Identifier: GPL-3.0-only
'use strict';

/**
 * 红果短剧 NAS 免安装在线更新：
 * - 从我们自己的 GitHub 仓库 Releases 下载 latest.json + latest.json.sig（Ed25519 验签）
 * - 校验更新包 SHA256 后安全解压，仅替换应用代码（src/、package.json，可选 VERSION）
 * - 由 bootstrap.js 负责重启子进程、健康检查和失败自动回滚
 * - 数据目录 /data 完全不动
 */
const fs = require('node:fs');
const path = require('node:path');
const crypto = require('node:crypto');
const { spawnSync } = require('node:child_process');

const { GITHUB_RELEASES_API, RELEASES_ATOM_URL, pickLatestNasRelease, parseReleasesAtom } = require('./app-update');
const REPO_SLUG = 'bxwjn521/hongguo';
const PROJECT_ID = 'hongguo';
const UPDATE_PUBKEY_HEX = '9e26820705368d668f876c17ece9805cf8276ddbb84312e49c252e6fb0ea011b';
const ALLOWED_HOSTS = new Set([
  'github.com',
  'objects.githubusercontent.com',
  'release-assets.githubusercontent.com',
  'github-releases.githubusercontent.com',
]);
const MAX_MANIFEST_BYTES = 1024 * 1024;
const MAX_CORE_BYTES = 128 * 1024 * 1024;
const REPLACE_DIRS = ['src'];
const REPLACE_FILES = ['package.json', 'VERSION'];
const ACTIVE_STATES = new Set(['checking', 'downloading', 'verifying', 'extracting', 'installing', 'restarting', 'healthcheck']);
const EXIT_FOR_RESTART = 75;

const APP_ROOT = path.resolve(process.env.HONGGUO_APP_ROOT || path.join(__dirname, '../../..'));
const DATA_DIR = process.env.HONGGUO_DATA_DIR || path.join(APP_ROOT, 'data');
const UPDATE_DIR = path.join(DATA_DIR, 'app-update');
const STATUS_FILE = path.join(UPDATE_DIR, 'status.json');
const PENDING_FILE = path.join(UPDATE_DIR, 'pending.json');
const BACKUP_DIR = path.join(UPDATE_DIR, 'backup');
const TMP_DIR = path.join(UPDATE_DIR, 'tmp');

function normalizeVersion(value) {
  const match = /^v?(\d+)\.(\d+)\.(\d+)/.exec(String(value || '').trim());
  if (!match) return null;
  return [Number(match[1]), Number(match[2]), Number(match[3])];
}
function compareVersions(a, b) {
  const sa = normalizeVersion(a), sb = normalizeVersion(b);
  if (!sa || !sb) return 0;
  for (let i = 0; i < 3; i += 1) {
    if (sa[i] !== sb[i]) return sa[i] > sb[i] ? 1 : -1;
  }
  return 0;
}
function getCurrentVersion() {
  try {
    const pkg = JSON.parse(fs.readFileSync(path.join(APP_ROOT, 'package.json'), 'utf8'));
    if (pkg && typeof pkg.version === 'string' && normalizeVersion(pkg.version)) return pkg.version.replace(/^v/i, '');
  } catch {}
  try {
    const v = fs.readFileSync(path.join(APP_ROOT, 'VERSION'), 'utf8').trim();
    if (normalizeVersion(v)) return v.replace(/^v/i, '');
  } catch {}
  return '0.0.0';
}
function ensureDir(dir) { fs.mkdirSync(dir, { recursive: true }); }
function writeJsonAtomic(file, value) {
  ensureDir(path.dirname(file));
  const temp = `${file}.${process.pid}.${Date.now()}.tmp`;
  fs.writeFileSync(temp, JSON.stringify(value, null, 2), { mode: 0o600 });
  fs.renameSync(temp, file);
}
function readJson(file) {
  try { return JSON.parse(fs.readFileSync(file, 'utf8')); } catch { return null; }
}
function normalizeStatus(raw) {
  const base = {
    success: true,
    state: 'idle',
    active: false,
    progress: 0,
    message: '',
    error: '',
    from_version: '',
    to_version: '',
    started_at: 0,
    updated_at: 0,
    finished_at: 0,
  };
  if (!raw || typeof raw !== 'object') return base;
  const merged = { ...base, ...raw };
  merged.active = ACTIVE_STATES.has(merged.state);
  merged.progress = Math.max(0, Math.min(100, Number(merged.progress) || 0));
  return merged;
}
function readStatus() {
  return normalizeStatus(readJson(STATUS_FILE));
}
function writeStatus(patch = {}) {
  const next = normalizeStatus({ ...readStatus(), ...patch, updated_at: Date.now() });
  writeJsonAtomic(STATUS_FILE, next);
  return next;
}
function statusSnapshot() {
  return { ...readStatus(), current_version: getCurrentVersion() };
}
function readPending() {
  const value = readJson(PENDING_FILE);
  return value && typeof value === 'object' ? value : null;
}
function clearPending() {
  try { fs.unlinkSync(PENDING_FILE); } catch {}
}
function cleanupUpdateTemp() {
  try { fs.rmSync(TMP_DIR, { recursive: true, force: true }); } catch {}
}
function cleanupUpdateBackup() {
  try { fs.rmSync(BACKUP_DIR, { recursive: true, force: true }); } catch {}
}
function writePending(value) {
  writeJsonAtomic(PENDING_FILE, value);
}
function markHealthyIfPending() {
  const pending = readPending();
  if (!pending) return false;
  clearPending();
  writeStatus({
    state: 'success',
    active: false,
    progress: 100,
    message: '更新成功，已重启到新版本',
    error: '',
    from_version: pending.from_version || '',
    to_version: pending.to_version || getCurrentVersion(),
    finished_at: Date.now(),
  });
  cleanupUpdateTemp();
  cleanupUpdateBackup();
  return true;
}
function copyDirRecursive(src, dest) {
  fs.cpSync(src, dest, { recursive: true, force: true, dereference: false });
}
function rollbackFromPending(pending = readPending()) {
  const backup = pending?.backup_dir || BACKUP_DIR;
  if (!fs.existsSync(backup)) throw new Error('找不到旧版本备份，无法回滚');
  for (const rel of REPLACE_DIRS) {
    const saved = path.join(backup, rel);
    if (!fs.existsSync(saved)) continue;
    const target = path.join(APP_ROOT, rel);
    const next = `${target}.rollback-${Date.now()}`;
    copyDirRecursive(saved, next);
    fs.rmSync(target, { recursive: true, force: true });
    fs.renameSync(next, target);
  }
  for (const rel of REPLACE_FILES) {
    const saved = path.join(backup, rel);
    if (!fs.existsSync(saved)) continue;
    const target = path.join(APP_ROOT, rel);
    const next = `${target}.rollback-${Date.now()}`;
    fs.copyFileSync(saved, next);
    fs.renameSync(next, target);
  }
  clearPending();
  cleanupUpdateTemp();
  cleanupUpdateBackup();
  return true;
}
function verifyEd25519(raw, signatureText, pubKeyHex = UPDATE_PUBKEY_HEX) {
  const rawBuffer = Buffer.isBuffer(raw) ? raw : Buffer.from(raw);
  const text = Buffer.isBuffer(signatureText) ? signatureText.toString('utf8') : String(signatureText || '');
  const trimmed = text.trim();
  let sig = null;
  if (/^[0-9a-fA-F]{128}$/.test(trimmed)) sig = Buffer.from(trimmed, 'hex');
  else {
    try { sig = Buffer.from(trimmed, 'base64'); } catch {}
  }
  if (!sig || sig.length !== 64) return false;
  const prefix = Buffer.from('302a300506032b6570032100', 'hex');
  const keyBytes = Buffer.from(pubKeyHex, 'hex');
  if (keyBytes.length !== 32) return false;
  const key = crypto.createPublicKey({ key: Buffer.concat([prefix, keyBytes]), format: 'der', type: 'spki' });
  try { return crypto.verify(null, rawBuffer, key, sig); } catch { return false; }
}
function assertAllowedUrl(value) {
  let url;
  try { url = new URL(value); } catch { throw new Error('更新地址格式无效'); }
  if (url.protocol !== 'https:') throw new Error('更新地址必须使用 HTTPS');
  if (!ALLOWED_HOSTS.has(url.hostname.toLowerCase())) throw new Error(`不允许的更新下载地址: ${url.hostname}`);
  return url;
}
async function downloadBuffer(url, { maxBytes = MAX_MANIFEST_BYTES, timeoutMs = 30000, onProgress = null, fetchImpl = fetch } = {}) {
  assertAllowedUrl(url);
  const response = await fetchImpl(url, {
    redirect: 'follow',
    headers: { 'User-Agent': `hongguo-nas-updater/${getCurrentVersion()}`, 'Cache-Control': 'no-cache' },
    signal: AbortSignal.timeout(timeoutMs),
  });
  if (response.url) assertAllowedUrl(response.url);
  if (!response.ok) throw new Error(`更新下载失败（HTTP ${response.status}）`);
  const contentLength = Number(response.headers?.get?.('content-length')) || 0;
  if (contentLength && contentLength > maxBytes) throw new Error('更新包大小超过允许上限');
  if (response.body && typeof response.body.getReader === 'function') {
    const reader = response.body.getReader();
    const chunks = [];
    let total = 0;
    while (true) {
      const { done, value } = await reader.read();
      if (done) break;
      const chunk = Buffer.from(value);
      total += chunk.length;
      if (total > maxBytes) { try { await reader.cancel(); } catch {} throw new Error('更新包大小超过允许上限'); }
      chunks.push(chunk);
      if (onProgress && contentLength > 0) onProgress(Math.min(99, Math.floor(total * 100 / contentLength)));
    }
    return Buffer.concat(chunks);
  }
  const buffer = Buffer.from(await response.arrayBuffer());
  if (buffer.length > maxBytes) throw new Error('更新包大小超过允许上限');
  return buffer;
}
function resolveArch() {
  if (process.arch === 'arm64') return 'aarch64';
  return 'x86_64';
}
async function resolveLatestNasReleaseTag(fetchImpl = fetch) {
  let releases = null;
  let apiError = null;
  try {
    const response = await fetchImpl(GITHUB_RELEASES_API, {
      headers: {
        'User-Agent': `hongguo-nas-updater/${getCurrentVersion()}`,
        Accept: 'application/vnd.github+json',
        'Cache-Control': 'no-cache',
      },
      signal: AbortSignal.timeout(20000),
    });
    if (response.ok) {
      const payload = await response.json();
      if (Array.isArray(payload)) releases = payload;
    } else {
      apiError = new Error(`获取 NAS 发布信息失败（HTTP ${response.status}）`);
    }
  } catch (error) {
    apiError = error;
  }
  if (!Array.isArray(releases)) {
    try {
      const response = await fetchImpl(RELEASES_ATOM_URL, {
        headers: {
          'User-Agent': `hongguo-nas-updater/${getCurrentVersion()}`,
          'Cache-Control': 'no-cache',
        },
        signal: AbortSignal.timeout(20000),
      });
      if (!response.ok) throw new Error(`获取 NAS 发布信息失败（HTTP ${response.status}）`);
      releases = parseReleasesAtom(await response.text());
    } catch (atomError) {
      throw apiError || atomError;
    }
  }
  const release = pickLatestNasRelease(releases);
  const tag = typeof release?.tag_name === 'string' ? release.tag_name.trim() : '';
  if (!tag) {
    const error = new Error('当前仓库尚未发布 NAS 端在线更新版本');
    error.code = 'NO_NAS_RELEASE';
    throw error;
  }
  return tag;
}
const NAS_MANIFEST_NAME = 'Hongguo-NAS-Server-update.json';
const NAS_MANIFEST_SIG_NAME = `${NAS_MANIFEST_NAME}.sig`;
function releaseAssetUrl(tag, name) {
  return `https://github.com/${REPO_SLUG}/releases/download/${encodeURIComponent(tag)}/${encodeURIComponent(name)}`;
}
async function resolveLatestManifest(fetchImpl = fetch) {
  const tag = await resolveLatestNasReleaseTag(fetchImpl);
  const manifestUrl = releaseAssetUrl(tag, NAS_MANIFEST_NAME);
  const signatureUrl = releaseAssetUrl(tag, NAS_MANIFEST_SIG_NAME);
  const bust = `?t=${Date.now()}`;
  const [raw, sig] = await Promise.all([
    downloadBuffer(manifestUrl + bust, { maxBytes: MAX_MANIFEST_BYTES, timeoutMs: 25000, fetchImpl }),
    downloadBuffer(signatureUrl + bust, { maxBytes: 512, timeoutMs: 25000, fetchImpl }),
  ]);
  if (!verifyEd25519(raw, sig)) throw new Error('更新清单签名校验失败');
  let manifest;
  try { manifest = JSON.parse(raw.toString('utf8')); } catch { throw new Error('更新清单格式无效'); }
  const project = manifest && manifest.projects && manifest.projects[PROJECT_ID];
  if (!manifest || !project || typeof project !== 'object') throw new Error('更新清单缺少本项目信息');
  const latest = String(project.version || '').replace(/^v/i, '');
  if (!normalizeVersion(latest)) throw new Error('更新清单版本号无效');
  const arch = resolveArch();
  const core = project.core && (project.core[arch] || project.core.x86_64 || project.core.aarch64);
  if (!core || typeof core !== 'object' || !core.url || !core.sha256) throw new Error('更新清单缺少更新包信息');
  return { manifest, project, core, latest, arch };
}
async function checkUpdate({ fetchImpl = fetch } = {}) {
  const current = getCurrentVersion();
  try {
    const { manifest, project, core, latest } = await resolveLatestManifest(fetchImpl);
    const minVersion = String(project.min_version || '').replace(/^v/i, '');
    const blocked = Boolean(minVersion) && compareVersions(current, minVersion) < 0;
    const hasUpdate = compareVersions(latest, current) > 0;
    return {
      success: true,
      current_version: current,
      latest_version: latest,
      has_update: hasUpdate && !blocked,
      min_version: minVersion,
      blocked,
      message: blocked ? `当前版本过低，请先完整安装至少 v${minVersion} 后再使用在线更新` : '',
      size: Number(core.size) || 0,
      sha256: String(core.sha256 || '').toLowerCase(),
      published_at: String(project.published_at || manifest.published_at || ''),
      changelog: String(project.changelog || manifest.changelog || ''),
      release: String(manifest.release || ''),
    };
  } catch (error) {
    if (error?.code === 'NO_NAS_RELEASE') {
      return {
        success: true,
        current_version: current,
        latest_version: current,
        has_update: false,
        blocked: false,
        message: error.message || '当前仓库尚未发布 NAS 端在线更新版本',
        size: 0,
        sha256: '',
        published_at: '',
        changelog: '',
        release: '',
      };
    }
    return {
      success: false,
      current_version: current,
      latest_version: '',
      has_update: false,
      blocked: false,
      message: error?.message || '检查更新失败，请稍后重试',
      size: 0,
      sha256: '',
      published_at: '',
      changelog: '',
      release: '',
    };
  }
}
function validateTarEntries(tarPath) {
  const list = spawnSync('tar', ['-tzf', tarPath], { encoding: 'utf8', maxBuffer: 16 * 1024 * 1024 });
  if (list.status !== 0) throw new Error('更新包解压列表读取失败');
  const entries = list.stdout.split('\n').map(line => line.replace(/\r$/, '')).filter(Boolean);
  if (!entries.length) throw new Error('更新包为空');
  if (entries.length > 20000) throw new Error('更新包文件数量过多');
  const verbose = spawnSync('tar', ['-tvzf', tarPath], { encoding: 'utf8', maxBuffer: 16 * 1024 * 1024 });
  if (verbose.status !== 0) throw new Error('更新包类型校验失败');
  const verboseLines = verbose.stdout.split('\n').map(line => line.replace(/\r$/, '')).filter(Boolean);
  for (let i = 0; i < verboseLines.length; i += 1) {
    const type = verboseLines[i][0];
    if (type !== '-' && type !== 'd') throw new Error('更新包包含不支持的链接或设备文件');
  }
  for (const rawName of entries) {
    const name = rawName.replace(/^\.\//, '').replace(/\/+$/, '');
    if (!name || name.startsWith('/') || name.includes('\\')) throw new Error(`更新包包含非法路径: ${rawName}`);
    const parts = name.split('/');
    if (parts.some(part => !part || part === '.' || part === '..')) throw new Error(`更新包包含非法路径: ${rawName}`);
    const allowed = REPLACE_DIRS.some(dir => name === dir || name.startsWith(`${dir}/`))
      || REPLACE_FILES.includes(name);
    if (!allowed) throw new Error(`更新包包含未允许的路径: ${rawName}`);
  }
  return entries;
}
function extractTar(tarPath, destDir) {
  fs.rmSync(destDir, { recursive: true, force: true });
  ensureDir(destDir);
  const result = spawnSync('tar', ['-xzf', tarPath, '--no-same-owner', '--no-same-permissions', '-C', destDir], { encoding: 'utf8', maxBuffer: 8 * 1024 * 1024 });
  if (result.status !== 0) throw new Error(`更新包解压失败: ${(result.stderr || '').trim().slice(0, 200)}`);
}
function backupCurrent() {
  fs.rmSync(BACKUP_DIR, { recursive: true, force: true });
  ensureDir(BACKUP_DIR);
  for (const rel of [...REPLACE_DIRS, ...REPLACE_FILES]) {
    const src = path.join(APP_ROOT, rel);
    if (!fs.existsSync(src)) continue;
    const dest = path.join(BACKUP_DIR, rel);
    ensureDir(path.dirname(dest));
    if (fs.statSync(src).isDirectory()) copyDirRecursive(src, dest);
    else fs.copyFileSync(src, dest);
  }
}
function applyStaged(stagingDir, targetVersion) {
  const pkgPath = path.join(stagingDir, 'package.json');
  if (!fs.existsSync(pkgPath)) throw new Error('更新包缺少 package.json');
  let pkg;
  try { pkg = JSON.parse(fs.readFileSync(pkgPath, 'utf8')); } catch { throw new Error('更新包 package.json 格式无效'); }
  if (String(pkg.version || '').replace(/^v/i, '') !== targetVersion) throw new Error('更新包版本与清单不一致');
  if (!fs.existsSync(path.join(stagingDir, 'src/server/index.js'))) throw new Error('更新包缺少服务端入口文件');
  for (const rel of REPLACE_DIRS) {
    const source = path.join(stagingDir, rel);
    if (!fs.existsSync(source)) throw new Error(`更新包缺少目录: ${rel}`);
    const target = path.join(APP_ROOT, rel);
    const next = `${target}.new-${Date.now()}`;
    copyDirRecursive(source, next);
    fs.rmSync(target, { recursive: true, force: true });
    fs.renameSync(next, target);
  }
  for (const rel of REPLACE_FILES) {
    const source = path.join(stagingDir, rel);
    if (!fs.existsSync(source)) continue;
    const target = path.join(APP_ROOT, rel);
    const next = `${target}.new-${Date.now()}`;
    fs.copyFileSync(source, next);
    fs.renameSync(next, target);
  }
}
async function runUpdate() {
  const fromVersion = getCurrentVersion();
  writeStatus({ state: 'checking', progress: 0, message: '正在检查更新...', error: '', from_version: fromVersion, to_version: '', started_at: Date.now(), finished_at: 0 });
  const { project, core, latest } = await resolveLatestManifest();
  const minVersion = String(project.min_version || '').replace(/^v/i, '');
  if (minVersion && compareVersions(fromVersion, minVersion) < 0) {
    throw new Error(`当前版本过低，请先完整安装至少 v${minVersion} 后再使用在线更新`);
  }
  if (compareVersions(latest, fromVersion) <= 0) throw new Error('当前已是最新版本');
  writeStatus({ state: 'downloading', progress: 0, message: '正在下载更新包...', to_version: latest });
  ensureDir(TMP_DIR);
  const tarPath = path.join(TMP_DIR, `hongguo-core-${latest}.tar.gz`);
  const buffer = await downloadBuffer(core.url, {
    maxBytes: MAX_CORE_BYTES,
    timeoutMs: 120000,
    onProgress: percent => {
      try { writeStatus({ state: 'downloading', progress: percent, message: '正在下载更新包...', to_version: latest }); } catch {}
    },
  });
  writeStatus({ state: 'verifying', progress: 100, message: '正在校验更新包...', to_version: latest });
  const expectedSize = Number(core.size) || 0;
  if (expectedSize > 0 && buffer.length !== expectedSize) throw new Error('更新包大小校验失败');
  const actualSha = crypto.createHash('sha256').update(buffer).digest('hex');
  if (String(core.sha256 || '').toLowerCase() !== actualSha) throw new Error('更新包 SHA256 校验失败');
  fs.writeFileSync(tarPath, buffer, { mode: 0o600 });
  writeStatus({ state: 'extracting', progress: 100, message: '正在解压更新包...', to_version: latest });
  validateTarEntries(tarPath);
  const stagingDir = path.join(TMP_DIR, `staging-${Date.now()}`);
  extractTar(tarPath, stagingDir);
  try { fs.unlinkSync(tarPath); } catch {}
  writeStatus({ state: 'installing', progress: 100, message: '正在替换应用代码...', to_version: latest });
  backupCurrent();
  writePending({ from_version: fromVersion, to_version: latest, backup_dir: BACKUP_DIR, at: Date.now() });
  applyStaged(stagingDir, latest);
  fs.rmSync(stagingDir, { recursive: true, force: true });
  writeStatus({ state: 'restarting', progress: 100, message: '正在重启服务...', to_version: latest });
  // 给 HTTP 响应留出返回时间，然后退出子进程，由 bootstrap 拉起新代码并健康检查/回滚
  setTimeout(() => process.exit(EXIT_FOR_RESTART), 600).unref?.();
}
let runningTask = null;
function startUpdate() {
  if (readStatus().active || runningTask) throw Object.assign(new Error('已有更新任务正在进行'), { status: 409 });
  writeStatus({ state: 'checking', progress: 0, message: '正在检查更新...', error: '', from_version: getCurrentVersion(), to_version: '', started_at: Date.now(), finished_at: 0 });
  runningTask = Promise.resolve().then(runUpdate).catch(error => {
    cleanupUpdateTemp();
    writeStatus({
      state: 'failed',
      active: false,
      progress: 0,
      error: String(error?.message || error || '更新失败'),
      message: '更新失败',
      finished_at: Date.now(),
    });
  }).finally(() => { runningTask = null; });
  return statusSnapshot();
}
module.exports = {
  REPO_SLUG, PROJECT_ID, UPDATE_PUBKEY_HEX, EXIT_FOR_RESTART,
  APP_ROOT, DATA_DIR, UPDATE_DIR, STATUS_FILE, PENDING_FILE, BACKUP_DIR,
  normalizeVersion, compareVersions, getCurrentVersion, verifyEd25519,
  resolveLatestNasReleaseTag, releaseAssetUrl, resolveLatestManifest,
  readStatus, writeStatus, statusSnapshot, readPending, clearPending, writePending,
  markHealthyIfPending, rollbackFromPending, checkUpdate, startUpdate,
  validateTarEntries, extractTar, applyStaged, backupCurrent,
};
