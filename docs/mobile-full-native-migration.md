# JON Stream Mobile — Full Native Migration

## Safety boundary
- Work only on `preview/mobile-full-native-rebuild`.
- Keep `mainv`, the Android TV flavor, production Vercel, Firebase configuration, APK signing and existing payment services unchanged.
- Keep the current Mobile WebView app as the rollback path until native parity is demonstrated.
- Do not use Firestore reads/writes merely to compile or render the native shell.

## Current audited state
- Mobile launcher is `MainActivity.java`, currently a WebView host.
- TV playback currently has both an inline Media3/TextureView path and a separate Media3 `NativePlayerActivity`.
- Radio already runs in a Media3 `MediaSessionService`.
- Firebase Email/Password, Google redirect/popup, email verification, subscription checks, device-session guard, channel catalog, Inbox gate, and several player preferences are currently implemented in the web application.
- The current Premium setup notes explicitly warn that playback ticket enforcement and parts of the Premium rollout are incomplete. Native migration must preserve those constraints, not silently broaden access.

## Migration sequence
1. **Native UI foundation:** create a brand-consistent Android screen shell without changing the launcher or existing app behavior.
2. **Data/auth contracts:** document and port the current Firebase Auth, channel-data, device-session, subscription-status, and Inbox-gate contracts. Use the existing backend; do not create new collections or consume quota for UI work.
3. **Shared Media3 playback:** converge TV and Radio on a lifecycle-safe native playback architecture; retain the existing source validation, fallback order, track selection, quality, fit modes, diagnostics, remote controls, and background audio behavior.
4. **Screen parity:** implement Home, TV catalogue/search/favorites/country filters, Radio, Inbox entry, Account, Premium, settings, background preferences and error/offline states.
5. **Verification:** build the Mobile debug APK; test login/signup/verification/Google sign-in, Free vs Premium access, TV and Radio, channel changes, remote keys, background/foreground, PiP, network loss, process recreation, and representative low-memory devices.
6. **Cutover decision:** only after all parity tests pass and the user approves, consider making the native activity the launcher. Do not remove the WebView fallback before that approval.

## Native shell status
`NativeAppShellActivity` is an isolated visual/navigation foundation. It is deliberately not the launcher and its content is not yet connected to live account, channel, Premium or Inbox data. It must not be described as a completed native app.

## Backend and quota-sensitive contracts (audited)
- **Public channel/app data:** `GET https://jon-stream.vercel.app/api/public/app-data` returns the public projection of the existing Firestore document `jonStream/appData`. The API currently performs a server-side document read for each uncached request. The current web client uses a 60-second in-memory cache. Native code must use a single shared repository/cache and must not poll or refetch on every screen redraw.
- **Firebase Auth:** the current web client uses the existing `jon-stream` Firebase project with Email/Password, Google sign-in, email verification and password reset. The public Firebase client configuration may be used by the native SDK; service-account credentials must never be shipped in the APK. Native App Check is a separate integration task (Play Integrity / supported provider), not a reason to weaken or disable the existing protection.
- **Premium status:** `GET /api/subscription/status` requires a Firebase ID token. It reads UID entitlement, email entitlement and subscription profile. For a verified account with no trial profile, the endpoint creates the existing three-day trial profile on first status check. Therefore, do not call it during build, preview rendering, sign-up before email verification, or repeated screen navigation. Preserve the existing first-verified-login trial semantics and explicitly test the resulting quota impact before rollout.
- **Single-device session:** `POST /api/session/active` supports `claim`, `check` and `release`; the server hashes the 256-bit client session ID and transactionally stores the active session. Existing web behavior checks every 15 seconds while active and on focus/return. Native migration must keep the one-device rule and confirmation flow, but only heartbeat while the app is foreground/active and release only the session it owns.
- **Premium fullscreen preferences:** `GET/POST /api/subscription/fullscreen-preferences` requires verified Premium/trial access and reads/writes the existing `subscriptionProfiles/{uid}` preferences map. Keep it on explicit user interaction or controlled refresh, not frequent polling.
- **Radio/TV:** do not create duplicate ExoPlayer instances for the same active item. Current TV inline, separate full-screen TV activity and Radio service are separate Media3 paths; the migration should consolidate ownership and define lifecycle/session behavior before wiring screens.

## Firebase quota guardrails
- No Firebase API was called as part of creating this shell or running the Gradle build.
- Never call app-data, subscription-status, session, or preference APIs from a preview-only UI render.
- Add explicit request tracing and bounded caching before native integration tests. Any test that logs in or requests Premium status can read/write Firestore and must be treated as a real quota-consuming test.

## Implemented native foundations (Preview branch only)
- The source-of-truth static lists have been copied into mobile-only assets without editing their stream URLs: 50 built-in TV entries and 17 built-in Radio entries.
- `NativeCatalogRepository` exposes an explicit-load API, a 60-second memory cache, concurrent-request coalescing, remote-TV-first stable-ID merging, bundled-Radio-first URL de-duplication, and bundled-only fallback when the public API is unavailable.
- The public API request is still not called by the shell. It performs one public app-data request only when a future native screen explicitly asks the repository to load; there is no timer or background polling.
- `NativePlaybackService` and `NativePlaybackConnection` establish the shared Media3 session/controller foundation. They are registered but not yet connected to the current launcher or screens. The existing inline TV, separate full-screen TV and Radio paths remain untouched for rollback.
- The native shell, bundled catalog, native TV/Radio catalogue screens, shared Media3 service/controller and native playback screen all passed a Mobile debug build in Preview run #1259 (commit 753b59c7f10961053b7b198636341572e5a0f3ba). This is compile/package verification only; no real-device playback or auth test has been performed.

## Native catalogue and playback screen status
- The Preview shell now opens dedicated native TV and Radio catalogue screens. They read only the packaged assets, support local search and favorites, and TV includes a country filter.
- Selecting an HTTPS TV/Radio source opens the new native playback screen through `NativePlaybackConnection` and the shared `NativePlaybackService`. TV uses `PlayerView`; Radio uses the MediaSession-backed player and can continue after the screen closes. TV pauses when its player screen is backgrounded.
- TV source ordering is passed as one playlist so the shared service can move to the next backup after a source error.
- Premium rows fail closed until native Firebase authentication and entitlement verification exist.
- The app-wide manifest continues to block cleartext traffic. Native playback therefore accepts HTTPS sources only; HTTP-only catalogue entries need a secure source before they can play natively.
- The native catalogue screen currently shows the 50 bundled TV and 17 bundled Radio entries. The rest of the live admin-managed catalogue is not loaded in this Preview because that API read consumes Firebase quota. Online sync remains disconnected until a quota-safe test is approved.


## Additional required deliverables (user-confirmed)

The complete source parity audit must cover every feature in the existing `mainv` app, not only the examples in this document. No existing feature may be dropped. The following additions are mandatory acceptance items:

- **System media card and lock screen:** active TV/Radio logo/artwork and title, Previous, Play/Pause, Next, backed by one Media3 session. This is playback control UI, not message notifications. Respect Android lock-screen visibility/privacy settings and test actual devices.
- **Welcome:** a polished, official-brand JON Stream welcome screen for about two seconds, without slowing startup or causing jank.
- **Inbox:** remain inside JON Stream (no Chrome/external browser launch); Back returns to the originating JON Stream screen; preserve the current Inbox backend, access gates, data, media, and calls.
- **PiP:** professional Android Picture-in-Picture where supported, with correct Media3 controls, sizing/aspect ratio, lifecycle, and return-to-app behavior. Validate TV and Radio separately.
- **Play Store and updates:** meet applicable Play policy and target SDK requirements, prepare privacy/Data Safety and permissions declarations, signed AAB workflow, versioning, and safe upgrades that preserve user data/settings. Preview work must not publish or alter signing credentials.
- **Complete parity inventory:** audit every current `mainv` screen, setting, control, account/access rule, playback feature, Inbox behavior, ad behavior, error state, and platform integration. Mark each item implemented and tested or blocked with evidence. The list above is not exhaustive.

These are required future deliverables; they are not represented as implemented by the current native foundation. Keep the WebView Mobile app as rollback until parity and physical-device tests pass. Continue Preview-only; do not touch `mainv`, Production, Firebase, Vercel environment configuration, existing APKs, or Android TV, and do not consume Firestore quota for build/UI checks.
