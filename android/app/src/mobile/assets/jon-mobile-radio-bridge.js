(function () {
  "use strict";
  const bridge = window.JONNativePlayer;
  if (!bridge || typeof bridge.playRadio !== "function" || typeof bridge.getRadioState !== "function") return;

  let nativeRadio = false;
  let nativeTimerInterval = null;
  let nativeTimerEndAt = 0;
  let syncing = false;
  let nativeReconnectTimer = null;
  let nativeBufferingTimer = null;
  let nativeReconnectAttempts = 0;
  const NATIVE_RETRY_DELAYS = [10000, 15000, 20000, 30000];
  const NATIVE_MAX_RETRIES = 8;
  let premiumTicketRequestId = 0;
  let premiumTicketRequestInFlight = false;
  let premiumTicketRequestStationIndex = -1;
  let premiumTicketExpiresAt = 0;
  let premiumTicketRefreshTimer = null;
  let premiumStationIndex = -1;

  const originalSelectStation = window.selectStation;
  const originalPlayCurrent = window.playCurrent;
  const originalPauseRadio = window.pauseRadio;
  const originalStopRadio = window.stopRadio;
  const originalUpdateRadioTransportButton = window.updateRadioTransportButton;
  const originalChangeVolume = window.changeVolume;
  const originalStartTimer = window.startTimer;
  const originalCancelTimer = window.cancelTimer;

  function stationList() {
    try { return Array.isArray(stations) ? stations : []; } catch (_) { return []; }
  }

  function isPremiumStation(station) {
    return !!station && String(station.accessTier || "free").toLowerCase() === "premium";
  }

  function premiumAccessAllowed() {
    const access = window.jonPremiumAccess || {};
    return access.ready === true && access.allowed === true;
  }

  function clearPremiumTicketRefresh() {
    if (premiumTicketRefreshTimer !== null) clearTimeout(premiumTicketRefreshTimer);
    premiumTicketRefreshTimer = null;
    premiumTicketExpiresAt = 0;
    premiumStationIndex = -1;
  }

  function schedulePremiumTicketRefresh(index, expiresAt) {
    clearPremiumTicketRefresh();
    premiumStationIndex = index;
    premiumTicketExpiresAt = Number(expiresAt) || 0;
    if (!premiumTicketExpiresAt) return;
    const delay = Math.max(1000, premiumTicketExpiresAt * 1000 - Date.now() - 120000);
    premiumTicketRefreshTimer = setTimeout(function () {
      premiumTicketRefreshTimer = null;
      if (!nativeRadio || !currentStation || !isPremiumStation(currentStation)) return;
      if (!premiumAccessAllowed()) {
        window.stopRadio();
        setRadioStatus("🔒 Premium access required");
        return;
      }
      if (Number.isInteger(premiumStationIndex) && premiumStationIndex >= 0) {
        playNativeStation(premiumStationIndex);
      }
    }, delay);
  }

  function validatePremiumTicket(ticket) {
    if (!ticket || !ticket.url) throw new Error("Server returned an invalid Premium playback ticket");
    const url = new URL(String(ticket.url));
    const expiresAt = Number(ticket.expiresAt);
    if (!["https://jon-stream.vercel.app", "https://jon-stream-git-preview-mobile-74-premium-2b6a70-jonjossy0-5772.vercel.app"].includes(url.origin) ||
        url.pathname !== "/api/hls" ||
        !url.searchParams.get("ticket") ||
        !url.searchParams.get("channelId") ||
        !Number.isFinite(expiresAt) ||
        expiresAt <= Math.floor(Date.now() / 1000)) {
      throw new Error("Server returned an invalid or expired Premium playback ticket");
    }
    return { url: url.href, expiresAt, isHls: ticket.isHls === true };
  }

  function setRadioStatus(message, isReady) {
    const status = document.getElementById("radioStatus");
    if (!status) return;
    status.textContent = message;
    // The main JON Stream player uses a white Ready state before playback starts.
    status.style.color = isReady ? "#ffffff" : "";
  }

  function updateNativeRadioDiagnostics(connection) {
    const connectionNode = document.getElementById("radioDiagConnection");
    const reconnectNode = document.getElementById("radioDiagReconnects");
    const networkNode = document.getElementById("radioDiagNetwork");
    if (connectionNode && connection) connectionNode.textContent = connection;
    if (reconnectNode) reconnectNode.textContent = String(nativeReconnectAttempts);
    if (networkNode) networkNode.textContent = navigator.onLine ? "Online" : "Offline";
  }

  function clearNativeReconnect(resetAttempts) {
    if (nativeReconnectTimer !== null) clearTimeout(nativeReconnectTimer);
    if (nativeBufferingTimer !== null) clearTimeout(nativeBufferingTimer);
    nativeReconnectTimer = null;
    nativeBufferingTimer = null;
    if (resetAttempts) nativeReconnectAttempts = 0;
    updateNativeRadioDiagnostics();
  }

  function getNativeRetryDelay() {
    const modeControl = document.getElementById("radioLatencyMode");
    const mode = modeControl ? modeControl.value : "balanced";
    const multiplier = mode === "low" ? 0.8 : mode === "data" ? 1.2 : 1;
    const base = NATIVE_RETRY_DELAYS[Math.min(nativeReconnectAttempts, NATIVE_RETRY_DELAYS.length - 1)];
    return Math.round(base * multiplier);
  }

  function scheduleNativeReconnect() {
    if (!nativeRadio || !currentStation || nativeReconnectTimer !== null) return;
    if (!navigator.onLine) {
      setRadioStatus("🔴 Network offline — waiting...");
      updateNativeRadioDiagnostics("Offline");
      return;
    }
    if (nativeReconnectAttempts >= NATIVE_MAX_RETRIES) {
      setRadioStatus("⚠️ Stream unavailable — retry protection active");
      updateNativeRadioDiagnostics("Unavailable");
      return;
    }

    if (nativeBufferingTimer !== null) clearTimeout(nativeBufferingTimer);
    nativeBufferingTimer = null;
    const delay = getNativeRetryDelay();
    nativeReconnectAttempts += 1;
    updateNativeRadioDiagnostics("Reconnecting");
    setRadioStatus("🔄 Reconnecting in " + Math.round(delay / 1000) + "s...");
    nativeReconnectTimer = setTimeout(function () {
      nativeReconnectTimer = null;
      if (!nativeRadio || !currentStation) return;
      if (!navigator.onLine) {
        setRadioStatus("🔴 Network offline — waiting...");
        updateNativeRadioDiagnostics("Offline");
        return;
      }
      const list = stationList();
      let index = list.indexOf(currentStation);
      if (index < 0) index = list.findIndex(item => item && item.name === currentStation.name);
      if (index < 0) index = 0;
      if (isPremiumStation(currentStation)) {
        playNativeStation(index);
        return;
      }
      if (!requestNativePlayback(currentStation, index, currentStation)) {
        scheduleNativeReconnect();
        return;
      }
      setRadioStatus("🔄 Connecting...");
      updateNativeRadioDiagnostics("Connecting");
    }, delay);
  }

  function setTimerDisplay() {
    const display = document.getElementById("timerDisplay");
    if (!display) return;
    const remaining = Math.max(0, nativeTimerEndAt - Date.now());
    if (!remaining) {
      display.textContent = "Timer OFF";
      if (nativeTimerInterval !== null) clearInterval(nativeTimerInterval);
      nativeTimerInterval = null;
      return;
    }
    const total = Math.ceil(remaining / 1000);
    const h = Math.floor(total / 3600);
    const m = Math.floor((total % 3600) / 60);
    const s = total % 60;
    display.textContent = "⏱️ " + String(h).padStart(2, "0") + ":" +
      String(m).padStart(2, "0") + ":" + String(s).padStart(2, "0");
  }

  function applyTimer(endAt) {
    nativeTimerEndAt = Number(endAt) > Date.now() ? Number(endAt) : 0;
    if (nativeTimerInterval !== null) clearInterval(nativeTimerInterval);
    nativeTimerInterval = null;
    setTimerDisplay();
    if (nativeTimerEndAt) nativeTimerInterval = setInterval(setTimerDisplay, 1000);
  }

  function clearBrowserMediaSession() {
    try {
      if ("mediaSession" in navigator) {
        navigator.mediaSession.metadata = null;
        navigator.mediaSession.playbackState = "none";
      }
    } catch (_) {}
  }

  // The APK plays Radio through ExoPlayer, so the HTML audio element is paused
  // by design. Drive the visible PLAY/PAUSE control from the native player state.
  function setRadioTransportButton(isPlaying) {
    const button = document.getElementById("radioPlayToggle");
    const icon = document.getElementById("radioPlayToggleIcon");
    const label = document.getElementById("radioPlayToggleLabel");
    if (!button || !icon || !label) return;
    icon.textContent = isPlaying ? "Ⅱ" : "▶";
    label.textContent = isPlaying ? "PAUSE" : "PLAY";
    button.setAttribute("aria-label", isPlaying ? "Pause radio" : "Play radio");
    button.setAttribute("aria-pressed", isPlaying ? "true" : "false");
  }

  window.updateRadioTransportButton = function () {
    if (nativeRadio) {
      try {
        const state = JSON.parse(bridge.getRadioState() || "{}");
        setRadioTransportButton(!!state.isPlaying);
      } catch (_) {
        setRadioTransportButton(false);
      }
      return;
    }
    if (typeof originalUpdateRadioTransportButton === "function") {
      return originalUpdateRadioTransportButton.apply(this, arguments);
    }
  };

  function syncFromNative() {
    if (syncing) return;
    syncing = true;
    try {
      const state = JSON.parse(bridge.getRadioState() || "{}");
      nativeRadio = !!state.serviceRunning && !!state.url;
      window.__jonNativeRadioActive = nativeRadio;
      window.__jonNativeRadioPlaying = nativeRadio && !!state.isPlaying;
      applyTimer(state.serviceRunning ? state.timerEndAt : 0);
      if (nativeRadio) setRadioTransportButton(!!state.isPlaying);

      if (!nativeRadio) {
        if (state.timerEndAt === 0 && state.url === "") {
          const label = document.getElementById("nowPlaying");
          if (label && !currentStation) {
            label.textContent = "Select a radio station";
            setRadioStatus("⚪ Ready", true);
            updateNativeRadioDiagnostics("Ready");
          }
        }
        return;
      }

      const list = stationList();
      let station = list.find(item => item && item.url === state.url) || null;
      if (!station && currentStation && String(currentStation.name || "") === String(state.title || "")) {
        station = currentStation;
      }
      if (!station && state.title) {
        station = list.find(item => item && String(item.name || "") === String(state.title)) || null;
      }
      if (!station) station = { name: state.title || "JON FM ETHIOPIA", url: state.url, logo: "", accessTier: "free" };
      currentStation = station;
      if (isPremiumStation(station) && (!premiumTicketExpiresAt || Date.now() >= premiumTicketExpiresAt * 1000 - 120000)) {
        const premiumIndex = list.indexOf(station);
        if (premiumIndex >= 0) setTimeout(function () { playNativeStation(premiumIndex); }, 0);
      }

      // Restore the in-app Radio Player artwork as well as its text/status.
      // The native notification already carries the station artwork; the WebView
      // must refresh its own hero image when it reconnects to the native session.
      try {
        if (typeof renderRadioStationIdentity === "function") {
          renderRadioStationIdentity(station);
        }
      } catch (_) {}

      const label = document.getElementById("nowPlaying");
      const status = document.getElementById("radioStatus");
      if (label) label.innerHTML = "🔴 Now Playing: <b>" + escapeHTML(station.name || state.title || "JON FM ETHIOPIA") + "</b>";
      // Connection status is independent from the Play/Pause control.
      // A pending retry takes precedence over the player's transient error state.
      if (nativeReconnectTimer !== null) {
        updateNativeRadioDiagnostics("Reconnecting");
      } else if (state.isPlaying) {
        clearNativeReconnect(true);
        setRadioStatus("🟢 Connected");
        updateNativeRadioDiagnostics("Connected");
      } else if (state.isBuffering) {
        setRadioStatus("⏳ Buffering...");
        updateNativeRadioDiagnostics("Buffering");
        if (nativeBufferingTimer !== null) clearTimeout(nativeBufferingTimer);
        nativeBufferingTimer = setTimeout(function () {
          nativeBufferingTimer = null;
          try {
            const latest = JSON.parse(bridge.getRadioState() || "{}");
            if (nativeRadio && latest.isBuffering) scheduleNativeReconnect();
          } catch (_) {}
        }, 30000);
      } else if (state.playWhenReady) {
        setRadioStatus("🔄 Connecting...");
        updateNativeRadioDiagnostics("Connecting");
      } else {
        setRadioStatus("⏸ Paused");
        updateNativeRadioDiagnostics("Paused");
      }
      clearBrowserMediaSession();
    } catch (_) {
      // Keep the existing WebView Radio path available if native state cannot be read.
    } finally {
      syncing = false;
    }
  }

  function nativeMimeType(url, station) {
    const clean = String(url || "").toLowerCase().split("?")[0];
    if ((station && station.premiumHls) || clean.endsWith(".m3u8") || clean.endsWith(".m3u")) return "application/x-mpegURL";
    if (clean.endsWith(".mp3")) return "audio/mpeg";
    if (clean.endsWith(".aac")) return "audio/aac";
    if (clean.endsWith(".m4a") || clean.endsWith(".mp4")) return "audio/mp4";
    if (clean.endsWith(".ogg") || clean.endsWith(".opus")) return "audio/ogg";
    return "";
  }

  function requestNativePlayback(station, index, sourceStation) {
    const list = stationList();
    if (!station || !/^https:\/\//i.test(String(station.url || ""))) return false;
    const selectedStation = sourceStation || station;
    const premium = isPremiumStation(selectedStation);
    let queueJson = "";
    let queueIndex = 0;
    if (!premium) {
      let playableStations = list.filter(item => !isPremiumStation(item));
      if (playableStations.length > 100) {
        const selectedIndex = playableStations.indexOf(selectedStation);
        playableStations = selectedIndex >= 100
          ? [selectedStation, ...playableStations.filter(item => item !== selectedStation).slice(0, 99)]
          : playableStations.slice(0, 100);
      }
      const selectedIndex = playableStations.indexOf(selectedStation);
      const queue = playableStations.map(item => ({
        url: String(item && item.url || ""),
        name: String(item && item.name || "JON FM ETHIOPIA"),
        logo: String(item && item.logo || ""),
        premiumHls: !!(item && item.premiumHls)
      }));
      const queueIsSafe = queue.length > 0 && queue.length <= 100 &&
        queue.every(item => /^https:\/\//i.test(item.url));
      queueJson = queueIsSafe ? JSON.stringify(queue) : "";
      queueIndex = queueIsSafe && selectedIndex >= 0 ? selectedIndex : 0;
    }
    // Premium stations deliberately use a single ticketed URL with no raw-URL
    // station queue, so lock-screen Next/Previous cannot bypass authorization.
    return bridge.playRadio(
      station.url,
      station.name || "JON FM ETHIOPIA",
      nativeMimeType(station.url, station),
      Number(radioPlayer && radioPlayer.volume),
      station.logo || "",
      queueJson,
      queueIndex
    );
  }

  function startNativeStationPlayback(sourceStation, playbackStation, index, expiresAt) {
    clearNativeReconnect(true);
    if (!requestNativePlayback(playbackStation, index, sourceStation)) return false;

    nativeRadio = true;
    window.__jonNativeRadioActive = true;
    window.__jonNativeRadioPlaying = false;
    currentStation = sourceStation;
    if (isPremiumStation(sourceStation)) schedulePremiumTicketRefresh(index, expiresAt);
    else clearPremiumTicketRefresh();
    try {
      if (typeof renderRadioStationIdentity === "function") {
        renderRadioStationIdentity(sourceStation);
      }
    } catch (_) {}
    try { clearTimeout(reconnectTimer); } catch (_) {}
    try { if (typeof clearRadioAdvancedTimers === "function") clearRadioAdvancedTimers(); } catch (_) {}
    try {
      radioPlayer.pause();
      radioPlayer.removeAttribute("src");
      radioPlayer.load();
    } catch (_) {}
    const label = document.getElementById("nowPlaying");
    if (label) label.innerHTML = "🔴 Now Playing: <b>" + escapeHTML(sourceStation.name || "JON FM ETHIOPIA") + "</b>";
    setRadioStatus("🔄 Connecting...");
    updateNativeRadioDiagnostics("Connecting");
    clearBrowserMediaSession();
    return true;
  }

  function playNativeStation(index) {
    const list = stationList();
    const station = list[index];
    if (!station || !/^https:\/\//i.test(String(station.url || ""))) return false;
    if (isPremiumStation(station)) {
      if (!premiumAccessAllowed()) {
        if (typeof window.jonShowPremiumUpgrade === "function") window.jonShowPremiumUpgrade();
        setRadioStatus("🔒 Premium access required");
        return true;
      }
      if (premiumTicketRequestInFlight && premiumTicketRequestStationIndex === index) return true;
      const requestId = ++premiumTicketRequestId;
      premiumTicketRequestInFlight = true;
      premiumTicketRequestStationIndex = index;
      setRadioStatus("🔐 Authorizing Premium radio...");
      if (typeof window.jonGetPremiumPlaybackUrl !== "function") {
        premiumTicketRequestInFlight = false;
        premiumTicketRequestStationIndex = -1;
        setRadioStatus("🔒 Premium authorization is still loading — please retry");
        return true;
      }
      Promise.resolve().then(() => window.jonGetPremiumPlaybackUrl(station)).then(ticket => {
        if (requestId !== premiumTicketRequestId) return;
        if (stationList()[index] !== station) {
          premiumTicketRequestInFlight = false;
          premiumTicketRequestStationIndex = -1;
          return;
        }
        premiumTicketRequestInFlight = false;
        premiumTicketRequestStationIndex = -1;
        const secureTicket = validatePremiumTicket(ticket);
        const playbackStation = { ...station, url: secureTicket.url, premiumHls: secureTicket.isHls };
        if (!startNativeStationPlayback(station, playbackStation, index, secureTicket.expiresAt)) {
          setRadioStatus("🔒 Native Premium playback could not start");
        }
      }).catch(error => {
        if (requestId !== premiumTicketRequestId) return;
        premiumTicketRequestInFlight = false;
        premiumTicketRequestStationIndex = -1;
        console.warn("JON Native Premium Radio authorization failed:", error);
        const detail = String(error && error.message || "Unknown authorization error").slice(0, 120);
        setRadioStatus("🔒 Premium authorization failed: " + detail);
      });
      return true;
    }
    premiumTicketRequestId++;
    premiumTicketRequestInFlight = false;
    premiumTicketRequestStationIndex = -1;
    clearPremiumTicketRefresh();
    return startNativeStationPlayback(station, station, index, 0);
  }

  window.selectStation = function (index) {
    if (playNativeStation(Number(index))) return;
    nativeRadio = false;
    return originalSelectStation && originalSelectStation.apply(this, arguments);
  };

  window.playCurrent = function () {
    if (nativeRadio) {
      if (isPremiumStation(currentStation)) {
        if (!premiumAccessAllowed()) {
          window.stopRadio();
          setRadioStatus("🔒 Premium access required");
          return;
        }
        const index = premiumStationIndex >= 0 ? premiumStationIndex : stationList().indexOf(currentStation);
        if (!premiumTicketExpiresAt || Date.now() >= premiumTicketExpiresAt * 1000 - 120000) {
          if (index >= 0) playNativeStation(index);
          else setRadioStatus("🔒 Premium playback authorization expired");
          return;
        }
      }
      clearNativeReconnect(false);
      const accepted = bridge.resumeRadio();
      if (accepted) {
        window.__jonNativeRadioActive = true;
        window.__jonNativeRadioPlaying = false;
        setRadioStatus("🔄 Connecting...");
        updateNativeRadioDiagnostics("Connecting");
        setRadioTransportButton(false);
      }
      return;
    }
    return originalPlayCurrent && originalPlayCurrent.apply(this, arguments);
  };

  window.pauseRadio = function () {
    if (nativeRadio) {
      clearNativeReconnect(false);
      const accepted = bridge.pauseRadio();
      if (accepted) {
        window.__jonNativeRadioActive = true;
        window.__jonNativeRadioPlaying = false;
        setRadioStatus("⏸ Paused");
        updateNativeRadioDiagnostics("Paused");
        setRadioTransportButton(false);
      }
      // Pause is a playback-control state, not a connection-status label.
      return;
    }
    return originalPauseRadio && originalPauseRadio.apply(this, arguments);
  };

  // The Preview bridge owns native playback state; the HTML audio element is
  // deliberately paused, so route the transport toggle from ExoPlayer state.
  window.toggleRadioPlayback = function () {
    if (!nativeRadio) {
      if (typeof originalPlayCurrent === "function") {
        return originalPlayCurrent.apply(this, arguments);
      }
      return;
    }
    let isPlaying = false;
    let playWhenReady = false;
    try {
      const state = JSON.parse(bridge.getRadioState() || "{}");
      isPlaying = !!state.isPlaying;
      playWhenReady = !!state.playWhenReady;
    } catch (_) {}
    if (isPlaying || playWhenReady) window.pauseRadio();
    else window.playCurrent();
    if (typeof window.updateRadioTransportButton === "function") {
      window.updateRadioTransportButton();
    }
  };

  window.stopRadio = function () {
    premiumTicketRequestId++;
    premiumTicketRequestInFlight = false;
    premiumTicketRequestStationIndex = -1;
    clearPremiumTicketRefresh();
    if (nativeRadio) {
      clearNativeReconnect(true);
      bridge.stopRadio();
      nativeRadio = false;
      applyTimer(0);
      clearBrowserMediaSession();
    }
    return originalStopRadio && originalStopRadio.apply(this, arguments);
  };

  window.changeVolume = function () {
    const result = originalChangeVolume && originalChangeVolume.apply(this, arguments);
    if (nativeRadio) bridge.setRadioVolume(Number(radioPlayer.volume));
    return result;
  };

  window.startTimer = function (minutes) {
    if (nativeRadio) {
      if (bridge.startRadioTimer(Number(minutes))) {
        try {
          const state = JSON.parse(bridge.getRadioState() || "{}");
          applyTimer(state.timerEndAt);
        } catch (_) {}
      }
      return;
    }
    return originalStartTimer && originalStartTimer.apply(this, arguments);
  };

  window.cancelTimer = function () {
    if (nativeRadio) {
      bridge.cancelRadioTimer();
      applyTimer(0);
      return;
    }
    return originalCancelTimer && originalCancelTimer.apply(this, arguments);
  };

  window.__jonNativeRadioEvent = function (event, message) {
    if (event === "error" && nativeRadio) {
      scheduleNativeReconnect();
      return;
    }
    if (event === "timer_expired" || event === "stopped") {
      premiumTicketRequestId++;
      premiumTicketRequestInFlight = false;
      premiumTicketRequestStationIndex = -1;
      clearPremiumTicketRefresh();
      clearNativeReconnect(true);
      nativeRadio = false;
      applyTimer(0);
      clearBrowserMediaSession();
      setRadioStatus("⚪ Stopped");
      updateNativeRadioDiagnostics("Stopped");
      const label = document.getElementById("nowPlaying");
      if (label) label.textContent = "Radio stopped";
      return;
    }
    syncFromNative();
    if (event === "buffering") {
      setRadioStatus("⏳ Buffering...");
      updateNativeRadioDiagnostics("Buffering");
    } else if (event === "playing") {
      clearNativeReconnect(true);
      setRadioStatus("🟢 Connected");
      updateNativeRadioDiagnostics("Connected");
    }
    // Paused is reflected separately from the Play/Pause transport control.
  };

  window.addEventListener("pageshow", syncFromNative);
  window.addEventListener("focus", syncFromNative);
  document.addEventListener("visibilitychange", function () {
    if (!document.hidden) syncFromNative();
  });
  window.addEventListener("offline", function () {
    if (!nativeRadio || !currentStation) return;
    try {
      const state = JSON.parse(bridge.getRadioState() || "{}");
      if (!state.playWhenReady && !state.isPlaying && !state.isBuffering) return;
    } catch (_) {}
    clearNativeReconnect(false);
    setRadioStatus("🔴 Network offline — waiting...");
    updateNativeRadioDiagnostics("Offline");
  });
  window.addEventListener("online", function () {
    if (!nativeRadio || !currentStation) return;
    try {
      const state = JSON.parse(bridge.getRadioState() || "{}");
      if (state.playWhenReady && !state.isPlaying && !state.isBuffering) scheduleNativeReconnect();
      else syncFromNative();
    } catch (_) {
      scheduleNativeReconnect();
    }
  });

  if (!currentStation) {
    setRadioStatus("⚪ Ready", true);
    updateNativeRadioDiagnostics("Ready");
  }

  let attempts = 0;
  function restoreWhenReady() {
    syncFromNative();
    if (!nativeRadio && attempts++ < 12 && stationList().length === 0) {
      setTimeout(restoreWhenReady, 500);
    }
  }
  if (document.readyState === "loading") {
    document.addEventListener("DOMContentLoaded", restoreWhenReady, { once: true });
  } else {
    setTimeout(restoreWhenReady, 0);
  }
})();