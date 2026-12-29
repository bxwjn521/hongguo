const { test } = require('node:test');
const assert = require('node:assert/strict');
const meter = require('../../src/server/services/trafficMeter');

test('traffic meter tracks per-client upload/download speed and decays to zero', () => {
  const realNow = Date.now;
  let now = 1_000_000;
  Date.now = () => now;
  try {
    meter.resetForTest();
    meter.record('HG-TEST-0001', 2048, 4096);
    let snap = meter.snapshot('HG-TEST-0001');
    assert.equal(snap.rx_bps, 1024);
    assert.equal(snap.tx_bps, 2048);
    assert.equal(snap.rx_total, 2048);
    assert.equal(snap.tx_total, 4096);
    assert.equal(snap.total_bytes, 6144);
    assert.deepEqual(meter.snapshot('HG-OTHER-0002').total_bytes, 0);
    assert.deepEqual(meter.resetTotals('HG-TEST-0001'), { rx_total: 0, tx_total: 0, total_bytes: 0 });
    assert.equal(meter.snapshot('HG-TEST-0001').total_bytes, 0);
    now += 2100;
    snap = meter.snapshot('HG-TEST-0001');
    assert.deepEqual(snap, { rx_bps: 0, tx_bps: 0, rx_total: 0, tx_total: 0, total_bytes: 0 });
    assert.equal(meter.clientIdFromRequest({ headers: { cookie: 'foo=1; hongguo_device_id=HG-ABC-1234' } }), 'HG-ABC-1234');
    assert.equal(meter.clientIdFromRequest({ headers: { 'x-device-id': 'HG-HEADER-99' } }), 'HG-HEADER-99');
  } finally {
    Date.now = realNow;
    meter.resetForTest();
  }
});
