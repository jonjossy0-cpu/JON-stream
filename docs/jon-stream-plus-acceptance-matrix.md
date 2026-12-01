# JON Stream Plus — Acceptance Matrix

Last updated: 2026-12-01  
Working branch: `rebuild/jon-stream-plus-2026-12-01`  
PR #339 remains Draft and unmerged.

| Area | Acceptance requirement | Evidence required | Current status |
|---|---|---|---|
| Source baseline | Rebuild is isolated from `mainv` | Branch ancestry and PR diff | PASS — isolated branch |
| Mobile identity | Preserve `com.jonstream.app` | `android/app/build.gradle` flavor config | PASS — static source check |
| TV identity | Preserve `com.jonstream.tv` | `android/app/build.gradle` flavor config | PASS — static source check |
| Signing | Release certificate matches the currently published apps | Compare verified SHA-256 signing fingerprints | BLOCKED — existing signing key/certificate not supplied or verified |
| Minimum OS | Android 8 / API 26 | Gradle configuration | PASS — minSdk 26 |
| Target API | Mobile API 36; TV API 34 | Gradle configuration and current Play target rules | PASS — configured in source; Play Console review still required |
| Mobile media engine | Media3 ExoPlayer + HLS + MediaSessionService | Dependencies, source, successful debug build | PASS — code/build only |
| Native service command hardening | App-originated commands signed by Android Keystore; untrusted MediaSession controllers rejected | Source review + successful CI compile + negative runtime tests | IMPLEMENTED — CI/device verification pending |
| Background radio | Audio focus, lock-screen controls, app-switch continuity, HLS, lifecycle | Physical-device test logs | NOT VERIFIED — no physical device test |
| Radio recovery | Existing retry path receives native playback errors | Source integration review + device network-loss test | CODED — device test pending |
| Inbox | Opens in-app without Chrome; auth and media remain functional | Navigation/auth/session/upload/call device tests | PARTIAL — in-app WebView code exists; auth redirects and device flows unverified |
| Premium radio security | Native playback must require server-issued channel ticket; client tier flags/raw URLs are not trusted | Ticket API + HLS gateway integration and negative Free-user tests | PARTIAL — Mobile/root client now requests a verified-user ticket and accepts only same-origin /api/hls ticket URLs; no raw-URL fallback. Preview API configuration and end-to-end Free/Premium tests remain blocked |
| Premium server config | Ticket secret and private catalog provisioned securely | Approved Preview configuration and private catalog readiness evidence | BLOCKED — Mobile build requires -PjonPremiumApiOrigin=https://<approved-preview-host>; ticket secret/catalog not verified. Endpoint not called because it can read/write Firestore and create trial state |
| Background images | Crop / Zoom / Stretch / Fit and efficient preload | UI + performance tests | NOT VERIFIED |
| Welcome | Time-aware greeting and ~2-second splash | Source review and device timing test | CODED — device timing pending |
| TV web source parity | TV app must load an approved Preview JON Stream Plus source and preserve TV-only behavior | Feature-by-feature port, preserve TV PIN/calendar/clock/fit and TWA fallback, then run TV build/device tests | BLOCKER — TV is a TWA whose manifest still launches the existing GitHub Pages URL; packaged asset is fallback, not the TWA's active page. No approved Preview TWA URL supplied; no Production URL changed |
| TV UX | D-pad, focus, Back, overscan, banner, playback | Android TV emulator/physical-device tests | PARTIAL — existing D-pad code and banner are present; hardware behavior unverified |
| Debug APKs | Separate Mobile and TV debug APKs build | CI artifacts from run 46697727046 | PASS — Mobile and TV debug APK artifacts generated; TV TWA still launches the existing GitHub Pages URL, so do not use it as a Preview test |
| Debug AABs | Separate Mobile and TV debug AABs build | CI artifacts from run 46697727046 | PASS — Mobile and TV debug AAB artifacts generated |
| 16 KB native libraries | Every packaged native library meets 16 KB page-size rules | Inspect APK/AAB ZIP entries for `lib/**.so` | N/A FOR INSPECTED DEBUG ARTIFACTS — no native `.so` entries in either APK or either AAB; repeat on final release artifacts |
| Release packages | Signed Mobile/TV APK and AAB | Release build and Play Console signature verification | BLOCKED — signing key/certificate not verified; release workflow intentionally skipped on PR |
| Privacy and Data Safety | Policy, SDK disclosure, deletion flows | Policy checklist and app/device tests | NOT VERIFIED |
| Inbox UGC safety | Terms, report/block/moderation and abuse handling | Feature audit and end-to-end tests | NOT VERIFIED |
| Billing | Play Billing compliance and Ethiopia availability/eligibility | Play Console account/country check and payment test | NOT VERIFIED |
| Upgrade | Existing install upgrades without uninstall/data loss | Physical-device install/upgrade test and signature comparison | NOT VERIFIED |
| 24-hour soak | Continuous run without crash, stall, leak, or stuck service | Timestamped device logs and resource observations | NOT RUN |
| Windows | Windows 10+ package after both Android variants pass | Installer and Windows smoke tests | NOT STARTED — intentionally deferred |
| Production isolation | No production/Firebase/API/old APK mutation | PR diff and workflow scope | PASS — this work stayed on the rebuild branch |

## Current CI evidence

- Evening continuation audit commit `55c84a3034309e8d74661e5d79ed253dd133b429` updated the source-integration audit with the confirmed Premium ticket and TV source gaps. No runtime code, backend route, Firebase data, Vercel configuration, or production artifact was changed by that documentation commit.
- Cross-branch inspection confirmed that the ticket API and HLS/Worker validation code are present on this rebuild branch, but the rebuild root HTML does not request tickets. The older feature branch's helper assumes `window.location.origin`, which is not a valid API base for the packaged `appassets.androidplatform.net` Mobile WebView. It was not copied blindly.
- The ticket API was not called: it performs Firestore reads and may create a trial record. No Firebase quota was consumed by this audit.

- Latest code commit in this work sequence: `6f9f5ac0dc9e6762df65e45b11cc6309c6c0fafa`.
- The previous completed CI run `46678771293` built four debug artifacts successfully and passed Security Audit, Dependency Review, and Premium playback authorization tests.
- A new CI cycle for the latest radio-service hardening commit was triggered: build run `46680795655` (build in progress), security audit `46680795673` (CodeQL in progress), dependency review `46680795638` (PASS), Premium tests `46680796077` (PASS). The build and CodeQL results must be polled before calling the latest code validated.

A PASS requires a concrete artifact, command output, test log, or device observation. Source presence alone is not a runtime test. Debug artifacts are not release deliverables.


## Latest Mobile ticket integration validation

- PR head `4c652087ec605a76c831e749456e93be091f5f8c`: Premium authorization workflow `46696447123` PASS — 29/29 Node tests, including six new Premium client source regression tests; 27 inline JavaScript scripts syntax-checked.
- Security Audit `46696446748` PASS; Dependency Review `46696446716` PASS.
- Android build `46696446849` was in progress at the time of this update. Release job was skipped as designed because PR #339 is Draft.
- Packaged Mobile Premium playback is intentionally disabled until a Preview API origin is explicitly supplied to the Mobile build. No Production API origin is hardcoded.
- No Firebase runtime calls, ticket endpoint calls, Firestore reads/writes, or quota-consuming checks were performed.


## TV TWA launch safety

- Manifest review confirms the TV TWA default URL remains `https://jonjossy0-cpu.github.io/JON-stream/`. The branch does not modify the live GitHub Pages target.
- The TV debug artifact is not a Preview-ready build until its TWA launch URL is redirected to an approved Preview host. Do not install it as a test of branch HTML while it still launches the existing site.
- The TV packaged asset is retained as fallback; the TV Activity's native clock injection, update checker, D-pad behavior, and TV-only HTML behavior still require a feature-by-feature integration plan.


- The Vercel Git deployment context was inspected for the linked `jon-stream` project. No Preview deployment exists for branch `rebuild/jon-stream-plus-2026-12-01` (zero matching Preview deployments). No deployment was created because Preview deployment was not explicitly requested.
