const { test } = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const os = require('node:os');
const path = require('node:path');

const dataDir = fs.mkdtempSync(path.join(os.tmpdir(), 'hongguo-prefs-test-'));
process.env.HONGGUO_DATA_DIR = dataDir;
const store = require('../../src/server/services/storeService');

test('videoQuality preference accepts supported values and rejects invalid ones', async () => {
  const updated = await store.updatePreferences({ videoQuality: '720p' });
  assert.equal(updated.videoQuality, '720p');
  assert.equal(store.getPreferences().videoQuality, '720p');
  assert.throws(() => store.updatePreferences({ videoQuality: '4k-bad' }), /无效的播放器设置/);
});

test('resetLocalData clears local history, favorites, search history and preferences', async () => {
  await store.updateProgress({ series_id: '123456', series_title: '测试剧', episode_index: 1, position_sec: 10, duration_sec: 100 });
  await store.toggleFavorite({ series_id: '123456', series_title: '测试剧' });
  await store.updateSearchHistory('add', '测试');
  await store.updatePreferences({ videoQuality: '1080p' });
  assert.equal(store.getHistory().length, 1);
  assert.equal(store.getFavorites().length, 1);
  assert.equal(store.getSearchHistory().length, 1);
  await store.resetLocalData();
  assert.deepEqual(store.getHistory(), []);
  assert.deepEqual(store.getFavorites(), []);
  assert.deepEqual(store.getSearchHistory(), []);
  assert.deepEqual(store.getPreferences(), {});
});
