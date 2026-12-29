// SPDX-License-Identifier: GPL-3.0-only
'use strict';

/**
 * 多客户端红果账号会话（方案 A）：
 * - 客户端仅在本地缓存不透明 session token；
 * - 服务端按 token 的 SHA-256 索引，AES-256-GCM 加密保存上游登录凭据；
 * - 每个客户端/设备各自独立登录、退出，互不影响。
 */
const fs = require('node:fs');
const path = require('node:path');
const { randomBytes, randomUUID, createHash, createCipheriv, createDecipheriv } = require('node:crypto');
const { createAccountService, safeMessage } = require('../native/account-session');

const DATA_DIR = process.env.HONGGUO_DATA_DIR || path.join(__dirname, '../../../data');
const ACCOUNT_DIR = path.join(DATA_DIR, 'account');
const SESSIONS_FILE = path.join(ACCOUNT_DIR, 'sessions.json');
const KEY_FILE = path.join(ACCOUNT_DIR, 'master.key');
const SESSION_TTL_MS = Math.max(1, Number(process.env.HONGGUO_ACCOUNT_SESSION_TTL_DAYS) || 30) * 24 * 60 * 60 * 1000;
const PENDING_TTL_MS = 10 * 60 * 1000;
const TOKEN_RE = /^[A-Za-z0-9_-]{32,128}$/;
const DEVICE_ID_RE = /^[A-Za-z0-9_-]{8,64}$/;

function normalizeDeviceId(value) {
  const text = String(value || '').trim();
  return DEVICE_ID_RE.test(text) ? text : '';
}

function describeClientDevice(input = {}) {
  const ua = String(input.userAgent || '');
  const platform = String(input.platform || '').trim().toLowerCase().slice(0, 20) || 'web';
  let os = '未知系统';
  if (/iPhone|iPad|iPod/i.test(ua)) os = 'iOS';
  else if (/Android/i.test(ua)) os = 'Android';
  else if (/Windows/i.test(ua)) os = 'Windows';
  else if (/Mac OS X|Macintosh/i.test(ua)) os = 'macOS';
  else if (/Linux/i.test(ua)) os = 'Linux';
  let browser = '浏览器';
  if (platform === 'android' || platform === 'app') browser = 'APP';
  else if (/Edg\//i.test(ua)) browser = 'Edge';
  else if (/Chrome\//i.test(ua) && !/Chromium/i.test(ua)) browser = 'Chrome';
  else if (/Firefox\//i.test(ua)) browser = 'Firefox';
  else if (/Safari\//i.test(ua)) browser = 'Safari';
  const customName = String(input.deviceName || '').trim().slice(0, 60);
  return {
    deviceId: normalizeDeviceId(input.deviceId),
    deviceName: customName || `${os} / ${browser}`,
    devicePlatform: platform,
  };
}

let masterKey = null;
let sessions = null;
const pending = new Map();
const accountServices = new Map();

function loadMasterKey() {
  if (masterKey) return masterKey;
  const envKey = String(process.env.HONGGUO_ACCOUNT_KEY || '').trim();
  if (envKey) {
    const raw = /^[0-9a-f]{64}$/i.test(envKey) ? Buffer.from(envKey, 'hex') : Buffer.from(envKey, 'base64');
    if (raw.length !== 32) throw new Error('HONGGUO_ACCOUNT_KEY 必须为 32 字节（hex 64 位或 base64）');
    masterKey = raw;
    return masterKey;
  }
  fs.mkdirSync(ACCOUNT_DIR, { recursive: true });
  if (fs.existsSync(KEY_FILE)) {
    const raw = Buffer.from(fs.readFileSync(KEY_FILE, 'utf8').trim(), 'base64');
    if (raw.length !== 32) throw new Error('账号主密钥文件无效');
    masterKey = raw;
    return masterKey;
  }
  const key = randomBytes(32);
  const temp = `${KEY_FILE}.${process.pid}.tmp`;
  fs.writeFileSync(temp, key.toString('base64'), { mode: 0o600 });
  fs.renameSync(temp, KEY_FILE);
  try { fs.chmodSync(KEY_FILE, 0o600); } catch {}
  masterKey = key;
  return masterKey;
}

function encryptCredentials(value, aad) {
  const iv = randomBytes(12);
  const cipher = createCipheriv('aes-256-gcm', loadMasterKey(), iv);
  cipher.setAAD(Buffer.from(aad, 'utf8'));
  const data = Buffer.concat([cipher.update(JSON.stringify(value), 'utf8'), cipher.final()]);
  return { iv: iv.toString('base64'), tag: cipher.getAuthTag().toString('base64'), data: data.toString('base64') };
}

function decryptCredentials(sealed, aad) {
  const decipher = createDecipheriv('aes-256-gcm', loadMasterKey(), Buffer.from(sealed.iv, 'base64'));
  decipher.setAAD(Buffer.from(aad, 'utf8'));
  decipher.setAuthTag(Buffer.from(sealed.tag, 'base64'));
  const raw = Buffer.concat([decipher.update(Buffer.from(sealed.data, 'base64')), decipher.final()]);
  return JSON.parse(raw.toString('utf8'));
}

function hashToken(token) {
  return createHash('sha256').update(String(token)).digest('hex');
}

function loadSessions() {
  if (sessions) return sessions;
  sessions = Object.create(null);
  try {
    const parsed = JSON.parse(fs.readFileSync(SESSIONS_FILE, 'utf8'));
    if (parsed && typeof parsed === 'object' && !Array.isArray(parsed)) {
      const now = Date.now();
      for (const [key, record] of Object.entries(parsed)) {
        if (!record || typeof record !== 'object' || !record.credentials) continue;
        if (record.expiresAt && Number(record.expiresAt) <= now) continue;
        sessions[key] = record;
      }
    }
  } catch {}
  return sessions;
}

function persistSessions() {
  loadSessions();
  fs.mkdirSync(ACCOUNT_DIR, { recursive: true });
  const temp = `${SESSIONS_FILE}.${process.pid}.${randomUUID().slice(0, 8)}.tmp`;
  try {
    fs.writeFileSync(temp, JSON.stringify(sessions, null, 2), { encoding: 'utf8', mode: 0o600 });
    fs.renameSync(temp, SESSIONS_FILE);
    try { fs.chmodSync(SESSIONS_FILE, 0o600); } catch {}
  } catch {
    try { fs.rmSync(temp, { force: true }); } catch {}
  }
}

function publicAccountFromRecord(record) {
  return record && record.profile ? { ...record.profile } : null;
}

function createRecord(token, credentials, profile, device = {}) {
  const key = hashToken(token);
  const secret = credentials && typeof credentials === 'object' ? { ...credentials } : {};
  delete secret.profile;
  const now = Date.now();
  const record = {
    id: randomUUID(),
    deviceId: normalizeDeviceId(device.deviceId),
    deviceName: String(device.deviceName || '未知设备').slice(0, 80),
    devicePlatform: String(device.devicePlatform || 'web').slice(0, 20),
    createdAt: now,
    updatedAt: now,
    lastUsedAt: now,
    expiresAt: now + SESSION_TTL_MS,
    profile: profile && typeof profile === 'object' ? { ...profile } : {},
    credentials: encryptCredentials(secret, key),
  };
  const store = loadSessions();
  store[key] = record;
  persistSessions();
  return record;
}

function createSession({ credentials, profile, device = {} }) {
  const token = randomBytes(32).toString('base64url');
  const record = createRecord(token, credentials, profile, device);
  return { token, account: publicAccountFromRecord(record), sessionId: record.id };
}

function findRecord(token) {
  if (typeof token !== 'string' || !TOKEN_RE.test(token)) return null;
  const store = loadSessions();
  const key = hashToken(token);
  const record = store[key];
  if (!record) return null;
  if (record.expiresAt && Number(record.expiresAt) <= Date.now()) {
    delete store[key];
    accountServices.delete(key);
    try { persistSessions(); } catch {}
    return null;
  }
  return { key, record };
}

function getCredentials(token) {
  const found = findRecord(token);
  if (!found) return null;
  try {
    const credentials = decryptCredentials(found.record.credentials, found.key);
    return { key: found.key, record: found.record, credentials, profile: publicAccountFromRecord(found.record) };
  } catch {
    return null;
  }
}

function getAccountId(token) {
  const found = findRecord(token);
  if (!found) return '';
  const id = found.record?.profile?.id;
  return id == null ? '' : String(id).trim();
}

function touchSession(token, device = null) {
  const found = findRecord(token);
  if (!found) return null;
  const now = Date.now();
  found.record.lastUsedAt = now;
  found.record.expiresAt = now + SESSION_TTL_MS;
  if (device?.deviceId) found.record.deviceId = normalizeDeviceId(device.deviceId);
  if (device?.deviceName && !found.record.deviceName) found.record.deviceName = device.deviceName;
  try { persistSessions(); } catch {}
  return found.record;
}

function listSessions(token) {
  const current = getCredentials(token);
  if (!current) return [];
  const accountId = current.profile?.id ? String(current.profile.id) : '';
  if (!accountId) return [];
  const result = [];
  for (const [key, record] of Object.entries(loadSessions())) {
    if (!record || !record.profile || String(record.profile.id || '') !== accountId) continue;
    if (record.expiresAt && Number(record.expiresAt) <= Date.now()) continue;
    result.push({
      id: record.id || key.slice(0, 24),
      device_id: record.deviceId || '',
      device_name: record.deviceName || '未知设备',
      device_platform: record.devicePlatform || 'web',
      current: key === current.key,
      created_at: Number(record.createdAt) || 0,
      last_used_at: Number(record.lastUsedAt) || 0,
      expires_at: Number(record.expiresAt) || 0,
    });
  }
  result.sort((a, b) => (Number(b.current) - Number(a.current)) || (b.last_used_at - a.last_used_at));
  return result;
}

function revokeAllSessions(token) {
  const current = findRecord(token);
  if (!current) throw Object.assign(new Error('账号会话已失效，请重新登录'), { status: 401 });
  const accountId = current.record.profile?.id ? String(current.record.profile.id) : '';
  if (!accountId) throw Object.assign(new Error('账号信息无效，请重新登录'), { status: 401 });
  let removed = 0;
  for (const [key, record] of Object.entries(loadSessions())) {
    if (!record || String(record.profile?.id || '') !== accountId) continue;
    delete sessions[key];
    accountServices.delete(key);
    removed++;
  }
  try { persistSessions(); } catch {}
  return { success: true, removed };
}

function updateSessionName(token, sessionId, deviceName) {
  const current = findRecord(token);
  if (!current) throw Object.assign(new Error('账号会话已失效，请重新登录'), { status: 401 });
  const id = String(sessionId || '').trim();
  if (!id) throw Object.assign(new Error('设备会话编号无效'), { status: 400 });
  const name = String(deviceName == null ? '' : deviceName).replace(/[\u0000-\u001f\u007f]/g, '').trim();
  if (!name) throw Object.assign(new Error('设备标题不能为空'), { status: 400 });
  if (name.length > 30) throw Object.assign(new Error('设备标题最多 30 个字符'), { status: 400 });
  const accountId = current.record.profile?.id ? String(current.record.profile.id) : '';
  let target = null;
  for (const [key, record] of Object.entries(loadSessions())) {
    if (!record) continue;
    if (String(record.id || key.slice(0, 24)) !== id) continue;
    if (accountId && String(record.profile?.id || '') !== accountId) continue;
    target = record;
    break;
  }
  if (!target) throw Object.assign(new Error('未找到该登录设备'), { status: 404 });
  target.deviceName = name;
  target.deviceNameCustom = true;
  target.updatedAt = Date.now();
  try { persistSessions(); } catch {}
  return { success: true, id, device_name: name };
}

function revokeSessionById(token, sessionId) {
  const current = findRecord(token);
  if (!current) throw Object.assign(new Error('账号会话已失效，请重新登录'), { status: 401 });
  const id = String(sessionId || '').trim();
  if (!id) throw Object.assign(new Error('设备会话编号无效'), { status: 400 });
  const accountId = current.record.profile?.id ? String(current.record.profile.id) : '';
  let targetKey = '';
  for (const [key, record] of Object.entries(loadSessions())) {
    if (!record) continue;
    if (String(record.id || key.slice(0, 24)) !== id) continue;
    if (accountId && String(record.profile?.id || '') !== accountId) continue;
    targetKey = key;
    break;
  }
  if (!targetKey) throw Object.assign(new Error('未找到该登录设备'), { status: 404 });
  const removedCurrent = targetKey === current.key;
  delete sessions[targetKey];
  accountServices.delete(targetKey);
  try { persistSessions(); } catch {}
  return { success: true, removedCurrent, removedId: id };
}

function removeSession(token) {
  const found = findRecord(token);
  if (!found) return false;
  delete sessions[found.key];
  accountServices.delete(found.key);
  try { persistSessions(); } catch {}
  return true;
}

function updateSessionProfile(token, profile) {
  const found = findRecord(token);
  if (!found || !profile) return;
  found.record.profile = { ...found.record.profile, ...profile };
  found.record.updatedAt = Date.now();
  try { persistSessions(); } catch {}
}

function createFactory({ token = null } = {}) {
  const buffer = { value: null };
  const boundKey = token ? hashToken(token) : null;
  const adapter = {
    load() {
      if (buffer.value) return { ...buffer.value };
      if (!token) return null;
      const record = loadSessions()[boundKey];
      if (!record) return null;
      const creds = decryptCredentials(record.credentials, boundKey);
      return { ...creds, profile: record.profile };
    },
    save(credentials) {
      buffer.value = JSON.parse(JSON.stringify(credentials || {}));
      if (token) {
        const store = loadSessions();
        if (!store[boundKey]) return;
        sessions = store;
        const { profile, ...rest } = buffer.value;
        sessions[boundKey].credentials = encryptCredentials(rest, boundKey);
        if (profile) sessions[boundKey].profile = { ...sessions[boundKey].profile, ...profile };
        sessions[boundKey].updatedAt = Date.now();
        try { persistSessions(); } catch {}
      }
    },
    clear() {
      buffer.value = null;
      if (token) removeSession(token);
    },
    getSaved() {
      return buffer.value;
    },
  };
  const service = createAccountService({
    sessionAdapter: adapter,
    onAccountExpired: () => {
      if (token) removeSession(token);
    },
    onProfileUpdated: (profile) => {
      if (token && profile) updateSessionProfile(token, profile);
      else if (profile) buffer.profile = profile;
    },
  });
  return { service, adapter, buffer };
}

function createPending(kind, device = {}) {
  const loginId = randomUUID();
  const factory = createFactory();
  const ctx = {
    kind, loginId, factory, createdAt: Date.now(), serviceLoginId: '',
    device: describeClientDevice(device),
  };
  pending.set(loginId, ctx);
  return ctx;
}

function cleanupPending() {
  const now = Date.now();
  for (const [id, ctx] of pending) {
    if (now - ctx.createdAt > PENDING_TTL_MS) {
      try { ctx.factory.service.cancelLogin(); ctx.factory.service.cancelSmsLogin(); } catch {}
      pending.delete(id);
    }
  }
}

function getPending(loginId) {
  cleanupPending();
  if (typeof loginId !== 'string' || !loginId) return null;
  return pending.get(loginId) || null;
}

function finalizePending(ctx) {
  const saved = ctx.factory.adapter.getSaved();
  if (!saved || !saved.profile) {
    pending.delete(ctx.loginId);
    return null;
  }
  const { profile, ...credentials } = saved;
  // 先成功创建并保存会话，再删除待确认上下文；避免首次保存异常后上下文丢失导致必须重新发码
  const session = createSession({ credentials, profile, device: ctx.device });
  pending.delete(ctx.loginId);
  return session;
}

async function startQrLogin(device = {}) {
  cleanupPending();
  const ctx = createPending('qr', device);
  try {
    const result = await ctx.factory.service.startLogin();
    ctx.serviceLoginId = result.loginId;
    return { loginId: ctx.loginId, image: result.image, expiresIn: result.expiresIn };
  } catch (error) {
    pending.delete(ctx.loginId);
    throw error;
  }
}

async function pollQrLogin(loginId) {
  const ctx = getPending(loginId);
  if (!ctx || ctx.kind !== 'qr') throw Object.assign(new Error('扫码会话已失效，请重新获取二维码'), { status: 400 });
  const result = await ctx.factory.service.pollLogin(ctx.serviceLoginId);
  if (result?.status === 'signed-in' && result?.success !== false) {
    const session = finalizePending(ctx);
    if (!session) throw Object.assign(new Error('登录状态保存失败，请重试'), { status: 500 });
    return { success: true, status: 'signed-in', token: session.token, account: session.account };
  }
  if (result?.status === 'expired' || result?.status === 'cancelled') pending.delete(ctx.loginId);
  return result;
}

function cancelLogin(loginId) {
  const ctx = getPending(loginId);
  if (ctx) {
    try { ctx.factory.service.cancelLogin(ctx.serviceLoginId); } catch {}
    pending.delete(ctx.loginId);
  }
  return { success: true };
}

async function getLoginRegions() {
  const ctx = pending.size ? [...pending.values()][0] : null;
  // 区号列表不涉及账号数据，直接用临时会话获取。
  const temp = ctx || createPending('temp');
  try {
    const result = await temp.factory.service.getLoginRegions();
    return result;
  } finally {
    if (temp !== ctx) pending.delete(temp.loginId);
  }
}

async function sendSmsCode({ regionCode, phone, device = {} }) {
  cleanupPending();
  const ctx = createPending('sms', device);
  try {
    const result = await ctx.factory.service.sendSmsCode({ regionCode, phone });
    if (!result || result.success === false || result.status === 'cancelled') {
      pending.delete(ctx.loginId);
      return { loginId: '', ...result };
    }
    return { loginId: ctx.loginId, ...result };
  } catch (error) {
    pending.delete(ctx.loginId);
    throw error;
  }
}

async function loginWithSms({ loginId, regionCode, phone, code }) {
  const ctx = getPending(loginId);
  if (!ctx || ctx.kind !== 'sms') throw Object.assign(new Error('短信登录会话已失效，请重新获取验证码'), { status: 400 });
  const result = await ctx.factory.service.loginWithSms({ regionCode, phone, code });
  if (result?.status === 'signed-in' && result?.success !== false) {
    const session = finalizePending(ctx);
    if (!session) throw Object.assign(new Error('登录状态保存失败，请重试'), { status: 500 });
    return { ...result, token: session.token, account: session.account };
  }
  if (result?.status === 'cancelled') pending.delete(ctx.loginId);
  return { loginId: ctx.loginId, ...result };
}

async function verifySmsMfa({ loginId }) {
  const ctx = getPending(loginId);
  if (!ctx || ctx.kind !== 'sms') throw Object.assign(new Error('短信登录会话已失效，请重新获取验证码'), { status: 400 });
  const result = await ctx.factory.service.verifySmsMfa();
  if (result?.status === 'signed-in' && result?.success !== false) {
    const session = finalizePending(ctx);
    if (!session) throw Object.assign(new Error('登录状态保存失败，请重试'), { status: 500 });
    return { ...result, token: session.token, account: session.account };
  }
  if (result?.status === 'expired' || result?.status === 'cancelled') pending.delete(ctx.loginId);
  return { loginId: ctx.loginId, ...result };
}

async function getStatus(token, device = null) {
  const creds = getCredentials(token);
  if (!creds) return { success: true, signedIn: false, account: null };
  if (device) touchSession(token, describeClientDevice(device));
  const service = getAccountService(token);
  try {
    const result = await service.status();
    if (!result?.signedIn) return { success: true, signedIn: false, account: null };
    touchSession(token, device ? describeClientDevice(device) : null);
    return { success: true, signedIn: true, account: result.account };
  } catch (error) {
    return { success: true, signedIn: true, account: creds.profile, warning: safeMessage(error, '账号状态稍后同步') };
  }
}

async function logout(token) {
  if (!token) return { success: true };
  try {
    const service = getAccountService(token);
    await service.logout();
  } catch {}
  removeSession(token);
  return { success: true };
}

function getAccountService(token) {
  const found = findRecord(token);
  if (!found) throw Object.assign(new Error('账号会话已失效，请重新登录'), { status: 401 });
  let entry = accountServices.get(found.key);
  if (!entry) {
    const factory = createFactory({ token });
    entry = factory.service;
    accountServices.set(found.key, entry);
  }
  return entry;
}

const ACCOUNT_COOKIE_NAME = 'hongguo_account_token';

function cookieToken(req) {
  const raw = String(req.headers?.cookie || '');
  if (!raw) return '';
  for (const part of raw.split(';')) {
    const idx = part.indexOf('=');
    if (idx <= 0) continue;
    if (part.slice(0, idx).trim() !== ACCOUNT_COOKIE_NAME) continue;
    let value = part.slice(idx + 1).trim();
    try { value = decodeURIComponent(value); } catch {}
    if (TOKEN_RE.test(value)) return value;
  }
  return '';
}

function extractToken(req) {
  // 安卓客户端使用 Authorization Bearer；网页端登录态优先从 HttpOnly Cookie 读取，
  // Cookie 按域名共享、不按端口隔离，外网端口变化后仍能保持登录。
  const header = String(req.headers?.authorization || '');
  const match = /^Bearer\s+([A-Za-z0-9_-]{32,128})$/i.exec(header);
  return match ? match[1] : cookieToken(req);
}

function clearAllForTest() {
  pending.clear();
  accountServices.clear();
  sessions = null;
  masterKey = null;
}

module.exports = {
  ACCOUNT_COOKIE_NAME,
  SESSION_TTL_MS,
  normalizeDeviceId,
  describeClientDevice,
  listSessions,
  updateSessionName,
  revokeSessionById,
  revokeAllSessions,
  startQrLogin,
  pollQrLogin,
  cancelLogin,
  getLoginRegions,
  sendSmsCode,
  loginWithSms,
  verifySmsMfa,
  getStatus,
  logout,
  removeSession,
  getAccountService,
  getAccountId,
  extractToken,
  safeMessage,
  clearAllForTest,
};
