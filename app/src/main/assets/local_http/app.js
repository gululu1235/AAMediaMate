(function () {
  'use strict';
  const $ = id => document.getElementById(id);
  const language = navigator.language || 'en';
  const traditional = /zh-(TW|HK|MO|Hant)/i.test(language);
  const zh = /^zh/i.test(language);
  const en = { connect: 'Connect', pairTitle: 'Connect your phone', pairHelp: 'Enter the six-digit code in local HTTP service settings or the notification on your phone.', code: 'Pairing code', pairError: 'Code incorrect or expired. Refresh the pairing code on your phone and try again.', offline: 'Reconnecting…', online: 'Connected', paused: 'Paused', waiting: 'Waiting for music on your phone', loading: 'Finding lyrics…', missing: 'No timed lyrics for this song', error: 'Lyrics could not be loaded', disabled: 'Lyrics hidden', unknown: 'Playback position unavailable', follow: 'Back to current lyric', now: 'NOW PLAYING', network: 'Connection failed. Check the hotspot and sharing settings.' };
  const simplified = { connect: '连接', pairTitle: '连接你的手机', pairHelp: '输入手机通知栏或本地 HTTP 服务设置中的六位配对码。', code: '配对码', pairError: '配对码错误或已过期，请在手机上刷新配对码后重试。', offline: '正在重新连接…', online: '已连接', paused: '已暂停', waiting: '等待手机播放音乐', loading: '正在查找歌词…', missing: '这首歌暂无时间轴歌词', error: '歌词加载失败', disabled: '歌词已隐藏', unknown: '无法获取播放进度', follow: '回到当前歌词', now: '正在播放', network: '连接失败，请检查热点和分享设置。' };
  const trad = { connect: '連接', pairTitle: '連接你的手機', pairHelp: '輸入手機通知欄或本機 HTTP 服務設定中的六位配對碼。', code: '配對碼', pairError: '配對碼錯誤或已過期，請在手機上重新整理配對碼後重試。', offline: '正在重新連接…', online: '已連接', paused: '已暫停', waiting: '等待手機播放音樂', loading: '正在尋找歌詞…', missing: '這首歌暫無時間軸歌詞', error: '歌詞載入失敗', disabled: '歌詞已隱藏', unknown: '無法取得播放進度', follow: '回到目前歌詞', now: '正在播放', network: '連接失敗，請檢查熱點和分享設定。' };
  const t = zh ? (traditional ? trad : simplified) : en;
  document.documentElement.lang = zh ? (traditional ? 'zh-Hant' : 'zh-Hans') : 'en';
  [['pair-title','pairTitle'],['pair-help','pairHelp'],['code-label','code'],['pair-button','connect'],['follow','follow'],['now-playing','now']].forEach(([id,key]) => { $(id).textContent = t[key]; });
  let state = null, lines = [], lineNodes = [], line = -1, receivedAt = 0, lastSeen = 0, clockOffset = null;
  let source = null, online = false, followAfter = 0, activeLyricsKey = '', loadingKey = '', artworkKey = '';
  let artworkLoader = null, retryArtworkAt = 0;
  let calibrating = false, connectionEpoch = 0, pairingVisible = false;
  const scroll = $('lyrics-scroll');
  const reducedMotion = window.matchMedia('(prefers-reduced-motion: reduce)').matches;
  const position = () => LocalHttpTimeline.position(state, performance.now(), receivedAt, clockOffset, lastSeen);

  function showPairing() {
    if (source) source.close();
    source = null; connectionEpoch++; online = false; pairingVisible = true;
    state = null; lines = []; lineNodes = []; activeLyricsKey = ''; loadingKey = '';
    $('lines').replaceChildren(); clearArtwork();
    $('pairing').hidden = false; $('player').hidden = true; updateConnection();
  }

  async function request(path, options) {
    const controller = new AbortController();
    const timeout = setTimeout(() => controller.abort(), 5000);
    try {
      const response = await fetch(path, { cache: 'no-store', credentials: 'same-origin', signal: controller.signal, ...options });
      if (response.status === 401) { showPairing(); throw new Error('unauthorized'); }
      if (!response.ok) throw new Error(String(response.status));
      return await response.json();
    } finally { clearTimeout(timeout); }
  }

  function updateConnection() {
    $('connection').textContent = online ? (state && state.trackId && !state.playing ? t.paused : t.online) : t.offline;
    $('connection').classList.toggle('online', online);
  }

  async function calibrate() {
    if (calibrating || pairingVisible) return;
    calibrating = true;
    const epoch = connectionEpoch;
    try {
      let best = null;
      for (let i = 0; i < 3; i++) {
        const before = performance.now(), remote = await request('/api/clock'), after = performance.now();
        const rtt = after - before;
        if (rtt < 2000 && (!best || rtt < best.rtt)) best = { rtt, offset: remote.elapsedMs - (before + after) / 2 };
      }
      if (best && epoch === connectionEpoch) { clockOffset = best.offset; renderLine(true); }
    } catch (_) { /* A later reconnect samples the clock again. */ }
    finally { calibrating = false; }
  }

  function apply(next) {
    if (!LocalHttpTimeline.accepts(state, next)) return;
    const oldPosition = position();
    const changed = !state || state.sessionId !== next.sessionId || state.trackId !== next.trackId;
    if (state && state.sessionId !== next.sessionId) { clockOffset = null; connectionEpoch++; }
    state = next; receivedAt = performance.now(); lastSeen = receivedAt; online = true;
    pairingVisible = false; $('pairing').hidden = true; $('player').hidden = false;
    $('title').textContent = state.title || t.waiting;
    $('artist').textContent = state.artist; $('album').textContent = state.album;
    document.body.classList.toggle('large', state.display.largeText);
    document.body.classList.toggle('no-artwork', !state.display.showArtwork);
    document.body.classList.toggle('no-lyrics', !state.display.showLyrics);
    if (changed) {
      lines = []; line = -1; lineNodes = []; $('lines').replaceChildren(); activeLyricsKey = ''; followAfter = 0;
      scroll.scrollTo({ top: 0, behavior: 'instant' });
    }
    const key = `${state.sessionId}/${state.trackId}/${state.lyricsRevision}`;
    if (state.lyricsStatus === 'ready' && key !== activeLyricsKey && key !== loadingKey) {
      loadingKey = key;
      request(`/api/lyrics/${encodeURIComponent(state.trackId)}/${state.lyricsRevision}`).then(result => {
        if (!state || key !== `${state.sessionId}/${state.trackId}/${state.lyricsRevision}`) return;
        lines = result; activeLyricsKey = key; line = -1;
        lineNodes = lines.map(item => { const p = document.createElement('p'); p.className = 'line'; p.textContent = item.text || '\u00a0'; return p; });
        $('lines').replaceChildren(...lineNodes); renderEmpty();
        // New lyrics must not inherit the previous song's scroll position, even before the first timestamp.
        center(0, true); renderLine(true);
      }).catch(() => { if (state && key === `${state.sessionId}/${state.trackId}/${state.lyricsRevision}`) { $('empty').textContent = t.error; $('empty').hidden = false; } })
        .finally(() => { if (loadingKey === key) loadingKey = ''; });
    } else if (state.lyricsStatus !== 'ready') {
      lines = []; lineNodes = []; line = -1; activeLyricsKey = ''; $('lines').replaceChildren();
    }
    updateArtwork();
    updateConnection(); renderEmpty(); renderLine(changed || Math.abs(position() - oldPosition) > 700);
  }

  function clearArtwork() {
    artworkKey = ''; artworkLoader = null; retryArtworkAt = 0;
    $('artwork').hidden = true; $('artwork').removeAttribute('src');
    $('placeholder').hidden = false;
  }

  function updateArtwork() {
    if (!state.display.showArtwork || (!state.hasArtwork && !state.artworkLoading)) {
      clearArtwork();
      return;
    }
    if (!state.hasArtwork) {
      // Keep the image on screen while the phone prepares the next one.
      artworkKey = ''; artworkLoader = null; retryArtworkAt = 0;
      return;
    }
    const key = `${state.sessionId}/${state.artworkRevision}`;
    if (key !== artworkKey) { artworkKey = key; artworkLoader = null; retryArtworkAt = 0; }
    if (artworkLoader || performance.now() < retryArtworkAt) return;
    const image = new Image();
    artworkLoader = image;
    image.alt = $('artwork').alt;
    image.onload = () => {
      if (artworkLoader !== image) return;
      image.id = 'artwork';
      $('artwork').replaceWith(image);
      $('placeholder').hidden = true;
    };
    image.onerror = () => {
      if (artworkLoader !== image) return;
      artworkLoader = null;
      retryArtworkAt = performance.now() + 2000;
    };
    image.src = `/api/artwork/${state.artworkRevision}?session=${encodeURIComponent(state.sessionId)}`;
  }

  function renderEmpty() {
    let message = '';
    if (!state || !state.trackId) message = t.waiting;
    else if (!state.positionKnown) message = t.unknown;
    else if (state.lyricsStatus !== 'ready') message = t[state.lyricsStatus] || t.loading;
    else if (!lines.length) message = t.loading;
    $('empty').textContent = message; $('empty').hidden = !message;
    scroll.hidden = Boolean(message);
  }

  function center(index, instant) {
    const node = lineNodes[index];
    if (!node) return;
    const top = node.getBoundingClientRect().top - scroll.getBoundingClientRect().top + scroll.scrollTop - (scroll.clientHeight - node.clientHeight) / 2;
    scroll.scrollTo({ top, behavior: instant || reducedMotion ? 'instant' : 'smooth' });
  }

  function renderLine(instant = false) {
    if (!state) return;
    const pos = position();
    $('position').textContent = formatTime(pos); $('duration').textContent = formatTime(state.durationMs);
    $('progress-fill').style.width = `${state.durationMs > 0 ? pos / state.durationMs * 100 : 0}%`;
    const next = state.positionKnown ? LocalHttpTimeline.lineIndex(lines, pos, state.effectiveOffsetMs) : -1;
    const resumed = followAfter > 0 && performance.now() >= followAfter;
    if (resumed) followAfter = 0;
    if (next !== line) {
      if (lineNodes[line]) { lineNodes[line].classList.remove('current'); lineNodes[line].removeAttribute('aria-current'); }
      if (lineNodes[next]) { lineNodes[next].classList.add('current'); lineNodes[next].setAttribute('aria-current', 'true'); }
      if (state.display.autoScroll && !followAfter) center(Math.max(0, next), instant);
      line = next;
    } else if ((resumed || instant) && state.display.autoScroll && !followAfter) center(Math.max(0, line), instant);
    $('follow').hidden = !(followAfter || !state.display.autoScroll) || !lines.length;
  }

  function formatTime(ms) { const seconds = Math.floor(Math.max(0, ms) / 1000); return `${Math.floor(seconds / 60)}:${String(seconds % 60).padStart(2, '0')}`; }
  ['wheel', 'touchstart', 'pointerdown', 'keydown'].forEach(name => scroll.addEventListener(name, () => { followAfter = performance.now() + 5000; }, { passive: true }));
  $('follow').addEventListener('click', () => { followAfter = 0; center(line, false); });
  window.addEventListener('resize', () => renderLine(true));
  if (document.fonts) document.fonts.addEventListener('loadingdone', () => renderLine(true));

  function connect() {
    if (source) source.close();
    pairingVisible = false; connectionEpoch++; clockOffset = null;
    source = new EventSource('/api/events');
    source.onmessage = event => { try { apply(JSON.parse(event.data)); } catch (_) { /* Ignore malformed frames. */ } };
    source.addEventListener('heartbeat', () => { lastSeen = performance.now(); online = true; updateConnection(); });
    source.onopen = () => { calibrate(); };
    source.onerror = () => {
      online = false; updateConnection();
      request('/api/state').catch(() => { /* 401 opens pairing; EventSource retries transport failures. */ });
    };
  }

  $('pair-form').addEventListener('submit', async event => {
    event.preventDefault(); $('pair-button').disabled = true; $('pair-error').textContent = '';
    try {
      await request('/api/pair', { method: 'POST', headers: { 'Content-Type': 'application/x-www-form-urlencoded' }, body: new URLSearchParams({ code: $('code').value }) });
      $('code').value = ''; state = null; connect();
    } catch (error) { $('pair-error').textContent = error.message === '403' ? t.pairError : t.network; }
    finally { $('pair-button').disabled = false; }
  });
  document.addEventListener('visibilitychange', () => {
    if (!document.hidden && !pairingVisible) { request('/api/state').then(apply).catch(() => {}); calibrate(); }
  });
  setInterval(() => { if (!document.hidden) renderLine(); if (performance.now() - lastSeen > 6000 && online) { online = false; updateConnection(); } }, 100);
  request('/api/state').then(value => { apply(value); connect(); }).catch(() => { if (!pairingVisible) { showPairing(); $('pair-error').textContent = t.network; } });
})();
