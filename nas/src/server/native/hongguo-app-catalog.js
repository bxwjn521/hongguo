const fs = require('node:fs');
const path = require('node:path');
const { randomUUID } = require('node:crypto');
const { signedMetadataRequest, signedAccountRequest, parseSearchInteger, requestJson } = require('./app-source');
const playbackDevice = require('./playback-device');
const { cleanTitle, appCover } = require('./hongguo-app-search');
const { extractOfficialBadge } = require('./official-badge');

const SITE = 'https://hongguoduanju.com';
const CATEGORY_API = '/reading/distribution/category/landpage/v/';
const RANK_API = '/reading/bookapi/bookmall/cell/change/v';
const CATEGORIES = { 'real-drama': ['default', 'short_play'], 'comic-drama': ['comic_series', 'comic_series'], 'ai-drama': ['ai_series', 'ai_series'], 'recommend': ['default', 'short_play'] };
const RANKS = { 'hot-drama': ['all', 'ranklist_hot_play_sc'], 'hot-real-drama': ['human', 'human_hot_play'],
  'hot-comic-drama': ['comic_series_rank', 'comic_series_hot_play'], 'hot-ai-drama': ['ai_playlet', 'ai_playlet_hot_play'] };
const TIMEOUT_MS = 10000, CACHE_MS = 30 * 60 * 1000, MAX_SESSIONS = 32, MAX_PAGES = 16;
const sessions = new Map();

// 官方 App 首页无限推荐流（AI/真人各自独立单元流）：tab/v1 获取 cell 上下文，之后 cell/change/v1 持续续刷
const FEED_CATEGORIES = {
  'ai-drama': { tabType: '16', contentType: 1004 },
  'real-drama': { tabType: '39', contentType: 1 },
  'recommend': { tabType: '16', contentType: null },
};
const FEED_PAGE_SIZE = 6;
const FEED_STAT_PATH = '/reading/distribution/recommend_stat/report/v1/';
const FEED_RECENT_IMPR_LIMIT = 30;
const FEED_FILTER_LIMIT = 540;
const FEED_REC_FILTER_LIMIT = 20;
const FEED_CACHE_MS = 7 * 24 * 60 * 60 * 1000;
const FEED_HOSTS = [
  'api5-normal-sinfonlinea.fqnovel.com',
  'api5-normal-hl.fqnovel.com',
  'api5-normal-lf.fqnovel.com',
  'api5-normal-sinfonlineb.fqnovel.com',
];
const FEED_BASE = {
  channel: 'update_64', device_platform: 'android', os: 'android', ssmix: 'a', device_type: '25053RT47C',
  device_brand: 'Redmi', language: 'zh', os_api: '36', os_version: '16', resolution: '1280*2772', dpi: '520',
  ac: 'wifi', bottom_tab_type: '7', landing_bottom_tab_type: '7',
};
const FEED_PRESERVE_FIELDS = ['series_id', 'bookstore_id', 'cell_id', 'plan_id', 'video_id', 'vid', 'recommend_group_id'];
const feedSessions = new Map();
const FEED_STORE_FILE = path.join(process.env.HONGGUO_DATA_DIR || path.join(__dirname, '../../../data'), 'feed_sessions.json');
let feedPersistTimer = null;
const appError = (message, code = 'APP_SCHEMA') => Object.assign(new Error(message), { code });
const fail = (error, sourceUrl) => ({ success: false, error: `${error.message}，可重试或切换官网`, code: error.code || 'APP_NETWORK', sourceUrl });

function discard(key, state) {
  for (const request of state.pending.values()) request.controller.abort();
  sessions.delete(key);
}

function catalogCover(value) {
  const compatible = appCover(value);
  try {
    const url = new URL(value);
    if (!/\.heic$/i.test(url.pathname)) return compatible;
    if (!['http:', 'https:'].includes(url.protocol) || !/(^|\.)(fqnovelpic\.com|byteimg\.com)$/i.test(url.hostname) ||
        !url.pathname.startsWith('/novel-pic/') || !url.pathname.includes('~')) return '';
    // Verified public JPEG object variant (aston314/hongguo-tv); do not reuse HEIC signatures.
    return `https://p3-novel.byteimg.com${url.pathname.split('~', 1)[0]}~tplv-shrink:640:0.image`;
  } catch (_) { return compatible; }
}

function cards(rows, contentTypes) {
  const seen = new Set();
  return rows.flatMap(video => {
    const rawId = video?.series_id;
    if (typeof rawId === 'number' && !Number.isSafeInteger(rawId)) return [];
    const id = String(rawId || ''), title = cleanTitle(video?.title || video?.series_title || video?.series_name);
    if (!/^\d{1,30}$/.test(id) || !title || seen.has(id) || !contentTypes.includes(Number(video.content_type))) return [];
    seen.add(id);
    const tags = Array.isArray(video.sub_title_list) ? video.sub_title_list.map(item => cleanTitle(item?.content)).filter(Boolean).slice(0, 4) : [];
    const episodes = Array.isArray(video.episodes) ? video.episodes : null;
    const upcoming = Number(video.content_type) === 1007;
    const badge = extractOfficialBadge(video);
    return [{ series_id: id, series_title: title, cover: catalogCover(video.cover), episode_count: parseSearchInteger(video.episode_cnt) || episodes?.length || 0,
      description: cleanTitle(video.video_desc || video.series_intro), tags, completion_status: 'unknown',
      ...(badge ? { official_badge: badge.text, official_badge_color: badge.color } : {}),
      ...(upcoming ? { upcoming: true } : {}),
      ...(episodes?.length ? { episodes } : {}),
      ...(video._feed_impression ? { _feed_impression: video._feed_impression } : {}),
      source: 'hongguo', url: `${SITE}/detail?series_id=${id}` }];
  });
}

const FILTER_FIELD_MAP = {
  genre: 'genre',
  sort: 'sort',
  category_dim_theme: 'category_dim_theme',
  category_dim_role: 'category_dim_role',
  category_dim_epoch: 'category_dim_epoch',
  category_dim_art_style: 'category_dim_art_style',
  gender: 'gender',
  online_time: 'online_time',
  content_type: 'content_type',
  update_status: 'creation_status',
  creation_status: 'creation_status',
};
const FILTER_VALUE_RE = /^[A-Za-z0-9_]{1,40}$/;
// 官方筛选接口实测支持多选的维度（其余维度只取第一个值）
const MULTI_FILTER_TYPES = new Set(['category_dim_role', 'category_dim_epoch', 'category_dim_art_style']);
const RANK_CELL_ID = '7470092475068071998';
const RANK_SESSION_TTL = 5 * 60 * 1000;
const RANK_META_TTL = 10 * 60 * 1000;
const RANK_APP_OPTIONS = { versionCode: '74532', versionName: '7.4.5.32' };
const rankSessions = new Map();
let rankMetaCache = null;

function normalizeSelectorRows(rows) {
  if (!Array.isArray(rows)) return [];
  const result = [];
  for (const row of rows) {
    const type = typeof row?.type === 'string' ? row.type.trim() : '';
    if (!type || !Object.prototype.hasOwnProperty.call(FILTER_FIELD_MAP, type)) continue;
    const items = (Array.isArray(row.items) ? row.items : []).flatMap(item => {
      const id = String(item?.selector_item_id ?? '').trim();
      const label = cleanTitle(item?.show_name || '');
      if (!id || !label || !FILTER_VALUE_RE.test(id)) return [];
      return [{ id, label }];
    });
    if (!items.length) continue;
    const rawLabel = cleanTitle(row.row_name || '');
    const normalizedLabel = rawLabel.replace(/^全部\s*/, '') || cleanTitle(type);
    const label = type === 'genre' ? '题材' : normalizedLabel;
    result.push({ type, label, items });
  }
  return result;
}

function normalizeFilters(filters = {}) {
  const out = {};
  if (!filters || typeof filters !== 'object' || Array.isArray(filters)) return out;
  for (const [rawKey, rawValue] of Object.entries(filters)) {
    if (!Object.prototype.hasOwnProperty.call(FILTER_FIELD_MAP, rawKey)) continue;
    const multi = MULTI_FILTER_TYPES.has(rawKey);
    const rawList = Array.isArray(rawValue) ? rawValue : [rawValue];
    const values = [];
    for (const raw of rawList) {
      if (raw === undefined || raw === null || raw === '') continue;
      const str = String(raw).trim();
      if (!str) continue;
      if (!FILTER_VALUE_RE.test(str)) throw appError('筛选条件无效', 'APP_INPUT');
      if (!values.includes(str)) values.push(str);
      if (!multi) break;
      if (values.length >= 30) break;
    }
    if (!values.length) continue;
    out[rawKey] = multi ? values : values[0];
  }
  return out;
}

function buildSelectItems(category, filters = {}) {
  const selectItems = {
    genre: [CATEGORIES[category]?.[1] || 'short_play'],
    sort: ['hot_score'],
    category_dim_theme: [],
    category_dim_role: [],
    category_dim_epoch: [],
    category_dim_art_style: [],
    gender: [],
    online_time: [],
    creation_status: [],
    content_type: [],
  };
  for (const [type, raw] of Object.entries(filters)) {
    const key = FILTER_FIELD_MAP[type];
    if (!key) continue;
    const values = (Array.isArray(raw) ? raw : [raw]).map(value => {
      if (key === 'creation_status' && value.startsWith('update_status_')) return `creation_status_${value.slice('update_status_'.length)}`;
      return value;
    });
    selectItems[key] = values;
  }
  return selectItems;
}

function parsePage(payload, category, genre, page, cursor, state, sourceUrl) {
  if (!payload || typeof payload !== 'object' || !Object.hasOwn(payload, 'code')) throw appError('App 目录返回异常数据');
  if (Number(payload.code) !== 0) throw appError('App 目录服务暂不可用', 'APP_BUSINESS');
  const data = payload.data;
  if (!data || typeof data !== 'object') throw appError('App 目录缺少列表数据');
  const ranking = RANKS[category], view = data.cell_view;
  let rows, genres = state.genres;
  let selectorRows = state.selectorRows || [];
  if (ranking) {
    if (!Array.isArray(view?.cell_data)) throw appError('App 榜单结构异常');
    const selected = view.cell_selector?.outer_row?.items?.find(item => item.is_selected === true);
    const child = selected?.sub_cell_selector?.outer_row?.items?.find(item => item.is_selected === true);
    if (selected && (selected.selector_item_id !== ranking[0] || child?.selector_item_id !== ranking[1])) throw appError('App 返回了其他榜单');
    rows = view.cell_data.flatMap(cell => Array.isArray(cell?.video_data) ? cell.video_data : cell?.video_data ? [cell.video_data] : []);
    if (!rows.length && view.cell_data.some(cell => cell?.ugc_user_data?.length)) throw appError('App 返回了演员榜，未作为短剧展示');
  } else {
    if (!Array.isArray(data.video_data)) throw appError('App 分类结构异常');
    rows = data.video_data;
    if (Array.isArray(data.selector_rows) && (page === 1 || data.selector_rows.length)) {
      const normalized = normalizeSelectorRows(data.selector_rows);
      if (normalized.length) selectorRows = normalized;
      const themes = selectorRows.find(row => row.type === 'category_dim_theme');
      genres = (themes?.items || []).map(item => ({ slug: item.id, label: item.label }));
      if (genre && !genres.some(item => item.slug === genre)) throw appError('App 题材已变化，请重新加载分类', 'APP_INPUT');
    }
  }
  const liveAction = category === 'real-drama' || category === 'hot-real-drama';
  const results = cards(rows, category === 'hot-drama' ? [1, 1004] : liveAction ? [1] : [1004]);
  if (rows.length && !results.length) throw appError('App 目录未返回有效短剧');
  const more = (data.has_more ?? view?.has_more) === true;
  const offset = parseSearchInteger(data.next_offset ?? view?.next_offset);
  const sessionId = data.session_id ?? view?.session_id;
  if (more && (offset === null || offset <= cursor.offset || typeof sessionId !== 'string' || !sessionId || sessionId.length > 4096)) {
    throw appError('App 分页游标无效，请重新加载第 1 页', 'APP_CURSOR');
  }
  // 不设固定页数上限：与官方一致，按 has_more 一直翻页，翻到哪里加载到哪里
  return { response: { success: true, results, page, total: 0, totalPages: 0, hasMore: more, genres, selectorRows: page === 1 ? selectorRows : [], sourceUrl },
    next: more ? { offset, sessionId } : null };
}

function discardFeed(key, state) {
  for (const request of state.pending.values()) request.controller.abort();
  feedSessions.delete(key);
  scheduleFeedPersist();
}

function normalizeFeedRow(video) {
  const detail = video?.video_detail || video || {};
  const episodes = Array.isArray(detail.video_list)
    ? detail.video_list.map((episode, index) => ({
      vid: String(episode?.vid || ''),
      vid_index: Number(episode?.vid_index) > 0 ? Number(episode.vid_index) : index + 1,
    })).filter(episode => /^\d{1,30}$/.test(episode.vid))
    : [];
  const tagInfo = video?.tag_info || detail?.tag_info || null;
  const reasonList = video?.recommend_reason_list || detail?.recommend_reason_list || '';
  return {
    ...detail,
    ...(tagInfo ? { tag_info: tagInfo } : {}),
    ...(reasonList ? { recommend_reason_list: reasonList } : {}),
    series_id: detail.series_id ?? detail.book_id ?? detail.series_id_str ?? '',
    title: detail.series_title || detail.book_name || detail.title || '',
    cover: detail.series_cover || detail.cover || video?.cover || '',
    video_desc: detail.series_intro || detail.video_desc || '',
    series_intro: detail.series_intro || detail.video_desc || '',
    episodes,
  };
}

function feedNumericId(value, strict = true) {
  const text = String(value ?? '').trim();
  const pattern = strict ? /^[1-9]\d{0,29}$/ : /^\d{1,30}$/;
  return pattern.test(text) ? text : '';
}

function feedFilterRecord(node) {
  if (!node || typeof node !== 'object') return null;
  const direct = node.rec_filter_info;
  if (direct && typeof direct === 'object' && !Array.isArray(direct)) return direct;
  const extra = node.cell_extra_data && typeof node.cell_extra_data === 'object' ? node.cell_extra_data.rec_filter_info : null;
  return extra && typeof extra === 'object' && !Array.isArray(extra) ? extra : null;
}

function feedImpressionFor(card, video, cellShowType, isRecommend) {
  const detail = video?.video_detail && typeof video.video_detail === 'object' ? video.video_detail : {};
  const row = Object.keys(detail).length ? detail : video;
  const id = feedNumericId(row.series_id ?? video?.series_id ?? row.book_id ?? video?.book_id, false);
  if (!id) return null;
  const recFilter = feedFilterRecord(video) || feedFilterRecord(detail) || feedFilterRecord(card);
  const groupId = feedNumericId(video?.recommend_group_id)
    || feedNumericId(detail.recommend_group_id)
    || feedNumericId(recFilter?.rec_group_id)
    || (isRecommend ? id : '');
  if (!groupId) return null;
  const contentType = Number(row.content_type ?? video?.content_type ?? 1);
  const showType = Number(card?.show_type || video?.show_type || cellShowType) || 407;
  return {
    series_id: id,
    group_id: groupId,
    recommend_info: String(video?.recommend_info || detail.recommend_info || card?.recommend_info || ''),
    content_type: Number.isFinite(contentType) && contentType > 0 ? contentType : 1,
    show_type: showType,
  };
}

function feedRowsFromCell(cell, isRecommend = false) {
  const rows = [];
  const cellShowType = Number(cell?.show_type) || 0;
  const cardList = Array.isArray(cell?.cell_data)
    ? cell.cell_data
    : (Array.isArray(cell?.video_data) ? [cell] : []);
  for (const card of cardList) {
    for (const video of Array.isArray(card?.video_data) ? card.video_data : []) {
      const row = normalizeFeedRow(video);
      const impression = feedImpressionFor(card, video, cellShowType, isRecommend);
      if (impression) row._feed_impression = impression;
      rows.push(row);
    }
  }
  return rows;
}

function feedRowsFromTab(tab, isRecommend = false) {
  const rows = [];
  for (const cell of Array.isArray(tab?.cell_data) ? tab.cell_data : []) rows.push(...feedRowsFromCell(cell, isRecommend));
  return rows;
}

function feedRecFilterInfo(payload, cell, tabType) {
  const data = payload?.data && typeof payload.data === 'object' ? payload.data : null;
  if (!data) return [];
  let section = null;
  if (cell) section = data.cell_view && typeof data.cell_view === 'object' ? data.cell_view : null;
  else section = (Array.isArray(data.tab_item) ? data.tab_item : []).find(item => String(item?.tab_type) === String(tabType)) || null;
  const out = new Set();
  const queue = section ? [section] : [];
  while (queue.length) {
    const node = queue.shift();
    if (!node || typeof node !== 'object') continue;
    const record = feedFilterRecord(node);
    if (record) out.add(JSON.stringify(record));
    for (const key of ['cell_data', 'video_data']) {
      if (Array.isArray(node[key])) for (const child of node[key]) if (child && typeof child === 'object') queue.push(child);
    }
    if (node.video_detail && typeof node.video_detail === 'object') queue.push(node.video_detail);
  }
  return [...out];
}

function feedSelectFilterIds(ids) {
  const cleaned = [...new Set((Array.isArray(ids) ? ids : []).map(v => feedNumericId(v)).filter(Boolean))];
  if (cleaned.length <= FEED_FILTER_LIMIT) return cleaned;
  const head = Math.floor(FEED_FILTER_LIMIT / 2);
  return [...cleaned.slice(0, head), ...cleaned.slice(-(FEED_FILTER_LIMIT - head))];
}

function boundedFeedRecFilters(records) {
  let remaining = 4 * 1024 - 6;
  const out = [];
  const list = Array.isArray(records) ? records : [];
  for (let i = list.length - 1; i >= 0; i -= 1) {
    const record = String(list[i] || '').trim();
    if (!record || out.includes(record)) continue;
    const bytes = Buffer.byteLength(record, 'utf8') * 3;
    if (bytes > remaining) continue;
    out.unshift(record);
    remaining -= bytes + 3;
    if (out.length >= FEED_REC_FILTER_LIMIT) break;
  }
  return out;
}

function feedFlowFromTab(tab) {
  if (!tab || tab.bottom_unlimited !== true || Number(tab.client_template) !== 7) throw appError('App 推荐流未启用');
  const cell = Array.isArray(tab.cell_data) ? tab.cell_data[0] : null;
  const cellId = String(cell?.cell_id_str || cell?.cell_id || '');
  const planId = String(tab.bookstore_id || '');
  const versionTag = String(tab.version_tag || '');
  if (!/^[1-9]\d{0,29}$/.test(cellId) || !/^[1-9]\d{0,29}$/.test(planId)) throw appError('App 推荐续刷上下文无效');
  return { cellId, planId, versionTag, session: String(tab.session_id || '') };
}

async function requestFeed(path, values, state, deadline, signal) {
  let lastError = null;
  for (let attempt = 0; attempt < FEED_HOSTS.length; attempt += 1) {
    const host = FEED_HOSTS[(state.hostIndex + attempt) % FEED_HOSTS.length];
    let signed = null;
    if (state.feedAuth && typeof state.feedAuth.request === 'function') {
      try {
        signed = await state.feedAuth.request(path, values, host);
      } catch (error) {
        lastError = error;
      }
    }
    if (!signed) signed = signedMetadataRequest(path, values, null, { host });
    try {
      const payload = await requestJson(signed.url, {
        method: 'GET', headers: signed.headers, maxContentLength: 16 * 1024 * 1024,
        preserveLargeIntegerFields: FEED_PRESERVE_FIELDS,
      }, deadline, signal);
      if (Number(payload?.code) !== 0) {
        lastError = appError(`App 推荐接口暂不可用（错误码 ${payload?.code}）`, 'APP_BUSINESS');
        continue;
      }
      state.hostIndex = (state.hostIndex + attempt) % FEED_HOSTS.length;
      return payload;
    } catch (error) {
      lastError = error;
      if (signal?.aborted) throw error;
    }
  }
  throw lastError || appError('App 推荐网络请求失败', 'APP_NETWORK');
}

async function fetchFeedBatch(state, category, deadline, signal, allowRestart = true) {
  const config = FEED_CATEGORIES[category];
  let rows;
  const loginFlag = state.feedAuth ? '1' : '0';
  const cellRequest = !!state.flow;
  const isRecommend = category === 'recommend';
  const filterIds = feedSelectFilterIds(state.seenGroups?.length ? state.seenGroups : state.seenIds);
  const records = boundedFeedRecFilters(state.pendingRecFilters);
  const feedback = {
    ...(state.sessionUuid ? { session_uuid: state.sessionUuid } : {}),
    ...(filterIds.length ? { filter_ids: filterIds.join(',') } : {}),
    ...(state.recentImprGids?.length ? { recent_impr_gid: state.recentImprGids.slice(-FEED_RECENT_IMPR_LIMIT).join(',') } : {}),
    ...(records.length ? { rec_filter_info_list: '[' + records.join(',') + ']' } : {}),
  };
  let payload;
  if (!cellRequest) {
    payload = await requestFeed('/reading/bookapi/bookmall/tab/v1/', {
      ...FEED_BASE, tab_type: config.tabType, offset: '0', client_req_type: '1', user_is_login: loginFlag,
      ...(isRecommend ? { client_template: '7' } : {}), ...feedback,
    }, state, deadline, signal);
    const tab = (Array.isArray(payload?.data?.tab_item) ? payload.data.tab_item : [])
      .find(item => String(item?.tab_type) === config.tabType);
    if (!tab) throw appError('App 推荐数据缺失');
    state.flow = feedFlowFromTab(tab);
    state.session = state.flow.session;
    rows = feedRowsFromTab(tab, isRecommend);
    state.offset = 0;
  } else {
    try {
      payload = await requestFeed('/reading/bookapi/bookmall/cell/change/v1/', {
        ...FEED_BASE, tab_type: config.tabType, cell_id: state.flow.cellId, plan_id: state.flow.planId,
        version_tag: state.flow.versionTag, client_template: '7', change_type: '0', client_req_type: '2',
        offset: String(state.offset), session_id: state.session, user_is_login: loginFlag,
        ...feedback,
      }, state, deadline, signal);
      const data = payload?.data || {};
      if (!data.cell_view) throw appError('App 推荐续刷数据结构异常');
      rows = feedRowsFromCell(data.cell_view, isRecommend);
      state.session = String(data.session_id || state.session || '');
      const next = parseSearchInteger(data.next_offset);
      if (next === null || next <= state.offset || next > 1_000_000) throw appError('App 推荐续刷游标无效', 'APP_CURSOR');
      state.offset = next;
    } catch (error) {
      // 旧会话失效（过期/上游拒绝）时重读入口建立新会话，保留已展示集合做去重
      if (allowRestart && ['APP_BUSINESS', 'APP_CURSOR'].includes(error?.code)) {
        state.flow = null;
        state.session = '';
        state.offset = 0;
        state.pages.clear();
        state.maxBuilt = 0;
        state.buffer = [];
        state.emptyBatches = 0;
        return fetchFeedBatch(state, category, deadline, signal, false);
      }
      throw error;
    }
  }
  // 曝光过滤环回：记录最近一批服务端下发的 rec_filter_info，以及用于 filter_ids 的 group id。
  const receivedRecords = feedRecFilterInfo(payload, cellRequest, config.tabType);
  if (records.length || receivedRecords.length) {
    state.pendingRecFilters = rows.length
      ? boundedFeedRecFilters(receivedRecords)
      : boundedFeedRecFilters([...(state.pendingRecFilters || []), ...receivedRecords]);
  }
  for (const row of rows) {
    const id = String(row?.series_id || '').trim();
    if (!/^\d{1,30}$/.test(id) || state.seenSet.has(id)) continue;
    const impression = row?._feed_impression || null;
    if (impression && impression.group_id) {
      state.seenGroups = state.seenGroups || [];
      if (!state.seenGroups.includes(impression.group_id)) state.seenGroups.push(impression.group_id);
      if (state.seenGroups.length > 1200) state.seenGroups.splice(0, state.seenGroups.length - 600);
      state.recentImprGids = state.recentImprGids || [];
      state.recentImprGids = state.recentImprGids.filter(gid => gid !== impression.group_id);
      state.recentImprGids.push(impression.group_id);
      if (state.recentImprGids.length > FEED_RECENT_IMPR_LIMIT) state.recentImprGids.splice(0, state.recentImprGids.length - FEED_RECENT_IMPR_LIMIT);
    }
    state.seenSet.add(id);
    state.seenIds.push(id);
    if (config.contentType !== null && Number(row.content_type) !== config.contentType) continue;
    state.buffer.push(row);
  }
  if (state.seenIds.length > 1200) state.seenIds.splice(0, state.seenIds.length - 600);
  scheduleFeedPersist();
  return rows.length;
}

function feedExclusive(state, task) {
  const next = state.lock.then(task, task);
  state.lock = next.then(() => {}, () => {});
  return next;
}

function serializeFeedState(state) {
  return {
    expires: state.expires,
    flow: state.flow,
    session: state.session,
    offset: state.offset,
    seenIds: state.seenIds,
    seenGroups: state.seenGroups || [],
    recentImprGids: state.recentImprGids || [],
    pendingRecFilters: state.pendingRecFilters || [],
    sessionUuid: state.sessionUuid || '',
    buffer: state.buffer,
    emptyBatches: state.emptyBatches,
    pages: [...state.pages.entries()],
    maxBuilt: state.maxBuilt,
    hostIndex: state.hostIndex,
  };
}

function persistFeedSessionsNow() {
  try {
    const sessionsMap = {};
    for (const [key, state] of feedSessions) sessionsMap[key] = serializeFeedState(state);
    fs.mkdirSync(path.dirname(FEED_STORE_FILE), { recursive: true });
    const tmp = `${FEED_STORE_FILE}.tmp`;
    fs.writeFileSync(tmp, JSON.stringify({ version: 1, sessions: sessionsMap }));
    fs.renameSync(tmp, FEED_STORE_FILE);
  } catch {}
}

function scheduleFeedPersist() {
  if (feedPersistTimer) return;
  feedPersistTimer = setTimeout(() => {
    feedPersistTimer = null;
    persistFeedSessionsNow();
  }, 120);
  if (feedPersistTimer.unref) feedPersistTimer.unref();
}

function restorePersistedFeedSessions() {
  try {
    if (!fs.existsSync(FEED_STORE_FILE)) return;
    const parsed = JSON.parse(fs.readFileSync(FEED_STORE_FILE, 'utf8'));
    const sessionsMap = parsed && typeof parsed.sessions === 'object' && parsed.sessions ? parsed.sessions : {};
    const entries = Object.entries(sessionsMap)
      .filter(([key, raw]) => key.startsWith('feed\0') && raw && typeof raw === 'object' &&
        Number(raw.expires) > Date.now() && Array.isArray(raw.seenIds) && Array.isArray(raw.pages))
      .sort((a, b) => Number(b[1].expires) - Number(a[1].expires))
      .slice(0, 16);
    for (const [key, raw] of entries) {
      const seenIds = raw.seenIds.map(value => String(value || '').trim()).filter(Boolean);
      const pages = new Map();
      for (const entry of raw.pages) {
        if (Array.isArray(entry) && Number.isInteger(entry[0]) && entry[1] && typeof entry[1] === 'object') {
          pages.set(entry[0], entry[1]);
        }
      }
      const flow = raw.flow && typeof raw.flow === 'object' &&
        typeof raw.flow.cellId === 'string' && typeof raw.flow.planId === 'string' &&
        typeof raw.flow.versionTag === 'string' ? raw.flow : null;
      feedSessions.set(key, {
        expires: Number(raw.expires),
        flow,
        session: typeof raw.session === 'string' ? raw.session : '',
        offset: Number.isInteger(raw.offset) ? raw.offset : 0,
        seenIds,
        seenSet: new Set(seenIds),
        seenGroups: Array.isArray(raw.seenGroups) ? raw.seenGroups.map(v => feedNumericId(v)).filter(Boolean) : [],
        recentImprGids: Array.isArray(raw.recentImprGids) ? raw.recentImprGids.map(v => feedNumericId(v)).filter(Boolean).slice(-FEED_RECENT_IMPR_LIMIT) : [],
        pendingRecFilters: Array.isArray(raw.pendingRecFilters) ? boundedFeedRecFilters(raw.pendingRecFilters) : [],
        sessionUuid: typeof raw.sessionUuid === 'string' && raw.sessionUuid ? raw.sessionUuid : randomUUID().toLowerCase(),
        buffer: Array.isArray(raw.buffer) ? raw.buffer : [],
        emptyBatches: Number(raw.emptyBatches) || 0,
        pages,
        pending: new Map(),
        maxBuilt: Number(raw.maxBuilt) || 0,
        hostIndex: Number(raw.hostIndex) || 0,
        lock: Promise.resolve(),
        prefillRunning: false,
        feedAuth: null,
      });
    }
  } catch {}
}

restorePersistedFeedSessions();

async function browseFeed(category, page, sourceUrl, feedAuth = null) {
  const config = FEED_CATEGORIES[category];
  const scope = feedAuth?.scope ? String(feedAuth.scope) : '';
  const key = `feed\0${category}\0${scope}`;
  let state = feedSessions.get(key);
  if (state && state.expires <= Date.now()) { discardFeed(key, state); state = null; }
  if (state) {
    // 持久化恢复后的会话绑定当前请求的账号签名器
    if (feedAuth && typeof feedAuth.request === 'function') state.feedAuth = feedAuth;
    else if (!scope) state.feedAuth = null;
  }
  if (!state) {
    if (page !== 1) return fail(appError('App 推荐分页记录已失效，请重新加载第 1 页', 'APP_CURSOR'), sourceUrl);
    state = {
      expires: Date.now() + FEED_CACHE_MS, flow: null, session: '', offset: 0,
      seenIds: [], seenSet: new Set(), seenGroups: [], recentImprGids: [], pendingRecFilters: [],
      sessionUuid: randomUUID().toLowerCase(),
      buffer: [], emptyBatches: 0,
      pages: new Map(), pending: new Map(), maxBuilt: 0, hostIndex: 0,
      lock: Promise.resolve(), prefillRunning: false,
      feedAuth: feedAuth || null,
    };
    feedSessions.set(key, state);
    if (feedSessions.size > 16) {
      const oldest = feedSessions.keys().next().value;
      discardFeed(oldest, feedSessions.get(oldest));
    }
    scheduleFeedPersist();
  }
  state.expires = Date.now() + FEED_CACHE_MS;
  if (state.pending.has(page)) return state.pending.get(page).promise;
  if (state.pages.has(page)) return state.pages.get(page);
  if (page > state.maxBuilt + 1) return fail(appError('App 推荐尚未翻到该页，请从当前页继续', 'APP_CURSOR'), sourceUrl);
  const controller = new AbortController(), deadline = Date.now() + 25000;
  let timer;
  const timeout = new Promise((_, reject) => {
    timer = setTimeout(() => { reject(appError('App 推荐加载超时', 'APP_TIMEOUT')); controller.abort(); }, 25000);
  });
  const task = Promise.resolve().then(() => feedExclusive(state, async () => {
    let attempts = 0;
    // 首页首屏只需先拿到首批候选即可开始播放，剩余候选由后台预填充
    const targetSize = page === 1 ? 2 : FEED_PAGE_SIZE;
    while (state.buffer.length < targetSize && attempts < 12) {
      attempts += 1;
      const count = await fetchFeedBatch(state, category, deadline, controller.signal);
      state.expires = Date.now() + FEED_CACHE_MS;
      if (count === 0) {
        state.emptyBatches += 1;
        if (state.emptyBatches >= 4) break;
      } else {
        state.emptyBatches = 0;
      }
    }
    if (!state.buffer.length) throw appError('App 推荐暂未返回新短剧，请稍后重试', 'APP_EMPTY');
    const rows = state.buffer.splice(0, FEED_PAGE_SIZE);
    const results = cards(rows, config.contentType === null ? [1, 1004] : [config.contentType]);
    if (!results.length) throw appError('App 推荐未返回有效短剧', 'APP_SCHEMA');
    const response = { success: true, results, page, total: 0, totalPages: 0, hasMore: true, genres: [], sourceUrl };
    if (feedSessions.get(key) === state) {
      state.pages.set(page, response);
      state.maxBuilt = Math.max(state.maxBuilt, page);
      while (state.pages.size > MAX_PAGES) {
        const oldestPage = [...state.pages.keys()].find(cachedPage => cachedPage !== 1);
        if (oldestPage === undefined) break;
        state.pages.delete(oldestPage);
      }
      scheduleFeedPersist();
    }
    return response;
  }));
  const promise = Promise.race([task, timeout]).catch(error => {
    if (feedSessions.get(key) === state && ['APP_CURSOR', 'APP_EMPTY'].includes(error?.code)) discardFeed(key, state);
    return fail(error?.code?.startsWith('APP_') ? error
      : appError(/TIMEOUT|ETIMEDOUT|ECONNABORTED/.test(error?.code || '') ? 'App 推荐加载超时' : 'App 推荐网络请求失败', 'APP_NETWORK'), sourceUrl);
  }).finally(() => {
    clearTimeout(timer);
    if (state.pending.get(page)?.promise === promise) state.pending.delete(page);
  });
  state.pending.set(page, { promise, controller });
  // 返回当前页后，在后台继续预取下一批候选，滑动/翻页时不需要再等推荐接口
  promise.then(response => {
    if (!response?.success || feedSessions.get(key) !== state) return;
    if (state.buffer.length >= FEED_PAGE_SIZE || state.prefillRunning) return;
    state.prefillRunning = true;
    (async () => {
      try {
        let guard = 0;
        while (feedSessions.get(key) === state && state.buffer.length < FEED_PAGE_SIZE && guard < 8) {
          guard += 1;
          const count = await feedExclusive(state, () => fetchFeedBatch(state, category, Date.now() + 15000, null));
          state.expires = Date.now() + FEED_CACHE_MS;
          if (count === 0) {
            state.emptyBatches += 1;
            if (state.emptyBatches >= 3) break;
          } else {
            state.emptyBatches = 0;
          }
        }
      } catch {} finally {
        state.prefillRunning = false;
      }
    })();
  }).catch(() => {});
  return promise;
}

const relatedCache = new Map();
const relatedRawCache = new Map();
const RELATED_CACHE_MS = 5 * 60 * 1000;

// 解析官方相关作品接口下发的季标签（tag_info.text，如「第2季」「第二季」）与 season_index。
// 「同IP」表示同一 IP 下的其它剧，不是同一部剧的季；不能把它的 season_index 当作同系列季号。
function parseSeasonTagNumber(text) {
  const raw = String(text || '').trim();
  const match = /^第\s*([0-9零〇一二两三四五六七八九十百]+)\s*季$/.exec(raw);
  if (!match) return null;
  const value = match[1];
  const arabic = Number(value);
  if (Number.isFinite(arabic) && arabic > 0) return arabic;
  const digits = { 零: 0, 〇: 0, 一: 1, 二: 2, 两: 2, 三: 3, 四: 4, 五: 5, 六: 6, 七: 7, 八: 8, 九: 9 };
  let total = 0;
  let digit = 0;
  for (const ch of value) {
    if (ch === '十' || ch === '百') {
      total += Math.max(1, digit) * (ch === '十' ? 10 : 100);
      digit = 0;
    } else if (Object.prototype.hasOwnProperty.call(digits, ch)) {
      digit = digits[ch];
    } else {
      return null;
    }
  }
  const number = total + digit;
  return number > 0 ? number : null;
}

function parseRelatedRowSeason(row) {
  const tagText = cleanTitle(row?.tag_info?.text);
  const rawIndex = Number(row?.season_index) > 0 ? Number(row.season_index) : 0;
  if (tagText.includes('同IP')) {
    return { tagText, rawIndex, seasonIndex: rawIndex, isSameSeries: false, seasonLabel: tagText };
  }
  const tagSeason = parseSeasonTagNumber(tagText);
  if (tagSeason != null) {
    // tag 与 season_index 冲突时不可信，按非同一系列处理，避免误跳季
    if (rawIndex > 0 && rawIndex !== tagSeason) {
      return { tagText, rawIndex, seasonIndex: rawIndex, isSameSeries: false, seasonLabel: tagText };
    }
    return { tagText, rawIndex, seasonIndex: tagSeason, isSameSeries: true, seasonLabel: tagText || `第${tagSeason}季` };
  }
  if (!tagText && rawIndex > 0) {
    return { tagText, rawIndex, seasonIndex: rawIndex, isSameSeries: true, seasonLabel: `第${rawIndex}季` };
  }
  return { tagText, rawIndex, seasonIndex: rawIndex, isSameSeries: false, seasonLabel: tagText || (rawIndex > 0 ? `第${rawIndex}季` : '') };
}

async function requestRelatedPayload(id) {
  const cached = relatedRawCache.get(id);
  if (cached && cached.expires > Date.now()) return cached.cells;
  const values = {
    scene: '10', from: 'detail_page_more_related', book_id: id, new_search_middle_page: 'false',
    bookstore_tab_type: '0', query_history_removed: 'false', user_is_login: '0', bookstore_tab: '0',
    search_middle_page_version: '0', pad_column_detail: '0', hot_word_exchange: 'false', device_level: '3',
    limit: '0', offset: '0', is_horizontal_screen: 'false', reader_single_col_from_ip_strategy: 'false',
  };
  const signed = signedMetadataRequest('/reading/bookapi/plan/v', values);
  const payload = await requestJson(signed.url, {
    method: 'GET', headers: signed.headers, maxContentLength: 8 * 1024 * 1024,
    preserveLargeIntegerFields: ['series_id', 'book_id', 'video_id', 'vid'],
  }, Date.now() + 12000);
  if (!payload || typeof payload !== 'object' || Number(payload.code) !== 0) {
    throw appError('App 相关作品接口暂不可用', 'APP_BUSINESS');
  }
  const cells = Array.isArray(payload.data) ? payload.data : [];
  relatedRawCache.set(id, { expires: Date.now() + RELATED_CACHE_MS, cells });
  while (relatedRawCache.size > 128) relatedRawCache.delete(relatedRawCache.keys().next().value);
  return cells;
}

function relatedRowsOf(cells) {
  return cells.flatMap(cell => (cell && (Number(cell.show_type) === 547 || cell.cell_name === '相关作品')
    ? (Array.isArray(cell.video_data) ? cell.video_data : []) : []));
}

// 当前播放剧自身的季号/季标签也以接口为准：相关作品行不返回自身，
// 但同系列其它季的相关作品接口里会把当前剧标为「第N季」。
async function resolveCurrentSeason(id, results) {
  const candidates = results
    .filter(item => item.is_same_series && item.season_index > 0)
    .sort((a, b) => a.season_index - b.season_index)
    .slice(0, 2);
  for (const candidate of candidates) {
    try {
      const cells = await requestRelatedPayload(candidate.series_id);
      for (const row of relatedRowsOf(cells)) {
        const itemId = String(row?.series_id || row?.book_id || '').trim();
        if (itemId !== id) continue;
        const mark = parseRelatedRowSeason(row);
        if (mark.isSameSeries && mark.seasonIndex > 0) {
          return { index: mark.seasonIndex, label: mark.seasonLabel };
        }
      }
    } catch {}
  }
  return { index: 0, label: '' };
}

function mapRelatedCells(cells, viewerId) {
  const seen = new Set();
  const results = [];
  for (const row of relatedRowsOf(cells)) {
    if (!row || typeof row !== 'object') continue;
    const itemId = String(row.series_id || row.book_id || '').trim();
    const title = cleanTitle(row.title || row.series_title);
    const contentType = Number(row.content_type);
    if (!/^\d{1,30}$/.test(itemId) || itemId === viewerId || !title || seen.has(itemId)) continue;
    if (![1, 1004, 1007].includes(contentType)) continue;
    const upcoming = contentType === 1007;
    const episodeCount = parseSearchInteger(row.episode_cnt) || 0;
    if (!upcoming && (row.disable_play === true || episodeCount <= 0)) continue;
    seen.add(itemId);
    const mark = parseRelatedRowSeason(row);
    const reservedCountText = upcoming
      ? (Array.isArray(row.sub_title_list) ? row.sub_title_list : [])
          .map(entry => cleanTitle(entry?.content))
          .find(text => text.includes('人已预约') || text.includes('已预约')) || ''
      : '';
    results.push({
      series_id: itemId,
      series_title: title,
      cover: catalogCover(row.cover || row.series_cover || ''),
      total: episodeCount,
      episode_count: episodeCount,
      description: cleanTitle(row.video_desc || row.series_intro || ''),
      content_type: contentType,
      season_index: mark.seasonIndex,
      season_label: mark.seasonLabel,
      raw_season_index: mark.rawIndex,
      raw_tag: mark.tagText,
      is_same_series: mark.isSameSeries,
      reserved_count_text: reservedCountText,
      upcoming,
      source: 'related',
    });
  }
  return results;
}

// 按接口数据把同一 IP 下的多个系列分组：
// - 当前系列（tag_info 标为「第N季」/season_index）固定最前
// - 其它系列通过各自的官方相关作品接口找到同系列各季（含未上线预约季），组内按接口季号升序
// - 同IP 单季作品各自成组，保持接口首次出现顺序
async function groupRelatedResults(baseResults) {
  const currentGroup = baseResults
    .filter(item => item.is_same_series)
    .sort((a, b) => (a.season_index || 999) - (b.season_index || 999));
  const others = baseResults.filter(item => !item.is_same_series);
  const baseIds = new Set(baseResults.map(item => item.series_id));
  const anchors = others.filter(item => (Number(item.season_index) > 0 || Number(item.raw_season_index) > 0));
  const resolved = new Map();
  await Promise.all(anchors.map(async anchor => {
    try {
      const cells = await requestRelatedPayload(anchor.series_id);
      const rows = mapRelatedCells(cells, anchor.series_id).filter(item => item.is_same_series && item.season_index > 0);
      resolved.set(anchor.series_id, rows);
    } catch {}
  }));
  const assigned = new Set();
  const groups = [];
  const originalOrder = new Map(baseResults.map((item, index) => [item.series_id, index]));
  for (const anchor of anchors) {
    if (assigned.has(anchor.series_id) || groups.some(g => g.ids.has(anchor.series_id))) continue;
    const linked = resolved.get(anchor.series_id) || [];
    const linkedById = new Map(linked.map(item => [item.series_id, item]));
    const memberIds = [...new Set([anchor.series_id, ...linked.map(item => item.series_id)])];
    const members = [];
    for (const id of memberIds) {
      const original = others.find(item => item.series_id === id);
      const linkedItem = linkedById.get(id);
      const baseItem = original || linkedItem || (baseIds.has(id) ? baseResults.find(item => item.series_id === id) : null);
      if (!baseItem) continue;
      const seasonIndex = Number(linkedItem?.season_index) > 0
        ? Number(linkedItem.season_index)
        : (Number(baseItem.season_index) > 0 ? Number(baseItem.season_index) : Number(baseItem.raw_season_index) || 0);
      const seasonLabel = seasonIndex > 0
        ? (linkedItem?.season_label || (String(linkedItem?.season_label || '').startsWith('第') ? linkedItem.season_label : `第${seasonIndex}季`))
        : (baseItem.season_label || '');
      members.push({
        ...baseItem,
        season_index: seasonIndex,
        season_label: seasonLabel,
        is_same_series: false,
      });
    }
    if (!members.length) continue;
    members.sort((a, b) => (a.season_index || 999) - (b.season_index || 999) || (a.upcoming ? 1 : 0) - (b.upcoming ? 1 : 0));
    const ids = new Set(members.map(item => item.series_id));
    const order = Math.min(...[...ids].map(id => originalOrder.get(id) ?? 9999));
    groups.push({ ids, members, order });
    members.forEach(item => assigned.add(item.series_id));
  }
  const remaining = others.filter(item => !assigned.has(item.series_id) && !groups.some(g => g.ids.has(item.series_id)));
  for (const item of remaining) {
    const seasonIndex = Number(item.season_index) > 0 ? Number(item.season_index) : 0;
    groups.push({
      ids: new Set([item.series_id]),
      order: originalOrder.get(item.series_id) ?? 9999,
      members: [{ ...item, season_index: seasonIndex, season_label: item.season_label || '' }],
    });
  }
  groups.sort((a, b) => a.order - b.order);
  const ordered = [];
  currentGroup.forEach((item, index) => ordered.push({
    ...item,
    group_key: 'current',
    group_season_index: item.season_index,
    group_order: 0,
  }));
  groups.forEach((group, groupIndex) => {
    group.members.forEach(item => ordered.push({
      ...item,
      group_key: `g${groupIndex + 1}`,
      group_season_index: item.season_index,
      group_order: groupIndex + 1,
    }));
  });
  return ordered;
}

async function fetchRelatedWorks(seriesId) {
  const id = String(seriesId || '').trim();
  if (!/^\d{1,30}$/.test(id)) return fail(appError('短剧编号无效', 'APP_INPUT'), SITE);
  const cached = relatedCache.get(id);
  if (cached && cached.expires > Date.now()) return cached.value;
  const sourceUrl = `${SITE}/detail?series_id=${id}`;
  try {
    const cells = await requestRelatedPayload(id);
    const baseResults = mapRelatedCells(cells, id);
    const current = await resolveCurrentSeason(id, baseResults);
    const results = await groupRelatedResults(baseResults);
    const value = {
      success: true,
      current_season_index: current.index,
      current_season_label: current.label,
      results,
      sourceUrl,
    };
    relatedCache.set(id, { expires: Date.now() + RELATED_CACHE_MS, value });
    while (relatedCache.size > 64) relatedCache.delete(relatedCache.keys().next().value);
    return value;
  } catch (error) {
    return fail(error.code?.startsWith('APP_') ? error
      : appError(/TIMEOUT|ETIMEDOUT|ECONNABORTED/.test(error.code || '') ? 'App 相关作品加载超时' : 'App 相关作品网络请求失败', 'APP_NETWORK'), sourceUrl);
  }
}

async function fetchUpcomingSchedule(seriesId) {
  const id = String(seriesId || '').trim();
  if (!/^\d{1,30}$/.test(id)) return fail(appError('短剧编号无效', 'APP_INPUT'), SITE);
  try {
    const getIdentity = playbackDevice.getPlaybackDevice || playbackDevice.registerPlaybackDevice;
    const identity = await getIdentity(requestJson);
    const signed = signedAccountRequest('/reading/bookapi/multi-detail/v1/', { book_id: id, book_type: '2' }, identity, {
      host: 'api5-normal-sinfonlinea.fqnovel.com',
    });
    const payload = await requestJson(signed.url, {
      method: 'GET',
      headers: signed.headers,
      maxContentLength: 8 * 1024 * 1024,
      preserveLargeIntegerFields: ['book_id', 'series_id', 'item_id'],
    }, Date.now() + 12000);
    if (!payload || Number(payload.code) !== 0) return { success: true, publish_at: 0 };
    const row = Array.isArray(payload.data) ? payload.data[0] : payload.data;
    const raw = row?.schedule_publish_time;
    let map = raw;
    if (typeof raw === 'string') map = JSON.parse(raw || '{}');
    const values = Object.values(map && typeof map === 'object' ? map : {})
      .map(value => Number(value))
      .filter(value => Number.isFinite(value) && value > 0);
    const stamp = values.length ? Math.max(...values) : 0;
    const publishAt = stamp > 0 ? (stamp < 1e10 ? stamp * 1000 : stamp) : 0;
    return { success: true, publish_at: publishAt };
  } catch {
    return { success: true, publish_at: 0 };
  }
}

async function browseList(options = {}) {
  const { category = 'real-drama', genre = '', page = 1, forceRefresh = false, catalogScope = 'default', feedAuth = null, filters = {} } = options || {};
  const pg = parseSearchInteger(page), ranking = RANKS[category];
  const sourceUrl = `${SITE}/${ranking ? 'rank' : 'category'}/${encodeURIComponent(category)}${pg > 1 ? `?page=${pg}` : ''}`;
  let safeFilters;
  try { safeFilters = normalizeFilters(filters); } catch (error) { return fail(error, sourceUrl); }
  if (genre && !safeFilters.category_dim_theme) safeFilters = { ...safeFilters, category_dim_theme: genre };
  const filterSignature = Object.entries(safeFilters).sort(([a], [b]) => a.localeCompare(b)).map(([k, v]) => `${k}:${v}`).join('&');
  const feedCategory = FEED_CATEGORIES[category] && !genre && !filterSignature && !forceRefresh ? category : '';
  if ((!Object.hasOwn(CATEGORIES, category) && !Object.hasOwn(RANKS, category) && category !== 'comic') ||
      !['default', 'browse'].includes(catalogScope) || typeof genre !== 'string' || (genre && (!/^cate_\d{1,8}$/.test(genre) || ranking)) ||
      pg === null || pg < 1) {
    return fail(appError('App 分类、题材或页码无效', 'APP_INPUT'), sourceUrl);
  }
  if (category === 'comic') return { success: true, results: [], page: 1, total: 0, totalPages: 0, hasMore: false, genres: [], selectorRows: [], sourceUrl,
    unsupported: true, emptyMessage: '漫画属于图文阅读，暂不支持视频播放或下载；请切换「漫剧」或打开官网阅读。' };
  if (feedCategory) return browseFeed(category, pg, sourceUrl, feedAuth);
  // Recommendation refreshes must not invalidate the discovery page's cursor chain.
  const key = `${catalogScope}\0${category}\0${genre}\0${filterSignature}`;
  let state = sessions.get(key);
  if (state && (state.expires <= Date.now() || (forceRefresh && pg === 1 && !state.pending.get(1)?.forceRefresh))) {
    discard(key, state); state = null;
  }
  if (state) state.expires = Date.now() + CACHE_MS;
  if (!state) {
    if (pg !== 1) return fail(appError('App 分页记录已失效，请重新加载第 1 页', 'APP_CURSOR'), sourceUrl);
    state = { expires: Date.now() + CACHE_MS, genres: [], selectorRows: [], pages: new Map(), cursors: new Map([[1, { offset: 0, sessionId: '' }]]), pending: new Map() };
    sessions.set(key, state);
    if (sessions.size > MAX_SESSIONS) { const oldest = sessions.keys().next().value; discard(oldest, sessions.get(oldest)); }
  }
  if (state.pending.has(pg)) return state.pending.get(pg).promise;
  if (!forceRefresh && state.pages.has(pg)) return state.pages.get(pg);
  const cursor = state.cursors.get(pg);
  if (!cursor) return fail(appError('App 尚无这一页的游标，请逐页浏览或重新加载第 1 页', 'APP_CURSOR'), sourceUrl);
  if (forceRefresh) {
    for (const cachedPage of state.pages.keys()) if (cachedPage >= pg) state.pages.delete(cachedPage);
    for (const cursorPage of state.cursors.keys()) if (cursorPage > pg) state.cursors.delete(cursorPage);
    for (const [pendingPage, request] of state.pending) if (pendingPage > pg) {
      state.pending.delete(pendingPage); request.controller.abort();
    }
  }
  const controller = new AbortController(), deadline = Date.now() + TIMEOUT_MS;
  let timer, abort;
  const timeout = new Promise((_, reject) => {
    abort = () => reject(appError('App 目录请求已取消', 'APP_CANCELLED'));
    controller.signal.addEventListener('abort', abort, { once: true });
    timer = setTimeout(() => { reject(appError('App 目录加载超时', 'APP_TIMEOUT')); controller.abort(); }, TIMEOUT_MS);
  });
  const task = Promise.resolve().then(async () => {
    if (controller.signal.aborted) throw appError('App 目录请求已取消', 'APP_CANCELLED');
    let values = {}, body = null;
    if (ranking) {
      values = { tab_type: pg === 1 ? '26' : '18', client_req_type: '2', client_template: '2', background_selected_items: '',
        category_id: '0', limit: '20', cell_sub_id: '0', gender: '2', cell_id: '7470092475068071998', selected_items: ranking[0],
        sub_selected_items: ranking[1], panel_selected_items: '', offset: String(cursor.offset), session_id: cursor.sessionId, filter_ids: '', unlimited_selector_change_type: '0' };
    } else {
      body = { filter_ids: '', req_scene: CATEGORIES[category][0], offset: cursor.offset, need_selector_panel: pg === 1, limit: 15,
        select_items: buildSelectItems(category, safeFilters),
        session_id: cursor.sessionId, req_type: pg === 1 ? 'default' : 'only_content', client_req_type: 3 };
    }
    const signed = signedMetadataRequest(ranking ? RANK_API : CATEGORY_API, values, body);
    const payload = await requestJson(signed.url, { method: ranking ? 'GET' : 'POST', headers: signed.headers, data: signed.body }, deadline, controller.signal);
    const parsed = parsePage(payload, category, genre, pg, cursor, state, sourceUrl);
    if (sessions.get(key) === state && !controller.signal.aborted) {
      state.expires = Date.now() + CACHE_MS;
      state.genres = parsed.response.genres;
      if (Array.isArray(parsed.response.selectorRows) && parsed.response.selectorRows.length) state.selectorRows = parsed.response.selectorRows;
      state.pages.set(pg, parsed.response);
      if (state.pages.size > MAX_PAGES) state.pages.delete([...state.pages.keys()].find(cachedPage => cachedPage !== 1));
      if (parsed.next) state.cursors.set(pg + 1, parsed.next);
      else state.cursors.delete(pg + 1);
    }
    return parsed.response;
  });
  const promise = Promise.race([task, timeout]).catch(error => fail(error.code?.startsWith('APP_') ? error
    : appError(/TIMEOUT|ETIMEDOUT|ECONNABORTED/.test(error.code || '') ? 'App 目录加载超时' : 'App 目录网络请求失败',
      /TIMEOUT|ETIMEDOUT|ECONNABORTED/.test(error.code || '') ? 'APP_TIMEOUT' : 'APP_NETWORK'), sourceUrl))
    .finally(() => {
      clearTimeout(timer); controller.signal.removeEventListener('abort', abort);
      if (state.pending.get(pg)?.promise === promise) state.pending.delete(pg);
    });
  state.pending.set(pg, { promise, controller, forceRefresh });
  return promise;
}

function parseRankGenderPanel(panel) {
  const rows = Array.isArray(panel?.inner_rows) ? panel.inner_rows : [];
  const out = [];
  for (const row of rows) {
    for (const item of Array.isArray(row?.items) ? row.items : []) {
      const id = String(item?.selector_item_id ?? '').trim();
      const label = cleanTitle(item?.show_name || '');
      if (!label || !['', 'gender_female', 'gender_male'].includes(id)) continue;
      if (out.some(option => option.id === id)) continue;
      out.push({ id, label });
    }
  }
  return out;
}

function normalizeRankingSelector(selector) {
  const outerItems = Array.isArray(selector?.outer_row?.items) ? selector.outer_row.items : [];
  const groups = [];
  for (const outer of outerItems) {
    const id = String(outer?.selector_item_id || '').trim();
    const label = cleanTitle(outer?.show_name || '');
    if (!id || !label || !/^[A-Za-z0-9_]{1,60}$/.test(id)) continue;
    const subItems = Array.isArray(outer?.sub_cell_selector?.outer_row?.items) ? outer.sub_cell_selector.outer_row.items : [];
    const boards = [];
    for (const sub of subItems) {
      const boardId = String(sub?.selector_item_id || '').trim();
      const boardLabel = cleanTitle(sub?.show_name || '');
      if (!boardId || !boardLabel || !/^[A-Za-z0-9_]{1,80}$/.test(boardId)) continue;
      boards.push({ id: boardId, label: boardLabel, genders: parseRankGenderPanel(sub?.panel_selector) });
    }
    // 官方「角色」组没有子榜单 selector，直接展示角色星光榜
    if (!boards.length && id === 'character') boards.push({ id: 'character', label: '角色榜', genders: [] });
    if (boards.length) groups.push({ id, label, boards });
  }
  return groups;
}

function discardRank(key, state) {
  for (const request of state.pending.values()) request.controller.abort();
  rankSessions.delete(key);
}

function rankRequestValues(group, board, gender, cursor, page) {
  return {
    tab_type: page === 1 ? '26' : '18',
    client_req_type: '2',
    client_template: '2',
    background_selected_items: '',
    category_id: '0',
    limit: '20',
    cell_sub_id: '0',
    gender: '2',
    cell_id: RANK_CELL_ID,
    selected_items: group,
    sub_selected_items: board,
    panel_selected_items: gender,
    offset: String(cursor.offset),
    session_id: cursor.sessionId,
    filter_ids: '',
    unlimited_selector_change_type: '0',
  };
}

async function requestRankingPayload(values) {
  const signed = signedMetadataRequest(RANK_API, values, null, RANK_APP_OPTIONS);
  const payload = await requestJson(signed.url, { method: 'GET', headers: signed.headers }, Date.now() + TIMEOUT_MS);
  if (!payload || Number(payload.code) !== 0) throw appError('App 榜单服务暂不可用', 'APP_BUSINESS');
  return payload;
}

async function fetchRankingMeta() {
  if (rankMetaCache && rankMetaCache.expires > Date.now()) return rankMetaCache.value;
  const sourceUrl = `${SITE}/rank/all`;
  try {
    const dramaValues = rankRequestValues('all', 'ranklist_hot_play_sc', '', { offset: 0, sessionId: '' }, 1);
    const actorValues = rankRequestValues('ranklist_celebrity', 'ranklist_series_actor', '', { offset: 0, sessionId: '' }, 1);
    const [dramaPayload, actorPayload] = await Promise.all([
      requestRankingPayload(dramaValues),
      requestRankingPayload(actorValues).catch(() => null),
    ]);
    const groups = normalizeRankingSelector(dramaPayload?.data?.cell_view?.cell_selector);
    if (!groups.length) throw appError('App 榜单结构异常', 'APP_SCHEMA');
    if (actorPayload) {
      const actorGroups = normalizeRankingSelector(actorPayload?.data?.cell_view?.cell_selector);
      for (const group of actorGroups) {
        if (!groups.some(item => item.id === group.id)) groups.push(group);
      }
    }
    if (!groups.some(group => group.id === 'character')) {
      // 老版本号接口可能不返回「角色」组，按官方顺序放在 AI 剧之后兜底
      const characterGroup = { id: 'character', label: '角色', boards: [{ id: 'character', label: '角色榜', genders: [] }] };
      const aiIndex = groups.findIndex(group => group.id === 'ai_playlet');
      if (aiIndex >= 0) groups.splice(aiIndex + 1, 0, characterGroup);
      else groups.push(characterGroup);
    }
    if (!groups.some(group => group.id === 'ranklist_celebrity')) {
      // 演员榜选择器偶尔不下发子榜单，兜底为官方固定的「剧星榜 / 星光榜」
      groups.push({
        id: 'ranklist_celebrity',
        label: '演员',
        boards: [
          { id: 'ranklist_series_actor', label: '剧星榜', genders: [] },
          { id: 'ranklist_actor_fans', label: '星光榜', genders: [] },
        ],
      });
    }
    const value = { success: true, groups, sourceUrl };
    rankMetaCache = { expires: Date.now() + RANK_META_TTL, value };
    return value;
  } catch (error) {
    return fail(error.code?.startsWith('APP_') ? error : appError(/TIMEOUT|ETIMEDOUT|ECONNABORTED/.test(error.code || '') ? 'App 榜单加载超时' : 'App 榜单网络请求失败', 'APP_NETWORK'), sourceUrl);
  }
}

async function browseRanking(options = {}) {
  const { group = 'all', board = 'ranklist_hot_play_sc', gender = '', page = 1 } = options || {};
  const groupId = String(group || '').trim();
  const boardId = String(board || '').trim();
  const genderId = String(gender || '').trim();
  const pg = parseSearchInteger(page);
  const sourceUrl = `${SITE}/rank/${encodeURIComponent(groupId || 'all')}`;
  if (!/^[A-Za-z0-9_]{1,60}$/.test(groupId) || !/^[A-Za-z0-9_]{1,80}$/.test(boardId) ||
      !['', 'gender_female', 'gender_male'].includes(genderId) || pg === null || pg < 1) {
    return fail(appError('榜单参数无效', 'APP_INPUT'), sourceUrl);
  }
  const isActorBoard = groupId === 'ranklist_celebrity' || boardId === 'ranklist_series_actor' || boardId === 'ranklist_actor_fans';
  const isCharacterBoard = groupId === 'character' || boardId === 'character';
  if (isActorBoard && (groupId !== 'ranklist_celebrity' || !['ranklist_series_actor', 'ranklist_actor_fans'].includes(boardId))) {
    return fail(appError('演员榜单参数无效', 'APP_INPUT'), sourceUrl);
  }
  if (isCharacterBoard && (groupId !== 'character' || !['character', ''].includes(boardId) || genderId)) {
    return fail(appError('角色榜单参数无效', 'APP_INPUT'), sourceUrl);
  }
  const key = `${groupId}\0${boardId}\0${genderId}`;
  let state = rankSessions.get(key);
  if (state && state.expires <= Date.now()) { discardRank(key, state); state = null; }
  if (state) state.expires = Date.now() + RANK_SESSION_TTL;
  if (!state) {
    if (pg !== 1) return fail(appError('App 榜单分页记录已失效，请重新加载第 1 页', 'APP_CURSOR'), sourceUrl);
    state = { expires: Date.now() + RANK_SESSION_TTL, pages: new Map(), cursors: new Map([[1, { offset: 0, sessionId: '' }]]), pending: new Map() };
    rankSessions.set(key, state);
    if (rankSessions.size > MAX_SESSIONS) { const oldest = rankSessions.keys().next().value; discardRank(oldest, rankSessions.get(oldest)); }
  }
  if (state.pending.has(pg)) return state.pending.get(pg).promise;
  if (state.pages.has(pg)) return state.pages.get(pg);
  const cursor = state.cursors.get(pg);
  if (!cursor) return fail(appError('App 榜单尚无这一页的游标，请逐页浏览或重新加载第 1 页', 'APP_CURSOR'), sourceUrl);
  const controller = new AbortController(), deadline = Date.now() + TIMEOUT_MS;
  let timer, abort;
  const timeout = new Promise((_, reject) => {
    abort = () => reject(appError('App 榜单请求已取消', 'APP_CANCELLED'));
    controller.signal.addEventListener('abort', abort, { once: true });
    timer = setTimeout(() => { reject(appError('App 榜单加载超时', 'APP_TIMEOUT')); controller.abort(); }, TIMEOUT_MS);
  });
  const task = Promise.resolve().then(async () => {
    if (controller.signal.aborted) throw appError('App 榜单请求已取消', 'APP_CANCELLED');
    const values = rankRequestValues(groupId, isCharacterBoard ? '' : boardId, genderId, cursor, pg);
    const signed = signedMetadataRequest(RANK_API, values, null, RANK_APP_OPTIONS);
    const payload = await requestJson(signed.url, { method: 'GET', headers: signed.headers }, deadline, controller.signal);
    if (!payload || typeof payload !== 'object' || Number(payload.code) !== 0) throw appError('App 榜单服务暂不可用', 'APP_BUSINESS');
    const data = payload.data || {}, view = data.cell_view || {};
    if (!Array.isArray(view.cell_data)) throw appError('App 榜单结构异常', 'APP_SCHEMA');
    let results = [], actors = null, characterKind = false, rankDate = '';
    if (isCharacterBoard) {
      const collectUsers = nodes => {
        const out = [];
        for (const node of nodes) {
          if (!node || typeof node !== 'object') continue;
          if (Array.isArray(node.ugc_user_data)) out.push(...node.ugc_user_data);
          if (Array.isArray(node.cell_data)) out.push(...collectUsers(node.cell_data));
        }
        return out;
      };
      const rows = collectUsers(view.cell_data);
      actors = rows.map((row, index) => {
        const base = row?.user_info?.base_info || {};
        const name = cleanTitle(base.user_name || '');
        if (!name) return null;
        const tags = (Array.isArray(row.sub_title_list) ? row.sub_title_list : [])
          .map(item => cleanTitle(item?.content || '')).filter(Boolean).slice(0, 4);
        return {
          actor_id: String(base.user_id || base.actor_id_str || `character-${cursor.offset + index + 1}`),
          character_id: String(base.user_id || ''),
          real_actor_id: String(base.actor_id_str || base.actor_id || ''),
          name,
          avatar: catalogCover(base.user_avatar || ''),
          rank: cursor.offset + index + 1,
          score: cleanTitle(row?.rec_text_item?.RecommendText || ''),
          intro: cleanTitle(row?.intro || ''),
          sub_titles: tags,
          rank_change: { type: 3, num: 0 },
          kind: 'character',
        };
      }).filter(Boolean);
      characterKind = true;
    } else if (isActorBoard) {
      const actorModule = require('./hongguo-actor');
      const parsed = actorModule.parseRankingPayload(payload, { pageNum: pg, pageLimit: 20, selected: 'ranklist_celebrity', subSelected: boardId });
      actors = parsed.actors;
      rankDate = parsed.rankDate || '';
    } else {
      const rows = view.cell_data.flatMap(cell => Array.isArray(cell?.video_data) ? cell.video_data : cell?.video_data ? [cell.video_data] : []);
      results = cards(rows, [1, 1004, 1007]);
    }
    const more = (data.has_more ?? view.has_more) === true;
    const offset = parseSearchInteger(data.next_offset ?? view.next_offset);
    const sessionId = data.session_id ?? view.session_id;
    if (more && (offset === null || offset <= cursor.offset || typeof sessionId !== 'string' || !sessionId || sessionId.length > 4096)) {
      throw appError('App 榜单分页游标无效，请重新加载第 1 页', 'APP_CURSOR');
    }
    const response = { success: true, results, ...(actors ? { kind: characterKind ? 'characters' : 'actors', actors, rankDate } : {}), page: pg, total: 0, totalPages: 0, hasMore: more, genres: [], selectorRows: [], sourceUrl };
    if (rankSessions.get(key) === state && !controller.signal.aborted) {
      state.expires = Date.now() + RANK_SESSION_TTL;
      state.pages.set(pg, response);
      if (state.pages.size > MAX_PAGES) state.pages.delete([...state.pages.keys()].find(cachedPage => cachedPage !== 1));
      if (more) state.cursors.set(pg + 1, { offset, sessionId });
      else state.cursors.delete(pg + 1);
    }
    return response;
  });
  const promise = Promise.race([task, timeout]).catch(error => fail(error.code?.startsWith('APP_') ? error
    : appError(/TIMEOUT|ETIMEDOUT|ECONNABORTED/.test(error.code || '') ? 'App 榜单加载超时' : 'App 榜单网络请求失败',
      /TIMEOUT|ETIMEDOUT|ECONNABORTED/.test(error.code || '') ? 'APP_TIMEOUT' : 'APP_NETWORK'), sourceUrl))
    .finally(() => {
      clearTimeout(timer); controller.signal.removeEventListener('abort', abort);
      if (state.pending.get(pg)?.promise === promise) state.pending.delete(pg);
    });
  state.pending.set(pg, { promise, controller });
  return promise;
}

async function reportFeedImpressions({ category = 'recommend', impressions = [], feedAuth = null } = {}) {
  const list = Array.isArray(impressions) ? impressions : [impressions];
  const statData = [];
  for (const item of list) {
    if (!item || typeof item !== 'object') continue;
    const groupId = feedNumericId(item.group_id);
    if (!groupId) continue;
    const contentType = Number(item.content_type) || 1;
    const showType = Number(item.show_type) || 407;
    statData.push({
      recommend_info: String(item.recommend_info || ''),
      group_id: groupId,
      candidate_data_type: 9,
      content_type: contentType,
      show_type: showType,
      stat_item_type: 1,
      client_time: Date.now(),
    });
  }
  if (!statData.length) return { success: true, reported: false };
  const host = FEED_HOSTS[0];
  const payload = { scene: 1, stat_data: statData.slice(0, 30) };
  let signed = null;
  if (feedAuth && typeof feedAuth.report === 'function') {
    try { signed = await feedAuth.report(payload, host); } catch {}
  }
  if (!signed) signed = signedMetadataRequest(FEED_STAT_PATH, {}, payload, { host, versionCode: '74332', versionName: '7.4.3.32' });
  try {
    const reply = await requestJson(signed.url, {
      method: 'POST', headers: signed.headers, data: signed.body, maxContentLength: 256 * 1024,
    }, Date.now() + 10000);
    return { success: Number(reply?.code) === 0, reported: true };
  } catch {
    return { success: false, reported: true };
  }
}

module.exports = { browseList, catalogCover, fetchRelatedWorks, fetchUpcomingSchedule, fetchRankingMeta, browseRanking, normalizeSelectorRows, reportFeedImpressions };
