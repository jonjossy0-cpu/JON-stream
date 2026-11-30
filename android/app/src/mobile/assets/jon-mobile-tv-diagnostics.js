(function () {
  'use strict';
  if (window.__JON_MOBILE_TV_DIAG__) return;
  var samples = [];
  var events = [];
  var lastQuality = null;
  var lastVideoTime = null;
  var lastWallTime = 0;
  var panelOpen = false;
  var timer = null;
  var effectsDisabled = false;
  var longTaskCount = 0;
  var longTaskTotalMs = 0;
  var longTaskMaxMs = 0;
  var frameGaps = [];
  var lastRafTime = 0;
  var animationSnapshot = [];
  var perfObserver = null;
  var rafStarted = false;

  function isTVFullscreen() {
    var frame = document.getElementById('tvVideoFrame');
    var fullscreen = document.fullscreenElement || document.webkitFullscreenElement;
    return !!frame && (fullscreen === frame || (fullscreen && frame.contains(fullscreen)));
  }
  function syncEffectsMode() {
    document.documentElement.classList.toggle('jon-tv-effects-off', effectsDisabled && isTVFullscreen());
    var button = document.getElementById('jonMobileDiagAB');
    if (button) button.textContent = effectsDisabled ? 'A/B: EFFECTS OFF' : 'A/B: EFFECTS ON';
  }
  function installEffectsStyle() {
    if (document.getElementById('jonMobileDiagEffectsCSS')) return;
    var style = document.createElement('style');
    style.id = 'jonMobileDiagEffectsCSS';
    style.textContent =
      'html.jon-tv-effects-off .tv-fullscreen-brand,html.jon-tv-effects-off .tv-fullscreen-bottom{' +
      'backdrop-filter:none!important;-webkit-backdrop-filter:none!important;box-shadow:none!important}' +
      'html.jon-tv-effects-off .tv-fullscreen-brand *,html.jon-tv-effects-off .tv-fullscreen-bottom *{' +
      'animation:none!important;filter:none!important;box-shadow:none!important;text-shadow:none!important}' +
      'html.jon-tv-effects-off .jon-player-pro,html.jon-tv-effects-off .advanced-media-player.jon-player-pro,' +
      'html.jon-tv-effects-off .jon-player-pro *,html.jon-tv-effects-off #jonSponsorLogoCarousel,' +
      'html.jon-tv-effects-off #jonSponsorLogoCarousel *{' +
      'animation:none!important;filter:none!important;box-shadow:none!important;text-shadow:none!important}';
    (document.head || document.documentElement).appendChild(style);
  }
  function monitorFrameGaps(now) {
    if (lastRafTime && isTVFullscreen()) {
      var gap = now - lastRafTime;
      frameGaps.push(+gap.toFixed(1));
      if (frameGaps.length > 240) frameGaps.shift();
    }
    lastRafTime = now;
    requestAnimationFrame(monitorFrameGaps);
  }
  function summarizeFrameGaps() {
    var values = frameGaps.slice();
    if (!values.length) return { samples: 0, over34ms: 0, over50ms: 0, over100ms: 0, maxMs: null };
    return {
      samples: values.length,
      over34ms: values.filter(function (x) { return x > 34; }).length,
      over50ms: values.filter(function (x) { return x > 50; }).length,
      over100ms: values.filter(function (x) { return x > 100; }).length,
      maxMs: Math.max.apply(Math, values)
    };
  }
  function getAnimationSnapshot() {
    try {
      return document.getAnimations().filter(function (a) { return a.playState === 'running'; }).slice(0, 20).map(function (a) {
        var target = a.effect && a.effect.target;
        return {
          name: a.animationName || (a.id || 'web-animation'),
          target: target ? (target.id ? '#' + target.id : target.tagName.toLowerCase() + (typeof target.className === 'string' && target.className ? '.' + target.className.trim().replace(/\\s+/g, '.') : '')) : 'unknown'
        };
      });
    } catch (_) { return []; }
  }
  function installPerformanceObservers() {
    try {
      if ('PerformanceObserver' in window && PerformanceObserver.supportedEntryTypes && PerformanceObserver.supportedEntryTypes.indexOf('longtask') !== -1) {
        perfObserver = new PerformanceObserver(function (list) {
          list.getEntries().forEach(function (entry) {
            longTaskCount++;
            longTaskTotalMs += entry.duration;
            longTaskMaxMs = Math.max(longTaskMaxMs, entry.duration);
          });
        });
        perfObserver.observe({ type: 'longtask', buffered: true });
      }
    } catch (_) {}
    if (!rafStarted) {
      rafStarted = true;
      requestAnimationFrame(monitorFrameGaps);
    }
  }

  function addEvent(type, detail) {
    events.push({ at: new Date().toISOString(), type: type, detail: detail || '' });
    if (events.length > 40) events.shift();
    render();
  }
  function getVideo() {
    var list = Array.prototype.slice.call(document.querySelectorAll('video'));
    return list.find(function (v) { return !v.paused && !v.ended; }) ||
      list.find(function (v) { return v.readyState > 0; }) || list[0] || null;
  }
  function getBufferAhead(v) {
    try {
      for (var i = 0; i < v.buffered.length; i++) {
        if (v.buffered.start(i) <= v.currentTime && v.buffered.end(i) >= v.currentTime) {
          return Math.max(0, v.buffered.end(i) - v.currentTime);
        }
      }
    } catch (_) {}
    return 0;
  }
  function getQuality(v) {
    try {
      if (v.getVideoPlaybackQuality) {
        var q = v.getVideoPlaybackQuality();
        return { dropped: q.droppedVideoFrames, total: q.totalVideoFrames };
      }
    } catch (_) {}
    try {
      if (typeof v.webkitDroppedFrameCount === 'number') {
        return { dropped: v.webkitDroppedFrameCount, total: v.webkitDecodedFrameCount || 0 };
      }
    } catch (_) {}
    return null;
  }
  function getHls() {
    return window.hls || window.tvHls || window.HlsInstance || null;
  }
  function sample() {
    var v = getVideo();
    if (!v) {
      lastQuality = null;
      lastVideoTime = null;
      return;
    }
    var now = Date.now();
    var quality = getQuality(v);
    var qDelta = null;
    if (quality && lastQuality) {
      qDelta = {
        dropped: Math.max(0, quality.dropped - lastQuality.dropped),
        total: Math.max(0, quality.total - lastQuality.total)
      };
    }
    var elapsed = lastWallTime ? (now - lastWallTime) / 1000 : 0;
    var timeDelta = lastVideoTime == null ? null : +(v.currentTime - lastVideoTime).toFixed(2);
    var hls = getHls();
    var conn = navigator.connection || navigator.mozConnection || navigator.webkitConnection || null;
    var runningAnimations = 0;
    try {
      runningAnimations = document.getAnimations().filter(function (a) { return a.playState === 'running'; }).length;
    } catch (_) {}
    var pendingImages = 0;
    try {
      pendingImages = Array.prototype.filter.call(document.images, function (img) { return !img.complete; }).length;
    } catch (_) {}
    var row = {
      at: new Date(now).toISOString(),
      playing: !v.paused && !v.ended,
      currentTime: +v.currentTime.toFixed(2),
      timeDelta: timeDelta,
      readyState: v.readyState,
      networkState: v.networkState,
      bufferAheadSec: +getBufferAhead(v).toFixed(2),
      droppedFrames: quality ? quality.dropped : null,
      totalFrames: quality ? quality.total : null,
      droppedDelta2s: qDelta ? qDelta.dropped : null,
      frameDelta2s: qDelta ? qDelta.total : null,
      hlsLevel: hls && typeof hls.currentLevel === 'number' ? hls.currentLevel : null,
      hlsLatency: hls && typeof hls.latency === 'number' ? +hls.latency.toFixed(2) : null,
      hlsBuffer: hls && hls.mainForwardBufferInfo && typeof hls.mainForwardBufferInfo.len === 'number' ? +hls.mainForwardBufferInfo.len.toFixed(2) : null,
      connection: conn ? { type: conn.effectiveType || null, downlink: conn.downlink || null, rtt: conn.rtt || null } : null,
      runningAnimations: runningAnimations,
      animationTargets: getAnimationSnapshot(),
      fullscreen: isTVFullscreen(),
      effectsDisabled: effectsDisabled,
      frameGaps: summarizeFrameGaps(),
      longTasks: { count: longTaskCount, totalMs: +longTaskTotalMs.toFixed(1), maxMs: +longTaskMaxMs.toFixed(1) },
      pendingImages: pendingImages,
      sampleIntervalSec: +elapsed.toFixed(2)
    };
    samples.push(row);
    if (samples.length > 60) samples.shift();
    lastQuality = quality;
    lastVideoTime = v.currentTime;
    lastWallTime = now;
    render();
  }
  function report() {
    return JSON.stringify({
      app: 'JON Stream Android Mobile APK 7.4',
      diagnostic: 'TV playback lag capture; local-only, no network transmission',
      capturedAt: new Date().toISOString(),
      userAgent: navigator.userAgent,
      viewport: { width: innerWidth, height: innerHeight, dpr: devicePixelRatio },
      samples: samples,
      events: events,
      performance: {
        longTasks: { count: longTaskCount, totalMs: +longTaskTotalMs.toFixed(1), maxMs: +longTaskMaxMs.toFixed(1) },
        fullscreenFrameGaps: summarizeFrameGaps(),
        runningAnimationTargets: animationSnapshot
      }
    }, null, 2);
  }
  function render() {
    var out = document.getElementById('jonMobileDiagContent');
    if (!out) return;
    var s = samples.length ? samples[samples.length - 1] : null;
    if (!s) { out.textContent = 'TV video not detected yet. Start a channel to collect data.'; return; }
    out.textContent =
      'PLAY: ' + (s.playing ? 'YES' : 'NO') +
      ' | readyState: ' + s.readyState + '\n' +
      'Video time Δ/2s: ' + s.timeDelta +
      ' | buffer: ' + s.bufferAheadSec + 's\n' +
      'Dropped frames Δ/2s: ' + s.droppedDelta2s +
      ' | total dropped: ' + s.droppedFrames + '\n' +
      'HLS level/latency: ' + s.hlsLevel + ' / ' + s.hlsLatency +
      ' | HLS buffer: ' + s.hlsBuffer + '\n' +
      'Animations: ' + s.runningAnimations +
      ' | pending images: ' + s.pendingImages + '\\n' +
      'Fullscreen frame gaps >34/>50/>100ms: ' + s.frameGaps.over34ms + '/' + s.frameGaps.over50ms + '/' + s.frameGaps.over100ms +
      ' | max: ' + s.frameGaps.maxMs + 'ms\\n' +
      'Long tasks: ' + s.longTasks.count + ' | max: ' + s.longTasks.maxMs + 'ms\\n' +
      ' | net: ' + (s.connection ? s.connection.type : 'n/a') +
      '\nSamples: ' + samples.length + ' | Events: ' + events.length;
  }
  function buildUI() {
    if (document.getElementById('jonMobileDiagRoot')) return;
    var root = document.createElement('div');
    root.id = 'jonMobileDiagRoot';
    root.style.cssText = 'position:fixed;z-index:2147483646;top:8px;right:8px;font:12px/1.35 monospace;color:#fff;pointer-events:auto;max-width:min(94vw,390px);';
    var toggle = document.createElement('button');
    toggle.type = 'button';
    toggle.textContent = 'TV LAG TEST';
    toggle.style.cssText = 'background:#102a43;color:#fff;border:1px solid #48cae4;border-radius:8px;padding:7px 10px;font-weight:700;box-shadow:0 2px 8px #0008;';
    var panel = document.createElement('div');
    panel.style.cssText = 'display:none;margin-top:5px;background:#071521ee;border:1px solid #48cae4;border-radius:8px;padding:9px;white-space:pre-wrap;max-height:55vh;overflow:auto;box-shadow:0 3px 12px #0009;';
    var content = document.createElement('div');
    content.id = 'jonMobileDiagContent';
    var copy = document.createElement('button');
    copy.type = 'button';
    copy.textContent = 'COPY DIAGNOSTIC REPORT';
    copy.style.cssText = 'margin-top:8px;background:#087e8b;color:white;border:0;border-radius:6px;padding:7px 9px;font-weight:700;';
    var ab = document.createElement('button');
    ab.id = 'jonMobileDiagAB';
    ab.type = 'button';
    ab.textContent = 'A/B: EFFECTS ON';
    ab.style.cssText = 'margin:8px 0 0 0;background:#7c3aed;color:white;border:0;border-radius:6px;padding:7px 9px;font-weight:700;';
    ab.addEventListener('click', function () {
      effectsDisabled = !effectsDisabled;
      syncEffectsMode();
      addEvent('ab-effects-' + (effectsDisabled ? 'disabled' : 'enabled'), 'fullscreen blur/glow/shadow only; video and news ticker retained');
    });
    var close = document.createElement('button');
    close.type = 'button';
    close.textContent = 'HIDE';
    close.style.cssText = 'margin:8px 0 0 6px;background:#334155;color:white;border:0;border-radius:6px;padding:7px 9px;';
    toggle.addEventListener('click', function () {
      panelOpen = !panelOpen;
      panel.style.display = panelOpen ? 'block' : 'none';
      render();
    });
    close.addEventListener('click', function () { panelOpen = false; panel.style.display = 'none'; });
    copy.addEventListener('click', function () {
      var value = report();
      var area = document.createElement('textarea');
      area.value = value;
      area.style.cssText = 'position:fixed;left:-9999px;top:0;';
      document.body.appendChild(area);
      area.focus(); area.select();
      var ok = false;
      try { ok = document.execCommand('copy'); } catch (_) {}
      area.remove();
      copy.textContent = ok ? 'COPIED — SEND REPORT' : 'SELECT REPORT TEXT BELOW';
      if (!ok) {
        var pre = document.createElement('pre');
        pre.textContent = value;
        pre.style.cssText = 'white-space:pre-wrap;user-select:text;max-height:220px;overflow:auto;';
        panel.appendChild(pre);
      }
    });
    panel.appendChild(content);
    panel.appendChild(copy);
    panel.appendChild(ab);
    panel.appendChild(close);
    root.appendChild(toggle);
    root.appendChild(panel);
    (document.body || document.documentElement).appendChild(root);
  }
  function start() {
    buildUI();
    installEffectsStyle();
    installPerformanceObservers();
    document.addEventListener('fullscreenchange', syncEffectsMode);
    document.addEventListener('webkitfullscreenchange', syncEffectsMode);
    syncEffectsMode();
    document.addEventListener('waiting', function () { addEvent('video-waiting'); }, true);
    document.addEventListener('stalled', function () { addEvent('video-stalled'); }, true);
    document.addEventListener('playing', function () { addEvent('video-playing'); }, true);
    document.addEventListener('error', function (e) {
      if (e.target && e.target.tagName === 'IMG') addEvent('image-error', e.target.currentSrc || e.target.src);
      if (e.target && e.target.tagName === 'VIDEO') addEvent('video-error', e.target.error ? e.target.error.code : 'unknown');
    }, true);
    document.addEventListener('transitionstart', function (e) {
      if (e.target && (e.target.tagName === 'IMG' || e.target.closest && e.target.closest('[class*="background"],[class*="hero"],[class*="photo"]'))) {
        addEvent('photo-transition-start', e.target.tagName || e.target.className);
      }
    }, true);
    document.addEventListener('transitionend', function (e) {
      if (e.target && (e.target.tagName === 'IMG' || e.target.closest && e.target.closest('[class*="background"],[class*="hero"],[class*="photo"]'))) {
        addEvent('photo-transition-end', e.target.tagName || e.target.className);
      }
    }, true);
    document.addEventListener('load', function (e) {
      if (e.target && e.target.tagName === 'IMG') addEvent('image-loaded', e.target.currentSrc || e.target.src);
    }, true);
    sample();
    timer = window.setInterval(function () {
      sample();
      animationSnapshot = getAnimationSnapshot();
      syncEffectsMode();
    }, 2000);
    window.__JON_MOBILE_TV_DIAG__ = { report: report, stop: function () { if (timer) clearInterval(timer); } };
  }
  if (document.readyState === 'loading') document.addEventListener('DOMContentLoaded', start, { once: true });
  else start();
})();