const { test } = require('node:test');
const assert = require('node:assert/strict');
const timeline = require('../../main/assets/local_http/timeline.js');
const state = { protocolVersion: 1, sessionId: 'a', sequence: 1, positionKnown: true, positionMs: 10000, anchorElapsedMs: 1000000, playbackSpeed: 1, playing: true, durationMs: 180000 };

test('maps independent phone and browser clocks and handles speed', () => {
  assert.equal(timeline.position(state, 6000, 5000, 995000, 6000), 11000);
  assert.equal(timeline.position({ ...state, playbackSpeed: 2 }, 6000, 5000, 995000, 6000), 12000);
});
test('pause, unknown position and duration bounds', () => {
  assert.equal(timeline.position({ ...state, playing: false }, 6000, 5000, null, 6000), 10000);
  assert.equal(timeline.position({ ...state, positionKnown: false }, 6000, 5000, null, 6000), 0);
  assert.equal(timeline.position({ ...state, durationMs: 10500 }, 6000, 5000, null, 6000), 10500);
});
test('disconnect freezes extrapolation after grace period', () => {
  assert.equal(timeline.position(state, 60000, 5000, 995000, 5000), 13000);
});
test('positive lyric offset delays and duplicate timestamps select last line', () => {
  const lines = [{timeMs: 1000}, {timeMs: 2000}, {timeMs: 2000}];
  assert.equal(timeline.lineIndex(lines, 1000, 500), -1);
  assert.equal(timeline.lineIndex(lines, 2000, 500), 0);
  assert.equal(timeline.lineIndex(lines, 2500, 500), 2);
  assert.equal(timeline.lineIndex([], 5000, 0), -1);
});
test('rejects reordered state and accepts a restarted service', () => {
  assert.equal(timeline.accepts(state, { ...state, sequence: 0 }), false);
  assert.equal(timeline.accepts(state, { ...state, sequence: 1 }), false);
  assert.equal(timeline.accepts(state, { ...state, sequence: 2 }), true);
  assert.equal(timeline.accepts(state, { ...state, sessionId: 'b' }), true);
  assert.equal(timeline.accepts(state, { ...state, protocolVersion: 2 }), false);
});
