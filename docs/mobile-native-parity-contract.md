# JON Stream Mobile Native Parity Contract

## Purpose

This document defines the compatibility boundary for the Mobile-only native migration. The existing JON Stream application on `mainv` is the behavioral source of truth. Native Android is a technology replacement, not a product or backend redesign.

## Non-negotiable boundaries

- Work only on `preview/mobile-full-native-rebuild` and its Preview PR.
- Do not merge, deploy, or change `mainv`, Production, Android TV, GitHub Pages, Firebase configuration/data, Vercel environment variables, or existing APKs.
- Do not call live Vercel/Firebase endpoints as part of build or source verification. In particular, do not trigger Firestore reads or trial creation.
- Do not add a direct Firestore client to the native app. Keep app-data, subscription, session, and other protected backend operations behind the existing Vercel API contract.
- Keep the existing WebView Mobile build available as the rollback path until native parity and physical-device acceptance are complete.

## Existing app-data flow

Verified in `mainv/android/app/src/main/assets/index.html` and `mainv/api/public/app-data.js`:

1. The client requests `GET https://jon-stream.vercel.app/api/public/app-data`.
2. Vercel uses the existing Firebase Admin service configuration to read `jonStream/appData` and returns the public app-data projection.
3. The existing client keeps a 60-second in-memory cache and coalesces concurrent requests.
4. It refreshes when the app/window returns to focus, comes online, or becomes visible.
5. On success, the existing client publishes the complete payload as `window.__JON_FIREBASE_DATA` and dispatches `jon-firebase-data`. Existing UI modules consume this event for catalog and settings updates.
6. This endpoint is a Firestore read. Native code must not poll it or fetch it repeatedly during navigation. Any future native refresh policy must retain the 60-second cache/coalescing behavior and be verified without calling Production.

The native catalog repository contains a lazy Vercel API client and a 60-second in-memory cache. Its API origin is deliberately empty by default: no request can be made until an approved HTTPS Vercel Preview origin is explicitly configured. The canonical Production host and `mainv` deployment hosts are rejected by the Preview client. It must remain dormant until explicitly invoked by the native lifecycle; bundled JSON is a fallback, not a replacement source of truth. Remote TV and Radio rows must be retained as complete JSON objects: the public API allowlist explicitly preserves every channel field, including all primary/backup source metadata and stable IDs. The native mapper must not project a reduced set of fields.

## Existing account and entitlement behavior

## Existing authentication boundary

The current web client uses the existing Firebase Authentication client flow to establish the user's identity and obtain a Firebase ID token. Protected account, subscription, and device-session operations are then sent to the existing Vercel API with that token in the Authorization Bearer header; Vercel verifies it with Firebase Admin before accessing protected Firestore records. The native migration must preserve this same Firebase project, user identity, email-verification requirement, and Vercel trust boundary. It must not add direct Firestore reads/writes from the Android app or invent a separate account system.

### Exact sign-in and account lifecycle to preserve

The existing `mainv` account module uses Firebase Auth client SDK methods, not Vercel endpoints, for identity operations:

- Email registration: `createUserWithEmailAndPassword` followed by `sendEmailVerification`. Registration must not grant Premium before the email is verified.
- Email login: `signInWithEmailAndPassword` followed by `reload(user)` so the current `emailVerified` value is refreshed before account/entitlement UI is updated.
- Google login: `GoogleAuthProvider` with popup sign-in, falling back to redirect for popup-blocked or unsupported browser environments; complete the return with `getRedirectResult` and reload the returned user.
- Account recovery: `sendPasswordResetEmail`; verification resend: `sendEmailVerification` for the signed-in user.
- `onAuthStateChanged` is the lifecycle source for signed-in/signed-out UI, Premium status refresh, Inbox gating, and device-session claim/release.
- For protected API calls, obtain the current user's Firebase ID token using `getIdToken()` and send it as `Authorization: Bearer <token>`. Vercel validates the token using Firebase Admin.
- The current web client refreshes subscription status after auth changes, on focus/visibility return, and on a 15-second interval while signed in. The native implementation must not accidentally multiply these calls (for example, one request per tab or list row). The status endpoint can create the 3-day trial on the first verified check, so it must be invoked only by the account/entitlement lifecycle, not by catalog rendering.

### Native authentication prerequisites and current blocker

The current native Preview branch does not yet include a Firebase Authentication Android dependency or a native sign-in implementation. The repository's existing web client contains the Firebase web app configuration and Google provider flow, but the native source currently has no Android Firebase app registration file or Google OAuth client ID. Do not guess an OAuth client ID, use an unrelated client, or silently substitute a browser sign-in that changes the intended native experience. Before implementing native Google sign-in, the correct OAuth client configuration for this Firebase project must be confirmed. Email/password auth can be designed against the same Firebase project, but must still be integrated with the existing Vercel token-protected status/session APIs and tested only against an approved Preview environment.


- Preserve the existing Firebase identity and verified-email rules. Native UI must not invent a new account system or bypass email verification.
- Protected Vercel API requests must use the existing verified Firebase identity token in the Authorization Bearer header, as required by the server API.
- `GET /api/subscription/status` reads entitlement and trial-profile records. A first verified status check can create the 3-day trial profile. Never call it on every screen render, channel-row bind, or navigation event.
- Premium access must fail closed if the existing API cannot confirm the required entitlement. Never infer Premium access from a locally stored flag.
- Do not use Firebase Android SDK configuration as a shortcut to direct Firestore access. A native identity-token acquisition design must be reviewed against the existing sign-in flow before implementation.

## Existing one-device session behavior

Verified in `mainv/api/session/active.js` and `mainv/api/_lib/deviceSession.js`:

- Use `POST /api/session/active` with a verified Firebase ID token and `claim`, `check`, or `release`.
- The server stores a SHA-256 hash of a random 256-bit session ID in `activeUserSessions/{uid}`.
- A second device must receive a confirmation decision before replacing the existing session.
- The active device checks every 15 seconds and on return to foreground.
- Release only the session owned by the signing-out device.
- Keep heartbeat work foreground-aware; do not add background polling that changes quota or session behavior.

## Native technology boundary

- AndroidX Media3/ExoPlayer and MediaSession may replace the old playback implementation.
- Media3 must not redefine channel ordering, IDs, Premium classification, trial rules, session ownership, or account state.
- Preserve existing channel metadata identifiers, primary/backup source order, Radio background behavior, TV foreground behavior, favorites semantics, and user-facing playback states.
- Do not silently drop HTTP-only sources or change the app-wide cleartext policy. Native ExoPlayer must be tested against the actual stream schemes; where Android network security blocks an HTTP source, report it and design a safe, channel-specific compatibility solution only after source review. Do not globally enable cleartext traffic as a shortcut.
- Rebuild the existing navigation, Inbox, backgrounds, settings, account, and other user-facing features in native UI before switching the launcher. The current native shell/catalog/player are foundation code only, not feature parity.

## Acceptance gates before launcher cutover

1. Source-by-source behavior map against `mainv` is complete.
2. Native catalog consumes the same Vercel API payload and preserves the full public metadata/settings contract.
3. Login, Google sign-in, email verification, Premium/trial, and one-device session flows pass Preview-safe tests without touching Production data.
4. TV and Radio playback pass physical-device tests, including primary/backup failover, lifecycle transitions, audio focus, and long-run stability.
5. Inbox, background controls, settings, and every existing navigation destination have parity.
6. Firebase/Firestore quota behavior is measured and no unnecessary API calls are introduced.
7. A rollback-ready Preview build passes regression checks. Production remains untouched until the user explicitly approves a separate release step.

## Current known gap

The current branch has a native shell, local catalog screens, and a shared Media3 playback foundation. The native shell is not the launcher; the catalog still uses bundled data in its current UI path; account/auth, Premium/session, Inbox, backgrounds, and settings are not yet migrated or verified. No device-level playback acceptance has been completed.


## Full legacy-feature parity and additional user requirements

The migration is not complete if any existing user-visible feature, setting, entitlement rule, playback behavior, data field, or navigation destination is missing or behaves differently without explicit user approval. The current `mainv` app remains the behavioral source of truth. New native capabilities below are additive; they do not replace existing features.

### System media controls (not message notifications)

- Provide one coherent Android media session for the active TV or Radio item, backed by the shared Media3 playback service/controller.
- Show the active channel/station artwork or logo and its title in the Android notification shade media card and on the lock screen where the OS/device permits.
- Expose Previous, Play/Pause, and Next actions. Actions must control the same active Media3 queue and preserve the existing TV/Radio ordering and source-fallback semantics.
- Update artwork, title, and available actions correctly when switching between TV and Radio or changing items. Do not create duplicate media notifications or competing player sessions.
- Keep the session and notification lifecycle correct across foreground/background transitions, audio focus changes, process recreation, and user dismissal where supported.
- This requirement is specifically system media playback UI. It is not a request to add or redesign message-push notifications. Lock-screen visibility is also subject to Android version, device policy, and the user's lock-screen privacy settings.

### Welcome / launch experience

- Add a branded, polished JON Stream welcome/launch screen shown for approximately two seconds on app launch.
- Use the approved official JON MEDIA SERVICE/JON Stream brand assets faithfully; do not redraw or substitute the official logo.
- Keep startup lightweight, avoid delaying initialization unnecessarily, and prevent visible launch jank. Respect Android splash-screen platform requirements and accessibility/reduced-motion behavior.

### Inbox in-app navigation

- Opening JON Inbox must not launch Chrome or another external browser.
- Keep Inbox inside the JON Stream app experience using an appropriate in-app native/web container, with correct Back handling to return to the JON Stream screen that opened it.
- Preserve the existing Inbox service/backend, authentication and Premium gating, chat history, media, voice/video calls, and other current Inbox behavior. Do not create a replacement backend or lose existing data.

### Picture-in-Picture

- Evaluate and implement Android Picture-in-Picture for supported playback scenarios with professional sizing, aspect ratio, resize/move behavior as allowed by Android, and reliable return-to-app behavior.
- PiP controls must operate the same active Media3 session. Validate TV and Radio behavior separately; do not assume both should behave identically.
- Handle unsupported devices/OS versions gracefully and test lifecycle, orientation, and playback continuity on physical devices.

### Google Play distribution and updates

- Prepare the Mobile app for current Google Play requirements: target SDK, permissions, privacy policy and Data Safety declarations, content/rating declarations, app signing/AAB, and policy-compliant media/background behavior.
- Define safe versionCode/versionName progression and a repeatable release/update process. Preserve user data, preferences, and account state across upgrades; test upgrade paths from the currently distributed Mobile APK.
- Do not change signing credentials, publish, or replace existing APKs as part of Preview work. Store submission/release requires separate explicit approval.

### Required parity inventory and release gate

- Create and maintain a source-by-source inventory of every existing `mainv` screen, control, setting, account/subscription rule, TV/Radio behavior, Inbox behavior, advertising behavior, error/offline state, and device integration. Each item must be marked implemented, tested, or explicitly blocked with evidence.
- The previously discussed categories (Home/navigation, TV, Radio, player/quality/track/fit/remote controls, favorites/search/filters, account/auth, Premium/trial/payments, device session, Inbox, backgrounds, settings, ads, diagnostics, offline/error states, and platform integrations) are examples, not a complete substitute for auditing the entire current `mainv` source.
- No launcher cutover, production release, or claim of 100% parity until the complete inventory is reviewed against `mainv`, all features are implemented, and acceptance tests pass on representative physical Android devices.
- Continue to work only on `preview/mobile-full-native-rebuild`; keep the existing WebView Mobile app as rollback. Do not touch `mainv`, Production, Firebase configuration/data, Vercel environment variables, existing APKs, or Android TV. Do not call live Firebase/Vercel endpoints for source/build checks or consume Firestore quota merely to render UI.

## Current status of these additional requirements

The requirements in this section are acceptance criteria, not a statement that they have already been implemented. In particular, the native media notification/lock-screen UI, two-second welcome experience, in-app Inbox navigation, PiP, Play Store readiness, and full legacy-feature inventory remain to be implemented and verified unless a later code/test record explicitly proves otherwise.


## Initial implementation audit findings (Preview source review)

The following are source-code observations, not device-test results:

- `NativePlaybackService` currently creates a Media3 `MediaSession` and ExoPlayer, but its service code does not set channel/station artwork or a custom media-notification provider. Its player-error listener advances to the next playlist item. This is a foundation, not proof that the requested polished lock-screen media card is complete.
- `NativeMediaPlayerActivity` attaches title and artist metadata to its playlist items, but the inspected item builder does not attach channel/station artwork. Previous/Next, lock-screen presentation, and queue semantics still require explicit implementation and end-to-end verification.
- `RadioPlaybackService` remains a separate MediaSessionService used by the existing WebView bridge. The shared native TV/Radio service is not yet a verified single-session replacement for both old playback paths. Avoid starting competing sessions during migration.
- `NativeAppShellActivity` still renders placeholder status cards for TV, Radio, Inbox, and Account. Its Inbox card explicitly says sign-in integration is pending; this is not the finished Inbox experience and does not yet demonstrate in-app Back navigation.
- The Mobile manifest registers the native playback service and PiP capability on MainActivity, but registration alone does not establish working PiP or lock-screen controls. Device tests and explicit media-session metadata/actions are still required.
- The existing Mobile launcher remains `MainActivity`/WebView; keep it as rollback until the complete native parity gate passes.

These findings reinforce the release gate: do not describe the native app as complete, switch the launcher, or release an APK until each item is implemented and physically tested.


## Mainv Mobile asset inventory — source audit, 2026-12-02

Audited the complete `mainv/android/app/src/main/assets/index.html` source file (345,604 characters). This is a source inventory only; it is not runtime or physical-device verification.

- The file contains 144 HTML element IDs and approximately 167 named JavaScript function declarations/arrow-function bindings. These counts are useful inventory baselines, not a claim that every item is a user-facing feature.
- TV catalog and navigation: TV list rendering, search, All/Ethiopia/country filters, favorites, saved ordering/reordering, numeric remote/channel selection, previous/next, temporary stream failure handling, and channel-lock/parental PIN checks.
- TV playback: HLS configuration, source normalization/gateway selection, primary/backup source construction, retry/recovery/reconnect, Auto and manual quality, latency/data modes, audio tracks, subtitles, speed, volume/mute, fullscreen, Fit/Crop/Stretch, PiP, playback clock/live state, and connection/buffer/bitrate/latency/network/reconnect diagnostics.
- Radio: station selection, search, favorites, play/pause/stop/reconnect, volume/mute, latency mode, recovery/retry, network-change recovery, buffer/connection/health diagnostics, and Media Session metadata update.
- Shared experience: radio/TV mode switch, theme toggle, Ethiopia/Gregorian clock/date display, volume persistence, notification/update panel, live-update and advertisement rendering, ad media URL resolution, ad close/countdown/visibility behavior.
- Advanced TV controls: My List, Recently Watched, feature panel, 10-second seek back/forward, subtitles, audio tracks, Amharic/English language control, parental PIN and channel locks, Network Saver, and TV remote/keyboard navigation.
- Observed persisted keys include `jonRadioFavorites`, `jonTVFavorites`, `jonVolume`, `jonMode`, `jonTheme`, diagnostic visibility keys, `jonDataSaver`, and advanced-feature keys `jonStreamMyList`, `jonStreamRecentlyWatched`, `jonStreamLang`, `jonStreamParentalPin`.

### Inventory limitations and required follow-up

- This Android asset does not contain an Inbox implementation or an explicit Inbox entry. Inbox must be audited from the actual existing Inbox app/project and its current in-app entry path; it must not be assumed absent from the overall product.
- Premium/account identity is not fully represented by this HTML asset. The separate Firebase Auth and Vercel subscription/session APIs remain authoritative and require a dedicated source audit and Preview-safe native design.
- Background image preference controls are not established by this asset inventory. Audit the actual current mainv background implementation separately before porting it.
- Push/message notifications and Android system media-session controls are distinct requirements. The asset's update/notification panel does not prove either native system behavior.
- Native parity work must map every discovered control, persisted key, and behavior to a native implementation and test case. Any intentional difference requires explicit user approval; no feature may be dropped by inference.


## Native media-session source audit — 2026-12-02

Reviewed the current Preview implementations of `NativePlaybackService`, `NativeMediaPlayerActivity`, and `NativeChannelCatalogActivity`.

- `NativePlaybackService` owns one ExoPlayer and one Media3 MediaSession. This is the intended shared native playback owner, but it has not yet replaced the old WebView/Radio playback paths.
- `NativeMediaPlayerActivity` previously attached title and artist metadata only; it did not attach the selected channel/station logo. The Preview implementation now attaches the selected HTTPS logo as `MediaMetadata.artworkUri` for the active media item. This is a source-level improvement only; notification artwork rendering and lock-screen behavior still require Android device verification.
- The current TV launch payload contains the selected channel's primary source followed by its backup sources. Those sources are submitted as separate MediaItems in one playlist. Therefore, the default MediaSession Previous/Next actions would navigate backup URLs, not the previous/next TV channels. This is not acceptable as the final system media-control behavior.
- The correct next/previous implementation requires a channel/station queue model that keeps each logical channel as one queue item and performs primary/backup failover within that item. TV and Radio queue semantics must remain distinct where required, while sharing one active player/session. Do not expose misleading Previous/Next controls until this queue model exists.
- The service currently relies on Media3's default session notification behavior. There is no completed custom notification artwork provider or verified notification/lock-screen test evidence yet.
- Existing Radio playback still has its legacy separate service/path. Keep it untouched until a controlled Preview migration proves one-session ownership and background audio parity; do not allow two sessions to compete.

Acceptance tests still required on physical Android devices:
1. Start a TV channel and confirm the media card and lock screen show that channel's title and logo.
2. Use system Play/Pause and verify they control the same active player.
3. Use system Previous/Next and verify they change logical channels/stations in the correct order, never backup URLs.
4. Switch TV to Radio and back; verify metadata/artwork update and only one intended session is active.
5. Lock/unlock, background/foreground, interrupt audio focus, and test service recreation without duplicate notifications or playback.


## Logical channel queue implementation — Preview source update, 2026-12-02

Implemented on the isolated Preview branch:
- The native catalog now builds one queue entry per eligible free logical TV channel or Radio station. Premium entries remain fail-closed until native identity and entitlement checks are connected.
- A TV queue entry contains its primary HTTPS source and an ordered list of HTTPS backups as metadata. Radio entries remain one station per queue item and do not gain inferred backup behavior.
- The MediaSession playlist now represents logical channels/stations, not individual backup URLs. System Previous/Next therefore traverse the queue of channels/stations instead of backup streams.
- On a playback error, the shared Media3 service tries the next HTTPS backup attached to the current logical item. It retains the same queue index and title/artwork metadata. If all backups fail, it leaves the failed channel selected instead of silently skipping to another channel.
- The player screen title updates when the active queue item changes.
- Channel/station HTTPS artwork continues to be attached to MediaMetadata for system media presentation.

Source-level checks still required:
- Confirm the exact Media3 1.9.4 APIs compile in CI.
- Test Previous/Next, backup failover, title/artwork transitions, and Play/Pause from Android notification shade and lock screen on physical devices.
- Test queue ordering against the existing Web player's channel/station order, including search/filter/favorites expectations.
- Verify that no competing legacy Radio session is active during native playback.
- Validate interruption, reconnect, foreground/background, and service recreation behavior.

This change does not activate the native launcher, alter Production or `mainv`, make Firebase/Vercel requests, or change the Android TV flavor. It is not yet approved as a user-facing APK.


- Follow-up parity correction: the queue is now built from the same visible list used by the native catalog, so search, country selection, and Favorites filtering determine Previous/Next order. Premium rows remain excluded and fail-closed until native entitlement checks are implemented; exact legacy locked-channel navigation still needs to be restored with verified entitlement state.


## Detailed mainv source-symbol baseline — 2026-12-02

This appendix records a reproducible source inventory from the complete `mainv/android/app/src/main/assets/index.html` file at commit `5e6ef480368aaf34efe229b8b3ed2f26d60665cd` (345,604 characters). It is an inventory baseline, not proof of native parity or runtime behavior. The scan found 142 valid HTML IDs and 152 named `function` declarations. Each item must be mapped to a native screen/control, its state/persistence contract, and a Preview test before parity can be claimed.

### HTML element ID inventory

`jonGithubMediaFix`, `jonLandscapeReadMoreFix`, `jonLandscapeReadMoreFinalFix`, `jonProfessionalMediaCSS`, `jonRadioLogoCSS`, `jonTVFavoriteRestoreCSS`, `jonTVFavoriteEthiopiaCSS`, `jonTVFavoriteRestoreStyle`, `jonTVFavoriteExactPlacement`, `jonTVDisplayShortcutCSS`, `jonAdFullImageNoBlackBarsFix`, `jonTvPlayerFitControls`, `clock`, `themeBtn`, `ethiopiaTime`, `ethiopiaDate`, `utcTime`, `utcDate`, `radioModeBtn`, `tvModeBtn`, `nowPlaying`, `radioPlayer`, `volumeIcon`, `volume`, `muteBtn`, `radioMoreBtn`, `radioMoreControls`, `radioStatus`, `radioLatencyMode`, `radioDiagnosticsToggle`, `radioDiagnostics`, `radioDiagConnection`, `radioDiagBuffer`, `radioDiagNetwork`, `radioDiagReconnects`, `radioDiagHealth`, `radioDiagStream`, `radioDiagStartup`, `radioDiagBufferEvents`, `radioDiagBufferTime`, `search`, `favoriteStations`, `stations`, `timerDisplay`, `tvSearch`, `allFilter`, `ethFilter`, `jonTVFavControl`, `jonTVFavoriteIcon`, `jonTVFavoriteCount`, `jonTVFavoritePanel`, `jonTVFavoriteClose`, `jonTVFavoriteItems`, `countryFilter`, `tvPlayerBox`, `tvPlayerTitle`, `tvVideoFrame`, `tvPlayer`, `tvFullscreenOverlay`, `tvFullscreenChannelLogo`, `tvFullscreenChannelName`, `tvLivePill`, `tvPlaybackClock`, `tvFullscreenPlay`, `tvFullscreenMute`, `tvFullscreenQuality`, `tvFullscreenFit`, `tvFullscreenExit`, `videoQuality`, `tvMoreBtn`, `tvMoreControls`, `tvAudioTrackSelect`, `tvSubtitleSelect`, `advancedMediaPlayer`, `tvPlayPauseBtn`, `tvVolume`, `tvSpeed`, `tvConnectionStatus`, `tvLatencyMode`, `tvQualitySelect`, `tvFitSelect`, `tvDiagnosticsToggle`, `tvDiagnostics`, `diagConnection`, `diagBuffer`, `diagBitrate`, `diagLatency`, `diagNetwork`, `diagReconnects`, `diagSource`, `diagHealth`, `diagStartup`, `diagBufferEvents`, `diagBufferTime`, `tvStatus`, `tvChannels`, `jonTVSavedMessage`, `jonLiveUpdates`, `jonNotificationBell`, `jonNotificationPanel`, `jonAdScrollClearanceFix`, `jonAdDesc`, `jon-advanced-features-css`, `jonAdvancedBar`, `jonAdvancedSearch`, `jonMyListBtn`, `jonRecentBtn`, `jonFeaturesBtn`, `jonParentalModal`, `jonParentalClose`, `jonParentalStatus`, `jonParentalForm`, `jonFeaturePanel`, `jonCloseFeatures`, `jonBack10`, `jonForward10`, `jonPip`, `jonCast`, `jonSubtitles`, `jonAudioTracks`, `jonLanguage`, `jonParental`, `jonDataSaver`, `jonTvRemote`, `jon-advanced-features-js`, `jonPinInput`, `jonSavePin`, `jonParentalCancel`, `jonToggleLock`, `jonResetPin`, `jonChannelLockStyle`, `jonProfessionalMediaJS`, `jonTVFavoriteRestoreJS`, `jonTVDisplayShortcut`, `jonTVRemoteDisplay`, `jonTVRemoteNumber`, `jonTVDisplayShortcutJS`, `jonGatewayFirebaseBridge`, `jonTvRemoteArrowNavigationCSS`, `jonTvRemoteArrowNavigationJS`, `jonStreamCompatibilityPatch`, `jonTvPlaybackClockAndFit`

### Named JavaScript function inventory

#### Radio

`selectStation`, `pauseRadio`, `stopRadio`, `reconnectRadio`, `resetRadioPerformance`, `updateRadioPerformance`, `radioDiag`, `radioNetworkInfo`, `radioBufferHealth`, `updateRadioDiagnostics`, `setRadioAdvancedStatus`, `clearRadioAdvancedTimers`, `startRadioAdvancedMonitoring`, `getRadioRetryDelay`, `recoverRadioAdvanced`, `setRadioAdvancedMode`, `resetRadioAdvancedRecovery`, `recoverRadioOnNetworkChange`, `changeVolume`, `toggleMute`, `toggleFavorite`, `renderFavorites`, `getRadioList`, `renderStations`, `searchStations`, `startTimer`, `updateTimer`, `cancelTimer`, `toggleTVFavorite`, `stopTVTimers`, `toggleTVMute`, `setTVVolume`, `updateRadioMediaSession`

#### TV catalog and parental controls

`updateClock`, `getSavedTVOrder`, `saveTVOrder`, `reapplySavedTVOrder`, `persistTVOrderBeforeExit`, `applySavedTVOrder`, `showTVSavedMessage`, `moveTVChannelToNumber`, `promptMoveTVChannel`, `updateTVRemoteDisplay`, `loadTV`, `parseM3U`, `loadTVPlaylistFromURL`, `buildCountryFilter`, `setTVFilter`, `searchTVChannels`, `removeFailedTVChannel`, `toggleTVFavorite`, `getJonChannelLocks`, `saveJonChannelLocks`, `jonChannelLockId`, `isJonChannelLocked`, `getJonParentalPin`, `ensureJonParentalPin`, `verifyJonParentalPin`, `jonAllowsChannel`, `toggleJonChannelLock`, `renderTV`, `setTVHealthIcon`, `scheduleTVHealthCheck`, `runNextTVHealthChecks`, `checkTVStreamHealth`, `resetTVPerformance`, `updateTVPerformance`, `tvStatus`, `tvNeedTapToPlay`, `updateCurrentTVHealthFromPlayer`, `tvDiag`, `getTVNetwork`, `updateTVDiagnostics`, `stopTVTimers`, `destroyTVEngine`, `cleanupPreviousTV`, `buildTVSources`, `startTVDiagnostics`, `jonGatewayForChannel`, `playTVStream`, `recoverTVStream`, `reconnectTV`, `setTVConnected`, `nextTV`, `previousTV`, `toggleTVMute`, `stopTV`, `fullscreenTV`, `toggleTVPlay`, `reloadTVStream`, `setTVVolume`, `setTVSpeed`, `pictureInPictureTV`, `setTVLatencyMode`, `populateTVQualitySelect`, `setTVManualQuality`, `applyTVQuality`, `lowerTVAutoQualityOnBuffer`, `scheduleTVAutoQualityRestore`, `seekTV`, `refreshTVExtraTracks`, `setTVAudioTrack`, `setTVSubtitle`, `closeParentalModal`, `renderParentalPanel`, `parentalAllowsTV`, `inTVMode`, `syncChannelName`

#### Playback and media

`playCurrent`, `pauseRadio`, `stopRadio`, `reconnectRadio`, `recoverRadioAdvanced`, `resetRadioAdvancedRecovery`, `recoverRadioOnNetworkChange`, `updateTVRemoteDisplay`, `loadTVPlaylistFromURL`, `checkTVStreamHealth`, `tvNeedTapToPlay`, `updateCurrentTVHealthFromPlayer`, `stopTVTimers`, `buildTVSources`, `jonNormalizeStreamUrl`, `jonStreamKind`, `jonGatewayForChannel`, `playTVStream`, `recoverTVStream`, `reconnectTV`, `stopTV`, `fullscreenTV`, `updateQuality`, `toggleTVPlay`, `reloadTVStream`, `setTVSpeed`, `populateTVQualitySelect`, `setTVManualQuality`, `applyTVQuality`, `lowerTVAutoQualityOnBuffer`, `scheduleTVAutoQualityRestore`, `seekTV`, `setTVAudioTrack`, `setTVSubtitle`, `seek`, `goDisplay`, `fullscreenFrame`, `pause`, `syncFullscreenControls`, `updateFullscreenMode`

#### Home, settings and presentation

`loadPublicAppData`, `pauseRadio`, `stopRadio`, `reconnectRadio`, `resetRadioPerformance`, `updateRadioPerformance`, `radioDiag`, `radioNetworkInfo`, `radioBufferHealth`, `updateRadioDiagnostics`, `setRadioAdvancedStatus`, `clearRadioAdvancedTimers`, `startRadioAdvancedMonitoring`, `getRadioRetryDelay`, `recoverRadioAdvanced`, `setRadioAdvancedMode`, `resetRadioAdvancedRecovery`, `recoverRadioOnNetworkChange`, `renderFavorites`, `getRadioList`, `renderStations`, `searchStations`, `updateTimer`, `gregorianToEthiopian`, `updateClock`, `setMode`, `toggleTheme`, `getSavedTVOrder`, `saveTVOrder`, `reapplySavedTVOrder`, `persistTVOrderBeforeExit`, `applySavedTVOrder`, `showTVSavedMessage`, `updateTVRemoteDisplay`, `loadTV`, `loadTVPlaylistFromURL`, `searchTVChannels`, `renderTV`, `updateTVPerformance`, `updateCurrentTVHealthFromPlayer`, `updateTVDiagnostics`, `startTVDiagnostics`, `updateQuality`, `reloadTVStream`, `setTVLatencyMode`, `updateRadioMediaSession`, `toggleDiagnostics`, `restoreDiagnosticsVisibility`, `isAdVisible`, `activeAd`, `hideAdFor15Seconds`, `resolveMediaValue`, `resolveAndRenderAds`, `renderAds`, `renderNotifications`, `syncFirebaseData`, `renderParentalPanel`, `render`, `inTVMode`, `updateFullscreenMode`

#### Other named functions

`configureHLS`, `toggleMoreControls`, `escapeHTML`, `sync`, `safe`, `collectText`, `ok`, `setList`, `show`, `showShortcut`, `hideShortcut`, `attach`, `vis`, `all`, `set`, `cur`, `score`, `move`, `seed`, `start`, `setLiveState`, `reset`, `showOverlay`

### Required next audit steps

- Trace every listed function to its event binding, callers, data inputs, and persisted state; function names alone do not fully define feature behavior.
- Inspect all dynamically generated controls and event listeners, not only static HTML IDs.
- Compare each control's exact enabled/disabled, empty, error, offline, Premium-locked, and navigation behavior with the native implementation.
- Audit the separate Inbox project/entry route, background-image implementation, account/subscription/payment APIs, and native/Android integrations because they are not fully represented by this single HTML asset.
- Maintain a row-by-row parity matrix with status `not started`, `implemented`, `source checked`, `Preview tested`, or `physical-device tested`. Do not mark a feature complete based only on source presence.
- This appendix does not authorize changes to `mainv`, Production, Firebase data/configuration, Vercel environment variables, Android TV, or distributed APKs.


## Mainv UI, persistence, integration and interaction inventory — 2026-12-02

Source: `android/app/src/main/assets/index.html`, immutable audit reference `5e6ef480368aaf34efe229b8b3ed2f26d60665cd`. This scan supplements the static ID/function baseline above. It is evidence of source-level controls and integration hooks, not proof that every dynamic state or external service has been fully traced. All entries below require detailed behavior mapping and tests.

### User-visible controls and feature labels found in source

- 🌙
- 📻 RADIO
- 📺 TV
- ▶ LISTEN LIVE
- 🔊
- ▶ PLAY
- ⏸ PAUSE
- ⏹ STOP
- ⋯ MORE
- 🔊 MUTE
- ⏱️ SLEEP 30 MIN
- ⏹️ CANCEL TIMER
- 📊 DIAGNOSTICS
- ⚡ Mode Balanced
- Low-Latency
- Low-Data
- 📊 Hide Live Diagnostics
- 15 MIN
- 30 MIN
- 45 MIN
- 60 MIN
- 90 MIN
- 120 MIN
- CANCEL
- 🌍 ALL
- 🇪🇹 ETHIOPIA
- ❤️ Favorites 0
- ✕
- 🌍 All Countries
- ▶ Play
- 🔊 Sound
- Quality Auto
- Fit Fit
- Crop
- Stretch
- PiP
- ⛶ Exit
- ⏮ PREVIOUS
- NEXT ⏭
- ⛶ FULLSCREEN
- ⏪ 10 SEC
- 10 SEC ⏩
- 🪟 PiP
- 🔊 Audio Default
- 💬 Subtitles Off
- 🔄 RELOAD
- 🖼️ PiP
- ⚡ 1x
- 1.25x
- 1.5x
- 2x
- 🎚️ Quality Auto
- 🖼️ Fit Fit
- ▶
- ★
- ${fav?"★":"☆"}
- ${isJonChannelLocked(channel)?"🔒":"🔓"}
- ↕ MOVE
- Auto
- Default
- Off
- 🔔
- Read More
- ×
- ❤️ My List
- 🕘 Recently Watched
- ⚙️ More
- ⏪ 10 sec Back
- ⏩ 10 sec Forward
- 🪟 Picture-in-Picture
- 📡 Cast / Share Screen
- 💬 Subtitles (SRT/WebVTT)
- 🔊 Audio Tracks
- 🌐 Amharic / English
- 👨‍👩‍👧 Parental Control / PIN
- 📶 Network Saver
- 🎮 TV Remote / Keyboard
- Create PIN
- Cancel
- '+(locked?'Unlock TV':'Lock TV')+'
- Change PIN
- 📺 DISPLAY

### Explicit browser persistence keys found

- `jonRadioFavorites`
- `jonVolume`
- `jonMode`
- `jonTheme`
- `jonTVFavorites`
- `jonDiagnostics_`
- `jonDataSaver`

These keys must be mapped to native persistence with migration/compatibility decisions. Do not silently reset user preferences or favorites during upgrade.

### Explicit API route strings found in this HTML asset

- `/api/public/app-data`

This is not a complete backend inventory: other endpoints may be assembled dynamically, called from separate modules, or implemented in the Inbox project. Trace network calls and server contracts separately before native integration. In particular, preserve Firebase identity and protected Vercel API boundaries; do not make quota-consuming live calls for tests.

### Browser/device lifecycle and input events observed

- `focus`
- `online`
- `visibilitychange`
- `playing`
- `waiting`
- `error`
- `stalled`
- `progress`
- `change`
- `offline`
- `input`
- `beforeunload`
- `pagehide`
- `keydown`
- `loadedmetadata`
- `play`
- `pause`
- `DOMContentLoaded`
- `resize`
- `orientationchange`
- `click`
- `scroll`
- `touchstart`
- `wheel`
- `jon-firebase-data`
- `keyup`
- `focusin`
- `pointermove`
- `fullscreenchange`
- `webkitfullscreenchange`
- `volumechange`
- `jon-tv-quality-updated`
- `ended`
- `emptied`

Native equivalents must be explicitly mapped for foreground/background, network online/offline, playback buffering/error/recovery, orientation/fullscreen, keyboard/remote navigation, volume/audio focus, and page/app exit lifecycle.

### Feature areas that are now explicit parity gates

- Radio: station selection, live playback, play/pause/stop, mute/volume, favorites, sleep timer presets and cancellation, mode selection (Balanced/Low-Latency/Low-Data), diagnostics visibility and live diagnostics.
- TV catalogue: All/Ethiopia/country filters, search and favorites, channel count, My List, Recently Watched, move/reorder, channel lock/unlock and PIN creation/change, Premium gating, source selection and backup failover.
- TV playback: play/pause, mute/sound, quality selection, fit/crop/stretch display modes, fullscreen, PiP, Previous/Next, 10-second seek, reload/recovery, audio tracks, subtitles including SRT/WebVTT, playback speed, stream health, remote/keyboard/spatial navigation, and Cast/Share Screen behavior.
- Global experience: theme, mode, display/background controls, notifications, advertisements and countdowns, logo/branding, Home/featured sections, Amharic/English language behavior, Network Saver, parental controls, and orientation/device integration.
- External integrations: HLS.js, MPEG-TS.js, DASH.js, public app-data refresh events, and separately implemented account/subscription/session/Inbox/payment services.

### Acceptance rule

No item is considered complete because its label, button, class, or function exists. For each feature, document: (1) original trigger and UI, (2) state and persistence, (3) data/backend contract, (4) entitlement/role rules, (5) loading/empty/error/offline behavior, (6) navigation/back behavior, (7) accessibility and remote/keyboard support, (8) native implementation file, (9) automated/source test, (10) Preview test, and (11) physical-device test. Keep the migration blocked from launcher cutover until all applicable rows are verified. Preserve all existing features; do not redesign or remove a feature merely because the native implementation is inconvenient.


## Native Preview source-to-source audit — 2026-12-02

This audit reads the actual Mobile flavor source files on `preview/mobile-full-native-rebuild`. It is a source inspection only; it does not establish a successful build, runtime behavior, or physical-device acceptance.

### Confirmed source locations

- Mobile launcher remains `android/app/src/mobile/java/com/jonstream/app/MainActivity.java`, a WebView host that loads the packaged legacy `index.html`.
- The native shell is `android/app/src/mobile/java/com/jonstream/app/NativeAppShellActivity.java`.
- The native catalog is `android/app/src/mobile/java/com/jonstream/app/NativeChannelCatalogActivity.java`.
- The shared Media3 player UI/service are `NativeMediaPlayerActivity.java` and `NativePlaybackService.java` in the same Mobile source directory.
- The Mobile manifest overlay is `android/app/src/mobile/AndroidManifest.xml`; the shared manifest remains `android/app/src/main/AndroidManifest.xml`.

### Parity findings and status

| Feature area | Source evidence | Current status |
|---|---|---|
| Launcher / migration safety | Main manifest and Mobile manifest still declare `.MainActivity` as launcher; Native shell is non-exported and explicitly described as not the launcher | Existing WebView remains active; native cutover not started |
| Home / brand | Native shell renders a text-only JON STREAM header and generic gradient hero; it does not yet render the exact official JON MEDIA SERVICE logo asset or reproduce the full legacy Home | Partial placeholder; brand parity not met |
| TV / Radio catalog | Native catalog reads only `native-tv-channels.json` and `native-radio-stations.json`; it does not call `NativeCatalogRepository.loadMerged()` | Local bundled fallback only; Admin/Firebase catalog sync not integrated |
| Search / filters / favorites | Native catalog has text search, TV country spinner, Favorites toggle, and SharedPreferences favorites | Source implemented for local list; not Preview/runtime tested; persistence parity and remote updates unverified |
| Premium / account / Inbox | Native shell displays status cards saying auth/Premium and Inbox sign-in integration are pending; catalog currently fails closed for Premium rows | Not implemented; no access granted by local flags |
| Native shared playback | Native Media3 service has a shared ExoPlayer/MediaSession; player activity sets a logical queue and displays Play/Pause and Stop | Source foundation present; not yet proven to be used by native shell navigation or device |
| Media notification / lock screen | NativePlaybackService registers MediaSessionService and MediaMetadata title/artist/artwork URI; queue items include artwork URI when supplied | Source foundation present; Previous/Next notification, artwork fetch, permission behavior and lock-screen rendering require device verification |
| TV vs Radio session model | A separate legacy-compatible RadioPlaybackService is also declared and invoked by MainActivity's JS bridge; NativePlaybackService is a second, separate session implementation | Two service paths exist; do not claim one unified session across the active legacy WebView and new native shell |
| PiP | Existing MainActivity exposes a JavaScript bridge `enterPiP()` for its inline player and Mobile manifest enables PiP on MainActivity | Existing WebView/inline-player path only; native Media3 TV and Radio PiP parity not implemented |
| Inbox navigation | Native shell Inbox tab only shows a secure sign-in placeholder; no in-app Inbox WebView/native integration is present in this shell | Not implemented; no external browser behavior should be added |
| Welcome / splash | No native branded 2-second welcome/splash implementation was found in the inspected shell; shell currently builds directly in `onCreate` | Not implemented / not verified |
| Android TV isolation | Native source files are under Mobile flavor; shared Android TV manifest and TV dependencies were not modified in this audit | Source boundary preserved; no TV build performed |

### Important implementation risks to resolve before expanding the native shell

1. **The current native shell is not yet the full app.** Its Home, Inbox and Account screens are explicit placeholders. TV/Radio launch separate native activities, but the app shell itself is not the launcher.
2. **The new shared Media3 session is not the same as the existing WebView Radio session.** MainActivity still calls `RadioPlaybackService` through the JavaScript bridge, while the native shell/player uses `NativePlaybackService`. A future integration must prevent duplicate media sessions/notifications and preserve current WebView rollback behavior.
3. **The catalog currently shown by NativeChannelCatalogActivity is bundled-only.** Although NativeCatalogRepository contains a guarded Preview-origin client and merge logic, the catalog Activity does not invoke it. No live request was made during this audit.
4. **PiP parity is incomplete.** The legacy MainActivity bridge enters PiP for the inline player, but the separate NativeMediaPlayerActivity does not declare or implement PiP behavior in the inspected source.
5. **Official brand assets must be reused.** The shell's text/gradient hero is not an acceptable substitute for the supplied official logo and branded assets.
6. **No authentication or Inbox shortcut is acceptable.** Firebase identity, verified-email state, Vercel entitlement/session checks and existing Inbox gating must be integrated before those screens can become functional.

### Acceptance state vocabulary

- `Source inspected`: exact code was read; this is not proof it works.
- `Implemented`: code exists but still needs static/build/runtime checks.
- `Preview tested`: behavior was exercised in the isolated Preview environment.
- `Physical-device tested`: tested on named Android device(s), OS versions and relevant form factors.
- `Blocked`: a dependency, credential, API origin or safety prerequisite prevents implementation/testing.

No feature in this audit is marked Preview-tested or physical-device-tested. No APK build success is asserted.


## Deep audit addendum — 2026-12-03

Audit target: Preview branch `preview/mobile-full-native-rebuild`, HEAD `3b5af36744ef4683cbb21e2b55bb92ef24484121`. This is source inspection and CI evidence only; no production API, Firebase Auth, Firestore, or playback endpoint was called.

### Build evidence

- GitHub Actions run `47051772487`: Security Check = success; Mobile 7.4 Debug APK = success; signed Release build = skipped as expected for Preview.
- Debug APK artifact exists: `JON-Stream-Mobile-Debug-APK`.
- This proves compilation and artifact packaging only. It does not prove app startup, runtime behavior, account flow, playback, or physical-device compatibility.

### Critical Preview isolation issue — runtime tests blocked

The packaged WebView loads `https://appassets.androidplatform.net/assets/index.html` from `MainActivity`. The mobile build task generates this HTML from the repository root `index.html`.

The generated page currently has these fallbacks:
- Public app-data origin: `window.JON_PUBLIC_DATA_API_ORIGIN || (location.hostname.endsWith(".vercel.app") ? location.origin : "https://jon-stream.vercel.app")`. No Preview origin injection was found in `MainActivity` or the mobile Gradle generation task. On the appassets host, this resolves to Production.
- Device-session origin: `window.JON_SESSION_API_BASE || (location.hostname.endsWith(".vercel.app") ? location.origin : "https://jon-stream.vercel.app")`. It likewise resolves to Production when unset.
- Subscription status is hardcoded to `https://jon-stream.vercel.app/api/subscription/status`.
- The page's Firebase Auth module still initializes the existing `jon-stream` Firebase project.

The Production `GET /api/subscription/status` handler can write `trialStartedAt` / `trialEndsAt` for a verified user whose trial has not started. Therefore, signing into a Preview APK with a real account can mutate Production Firestore and start a real trial. The public app-data endpoint is also a live Production read.

**Gate:** Do not launch the Preview APK for account/API runtime tests, and do not sign in with a real account, until all app-data, subscription, session, diagnostics and other backend routes are explicitly routed to an approved Preview deployment or are safely disabled in Preview. No such live tests were performed during this audit.

### Native identity and backend integration

- No Android Firebase Auth SDK dependency, Google Sign-In SDK dependency, `google-services.json`, or Android Firebase app registration config was found in the Preview tree.
- The existing WebView page still contains browser Firebase Auth, email verification, Google popup/redirect, password reset, subscription status and session guard flows. This is the legacy/hybrid path, not Native Auth.
- `NativeVercelApiClient` has no configured origin by default and only accepts an explicit HTTPS Preview hostname. It provides subscription-status and active-device-session methods and local session-ID storage/import helpers.
- No caller was found wiring `NativeVercelApiClient` into `NativeAppShellActivity`, `NativeChannelCatalogActivity`, or a native Firebase identity provider. The session-ID import method is also not yet called by the WebView/native migration bridge.
- `NativeCatalogRepository` has a guarded Preview-only origin and reads `/api/public/app-data`, but `NativeChannelCatalogActivity` currently calls only `loadBundledCatalog()`, not `loadMerged()`.

### Catalog data evidence

The Native shell's packaged JSON assets contain:
- TV: 50 records; all 50 have no ID; 3 sources use HTTP; no backup URL fields are present.
- Radio: 17 records; all 17 have no ID and no country field.
- The three HTTP-only TV entries are MBC 2, MBC 4 and TV5MONDE Africa. Native catalog source filtering skips HTTP and does not weaken the app-wide cleartext policy.

This packaged data is only a local fallback and is not the Admin-managed 287-channel catalog. The current Native catalog Activity does not fetch/merge the Admin-managed public app data.

### Actual APK path versus isolated Native shell

- The current Mobile launcher is still `.MainActivity`, which hosts the legacy JON Stream WebView and injects a Native Media3 inline TV player bridge.
- The WebView root page remains the visible app UI. The Preview root HTML retains the legacy feature code and adds mobile-specific TV/Radio playback bridge logic; this is a hybrid implementation, not a full Native UI migration.
- Supported HTTPS HLS/DASH/TS/MP4/WebM TV sources can use `NativeInlinePlayer`; unsupported sources and certain manual-quality paths fall back to the legacy WebView player.
- Legacy WebView Radio is connected to `RadioPlaybackService`.
- The isolated Native shell/player uses a separate `NativePlaybackService`. These are distinct MediaSession services and must not compete during any future migration.
- The isolated Native shell is not the launcher and is not connected to the existing Firebase identity or Vercel entitlement/session lifecycle.

### Native feature gaps confirmed in source

- Home is a generic native layout, not full visual/behavior parity with the legacy Home; the exact official brand presentation is not yet reproduced.
- Native account, email verification, Google sign-in, Premium/trial and Inbox are not implemented. Premium catalog rows deliberately fail closed.
- Native catalog has search, country filtering and local favorites, but no live Admin catalog binding or demonstrated migration of the legacy `localStorage` favorites/preferences.
- Native Home's Radio More Controls action is a Toast stating advanced radio diagnostics are not wired.
- Native Home does have local theme/mode persistence and a local sleep timer, but these do not establish parity with all legacy settings/timer lifecycle behavior.
- Background/photo controls, settings, ads, notification panel, parental PIN/locks, My List, Recently Watched, channel reorder/remote controls, Cast, full language behavior and Inbox navigation remain unimplemented or unverified in the Native shell.
- The legacy MainActivity inline TV bridge includes fit modes, speed, seek, quality/track selectors and PiP hooks. These capabilities must not be incorrectly counted as implemented in the separate Native shell: `NativeMediaPlayerActivity` does not yet provide equivalent PiP and full legacy control parity.

### Current acceptance state

- Source inspected: the architecture and feature gaps listed above.
- CI build: passed for Preview debug artifact only.
- Preview runtime tested: no.
- Physical-device tested: no.
- Production/mainv/Firebase data/configuration: untouched.
- Firebase/Vercel live API calls: none.
- Launcher cutover and PR merge: not approved; PR remains draft.


## Deep audit addendum — playback and Native shell source review — 2026-12-03

Target branch: `preview/mobile-full-native-rebuild`; reviewed current PR head `bb5e8771a59b0af09289c3857be6c79f6580178d`. This is read-only source inspection. No Production, Firebase, Vercel API, Android TV or APK launcher changes were made.

### Playback findings

1. `NativeMediaPlayerActivity.startRequestedMedia()` rejects every non-HTTPS primary and backup URL. The current packaged catalog has HTTP-only rows (including MBC 2, MBC 4 and TV5MONDE Africa), so these cannot play in the isolated Native player. The code intentionally does not weaken Android's app-wide cleartext policy. A safe per-host transport strategy or approved HTTPS stream source is required before claiming full channel parity.
2. The catalog activity builds a filtered queue, then the player activity independently skips invalid/non-HTTPS queue entries while preserving the original selected index. If any earlier queue row is skipped by the player, the selected index can point to the wrong logical channel. The current catalog builder generally filters source-less entries first, but the second filtering pass makes this a latent index-integrity defect. Fix by preserving a stable queue item ID/selected item ID and resolving the index after final validation.
3. TV playback is configured to pause on `onStop()`, and Back stops/clears the queue. This is a deliberate foreground-only policy but is not parity with the legacy PiP/background behavior. Native PiP is still absent.
4. Radio Previous/Next controls depend on queue order from the currently visible list (search, country and favorites filters). This means the queue may change according to the filter context rather than the complete station catalog. Verify that this matches legacy semantics before acceptance.
5. The Native player uses a basic FIT-only PlayerView; there are no equivalent controls for Crop/Zoom/Stretch, quality, audio tracks, subtitles, speed, diagnostics, seek, or PiP in this Activity.
6. Failover is source-level only. The Media3 service replaces the current media item on playback error and advances through HTTPS backups, but there is no demonstrated bounded retry/backoff, failure telemetry, source-specific HTTP/header handling, or device/network test. Repeated Media3 error callbacks and backup exhaustion behavior need tests.
7. MediaController lifecycle: Activity releases the controller future in `onDestroy()`; device testing is still required for reconnects, rotation/configuration changes, background service lifetime and notification controls. The service is configured for audio focus and noisy-route handling, but those behaviors are not device-verified.
8. Native Home's volume slider initializes to 100 on every screen creation and is not synchronized from the MediaController's actual volume. It has no mute toggle or persisted volume parity.
9. The Native sleep timer is held only in Activity memory and its Handler callbacks are cleared in `onDestroy()`. Leaving/recreating Home can cancel the timer without explicit user cancellation; it is not a service-owned timer and is not lifecycle durable.
10. The Radio More Controls panel is a placeholder Toast, not Balanced/Low-Latency/Low-Data modes or diagnostics.

### Additional parity and integration findings

- The Native Home is a hand-built replacement layout with the logo resource, clocks, mode switch, Radio controls, local sleep timer, social links, and theme toggle. It is not the legacy Home layout/feature set; the Hero blocks are generic gradients and no rotating photo background controls are present.
- The Home's TV and Radio catalog actions launch the bundled-only catalog. The existing `NativeCatalogRepository.loadMerged()` remains unused by the catalog Activity.
- Home's theme/mode are local SharedPreferences values only. They do not import or synchronize legacy WebView preferences such as `jonTheme`, `jonMode`, `jonVolume`, favorites or background display settings.
- Home has no native Account, verified-email, Premium, Inbox, ads, notifications, parental controls/PIN, recently watched, My List, reorder, cast or language selection flows.
- Native social links use external ACTION_VIEW intents. This is not equivalent to the requested in-app Inbox behavior; no Inbox route exists in the shell.
- Both NativePlaybackService and RadioPlaybackService are declared in the Mobile manifest. The existing WebView bridge still uses RadioPlaybackService, while the isolated Native shell uses NativePlaybackService. They remain distinct sessions by design until migration is complete.

### Updated acceptance decision

- Playback source review: **Source inspected**.
- Playback implementation: **Partial**; no full legacy feature parity.
- Preview runtime: **Blocked** until every WebView/API route in the APK is prevented from falling back to Production and an approved Preview backend origin is configured. In particular, signing in could trigger the real Production trial initialization path.
- Physical device: **Not tested**.
- Native launcher cutover: **Not approved**.
- Draft PR #348: **Must remain open and draft**.

The highest-priority engineering blockers, in order, are: (1) hard Preview-only routing for every legacy WebView backend endpoint; (2) stable ID-based queue selection and complete stream/source normalization; (3) a safe resolution for HTTP-only streams without globally enabling cleartext; (4) one deliberate playback/session ownership model across TV and Radio; (5) native Auth/email verification/Premium/session; (6) full UI/feature parity including Inbox/background/settings/ads/parental controls; (7) automated and physical-device acceptance testing.
