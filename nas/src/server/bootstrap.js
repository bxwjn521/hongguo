// SPDX-License-Identifier: GPL-3.0-only
'use strict';

/**
 * 应用启动守护进程：
 * - 拉起实际服务端子进程
 * - 在线更新后子进程以退出码 75 退出时，直接用新代码重新拉起，无需重装容器
 * - 新版本启动失败时自动从 /data/app-update/backup 回滚到旧版本并重新拉起
 * - 服务成功监听且通过初始健康检查后，清除 pending 标记并写入更新成功状态
 */
const path = require('node:path');
const { spawn } = require('node:child_process');
const updater = require('./native/app-updater');

const PORT = Number(process.env.PORT) || 8899;
const HEALTH_URL = `http://127.0.0.1:${PORT}/api/system/version`;
let child = null;
let stopping = false;

async function probeHealth() {
  try {
    const response = await fetch(HEALTH_URL, { signal: AbortSignal.timeout(2000) });
    return response.ok;
  } catch {
    return false;
  }
}

function startServer() {
  const startedAt = Date.now();
  const current = spawn(process.execPath, [path.join(__dirname, 'index.js')], {
    cwd: updater.APP_ROOT,
    env: process.env,
    stdio: 'inherit',
  });
  child = current;
  let healthyTimer = null;
  let checking = false;
  let confirmed = false;

  const checkTimer = setInterval(async () => {
    if (confirmed || checking || child !== current) return;
    checking = true;
    try {
      const ok = await probeHealth();
      if (!ok || child !== current) return;
      // 连续两次健康检查通过后再确认升级成功，避免刚启动就崩溃的假健康
      if (!current._firstHealthy) {
        current._firstHealthy = true;
        return;
      }
      confirmed = true;
      try { updater.markHealthyIfPending(); } catch {}
      clearInterval(checkTimer);
    } finally {
      checking = false;
    }
  }, 1000);
  if (checkTimer.unref) checkTimer.unref();

  current.on('exit', (code, signal) => {
    clearInterval(checkTimer);
    if (child !== current) return;
    child = null;
    if (stopping) {
      process.exit(typeof code === 'number' ? code : 0);
      return;
    }
    if (code === updater.EXIT_FOR_RESTART) {
      console.log(`[Bootstrap] 检测到在线更新重启请求，正在以新版本重启...`);
      startServer();
      return;
    }
    const pending = updater.readPending();
    if (pending && Date.now() - startedAt < 30000) {
      console.error(`[Bootstrap] 新版本启动失败（code=${code ?? 'null'}, signal=${signal || 'none'}），开始自动回滚...`);
      try {
        updater.rollbackFromPending(pending);
        updater.writeStatus({
          state: 'failed',
          active: false,
          progress: 0,
          message: '新版本启动失败，已自动回滚到旧版本',
          error: `新版本启动失败（退出码 ${code ?? 'signal'}），已自动回滚到旧版本`,
          finished_at: Date.now(),
        });
      } catch (error) {
        console.error('[Bootstrap] 自动回滚失败:', error?.message || error);
      }
      startServer();
      return;
    }
    process.exit(typeof code === 'number' ? code : 1);
  });
}

process.on('SIGTERM', () => {
  stopping = true;
  if (child) child.kill('SIGTERM');
  else process.exit(0);
});
process.on('SIGINT', () => {
  stopping = true;
  if (child) child.kill('SIGINT');
  else process.exit(0);
});

startServer();
