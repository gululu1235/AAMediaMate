(function (root) {
  'use strict';
  const timeline = {
    position(state, now, receivedAt, clockOffset, lastSeen) {
      if (!state || !state.positionKnown) return 0;
      const safeNow = Math.min(now, lastSeen + 3000);
      const elapsed = Math.max(0, clockOffset === null ? safeNow - receivedAt : safeNow + clockOffset - state.anchorElapsedMs);
      const speed = Number.isFinite(state.playbackSpeed) ? Math.max(0, state.playbackSpeed) : 0;
      const value = Math.max(0, state.positionMs + (state.playing ? elapsed * speed : 0));
      return state.durationMs > 0 ? Math.min(state.durationMs, value) : value;
    },
    lineIndex(lines, position, offset) {
      let low = 0, high = lines.length - 1, index = -1;
      while (low <= high) {
        const mid = (low + high) >>> 1;
        if (lines[mid].timeMs <= position - offset) { index = mid; low = mid + 1; }
        else high = mid - 1;
      }
      return index;
    },
    accepts(previous, next) {
      return next.protocolVersion === 1 && (!previous || next.sessionId !== previous.sessionId || next.sequence > previous.sequence);
    }
  };
  if (typeof module !== 'undefined') module.exports = timeline;
  else root.LocalHttpTimeline = timeline;
})(typeof window === 'undefined' ? globalThis : window);
