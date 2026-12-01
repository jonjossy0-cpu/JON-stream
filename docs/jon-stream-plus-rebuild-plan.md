# JON Stream Plus — Full App Replacement Plan

## Mission
Rebuild the existing JON Stream Android Mobile and Android TV applications as **JON Stream Plus**, then replace the installed legacy apps only after compatibility, signing, functional, security, performance, and release checks pass. This is a replacement project, not a parallel product and not a small patch.

## Source and isolation
- Baseline source: the existing `mainv` branch of this repository.
- Working branch: `rebuild/jon-stream-plus-2026-12-01`.
- Preserve the existing production website, production deployments, Firebase project/data, API services, and currently distributed APKs during development.
- Reuse and adapt the existing JON Stream web experience, brand assets, routes, channel/radio catalog integration, and Premium entitlement flow. Do not recreate features blindly or remove working behavior.
- Do not run Firebase-backed tests or production API calls during static development unless separately approved. Avoid quota-consuming calls.
- Every change must be committed to this branch and reviewed against the baseline.

## Replacement compatibility
The release must be installable as an update over the current app where technically possible. Therefore:
- Preserve the existing Mobile application ID `com.jonstream.app` and TV application ID `com.jonstream.tv`.
- Preserve the original signing certificate/key for upgrade continuity. Never generate or substitute a new release key without explicit approval and a documented migration plan.
- Increase version codes monotonically from the currently published versions.
- If signing continuity cannot be verified, stop release; do not issue an APK that may fail to update the installed app.
- Minimum supported Android version: Android 8.0 / API 26.

## Required deliverables
1. Android Mobile APK and Play Store AAB.
2. Android TV APK and Play Store AAB.
3. Windows 10+ desktop application as a separately packaged deliverable.
4. Release notes, installation/update instructions, test report, security report, and Google Play readiness report.

## Product requirements

### Mobile
- Preserve the current JON Stream brand identity, exact official logo, content, routes, and established user-facing behavior.
- Provide touch-first navigation, responsive layouts, accessible controls, stable playback, and graceful network recovery.
- Display a short branded welcome experience (~2 seconds) with time-aware greeting: Good morning / Good afternoon / Good evening.
- Keep the existing background image feature and its Crop / Zoom / Stretch / Fit choices. Maintain image aspect ratio where appropriate, avoid unintended cropping/distortion, and keep rendering efficient. Preload at most the next image; avoid unnecessary timers, animation loops, decoding, and memory retention.
- Inbox must open inside JON Stream Plus, not Chrome or another external browser.
- Radio must continue playing when navigating within the app, opening Inbox, switching apps, or locking the screen, subject to audio focus and user/system controls.

### Radio playback
- Use AndroidX Media3 ExoPlayer and MediaSessionService (or an equivalent supported architecture).
- Start playback only from a user-initiated action; do not launch a foreground playback service merely because the app starts.
- Support audio focus, noisy-route handling, lifecycle recovery, network interruptions, and clean stop/release.
- Publish a truthful media notification with current station/title and working Play/Pause controls. Provide Next/Previous only when a valid station queue/selection mapping exists.
- Verify notification and system media controls on Android 8 through current supported Android versions.

### Inbox and Premium
- Preserve existing JON Inbox verified Premium-only access and entitlement rules; do not weaken authentication or bypass entitlement checks.
- Open Inbox in an in-app secure WebView/native surface. Restrict navigation to approved first-party origins; handle external links intentionally without silently launching Chrome for the Inbox route.
- Preserve radio playback while Inbox is open.
- Do not expose Firebase service-account credentials, private API secrets, signing secrets, or unrestricted Premium stream source URLs in the APK.
- Review existing public catalog and playback-ticket behavior. New client behavior must rely on server-verified entitlement and short-lived playback authorization where supported; do not modify production APIs as part of this branch.

### Android TV
- Provide a TV-first experience with landscape layout, D-pad focus traversal, Back behavior, remote-control support, overscan-safe UI, and no touchscreen dependency.
- Ensure launcher banner/icon and Leanback launcher metadata are correct.
- Keep Inbox in-app and support radio/media system controls as required.
- Verify on physical Android TV/Google TV hardware and representative remotes.

### Windows desktop
- Package a separate Windows 10+ desktop app using the same approved product routes and authentication/entitlement behavior.
- Include graceful network-loss/recovery, secure session handling, and a clear update mechanism.
- Do not claim Windows support until an installable package and smoke-test evidence exist.

### Security, privacy, and reliability
- HTTPS/TLS only; no mixed-content fallback.
- Use Android Keystore for device-held secrets where needed; never embed server secrets.
- Review WebView JavaScript bridges, navigation allowlists, file/content access, debugging flags, backups, exported components, and intent filters.
- Provide privacy policy, accurate Data Safety disclosures, account/data deletion flows where applicable, and UGC reporting/blocking/moderation paths for Inbox.
- Handle network loss with a useful message and retry/recovery path.
- Do not claim 24-hour stability until a continuous 24-hour soak test has actually run and logs/results are reviewed.

## Google Play and build gates
- Reconfirm current Play target API requirements immediately before release; keep compileSdk/AGP/Gradle/JDK/dependencies mutually compatible.
- Generate APKs for direct distribution and Android App Bundles for Play Store for both Mobile and TV.
- Verify 16 KB page-size compatibility for all native libraries/ABIs included in release.
- Run lint, unit tests, instrumentation tests, dependency/security scans, manifest checks, bundle/APK inspection, signing-certificate comparison, and install/upgrade tests.
- Complete TV quality checks, privacy/Data Safety disclosures, Play Billing policy review for any digital purchases, and closed-testing requirements applicable to the developer account.
- Keep release signing material out of Git and CI logs.

## Definition of done
No release build is delivered until every required feature has implementation evidence, automated checks pass, APK/AAB artifacts are inspected, signing/update compatibility is verified, and device testing is complete. Physical-device-only checks that cannot be run must be marked **NOT VERIFIED**, never assumed passed. The final report must list each requirement as PASS / FAIL / NOT VERIFIED with evidence and remaining blockers.

## Current status
- The branch is based on the existing `mainv` source, so the existing app code is copied into the replacement work branch.
- This document is a project control baseline; it is not evidence that implementation or tests are complete.
- No production website, production deployment, Firebase runtime data, production API, or distributed APK has been changed by this planning commit.
