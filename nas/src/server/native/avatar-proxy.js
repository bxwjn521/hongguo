// 账号头像代理：官方头像地址是带签名时效的 HEIC，Web/部分电视无法直接显示与长期使用。
// 下载后转成 JPEG 并缓存，统一给 Web 与 App 提供可访问的头像地址。
const axios = require('axios');
const fs = require('node:fs');
const os = require('node:os');
const path = require('node:path');
const { execFile } = require('node:child_process');
const { createHash } = require('node:crypto');

const ALLOWED_HOST = /(^|\.)(fqnovelpic\.com|byteimg\.com|byteacctimg\.com|douyinpic\.com|douyincdn\.com|snssdk\.com|pstatp\.com)$/i;
const FFMPEG = process.env.HONGGUO_BVC2_FFMPEG || '/usr/bin/ffmpeg';
const DATA_DIR = process.env.HONGGUO_DATA_DIR || path.join(__dirname, '../../../data');
const CACHE_DIR = path.join(DATA_DIR, 'cache', 'avatars');
const CACHE_MAX_FILES = 300;
const CACHE_MAX_BYTES = 100 * 1024 * 1024;
const TIMEOUT_MS = 8000;
const inflight = new Map();

function validateAvatarUrl(raw) {
  const text = String(raw || '').trim();
  if (!text || text.length > 2048) return null;
  let parsed;
  try {
    parsed = new URL(text);
  } catch {
    return null;
  }
  if (!['http:', 'https:'].includes(parsed.protocol)) return null;
  if (parsed.username || parsed.password) return null;
  if (!ALLOWED_HOST.test(parsed.hostname)) return null;
  return parsed.href;
}

function cacheKey(href) {
  const parsed = new URL(href);
  return createHash('sha256').update(`${parsed.hostname}${parsed.pathname}`).digest('hex').slice(0, 32);
}

async function downloadAvatar(href) {
  let current = href;
  for (let i = 0; i < 4; i += 1) {
    if (!validateAvatarUrl(current)) throw new Error('头像地址不受信任');
    const response = await axios({
      method: 'GET',
      url: current,
      responseType: 'arraybuffer',
      timeout: TIMEOUT_MS,
      maxRedirects: 0,
      maxContentLength: 3 * 1024 * 1024,
      maxBodyLength: 1024,
      headers: { 'User-Agent': 'Mozilla/5.0', Accept: 'image/*,*/*;q=0.8' },
      validateStatus: () => true,
    });
    if ([301, 302, 303, 307, 308].includes(response.status) && response.headers.location) {
      current = new URL(response.headers.location, current).href;
      continue;
    }
    if (response.status !== 200) throw new Error(`头像下载失败（HTTP ${response.status}）`);
    return Buffer.from(response.data);
  }
  throw new Error('头像地址重定向过多');
}

function runTool(command, args, timeout = 6000) {
  return new Promise((resolve, reject) => {
    execFile(command, args, { timeout, maxBuffer: 1024 * 1024 }, (error) => {
      if (error) reject(error);
      else resolve();
    });
  });
}

function isHeifImage(buffer) {
  if (!buffer || buffer.length < 16) return false;
  if (buffer.subarray(4, 8).toString('ascii') !== 'ftyp') return false;
  return /heic|heix|hevc|mif1|msf1/i.test(buffer.subarray(8, 24).toString('ascii'));
}

async function convertToJpeg(buffer) {
  // 已经是 JPEG 的直接返回
  if (buffer.length > 3 && buffer[0] === 0xff && buffer[1] === 0xd8 && buffer[2] === 0xff) return buffer;
  const tmpDir = fs.mkdtempSync(path.join(os.tmpdir(), 'hg-avatar-'));
  const input = path.join(tmpDir, 'in.heic');
  const output = path.join(tmpDir, 'out.jpg');
  try {
    fs.writeFileSync(input, buffer);
    if (isHeifImage(buffer)) {
      // 容器内 ffmpeg 5.1 不识别 HEIF，使用 libheif 的 heif-convert 转码
      await runTool('heif-convert', ['-q', '85', input, output]);
    } else {
      await runTool(FFMPEG, ['-y', '-loglevel', 'error', '-i', input, '-frames:v', '1', '-q:v', '3', output]);
    }
    return fs.readFileSync(output);
  } finally {
    fs.rmSync(tmpDir, { recursive: true, force: true });
  }
}

function pruneAvatarCache() {
  try {
    const files = fs.readdirSync(CACHE_DIR)
      .filter(name => name.endsWith('.jpg'))
      .map(name => {
        const full = path.join(CACHE_DIR, name);
        try {
          const stat = fs.statSync(full);
          return { full, mtime: stat.mtimeMs, size: stat.size };
        } catch {
          return null;
        }
      })
      .filter(Boolean)
      .sort((a, b) => b.mtime - a.mtime);
    let total = 0;
    files.forEach((item, index) => {
      if (index < CACHE_MAX_FILES && total + item.size <= CACHE_MAX_BYTES) {
        total += item.size;
        return;
      }
      try { fs.unlinkSync(item.full); } catch {}
    });
  } catch {}
}

async function fetchAvatarImage(rawUrl) {
  const href = validateAvatarUrl(rawUrl);
  if (!href) return null;
  const key = cacheKey(href);
  const file = path.join(CACHE_DIR, `${key}.jpg`);
  try {
    const cached = fs.readFileSync(file);
    if (cached.length) return cached;
  } catch {}
  if (inflight.has(key)) return inflight.get(key);
  const task = (async () => {
    const raw = await downloadAvatar(href);
    const jpeg = await convertToJpeg(raw);
    if (!jpeg || !jpeg.length) throw new Error('头像转换失败');
    fs.mkdirSync(CACHE_DIR, { recursive: true });
    const temp = `${file}.${process.pid}.${Date.now()}.tmp`;
    try {
      fs.writeFileSync(temp, jpeg);
      fs.renameSync(temp, file);
    } catch {
      try { fs.unlinkSync(temp); } catch {}
    }
    pruneAvatarCache();
    return jpeg;
  })().finally(() => inflight.delete(key));
  inflight.set(key, task);
  return task;
}

module.exports = { fetchAvatarImage, validateAvatarUrl };
