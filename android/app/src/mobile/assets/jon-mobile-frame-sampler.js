/* JON Stream Mobile 7.4 only.
 * Sample decoded video-frame counters once per second instead of running a
 * JavaScript callback for every presented frame. Auto Quality and HLS config
 * are intentionally left untouched.
 */
(function () {
  "use strict";
  if (window.__jonMobileFrameSamplerInstalled) return;
  const video = document.getElementById("tvPlayer");
  if (!video) return;
  const originalStart = window.startTVFrameMonitor;
  let sampleTimer = null;
  let lastPresentedFrames = -1;
  function stopSample() {
    if (sampleTimer !== null) {
      clearInterval(sampleTimer);
      sampleTimer = null;
    }
    lastPresentedFrames = -1;
    tvFrameMonitorId = null;
    tvLastFrameAt = 0;
  }
  function startSample() {
    stopSample();
    if (typeof video.getVideoPlaybackQuality !== "function") {
      if (typeof originalStart === "function") originalStart();
      return;
    }
    sampleTimer = setInterval(function () {
      if (!currentTV || video.paused || video.ended) return;
      try {
        const quality = video.getVideoPlaybackQuality();
        const presented = Number(quality && quality.totalVideoFrames);
        if (Number.isFinite(presented) &&
            (lastPresentedFrames < 0 || presented > lastPresentedFrames)) {
          tvLastFrameAt = Date.now();
        }
        if (Number.isFinite(presented)) lastPresentedFrames = presented;
      } catch (_) {}
    }, 1000);
    tvFrameMonitorId = sampleTimer;
  }
  window.stopTVFrameMonitor = stopSample;
  window.startTVFrameMonitor = startSample;
  window.__jonMobileFrameSamplerInstalled = true;
})();
