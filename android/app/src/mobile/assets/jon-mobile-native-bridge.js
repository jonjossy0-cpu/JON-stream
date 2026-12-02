(function(){
 "use strict";
 const bridge=window.JONNativePlayer;
 if(!bridge)return;
 let active=false,fullscreen=false,muted=false,fit="contain";
 const frame=()=>document.getElementById("tvVideoFrame");
 const video=()=>document.getElementById("tvPlayer");
 function bounds(){
  if(!active)return;
  const el=frame();if(!el)return;
  const r=el.getBoundingClientRect();
  if(r.width>0&&r.height>0)bridge.setPlayerBounds(r.left,r.top,r.width,r.height);
 }
 window.__jonNativeUpdateBounds=bounds;
 function activate(){
  active=true;
  document.documentElement.classList.add("jon-native-playing");
  document.body.classList.add("jon-native-playing");
  const v=video();if(v){v.pause();v.style.opacity="0";v.style.pointerEvents="none";}
  const el=frame();if(el)el.style.background="transparent";
  bounds();
  requestAnimationFrame(bounds);
 }
 window.__jonNativePlaybackStarted=activate;
 window.__jonNativePlaybackStopped=function(){
  active=false;fullscreen=false;
  document.documentElement.classList.remove("jon-native-playing","jon-native-fullscreen");
  document.body.classList.remove("jon-native-playing","jon-native-fullscreen");
  const el=frame();if(el){el.classList.remove("jon-native-fullscreen");el.style.background="";}
  const v=video();if(v){v.style.opacity="";v.style.pointerEvents="";}
  bridge.setPlayerVisible(false);
 };
 window.__jonNativePlaybackFailed=function(){
  const cur=(typeof currentTV!=="undefined")?currentTV:null;
  const idx=(typeof currentTVIndex!=="undefined"&&Number.isInteger(currentTVIndex))?currentTVIndex:0;
  const url=cur&&cur.url,name=cur&&cur.name;
  bridge.stop();
  window.__jonNativePlaybackStopped();
  if(url&&typeof window.playTVStream==="function"){
   window.__jonNativeBypassOnce=true;
   window.playTVStream(url,name||"TV Channel",idx,0,true,false);
  }
 };
 const originalPlayTV=window.playTVStream;
 if(typeof originalPlayTV==="function"){
  window.playTVStream=function(){
   if(active){bridge.stop();window.__jonNativePlaybackStopped();}
   return originalPlayTV.apply(this,arguments);
  };
 }
 const originalToggle=window.toggleTVPlay;
 window.toggleTVPlay=function(){
  if(!active)return originalToggle&&originalToggle.apply(this,arguments);
  bridge.togglePlay();
  const b=document.getElementById("tvPlayPauseBtn"),f=document.getElementById("tvFullscreenPlay");
  if(b)b.innerHTML="⏯<small>PLAY / PAUSE</small>";
  if(f)f.textContent="⏯ Play / Pause";
 };
 const originalMute=window.toggleTVMute;
 window.toggleTVMute=function(){
  if(!active)return originalMute&&originalMute.apply(this,arguments);
  muted=!muted;bridge.setMuted(muted);
  const b=document.getElementById("tvFullscreenMute");if(b)b.textContent=muted?"🔇 Muted":"🔊 Sound";
 };
 const originalVolume=window.setTVVolume;
 window.setTVVolume=function(value){if(active){bridge.setVolume(Number(value));return;}return originalVolume&&originalVolume.apply(this,arguments);};
 const originalSpeed=window.setTVSpeed;
 window.setTVSpeed=function(value){if(active){bridge.setSpeed(Number(value));return;}return originalSpeed&&originalSpeed.apply(this,arguments);};
 const originalFit=window.setTVFit;
 window.setTVFit=function(value){fit=value;if(active){bridge.setFit(value);return;}return originalFit&&originalFit.apply(this,arguments);};
 const originalSeek=window.seekTV;
 window.seekTV=function(seconds){if(active){bridge.seekBy(Number(seconds));return;}return originalSeek&&originalSeek.apply(this,arguments);};
 const originalStop=window.stopTV;
 window.stopTV=function(){if(active){bridge.stop();window.__jonNativePlaybackStopped();}return originalStop&&originalStop.apply(this,arguments);};
 const originalFullscreen=window.fullscreenTV;
 window.fullscreenTV=async function(){
  if(!active)return originalFullscreen&&originalFullscreen.apply(this,arguments);
  fullscreen=!fullscreen;
  const el=frame();if(!el)return;
  el.classList.toggle("jon-native-fullscreen",fullscreen);
  document.documentElement.classList.toggle("jon-native-fullscreen",fullscreen);
  document.body.classList.toggle("jon-native-fullscreen",fullscreen);
  if(fullscreen)bridge.setFit(fit);
  requestAnimationFrame(bounds);
  setTimeout(bounds,80);
 };
 const originalPiP=window.pictureInPictureTV;
 window.pictureInPictureTV=function(){if(active){bridge.enterPiP();return;}return originalPiP&&originalPiP.apply(this,arguments);};
 const ro=window.ResizeObserver?new ResizeObserver(bounds):null;
 function observe(){
  const el=frame();if(el&&ro)ro.observe(el);
  window.addEventListener("resize",bounds,{passive:true});
  window.addEventListener("orientationchange",()=>setTimeout(bounds,150),{passive:true});
  document.addEventListener("scroll",bounds,true);
 }
 if(document.readyState==="loading")document.addEventListener("DOMContentLoaded",observe,{once:true});else observe();
 window.addEventListener("pageshow",bounds);
})();