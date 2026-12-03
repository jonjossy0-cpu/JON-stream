(function(){
 "use strict";
 const bridge=window.JONNativePlayer;
 if(!bridge)return;
 let active=false,fullscreen=false,muted=false,fit="contain",diagnosticsTimer=null,pageBackground="rgba(0, 0, 0, 0)";
 const frame=()=>document.getElementById("tvVideoFrame");
 const video=()=>document.getElementById("tvPlayer");
 function bounds(){
  if(!active)return;
  const el=frame();if(!el)return;
  const r=el.getBoundingClientRect();
  if(r.width>0&&r.height>0)bridge.setPlayerBounds(r.left,r.top,r.width,r.height);
 }
 window.__jonNativeUpdateBounds=bounds;
 function syncNativeDiagnostics(){
  if(!active)return;
  try{
   const d=JSON.parse(bridge.getDiagnostics()||"{}");
   if(typeof tvDiag==="function"){
    tvDiag("diagSource","Native Media3 · "+(Number(d.sourceIndex)>0?"Backup "+d.sourceIndex:"Primary"));
    tvDiag("diagBuffer",Number(d.bufferSeconds||0).toFixed(1)+"s");
    tvDiag("diagBitrate",Number(d.bitrateMbps)>0?Number(d.bitrateMbps).toFixed(2)+" Mbps":"—");
    tvDiag("diagHLSProfile",Number(d.height)>0?d.height+"p":"—");
    tvDiag("diagScannedProfiles",d.profiles||"—");
    tvDiag("diagLatency",d.latency||"—");
    tvDiag("diagReconnects",String(Math.max(0,Number(d.sourceIndex)||0)));
    tvDiag("diagDroppedFrames","Native frame counter unavailable");
    tvDiag("diagHealth",Number(d.playbackState)===3?"Ready":"Connecting");
   }
   if(typeof updateTVFullscreenNetwork==="function")updateTVFullscreenNetwork();
  }catch(_){}
 }
 function startNativeDiagnostics(){
  if(diagnosticsTimer!==null)clearInterval(diagnosticsTimer);
  syncNativeDiagnostics();
  diagnosticsTimer=setInterval(syncNativeDiagnostics,5000);
 }
 function fillNativeSelect(id,items,firstLabel,firstValue){
  const select=document.getElementById(id);if(!select)return;
  const old=select.value;
  select.innerHTML="";
  const first=document.createElement("option");first.value=String(firstValue);first.textContent=firstLabel;select.appendChild(first);
  items.forEach(item=>{const option=document.createElement("option");option.value=String(item.value);option.textContent=item.label;select.appendChild(option);});
  if(Array.from(select.options).some(o=>o.value===old))select.value=old;
 }
 function syncNativeTracks(){
  if(!active)return;
  try{
   const qualities=JSON.parse(bridge.getVideoQualities()||"[]").map(x=>({value:x.height,label:x.label}));
   fillNativeSelect("tvQualitySelect",qualities,"Auto",-1);
   fillNativeSelect("tvFullscreenQuality",qualities,"Auto",-1);
   const audio=JSON.parse(bridge.getTrackOptions(1)||"[]").map(x=>({value:x.index,label:x.label}));
   fillNativeSelect("tvAudioTrackSelect",audio,"Default",-1);
   const subtitles=JSON.parse(bridge.getTrackOptions(3)||"[]").map(x=>({value:x.index,label:x.label}));
   fillNativeSelect("tvSubtitleSelect",subtitles,"Off",-1);
  }catch(_){}
 }
 function activate(){
  active=true;
  pageBackground=getComputedStyle(document.body).backgroundColor||"rgb(7, 17, 31)";
  bridge.setRootBackgroundColor(pageBackground);
  document.documentElement.classList.add("jon-native-playing");
  document.body.classList.add("jon-native-playing");
  const v=video();if(v){v.pause();v.style.opacity="0";v.style.pointerEvents="none";}
  const el=frame();if(el)el.style.background="transparent";
  bounds();
  syncNativeTracks();
  startNativeDiagnostics();
  requestAnimationFrame(bounds);
 }
 window.__jonNativeTracksChanged=function(){syncNativeTracks();};
 window.__jonNativePlaybackReady=function(){
  if(typeof tvStatus==="function")tvStatus("🟢 Connected");
  if(typeof tvDiag==="function")tvDiag("diagSource","Native Media3");
  syncNativeTracks();
  syncNativeDiagnostics();
 };
 window.__jonNativePlayingChanged=function(playing){
  const b=document.getElementById("tvPlayPauseBtn"),f=document.getElementById("tvFullscreenPlay");
  if(b)b.innerHTML=playing?"⏸<small>PAUSE</small>":"▶<small>PLAY</small>";
  if(f)f.textContent=playing?"⏸ Pause":"▶ Play";
 };
 window.__jonNativePlaybackStarted=activate;
 window.__jonNativePlaybackStopped=function(){
  active=false;fullscreen=false;
  if(diagnosticsTimer!==null){clearInterval(diagnosticsTimer);diagnosticsTimer=null;}
  document.documentElement.classList.remove("jon-native-playing","jon-native-fullscreen");
  document.body.classList.remove("jon-native-playing","jon-native-fullscreen");
  bridge.setRootBackgroundColor("#00000000");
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
  const b=document.getElementById("tvFullscreenMute"),m=document.querySelector(".jon-volume-icon");
  if(b)b.textContent=muted?"🔇 Muted":"🔊 Sound";if(m)m.textContent=muted?"🔇":"🔊";
 };
 const originalVolume=window.setTVVolume;
 window.setTVVolume=function(value){if(active){const n=Math.max(0,Math.min(1,Number(value)||0));muted=n===0;bridge.setVolume(n);const m=document.getElementById("tvFullscreenMute"),i=document.querySelector(".jon-volume-icon");if(m)m.textContent=muted?"🔇 Muted":"🔊 Sound";if(i)i.textContent=muted?"🔇":"🔊";return;}return originalVolume&&originalVolume.apply(this,arguments);};
 const originalSpeed=window.setTVSpeed;
 window.setTVSpeed=function(value){if(active){bridge.setSpeed(Number(value));return;}return originalSpeed&&originalSpeed.apply(this,arguments);};
 const originalFit=window.setTVFit;
 window.setTVFit=function(value){fit=["contain","cover","fill"].includes(value)?value:"contain";if(active){bridge.setFit(fit);const a=document.getElementById("tvFitSelect"),b=document.getElementById("tvFullscreenFit");if(a)a.value=fit;if(b)b.value=fit;return;}return originalFit&&originalFit.apply(this,arguments);};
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
  /* Keep the Android surface behind the WebView black in cinema mode, then restore the page color on exit. */
  bridge.setRootBackgroundColor(fullscreen?"#000000":pageBackground);
  if(fullscreen)bridge.setFit(fit);
  document.dispatchEvent(new Event("jon-native-fullscreen-change"));
  if(typeof window.jonShowTVFullscreenOverlay==="function")window.jonShowTVFullscreenOverlay();
  requestAnimationFrame(bounds);
  setTimeout(bounds,80);
 };
 const originalLatencyMode=window.setTVLatencyMode;
 window.setTVLatencyMode=function(mode){if(active)bridge.setLatencyMode(String(mode));return originalLatencyMode&&originalLatencyMode.apply(this,arguments);};
 const originalPopulateQuality=window.populateTVQualitySelect;
 window.populateTVQualitySelect=function(){if(active){syncNativeTracks();return;}return originalPopulateQuality&&originalPopulateQuality.apply(this,arguments);};
 const originalSetQuality=window.setTVManualQuality;
 window.setTVManualQuality=function(value){if(active){const h=Number(value);bridge.setVideoQualityHeight(Number.isFinite(h)?h:-1);const a=document.getElementById("tvQualitySelect"),b=document.getElementById("tvFullscreenQuality");if(a)a.value=String(Number.isFinite(h)?h:-1);if(b)b.value=String(Number.isFinite(h)?h:-1);return;}return originalSetQuality&&originalSetQuality.apply(this,arguments);};
 const originalRefreshTracks=window.refreshTVExtraTracks;
 window.refreshTVExtraTracks=function(){if(active){syncNativeTracks();return;}return originalRefreshTracks&&originalRefreshTracks.apply(this,arguments);};
 const originalSetAudio=window.setTVAudioTrack;
 window.setTVAudioTrack=function(value){if(active){bridge.selectTrack(1,Number(value));return;}return originalSetAudio&&originalSetAudio.apply(this,arguments);};
 const originalSetSubtitle=window.setTVSubtitle;
 window.setTVSubtitle=function(value){if(active){bridge.selectTrack(3,Number(value));return;}return originalSetSubtitle&&originalSetSubtitle.apply(this,arguments);};
 const originalPiP=window.pictureInPictureTV;
 window.pictureInPictureTV=function(){if(active){bridge.enterPiP();return;}return originalPiP&&originalPiP.apply(this,arguments);};
 // Mobile 7.4: keep the established WebView player in normal mode.
 window.__jonForceWebViewTV=true;
 let fullscreenQueue=[];
 function nativeMime(url){
  const path=String(url||"").toLowerCase().split(/[?#]/)[0];
  if(/\.m3u8?$/.test(path))return "application/x-mpegURL";
  if(/\.mpd$/.test(path))return "application/dash+xml";
  if(/\.ts$/.test(path))return "video/mp2t";
  if(/\.mp4$/.test(path))return "video/mp4";
  if(/\.webm$/.test(path))return "video/webm";
  return "";
 }
 function nativeCandidates(channel,isCurrent){
  let raw=[];
  if(isCurrent&&typeof tvSourceList!=="undefined"&&Array.isArray(tvSourceList)&&tvSourceList.length){
   raw=tvSourceList.slice(Math.max(0,Number(tvSourceIndex)||0));
  }else if(typeof window.buildTVSources==="function"){
   try{raw=window.buildTVSources(channel)||[]}catch(_){}
  }
  if(!raw.length&&channel&&channel.url)raw=[channel.url];
  return raw.map(value=>{
   let url=typeof window.jonNormalizeStreamUrl==="function"?window.jonNormalizeStreamUrl(value):String(value||"").trim();
   if(typeof window.jonStreamKind==="function"&&typeof window.jonGatewayForChannel==="function"){
    try{const kind=window.jonStreamKind(url),gateway=window.jonGatewayForChannel({...channel,url},kind);if(gateway)url=gateway}catch(_){}
   }
   return url;
  }).filter((url,index,array)=>url&&array.indexOf(url)===index&&url.toLowerCase().startsWith("https://")&&nativeMime(url));
 }
 function openNativeFullscreen(){
  const current=(typeof currentTV!=="undefined")?currentTV:null;
  if(!bridge||typeof bridge.openNativeFullscreen!=="function"||!current)return false;
  const visible=(typeof filteredTV!=="undefined"&&Array.isArray(filteredTV)&&filteredTV.length)?filteredTV:null;
  const all=(typeof tvChannels!=="undefined"&&Array.isArray(tvChannels))?tvChannels:[];
  const channels=visible||all;
  if(!Array.isArray(channels)||!channels.length)return false;
  const premiumAllowed=!!(window.jonPremiumAccess&&window.jonPremiumAccess.ready&&window.jonPremiumAccess.allowed);
  fullscreenQueue=[];
  let selected=-1;
  channels.forEach((channel,webIndex)=>{
   if(!channel)return;
   try{if(typeof window.isJonChannelLocked==="function"&&window.isJonChannelLocked(channel))return}catch(_){}
   if(String(channel.accessTier||"free").toLowerCase()==="premium"&&!premiumAllowed)return;
   const isCurrent=visible?webIndex===currentTVIndex:
      (String(channel.name||"")===String(current.name||"")&&String(channel.url||"")===String(current.url||""));
   const candidates=nativeCandidates(channel,isCurrent);
   if(!candidates.length)return;
   const row={url:candidates[0],name:String(channel.name||"TV Channel"),
    logo:String(channel.logo||channel.logoUrl||""),backups:candidates.slice(1),
    webIndex:webIndex,originalUrl:String(channel.url||candidates[0])};
   if(isCurrent)selected=fullscreenQueue.length;
   fullscreenQueue.push(row);
  });
  if(selected<0||!fullscreenQueue.length)return false;
  try{
   const video=(typeof tvPlayer!=="undefined")?tvPlayer:document.getElementById("tvPlayer");
   if(video){try{video.pause()}catch(_){}}
   const settings=(window.__JON_FIREBASE_DATA&&window.__JON_FIREBASE_DATA.settings)||{};
   const news=settings.newsTicker||{},sponsor=settings.sponsorLogoCarousel||{};
   const photos=Array.isArray(sponsor.photos)?sponsor.photos:(typeof sponsor.photos==="string"?sponsor.photos.split(/\\r?\\n/):[]);
   const disabled=new Set((Array.isArray(sponsor.photoStates)?sponsor.photoStates:[]).filter(x=>x&&x.enabled===false).map(x=>String(x.url||"").trim()));
   const promo={newsEnabled:news.enabled===true,newsText:String(news.text||"").slice(0,2000),
    newsLogoUrl:String(news.logoUrl||""),newsSpeed:String(news.speed||"5m"),
    sponsorEnabled:sponsor.enabled===true,
    sponsorPhotos:photos.filter(url=>typeof url==="string"&&!disabled.has(url.trim())).slice(0,20)};
   const accepted=bridge.openNativeFullscreen(JSON.stringify(fullscreenQueue),selected,JSON.stringify(promo));
   if(!accepted){if(video){try{const resume=video.play();if(resume&&resume.catch)resume.catch(()=>{})}catch(_){}}return false;}
   if(typeof window.destroyTVEngine==="function"){try{window.destroyTVEngine()}catch(_){}}
   return true;
  }catch(_){return false;}
 }
 window.__jonNativeFullscreenReturned=function(queueIndex){
  const index=Number(queueIndex);
  if(!Number.isInteger(index)||index<0){if(typeof window.stopTV==="function")window.stopTV();return;}
  const row=fullscreenQueue[Math.min(index,fullscreenQueue.length-1)];
  if(!row||typeof window.playTVStream!=="function")return;
  window.__jonNativeBypassOnce=true;
  playTVStream(row.originalUrl,row.name,Number(row.webIndex)||0,0,true,true);
 };
 const originalFullscreenTV=window.fullscreenTV;
 window.fullscreenTV=function(){
  if(openNativeFullscreen())return;
  if(typeof originalFullscreenTV==="function")return originalFullscreenTV.apply(this,arguments);
 };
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