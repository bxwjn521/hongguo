const { test } = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const vm = require('node:vm');

function client() {
  let state;
  vm.runInNewContext(fs.readFileSync(require.resolve('../../src/client/js/app.js'), 'utf8'), {
    Vue: {
      ref: value => ({ value }),
      computed: fn => ({ get value() { return fn(); } }),
      nextTick: async fn => { if (fn) fn(); },
      watch() {},
      onMounted() {},
      onUnmounted() {},
      createApp: options => ({ mount() { state = options.setup(); } }),
    },
    navigator: { userAgent: '' },
    document: { documentElement: { classList: { add() {} } } },
    fetch: async () => ({ ok: true, status: 200, json: async () => ({ success: true }) }),
    console,
    setTimeout, clearTimeout, setInterval, clearInterval,
    window: { addEventListener() {}, removeEventListener() {} },
  });
  return state;
}

test('弹幕设置按钮按下立即调整，长按 350ms 后每 100ms 连续调整，松开立即停止', async () => {
  const sleep = ms => new Promise(resolve => setTimeout(resolve, ms));
  const state = client();
  state.danmakuOpacity.value = 0.8;
  assert.equal(state.danmakuOpacityPercent.value, 80);

  state.startDanmakuHold(() => state.updateDanmakuOpacityPercent(state.danmakuOpacityPercent.value - 1));
  try {
    assert.equal(state.danmakuOpacityPercent.value, 79, '按下应立即生效一次');

    const startedAt = Date.now();
    while (state.danmakuOpacityPercent.value === 79 && Date.now() - startedAt < 1200) await sleep(20);
    assert.ok(state.danmakuOpacityPercent.value < 79, '长按后应开始连续调整');

    const firstRepeat = state.danmakuOpacityPercent.value;
    await sleep(260);
    const held = state.danmakuOpacityPercent.value;
    assert.ok(held < firstRepeat, `长按期间应持续调整，实际 ${firstRepeat} -> ${held}`);

    state.stopDanmakuHold();
    await sleep(220);
    assert.equal(state.danmakuOpacityPercent.value, held, '停止后不应继续变化');
  } finally {
    state.stopDanmakuHold();
  }
});

test('弹幕设置按钮单击由 pointerdown 处理，键盘触发的 click 只执行一次', () => {
  const state = client();
  state.danmakuFontSize.value = 30;
  let calls = 0;
  const action = () => { calls++; state.updateDanmakuFontSize(state.danmakuFontSize.value + 1); };

  state.handleDanmakuStepClick({ detail: 1 }, action);
  assert.equal(calls, 0, '鼠标/触摸 click 不应重复执行 pointerdown 已处理的步进');

  state.handleDanmakuStepClick({ detail: 0 }, action);
  assert.equal(calls, 1, '键盘 Enter/Space 触发的 click 应执行一次');
  assert.equal(state.danmakuFontSize.value, 31);

  state.startDanmakuHold(() => { calls++; });
  state.stopDanmakuHold();
});

test('弹幕设置四个数值的八个按钮都绑定了长按连续调整', () => {
  const html = fs.readFileSync(require.resolve('../../src/client/index.html'), 'utf8');
  const panelMatch = /<div v-if="showDanmakuSettings" class="danmaku-panel"[\s\S]*?<div v-if="danmakuEnabled && danmakuStatus"/.exec(html);
  assert.ok(panelMatch, '应找到弹幕设置面板');
  const panel = panelMatch[0];
  assert.equal((panel.match(/@pointerdown\.prevent="startDanmakuHold\(/g) || []).length, 8);
  assert.equal((panel.match(/@pointerup="stopDanmakuHold"/g) || []).length, 8);
  assert.equal((panel.match(/@pointerleave="stopDanmakuHold"/g) || []).length, 8);
  assert.equal((panel.match(/@pointercancel="stopDanmakuHold"/g) || []).length, 8);
  assert.equal((panel.match(/@contextmenu\.prevent/g) || []).length, 8);
  for (const method of ['updateDanmakuRows', 'updateDanmakuFontSize', 'updateDanmakuScrollSeconds', 'updateDanmakuOpacityPercent']) {
    assert.equal((panel.match(new RegExp(`@pointerdown\\.prevent="startDanmakuHold\\(\\(\\) => ${method}\\(`, 'g')) || []).length, 2, `${method} 应在两个按钮上绑定长按`);
  }
  assert.ok(!/@click="updateDanmaku/.test(panel), '旧的单击绑定不应残留，避免与 pointerdown 重复执行');
});
