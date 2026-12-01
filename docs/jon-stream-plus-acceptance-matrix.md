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
| Premium server config | Ticket secret and private catalog provisioned securely | Separate Preview Firebase project, matching service-account project ID, ticket secret and controlled end-to-end tests | BLOCKED — Preview secret entries exist but values were not decrypted; no `JON_PREVIEW_FIREBASE_PROJECT_ID` is configured. New Preview guard refuses all Firebase Admin access until an isolated project is explicitly configured |
| Background images | Crop / Zoom / Stretch / Fit and efficient preload | UI + performance tests | NOT VERIFIED |
| Welcome | Time-aware greeting and ~2-second splash | Source review and device timing test | CODED — device timing pending |
| TV web source parity | TV app must load current Plus HTML locally and preserve TV-only behavior | TV asset parity test, native WebView launch, remote/clock/fit tests | PARTIAL — TV asset matches root HTML; local WebView manifest and TV debug APK/AAB build PASS. Physical TV remote/overscan/playback tests remain |
| TV UX | D-pad, focus, Back, overscan, banner, playback | Android TV emulator/physical-device tests | PARTIAL — native remote keys, D-pad, Back, fullscreen, clock, screen-awake, and banner are present; hardware behavior unverified |
| Debug APKs | Separate Mobile and TV debug APKs build | CI artifacts from run 46703720319 | PASS — latest Mobile and TV debug APK artifacts generated; TV artifact packages the local WebView launcher |
| Debug AABs | Separate Mobile and TV debug AABs build | CI artifacts from run 46703720319 | PASS — latest Mobile and TV debug AAB artifacts generated |
| 16 KB native libraries | Every packaged native library meets 16 KB page-size rules | Inspect all four APK/AAB artifact ZIP entries for `lib/**.so` | N/A FOR LATEST DEBUG ARTIFACTS — inspected Mobile/TV APKs and AABs contain no native `.so` libraries; repeat on final signed release artifacts |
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




## Final Android TV + Preview safety validation — 2026-12-01

- TV now uses the branch-packaged local WebView instead of the old GitHub Pages TWA. TV HTML equals root Plus HTML; native D-pad/remote/clock/fullscreen behavior remains. TV Inbox uses a separate WebView overlay so Home Radio remains underneath; camera/microphone grants are restricted to the official Inbox HTTPS origin.
- Premium/source workflow `46703720450` PASS — 37/37 Node tests and 28 inline scripts syntax-checked.
- Android Build `46703720319` PASS — Mobile APK/AAB and TV APK/AAB debug artifacts generated. Security Audit `46703720324` PASS. Dependency Review `46703720342` PASS.
- All four latest debug APK/AAB packages were downloaded and inspected; no native `.so` libraries were present. This check is N/A for these exact artifacts; repeat on final signed releases.
- Latest Preview deployment `dpl_A6XCdF3EDYz2CusTVEgCKnjG1rfh` READY for commit `0f622257cb99e873c001ed084b66f190e7b5f2f6`: `https://jon-stream-cqamn32jd-jonjossy0-5772.vercel.app`. SSO protection remains enabled.
- Preview API isolation is implemented: Preview/debug clients disable Firebase Auth, Storage, Analytics and public-data requests unless an isolated Preview config is explicitly enabled. Vercel Preview has secret entries for `FIREBASE_SERVICE_ACCOUNT_JSON` and `PREMIUM_PLAYBACK_TICKET_SECRET`; values were not decrypted. `JON_PREVIEW_FIREBASE_PROJECT_ID` and `JON_PREVIEW_API_ENABLED` are absent, and the server guard rejects Preview Admin initialization until an isolated project ID matches the service account. No Firebase API calls or quota-consuming checks were made.
- TV Inbox auth/media/call flows, physical Mobile/TV tests, 24-hour stability, release signing, Play Console compliance, and Windows remain outstanding.

| Preview Firebase isolation | Preview/debug must never connect to Production Firebase Auth, Storage or Firestore | HTML preview-mode guard, Android debug query flag, server Admin project-ID guard, static CI tests | CODED + CI PASS — Preview/debug client Firebase is disabled unless an isolated Preview web config is explicitly enabled; Admin rejects missing/mismatched/Production project IDs. Separate Preview Firebase project still required |

## Latest Preview isolation validation

- Code commit `c5d45cc310bb48ea0c20eb57ef221f5a539e5858`: Premium/Preview tests `46708230542` PASS (41/41 Node tests; 28 inline scripts syntax-checked); Security Audit `46708230516` PASS; Dependency Review `46708230533` PASS; Android Build `46708230608` PASS (four debug artifacts).
- Both Mobile and TV debug APKs identify as Preview before page scripts execute. The TV packaged HTML matches root HTML exactly after the latest Preview safety changes.
- No Firebase credentials were decrypted; no endpoint, Firestore, trial, or Production service was called. Preview runtime remains disabled until a separate Firebase project is configured.
- Latest Preview deployment: `dpl_A6XCdF3EDYz2CusTVEgCKnjG1rfh` READY, commit `0f622257cb99e873c001ed084b66f190e7b5f2f6`, URL `https://jon-stream-cqamn32jd-jonjossy0-5772.vercel.app`. Temporary access link is provided separately to the user; it is not stored in repository files.
