// SPDX-License-Identifier: GPL-3.0-only
'use strict';

/**
 * 按客户端设备串码统计服务端近期收发流量速度（滑动 2 秒窗口）。
 * - rx（服务端收到 = 客户端上行）与 tx（服务端发出 = 客户端下行）分别统计；
 * - 内存中仅保留近期样本，进程重启自动清零。
 */
const WINDOW_MS = 2000;
const MAX_CLIENTS = 200;
const samples = new Map();
const totals = new Map();
let totalsFile = '';
let persistTimer = null;

function normalizeClientId(value) {
  const id = String(value || '').trim();
  return /^[A-Za-z0-9_-]{8,64}$/.test(id) ? id : '';
}

function clientIdFromRequest(req) {
  const cookie = String(req?.headers?.cookie || '');
  const match = /(?:^|;\s*)hongguo_device_id=([^;]+)/.exec(cookie);
  if (match) {
    try {
      const id = normalizeClientId(decodeURIComponent(match[1]));
      if (id) return id;
    } catch {}
  }
  const header = normalizeClientId(req?.headers?.['x-device-id']);
  if (header) return header;
  return normalizeClientId(req?.query?.client);
}

function prune(list, now) {
  const cutoff = now - WINDOW_MS;
  while (list.length && list[0].t < cutoff) list.shift();
}

function record(clientId, rx = 0, tx = 0) {
  const key = normalizeClientId(clientId);
  if (!key) return;
  const rxBytes = Math.max(0, Math.floor(Number(rx) || 0));
  const txBytes = Math.max(0, Math.floor(Number(tx) || 0));
  if (!rxBytes && !txBytes) return;
  let total = totals.get(key);
  if (!total) {
    total = { rx: 0, tx: 0 };
    totals.set(key, total);
  }
  total.rx += rxBytes;
  total.tx += txBytes;
  schedulePersist();
  const now = Date.now();
  let list = samples.get(key);
  if (!list) {
    list = [];
    samples.set(key, list);
  }
  const last = list[list.length - 1];
  if (last && now - last.t < 100) {
    last.rx += rxBytes;
    last.tx += txBytes;
    last.t = now;
  } else {
    list.push({ t: now, rx: rxBytes, tx: txBytes });
  }
  prune(list, now);
  if (!list.length) samples.delete(key);
  if (samples.size > MAX_CLIENTS) {
    for (const [id, entries] of samples) {
      prune(entries, now);
      if (!entries.length) samples.delete(id);
      if (samples.size <= MAX_CLIENTS) break;
    }
  }
}

function totalsFor(clientId) {
  const key = normalizeClientId(clientId);
  if (!key) return { rx_total: 0, tx_total: 0, total_bytes: 0 };
  const total = totals.get(key) || { rx: 0, tx: 0 };
  return { rx_total: Math.max(0, total.rx || 0), tx_total: Math.max(0, total.tx || 0), total_bytes: Math.max(0, (total.rx || 0) + (total.tx || 0)) };
}

function snapshot(clientId) {
  const key = normalizeClientId(clientId);
  if (!key) return { rx_bps: 0, tx_bps: 0, rx_total: 0, tx_total: 0, total_bytes: 0 };
  const total = totalsFor(key);
  const list = samples.get(key);
  if (!list || !list.length) return { rx_bps: 0, tx_bps: 0, ...total };
  const now = Date.now();
  prune(list, now);
  if (!list.length) {
    samples.delete(key);
    return { rx_bps: 0, tx_bps: 0, ...total };
  }
  let rx = 0;
  let tx = 0;
  for (const item of list) {
    rx += item.rx;
    tx += item.tx;
  }
  const seconds = WINDOW_MS / 1000;
  return {
    rx_bps: Math.round(rx / seconds),
    tx_bps: Math.round(tx / seconds),
    ...total,
  };
}

function resetTotals(clientId) {
  const key = normalizeClientId(clientId);
  if (!key) return { rx_total: 0, tx_total: 0, total_bytes: 0 };
  totals.set(key, { rx: 0, tx: 0 });
  // 只重置该客户端累计总流量（不影响当前实时速度），并立即落盘避免重启后回滚
  if (totalsFile) {
    if (persistTimer) { clearTimeout(persistTimer); persistTimer = null; }
    persistTotals();
  } else {
    schedulePersist();
  }
  return { rx_total: 0, tx_total: 0, total_bytes: 0 };
}

function setPersistFile(file) {
  totalsFile = file ? String(file) : '';
  if (!totalsFile) return;
  try {
    const fs = require('node:fs');
    if (fs.existsSync(totalsFile)) {
      const parsed = JSON.parse(fs.readFileSync(totalsFile, 'utf8'));
      for (const [id, value] of Object.entries(parsed || {})) {
        const key = normalizeClientId(id);
        if (!key || !value || typeof value !== 'object') continue;
        totals.set(key, {
          rx: Math.max(0, Math.floor(Number(value.rx) || 0)),
          tx: Math.max(0, Math.floor(Number(value.tx) || 0)),
        });
      }
    }
  } catch {}
}

function persistTotals() {
  if (!totalsFile) return;
  try {
    const fs = require('node:fs');
    const path = require('node:path');
    const payload = {};
    for (const [id, value] of totals) payload[id] = { rx: value.rx || 0, tx: value.tx || 0 };
    fs.mkdirSync(path.dirname(totalsFile), { recursive: true });
    const temp = `${totalsFile}.${process.pid}.tmp`;
    fs.writeFileSync(temp, JSON.stringify(payload), { mode: 0o600 });
    fs.renameSync(temp, totalsFile);
  } catch {}
}

function schedulePersist() {
  if (!totalsFile || persistTimer) return;
  persistTimer = setTimeout(() => {
    persistTimer = null;
    persistTotals();
  }, 1000);
  persistTimer.unref?.();
}

function resetForTest() {
  samples.clear();
  totals.clear();
  if (persistTimer) { clearTimeout(persistTimer); persistTimer = null; }
  totalsFile = '';
}

module.exports = {
  WINDOW_MS,
  normalizeClientId,
  clientIdFromRequest,
  record,
  snapshot,
  resetTotals,
  totalsFor,
  setPersistFile,
  resetForTest,
};
