const { test } = require('node:test');
const assert = require('node:assert/strict');
const Service = require('../../src/server/services/streamService').constructor;
const tick = () => new Promise(resolve => setImmediate(resolve));

test('downloads serialize, coalesce consumers, and abort only after the last disconnect', async () => {
  const service = new Service();
  const started = [];
  const finish = [];
  service.loadBuffer = async (vid, quality, signal) => {
    started.push({ vid, quality, signal });
    return new Promise((resolve, reject) => {
      finish.push(resolve);
      signal.addEventListener('abort', () => reject(signal.reason), { once: true });
    });
  };
  const a = new AbortController(), b = new AbortController();
  const one = service.getDecryptedBuffer('1', '720p', { signal: a.signal });
  const oneAgain = service.getDecryptedBuffer('1', '720p', { signal: b.signal });
  const two = service.getDecryptedBuffer('2');
  await tick();
  assert.equal(started.length, 1);
  const cancelled = assert.rejects(one);
  a.abort(new Error('gone')); await cancelled;
  assert.equal(started[0].signal.aborted, false);
  const cancelledAgain = assert.rejects(oneAgain);
  b.abort(new Error('gone')); await cancelledAgain; await tick();
  assert.equal(started.length, 2);
  finish[1](Buffer.from('2')); await two;
  await tick();
  assert.equal(service.inFlight.size, 0);
});

test('foreground playback supersedes background prefetch', async () => {
  const service = new Service();
  service.loadBuffer = async (vid, _, signal) => vid === '1'
    ? new Promise((resolve, reject) => signal.addEventListener('abort', () => reject(signal.reason))) : Buffer.from('2');
  const prefetch = service.getDecryptedBuffer('1', 'auto', { background: true });
  await tick();
  const stopped = assert.rejects(prefetch, /superseded/);
  assert.equal((await service.getDecryptedBuffer('2')).toString(), '2');
  await stopped;
});

test('home prefetch queues first episodes in order and is lower priority than foreground playback', async () => {
  const service = new Service();
  service.readDiskCache = async () => null;
  const started = [];
  const finish = new Map();
  service.loadBuffer = async (vid, quality, signal) => {
    started.push(vid);
    return new Promise((resolve, reject) => {
      finish.set(vid, resolve);
      signal.addEventListener('abort', () => reject(signal.reason), { once: true });
    });
  };
  const res = service.prefetchHome(['101', '102', '103'], 'auto', true, 0);
  assert.equal(res.count, 3);
  await new Promise(resolve => setTimeout(resolve, 20));
  await tick();
  assert.deepEqual(started, ['101']);
  finish.get('101')(Buffer.from('101')); await tick(); await tick();
  assert.deepEqual(started, ['101', '102']);
  const foreground = service.getDecryptedBuffer('999');
  await tick();
  await tick();
  assert.deepEqual(started, ['101', '102', '999']);
  finish.get('999')(Buffer.from('999'));
  assert.equal((await foreground).toString(), '999');
  service.shutdown();
});
