// SPDX-License-Identifier: GPL-3.0-only
'use strict';

/**
 * 在线观看设备（内存态）：记录客户端串号、设备名、当前播放内容与最近上报时间，不落盘。
 */
const trafficMeter = require('./trafficMeter');

const TTL_MS = 15000;
const MAX_VIEWERS = 500;
const viewers = new Map();

function normalizeDeviceId(value) {
  const id = String(value || '').trim();
  return /^[A-Za-z0-9_-]{8,64}$/.test(id) ? id : '';
}

function decodeText(value, max = 80) {
  const raw = String(value || '').trim();
  if (!raw) return '';
  try {
    return decodeURIComponent(raw).replace(/[\u0000-\u001f]/g, '').slice(0, max);
  } catch {
    return raw.replace(/[\u0000-\u001f]/g, '').slice(0, max);
  }
}

function prune(now = Date.now()) {
  for (const [id, entry] of viewers) {
    if (!entry || now - (entry.updated_at || 0) > TTL_MS) viewers.delete(id);
  }
  if (viewers.size > MAX_VIEWERS) {
    const sorted = [...viewers.entries()].sort((a, b) => (b[1].updated_at || 0) - (a[1].updated_at || 0));
    for (const [id] of sorted.slice(MAX_VIEWERS)) viewers.delete(id);
  }
}

function report(input = {}) {
  const deviceId = normalizeDeviceId(input.deviceId);
  if (!deviceId) return false;
  const now = Date.now();
  let entry = viewers.get(deviceId);
  if (!entry) {
    entry = {
      device_id: deviceId,
      first_seen: now,
      platform: '',
      device_name: '',
      user_nickname: '',
      user_agent: '',
      series_id: '',
      series_title: '',
      episode_index: 0,
      episode_count: 0,
      playing: false,
    };
  }
  entry.updated_at = now;
  if (input.platform !== undefined) entry.platform = decodeText(input.platform, 24) || entry.platform;
  if (input.deviceName !== undefined) entry.device_name = decodeText(input.deviceName, 80) || entry.device_name;
  if (input.userNickname !== undefined) entry.user_nickname = decodeText(input.userNickname, 40) || entry.user_nickname;
  if (input.userAgent !== undefined) entry.user_agent = decodeText(input.userAgent, 200) || entry.user_agent;
  if (input.seriesId !== undefined) {
    entry.series_id = decodeText(input.seriesId, 64);
    entry.series_title = decodeText(input.seriesTitle, 120);
    const ep = Math.floor(Number(input.episodeIndex) || 0);
    entry.episode_index = ep > 0 ? ep : 0;
    const total = Math.floor(Number(input.episodeCount) || 0);
    entry.episode_count = total > 0 ? total : 0;
    entry.playing = input.playing === true;
  } else if (input.playing !== undefined) {
    entry.playing = input.playing === true;
  }
  viewers.set(deviceId, entry);
  prune(now);
  return true;
}

function touch(req) {
  const deviceId = trafficMeter.clientIdFromRequest(req);
  if (!deviceId) return;
  const platform = decodeText(req.headers?.['x-client-type'], 24);
  const deviceName = decodeText(req.headers?.['x-device-name'], 80);
  const userNickname = decodeText(req.headers?.['x-user-nickname'], 40);
  const userAgent = decodeText(req.headers?.['user-agent'], 200);
  report({ deviceId, platform, deviceName, ...(userNickname ? { userNickname } : {}), userAgent });
}

function offline(deviceId) {
  const id = normalizeDeviceId(deviceId);
  if (id) viewers.delete(id);
}

function list(currentDeviceId = '') {
  prune();
  const selfId = normalizeDeviceId(currentDeviceId);
  return [...viewers.values()]
    .sort((a, b) => (b.updated_at || 0) - (a.updated_at || 0))
    .map(entry => {
      const traffic = trafficMeter.snapshot(entry.device_id);
      return {
        device_id: entry.device_id,
        device_name: entry.device_name || '',
        platform: entry.platform || '',
        user_nickname: entry.user_nickname || '',
        series_id: entry.series_id || '',
        series_title: entry.series_title || '',
        episode_index: entry.episode_index || 0,
        episode_count: entry.episode_count || 0,
        playing: Boolean(entry.playing),
        updated_at: entry.updated_at || 0,
        first_seen: entry.first_seen || 0,
        upload_bps: traffic.rx_bps,
        download_bps: traffic.tx_bps,
        upload_total: traffic.rx_total,
        download_total: traffic.tx_total,
        total_bytes: traffic.total_bytes,
        current: selfId ? entry.device_id === selfId : false,
      };
    });
}

module.exports = { TTL_MS, report, touch, offline, list };
