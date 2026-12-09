(function(){
 "use strict";
 const bridge=window.JONNativePlayer;
 if(!bridge)return;
 // Native Media3 is deliberately disabled during ordinary embedded playback.
 // It is enabled only by the JON Stream Full Screen control below.
 window.__jonForceWebViewTV=true;
 let active=false,fullscreen=false,nativePlaying=false,nativeUserPaused=false,nativeStartPaused=false,muted=false,fit="contain",diagnosticsTimer=null,networkDisplayTimer=null,pageBackground="rgba(0, 0, 0, 0)";
 let nativePreferredQualityHeight=-1,webViewPlayOriginal=null,nativeWebViewFallback=false;
 function suppressWebViewPlayback(){
  const v=video();
  if(!v||webViewPlayOriginal)return;
  webViewPlayOriginal=v.play.bind(v);
  v.play=function(){return fullscreen?Promise.resolve():webViewPlayOriginal();};
 }
 function restoreWebViewPlayback(){
  const v=video();
  if(v&&webViewPlayOriginal)v.play=webViewPlayOriginal;
  webViewPlayOriginal=null;
 }
 const originalFullscreenNetworkUpdate=window.updateTVFullscreenNetwork;
 let nativeNetworkDisplay={level:"unknown",mbpsLabel:"— Mbps",qualityLabel:"Checking",detail:"Waiting for active Native Media3 measurements"};
 let nativeNetworkLabelMode="mbps",nativeNetworkLabelModeSince=Date.now();
 let nativeStableLevel="unknown",nativeCandidateLevel="",nativeCandidateCount=0,nativeStableSince=0;
 function stabilizeNativeNetworkLevel(level){
  const now=Date.now();
  if(level==="unknown")return nativeStableLevel;
  if(level===nativeStableLevel){nativeCandidateLevel="";nativeCandidateCount=0;return nativeStableLevel;}
  if(level!==nativeCandidateLevel){nativeCandidateLevel=level;nativeCandidateCount=1;return nativeStableLevel;}
  nativeCandidateCount++;
  if(nativeCandidateCount>=2&&(nativeStableSince===0||now-nativeStableSince>=4000)){
   nativeStableLevel=level;nativeStableSince=now;nativeCandidateLevel="";nativeCandidateCount=0;
  }
  return nativeStableLevel;
 }
 function updateNativeFullscreenNetwork(){
  // Keep measuring while the fullscreen session survives a channel switch.
  // Native Media3 may briefly be inactive while the next channel is opening.
  const badge=document.getElementById("tvFullscreenNetwork");
  const label=document.getElementById("tvFullscreenNetworkLabel");
  if(!badge||!label)return;
  try{
   if(fullscreen&&!active){
    if(nativeWebViewFallback){if(typeof originalFullscreenNetworkUpdate==="function")originalFullscreenNetworkUpdate();return;}
    nativeNetworkDisplay={level:"unknown",mbpsLabel:"Switching…",qualityLabel:"Switching…",detail:"Waiting for the next fullscreen channel to connect to Native Media3"};
    badge.dataset.level=nativeNetworkDisplay.level;
    badge.title="TV stream bandwidth: "+nativeNetworkDisplay.detail;
    badge.setAttribute("aria-label","TV stream bandwidth: "+nativeNetworkDisplay.detail);
    label.textContent=nativeNetworkDisplay.mbpsLabel;
    return;
   }
   const d=JSON.parse(bridge.getDiagnostics()||"{}");
   if(navigator.onLine===false){
    nativeNetworkDisplay={level:"bad",mbpsLabel:"Offline",qualityLabel:"Offline",detail:"Device is offline"};
   }else{
    const state=Number(d.playbackState),buffer=Math.max(0,Number(d.bufferSeconds)||0);
    if(d.isPlaying!==true){
     const status=state===2?"Buffering":state===3?"Ready • paused":state===4?"Ended":"Connecting…";
     nativeNetworkDisplay={level:"unknown",mbpsLabel:status,qualityLabel:status,detail:"Native Media3 playback state: "+status};
    }else{
     const mediaEstimate=Number(d.networkMbps)||0;
     const connection=navigator.connection||navigator.mozConnection||navigator.webkitConnection;
     const fallbackEstimate=connection?Number(connection.downlink)||0:0;
     const estimate=mediaEstimate>0?mediaEstimate:fallbackEstimate;
     const required=Math.max(0,Number(d.bitrateMbps)||0);
     if(estimate>0){
      const ratio=required>0?estimate/required:null;
      let level,quality;
      if(buffer<1.5||(ratio!==null&&ratio<0.9)){level="bad";quality="Bad"}
      else if(buffer<3||(ratio!==null&&ratio<1.4)||estimate<3){level="weak";quality="Weak"}
      else if(buffer<8||(ratio!==null&&ratio<2)||estimate<6){level="good";quality="Good"}
      else{level="very-good";quality="Very Good"}
      const source=mediaEstimate>0?"Media3 throughput":"Android network estimate";
      const stableLevel=stabilizeNativeNetworkLevel(level);
      const stableQuality=stableLevel==="bad"?"Bad":stableLevel==="weak"?"Weak":stableLevel==="good"?"Good":stableLevel==="very-good"?"Very Good":"Checking";
      nativeNetworkDisplay={level:stableLevel,mbpsLabel:(mediaEstimate>0?"":"~")+estimate.toFixed(1)+" Mbps",qualityLabel:stableQuality,detail:source+" • "+(required>0?"video bitrate "+required.toFixed(2)+" Mbps • ":"")+buffer.toFixed(1)+"s buffered"};
     }else{
      nativeNetworkDisplay={level:buffer<1.5?"bad":"unknown",mbpsLabel:"Measuring…",qualityLabel:buffer<1.5?"Bad":"Checking",detail:"Native Media3 is playing; waiting for its first bandwidth estimate"};
     }
    }
   }
   const now=Date.now();
   if(now-nativeNetworkLabelModeSince>=4000){nativeNetworkLabelMode=nativeNetworkLabelMode==="mbps"?"quality":"mbps";nativeNetworkLabelModeSince=now;}
   const showMbps=nativeNetworkLabelMode==="mbps";
   badge.dataset.level=nativeNetworkDisplay.level;
   badge.title="TV stream bandwidth: "+nativeNetworkDisplay.detail;
   badge.setAttribute("aria-label","TV stream bandwidth: "+nativeNetworkDisplay.detail);
   label.textContent=showMbps?nativeNetworkDisplay.mbpsLabel:nativeNetworkDisplay.qualityLabel;
  }catch(_){}
 }
 window.updateTVFullscreenNetwork=function(){
  if(active){updateNativeFullscreenNetwork();return;}
  if(typeof originalFullscreenNetworkUpdate==="function")originalFullscreenNetworkUpdate();
 };
 const frame=()=>document.getElementById("tvVideoFrame");
 const video=()=>document.getElementById("tvPlayer");
 function bounds(){
  if(!active)return;
  const el=frame();if(!el)return;
  /* In native fullscreen, size Media3 to the complete WebView viewport.
     Do not reuse the embedded player's pre-fullscreen 16:9 box coordinates. */
  if(fullscreen){
   const width=Math.max(1,window.innerWidth||document.documentElement.clientWidth);
   const height=Math.max(1,window.innerHeight||document.documentElement.clientHeight);
   bridge.setPlayerBounds(0,0,width,height);
   return;
  }
  const r=el.getBoundingClientRect();
  if(r.width>0&&r.height>0)bridge.setPlayerBounds(r.left,r.top,r.width,r.height);
 }
 window.__jonNativeUpdateBounds=bounds;
 window.__jonNativeRefreshPermissionStatus=function(){
  try{
   const status=JSON.parse(bridge.getAndroidPermissionStatus()||"{}");
   window.dispatchEvent(new CustomEvent("jon-android-permissions-changed",{detail:status}));
   return status;
  }catch(_){return null;}
 };
 window.__jonNativeIsActive=function(){return active;};
 window.__jonNativeEnterPiP=function(){if(!active)return false;bridge.enterPiP();return true;};
 function syncFullscreenChannelInfo(){
  const channel=(typeof currentTV!=="undefined"&&currentTV)?currentTV:null;
  const name=channel&&channel.name?String(channel.name):"Choose a channel";
  const title=document.getElementById("tvFullscreenChannelName");
  if(title){title.textContent=name;title.title=name;}
  const logo=document.getElementById("tvFullscreenChannelLogo");
  const src=channel&&typeof channel.logo==="string"?channel.logo.trim():"";
  if(logo){
   if(src){if(logo.getAttribute("src")!==src)logo.src=src;logo.hidden=false;}
   else{logo.removeAttribute("src");logo.hidden=true;}
  }
 }
 function syncNativeDiagnostics(){
  if(!active)return;
  try{
   const d=JSON.parse(bridge.getDiagnostics()||"{}");
   if(typeof tvDiag==="function"){
    tvDiag("diagSource","Native Media3 · "+(Number(d.sourceIndex)>0?"Backup "+d.sourceIndex:"Primary"));
    tvDiag("diagBuffer",Number(d.bufferSeconds||0).toFixed(1)+"s");
    tvDiag("diagBitrate",Number(d.bitrateMbps)>0?Number(d.bitrateMbps).toFixed(2)+" Mbps":"—");
    tvDiag("diagHlsProfile",Number(d.height)>0?d.height+"p":"—");
    tvDiag("diagHlsScanned",d.profiles||"—");
    tvDiag("diagLatency",d.latency||"—");
    tvDiag("diagReconnects",String(Math.max(0,Number(d.retryCount)||0)));
    tvDiag("diagDroppedFrames",Number.isFinite(Number(d.droppedFrames))?String(Math.max(0,Number(d.droppedFrames))):"Not measured");
    tvDiag("diagStartup",Number(d.startupSeconds)>=0?Number(d.startupSeconds).toFixed(1)+"s":"Measuring…");
    tvDiag("diagBufferEvents",String(Math.max(0,Number(d.bufferEvents)||0)));
    tvDiag("diagBufferTime",Number(d.bufferTimeSeconds||0).toFixed(1)+"s");
    tvDiag("diagConnection",d.stateLabel||"Unknown");
    tvDiag("diagNetwork",d.networkAvailable===false?"Offline":(Number(d.networkMbps)>0?"Media3 estimate · "+Number(d.networkMbps).toFixed(1)+" Mbps":"Media3 estimate unavailable"));
    tvDiag("diagHealth",d.stateLabel||"Unknown");
   }
   if(typeof updateTVFullscreenNetwork==="function")updateTVFullscreenNetwork();
  }catch(_){}
 }
 function startNativeDiagnostics(){
  if(diagnosticsTimer!==null)clearInterval(diagnosticsTimer);
  syncNativeDiagnostics();
  diagnosticsTimer=setInterval(syncNativeDiagnostics,5000);
 }
 function startNativeNetworkDisplay(){
  if(networkDisplayTimer!==null)clearInterval(networkDisplayTimer);
  nativeNetworkLabelMode="mbps";nativeNetworkLabelModeSince=Date.now();
  nativeCandidateLevel="";nativeCandidateCount=0;nativeStableLevel="unknown";nativeStableSince=0;
  updateNativeFullscreenNetwork();
  networkDisplayTimer=setInterval(updateNativeFullscreenNetwork,1000);
 }
 function stopNativeNetworkDisplay(){
  if(networkDisplayTimer!==null){clearInterval(networkDisplayTimer);networkDisplayTimer=null;}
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
   // A new channel can expose its Media3 renditions a moment after the player opens.
   // Do not leave the fullscreen selector showing only Auto during that short window.
   if(fullscreen){
    // Clear stale renditions during channel handoff; refill when Media3 reports tracks.
    fillNativeSelect("tvFullscreenQuality",qualities,"Auto",-1);
    const diagnostics=JSON.parse(bridge.getDiagnostics()||"{}");
    const selectedHeight=Number(diagnostics.height)||nativePreferredQualityHeight;
    const fullscreenSelect=document.getElementById("tvFullscreenQuality");
    if(fullscreenSelect&&selectedHeight>0&&Array.from(fullscreenSelect.options).some(option=>option.value===String(selectedHeight))){
     fullscreenSelect.value=String(selectedHeight);
    }
   }else if(qualities.length){
    fillNativeSelect("tvQualitySelect",qualities,"Auto",-1);
    fillNativeSelect("tvFullscreenQuality",qualities,"Auto",-1);
   }
   const audio=JSON.parse(bridge.getTrackOptions(1)||"[]").map(x=>({value:x.index,label:x.label}));
   if(audio.length)fillNativeSelect("tvAudioTrackSelect",audio,"Default",-1);
   const subtitles=JSON.parse(bridge.getTrackOptions(3)||"[]").map(x=>({value:x.index,label:x.label}));
   if(subtitles.length)fillNativeSelect("tvSubtitleSelect",subtitles,"Off",-1);
  }catch(_){}
 }
 let trackSyncTimers=[];
 function scheduleNativeTrackSync(){
  trackSyncTimers.forEach(timer=>clearTimeout(timer));
  trackSyncTimers=[];
  if(!fullscreen)return;
  [0,250,700,1400,2200].forEach(delay=>{
   trackSyncTimers.push(setTimeout(()=>{
    if(!active)return;
    syncNativeTracks();
    syncNativeDiagnostics();
    updateNativeFullscreenNetwork();
   },delay));
  });
 }
 function activate(){
  active=true;nativeWebViewFallback=false;nativeUserPaused=!!nativeStartPaused;
  if(nativeStartPaused){bridge.pause();nativeStartPaused=false;}
  document.documentElement.classList.remove("jon-native-webview-fallback");
  document.body.classList.remove("jon-native-webview-fallback");
  pageBackground=getComputedStyle(document.body).backgroundColor||"rgb(7, 17, 31)";
  bridge.setRootBackgroundColor("#00000000");
  document.documentElement.classList.add("jon-native-playing");
  document.body.classList.add("jon-native-playing");
  document.documentElement.classList.toggle("jon-native-fullscreen",fullscreen);
  document.body.classList.toggle("jon-native-fullscreen",fullscreen);
  const fullscreenFrame=frame();if(fullscreenFrame)fullscreenFrame.classList.toggle("jon-native-fullscreen",fullscreen);
  const v=video();
  if(v){
   clearTimeout(typeof tvStartupTimer!=="undefined"?tvStartupTimer:null);
   if(typeof stopTVTimers==="function")stopTVTimers();
   bridge.setVolume(Number.isFinite(v.volume)?v.volume:1);
   muted=!!v.muted;
   bridge.setMuted(muted);
   bridge.setSpeed(Number.isFinite(v.playbackRate)?v.playbackRate:1);
   v.pause();v.style.opacity="0";v.style.pointerEvents="none";
  }
  const fitSelect=document.getElementById("tvFullscreenFit")||document.getElementById("tvFitSelect");
  if(fitSelect&&["contain","cover","fill"].includes(fitSelect.value))fit=fitSelect.value;
  bridge.setFit(fit);
  const el=frame();if(el)el.style.background="transparent";
  bounds();
  syncNativeTracks();
  scheduleNativeTrackSync();
  startNativeDiagnostics();
  updateNativeFullscreenNetwork();
  startNativeNetworkDisplay();
  requestAnimationFrame(bounds);
 }
 window.__jonNativeTracksChanged=function(){
  syncNativeTracks();
  if(active&&fullscreen)scheduleNativeTrackSync();
 };
 window.__jonNativePlaybackReady=function(playing){
  syncFullscreenChannelInfo();
  if(typeof tvStatus==="function")tvStatus("🟢 Connected");
  if(typeof window.__jonSetNativePlaybackState==="function")window.__jonSetNativePlaybackState(true,!!playing);
  if(typeof tvDiag==="function")tvDiag("diagSource","Native Media3");
  syncNativeTracks();
  syncNativeDiagnostics();
  updateNativeFullscreenNetwork();
  if(active&&fullscreen)scheduleNativeTrackSync();
 };
 window.__jonNativePlayingChanged=function(playing){
  nativePlaying=!!playing;
  if(nativePlaying)nativeUserPaused=false;
  if(typeof window.__jonSetNativePlaybackState==="function")window.__jonSetNativePlaybackState(true,nativePlaying);
  const b=document.getElementById("tvPlayPauseBtn"),f=document.getElementById("tvFullscreenPlay");
  if(b)b.innerHTML=playing?"⏸<small>PAUSE</small>":"▶<small>PLAY</small>";
  if(f)f.textContent=playing?"⏸ Pause":"▶ Play";
  updateNativeFullscreenNetwork();
 };
 window.__jonNativePlaybackStarted=activate;
 window.__jonNativePlaybackStopped=function(preserveFullscreen){
  const keepFullscreen=!!preserveFullscreen&&fullscreen;
  active=false;nativePlaying=false;nativeUserPaused=false;fullscreen=keepFullscreen;
  if(typeof window.__jonSetNativePlaybackState==="function")window.__jonSetNativePlaybackState(false,false);
  document.documentElement.classList.toggle("jon-native-webview-fallback",keepFullscreen);
  document.body.classList.toggle("jon-native-webview-fallback",keepFullscreen);
  if(diagnosticsTimer!==null){clearInterval(diagnosticsTimer);diagnosticsTimer=null;}
  trackSyncTimers.forEach(timer=>clearTimeout(timer));trackSyncTimers=[];
  // A channel switch preserves fullscreen. Keep its network poll alive across
  // the short gap between releasing the old Media3 player and opening the next.
  if(!keepFullscreen){stopNativeNetworkDisplay();restoreWebViewPlayback();}
  document.documentElement.classList.remove("jon-native-playing");
  document.body.classList.remove("jon-native-playing");
  document.documentElement.classList.toggle("jon-native-fullscreen",keepFullscreen);
  document.body.classList.toggle("jon-native-fullscreen",keepFullscreen);
  bridge.setRootBackgroundColor(keepFullscreen?"#000000":"#00000000");
  const el=frame();if(el){el.classList.toggle("jon-native-fullscreen",keepFullscreen);el.style.background=keepFullscreen?"#000000":"";}
  const v=video();if(v){v.style.opacity="";v.style.pointerEvents="";}
  bridge.setPlayerVisible(false);
  document.dispatchEvent(new Event("jon-native-fullscreen-change"));
 };
 window.__jonNativePlaybackFailed=function(){
  nativeWebViewFallback=true;
  restoreWebViewPlayback();
  const cur=(typeof currentTV!=="undefined")?currentTV:null;
  const idx=(typeof currentTVIndex!=="undefined"&&Number.isInteger(currentTVIndex))?currentTVIndex:0;
  const url=cur&&cur.url,name=cur&&cur.name;
  const keepFullscreen=fullscreen;
  bridge.stop();
  window.__jonNativePlaybackStopped(keepFullscreen);
  if(url&&typeof window.playTVStream==="function"){
   window.__jonNativeBypassOnce=true;
   window.playTVStream(url,name||"TV Channel",idx,0,true,false);
  }
 };
 function nativeStreamKind(source,channel){
  const detected=typeof jonStreamKind==="function"?jonStreamKind(source):"media";
  if(detected!=="media")return detected;
  // Honor any explicit HLS declaration, regardless of which metadata field carries it.
  const declared=[channel&&channel.format,channel&&channel.streamFormat,channel&&channel.mediaFormat,channel&&channel.protocol,channel&&channel.type,channel&&channel.mimeType,channel&&channel.contentType]
   .map(value=>String(value||"").trim().toLowerCase());
  if(declared.some(value=>/^(hls|m3u8|application\/(x-mpegurl|vnd\.apple\.mpegurl))$/.test(value)))return "hls";
  if(declared.some(value=>/^(dash|mpd|application\/dash\+xml)$/.test(value)))return "dash";
  // Unknown extensionless streams are probed natively from their HTTP response.
  return detected;
 }
 function openNativeForCurrentChannel(){
  if(!fullscreen||!currentTV||typeof bridge.open!=="function")return false;
  nativeWebViewFallback=false;
  try{
   const rawList=Array.isArray(tvSourceList)&&tvSourceList.length?tvSourceList.slice():[currentTV.url];
   const start=Math.max(0,Math.min(Number(tvSourceIndex)||0,rawList.length-1));
   const ordered=rawList.slice(start).concat(rawList.slice(0,start));
   const sources=[],seen=new Set();
   for(const raw of ordered){
    let url=String(raw||"").trim();
    if(!url)continue;
    let kind=nativeStreamKind(url,currentTV);
    const gateway=typeof jonGatewayForChannel==="function"?jonGatewayForChannel({...currentTV,url},kind):"";
    if(gateway&&gateway!==url){
     const originalKind=kind;
     url=gateway;
     kind=originalKind==="hls"?"hls":(typeof jonStreamKind==="function"?jonStreamKind(url):"media");
    }
    let mimeType="";
    if(kind==="hls")mimeType="application/x-mpegURL";
    else if(kind==="dash")mimeType="application/dash+xml";
    else if(kind==="ts")mimeType="video/mp2t";
    else if(kind==="media"){
     try{
      const pathname=new URL(url).pathname.toLowerCase();
      if(/\.(mp4|m4v|mov)$/.test(pathname))mimeType="video/mp4";
      else if(/\.webm$/.test(pathname))mimeType="video/webm";
     }catch(_){}
    }
    // Keep unknown extensionless URLs: Native Media3 probes their response before selecting a source type.
    try{
     const parsed=new URL(url);
     if(parsed.protocol!=="https:"||!parsed.hostname||parsed.username||parsed.password)continue;
    }catch(_){continue;}
    if(!seen.has(url)){seen.add(url);sources.push({url,mimeType});}
    if(sources.length>=20)break;
   }
   if(!sources.length){window.__jonNativePlaybackFailed();return false;}
   const payload={title:String(currentTV.name||"JON Stream"),sources,qualityHeight:nativePreferredQualityHeight,latencyMode:typeof tvLatencyMode==="string"?tvLatencyMode:"balanced"};
   if(!bridge.open(JSON.stringify(payload))){window.__jonNativePlaybackFailed();return false;}
   return true;
  }catch(_){window.__jonNativePlaybackFailed();return false;}
 }
 const originalPlayTV=window.playTVStream;
 if(typeof originalPlayTV==="function"){
  window.playTVStream=function(){
   // Resume the original WebView path once after a native failure or Android activity return.
   if(window.__jonNativeBypassOnce){window.__jonNativeBypassOnce=false;return originalPlayTV.apply(this,arguments);}
   const keepFullscreen=fullscreen;
   const keepPaused=keepFullscreen?(active?nativeUserPaused:nativeStartPaused):false;
   if(keepFullscreen){
    // Always invalidate the previous Media3 request before handing off a channel.
    // The JS "active" flag can briefly lag Android while a previous open/probe is queued.
    // Stopping unconditionally prevents the old channel audio/video surviving that gap.
    try{bridge.stop();}catch(_){}
    window.__jonNativePlaybackStopped(true);
    nativeStartPaused=keepPaused;
    suppressWebViewPlayback();
   }else if(active){
    try{bridge.stop();}catch(_){}
    window.__jonNativePlaybackStopped(false);
   }
   window.__jonForceWebViewTV=!keepFullscreen;
   const result=originalPlayTV.apply(this,arguments);
   if(keepFullscreen){
    syncFullscreenChannelInfo();
    if(typeof window.jonShowTVFullscreenOverlay==="function")requestAnimationFrame(()=>window.jonShowTVFullscreenOverlay());
    openNativeForCurrentChannel();
   }
   return result;
  };
 }
 window.__jonNativeMediaKey=function(action){
  if(!active)return false;
  if(action==="playpause"){nativeUserPaused=nativePlaying;bridge.togglePlay();}
  else if(action==="play"){nativeUserPaused=false;bridge.play();}
  else if(action==="pause"){nativeUserPaused=true;bridge.pause();}
  else if(action==="stop"){if(typeof window.stopTV==="function")window.stopTV();else{bridge.stop();window.__jonNativePlaybackStopped(false);}}
  else return false;
  return true;
 };
 window.__jonHandleNativeBack=function(){
  if(!fullscreen)return false;
  window.fullscreenTV();
  return true;
 };
 const originalToggle=window.toggleTVPlay;
 window.toggleTVPlay=function(){
  if(!active)return originalToggle&&originalToggle.apply(this,arguments);
  nativeUserPaused=nativePlaying;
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
 window.stopTV=function(){if(active||fullscreen){if(active)bridge.stop();if(typeof bridge.setNativeFullscreen==="function")bridge.setNativeFullscreen(false);window.__jonNativePlaybackStopped(false);document.documentElement.classList.remove("jon-native-webview-fallback");document.body.classList.remove("jon-native-webview-fallback");}return originalStop&&originalStop.apply(this,arguments);};
 const originalFullscreen=window.fullscreenTV;
 window.fullscreenTV=async function(){
  const el=frame();
  if(!el)return originalFullscreen&&originalFullscreen.apply(this,arguments);

  // Enter fullscreen: switch the current channel from the normal WebView player
  // to Media3, while retaining the existing JON Stream fullscreen overlay/UI.
  if(!fullscreen){
   if(typeof currentTV==="undefined"||!currentTV){
    return originalFullscreen&&originalFullscreen.apply(this,arguments);
   }
   fullscreen=true;
   startNativeNetworkDisplay();
   el.classList.add("jon-native-fullscreen");
   document.documentElement.classList.add("jon-native-fullscreen");
   document.body.classList.add("jon-native-fullscreen");
   document.documentElement.classList.add("jon-native-webview-fallback");
   document.body.classList.add("jon-native-webview-fallback");
   pageBackground=getComputedStyle(document.body).backgroundColor||"rgb(7, 17, 31)";
   bridge.setRootBackgroundColor("#000000");
   if(typeof bridge.setNativeFullscreen==="function")bridge.setNativeFullscreen(true);
   document.dispatchEvent(new Event("jon-native-fullscreen-change"));
   if(typeof window.jonShowTVFullscreenOverlay==="function")window.jonShowTVFullscreenOverlay();
   window.__jonForceWebViewTV=false;
   await new Promise(resolve=>requestAnimationFrame(()=>setTimeout(resolve,100)));
   const channel=currentTV;
   const index=Number.isInteger(currentTVIndex)?currentTVIndex:0;
   const sourceIndex=typeof tvSourceIndex==="number"?tvSourceIndex:0;
   nativeStartPaused=typeof tvUserPaused!=="undefined"&&!!tvUserPaused;
   const result=typeof window.playTVStream==="function"
    ? window.playTVStream(channel.url,channel.name||"TV Channel",index,sourceIndex,false,false)
    : (originalPlayTV?originalPlayTV(channel.url,channel.name||"TV Channel",index,sourceIndex,false,false):false);
   requestAnimationFrame(bounds);
   setTimeout(bounds,80);
   return result;
  }

  // Exit fullscreen: stop Media3 and restore the regular embedded WebView player.
  const wasNative=active;
  const wasUserPaused=active?nativeUserPaused:nativeStartPaused;
  const needsWebViewRestart=!!webViewPlayOriginal;
  const channel=(typeof currentTV!=="undefined")?currentTV:null;
  const index=(typeof currentTVIndex==="number")?currentTVIndex:0;
  const sourceIndex=typeof tvSourceIndex==="number"?tvSourceIndex:0;
  fullscreen=false;
  stopNativeNetworkDisplay();
  restoreWebViewPlayback();
  el.classList.remove("jon-native-fullscreen");
  document.documentElement.classList.remove("jon-native-fullscreen","jon-native-webview-fallback");
  document.body.classList.remove("jon-native-fullscreen","jon-native-webview-fallback");
  window.__jonForceWebViewTV=true;
  if(typeof bridge.setNativeFullscreen==="function")bridge.setNativeFullscreen(false);
  if(wasNative){
   bridge.stop();
   window.__jonNativePlaybackStopped(false);
  }else{
   bridge.setRootBackgroundColor("#00000000");
   document.dispatchEvent(new Event("jon-native-fullscreen-change"));
  }
  if((wasNative||needsWebViewRestart)&&channel&&originalPlayTV){
   const result=originalPlayTV(channel.url,channel.name||"TV Channel",index,sourceIndex,false,false);
   if(wasUserPaused){
    const v=video();
    if(v){
     const pauseWhenPlaying=()=>{if(typeof tvUserPaused!=="undefined")tvUserPaused=true;v.pause();v.removeEventListener("playing",pauseWhenPlaying);};
     v.addEventListener("playing",pauseWhenPlaying,{once:true});
     if(!v.paused){if(typeof tvUserPaused!=="undefined")tvUserPaused=true;v.pause();}
    }
   }
   return result;
  }
  return;
 };
 const originalLatencyMode=window.setTVLatencyMode;
 window.setTVLatencyMode=function(mode){if(active)bridge.setLatencyMode(String(mode));return originalLatencyMode&&originalLatencyMode.apply(this,arguments);};
 const originalPopulateQuality=window.populateTVQualitySelect;
 window.populateTVQualitySelect=function(){if(active){syncNativeTracks();return;}return originalPopulateQuality&&originalPopulateQuality.apply(this,arguments);};
 const originalSetQuality=window.setTVManualQuality;
 window.setTVManualQuality=function(value){if(active){const h=Number(value);nativePreferredQualityHeight=Number.isFinite(h)&&h>0?h:-1;bridge.setVideoQualityHeight(nativePreferredQualityHeight);const b=document.getElementById("tvFullscreenQuality");if(b)b.value=String(nativePreferredQualityHeight);return;}return originalSetQuality&&originalSetQuality.apply(this,arguments);};
 const originalRefreshTracks=window.refreshTVExtraTracks;
 window.refreshTVExtraTracks=function(){if(active){syncNativeTracks();return;}return originalRefreshTracks&&originalRefreshTracks.apply(this,arguments);};
 const originalSetAudio=window.setTVAudioTrack;
 window.setTVAudioTrack=function(value){if(active){bridge.selectTrack(1,Number(value));return;}return originalSetAudio&&originalSetAudio.apply(this,arguments);};
 const originalSetSubtitle=window.setTVSubtitle;
 window.setTVSubtitle=function(value){if(active){bridge.selectTrack(3,Number(value));return;}return originalSetSubtitle&&originalSetSubtitle.apply(this,arguments);};
 const originalPiP=window.pictureInPictureTV;
 window.pictureInPictureTV=function(){if(active){bridge.enterPiP();return;}return originalPiP&&originalPiP.apply(this,arguments);};
 // Preserve the original JON Stream WebView fullscreen UI and its controls.
// Do not force WebView playback: eligible TV streams are handed to the inline
// Media3 player, while the existing WebView frame and controls remain on top.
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