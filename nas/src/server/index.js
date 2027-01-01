// SPDX-License-Identifier: GPL-3.0-only
const express = require('express');
const http = require('node:http');
const fs = require('node:fs');
const path = require('path');
const { randomBytes, createHash } = require('node:crypto');
const sessionToken = randomBytes(32).toString('hex');
const dramaService = require('./services/dramaService');
const streamService = require('./services/streamService');
const storeService = require('./services/storeService');
const accountService = require('./services/accountService');
const trafficMeter = require('./services/trafficMeter');
const presence = require('./services/presence');
const appUpdater = require('./native/app-updater');
const avatarProxy = require('./native/avatar-proxy');
const { normalizeCover } = require('./native/cover');
const logger = require('./services/logger');
trafficMeter.setPersistFile(path.join(process.env.HONGGUO_DATA_DIR || path.join(__dirname, '../../data'), 'traffic_totals.json'));

const app = express();
const PORT = Number(process.env.PORT) || 8899;
const HOST = process.env.HOST || '0.0.0.0';
// 默认对外公开（由外部反代负责 HTTPS）；设为 0 可恢复原来的仅本机/会话 Cookie 校验。
const PUBLIC_ACCESS = process.env.HONGGUO_PUBLIC_ACCESS !== '0';

app.use((req, res, next) => {
  res.set({
    'X-Content-Type-Options': 'nosniff',
    'X-Frame-Options': 'DENY',
    'Referrer-Policy': 'no-referrer',
    // Vue's local template compiler currently requires unsafe-eval.
    'Content-Security-Policy': "default-src 'none'; script-src 'self' 'unsafe-eval'; style-src 'self' 'unsafe-inline'; img-src 'self' data: https:; media-src 'self' blob:; connect-src 'self'; font-src 'self'; frame-ancestors 'none'; object-src 'none'; base-uri 'none'; form-action 'none'"
  });
  next();
});

// Only the local application's own origin may access personal data or trigger downloads.
app.use((req, res, next) => {
  if (PUBLIC_ACCESS) return next();
  const hosts = [`127.0.0.1:${req.socket.localPort}`, `localhost:${req.socket.localPort}`];
  if (!hosts.includes(req.headers.host) ||
      (req.headers.origin && req.headers.origin !== `http://${req.headers.host}`) ||
      ['cross-site', 'same-site'].includes(req.headers['sec-fetch-site'])) {
    return res.status(403).json({ error: '仅允许本地播放器访问' });
  }
  next();
});
// 核心 API 请求访问与耗时日志中间件 (用于日常排错与运行诊断，置于最前以确保 401/403 等均被完整记录)
app.use((req, res, next) => {
  if (req.path.toLowerCase().startsWith('/api/')) {
    const t0 = Date.now();
    res.on('finish', () => {
      const duration = Date.now() - t0;
      const msg = `${req.method} ${req.originalUrl || req.url} -> ${res.statusCode} (${duration}ms)`;
      if (res.statusCode >= 500) {
        logger.error('API', msg);
      } else if (res.statusCode >= 400 && res.getHeader('X-Stream-Mode') !== 'bytevc2-progressive') {
        logger.warn('API', msg);
      } else {
        logger.info('API', msg);
      }
    });
  }
  next();
});

app.use((req, res, next) => {
  const normalizedPath = req.path.toLowerCase();
  const port = req.socket?.localPort;
  const portCookieName = port ? `player_session_${port}` : null;
  if (PUBLIC_ACCESS) {
    if (normalizedPath === '/' || normalizedPath === '/index.html') res.set('Cache-Control', 'no-store');
    return next();
  }
  if (normalizedPath.startsWith('/api/')) {
    const cookies = String(req.headers.cookie || '').split(';').map(value => value.trim());
    const hasValidSession = (portCookieName && cookies.includes(`${portCookieName}=${sessionToken}`)) ||
                            cookies.includes(`player_session=${sessionToken}`);
    if (!hasValidSession) return res.status(401).json({ error: '请从播放器首页建立本地会话' });
  } else if (normalizedPath === '/' || normalizedPath === '/index.html') {
    if (portCookieName) {
      res.cookie(portCookieName, sessionToken, { httpOnly: true, sameSite: 'strict', path: '/' });
    }
    res.cookie('player_session', sessionToken, { httpOnly: true, sameSite: 'strict', path: '/' });
    res.set('Cache-Control', 'no-store');
  }
  next();
});
app.use(express.json({ limit: '64kb' }));

// 设置和搜索历史只保存在各客户端本地，服务端不接受这类持久化写入。
app.use((req, res, next) => {
  const p = String(req.path || '');
  if (!p.startsWith('/api/')) return next();
  if (p === '/api/preferences') {
    if (req.method === 'GET') return res.json({});
    return res.json({ success: true });
  }
  if (p === '/api/search-history') {
    if (req.method === 'GET') return res.json([]);
    return res.json([]);
  }
  next();
});

app.post('/api/presence', (req, res) => {
  res.set('Cache-Control', 'no-store');
  const body = req.body || {};
  const deviceId = trafficMeter.clientIdFromRequest(req) || presenceDeviceId(body.device_id || body.deviceId);
  if (!deviceId) return res.status(400).json({ success: false, error: '缺少设备串号' });
  const platform = String(req.headers['x-client-type'] || body.platform || '').trim();
  const deviceName = String(req.headers['x-device-name'] || body.device_name || body.deviceName || '').trim();
  const userNickname = String(body.user_nickname || body.userNickname || req.headers['x-user-nickname'] || '').trim();
  const hasSeries = body.series_id !== undefined || body.seriesId !== undefined;
  presence.report({
    deviceId,
    platform,
    deviceName,
    userNickname,
    userAgent: String(req.headers['user-agent'] || ''),
    ...(hasSeries ? {
      seriesId: body.series_id ?? body.seriesId ?? '',
      seriesTitle: body.series_title ?? body.seriesTitle ?? '',
      episodeIndex: body.episode_index ?? body.episodeIndex ?? 0,
      episodeCount: body.episode_count ?? body.episodeCount ?? 0,
      playing: body.playing === true,
    } : {}),
    ...(body.playing !== undefined && !hasSeries ? { playing: body.playing === true } : {}),
  });
  res.json({ success: true });
});

app.post('/api/presence/offline', (req, res) => {
  res.set('Cache-Control', 'no-store');
  const deviceId = trafficMeter.clientIdFromRequest(req) || presenceDeviceId(req.body?.device_id || req.body?.deviceId);
  if (deviceId) presence.offline(deviceId);
  res.json({ success: true });
});

app.get('/api/viewers', (req, res) => {
  res.set('Cache-Control', 'no-store');
  const currentDeviceId = trafficMeter.clientIdFromRequest(req) || '';
  res.json({ success: true, viewers: presence.list(currentDeviceId) });
});

function presenceDeviceId(value) {
  const id = String(value || '').trim();
  return /^[A-Za-z0-9_-]{8,64}$/.test(id) ? id : '';
}

// 按客户端设备串码统计上下行流量速度（用于设置 -> 已登录设备实时显示）
app.use((req, res, next) => {
  const clientId = trafficMeter.clientIdFromRequest(req);
  if (!clientId) return next();
  if (String(req.path || '').startsWith('/api/')) presence.touch(req);
  const declaredLength = Number(req.headers['content-length']);
  if (Number.isFinite(declaredLength) && declaredLength > 0) {
    trafficMeter.record(clientId, declaredLength, 0);
  }
  const chunkBytes = chunk => {
    if (chunk == null) return 0;
    if (Buffer.isBuffer(chunk)) return chunk.length;
    if (typeof chunk === 'string') return Buffer.byteLength(chunk);
    if (ArrayBuffer.isView(chunk)) return chunk.byteLength;
    return 0;
  };
  const origWrite = res.write;
  const origEnd = res.end;
  res.write = function (...args) {
    const len = chunkBytes(args[0]);
    if (len) trafficMeter.record(clientId, 0, len);
    return origWrite.apply(this, args);
  };
  res.end = function (...args) {
    if (typeof args[0] !== 'function') {
      const len = chunkBytes(args[0]);
      if (len) trafficMeter.record(clientId, 0, len);
    }
    return origEnd.apply(this, args);
  };
  next();
});

// 静态前端资源目录
const clientDir = path.join(__dirname, '../client');
app.use(express.static(clientDir));
app.get('/js/mediabunny.mjs', (_req, res) => {
  res.sendFile(path.join(path.dirname(require.resolve('mediabunny')), 'mediabunny.min.mjs'));
});

function sendApiError(res, error) {
  const status = error.status >= 400 && error.status < 600 ? error.status : 500;
  const messages = {
    EMPTY_RESPONSE: '上游接口返回空响应，请稍后重试或切换网络',
    DEVICE_REGISTRATION_FAILED: '播放设备注册暂时失败，请稍后重试',
    ETIMEDOUT: '上游请求超时，请稍后重试',
    SUGGEST_NETWORK: '搜索联想暂不可用，请稍后重试',
    SUGGEST_EMPTY: '搜索联想暂不可用，请稍后重试',
    SUGGEST_SCHEMA: '搜索联想暂不可用，请稍后重试',
    SECURITY_BLOCKED: '视频源地址未通过安全检查',
    EACCES: '无法访问本地数据目录，请检查写入权限',
    EPERM: '无法保存本地数据，请稍后重试',
    EBUSY: '本地数据文件正被占用，请稍后重试'
  };
  logger.error('API', `${error.code || 'REQUEST_FAILED'} - ${error.message}`);
  res.status(status).json({ error: status === 400 ? error.message : messages[error.code] || '操作失败，请稍后重试' });
}

// 版本来自打包时写入的 package.json，开发模式同样使用该文件。
app.get('/api/system/version', (_req, res) => {
  res.set('Cache-Control', 'no-store');
  res.json({ version: require('../../package.json').version });
});

// 手工检查更新：对比 GitHub Releases 最新版本与本地版本。
// 成功结果短缓存 5 分钟，避免频繁点击耗尽 GitHub 匿名 API 限额（60 次/小时）。
const UPDATE_CHECK_CACHE_MS = 5 * 60 * 1000;
let updateCheckCache = { at: 0, data: null };
app.get('/api/system/update-check', async (_req, res) => {
  res.set('Cache-Control', 'no-store');
  try {
    const current = require('../../package.json').version;
    if (updateCheckCache.data && Date.now() - updateCheckCache.at < UPDATE_CHECK_CACHE_MS) {
      return res.json({ current, ...updateCheckCache.data });
    }
    const appUpdate = require('./native/app-update');
    const payload = await appUpdate.fetchLatestRelease(fetch, current);
    const data = appUpdate.parseLatestRelease(payload, current);
    updateCheckCache = { at: Date.now(), data };
    res.json({ current, ...data });
  } catch (err) {
    logger.warn('API', `检查更新失败: ${err.message}`);
    res.status(502).json({ error: '检查更新失败，请确认本机可访问 GitHub 后重试' });
  }
});

// 软件下载：返回 TV / 手机 / 平板三端最新版 Release 的固定下载地址与二维码。
// 成功结果短缓存 5 分钟，避免频繁点击耗尽 GitHub 匿名 API 限额。
const DOWNLOAD_INFO_CACHE_MS = 5 * 60 * 1000;
let downloadInfoCache = { at: 0, data: null };
function publicBaseUrl(req) {
  const configured = String(process.env.PUBLIC_BASE_URL || '').trim().replace(/\/+$/, '');
  if (configured) return configured;
  const forwardedProto = String(req.headers['x-forwarded-proto'] || '').split(',')[0].trim();
  const proto = forwardedProto || req.protocol || 'http';
  const forwardedHost = String(req.headers['x-forwarded-host'] || req.headers.host || '').split(',')[0].trim();
  return forwardedHost ? `${proto}://${forwardedHost}` : '';
}
async function getDownloadInfo(force = false) {
  if (!force && downloadInfoCache.data && Date.now() - downloadInfoCache.at < DOWNLOAD_INFO_CACHE_MS) {
    return downloadInfoCache.data;
  }
  const appDownloads = require('./native/app-downloads');
  const data = await appDownloads.fetchDownloadInfo(fetch);
  downloadInfoCache = { at: Date.now(), data };
  return data;
}
app.get('/api/system/downloads', async (req, res) => {
  res.set('Cache-Control', 'no-store');
  try {
    const force = req.query.refresh === '1' || req.query.refresh === 'true';
    const data = await getDownloadInfo(force);
    const appDownloads = require('./native/app-downloads');
    const base = publicBaseUrl(req);
    const platforms = data.platforms.map(item => {
      const path = appDownloads.stableDownloadPath(item.id);
      const stableUrl = `${base}${path}`;
      // 直接返回 downloads.json 维护的最新版安装包直链（GitHub Release 资产地址），
      // 页面展示和二维码都使用该直链，不再经过 /api/download/:platform 跳转。
      const directUrl = String(item.downloadUrl || appDownloads.RELEASE_PAGE_URL || '').trim();
      return {
        ...item,
        stablePath: path,
        stableUrl,
        downloadUrl: directUrl,
        latestUrl: item.downloadUrl,
        qrSvg: appDownloads.renderQrSvg(directUrl),
      };
    });
    res.json({ ...data, platforms });
  } catch (err) {
    logger.warn('API', `获取软件下载链接失败: ${err.message}`);
    res.status(502).json({ error: '获取下载链接失败，请确认本机可访问 GitHub 后重试' });
  }
});

// 固定下载地址：不随版本变化，访问时 302 跳转到对应端最新正式版安装包。
app.get('/api/download/:platform', async (req, res) => {
  res.set('Cache-Control', 'no-store');
  const platform = String(req.params.platform || '').trim().toLowerCase();
  if (!['tv', 'phone', 'tablet'].includes(platform)) {
    return res.status(404).json({ error: '未知下载端' });
  }
  try {
    const data = await getDownloadInfo(false);
    const item = Array.isArray(data.platforms) ? data.platforms.find(p => p.id === platform) : null;
    if (!item) return res.status(404).json({ error: '未找到下载信息' });
    const target = item.available ? item.downloadUrl : require('./native/app-downloads').RELEASE_PAGE_URL;
    return res.redirect(302, target);
  } catch (err) {
    logger.warn('API', `获取最新下载地址失败: ${err.message}`);
    return res.status(502).json({ error: '获取最新下载地址失败，请稍后重试' });
  }
});

// 免安装在线更新：检查 / 状态 / 开始更新
app.get('/api/update/status', (_req, res) => {
  res.set('Cache-Control', 'no-store');
  res.json({ success: true, data: appUpdater.statusSnapshot() });
});

app.get('/api/update/check', async (_req, res) => {
  res.set('Cache-Control', 'no-store');
  try {
    res.json(await appUpdater.checkUpdate());
  } catch (error) {
    res.json({
      success: false,
      current_version: appUpdater.getCurrentVersion(),
      latest_version: '',
      has_update: false,
      blocked: false,
      message: error?.message || '检查更新失败，请稍后重试',
    });
  }
});

app.post('/api/update/start', (req, res) => {
  res.set('Cache-Control', 'no-store');
  try {
    const data = appUpdater.startUpdate();
    res.json({ success: true, data });
  } catch (error) {
    res.status(error?.status || 400).json({ success: false, error: error?.message || '启动更新失败' });
  }
});

/**
 * 获取当前活跃匿名设备信息
 */
app.get('/api/device', async (_req, res) => {
  try {
    const { getPlaybackDevice } = require('./native/playback-device');
    const { requestJson } = require('./native/app-source');
    const device = await getPlaybackDevice(requestJson);
    res.set('Cache-Control', 'no-store');
    res.json({
      success: true,
      device_id: device.device_id,
      iid: device.iid,
      created_at: device.created_at,
      session: getPlaybackDevice.diagnostics(device, require('./native/device-session').PLAYBACK_URL)
    });
  } catch (err) {
    sendApiError(res, err);
  }
});

/**
 * 用户主动生成并切换新设备
 */
app.post('/api/device/reset', async (_req, res) => {
  try {
    const { getPlaybackDevice } = require('./native/playback-device');
    const { requestJson } = require('./native/app-source');
    const danmakuService = require('./native/danmaku');
    const openhongguoSource = require('./native/openhongguo-source');
    logger.info('Device', '收到用户主动更换设备指令，开始注册全新的独立匿名设备...');
    const newDevice = await getPlaybackDevice.rotateDevice(requestJson);
    danmakuService.resetDanmakuCache();
    logger.info('Device', `App 通道新设备生成成功: device_id=${newDevice.device_id}, iid=${newDevice.iid}`);

    // 分集列表/取址走的是 openhongguo SDK 自己维护的匿名设备档案，与 App 通道设备不是同一套。
    // 必须一并重置，否则「更换设备信息」对 ANONYMOUS_LIMITED 类的分集加载失败完全无效。
    let openhongguoReset = true;
    try {
      await openhongguoSource.resetDevice();
      logger.info('Device', 'openhongguo 匿名设备已同步重置');
    } catch (resetErr) {
      openhongguoReset = false;
      logger.warn('Device', `openhongguo 匿名设备重置失败（不影响 App 设备更换）: ${resetErr.message}`);
    }

    res.set('Cache-Control', 'no-store');
    res.json({
      success: true,
      device: {
        device_id: newDevice.device_id,
        iid: newDevice.iid,
        created_at: newDevice.created_at
      },
      openhongguo_reset: openhongguoReset
    });
  } catch (err) {
    sendApiError(res, err);
  }
});

// ================= 取源策略远程更新（Ed25519 签名包，失败回退当前策略） =================
let sourcePackService = null;
let sourcePackTimer = null;
let sourcePackExtra = {};

function initSourcePackService() {
  if (sourcePackService) return sourcePackService;
  try {
    const axios = require('axios');
    const { createSourcePackService } = require('./native/source-pack');
    const bundledPath = path.join(__dirname, 'source-packs/hongguo-playback.pack.json');
    let bundledEnvelope = null;
    try { bundledEnvelope = JSON.parse(fs.readFileSync(bundledPath, 'utf8')); } catch {}
    const dataDir = process.env.HONGGUO_DATA_DIR || path.join(__dirname, '../../data');
    const request = (url, options = {}) => axios({
      url,
      method: options.method || 'GET',
      headers: options.headers,
      timeout: options.timeout || 8000,
      responseType: 'text',
      transformResponse: [data => data],
      maxRedirects: 0,
      maxContentLength: options.maxContentLength || 256 * 1024,
      maxBodyLength: 1024,
      validateStatus: () => true,
      ...(options.data ? { data: options.data } : {}),
    }).then(response => {
      if (response.status >= 300 && response.status < 400 || response.status < 200 || response.status >= 300) {
        const error = new Error(`取源更新包 HTTP ${response.status}`);
        error.response = response;
        throw error;
      }
      const raw = String(response.data || '');
      let data;
      try { data = JSON.parse(raw); } catch { throw new Error('取源更新包不是有效 JSON'); }
      return { data, status: response.status, headers: response.headers };
    });
    sourcePackService = createSourcePackService({
      filePath: path.join(dataDir, 'source-packs.json'),
      request,
      bundledEnvelope,
    });
    sourcePackExtra = { checkIntervalMs: 6 * 60 * 60 * 1000 };
  } catch (error) {
    logger.warn('SourcePack', `初始化取源策略服务失败: ${error.message}`);
    return null;
  }
  if (process.env.NODE_ENV !== 'test' && !process.env.CI) {
    sourcePackService.check({ force: false }).then(status => {
      logger.info('SourcePack', `取源策略检查完成: revision=${status.revision}, source=${status.source}${status.error ? `，${status.error}` : ''}`);
    }).catch(() => {});
    if (sourcePackTimer) clearInterval(sourcePackTimer);
    sourcePackTimer = setInterval(() => {
      sourcePackService?.check({ force: false }).catch(() => {});
    }, sourcePackExtra.checkIntervalMs);
    sourcePackTimer.unref?.();
  }
  return sourcePackService;
}

app.get('/api/source-pack/status', (_req, res) => {
  res.set('Cache-Control', 'no-store');
  const service = initSourcePackService();
  if (!service) return res.status(500).json({ success: false, error: '取源策略服务未初始化' });
  res.json(service.status());
});

app.post('/api/source-pack/check', async (req, res) => {
  res.set('Cache-Control', 'no-store');
  const service = initSourcePackService();
  if (!service) return res.status(500).json({ success: false, error: '取源策略服务未初始化' });
  try {
    res.json(await service.check({ force: req.body?.force !== false }));
  } catch (error) {
    res.status(500).json({ success: false, error: error.message || '检查取源策略失败' });
  }
});

app.post('/api/source-pack/rollback', async (_req, res) => {
  res.set('Cache-Control', 'no-store');
  const service = initSourcePackService();
  if (!service) return res.status(500).json({ success: false, error: '取源策略服务未初始化' });
  try {
    res.json(await service.rollback());
  } catch (error) {
    res.status(500).json({ success: false, error: error.message || '回滚取源策略失败' });
  }
});

// ================= 账号登录（客户端本地缓存不透明 token，服务端按 token 保存加密登录态） =================
function accountToken(req) {
  return accountService.extractToken(req);
}

// 网页端登录态写入 HttpOnly Cookie：Cookie 只按域名隔离、不按端口隔离，
// 外网访问端口变化时仍保持登录；安卓客户端继续使用响应里的 token + Bearer。
function isHttpsRequest(req) {
  const proto = String(req.headers['x-forwarded-proto'] || '').split(',')[0].trim().toLowerCase();
  return req.secure === true || proto === 'https';
}
function setAccountCookie(req, res, token) {
  if (!token) return;
  res.cookie(accountService.ACCOUNT_COOKIE_NAME, token, {
    httpOnly: true,
    sameSite: 'lax',
    path: '/',
    secure: isHttpsRequest(req),
    maxAge: accountService.SESSION_TTL_MS,
  });
}
function clearAccountCookie(req, res) {
  res.clearCookie(accountService.ACCOUNT_COOKIE_NAME, {
    httpOnly: true,
    sameSite: 'lax',
    path: '/',
    secure: isHttpsRequest(req),
  });
}
async function sendAuthResponse(req, res, data) {
  if (data && typeof data.token === 'string' && data.token) {
    setAccountCookie(req, res, data.token);
    try {
      // 未登录期间在该设备记录的已看集合，登录同一红果账号后合并进账号集合并清空设备集合
      const accountId = accountService.getAccountId(data.token) || String(data?.account?.id || '').trim();
      const deviceId = accountService.normalizeDeviceId(req.headers['x-device-id']);
      if (accountId && deviceId) await storeService.mergeWatchedInto(`device:${deviceId}`, `account:${accountId}`);
    } catch {}
  }
  res.json(data);
}

// ===== 跨端观看进度同步：TV/网页本地进度异步上报官方云端；剧集详情合并云端历史 =====
const CLOUD_PROGRESS_SYNC_INTERVAL_MS = 12 * 1000;
const CLOUD_HISTORY_CACHE_TTL_MS = 12 * 1000;
const CLOUD_HISTORY_FETCH_TIMEOUT_MS = 2500;
const cloudProgressSyncState = new Map();
const cloudProgressHistoryCache = new Map();

function normalizeCloudProgressPayload(body = {}) {
  const seriesId = String(body.series_id || body.seriesId || '').trim();
  const vid = String(body.vid || body.video_id || '').trim();
  const index = Math.floor(Number(body.episode_index ?? body.episodeIndex) || 0);
  const position = Number(body.position_sec ?? body.positionSec);
  const duration = Number(body.duration_sec ?? body.durationSec);
  if (!/^\d{6,30}$/.test(seriesId) || !/^\d{1,30}$/.test(vid) || index < 1
      || !Number.isFinite(position) || position < 0
      || !Number.isFinite(duration) || duration < 0
      || (duration > 0 && position > duration + 1)) return null;
  const rawCount = Number(body.episode_count ?? body.episodeCount ?? body.total);
  const watchedMax = Array.isArray(body.watched_indexes)
    ? body.watched_indexes.reduce((max, value) => Math.max(max, Number(value) || 0), 0)
    : 0;
  const episodeCount = Math.max(index, Math.min(2000, Math.floor(Number.isFinite(rawCount) ? rawCount : 0) || watchedMax || index));
  const episodes = Array.from({ length: episodeCount }, (_, i) => ({
    vid_index: i + 1,
    vid: i + 1 === index ? vid : '',
  }));
  return {
    index, position, duration,
    series: { series_id: seriesId, series_title: String(body.series_title || ''), episodes },
  };
}

async function reportAccountProgressToCloud(token, body) {
  const payload = normalizeCloudProgressPayload(body);
  if (!payload) return { success: true, synced: false, skipped: true };
  const service = accountService.getAccountService(token);
  const status = await service.status();
  if (!status?.signedIn || !status.account?.id) {
    throw Object.assign(new Error('账号会话已失效，请重新登录'), { status: 401 });
  }
  let syncId = status.progress?.syncId || '';
  if (!syncId) {
    const enabled = service.setProgressSync(String(status.account.id), true);
    syncId = enabled?.progress?.syncId || '';
  }
  if (!syncId) throw Object.assign(new Error('无法开启红果观看进度同步'), { status: 500 });
  const result = await service.reportProgress(syncId, payload.series, payload.index, payload.position, payload.duration);
  return { success: true, synced: true, progress: result?.progress || null };
}

// /api/progress 来自 TV 与网页端。TV 保存进度较频繁（约 5 秒一次），
// 这里按“换集立即上报、同集 12 秒节流”异步同步到官方云端，使手机/平板端可见。
function queueCloudProgressSync(token, updated, body = {}) {
  if (!token || body?.cloud_synced === true) return;
  const accountId = accountService.getAccountId(token);
  if (!accountId) return;
  const seriesId = String(updated?.series_id || body?.series_id || '').trim();
  const vid = String(updated?.vid || body?.vid || '').trim();
  const index = Number(updated?.episode_index) || 0;
  const position = Number(updated?.position_sec) || 0;
  const duration = Number(updated?.duration_sec) || 0;
  if (!seriesId || !vid || index < 1 || position < 0 || duration < 0) return;
  const key = `${accountId}:${seriesId}`;
  const now = Date.now();
  const state = cloudProgressSyncState.get(key) || { at: 0, index: 0, inFlight: false };
  if (state.inFlight) return;
  if (state.index === index && now - state.at < CLOUD_PROGRESS_SYNC_INTERVAL_MS) return;
  state.at = now;
  state.index = index;
  state.inFlight = true;
  cloudProgressSyncState.set(key, state);
  reportAccountProgressToCloud(token, {
    series_id: seriesId,
    series_title: updated?.series_title || body?.series_title || '',
    vid,
    episode_index: index,
    position_sec: position,
    duration_sec: duration,
    episode_count: body?.episode_count ?? body?.episodeCount,
    watched_indexes: updated?.watched_indexes,
  }).catch(error => {
    state.at = 0;
    logger.warn('Account', `后台同步观看进度失败: ${accountService.safeMessage(error, '账号操作失败')}`);
  }).finally(() => {
    state.inFlight = false;
  });
}

function mapCloudHistoryRows(historyResult) {
  const items = Array.isArray(historyResult?.results) ? historyResult.results : [];
  return items.map(item => ({
    series_id: String(item.series_id || ''),
    episode_index: Number(item.vid_index) || 1,
    vid: String(item.episode_id || ''),
    position_sec: Number(item.currentTime) || 0,
    duration_sec: Number(item.duration) || 0,
    updated_at: Number(item.updatedAt) || 0,
  })).filter(row => row.series_id);
}

async function getCloudHistoryProgress(token, seriesId) {
  const accountId = accountService.getAccountId(token);
  if (!accountId || !/^\d{1,30}$/.test(String(seriesId || ''))) return null;
  let cache = cloudProgressHistoryCache.get(accountId);
  if (!cache) {
    cache = { at: 0, rows: [], inFlight: null };
    cloudProgressHistoryCache.set(accountId, cache);
  }
  if (Date.now() - cache.at > CLOUD_HISTORY_CACHE_TTL_MS && !cache.inFlight) {
    cache.inFlight = (async () => {
      try {
        const service = accountService.getAccountService(token);
        const result = await service.history({ refresh: true });
        if (result?.signedIn === false || result?.success === false) return;
        cache.rows = mapCloudHistoryRows(result);
        cache.at = Date.now();
      } catch {
        // 云端历史暂时不可用：短冷却后重试，同时保留已有缓存。
        cache.at = Date.now() - CLOUD_HISTORY_CACHE_TTL_MS + 3000;
      } finally {
        cache.inFlight = null;
      }
    })();
  }
  if (cache.inFlight) {
    await Promise.race([
      cache.inFlight,
      new Promise(resolve => setTimeout(resolve, CLOUD_HISTORY_FETCH_TIMEOUT_MS)),
    ]);
  }
  return cache.rows.find(row => row.series_id === String(seriesId)) || null;
}

function requestDeviceMeta(req) {
  let deviceName = '';
  if (req.headers['x-device-name']) {
    try { deviceName = decodeURIComponent(String(req.headers['x-device-name'])); } catch {}
  }
  return {
    deviceId: req.headers['x-device-id'],
    deviceName,
    platform: req.headers['x-client-type'] || 'web',
    userAgent: req.headers['user-agent'] || '',
  };
}

// 本地观看历史/收藏/进度等数据隔离身份：登录后按红果账号，未登录按客户端设备串号
function requestIdentity(req) {
  const token = accountToken(req);
  if (token) {
    const accountId = accountService.getAccountId(token);
    if (accountId) return `account:${accountId}`;
  }
  const deviceId = accountService.normalizeDeviceId(req.headers['x-device-id']);
  if (deviceId) return `device:${deviceId}`;
  // 极旧客户端未携带串号时，按远端地址 + UA 兜底隔离，避免所有未带串号请求共用一份数据
  const remote = String(req.socket?.remoteAddress || '').replace(/^::ffff:/, '');
  const ua = String(req.headers['user-agent'] || '').slice(0, 200);
  const fallback = createHash('sha256').update(`${remote}|${ua}`).digest('hex').slice(0, 24);
  return `device:fallback-${fallback}`;
}

function sendAuthError(res, error) {
  const status = error?.status >= 400 && error?.status < 600 ? error.status : 400;
  logger.warn('Account', accountService.safeMessage(error, '账号操作失败'));
  res.status(status).json({ error: accountService.safeMessage(error, '账号操作失败，请稍后重试') });
}

app.get('/api/auth/me', async (req, res) => {
  res.set('Cache-Control', 'no-store');
  try {
    const token = accountToken(req);
    if (!token) return res.json({ success: true, signedIn: false, account: null });
    const meta = requestDeviceMeta(req);
    const status = await accountService.getStatus(token, meta);
    if (status?.signedIn) setAccountCookie(req, res, token);
    else clearAccountCookie(req, res);
    res.json({
      ...status,
      device_id: accountService.normalizeDeviceId(meta.deviceId),
    });
  } catch (err) {
    sendAuthError(res, err);
  }
});

// 账号头像代理：把官方带签名的 HEIC 头像转成 JPEG 并缓存，供 Web 与 App 直接显示
app.get('/api/account/avatar', async (req, res) => {
  res.set('Cache-Control', 'public, max-age=86400');
  try {
    const image = await avatarProxy.fetchAvatarImage(String(req.query.url || ''));
    if (!image) return res.status(404).end();
    res.type('image/jpeg').send(image);
  } catch (err) {
    res.status(404).end();
  }
});

app.post('/api/auth/qr/start', async (req, res) => {
  res.set('Cache-Control', 'no-store');
  try {
    res.json({ success: true, ...(await accountService.startQrLogin(requestDeviceMeta(req))) });
  } catch (err) {
    sendAuthError(res, err);
  }
});

app.get('/api/auth/qr/poll', async (req, res) => {
  res.set('Cache-Control', 'no-store');
  try {
    sendAuthResponse(req, res, await accountService.pollQrLogin(String(req.query.loginId || '')));
  } catch (err) {
    sendAuthError(res, err);
  }
});

app.get('/api/auth/regions', async (_req, res) => {
  res.set('Cache-Control', 'no-store');
  try {
    res.json(await accountService.getLoginRegions());
  } catch (err) {
    sendAuthError(res, err);
  }
});

app.post('/api/auth/sms/send', async (req, res) => {
  res.set('Cache-Control', 'no-store');
  try {
    const { regionCode = '86', phone = '' } = req.body || {};
    res.json(await accountService.sendSmsCode({ regionCode, phone, device: requestDeviceMeta(req) }));
  } catch (err) {
    sendAuthError(res, err);
  }
});

app.post('/api/auth/sms/login', async (req, res) => {
  res.set('Cache-Control', 'no-store');
  try {
    const { loginId, regionCode = '86', phone = '', code = '' } = req.body || {};
    sendAuthResponse(req, res, await accountService.loginWithSms({ loginId, regionCode, phone, code }));
  } catch (err) {
    sendAuthError(res, err);
  }
});

app.post('/api/auth/sms/verify', async (req, res) => {
  res.set('Cache-Control', 'no-store');
  try {
    sendAuthResponse(req, res, await accountService.verifySmsMfa({ loginId: req.body?.loginId }));
  } catch (err) {
    sendAuthError(res, err);
  }
});

app.post('/api/auth/cancel', (req, res) => {
  res.json(accountService.cancelLogin(String(req.body?.loginId || '')));
});

app.post('/api/auth/logout', async (req, res) => {
  res.set('Cache-Control', 'no-store');
  try {
    const result = await accountService.logout(accountToken(req));
    clearAccountCookie(req, res);
    res.json(result);
  } catch (err) {
    sendAuthError(res, err);
  }
});

app.get('/api/auth/sessions', async (req, res) => {
  res.set('Cache-Control', 'no-store');
  try {
    const token = accountToken(req);
    if (!token) return res.status(401).json({ success: false, error: '请先登录红果账号' });
    const sessions = accountService.listSessions(token).map(session => {
      const traffic = trafficMeter.snapshot(session.device_id);
      return {
        ...session,
        upload_bps: traffic.rx_bps,
        download_bps: traffic.tx_bps,
        upload_total: traffic.rx_total,
        download_total: traffic.tx_total,
        total_bytes: traffic.total_bytes,
      };
    });
    if (!sessions.length) return res.status(401).json({ success: false, error: '账号会话已失效，请重新登录' });
    res.json({
      success: true,
      current_device_id: accountService.normalizeDeviceId(req.headers['x-device-id']),
      sessions,
    });
  } catch (err) {
    sendAuthError(res, err);
  }
});

app.delete('/api/auth/sessions', async (req, res) => {
  res.set('Cache-Control', 'no-store');
  try {
    const token = accountToken(req);
    if (!token) return res.status(401).json({ success: false, error: '请先登录红果账号' });
    const identity = requestIdentity(req);
    const result = accountService.revokeAllSessions(token);
    await storeService.resetLocalData(identity);
    clearAccountCookie(req, res);
    res.json({ ...result, localDataCleared: true });
  } catch (err) {
    sendAuthError(res, err);
  }
});

app.post('/api/auth/sessions/:id/traffic/reset', async (req, res) => {
  res.set('Cache-Control', 'no-store');
  try {
    const token = accountToken(req);
    if (!token) return res.status(401).json({ success: false, error: '请先登录红果账号' });
    const sessionId = String(req.params.id || '');
    const session = accountService.listSessions(token).find(item => item.id === sessionId);
    if (!session) return res.status(404).json({ success: false, error: '未找到该登录设备' });
    const totals = trafficMeter.resetTotals(session.device_id);
    res.json({ success: true, id: session.id, ...totals });
  } catch (err) {
    sendAuthError(res, err);
  }
});

app.patch('/api/auth/sessions/:id', async (req, res) => {
  res.set('Cache-Control', 'no-store');
  try {
    const token = accountToken(req);
    if (!token) return res.status(401).json({ success: false, error: '请先登录红果账号' });
    const result = accountService.updateSessionName(token, req.params.id, req.body?.deviceName ?? req.body?.name);
    res.json(result);
  } catch (err) {
    sendAuthError(res, err);
  }
});

app.delete('/api/auth/sessions/:id', async (req, res) => {
  res.set('Cache-Control', 'no-store');
  try {
    const token = accountToken(req);
    if (!token) return res.status(401).json({ success: false, error: '请先登录红果账号' });
    const identity = requestIdentity(req);
    const result = accountService.revokeSessionById(token, req.params.id);
    let localDataCleared = false;
    if (result?.removedCurrent) {
      await storeService.resetLocalData(identity);
      clearAccountCookie(req, res);
      localDataCleared = true;
    }
    res.json({ ...result, localDataCleared });
  } catch (err) {
    sendAuthError(res, err);
  }
});

app.get('/api/danmaku/:seriesId/:vid', async (req, res) => {
  const { seriesId, vid } = req.params;
  if (!/^\d{6,30}$/.test(seriesId) || !/^\d{6,30}$/.test(vid)) return res.status(400).json({ error: '剧集编号无效' });
  try {
    const result = await require('./native/danmaku').fetchDanmaku({ seriesId, vid, fresh: req.query.fresh === '1' });
    res.set('Cache-Control', 'no-store');
    res.json(result);
  } catch (err) {
    res.set('Cache-Control', 'no-store');
    res.status(502).json({ success: false, error: err.message || '弹幕加载失败', items: [] });
  }
});

// ================= 评论与弹幕（读取匿名可用，写入需携带客户端账号 token） =================
function requireAccount(req, res) {
  const token = accountToken(req);
  if (!token) {
    res.status(401).json({ success: false, signedIn: false, error: '请先登录红果账号' });
    return null;
  }
  try {
    return { token, service: accountService.getAccountService(token) };
  } catch (err) {
    sendAuthError(res, err);
    return null;
  }
}

app.get('/api/comments', async (req, res) => {
  res.set('Cache-Control', 'no-store');
  try {
    const { seriesId, vid, cursor = '', limit } = req.query;
    const data = await require('./native/app-comments').fetchCommentPage({
      seriesId, vid, cursor: String(cursor || ''), limit: Number(limit) || 20,
    });
    res.json(data);
  } catch (err) {
    res.status(err.status || 400).json({ success: false, error: err.message || '评论加载失败', items: [] });
  }
});

app.get('/api/comments/replies', async (req, res) => {
  res.set('Cache-Control', 'no-store');
  try {
    const { seriesId, vid, commentId, cursor = '', limit } = req.query;
    const data = await require('./native/app-comments').fetchReplyPage({
      seriesId, vid, commentId, cursor: String(cursor || ''), limit: Number(limit) || 20,
    });
    res.json(data);
  } catch (err) {
    res.status(err.status || 400).json({ success: false, error: err.message || '回复加载失败', items: [] });
  }
});

app.post('/api/comments', async (req, res) => {
  res.set('Cache-Control', 'no-store');
  try {
    const ctx = requireAccount(req, res);
    if (!ctx) return;
    const { seriesId, videoId, text, replyTarget = null } = req.body || {};
    const kind = replyTarget?.commentId ? 'replies' : 'comments';
    const result = await ctx.service.publishInteraction({ kind, seriesId, videoId, text, replyTarget });
    if (result?.success === false) return res.status(401).json(result);
    res.json(result);
  } catch (err) {
    sendAuthError(res, err);
  }
});

app.post('/api/comments/like', async (req, res) => {
  res.set('Cache-Control', 'no-store');
  try {
    const ctx = requireAccount(req, res);
    if (!ctx) return;
    const { commentId, videoId = '', liked = true } = req.body || {};
    const result = await ctx.service.likeInteraction({ kind: 'comments', commentId, videoId, liked: liked !== false });
    if (result?.success === false) return res.status(401).json(result);
    res.json(result);
  } catch (err) {
    sendAuthError(res, err);
  }
});

app.delete('/api/comments/:id', async (req, res) => {
  res.set('Cache-Control', 'no-store');
  try {
    const ctx = requireAccount(req, res);
    if (!ctx) return;
    const kind = req.query?.kind === 'replies' ? 'replies' : 'comments';
    const result = await ctx.service.deleteInteraction({ kind, commentId: req.params.id });
    if (result?.success === false) return res.status(401).json(result);
    require('./native/app-comments').clearCommentCache();
    res.json(result);
  } catch (err) {
    sendAuthError(res, err);
  }
});

app.post('/api/danmaku', async (req, res) => {
  res.set('Cache-Control', 'no-store');
  try {
    const ctx = requireAccount(req, res);
    if (!ctx) return;
    const { seriesId, videoId, text, offsetMs = 0, durationMs = 0, replyTarget = null } = req.body || {};
    const kind = replyTarget?.commentId ? 'danmaku-replies' : 'danmaku';
    const result = await ctx.service.publishInteraction({ kind, seriesId, videoId, text, offsetMs, durationMs, replyTarget });
    if (result?.success === false) return res.status(401).json(result);
    try { require('./native/danmaku').resetDanmakuCache?.(); } catch {}
    res.json(result);
  } catch (err) {
    sendAuthError(res, err);
  }
});

app.post('/api/danmaku/like', async (req, res) => {
  res.set('Cache-Control', 'no-store');
  try {
    const ctx = requireAccount(req, res);
    if (!ctx) return;
    const { commentId, videoId, liked = true } = req.body || {};
    const result = await ctx.service.likeInteraction({ kind: 'danmaku', commentId, videoId, liked: liked !== false });
    if (result?.success === false) return res.status(401).json(result);
    res.json(result);
  } catch (err) {
    sendAuthError(res, err);
  }
});

app.delete('/api/danmaku/:id', async (req, res) => {
  res.set('Cache-Control', 'no-store');
  try {
    const ctx = requireAccount(req, res);
    if (!ctx) return;
    const result = await ctx.service.deleteInteraction({ kind: 'danmaku', commentId: req.params.id });
    if (result?.success === false) return res.status(401).json(result);
    try { require('./native/danmaku').resetDanmakuCache?.(); } catch {}
    res.json(result);
  } catch (err) {
    sendAuthError(res, err);
  }
});

// ================= API 路由 =================

/**
 * 1. 剧场精选/分类列表
 */
app.get('/api/catalog', async (req, res) => {
  try {
    const { page, category, genre } = req.query;
    const data = await dramaService.catalog({ page, category, genre, accountToken: accountToken(req) });
    if (data && Array.isArray(data.results)) {
      const identity = requestIdentity(req);
      data.results = data.results.map(item => {
        const progress = item?.series_id ? storeService.getSeriesProgress(item.series_id, identity) : null;
        if (!progress) return item;
        return {
          ...item,
          saved_progress: {
            episode_index: Number(progress.episode_index) || 1,
            position_sec: Number(progress.position_sec) || 0,
          },
        };
      });
    }
    res.json(data);
  } catch (err) {
    sendApiError(res, err);
  }
});

/**
 * 1.0.1 首页推荐流曝光过滤统计上报（尽力而为，不等待上游响应）
 */
app.post('/api/catalog/impression', async (req, res) => {
  try {
    const body = req.body && typeof req.body === 'object' ? req.body : {};
    const category = String(body.category || 'recommend');
    const impression = body.impression && typeof body.impression === 'object' ? body.impression : body;
    res.json({ success: true });
    if (impression && impression.group_id) {
      dramaService.reportCatalogImpression({ category, impression, accountToken: accountToken(req) }).catch(() => {});
    }
  } catch {
    res.json({ success: true });
  }
});

/**
 * 1.1 官方筛选页（筛选条件 + 海报列表）
 */
app.get('/api/filters/list', async (req, res) => {
  res.set('Cache-Control', 'no-store');
  try {
    const { page } = req.query;
    const filterKeys = ['genre', 'sort', 'category_dim_theme', 'category_dim_role', 'category_dim_epoch', 'category_dim_art_style', 'gender', 'online_time', 'content_type', 'update_status', 'creation_status'];
    const filters = {};
    for (const key of filterKeys) {
      const raw = req.query[key];
      if (Array.isArray(raw)) {
        const values = raw.filter(value => typeof value === 'string' && value).slice(0, 30);
        if (values.length) filters[key] = values;
      } else if (typeof raw === 'string' && raw) {
        filters[key] = raw;
      }
    }
    const genre = Array.isArray(filters.genre) ? filters.genre[0] : (filters.genre || 'short_play');
    const data = await dramaService.filterCatalog({ page, genre, filters });
    if (data && Array.isArray(data.results)) {
      const identity = requestIdentity(req);
      data.results = data.results.map(item => {
        const progress = item?.series_id ? storeService.getSeriesProgress(item.series_id, identity) : null;
        if (!progress) return item;
        return { ...item, saved_progress: { episode_index: Number(progress.episode_index) || 1, position_sec: Number(progress.position_sec) || 0 } };
      });
    }
    res.json(data);
  } catch (err) {
    sendApiError(res, err);
  }
});

/**
 * 1.2 官方榜单（分类 / 榜单类型 / 频道 + 海报列表）
 */
app.get('/api/rankings/meta', async (_req, res) => {
  res.set('Cache-Control', 'no-store');
  try {
    res.json(await dramaService.getRankingMeta());
  } catch (err) {
    sendApiError(res, err);
  }
});

app.get('/api/rankings/list', async (req, res) => {
  res.set('Cache-Control', 'no-store');
  try {
    const { group, board, gender, page } = req.query;
    const data = await dramaService.getRankings({ group, board, gender, page });
    if (data && Array.isArray(data.results)) {
      const identity = requestIdentity(req);
      data.results = data.results.map(item => {
        const progress = item?.series_id ? storeService.getSeriesProgress(item.series_id, identity) : null;
        if (!progress) return item;
        return { ...item, saved_progress: { episode_index: Number(progress.episode_index) || 1, position_sec: Number(progress.position_sec) || 0 } };
      });
    }
    res.json(data);
  } catch (err) {
    sendApiError(res, err);
  }
});

/**
 * 2. 搜索短剧
 */
app.get('/api/search', async (req, res) => {
  try {
    const { keyword, page } = req.query;
    const data = await dramaService.search(keyword, page);
    res.json(data);
  } catch (err) {
    sendApiError(res, err);
  }
});

/**
 * 2.0 搜索联想词
 */
app.get('/api/search/suggest', async (req, res) => {
  res.set('Cache-Control', 'no-store');
  try {
    const keyword = typeof req.query.keyword === 'string' ? req.query.keyword : '';
    if (!keyword.trim()) return res.json({ success: true, results: [] });
    if (keyword.trim().length > 80) return res.status(400).json({ error: '搜索词需为 1 至 80 字的文本' });
    res.json(await dramaService.suggest(keyword));
  } catch (err) {
    sendApiError(res, err);
  }
});

/**
 * 2.1 榜单随机获取一部短剧
 */
app.get('/api/random/series', async (req, res) => {
  res.set('Cache-Control', 'no-store');
  try {
    const { category, genre, exclude } = req.query;
    res.json(await dramaService.randomSeries({ category, genre, exclude }));
  } catch (err) {
    sendApiError(res, err);
  }
});

/**
 * 3. 获取剧集详情及全部分集列表
 */
app.get('/api/series/:seriesId/related', async (req, res) => {
  res.set('Cache-Control', 'no-store');
  try {
    res.json(await dramaService.getRelatedWorks(req.params.seriesId));
  } catch (err) {
    sendApiError(res, err);
  }
});

app.get('/api/series/:seriesId/schedule', async (req, res) => {
  res.set('Cache-Control', 'no-store');
  try {
    res.json(await dramaService.getUpcomingSchedule(req.params.seriesId));
  } catch (err) {
    res.json({ success: true, publish_at: 0 });
  }
});

app.get('/api/series/:seriesId', async (req, res) => {
  res.set('Cache-Control', 'no-store');
  try {
    const { seriesId } = req.params;
    const detail = await dramaService.getSeriesDetail(seriesId);
    // 注入当前账号或设备串号自己的本地观看历史及收藏状态
    const identity = requestIdentity(req);
    const token = accountToken(req);
    const localProgress = storeService.getSeriesProgress(seriesId, identity);
    let savedProgress = localProgress;
    // 同一账号跨端续播：手机/平板直接更新官方云端历史，TV/网页通过 NAS 读取；
    // 云端进度比 NAS 本地记录新时，用云端集数和位置作为 saved_progress。
    if (token) {
      const cloudProgress = await getCloudHistoryProgress(token, seriesId);
      if (cloudProgress && Number(cloudProgress.updated_at) > Number(localProgress?.updated_at || 0)) {
        savedProgress = {
          ...(localProgress || {}),
          series_id: String(seriesId),
          series_title: localProgress?.series_title || detail.series_title || '',
          cover: localProgress?.cover || detail.cover || '',
          episode_index: Number(cloudProgress.episode_index) || 1,
          vid: cloudProgress.vid || localProgress?.vid || '',
          position_sec: Number(cloudProgress.position_sec) || 0,
          duration_sec: Number(cloudProgress.duration_sec) || 0,
          updated_at: Number(cloudProgress.updated_at) || 0,
        };
      }
    }
    const watchedIndexes = storeService.getWatchedSet(seriesId, identity);
    if (savedProgress) {
      savedProgress = { ...savedProgress, watched_indexes: watchedIndexes };
    } else if (watchedIndexes.length) {
      savedProgress = { series_id: String(seriesId), episode_index: 0, position_sec: 0, watched_indexes: watchedIndexes };
    }
    const isFav = storeService.isFavorite(seriesId, identity);
    res.json({
      ...detail,
      saved_progress: savedProgress,
      is_favorite: isFav
    });
  } catch (err) {
    sendApiError(res, err);
  }
});

/**
 * 4. 解析单集播放元信息
 */
app.get('/api/play/:vid', async (req, res) => {
  try {
    const { vid } = req.params;
    const { quality } = req.query;
    const playInfo = await dramaService.getPlayInfo(vid, quality);
    res.json(playInfo);
  } catch (err) {
    sendApiError(res, err);
  }
});

/**
 * 5. 本地流媒体解密播放代理 (核心)
 * 支持 Range 请求，边下边解边播，支持预加载
 */
app.post('/api/prefetch/:vid', (req, res) => {
  const { vid } = req.params;
  if (!/^\d{1,30}$/.test(vid)) return res.status(400).json({ error: '无效的分集编号' });
  const quality = typeof req.query?.quality === 'string' ? req.query.quality : 'auto';
  streamService.prefetch(vid, quality, true, 45000, req.query?.hevc !== '0');
  res.sendStatus(202);
});

app.post('/api/prefetch-home', (req, res) => {
  try {
    const vids = Array.isArray(req.body?.vids) ? req.body.vids : [];
    const result = streamService.prefetchHome(vids, req.body?.quality || 'auto', req.body?.hevc !== false);
    res.status(202).json({ ok: true, ...result });
  } catch (err) {
    sendApiError(res, err);
  }
});

app.post('/api/prefetch-media/:vid', (req, res) => {
  const { vid } = req.params;
  if (!/^\d{1,30}$/.test(vid)) return res.status(400).json({ error: '无效的分集编号' });
  const allowHevc = req.query?.hevc !== '0';
  const quality = typeof req.query?.quality === 'string' ? req.query.quality : 'auto';
  const result = streamService.prefetchMedia(vid, quality, allowHevc);
  res.status(result?.status === 'cached' ? 200 : 202).json({ ok: true, status: result?.status || 'scheduled' });
});

app.get('/api/stream/:vid', (req, res) => {
  const { vid } = req.params;
  streamService.handleStream(req, res, vid);
});

// 缓存状态与清理（TTL 默认 30 分钟、容量上限默认 20GB、预取后续默认 2 集）
app.get('/api/cache/status', async (_req, res) => {
  res.set('Cache-Control', 'no-store');
  try {
    res.json({ success: true, ...(await streamService.cacheStatus()) });
  } catch (err) {
    sendApiError(res, err);
  }
});

app.post('/api/cache/clear', async (_req, res) => {
  res.set('Cache-Control', 'no-store');
  try {
    streamService.cache.clear();
    streamService.fragmentCache.clear();
    streamService.plans.clear();
    await streamService.clearDiskCache();
    res.json({ success: true });
  } catch (err) {
    sendApiError(res, err);
  }
});

// 前端配置（APP 下载地址等，APP 先预留配置入口）
app.get('/api/config', (_req, res) => {
  res.set('Cache-Control', 'no-store');
  res.json({
    androidAppUrl: String(process.env.ANDROID_APP_URL || '').trim(),
    publicBaseUrl: String(process.env.PUBLIC_BASE_URL || '').trim(),
    cacheTtlMinutes: Math.max(1, Number(process.env.CACHE_TTL_MINUTES) || 30),
    prefetchNext: Math.max(0, Number(process.env.PREFETCH_NEXT ?? 2) || 0),
    cacheMaxGb: Number(process.env.CACHE_MAX_GB) || 20,
  });
});

/**
 * 6. 播放进度与历史
 */
app.get('/api/preferences', (req, res) => res.json(storeService.getPreferences(requestIdentity(req))));
app.post('/api/preferences', async (req, res) => {
  try { res.json(await storeService.updatePreferences(req.body, requestIdentity(req))); }
  catch (err) { sendApiError(res, err); }
});

app.get('/api/search-history', (req, res) => res.json(storeService.getSearchHistory(requestIdentity(req))));
app.post('/api/search-history', async (req, res) => {
  try {
    res.json(await storeService.updateSearchHistory(req.body?.action, req.body?.keyword, requestIdentity(req)));
  } catch (err) {
    sendApiError(res, err);
  }
});

app.get('/api/history', (req, res) => {
  res.json(storeService.getHistory(requestIdentity(req)));
});

// 多端已看集合同步（手机/平板直连红果，按红果用户 ID 自动建配置并合并；私人 NAS 不做鉴权）
app.post('/api/watched/sync', async (req, res) => {
  res.set('Cache-Control', 'no-store');
  try {
    const body = req.body || {};
    const userId = String(body.user_id ?? body.userId ?? '').trim();
    if (!/^[A-Za-z0-9_-]{1,64}$/.test(userId)) {
      return res.status(400).json({ success: false, error: '无效的红果用户 ID' });
    }
    const incoming = body.series && typeof body.series === 'object' && !Array.isArray(body.series)
      ? body.series
      : {};
    const merged = await storeService.mergeWatched(`account:${userId}`, incoming);
    res.json({ success: true, user_id: userId, series: merged, updated_at: Date.now() });
  } catch (err) {
    res.status(400).json({ success: false, error: err?.message || '同步已看集合失败' });
  }
});

app.post('/api/reservations', async (req, res) => {
  res.set('Cache-Control', 'no-store');
  try {
    const token = accountToken(req);
    if (!token) return res.status(401).json({ success: false, error: '请先登录红果账号' });
    const hasItemId = req.body?.itemId !== undefined && req.body?.itemId !== null && String(req.body?.itemId).trim() !== '';
    const itemId = String(req.body?.itemId || req.body?.seriesId || '').trim();
    if (!/^\d{1,30}$/.test(itemId)) return res.status(400).json({ success: false, error: '预约剧集编号无效' });
    const reserved = req.body?.reserved !== false;
    const online = req.body?.online !== false;
    const service = accountService.getAccountService(token);
    const result = await service.setReservation({ itemId, reserved, online, byReservationItem: hasItemId });
    res.json({ success: true, reserved, ...result });
  } catch (err) {
    sendAuthError(res, err);
  }
});

app.delete('/api/reservations/:id', async (req, res) => {
  res.set('Cache-Control', 'no-store');
  try {
    const token = accountToken(req);
    if (!token) return res.status(401).json({ success: false, error: '请先登录红果账号' });
    const itemId = String(req.params.id || '').trim();
    if (!/^\d{1,30}$/.test(itemId)) return res.status(400).json({ success: false, error: '预约剧集编号无效' });
    const service = accountService.getAccountService(token);
    const result = await service.setReservation({ itemId, reserved: false, online: req.query.online !== '0', byReservationItem: true });
    res.json({ success: true, reserved: false, ...result });
  } catch (err) {
    sendAuthError(res, err);
  }
});

app.get('/api/reservations', async (req, res) => {
  res.set('Cache-Control', 'no-store');
  try {
    const token = accountToken(req);
    if (!token) return res.status(401).json({ success: false, error: '请先登录红果账号' });
    const page = Math.max(1, Math.min(100, Number(req.query.page) || 1));
    const offset = (page - 1) * 20;
    const online = req.query.online === '1' || req.query.online === 'true';
    const service = accountService.getAccountService(token);
    const result = await service.getReservations({ online, offset });
    const items = Array.isArray(result?.items) ? result.items : [];
    res.json({
      success: true,
      results: items.map(item => ({
        series_id: String(item.series_id || ''),
        series_title: item.series_title || '',
        cover: item.cover || '',
        episode_count: Number(item.total) || 0,
        description: item.intro || '',
        source: 'reservation',
        reservation_id: String(item.reservationId || item.series_id || ''),
        online: !!item.online,
        note: item.note || '',
        publish_at: Number(item.publishAt) || 0,
      })),
      page,
      hasMore: !!result?.hasMore,
      onlineTotal: Number(result?.onlineTotal) || 0,
      offlineTotal: Number(result?.offlineTotal) || 0,
    });
  } catch (err) {
    sendAuthError(res, err);
  }
});

app.post('/api/progress', async (req, res) => {
  try {
    const item = req.body;
    const updated = await storeService.updateProgress(item, requestIdentity(req));
    // TV/网页端保存本地进度后，后台异步同步到官方云端账号历史（网页端已自行调用
    // /api/account/progress 时会带 cloud_synced=true 跳过，避免重复上报）。
    queueCloudProgressSync(accountToken(req), updated, item);
    res.json({ success: true, progress: updated });
  } catch (err) {
    sendApiError(res, err);
  }
});

/**
 * 6.1 官方红果账号观看历史与进度同步（与手机端双向同步）
 */
app.get('/api/account/history', async (req, res) => {
  res.set('Cache-Control', 'no-store');
  try {
    const token = accountToken(req);
    if (!token) return res.status(401).json({ success: false, error: '请先登录红果账号' });
    const service = accountService.getAccountService(token);
    const refresh = req.query.refresh === '1' || req.query.refresh === 'true';
    const result = await service.history({ refresh });
    if (result?.success === false) {
      return res.status(400).json({ success: false, error: result.error || '读取历史记录失败，请稍后重试' });
    }
    if (result?.signedIn === false) {
      return res.status(401).json({ success: false, error: '账号会话已失效，请重新登录' });
    }
    const items = Array.isArray(result?.results) ? result.results : [];
    res.json({
      success: true,
      warning: result?.warning || '',
      results: items.map(item => ({
        series_id: String(item.series_id || ''),
        series_title: item.series_title || '',
        cover: normalizeCover(item.cover || ''),
        episode_count: Number(item.total) || 0,
        episode_index: Number(item.vid_index) || 1,
        vid: String(item.episode_id || ''),
        position_sec: Number(item.currentTime) || 0,
        duration_sec: Number(item.duration) || 0,
        updated_at: Number(item.updatedAt) || 0,
        source: 'account-history',
      })),
    });
  } catch (err) {
    sendAuthError(res, err);
  }
});

app.post('/api/account/progress', async (req, res) => {
  res.set('Cache-Control', 'no-store');
  try {
    const token = accountToken(req);
    if (!token) return res.status(401).json({ success: false, error: '请先登录红果账号' });
    const body = req.body || {};
    const seriesId = String(body.series_id || body.seriesId || '').trim();
    const vid = String(body.vid || '').trim();
    const index = Math.floor(Number(body.episode_index ?? body.episodeIndex) || 0);
    const position = Number(body.position_sec ?? body.positionSec);
    const duration = Number(body.duration_sec ?? body.durationSec);
    if (!/^\d{6,30}$/.test(seriesId) || !/^\d{1,30}$/.test(vid) || index < 1
        || !Number.isFinite(position) || position < 0
        || !Number.isFinite(duration) || duration < 0
        || (duration > 0 && position > duration + 1)) {
      return res.status(400).json({ success: false, error: '观看进度参数无效' });
    }
    const service = accountService.getAccountService(token);
    const status = await service.status();
    if (!status?.signedIn || !status.account?.id) {
      return res.status(401).json({ success: false, error: '账号会话已失效，请重新登录' });
    }
    let syncId = status.progress?.syncId || '';
    if (!syncId) {
      const enabled = service.setProgressSync(String(status.account.id), true);
      syncId = enabled?.progress?.syncId || '';
    }
    if (!syncId) return res.status(500).json({ success: false, error: '无法开启红果观看进度同步' });
    const episodeCount = Math.max(index, Math.min(2000, Math.floor(Number(body.episode_count ?? body.total) || index)));
    const episodes = Array.from({ length: episodeCount }, (_, i) => ({
      vid_index: i + 1,
      vid: i + 1 === index ? vid : '',
    }));
    if (!episodes.some(ep => ep.vid_index === index && ep.vid === vid)) {
      return res.status(400).json({ success: false, error: '分集编号与集数不一致' });
    }
    const series = {
      series_id: seriesId,
      series_title: String(body.series_title || ''),
      episodes,
    };
    const result = await service.reportProgress(syncId, series, index, position, duration);
    res.json({ success: true, synced: true, progress: result?.progress || null });
  } catch (err) {
    sendAuthError(res, err);
  }
});

app.post('/api/account/history/delete', async (req, res) => {
  res.set('Cache-Control', 'no-store');
  try {
    const token = accountToken(req);
    if (!token) return res.status(401).json({ success: false, error: '请先登录红果账号' });
    const raw = req.body?.series_ids ?? req.body?.seriesIds ?? req.body?.ids ?? [];
    const ids = [...new Set((Array.isArray(raw) ? raw : [raw])
      .map(value => String(value ?? '').trim())
      .filter(value => /^\d{1,30}$/.test(value) && /[1-9]/.test(value)))].slice(0, 50);
    if (!ids.length) return res.status(400).json({ success: false, error: '请选择要删除的历史记录' });
    const service = accountService.getAccountService(token);
    const result = await service.deleteHistory(ids);
    if (!result?.success) {
      return res.status(400).json({
        success: false,
        error: result?.error || '删除云端观看记录失败，请稍后重试',
        remainingIds: Array.isArray(result?.remainingIds) ? result.remainingIds : [],
      });
    }
    const identity = requestIdentity(req);
    await storeService.deleteHistory(ids, identity);
    const accountId = accountService.getAccountId(token);
    if (accountId) cloudProgressHistoryCache.delete(accountId);
    res.json({
      success: true,
      deletedIds: Array.isArray(result?.deletedIds) && result.deletedIds.length ? result.deletedIds : ids,
      remainingIds: Array.isArray(result?.remainingIds) ? result.remainingIds : [],
    });
  } catch (err) {
    sendAuthError(res, err);
  }
});

app.post('/api/history/delete', async (req, res) => {
  try {
    const raw = req.body?.series_ids ?? req.body?.seriesIds ?? req.body?.ids ?? [];
    const ids = [...new Set((Array.isArray(raw) ? raw : [raw])
      .map(value => String(value ?? '').trim())
      .filter(value => /^\d{1,30}$/.test(value) && /[1-9]/.test(value)))].slice(0, 50);
    if (!ids.length) return res.status(400).json({ success: false, error: '请选择要删除的历史记录' });
    const result = await storeService.deleteHistory(ids, requestIdentity(req));
    res.json({ success: true, deletedIds: result?.deletedIds || ids });
  } catch (err) {
    sendApiError(res, err);
  }
});

app.post('/api/account/history/sync-local', async (req, res) => {
  res.set('Cache-Control', 'no-store');
  try {
    const token = accountToken(req);
    if (!token) return res.status(401).json({ success: false, error: '请先登录红果账号' });
    const service = accountService.getAccountService(token);
    const status = await service.status();
    if (!status?.signedIn || !status.account?.id) {
      return res.status(401).json({ success: false, error: '账号会话已失效，请重新登录' });
    }
    const identity = requestIdentity(req);
    const isWebClient = String(req.headers['x-client-type'] || '').toLowerCase() === 'web';
    // 与手机/平板端一致：登录后不再把未登录期间的无账号历史合并到账户历史，直接清除本机无账号历史
    const deviceId = accountService.normalizeDeviceId(req.headers['x-device-id']);
    if (deviceId) await storeService.clearHistoryForIdentity(`device:${deviceId}`);
    if (isWebClient && storeService.getLegacyMigrationHistory().length) await storeService.consumeLegacyHistory();
    // 仅同步当前登录账号自己的本机历史到云端账号历史
    const localItems = storeService.getHistory(identity).map(item => ({
      series_id: item.series_id,
      series_title: item.series_title,
      item_id: item.vid,
      vid_index: Number(item.episode_index) || 1,
      currentTime: Number(item.position_sec) || 0,
      duration: Number(item.duration_sec) || 0,
      total: Math.max(
        Number(item.episode_count) || 0,
        Number(item.episode_index) || 0,
        ...(Array.isArray(item.watched_indexes) ? item.watched_indexes.map(v => Number(v) || 0) : []),
      ),
      updatedAt: Number(item.updated_at) || 0,
    })).filter(item => item.updatedAt > 0 && item.item_id);
    if (!localItems.length) {
      return res.json({ success: true, uploaded: 0, skipped: 0, failed: 0, unverified: 0, total: 0, migrated: 0 });
    }
    const result = await service.uploadLocalHistory(String(status.account.id), localItems);
    if (result?.success === false) {
      return res.status(400).json({ success: false, error: result.error || '同步本机历史到账号失败' });
    }
    res.json({
      success: true,
      uploaded: Number(result?.uploaded) || 0,
      skipped: Number(result?.skipped) || 0,
      unverified: Number(result?.unverified) || 0,
      failed: Number(result?.failed) || 0,
      total: Number(result?.total) || 0,
      migrated: 0,
    });
  } catch (err) {
    sendAuthError(res, err);
  }
});

/**
 * 7. 收藏夹管理
 */
app.get('/api/favorites', (req, res) => {
  if (!accountToken(req)) return res.status(401).json({ success: false, error: '请先登录红果账号' });
  res.json(storeService.getFavorites(requestIdentity(req)));
});

app.post('/api/favorites/toggle', async (req, res) => {
  if (!accountToken(req)) return res.status(401).json({ success: false, error: '请先登录红果账号' });
  try {
    const isFav = await storeService.toggleFavorite(req.body, requestIdentity(req));
    res.json({ success: true, is_favorite: isFav });
  } catch (err) {
    sendApiError(res, err);
  }
});

/**
 * 7.1 官方红果账号收藏（云端书架 + 收藏夹）
 */
app.get('/api/account/favorites', async (req, res) => {
  res.set('Cache-Control', 'no-store');
  try {
    const token = accountToken(req);
    if (!token) return res.status(401).json({ success: false, error: '请先登录红果账号' });
    const service = accountService.getAccountService(token);
    const result = await service.favorites();
    if (result?.success === false) {
      return res.status(400).json({
        success: false,
        signedIn: result.signedIn !== false,
        error: result.error || result.warning || '读取收藏失败，请稍后重试',
      });
    }
    const items = Array.isArray(result?.results) ? result.results : [];
    res.json({
      success: true,
      signedIn: result?.signedIn !== false,
      complete: result?.complete !== false,
      warning: result?.warning || '',
      results: items.map(item => ({
        series_id: String(item.series_id || ''),
        series_title: item.series_title || '',
        cover: normalizeCover(item.cover || ''),
        episode_count: Number(item.total) || 0,
        description: item.intro || '',
        source: 'account-favorite',
        on_shelf: !!item.onShelf,
        folder_names: Array.isArray(item.folderNames) ? item.folderNames : [],
        collected_at: Number(item.collectedAt) || 0,
      })),
    });
  } catch (err) {
    sendAuthError(res, err);
  }
});

app.post('/api/account/favorites/toggle', async (req, res) => {
  res.set('Cache-Control', 'no-store');
  try {
    const token = accountToken(req);
    if (!token) return res.status(401).json({ success: false, error: '请先登录红果账号' });
    const seriesId = String(req.body?.seriesId ?? req.body?.series_id ?? '').trim();
    if (!/^\d{1,30}$/.test(seriesId)) return res.status(400).json({ success: false, error: '短剧编号无效' });
    const favorite = req.body?.favorite !== false;
    const service = accountService.getAccountService(token);
    const result = await service.setFavorite(seriesId, favorite);
    if (result?.success === false || result?.confirmed === false) {
      return res.status(400).json({ success: false, error: result?.error || (favorite ? '加入收藏失败' : '取消收藏失败') });
    }
    res.json({ success: true, is_favorite: favorite === true, confirmed: result?.confirmed !== false });
  } catch (err) {
    sendAuthError(res, err);
  }
});

/**
 * 7.2 官方红果账号剧集点赞
 */
app.get('/api/account/likes', async (req, res) => {
  res.set('Cache-Control', 'no-store');
  try {
    const token = accountToken(req);
    if (!token) return res.status(401).json({ success: false, signedIn: false, error: '请先登录红果账号' });
    const service = accountService.getAccountService(token);
    const result = await service.likeSeriesIds();
    if (result?.success === false) {
      return res.status(400).json({ success: false, signedIn: result.signedIn !== false, error: result.error || '读取点赞失败，请稍后重试' });
    }
    const ids = Array.isArray(result?.series_ids) ? result.series_ids.map(String) : [];
    res.json({
      success: true,
      signedIn: result?.signedIn !== false,
      series_ids: ids,
      results: ids.map(series_id => ({ series_id })),
    });
  } catch (err) {
    sendAuthError(res, err);
  }
});

app.post('/api/account/likes/toggle', async (req, res) => {
  res.set('Cache-Control', 'no-store');
  try {
    const token = accountToken(req);
    if (!token) return res.status(401).json({ success: false, signedIn: false, error: '请先登录红果账号' });
    const seriesId = String(req.body?.seriesId ?? req.body?.series_id ?? '').trim();
    if (!/^\d{1,30}$/.test(seriesId)) return res.status(400).json({ success: false, error: '短剧编号无效' });
    const videoId = String(req.body?.videoId ?? req.body?.video_id ?? '').trim();
    const liked = req.body?.liked !== false;
    const service = accountService.getAccountService(token);
    const result = await service.setSeriesLike({ seriesId, videoId: /^\d{1,30}$/.test(videoId) ? videoId : '', liked });
    if (result?.success === false) {
      return res.status(400).json({ success: false, error: result?.error || (liked ? '点赞失败' : '取消点赞失败') });
    }
    res.json({ success: true, is_liked: liked === true });
  } catch (err) {
    sendAuthError(res, err);
  }
});

/**
 * 8. 剧星榜（演员排行榜）
 */
app.get('/api/actors/ranking', async (req, res) => {
  try {
    const { page, limit, gender } = req.query;
    const data = await dramaService.getActorRankings({ page, limit, gender });
    res.json(data);
  } catch (err) {
    sendApiError(res, err);
  }
});

/**
 * 9. 演员个人主页详情
 */
app.get('/api/actors/:actorId', async (req, res) => {
  try {
    const { actorId } = req.params;
    const data = await dramaService.getActorDetail(actorId);
    res.json(data);
  } catch (err) {
    sendApiError(res, err);
  }
});

/**
 * 10. 演员参演短剧作品列表
 */
app.get('/api/actors/:actorId/works', async (req, res) => {
  try {
    const { actorId } = req.params;
    const { count, offset } = req.query;
    const data = await dramaService.getActorWorks(actorId, { count, offset });
    res.json(data);
  } catch (err) {
    sendApiError(res, err);
  }
});

/**
 * 10.1 角色榜虚拟角色的参演短剧作品列表
 */
app.get('/api/characters/:characterId/works', async (req, res) => {
  try {
    const { characterId } = req.params;
    const data = await dramaService.getCharacterWorks(characterId);
    res.json(data);
  } catch (err) {
    sendApiError(res, err);
  }
});

/**
 * 11. 前端播放器核心事件/报错上报日志接口
 */
app.post('/api/client-log', (req, res) => {
  const { level = 'INFO', tag = 'ClientPlayer', message, extra } = req.body || {};
  if (message && typeof message === 'string') {
    const cleanMsg = message.slice(0, 500);
    if (level === 'ERROR') logger.error(tag, cleanMsg, extra);
    else if (level === 'WARN') logger.warn(tag, cleanMsg, extra);
    else logger.info(tag, cleanMsg, extra);
  }
  res.json({ success: true });
});

/**
 * 9. 系统诊断与日志排查接口
 */
app.get('/api/system/logs', (req, res) => {
  const limit = Math.min(500, Math.max(10, Number(req.query?.limit) || 100));
  res.json({
    logFile: logger.getLogFilePath(),
    logDir: logger.getLogDir(),
    recent: logger.getRecentLogs(limit)
  });
});

async function openSystemPath(targetPath, isDirectory = false) {
  if (process.env.NODE_ENV === 'test' || Boolean(process.env.CI)) {
    return true;
  }
  let opened = false;
  try {
    const electron = require('electron');
    if (electron?.shell?.openPath) {
      const errMsg = await electron.shell.openPath(targetPath);
      if (!errMsg) {
        opened = true;
      } else {
        logger.warn('System', `electron.shell.openPath 失败: ${errMsg}，尝试系统命令回退`);
      }
    }
  } catch (_) {}

  if (!opened) {
    try {
      const { spawn } = require('node:child_process');
      let child;
      if (process.platform === 'win32') {
        if (isDirectory) {
          child = spawn('explorer', [targetPath], { detached: true, stdio: 'ignore' });
        } else {
          child = spawn('notepad', [targetPath], { detached: true, stdio: 'ignore' });
        }
      } else if (process.platform === 'darwin') {
        child = spawn('open', [targetPath], { detached: true, stdio: 'ignore' });
      } else {
        child = spawn('xdg-open', [targetPath], { detached: true, stdio: 'ignore' });
      }
      if (child) {
        // A missing launcher (e.g. no xdg-open on Linux) is reported asynchronously
        // as an 'error' event; without a listener it crashes the whole server.
        child.on('error', err => {
          logger.error('System', `调用系统命令打开路径失败: ${err.message}`);
        });
        if (typeof child.unref === 'function') child.unref();
      }
      opened = true;
    } catch (err) {
      logger.error('System', `调用系统命令打开路径失败: ${err.message}`);
    }
  }
  return opened;
}

app.post('/api/system/open-log-dir', async (req, res) => {
  try {
    const fs = require('node:fs');
    const logDir = logger.getLogDir();
    if (!fs.existsSync(logDir)) {
      fs.mkdirSync(logDir, { recursive: true });
    }
    await openSystemPath(logDir, true);
    res.json({ success: true, logDir });
  } catch (err) {
    logger.error('System', `打开日志目录失败: ${err.message}`);
    res.status(500).json({ error: '无法打开日志目录' });
  }
});

app.post('/api/system/open-log-file', async (req, res) => {
  try {
    const fs = require('node:fs');
    const logFile = logger.getLogFilePath();
    const logDir = logger.getLogDir();
    if (!fs.existsSync(logDir)) {
      fs.mkdirSync(logDir, { recursive: true });
    }
    if (!fs.existsSync(logFile)) {
      fs.writeFileSync(logFile, '', 'utf8');
    }
    await openSystemPath(logFile, false);
    res.json({ success: true, logFile });
  } catch (err) {
    logger.error('System', `打开日志文件失败: ${err.message}`);
    res.status(500).json({ error: '无法打开日志文件' });
  }
});

app.use('/api', (req, res) => res.status(404).json({ error: '接口不存在' }));

app.use((error, req, res, next) => {
  if (res.headersSent) return next(error);
  sendApiError(res, error);
});

// 前端 SPA 页面兜底
app.use((req, res) => {
  res.sendFile(path.join(clientDir, 'index.html'));
});

// 启动服务函数封装
async function startServer(preferredPort = PORT) {
  initSourcePackService();
  streamService.startCacheMaintenance();
  function listen(port) {
    return new Promise((resolve, reject) => {
      const server = http.createServer(app);
      const onError = error => {
        server.removeListener('listening', onListening);
        reject(error);
      };
      const onListening = () => {
        server.removeListener('error', onError);
        resolve(server);
      };
      // Express 5 also invokes its listen callback on failure. Only the actual
      // listening event guarantees that server.address() is available.
      server.once('error', onError);
      server.once('listening', onListening);
      server.listen(port, HOST);
    });
  }

  let server;
  try {
    server = await listen(preferredPort);
  } catch (error) {
    if (error.code !== 'EADDRINUSE') throw error;
    logger.warn('Server', `端口 ${preferredPort} 已被占用，尝试使用动态空闲端口...`);
    server = await listen(0);
  }
  const actualPort = server.address().port;
  logger.info('Server', `🚀 红果开源播放器服务已启动: http://${HOST}:${actualPort}`);
  logger.info('Server', `📄 运行日志文件: ${logger.getLogFilePath()}`);
  return { app, server, port: actualPort };
}

// CLI 直接运行模式
if (require.main === module) {
  startServer().then(({ port }) => {
    if (process.argv.includes('--open') || process.env.HONGGUO_AUTO_OPEN === '1') {
      const url = `http://127.0.0.1:${port}`;
      const cmd = process.platform === 'darwin' ? `open "${url}"` :
                  process.platform === 'win32' ? `start "" "${url}"` :
                  `xdg-open "${url}"`;
      require('child_process').exec(cmd, (err) => {
        if (err) logger.warn('Server', `无法自动打开浏览器: ${err.message}`);
      });
    }
  }).catch((err) => {
    console.error('启动服务失败:', err);
    process.exit(1);
  });
}

module.exports = { app, startServer };
