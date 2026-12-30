const fs = require('node:fs');
const os = require('node:os');
const path = require('node:path');

process.env.HONGGUO_PUBLIC_ACCESS = '1';
process.env.NODE_ENV = 'test';
const TMP_ROOT = fs.existsSync('/vol1/docker/tmp/opencode') ? '/vol1/docker/tmp/opencode' : os.tmpdir();
const DATA_DIR = fs.mkdtempSync(path.join(TMP_ROOT, 'hongguo-cross-progress-'));
process.env.HONGGUO_DATA_DIR = DATA_DIR;

const { test, after } = require('node:test');
const assert = require('node:assert/strict');
const accountService = require('../../src/server/services/accountService');
const dramaService = require('../../src/server/services/dramaService');
const { startServer } = require('../../src/server');

after(() => fs.rmSync(DATA_DIR, { recursive: true, force: true }));

function episodes(count) {
  return Array.from({ length: count }, (_, index) => ({
    vid_index: index + 1,
    vid: String(1000000000000000000n + BigInt(index + 1)),
    title: `第${index + 1}集`,
  }));
}

test('登录账号打开剧集时，云端历史更新的进度会覆盖 NAS 本地旧进度', async t => {
  const token = 'a'.repeat(40);
  const accountId = 'acct-detail-merge';
  const seriesId = '1234567890123456789';
  const eps = episodes(60);
  const originalGetAccountId = accountService.getAccountId;
  const originalGetAccountService = accountService.getAccountService;
  const originalGetSeriesDetail = dramaService.getSeriesDetail;
  const historyCalls = [];
  accountService.getAccountId = value => (value === token ? accountId : '');
  accountService.getAccountService = value => {
    assert.equal(value, token);
    return {
      history: async options => {
        historyCalls.push(options);
        return {
          success: true,
          results: [{
            series_id: seriesId,
            series_title: '测试短剧',
            vid_index: 50,
            episode_id: eps[49].vid,
            currentTime: 12.5,
            duration: 60,
            updatedAt: 5000,
            total: 60,
          }],
        };
      },
    };
  };
  dramaService.getSeriesDetail = async id => ({
    series_id: id,
    series_title: '测试短剧',
    cover: '',
    episodes: eps,
    total: eps.length,
  });
  const { server, port } = await startServer(0);
  t.after(async () => {
    accountService.getAccountId = originalGetAccountId;
    accountService.getAccountService = originalGetAccountService;
    dramaService.getSeriesDetail = originalGetSeriesDetail;
    await new Promise(resolve => server.close(resolve));
  });
  const base = `http://127.0.0.1:${port}`;

  const detailRes = await fetch(`${base}/api/series/${seriesId}`, {
    headers: { Authorization: `Bearer ${token}` },
  });
  assert.equal(detailRes.status, 200);
  const detail = await detailRes.json();
  assert.equal(detail.saved_progress.episode_index, 50);
  assert.equal(detail.saved_progress.position_sec, 12.5);
  assert.equal(historyCalls.length, 1);
  assert.equal(historyCalls[0].refresh, true);

  // 本机保存了更新的进度（第 3 集）后，应优先使用较新的本地记录而不是旧云端记录
  const progressRes = await fetch(`${base}/api/progress`, {
    method: 'POST',
    headers: { Authorization: `Bearer ${token}`, 'Content-Type': 'application/json' },
    body: JSON.stringify({
      series_id: seriesId,
      series_title: '测试短剧',
      episode_index: 3,
      vid: eps[2].vid,
      position_sec: 5,
      duration_sec: 60,
      episode_count: 60,
      cloud_synced: true,
    }),
  });
  assert.equal(progressRes.status, 200);
  const afterDetail = await (await fetch(`${base}/api/series/${seriesId}`, {
    headers: { Authorization: `Bearer ${token}` },
  })).json();
  assert.equal(afterDetail.saved_progress.episode_index, 3);
  assert.equal(afterDetail.saved_progress.position_sec, 5);
});

test('TV/网页端 /api/progress 保存进度后异步上报云端账号历史，同集节流、换集立即上报', async t => {
  const token = 'b'.repeat(40);
  const accountId = 'acct-progress-upload';
  const seriesId = '2234567890123456789';
  const eps = episodes(60);
  const originalGetAccountId = accountService.getAccountId;
  const originalGetAccountService = accountService.getAccountService;
  const reportCalls = [];
  accountService.getAccountId = value => (value === token ? accountId : '');
  accountService.getAccountService = value => {
    assert.equal(value, token);
    return {
      status: async () => ({ signedIn: true, account: { id: accountId }, progress: { syncId: 'sync-1' } }),
      setProgressSync: () => ({ progress: { syncId: 'sync-1' } }),
      reportProgress: async (syncId, series, index, position, duration) => {
        await new Promise(resolve => setTimeout(resolve, 15));
        reportCalls.push({ syncId, series, index, position, duration });
        return { progress: { index } };
      },
    };
  };
  const { server, port } = await startServer(0);
  t.after(async () => {
    accountService.getAccountId = originalGetAccountId;
    accountService.getAccountService = originalGetAccountService;
    await new Promise(resolve => server.close(resolve));
  });
  const base = `http://127.0.0.1:${port}`;
  const postProgress = (index, position) => fetch(`${base}/api/progress`, {
    method: 'POST',
    headers: { Authorization: `Bearer ${token}`, 'Content-Type': 'application/json' },
    body: JSON.stringify({
      series_id: seriesId,
      series_title: '测试短剧',
      episode_index: index,
      vid: eps[index - 1].vid,
      position_sec: position,
      duration_sec: 60,
      episode_count: 60,
    }),
  });
  const waitFor = async (count, timeoutMs = 1500) => {
    const started = Date.now();
    while (reportCalls.length < count && Date.now() - started < timeoutMs) {
      await new Promise(resolve => setTimeout(resolve, 10));
    }
  };

  assert.equal((await postProgress(50, 10)).status, 200);
  await waitFor(1);
  assert.equal(reportCalls.length, 1);
  assert.equal(reportCalls[0].syncId, 'sync-1');
  assert.equal(reportCalls[0].index, 50);
  assert.equal(reportCalls[0].position, 10);
  assert.equal(reportCalls[0].duration, 60);
  assert.equal(reportCalls[0].series.series_id, seriesId);
  assert.equal(reportCalls[0].series.episodes.length, 60);
  assert.equal(reportCalls[0].series.episodes[49].vid, eps[49].vid);

  await new Promise(resolve => setTimeout(resolve, 30));
  assert.equal((await postProgress(50, 12)).status, 200);
  await new Promise(resolve => setTimeout(resolve, 60));
  assert.equal(reportCalls.length, 1, '同一集 12 秒内不应重复上报云端');

  assert.equal((await postProgress(51, 1)).status, 200);
  await waitFor(2);
  assert.equal(reportCalls.length, 2, '切换到新一集应立即上报云端');
  assert.equal(reportCalls[1].index, 51);
  assert.equal(reportCalls[1].series.episodes[50].vid, eps[50].vid);

  await new Promise(resolve => setTimeout(resolve, 30));
  assert.equal((await postProgress(51, 2)).status, 200);
  await new Promise(resolve => setTimeout(resolve, 60));
  assert.equal(reportCalls.length, 2, '换集后的同集后续保存仍按节流处理');
});
