// SPDX-License-Identifier: GPL-3.0-only
const axios = require('axios');
const fs = require('node:fs');
const fsp = require('node:fs/promises');
const path = require('node:path');
const { Readable } = require('node:stream');
const { pipeline } = require('node:stream/promises');
const rangeMedia = require('./rangeMedia');
const appSource = require('../native/app-source');
const { decryptMp4Buffer } = require('../native/hongguo');
const { transcodeBytevc2, streamBytevc2, supportsHevcDecoder } = require('../native/bytevc2-transcode');
const { normalizeDownloadQuality } = require('../native/download-quality');
const { webMediaRequestOptions } = require('../native/web-media-guard');
const logger = require('./logger');

function isRedirectFailure(error) {
  const status = Number(error?.status ?? error?.response?.status);
  return Number.isInteger(status) && status >= 300 && status < 400;
}

class StreamService {
  constructor(options = {}) {
    const { requestOptions = webMediaRequestOptions, transcode = transcodeBytevc2, progressiveTranscode = streamBytevc2 } = options;
    this.requestOptions = requestOptions;
    this.transcode = transcode;
    this.progressiveTranscode = progressiveTranscode;
    this.hasCustomTranscoder = Boolean(options.transcode || options.progressiveTranscode);
    // 内存 LRU 缓存：vid -> { buffer, size, timestamp }
    this.cache = new Map();
    this.fragmentCache = new Map();
    this.activeFragments = new Map();
    this.maxCacheBytes = 256 * 1024 * 1024;
    this.maxCacheCount = 10; // 保持最近播放的 10 集，覆盖首页后续 3 部首集预取
    const dataDir = options.dataDir || process.env.HONGGUO_DATA_DIR || path.join(__dirname, '../../../data');
    this.diskCacheDir = path.resolve(options.cacheDir || path.join(dataDir, 'cache'));
    this.cacheTtlMs = Math.max(1, Number(process.env.CACHE_TTL_MINUTES) || 30) * 60 * 1000;
    this.diskCacheMaxBytes = Math.max(128 * 1024 * 1024, (Number(process.env.CACHE_MAX_GB) || 20) * 1024 * 1024 * 1024);
    this.cacheMaintenanceTimer = null;
    // 正在下载解密中的 Promise 映射，避免并发 Range 请求重复下载
    this.inFlight = new Map();
    this.prefetchTimers = new Map();
    this.mediaPrefetchTimers = new Map();
    this.homePrefetchTimer = null;
    this.homePrefetchKeys = new Set();
    this.planPrefetchKey = null;
    this.queue = [];
    this.activeJob = null;
    this.maxPending = 6;
    this.plans = new Map();
    this.maxPlanBytes = 32 * 1024 * 1024;
    this.maxStreams = Math.max(1, Number(process.env.STREAM_MAX_CONCURRENT) || 5);
    this.streamSlotTimeoutMs = Math.max(500, Number(process.env.STREAM_SLOT_TIMEOUT_MS) || 6000);
    this.activeStreams = 0;
    this.waitingStreams = [];
    this.activeStreamSlots = new Map();
    this.maxBlobStreams = Math.max(1, Number(process.env.BLOB_MAX_CONCURRENT) || 2);
    this.activeBlobStreams = 0;
    this.streamControllers = new Set();
    this.consumedRefreshes = new Map();
  }

  /**
   * 并发分片加速拉取：突破字节 CDN 单连接 256KB/s 限速，多连接跑满本地带宽 (1~1.5秒拉取整集)
   */
  async downloadWithParallelRanges(url, userAgent, timeoutMs = 20000, signal = null) {
    const headers = {
      'User-Agent': userAgent || 'com.phoenix.read/71532 (Linux; U; Android 9; SM-N9860; Build/PQ3A.190705.10241111;tt-ok/3.12.13.20)',
      'Accept-Encoding': 'identity'
    };

    // Let webMediaRequestOptions validate and follow CDN 302s to signed URLs.
    const guarded = { ...this.requestOptions(url) };
    const fragments = new AbortController();
    const transferSignal = signal ? AbortSignal.any([signal, fragments.signal]) : fragments.signal;
    const tasks = [];
    try {
      // 探测文件大小
      const probe = await axios.get(url, {
        ...guarded,
        headers: { ...headers, Range: 'bytes=0-0' },
        timeout: 4000,
        responseType: 'arraybuffer',
        maxContentLength: 64 * 1024 * 1024,
        signal
      });

      const rangeHeader = probe.headers['content-range'];
      if (!rangeHeader) {
        if (probe.status === 200) return Buffer.from(probe.data);
        throw new Error('Invalid range probe');
      }

      const total = parseInt(rangeHeader.split('/')[1], 10);
      if (!Number.isSafeInteger(total) || total <= 0 || total > 64 * 1024 * 1024) {
        if (probe.status === 200) return Buffer.from(probe.data);
        throw new Error('Invalid range probe');
      }

      // 并发 6~8 个连接分段下载
      const concurrency = Math.min(total, 8, Math.max(4, Math.ceil(total / (1024 * 1024))));
      const chunkSize = Math.ceil(total / concurrency);

      for (let i = 0; i < concurrency; i++) {
        const start = i * chunkSize;
        const end = Math.min(start + chunkSize - 1, total - 1);
        if (start > end) break;
        tasks.push(
          axios.get(url, {
            ...guarded,
            responseType: 'arraybuffer',
            headers: { ...headers, Range: `bytes=${start}-${end}` },
            maxContentLength: 64 * 1024 * 1024,
            timeout: timeoutMs,
            signal: transferSignal
          }).then(r => {
            const chunk = Buffer.from(r.data);
            if (r.status !== 206 || r.headers['content-range'] !== `bytes ${start}-${end}/${total}` || chunk.length !== end - start + 1) {
              throw new Error('Invalid media range response');
            }
            return chunk;
          })
        );
      }

      const chunks = await Promise.all(tasks);
      return Buffer.concat(chunks);
    } catch (e) {
      fragments.abort();
      await Promise.allSettled(tasks);
      if (signal && signal.aborted) throw e;
      // 兜底降级为普通全量下载
      const fallback = await axios.get(url, { ...guarded, responseType: 'arraybuffer', headers, timeout: timeoutMs, maxContentLength: 64 * 1024 * 1024, signal });
      return Buffer.from(fallback.data);
    }
  }

  /**
   * CDN 智能排序：在保持编码（H.264/HEVC）与画质层级的前提下，在同一层级内将受限速的 v9-reading-video 节点降权
   */
  sortVariantsByCdnPriority(variants) {
    if (!Array.isArray(variants) || variants.length <= 1) return variants ? variants.slice() : [];

    const tierKey = (v) => {
      const codec = String(v?.codec || '').toLowerCase();
      const quality = String(v?.quality || '').toLowerCase();
      const width = Number(v?.width || 0);
      const height = Number(v?.height || 0);
      return `${codec}:${quality}:${width}x${height}`;
    };

    const tierOrder = [];
    const tierMap = new Map();
    for (const v of variants) {
      const key = tierKey(v);
      if (!tierMap.has(key)) {
        tierMap.set(key, []);
        tierOrder.push(key);
      }
      tierMap.get(key).push(v);
    }

    const result = [];
    for (const key of tierOrder) {
      const group = tierMap.get(key);
      const normal = [];
      const throttled = [];
      for (const v of group) {
        if (/v9-reading-video/i.test(v?.url || '')) {
          throttled.push(v);
        } else {
          normal.push(v);
        }
      }
      result.push(...normal, ...throttled);
    }
    return result;
  }

  /**
   * 智能下载：排序边缘 CDN 节点并支持 1.5s 备用节点竞速，解决个别主域名 (如 v9-reading-video) 限速 30 秒卡顿问题
   */
  async downloadFastestMedia(variants, defaultVariant, timeoutMs = 25000, signal) {
    const list = Array.isArray(variants) && variants.length > 0 ? variants : [defaultVariant];
    // 智能排序：在保持编码与画质层级的前提下，优先排除同层级受限速的节点
    const sorted = this.sortVariantsByCdnPriority(list);

    const abortControllers = sorted.map(() => new AbortController());

    const fetchOne = async (variant, index) => {
      const controller = abortControllers[index];
      const combined = signal ? AbortSignal.any([signal, controller.signal]) : controller.signal;
      const host = new URL(variant.url).hostname;
      const t0 = Date.now();
      const buffer = await this.downloadWithParallelRanges(variant.url, variant.userAgent, timeoutMs, combined);
      const duration = Date.now() - t0;
      const speed = (buffer.length / 1024 / 1024 / Math.max(0.001, duration / 1000)).toFixed(2);
      logger.info('StreamService', `⚡ 并发分片加速从 [${host}] 下载完毕: ${buffer.length} 字节, 耗时 ${duration}ms, 平均速率: ${speed} MB/s`);
      return { buffer, variant };
    };

    if (sorted.length === 1) {
      return await fetchOne(sorted[0], 0);
    }

    return await new Promise((resolve, reject) => {
      let settled = false;
      let next = 0;
      let failures = 0;
      let running = 0;
      let timer;
      const launch = () => {
        if (settled || next >= sorted.length || running >= 2) return;
        if (signal?.aborted) { settled = true; clearTimeout(timer); reject(signal.reason); return; }
        running++;
        const index = next++;
        clearTimeout(timer);
        if (next < sorted.length) timer = setTimeout(launch, 1200);
        fetchOne(sorted[index], index).then(result => {
          if (settled) return;
          settled = true;
          clearTimeout(timer);
          abortControllers.forEach((controller, i) => { if (i !== index) controller.abort(); });
          resolve(result);
        }).catch(error => {
          if (settled) return;
          failures++;
          running--;
          if (failures === sorted.length) {
            settled = true;
            clearTimeout(timer);
            reject(error);
          } else {
            // A failed source should not delay the next available candidate.
            launch();
          }
        });
      };
      launch();
    });
  }

  cacheKey(vid, quality = 'auto', allowHevc = true) {
    return `${vid}:${quality}${allowHevc ? '' : ':nohevc'}`;
  }

  canTranscodeHevc() {
    return this.hasCustomTranscoder || supportsHevcDecoder();
  }

  needsTranscode(codec, allowHevc = true) {
    if (codec === 'bytevc2') return true;
    if (allowHevc) return false;
    return typeof appSource.isHevcCodec === 'function'
      ? appSource.isHevcCodec(codec)
      : ['hevc', 'h265', 'hvc1', 'hev1', 'bytevc1'].includes(String(codec || '').toLowerCase());
  }

  /**
   * 获取或解密得到指定 vid 的明文 MP4 Buffer
   */
  diskFileName(vid, quality = 'auto', allowHevc = true) {
    return `${String(vid).replace(/[^\d]/g, '')}-${String(quality).replace(/[^a-z0-9]/gi, '')}-${allowHevc ? 'h' : 'l'}.mp4`;
  }

  async readDiskCache(vid, quality = 'auto', allowHevc = true) {
    const file = path.join(this.diskCacheDir, this.diskFileName(vid, quality, allowHevc));
    try {
      const stat = await fsp.stat(file);
      if (!stat.isFile() || stat.size <= 0) return null;
      if (Date.now() - stat.mtimeMs > this.cacheTtlMs) {
        await fsp.unlink(file).catch(() => {});
        return null;
      }
      const buffer = await fsp.readFile(file);
      if (!buffer.length) return null;
      const now = new Date();
      await fsp.utimes(file, now, now).catch(() => {});
      return buffer;
    } catch {
      return null;
    }
  }

  async writeDiskCache(vid, quality = 'auto', allowHevc = true, buffer) {
    if (!Buffer.isBuffer(buffer) || !buffer.length) return;
    const file = path.join(this.diskCacheDir, this.diskFileName(vid, quality, allowHevc));
    try {
      await fsp.mkdir(this.diskCacheDir, { recursive: true });
      const temp = `${file}.${process.pid}.${Date.now()}.tmp`;
      await fsp.writeFile(temp, buffer, { mode: 0o600 });
      await fsp.rename(temp, file);
      await this.pruneDiskCache();
    } catch (error) {
      logger.warn('StreamService', `写入磁盘缓存失败: ${error.message}`);
    }
  }

  async pruneDiskCache() {
    try {
      const entries = await fsp.readdir(this.diskCacheDir, { withFileTypes: true });
      const files = [];
      let total = 0;
      const now = Date.now();
      for (const entry of entries) {
        if (!entry.isFile() || !/\.mp4$/i.test(entry.name)) continue;
        const file = path.join(this.diskCacheDir, entry.name);
        try {
          const stat = await fsp.stat(file);
          if (now - stat.mtimeMs > this.cacheTtlMs) {
            await fsp.unlink(file).catch(() => {});
            continue;
          }
          files.push({ file, size: stat.size, mtimeMs: stat.mtimeMs });
          total += stat.size;
        } catch {}
      }
      if (total <= this.diskCacheMaxBytes) return;
      files.sort((a, b) => a.mtimeMs - b.mtimeMs);
      for (const item of files) {
        if (total <= this.diskCacheMaxBytes) break;
        await fsp.unlink(item.file).catch(() => {});
        total -= item.size;
      }
    } catch (error) {
      if (error.code !== 'ENOENT') logger.warn('StreamService', `清理磁盘缓存失败: ${error.message}`);
    }
  }

  async clearVidDiskCache(vid) {
    try {
      const entries = await fsp.readdir(this.diskCacheDir);
      const prefix = `${String(vid).replace(/[^\d]/g, '')}-`;
      await Promise.all(entries.filter(name => name.startsWith(prefix)).map(name => fsp.unlink(path.join(this.diskCacheDir, name)).catch(() => {})));
    } catch {}
  }

  async clearDiskCache() {
    try {
      const entries = await fsp.readdir(this.diskCacheDir);
      await Promise.all(entries.filter(name => /\.mp4$/i.test(name)).map(name => fsp.unlink(path.join(this.diskCacheDir, name)).catch(() => {})));
    } catch {}
  }

  startCacheMaintenance() {
    if (this.cacheMaintenanceTimer) return;
    this.cacheMaintenanceTimer = setInterval(() => {
      this.pruneCache();
      this.pruneDiskCache().catch(() => {});
    }, 60 * 1000);
    this.cacheMaintenanceTimer.unref?.();
    this.pruneDiskCache().catch(() => {});
  }

  async cacheStatus() {
    let diskBytes = 0;
    let diskFiles = 0;
    try {
      const entries = await fsp.readdir(this.diskCacheDir, { withFileTypes: true });
      for (const entry of entries) {
        if (!entry.isFile() || !/\.mp4$/i.test(entry.name)) continue;
        try { const stat = await fsp.stat(path.join(this.diskCacheDir, entry.name)); diskBytes += stat.size; diskFiles++; } catch {}
      }
    } catch {}
    const memoryBytes = [...this.cache.values()].reduce((sum, entry) => sum + entry.size, 0);
    return {
      memory: { entries: this.cache.size, bytes: memoryBytes, maxBytes: this.maxCacheBytes },
      disk: { entries: diskFiles, bytes: diskBytes, maxBytes: this.diskCacheMaxBytes, dir: this.diskCacheDir, ttlMinutes: Math.round(this.cacheTtlMs / 60000) },
      inFlight: this.inFlight.size,
      prefetchNext: Math.max(0, Number(process.env.PREFETCH_NEXT ?? 2) || 0),
    };
  }

  getDecryptedBuffer(vid, quality = 'auto', { signal, background = false, allowHevc = true, group = '' } = {}) {
    quality = normalizeDownloadQuality(quality);
    const key = this.cacheKey(vid, quality, allowHevc);
    if (signal?.aborted) return Promise.reject(signal.reason);
    return (async () => {
      if (this.cache.has(key)) {
        const entry = this.cache.get(key);
        this.cache.delete(key);
        this.cache.set(key, entry);
        return entry.buffer;
      }
      if (!this.inFlight.has(key)) {
        const diskBuffer = await this.readDiskCache(vid, quality, allowHevc);
        if (signal?.aborted) throw signal.reason;
        if (diskBuffer) {
          this.cache.set(key, { buffer: diskBuffer, size: diskBuffer.length });
          this.pruneCache();
          return diskBuffer;
        }
      }
      let job = this.inFlight.get(key);
      if (job?.controller.signal.aborted) { this.inFlight.delete(key); job = null; }
      if (!job) {
        if (this.inFlight.size >= this.maxPending) throw Object.assign(new Error('播放请求过多，请稍后重试'), { status: 503 });
        job = {
          key, vid: String(vid), quality, allowHevc, background,
          group: group || (background ? 'background' : 'foreground'),
          controller: new AbortController(), clients: new Set()
        };
        job.promise = new Promise((resolve, reject) => { job.resolve = resolve; job.reject = reject; });
        this.inFlight.set(key, job);
        this.queue.push(job);
      } else if (!background) {
        job.background = false;
        job.group = 'foreground';
      }
      const client = Symbol();
      job.clients.add(client);
      if (!background && this.activeJob?.background && this.activeJob !== job) this.activeJob.controller.abort(new Error('Prefetch superseded'));
      queueMicrotask(() => this.runNext());
      return new Promise((resolve, reject) => {
        const release = () => {
          signal?.removeEventListener('abort', cancel);
          job.clients.delete(client);
        };
        const cancel = () => {
          release();
          if (!job.clients.size) job.controller.abort(signal.reason);
          reject(signal.reason);
        };
        signal?.addEventListener('abort', cancel, { once: true });
        job.promise.then(value => { release(); resolve(value); }, error => { release(); reject(error); });
      });
    })();
  }

  runNext() {
    if (this.activeJob) return;
    const priority = job => !job.background ? 0 : (job.group === 'home' ? 2 : 1);
    this.queue.sort((a, b) => priority(a) - priority(b));
    const job = this.queue.shift();
    if (!job) return;
    if (job.controller.signal.aborted) {
      if (this.inFlight.get(job.key) === job) this.inFlight.delete(job.key);
      job.reject(job.controller.signal.reason);
      this.runNext();
      return;
    }
    this.activeJob = job;
    this.loadBuffer(job.vid, job.quality, job.controller.signal, job.allowHevc).then(job.resolve, job.reject).finally(() => {
      if (this.inFlight.get(job.key) === job) this.inFlight.delete(job.key);
      this.activeJob = null;
      this.runNext();
    });
  }

  async loadBuffer(vid, quality, signal, allowHevc = true) {
    const t0 = Date.now();
    logger.info('StreamService', `[Decrypt] 开始全量拉取并解密视频: vid=${vid}, quality=${quality}`);
    const playInfo = await appSource.fetchAppPlayUrl(vid, {
      quality,
      allowLowerQuality: true,
      allowBytevc2: true,
      allowHevc,
      allowHevcTranscode: this.canTranscodeHevc(),
      signal,
    });
    signal.throwIfAborted();
    if (!playInfo?.url) throw new Error('未获取到有效的视频流链接');
    const { buffer, variant } = await this.downloadFastestMedia(playInfo.variants, playInfo, 25000, signal);
    signal.throwIfAborted();
    const contentKey = variant.contentKey || playInfo.contentKey;
    const key = Buffer.isBuffer(contentKey) ? contentKey : Buffer.from(contentKey || '', 'hex');
    const tDecrypt = Date.now();
    const shouldTranscode = this.needsTranscode(variant.codec, allowHevc);
    const decrypted = shouldTranscode
      ? await this.transcode(buffer, key, signal, playInfo.duration)
      : decryptMp4Buffer(buffer, key);
    logger.info('StreamService', `[Decrypt] 全集视频${shouldTranscode ? '转码' : '解密'}完成: vid=${vid}, codec=${variant.codec}, 输入=${buffer.length} 字节, 输出=${decrypted.length} 字节, 耗时=${Date.now() - tDecrypt}ms, 总耗时=${Date.now() - t0}ms`);
    this.cache.set(this.cacheKey(vid, quality, allowHevc), { buffer: decrypted, size: decrypted.length });
    this.pruneCache();
    await this.writeDiskCache(vid, quality, allowHevc, decrypted);
    return decrypted;
  }

  shutdown() {
    if (this.cacheMaintenanceTimer) { clearInterval(this.cacheMaintenanceTimer); this.cacheMaintenanceTimer = null; }
    if (this.homePrefetchTimer) { clearTimeout(this.homePrefetchTimer); this.homePrefetchTimer = null; }
    for (const waiter of [...this.waitingStreams]) waiter.finish(false);
    for (const timer of this.prefetchTimers.values()) clearTimeout(timer);
    this.prefetchTimers.clear();
    for (const timer of this.mediaPrefetchTimers.values()) clearTimeout(timer);
    this.mediaPrefetchTimers.clear();
    for (const job of this.inFlight.values()) job.controller.abort(new Error('Player stopped'));
    this.planPrefetch?.abort();
    this.planPrefetchKey = null;
    for (const controller of this.streamControllers) controller.abort(new Error('Player stopped'));
    this.cache.clear();
    this.fragmentCache.clear();
    this.activeFragments.clear();
    this.plans.clear();
    this.consumedRefreshes.clear();
  }

  /**
   * 预加载下一集 (Prefetch)
   */
  prefetch(vid, quality = 'auto', metadataOnly = false, minValidityMs = 0, allowHevc = true) {
    if (!vid || !/^\d{1,30}$/.test(String(vid))) return;
    const key = this.cacheKey(vid, quality, allowHevc);
    if (metadataOnly && this.plans.get(key)?.expires > Date.now() + minValidityMs) return;
    if (this.cache.has(key) || this.inFlight.has(key) || this.prefetchTimers.has(key)) return;
    // Range and HEAD probes must not create a timer for every browser request.
    if (this.prefetchTimers.size >= 2) {
      const oldest = this.prefetchTimers.keys().next().value;
      clearTimeout(this.prefetchTimers.get(oldest));
      this.prefetchTimers.delete(oldest);
    }
    const timer = setTimeout(() => {
      this.prefetchTimers.delete(key);
      if (this.activeStreams || (this.activeJob && !this.activeJob.background)) return;
      if (metadataOnly) {
        const controller = new AbortController();
        this.planPrefetch = controller;
        this.planPrefetchKey = key;
        this.getStreamingPlan(String(vid), quality, controller.signal, minValidityMs, false, allowHevc).then(() => {
          logger.info('StreamService', `[Prefetch] 成功预热下一集流分片元数据: vid=${vid}`);
        }).catch(error => {
          if (!controller.signal.aborted) logger.warn('StreamService', `[Prefetch] 下一集元数据预热失败: ${error.message}`);
        }).finally(() => {
          if (this.planPrefetch === controller) {
            this.planPrefetch = null;
            this.planPrefetchKey = null;
          }
        });
        return;
      }
      this.getDecryptedBuffer(vid, quality, { background: true, allowHevc }).then(() => {
        logger.info('StreamService', `[Prefetch] 成功后台预解密下一集视频: vid=${vid}`);
      }).catch(err => {
        logger.warn('StreamService', `[Prefetch] 预加载分集 ${vid} 失败: ${err.message}`);
      });
    }, 4000);
    timer.unref?.();
    this.prefetchTimers.set(key, timer);
  }

  /**
   * 播放期间后台并发预拉取下一集完整解密视频（不等待当前集流请求结束）
   */
  prefetchMedia(vid, quality = 'auto', allowHevc = true, delayMs = 800) {
    if (!vid || !/^\d{1,30}$/.test(String(vid))) return { status: 'invalid' };
    quality = normalizeDownloadQuality(quality);
    const key = this.cacheKey(vid, quality, allowHevc);
    if (this.cache.has(key)) return { status: 'cached' };
    if (this.inFlight.has(key) || this.mediaPrefetchTimers.has(key)) return { status: 'inflight' };
    const existingMetaTimer = this.prefetchTimers.get(key);
    if (existingMetaTimer) {
      clearTimeout(existingMetaTimer);
      this.prefetchTimers.delete(key);
    }
    for (const timer of this.mediaPrefetchTimers.values()) clearTimeout(timer);
    this.mediaPrefetchTimers.clear();
    // 详情页预取接管后，停止尚未开始的首页批量预取
    if (this.homePrefetchTimer) {
      clearTimeout(this.homePrefetchTimer);
      this.homePrefetchTimer = null;
    }
    if (this.activeJob?.background && this.activeJob.key !== key) {
      this.activeJob.controller.abort(new Error('Stale media prefetch cancelled'));
    }
    for (const job of this.queue) {
      if (job.background && job.key !== key) {
        job.controller.abort(new Error('Stale media prefetch cancelled'));
      }
    }
    const timer = setTimeout(() => {
      this.mediaPrefetchTimers.delete(key);
      if (this.cache.has(key) || this.inFlight.has(key)) return;
      if (this.activeJob && !this.activeJob.background) return;
      this.getDecryptedBuffer(String(vid), quality, { background: true, allowHevc, group: 'detail' }).then(buf => {
        logger.info('StreamService', `[PrefetchMedia] 下一集全量预拉取缓存就绪: vid=${vid}, quality=${quality}, 大小=${buf.length} 字节`);
      }).catch(err => {
        if (!/aborted|cancelled|superseded|stopped/i.test(err?.message || '')) {
          logger.warn('StreamService', `[PrefetchMedia] 预拉取分集 ${vid} 失败: ${err.message}`);
        }
      });
    }, Math.max(0, delayMs));
    timer.unref?.();
    this.mediaPrefetchTimers.set(key, timer);
    return { status: 'scheduled' };
  }

  /**
   * 首页自动播放流预加载：只预拉取指定短剧的第一集（当前部 + 后面若干部），
   * 与详情页的下一集预取分开排队；后台低优先级执行，前台播放随时可抢占。
   */
  prefetchHome(vids, quality = 'auto', allowHevc = true, delayMs = 800) {
    quality = normalizeDownloadQuality(quality);
    if (this.homePrefetchTimer) {
      clearTimeout(this.homePrefetchTimer);
      this.homePrefetchTimer = null;
    }
    const list = [];
    const keys = new Set();
    for (const raw of Array.isArray(vids) ? vids : []) {
      const vid = String(raw || '').trim();
      if (!/^\d{1,30}$/.test(vid)) continue;
      const key = this.cacheKey(vid, quality, allowHevc);
      if (keys.has(key)) continue;
      keys.add(key);
      if (this.cache.has(key)) continue;
      list.push({ vid, key });
      if (list.length >= 4) break;
    }
    this.homePrefetchKeys = keys;
    const cancelStaleHome = job => {
      if (job && job.background && job.group === 'home' && !keys.has(job.key)) {
        job.controller.abort(new Error('Stale home prefetch cancelled'));
      }
    };
    cancelStaleHome(this.activeJob);
    for (const job of this.queue) cancelStaleHome(job);
    if (!list.length) return { status: 'scheduled', count: 0 };
    const timer = setTimeout(() => {
      this.homePrefetchTimer = null;
      for (const item of list) {
        if (this.cache.has(item.key) || this.inFlight.has(item.key)) continue;
        if (this.plans.get(item.key)?.active) continue;
        if (this.inFlight.size >= this.maxPending) break;
        this.getDecryptedBuffer(item.vid, quality, { background: true, allowHevc, group: 'home' }).then(buf => {
          logger.info('StreamService', `[PrefetchHome] 首页第一集预拉取缓存就绪: vid=${item.vid}, quality=${quality}, 大小=${buf.length} 字节`);
        }).catch(err => {
          if (!/aborted|cancelled|superseded|stopped/i.test(err?.message || '')) {
            logger.warn('StreamService', `[PrefetchHome] 首页第一集预拉取失败: vid=${item.vid}, ${err.message}`);
          }
        });
      }
    }, Math.max(0, delayMs));
    timer.unref?.();
    this.homePrefetchTimer = timer;
    return { status: 'scheduled', count: list.length };
  }

  /**
   * LRU 缓存修剪
   */
  pruneCache() {
    let bytes = [...this.cache.values()].reduce((sum, entry) => sum + entry.size, 0);
    while (this.cache.size > this.maxCacheCount || bytes > this.maxCacheBytes) {
      const oldestKey = this.cache.keys().next().value;
      bytes -= this.cache.get(oldestKey).size;
      this.cache.delete(oldestKey);
    }
  }

  /**
   * 处理 HTTP Range 播放请求 (边下边解边播的核心接口)
   */
  async getStreamingPlan(vid, quality, signal, minValidityMs = 0, progressive = false, allowHevc = true, refreshedAfterRedirect = false) {
    const key = this.cacheKey(vid, quality, allowHevc);
    const cached = this.plans.get(key);
    if (cached && (cached.active || cached.expires > Date.now() + minValidityMs)) { this.plans.delete(key); this.plans.set(key, cached); return cached.plan; }
    const t0 = Date.now();
    logger.info('StreamService', `开始构建流式分片播放计划: vid=${vid}, quality=${quality}, refreshedAfterRedirect=${refreshedAfterRedirect}`);
    const info = await appSource.fetchAppPlayUrl(vid, {
      quality,
      allowLowerQuality: true,
      allowBytevc2: true,
      allowHevc,
      allowHevcTranscode: this.canTranscodeHevc(),
      signal,
      refresh: refreshedAfterRedirect,
    });
    if (this.needsTranscode(info.codec, allowHevc)) {
      const progressiveOk = progressive && Number.isFinite(info.duration) && info.duration > 0 && info.duration <= 86400;
      logger.info('StreamService', `片源需转码: vid=${vid}, codec=${info.codec}, allowHevc=${allowHevc}, 模式=${progressiveOk ? '渐进转码(MSE)' : '完整缓冲转码'}`);
      return progressiveOk ? { bytevc2: true, info } : null;
    }
    let lastError;
    let hasRangeUnsupported = false;
    const rawVariants = info.variants?.length ? info.variants : [info];
    // 智能排序：在保持编码与画质层级的前提下，优先排除同层级受限速的节点 (如 v9-reading-video)
    const variants = this.sortVariantsByCdnPriority(rawVariants);
    for (const variant of variants) {
      signal.throwIfAborted();
      try {
        const plan = await rangeMedia.prepareRangeMedia({ ...variant, contentKey: variant.contentKey || info.contentKey }, this.requestOptions, signal);
        // Another request may have started serving a plan while this one was preparing.
        const active = this.plans.get(key);
        if (active?.active) return active.plan;
        logger.info('StreamService', `流式分片计划构建完成: vid=${vid}, 大小=${plan.size} 字节, 耗时=${Date.now() - t0}ms`);
        this.plans.set(key, { plan, expires: Date.now() + 90000 });
        while (this.plans.size > 8 || [...this.plans.values()].reduce((sum, item) => sum + item.plan.bytes, 0) > this.maxPlanBytes) {
          this.plans.delete(this.plans.keys().next().value);
        }
        return plan;
      } catch (error) {
        if (error.code === 'RANGE_UNSUPPORTED') {
          hasRangeUnsupported = true;
          logger.warn('StreamService', `CDN节点不支持Range，尝试下一个候选: vid=${vid}`);
          continue;
        }
        lastError = error;
        logger.warn('StreamService', `候选CDN节点异常，尝试下一个候选: ${error.message}`);
      }
    }
    if (hasRangeUnsupported) {
      logger.warn('StreamService', `所有候选CDN节点均不支持Range，回退至内存缓冲模式: vid=${vid}`);
      return null;
    }
    // A cached upstream entry can point every variant at a CDN edge that now
    // answers Range requests with 302. One upstream refresh picks a fresh edge;
    // bound the recursion so a genuinely broken episode fails fast.
    if (isRedirectFailure(lastError) && !refreshedAfterRedirect) {
      logger.warn('StreamService', `CDN 302 跳转失败，刷新上游取址后重试一次: vid=${vid}`);
      this.plans.delete(key);
      appSource.clearEntryCache?.(vid);
      return this.getStreamingPlan(vid, quality, signal, minValidityMs, progressive, allowHevc, true);
    }
    throw lastError || new Error('视频源不可用');
  }

  reapDeadStreamSlots() {
    if (!this.activeStreamSlots.size) return;
    for (const [res, slot] of [...this.activeStreamSlots]) {
      if (res?.destroyed || res?.writableEnded) {
        slot.released = true;
        this.activeStreamSlots.delete(res);
        if (this.activeStreams > 0) this.activeStreams--;
      }
    }
    while (this.activeStreams < this.maxStreams && this.waitingStreams.length) {
      this.waitingStreams[0].finish(true);
    }
  }

  acquireStreamSlot(res) {
    if (res.destroyed) return false;
    this.reapDeadStreamSlots();
    if (this.activeStreams < this.maxStreams && !this.waitingStreams.length) {
      this.activeStreams++;
      this.activeStreamSlots.set(res, { released: false });
      return true;
    }
    if (this.waitingStreams.length >= 6) return false;
    return new Promise(resolve => {
      let settled = false;
      const waiter = { finish: admitted => {
        if (settled) return;
        settled = true;
        clearTimeout(timer);
        res.removeListener?.('close', disconnected);
        const index = this.waitingStreams.indexOf(waiter);
        if (index >= 0) this.waitingStreams.splice(index, 1);
        if (admitted) {
          this.activeStreams++;
          this.activeStreamSlots.set(res, { released: false });
        }
        resolve(admitted);
      } };
      const disconnected = () => waiter.finish(false);
      const timer = setTimeout(() => waiter.finish(false), this.streamSlotTimeoutMs);
      timer.unref?.();
      this.waitingStreams.push(waiter);
      res.once?.('close', disconnected);
    });
  }

  releaseStreamSlot(res) {
    if (res) {
      const slot = this.activeStreamSlots.get(res);
      if (!slot || slot.released) return;
      slot.released = true;
      this.activeStreamSlots.delete(res);
    }
    if (this.activeStreams > 0) this.activeStreams--;
    while (this.activeStreams < this.maxStreams && this.waitingStreams.length) {
      this.waitingStreams[0].finish(true);
    }
  }

  acquireBlobSlot(res) {
    if (res.destroyed) return false;
    if (this.activeBlobStreams >= this.maxBlobStreams) return false;
    this.activeBlobStreams++;
    return true;
  }

  releaseBlobSlot() {
    if (this.activeBlobStreams > 0) this.activeBlobStreams--;
  }

  async handleStream(req, res, vid) {
    const blobPrefetch = req.query?.blob === '1';
    if (blobPrefetch) {
      if (!this.acquireBlobSlot(res)) {
        if (!res.destroyed) {
          res.writeHead(503, { 'Content-Type': 'application/json', 'X-Stream-Background': '1' });
          res.end(JSON.stringify({ code: 'BACKGROUND_BUSY', error: '后台预取繁忙' }));
        }
        return;
      }
      if (res.destroyed) { this.releaseBlobSlot(); return; }
    } else {
      const admitted = await this.acquireStreamSlot(res);
      if (!admitted) {
        if (!res.destroyed) {
          res.writeHead(503, { 'Content-Type': 'application/json', 'X-Stream-Error-Code': 'STREAM_BUSY', 'Retry-After': '1' });
          res.end(JSON.stringify({ code: 'STREAM_BUSY', error: '播放服务繁忙，请稍后重试' }));
        }
        return;
      }
      if (res.destroyed) { this.releaseStreamSlot(res); return; }
    }
    const t0 = Date.now();
    const refreshToken = req.query?.refresh ? String(req.query.refresh).trim() : '';
    const isRefresh = Boolean(refreshToken && refreshToken !== '0' && refreshToken !== 'false');
    const quality = normalizeDownloadQuality(req.query?.quality || 'auto');
    const allowHevc = req.query?.hevc !== '0';
    const planKey = this.cacheKey(vid, quality, allowHevc);
    const nextPlanKey = req.query?.next_vid ? this.cacheKey(req.query.next_vid, quality, allowHevc) : null;
    if (this.planPrefetchKey && this.planPrefetchKey !== nextPlanKey) this.planPrefetch?.abort();
    const controller = new AbortController();
    this.streamControllers.add(controller);
    let slotReleased = false;
    const releaseSlot = () => {
      if (slotReleased) return;
      slotReleased = true;
      if (blobPrefetch) this.releaseBlobSlot();
      else this.releaseStreamSlot(res);
    };
    const disconnected = () => {
      if (!res.writableEnded) {
        controller.abort(new Error('Playback disconnected'));
        // 连接一断开就释放槽位，不等待上游取消流程走完
        releaseSlot();
      }
    };
    res.once?.('close', disconnected);
    try {
      if (isRefresh) {
        const refreshKey = `${planKey}:${refreshToken}`;
        if (!this.consumedRefreshes.has(refreshKey)) {
          this.consumedRefreshes.set(refreshKey, Date.now());
          const keysToClear = [this.cacheKey(vid, quality, true), this.cacheKey(vid, quality, false), String(vid)];
          for (const k of keysToClear) {
            this.plans.delete(k);
            this.cache.delete(k);
            this.fragmentCache.delete(k);
            const mediaTimer = this.mediaPrefetchTimers.get(k);
            if (mediaTimer) {
              clearTimeout(mediaTimer);
              this.mediaPrefetchTimers.delete(k);
            }
            const job = this.inFlight.get(k);
            if (job) job.controller.abort(new Error('Manual stream refresh'));
          }
          appSource.clearEntryCache?.(vid);
          this.clearVidDiskCache(vid).catch(() => {});
          logger.info('StreamService', `收到单次有效刷新指令，已清空播放计划与模型缓存: vid=${vid}, token=${refreshToken}`);
          while (this.consumedRefreshes.size > 200) {
            this.consumedRefreshes.delete(this.consumedRefreshes.keys().next().value);
          }
        }
      }
      logger.info('StreamService', `收到流媒体Range请求: vid=${vid}, Range=${req.headers.range || '全量'}, quality=${quality}`);
      if (this.cache.has(planKey) || (allowHevc && this.cache.has(String(vid)))) {
        logger.info('StreamService', `命中完整视频内存缓存，直接进入缓冲分片播放: vid=${vid}, quality=${quality}`);
        return await this.handleBufferedStream(req, res, vid, allowHevc);
      }
      let inflightJob = this.inFlight.get(planKey);
      // 真正播放请求到达时，如果后台全量预取还在下载，取消它并改走流式分片立即起播，避免等待整集解密完成
      if (inflightJob && inflightJob.background && !blobPrefetch && req.query?.mse !== 'stream') {
        logger.info('StreamService', `播放请求优先于后台预取，取消全量下载并改走流式起播: vid=${vid}, quality=${quality}`);
        inflightJob.controller.abort(new Error('Foreground playback started'));
        await new Promise(resolve => setImmediate(resolve));
        if (res.destroyed) return;
        inflightJob = this.inFlight.get(planKey);
      }
      if (inflightJob && !inflightJob.controller.signal.aborted && !blobPrefetch && req.query?.mse !== 'stream') {
        logger.info('StreamService', `命中预拉取进行中的缓存任务，无缝接管缓冲播放: vid=${vid}, quality=${quality}`);
        return await this.handleBufferedStream(req, res, vid, allowHevc);
      }
      // 浏览器内存 Blob 预取请求：走独立后台限额，不占用前台播放槽位
      if (blobPrefetch) {
        return await this.handleBufferedStream(req, res, vid, allowHevc, undefined, { background: true, group: 'home' });
      }
      const cachedFragment = this.fragmentCache.get(planKey);
      // 连拍可直接读取已转换的分片，包括尚在播放转换中的前缀，避免再次启动转码。
      if (req.query?.mse === 'stream' && req.query.frames === '1') {
        const chunks = this.activeFragments.get(planKey);
        const snapshot = cachedFragment?.buffer || (chunks?.length && Buffer.concat(chunks));
        if (snapshot) return await this.handleBufferedStream(req, res, vid, allowHevc, snapshot);
      }
      if (cachedFragment && (req.query?.mse === '1' || req.query?.mse === 'stream')) {
        this.fragmentCache.delete(planKey);
        this.fragmentCache.set(planKey, cachedFragment);
        if (req.query.mse === 'stream') {
          res.writeHead(200, { 'Content-Type': 'video/mp4', 'Content-Length': cachedFragment.buffer.length, 'Cache-Control': 'no-store' });
          res.end(cachedFragment.buffer);
        } else {
          res.writeHead(409, { 'Content-Type': 'application/json', 'Cache-Control': 'no-store', 'X-Stream-Mode': 'bytevc2-progressive' });
          res.end(JSON.stringify({ code: 'BYTEVC2_PROGRESSIVE', duration: cachedFragment.duration }));
        }
        return;
      }
      const progressive = req.query?.mse === '1' || req.query?.mse === 'stream';
      const plan = await this.getStreamingPlan(vid, quality, controller.signal, 0, progressive, allowHevc);
      if (!plan) return await this.handleBufferedStream(req, res, vid, allowHevc);
      const planEntry = this.plans.get(planKey);
      if (planEntry?.plan === plan) planEntry.active = true;
      if (plan.bytevc2) {
        if (req.query?.mse !== 'stream') {
          res.writeHead(409, { 'Content-Type': 'application/json', 'Cache-Control': 'no-store', 'X-Stream-Mode': 'bytevc2-progressive' });
          res.end(JSON.stringify({ code: 'BYTEVC2_PROGRESSIVE', duration: plan.info.duration }));
          return;
        }
        if (req.method === 'HEAD') { res.writeHead(405); res.end(); return; }
        const existing = this.inFlight.get(planKey);
        if (existing?.background) existing.controller.abort(new Error('Progressive playback started'));
        const { buffer, variant } = await this.downloadFastestMedia(plan.info.variants, plan.info, 25000, controller.signal);
        const rawKey = variant.contentKey || plan.info.contentKey;
        const key = Buffer.isBuffer(rawKey) ? rawKey : Buffer.from(rawKey || '', 'hex');
        res.writeHead(200, { 'Content-Type': 'video/mp4', 'Cache-Control': 'no-store' });
        const service = this;
        const chunks = [];
        this.activeFragments.set(planKey, chunks);
        async function* collectFragments() {
          const started = Date.now();
          let size = 0;
          for await (const chunk of service.progressiveTranscode(buffer, key, controller.signal, plan.info.duration)) {
            if (!size) logger.info('StreamService', `[ByteVC2] 首批转换数据就绪: vid=${vid}, 耗时=${Date.now() - started}ms`);
            size += chunk.length;
            if (size <= 64 * 1024 * 1024) chunks.push(chunk);
            else chunks.length = 0;
            yield chunk;
          }
          if (chunks.length && !controller.signal.aborted) {
            service.fragmentCache.set(planKey, { buffer: Buffer.concat(chunks, size), duration: plan.info.duration });
            while (service.fragmentCache.size > 2 || [...service.fragmentCache.values()].reduce((n, item) => n + item.buffer.length, 0) > 64 * 1024 * 1024) {
              service.fragmentCache.delete(service.fragmentCache.keys().next().value);
            }
          }
          logger.info('StreamService', `[ByteVC2] 分片转换完成: vid=${vid}, 输出=${size} 字节, 耗时=${Date.now() - started}ms`);
        }
        try {
          await pipeline(Readable.from(collectFragments(), { objectMode: false }), res);
        } finally {
          if (this.activeFragments.get(planKey) === chunks) this.activeFragments.delete(planKey);
        }
        return;
      }
      const total = plan.size;
      let start = 0, end = total - 1;
      if (req.headers.range) {
        const match = /^bytes=(\d*)-(\d*)$/.exec(req.headers.range);
        if (!match || (!match[1] && !match[2])) { res.writeHead(416, { 'Content-Range': `bytes */${total}` }); res.end(); return; }
        if (!match[1]) {
          const suffix = Number(match[2]);
          start = Number.isSafeInteger(suffix) && suffix > 0 ? Math.max(0, total - suffix) : NaN;
        } else { start = Number(match[1]); end = match[2] ? Number(match[2]) : total - 1; }
        if (!Number.isSafeInteger(start) || !Number.isSafeInteger(end) || start > end || start >= total) {
          res.writeHead(416, { 'Content-Range': `bytes */${total}` }); res.end(); return;
        }
        end = Math.min(end, total - 1);
      }
      if (res.destroyed) return;
      res.writeHead(req.headers.range ? 206 : 200, {
        'Content-Type': 'video/mp4', 'Content-Length': end - start + 1,
        'Accept-Ranges': 'bytes', 'Cache-Control': 'private, no-store',
        ...(req.headers.range ? { 'Content-Range': `bytes ${start}-${end}/${total}` } : {})
      });
      if (req.method === 'HEAD') { res.end(); return; }
      await pipeline(Readable.from(plan.read(start, end, controller.signal), { objectMode: false, highWaterMark: 64 * 1024 }), res);
      logger.info('StreamService', `流式分片传输完成: vid=${vid}, 区间=${start}-${end}/${total}, 耗时=${Date.now() - t0}ms`);
      this.prefetch(req.query?.next_vid, quality, true, 0, allowHevc);
    } catch (error) {
      const isClientAbort = controller.signal.aborted ||
        error.name === 'AbortError' ||
        error.code === 'ERR_STREAM_PREMATURE_CLOSE' ||
        error.code === 'ECONNRESET' ||
        error.message === 'Playback disconnected';

      if (!isClientAbort) {
        const redirectFailure = isRedirectFailure(error);
        const message = redirectFailure ? '片源地址跳转异常，请稍后重试或切换分集' : (error.message || '视频源加载失败，请稍后重试');
        const code = redirectFailure ? 'CDN_REDIRECT' : (error.code || 'STREAM_ERROR');
        const status = error.status >= 400 && error.status < 600 ? error.status : 500;
        logger.error('StreamService', `流媒体播放异常 vid=${vid}: ${error.message}`, { code: error.code || 'STREAM_ERROR', status: error.status || 500, responseCode: code, quality, allowHevc, mse: req.query?.mse || '' });
        if (!res.destroyed) {
          if (!res.headersSent) {
            res.writeHead(status, {
              'Content-Type': 'application/json',
              'X-Stream-Error-Code': code,
            });
            res.end(JSON.stringify({ code, error: message }));
          }
          else res.destroy(error);
        }
      } else {
        logger.info('StreamService', `客户端断开连接 (Seek/切集): vid=${vid}`);
      }
    } finally {
      res.removeListener?.('close', disconnected);
      this.streamControllers.delete(controller);
      releaseSlot();
    }
  }

  async handleBufferedStream(req, res, vid, allowHevc = req.query?.hevc !== '0', snapshot, options = {}) {
    try {
      const controller = new AbortController();
      const disconnected = () => { if (!res.writableEnded) controller.abort(new Error('Playback disconnected')); };
      res.once?.('close', disconnected);
      let buffer;
      try {
        buffer = snapshot || await this.getDecryptedBuffer(vid, req.query?.quality || 'auto', {
          signal: controller.signal, allowHevc, background: !!options.background, group: options.group || '',
        });
      } finally {
        res.removeListener?.('close', disconnected);
      }
      if (res.destroyed) return;
      if (!options.background && req.method === 'GET' && !res.destroyed) {
        this.prefetch(req.query?.next_vid, req.query?.quality || 'auto', false, 0, allowHevc);
      }
      const total = buffer.length;
      const range = req.headers.range;

      if (!range) {
        // 无 Range 头，直接返回完整流
        res.writeHead(200, {
          'Content-Length': total,
          'Content-Type': 'video/mp4',
          'Accept-Ranges': 'bytes',
          'Cache-Control': 'private, no-store'
        });
        if (req.method === 'HEAD') return res.end();
        return res.end(buffer);
      }

      // 解析 Range 头，例如 "bytes=0-1048575"
      const match = /^bytes=(\d*)-(\d*)$/.exec(range);
      let start = NaN, end = NaN;
      if (match && (match[1] || match[2])) {
        if (!match[1]) {
          const suffix = Number(match[2]);
          if (Number.isSafeInteger(suffix) && suffix > 0) {
            start = Math.max(0, total - suffix);
            end = total - 1;
          }
        } else {
          start = Number(match[1]);
          end = match[2] ? Number(match[2]) : total - 1;
        }
      }
      if (!Number.isSafeInteger(start) || !Number.isSafeInteger(end) || start > end || start >= total) {
        res.writeHead(416, { 'Content-Range': `bytes */${total}` });
        return res.end();
      }
      end = Math.min(end, total - 1);
      const chunkSize = (end - start) + 1;

      res.writeHead(206, {
        'Content-Range': `bytes ${start}-${end}/${total}`,
        'Accept-Ranges': 'bytes',
        'Content-Length': chunkSize,
        'Content-Type': 'video/mp4',
        'Cache-Control': 'private, no-store'
      });

      if (req.method === 'HEAD') return res.end();
      res.end(buffer.subarray(start, end + 1));
    } catch (err) {
      console.error(`[StreamService] 播放流服务异常 vid: ${vid}`, err);
      if (res.destroyed) return;
      if (!res.headersSent) {
        res.writeHead(err.status || 500, {
          'Content-Type': 'application/json',
          'X-Stream-Error-Code': err.code || 'STREAM_ERROR',
        });
        res.end(JSON.stringify({
          code: err.code || 'STREAM_ERROR',
          error: err.message || '视频源加载失败，请稍后重试',
        }));
      }
    }
  }
}

module.exports = new StreamService();
