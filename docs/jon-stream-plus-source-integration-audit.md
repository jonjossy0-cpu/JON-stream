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

## Android TV + Preview safety continuation — 2026-12-01

- TV's packaged `android/app/src/main/assets/index.html` is synchronized byte-for-byte with the root JON Stream Plus `index.html`. It includes the current Ethiopian calendar formatter (`Intl.DateTimeFormat("am-ET-u-ca-ethiopic")`), current parental PIN flow, Premium access gates, Inbox navigation, and TV fullscreen previous/next controls.
- TV now launches its branch-packaged local WebView through the native TV `MainActivity`; the rebuild branch no longer launches the old GitHub Pages TWA URL. No Production/GitHub Pages content was changed. The unused TWA/Custom Tabs TV dependencies were removed.
- Native TV behavior retained: numeric direct channel entry, channel-up/down rocker, D-pad focus navigation, OK/Enter activation, media play/pause/stop, immersive fullscreen, native clock injection, screen-awake behavior, and update checker. TV version-code constant is 9 and the manifest explicitly resolves the shared orientation conflict in favor of landscape.
- TV Inbox is now a separate in-app WebView layered above the Home WebView. The Home WebView remains alive underneath to preserve Radio playback. Back/close controls, saved state, file chooser, and camera/microphone permission handling were added. Camera/microphone permissions are optional device features and are granted only to the exact HTTPS `jon-stream-inbox.vercel.app` origin. This is code-level integration; TV sign-in, media uploads, voice/video calls, and physical remote behavior still require device tests.
- Both Mobile and TV local WebViews now pass the configured API origin through an encoded `apiOrigin` query parameter before page scripts execute. The HTML uses `JON_STREAM_API_BASE` for public data, HLS gateway, subscription status/preferences, and session APIs. Vercel Preview pages use their own origin; `appassets.androidplatform.net` without an explicit API origin uses an empty base and does not fall back to Production. Hard-coded Production subscription/HLS API fetch URLs were removed.
- Vercel Preview has secret environment-variable entries for `FIREBASE_SERVICE_ACCOUNT_JSON` and `PREMIUM_PLAYBACK_TICKET_SECRET`; their values were not decrypted or inspected. No `JON_PREVIEW_FIREBASE_PROJECT_ID` or `JON_PREVIEW_API_ENABLED` entry is configured. The Preview Admin helper now refuses to initialize Firebase unless the service-account `project_id` exactly matches a separately configured `JON_PREVIEW_FIREBASE_PROJECT_ID` and that ID is not the Production project `jon-stream`. The client also disables Firebase Auth, Storage, Analytics, public-data fetches and Premium in unconfigured Preview mode. This is fail-closed; no ticket endpoint was called, no Firestore read/write or trial creation was performed, and no Firebase quota was consumed. Do not enable Preview backend until a separate Firebase project and credentials are supplied.
- Current branch Preview deployment is READY: deployment `dpl_C1AbbbSCt3qk2PUwHN7H5rgttdLh`, commit `b6c31bec46bc4442cba42fee7153f3ef1c468eb7`. Direct URL: `https://jon-stream-8aipgqk32-jonjossy0-5772.vercel.app`; stable branch alias: `https://jon-stream-git-rebuild-jon-stream-plus-20-5bee50-jonjossy0-5772.vercel.app`. Preview SSO protection is enabled.
- Final CI for code commit `b6c31bec46bc4442cba42fee7153f3ef1c468eb7`: Android Build `46703720319` PASS (Mobile APK/AAB and TV APK/AAB debug artifacts), Security Audit `46703720324` PASS, Dependency Review `46703720342` PASS, Premium/source tests `46703720450` PASS (37/37 Node tests; 28 inline HTML scripts syntax-checked).
- Downloaded and inspected all four latest debug artifacts. Each APK and AAB contains no `lib/**/*.so` native libraries, so the 16 KB native-library check is N/A for these exact debug artifacts. Recheck final signed release artifacts.
- No physical Mobile or TV hardware tests, 24-hour soak, release signing, or Play Console submission is claimed. Release signing certificate/key remains unverified and Windows remains deferred until Android acceptance is complete.

## Preview isolation hardening — 2026-12-01

- `api/_lib/firebaseAdmin.js` now enforces a Preview-only Firebase project gate: Vercel Preview requires `JON_PREVIEW_FIREBASE_PROJECT_ID`, the service-account `project_id` must match it exactly, and `jon-stream` (the Production Firebase project) is explicitly rejected. The check runs before reusing an initialized Admin app.
- The root HTML bootstrap identifies Vercel Preview hosts and the `jonPreview=1` debug-app flag. If an explicit Preview Firebase web config and `JON_PREVIEW_API_ENABLED=true` are not present, it leaves the API base empty, skips public-data requests, disables Firebase Auth/Storage/Analytics, and does not resolve Firebase Storage paths.
- Both Mobile and TV debug `MainActivity.loadHome()` calls add `?jonPreview=1`. Release builds do not add this flag. TV debug builds also skip the Production `mainv` update checker.
- The TV packaged asset was re-synchronized byte-for-byte with the root HTML after Preview isolation changes. Existing TV Ethiopian calendar, parental PIN, D-pad, fullscreen, clock, Inbox and Premium UI are retained and covered by the TV source regression tests.
- Read-only Vercel environment inventory (no decryption): Preview entries exist for `FIREBASE_SERVICE_ACCOUNT_JSON` and `PREMIUM_PLAYBACK_TICKET_SECRET`. Their values were not read. `JON_PREVIEW_FIREBASE_PROJECT_ID` and `JON_PREVIEW_API_ENABLED` are not configured, so the new Preview guard prevents Admin-backed endpoints from connecting to any Firebase project. No Firebase runtime call was made.
- Latest code commit `c5d45cc310bb48ea0c20eb57ef221f5a539e5858` CI: Android Build `46708230608` PASS (Mobile APK/AAB and TV APK/AAB debug artifacts); Security Audit `46708230516` PASS; Dependency Review `46708230533` PASS; Premium/Preview source tests `46708230542` PASS (41/41 Node tests and 28 inline scripts syntax-checked). Release signing job was skipped because PR #339 remains Draft.
- This is source-level Preview isolation and CI evidence, not physical-device or end-to-end Firebase/Premium verification. The separate Preview Firebase project remains a release blocker.
- Latest branch Preview deployment `dpl_A6XCdF3EDYz2CusTVEgCKnjG1rfh` is READY for commit `0f622257cb99e873c001ed084b66f190e7b5f2f6`: `https://jon-stream-cqamn32jd-jonjossy0-5772.vercel.app`. It is a Preview deployment only; Production aliases were not changed. A separate temporary 24-hour share link was created for the user and is intentionally not stored in repository documentation.
