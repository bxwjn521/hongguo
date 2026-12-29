// 官方海报角标提取：新剧 / 爆剧 / 红果首发等由接口 tag_info 下发
function cleanText(value) {
  return String(value || '')
    .replace(/<[^>]*>/g, '')
    .replace(/&amp;/g, '&').replace(/&lt;/g, '<').replace(/&gt;/g, '>')
    .replace(/&quot;/g, '"').replace(/&#39;/g, "'")
    .replace(/\s+/g, ' ').trim();
}

function maybeJson(value) {
  if (typeof value !== 'string') return value;
  const text = value.trim();
  if (!text || (text[0] !== '{' && text[0] !== '[')) return value;
  try { return JSON.parse(text); } catch (_) { return null; }
}

function normalizeBadgeColor(color) {
  if (typeof color !== 'string') return '';
  const value = color.trim();
  // 榜单接口会下发 8 位 #RRGGBBAA（如 #00AE8314，alpha 仅 8%），直接作为 CSS 背景几乎透明；
  // 统一取不透明的 #RRGGBB，保证角标清晰可见。
  if (/^#[0-9a-fA-F]{8}$/.test(value)) return value.slice(0, 7).toLowerCase();
  if (/^#[0-9a-fA-F]{6}$/.test(value)) return value.toLowerCase();
  if (/^#[0-9a-fA-F]{3}$/.test(value)) return value.toLowerCase();
  return '';
}

function firstColor(tag) {
  const colors = [
    ...(Array.isArray(tag?.bg_color) ? tag.bg_color : []),
    ...(Array.isArray(tag?.dark_bg_color) ? tag.dark_bg_color : []),
  ];
  for (const color of colors) {
    const normalized = normalizeBadgeColor(color);
    if (normalized) return normalized;
  }
  return '';
}

function extractOfficialBadge(video) {
  if (!video || typeof video !== 'object') return null;
  const candidates = [];
  const add = tag => {
    if (!tag || typeof tag !== 'object') return;
    const text = cleanText(tag.text || tag.content || '');
    if (!text || text.length > 16 || /^\d+$/.test(text)) return;
    candidates.push({ text, color: firstColor(tag) });
  };
  add(video.tag_info);
  add(video.video_detail?.tag_info);
  for (const item of Array.isArray(video.cover_tag_info_list) ? video.cover_tag_info_list : []) add(item);
  for (const item of Array.isArray(video.video_detail?.cover_tag_info_list) ? video.video_detail.cover_tag_info_list : []) add(item);
  const reason = maybeJson(video.recommend_reason_list) || maybeJson(video.video_detail?.recommend_reason_list);
  if (reason && typeof reason === 'object') {
    if (Array.isArray(reason)) {
      for (const item of reason) add(item?.tag_info || item);
    } else {
      add(reason.tag_info);
    }
  }
  return candidates[0] || null;
}

module.exports = { extractOfficialBadge };
