// SPDX-License-Identifier: GPL-3.0-only
'use strict';

/**
 * 红果 App 评论 / 回复读取（匿名签名，只读）。
 * 评论写入、点赞、删除走 accountService -> account-session 的已登录接口。
 */
const crypto = require('node:crypto');
const axios = require('axios');
const danmakuSign = require('./danmaku-sign');
const { getPlaybackDevice } = require('./playback-device');
const { requestJson, preserveLargeJsonIntegers } = require('./app-source');
const { normalizeCoverUrl } = require('./cover-url');

const APP_COMMENT_BASE = 'https://api5-normal-sinfonlineb.fqnovel.com';
const APP_COMMENT_UA =
  'com.phoenix.read/73532 (Linux; U; Android 16; zh_CN; 25053RT47C; Build/BP2A.250605.031.A3; ' +
  'Cronet/TTNetVersion:04657795 2026-01-23 QuicVersion:c67e9834 2025-09-08)';
const MAX_RESPONSE_BYTES = 4 * 1024 * 1024;
const cache = new Map();
const pending = new Map();
const CACHE_TTL_MS = 30 * 1000;

function toText(value) { return typeof value === 'string' ? value.trim() : ''; }
function nonNegative(value) {
  const num = Number(value);
  return Number.isFinite(num) && num >= 0 ? Math.floor(num) : null;
}

async function deviceIdentity() {
  try {
    const device = await getPlaybackDevice(requestJson);
    if (device?.device_id && device?.iid) return { deviceId: String(device.device_id), installId: String(device.iid) };
  } catch {}
  return { deviceId: danmakuSign.newDeviceId(), installId: danmakuSign.newDeviceId() };
}

function parseCommentImages(content) {
  const source = content?.image_data_list ?? content?.image_data ?? content?.images ?? [];
  const rows = Array.isArray(source)
    ? source
    : Array.isArray(source?.image_data)
      ? source.image_data
      : Array.isArray(source?.image_list)
        ? source.image_list
        : [];
  const images = [];
  for (const row of rows) {
    if (!row) continue;
    if (typeof row === 'string') {
      const url = normalizeCoverUrl(toText(row));
      if (url) images.push({ url, width: 0, height: 0 });
    } else if (typeof row === 'object') {
      const thumb = Array.isArray(row.thumb_nails) && row.thumb_nails[0] ? row.thumb_nails[0] : null;
      const candidates = [row.web_url, row.dynamic_url, row.expand_web_url, row.thumb_url, thumb?.dynamic_url, row.web_uri, row.url];
      let url = '';
      for (const candidate of candidates) {
        url = normalizeCoverUrl(toText(candidate));
        if (url) break;
      }
      if (!url) continue;
      images.push({
        url,
        width: Math.max(0, Math.floor(Number(row.width) || 0)),
        height: Math.max(0, Math.floor(Number(row.height) || 0)),
      });
    }
    if (images.length >= 9) break;
  }
  return images;
}

function isAiBotUser(userInfo, base) {
  return Boolean(base?.is_ai_bot ?? base?.isAiBot ?? userInfo?.is_ai_bot ?? userInfo?.isAiBot);
}

function parsePreviewReplies(raw) {
  const list = raw?.reply_list ?? raw?.replyList ?? raw?.replies ?? raw?.preview_replies ?? [];
  if (!Array.isArray(list)) return [];
  const out = [];
  for (const row of list) {
    try {
      const item = parseReply(row);
      if (item) out.push(item);
    } catch {}
    if (out.length >= 3) break;
  }
  return out;
}

function parseComment(raw) {
  const comment = raw?.comment || raw;
  if (!comment || typeof comment !== 'object') return null;
  const common = comment.common && typeof comment.common === 'object' ? comment.common : {};
  if (common.status !== undefined && String(common.status) !== '1') return null;
  const content = common.content && typeof common.content === 'object' ? common.content : {};
  const text = toText(content.text);
  const images = parseCommentImages(content);
  if (!text && !images.length) return null;
  const userInfo = common.user_info && typeof common.user_info === 'object' ? common.user_info : {};
  const base = userInfo.base_info && typeof userInfo.base_info === 'object' ? userInfo.base_info : {};
  const stat = comment.stat && typeof comment.stat === 'object' ? comment.stat : {};
  const createdRaw = nonNegative(common.create_timestamp ?? common.create_time);
  const commentId = /^\d{5,30}$/.test(String(comment.comment_id || '').trim()) ? String(comment.comment_id).trim() : '';
  const userId = /^\d{5,30}$/.test(String(userInfo.user_id || base.user_id || '').trim())
    ? String(userInfo.user_id || base.user_id).trim() : '';
  const previewReplies = parsePreviewReplies(comment);
  return {
    comment_id: commentId,
    user_id: userId,
    author: toText(base.user_name).slice(0, 200),
    avatar: normalizeCoverUrl(toText(base.user_avatar || base.expand_user_avatar)),
    content: text.slice(0, 20000),
    images,
    created_at: createdRaw ? createdRaw * (createdRaw < 1e12 ? 1000 : 1) : null,
    likes: nonNegative(stat.digg_count) ?? 0,
    reply_count: nonNegative(stat.reply_count) ?? 0,
    liked: Boolean(stat.is_digged ?? stat.digged ?? comment.is_liked),
    is_ai_bot: isAiBotUser(userInfo, base),
    preview_replies: previewReplies,
    ai_reply_loading: String(comment?.expand?.extra?.show_aibot_loading || raw?.expand?.extra?.show_aibot_loading || '') === 'true',
  };
}

function parseReply(raw) {
  const reply = raw?.reply || raw?.comment || raw;
  if (!reply || typeof reply !== 'object') return null;
  const common = (reply.Common || reply.common) && typeof (reply.Common || reply.common) === 'object'
    ? (reply.Common || reply.common) : {};
  if (common.status !== undefined && String(common.status) !== '1') return null;
  const content = common.content && typeof common.content === 'object' ? common.content : {};
  const text = toText(content.text);
  const images = parseCommentImages(content);
  if (!text && !images.length) return null;
  const userInfo = common.user_info && typeof common.user_info === 'object' ? common.user_info : {};
  const base = userInfo.base_info && typeof userInfo.base_info === 'object' ? userInfo.base_info : {};
  const stat = (reply.Stat || reply.stat) && typeof (reply.Stat || reply.stat) === 'object'
    ? (reply.Stat || reply.stat) : {};
  const createdRaw = nonNegative(common.create_timestamp ?? common.create_time);
  const replyId = String(reply.ReplyId || reply.reply_id || reply.ReplyIdStr || reply.reply_id_str || reply.comment_id || '').trim();
  const userId = String(userInfo.user_id || base.user_id || reply.reply_to_userid || '').trim();
  return {
    reply_id: /^\d{5,30}$/.test(replyId) ? replyId : '',
    comment_id: /^\d{5,30}$/.test(replyId) ? replyId : '',
    user_id: /^\d{5,30}$/.test(userId) ? userId : '',
    author: toText(base.user_name).slice(0, 200),
    avatar: normalizeCoverUrl(toText(base.user_avatar || base.expand_user_avatar)),
    content: text.slice(0, 20000),
    images,
    created_at: createdRaw ? createdRaw * (createdRaw < 1e12 ? 1000 : 1) : null,
    likes: nonNegative(stat.digg_count) ?? 0,
    liked: Boolean(stat.is_digged ?? stat.digged ?? reply.is_liked),
    reply_to_user: toText(reply.reply_to_user_name || reply.reply_to_username || reply.reply_to_user_info?.base_info?.user_name || ''),
    is_ai_bot: isAiBotUser(userInfo, base),
  };
}

function parseListPayload(payload, parser) {
  const data = payload?.data && typeof payload.data === 'object' ? payload.data : {};
  const rows = Array.isArray(data.data_list) ? data.data_list : (Array.isArray(data.reply_list) ? data.reply_list : []);
  const items = [];
  for (const row of rows) {
    try {
      const item = parser(row);
      if (item) items.push(item);
    } catch {}
  }
  const info = data.common_list_info && typeof data.common_list_info === 'object'
    ? data.common_list_info
    : (data.comment_list_info && typeof data.comment_list_info === 'object' ? data.comment_list_info : {});
  let rawCursor = info.cursor;
  let nextCursor = '';
  if (typeof rawCursor === 'string' && rawCursor.trim()) nextCursor = rawCursor.trim();
  else if (rawCursor && typeof rawCursor === 'object') nextCursor = JSON.stringify(rawCursor);
  else if (data.cursor !== undefined && data.cursor !== null) {
    nextCursor = typeof data.cursor === 'string' ? data.cursor : JSON.stringify(data.cursor);
  }
  const extra = data.extra && typeof data.extra === 'object' ? data.extra : {};
  if (!nextCursor && extra.cursor) nextCursor = typeof extra.cursor === 'string' ? extra.cursor : JSON.stringify(extra.cursor);
  let hasMore = info.has_more;
  if (hasMore === undefined) hasMore = data.has_more;
  if (typeof hasMore === 'string') hasMore = ['1', 'true', 'yes'].includes(hasMore.toLowerCase());
  const effectiveHasMore = hasMore !== false && Boolean(nextCursor);
  const rawTotal = nonNegative(info.total) ?? items.length;
  // 服务端 total 可能包含被隐藏/过滤的评论：本页无任何可见评论且无更多时按无评论处理
  const effectiveTotal = !items.length && !effectiveHasMore ? 0 : rawTotal;
  return {
    items,
    nextCursor: nextCursor || '',
    hasMore: effectiveHasMore,
    total: effectiveTotal,
  };
}

async function requestCommentApi(pathname, body, headerSource, signal) {
  const stampMs = Date.now();
  const stamp = Math.floor(stampMs / 1000);
  const nonce = crypto.randomBytes(danmakuSign.NONCE_BYTES);
  const { deviceId, installId } = await deviceIdentity();
  const rawQuery = danmakuSign.buildQuery({ stampMs, deviceId, installId });
  const url = `${APP_COMMENT_BASE}${pathname}?${rawQuery}`;
  const response = await axios.post(url, JSON.stringify(body), {
    timeout: 12000,
    signal: signal || AbortSignal.timeout(12000),
    maxRedirects: 0,
    responseType: 'text',
    transformResponse: [data => data],
    maxContentLength: MAX_RESPONSE_BYTES,
    headers: {
      'User-Agent': APP_COMMENT_UA,
      Accept: 'application/json',
      'X-XS-From-Web': '0',
      'Sdk-Version': '2',
      'Content-Type': 'application/json; charset=utf-8',
      'Comment-Source': String(headerSource),
      'Server-Channel': '18',
      ...danmakuSign.signCommentHeaders({ rawQuery, stamp, nonce }),
    },
  });
  const raw = typeof response?.data === 'string' ? response.data : JSON.stringify(response?.data ?? null);
  if (Buffer.byteLength(raw) > MAX_RESPONSE_BYTES) throw new Error('评论响应过大');
  let payload;
  try { payload = JSON.parse(preserveLargeJsonIntegers(raw, ['comment_id', 'reply_id', 'user_id', 'author_id', 'group_id', 'book_id'])); }
  catch { throw new Error('评论接口返回了非 JSON 内容'); }
  if (!payload || (payload.code !== undefined && Number(payload.code) !== 0)) {
    throw new Error(String(payload?.message || payload?.msg || 'App 评论接口暂时不可用').slice(0, 120));
  }
  return payload;
}

async function fetchCommentPage({ seriesId, vid = '', cursor = '', limit = 20 }) {
  const sid = String(seriesId || '').trim();
  const videoId = String(vid || '').trim();
  if (!/^\d{6,30}$/.test(sid)) throw Object.assign(new Error('剧集编号无效'), { status: 400 });
  if (videoId && !/^\d{6,30}$/.test(videoId)) throw Object.assign(new Error('分集编号无效'), { status: 400 });
  const groupId = videoId || sid;
  const count = Math.max(1, Math.min(50, Number(limit) || 20));
  const cursorText = typeof cursor === 'string' ? cursor.slice(0, 4096) : '';
  const cacheKey = `c:${sid}:${groupId}:${cursorText}:${count}`;
  if (cache.get(cacheKey)?.expires > Date.now()) return cache.get(cacheKey).data;
  if (pending.has(cacheKey)) return pending.get(cacheKey);
  const task = (async () => {
    const payload = await requestCommentApi(`/novel/commentapi/comment/list/${encodeURIComponent(groupId)}/v1/`, {
      comment_source: 4,
      server_channel: 18,
      group_id: groupId,
      group_type: 30,
      comment_type: 4,
      sort: 1,
      count,
      cursor: cursorText,
      aid: 8662,
      compliance_status: 0,
      business_param: { book_id: sid, need_count: true, req_type: 0, insert_comment_ids: [] },
    }, 4);
    const parsed = parseListPayload(payload, parseComment);
    return { success: true, series_id: sid, episode_id: videoId || null, items: parsed.items, nextCursor: parsed.nextCursor, hasMore: parsed.hasMore, total: parsed.total };
  })();
  pending.set(cacheKey, task);
  try {
    const result = await task;
    cache.set(cacheKey, { expires: Date.now() + CACHE_TTL_MS, data: result });
    if (cache.size > 64) cache.delete(cache.keys().next().value);
    return result;
  } finally {
    pending.delete(cacheKey);
  }
}

async function fetchReplyPage({ seriesId, vid = '', commentId, cursor = '', limit = 20 }) {
  const sid = String(seriesId || '').trim();
  const videoId = String(vid || '').trim();
  const cid = String(commentId || '').trim();
  if (!/^\d{6,30}$/.test(sid)) throw Object.assign(new Error('剧集编号无效'), { status: 400 });
  if (!/^\d{5,30}$/.test(cid)) throw Object.assign(new Error('评论编号无效'), { status: 400 });
  const count = Math.max(1, Math.min(50, Number(limit) || 20));
  const cursorText = typeof cursor === 'string' ? cursor.slice(0, 4096) : '';
  const cacheKey = `r:${sid}:${videoId}:${cid}:${cursorText}:${count}`;
  if (cache.get(cacheKey)?.expires > Date.now()) return cache.get(cacheKey).data;
  if (pending.has(cacheKey)) return pending.get(cacheKey);
  const task = (async () => {
    const payload = await requestCommentApi(`/novel/commentapi/reply/list/${encodeURIComponent(cid)}/v1/`, {
      comment_source: 504,
      server_channel: 18,
      group_id: videoId || sid,
      group_type: 30,
      comment_type: 4,
      sort: 1,
      count,
      cursor: cursorText,
      aid: 8662,
      compliance_status: 0,
      business_param: {
        book_id: sid,
        reply_to_comment_id: cid,
        need_count: true,
        req_type: 0,
        insert_comment_ids: [],
      },
    }, 504);
    const parsed = parseListPayload(payload, parseReply);
    return { success: true, series_id: sid, episode_id: videoId || null, comment_id: cid, items: parsed.items, nextCursor: parsed.nextCursor, hasMore: parsed.hasMore, total: parsed.total };
  })();
  pending.set(cacheKey, task);
  try {
    const result = await task;
    cache.set(cacheKey, { expires: Date.now() + CACHE_TTL_MS, data: result });
    if (cache.size > 64) cache.delete(cache.keys().next().value);
    return result;
  } finally {
    pending.delete(cacheKey);
  }
}

function clearCommentCache() { cache.clear(); }

module.exports = { fetchCommentPage, fetchReplyPage, parseComment, parseReply, parseCommentImages, parseListPayload, clearCommentCache };
