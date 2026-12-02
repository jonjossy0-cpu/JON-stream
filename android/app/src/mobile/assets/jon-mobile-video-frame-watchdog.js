(function(){
 "use strict";
 // Mobile APK 7.4 only. Detect video-frame freezes even when audio/currentTime continue.
 const video=document.getElementById("tvPlayer");
 if(!video)return;

 // Replace the WebView's oversized gray empty-video placeholder with a clean black screen.
 const blackPoster="data:image/svg+xml,%3Csvg xmlns='http://www.w3.org/2000/svg' viewBox='0 0 16 9'%3E%3Crect width='16' height='9' fill='%23000'/%3E%3C/svg%3E";
 if(!video.getAttribute("poster"))video.setAttribute("poster",blackPoster);
 video.style.backgroundColor="#000";

 const FRAME_STALL_MS=10000;
 const CHECK_MS=2000;
 let frameApiSupported=typeof video.requestVideoFrameCallback==="function";
 let frameCallbackId=null;
 let lastFrameAt=Date.now();
 let lastMediaTime=Number(video.currentTime)||0;
 let mediaAdvancedAt=Date.now();
 let lastRecoveryAt=0;
 let active=false;

 function isWatching(){
  return active && !video.paused && !video.ended && !video.seeking &&
   video.readyState>=2 && document.visibilityState!=="hidden" &&
   (typeof currentTV!=="undefined" && !!currentTV);
 }
 function onFrame(_now,metadata){
  lastFrameAt=Date.now();
  if(metadata&&Number.isFinite(metadata.mediaTime))lastMediaTime=metadata.mediaTime;
  if(active&&frameApiSupported)frameCallbackId=video.requestVideoFrameCallback(onFrame);
 }
 function start(){
  active=true;
  lastFrameAt=Date.now();
  lastMediaTime=Number(video.currentTime)||0;
  mediaAdvancedAt=Date.now();
  if(frameApiSupported&&frameCallbackId===null){
   try{frameCallbackId=video.requestVideoFrameCallback(onFrame)}catch(_){frameApiSupported=false}
  }
 }
 function stop(){
  active=false;
  if(frameCallbackId!==null&&typeof video.cancelVideoFrameCallback==="function"){
   try{video.cancelVideoFrameCallback(frameCallbackId)}catch(_){}
  }
  frameCallbackId=null;
 }
 video.addEventListener("playing",start);
 video.addEventListener("loadeddata",()=>{if(!video.paused)start()});
 video.addEventListener("waiting",()=>{lastFrameAt=Date.now();mediaAdvancedAt=Date.now();lastMediaTime=Number(video.currentTime)||0});
 video.addEventListener("pause",stop);
 video.addEventListener("ended",stop);
 video.addEventListener("emptied",stop);
 video.addEventListener("seeking",()=>{lastFrameAt=Date.now();mediaAdvancedAt=Date.now();lastMediaTime=Number(video.currentTime)||0});
 video.addEventListener("seeked",()=>{lastFrameAt=Date.now();mediaAdvancedAt=Date.now();lastMediaTime=Number(video.currentTime)||0;if(!video.paused)start()});

 setInterval(()=>{
  if(!isWatching())return;
  const now=Date.now();
  const mediaTime=Number(video.currentTime)||0;
  if(mediaTime>lastMediaTime+0.15){lastMediaTime=mediaTime;mediaAdvancedAt=now}
  // Only act when playback time advances but the compositor reports no new video frames.
  // A network stall (where currentTime stops) remains handled by the existing recovery logic.
  if(frameApiSupported && now-lastFrameAt>=FRAME_STALL_MS &&
     now-mediaAdvancedAt<FRAME_STALL_MS && now-lastRecoveryAt>=15000){
   lastRecoveryAt=now;
   lastFrameAt=now;
   console.warn("[JON Mobile] Video frames stalled while media time continued; requesting stream recovery.");
   if(typeof window.recoverTVStream==="function")window.recoverTVStream();
  }
 },CHECK_MS);
})();
