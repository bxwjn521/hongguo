const { test } = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const vm = require('node:vm');
function client(fetch, overrides = {}) {
  let state;
  const mounted = [];
  vm.runInNewContext(fs.readFileSync(require.resolve('../../src/client/js/app.js'), 'utf8'), {
    Vue: { ref: value => ({ value }), computed: fn => ({ get value() { return fn(); } }),
      nextTick: async fn => { if (fn) fn(); }, watch() {}, onMounted(fn) { mounted.push(fn); }, onUnmounted() {},
      createApp: options => ({ mount() { state = options.setup(); } }) },
    navigator: { userAgent: '' }, document: { documentElement: { classList: { add() {} } } },
    fetch, console, setTimeout: () => 1, clearTimeout() {}, setInterval: () => 1, clearInterval() {}, window: { addEventListener() {}, removeEventListener() {} }, ...overrides
  });
  state.mountForTest = () => mounted.forEach(fn => fn());
  return state;
}
const response = data => ({ ok: true, json: async () => data });

test('late catalog responses cannot replace the active tab; search pagination keeps keyword', async () => {
  const requests = [];
  const state = client(url => url === '/api/search-history' ? Promise.resolve(response([])) : new Promise(resolve => requests.push({ url, resolve })));
  const first = state.loadCatalog();
  state.switchTab('history');
  requests[1].resolve(response([{ series_id: '2' }]));
  await new Promise(resolve => setImmediate(resolve));
  requests[0].resolve(response({ results: [{ series_id: '1' }] }));
  await first;
  assert.equal(state.currentDramas.value[0].series_id, '2');
  state.searchKeyword.value = '离婚';
  const search = state.handleSearch();
  requests[2].resolve(response({ results: [], hasMore: true }));
  await search;
  state.changePage(1);
  assert.match(requests[3].url, /keyword=.*&page=2$/);
  requests[3].resolve(response({ results: [], hasMore: false }));
});

module.exports = { client, response };

test('search from saved lists enters search mode and loads more on scroll independent of draft input', async () => {
  for (const tab of ['history']) {
    const requests = [];
    const page1 = Array.from({ length: 18 }, (_, i) => ({ series_id: `p1-${i + 1}` }));
    const page2 = [{ series_id: 'p2-1' }, { series_id: 'p2-2' }];
    const state = client(async url => {
      requests.push(url);
      if (url.startsWith('/api/search')) {
        return response(url.includes('page=2')
          ? { results: page2, hasMore: false }
          : { results: page1, hasMore: true });
      }
      return response([]);
    });
    state.switchTab(tab);
    state.searchKeyword.value = '离婚';
    await state.handleSearch();
    assert.equal(state.currentTab.value, 'search');
    assert.equal(state.currentDramas.value.length, 18);
    assert.equal(state.hasMore.value, true);
    assert.equal(requests.filter(u => u.startsWith('/api/search?')).at(-1), '/api/search?keyword=%E7%A6%BB%E5%A9%9A&page=1');
    state.searchKeyword.value = '';
    await state.loadMoreCatalog();
    assert.equal(requests.filter(u => u.startsWith('/api/search?')).at(-1), '/api/search?keyword=%E7%A6%BB%E5%A9%9A&page=2');
    assert.equal(state.currentDramas.value.length, 20);
    assert.equal(state.hasMore.value, false);
    state.switchTab(tab);
    assert.equal(state.currentPage.value, 1);
    assert.equal(requests.at(-1), `/api/${tab}`);
  }
});

test('switching series and episodes resets progress and canplay preserves a user pause', async () => {
  const saved = [];
  const series = id => ({ series_id: id, episodes: [{ vid: `${id}1`, vid_index: 1 }, { vid: `${id}2`, vid_index: 2 }] });
  const state = client(async (url, options) => {
    if (url === '/api/progress') { saved.push(JSON.parse(options.body)); return response({}); }
    return response(series(url.split('/').pop()));
  });
  await state.openTheater({ series_id: '1' });
  let plays = 0;
  const video = { duration: 100, currentTime: 42, buffered: { length: 0 }, paused: true,
    pause() {}, play() { plays++; return Promise.resolve(); } };
  state.videoEl.value = video;
  state.onLoadedMetadata();
  state.onTimeUpdate();
  state.switchEpisode({ vid_index: 2 });
  assert.equal(saved[0].episode_index, 1);
  assert.equal(saved[0].position_sec, 42);
  state.onPause(); // metadata is not ready for the new episode
  assert.equal(saved.length, 1);
  assert.equal(state.duration.value, 0);
  const before = plays;
  state.onCanPlay();
  assert.equal(plays, before);
  await state.openTheater({ series_id: '2' });
  assert.equal(state.currentTime.value, 0);
  assert.equal(saved.length, 1);
});

test('a pending drama detail cannot reopen theater after navigating away', async () => {
  let resolveDetail;
  const state = client(url => url.startsWith('/api/series/')
    ? new Promise(resolve => { resolveDetail = resolve; }) : Promise.resolve(response([])));
  const opening = state.openTheater({ series_id: '1' });
  state.switchTab('history');
  resolveDetail(response({ series_id: '1', episodes: [{ vid: '1', vid_index: 1 }] }));
  await opening;
  assert.equal(state.viewMode.value, 'catalog');
});

test('favoriting a long series sends account favorite payload without its full episode list', async () => {
  let body;
  let requestedUrl = '';
  const state = client(async (url, options) => {
    requestedUrl = String(url);
    body = JSON.parse(options.body);
    return response({ is_favorite: true });
  });
  state.account.value = { id: '10001', nickname: '测试账号' };
  state.accountToken.value = 'a'.repeat(40);
  state.activeSeries.value = { series_id: '123', total: 1000, episodes: Array(1000).fill({ title: 'x'.repeat(1000) }) };
  await state.toggleFavCurrent();
  assert.equal(requestedUrl, '/api/account/favorites/toggle');
  assert.deepEqual(body, { seriesId: '123', favorite: true });
  assert.ok(JSON.stringify(body).length < 1024);
});

test('fullscreen Escape preserves theater and select keys do not switch episodes', () => {
  const listeners = {};
  let exits = 0;
  const doc = { documentElement: { classList: { add() {} } }, fullscreenElement: {}, exitFullscreen: async () => { exits++; } };
  const state = client(async () => response([]), { document: doc, window: { addEventListener: (name, fn) => { listeners[name] = fn; } } });
  state.mountForTest(); state.viewMode.value = 'theater';
  listeners.keydown({ target: { tagName: 'DIV' }, code: 'Escape', key: 'Escape' });
  assert.equal(exits, 1); assert.equal(state.viewMode.value, 'theater');
  state.activeEpisodeIndex.value = 1;
  state.activeEpisodes.value = [{ vid_index: 1 }, { vid_index: 2 }];
  listeners.keydown({ target: { tagName: 'SELECT' }, code: 'ArrowDown', key: 'ArrowDown' });
  assert.equal(state.activeEpisodeIndex.value, 1);
});

test('volume adjustment clears mute and resume hydrates only recorded watched episodes', async () => {
  const state = client(async () => response({ series_id: '1', episodes: [{ vid: '1', vid_index: 1 }], saved_progress: { watched_indexes: [1, 3], episode_index: 1 } }));
  await state.openTheater({ series_id: '1' });
  assert.equal(state.isEpisodeWatched(1), true); assert.equal(state.isEpisodeWatched(2), false);
  state.videoEl.value = { volume: 0, muted: true };
  state.volume.value = 0.5;
  state.changeVolume();
  assert.equal(state.videoEl.value.muted, false);
  assert.equal(state.isMuted.value, false);
  assert.equal(state.isBuffering.value, true);
});

test('scrubbing clamps positions and ignores playback time updates while dragging', () => {
  const state = client(async () => response([]));
  state.duration.value = 100;
  state.videoEl.value = { currentTime: 10 };
  state.startScrubbing({ target: {} });
  state.seekFromSlider({ target: { value: 150 } });
  assert.equal(state.videoEl.value.currentTime, 100);
  state.videoEl.value.currentTime = 30;
  state.onTimeUpdate();
  assert.equal(state.currentTime.value, 100);
  state.finishScrubbing();
  assert.equal(state.isScrubbing.value, false);
});

test('shortcuts work when focus is on buttons and range inputs, and ignore text inputs', () => {
  const listeners = {};
  let paused = true;
  let blurred = 0;
  let prevented = 0;
  const prevent = () => { prevented++; };
  const blur = () => { blurred++; };
  const video = {
    get paused() { return paused; },
    play: async () => { paused = false; },
    pause: () => { paused = true; },
    currentTime: 20
  };
  const state = client(async () => response([]), { window: { addEventListener: (name, fn) => { listeners[name] = fn; } } });
  state.mountForTest();
  state.viewMode.value = 'theater';
  state.videoEl.value = video;
  state.duration.value = 100;
  state.activeEpisodeIndex.value = 1;
  state.activeEpisodes.value = [{ vid_index: 1 }, { vid_index: 2 }, { vid_index: 3 }];

  // 1. When focus is on a button (e.g. Pause, Fullscreen), Space toggles play and prevents button activation
  listeners.keydown({ target: { tagName: 'BUTTON', blur }, code: 'Space', key: ' ', preventDefault: prevent });
  assert.equal(paused, false);
  assert.equal(prevented, 1);
  assert.equal(blurred, 1);

  // 1.1 Enter in detail page also toggles play/pause (and prevents button activation)
  listeners.keydown({ target: { tagName: 'BUTTON', blur }, code: 'Enter', key: 'Enter', preventDefault: prevent });
  assert.equal(paused, true);
  assert.equal(prevented, 2);
  assert.equal(blurred, 2);

  // 2. ArrowDown / PageDown switches episode even if button is focused
  listeners.keydown({ target: { tagName: 'BUTTON', blur }, code: 'ArrowDown', key: 'ArrowDown', preventDefault: prevent });
  assert.equal(state.activeEpisodeIndex.value, 2);

  listeners.keydown({ target: { tagName: 'BUTTON', blur }, code: 'PageDown', key: 'PageDown', preventDefault: prevent });
  assert.equal(state.activeEpisodeIndex.value, 3);

  // 3. ArrowUp / PageUp switches to previous episode
  listeners.keydown({ target: { tagName: 'BUTTON', blur }, code: 'PageUp', key: 'PageUp', preventDefault: prevent });
  assert.equal(state.activeEpisodeIndex.value, 2);

  listeners.keydown({ target: { tagName: 'BUTTON', blur }, code: 'ArrowUp', key: 'ArrowUp', preventDefault: prevent });
  assert.equal(state.activeEpisodeIndex.value, 1);

  // 4. ArrowRight / ArrowLeft short press seeks +/-10s on keyup
  state.duration.value = 100;
  listeners.keydown({ target: { tagName: 'BUTTON', blur }, code: 'ArrowRight', key: 'ArrowRight', preventDefault: prevent });
  listeners.keyup({ code: 'ArrowRight', key: 'ArrowRight' });
  assert.equal(video.currentTime, 10);

  listeners.keydown({ target: { tagName: 'BUTTON', blur }, code: 'ArrowLeft', key: 'ArrowLeft', preventDefault: prevent });
  listeners.keyup({ code: 'ArrowLeft', key: 'ArrowLeft' });
  assert.equal(video.currentTime, 0);

  // 5. When focus is on a range slider (progress bar), Space toggles play
  listeners.keydown({ target: { tagName: 'INPUT', type: 'range', blur }, code: 'Space', key: ' ', preventDefault: prevent });
  assert.equal(paused, true);

  // 6. Pressing J toggles sidebarOpen
  assert.equal(state.sidebarOpen.value, true);
  listeners.keydown({ target: { tagName: 'BUTTON', blur }, code: 'KeyJ', key: 'j', preventDefault: prevent });
  assert.equal(state.sidebarOpen.value, false);
  listeners.keydown({ target: { tagName: 'BUTTON', blur }, code: 'KeyJ', key: 'J', preventDefault: prevent });
  assert.equal(state.sidebarOpen.value, true);

  // 7. When typing in a text input (e.g. search box), shortcuts are ignored
  listeners.keydown({ target: { tagName: 'INPUT', type: 'text' }, code: 'Space', key: ' ', preventDefault: prevent });
  assert.equal(paused, true); // not toggled
});

test('ArrowRight and ArrowLeft tap seeks 10s, hold enters 3x speed and restores on release', () => {
  const listeners = {};
  const timers = new Map();
  let nextTimer = 0;
  const state = client(async () => response([]), {
    window: {
      addEventListener: (name, fn) => { listeners[name] = fn; },
      removeEventListener() {}
    },
    setTimeout: (fn, ms) => { const id = ++nextTimer; timers.set(id, { fn, ms }); return id; },
    clearTimeout: id => { timers.delete(id); }
  });
  state.mountForTest();
  state.viewMode.value = 'theater';
  const video = { currentTime: 10, paused: false, playbackRate: 1 };
  state.videoEl.value = video;
  state.duration.value = 100;
  state.playbackRate.value = '1.25';
  const holdTimers = () => [...timers.values()].filter(t => t.ms === 300);
  const fireHold = () => {
    for (const [id, timer] of [...timers]) {
      if (timer.ms !== 300) continue;
      timers.delete(id);
      timer.fn();
    }
  };
  const press = key => listeners.keydown({ target: { tagName: 'DIV' }, code: key, key, preventDefault() {} });
  const release = key => listeners.keyup({ code: key, key });

  press('ArrowRight');
  press('ArrowRight'); // 浏览器长按产生的重复 keydown 不应重置计时
  assert.equal(holdTimers().length, 1);
  assert.equal(video.currentTime, 10);
  release('ArrowRight');
  assert.equal(video.currentTime, 20, '短按快进 10 秒');
  assert.equal(video.playbackRate, 1);
  assert.equal(holdTimers().length, 0);

  press('ArrowLeft');
  release('ArrowLeft');
  assert.equal(video.currentTime, 10, '短按快退 10 秒');

  press('ArrowRight');
  fireHold();
  assert.equal(video.playbackRate, 3);
  assert.equal(state.holdRate.value, 3);
  assert.equal(state.isFastForwardHold.value, true);
  assert.equal(video.currentTime, 10, '长按不额外快进');
  release('ArrowRight');
  assert.equal(video.playbackRate, 1.25);
  assert.equal(state.isFastForwardHold.value, false);
  assert.equal(state.holdRate.value, 0);

  press('ArrowLeft');
  fireHold();
  assert.equal(state.holdRate.value, 3);
  assert.equal(state.isFastForwardHold.value, true);
  listeners.blur();
  assert.equal(state.isFastForwardHold.value, false);
  assert.equal(state.holdRate.value, 0);

  state.viewMode.value = 'catalog';
  const before = video.currentTime;
  press('ArrowRight');
  release('ArrowRight');
  assert.equal(video.currentTime, before);

  state.viewMode.value = 'theater';
  const beforeTyping = video.currentTime;
  listeners.keydown({ target: { tagName: 'INPUT', type: 'text' }, code: 'ArrowRight', key: 'ArrowRight', preventDefault() {} });
  listeners.keyup({ code: 'ArrowRight', key: 'ArrowRight' });
  assert.equal(video.currentTime, beforeTyping);
  assert.equal(holdTimers().length, 0);
});

test('speed menu offers 3.0x and the selected rate is applied and saved', async () => {
  const updates = [];
  const state = client(async (url, options) => {
    if (url === '/api/preferences' && options) { updates.push(JSON.parse(options.body)); return response({}); }
    return response([]);
  });
  const video = { currentTime: 10, playbackRate: 1 };
  state.videoEl.value = video;
  state.selectSpeed('3.0');
  await new Promise(resolve => setImmediate(resolve));
  assert.equal(state.playbackRate.value, '3.0');
  assert.equal(video.playbackRate, 3);
  assert.equal(state.showSpeedMenu.value, false);
  assert.equal(updates[0].playbackRate, '3.0');

  const html = fs.readFileSync(require.resolve('../../src/client/index.html'), 'utf8');
  assert.match(html, /'0\.75', '1\.0', '1\.25', '1\.5', '2\.0', '3\.0'/);
  assert.match(html, /isFastForwardHold \? holdRate\.toFixed\(1\)/);
});

test('clicking controls blurs them and maintains focus on .player-container', () => {
  let focused = null;
  const container = {
    focus() { focused = container; }
  };
  const docListeners = {};
  const doc = {
    documentElement: { classList: { add() {} } },
    querySelector(selector) {
      if (selector === '.player-container') return container;
      return null;
    },
    addEventListener(name, fn) { docListeners[name] = fn; },
    removeEventListener() {}
  };
  const state = client(async () => response([]), {
    document: doc,
    window: { addEventListener() {}, removeEventListener() {} }
  });
  state.mountForTest();
  state.viewMode.value = 'theater';

  // Initially keep focus on player container
  state.keepPlayerFocus();
  assert.equal(focused, container);

  // When a button gets focusin, it should blur and restore container focus
  let buttonBlurred = false;
  const button = {
    tagName: 'BUTTON',
    blur() { buttonBlurred = true; },
    closest(sel) { return sel === 'button' ? button : null; }
  };
  focused = null;
  docListeners.focusin?.({ target: button });
  assert.equal(buttonBlurred, true);
  assert.equal(focused, container);

  // When a range slider gets focusin, it should blur and restore container focus
  let rangeBlurred = false;
  const range = {
    tagName: 'INPUT',
    type: 'range',
    blur() { rangeBlurred = true; }
  };
  focused = null;
  docListeners.focusin?.({ target: range });
  assert.equal(rangeBlurred, true);
  assert.equal(focused, container);
});

test('actor tab navigation, paging, profile modal and opening drama works', async () => {
  const requests = [];
  const state = client(async (url) => {
    requests.push(url);
    if (url.startsWith('/api/actors/ranking')) {
      return response({
        success: true,
        rank_date: '2026-10-29',
        has_more: true,
        actors: [
          { actor_id: '7123456789', name: '张三', rank: 1, score: '1000万人气' },
          { actor_id: '7123456790', name: '李四', rank: 2, score: '800万人气' }
        ]
      });
    }
    if (url.startsWith('/api/actors/7123456789/works')) {
      return response({
        success: true,
        works: [
          { series_id: 'series-101', series_title: '热血短剧', cover: 'https://img.test/cover.jpg' }
        ]
      });
    }
    if (url.startsWith('/api/actors/7123456789')) {
      return response({
        success: true,
        actor: {
          actor_id: '7123456789',
          name: '张三',
          intro: '青年演员',
          related_actors: [{ actor_id: '7123456799', name: '王五' }]
        }
      });
    }
    if (url.startsWith('/api/series/series-101')) {
      return response({
        series_id: 'series-101',
        series_title: '热血短剧',
        episodes: [{ vid: 'v101', vid_index: 1, title: '第1集' }]
      });
    }
    return response({ results: [], hasMore: false });
  });

  // 1. switchTab('actors')
  state.switchTab('actors');
  assert.equal(state.currentTab.value, 'actors');
  assert.equal(state.actorPage.value, 1);
  await new Promise(resolve => setImmediate(resolve));
  assert.equal(requests[0], '/api/actors/ranking?page=1');
  assert.equal(state.actors.value.length, 2);
  assert.equal(state.actorRankDate.value, '2026-10-29');
  assert.equal(state.actorHasMore.value, true);

  // 2. changeActorPage(1)
  state.changeActorPage(1);
  assert.equal(state.actorPage.value, 2);
  await new Promise(resolve => setImmediate(resolve));
  assert.equal(requests[1], '/api/actors/ranking?page=2');

  // 3. openActorDetail
  const openPromise = state.openActorDetail(state.actors.value[0]);
  assert.equal(state.activeActor.value.name, '张三');
  assert.equal(state.loadingActorWorks.value, true);
  await openPromise;
  assert.equal(state.loadingActorWorks.value, false);
  assert.equal(state.activeActorDetail.value.intro, '青年演员');
  assert.equal(state.actorWorks.value.length, 1);
  assert.equal(state.actorWorks.value[0].series_title, '热血短剧');

  // 4. playActorWork transitions into theater and closes modal
  await state.playActorWork(state.actorWorks.value[0]);
  assert.equal(state.activeActor.value, null);
  assert.equal(state.viewMode.value, 'theater');
  assert.equal(state.activeSeries.value.series_id, 'series-101');

  // 5. Escape closes actor detail if open
  const listeners = {};
  const doc = { documentElement: { classList: { add() {} } } };
  const stateWithKeys = client(async () => response([]), {
    document: doc,
    window: { addEventListener: (name, fn) => { listeners[name] = fn; } }
  });
  stateWithKeys.mountForTest();
  stateWithKeys.activeActor.value = { actor_id: '7123456799', name: '王五' };
  let prevented = false;
  listeners.keydown({
    target: { tagName: 'DIV' },
    code: 'Escape',
    key: 'Escape',
    preventDefault: () => { prevented = true; }
  });
  assert.equal(prevented, true);
  assert.equal(stateWithKeys.activeActor.value, null);
});

test('switching actors discards stale responses to prevent overwriting active actor', async () => {
  const pendingRequests = new Map(); // url -> resolve
  const state = client(url => new Promise(resolve => {
    pendingRequests.set(url, resolve);
  }));

  // 1. Open Actor A
  const promiseA = state.openActorDetail({ actor_id: '1001', name: '演员A' });
  assert.equal(state.activeActor.value.name, '演员A');

  // 2. Immediately switch to Actor B before A responds
  const promiseB = state.openActorDetail({ actor_id: '1002', name: '演员B' });
  assert.equal(state.activeActor.value.name, '演员B');

  // 3. Resolve B's requests first
  pendingRequests.get('/api/actors/1002')(response({
    success: true,
    actor: { actor_id: '1002', name: '演员B', intro: 'B的真实简介' }
  }));
  pendingRequests.get('/api/actors/1002/works?count=20&offset=0')(response({
    success: true,
    works: [{ series_id: 'b-series', series_title: 'B的作品' }],
    total_count: 1
  }));
  await promiseB;

  assert.equal(state.activeActor.value.name, '演员B');
  assert.equal(state.activeActorDetail.value.name, '演员B');
  assert.equal(state.activeActorDetail.value.intro, 'B的真实简介');
  assert.equal(state.actorWorks.value[0].series_title, 'B的作品');

  // 4. Now let A's slow requests arrive late
  pendingRequests.get('/api/actors/1001')(response({
    success: true,
    actor: { actor_id: '1001', name: '演员A', intro: 'A的迟到简介' }
  }));
  pendingRequests.get('/api/actors/1001/works?count=20&offset=0')(response({
    success: true,
    works: [{ series_id: 'a-series', series_title: 'A的作品' }],
    total_count: 1
  }));
  await promiseA;

  // 5. Must NOT be overwritten by A!
  assert.equal(state.activeActor.value.name, '演员B');
  assert.equal(state.activeActorDetail.value.name, '演员B');
  assert.equal(state.activeActorDetail.value.intro, 'B的真实简介');
  assert.equal(state.actorWorks.value[0].series_title, 'B的作品');
});

test('actor works pagination loads batches and appends without duplicates', async () => {
  const state = client(async (url) => {
    if (url.includes('/api/actors/8888/works?count=20&offset=0')) {
      return response({
        success: true,
        total_count: 3,
        has_more: true,
        works: [
          { series_id: 's1', series_title: '作品1' },
          { series_id: 's2', series_title: '作品2' }
        ]
      });
    }
    if (url.includes('/api/actors/8888/works?count=20&offset=2')) {
      return response({
        success: true,
        total_count: 3,
        has_more: false,
        works: [
          { series_id: 's3', series_title: '作品3' }
        ]
      });
    }
    if (url.startsWith('/api/actors/8888')) {
      return response({
        success: true,
        actor: { actor_id: '8888', name: '多产演员' }
      });
    }
    return response({ results: [] });
  });

  await state.openActorDetail({ actor_id: '8888', name: '多产演员' });
  assert.equal(state.actorWorks.value.length, 2);
  assert.equal(state.actorWorksTotal.value, 3);
  assert.equal(state.actorWorksHasMore.value, true);

  // Load next batch
  await state.loadMoreActorWorks();
  assert.equal(state.actorWorks.value.length, 3);
  assert.equal(state.actorWorks.value[2].series_title, '作品3');
  assert.equal(state.actorWorksHasMore.value, false);
});

test('actor works modal auto loads next page when scrolled to bottom', async () => {
  const requests = [];
  const state = client(async url => {
    requests.push(String(url));
    if (url.includes('/api/actors/7777/works?count=20&offset=0')) {
      return response({ success: true, total_count: 3, has_more: true, works: [{ series_id: 's1', series_title: '作品1' }, { series_id: 's2', series_title: '作品2' }] });
    }
    if (url.includes('/api/actors/7777/works?count=20&offset=2')) {
      return response({ success: true, total_count: 3, has_more: false, works: [{ series_id: 's3', series_title: '作品3' }] });
    }
    if (url.startsWith('/api/actors/7777')) return response({ success: true, actor: { actor_id: '7777', name: '自动加载演员' } });
    return response({});
  });
  await state.openActorDetail({ actor_id: '7777', name: '自动加载演员' });
  assert.equal(state.actorWorks.value.length, 2);
  assert.equal(state.actorWorksHasMore.value, true);
  // 未到底部不加载
  state.handleActorWorksScroll({ target: { scrollTop: 0, clientHeight: 500, scrollHeight: 1200 } });
  await new Promise(r => setImmediate(r));
  assert.equal(state.actorWorks.value.length, 2);
  // 滚动到底部自动加载下一页
  state.handleActorWorksScroll({ target: { scrollTop: 700, clientHeight: 500, scrollHeight: 1200 } });
  await new Promise(r => setImmediate(r));
  await new Promise(r => setImmediate(r));
  assert.equal(state.actorWorks.value.length, 3);
  assert.equal(state.actorWorks.value[2].series_title, '作品3');
  assert.equal(state.actorWorksHasMore.value, false);
  assert.ok(requests.some(url => url.includes('offset=2')));
  const html = fs.readFileSync(require.resolve('../../src/client/index.html'), 'utf8');
  assert.ok(html.includes('@scroll="handleActorWorksScroll"') && !html.includes('@click="loadMoreActorWorks"'));
});

test('actor works failure displays error and retry recovers state', async () => {
  let shouldFail = true;
  const state = client(async (url) => {
    if (url.startsWith('/api/actors/9999/works')) {
      if (shouldFail) {
        return { ok: false, status: 502, json: async () => ({ success: false, error: '网络连接超时' }) };
      }
      return response({
        success: true,
        total_count: 1,
        has_more: false,
        works: [{ series_id: 's9', series_title: '重试成功的作品' }]
      });
    }
    return response({
      success: true,
      actor: { actor_id: '9999', name: '重试演员' }
    });
  });

  await state.openActorDetail({ actor_id: '9999', name: '重试演员' });
  assert.equal(state.loadingActorWorks.value, false);
  assert.ok(state.actorWorksError.value.includes('网络连接超时') || state.actorWorksError.value.includes('失败'));
  assert.equal(state.actorWorks.value.length, 0);

  // Retry loading works
  shouldFail = false;
  await state.retryLoadActorWorks();
  assert.equal(state.actorWorksError.value, '');
  assert.equal(state.actorWorks.value.length, 1);
  assert.equal(state.actorWorks.value[0].series_title, '重试成功的作品');
});

test('stale actor ranking responses do not overwrite current page after switching tabs or pages', async () => {
  const pendingRequests = new Map();
  const state = client(url => new Promise(resolve => {
    pendingRequests.set(url, resolve);
  }));

  // 1. Enter actors tab
  state.switchTab('actors');
  assert.equal(state.currentTab.value, 'actors');
  assert.equal(state.actorPage.value, 1);

  // Resolve page 1
  pendingRequests.get('/api/actors/ranking?page=1')(response({
    success: true,
    rank_date: '2026-10-29',
    has_more: true,
    actors: [{ actor_id: '1', name: '第1页演员1', rank: 1 }]
  }));
  await new Promise(resolve => setImmediate(resolve));
  assert.equal(state.actors.value[0].name, '第1页演员1');

  // 2. Request page 2
  state.changeActorPage(1);
  assert.equal(state.actorPage.value, 2);
  const p2Resolve = pendingRequests.get('/api/actors/ranking?page=2');
  assert.ok(p2Resolve);

  // 3. While page 2 is pending, switch to 'hot-drama', then return to 'actors'
  state.switchTab('hot-drama');
  assert.equal(state.currentTab.value, 'hot-drama');
  state.switchTab('actors');
  assert.equal(state.currentTab.value, 'actors');
  assert.equal(state.actorPage.value, 1);

  // 4. Resolve the new page 1 request
  const newP1Resolve = pendingRequests.get('/api/actors/ranking?page=1');
  newP1Resolve(response({
    success: true,
    rank_date: '2026-10-29',
    has_more: true,
    actors: [{ actor_id: '1', name: '最新第1页演员', rank: 1 }]
  }));
  await new Promise(resolve => setImmediate(resolve));
  assert.equal(state.actors.value[0].name, '最新第1页演员');

  // 5. Now the stale page 2 request finally arrives late!
  p2Resolve(response({
    success: true,
    rank_date: '2026-10-29',
    has_more: true,
    actors: [{ actor_id: '21', name: '迟到的第2页演员', rank: 21 }]
  }));
  await new Promise(resolve => setImmediate(resolve));

  // Must NOT overwrite page 1!
  assert.equal(state.actorPage.value, 1);
  assert.equal(state.actors.value[0].name, '最新第1页演员');
  assert.equal(state.actors.value[0].rank, 1);
});

test('switching actor gender reloads rankings with gender query and discards stale gender responses', async () => {
  const pendingRequests = new Map();
  const state = client(url => new Promise(resolve => {
    pendingRequests.set(url, resolve);
  }));

  state.switchTab('actors');
  assert.equal(state.actorGender.value, 'all');

  // Resolve initial 'all' request
  pendingRequests.get('/api/actors/ranking?page=1')(response({
    success: true,
    rank_date: '2026-10-29',
    has_more: true,
    actors: [{ actor_id: '1', name: '全部演员', rank: 1 }]
  }));
  await new Promise(resolve => setImmediate(resolve));
  assert.equal(state.actors.value[0].name, '全部演员');

  // 1. Advance to page 2 of 'all'
  state.changeActorPage(1);
  assert.equal(state.actorPage.value, 2);

  // 2. Switch to 'male' -> must reset actorPage to 1 and request gender=male
  state.switchActorGender('male');
  assert.equal(state.actorGender.value, 'male');
  assert.equal(state.actorPage.value, 1);

  const maleReqKey = '/api/actors/ranking?page=1&limit=20&gender=male';
  const maleResolve = pendingRequests.get(maleReqKey);
  assert.ok(maleResolve, `Should have requested ${maleReqKey}`);

  // 3. While male request is in flight, switch to 'female'
  state.switchActorGender('female');
  assert.equal(state.actorGender.value, 'female');
  assert.equal(state.actorPage.value, 1);

  const femaleReqKey = '/api/actors/ranking?page=1&limit=20&gender=female';
  const femaleResolve = pendingRequests.get(femaleReqKey);
  assert.ok(femaleResolve, `Should have requested ${femaleReqKey}`);

  // 4. Male request finally arrives late!
  maleResolve(response({
    success: true,
    actors: [{ actor_id: 'm1', name: '男演员1', rank: 4 }]
  }));
  await new Promise(resolve => setImmediate(resolve));

  // Must NOT overwrite with male data!
  assert.notEqual(state.actors.value[0]?.name, '男演员1');

  // 5. Female response arrives
  femaleResolve(response({
    success: true,
    actors: [{ actor_id: 'f1', name: '女演员1', rank: 1 }]
  }));
  await new Promise(resolve => setImmediate(resolve));

  // Now active data is female
  assert.equal(state.actors.value[0].name, '女演员1');
  assert.equal(state.actorGender.value, 'female');
});

test('catalog loading failure sets catalogError and retrying clears it', async () => {
  let shouldFail = true;
  const state = client(async () => {
    if (shouldFail) return { ok: false, status: 503, json: async () => ({ error: '服务暂时不可用' }) };
    return response({ results: [{ series_id: '100', series_title: '成功剧目' }], hasMore: false });
  });

  await state.loadCatalog();
  assert.equal(state.currentDramas.value.length, 0);
  assert.match(state.catalogError.value, /加载失败 \(503\)/);

  // Now retry
  shouldFail = false;
  await state.loadCatalog();
  assert.equal(state.catalogError.value, null);
  assert.equal(state.currentDramas.value.length, 1);
  assert.equal(state.currentDramas.value[0].series_id, '100');
});

test('fullscreen auto-hide: controls hide when idle while playing, awaken on interaction, and stay visible when paused or scrubbing', async () => {
  let timerFn = null;
  let timerMs = 0;
  let timerCleared = false;

  const mockSetTimeout = (fn, ms) => {
    timerFn = fn;
    timerMs = ms;
    timerCleared = false;
    return 123;
  };
  const mockClearTimeout = () => {
    timerCleared = true;
    timerFn = null;
  };

  const bodyClasses = new Set();
  const state = client(async () => response([]), {
    setTimeout: mockSetTimeout,
    clearTimeout: mockClearTimeout,
    document: {
      fullscreenElement: null,
      documentElement: { classList: { add() {} } },
      body: {
        classList: {
          add: cls => bodyClasses.add(cls),
          remove: cls => bodyClasses.delete(cls),
          toggle: (cls, val) => {
            if (val) bodyClasses.add(cls);
            else bodyClasses.delete(cls);
          },
          contains: cls => bodyClasses.has(cls)
        }
      },
      addEventListener() {},
      removeEventListener() {}
    }
  });

  // Initially not fullscreen, not playing
  assert.equal(state.isFullscreen.value, false);
  assert.equal(state.isControlsHidden.value, false);
  assert.equal(bodyClasses.has('hide-cursor'), false);

  // 1. Enter fullscreen while playing
  state.isFullscreen.value = true;
  state.isPlaying.value = true;
  state.resetControlsTimer();

  assert.equal(timerMs, 2500, 'Controls timer should be set to 2.5s');
  assert.ok(typeof timerFn === 'function');
  assert.equal(state.isControlsHidden.value, false);
  assert.equal(bodyClasses.has('hide-cursor'), false);

  // Fire the timer -> controls should hide and hide-cursor class added
  timerFn();
  assert.equal(state.isControlsHidden.value, true, 'Controls should hide after timer fires');
  assert.equal(bodyClasses.has('hide-cursor'), true, 'Body must have hide-cursor class');

  // 2. User moves mouse / interacts -> resetControlsTimer awakens controls and restores cursor immediately
  state.resetControlsTimer();
  assert.equal(state.isControlsHidden.value, false, 'Controls should awaken on user interaction');
  assert.equal(bodyClasses.has('hide-cursor'), false, 'hide-cursor must be removed on user interaction');

  // Fire timer again
  state.resetControlsTimer();
  timerFn();
  assert.equal(bodyClasses.has('hide-cursor'), true);

  // Window mouse move also awakens controls
  state.handleWindowMouseMove();
  assert.equal(state.isControlsHidden.value, false);
  assert.equal(bodyClasses.has('hide-cursor'), false);

  // 3. User pauses video -> controls must not hide
  state.onPause();
  assert.equal(state.isControlsHidden.value, false);
  assert.equal(bodyClasses.has('hide-cursor'), false);
  assert.ok(timerCleared, 'Timer should be cleared when paused');

  // Calling resetControlsTimer while paused should not set a timer
  timerFn = null;
  state.resetControlsTimer();
  assert.equal(timerFn, null, 'Should not set hide timer while paused');

  // 4. User starts scrubbing -> controls must not hide
  state.isPlaying.value = true;
  state.startScrubbing({ target: {} });
  assert.equal(state.isScrubbing.value, true);
  state.resetControlsTimer();
  assert.equal(timerFn, null, 'Should not set hide timer while scrubbing');

  // Finish scrubbing -> resets timer
  state.finishScrubbing({});
  assert.equal(state.isScrubbing.value, false);
  assert.equal(timerMs, 2500);

  // 5. Exiting fullscreen clears timer and shows controls
  state.isFullscreen.value = false;
  state.clearControlsTimer();
  assert.ok(timerCleared);
  assert.equal(state.isControlsHidden.value, false);
  assert.equal(bodyClasses.has('hide-cursor'), false);
});

test('auto-advance keeps hidden controls hidden until real user interaction (state lock, no time window)', async () => {
  let timerFn = null;
  let timerMs = 0;
  const bodyClasses = new Set();
  const state = client(async () => response([]), {
    setTimeout: (fn, ms) => { timerFn = fn; timerMs = ms; return 123; },
    clearTimeout: () => { timerFn = null; },
    document: {
      fullscreenElement: null,
      documentElement: { classList: { add() {} } },
      body: {
        classList: {
          add: cls => bodyClasses.add(cls),
          remove: cls => bodyClasses.delete(cls),
          toggle: (cls, val) => { if (val) bodyClasses.add(cls); else bodyClasses.delete(cls); },
          contains: cls => bodyClasses.has(cls)
        }
      },
      addEventListener() {},
      removeEventListener() {},
      querySelector: () => null
    }
  });
  state.activeEpisodes.value = [
    { vid: 'v1', vid_index: 1 },
    { vid: 'v2', vid_index: 2 }
  ];
  state.activeSeries.value = { series_id: 's', total: 100 };
  state.activeEpisodeIndex.value = 1;
  state.isFullscreen.value = true;
  state.isPlaying.value = true;
  const video = { duration: 120, currentTime: 118, buffered: { length: 0 }, paused: false,
    pause() {}, play() { return Promise.resolve(); } };
  state.videoEl.value = video;

  // 全屏空闲后控件隐藏
  state.resetControlsTimer();
  timerFn();
  assert.equal(state.isControlsHidden.value, true);
  assert.equal(bodyClasses.has('hide-cursor'), true);

  // 自动连播：本集结束自动切到下一集并上锁
  state.onEnded({ target: video });
  assert.equal(state.activeEpisodeIndex.value, 2);
  state.onPlay({ target: video });
  assert.equal(state.isControlsHidden.value, true, '自动连播切集不应弹出控件');
  // 切集时新 video 挂载派发的合成 pointermove/mousemove -> resetControlsTimer
  state.resetControlsTimer();
  assert.equal(state.isControlsHidden.value, true, '自动连播切集后的合成鼠标事件不应弹出控件');
  assert.equal(bodyClasses.has('hide-cursor'), true, '隐藏光标状态也应保留');
  assert.equal(timerMs, 2500, '连播切集后仍需重新安排自动隐藏计时');
  timerFn();
  assert.equal(state.isControlsHidden.value, true);

  // 关键回归：切集解密加载慢，play 事件在数秒后才到达——状态锁不应因时间流逝失效。
  // 这里不再 mock Date.now，因为锁与时间无关；即便流逝任意长时间仍保持隐藏。
  state.resetControlsTimer();
  state.onPlay({ target: video });
  assert.equal(state.isControlsHidden.value, true, '迟到的 play 事件也不应弹出控件（状态锁与时间无关）');

  // 切集间隙旧 video 触发的 pause 同样不应唤醒控件
  state.activeEpisodeIndex.value = 1;
  state.onEnded({ target: video });
  state.onPause({ target: video });
  assert.equal(state.isControlsHidden.value, true, '切集间隙的 pause 不应唤醒控件');

  // 首个鼠标事件只建立基线，不应被视为用户位移而提前解锁（修复 lastMouseX=-1 误判）
  state.handleWindowMouseMove({ clientX: 120, clientY: 240 });
  assert.equal(state.isControlsHidden.value, true, '首个鼠标事件仅建立基线，不应解锁');
  // 合成事件坐标不变，仍不解锁
  state.handleWindowMouseMove({ clientX: 120, clientY: 240 });
  assert.equal(state.isControlsHidden.value, true, '坐标不变的合成鼠标事件不应解锁');
  // 真实位移（坐标变化）应解锁并唤醒控件，不误伤用户主动交互
  state.handleWindowMouseMove({ clientX: 160, clientY: 240 });
  assert.equal(state.isControlsHidden.value, false, '真实鼠标位移应解锁并唤醒控件');
  assert.equal(bodyClasses.has('hide-cursor'), false);

  // 末集不锁：本集结束后 pause 应正常显示控件
  state.setControlsHidden(true);
  state.activeEpisodes.value = [{ vid: 'v1', vid_index: 1 }];
  state.activeEpisodeIndex.value = 1;
  state.onEnded({ target: video });
  state.onPause({ target: video });
  assert.equal(state.isControlsHidden.value, false, '末集结束应保持原有行为，pause 显示控件');

  // 全屏下用户主动切集：仍保持控件隐藏，直到真实鼠标位移
  state.setControlsHidden(true);
  state.activeEpisodes.value = [{ vid: 'v1', vid_index: 1 }, { vid: 'v2', vid_index: 2 }];
  state.switchEpisode({ vid_index: 2 });
  state.onPlay({ target: video });
  assert.equal(state.isControlsHidden.value, true, '全屏切换下一集不应弹出进度条/控件');
  assert.equal(bodyClasses.has('hide-cursor'), true);
  state.handleWindowMouseMove({ clientX: 300, clientY: 300 });
  assert.equal(state.isControlsHidden.value, false, '切集后真实鼠标位移仍应正常唤醒控件');
});

test('episode OSD shows current/total on episode switch and clears afterwards', async () => {
  let osdTimerFn = null;
  const state = client(async () => response([]), {
    setTimeout: (fn, ms) => { if (ms === 2000) { osdTimerFn = fn; return 99; } return 1; },
    clearTimeout() {}
  });
  state.activeSeries.value = { series_id: 's', total: 100 };
  state.activeEpisodes.value = [{ vid: 'v1', vid_index: 1 }, { vid: 'v2', vid_index: 80 }];
  state.switchEpisode({ vid_index: 80 });
  assert.equal(state.episodeOsd.value, '80/100', '切集应显示当前集数/总集数');
  osdTimerFn();
  assert.equal(state.episodeOsd.value, '', 'OSD 应在显示后自动清除');
});

test('theater sidebar toggle button toggles state and updates responsive button UI', () => {
  const state = client(async () => response([]));
  state.mountForTest();
  assert.equal(state.sidebarOpen.value, true);

  // Toggle sidebar
  state.sidebarOpen.value = !state.sidebarOpen.value;
  assert.equal(state.sidebarOpen.value, false);

  // Toggle back
  state.sidebarOpen.value = !state.sidebarOpen.value;
  assert.equal(state.sidebarOpen.value, true);
});

test('detail page uses floating back/title/sidebar/favorite canvas controls and settings random toggle', () => {
  const path = require('node:path');
  const html = fs.readFileSync(path.resolve(__dirname, '../../src/client/index.html'), 'utf-8');
  assert.ok(html.includes('class="detail-back-btn"'));
  assert.ok(html.includes('class="detail-title-pill"'));
  assert.ok(html.includes('class="detail-fav-circle-btn"'));
  assert.ok(html.includes('class="sidebar-toggle-btn detail-sidebar-toggle"'));
  assert.ok(html.includes('sidebar-toggle-icon'));
  assert.ok(html.includes("sidebarOpen ? '隐藏侧边栏' : '显示侧边栏'"));
  assert.ok(!html.includes('class="fav-action-btn"'));
  assert.ok(!html.includes('自动连播 · 上下滑动切剧'));
  assert.ok(html.includes('class="dropdown-label">已登录设备</span>'));
});

test('drama detail modal state opens on openDramaDetail and closes on Escape/closeDramaDetail', () => {
  const state = client(async () => response([]));
  state.mountForTest();
  assert.equal(state.showDramaDetailModal.value, false);

  state.activeSeries.value = {
    series_id: '123',
    series_title: '测试短剧',
    intro: '这是一部精彩短剧的简介',
    tags: ['都市', '逆袭']
  };

  // Open drama detail
  state.openDramaDetail();
  assert.equal(state.showDramaDetailModal.value, true);

  // Close via onDramaModalKeydown with Escape
  let stopped = false, prevented = false;
  state.onDramaModalKeydown({
    key: 'Escape',
    stopPropagation: () => { stopped = true; },
    preventDefault: () => { prevented = true; }
  });
  assert.equal(state.showDramaDetailModal.value, false);
  assert.ok(stopped && prevented);

  // Reopen and close via closeDramaDetail
  state.openDramaDetail();
  assert.equal(state.showDramaDetailModal.value, true);
  state.closeDramaDetail();
  assert.equal(state.showDramaDetailModal.value, false);
});

test('index.html includes sidebar drama header with fav star icon button and drama detail modal with cast section', () => {
  const path = require('node:path');
  const html = fs.readFileSync(path.resolve(__dirname, '../../src/client/index.html'), 'utf-8');
  assert.ok(html.includes('class="sidebar-fav-icon-btn"'), 'Favorite star icon button in top right must exist');
  assert.ok(html.includes('class="fav-star-icon"'), 'Star favorite icon must exist');
  assert.ok(html.includes('class="detail-like-circle-btn"'), 'Like heart button must exist');
  assert.ok(html.includes('class="sidebar-intro-preview"'), 'Intro preview in sidebar header must exist');
  assert.ok(html.includes('class="drama-modal-overlay"'), 'Drama detail modal overlay must exist');
  assert.ok(html.includes('class="drama-modal"'), 'Drama modal dialog must exist');
  assert.ok(html.includes('class="drama-cast-section"'), 'Cast section in drama modal must exist');
  assert.ok(html.includes('openActorFromDrama'), 'Clicking cast card must trigger openActorFromDrama');
});

test('count formatting uses integer below 1000, 1-decimal k and 2-decimal 万', () => {
  const state = client(async () => response({}));
  assert.equal(state.formatCount(0), '0');
  assert.equal(state.formatCount(999), '999');
  assert.equal(state.formatCount(1000), '1k');
  assert.equal(state.formatCount(1500), '1.5k');
  assert.equal(state.formatCount(9999), '9.9k');
  assert.equal(state.formatCount(10000), '1万');
  assert.equal(state.formatCount(12345), '1.23万');
  assert.equal(state.formatCount(4123000), '412.3万');
  assert.equal(state.formatCount(11000), '1.1万');
  assert.equal(state.formatCount(10500), '1.05万');
});

test('openActorFromDrama closes drama detail modal and opens actor detail', async () => {
  let actorDetailRequested = null;
  const state = client(async (url) => {
    if (url.includes('/api/actors/')) {
      actorDetailRequested = url;
      return response({
        success: true,
        actor: {
          actor_id: '7602119348190205246',
          name: '王妈',
          avatar: 'https://example.com/avatar.jpg'
        },
        works: []
      });
    }
    return response([]);
  });
  state.mountForTest();

  state.activeSeries.value = {
    series_id: '123',
    series_title: '测试短剧',
    celebrities: [
      { actor_id: '7602119348190205246', name: '王妈', role: '饰 王妈', avatar: 'https://example.com/avatar.jpg' }
    ]
  };

  // 1. Open drama detail modal
  state.openDramaDetail();
  assert.equal(state.showDramaDetailModal.value, true);

  // 2. Click actor in drama
  state.openActorFromDrama(state.activeSeries.value.celebrities[0]);
  assert.equal(state.showDramaDetailModal.value, false, 'Drama detail modal should close');
  assert.ok(state.activeActor.value, 'Actor modal should open with activeActor set');
  assert.equal(state.activeActor.value.actor_id, '7602119348190205246');
  assert.equal(state.activeActor.value.name, '王妈');
});

test('index.html layout includes header menu with kept items and disclaimer modal', () => {
  const html = fs.readFileSync(require.resolve('../../src/client/index.html'), 'utf8');
  assert.ok(html.includes('class="header-menu-container"'), 'Header menu container must exist');
  assert.ok(html.includes('class="header-menu-btn"'), 'Header hamburger menu button must exist');
  assert.ok(html.includes('class="header-dropdown-menu"'), 'Dropdown menu must exist');
  assert.ok(html.includes('openDeviceModal'), 'Logged-in devices item must exist');
  assert.ok(html.includes('openGithubRepo'), 'GitHub repo item must exist');
  assert.ok(html.includes('checkSourcePackUpdate'), 'Source-pack update item must exist');
  assert.ok(html.includes('openDisclaimerModal'), 'Disclaimer item must exist');
  assert.ok(html.includes('class="about-modal disclaimer-modal"'), 'Disclaimer modal dialog must exist');
});

test('app menu toggles and modals open and close correctly', async () => {
  let fetchPostUrl = null;
  const state = client(async (url, opts) => {
    if (opts?.method === 'POST') {
      fetchPostUrl = url;
      return response({ success: true });
    }
    return response([]);
  });

  // 1. Menu toggle
  assert.equal(state.showAppMenu.value, false);
  state.toggleAppMenu();
  assert.equal(state.showAppMenu.value, true);
  state.closeAppMenu();
  assert.equal(state.showAppMenu.value, false);

  // 2. About modal
  state.openAboutModal();
  assert.equal(state.showAboutModal.value, true);
  assert.equal(state.showAppMenu.value, false);
  state.closeAboutModal();
  assert.equal(state.showAboutModal.value, false);

  // 3. Shortcuts modal
  state.openShortcutsModal();
  assert.equal(state.showShortcutsModal.value, true);
  assert.equal(state.showAppMenu.value, false);
  state.closeShortcutsModal();
  assert.equal(state.showShortcutsModal.value, false);

  // 4. Log actions
  await state.openLogDir();
  assert.equal(fetchPostUrl, '/api/system/open-log-dir');
  assert.equal(state.showAppMenu.value, false);

  await state.openLogFile();
  assert.equal(fetchPostUrl, '/api/system/open-log-file');
  assert.equal(state.showAppMenu.value, false);
});

test('onVideoError probes stream endpoint on code 4 and displays device registration failure hint', async () => {
  const probeRequests = [];
  const state = client(async (url, options) => {
    if (url.startsWith('/api/stream/')) {
      probeRequests.push({ url, options });
      return {
        ok: false,
        status: 500,
        json: async () => ({
          code: 'DEVICE_REGISTRATION_FAILED',
          error: '匿名播放设备注册失败（ERR_NETWORK），请稍后重试'
        })
      };
    }
    return response({ results: [] });
  });

  state.activeSeries.value = { series_id: '1', series_title: '测试短剧' };
  state.activeEpisodes.value = [{ vid: 'vid-123', vid_index: 1 }];
  state.activeEpisodeIndex.value = 1;
  state.videoEl.value = {
    error: { code: 4, message: 'MEDIA_ELEMENT_ERROR: Format error' }
  };

  await state.onVideoError();

  assert.equal(probeRequests.length, 1);
  assert.match(probeRequests[0].url, /\/api\/stream\/vid-123/);
  assert.equal(probeRequests[0].options?.headers?.Range, 'bytes=0-0');
  assert.match(state.videoErrorMessage.value, /播放设备注册受阻（ERR_NETWORK）/);
  assert.match(state.videoErrorMessage.value, /Clash\/去广告规则/);
});

test('onVideoError displays an unsupported ByteVC2 message', async () => {
  const state = client(async url => url.startsWith('/api/stream/')
    ? { ok: false, json: async () => ({ code: 'UNSUPPORTED_BYTEVC2' }) }
    : response({}));
  state.activeSeries.value = { series_id: '1', series_title: '测试短剧' };
  state.activeEpisodes.value = [{ vid: '123', vid_index: 1 }];
  state.activeEpisodeIndex.value = 1;
  state.videoEl.value = { error: { code: 4, message: 'Format error' } };
  await state.onVideoError();
  assert.equal(state.videoErrorMessage.value, '本集使用 ByteVC2 编码，当前播放器暂不支持');
});

test('onVideoError guides user to regenerate device ID when upstream returns EMPTY_RESPONSE', async () => {
  const state = client(async url => url.startsWith('/api/stream/')
    ? { ok: false, status: 500, json: async () => ({ code: 'EMPTY_RESPONSE', error: 'App 接口返回空响应，可能是签名或设备鉴权问题' }) }
    : response({}));
  state.activeSeries.value = { series_id: '1', series_title: '测试短剧' };
  state.activeEpisodes.value = [{ vid: '123', vid_index: 1 }];
  state.activeEpisodeIndex.value = 1;
  state.videoEl.value = { error: { code: 4, message: 'Format error' } };
  await state.onVideoError();
  assert.match(state.videoErrorMessage.value, /返回空响应/);
  assert.match(state.videoErrorMessage.value, /请稍后重试/);
});

test('onVideoError tells user to wait out RATE_LIMIT_COOLDOWN instead of retrying', async () => {
  const state = client(async url => url.startsWith('/api/stream/')
    ? { ok: false, status: 503, json: async () => ({ code: 'RATE_LIMIT_COOLDOWN', error: '上游风控冷却中，稍后自动恢复' }) }
    : response({}));
  state.activeSeries.value = { series_id: '1', series_title: '测试短剧' };
  state.activeEpisodes.value = [{ vid: '123', vid_index: 1 }];
  state.activeEpisodeIndex.value = 1;
  state.videoEl.value = { error: { code: 4, message: 'Format error' } };
  await state.onVideoError();
  assert.match(state.videoErrorMessage.value, /风控冷却中/);
  assert.match(state.videoErrorMessage.value, /约 1 分钟后自动恢复/);
  assert.match(state.videoErrorMessage.value, /不必反复换设备或切换分集/);
  assert.doesNotMatch(state.videoErrorMessage.value, /请检查网络或重试切换分集/);
});

test('ByteVC2 progressive playback starts on detection and stops on switching episodes', async () => {
  let started, stopped = 0;
  const state = client(async url => url.startsWith('/api/stream/')
    ? { ok: false, json: async () => ({ code: 'BYTEVC2_PROGRESSIVE', duration: 46 }) }
    : response({}), {
    window: { addEventListener() {}, removeEventListener() {}, Bytevc2Stream: {
      supported: () => true,
      start(video, url, duration) { started = { video, url, duration }; return { stop() { stopped++; } }; }
    } }
  });
  state.activeSeries.value = { series_id: '1', series_title: '测试短剧' };
  state.activeEpisodes.value = [{ vid: '123', vid_index: 1 }, { vid: '456', vid_index: 2 }];
  state.activeEpisodeIndex.value = 1;
  state.videoEl.value = { error: { code: 4 }, play: async () => {}, pause() {} };
  await state.onVideoError();
  assert.match(started.url, /mse=stream/);
  assert.equal(started.duration, 46);
  state.switchEpisode({ vid_index: 2 });
  assert.equal(stopped, 1);
});

test('progressive playback failure falls back to buffered conversion', async () => {
  let fail;
  const state = client(async url => url.startsWith('/api/stream/')
    ? { ok: false, json: async () => ({ code: 'BYTEVC2_PROGRESSIVE', duration: 46 }) }
    : response({}), {
    window: { addEventListener() {}, removeEventListener() {}, Bytevc2Stream: {
      supported: () => true,
      start(_video, _url, _duration, onError) { fail = onError; return { stop() {} }; }
    } }
  });
  state.activeSeries.value = { series_id: '1', series_title: '测试短剧' };
  state.activeEpisodes.value = [{ vid: '123', vid_index: 1 }];
  state.activeEpisodeIndex.value = 1;
  let loaded = 0;
  state.videoEl.value = { error: { code: 4 }, currentTime: 12, load() { loaded++; }, play: async () => {} };
  await state.onVideoError();
  fail(new Error('failed'));
  assert.match(state.videoEl.value.src, /mse=buffered/);
  assert.equal(loaded, 1);
  state.videoEl.value.duration = 46;
  state.onLoadedMetadata();
  assert.equal(state.videoEl.value.currentTime, 12);
  await state.onVideoError();
  assert.match(state.videoErrorMessage.value, /ByteVC2 视频转换或播放失败/);
  assert.equal(loaded, 1, 'a failed fallback must not restart progressive playback');
});

test('onVideoError displays custom stream error when probe reports other server error, and handles code 3', async () => {
  const state = client(async (url) => {
    if (url.startsWith('/api/stream/')) {
      return {
        ok: false,
        status: 500,
        json: async () => ({
          code: 'OTHER_ERROR',
          error: '自定义片源解析失败'
        })
      };
    }
    return response({});
  });

  state.activeSeries.value = { series_id: '1', series_title: '测试短剧' };
  state.activeEpisodes.value = [{ vid: 'vid-456', vid_index: 1 }];
  state.activeEpisodeIndex.value = 1;
  state.videoEl.value = {
    error: { code: 4, message: 'Format error' }
  };

  await state.onVideoError();
  assert.equal(state.videoErrorMessage.value, '自定义片源解析失败；请检查网络或重试切换分集');

  // Code 3 HEVC test
  state.videoEl.value = { error: { code: 3, message: 'Decode error' } };
  await state.onVideoError();
  assert.match(state.videoErrorMessage.value, /HEVC 视频扩展/);
});

test('onVideoError refreshes once on CDN 302 and then shows a localized error', async () => {
  let loads = 0;
  const state = client(async url => url.startsWith('/api/stream/')
    ? { ok: false, status: 500, json: async () => ({ code: 'CDN_REDIRECT', error: '片源地址跳转异常，请稍后重试或切换分集' }) }
    : response({}));
  state.activeSeries.value = { series_id: '1', series_title: '测试短剧' };
  state.activeEpisodes.value = [{ vid: 'vid-302', vid_index: 1 }];
  state.activeEpisodeIndex.value = 1;
  state.videoEl.value = { error: { code: 4, message: 'Format error' }, load() { loads++; }, play: async () => {} };

  await state.onVideoError();
  assert.equal(loads, 1);
  assert.match(state.currentStreamUrl.value, /refresh=1/);
  assert.equal(state.videoErrorMessage.value, '');

  await state.onVideoError();
  assert.equal(loads, 1, 'auto retry is bounded to one attempt');
  assert.match(state.videoErrorMessage.value, /片源地址跳转异常，自动重试未恢复/);
});







test('enabled danmaku loads for each episode and retains display settings', async () => {
  const calls = [];
  const state = client(async url => {
    calls.push(url);
    if (url.startsWith('/api/danmaku/')) return response({ success: true, items: [], total: 0 });
    return response({ series_id: '123456', episodes: [{ vid: '111111', vid_index: 1 }, { vid: '222222', vid_index: 2 }] });
  });
  await state.openTheater({ series_id: '123456' });
  assert.equal(state.danmakuEnabled.value, true);
  assert.equal(state.danmakuRows.value, 3);
  assert.equal(state.danmakuSpeed.value, 'medium');
  state.danmakuRows.value = 5;
  state.danmakuOpacity.value = 0.4;
  state.switchEpisode({ vid_index: 2 });
  assert.ok(calls.some(url => url.startsWith('/api/danmaku/123456/111111')));
  assert.ok(calls.some(url => url.startsWith('/api/danmaku/123456/222222')));
  assert.equal(state.danmakuEnabled.value, true);
  assert.equal(state.danmakuRows.value, 5);
  assert.equal(state.danmakuOpacity.value, 0.4);
});

test('danmaku heat colors use fixed like thresholds', async () => {
  const state = client(async url => url.startsWith('/api/danmaku/')
    ? response({ success: true, items: [{ time: 0, text: 'a', likes: 10 }, { time: 0, text: 'b', likes: 100 }, { time: 0, text: 'c', likes: 500 }] })
    : response({ series_id: '123456', episodes: [{ vid: '111111', vid_index: 1 }] }));
  await state.openTheater({ series_id: '123456' });
  await new Promise(resolve => setImmediate(resolve));
  assert.equal(new Set([10, 100, 500].map(likes => state.danmakuColor({ likes }))).size, 3);
});

test('danmaku prioritize items accounts for physical length and duration, prioritizing high-likes over blockers', () => {
  const state = client(async () => response([]));
  const { prioritizeDanmakuItems, estimateDanmakuWidth, calculateRequiredGap } = state;

  // 1. 物理长度计算：长文本所需的阻挡时间明显长于短文本
  const shortWidth = estimateDanmakuWidth('短');
  const longWidth = estimateDanmakuWidth('这是一条非常非常长的大段文字用来阻挡屏幕');
  assert.ok(longWidth > shortWidth);

  const shortGap = calculateRequiredGap(shortWidth, shortWidth, 800, 16);
  const longGap = calculateRequiredGap(longWidth, longWidth, 800, 16);
  assert.ok(shortGap < 1.5, `shortGap should be ~1s, got ${shortGap}`);
  assert.ok(longGap > 3.0, `longGap should be >3s, got ${longGap}`);

  // 2. 跨秒时空阻挡测试：
  // 1条长弹幕在 10.0s 进入，因为文本长，需要阻挡该轨道约 3.5s（直到 13.5s 才能容纳新弹幕）。
  // 即使高赞弹幕在 12.0s（不同秒！）才进入，长弹幕的物理长度仍然阻挡了它；
  // 开启高赞优先时，应舍弃 0 赞的长弹幕，保留 12.0s 的高赞弹幕上屏。
  const crossSecondBlock = [
    { time: 10.0, text: '这是一条非常非常长的大段文字用来阻挡屏幕整个轨道三四秒之久', likes: 0 },
    { time: 12.0, text: '高赞核心弹幕', likes: 888 }
  ];
  // 只有 1 行轨道时
  const res1 = prioritizeDanmakuItems(crossSecondBlock, { rows: 1, likesPriority: true });
  assert.equal(res1.length, 1);
  assert.equal(res1[0].text, '高赞核心弹幕');
  assert.equal(res1[0].time, 12.0);

  // 3. 多轨道并发与冲突淘汰测试：
  // 3 条轨道在 10.0s、10.4s、10.8s 分别被 3 条 0 赞长弹幕占满；
  // 随后的 12.0s、12.5s、13.0s 来了 3 条高赞弹幕（点赞分别为 900, 600, 300）；
  // 3 条高赞弹幕均应成功替换 0 赞阻挡弹幕并上屏！
  const multiTrackDense = [
    { time: 10.0, text: '低赞长弹幕一号阻挡', likes: 0 },
    { time: 10.4, text: '低赞长弹幕二号阻挡', likes: 0 },
    { time: 10.8, text: '低赞长弹幕三号阻挡', likes: 0 },
    { time: 12.0, text: '热评第一', likes: 900 },
    { time: 12.5, text: '热评第二', likes: 600 },
    { time: 13.0, text: '热评第三', likes: 300 }
  ];
  const res3 = prioritizeDanmakuItems(multiTrackDense, { rows: 3, likesPriority: true });
  assert.equal(res3.length, 3);
  assert.deepEqual(JSON.parse(JSON.stringify(res3.map(x => x.text))), ['热评第一', '热评第二', '热评第三']);

  // 4. 无冲突时：多条弹幕（即使 0 赞）完全保留
  const spacedOut = [
    { time: 0.0, text: '短一', likes: 0 },
    { time: 5.0, text: '短二', likes: 0 },
    { time: 10.0, text: '短三', likes: 0 }
  ];
  const resSpaced = prioritizeDanmakuItems(spacedOut, { rows: 1, likesPriority: true });
  assert.equal(resSpaced.length, 3);

  // 5. 关闭高赞优先开关时：保留全量原始弹幕
  const disabled = prioritizeDanmakuItems(crossSecondBlock, { rows: 1, likesPriority: false });
  assert.equal(disabled.length, 2);
});

test('danmaku high-like priority stays enabled and fill count / priority rows are removed', () => {
  const state = client(async () => response({}));
  assert.equal(state.danmakuLikesPriority.value, true);
  const html = fs.readFileSync(require.resolve('../../src/client/index.html'), 'utf8');
  assert.ok(!html.includes('高赞优先'), '弹幕设置不再显示高赞优先开关');
  assert.ok(!html.includes('弹幕填充数量'), '弹幕设置不再显示弹幕填充数量');
  assert.ok(!html.includes('danmakuFillCount'));
});

test('danmaku engine receives episode comments and is replaced when switching episodes', async () => {
  const instances = [];
  class FakeDanmaku {
    constructor(options) { this.options = options; instances.push(this); }
    destroy() { this.destroyed = true; }
    resize() {}
    play() { this.playing = true; }
    pause() { this.playing = false; }
    seek() { this.seeked = true; }
  }
  const state = client(async url => url.startsWith('/api/danmaku/')
    ? response({ success: true, items: [{ time: 2, text: url.includes('111111') ? 'first' : 'second', likes: 0 }] })
    : response({ series_id: '123456', episodes: [{ vid: '111111', vid_index: 1 }, { vid: '222222', vid_index: 2 }] }),
  { Danmaku: FakeDanmaku });
  state.videoEl.value = { pause() {}, play() { return Promise.resolve(); } };
  state.danmakuLayer.value = { offsetWidth: 800, offsetHeight: 96 };
  await state.openTheater({ series_id: '123456' });
  await new Promise(resolve => setImmediate(resolve));
  const first = instances.at(-1);
  assert.equal(first.options.comments[0].time, 2);
  assert.equal(first.options.speed, 50);
  state.switchEpisode({ vid_index: 2 });
  await new Promise(resolve => setImmediate(resolve));
  assert.equal(first.destroyed, true);
  assert.notEqual(instances.at(-1), first);
  assert.equal(instances.at(-1).options.comments.length, 1);
});

test('seekFromSlider and finishScrubbing invoke danmakuEngine seek', async () => {
  let seekCalled = 0;
  class FakeDanmaku {
    constructor(options) { this.options = options; }
    destroy() {}
    resize() {}
    seek() { seekCalled++; }
    play() {}
    pause() {}
  }
  const state = client(async url => url.startsWith('/api/danmaku/')
    ? response({ success: true, items: [{ time: 10, text: 'danmaku', likes: 1 }] })
    : response({ series_id: '123456', episodes: [{ vid: '111111', vid_index: 1 }] }),
  { Danmaku: FakeDanmaku });
  state.danmakuLayer.value = { offsetWidth: 800, offsetHeight: 96 };
  await state.openTheater({ series_id: '123456' });
  state.videoEl.value = { pause() {}, play() { return Promise.resolve(); }, currentTime: 0 };
  state.duration.value = 100;
  await new Promise(resolve => setImmediate(resolve));
  state.seekFromSlider({ target: { value: 25 } });
  assert.equal(state.videoEl.value.currentTime, 25);
  assert.ok(seekCalled >= 1);
  const beforeScrub = seekCalled;
  state.finishScrubbing();
  assert.ok(seekCalled > beforeScrub);
});

test('search history selection searches again and supports removal', async () => {
  const calls = [];
  let stored = [];
  const state = client(async (url, options) => {
    calls.push(url);
    if (url === '/api/search-history' && options?.method === 'POST') {
      const { action, keyword } = JSON.parse(options.body);
      stored = action === 'clear' ? [] : action === 'add' ? [keyword, ...stored.filter(x => x !== keyword)].slice(0, 10) : stored.filter(x => x !== keyword);
      return response(stored);
    }
    return response({ results: [], hasMore: false });
  });
  state.searchKeyword.value = '  月亮  ';
  await state.handleSearch();
  await new Promise(resolve => setImmediate(resolve));
  assert.equal(state.searchHistory.value[0], '月亮');
  state.selectSearchHistory('月亮');
  await new Promise(resolve => setImmediate(resolve));
  assert.equal(calls.filter(url => url.startsWith('/api/search?keyword=')).length, 2);
  assert.equal(state.showSearchHistory.value, false);
  state.updateSearchHistory('remove', '月亮');
  await new Promise(resolve => setImmediate(resolve));
  assert.equal(state.searchHistory.value.length, 0);
  assert.equal(stored.length, 0);
});

test('search history controls retain focus in theater without changing player controls', () => {
  const listeners = {};
  let playerFocuses = 0;
  let blurs = 0;
  const player = { focus() { playerFocuses++; } };
  const doc = {
    documentElement: { classList: { add() {} } },
    addEventListener(name, fn) { listeners[name] = fn; },
    querySelector(selector) { return selector === '.player-container' ? player : null; }
  };
  const state = client(async () => response([]), {
    document: doc,
    window: { addEventListener(name, fn) { listeners[name] = fn; } }
  });
  state.mountForTest();
  state.viewMode.value = 'theater';
  const button = inSearch => ({
    tagName: 'BUTTON',
    blur() { blurs++; },
    closest(selector) { return selector === '.search-box' ? (inSearch ? this : null) : selector === 'button' ? this : null; }
  });
  const historyButton = button(true);
  for (const name of ['pointerdown', 'focusin', 'click']) listeners[name]({ target: historyButton });
  assert.equal(blurs, 0);
  assert.equal(playerFocuses, 0);

  const playerButton = button(false);
  for (const name of ['pointerdown', 'focusin', 'click']) listeners[name]({ target: playerButton });
  assert.equal(blurs, 3);
  assert.equal(playerFocuses, 2);
});

test('late preference loading preserves changes made by the user', async () => {
  let finishPreferences;
  const updates = [];
  const state = client((url, options) => {
    if (url === '/api/preferences' && options?.method !== 'POST') return new Promise(resolve => { finishPreferences = resolve; });
    if (url === '/api/preferences') { updates.push(JSON.parse(options.body)); return Promise.resolve(response({})); }
    return Promise.resolve(response(url === '/api/search-history' ? [] : { results: [] }));
  }, { document: { documentElement: { classList: { add() {} } }, addEventListener() {}, querySelector() { return null; } } });
  state.mountForTest();
  state.selectSpeed('2.0');
  finishPreferences(response({ playbackRate: '0.75', volume: 0.5, danmakuRows: 5 }));
  await new Promise(resolve => setImmediate(resolve));
  assert.equal(state.playbackRate.value, '2.0');
  assert.equal(state.volume.value, 0.5);
  assert.equal(state.danmakuRows.value, 5);
  assert.equal(updates[0].playbackRate, '2.0');
});

test('prefetch is requested near the end using remaining playback time for the immediate next episode', async () => {
  const calls = [];
  const state = client(async (url, options) => {
    calls.push([url, options]);
    if (url.startsWith('/api/series/')) return response({
      series_id: '123',
      episodes: [
        { vid: '111', vid_index: 1 },
        { vid: '222', vid_index: 2 },
        { vid: '333', vid_index: 3 },
        { vid: '444', vid_index: 4 },
        { vid: '555', vid_index: 5 }
      ]
    });
    return response({ success: true, items: [] });
  });
  await state.openTheater({ series_id: '123' });
  state.videoEl.value = { currentTime: 100, playbackRate: 2, buffered: { length: 0 } };
  state.duration.value = 200;
  state.isPlaying.value = true;
  state.onTimeUpdate();
  assert.equal(calls.filter(([url]) => url.startsWith('/api/prefetch/222')).length, 0);
  state.videoEl.value.currentTime = 112;
  state.onTimeUpdate(); state.onTimeUpdate();
  assert.equal(calls.filter(([url, options]) => url === '/api/prefetch/222' && options.method === 'POST').length, 1);
});

test('danmaku settings close on outside pointer interactions but remain open inside', () => {
  const listeners = {};
  const state = client(async () => response([]), {
    document: { documentElement: { classList: { add() {} } }, addEventListener(name, fn) { listeners[name] = fn; }, removeEventListener() {} },
    window: { addEventListener() {}, removeEventListener() {} }
  });
  state.mountForTest();
  state.viewMode.value = 'theater';
  state.showDanmakuSettings.value = true;
  listeners.pointerdown({ target: { tagName: 'INPUT', type: 'range', closest: selector => selector === '.danmaku-control' ? {} : null } });
  assert.equal(state.showDanmakuSettings.value, true);
  listeners.pointerdown({ target: { tagName: 'INPUT', type: 'text', closest: () => null } });
  assert.equal(state.showDanmakuSettings.value, false);
  state.showDanmakuSettings.value = true;
  listeners.pointerdown({ target: { tagName: 'BUTTON', closest: () => null } });
  assert.equal(state.showDanmakuSettings.value, false);
});

test('danmaku settings close on any outside operation including blur, visibility, wheel, click, touch and keys', () => {
  const docListeners = {};
  const winListeners = {};
  const doc = {
    documentElement: { classList: { add() {} } },
    visibilityState: 'visible',
    addEventListener(name, fn) { docListeners[name] = fn; },
    removeEventListener() {}
  };
  const state = client(async () => response([]), {
    document: doc,
    window: { addEventListener(name, fn) { winListeners[name] = fn; }, removeEventListener() {} }
  });
  state.mountForTest();
  state.viewMode.value = 'theater';
  const inside = { closest: selector => selector === '.danmaku-control' ? {} : null };
  const outside = { closest: () => null };

  state.showDanmakuSettings.value = true;
  winListeners.blur();
  assert.equal(state.showDanmakuSettings.value, false, '切出浏览器/窗口失焦应关闭');

  state.showDanmakuSettings.value = true;
  doc.visibilityState = 'hidden';
  docListeners.visibilitychange();
  assert.equal(state.showDanmakuSettings.value, false, '切换标签页应关闭');
  doc.visibilityState = 'visible';

  state.showDanmakuSettings.value = true;
  state.handleGlobalWheel({ deltaY: 0, target: outside });
  assert.equal(state.showDanmakuSettings.value, false, '其他区域滚轮操作应关闭');
  state.showDanmakuSettings.value = true;
  state.handleGlobalWheel({ deltaY: 0, target: inside });
  assert.equal(state.showDanmakuSettings.value, true, '弹幕设置内部操作不关闭');

  state.showDanmakuSettings.value = true;
  state.handleGlobalClick({ target: outside });
  assert.equal(state.showDanmakuSettings.value, false, '其他区域点击应关闭');
  state.showDanmakuSettings.value = true;
  state.handleGlobalTouchStart({ touches: [], target: outside });
  assert.equal(state.showDanmakuSettings.value, false, '其他区域触摸应关闭');

  state.showDanmakuSettings.value = true;
  winListeners.keydown({ key: 'x', target: outside });
  assert.equal(state.showDanmakuSettings.value, false, '其他区域按键应关闭');
  state.showDanmakuSettings.value = true;
  winListeners.keydown({ key: 'x', target: inside });
  assert.equal(state.showDanmakuSettings.value, true, '弹幕输入框输入不关闭');
  winListeners.keydown({ key: 'Escape', target: inside });
  assert.equal(state.showDanmakuSettings.value, false, '弹幕输入框内按 Esc 关闭');
});

test('speed, quality and volume popups close on any outside operation including blur, visibility, wheel, click, touch and keys', () => {
  const docListeners = {};
  const winListeners = {};
  const doc = {
    documentElement: { classList: { add() {} } },
    visibilityState: 'visible',
    addEventListener(name, fn) { docListeners[name] = fn; },
    removeEventListener() {}
  };
  const state = client(async () => response([]), {
    document: doc,
    window: { addEventListener(name, fn) { winListeners[name] = fn; }, removeEventListener() {} }
  });
  state.mountForTest();
  state.viewMode.value = 'theater';

  const popups = [
    { name: '倍速', selector: '.speed-selector', ref: state.showSpeedMenu },
    { name: '清晰度', selector: '.quality-selector', ref: state.showQualityMenu },
    { name: '音量', selector: '.volume-box', ref: state.showVolumeSlider }
  ];
  for (const popup of popups) {
    const inside = { closest: selector => selector === popup.selector ? {} : null };
    const outside = { closest: () => null };
    const open = () => { popup.ref.value = true; };

    open(); winListeners.blur();
    assert.equal(popup.ref.value, false, `${popup.name}弹窗在窗口失焦时应关闭`);

    open(); doc.visibilityState = 'hidden'; docListeners.visibilitychange(); doc.visibilityState = 'visible';
    assert.equal(popup.ref.value, false, `${popup.name}弹窗在切换标签页时应关闭`);

    open(); state.handleGlobalWheel({ deltaY: 0, target: outside });
    assert.equal(popup.ref.value, false, `${popup.name}弹窗在其他区域滚轮时应关闭`);
    open(); state.handleGlobalWheel({ deltaY: 0, target: inside });
    assert.equal(popup.ref.value, true, `${popup.name}弹窗内部操作不关闭`);

    open(); state.handleGlobalClick({ target: outside });
    assert.equal(popup.ref.value, false, `${popup.name}弹窗在其他区域点击时应关闭`);
    open(); state.handleGlobalPointerDown({ target: outside });
    assert.equal(popup.ref.value, false, `${popup.name}弹窗在其他区域按下时应关闭`);
    open(); state.handleGlobalTouchStart({ touches: [], target: outside });
    assert.equal(popup.ref.value, false, `${popup.name}弹窗在其他区域触摸时应关闭`);

    open(); winListeners.keydown({ key: 'x', target: outside });
    assert.equal(popup.ref.value, false, `${popup.name}弹窗在其他区域按键时应关闭`);
    open(); winListeners.keydown({ key: 'x', target: inside });
    assert.equal(popup.ref.value, true, `${popup.name}弹窗内部按键不关闭`);
    winListeners.keydown({ key: 'Escape', target: inside });
    assert.equal(popup.ref.value, false, `${popup.name}弹窗内按 Esc 应关闭`);
  }
});

test('currentStreamUrl includes only the immediate next episode', async () => {
  const state = client(async () => response({}));
  state.activeEpisodes.value = [
    { vid: '101', vid_index: 1 },
    { vid: '102', vid_index: 2 },
    { vid: '103', vid_index: 3 },
    { vid: '104', vid_index: 4 }
  ];
  state.activeEpisodeIndex.value = 1;
  assert.equal(state.currentStreamUrl.value, '/api/stream/101?next_vid=102');

  state.activeEpisodeIndex.value = 2;
  assert.equal(state.currentStreamUrl.value, '/api/stream/102?next_vid=103');

  state.activeEpisodeIndex.value = 3;
  assert.equal(state.currentStreamUrl.value, '/api/stream/103?next_vid=104');

  state.activeEpisodeIndex.value = 4;
  assert.equal(state.currentStreamUrl.value, '/api/stream/104');
});

test('retryCurrentEpisode increments streamRefreshTick and attaches refresh=1, switchEpisode resets it', async () => {
  const state = client(async () => response({}));
  state.activeEpisodes.value = [
    { vid: '101', vid_index: 1 },
    { vid: '102', vid_index: 2 }
  ];
  state.activeEpisodeIndex.value = 1;
  assert.equal(state.currentStreamUrl.value, '/api/stream/101?next_vid=102');

  state.retryCurrentEpisode();
  assert.match(state.currentStreamUrl.value, /refresh=1/);

  state.switchEpisode(state.activeEpisodes.value[1]);
  assert.equal(state.currentStreamUrl.value, '/api/stream/102');
  assert.ok(!state.currentStreamUrl.value.includes('refresh=1'));
});

test('video error handler provides specific guidance for MediaError code 2 stream read failures', () => {
  const state = client(async () => response({}));
  state.videoEl.value = {
    error: {
      code: 2,
      message: 'MEDIA_ELEMENT_ERROR: Format error'
    }
  };
  state.onVideoError();
  assert.equal(state.videoErrorMessage.value, '视频流读取中断（网络或取流异常）；请点击“重试本集”或切换分集');
});

test('parseSeasonInfo correctly parses Chinese, Arabic numbers, suffixes and brackets', () => {
  const state = client(async () => response({}));
  const p1 = state.parseSeasonInfo('万妖图录传第一季');
  assert.equal(p1.baseTitle, '万妖图录传');
  assert.equal(p1.seasonNum, 1);
  assert.equal(p1.seasonLabel, '第1季');
  assert.equal(p1.isExplicit, true);

  const p14 = state.parseSeasonInfo('万妖图录传第十四季');
  assert.equal(p14.baseTitle, '万妖图录传');
  assert.equal(p14.seasonNum, 14);
  assert.equal(p14.seasonLabel, '第14季');

  const p2 = state.parseSeasonInfo('全球死考：刚下刑场你让我去考试二季');
  assert.equal(p2.baseTitle, '全球死考：刚下刑场你让我去考试');
  assert.equal(p2.seasonNum, 2);

  const p3 = state.parseSeasonInfo('持械入宋 第3部');
  assert.equal(p3.baseTitle, '持械入宋');
  assert.equal(p3.seasonNum, 3);

  const pPlain = state.parseSeasonInfo('万妖图录传');
  assert.equal(pPlain.baseTitle, '万妖图录传');
  assert.equal(pPlain.seasonNum, 1);
  assert.equal(pPlain.isExplicit, false);

  const pSeason = state.parseSeasonInfo('大唐荣耀 (Season 5)');
  assert.equal(pSeason.baseTitle, '大唐荣耀');
  assert.equal(pSeason.seasonNum, 5);

  const pColon = state.parseSeasonInfo('持械入宋：第四季');
  assert.equal(pColon.baseTitle, '持械入宋');
  assert.equal(pColon.seasonNum, 4);

  const pAsciiColon = state.parseSeasonInfo('持械入宋: 第四季');
  assert.equal(pAsciiColon.baseTitle, '持械入宋');
  assert.equal(pAsciiColon.seasonNum, 4);
});

test('parseSeasonInfo extracts prefix, mid-title, and variant season markers without false positives', () => {
  const state = client(async () => response({}));

  const explicitCases = [
    // Prefix formats
    ['第二季燃春续昼', '燃春续昼', 2],
    ['第2季燃春续昼', '燃春续昼', 2],
    ['第二季：燃春续昼', '燃春续昼', 2],
    ['【第2季】燃春续昼', '燃春续昼', 2],
    ['第二季《燃春续昼》', '燃春续昼', 2],
    ['Season 2 燃春续昼', '燃春续昼', 2],
    ['S2：燃春续昼', '燃春续昼', 2],
    ['2季燃春续昼', '燃春续昼', 2],
    ['【二季】燃春续昼', '燃春续昼', 2],
    ['第二季爱在四季', '爱在四季', 2],
    // Mid-title formats
    ['燃春续昼第二季：破晓', '燃春续昼', 2],
    ['燃春续昼（第2季）之重逢', '燃春续昼', 2],
    ['【独播】第二季燃春续昼', '燃春续昼', 2],
    ['燃春续昼2：破晓', '燃春续昼', 2],
    // Additional suffix formats
    ['燃春续昼之第二季', '燃春续昼', 2],
    ['燃春续昼（二）', '燃春续昼', 2],
    ['燃春续昼[2]', '燃春续昼', 2],
    ['燃春续昼Ⅱ', '燃春续昼', 2],
    ['燃春续昼2', '燃春续昼', 2]
  ];

  for (const [title, expectedBase, expectedNum] of explicitCases) {
    const parsed = state.parseSeasonInfo(title);
    assert.equal(parsed.baseTitle, expectedBase, `baseTitle mismatch for "${title}"`);
    assert.equal(parsed.seasonNum, expectedNum, `seasonNum mismatch for "${title}"`);
    assert.equal(parsed.seasonLabel, `第${expectedNum}季`, `seasonLabel mismatch for "${title}"`);
    assert.equal(parsed.isExplicit, true, `isExplicit mismatch for "${title}"`);
  }

  const falsePositiveCases = [
    '四季如春',
    '第一部队',
    '第二季度财报',
    '走过四季的你',
    '重回1990',
    '重回80',
    '重返18',
    '燃春续昼（2024）',
    'S20Ultra'
  ];

  for (const title of falsePositiveCases) {
    const parsed = state.parseSeasonInfo(title);
    assert.equal(parsed.baseTitle, title, `should preserve full title for "${title}"`);
    assert.equal(parsed.seasonNum, 1, `should stay season 1 for "${title}"`);
    assert.equal(parsed.isExplicit, false, `should not be explicit for "${title}"`);
  }

  const onlySeason = state.parseSeasonInfo('第一季');
  assert.equal(onlySeason.baseTitle, '第一季');
  assert.equal(onlySeason.seasonNum, 1);
  assert.equal(onlySeason.isExplicit, false);
});

test('fetchRelatedSeasons links prefix, suffix, and mid-title seasons together', async () => {
  const searchKeywords = [];
  const searchResults = [
    { series_id: 's3', series_title: '第3季燃春续昼', episode_count: 70 },
    { series_id: 's1', series_title: '燃春续昼', episode_count: 60 },
    { series_id: 's4', series_title: '燃春续昼第四季：破晓', episode_count: 80 },
    { series_id: 's2', series_title: '第二季燃春续昼', episode_count: 65 },
    { series_id: 'other', series_title: '无关的短剧', episode_count: 50 }
  ];

  const makeState = () => client(async (url) => {
    if (url.startsWith('/api/search?')) {
      const kw = new URL(url, 'http://localhost').searchParams.get('keyword');
      searchKeywords.push(kw);
      return response({ results: searchResults, hasMore: false });
    }
    return response({});
  });

  // Start from prefix-season title 第二季燃春续昼
  const stateFromS2 = makeState();
  await stateFromS2.fetchRelatedSeasons({ series_id: 's2', series_title: '第二季燃春续昼', episode_count: 65 });
  assert.deepEqual(searchKeywords, ['燃春续昼']);
  assert.equal(stateFromS2.seriesBaseTitle.value, '燃春续昼');
  assert.deepEqual(
    JSON.parse(JSON.stringify(stateFromS2.relatedSeasons.value.map(s => [s.series_id, s.seasonNum, s.seasonLabel, s.total]))),
    [
      ['s1', 1, '第1季', 60],
      ['s2', 2, '第2季', 65],
      ['s3', 3, '第3季', 70],
      ['s4', 4, '第4季', 80]
    ]
  );

  // Start from plain title 燃春续昼
  const stateFromS1 = makeState();
  await stateFromS1.fetchRelatedSeasons({ series_id: 's1', series_title: '燃春续昼', episode_count: 60 });
  const s2Entry = stateFromS1.relatedSeasons.value.find(s => s.series_id === 's2');
  assert.ok(s2Entry, 'should find 第二季燃春续昼 starting from 燃春续昼');
  assert.equal(s2Entry.seasonNum, 2);
  assert.equal(s2Entry.isExplicit, true);
  assert.equal(s2Entry.total, 65);
});

test('fetchRelatedSeasons retrieves all seasons, deduplicates and sorts ascending 1 to N', async () => {
  const searchResultsPage1 = [
    { series_id: '10', series_title: '万妖图录传第十季', total: 80 },
    { series_id: '1', series_title: '万妖图录传第一季', total: 80 },
    { series_id: '14', series_title: '万妖图录传第十四季', total: 80 },
    { series_id: '2', series_title: '万妖图录传第二季', total: 80 },
    { series_id: '3', series_title: '万妖图录传第三季', total: 80 },
    { series_id: '4', series_title: '万妖图录传第四季', total: 80 },
    { series_id: '5', series_title: '万妖图录传第五季', total: 80 },
    { series_id: '6', series_title: '万妖图录传第六季', total: 80 },
    { series_id: '7', series_title: '万妖图录传第七季', total: 80 },
    { series_id: '8', series_title: '万妖图录传第八季', total: 80 }
  ];
  const searchResultsPage2 = [
    { series_id: '8', series_title: '万妖图录传第八季', total: 80 }, // Duplicate from upstream
    { series_id: '9', series_title: '万妖图录传第九季', total: 80 },
    { series_id: '11', series_title: '万妖图录传第十一季', total: 80 },
    { series_id: '12', series_title: '万妖图录传第十二季', total: 80 },
    { series_id: '13', series_title: '万妖图录传第十三季', total: 80 },
    { series_id: '999', series_title: '无关的短剧', total: 50 } // Should be filtered out
  ];

  const state = client(async (url) => {
    if (url.includes('page=1')) return response({ results: searchResultsPage1, hasMore: true });
    if (url.includes('page=2')) return response({ results: searchResultsPage2, hasMore: false });
    if (url.startsWith('/api/series/')) {
      const id = url.split('/').pop();
      return response({
        series_id: id,
        series_title: '万妖图录传第' + id + '季',
        episodes: [{ vid: id + '_1', vid_index: 1 }]
      });
    }
    return response({});
  });

  await state.openTheater({ series_id: '1', series_title: '万妖图录传第一季' });
  await state.fetchRelatedSeasons(state.activeSeries.value);

  assert.equal(state.seriesBaseTitle.value, '万妖图录传');
  assert.equal(state.relatedSeasons.value.length, 14);

  // Assert strictly ascending sorted order: Season 1 to Season 14
  for (let i = 0; i < 14; i++) {
    assert.equal(state.relatedSeasons.value[i].seasonNum, i + 1);
  }
});

test('selectSeason switches active drama in theater, closes modal and resets sidebar tab', async () => {
  let theaterOpenedWith = null;
  const state = client(async (url) => {
    if (url.endsWith('/related')) return response({ success: true, results: [] });
    if (url.startsWith('/api/series/')) {
      const id = url.split('/').pop();
      theaterOpenedWith = id;
      return response({
        series_id: id,
        series_title: '剧集第' + id + '季',
        episodes: [{ vid: id + '_1', vid_index: 1 }]
      });
    }
    return response({ results: [] });
  });

  state.activeSeries.value = { series_id: '1' };
  state.showSeasonsModal.value = true;
  state.sidebarTab.value = 'seasons';

  await state.selectSeason({ series_id: '2', series_title: '剧集第二季' });

  assert.equal(theaterOpenedWith, '2');
  assert.equal(state.showSeasonsModal.value, false);
  assert.equal(state.sidebarTab.value, 'episodes');
});

test('searchSeriesGlobally closes modal, exits theater and initiates search', async () => {
  let searchHandled = false;
  const state = client(async (url) => {
    if (url.startsWith('/api/search')) {
      searchHandled = true;
      return response({ results: [] });
    }
    return response({});
  });

  state.viewMode.value = 'theater';
  state.showSeasonsModal.value = true;
  state.seriesBaseTitle.value = '万妖图录传';

  state.searchSeriesGlobally('万妖图录传');

  assert.equal(state.showSeasonsModal.value, false);
  assert.equal(state.viewMode.value, 'catalog');
  assert.equal(state.searchKeyword.value, '万妖图录传');
  assert.equal(state.currentTab.value, 'search');
});

test('copyDramaTitle copies title to clipboard and gives feedback', async () => {
  let clipboardText = '';
  const state = client(async () => response({}), {
    navigator: {
      userAgent: '',
      clipboard: {
        writeText: async (t) => { clipboardText = t; }
      }
    }
  });

  state.activeSeries.value = { series_title: '万妖图录传第一季' };
  await state.copyDramaTitle();

  assert.equal(clipboardText, '万妖图录传第一季');
  assert.equal(state.titleCopied.value, true);
});

test('index.html and app.css include multi-season navigation and text selection styles', () => {
  const path = require('node:path');
  const html = fs.readFileSync(path.resolve(__dirname, '../../src/client/index.html'), 'utf-8');
  const css = fs.readFileSync(path.resolve(__dirname, '../../src/client/css/app.css'), 'utf-8');

  // 侧栏头部不再显示「系列全季」按钮，保留侧栏全季标签与面板
  assert.ok(!html.includes('sidebar-seasons-btn'), 'sidebar-seasons-btn must be removed from sidebar header');
  assert.ok(!html.includes('sidebar-seasons-row'), 'sidebar-seasons-row must be removed from sidebar header');
  assert.ok(html.includes('<span>相关剧集 ({{ relatedSeasons.length }})</span>'), 'Sidebar related series tab must remain without icon');

  // Verify sidebar view tabs and seasons panel
  assert.ok(html.includes('sidebar-view-tabs'), 'sidebar-view-tabs must be present');
  assert.ok(html.includes('sidebar-seasons-panel'), 'sidebar-seasons-panel must be present');

  // Verify copy title button in drama modal
  assert.ok(html.includes('modal-copy-btn'), 'modal-copy-btn must be present');
  assert.ok(html.includes('copyDramaTitle'), 'copyDramaTitle method must be bound');

  // Verify full seasons modal dialog and elegant playing tag
  assert.ok(html.includes('seasons-modal'), 'seasons-modal must be present');
  assert.ok(html.includes('showSeasonsModal'), 'showSeasonsModal state must control modal');
  assert.ok(html.includes('season-playing-tag'), 'season-playing-tag badge must be present');
  assert.ok(html.includes('playing-bars'), 'Audio equalizer playing bars must be present');

  // Verify CSS enables text selection for modals and descriptions
  assert.ok(css.includes('user-select: text'), 'app.css must allow text selection');
  assert.ok(css.includes('.drama-modal'), 'drama-modal must be styled for selectable text');
  assert.ok(css.includes('.seasons-modal'), 'seasons-modal styles must exist');
  assert.ok(css.includes('.season-playing-tag'), 'season-playing-tag styling must exist');
});

test('video resolution badge reflects loaded metadata dimensions and keyboard-hints are removed', () => {
  const path = require('node:path');
  const html = fs.readFileSync(path.resolve(__dirname, '../../src/client/index.html'), 'utf-8');
  const css = fs.readFileSync(path.resolve(__dirname, '../../src/client/css/app.css'), 'utf-8');

  // Verify keyboard-hints bar is removed
  assert.ok(!html.includes('class="keyboard-hints"'), 'keyboard-hints bar should be removed from index.html');

  // Verify resolution badge is in index.html and app.css
  assert.ok(html.includes('class="resolution-badge"'), 'resolution-badge should be present in index.html');
  assert.ok(css.includes('.resolution-badge'), '.resolution-badge styling should be in app.css');

  // Verify client resolution logic
  const state = client(async () => response({}));
  assert.equal(state.videoResolution.value.width, 0);
  assert.equal(state.resolutionText.value, '');

  state.videoEl.value = { videoWidth: 1080, videoHeight: 1920, duration: 100, volume: 1, pause() {} };
  state.onLoadedMetadata();
  assert.equal(state.videoResolution.value.width, 1080);
  assert.equal(state.videoResolution.value.height, 1920);
  assert.equal(state.resolutionText.value, '1080p');
  assert.ok(state.resolutionTitle.value.includes('1080 × 1920 (1080p)'));

  // Test horizontal 720p
  state.videoEl.value = { videoWidth: 1280, videoHeight: 720, pause() {} };
  state.onCanPlay();
  assert.equal(state.resolutionText.value, '720p');

  // Test 4K
  state.videoEl.value = { videoWidth: 3840, videoHeight: 2160, pause() {} };
  state.onCanPlay();
  assert.equal(state.resolutionText.value, '4K');

  // Test leaving theater resets resolution
  state.closeTheater();
  assert.equal(state.videoResolution.value.width, 0);
  assert.equal(state.resolutionText.value, '');
});

test('client detects unsupported HEVC pre-flight and appends hevc=0 to stream and prefetch URLs', async () => {
  const requests = [];
  const state = client(async url => {
    requests.push(url);
    return response({});
  }, {
    document: {
      documentElement: { classList: { add() {} } },
      createElement: tag => tag === 'video' ? { canPlayType: () => '' } : {}
    }
  });
  assert.equal(state.hevcSupported.value, false);
  state.activeEpisodes.value = [
    { vid: '101', vid_index: 1 },
    { vid: '102', vid_index: 2 },
    { vid: '103', vid_index: 3 }
  ];
  state.activeEpisodeIndex.value = 1;
  assert.match(state.currentStreamUrl.value, /[?&]hevc=0(?:&|$)/);

  state.isPlaying.value = true;
  state.duration.value = 60;
  state.videoEl.value = { currentTime: 40, playbackRate: 1, buffered: { length: 0 } };
  state.onTimeUpdate();
  assert.ok(requests.some(u => u.includes('/api/prefetch/102') && u.includes('hevc=0')));
});

test('client falls back to hevc=0 when runtime onCanPlay reports 0x0 video dimensions', () => {
  const state = client(async () => response({}), {
    document: {
      documentElement: { classList: { add() {} } },
      createElement: tag => tag === 'video' ? { canPlayType: () => 'probably' } : {}
    }
  });
  assert.equal(state.hevcSupported.value, true);
  state.activeEpisodes.value = [{ vid: '7705413806972734488', vid_index: 3 }];
  state.activeEpisodeIndex.value = 3;
  assert.doesNotMatch(state.currentStreamUrl.value, /hevc=0/);

  let playCalls = 0;
  state.videoEl.value = {
    videoWidth: 0,
    videoHeight: 0,
    duration: 82.45,
    currentTime: 1.5,
    play: async () => { playCalls++; },
    pause() {}
  };
  state.onCanPlay();
  assert.equal(state.hevcSupported.value, false);
  assert.match(state.currentStreamUrl.value, /hevc=0/);
  assert.equal(playCalls, 1);

  // Calling onCanPlay again with 0x0 after fallback must not loop or re-trigger play
  state.onCanPlay();
  assert.equal(playCalls, 1);
});

test('shortcut guide rows use a fixed key column so wrapped descriptions stay aligned', () => {
  const css = fs.readFileSync(require.resolve('../../src/client/css/app.css'), 'utf8');
  assert.match(css, /\.shortcut-item\s*\{[^}]*align-items:\s*flex-start/);
  assert.match(css, /\.shortcut-item\s*\{[^}]*gap:\s*14px/);
  assert.match(css, /\.shortcut-item \.keys\s*\{[^}]*flex:\s*0 0 116px/);
  assert.match(css, /\.shortcut-item \.desc\s*\{[^}]*min-width:\s*0/);
});

test('repeated ArrowLeft accumulates rewinds even before the media element reports the seek', () => {
  const listeners = {};
  let now = 1000;
  const state = client(async () => response([]), {
    Date: class { static now() { return now; } },
    window: { addEventListener: (name, fn) => { listeners[name] = fn; }, removeEventListener() {} }
  });
  state.mountForTest();
  state.viewMode.value = 'theater';
  state.duration.value = 200;
  // 模拟浏览器 seek 尚未生效：读取 currentTime 仍返回旧位置
  let reported = 100;
  const video = {
    get currentTime() { return reported; },
    set currentTime(_) { /* seek 异步完成前不更新读取值 */ },
    paused: false,
    play() { return Promise.resolve(); }
  };
  state.videoEl.value = video;
  const tap = () => {
    listeners.keydown({ target: { tagName: 'DIV' }, code: 'ArrowLeft', key: 'ArrowLeft', preventDefault() {} });
    listeners.keyup({ code: 'ArrowLeft', key: 'ArrowLeft' });
  };
  tap();
  assert.equal(state.currentTime.value, 90);
  tap();
  assert.equal(state.currentTime.value, 80);
  tap();
  assert.equal(state.currentTime.value, 70);
  assert.equal(reported, 100); // 媒体元素本身确实尚未完成 seek

  // 超过累计窗口后重新以媒体元素当前位置为准
  now += 2000;
  reported = 60;
  tap();
  assert.equal(state.currentTime.value, 50);
});

test('playback stall auto-retries with a bounded budget and a stable buffer does not retry', () => {
  let now = 1000;
  const logs = [];
  let loads = 0;
  const state = client(async (url, options) => {
    if (url === '/api/client-log') logs.push(JSON.parse(options.body));
    return response({});
  }, {
    Date: class { static now() { return now; } },
    window: { addEventListener() {}, removeEventListener() {} }
  });
  state.viewMode.value = 'theater';
  state.isPlaying.value = true;
  state.duration.value = 100;
  state.activeEpisodes.value = [{ vid: '101', vid_index: 1 }];
  state.activeEpisodeIndex.value = 1;
  const video = {
    currentTime: 20, paused: false, buffered: { length: 0 },
    readyState: 3, networkState: 1,
    load() { loads++; }, play() { return Promise.resolve(); }
  };
  state.videoEl.value = video;
  state.notePlaybackProgress();

  state.checkPlaybackStall();
  assert.equal(loads, 0);

  // 缓冲末端仍在增长：视为正常慢速加载
  video.buffered = { length: 1, end: () => 30 };
  now += 9000;
  state.checkPlaybackStall();
  assert.equal(loads, 0);

  // 缓冲不再增长且进度冻结：触发第一次自动重试，并从停滞位置续播
  now += 9000;
  state.checkPlaybackStall();
  assert.equal(loads, 1);
  assert.match(state.currentStreamUrl.value, /refresh=1/);
  assert.equal(logs.filter(l => /播放停滞，自动重试 1\/2/.test(l.message)).length, 1);
  assert.ok(logs.some(l => /pos=20\.0\/100\.0/.test(l.message)), '日志需要保留可诊断的进度与状态元数据');

  now += 9000;
  state.checkPlaybackStall();
  assert.equal(loads, 2);
  now += 9000;
  state.checkPlaybackStall();
  assert.equal(loads, 2); // 上限后不再重试
  assert.match(state.videoErrorMessage.value, /自动重试未恢复/);
  assert.equal(logs.filter(l => l.level === 'ERROR' && /已达上限/.test(l.message)).length, 1);

  // 进度恢复后预算清零，后续新的停滞可以再次重试
  video.currentTime = 25;
  state.onTimeUpdate();
  state.videoErrorMessage.value = '';
  now += 9000;
  state.checkPlaybackStall();
  assert.equal(loads, 3);
  assert.equal(state.videoErrorMessage.value, '');
});

test('initial load stall retries before metadata arrives and resets budget on episode change', () => {
  let now = 1000;
  const logs = [];
  let loads = 0;
  const state = client(async (url, options) => {
    if (url === '/api/client-log') logs.push(JSON.parse(options.body));
    return response({});
  }, {
    Date: class { static now() { return now; } },
    window: { addEventListener() {}, removeEventListener() {} }
  });
  state.viewMode.value = 'theater';
  state.isPlaying.value = true;
  state.duration.value = 0; // 元数据未到达，原看门狗会因 duration<=0 直接跳过
  state.activeEpisodes.value = [{ vid: '101', vid_index: 1 }, { vid: '102', vid_index: 2 }];
  state.activeEpisodeIndex.value = 1;
  const video = {
    currentTime: 0, paused: false, buffered: { length: 0 },
    readyState: 0, networkState: 2, duration: 100,
    videoWidth: 1080, videoHeight: 1920, volume: 1, muted: false, playbackRate: 1,
    load() { loads++; }, play() { return Promise.resolve(); }
  };
  state.videoEl.value = video;
  state.notePlaybackProgress();
  state.resetStallWatchdog(); // 切集时启动首帧计时

  now += 9000;
  state.checkPlaybackStall();
  assert.equal(loads, 1);
  assert.match(state.currentStreamUrl.value, /refresh=1/);
  assert.equal(logs.filter(l => /首帧加载停滞，自动重试 1\/2/.test(l.message)).length, 1);
  assert.ok(logs.some(l => /phase=initial/.test(l.message) && /waitedMs=9000/.test(l.message)),
    '日志需要保留首帧阶段的诊断元数据，避免再次出现无法定位的卡死');

  now += 9000;
  state.checkPlaybackStall();
  assert.equal(loads, 2);

  now += 9000;
  state.checkPlaybackStall();
  assert.equal(loads, 2); // 上限后不再重试
  assert.match(state.videoErrorMessage.value, /无法加载/);
  assert.equal(logs.filter(l => l.level === 'ERROR' && /首帧加载停滞，自动重试已达上限/.test(l.message)).length, 1);

  // 切集后预算清零，新的首帧停滞可再次自动重试
  state.videoErrorMessage.value = '';
  state.switchEpisode({ vid_index: 2, vid: '102' });
  state.videoEl.value = video;
  state.onPlay(); // 切集后新 video 的 play 事件会重新置 isPlaying=true
  now += 9000;
  state.checkPlaybackStall();
  assert.equal(loads, 3);
  assert.equal(logs.filter(l => /首帧加载停滞，自动重试 1\/2/.test(l.message)).length, 2);
});

test('progress save failure surfaces the server error instead of a misleading directory hint', async () => {
  const state = client(async url => {
    if (url === '/api/progress') return { ok: false, status: 500, json: async () => ({ error: '本地数据文件损坏，已自动隔离，请重试' }) };
    if (url === '/api/search-history') return response([]);
    return response({ series_id: '1', episodes: [{ vid: '11', vid_index: 1 }] });
  });
  await state.openTheater({ series_id: '1', series_title: '测试剧' });
  state.videoEl.value = { duration: 100, currentTime: 3, buffered: { length: 0 }, paused: false,
    pause() {}, play() { return Promise.resolve(); } };
  state.onLoadedMetadata();
  state.onPause();
  await new Promise(resolve => setImmediate(resolve));
  assert.match(state.toastText.value, /本地数据文件损坏/);
  assert.doesNotMatch(state.toastText.value, /数据目录是否可写/);
});

test('openTheater enters theater immediately with preliminary metadata and supports retry on failure', async () => {
  let resolveSeries;
  let seriesCalls = 0;
  const state = client(url => {
    if (url.startsWith('/api/series/')) {
      seriesCalls++;
      return new Promise(resolve => { resolveSeries = resolve; });
    }
    return response({ success: true, items: [] });
  });

  const drama = {
    series_id: '7671966197985856536',
    series_title: '持械入宋',
    cover: 'https://img.test/song.jpg',
    episode_count: 100,
    description: '现代小队穿越宋朝'
  };

  const pending = state.openTheater(drama);
  assert.equal(state.viewMode.value, 'theater');
  assert.equal(state.loadingSeries.value, true);
  assert.equal(state.isBuffering.value, true);
  assert.equal(state.activeSeries.value.series_title, '持械入宋');
  assert.equal(state.activeSeries.value.total, 100);
  assert.equal(state.currentStreamUrl.value, '');

  // While loadingSeries is true, video error and stall checks must not fire prematurely
  state.onVideoError({ target: state.videoEl.value });
  assert.equal(state.videoErrorMessage.value, '');
  state.isPlaying.value = true;
  state.checkPlaybackStall();
  assert.equal(state.videoErrorMessage.value, '');

  // Simulate series fetch failure -> clear loading/buffering and show retryable error
  resolveSeries(response({ error: '剧集加载超时' }));
  await pending;
  assert.equal(state.loadingSeries.value, false);
  assert.equal(state.isBuffering.value, false);
  assert.match(state.videoErrorMessage.value, /加载剧集失败：剧集加载超时/);
  assert.match(state.videoErrorMessage.value, /请稍后重试/);

  // Retrying before episodes exist re-invokes openTheater for the same drama
  const retried = state.retryCurrentEpisode();
  assert.equal(seriesCalls, 2);
  assert.equal(state.loadingSeries.value, true);
  assert.equal(state.videoErrorMessage.value, '');
  resolveSeries(response({
    series_id: '7671966197985856536',
    series_title: '持械入宋：第一季',
    total: 100,
    episodes: [{ vid: '9001', vid_index: 1, title: '第 1 集' }]
  }));
  await retried;
  assert.equal(state.loadingSeries.value, false);
  assert.equal(state.activeEpisodes.value.length, 1);
  assert.equal(state.currentStreamUrl.value, '/api/stream/9001');

  const html = fs.readFileSync(require.resolve('../../src/client/index.html'), 'utf8');
  assert.match(html, /:src="currentStreamUrl \|\| undefined"/);
  assert.match(html, /正在加载剧集信息\.\.\./);
  assert.match(html, /sidebar-episodes-loading/);
});

test('settings menu keeps only logged-in devices, GitHub repo, update check and disclaimer', async () => {
  const state = client(async () => response({}));
  const html = fs.readFileSync(require.resolve('../../src/client/index.html'), 'utf8');
  const start = html.indexOf('<div v-if="showAppMenu" class="header-dropdown-menu"');
  const end = html.indexOf('</header>', start);
  const menu = html.slice(start, end);
  assert.ok(menu.includes('已登录设备'));
  assert.ok(menu.includes('GitHub 项目主页'));
  assert.ok(menu.includes('手动更新接口'));
  assert.ok(menu.includes('免责声明'));
  for (const removed of ['随机连播：', '更换设备信息', '快捷键指南', '打开日志目录', '查看运行日志', '关于 红果开源播放器']) {
    assert.ok(!menu.includes(removed), `菜单不应包含 ${removed}`);
  }
  assert.ok(!menu.includes('手工检查更新'));
  if (false) {
  }
  assert.equal(state.showDisclaimerModal.value, false);
  state.openDisclaimerModal();
  assert.equal(state.showDisclaimerModal.value, true);
  state.closeDisclaimerModal();
  assert.equal(state.showDisclaimerModal.value, false);
  const disclaimerStart = html.indexOf('aria-label="免责声明"');
  assert.ok(disclaimerStart > 0);
  const disclaimer = html.slice(disclaimerStart, html.indexOf('</div>', html.indexOf('免责声明弹窗') + 10) + 500);
  assert.ok(html.includes('第三方开源播放器'));
  assert.ok(html.includes('同意本免责声明'));
});

test('resetDevice registers a new identity', async () => {
  const calls = [];
  const state = client(async (url, options) => {
    calls.push({ url, options });
    if (url === '/api/device/reset') {
      return response({ success: true, device: { device_id: '222', iid: '333' } });
    }
    return response({});
  });
  state.showAppMenu.value = true;
  await state.resetDevice();
  assert.equal(calls[0].url, '/api/device/reset');
  assert.equal(calls[0].options.method, 'POST');
  assert.equal(state.currentDeviceId.value, '222');
  assert.equal(state.showAppMenu.value, false);
  assert.equal(state.isResettingDevice.value, false);
});

test('P captures once per press in the desktop theater and leaves playback alone', async () => {
  const listeners = {};
  const saved = [];
  const video = { currentSrc: '/api/stream/2', videoWidth: 720, videoHeight: 1280, readyState: 3, currentTime: 12, paused: true };
  const state = client(async () => response([]), {
    window: {
      addEventListener(name, fn) { listeners[name] = fn; },
      async captureFrameBurst(el, url) {
        assert.equal(el, video);
        assert.equal(url, video.currentSrc);
        return Array(11).fill({});
      },
      async saveFrameBurst(episode, frames) { saved.push(episode); return frames.length; }
    }
  });
  state.mountForTest();
  state.videoEl.value = video;
  const press = (options = {}) => listeners.keydown({ key: 'p', preventDefault() {}, ...options });
  press();
  state.viewMode.value = 'theater';
  for (const flag of ['repeat', 'isComposing', 'metaKey', 'ctrlKey', 'shiftKey', 'altKey']) press({ [flag]: true });
  press({ target: { tagName: 'INPUT', type: 'text' } });
  state.showShortcutsModal.value = true;
  press();
  state.showShortcutsModal.value = false;
  video.seeking = true;
  press();
  assert.match(state.toastText.value, /尚未就绪/);
  video.seeking = false;
  state.activeEpisodeIndex.value = 2;
  press();
  press();
  state.activeEpisodeIndex.value = 3;
  await new Promise(resolve => setImmediate(resolve));
  assert.deepEqual(saved, [2]);
  assert.match(state.toastText.value, /11 张.*图片\/hongguo/);
  assert.equal(video.currentTime, 12);
  assert.equal(video.paused, true);
  video.paused = false;
  press({ key: 'P' });
  await new Promise(resolve => setImmediate(resolve));
  assert.deepEqual(saved, [2, 3]);
  assert.equal(video.paused, false);
});

test('auto flow skips swiped series, supports prev within session, and persists 3-day local swiped cache', async () => {
  const results = ['1', '2', '3', '4'].map(id => ({ series_id: id, series_title: `剧${id}`, episode_count: 1 }));
  const state = client(async (url, options) => {
    if (url.startsWith('/api/catalog')) return response({ results, hasMore: false });
    if (url.startsWith('/api/series/')) {
      const id = decodeURIComponent(url.split('/').pop());
      return response({ series_id: id, series_title: `剧${id}`, episodes: [{ vid: `${id}1`, vid_index: 1 }] });
    }
    return response({});
  });
  await state.startAutoFlow('ai-drama');
  assert.equal(state.activeSeries.value.series_id, '1');
  assert.equal(state.autoFlowActive.value, true);
  await state.playNextSeriesFlow();
  assert.equal(state.activeSeries.value.series_id, '2');
  assert.equal(state.isSeriesSwiped('1'), true);
  await state.playPrevSeriesFlow();
  assert.equal(state.activeSeries.value.series_id, '1');
  assert.equal(state.isSeriesSwiped('1'), true, 'prev does not clear or expire swiped record');
  await state.playNextSeriesFlow();
  assert.equal(state.activeSeries.value.series_id, '2');
  state.handleGlobalWheel({ deltaY: 120, preventDefault() {} });
  await new Promise(resolve => setImmediate(resolve));
  assert.equal(state.activeSeries.value.series_id, '3');
  assert.equal(state.isSeriesSwiped('2'), true);
  state.handleGlobalWheel({ deltaY: 120, preventDefault() {} });
  await new Promise(resolve => setImmediate(resolve));
  assert.equal(state.activeSeries.value.series_id, '3', 'wheel burst lock prevents duplicate switches');
  await state.startAutoFlow('ai-drama');
  assert.equal(state.activeSeries.value.series_id, '3', 'new session excludes 1 and 2 but not current 3');
  assert.equal(state.isSeriesSwiped('3'), false);
});

test('expired local swiped records are removed and no longer excluded', () => {
  const store = { hongguo_swiped_series_v1: JSON.stringify({ old: 1000 }) };
  const state = client(async () => response({}), {
    localStorage: {
      getItem: key => store[key] ?? null,
      setItem: (key, value) => { store[key] = String(value); },
    },
  });
  assert.equal(state.isSeriesSwiped('old'), false);
  assert.deepEqual(JSON.parse(store.hongguo_swiped_series_v1), {});
  state.markSeriesSwiped('new');
  assert.equal(state.isSeriesSwiped('new'), true);
});

test('auto flow immersive view enters detail from title bar and returns without stopping playback', async () => {
  const state = client(async (url) => {
    if (url.startsWith('/api/catalog')) return response({ results: [{ series_id: '9', series_title: '测试剧', episode_count: 1 }], hasMore: false });
    if (url.startsWith('/api/series/')) return response({ series_id: '9', series_title: '测试剧', total: 1, episodes: [{ vid: '91', vid_index: 1 }] });
    return response({});
  });
  await state.startAutoFlow('ai-drama');
  assert.equal(state.flowImmersive.value, true);
  assert.equal(state.flowDetailOpen.value, false);
  state.enterFlowDetail();
  assert.equal(state.flowImmersive.value, false);
  assert.equal(state.flowDetailOpen.value, true);
  state.closeTheater();
  assert.equal(state.flowDetailOpen.value, false);
  assert.equal(state.flowImmersive.value, true);
  assert.equal(state.viewMode.value, 'theater');
  assert.equal(state.autoFlowActive.value, true);
  assert.equal(state.activeSeries.value.series_id, '9');
});

test('auto flow home cannot be exited and has no legacy stopped screen', async () => {
  const html = fs.readFileSync(require.resolve('../../src/client/index.html'), 'utf8');
  assert.ok(!html.includes('已退出自动播放') && !html.includes('继续自动播放') && !html.includes('flowStopped'));
  const state = client(async (url) => {
    if (url.startsWith('/api/catalog')) return response({ results: [{ series_id: '9', series_title: '测试剧', episode_count: 1 }], hasMore: false });
    if (url.startsWith('/api/series/')) return response({ series_id: '9', series_title: '测试剧', total: 1, episodes: [{ vid: '91', vid_index: 1 }] });
    return response({});
  });
  await state.startAutoFlow('recommend');
  assert.equal(state.flowImmersive.value, true);
  state.closeTheater();
  assert.equal(state.viewMode.value, 'theater');
  assert.equal(state.autoFlowActive.value, true);
  assert.equal(state.flowImmersive.value, true);
  assert.equal(state.activeSeries.value.series_id, '9');
  state.enterFlowDetail();
  assert.equal(state.flowDetailOpen.value, true);
  state.closeTheater();
  assert.equal(state.viewMode.value, 'theater');
  assert.equal(state.flowDetailOpen.value, false);
  assert.equal(state.flowImmersive.value, true);
});

test('home auto-flow enters detail after current episode ends and plays next episode there', async () => {
  const state = client(async url => {
    if (url.startsWith('/api/catalog')) {
      return response({ results: [{ series_id: '1', series_title: '测试剧', episode_count: 3 }], hasMore: false });
    }
    if (url.startsWith('/api/series/')) {
      return response({
        series_id: '1', series_title: '测试剧', total: 3,
        episodes: [{ vid: '11', vid_index: 1 }, { vid: '12', vid_index: 2 }, { vid: '13', vid_index: 3 }],
      });
    }
    if (String(url).startsWith('/api/danmaku/')) return response({ success: true, items: [] });
    if (String(url).startsWith('/api/comments')) return response({ success: true, items: [] });
    if (url.endsWith('/related')) return response({ success: true, results: [] });
    return response({});
  });
  state.currentTab.value = 'recommend';
  await state.startAutoFlow('recommend');
  assert.equal(state.flowImmersive.value, true);
  assert.equal(state.flowDetailOpen.value, false);
  const video = { duration: 10, currentTime: 10, buffered: { length: 0 }, paused: false, pause() {}, play() { return Promise.resolve(); } };
  state.videoEl.value = video;
  state.activeEpisodeIndex.value = 1;

  // 主页播放完第一集：自动进入详情页并继续播放第 2 集
  state.onEnded({ target: video });
  await new Promise(r => setImmediate(r));
  await new Promise(r => setImmediate(r));
  assert.equal(state.flowDetailOpen.value, true);
  assert.equal(state.flowImmersive.value, false);
  assert.equal(state.viewMode.value, 'theater');
  assert.equal(state.activeEpisodeIndex.value, 2);

  // 从详情页返回主页后，当前集播完同样进入详情页继续下一集
  state.closeTheater();
  assert.equal(state.flowDetailOpen.value, false);
  assert.equal(state.flowImmersive.value, true);
  state.onEnded({ target: video });
  await new Promise(r => setImmediate(r));
  await new Promise(r => setImmediate(r));
  assert.equal(state.flowDetailOpen.value, true);
  assert.equal(state.activeEpisodeIndex.value, 3);

  // 当前已是最后一集：进入详情页，不切到下一部
  state.closeTheater();
  const seriesBefore = state.activeSeries.value.series_id;
  state.onEnded({ target: video });
  await new Promise(r => setImmediate(r));
  assert.equal(state.flowDetailOpen.value, true);
  assert.equal(state.activeSeries.value.series_id, seriesBefore);
});

test('autoplay attempts normal playback without switching to muted fallback when blocked', async () => {
  let plays = 0;
  const video = {
    muted: false, volume: 0.8, paused: true,
    play() {
      plays += 1;
      const err = new Error('play() failed because the user did not interact');
      err.name = 'NotAllowedError';
      return Promise.reject(err);
    },
    pause() {},
  };
  const state = client(async (url) => {
    if (url.startsWith('/api/series/')) return response({ series_id: '5', series_title: '自动播放剧', episodes: [{ vid: '51', vid_index: 1 }] });
    return response({});
  });
  state.videoEl.value = video;
  await state.openTheater({ series_id: '5', series_title: '自动播放剧' });
  await new Promise(resolve => setImmediate(resolve));
  await new Promise(resolve => setImmediate(resolve));
  assert.equal(plays, 1);
  assert.equal(video.muted, false);
  assert.equal(state.isMuted.value, false);
  assert.equal(state.toastText.value, '');
});

test('auto flow first open waits for a click, while swiping to next series starts playback directly', async () => {
  let plays = 0;
  let pauses = 0;
  const video = { muted: false, paused: true, play() { plays += 1; this.paused = false; return Promise.resolve(); }, pause() { pauses += 1; this.paused = true; } };
  const state = client(async (url) => {
    if (url.startsWith('/api/catalog')) return response({ results: [{ series_id: '1', series_title: '第一部' }, { series_id: '2', series_title: '第二部' }], hasMore: false });
    if (url.startsWith('/api/series/')) {
      const id = decodeURIComponent(url.split('/').pop());
      return response({ series_id: id, series_title: `第${id}部`, episodes: [{ vid: `${id}1`, vid_index: 1 }] });
    }
    return response({});
  });
  state.videoEl.value = video;
  await state.startAutoFlow('ai-drama');
  assert.equal(plays, 0, '首次打开不自动播放');
  assert.ok(pauses >= 1);
  assert.equal(state.isPlaying.value, false);
  await state.playNextSeriesFlow();
  assert.equal(plays, 1, '下滑切换下一部直接播放');
  await state.startAutoFlow('ai-drama');
  assert.equal(plays, 1, '重新打开/刷新后仍然先暂停，等待点击');
  assert.equal(state.isPlaying.value, false);
});

test('home flow prefetches first episodes of current + next 5 series, while detail page keeps next-episode prefetch', async () => {
  const calls = [];
  const vids = [];
  const state = client(async (url, options) => {
    calls.push({ url, options });
    if (url === '/api/config') return response({ prefetchNext: 2 });
    if (url.startsWith('/api/catalog')) return response({ results: ['1','2','3','4','5','6','7'].map(id => ({ series_id: id, series_title: `剧${id}` })), hasMore: false });
    if (url.startsWith('/api/series/')) {
      const id = decodeURIComponent(url.split('/').pop());
      return response({ series_id: id, series_title: `剧${id}`, total: 2, episodes: [{ vid: `${id}1`, vid_index: 1 }, { vid: `${id}2`, vid_index: 2 }] });
    }
    if (url === '/api/prefetch-home') {
      const body = JSON.parse(options.body);
      if (body.vids?.length) vids.push(...body.vids);
      return response({ ok: true });
    }
    return response({});
  });
  await state.startAutoFlow('ai-drama');
  await new Promise(resolve => setImmediate(resolve));
  await new Promise(resolve => setImmediate(resolve));
  assert.deepEqual(vids, ['11', '21', '31', '41', '51', '61']);
  assert.equal(calls.some(c => c.url.startsWith('/api/prefetch-media/')), false);
  assert.equal(calls.some(c => c.url.startsWith('/api/prefetch/')), false);

  const video = { currentTime: 5, playbackRate: 1, buffered: { length: 0 } };
  state.videoEl.value = video;
  state.isPlaying.value = true;
  state.duration.value = 100;
  state.onTimeUpdate();
  assert.equal(calls.some(c => c.url.startsWith('/api/prefetch-media/')), false, '首页不预取当前部的下一集');
  assert.doesNotMatch(state.currentStreamUrl.value, /next_vid=/);

  const homeStreamUrl = state.currentStreamUrl.value;
  assert.doesNotMatch(homeStreamUrl, /next_vid=/);
  state.enterFlowDetail();
  assert.equal(state.currentStreamUrl.value, homeStreamUrl, '切换详情页不改变视频地址，避免重建视频');
  state.onTimeUpdate();
  assert.equal(calls.some(c => c.url === '/api/prefetch-media/12'), true, '详情页继续预取下一集');
});

test('switching between home flow and detail auto-plays and keeps current series episode', async () => {
  let plays = 0;
  const video = {
    paused: true,
    play() { plays += 1; this.paused = false; return Promise.resolve(); },
    pause() { this.paused = true; }
  };
  const state = client(async (url) => {
    if (url.startsWith('/api/catalog')) return response({ results: [{ series_id: '1', series_title: '测试剧' }], hasMore: false });
    if (url.startsWith('/api/series/')) return response({ series_id: '1', series_title: '测试剧', total: 10, episodes: Array.from({ length: 10 }, (_, i) => ({ vid: `1${i + 1}`, vid_index: i + 1 })) });
    return response({});
  });
  state.videoEl.value = video;
  await state.startAutoFlow('ai-drama');
  assert.equal(plays, 0);
  state.activeEpisodeIndex.value = 8;
  const streamUrl8 = state.currentStreamUrl.value;
  assert.match(streamUrl8, /\/api\/stream\/18$/);
  state.enterFlowDetail();
  assert.equal(state.flowDetailOpen.value, true);
  assert.equal(video.paused, false, '进入详情页自动播放');
  assert.equal(state.activeEpisodeIndex.value, 8);
  assert.equal(state.currentStreamUrl.value, streamUrl8);
  video.paused = true;
  state.closeTheater();
  assert.equal(state.flowDetailOpen.value, false);
  assert.equal(state.flowImmersive.value, true);
  assert.equal(video.paused, false, '返回主页自动播放');
  assert.equal(state.activeEpisodeIndex.value, 8, '返回主页保持第 8 集');
  assert.equal(state.currentStreamUrl.value, streamUrl8, '返回主页不重新加载视频');
});

test('mouse side back button returns from detail page to home flow', async () => {
  const state = client(async (url) => {
    if (url.startsWith('/api/catalog')) return response({ results: [{ series_id: '1', series_title: '测试剧' }], hasMore: false });
    if (url.startsWith('/api/series/')) return response({ series_id: '1', series_title: '测试剧', total: 2, episodes: [{ vid: '11', vid_index: 1 }, { vid: '12', vid_index: 2 }] });
    return response({});
  });
  await state.startAutoFlow('ai-drama');
  state.enterFlowDetail();
  assert.equal(state.flowDetailOpen.value, true);
  let prevented = 0;
  state.handleGlobalMouseBack({ button: 3, preventDefault() { prevented += 1; }, stopPropagation() {} });
  assert.equal(prevented, 1);
  assert.equal(state.flowDetailOpen.value, false);
  assert.equal(state.flowImmersive.value, true);
  assert.equal(state.viewMode.value, 'theater');
  assert.equal(state.activeSeries.value.series_id, '1');
});

test('wheel over open volume popup adjusts volume without switching series', () => {
  const state = client(async () => response([]));
  state.showVolumeSlider.value = true;
  state.volume.value = 1;
  state.videoEl.value = { volume: 1, muted: false };
  const target = { closest: selector => selector === '.volume-popup' ? {} : null };
  let prevented = 0;
  state.handleGlobalWheel({ deltaY: 120, target, preventDefault() { prevented += 1; } });
  assert.equal(prevented, 1);
  assert.equal(state.volume.value, 0.99);
  assert.equal(state.videoEl.value.volume, 0.99);
  state.handleGlobalWheel({ deltaY: 120, target, preventDefault() {} });
  assert.equal(state.volume.value, 0.98);
  state.handleGlobalWheel({ deltaY: -120, target, preventDefault() {} });
  assert.equal(state.volume.value, 0.99);
  state.handleGlobalWheel({ deltaY: -120, target, preventDefault() {} });
  assert.equal(state.volume.value, 1);
});

test('detail page up/down and wheel navigate episodes across series boundaries, restoring saved episode when available', async () => {
  const episodes = (id, count) => Array.from({ length: count }, (_, i) => ({ vid: `${id}${i + 1}`, vid_index: i + 1 }));
  const state = client(async (url) => {
    if (url.startsWith('/api/catalog')) return response({ results: [
      { series_id: '1', series_title: '剧1' }, { series_id: '2', series_title: '剧2' }, { series_id: '3', series_title: '剧3' }
    ], hasMore: false });
    if (url.startsWith('/api/series/')) {
      const id = decodeURIComponent(url.split('/').pop());
      if (id === '1') return response({ series_id: '1', series_title: '剧1', total: 3, episodes: episodes('1', 3) });
      if (id === '2') return response({ series_id: '2', series_title: '剧2', total: 4, episodes: episodes('2', 4), saved_progress: { episode_index: 3, position_sec: 0 } });
      return response({ series_id: '3', series_title: '剧3', total: 2, episodes: episodes('3', 2) });
    }
    return response({});
  });
  await state.startAutoFlow('ai-drama');
  state.enterFlowDetail();
  assert.equal(state.activeSeries.value.series_id, '1');
  assert.equal(state.activeEpisodeIndex.value, 1);

  // 详情页滚轮向下 = 下一集，不是下一部
  state.handleGlobalWheel({ deltaY: 120, target: { closest: () => null }, preventDefault() {} });
  assert.equal(state.activeSeries.value.series_id, '1');
  assert.equal(state.activeEpisodeIndex.value, 2);

  // 第一集再往上是上一部（无上一部时保持）
  state.activeEpisodeIndex.value = 1;
  state.playPrevDetailEpisode();
  await new Promise(resolve => setImmediate(resolve));
  assert.equal(state.activeSeries.value.series_id, '1');

  // 最后集再往下 = 下一部；下一部有播放记录则回到记录的第 3 集
  state.activeEpisodeIndex.value = 3;
  state.playNextDetailEpisode();
  for (let i = 0; i < 5; i += 1) await new Promise(resolve => setImmediate(resolve));
  assert.equal(state.activeSeries.value.series_id, '2');
  assert.equal(state.activeEpisodeIndex.value, 3);

  // 下一部无记录 → 默认第一集
  state.activeEpisodeIndex.value = 4;
  state.playNextDetailEpisode();
  for (let i = 0; i < 5; i += 1) await new Promise(resolve => setImmediate(resolve));
  assert.equal(state.activeSeries.value.series_id, '3');
  assert.equal(state.activeEpisodeIndex.value, 1);

  // 第一集再往上 = 上一部；上一部有播放记录则回到记录的第 3 集
  state.playPrevDetailEpisode();
  for (let i = 0; i < 5; i += 1) await new Promise(resolve => setImmediate(resolve));
  assert.equal(state.activeSeries.value.series_id, '2');
  assert.equal(state.activeEpisodeIndex.value, 3);
});

test('home flow automatically loads the next catalog page when current page candidates are exhausted', async () => {
  const pages = {
    1: { results: [{ series_id: '1', series_title: '剧1' }, { series_id: '2', series_title: '剧2' }], hasMore: true },
    2: { results: [{ series_id: '3', series_title: '剧3' }], hasMore: false },
  };
  const state = client(async (url) => {
    if (url.startsWith('/api/catalog')) {
      const page = Number(new URL(url, 'http://x').searchParams.get('page'));
      return response(pages[page] || { results: [], hasMore: false });
    }
    if (url.startsWith('/api/series/')) {
      const id = decodeURIComponent(url.split('/').pop());
      return response({ series_id: id, series_title: `剧${id}`, total: 1, episodes: [{ vid: `${id}1`, vid_index: 1 }] });
    }
    return response({});
  });
  await state.startAutoFlow('ai-drama');
  assert.equal(state.activeSeries.value.series_id, '1');
  await state.playNextSeriesFlow();
  assert.equal(state.activeSeries.value.series_id, '2');
  await state.playNextSeriesFlow();
  assert.equal(state.activeSeries.value.series_id, '3', '当前页刷完后自动加载下一页');
});

test('rapid consecutive home navigation does not wait for video/detail loading before advancing', async () => {
  const pending = new Map();
  const state = client(async (url) => {
    if (url.startsWith('/api/catalog')) return response({ results: ['1', '2', '3'].map(id => ({ series_id: id, series_title: `剧${id}` })), hasMore: false });
    if (url.startsWith('/api/series/')) {
      const id = decodeURIComponent(url.split('/').pop());
      if (id === '1') return response({ series_id: id, series_title: `剧${id}`, episodes: [{ vid: `${id}1`, vid_index: 1 }] });
      return new Promise(resolve => pending.set(id, resolve));
    }
    return response({});
  });
  await state.startAutoFlow('ai-drama');
  assert.equal(state.activeSeries.value.series_id, '1');
  const first = state.playNextSeriesFlow();
  const second = state.playNextSeriesFlow();
  await Promise.all([first, second]);
  assert.equal(state.activeSeries.value.series_id, '3', '连续两次切换无需等待第 2 部详情/视频加载完成');
  pending.get('2')?.(response({ series_id: '2', series_title: '剧2', episodes: [{ vid: '21', vid_index: 1 }] }));
  pending.get('3')?.(response({ series_id: '3', series_title: '剧3', episodes: [{ vid: '31', vid_index: 1 }] }));
});

test('related series prefers official related works: same series seasons sorted first, then same-IP works', async () => {
  let searchCalled = false;
  const state = client(async (url) => {
    if (url === '/api/series/1/related') {
      return response({
        success: true,
        results: [
          { series_id: 'ipB', series_title: '同IP新剧', content_type: 1004, season_index: 0, season_label: '', total: 30 },
          { series_id: '3', series_title: '某剧第三季', content_type: 1004, season_index: 3, season_label: '第3季', total: 20 },
          { series_id: 'ipA', series_title: '某剧番外篇', content_type: 1004, season_index: 0, season_label: '', total: 10 },
          { series_id: '2', series_title: '某剧第二季', content_type: 1004, season_index: 2, season_label: '第2季', total: 25 },
          { series_id: '1', series_title: '某剧第一季', content_type: 1004, season_index: 1, season_label: '第1季', total: 24 },
        ],
      });
    }
    if (url.startsWith('/api/search?')) { searchCalled = true; return response({ results: [], hasMore: false }); }
    return response({});
  });
  await state.fetchRelatedSeasons({ series_id: '1', series_title: '某剧第一季', episode_count: 24, cover: '' });
  assert.equal(searchCalled, false);
  const items = state.relatedSeasons.value;
  assert.deepEqual(JSON.parse(JSON.stringify(items.map(x => x.series_id))), ['1', '2', '3', 'ipA', 'ipB']);
  assert.equal(items[1].seasonNum, 2);
  assert.equal(items[2].seasonLabel, '第3季');
  assert.equal(items[3].seasonLabel, '同IP');
  assert.equal(items[4].seasonLabel, '同IP');
});

test('related upcoming season reservation toggles via /api/reservations', async () => {
  const calls = [];
  const state = client(async (url, options) => {
    if (url === '/api/reservations') {
      calls.push(JSON.parse(options.body));
      return response({ success: true, reserved: JSON.parse(options.body).reserved });
    }
    return response({});
  });
  state.account.value = { id: '10001', nickname: '测试账号' };
  await state.toggleReservation({ series_id: '20002', series_title: '某剧第二季', upcoming: true });
  assert.equal(calls[0].seriesId, '20002');
  assert.equal(calls[0].reserved, true);
  assert.equal(state.reservedSeriesIds.value.has('20002'), true);
  await state.toggleReservation({ series_id: '20002', series_title: '某剧第二季', upcoming: true });
  assert.equal(calls[1].reserved, false);
  assert.equal(state.reservedSeriesIds.value.has('20002'), false);
});

test('reservation subtabs switch between offline and online reservation lists', async () => {
  const urls = [];
  const state = client(async (url) => {
    urls.push(url);
    if (String(url).startsWith('/api/reservations')) return response({ success: true, results: [], hasMore: false });
    return response({});
  });
  state.account.value = { id: '10001', nickname: '测试账号' };
  state.currentTab.value = 'reservations';
  assert.equal(state.reservationOnline.value, true, '预约页默认应选择已上线');
  state.reservationOnline.value = false;
  await state.loadCatalog();
  assert.ok(urls.at(-1).includes('/api/reservations?page=1&online=0'));
  state.switchReservationOnline(true);
  await new Promise(r => setTimeout(r, 10));
  assert.equal(state.reservationOnline.value, true);
  assert.ok(urls.at(-1).includes('/api/reservations?page=1&online=1'));
  state.switchReservationOnline(false);
  await new Promise(r => setTimeout(r, 10));
  assert.ok(urls.at(-1).includes('/api/reservations?page=1&online=0'));
});

test('poster wall shows 18 items by default and appends the next batch on scroll auto-load', async () => {
  const requests = [];
  const pageItems = page => Array.from({ length: 18 }, (_, i) => ({ series_id: `${page}-${i + 1}`, series_title: `剧${page}-${i + 1}` }));
  const state = client(async url => {
    requests.push(url);
    if (url.startsWith('/api/search')) {
      const page = Number(new URL(url, 'http://x').searchParams.get('page'));
      return response({ results: pageItems(page), hasMore: page < 3 });
    }
    return response({});
  }, { window: { addEventListener() {}, removeEventListener() {}, innerHeight: 800 } });
  state.searchKeyword.value = '测试';
  await state.handleSearch();
  assert.equal(state.currentDramas.value.length, 18, '首屏默认只显示 18 项');
  assert.equal(state.hasMore.value, true);
  assert.equal(requests.filter(u => u.startsWith('/api/search?')).length, 1, '首屏只请求第一页');
  state.catalogSentinel.value = { getBoundingClientRect: () => ({ top: 1500 }) };
  state.checkCatalogAutoLoad();
  await new Promise(r => setImmediate(r));
  assert.equal(state.currentDramas.value.length, 18, '未接近底部时不加载');
  state.catalogSentinel.value = { getBoundingClientRect: () => ({ top: 700 }) };
  state.checkCatalogAutoLoad();
  await new Promise(r => setImmediate(r));
  await new Promise(r => setImmediate(r));
  await new Promise(r => setImmediate(r));
  // 触底加载后加载提示仍在视口附近，会自动继续补满直到没有更多
  assert.equal(state.currentDramas.value.length, 54);
  assert.equal(requests.filter(u => u.startsWith('/api/search?')).length, 3);
  assert.equal(state.hasMore.value, false);
});

test('history and favorites poster walls show 18 locally and append locally without network paging', async () => {
  const items = Array.from({ length: 40 }, (_, i) => ({ series_id: `h${i + 1}`, series_title: `历史${i + 1}`, episode_index: i + 1 }));
  let requests = 0;
  const state = client(async url => {
    requests += 1;
    if (url === '/api/history') return response(items);
    return response([]);
  });
  state.switchTab('history');
  await new Promise(r => setImmediate(r));
  assert.equal(requests, 1);
  assert.equal(state.currentDramas.value.length, 18);
  assert.equal(state.currentDramas.value[0].watched_index, 1);
  assert.equal(state.hasMore.value, true);
  await state.loadMoreCatalog();
  assert.equal(state.currentDramas.value.length, 36);
  assert.equal(requests, 1, '本地追加不再请求接口');
  await state.loadMoreCatalog();
  assert.equal(state.currentDramas.value.length, 40);
  assert.equal(state.hasMore.value, false);
});

test('reservation poster wall cancels reservation and removes card from current list', async () => {
  const calls = [];
  const state = client(async (url, options) => {
    if (url === '/api/reservations' && options?.method === 'POST') {
      const body = JSON.parse(options.body);
      calls.push(body);
      return response({ success: true, reserved: body.reserved });
    }
    if (url === '/api/reservations?page=1&online=1') {
      return response({
        success: true,
        results: [
          { series_id: '90001', series_title: '已上线预约剧', online: true, source: 'reservation' },
          { series_id: '90002', series_title: '未上线预约剧', online: false, source: 'reservation' },
        ],
        hasMore: false,
      });
    }
    return response({});
  });
  state.account.value = { id: '10001', nickname: '测试账号' };
  state.switchTab('reservations');
  await new Promise(r => setImmediate(r));
  assert.equal(state.currentDramas.value.length, 2);
  await state.cancelReservationItem(state.currentDramas.value[0]);
  assert.deepEqual(calls, [{ seriesId: '90001', reserved: false }]);
  assert.deepEqual(JSON.parse(JSON.stringify(state.currentDramas.value.map(x => x.series_id))), ['90002']);
  assert.equal(state.reservedSeriesIds.value.has('90001'), false);
  // 未上线卡片点击不进入播放
  let opened = 0;
  const originalOpen = state.openTheater;
  state.openTheater = () => { opened += 1; };
  state.handlePosterCardClick({ source: 'reservation', online: false, series_id: '90002' });
  assert.equal(opened, 0);
  assert.ok(originalOpen);
});

test('finishing the last episode of an online reservation auto cancels the reservation', async () => {
  const posts = [];
  const state = client(async (url, options) => {
    if (url === '/api/reservations' && options?.method === 'POST') {
      const body = JSON.parse(options.body);
      posts.push(body);
      return response({ success: true, reserved: body.reserved });
    }
    if (String(url).startsWith('/api/series/90001')) {
      return response({ series_id: '90001', series_title: '已上线预约剧', total: 1, episodes: [{ vid: '900011', vid_index: 1 }] });
    }
    return response({});
  });
  await state.openTheater({ series_id: '90001', series_title: '已上线预约剧', online: true, source: 'reservation', reservation_id: '90099' });
  state.account.value = { id: '10001', nickname: '测试账号' };
  const video = { duration: 10, currentTime: 9, buffered: { length: 0 }, paused: false, pause() {}, play() { return Promise.resolve(); } };
  state.videoEl.value = video;
  state.activeEpisodes.value = [{ vid: '900011', vid_index: 1 }];
  state.activeEpisodeIndex.value = 1;
  state.onEnded({ target: video });
  await new Promise(r => setImmediate(r));
  await new Promise(r => setImmediate(r));
  assert.equal(posts.length, 1);
  assert.deepEqual(posts[0], { seriesId: '90001', reserved: false, itemId: '90099' });

  // 非预约来源的剧集播完最后一集不触发取消预约
  await state.openTheater({ series_id: '90002', series_title: '普通剧', source: 'catalog' });
  state.activeEpisodes.value = [{ vid: '900021', vid_index: 1 }];
  state.activeEpisodeIndex.value = 1;
  state.onEnded({ target: video });
  await new Promise(r => setImmediate(r));
  assert.equal(posts.length, 1);
});

test('favorites cards show cancel favorite action for account favorites', async () => {
  const accountRequests = [];
  const accountState = client(async (url, options) => {
    accountRequests.push({ url: String(url), body: options?.body ? JSON.parse(options.body) : null });
    if (url === '/api/account/favorites') {
      return response({ success: true, results: [
        { series_id: 'f1', series_title: '收藏剧1', cover: '', source: 'account-favorite', episode_count: 10 },
        { series_id: 'f2', series_title: '收藏剧2', cover: '', source: 'account-favorite', episode_count: 20 },
      ] });
    }
    if (url === '/api/account/favorites/toggle') return response({ success: true, is_favorite: false });
    return response({});
  });
  accountState.account.value = { id: '10001', nickname: '测试账号' };
  accountState.accountToken.value = 'a'.repeat(40);
  accountState.switchTab('favorites');
  await new Promise(r => setImmediate(r));
  assert.equal(accountState.currentDramas.value.length, 2);
  await accountState.cancelFavoriteItem(accountState.currentDramas.value[0]);
  const accountToggle = accountRequests.find(r => r.url === '/api/account/favorites/toggle');
  assert.deepEqual(accountToggle.body, { seriesId: 'f1', favorite: false });
  assert.equal(accountState.currentDramas.value.length, 1);
  assert.equal(accountState.currentDramas.value[0].series_id, 'f2');

  const html = fs.readFileSync(require.resolve('../../src/client/index.html'), 'utf8');
  assert.ok(html.includes("currentTab === 'favorites'") && html.includes('cancelFavoriteItem(drama)'));
  assert.ok(html.includes('取消收藏') && html.includes('favorite-cover-overlay'));
});

test('reservation cards show play button only for online items and subtabs are centered', () => {
  const html = fs.readFileSync(require.resolve('../../src/client/index.html'), 'utf8');
  const css = fs.readFileSync(require.resolve('../../src/client/css/app.css'), 'utf8');
  assert.ok(html.includes('v-if="drama.online"') && html.includes('class="reservation-action-btn primary"'));
  assert.ok(html.includes('class="reservation-action-btn"') && html.includes('cancelReservationItem(drama)'));
  assert.ok(html.includes("drama.source === 'reservation'"));
  assert.ok(css.includes('.reservation-subtabs') && /\.reservation-subtabs\s*\{[^}]*justify-content:\s*center/.test(css));
});

test('mouse side back returns from search results to the previous tab', async () => {
  const state = client(async url => {
    if (String(url).startsWith('/api/search')) return response({ results: [{ series_id: 's1', series_title: '搜索结果剧' }], hasMore: false });
    if (url === '/api/history') return response([{ series_id: 'f1', series_title: '历史剧' }]);
    return response([]);
  });
  state.switchTab('history');
  await new Promise(r => setImmediate(r));
  assert.equal(state.currentTab.value, 'history');
  state.searchKeyword.value = '测试';
  await state.handleSearch();
  await new Promise(r => setImmediate(r));
  assert.equal(state.currentTab.value, 'search');
  let prevented = 0;
  state.handleGlobalMouseBack({ button: 3, preventDefault() { prevented += 1; }, stopPropagation() {} });
  await new Promise(r => setImmediate(r));
  assert.equal(prevented, 1);
  assert.equal(state.currentTab.value, 'history');
  assert.ok(!String(state.submittedKeyword || '').trim());
  assert.equal(state.currentDramas.value[0]?.series_title, '历史剧');
});

test('mouse side forward restores search results after back and keeps back working', async () => {
  const requests = [];
  const state = client(async url => {
    requests.push(String(url));
    if (String(url).startsWith('/api/search')) return response({ results: [{ series_id: 's1', series_title: '搜索剧' }], hasMore: false });
    if (url === '/api/history') return response([{ series_id: 'f1', series_title: '历史剧' }]);
    return response([]);
  });
  state.switchTab('history');
  await new Promise(r => setImmediate(r));
  state.searchKeyword.value = '测试';
  await state.handleSearch();
  assert.equal(state.currentTab.value, 'search');
  state.handleGlobalMouseBack({ button: 3, preventDefault() {}, stopPropagation() {} });
  assert.equal(state.currentTab.value, 'history');
  const beforeForward = requests.filter(u => u.startsWith('/api/search')).length;
  await state.handleGlobalMouseBack({ button: 4, preventDefault() {}, stopPropagation() {} });
  assert.equal(state.currentTab.value, 'search');
  assert.equal(state.searchKeyword.value, '测试');
  assert.equal(state.currentDramas.value[0]?.series_title, '搜索剧');
  assert.ok(requests.filter(u => u.startsWith('/api/search')).length > beforeForward, '前进应重新加载搜索结果');
  state.handleGlobalMouseBack({ button: 3, preventDefault() {}, stopPropagation() {} });
  assert.equal(state.currentTab.value, 'history', '前进恢复后的搜索页应仍可继续返回');
});

test('mouse side forward returns to detail and flow detail pages after back', async () => {
  const state = client(async url => {
    if (url.startsWith('/api/catalog')) return response({ results: [{ series_id: '9', series_title: '流剧', episode_count: 1 }], hasMore: false });
    if (url.startsWith('/api/series/')) return response({ series_id: '9', series_title: '流剧', total: 1, episodes: [{ vid: '91', vid_index: 1 }] });
    return response({});
  });
  state.currentTab.value = 'history';
  await state.openTheater({ series_id: '9', series_title: '流剧' });
  assert.equal(state.viewMode.value, 'theater');
  state.handleGlobalMouseBack({ button: 3, preventDefault() {}, stopPropagation() {} });
  assert.equal(state.viewMode.value, 'catalog');
  await state.handleGlobalMouseBack({ button: 4, preventDefault() {}, stopPropagation() {} });
  assert.equal(state.viewMode.value, 'theater');
  assert.equal(state.activeSeries.value.series_id, '9');

  state.currentTab.value = 'recommend';
  await state.startAutoFlow('recommend');
  state.enterFlowDetail();
  assert.equal(state.flowDetailOpen.value, true);
  state.handleGlobalMouseBack({ button: 3, preventDefault() {}, stopPropagation() {} });
  assert.equal(state.flowDetailOpen.value, false);
  assert.equal(state.viewMode.value, 'theater');
  await state.handleGlobalMouseBack({ button: 4, preventDefault() {}, stopPropagation() {} });
  assert.equal(state.flowDetailOpen.value, true);
  assert.equal(state.viewMode.value, 'theater');
});

test('mouse side back returns from poster wall detail pages to catalog', async () => {
  for (const tab of ['favorites', 'history', 'reservations', 'search']) {
    const state = client(async url => {
      if (url.startsWith('/api/series/')) {
        return response({ series_id: '9', series_title: '海报墙短剧', total: 1, episodes: [{ vid: '91', vid_index: 1 }] });
      }
      return response([]);
    });
    state.currentTab.value = tab;
    await state.openTheater({ series_id: '9', series_title: '海报墙短剧' });
    assert.equal(state.viewMode.value, 'theater');
    assert.equal(state.flowDetailOpen.value, false);
    let prevented = 0;
    state.handleGlobalMouseBack({ button: 3, preventDefault() { prevented += 1; }, stopPropagation() {} });
    assert.equal(prevented, 1, `${tab} 标签详情页应响应鼠标侧键返回`);
    assert.equal(state.viewMode.value, 'catalog', `${tab} 标签详情页侧键返回后应回到海报墙`);
  }
});

test('mouse side back does not exit home auto-flow immersive screen', async () => {
  const state = client(async (url) => {
    if (url.startsWith('/api/catalog')) return response({ results: [{ series_id: '1', series_title: '测试剧' }], hasMore: false });
    if (url.startsWith('/api/series/')) return response({ series_id: '1', series_title: '测试剧', total: 1, episodes: [{ vid: '11', vid_index: 1 }] });
    return response({});
  });
  await state.startAutoFlow('ai-drama');
  assert.equal(state.viewMode.value, 'theater');
  assert.equal(state.flowImmersive.value, true);
  let prevented = 0;
  state.handleGlobalMouseBack({ button: 3, preventDefault() { prevented += 1; }, stopPropagation() {} });
  assert.equal(prevented, 0);
  assert.equal(state.viewMode.value, 'theater');
});

test('speed button and menu use compact right-aligned highlight UI without arrows or checkmarks', () => {
  const html = fs.readFileSync(require.resolve('../../src/client/index.html'), 'utf8');
  const css = fs.readFileSync(require.resolve('../../src/client/css/app.css'), 'utf8');
  assert.ok(html.includes("}}X</button>"), '进度条倍速按钮只显示 1.0X 这类文案，不带下拉符号');
  assert.ok(!html.includes('⌃'), '倍速按钮不应显示下拉符号');
  assert.ok(!html.includes('✓</span>'), '倍速菜单不应使用对号表示选中');
  assert.ok(html.includes("{{ rate }}X</button>"));
  assert.match(css, /\.speed-menu button\s*\{[^}]*justify-content:\s*flex-end[^}]*text-align:\s*right/);
  assert.match(css, /\.speed-menu\s*\{[^}]*width:\s*max-content/);
});

test('home flow hides header and intro bar after 3s idle while keeping title info, and restores on activity', async () => {
  const html = fs.readFileSync(require.resolve('../../src/client/index.html'), 'utf8');
  const css = fs.readFileSync(require.resolve('../../src/client/css/app.css'), 'utf8');
  assert.ok(html.includes("'flow-home-chrome-hidden': flowImmersive && !flowHomeChromeVisible"));
  assert.ok(html.includes("'flow-home-chrome-hidden': !flowHomeChromeVisible"));
  assert.ok(html.includes('class="flow-title-stack"'), '左上角剧集信息不隐藏');
  assert.match(css, /\.app-header\.flow-overlay-header\.flow-home-chrome-hidden\s*\{[^}]*visibility:\s*hidden/);
  assert.match(css, /\.flow-intro-bar\.flow-home-chrome-hidden\s*\{[^}]*visibility:\s*hidden/);
  const timers = [];
  const state = client(async url => {
    if (url.startsWith('/api/catalog')) return response({ results: [{ series_id: '1', series_title: '测试剧' }], hasMore: false });
    if (url.startsWith('/api/series/')) {
      return response({ series_id: '1', series_title: '测试剧', total: 2, intro: '简介', episodes: [{ vid: '11', vid_index: 1 }, { vid: '12', vid_index: 2 }] });
    }
    if (String(url).startsWith('/api/danmaku/')) return response({ success: true, items: [] });
    if (String(url).startsWith('/api/comments')) return response({ success: true, items: [] });
    return response({});
  }, {
    setTimeout: (fn, ms) => { const id = timers.length + 1; timers.push({ id, fn, ms, cancelled: false }); return id; },
    clearTimeout: id => { const t = timers.find(x => x.id === id); if (t) t.cancelled = true; },
  });
  state.currentTab.value = 'recommend';
  await state.startAutoFlow('recommend');
  assert.equal(state.flowImmersive.value, true);
  state.showFlowHomeChrome();
  assert.equal(state.flowHomeChromeVisible.value, true);
  const idle = timers.filter(t => !t.cancelled && t.ms === 3000).at(-1);
  assert.ok(idle, '首页应启动 3 秒无操作隐藏计时');
  idle.fn();
  assert.equal(state.flowHomeChromeVisible.value, false);

  state.handleWindowMouseMove({ clientX: 10, clientY: 10 });
  assert.equal(state.flowHomeChromeVisible.value, true, '鼠标移动恢复顶栏和简介栏');
  const restoredIdle = timers.filter(t => !t.cancelled && t.ms === 3000).at(-1);
  assert.notEqual(restoredIdle, idle);
  restoredIdle.fn();
  assert.equal(state.flowHomeChromeVisible.value, false, '再次无操作 3 秒后隐藏');

  state.handleGlobalWheel({ deltaY: 0 });
  assert.equal(state.flowHomeChromeVisible.value, true, '滚轮操作恢复显示');
  state.hideFlowHomeChrome();
  state.handleGlobalTouchStart({ touches: [] });
  assert.equal(state.flowHomeChromeVisible.value, true, '触摸操作恢复显示');
  state.hideFlowHomeChrome();
  state.handleGlobalClick({ target: null });
  assert.equal(state.flowHomeChromeVisible.value, true, '点击操作恢复显示');
});

test('detail canvas chrome shows on hover, hides after 3s idle or on leave, and fullscreen only wakes on mouse move', async () => {
  const timers = [];
  const state = client(async () => response([]), {
    setTimeout: (fn, ms) => { const id = timers.length + 1; timers.push({ id, fn, ms, cancelled: false }); return id; },
    clearTimeout: id => { const t = timers.find(x => x.id === id); if (t) t.cancelled = true; },
  });
  state.viewMode.value = 'theater';
  assert.equal(state.detailChromeVisible.value, false);
  state.handleStagePointerEnter({ pointerType: 'mouse' });
  assert.equal(state.detailChromeVisible.value, true);
  const idle = timers.find(t => !t.cancelled && t.ms === 3000);
  assert.ok(idle, '悬停后应启动 3 秒自动隐藏计时');
  idle.fn();
  assert.equal(state.detailChromeVisible.value, false, '3 秒不动后悬浮控件应隐藏');
  state.handleStagePointerMove({ pointerType: 'mouse' });
  assert.equal(state.detailChromeVisible.value, true);
  state.handleStagePointerLeave({ pointerType: 'mouse' });
  assert.equal(state.detailChromeVisible.value, false, '鼠标离开画布应隐藏悬浮控件');
  // 全屏：默认不显示；鼠标移动时显示
  state.isFullscreen.value = true;
  state.hideDetailChrome();
  assert.equal(state.detailChromeVisible.value, false);
  state.handleStagePointerLeave({ pointerType: 'mouse' });
  assert.equal(state.detailChromeVisible.value, false);
  state.handleWindowMouseMove({ clientX: 100, clientY: 100 });
  assert.equal(state.detailChromeVisible.value, true, '全屏下鼠标移动应唤醒左上剧集信息和收藏');
  state.handleStagePointerLeave({ pointerType: 'mouse' });
  assert.equal(state.detailChromeVisible.value, true, '全屏下不因离开画布隐藏，3 秒后自动隐藏');
  const fsIdle = timers.filter(t => !t.cancelled && t.ms === 3000).at(-1);
  fsIdle.fn();
  assert.equal(state.detailChromeVisible.value, false);
});

test('fullscreen detail hides back and sidebar buttons and keeps only title info and favorite on mouse move', () => {
  const html = fs.readFileSync(require.resolve('../../src/client/index.html'), 'utf8');
  assert.ok(html.includes('class="video-stage" @pointerenter="handleStagePointerEnter" @pointermove="handleStagePointerMove" @pointerleave="handleStagePointerLeave"'));
  assert.ok(html.includes('v-if="!isFullscreen" type="button" class="detail-back-btn"'));
  assert.ok(html.includes('v-if="!isFullscreen"\n                class="sidebar-toggle-btn detail-sidebar-toggle"'));
  assert.ok(html.includes('detail-chrome-hidden'));
  const css = fs.readFileSync(require.resolve('../../src/client/css/app.css'), 'utf8');
  assert.ok(/\.detail-chrome-hidden[\s\S]*visibility:\s*hidden/.test(css));
});

test('video canvas uses default arrow cursor instead of pointer hand', () => {
  const css = fs.readFileSync(require.resolve('../../src/client/css/app.css'), 'utf8');
  assert.match(css, /\.video-element\s*\{[^}]*cursor:\s*default/);
  assert.ok(!/\.video-element\s*\{[^}]*cursor:\s*pointer/.test(css));
});

test('quality selector switches stream quality, saves preference, keeps resume position and triggers prefetch with quality', async () => {
  const requests = [];
  const state = client(async (url, options) => {
    requests.push({ url, body: options?.body });
    if (String(url).startsWith('/api/stream/')) return { ok: true, blob: async () => ({ size: 0 }) };
    return response({});
  });
  state.viewMode.value = 'theater';
  state.activeSeries.value = { series_id: '1', series_title: '测试剧' };
  state.activeEpisodes.value = [
    { vid: '101', vid_index: 1 },
    { vid: '102', vid_index: 2 },
  ];
  state.activeEpisodeIndex.value = 1;
  state.duration.value = 100;
  state.videoEl.value = {
    currentTime: 42,
    paused: false,
    volume: 1,
    muted: false,
    playbackRate: 1,
    buffered: { length: 0 },
    pause() {},
    play: async () => {},
    load() {},
  };
  assert.equal(state.qualityButtonText.value, '自动');
  state.selectQuality('720p');
  await new Promise(r => setImmediate(r));
  assert.equal(state.videoQuality.value, '720p');
  assert.equal(state.showQualityMenu.value, false);
  assert.match(state.currentStreamUrl.value, /quality=720p/);
  assert.ok(requests.some(r => r.url === '/api/preferences' && JSON.parse(r.body).videoQuality === '720p'));
  assert.equal(state.resolutionTitle.value.includes('清晰度：720p'), true);
  // 新视频元数据到达后恢复原播放位置
  const nextVideo = {
    duration: 100,
    currentTime: 0,
    volume: 1,
    muted: false,
    playbackRate: 1,
    videoWidth: 1280,
    videoHeight: 720,
    buffered: { length: 0 },
    pause() {},
    play: async () => {},
  };
  state.videoEl.value = nextVideo;
  state.onLoadedMetadata();
  assert.equal(nextVideo.currentTime, 42);
  assert.equal(state.resolutionText.value, '720p');
  // 预取请求同样携带 quality
  state.isPlaying.value = true;
  state.currentTime.value = 10;
  state.videoEl.value.currentTime = 10;
  state.onTimeUpdate();
  assert.ok(requests.some(r => r.url.includes('/api/prefetch-media/102') && r.url.includes('quality=720p')));
  // 切回自动后 URL 不再带 quality
  state.selectQuality('auto');
  assert.equal(state.videoQuality.value, 'auto');
  assert.doesNotMatch(state.currentStreamUrl.value, /quality=/);
});

test('quality menu is clickable in the resolution badge with all quality options', () => {
  const html = fs.readFileSync(require.resolve('../../src/client/index.html'), 'utf8');
  const css = fs.readFileSync(require.resolve('../../src/client/css/app.css'), 'utf8');
  assert.ok(html.includes('class="quality-selector"'));
  assert.ok(html.includes('@click.stop="showQualityMenu = !showQualityMenu"'));
  assert.ok(html.includes('v-for="q in qualityOptions"'));
  assert.ok(html.includes('@click.stop="selectQuality(q.value)"'));
  assert.ok(/\.quality-menu\s*\{[^}]*width:\s*max-content/.test(css));
});

test('unpublished reservation cards show estimated publish time or pending label', async () => {
  const state = client(async () => response([]));
  const ts = new Date(2026, 11, 30, 0, 0, 0).getTime();
  assert.equal(state.reservationPublishLabel({ source: 'reservation', online: false, publish_at: ts }), '预计 12月30日上线');
  assert.equal(state.reservationPublishLabel({ source: 'reservation', online: false, publish_at: 0 }), '上线时间待定');
  assert.equal(state.reservationPublishLabel({ source: 'reservation', online: true, publish_at: ts }), '');
  assert.equal(state.reservationPublishLabel({ source: 'catalog', publish_at: ts }), '');
  assert.ok(state.reservationPublishTitle({ source: 'reservation', online: false, publish_at: ts, note: '即将上线，火速预约' }).includes('预计上线时间：'));
  const html = fs.readFileSync(require.resolve('../../src/client/index.html'), 'utf8');
  assert.ok(html.includes("drama.source === 'reservation' && !drama.online"));
  assert.ok(html.includes('reservationPublishLabel(drama)'));
});

test('logged-in favorites tab loads official account favorites and heart toggles via official API', async () => {
  const requests = [];
  const officialItems = Array.from({ length: 20 }, (_, i) => ({
    series_id: `f${i + 1}`,
    series_title: `收藏剧${i + 1}`,
    cover: '',
    episode_count: 10,
    source: 'account-favorite',
  }));
  const state = client(async (url, options) => {
    requests.push({ url, options });
    if (url === '/api/account/favorites') return response({ success: true, results: officialItems });
    if (url === '/api/account/favorites/toggle') {
      const body = JSON.parse(options.body);
      return response({ success: true, is_favorite: body.favorite });
    }
    return response({});
  });
  state.account.value = { id: '10001', nickname: '测试账号' };
  state.accountToken.value = 'a'.repeat(40);
  state.switchTab('favorites');
  await new Promise(r => setImmediate(r));
  await new Promise(r => setImmediate(r));
  assert.equal(state.currentTab.value, 'favorites');
  assert.equal(state.currentDramas.value.length, 18);
  assert.equal(state.currentDramas.value[0].series_id, 'f1');
  const favReq = requests.find(r => r.url === '/api/account/favorites');
  assert.ok(favReq && String(favReq.options?.headers?.Authorization || '').startsWith('Bearer '));
  assert.ok(!requests.some(r => r.url === '/api/favorites'));

  state.activeSeries.value = { series_id: 'f1', series_title: '收藏剧1', cover: '', total: 10 };
  state.isFavorited.value = false;
  await state.toggleFavCurrent();
  let toggleReq = requests.filter(r => r.url === '/api/account/favorites/toggle').at(-1);
  assert.deepEqual(JSON.parse(toggleReq.options.body), { seriesId: 'f1', favorite: true });
  assert.equal(state.isFavorited.value, true);
  await state.toggleFavCurrent();
  toggleReq = requests.filter(r => r.url === '/api/account/favorites/toggle').at(-1);
  assert.deepEqual(JSON.parse(toggleReq.options.body), { seriesId: 'f1', favorite: false });
  assert.equal(state.isFavorited.value, false);
});

test('logged-out favorites and reservations show login prompt, hide heart button and never call local favorites API', async () => {
  const requests = [];
  const state = client(async (url, options) => {
    requests.push({ url: String(url), options });
    return response([]);
  });
  const html = fs.readFileSync(require.resolve('../../src/client/index.html'), 'utf8');
  assert.ok(html.includes('v-if="!isFullscreen && account"'), '未登录时不显示心形收藏按钮');
  assert.ok(html.includes('请先登录') && html.includes('登录红果账号后可查看收藏短剧') && html.includes('登录红果账号后可查看预约短剧'));
  assert.ok(html.includes("@click=\"openAccountModal\""));

  state.switchTab('favorites');
  await new Promise(r => setImmediate(r));
  assert.equal(state.currentDramas.value.length, 0);
  assert.ok(!requests.some(r => r.url === '/api/favorites' || r.url === '/api/account/favorites'));

  state.switchTab('reservations');
  await new Promise(r => setImmediate(r));
  assert.equal(state.currentDramas.value.length, 0);
  assert.ok(!requests.some(r => r.url.startsWith('/api/reservations')));

  state.activeSeries.value = { series_id: 'local1', series_title: '本地收藏', cover: '', total: 10 };
  state.isFavorited.value = false;
  await state.toggleFavCurrent();
  await state.cancelFavoriteItem({ series_id: 'local1', series_title: '本地收藏' });
  assert.ok(!requests.some(r => r.url === '/api/favorites/toggle' || r.url === '/api/account/favorites/toggle'));
  assert.equal(state.isFavorited.value, false);
});

test('logged-in history tab loads official account history, supports poster wall batching and syncs local history once', async () => {
  const requests = [];
  const historyItems = Array.from({ length: 20 }, (_, i) => ({
    series_id: `h${i + 1}`,
    series_title: `云端历史${i + 1}`,
    cover: '',
    episode_count: 50,
    episode_index: i + 1,
    vid: `v${i + 1}`,
    position_sec: 12 + i,
    duration_sec: 100,
    updated_at: Date.now() - i * 1000,
    source: 'account-history',
  }));
  const state = client(async (url, options) => {
    requests.push({ url, options });
    if (String(url).startsWith('/api/account/history?')) return response({ success: true, results: historyItems });
    if (url === '/api/account/history/sync-local') return response({ success: true, uploaded: 0 });
    return response({});
  });
  state.account.value = { id: '10001', nickname: '测试账号' };
  state.accountToken.value = 'a'.repeat(40);
  state.switchTab('history');
  await new Promise(r => setImmediate(r));
  await new Promise(r => setImmediate(r));
  await new Promise(r => setImmediate(r));
  assert.equal(state.currentTab.value, 'history');
  assert.equal(state.currentDramas.value.length, 18);
  assert.equal(state.currentDramas.value[0].series_id, 'h1');
  assert.equal(state.currentDramas.value[0].watched_index, 1);
  const historyReq = requests.find(r => r.url.startsWith('/api/account/history?'));
  assert.ok(historyReq && historyReq.url.includes('refresh=1'));
  assert.ok(String(historyReq.options?.headers?.Authorization || '').startsWith('Bearer '));
  assert.ok(!requests.some(r => r.url === '/api/history'));
  assert.equal(requests.filter(r => r.url === '/api/account/history/sync-local').length, 1);
  await state.loadMoreCatalog();
  assert.equal(state.currentDramas.value.length, 20);
});

test('logged-in playback progress is reported to official account progress API', async () => {
  const requests = [];
  const state = client(async (url, options) => {
    requests.push({ url, options });
    return response({ success: true });
  });
  state.account.value = { id: '10001', nickname: '测试账号' };
  state.accountToken.value = 'a'.repeat(40);
  state.viewMode.value = 'theater';
  state.activeSeries.value = { series_id: '770000000000000001', series_title: '进度同步剧', cover: '', total: 2 };
  state.activeEpisodes.value = [
    { vid: '101', vid_index: 1 },
    { vid: '102', vid_index: 2 },
  ];
  state.activeEpisodeIndex.value = 1;
  state.videoEl.value = {
    duration: 100, currentTime: 35, volume: 1, muted: false, playbackRate: 1,
    videoWidth: 1080, videoHeight: 1920, paused: false, pause() {}, play: async () => {},
  };
  state.currentTime.value = 35;
  state.onLoadedMetadata();
  state.currentTime.value = 35;
  state.saveProgressNow();
  await new Promise(r => setImmediate(r));
  await new Promise(r => setImmediate(r));
  const cloudReq = requests.find(r => r.url === '/api/account/progress');
  assert.ok(cloudReq, '应向官方账号同步进度');
  assert.ok(String(cloudReq.options?.headers?.Authorization || '').startsWith('Bearer '));
  const body = JSON.parse(cloudReq.options.body);
  assert.equal(body.series_id, '770000000000000001');
  assert.equal(body.episode_index, 1);
  assert.equal(body.vid, '101');
  assert.equal(body.position_sec, 35);
  assert.equal(body.duration_sec, 100);
  assert.equal(body.episode_count, 2);
  assert.ok(requests.some(r => r.url === '/api/progress'));
});

test('opening a series while logged in resumes from official cloud progress instead of local progress', async () => {
  const state = client(async (url) => {
    if (url === '/api/account/favorites') return response({ success: true, results: [] });
    if (String(url).startsWith('/api/account/history?')) {
      return response({
        success: true,
        results: [{ series_id: '1', series_title: '云端进度剧', episode_index: 3, position_sec: 42, duration_sec: 100, episode_count: 5 }],
      });
    }
    if (url === '/api/series/1') {
      return response({
        series_id: '1',
        series_title: '云端进度剧',
        total: 5,
        saved_progress: { episode_index: 1, position_sec: 5 },
        episodes: [1, 2, 3, 4, 5].map(i => ({ vid: `1${i}`, vid_index: i })),
      });
    }
    if (url.endsWith('/related')) return response({ success: true, results: [] });
    return response({});
  });
  state.account.value = { id: '10001', nickname: '测试账号' };
  state.accountToken.value = 'a'.repeat(40);
  const video = {
    duration: 100, currentTime: 0, volume: 1, muted: false, playbackRate: 1,
    videoWidth: 1080, videoHeight: 1920, paused: true,
    play: async () => {}, pause() {}, load() {},
  };
  state.videoEl.value = video;
  await state.openTheater({
    series_id: '1',
    series_title: '云端进度剧',
    episodes: [1, 2, 3, 4, 5].map(i => ({ vid: `1${i}`, vid_index: i })),
  });
  assert.equal(state.activeEpisodeIndex.value, 3);
  assert.equal(state.activeEpisodes.value.length, 5);
  // 元数据就绪后恢复到云端记录的秒数
  state.onLoadedMetadata();
  assert.equal(video.currentTime, 42);
});

test('default home tab is recommend and goHome returns to recommend', () => {
  const state = client(async () => response({}));
  assert.equal(state.currentTab.value, 'recommend');
  state.currentTab.value = 'favorites';
  state.goHome();
  assert.equal(state.currentTab.value, 'recommend');
});

test('home auto-flow loading title uses 正在加载视频... copy', () => {
  const html = fs.readFileSync(require.resolve('../../src/client/index.html'), 'utf8');
  assert.ok(html.includes('<h3>正在加载视频...</h3>'));
  assert.ok(!html.includes('正在准备自动播放...'));
});

test('home auto-flow loading card keeps only the 正在加载视频... line', () => {
  const html = fs.readFileSync(require.resolve('../../src/client/index.html'), 'utf8');
  assert.ok(html.includes('<h3>正在加载视频...</h3>'));
  assert.ok(!html.includes('正在从当前列表挑选下一部短剧'));
});

test('settings menu opens 已登录设备 modal with the original logged-in device list', () => {
  const html = fs.readFileSync(require.resolve('../../src/client/index.html'), 'utf8');
  const accountModalStart = html.indexOf('aria-label="红果账号"');
  const deviceModalStart = html.indexOf('aria-label="已登录设备"');
  assert.ok(accountModalStart > deviceModalStart);
  assert.ok(html.includes('<span class="dropdown-label">已登录设备</span>'));
  const deviceModal = html.slice(deviceModalStart, accountModalStart);
  assert.ok(deviceModal.includes('已登录设备 ({{ accountSessions.length }})'));
  assert.ok(deviceModal.includes('account-session-row'));
  assert.ok(deviceModal.includes('account-session-name'));
  assert.ok(deviceModal.includes('revokeAccountSession(s)'));
  assert.ok(deviceModal.includes('全部退出'));
  assert.ok(deviceModal.includes('@click="revokeAccountSession(s)" :disabled="accountBusy">删除</button>'));
  assert.ok(!deviceModal.includes("'清空' : '退出'"));
  assert.ok(!deviceModal.includes('account-session-device-id'), '已登录设备弹窗隐藏设备串号行');
  assert.ok(!deviceModal.includes('本机设备串码'), '已登录设备弹窗不显示本机设备串码');
  assert.ok(!deviceModal.includes('清空本机登录信息'), '本机登录信息只显示在登录按钮弹窗');
  assert.ok(!deviceModal.includes('去登录'));
  assert.ok(html.slice(accountModalStart).includes('退出登录'), '登录按钮弹窗保留本机登录信息操作');
});

test('deleting current device clears client local data and reloads as a fresh client', async () => {
  const storage = {
    hongguo_account_token: 'a'.repeat(40),
    hongguo_swiped_series_v1: '{"1":123}',
    hongguo_device_id: 'HG-TEST',
    other: 'x',
  };
  let reloaded = 0;
  const requests = [];
  const state = client(async (url, options) => {
    requests.push({ url, options });
    if (String(url).startsWith('/api/auth/sessions/')) return response({ success: true, removedCurrent: true, localDataCleared: true });
    return response({});
  }, {
    localStorage: {
      getItem: k => Object.prototype.hasOwnProperty.call(storage, k) ? storage[k] : null,
      setItem: (k, v) => { storage[k] = String(v); },
      removeItem: k => { delete storage[k]; },
      clear: () => { for (const k of Object.keys(storage)) delete storage[k]; },
    },
    document: {
      documentElement: { classList: { add() {} } },
      cookie: '',
      createElement: () => ({ canPlayType: () => '' }),
    },
    window: {
      addEventListener() {},
      removeEventListener() {},
      innerHeight: 800,
      confirm: () => true,
      location: { reload: () => { reloaded += 1; } },
    },
  });
  state.account.value = { id: '10001', nickname: '测试账号' };
  state.accountToken.value = 'a'.repeat(40);
  state.showDeviceModal.value = true;
  await state.revokeAccountSession({ id: 's1', current: true, device_name: 'Windows / Chrome' });
  assert.ok(requests.some(r => r.url === '/api/auth/sessions/s1' && r.options.method === 'DELETE'));
  assert.equal(state.account.value, null);
  assert.equal(state.accountToken.value, '');
  assert.equal(state.showDeviceModal.value, false);
  assert.equal(Object.keys(storage).length, 0, '本机 localStorage 应全部清空');
  assert.equal(reloaded, 1, '删除当前设备后应刷新为全新客户端状态');
});

test('deleting another device only removes that session without clearing local client data', async () => {
  const storage = { hongguo_account_token: 'a'.repeat(40) };
  let reloaded = 0;
  const state = client(async (url, options) => {
    if (String(url).startsWith('/api/auth/sessions/')) return response({ success: true, removedCurrent: false });
    return response({});
  }, {
    localStorage: {
      getItem: k => storage[k] ?? null,
      setItem: (k, v) => { storage[k] = String(v); },
      removeItem: k => { delete storage[k]; },
      clear: () => { for (const k of Object.keys(storage)) delete storage[k]; },
    },
    document: {
      documentElement: { classList: { add() {} } },
      cookie: '',
      createElement: () => ({ canPlayType: () => '' }),
    },
    window: {
      addEventListener() {},
      removeEventListener() {},
      innerHeight: 800,
      confirm: () => true,
      location: { reload: () => { reloaded += 1; } },
    },
  });
  state.account.value = { id: '10001', nickname: '测试账号' };
  state.accountToken.value = 'a'.repeat(40);
  state.accountSessions.value = [
    { id: 's1', current: true, device_name: '当前设备' },
    { id: 's2', current: false, device_name: '另一台设备' },
  ];
  await state.revokeAccountSession(state.accountSessions.value[1]);
  assert.equal(state.account.value.id, '10001');
  assert.equal(storage.hongguo_account_token, 'a'.repeat(40));
  assert.equal(reloaded, 0);
  assert.deepEqual(JSON.parse(JSON.stringify(state.accountSessions.value.map(s => s.id))), ['s1']);
});

test('logged-in device rows support custom title edit and show live upload/download speed', async () => {
  const requests = [];
  const state = client(async (url, options) => {
    requests.push({ url, options });
    if (url === '/api/auth/sessions/sess1' && options?.method === 'PATCH') {
      const body = JSON.parse(options.body);
      return response({ success: true, id: 'sess1', device_name: body.deviceName });
    }
    return response({});
  });
  state.account.value = { id: '10001', nickname: '测试账号' };
  state.accountToken.value = 'a'.repeat(40);
  state.accountSessions.value = [{ id: 'sess1', current: true, device_name: 'Windows / Chrome', upload_bps: 1024, download_bps: 2 * 1024 * 1024 }];
  assert.equal(state.formatTrafficSpeed(0), '0 B/s');
  assert.equal(state.formatTrafficSpeed(1536), '1.5 KB/s');
  assert.equal(state.formatTrafficSpeed(2 * 1024 * 1024), '2.00 MB/s');
  state.startEditSessionName(state.accountSessions.value[0]);
  assert.equal(state.editingSessionId.value, 'sess1');
  assert.equal(state.editingSessionName.value, 'Windows / Chrome');
  state.editingSessionName.value = '客厅电视';
  await state.saveSessionName(state.accountSessions.value[0]);
  const patch = requests.find(r => r.url === '/api/auth/sessions/sess1' && r.options.method === 'PATCH');
  assert.deepEqual(JSON.parse(patch.options.body), { deviceName: '客厅电视' });
  assert.equal(state.accountSessions.value[0].device_name, '客厅电视');
  assert.equal(state.editingSessionId.value, '');
  const html = fs.readFileSync(require.resolve('../../src/client/index.html'), 'utf8');
  assert.ok(html.includes('class="account-session-name-input"'));
  assert.ok(html.includes('class="account-session-rename-btn"'));
  assert.ok(html.includes('class="account-session-traffic"'));
  assert.ok(html.includes('上行 {{ formatTrafficSpeed(s.upload_bps) }}'));
  assert.ok(html.includes('下行 {{ formatTrafficSpeed(s.download_bps) }}'));
});

test('device traffic row shows total traffic before up/down speed and resets to the far right', async () => {
  const requests = [];
  const state = client(async (url, options) => {
    requests.push({ url, options });
    if (url === '/api/auth/sessions/sess1/traffic/reset') return response({ success: true, total_bytes: 0 });
    return response({});
  });
  assert.equal(state.formatTrafficVolume(0), '0 B');
  assert.equal(state.formatTrafficVolume(1536), '1.5 KB');
  assert.equal(state.formatTrafficVolume(5 * 1024 * 1024), '5.00 MB');
  state.account.value = { id: '10001', nickname: '测试账号' };
  state.accountToken.value = 'a'.repeat(40);
  state.accountSessions.value = [{ id: 'sess1', current: true, device_name: '设备', upload_bps: 0, download_bps: 1024, total_bytes: 5 * 1024 * 1024 }];
  await state.resetSessionTraffic(state.accountSessions.value[0]);
  assert.ok(requests.some(r => r.url === '/api/auth/sessions/sess1/traffic/reset' && r.options.method === 'POST'));
  assert.equal(state.accountSessions.value[0].total_bytes, 0);
  const html = fs.readFileSync(require.resolve('../../src/client/index.html'), 'utf8');
  const start = html.indexOf('class="account-session-traffic"');
  const line = html.slice(start, html.indexOf('</div>', start));
  const totalIdx = line.indexOf('总流量 {{ formatTrafficVolume(s.total_bytes) }}');
  const upIdx = line.indexOf('上行 {{ formatTrafficSpeed(s.upload_bps) }}');
  const downIdx = line.indexOf('下行 {{ formatTrafficSpeed(s.download_bps) }}');
  const resetIdx = line.indexOf('account-session-traffic-reset');
  assert.ok(totalIdx >= 0 && upIdx > totalIdx && downIdx > upIdx && resetIdx > downIdx, '重置按钮应与流量信息同一行并位于最右');
  const topStart = html.indexOf('class="account-session-top"');
  const topEnd = html.indexOf('class="account-session-traffic"', topStart);
  assert.ok(html.slice(topStart, topEnd).includes('account-session-revoke'), '删除按钮位于上方操作行');
  const css = fs.readFileSync(require.resolve('../../src/client/css/app.css'), 'utf8');
  assert.match(css, /\.account-session-top\s*\{[^}]*justify-content:\s*space-between/);
  assert.match(css, /\.account-session-traffic-reset\s*\{[^}]*margin-left:\s*auto[^}]*height:\s*28px/);
});


test('logged-in devices modal only closes via X and traffic reset matches delete button in yellow', () => {
  const html = fs.readFileSync(require.resolve('../../src/client/index.html'), 'utf8');
  const css = fs.readFileSync(require.resolve('../../src/client/css/app.css'), 'utf8');
  assert.ok(html.includes('<div v-if="showDeviceModal" class="account-modal-overlay">'));
  assert.ok(!html.includes('v-if="showDeviceModal" class="account-modal-overlay" @click.self'));
  const deviceModalStart = html.indexOf('aria-label="已登录设备"');
  const accountModalStart = html.indexOf('aria-label="红果账号"');
  const deviceModal = html.slice(deviceModalStart, accountModalStart);
  assert.ok(deviceModal.includes('title="关闭">✕</button>'));
  assert.ok(!deviceModal.includes('account-modal-icon'), '已登录设备弹窗标题前不显示图标');
  assert.ok(!deviceModal.includes('关闭 (Esc)'));
  assert.match(css, /\.account-session-traffic-reset\s*\{[^}]*height:\s*28px[^}]*border-radius:\s*var\(--radius-sm\)[^}]*color:\s*#ffd87a/);
  assert.ok(html.includes('@click="resetSessionTraffic(s)"'));
});


test('detail header login/search/settings buttons are hidden when sidebar is closed', () => {
  const css = fs.readFileSync(require.resolve('../../src/client/css/app.css'), 'utf8');
  const html = fs.readFileSync(require.resolve('../../src/client/index.html'), 'utf8');
  assert.ok(html.includes("'detail-sidebar-closed': viewMode === 'theater' && !flowImmersive && !sidebarOpen"));
  assert.match(css, /\.app-header\.detail-corner-header\.detail-sidebar-closed\s*\{[^}]*display:\s*none\s*!important/);
});

test('mute toggle restores previous volume and falls back to 10% when muted at zero', () => {
  const state = client(async () => response({}));
  state.volume.value = 0.8;
  state.videoEl.value = { volume: 0.8, muted: false };
  state.toggleMute();
  assert.equal(state.isMuted.value, true);
  assert.equal(state.videoEl.value.muted, true);
  assert.equal(state.volume.value, 0.8);
  state.toggleMute();
  assert.equal(state.isMuted.value, false);
  assert.equal(state.videoEl.value.muted, false);
  assert.equal(state.volume.value, 0.8);
  assert.equal(state.videoEl.value.volume, 0.8);

  state.volume.value = 0;
  state.videoEl.value = { volume: 0, muted: false };
  state.toggleMute();
  assert.equal(state.isMuted.value, true);
  state.toggleMute();
  assert.equal(state.isMuted.value, false);
  assert.equal(state.volume.value, 0.1);
  assert.equal(state.videoEl.value.volume, 0.1);
  assert.equal(state.videoEl.value.muted, false);
});

test('volume popup contains a mute button with the same volume icon and 1% slider step', () => {
  const html = fs.readFileSync(require.resolve('../../src/client/index.html'), 'utf8');
  const css = fs.readFileSync(require.resolve('../../src/client/css/app.css'), 'utf8');
  const popupStart = html.indexOf('class="volume-popup"');
  const popupEnd = html.indexOf('</button>', html.indexOf('class="ctrl-btn volume-btn"', popupStart));
  const popup = html.slice(popupStart, popupEnd);
  assert.ok(popup.includes('class="volume-popup-mute-btn"'));
  assert.ok(popup.includes('@click.stop="toggleMute"'));
  assert.ok(popup.includes('class="volume-icon"'));
  assert.ok(popup.includes('step="0.01"'));
  assert.match(css, /\.volume-popup-mute-btn\s*\{/);
});

test('volume popup auto-hides 5s after pointer leaves and closes immediately on outside actions', () => {
  const timers = [];
  const state = client(async () => response({}), {
    setTimeout: (fn, ms) => { const id = timers.length + 1; timers.push({ id, fn, ms, cancelled: false }); return id; },
    clearTimeout: id => { const t = timers.find(x => x.id === id); if (t) t.cancelled = true; },
  });
  state.toggleVolumeSlider();
  assert.equal(state.showVolumeSlider.value, true);
  assert.ok(timers.some(t => !t.cancelled && t.ms === 5000), '打开弹窗后应启动 5 秒自动收起计时');
  state.handleVolumePopupEnter();
  assert.ok(timers.filter(t => t.ms === 5000).every(t => t.cancelled), '鼠标进入弹窗后取消自动收起');
  state.handleVolumePopupLeave();
  const hideTimer = timers.filter(t => !t.cancelled && t.ms === 5000).at(-1);
  assert.ok(hideTimer, '鼠标离开弹窗后应重新启动 5 秒计时');
  hideTimer.fn();
  assert.equal(state.showVolumeSlider.value, false, '离开 5 秒后自动收起');

  state.toggleVolumeSlider();
  state.handleGlobalPointerDown({ target: { closest: () => null } });
  assert.equal(state.showVolumeSlider.value, false, '点击其他元素立即收起');

  state.toggleVolumeSlider();
  state.handleGlobalWheel({ deltaY: 100, target: { closest: () => null }, preventDefault() {} });
  assert.equal(state.showVolumeSlider.value, false, '在其他区域滚轮立即收起');
  const html = fs.readFileSync(require.resolve('../../src/client/index.html'), 'utf8');
  assert.ok(html.includes('class="volume-popup" @pointerenter="handleVolumePopupEnter" @pointerleave="handleVolumePopupLeave"'));
});

test('entering detail page auto-loads comments without clicking comments tab', async () => {
  const requests = [];
  const state = client(async (url) => {
    requests.push(url);
    if (String(url).startsWith('/api/comments?')) {
      return response({ success: true, items: [{ comment_id: 'c1', author: '用户A', content: '很好看', likes: 5 }], total: 1, hasMore: false });
    }
    if (url.startsWith('/api/series/')) {
      return response({
        series_id: '1', series_title: '测试剧', total: 2,
        episodes: [{ vid: '11', vid_index: 1 }, { vid: '12', vid_index: 2 }],
      });
    }
    if (url.endsWith('/related')) return response({ success: true, results: [] });
    return response({});
  });
  await state.openTheater({ series_id: '1', series_title: '测试剧' });
  assert.equal(state.sidebarTab.value, 'episodes', '默认仍显示选集标签');
  assert.ok(requests.some(u => String(u).startsWith('/api/comments?') && u.includes('vid=11')), '进入详情页应立即请求评论');
  await new Promise(r => setImmediate(r));
  assert.equal(state.comments.value.length, 1);
  assert.equal(state.comments.value[0].content, '很好看');
  // 点击评论标签不应重复请求（已经自动加载）
  const before = requests.filter(u => String(u).startsWith('/api/comments?')).length;
  state.openSidebarTab('comments');
  await new Promise(r => setImmediate(r));
  assert.equal(requests.filter(u => String(u).startsWith('/api/comments?')).length, before);
});

test('danmaku loads all fetched comments by default without fill limit or truncation notice', async () => {
  const items = Array.from({ length: 40 }, (_, i) => ({
    text: `弹幕${i + 1}`,
    time: i,
    likes: i * 2,
  }));
  const loadState = client(async (url) => {
    if (String(url).startsWith('/api/danmaku/')) {
      return response({ success: true, items, notice: '弹幕较多，本次仅载入前 129 条' });
    }
    return response({});
  });
  loadState.activeSeries.value = { series_id: '1' };
  loadState.activeEpisodes.value = [{ vid: '11', vid_index: 1 }];
  loadState.activeEpisodeIndex.value = 1;
  await loadState.loadDanmaku(true);
  assert.equal(loadState.danmakuItems.value.length, 40, '默认应载入全部弹幕');
  const html = fs.readFileSync(require.resolve('../../src/client/index.html'), 'utf8');
  assert.ok(!html.includes('弹幕填充数量'));
});

test('switching episodes and auto-advancing fetches danmaku and refreshes comments for the new episode', async () => {
  const requests = [];
  const state = client(async (url) => {
    requests.push(url);
    if (String(url).startsWith('/api/comments?')) {
      const vid = new URL(url, 'http://x').searchParams.get('vid');
      return response({ success: true, items: [{ comment_id: 'c-' + vid, author: '用户', content: '评论-' + vid, likes: 1 }], total: 1, hasMore: false });
    }
    if (String(url).startsWith('/api/danmaku/')) {
      const vid = url.split('/').pop().split('?')[0];
      return response({ success: true, items: [{ text: '弹幕-' + vid, time: 10, likes: 99 }] });
    }
    if (url.startsWith('/api/series/')) {
      return response({
        series_id: '1', series_title: '连播测试剧', total: 3,
        episodes: [{ vid: '11', vid_index: 1 }, { vid: '12', vid_index: 2 }, { vid: '13', vid_index: 3 }],
      });
    }
    if (url.endsWith('/related')) return response({ success: true, results: [] });
    return response({});
  });
  const video = {
    duration: 10, currentTime: 0, volume: 1, muted: false, playbackRate: 1,
    videoWidth: 1080, videoHeight: 1920, paused: false,
    pause() {}, play: async () => {}, load() {},
  };
  state.videoEl.value = video;
  await state.openTheater({ series_id: '1', series_title: '连播测试剧' });
  await new Promise(r => setImmediate(r));
  assert.equal(state.activeEpisodeIndex.value, 1);
  assert.ok(requests.some(u => String(u).startsWith('/api/danmaku/1/11')));
  assert.ok(requests.some(u => String(u).startsWith('/api/comments?') && u.includes('vid=11')));
  assert.equal(state.comments.value[0].content, '评论-11');
  assert.equal(state.danmakuItems.value[0].text, '弹幕-11');

  // 手动/自动切换下一集
  const beforeDanmaku = requests.filter(u => String(u).startsWith('/api/danmaku/')).length;
  const beforeComments = requests.filter(u => String(u).startsWith('/api/comments?')).length;
  state.playNextEpisode();
  await new Promise(r => setImmediate(r));
  await new Promise(r => setImmediate(r));
  assert.equal(state.activeEpisodeIndex.value, 2);
  assert.ok(requests.filter(u => String(u).startsWith('/api/danmaku/')).length > beforeDanmaku);
  assert.ok(requests.filter(u => String(u).startsWith('/api/comments?')).length > beforeComments);
  assert.ok(requests.some(u => String(u).startsWith('/api/danmaku/1/12')));
  assert.ok(requests.some(u => String(u).startsWith('/api/comments?') && u.includes('vid=12')));
  assert.equal(state.comments.value[0].content, '评论-12');
  assert.equal(state.danmakuItems.value[0].text, '弹幕-12');

  // 本集播放结束自动连播到下一集
  state.onEnded({ target: video });
  await new Promise(r => setImmediate(r));
  await new Promise(r => setImmediate(r));
  assert.equal(state.activeEpisodeIndex.value, 3);
  assert.ok(requests.some(u => String(u).startsWith('/api/danmaku/1/13')));
  assert.ok(requests.some(u => String(u).startsWith('/api/comments?') && u.includes('vid=13')));
  assert.equal(state.comments.value[0].content, '评论-13');
  assert.equal(state.danmakuItems.value[0].text, '弹幕-13');
});


test('hovering one danmaku item pauses only that comment and leaving resumes it', async () => {
  const instances = [];
  class FakeDanmaku {
    constructor(options) { this.options = options; instances.push(this); this.hoverCalls = []; }
    destroy() {}
    resize() {}
    seek() {}
    pause() { this.pauseCount = (this.pauseCount || 0) + 1; }
    play() { this.playCount = (this.playCount || 0) + 1; }
    setHoveredComment(target, paused) { this.hoverCalls.push([target, paused]); }
  }
  const state = client(async (url) => {
    if (String(url).startsWith('/api/danmaku/')) return response({ success: true, items: [{ time: 2, text: '弹幕', likes: 10 }] });
    if (url.startsWith('/api/series/')) return response({ series_id: '123456', series_title: '测试剧', episodes: [{ vid: '111111', vid_index: 1 }] });
    if (url.endsWith('/related')) return response({ success: true, results: [] });
    return response({});
  }, { Danmaku: FakeDanmaku });
  state.videoEl.value = { paused: false, pause() {}, play: async () => {} };
  state.danmakuLayer.value = { offsetWidth: 800, offsetHeight: 96 };
  await state.openTheater({ series_id: '123456' });
  await new Promise(r => setImmediate(r));
  const engine = instances.at(-1);
  const itemTarget = { closest: selector => selector === '.danmaku-item' ? {} : null };
  const pauseBefore = engine.pauseCount || 0;
  const playBefore = engine.playCount || 0;
  state.handleDanmakuHoverStart({ target: itemTarget });
  assert.deepEqual(engine.hoverCalls[0], [itemTarget, true], '鼠标悬浮时只暂停当前这一条弹幕');
  state.handleDanmakuHoverEnd({ target: itemTarget, relatedTarget: null });
  assert.deepEqual(engine.hoverCalls[1], [itemTarget, false], '鼠标离开后恢复该条弹幕');
  assert.equal(engine.pauseCount || 0, pauseBefore, '不应暂停整个弹幕引擎');
  assert.equal(engine.playCount || 0, playBefore, '其他弹幕始终正常滚动');
  const html = fs.readFileSync(require.resolve('../../src/client/index.html'), 'utf8');
  const css = fs.readFileSync(require.resolve('../../src/client/css/app.css'), 'utf8');
  assert.ok(html.includes('@pointerover="handleDanmakuHoverStart" @pointerout="handleDanmakuHoverEnd"'));
  assert.match(css, /\.danmaku-item\s*\{[^}]*pointer-events:\s*auto/);
});

test('danmaku engine motion uses wall-clock time independent of playbackRate', () => {
  const lib = fs.readFileSync(require.resolve('../../src/client/js/danmaku.dom.js'), 'utf8');
  assert.ok(lib.includes('this._.wallTime'), '弹幕引擎应按墙钟时间推进运动');
  assert.ok(lib.includes('this._.lastTick = null'), '暂停/恢复应重置帧间隔');
  const elapsedLine = lib.split('\n').find(line => line.includes('var elapsed = totalWidth'));
  assert.ok(elapsedLine && elapsedLine.includes('motionTime - cmt._utc'), '弹幕位移应使用墙钟 motionTime 而非倍速时间');
  assert.ok(lib.includes('setHoveredComment'), '弹幕引擎支持仅暂停被悬浮的单个弹幕');
  assert.ok(lib.includes('_hoverPaused') && lib.includes('frameDelta'), '仅对悬浮弹幕补偿帧位移，其余弹幕不受影响');
});

test('comment rich text renders bracket emoji tokens and preserves images in comments and replies', () => {
  const state = client(async () => response({}));
  const segments = state.parseCommentRichText('优势在我[笑哭][赞]厉害[未知表情]');
  assert.deepEqual(JSON.parse(JSON.stringify(segments)), [
    { type: 'text', text: '优势在我' },
    { type: 'emoji', text: '😂' },
    { type: 'emoji', text: '👍' },
    { type: 'text', text: '厉害[未知表情]' },
  ]);
  assert.equal(state.replyCommentText({ reply_to_user: '小明', content: '哈哈[大笑]' }), '回复 @小明：哈哈[大笑]');
  state.openCommentImage('https://example.com/a.webp');
  assert.equal(state.commentImagePreview.value, 'https://example.com/a.webp');
  const html = fs.readFileSync(require.resolve('../../src/client/index.html'), 'utf8');
  const css = fs.readFileSync(require.resolve('../../src/client/css/app.css'), 'utf8');
  assert.ok(html.includes('class="comment-emoji"'));
  assert.ok(html.includes('class="comment-image"'));
  assert.ok(html.includes('parseCommentRichText(c.content)'));
  assert.ok(html.includes('parseCommentRichText(replyCommentText(r))'));
  assert.ok(html.includes('v-if="c.images && c.images.length"'));
  assert.ok(html.includes('v-if="r.images && r.images.length"'));
  assert.ok(html.includes('comment-image-preview-overlay'));
  assert.match(css, /\.comment-image\s*\{/);
  assert.match(css, /\.comment-emoji\s*\{/);
});

test('top 30 high-like comments are added into danmaku pool with emoji converted', async () => {
  const comments = Array.from({ length: 35 }, (_, i) => ({
    comment_id: `c${i}`,
    author: `用户${i}`,
    content: `评论${i}[笑哭]`,
    likes: i * 2,
    created_at: 1000 + i,
  }));
  const officialDanmaku = [{ time: 5, text: '官方弹幕', likes: 999 }];
  const state = client(async (url) => {
    if (String(url).startsWith('/api/comments?')) {
      return response({ success: true, items: comments, total: 35, hasMore: false });
    }
    if (String(url).startsWith('/api/danmaku/')) {
      return response({ success: true, items: officialDanmaku });
    }
    return response({});
  });
  state.activeSeries.value = { series_id: '123456' };
  state.activeEpisodes.value = [{ vid: '111111', vid_index: 1 }];
  state.activeEpisodeIndex.value = 1;
  state.duration.value = 100;
  await state.loadComments(true);
  await state.loadDanmaku(true);
  assert.equal(state.comments.value.length, 35);
  const items = state.danmakuItems.value;
  assert.equal(items.length, 31, '官方弹幕 + 评论高赞前 30 条');
  assert.equal(items[0].text, '官方弹幕');
  const commentItems = items.filter(item => item.source === 'comment');
  assert.equal(commentItems.length, 30);
  assert.equal(Math.min(...commentItems.map(item => item.likes)), 10, '只加入点赞最高的 30 条评论');
  assert.ok(commentItems.every(item => item.text.endsWith('😂') && !item.text.includes('[笑哭]')), '评论表情应转成表情符号');
  assert.ok(commentItems.every(item => item.time >= 0.5 && item.time <= 99), '评论弹幕应均匀分布在视频时长内');
  assert.ok(commentItems.some(item => item.text.startsWith('评论34')), '最高赞评论应包含在内');
});

test('active episode button is enlarged and highlighted without play triangle icon', () => {
  const html = fs.readFileSync(require.resolve('../../src/client/index.html'), 'utf8');
  const css = fs.readFileSync(require.resolve('../../src/client/css/app.css'), 'utf8');
  const start = html.indexOf('class="episode-grid"');
  const grid = html.slice(start, html.indexOf('</div>', html.indexOf('</button>', start)));
  assert.ok(!grid.includes('eq-icon'));
  assert.ok(!grid.includes('▶'));
  assert.ok(grid.includes('class="ep-num"'));
  assert.match(css, /\.episode-btn\.active\s*\{[^}]*transform:\s*scale\(1\.12\)/);
  assert.match(css, /\.episode-btn\.active\s*\{[^}]*box-shadow:\s*inset[^;]*0 0 12px/);
  assert.ok(!css.includes('.eq-icon'));
});


test('manual update interface menu calls source-pack check endpoint for jackotom pack update', async () => {
  const requests = [];
  const state = client(async (url, options) => {
    requests.push({ url, options });
    if (url === '/api/source-pack/check') return response({ success: true, revision: 5, updated: true, issuedAt: '2026-12-27T00:00:00Z' });
    return response({});
  });
  assert.equal(state.sourcePackUpdateState.value, 'idle');
  await state.checkSourcePackUpdate();
  const req = requests.find(r => r.url === '/api/source-pack/check');
  assert.ok(req && req.options.method === 'POST');
  assert.deepEqual(JSON.parse(req.options.body), { force: true });
  assert.equal(state.sourcePackUpdateState.value, 'done');
  assert.equal(state.sourcePackUpdateMessage.value, '接口已更新到最新版本');
  assert.equal(state.sourcePackUpdateInfo.value.revision, 5);
  const html = fs.readFileSync(require.resolve('../../src/client/index.html'), 'utf8');
  assert.ok(html.includes('@click="checkSourcePackUpdate"'));
  assert.ok(html.includes('手动更新接口'));
  assert.ok(html.includes('当前接口版本：第 {{ sourcePackUpdateInfo?.revision || 0 }} 版'));
  assert.ok(!html.includes('GitHub 最新：v{{ updateInfo?.latest }}'));
});

test('software update menu item sits above manual interface update and modal check/start flows work', async () => {
  const requests = [];
  const state = client(async (url, options) => {
    requests.push({ url, options });
    if (url === '/api/update/status') return response({ success: true, data: { state: 'idle', active: false, current_version: '1.0.0' } });
    if (url === '/api/update/check') return response({
      success: true, current_version: '1.0.0', latest_version: '1.0.1', has_update: true,
      size: 204800, changelog: '优化播放体验', published_at: '2026-12-27T00:00:00Z', blocked: false,
    });
    if (url === '/api/update/start') return response({ success: true, data: { state: 'checking', active: true, progress: 0, current_version: '1.0.0' } });
    return response({});
  });
  assert.equal(state.showSoftwareUpdateModal.value, false);
  await state.openSoftwareUpdateModal();
  assert.equal(state.showSoftwareUpdateModal.value, true);
  assert.equal(state.softwareUpdateCheck.value.latest_version, '1.0.1');
  assert.equal(state.softwareUpdateCheck.value.has_update, true);
  await state.startSoftwareUpdate();
  const startReq = requests.find(r => r.url === '/api/update/start');
  assert.ok(startReq && startReq.options.method === 'POST');
  assert.equal(state.softwareUpdateStatus.value.state, 'checking');
  state.closeSoftwareUpdateModal();
  assert.equal(state.showSoftwareUpdateModal.value, false);
  const html = fs.readFileSync(require.resolve('../../src/client/index.html'), 'utf8');
  const menuStart = html.indexOf('<div v-if="showAppMenu" class="header-dropdown-menu"');
  const menu = html.slice(menuStart, html.indexOf('</header>', menuStart));
  const softwareIdx = menu.indexOf('软件更新');
  const manualIdx = menu.indexOf('手动更新接口');
  assert.ok(softwareIdx > 0 && manualIdx > softwareIdx, '软件更新应排在手动更新接口上方');
  assert.ok(html.includes('aria-label="软件更新"'));
  assert.ok(html.includes('@click="openSoftwareUpdateModal"'));
  assert.ok(html.includes('@click="startSoftwareUpdate"'));
  assert.ok(html.includes('立即更新'));
});

test('local history, progress, favorites and detail requests carry device serial or account token headers', async () => {
  const requests = [];
  const state = client(async (url, options) => {
    requests.push({ url: String(url), options });
    if (url === '/api/history') return response([]);
    if (url === '/api/search-history') return response([]);
    if (url.startsWith('/api/series/')) return response({ series_id: '1', episodes: [{ vid: '11', vid_index: 1 }] });
    return response({});
  });
  const deviceId = state.deviceId.value;
  assert.match(deviceId, /^[A-Za-z0-9_-]{8,64}$/);
  // 未登录：携带设备串号，不带 Authorization
  state.currentTab.value = 'history';
  await state.loadCatalog();
  const historyReq = requests.find(r => r.url === '/api/history');
  assert.equal(historyReq?.options?.headers?.['X-Device-Id'], deviceId);
  assert.equal(historyReq?.options?.headers?.Authorization, undefined);
  state.activeSeries.value = { series_id: '1', series_title: '测试剧', cover: '', total: 1 };
  state.currentTab.value = 'recommend';
  await state.loadPreferences();
  await state.loadSearchHistory();
  const prefsReq = requests.find(r => r.url === '/api/preferences');
  assert.equal(prefsReq?.options?.headers?.['X-Device-Id'], deviceId);
  const searchHistoryReq = requests.find(r => r.url === '/api/search-history');
  assert.equal(searchHistoryReq?.options?.headers?.['X-Device-Id'], deviceId);
  state.activeEpisodes.value = [{ vid: '11', vid_index: 1 }];
  state.activeEpisodeIndex.value = 1;
  state.viewMode.value = 'theater';
  state.videoEl.value = {
    duration: 100, currentTime: 12, volume: 1, muted: false, playbackRate: 1,
    videoWidth: 1080, videoHeight: 1920, paused: false, pause() {}, play: async () => {},
  };
  state.onLoadedMetadata();
  state.currentTime.value = 12;
  state.saveProgressNow();
  await new Promise(r => setImmediate(r));
  const progressReq = requests.filter(r => r.url === '/api/progress').at(-1);
  assert.equal(progressReq?.options?.headers?.['X-Device-Id'], deviceId);
  assert.equal(progressReq?.options?.headers?.Authorization, undefined);

  // 登录后：同一批接口改带账号 token，由服务端按账号身份隔离
  state.account.value = { id: '10001', nickname: '测试账号' };
  state.accountToken.value = 'a'.repeat(40);
  requests.length = 0;
  await state.openTheater({ series_id: '1', series_title: '测试剧' });
  const detailReq = requests.find(r => r.url.startsWith('/api/series/1'));
  assert.ok(String(detailReq?.url || '').startsWith('/api/series/1'));
  assert.equal(detailReq?.options?.headers?.Authorization, `Bearer ${'a'.repeat(40)}`);
  assert.equal(detailReq?.options?.headers?.['X-Device-Id'], deviceId);
  const prefsReq2 = await (async () => {
    await state.loadPreferences();
    return requests.filter(r => r.url === '/api/preferences').at(-1);
  })();
  assert.equal(prefsReq2?.options?.headers?.Authorization, `Bearer ${'a'.repeat(40)}`);
});

test('catalog recommendation requests include logged-in account authorization header', async () => {
  const requests = [];
  const state = client(async (url, options) => {
    requests.push({ url, options });
    if (String(url).startsWith('/api/catalog')) return response({ success: true, results: [{ series_id: '1', series_title: '推荐剧' }], hasMore: true });
    return response({});
  });
  state.account.value = { id: '10001', nickname: '测试账号' };
  state.accountToken.value = 'a'.repeat(40);
  state.currentTab.value = 'recommend';
  await state.loadCatalog();
  const req = requests.find(r => String(r.url).startsWith('/api/catalog?category=recommend'));
  assert.ok(req);
  assert.ok(String(req.options?.headers?.Authorization || '').startsWith('Bearer '));
});

test('official badges render on poster cards and after flow episode info', async () => {
  const html = fs.readFileSync(require.resolve('../../src/client/index.html'), 'utf8');
  assert.ok(html.includes('class="official-badge"') && html.includes('drama.official_badge'));
  assert.ok(html.includes('class="flow-title-badge"') && html.includes('activeSeries?.official_badge'));
  const state = client(async url => {
    if (String(url).startsWith('/api/series/')) return response({ series_id: '1', series_title: '测试剧', total: 1, episodes: [{ vid: '11', vid_index: 1 }] });
    return response({});
  });
  await state.openTheater({ series_id: '1', series_title: '测试剧', official_badge: '新剧', official_badge_color: '#00AE83' });
  assert.equal(state.activeSeries.value.official_badge, '新剧');
  assert.equal(state.activeSeries.value.official_badge_color, '#00AE83');
});

test('poster lists show back-to-top after 20 items when scrolled down', () => {
  let scrolledTo = null;
  const state = client(async url => response(String(url).startsWith('/api/catalog') ? { results: [], hasMore: false } : []), {
    window: { addEventListener() {}, removeEventListener() {}, scrollY: 1200, scrollTo(options) { scrolledTo = options; } },
  });
  state.currentTab.value = 'rankings';
  state.rankingGroup.value = 'all';
  state.rankingBoard.value = 'ranklist_hot_play_sc';
  state.currentDramas.value = Array.from({ length: 20 }, (_, i) => ({ series_id: String(i + 1) }));
  state.handleCatalogScroll();
  assert.equal(state.showBackToTop.value, false);
  state.currentDramas.value = Array.from({ length: 21 }, (_, i) => ({ series_id: String(i + 1) }));
  state.handleCatalogScroll();
  assert.equal(state.showBackToTop.value, true);
  state.scrollToCatalogTop();
  assert.equal(scrolledTo.top, 0);
  assert.equal(scrolledTo.behavior, 'smooth');
  assert.equal(state.showBackToTop.value, false);

  state.currentDramas.value = Array.from({ length: 21 }, (_, i) => ({ series_id: String(i + 1) }));
  state.handleCatalogScroll();
  assert.equal(state.showBackToTop.value, true);
  state.rankingGroup.value = 'character';
  state.rankingBoard.value = 'character';
  state.updateBackToTopVisibility();
  assert.equal(state.showBackToTop.value, false, '演员/角色卡片榜不显示海报回到顶部按钮');
});

test('mine refresh button reloads history, reservations and favorites only on mine tabs', async () => {
  const html = fs.readFileSync(require.resolve('../../src/client/index.html'), 'utf8');
  assert.ok(html.includes('class="mine-refresh-btn"') && html.includes('@click="refreshMineList"'));
  assert.ok(html.includes('class="back-to-top-btn"') && html.includes('@click="scrollToCatalogTop"'));
  const requests = [];
  const state = client(async url => {
    const target = String(url);
    requests.push(target);
    if (target.startsWith('/api/account/history') && !target.includes('sync-local')) {
      return response({ success: true, results: [{ series_id: 'h1', series_title: '历史' }] });
    }
    if (target.startsWith('/api/reservations')) return response({ success: true, results: [], hasMore: false });
    if (target.startsWith('/api/account/favorites')) {
      return response({ success: true, results: [{ series_id: 'f1', series_title: '收藏' }] });
    }
    if (target === '/api/favorites') return response([]);
    return response({});
  });
  state.account.value = { id: '10001', nickname: '测试账号' };
  state.accountToken.value = 'a'.repeat(40);
  const tabs = [
    ['history', u => u.startsWith('/api/account/history') && !u.includes('sync-local')],
    ['reservations', u => u.startsWith('/api/reservations')],
    ['favorites', u => u.startsWith('/api/account/favorites')],
  ];
  for (const [tab, matcher] of tabs) {
    state.switchTab(tab);
    await new Promise(r => setImmediate(r));
    const before = requests.filter(matcher).length;
    await state.refreshMineList();
    const after = requests.filter(matcher).length;
    assert.equal(after, before + 1, `${tab} 刷新应重新请求接口`);
  }
  state.switchTab('recommend');
  await new Promise(r => setImmediate(r));
  const before = requests.length;
  await state.refreshMineList();
  assert.equal(requests.length, before, '非我的页不应触发刷新请求');
});

test('top navigation uses 我的 with 历史/预约/收藏 sub-options', async () => {
  const html = fs.readFileSync(require.resolve('../../src/client/index.html'), 'utf8');
  const start = html.indexOf('<nav class="nav-tabs"');
  const nav = html.slice(start, html.indexOf('</nav>', start));
  const labels = ['我的', '榜单', '筛选', '真人', 'AI', '推荐'];
  const positions = labels.map(label => nav.indexOf(`>${label}<`));
  assert.ok(positions.every(pos => pos > 0), '顶部标签应包含全部固定标签');
  assert.deepEqual(positions, positions.slice().sort((a, b) => a - b), '顶部标签顺序应为 我的/榜单/筛选/真人/AI/推荐');
  assert.ok(!nav.includes("switchTab('history')") && !nav.includes("switchTab('favorites')") && !nav.includes("switchTab('reservations')"));
  const minePanel = html.slice(html.indexOf('class="discover-panel mine-panel"'), html.indexOf('<!-- 榜单页', html.indexOf('class="discover-panel mine-panel"')));
  const subLabels = ['历史', '预约', '收藏'];
  const subPositions = subLabels.map(label => minePanel.indexOf(`>${label}<`));
  assert.ok(subPositions.every(pos => pos > 0));
  assert.deepEqual(subPositions, subPositions.slice().sort((a, b) => a - b), '我的子选项顺序应为 历史/预约/收藏');

  const state = client(async url => {
    if (url.startsWith('/api/catalog')) return response({ results: [], hasMore: false });
    return response([]);
  });
  state.openMineTab();
  await new Promise(r => setImmediate(r));
  assert.equal(state.currentTab.value, 'history');
  assert.equal(state.isMineTab.value, true);
  state.switchMineTab('reservations');
  await new Promise(r => setImmediate(r));
  assert.equal(state.currentTab.value, 'reservations');
  state.switchMineTab('favorites');
  await new Promise(r => setImmediate(r));
  assert.equal(state.currentTab.value, 'favorites');
});

test('rankings tab loads official groups and reloads posters when board/group changes', async () => {
  const requests = [];
  const state = client(async url => {
    requests.push(String(url));
    if (url === '/api/rankings/meta') {
      return response({
        success: true,
        groups: [
          { id: 'all', label: '全部', boards: [
            { id: 'ranklist_hot_sc', label: '推荐榜', genders: [{ id: '', label: '总榜' }, { id: 'gender_male', label: '男频' }] },
            { id: 'ranklist_hot_play_sc', label: '热播榜', genders: [{ id: '', label: '总榜' }] },
          ] },
          { id: 'human', label: '真人剧', boards: [
            { id: 'human_hot_play', label: '热播榜', genders: [{ id: '', label: '总榜' }] },
          ] },
        ],
      });
    }
    if (String(url).startsWith('/api/rankings/list')) {
      return response({ success: true, results: [{ series_id: 'r1', series_title: '榜单剧' }], hasMore: false });
    }
    return response({});
  });
  state.switchTab('rankings');
  await new Promise(r => setImmediate(r));
  await new Promise(r => setImmediate(r));
  assert.equal(state.rankingGroups.value.length, 2);
  assert.ok(requests.some(url => url.startsWith('/api/rankings/list?group=all&board=ranklist_hot_play_sc')));
  assert.equal(state.currentDramas.value[0].series_title, '榜单剧');

  state.selectRankingGroup('human');
  await new Promise(r => setImmediate(r));
  assert.equal(state.rankingBoard.value, 'human_hot_play');
  assert.ok(requests.some(url => url.includes('group=human') && url.includes('board=human_hot_play')));
});

test('rankings actor/character groups load 演员榜 and 角色榜 cards', async () => {
  const requests = [];
  const state = client(async url => {
    requests.push(String(url));
    if (url === '/api/rankings/meta') {
      return response({
        success: true,
        groups: [
          { id: 'all', label: '全部', boards: [{ id: 'ranklist_hot_play_sc', label: '热播榜', genders: [{ id: '', label: '总榜' }] }] },
          { id: 'ai_playlet', label: 'AI剧', boards: [{ id: 'ai_playlet_hot_play', label: '热播榜', genders: [] }] },
          { id: 'character', label: '角色', boards: [{ id: 'character', label: '角色榜', genders: [] }] },
          { id: 'ranklist_celebrity', label: '演员', boards: [
            { id: 'ranklist_series_actor', label: '剧星榜', genders: [] },
            { id: 'ranklist_actor_fans', label: '星光榜', genders: [] },
          ] },
        ],
      });
    }
    if (String(url).startsWith('/api/rankings/list')) {
      const board = new URL(`http://x${url}`).searchParams.get('board');
      const isCharacter = board === 'character';
      return response({
        success: true,
        kind: isCharacter ? 'characters' : 'actors',
        actors: [{ actor_id: `${board}-1`, name: isCharacter ? '独孤求败' : (board === 'ranklist_actor_fans' ? '星光演员' : '剧星演员'), rank: 1, avatar: '', score: isCharacter ? '5409万星光' : 'TOP 1', intro: '', sub_titles: [], rank_change: { type: 3 }, ...(isCharacter ? { kind: 'character' } : {}) }],
        results: [],
        hasMore: false,
      });
    }
    return response({ success: true, results: [], hasMore: false });
  });
  state.switchTab('rankings');
  await new Promise(r => setImmediate(r));
  await new Promise(r => setImmediate(r));
  assert.ok(state.rankingGroups.value.some(group => group.id === 'character' && group.label === '角色'));

  state.selectRankingGroup('character');
  await new Promise(r => setImmediate(r));
  await new Promise(r => setImmediate(r));
  assert.equal(state.rankingBoard.value, 'character');
  assert.equal(state.isCharacterRanking.value, true);
  assert.equal(state.isActorRanking.value, true);
  assert.equal(state.currentDramas.value[0].name, '独孤求败');
  assert.ok(requests.some(url => url.includes('group=character') && url.includes('board=character')));

  // 点击角色进入搜索后，鼠标侧键应返回角色榜
  await state.handleRankingPersonClick(state.currentDramas.value[0]);
  await new Promise(r => setImmediate(r));
  assert.equal(state.currentTab.value, 'search');
  let prevented = 0;
  state.handleGlobalMouseBack({ button: 3, preventDefault() { prevented += 1; }, stopPropagation() {} });
  await new Promise(r => setImmediate(r));
  await new Promise(r => setImmediate(r));
  assert.equal(prevented, 1);
  assert.equal(state.currentTab.value, 'rankings');
  assert.equal(state.rankingGroup.value, 'character');
  assert.equal(state.rankingBoard.value, 'character');
  assert.equal(state.currentDramas.value[0].name, '独孤求败');

  state.selectRankingGroup('ranklist_celebrity');
  await new Promise(r => setImmediate(r));
  await new Promise(r => setImmediate(r));
  assert.equal(state.rankingBoard.value, 'ranklist_series_actor');
  assert.equal(state.isCharacterRanking.value, false);
  assert.equal(state.isActorRanking.value, true);
  assert.equal(state.currentDramas.value[0].name, '剧星演员');
  assert.ok(requests.some(url => url.includes('group=ranklist_celebrity') && url.includes('board=ranklist_series_actor')));

  state.selectRankingBoard('ranklist_actor_fans');
  await new Promise(r => setImmediate(r));
  await new Promise(r => setImmediate(r));
  assert.equal(state.currentDramas.value[0].name, '星光演员');
  assert.ok(requests.some(url => url.includes('board=ranklist_actor_fans')));
  const html = fs.readFileSync(require.resolve('../../src/client/index.html'), 'utf8');
  assert.ok(html.includes('v-else-if="isActorRanking"') && html.includes('handleRankingPersonClick(actor)'));
});

test('filters multi-select dimensions send repeated params and keep single dimensions single', async () => {
  const requests = [];
  const selectorRows = [
    { type: 'category_dim_role', label: '全部设定', items: [{ id: 'cate_5265', label: '女帝' }, { id: 'cate_5260', label: '大女主' }] },
    { type: 'category_dim_theme', label: '全部主题', items: [{ id: 'cate_5000', label: '爱情' }, { id: 'cate_5007', label: '古装' }] },
  ];
  const state = client(async url => {
    requests.push(String(url));
    if (String(url).startsWith('/api/filters/list')) {
      return response({ success: true, selectorRows, results: [{ series_id: 'f1', series_title: '筛选剧' }], hasMore: false });
    }
    return response({});
  });
  state.switchTab('filters');
  await new Promise(r => setImmediate(r));
  await new Promise(r => setImmediate(r));
  assert.equal(state.isMultiFilterType('category_dim_role'), true);
  assert.equal(state.isMultiFilterType('category_dim_theme'), false);

  state.selectFilterOption('category_dim_role', 'cate_5265');
  await new Promise(r => setImmediate(r));
  state.selectFilterOption('category_dim_role', 'cate_5260');
  await new Promise(r => setImmediate(r));
  assert.deepEqual(JSON.parse(JSON.stringify(state.filterSelections.value.category_dim_role)), ['cate_5265', 'cate_5260']);
  assert.equal(state.isFilterSelected('category_dim_role', 'cate_5265'), true);
  assert.equal(state.isFilterSelected('category_dim_role', 'cate_5260'), true);
  assert.ok(requests.some(url => url.includes('category_dim_role=cate_5265&category_dim_role=cate_5260')));

  // 单选维度再次选择替换旧值
  state.selectFilterOption('category_dim_theme', 'cate_5000');
  await new Promise(r => setImmediate(r));
  state.selectFilterOption('category_dim_theme', 'cate_5007');
  await new Promise(r => setImmediate(r));
  assert.equal(state.filterSelections.value.category_dim_theme, 'cate_5007');

  // 再次点击取消一个多选项
  state.selectFilterOption('category_dim_role', 'cate_5265');
  await new Promise(r => setImmediate(r));
  assert.deepEqual(JSON.parse(JSON.stringify(state.filterSelections.value.category_dim_role)), ['cate_5260']);
  assert.ok(requests.some(url => url.includes('category_dim_role=cate_5260') && url.includes('category_dim_theme=cate_5007')));
});

test('filters tab renders official selector rows and reloads poster wall on selection', async () => {
  const requests = [];
  const selectorRows = [
    { type: 'genre', label: '全部体裁', items: [{ id: 'short_play', label: '真人剧' }, { id: 'comic_series', label: '漫剧' }] },
    { type: 'category_dim_theme', label: '全部主题', items: [{ id: 'cate_5000', label: '爱情' }, { id: 'cate_5022', label: '都市' }] },
  ];
  const makeItems = prefix => Array.from({ length: 18 }, (_, i) => ({ series_id: `${prefix}-${i + 1}`, series_title: `筛选剧${i + 1}` }));
  const state = client(async url => {
    requests.push(String(url));
    if (String(url).startsWith('/api/filters/list')) {
      return response({
        success: true,
        selectorRows,
        results: makeItems(url.includes('cate_5000') ? 'love' : 'all'),
        hasMore: true,
      });
    }
    return response({});
  });
  state.switchTab('filters');
  await new Promise(r => setImmediate(r));
  await new Promise(r => setImmediate(r));
  assert.equal(state.filterRows.value.length, 2);
  assert.ok(requests.some(url => url.startsWith('/api/filters/list?page=1')));
  assert.equal(state.currentDramas.value[0].series_id, 'all-1');

  state.selectFilterOption('category_dim_theme', 'cate_5000');
  await new Promise(r => setImmediate(r));
  await new Promise(r => setImmediate(r));
  assert.equal(state.filterSelections.value.category_dim_theme, 'cate_5000');
  assert.ok(requests.some(url => url === '/api/filters/list?page=1&category_dim_theme=cate_5000'));
  assert.equal(state.currentDramas.value[0].series_id, 'love-1');

  state.selectFilterOption('category_dim_theme', 'cate_5000');
  await new Promise(r => setImmediate(r));
  await new Promise(r => setImmediate(r));
  assert.equal(state.filterSelections.value.category_dim_theme, undefined);
});
