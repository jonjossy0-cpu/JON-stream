# JON Stream Plus — Acceptance Matrix

| Area | Acceptance requirement | Evidence required | Status |
|---|---|---|---|
| Source baseline | Existing JON Stream code and assets copied from `mainv` into isolated replacement branch | Branch ancestry and diff | BASELINED |
| Mobile identity | Preserve `com.jonstream.app` for in-place upgrade | Manifest/build inspection | NOT VERIFIED |
| TV identity | Preserve `com.jonstream.tv` for in-place upgrade | Manifest/build inspection | NOT VERIFIED |
| Signing | Release certificate matches installed legacy app | Compare signing certificate fingerprints | NOT VERIFIED |
| Minimum OS | Android 8 / API 26 | Gradle + manifest inspection | FAIL (baseline minSdk 23) |
| Target API | Current Play target requirements met | Gradle + Play policy check | FAIL / MIGRATION REQUIRED (baseline mobile target 35; TV target 35) |
| Media engine | Media3 ExoPlayer integrated | Dependency + implementation + tests | NOT IMPLEMENTED |
| Background radio | MediaSessionService, audio focus, notification controls, lock-screen/app-switch continuity | Automated and physical-device tests | NOT IMPLEMENTED |
| Inbox | In-app only; no Chrome launch for Inbox | Navigation tests on mobile and TV | FAIL (baseline mobile launches external VIEW for non-home URLs) |
| Premium | Existing verified Premium entitlement retained | Auth/entitlement integration tests without production mutation | NOT VERIFIED |
| Stream security | No private stream URL/secret leakage; short-lived server authorization | Static/API security review and negative tests | FAIL / DESIGN REQUIRED (baseline public catalog/ticket fallback needs remediation) |
| Background images | Crop / Zoom / Stretch / Fit, no unintended crop, efficient preload | UI tests + memory/performance profile | NOT VERIFIED |
| Welcome | Time-aware greeting and ~2-second splash | UI tests | NOT IMPLEMENTED |
| TV UX | D-pad, Back, overscan, launcher banner/icon, landscape | TV emulator + physical device | NOT VERIFIED |
| Windows | Windows 10+ packaged app and smoke tests | Installer/package and Windows test log | NOT IMPLEMENTED |
| Privacy | Privacy policy, Data Safety, deletion disclosures and flows | Policy checklist + app tests | NOT VERIFIED |
| Inbox UGC safety | Terms, report/block/moderation and abuse handling | Feature audit + tests | NOT VERIFIED |
| AAB | Mobile and TV AAB generated and inspected | Bundletool/Play validation | NOT IMPLEMENTED |
| 16 KB | All packaged native libraries compatible | APK/AAB native library inspection and runtime test | NOT VERIFIED |
| Upgrade | Legacy install upgrades without uninstall/data loss | Device install/upgrade test | NOT VERIFIED |
| 24-hour soak | Continuous test with no crash, playback stall, memory leak, or stuck service | Timestamped logs and monitoring summary | NOT RUN |
| Production isolation | No production/Firebase/API/old APK mutation | Git diff and change log | PASS FOR CURRENT PLANNING COMMIT |

A PASS must have a concrete artifact, command output, test log, or device observation. A code comment or successful legacy CI run is not sufficient.
