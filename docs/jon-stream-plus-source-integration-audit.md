# JON Stream Plus — Source Integration Audit

Date: 2026-12-01  
Branch: `rebuild/jon-stream-plus-2026-12-01`  
Baseline: `mainv` (no production changes)

## Scope and safety

This audit and implementation are confined to the rebuild branch. The production website, Firebase configuration/data, production APIs, existing distributed APKs, and `mainv` are not modified. No Firebase runtime calls are made.

## Current implementation

### Mobile packaging and WebView

- Mobile package ID remains `com.jonstream.app`; branch version is 7.5 / versionCode 11.
- Mobile minimum SDK is 26; Mobile target SDK is 36; compile SDK is 36.
- Mobile loads the packaged root `index.html` through `WebViewAssetLoader`.
- The Inbox host `jon-stream-inbox.vercel.app` opens in a second in-app WebView layer while preserving the Home WebView underneath.
- Inbox microphone and camera permissions are requested only for the Inbox origin and only for audio/video capture resources.
- Non-Inbox external main-frame navigations are handed to Android external URL handling. Authentication redirects to other domains have not yet been mapped or verified and may leave the app.
- Inbox sign-in, premium entitlement, media upload, voice/video calls, and session persistence have not been device-verified.

### Mobile radio

- The Mobile flavor uses Media3 ExoPlayer, HLS, and MediaSessionService.
- The native bridge is exposed only to the packaged app-assets origin through WebViewCompat Web Message Listener.
- On native playback, the HTML audio element is paused and cleared; ExoPlayer is the intended single playback owner.
- Existing HTML station selection and Premium checks remain in the page before the selected station URL is sent to the native service.
- Native service validates HTTPS URLs, publishes playback state, sets audio attributes with audio-focus handling, and exposes previous/next media-session commands which route back to existing HTML station selection.
- Radio recovery was updated so a native playback error enters the existing retry/recovery path and a successful reconnect resets retry state.
- Audio focus, lock-screen playback, notification behavior, HLS variants, reconnect behavior, and service lifecycle still require physical-device testing. The Premium gate is currently enforced in the WebView flow; native-side entitlement verification has not been implemented, so this must be treated as a security/release review item before public release.

### Android TV

- TV package ID remains `com.jonstream.tv`; branch version is 8.1 / versionCode 9.
- TV target SDK is 34; compile SDK is 36; minimum SDK is 26.
- TV remains a separate Trusted Web Activity variant with its own launcher activity and update-check logic.
- A TV launcher banner drawable has been added at `android/app/src/tv/res/drawable/tv_banner.xml` and wired through the TV manifest's `android:banner`.
- The banner uses the existing generated JON logo drawable on a dark blue/cyan brand background.
- D-pad navigation, focus behavior, overscan, TV-specific Inbox navigation, media behavior, and the banner on actual Android TV hardware remain unverified.

## CI evidence

- Android CI builds Mobile debug APK/AAB and TV debug APK/AAB as separate artifacts.
- Security audit, dependency review, and Premium playback authorization automated tests have passed on prior branch commits.
- Debug artifacts are not signed release deliverables and are not suitable to claim as Play Store-ready.
- Release signing secrets and the existing published signing certificate have not been supplied/verified on this branch. No release signing or production build is attempted from this draft PR.

## Remaining release gates

1. Inspect final CI run after the TV banner manifest/resource change.
2. Review MediaSession service security and ensure the native playback service cannot bypass server-side Premium authorization.
3. Verify Inbox authentication redirects and required origins; keep trusted hosts explicit.
4. Test Mobile on physical Android 8+ and current Android devices: radio background/lock screen, notification controls, HLS, network recovery, Inbox login/premium, uploads, camera/microphone, calls, performance, battery, and crash/ANR behavior.
5. Test TV on physical Android TV/Google TV hardware: launcher/banner, D-pad/focus, Back behavior, landscape/overscan, Inbox, and radio behavior.
6. Verify 16 KB page-size compatibility for any native libraries included in the final APK/AAB; if no native libraries are packaged, record that as not applicable with artifact inspection evidence.
7. Complete a 24-hour stability test with documented device, OS, network, memory, and crash observations.
8. Verify the existing release signing certificate/key and Play Console version codes before producing separately signed Mobile and TV APK/AAB.
9. Review Play policy, privacy policy, Data Safety, account deletion, and user-generated-content moderation/reporting requirements before release.

No physical-device tests, 24-hour test, release-signature verification, or Play Console submission have been completed. These remain blockers. Windows desktop work must wait until both Android variants pass their acceptance tests.
