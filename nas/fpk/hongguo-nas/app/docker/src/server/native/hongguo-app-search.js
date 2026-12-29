// Registered, signed App search; the caller chooses website/new-release fallback.
const { signedSearchRequest, signedMetadataRequest, parseSearchInteger, requestJson } = require('./app-source');
const { getPlaybackDevice } = require('./playback-device');
const { matchesSearchKeyword } = require('./search-relevance');
const { normalizeCover } = require('./cover');
const { extractOfficialBadge } = require('./official-badge');

const SEARCH_TAB = 29;
const FALLBACK_SEARCH_TAB = 11;
const DEFAULT_TIMEOUT_MS = 8000;
const MIN_PAGE_RESULTS = 12;

function appError(message, code) {
  return Object.assign(new Error(message), { code });
}

function cleanTitle(value) {
  return String(value || '')
    .replace(/<[^>]*>/g, '')
    .replace(/&amp;/g, '&').replace(/&lt;/g, '<').replace(/&gt;/g, '>').replace(/&quot;/g, '"').replace(/&#39;/g, "'")
    .replace(/\s+/g, ' ').trim();
}

function appCover(value) {
  const url = String(value || '').trim();
  if (!/^https?:\/\//i.test(url)) return '';
  // 上游 HEIC / 带签名封面转换为公开 JPEG 变体，避免 Chromium 无法解码导致空白卡片。
  return normalizeCover(url);
}

function isUnplayableAlbum(video) {
  return Number(video?.content_type) === 1003 || (Boolean(video?.album_info) && !String(video?.vid || '').trim());
}

function hasUsableCursor(cursor) {
  return Boolean(cursor && (cursor.search_id || cursor.passback || parseSearchInteger(cursor.next_offset) !== null));
}

function findPlayableVideo(cell) {
  return (Array.isArray(cell?.video_data) ? cell.video_data : [])
    .find(item => /^\d{1,30}$/.test(String(item?.series_id || '')));
}

function extractCellCandidates(cell) {
  const candidates = [];
  const topVideo = findPlayableVideo(cell);
  if (topVideo) {
    candidates.push({ cell, video: topVideo, nested: false });
  }
  let nestedData = cell?.lynx_data;
  if (typeof nestedData === 'string') {
    try {
      nestedData = JSON.parse(nestedData);
    } catch (_) {
      nestedData = null;
    }
  }
  const subCells = Array.isArray(nestedData?.cell_data)
    ? nestedData.cell_data
    : (Array.isArray(cell?.cell_data) ? cell.cell_data : []);
  for (const subCell of subCells) {
    const subVideo = findPlayableVideo(subCell);
    if (subVideo) {
      candidates.push({ cell: subCell, video: subVideo, nested: true });
    }
  }
  return candidates;
}

async function defaultRequest(signed, deadline) {
  const remaining = Math.max(1, deadline - Date.now());
  try {
    return await requestJson(signed.url, {
      method: 'GET',
      headers: signed.headers,
      preserveLargeIntegerFields: ['series_id', 'book_id', 'video_id', 'vid', 'user_id', 'actor_id', 'celebrity_id'],
    }, deadline, AbortSignal.timeout(remaining));
  } catch (error) {
    const code = error.code === 'ETIMEDOUT' || error.name === 'AbortError' || error.name === 'TimeoutError' ? 'APP_TIMEOUT'
      : /未返回有效数据|空响应/i.test(error.message) ? 'APP_EMPTY'
      : error.code || 'APP_NETWORK';
    throw appError(code === 'APP_TIMEOUT' ? 'App 搜索超时' : 'App 搜索暂不可用', code);
  }
}

function parseSearchPayload(payload, { page = 1, keyword = '' } = {}) {
  page = parseSearchInteger(page);
  if (page === null || page < 1) throw appError('App 搜索页码需为正整数', 'APP_INPUT');
  if (!payload || typeof payload !== 'object') throw appError('App 搜索返回空响应', 'APP_EMPTY');
  if (Number(payload.code ?? 0) !== 0) throw appError('App 搜索返回业务错误', 'APP_BUSINESS');
  const tabs = Array.isArray(payload.search_tabs) ? payload.search_tabs : payload.data?.search_tabs;
  if (!Array.isArray(tabs)) throw appError('App 搜索数据结构异常', 'APP_SCHEMA');
  const tab = tabs.find(item => Number(item?.tab_type) === SEARCH_TAB)
    || tabs.find(item => Number(item?.tab_type) === FALLBACK_SEARCH_TAB);
  if (!tab) throw appError('App 搜索暂未返回短剧结果', 'APP_TAB_MISSING');
  const seen = new Set(), results = [];
  let topVideoCount = 0;
  let topMatchedCount = 0;
  let trailingUnmatched = 0;
  for (const cell of Array.isArray(tab.data) ? tab.data : []) {
    for (const { cell: srcCell, video, nested } of extractCellCandidates(cell)) {
      if (Number(cell?.show_type) === 532 || Number(srcCell?.show_type) === 532) continue;
      if (isUnplayableAlbum(video)) continue;
      const seriesId = String(video.series_id);
      const detail = video?.video_detail && typeof video.video_detail === 'object' ? video.video_detail : {};
      const baseTitle = cleanTitle(srcCell?.search_high_light?.title?.text || video.title || detail.series_title || srcCell?.cell_name || '');
      const aliasTitle = cleanTitle(srcCell?.search_high_light?.alias_name?.text || video?.alias_name || detail?.alias_name || '');
      const title = baseTitle && aliasTitle && (aliasTitle.startsWith(baseTitle) || aliasTitle.endsWith(baseTitle)) ? aliasTitle : baseTitle;
      if (!title || seen.has(seriesId)) continue;
      seen.add(seriesId);
      const matched = matchesSearchKeyword(keyword, title, video?.alias_name, video?.series_intro, video?.video_desc,
        detail.series_title, detail.series_intro, detail.actor, detail.role, detail.celebrities, detail.alias_name,
        srcCell?.series_intro, video?.tags, video?.category_list, video?.celebrities,
        srcCell?.search_high_light);
      if (!nested) {
        topVideoCount++;
        if (matched) {
          topMatchedCount++;
          trailingUnmatched = 0;
        } else {
          trailingUnmatched++;
        }
      }
      if (!matched) continue;
      const episodeCount = Number(video?.episode_cnt ?? video?.episode_count ?? detail.episode_cnt ?? detail.episode_count ?? 0) || 0;
      const badge = extractOfficialBadge({ ...video, video_detail: detail });
      results.push({
        series_id: seriesId,
        series_title: title,
        cover: appCover(video?.cover || detail.series_cover || detail.cover),
        episode_count: episodeCount,
        description: cleanTitle(video?.series_intro || video?.video_desc || detail.series_intro || detail.video_desc || srcCell?.series_intro || ''),
        ...(badge ? { official_badge: badge.text, official_badge_color: badge.color } : {}),
        source: 'hongguo',
        url: `https://hongguoduanju.com/detail?series_id=${seriesId}`,
      });
    }
  }
  const reachedRecommendationTail =
    results.length === 0 ||
    trailingUnmatched >= 10 ||
    (trailingUnmatched >= 8 && topMatchedCount * 4 <= topVideoCount);
  const hasMore = !reachedRecommendationTail && tab.has_more === true;
  return {
    success: true,
    results,
    page,
    total: 0,
    totalPages: 0,
    hasMore,
    nextPage: hasMore ? page + 1 : null,
    channel: 'app',
    cursor: {
      search_id: String(tab.search_id || ''),
      passback: String(tab.passback || ''),
      next_offset: parseSearchInteger(tab.next_offset),
    },
  };
}

function normalizeSearchText(value) {
  return cleanTitle(value).normalize('NFKC').toLowerCase().replace(/\s+/g, '');
}

function extractCelebrityProfiles(payload) {
  const tabs = Array.isArray(payload?.search_tabs) ? payload.search_tabs : payload?.data?.search_tabs;
  if (!Array.isArray(tabs)) return [];
  const tab = tabs.find(item => Number(item?.tab_type) === 27);
  if (!tab) return [];
  const profiles = [];
  const seen = new Set();
  const visit = node => {
    if (!node || typeof node !== 'object') return;
    for (const entry of Array.isArray(node.celebrity_user_list) ? node.celebrity_user_list : []) {
      const base = entry?.base_info || {};
      const actorId = String(base.actor_id || entry?.user_id || '').trim();
      const name = cleanTitle(base.user_name || '');
      if (!/^\d{6,30}$/.test(actorId) || !name || seen.has(actorId)) continue;
      seen.add(actorId);
      profiles.push({
        actorId,
        name,
        workCount: Number(entry?.user_stat?.celebrity_work_cnt) || 0,
      });
    }
    for (const child of Array.isArray(node.cell_data) ? node.cell_data : []) visit(child);
  };
  for (const cell of Array.isArray(tab.data) ? tab.data : []) visit(cell);
  return profiles;
}

async function fetchActorSearchDramas(keyword, userPayload, { request = defaultRequest } = {}) {
  const profiles = extractCelebrityProfiles(userPayload);
  if (!profiles.length) return [];
  const kw = normalizeSearchText(keyword);
  const candidates = profiles.filter(profile => {
    const name = normalizeSearchText(profile.name);
    if (!name || name.length < 2) return false;
    if (name === kw) return true;
    return kw.includes(name);
  }).slice(0, 8);
  if (!candidates.length) return [];
  const seen = new Set();
  const dramas = [];
  const results = await Promise.allSettled(candidates.map(async profile => {
    const signed = signedMetadataRequest('/reading/user/celebrity/works/v1/', {
      encrypted_celebrity_ids: profile.actorId,
      offset: '0',
      count: '40',
      req_scene: '0',
    });
    const payload = await requestJson(signed.url, {
      method: 'GET',
      headers: signed.headers,
      preserveLargeIntegerFields: ['series_id', 'book_id'],
    }, Date.now() + 8000);
    if (!payload || Number(payload.code) !== 0) return [];
    const worksMap = payload.data?.works && typeof payload.data.works === 'object' ? payload.data.works : {};
    const workData = worksMap[profile.actorId] || Object.values(worksMap)[0] || {};
    const rows = Array.isArray(workData.video_list) ? workData.video_list : [];
    return rows.map(video => {
      if (!video || isUnplayableAlbum(video)) return null;
      const id = String(video.series_id || '').trim();
      const title = cleanTitle(video.title || video.series_title || '');
      if (!/^\d{6,30}$/.test(id) || !title) return null;
      const subTitle = cleanTitle(video.sub_title || '');
      const episodeMatch = subTitle.match(/(\d+)\s*集/);
      return {
        series_id: id,
        series_title: title,
        cover: appCover(video.cover || video.series_cover || ''),
        episode_count: Number(video.episode_cnt) || (episodeMatch ? Number(episodeMatch[1]) : 0),
        description: cleanTitle(video.video_desc || video.series_intro || ''),
        source: 'hongguo',
        url: `https://hongguoduanju.com/detail?series_id=${id}`,
      };
    }).filter(Boolean);
  }));
  for (const item of results) {
    if (item.status !== 'fulfilled') continue;
    for (const drama of item.value || []) {
      if (seen.has(drama.series_id)) continue;
      seen.add(drama.series_id);
      dramas.push(drama);
    }
  }
  return dramas;
}

async function searchApp(keyword, { page = 1, cursor = null, deadline = 0, request = defaultRequest } = {}) {
  const kw = cleanTitle(keyword);
  if (!kw || kw.length > 80) throw appError('App 搜索词无效', 'APP_INPUT');
  const pg = parseSearchInteger(page);
  if (pg === null || pg < 1) throw appError('App 搜索页码需为正整数', 'APP_INPUT');
  if (pg > 1 && !cursor?.search_id && !cursor?.passback && parseSearchInteger(cursor?.next_offset) === null) {
    throw appError('App 搜索游标已失效，请重新搜索', 'APP_CURSOR');
  }
  const budget = Number(deadline) > 0 ? deadline : Date.now() + DEFAULT_TIMEOUT_MS;
  if (budget <= Date.now()) throw appError('App 搜索超时', 'APP_TIMEOUT');
  const identity = await getPlaybackDevice(requestJson);
  if (budget <= Date.now()) throw appError('App 搜索超时', 'APP_TIMEOUT');
  const signed = signedSearchRequest({ keyword: kw, page: pg, cursor, identity });
  const enableActorSearch = request === defaultRequest && pg === 1;
  const userSearchPromise = enableActorSearch
    ? request(signedSearchRequest({ keyword: kw, page: 1, cursor: null, identity, tabType: '27', useCorrect: false }), budget).catch(() => null)
    : Promise.resolve(null);
  const payload = await request(signed, budget);
  const first = parseSearchPayload(payload, { page: pg, keyword: kw });
  let result = first;

  const prevOffset = parseSearchInteger(cursor?.next_offset);
  const nextOffset = parseSearchInteger(first.cursor?.next_offset);
  const cursorAdvanced = prevOffset === null || nextOffset === null || nextOffset !== prevOffset;
  if (
    first.results.length > 0 &&
    first.results.length < MIN_PAGE_RESULTS &&
    first.hasMore &&
    hasUsableCursor(first.cursor) &&
    cursorAdvanced &&
    budget - Date.now() >= 1500
  ) {
    try {
      const nextSigned = signedSearchRequest({ keyword: kw, page: pg + 1, cursor: first.cursor, identity });
      const nextPayload = await request(nextSigned, budget);
      const second = parseSearchPayload(nextPayload, { page: pg + 1, keyword: kw });
      const seen = new Set(first.results.map(item => item.series_id));
      const merged = [...first.results];
      for (const item of second.results) {
        if (!seen.has(item.series_id)) {
          seen.add(item.series_id);
          merged.push(item);
        }
      }
      result = {
        ...first,
        results: merged,
        hasMore: second.hasMore,
        nextPage: second.hasMore ? pg + 1 : null,
        cursor: second.cursor,
      };
    } catch (_) {}
  }

  if (enableActorSearch) {
    try {
      const userPayload = await userSearchPromise;
      const actorDramas = await fetchActorSearchDramas(kw, userPayload, { request });
      if (actorDramas.length) {
        const seen = new Set(actorDramas.map(item => item.series_id));
        const merged = [...actorDramas];
        for (const item of result.results) {
          if (seen.has(item.series_id)) continue;
          seen.add(item.series_id);
          merged.push(item);
        }
        result = { ...result, results: merged };
      }
    } catch (_) {}
  }
  return result;
}

module.exports = { searchApp, parseSearchPayload, cleanTitle, appCover, DEFAULT_TIMEOUT_MS, MIN_PAGE_RESULTS };
