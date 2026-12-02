/* JON Stream Mobile 7.4: native Media3 TV playback bridge.
 * The HTML video element remains the compatibility facade for existing controls/diagnostics.
 * Native playback is limited to HLS, DASH and progressive HTTP(S); unsupported transports
 * retain the original WebView playback path.
 */
(function () {
  "use strict";
  if (window.__jonNativeTVInstalled) return;
  window.__jonNativeTVInstalled = true;

  var video = document.getElementById("tvPlayer");
  if (!video || !window.JONNativeTV) return;

  var nativeActive = false;
  var state = {
    paused: true, ended: false, currentTime: 0, duration: NaN,
    readyState: 0, buffered: 0, volume: 1, muted: false,
    playbackRate: 1, renderedFrames: 0, droppedFrames: 0, error: null
  };
  var descriptors = {};
  var proto = Object.getPrototypeOf(video);

  function originalDescriptor(name) {
    var p = proto;
    while (p) {
      var d = Object.getOwnPropertyDescriptor(p, name);
      if (d) return d;
      p = Object.getPrototypeOf(p);
    }
    return null;
  }
  function defineFacade(name, getNative, setNative) {
    var d = originalDescriptor(name);
    descriptors[name] = d;
    try {
      Object.defineProperty(video, name, {
        configurable: true,
        enumerable: d ? d.enumerable : true,
        get: function () {
          if (nativeActive) return getNative();
          return d && d.get ? d.get.call(video) : undefined;
        },
        set: function (value) {
          if (nativeActive) { if (setNative) setNative(value); return; }
          if (d && d.set) d.set.call(video, value);
        }
      });
    } catch (_) {}
  }

  defineFacade("paused", function(){ return state.paused; });
  defineFacade("ended", function(){ return state.ended; });
  defineFacade("currentTime", function(){ return state.currentTime; }, function(v){ window.JONNativeTV.seek(Number(v)||0); });
  defineFacade("duration", function(){ return state.duration; });
  defineFacade("readyState", function(){ return state.readyState; });
  defineFacade("volume", function(){ return state.volume; }, function(v){ state.volume=Math.max(0,Math.min(1,Number(v)||0)); window.JONNativeTV.setVolume(state.volume); });
  defineFacade("muted", function(){ return state.muted; }, function(v){ state.muted=!!v; window.JONNativeTV.setMuted(state.muted); });
  defineFacade("playbackRate", function(){ return state.playbackRate; }, function(v){ state.playbackRate=Number(v)||1; window.JONNativeTV.setSpeed(state.playbackRate); });
  defineFacade("error", function(){ return state.error; });
  defineFacade("src", function(){ return state.src||""; }, function(v){ if(v)window.JONNativeTV.play(String(v),"media"); });
  defineFacade("buffered", function(){
    var end=Math.max(0,state.currentTime+state.buffered);
    return {length:state.buffered>0?1:0,start:function(){return state.currentTime;},end:function(){return end;}};
  });

  var originalPlay=video.play.bind(video), originalPause=video.pause.bind(video);
  var originalLoad=video.load.bind(video), originalRemove=video.removeAttribute.bind(video);
  video.play=function(){ if(nativeActive){window.JONNativeTV.playPause("play");return Promise.resolve();} return originalPlay(); };
  video.pause=function(){ if(nativeActive){window.JONNativeTV.playPause("pause");return;} return originalPause(); };
  video.load=function(){ if(nativeActive){window.JONNativeTV.stop();return;} return originalLoad(); };
  video.removeAttribute=function(name){ if(nativeActive&&String(name).toLowerCase()==="src"){state.src="";return;} return originalRemove(name); };
  video.requestPictureInPicture=function(){
    if(nativeActive){window.JONNativeTV.enterPictureInPicture();return Promise.resolve();}
    return Promise.reject(new Error("Picture-in-Picture is unavailable"));
  };
  video.getVideoPlaybackQuality=function(){
    return {totalVideoFrames:state.renderedFrames, droppedVideoFrames:state.droppedFrames, corruptedVideoFrames:0};
  };

  function emit(name) {
    try { video.dispatchEvent(new Event(name)); } catch (_) {}
  }
  function syncUI() {
    if (typeof window.syncTVPlayPauseButton === "function") window.syncTVPlayPauseButton();
    if (typeof window.updateTVDiagnostics === "function") window.updateTVDiagnostics();
    if (typeof window.updateTVPerformance === "function") window.updateTVPerformance();
  }

  window.__jonNativePlayerEvent=function(payload) {
    var p=payload||{};
    var wasPaused=state.paused;
    Object.keys(state).forEach(function(k){ if(Object.prototype.hasOwnProperty.call(p,k))state[k]=p[k]; });
    if(p.event==="ready"){
      state.readyState=4; state.paused=!!p.paused; state.error=null;
      emit("loadedmetadata");
      if(!state.paused){emit("play");emit("playing");if(typeof window.setTVConnected==="function")window.setTVConnected();}
      if(typeof window.populateTVQualitySelect==="function")window.populateTVQualitySelect();
    } else if(p.event==="playing"){
      state.paused=false; state.readyState=Math.max(2,state.readyState); state.error=null;
      if(wasPaused)emit("play"); emit("playing");
    } else if(p.event==="buffering"){
      emit("waiting");
    } else if(p.event==="paused"){
      state.paused=true; emit("pause");
    } else if(p.event==="ended"){
      state.paused=true;state.ended=true;emit("ended");
    } else if(p.event==="error"){
      state.error={code:4,message:p.message||"Native playback failed"};
      emit("error");
    } else if(p.event==="tracks"){
      window.__jonNativeTracks=p.tracks||[];
      if(typeof window.__jonNativePopulateQuality==="function")window.__jonNativePopulateQuality(window.__jonNativeTracks);
    } else if(p.event==="volume"){
      emit("volumechange");
    } else if(p.event==="rate"){
      emit("ratechange");
    }
    syncUI();
  };

  function nativeSupported(kind) {
    return ["hls","dash","media"].indexOf(String(kind||"").toLowerCase())>=0;
  }
  window.__jonNativeTVSupported=nativeSupported;
  window.__jonNativeTVStart=function(url,kind){
    if(!nativeSupported(kind))return false;
    nativeActive=true;state.src=String(url||"");state.error=null;state.ended=false;state.paused=true;state.readyState=0;state.currentTime=0;state.buffered=0;
    var frame=document.getElementById("tvVideoFrame");
    if(frame){frame.classList.add("jon-native-tv-active");frame.style.background="transparent";frame.style.setProperty("background-color","transparent","important");}
    video.style.setProperty("opacity","0","important");
    video.style.setProperty("background","transparent","important");
    updateBounds();
    window.JONNativeTV.play(String(url||""),String(kind||"media"));
    return true;
  };
  window.__jonNativeTVStop=function(){
    if(!nativeActive)return;
    window.JONNativeTV.stop();nativeActive=false;
    state.paused=true;state.ended=false;state.readyState=0;state.currentTime=0;state.buffered=0;
    video.style.removeProperty("opacity");video.style.removeProperty("background");
    var frame=document.getElementById("tvVideoFrame");if(frame){frame.classList.remove("jon-native-tv-active");frame.style.removeProperty("background");frame.style.removeProperty("background-color");}
  };

  function updateBounds(){
    if(!nativeActive)return;
    var r=video.getBoundingClientRect();
    var scale=window.devicePixelRatio||1;
    window.JONNativeTV.setBounds(Math.round(r.left),Math.round(r.top),Math.round(r.width),Math.round(r.height),scale);
  }
  if(window.ResizeObserver){
    var observer=new ResizeObserver(updateBounds);
    var frame=document.getElementById("tvVideoFrame");
    if(frame)observer.observe(frame);
  }
  window.addEventListener("resize",updateBounds,{passive:true});
  window.addEventListener("scroll",updateBounds,{passive:true});
  document.addEventListener("fullscreenchange",function(){setTimeout(updateBounds,80);});
  document.addEventListener("webkitfullscreenchange",function(){setTimeout(updateBounds,80);});

  var originalCleanup=window.cleanupPreviousTV;
  if(typeof originalCleanup==="function"){
    window.cleanupPreviousTV=function(){window.__jonNativeTVStop();return originalCleanup.apply(this,arguments);};
  }
  var originalStop=window.stopTV;
  if(typeof originalStop==="function"){
    window.stopTV=function(){window.__jonNativeTVStop();return originalStop.apply(this,arguments);};
  }
  var originalPiP=window.pictureInPictureTV;
  if(typeof originalPiP==="function"){
    window.pictureInPictureTV=function(){
      if(nativeActive){window.JONNativeTV.enterPictureInPicture();return;}
      return originalPiP.apply(this,arguments);
    };
  }
  var originalQuality=window.setTVManualQuality;
  if(typeof originalQuality==="function"){
    window.setTVManualQuality=function(value){
      if(nativeActive){window.JONNativeTV.setQuality(Number(value));return;}
      return originalQuality.apply(this,arguments);
    };
  }
  window.__jonNativePopulateQuality=function(tracks){
    var selectors=[document.getElementById("tvQualitySelect"),document.getElementById("tvFullscreenQuality")];
    selectors.forEach(function(sel){
      if(!sel)return;
      var old=sel.value;sel.innerHTML='<option value="-1">Auto</option>';
      (tracks||[]).forEach(function(t,i){
        var o=document.createElement("option");o.value=String(i);
        o.textContent=(t.height?t.height+"p":"Track "+(i+1))+(t.bitrate?" • "+(t.bitrate/1000000).toFixed(1)+"Mbps":"");
        sel.appendChild(o);
      });
      sel.value=old;
    });
  };
  window.__jonNativeSetFit=function(mode){if(nativeActive)window.JONNativeTV.setFit(String(mode||"contain"));};
  window.setTVFit=function(mode){if(nativeActive){window.__jonNativeSetFit(mode);return;}video.style.objectFit=String(mode||"contain");};
  window.__jonNativeTVIsActive=function(){return nativeActive;};
})();
