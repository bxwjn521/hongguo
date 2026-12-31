// SPDX-License-Identifier: GPL-3.0-only
const fs = require('fs');
const path = require('path');
const { randomUUID } = require('node:crypto');
const { normalizeCover } = require('../native/cover');

class StoreService {
  constructor(dataDir = process.env.HONGGUO_DATA_DIR || path.join(__dirname, '../../../data')) {
    this.dataDir = dataDir;
    this.dataFile = path.join(this.dataDir, 'user_data.json');
    this.state = {
      history: Object.create(null), // series_id -> { series_id, series_title, cover, episode_index, vid, position_sec, duration_sec, updated_at }
      searchHistory: [],
      preferences: {},
      favorites: Object.create(null), // series_id -> { series_id, series_title, cover, updated_at }
      buckets: Object.create(null), // 按账号 / 设备串号隔离的本地数据桶
      watchedMigrated: false // 旧历史记录没有已看集合时的一次性迁移标记
    };
    this.pending = Promise.resolve();
    this.lastLoadedMtime = 0;
    this.quarantinedFiles = [];
    this.init();
  }

  normalizeIdentity(identity) {
    return typeof identity === 'string' ? identity.trim().slice(0, 160) : '';
  }

  emptyBucket() {
    return {
      history: Object.create(null),
      favorites: Object.create(null),
      searchHistory: [],
      preferences: {},
      watched: Object.create(null)
    };
  }

  normalizeWatchedIndexes(value, maxCount = 10000) {
    if (!Array.isArray(value)) return [];
    return [...new Set(value
      .map(index => Math.floor(Number(index)))
      .filter(index => Number.isInteger(index) && index > 0 && index <= 100000))]
      .sort((a, b) => a - b)
      .slice(0, maxCount);
  }

  normalizeWatchedMap(raw) {
    const watched = Object.create(null);
    if (!raw || typeof raw !== 'object' || Array.isArray(raw)) return watched;
    for (const [sid, indexes] of Object.entries(raw)) {
      const seriesId = String(sid || '').trim();
      if (!/^\d{1,30}$/.test(seriesId)) continue;
      const normalized = this.normalizeWatchedIndexes(indexes);
      if (normalized.length) watched[seriesId] = normalized;
    }
    return watched;
  }

  normalizeBucket(raw) {
    if (!raw || typeof raw !== 'object' || Array.isArray(raw)) return null;
    if (!raw.history || typeof raw.history !== 'object' || Array.isArray(raw.history)) return null;
    if (!raw.favorites || typeof raw.favorites !== 'object' || Array.isArray(raw.favorites)) return null;
    const history = Object.assign(Object.create(null), raw.history);
    const watched = this.normalizeWatchedMap(raw.watched);
    // 兼容旧数据：历史记录里携带的 watched_indexes 合并进独立已看集合
    for (const [sid, item] of Object.entries(history)) {
      const legacy = this.normalizeWatchedIndexes(item?.watched_indexes);
      if (!legacy.length) continue;
      const existing = watched[sid] || [];
      watched[sid] = this.normalizeWatchedIndexes([...existing, ...legacy]);
    }
    return {
      history,
      favorites: Object.assign(Object.create(null), raw.favorites),
      searchHistory: Array.isArray(raw.searchHistory) ? raw.searchHistory.filter(x => typeof x === 'string').slice(0, 10) : [],
      preferences: this.validPreferences(raw.preferences),
      watched
    };
  }

  normalizeBuckets(raw) {
    const buckets = Object.create(null);
    if (!raw || typeof raw !== 'object' || Array.isArray(raw)) return buckets;
    for (const [key, value] of Object.entries(raw)) {
      const identity = this.normalizeIdentity(key);
      const bucket = this.normalizeBucket(value);
      if (identity && bucket) buckets[identity] = bucket;
    }
    return buckets;
  }

  readBucket(state, identity) {
    const key = this.normalizeIdentity(identity);
    if (!key) return state;
    return state?.buckets && Object.hasOwn(state.buckets, key) ? state.buckets[key] : null;
  }

  writeBucket(state, identity, updater) {
    const key = this.normalizeIdentity(identity);
    const current = this.readBucket(state, identity) || this.emptyBucket();
    const next = updater(current);
    if (!key) return { ...state, ...next };
    return { ...state, buckets: { ...(state.buckets || {}), [key]: next } };
  }

  readDiskState() {
    for (const file of [this.dataFile, `${this.dataFile}.bak`]) {
      if (!fs.existsSync(file)) continue;
      try {
        const stats = fs.statSync(file);
        const parsed = JSON.parse(fs.readFileSync(file, 'utf8'));
        const base = parsed && typeof parsed === 'object' ? this.normalizeBucket(parsed) : null;
        if (base) {
          return {
            ...base,
            buckets: this.normalizeBuckets(parsed.buckets),
            watchedMigrated: parsed.watchedMigrated === true,
            mtimeMs: stats.mtimeMs
          };
        }
      } catch {}
    }
    return null;
  }

  reloadDiskStateIfNeeded() {
    try {
      if (!fs.existsSync(this.dataFile)) return;
      const stat = fs.statSync(this.dataFile);
      if (stat.mtimeMs !== this.lastLoadedMtime) {
        const disk = this.readDiskState();
        if (disk) {
          this.state = { history: disk.history, favorites: disk.favorites, searchHistory: disk.searchHistory, preferences: disk.preferences, buckets: disk.buckets, watchedMigrated: disk.watchedMigrated === true };
          this.lastLoadedMtime = disk.mtimeMs;
        }
      }
    } catch {}
  }

  // 损坏文件改名保留现场（例如全 0 字节的坏 JSON），既避免每次启动反复解析失败，也给用户留下找回数据的机会。
  quarantineFile(file) {
    if (!file || !fs.existsSync(file)) return null;
    try {
      const stamp = new Date().toISOString().replace(/[:.]/g, '-');
      const target = `${file}.corrupt-${stamp}`;
      fs.renameSync(file, target);
      this.quarantinedFiles.push(target);
      return target;
    } catch (_) {
      // 隔离失败（例如文件被占用）不应阻塞启动：save() 的原子 rename 会覆盖坏文件。
      return null;
    }
  }

  init() {
    fs.mkdirSync(this.dataDir, { recursive: true });
    const corruptFiles = [];
    let loaded = false;
    for (const file of [this.dataFile, `${this.dataFile}.bak`]) {
      if (!fs.existsSync(file)) continue;
      try {
        const stats = fs.statSync(file);
        const parsed = JSON.parse(fs.readFileSync(file, 'utf8'));
        const base = parsed && typeof parsed === 'object' ? this.normalizeBucket(parsed) : null;
        if (!base) throw new Error('Invalid user data');
        for (const field of ['history', 'favorites']) this.state[field] = Object.assign(Object.create(null), base[field]);
        this.state.searchHistory = base.searchHistory;
        this.state.preferences = base.preferences;
        this.state.buckets = this.normalizeBuckets(parsed.buckets);
        this.state.watchedMigrated = parsed.watchedMigrated === true;
        this.lastLoadedMtime = stats.mtimeMs;
        // 已经从这份文件恢复；把之前遇到的坏文件隔离掉，避免下次启动再次报错。
        for (const bad of corruptFiles) this.quarantineFile(bad);
        loaded = true;
        break;
      } catch (_) {
        corruptFiles.push(file);
      }
    }
    if (!loaded) {
      // 主数据与备份都不可用：隔离坏文件后以空状态继续运行。
      // 旧实现会保留 loadError 并让 save() 永久抛错，导致进度/收藏/搜索历史/设置全部无法保存。
      for (const bad of corruptFiles) this.quarantineFile(bad);
      this.lastLoadedMtime = 0;
    }
    this.migrateLegacyWatched();
  }

  /** 旧历史记录没有已看集合：一次性把当前续播集视为已看，之后不再重复迁移。 */
  migrateLegacyWatched() {
    if (this.state.watchedMigrated === true) return;
    let changed = false;
    for (const bucket of Object.values(this.state.buckets || {})) {
      if (!bucket || typeof bucket !== 'object') continue;
      if (!bucket.watched || typeof bucket.watched !== 'object') bucket.watched = Object.create(null);
      for (const [sid, item] of Object.entries(bucket.history || {})) {
        const existing = this.normalizeWatchedIndexes(bucket.watched[sid]);
        const legacy = this.normalizeWatchedIndexes(item?.watched_indexes);
        let merged = this.normalizeWatchedIndexes([...existing, ...legacy]);
        if (!merged.length) {
          const current = Math.floor(Number(item?.episode_index) || 0);
          if (current > 0) merged = [current];
        }
        if (merged.length) {
          const before = existing.join(',');
          if (before !== merged.join(',')) {
            bucket.watched[sid] = merged;
            item.watched_indexes = merged;
            changed = true;
          }
        }
      }
    }
    this.state.watchedMigrated = true;
    this.pending = Promise.resolve()
      .then(() => this.save(this.state))
      .catch(() => {});
  }

  /** 读取时把旧 watched_indexes 与独立集合合并，避免页面看到过期集合。 */
  effectiveWatched(bucket, seriesId) {
    if (!bucket) return [];
    const sid = String(seriesId || '');
    const fromStore = this.normalizeWatchedIndexes(bucket.watched?.[sid]);
    const fromHistory = this.normalizeWatchedIndexes(bucket.history?.[sid]?.watched_indexes);
    return this.normalizeWatchedIndexes([...fromStore, ...fromHistory]);
  }

  async rename(source, destination) {
    for (let attempt = 0; ; attempt++) {
      try { return await fs.promises.rename(source, destination); }
      catch (error) {
        if (!['EBUSY', 'EPERM', 'EACCES'].includes(error.code) || attempt >= 3) throw error;
        await new Promise(resolve => setTimeout(resolve, 25 * (2 ** attempt)));
      }
    }
  }

  async save(nextState) {
    await fs.promises.mkdir(this.dataDir, { recursive: true });
    const tempFile = `${this.dataFile}.${randomUUID()}.tmp`;
    const backupTemp = `${tempFile}.bak`;
    try {
      await fs.promises.writeFile(tempFile, JSON.stringify(nextState, null, 2), { encoding: 'utf8', mode: 0o600 });
      await fs.promises.writeFile(backupTemp, JSON.stringify(this.state, null, 2), { encoding: 'utf8', mode: 0o600 });
      await this.rename(backupTemp, `${this.dataFile}.bak`);
      await this.rename(tempFile, this.dataFile);
      this.state = nextState;
      try {
        const stat = await fs.promises.stat(this.dataFile);
        this.lastLoadedMtime = stat.mtimeMs;
      } catch {}
    } finally {
      await Promise.allSettled([tempFile, backupTemp].map(file => fs.promises.rm(file, { force: true })));
    }
  }

  mutate(update) {
    const task = this.pending.catch(() => {}).then(async () => {
      this.reloadDiskStateIfNeeded();
      const { state, result } = update(this.state);
      await this.save(state);
      return result;
    });
    this.pending = task;
    return task;
  }

  validateSeries(item) {
    if (!item || typeof item.series_id !== 'string' || !/^\d{1,30}$/.test(item.series_id)) {
      throw Object.assign(new Error('无效的 series_id'), { status: 400 });
    }
  }

  validPreferences(value) {
    const valid = {};
    if (!value || typeof value !== 'object' || Array.isArray(value)) return valid;
    if (typeof value.danmakuEnabled === 'boolean') valid.danmakuEnabled = value.danmakuEnabled;
    if (['fast', 'medium', 'slow'].includes(value.danmakuSpeed)) valid.danmakuSpeed = value.danmakuSpeed;
    if (Number.isInteger(value.danmakuRows) && value.danmakuRows >= 1 && value.danmakuRows <= 5) valid.danmakuRows = value.danmakuRows;
    if (Number.isInteger(value.danmakuFontSize) && value.danmakuFontSize >= 12 && value.danmakuFontSize <= 48) valid.danmakuFontSize = value.danmakuFontSize;
    if (Number.isInteger(value.danmakuScrollSeconds) && value.danmakuScrollSeconds >= 3 && value.danmakuScrollSeconds <= 60) valid.danmakuScrollSeconds = value.danmakuScrollSeconds;
    if (typeof value.danmakuOpacity === 'number' && Number.isFinite(value.danmakuOpacity) && value.danmakuOpacity >= 0.01 && value.danmakuOpacity <= 1) valid.danmakuOpacity = value.danmakuOpacity;
    if (typeof value.danmakuLikesPriority === 'boolean') valid.danmakuLikesPriority = value.danmakuLikesPriority;
    if (typeof value.volume === 'number' && Number.isFinite(value.volume) && value.volume >= 0 && value.volume <= 1) valid.volume = value.volume;
    if (typeof value.isMuted === 'boolean') valid.isMuted = value.isMuted;
    if (['0.75', '1.0', '1.25', '1.5', '2.0', '3.0'].includes(value.playbackRate)) valid.playbackRate = value.playbackRate;
    if (['contain', 'cover'].includes(value.fitMode)) valid.fitMode = value.fitMode;
    if (['auto', '1080p', '720p', '540p', '360p'].includes(value.videoQuality)) valid.videoQuality = value.videoQuality;
    return valid;
  }

  getPreferences(identity = '') {
    this.reloadDiskStateIfNeeded();
    const bucket = this.readBucket(this.state, identity);
    return bucket ? { ...bucket.preferences } : {};
  }

  updatePreferences(value, identity = '') {
    const valid = this.validPreferences(value);
    if (!Object.keys(valid).length || Object.keys(valid).length !== Object.keys(value || {}).length) {
      throw Object.assign(new Error('无效的播放器设置'), { status: 400 });
    }
    return this.mutate(state => {
      let preferences = {};
      const nextState = this.writeBucket(state, identity, bucket => {
        preferences = { ...bucket.preferences, ...valid };
        return { ...bucket, preferences };
      });
      return { state: nextState, result: preferences };
    });
  }

  getSearchHistory(identity = '') {
    this.reloadDiskStateIfNeeded();
    const bucket = this.readBucket(this.state, identity);
    return bucket ? [...bucket.searchHistory] : [];
  }

  updateSearchHistory(action, value, identity = '') {
    if (!['add', 'remove', 'clear'].includes(action) ||
        (action !== 'clear' && (typeof value !== 'string' || !value.trim() || value.trim().length > 200))) {
      throw Object.assign(new Error('无效的搜索历史'), { status: 400 });
    }
    const keyword = action === 'clear' ? '' : value.trim();
    return this.mutate(state => {
      let searchHistory = [];
      const nextState = this.writeBucket(state, identity, bucket => {
        const remaining = bucket.searchHistory.filter(item => item !== keyword);
        searchHistory = action === 'clear' ? [] : action === 'add' ? [keyword, ...remaining].slice(0, 10) : remaining;
        return { ...bucket, searchHistory };
      });
      return { state: nextState, result: searchHistory };
    });
  }

  /**
   * 记录/更新播放进度
   */
  updateProgress(item, identity = '') {
    this.validateSeries(item);
    for (const field of ['episode_index', 'position_sec', 'duration_sec']) {
      const value = item[field];
      if (value !== undefined && (!Number.isFinite(value) || value < 0 || (field === 'episode_index' && (!Number.isInteger(value) || value < 1)))) {
        throw Object.assign(new Error(`无效的 ${field}`), { status: 400 });
      }
    }
    const sid = String(item.series_id);
    const providedWatched = Array.isArray(item.watched_indexes) ? this.normalizeWatchedIndexes(item.watched_indexes) : null;
    let savedProgress = null;
    return this.mutate(state => {
      const nextState = this.writeBucket(state, identity, bucket => {
        const prevHistory = bucket.history[sid] || null;
        const prevWatched = this.effectiveWatched(bucket, sid);
        // 已看集合只增不减；请求未携带 watched_indexes 时保留原集合，避免旧客户端清空
        const watched = this.normalizeWatchedIndexes([
          ...prevWatched,
          ...(providedWatched || []),
        ]);
        const progress = {
          series_id: sid,
          series_title: item.series_title || prevHistory?.series_title || '',
          cover: normalizeCover(item.cover || prevHistory?.cover || ''),
          episode_index: Number(item.episode_index) || prevHistory?.episode_index || 1,
          vid: String(item.vid || prevHistory?.vid || ''),
          position_sec: Number(item.position_sec) || 0,
          duration_sec: Number(item.duration_sec) || 0,
          watched_indexes: watched,
          updated_at: Date.now()
        };
        savedProgress = progress;
        const watchedMap = { ...(bucket.watched || {}) };
        if (watched.length) watchedMap[sid] = watched;
        else delete watchedMap[sid];
        return {
          ...bucket,
          watched: watchedMap,
          history: { ...bucket.history, [sid]: progress }
        };
      });
      return { state: nextState, result: savedProgress };
    });
  }

  /**
   * 获取观影历史（按更新时间倒序）
   */
  getHistory(identity = '') {
    this.reloadDiskStateIfNeeded();
    const bucket = this.readBucket(this.state, identity);
    if (!bucket) return [];
    return Object.values(bucket.history)
      .map(item => ({
        ...item,
        watched_indexes: this.effectiveWatched(bucket, item.series_id),
        cover: normalizeCover(item.cover),
      }))
      .sort((a, b) => (b.updated_at || 0) - (a.updated_at || 0));
  }

  /**
   * 获取单部剧集存储的历史进度
   */
  getSeriesProgress(seriesId, identity = '') {
    if (!seriesId) return null;
    this.reloadDiskStateIfNeeded();
    const bucket = this.readBucket(this.state, identity);
    if (!bucket || !Object.hasOwn(bucket.history, String(seriesId))) return null;
    const item = bucket.history[String(seriesId)];
    return { ...item, watched_indexes: this.effectiveWatched(bucket, seriesId) };
  }

  /** 获取指定身份的独立已看集合（series_id -> [集数]） */
  getWatchedMap(identity = '') {
    this.reloadDiskStateIfNeeded();
    const bucket = this.readBucket(this.state, identity);
    if (!bucket) return {};
    const map = {};
    for (const sid of Object.keys(bucket.watched || {})) {
      const indexes = this.effectiveWatched(bucket, sid);
      if (indexes.length) map[sid] = indexes;
    }
    // 兼容旧历史里尚未合并进独立集合的 watched_indexes
    for (const [sid, item] of Object.entries(bucket.history || {})) {
      if (map[sid]) continue;
      const indexes = this.normalizeWatchedIndexes(item?.watched_indexes);
      if (indexes.length) map[sid] = indexes;
    }
    return map;
  }

  getWatchedSet(seriesId, identity = '') {
    if (!seriesId) return [];
    this.reloadDiskStateIfNeeded();
    const bucket = this.readBucket(this.state, identity);
    return this.effectiveWatched(bucket, seriesId);
  }

  /** 合并客户端上报的已看集合（并集），返回该身份合并后的全量集合 */
  mergeWatched(identity = '', seriesMap = {}) {
    const incoming = this.normalizeWatchedMap(seriesMap);
    return this.mutate(state => {
      let mergedMap = {};
      const nextState = this.writeBucket(state, identity, bucket => {
        const watched = Object.assign(Object.create(null), this.normalizeWatchedMap(bucket.watched));
        for (const [sid, item] of Object.entries(bucket.history || {})) {
          const legacy = this.normalizeWatchedIndexes(item?.watched_indexes);
          if (!legacy.length) continue;
          watched[sid] = this.normalizeWatchedIndexes([...this.normalizeWatchedIndexes(watched[sid]), ...legacy]);
        }
        for (const [sid, indexes] of Object.entries(incoming)) {
          watched[sid] = this.normalizeWatchedIndexes([...this.normalizeWatchedIndexes(watched[sid]), ...indexes]);
        }
        const history = { ...bucket.history };
        for (const [sid, indexes] of Object.entries(watched)) {
          if (history[sid]) history[sid] = { ...history[sid], watched_indexes: indexes };
        }
        mergedMap = {};
        for (const [sid, indexes] of Object.entries(watched)) {
          if (indexes.length) mergedMap[sid] = indexes;
        }
        return { ...bucket, watched, history };
      });
      return { state: nextState, result: mergedMap };
    });
  }

  /** 将 source 身份的已看集合并入 target 身份并清空 source（登录时合并未登录集合） */
  mergeWatchedInto(sourceIdentity = '', targetIdentity = '') {
    const sourceKey = this.normalizeIdentity(sourceIdentity);
    const targetKey = this.normalizeIdentity(targetIdentity);
    if (!sourceKey || !targetKey || sourceKey === targetKey) return Promise.resolve(0);
    return this.mutate(state => {
      const sourceBucket = this.readBucket(state, sourceKey);
      const sourceMap = {};
      if (sourceBucket) {
        for (const sid of new Set([...Object.keys(sourceBucket.watched || {}), ...Object.keys(sourceBucket.history || {})])) {
          const indexes = this.effectiveWatched(sourceBucket, sid);
          if (indexes.length) sourceMap[sid] = indexes;
        }
      }
      const entries = Object.entries(sourceMap);
      if (!entries.length) return { state, result: 0 };
      let merged = 0;
      const nextState = this.writeBucket(state, targetKey, bucket => {
        const watched = Object.assign(Object.create(null), this.normalizeWatchedMap(bucket.watched));
        for (const [sid, indexes] of entries) {
          watched[sid] = this.normalizeWatchedIndexes([...this.normalizeWatchedIndexes(watched[sid]), ...indexes]);
          merged++;
        }
        const history = { ...bucket.history };
        for (const [sid, indexes] of entries) {
          if (history[sid]) history[sid] = { ...history[sid], watched_indexes: watched[sid] };
        }
        return { ...bucket, watched, history };
      });
      const clearedState = this.writeBucket(nextState, sourceKey, bucket => {
        const history = Object.assign(Object.create(null), bucket.history);
        for (const [sid, item] of Object.entries(history)) {
          if (Array.isArray(item?.watched_indexes) && item.watched_indexes.length) {
            history[sid] = { ...item, watched_indexes: [] };
          }
        }
        return { ...bucket, watched: Object.create(null), history };
      });
      return { state: clearedState, result: merged };
    });
  }

  /**
   * 切换收藏状态
   */
  toggleFavorite(series, identity = '') {
    this.validateSeries(series);
    const sid = String(series.series_id);
    return this.mutate(state => {
      let result = false;
      const nextState = this.writeBucket(state, identity, bucket => {
        const favorites = { ...bucket.favorites };
        const exists = Object.hasOwn(favorites, sid);
        if (exists) delete favorites[sid];
        else favorites[sid] = {
          series_id: sid, series_title: series.series_title || '', cover: normalizeCover(series.cover),
          episode_count: series.episode_count || series.total || 0, updated_at: Date.now()
        };
        result = !exists;
        return { ...bucket, favorites };
      });
      return { state: nextState, result };
    });
  }

  /**
   * 获取所有收藏
   */
  getFavorites(identity = '') {
    this.reloadDiskStateIfNeeded();
    const bucket = this.readBucket(this.state, identity);
    if (!bucket) return [];
    return Object.values(bucket.favorites)
      .map(item => ({ ...item, cover: normalizeCover(item.cover) }))
      .sort((a, b) => (b.updated_at || 0) - (a.updated_at || 0));
  }

  /**
   * 判断单剧是否已收藏
   */
  isFavorite(seriesId, identity = '') {
    this.reloadDiskStateIfNeeded();
    const bucket = this.readBucket(this.state, identity);
    return Boolean(bucket && Object.hasOwn(bucket.favorites, String(seriesId)));
  }

  /**
   * 旧版未绑定身份的共享本地历史 + 升级后旧缓存网页写入的匿名历史，合并用于迁移到网页端当前登录账号。
   */
  getLegacyMigrationHistory() {
    this.reloadDiskStateIfNeeded();
    const merged = new Map();
    const add = item => {
      const sid = String(item?.series_id || '');
      if (!/^\d{1,30}$/.test(sid)) return;
      const updatedAt = Number(item.updated_at) || 0;
      const prev = merged.get(sid);
      if (prev && (Number(prev.updated_at) || 0) >= updatedAt) return;
      merged.set(sid, {
        ...item,
        series_id: sid,
        cover: normalizeCover(item.cover),
        updated_at: updatedAt
      });
    };
    Object.values(this.state.history || {}).forEach(add);
    const anonymous = this.state.buckets?.['device:anonymous']?.history;
    if (anonymous) Object.values(anonymous).forEach(add);
    return [...merged.values()].sort((a, b) => (Number(b.updated_at) || 0) - (Number(a.updated_at) || 0));
  }

  mergeHistoryForIdentity(identity, items = []) {
    const list = Array.isArray(items) ? items : [];
    if (!list.length) return Promise.resolve(0);
    return this.mutate(state => {
      let merged = 0;
      const nextState = this.writeBucket(state, identity, bucket => {
        const history = { ...bucket.history };
        const watched = Object.assign(Object.create(null), this.normalizeWatchedMap(bucket.watched));
        for (const raw of list) {
          const sid = String(raw?.series_id || '');
          if (!/^\d{1,30}$/.test(sid)) continue;
          const updatedAt = Number(raw?.updated_at) || 0;
          const prev = history[sid];
          if (prev && (Number(prev.updated_at) || 0) >= updatedAt) continue;
          const incomingWatched = this.normalizeWatchedIndexes(raw?.watched_indexes);
          if (incomingWatched.length) {
            watched[sid] = this.normalizeWatchedIndexes([...this.normalizeWatchedIndexes(watched[sid]), ...incomingWatched]);
          }
          history[sid] = {
            series_id: sid,
            series_title: raw.series_title || '',
            cover: normalizeCover(raw.cover),
            episode_index: Number(raw.episode_index) || 1,
            vid: String(raw.vid || ''),
            position_sec: Number(raw.position_sec) || 0,
            duration_sec: Number(raw.duration_sec) || 0,
            watched_indexes: this.effectiveWatched({ ...bucket, watched }, sid),
            updated_at: updatedAt
          };
          merged++;
        }
        return { ...bucket, history, watched };
      });
      return { state: nextState, result: merged };
    });
  }

  consumeLegacyHistory() {
    return this.mutate(state => {
      const buckets = { ...(state.buckets || {}) };
      if (buckets['device:anonymous']) {
        buckets['device:anonymous'] = { ...buckets['device:anonymous'], history: Object.create(null) };
      }
      return {
        state: { ...state, history: Object.create(null), buckets },
        result: { success: true }
      };
    });
  }

  /** 仅清空指定身份桶的观看历史，保留收藏、搜索历史与偏好设置。 */
  deleteHistory(seriesIds, identity = '') {
    const list = Array.isArray(seriesIds) ? seriesIds : [seriesIds];
    const ids = [...new Set(list
      .map(value => String(value ?? '').trim())
      .filter(value => /^\d{1,30}$/.test(value) && /[1-9]/.test(value)))];
    if (!ids.length) throw Object.assign(new Error('剧集编号无效'), { status: 400 });
    const targets = new Set(ids);
    this.reloadDiskStateIfNeeded();
    return this.mutate(state => {
      const nextState = this.writeBucket(state, identity, bucket => {
        const history = { ...(bucket.history || {}) };
        let removed = 0;
        for (const id of targets) {
          if (Object.prototype.hasOwnProperty.call(history, id)) {
            delete history[id];
            removed += 1;
          }
        }
        return removed ? { ...bucket, history } : bucket;
      });
      return { state: nextState, result: { success: true, deletedIds: ids } };
    });
  }

  clearHistoryForIdentity(identity = '') {
    this.reloadDiskStateIfNeeded();
    const bucket = this.readBucket(this.state, identity);
    if (!bucket || !Object.keys(bucket.history).length) return Promise.resolve({ success: true });
    return this.mutate(state => {
      const nextState = this.writeBucket(state, identity, current => ({
        ...current,
        history: Object.create(null)
      }));
      return { state: nextState, result: { success: true } };
    });
  }

  /**
   * 清空指定身份或默认本地的历史、收藏、搜索历史、偏好设置。
   */
  resetLocalData(identity = '') {
    return this.mutate(state => ({
      state: this.writeBucket(state, identity, () => this.emptyBucket()),
      result: { success: true },
    }));
  }
}

module.exports = new StoreService();
