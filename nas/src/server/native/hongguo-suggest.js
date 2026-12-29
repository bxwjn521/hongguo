// 搜索联想：调用官方网页建议接口，给遥控器输入提供选词候选。
const axios = require('axios');

const SUGGEST_ENDPOINT = 'https://hongguoduanju.com/incent_resource/suggestion';
const APP_ID = '8662';
const MAX_RESULTS = 8;
const MAX_KEYWORD_LENGTH = 80;
const CACHE_TTL_MS = 5 * 60 * 1000;
const CACHE_MAX_ITEMS = 200;
const REQUEST_TIMEOUT_MS = 5000;
const REQUEST_UA = 'Mozilla/5.0 (Linux; Android 12; TV) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36';

const webId = require('node:crypto').randomUUID();
const cache = new Map();

function cleanKeyword(value) {
  return String(value || '').trim();
}

function parseSuggestList(payload) {
  const list = Array.isArray(payload?.suggest_list) ? payload.suggest_list : [];
  const results = [];
  const seen = new Set();
  for (const item of list) {
    if (results.length >= MAX_RESULTS) break;
    const displayWords = Array.isArray(item?.display_words) ? item.display_words : [];
    const raw = String(item?.name || displayWords[0] || '').replace(/<[^>]*>/g, '').trim();
    if (!raw || raw.length > MAX_KEYWORD_LENGTH) continue;
    if (seen.has(raw)) continue;
    seen.add(raw);
    results.push(raw);
  }
  return results;
}

async function suggestHongguo(keyword) {
  const clean = cleanKeyword(keyword);
  if (!clean) return { success: true, results: [] };
  if (clean.length > MAX_KEYWORD_LENGTH) {
    throw Object.assign(new Error('搜索词需为 1 至 80 字的文本'), { status: 400 });
  }
  const cached = cache.get(clean);
  if (cached && cached.expires > Date.now()) {
    return { success: true, results: [...cached.results] };
  }
  let response;
  try {
    response = await axios({
      method: 'GET',
      url: SUGGEST_ENDPOINT,
      params: { app_id: APP_ID, web_id: webId, query: clean, count: MAX_RESULTS },
      headers: { 'User-Agent': REQUEST_UA, Accept: 'application/json, text/plain, */*' },
      timeout: REQUEST_TIMEOUT_MS,
      responseType: 'text',
      transformResponse: [(data) => data],
      maxContentLength: 1024 * 1024,
      maxBodyLength: 1024 * 1024,
      validateStatus: () => true,
    });
  } catch (error) {
    const timeout = error?.code === 'ECONNABORTED' || error?.code === 'ETIMEDOUT' || error?.name === 'AbortError';
    throw Object.assign(new Error(timeout ? '搜索联想请求超时' : '搜索联想暂不可用'), {
      code: timeout ? 'ETIMEDOUT' : 'SUGGEST_NETWORK',
      status: 502,
    });
  }
  if (response.status !== 200 || typeof response.data !== 'string' || !response.data.trim()) {
    throw Object.assign(new Error('搜索联想暂不可用'), { code: 'SUGGEST_EMPTY', status: 502 });
  }
  let payload;
  try {
    payload = JSON.parse(response.data);
  } catch (_) {
    throw Object.assign(new Error('搜索联想返回格式异常'), { code: 'SUGGEST_SCHEMA', status: 502 });
  }
  const results = parseSuggestList(payload);
  cache.set(clean, { expires: Date.now() + CACHE_TTL_MS, results });
  if (cache.size > CACHE_MAX_ITEMS) {
    for (const key of cache.keys()) {
      cache.delete(key);
      if (cache.size <= CACHE_MAX_ITEMS) break;
    }
  }
  return { success: true, results };
}

module.exports = { suggestHongguo, parseSuggestList };
