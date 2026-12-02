/* Mobile APK 7.4 only: reduce WebView video-rendering pressure without changing shared web/TV code. */
(function () {
  "use strict";

  // Let HLS.js react to actual decoded-frame drops instead of waiting for network buffering.
  if (typeof window.configureHLS === "function" && !window.__jonMobileHlsFpsGuard) {
    var originalConfigureHLS = window.configureHLS;
    window.configureHLS = function () {
      var config = originalConfigureHLS.apply(this, arguments) || {};
      return Object.assign({}, config, {
        capLevelOnFPSDrop: true,
        fpsDroppedMonitoringPeriod: 5000,
        fpsDroppedMonitoringThreshold: 0.2,
        // Keep only a short decoded/buffered history on mobile to reduce memory pressure.
        backBufferLength: Math.min(Number(config.backBufferLength) || 30, 12)
      });
    };
    window.__jonMobileHlsFpsGuard = true;
  }

  // The previous per-frame callback ran JavaScript on every presented frame.
  // Sample the browser's frame counters once per second instead; this still detects
  // a frozen picture while audio time continues, but removes a 30/60-fps JS loop.
  if (typeof window.startTVFrameMonitor === "function" &&
      typeof window.stopTVFrameMonitor === "function") {
    var frameSampleTimer = null;
    var lastPresentedFrames = -1;

    window.stopTVFrameMonitor = function () {
      if (frameSampleTimer !== null) {
        clearInterval(frameSampleTimer);
        frameSampleTimer = null;
      }
      lastPresentedFrames = -1;
      tvFrameMonitorId = null;
      tvLastFrameAt = 0;
    };

    window.startTVFrameMonitor = function () {
      window.stopTVFrameMonitor();
      if (!tvPlayer || typeof tvPlayer.getVideoPlaybackQuality !== "function") return;

      frameSampleTimer = setInterval(function () {
        if (!currentTV || tvPlayer.paused || tvPlayer.ended) return;
        try {
          var quality = tvPlayer.getVideoPlaybackQuality();
          var presented = Number(quality && quality.totalVideoFrames);
          if (Number.isFinite(presented) &&
              (lastPresentedFrames < 0 || presented > lastPresentedFrames)) {
            tvLastFrameAt = Date.now();
          }
          if (Number.isFinite(presented)) lastPresentedFrames = presented;
        } catch (_) {
          // Diagnostics must never interrupt playback.
        }
      }, 1000);
      tvFrameMonitorId = frameSampleTimer;
    };
  }

  // Keep the live clock responsive in Radio mode, but avoid recalculating
  // Ethiopian/world calendars every second while the TV decoder is active.
  if (typeof window.setMode === "function" &&
      typeof window.updateClock === "function" &&
      window.__jonClockInterval) {
    var originalSetMode = window.setMode;
    window.setMode = function (mode) {
      var result = originalSetMode.apply(this, arguments);
      if (window.__jonClockInterval) clearInterval(window.__jonClockInterval);
      var delay = mode === "tv" ? 60000 : 1000;
      window.__jonClockInterval = setInterval(function () {
        try { window.updateClock(); } catch (_) {}
      }, delay);
      return result;
    };
  }
})();
