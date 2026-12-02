# JON Stream Mobile 7.4 — Native Android Migration

## Safety boundary
- This work is isolated to `preview/mobile-7.4-native-foundation`.
- `mainv`, Production, Android TV APK 8.0, Firebase configuration/data, backend APIs, payment flows, and release signing are out of scope.
- Existing WebView Mobile 7.4 remains the fallback until feature parity and device testing are complete.
- Auto Quality behavior and stream-selection policy must not be changed during the player migration.

## Source inventory (2026-12-02)
- Mobile flavor currently launches `MainActivity.java`, a WebView shell loading the packaged `index.html`.
- Mobile-only assets inject the news ticker, sponsor carousel, and frame sampler into the WebView page.
- The shared manifest declares a foreground service, but the current `BackgroundPlaybackService` only posts a notification; it does not own an audio player or MediaSession.
- Android TV has a separate source set and its own `MainActivity.java`.
- The Kotlin `MainActivity.kt` found in the repository is nested under a non-standard `res/values/java` path and is not the active Mobile launcher.

## Target architecture
1. Native playback: AndroidX Media3 ExoPlayer 1.9.4 for HLS and DASH video, with native PlayerView as the first isolated playback surface.
2. Native radio: MediaSessionService-owned audio player, notification/media controls, audio focus, and lifecycle handling.
3. Native app shell: Kotlin + Jetpack Compose for navigation, channel list, fullscreen controls, settings and overlays.
4. Native overlays: news ticker, sponsor carousel and background-image presentation rendered independently of the video playback surface.
5. WebView bridge: retained only for selected web-only surfaces (initially Inbox or other modules that need it), not for the TV video renderer.
6. Existing backend contracts: preserve channel metadata, stream fallbacks, Premium entitlement checks, login/payment behavior and Firebase read patterns.

## Migration stages
- Stage A (this branch): add Mobile-only Media3 dependencies and an isolated native playback Activity. Do not route existing users into it yet.
- Stage B: map the current channel/stream contract, including HLS/DASH MIME types, backup URLs, Auto Quality, Premium gating and error/fallback behavior.
- Stage C: connect a Preview-only channel selection path to native playback; compare playback, rotation, controls and reconnect behavior against the existing APK.
- Stage D1 (this Preview increment): add a Mobile-only Media3 MediaSessionService foundation and manifest registration. Keep the current WebView Radio playback path active.
- Stage D2 (this Preview increment): add a JavaScript/native bridge for station selection, Premium-gated station requests, supported HTTPS HLS/audio MIME types, play/pause/stop/volume, native playback state callbacks and WebView fallback on native playback errors.
- Stage D3: test background, lock-screen, headset, audio-focus, media notification, station switching, network recovery and native-to-WebView fallback on a physical Android device before considering the migration validated.
- Stage E: migrate app shell and overlays in independent pieces, retaining WebView only where needed.
- Stage F: feature-parity regression testing and real-device performance tests before any production decision.

## Acceptance gates
- Debug build must compile for Mobile and TV flavors.
- TV source and APK behavior must remain unchanged.
- Native playback must be tested on the user's Android device with multiple real channel URLs and network conditions.
- No Firebase quota-consuming tests or production writes.
- A successful build is not evidence that playback lag is fixed.


## Build compatibility correction
- The first CI build showed Media3 1.11.1 requires compileSdk 36, while this project intentionally remains on compileSdk 35 / AGP 8.7.3.
- Downgraded the Preview-only Media3 dependency set to 1.9.4 rather than upgrading the Android build toolchain or changing the shared compileSdk/minSdk baseline.
- Rebuild is required to confirm this dependency version compiles for both flavors.

## Native TV player bridge — Preview implementation
- The existing `playTVStream` path still performs the Premium entitlement and parental-lock checks before it can request native playback.
- Mobile's WebView-to-native bridge validates the JSON source list and accepts HTTPS sources only.
- Native routing is limited to HLS, DASH, MPEG-TS, MP4 and WebM source chains where every candidate is supported and HTTPS. Unsupported protocols/formats continue through the existing WebView player.
- Native routing is skipped when the user has selected a manual quality level; that mode remains on the compatibility player. Media3's adaptive selection is used for Auto mode.
- Ordered native source failover is implemented. If all native sources fail, the user can explicitly return to the existing compatibility player.
- Media3 HTTP requests use the Android WebView default user agent to improve compatibility with existing stream providers. Cleartext HTTP is not enabled for the native player.
- Radio migration is staged. A Mobile-only Media3 `RadioPlaybackService` foundation and MediaSessionService manifest entry are now added in Preview, but no JavaScript bridge calls it yet. The existing WebView `<audio>`/HLS.js playback and current recovery logic remain active and unchanged. The shared `BackgroundPlaybackService` and Android TV source set are not modified.
- The app shell remains the current WebView; Kotlin/Compose migration is a later stage.

## Preview validation
- Media3 1.9.4 dependency baseline compiles against the existing compileSdk 35 / AGP 8.7.3 project setup.
- Both Mobile Debug and Android TV Debug variants built successfully in GitHub Actions on the last validated revision.
- Premium playback authorization tests and the inline JavaScript syntax check passed on that revision.
- Native playback has not yet been verified on a physical Android device. Do not treat CI build success as proof that streams play or that lag is fixed.


## Native Radio service foundation — Preview increment
- Added `RadioPlaybackService` only under `src/mobile/java`, using the already pinned Media3 1.9.4 session/exoplayer dependencies.
- Registered the service only in `src/mobile/AndroidManifest.xml`; Android TV manifest and the shared notification-only service remain unchanged.
- The service accepts HTTPS station URLs, supports an optional MIME type, owns an ExoPlayer audio session, handles play/pause/stop/volume intents, audio focus, noisy-route handling and ongoing background playback.
- The Mobile WebView bridge now sends current station name/URL/MIME type and volume to the service, and receives buffering/playing/paused/stopped/error callbacks.
- Existing Premium checks remain in `selectStation` before the native bridge is called. Only HTTPS sources are accepted by the native bridge; supported HLS and audio MIME types are whitelisted. Unsupported URLs remain on the existing WebView audio/HLS.js path.
- Native play/pause/stop/volume controls are routed through the bridge. Native playback errors stop the native session and attempt a one-way fallback to the existing WebView player for that station.
- The old generic background notification service is stopped while the native MediaSessionService owns playback, then restored when native Radio is stopped or falls back, avoiding duplicate foreground notifications.
- Existing WebView Radio source-selection, station list, favorites, diagnostics and retry code are retained. Native playback has not yet been verified on a physical device; verify notification controls, buffering/error callbacks, network recovery and fallback before considering this stage complete.
