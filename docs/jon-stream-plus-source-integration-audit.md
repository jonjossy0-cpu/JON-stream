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
- The exported MediaSession service now rejects untrusted MediaSession controllers. App-originated PLAY/PAUSE/STOP/VOLUME service intents are signed with an installation-scoped, non-exportable Android Keystore HMAC key and rejected if the signature is missing, invalid, or older than 30 seconds. This hardens the exported service against other apps injecting arbitrary radio commands; it does not replace Premium entitlement authorization.
- Radio recovery was updated so a native playback error enters the existing retry/recovery path and a successful reconnect resets retry state.
- Audio focus, lock-screen playback, notification behavior, HLS variants, reconnect behavior, and service lifecycle still require physical-device testing. The Premium gate is currently enforced in the WebView flow; native-side entitlement verification has not been implemented, so this must be treated as a security/release review item before public release.

### Android TV

- TV package ID remains `com.jonstream.tv`; branch version is 8.1 / versionCode 9.
- TV target SDK is 34; compile SDK is 36; minimum SDK is 26.
- TV remains a separate Trusted Web Activity variant with its own launcher activity and update-check logic.
- A TV launcher banner drawable has been added at `android/app/src/tv/res/drawable/tv_banner.xml` and wired through the TV manifest's `android:banner`.
- The banner uses the existing generated JON logo drawable on a dark blue/cyan brand background.
- The TV Activity loads `appassets.androidplatform.net/assets/index.html` from the shared `src/main/assets/index.html`, not the root `index.html` used to generate the Mobile variant.
- Static comparison found the packaged TV source asset is materially older/different (345,604 characters / 3,836 lines) than root `index.html` (582,124 characters / 7,394 lines) and does not contain the new native radio bridge or canonical Inbox host integration. Do not claim TV feature parity; the TV HTML source needs a separate, TV-aware integration pass rather than blindly overwriting it.
- D-pad navigation, focus behavior, overscan, TV-specific Inbox navigation, media behavior, and the banner on actual Android TV hardware remain unverified.

## CI evidence

- Android CI builds Mobile debug APK/AAB and TV debug APK/AAB as separate artifacts.
- Security audit, dependency review, and Premium playback authorization automated tests have passed on prior branch commits.
- Debug artifacts are not signed release deliverables and are not suitable to claim as Play Store-ready.
- Run `46678771293` produced Mobile/TV debug APK and AAB artifacts. All four ZIP payloads were inspected: none contains a `lib/**/*.so` native library entry. Therefore the 16 KB native-library check is not applicable to these inspected debug artifacts; this must be repeated against final release artifacts.
- Release signing secrets and the existing published signing certificate have not been supplied/verified on this branch. No release signing or production build is attempted from this draft PR.

## Remaining release gates

1. Confirm all CI jobs for the latest Android Keystore radio-command hardening commit have completed successfully.
2. Integrate server-issued Premium playback tickets into Mobile Radio and validate the ticket at the HLS gateway; the current native bridge still accepts raw HTTPS stream URLs from the WebView and is not Premium-secure.
3. Integrate the newer root HTML into the TV asset source with a TV-aware diff; preserve TV-specific behavior and then re-run TV CI/device checks.
4. Verify Inbox authentication redirects and required origins; keep trusted hosts explicit.
5. Test Mobile on physical Android 8+ and current Android devices: radio background/lock screen, notification controls, HLS, network recovery, Inbox login/premium, uploads, camera/microphone, calls, performance, battery, and crash/ANR behavior.
6. Test TV on physical Android TV/Google TV hardware: launcher/banner, D-pad/focus, Back behavior, landscape/overscan, Inbox, and radio behavior.
7. Verify 16 KB page-size compatibility for any native libraries included in the final release APK/AAB; the inspected debug artifacts contained no native libraries.
8. Complete a 24-hour stability test with documented device, OS, network, memory, and crash observations.
9. Verify the existing release signing certificate/key and Play Console version codes before producing separately signed Mobile and TV APK/AAB.
10. Review Play policy, privacy policy, Data Safety, account deletion, and user-generated-content moderation/reporting requirements before release.

No physical-device tests, 24-hour test, release-signature verification, or Play Console submission have been completed. These remain blockers. Windows desktop work must wait until both Android variants pass their acceptance tests.


## Follow-up hardening and artifact inspection (2026-12-01)

- Added `RadioCommandAuthenticator.java`: app-issued native radio control intents are HMAC-signed with a non-exportable Android Keystore key, timestamp-bound to a 30-second acceptance window, and verified by the exported MediaSession service before PLAY/PAUSE/STOP/VOLUME actions are processed.
- Untrusted MediaSession controllers are rejected; custom previous/next commands are accepted only from trusted controllers.
- Rejected external control requests do not stop an already active stream. A fresh unauthenticated service start is stopped to avoid leaving an unneeded service running.
- This protects the Android service command boundary. It does **not** authenticate Premium entitlement: the WebView bridge still passes a raw HTTPS stream URL, so Premium radio remains a release blocker until the server ticket and gateway are integrated.
- Inspected the Mobile and TV debug APK and AAB artifacts from CI run `46678771293`. None of the four archives contained a `lib/**/*.so` entry. The 16 KB native-library check is therefore not applicable to those debug artifacts; repeat inspection on the final signed release artifacts.
- Latest code commit: `6f9f5ac0dc9e6762df65e45b11cc6309c6c0fafa`.
- Latest validation runs: Android build `46680795655` (in progress at last check), Security Audit `46680795673` (CodeQL in progress), Dependency Review `46680795638` (passed), Premium ticket unit tests `46680796077` (passed).


## Validation completion update (2026-12-01)

- Android source commit `6f9f5ac0dc9e6762df65e45b11cc6309c6c0fafa`: Android build run `46680795655` completed successfully for all four debug artifacts (Mobile/TV APK and AAB).
- Security Audit run `46680795673` completed successfully, including CodeQL. Dependency Review run `46680795638` completed successfully.
- Regression suite run `46681268246` completed successfully: 23/23 Node tests passed, including the five new native radio command-security source regression checks; 27 inline HTML scripts passed syntax checking.
- All four APK/AAB debug artifacts from run `46680795655` were inspected. None contains a `lib/**/*.so` entry. This supports an N/A 16 KB native-library status for those debug packages only.
- Android build run `46681268307` for PR head `d60eecb64d3fb42c206f28841106ecd3e6b36bff` completed successfully and produced all four debug artifacts. The Security Audit, Dependency Review, and 23-test regression workflow also completed successfully for that PR head. Later commits only refreshed documentation. The release job was skipped because this is a draft PR, not a trusted `mainv` run.


## Continuation audit — 2026-12-01 (evening)

A deeper cross-branch comparison found an important integration gap and clarified why the remaining work cannot be marked complete:

### Premium ticket flow — backend exists, rebuild client is not wired

- This rebuild branch contains api/subscription/playback-ticket.js, api/_lib/playbackTicket.js, api/hls.js, and gateway/worker.js. These are backend building blocks, not proof that the Android app uses them.
- The current rebuild root index.html does not contain jonGetPremiumPlaybackUrl or a request to /api/subscription/playback-ticket. Its Mobile radio bridge still sends currentStation.url directly to MobileRadioPlaybackService.
- A separate older feature branch contains a browser ticket helper, but it constructs the endpoint and returned playback URL relative to window.location.origin. That assumption is wrong for the Mobile packaged appassets.androidplatform.net origin unless an explicit, approved API origin is configured. It must not be copied blindly into this Android rebuild.
- The ticket issuer performs server-side Firestore reads against jonStream/appData, premiumPlaybackChannels, premiumEntitlements, premiumEntitlementsByEmail, and subscriptionProfiles. It may also write a 3-day trial record. Therefore no endpoint call or runtime test was made: that would risk consuming Firebase quota or creating trial state. The existing ticket-secret configuration was not read or changed.
- Required safe next step: wire a stable channelId ticket request through a configured Preview API origin, make the native player consume only the returned gateway URL for Premium, preserve direct Free playback, and test Free/Premium denial on a separately approved Preview environment. Keep production API and Firebase untouched until explicit release approval.

### TV packaged source — parity gap is broader than the Mobile bridge

- The packaged TV asset contains none of JONNativeRadio, jon-native-radio-state, jon-stream-inbox.vercel.app, or jonPremiumAccess found in the newer root source.
- The root source includes the newer Inbox navigation/profile area, expanded calendar and account UI, newer radio control behavior, and Premium gating. The packaged TV source still contains TV-specific PIN/parental-control and playback-clock/fit behavior that must be preserved.
- The safe TV integration must be a feature-by-feature port with TV-specific focus/D-pad behavior, not a whole-file replacement. No TV HTML or native source was changed in this continuation audit.

### Current decision

- Do not claim Premium playback security or TV parity complete.
- Do not call the ticket endpoint, query Firestore, read/change Vercel secrets, or deploy the backend as part of this source-only rebuild pass.
- Do not merge PR #339, deploy Production, change mainv, or replace existing APKs.
- Physical-device tests, authentication redirect verification, the 24-hour soak, and release signing still require the appropriate device/key/account access.


## Mobile Premium ticket client integration — 2026-12-01 (branch-only)

- The Mobile/root HTML now preserves the Firebase radio channel identifiers `id`, `premiumChannelId`, `playbackChannelId`, and `channelId` when mapping remote radio rows.
- Premium station selection now obtains a server-issued ticket before starting playback. The returned URL must be same-origin HTTPS `/api/hls` and include the expected channel ID and a non-empty ticket. The client does not fall back to the raw upstream URL if the ticket API is unavailable or misconfigured.
- The Firebase Auth client requires a signed-in, email-verified user and sends the Firebase ID token to `/api/subscription/playback-ticket`.
- For a normal Preview website, the API origin is the Preview page's own origin. For the packaged Mobile WebView (`appassets.androidplatform.net`), the API origin must be explicitly supplied through Gradle property `-PjonPremiumApiOrigin=https://<approved-preview-host>`; the default is blank and fails closed. MainActivity injects this build value into the packaged WebView.
- Ticket expiry is retained and a new ticket is requested when a paused Premium stream is resumed near/after expiry. Selection-generation checks prevent a delayed ticket response from starting a station after the user has selected another station or stopped playback.
- Added six static regression tests for channel-ID mapping, verified Firebase identity/token use, explicit packaged API-origin configuration, strict gateway URL validation, ticket-before-play selection, expiry refresh, and stale-request protection.
- CI for code commit `9c502da44d557b8573293bf490b4c74950243d41`: Android Build `46697727046` PASS (all four Mobile/TV debug APK/AAB artifacts), Security Audit `46697726951` PASS, Dependency Review `46697726886` PASS, Premium tests `46697727011` PASS (29/29 Node tests; 27 inline scripts syntax-checked). Release job was skipped because PR #339 is Draft.
- No playback-ticket endpoint was called, no Firestore query/write was made, no trial was created, and no Firebase quota was consumed. Therefore this is source integration plus static CI validation, not end-to-end Premium playback verification.

## TV rebuild continuation — 2026-12-01

- TV's packaged fallback HTML has been synchronized byte-for-byte with the current root JON Stream Plus HTML. The current source includes the Ethiopian calendar formatter based on `Intl.DateTimeFormat("am-ET-u-ca-ethiopic")`, the newer confirmed parental-password flow, current Premium access gates, Inbox navigation, and TV fullscreen previous/next controls. The older one-off `gregorianToEthiopian` date converter was superseded by the Intl Ethiopic calendar formatter rather than copied forward.
- The TV flavor now launches its existing native `MainActivity` and local `appassets.androidplatform.net/assets/index.html` WebView. The old TWA LauncherActivity and its live GitHub Pages default URL are no longer used by the rebuild branch TV manifest. No live GitHub Pages content or Production URL was changed.
- The native TV activity retains numeric direct-channel entry, channel-up/down rocker, D-pad focus navigation, OK/Enter activation, media play/pause/stop keys, immersive fullscreen handling, native clock injection, screen-awake behavior, and the existing update checker. Its update-check version constant is aligned to TV versionCode 9.
- TV Premium playback API origin is injected from Gradle property `-PjonPremiumApiOrigin=https://<approved-preview-host>`. The property defaults to empty; the packaged app therefore fails closed for Premium ticket requests until an approved Preview API origin is configured.
- Removed the now-unused TWA/Custom Tabs dependencies from the TV flavor.
- First CI build attempt `46700443040` caught a manifest merge conflict between the shared fullSensor orientation and TV landscape orientation. Added an explicit `tools:replace="android:screenOrientation"` override in the TV flavor manifest. The corrected build is being re-run under Android Build workflow `46700891687`.
- Added four TV regression tests covering HTML parity, branch-local WebView launch, remote/clock/fullscreen behavior, and explicit Premium API-origin configuration. Latest Premium workflow `46700891834` passed 33/33 Node tests and syntax-checked 27 inline HTML scripts.
- The TV activity still does not have the Mobile app's separate in-app Inbox WebView, camera/microphone permission flow, or file chooser. TV Inbox authentication/media/call behavior remains a blocker for acceptance and requires separate implementation and device testing.
- No Vercel Preview environment variables are configured for this project. In particular, `PREMIUM_PLAYBACK_TICKET_SECRET` and Firebase Admin credentials were not found in the project environment list. The ticket endpoint was not called; no Firestore reads/writes, trial creation, or Firebase quota consumption occurred.
- A Vercel Preview deployment for this branch is READY at `https://jon-stream-2f57e4wt0-jonjossy0-5772.vercel.app` (deployment `dpl_BDMSpyKLZKkTCsmDJGbPrpc6ArL7`, commit `85f099ac8e9474d779f171bce98e43fcf8621c10`). Preview SSO protection is enabled. This deployment contains the current root HTML; Android-only manifest changes do not require a new website deployment.
- No physical Android TV device test, Mobile device test, 24-hour soak, signed release build, or Play Console submission is claimed.
