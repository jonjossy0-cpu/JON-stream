# JON Stream Mobile Native — gap completion report
Date: 2026-12-03

## Result

**NOT COMPLETE — not safe to release or replace the current Mobile 7.4 APK.**

This is a source-level audit of the current Preview branch against the legacy `mainv` app and the separate JON Stream Inbox repository. It is not a claim of runtime or physical-device acceptance. No production service, Firebase data, Vercel environment, Android TV code, or existing APK was changed or tested.

## Exact source revisions inspected

- Main app repository: `jonjossy0-cpu/JON-stream`
- Native Preview branch: `preview/mobile-full-native-rebuild`
- Preview branch head: `592bf3666e18369bbc4c1eb371d19042812265da`
- Legacy behavior reference: `mainv`, `index.html` blob `e208b10135872a38ac49be8290ee82a332b3adde`
- Draft PR: #348, open, draft, not merged; head `592bf3666e18369bbc4c1eb371d19042812265da`
- Separate Inbox repository: `jonjossy0-cpu/jon-stream-inbox`, branch `main`, tree `a0bae2787ceb647b9c56f27628b3bfbf568b45f0`
- Inbox UI: `app/page.tsx` blob `80724cd5976cb16cf15d1d98d07625b7b5fe082e`
- Inbox Auth gate: `components/auth-gate.tsx` blob `38cdb197311160a3c7b6207a1bc1d8e8e79812cb`

## Feature parity status

| Feature group | Legacy/source evidence | Native Preview status | Release status |
|---|---|---|---|
| Launcher / Home | Legacy Home and WebView bridge remain in Mobile `MainActivity` | Native shell is a separate non-launcher Activity | **Blocked** |
| Brand / backgrounds | Legacy HTML includes background implementation and controls | Native shell has no equivalent photo background/control migration | **Missing** |
| Live TV catalogue | Legacy Admin-managed catalogue; user-approved count is 287 | Bundled Native JSON contains 50 TV rows; remote merged catalogue is not wired into the screen | **Missing** |
| Radio catalogue | Legacy app-data source | Bundled Native JSON contains 17 Radio rows; remote merged catalogue is not wired into the screen | **Missing** |
| TV / Radio favorites and filters | Legacy persistence keys include `jonTVFavorites` and `jonRadioFavorites` | Native favorites are separate local preferences; legacy state is not migrated | **Partial** |
| TV player | Legacy player has source selection, quality, fit modes and other controls | Media3 player foundation exists; full control parity is absent | **Partial** |
| Stream compatibility / failover | Legacy supports multiple stream types and source alternatives | Native rejects non-HTTPS sources; some legacy HTTP-only rows cannot play; queue/index mapping and retry behavior need more work | **Blocked** |
| Radio background playback | Legacy bridge and Radio service | Two independent playback services/sessions remain; native and legacy ownership is not unified | **Partial / risk** |
| Player controls | Legacy quality, subtitle/audio, speed, resize modes, PiP and related controls | Native implementation does not provide full parity for these controls | **Missing / partial** |
| Account / registration | Legacy Firebase email/password and Google flows | Native Firebase Android configuration and native sign-in implementation are absent | **Missing** |
| Email verification | Legacy verification gate | No native lifecycle integrated with Firebase Auth and protected APIs | **Missing** |
| Premium / 3-day trial | Existing Vercel subscription contract | Native flow not integrated; status endpoint must not be called casually because it can initialize a trial | **Missing** |
| One-device session | Existing backend session contract | Native API client exists but is not wired to a completed native Auth lifecycle | **Partial** |
| Inbox entry / in-app browser | Separate Inbox app and user requirement that it must stay in-app | No Native Inbox screen or embedded in-app Inbox route | **Missing** |
| Inbox feature set | Separate repository includes chat, message actions, groups, media, stories, presence, typing, calls, blocks/reports, device passcode and Premium routes | None of these screens/workflows is integrated into the Native shell | **Missing in Native app** |
| Inbox backend security | Firebase ID-token verification, verified-email enforcement, server-side Premium lookup and transaction-local user context exist in source | Actual deployed Preview database policies/storage configuration and end-to-end behavior have not been verified here | **Source exists; runtime unverified** |
| Ads / sponsored content | Legacy sponsor carousel/fullscreen preferences and related UI | Native ad/sponsor parity is absent | **Missing** |
| Settings | Legacy theme, mode, volume, data-saver and diagnostics preferences | Native theme/mode only; settings are not migrated or synchronized | **Partial** |
| Parental control / PIN | Legacy controls | Native flow absent | **Missing** |
| Recently watched / My List / reorder | Legacy behavior and user requirements | Native equivalents absent | **Missing** |
| Cast / share / language | Legacy/device capabilities and user requirements | Native equivalents absent or unverified | **Missing** |
| System media controls | Legacy media behavior | Native MediaSession foundation exists, but full artwork/metadata/lock-screen acceptance is not established | **Partial** |
| Offline / loading / error recovery | Legacy behavior | Native end-to-end states and acceptance are not established | **Unverified** |
| Accessibility / remote / keyboard | Legacy controls and Android input paths | Full Native interaction parity is not established | **Unverified** |
| Performance / stability | User requires no playback lag and no regressions | No physical-device acceptance run has been performed | **Not tested** |

## Inbox repository audit

The separate Inbox repository is not an empty placeholder. Its source tree includes:
- Firebase-backed identity/session routes and verified-email checks.
- Server-side Premium entitlement lookup.
- Chat, messages, message edits/deletes/forwards, media, typing and presence routes.
- Group/member routes.
- Audio/video call and WebRTC signaling routes.
- Stories, views and reactions.
- Block/report routes.
- Device-scoped passcode routes.
- Database migration files through `015_device_scoped_passcodes.sql`.

However, these are **Inbox web-app/backend source features**, not a completed Native Android Inbox integration. The Native shell currently has no Inbox navigation or native Inbox UI. The Inbox UI AuthGate source visibly implements email/password sign-in and verification; Google sign-in is not present in that component. The native app still needs a secure bridge that uses the same Firebase UID/token and preserves the existing Premium rules. Do not create a second account system.

The Inbox repository's `docs/neon-rls-review.md` describes release blockers and is older than some of the later migrations. The current `lib/inbox-server.ts` sets transaction-local `app.firebase_uid` and `app.user_id` context and checks the policy user function, but the deployed database role, policies, storage integration, and real media object lifecycle cannot be proven from source files alone. Treat deployed runtime security and media storage as **unverified**, not complete.

## Specific engineering blockers that prevent a safe completion claim

1. **No approved Native Firebase Android setup** is present in this branch: no checked-in Android Firebase config, no verified native app registration evidence, and no approved Google OAuth client configuration. Do not invent these values.
2. **No approved Native Preview API origin** is configured. The native API client is intentionally dormant unless a Preview origin is explicitly supplied. Do not substitute Production.
3. **The Native catalog screen reads bundled JSON**, not the Admin-managed live catalogue. The bundle is 50 TV and 17 Radio rows, not the full live data.
4. **Legacy HTTP stream support is unresolved.** Do not enable global cleartext traffic as a shortcut.
5. **Playback lifecycle is split** between `NativePlaybackService` and `RadioPlaybackService`; ownership, background behavior, notification behavior and player handoff need one tested model.
6. **Native account, subscription, Inbox, ad, settings and parental-control features are not implemented/integrated.**
7. **No device-level test evidence exists** for playback, source failover, calls, background lifecycle, performance, audio focus, remote/keyboard input, or migration of existing preferences.

## Required completion gates

A feature is not complete merely because a button or screen exists. Each row must pass all applicable gates:
1. Legacy trigger and behavior identified.
2. Native UI and navigation/back behavior implemented.
3. State and persistence compatibility implemented.
4. Backend/auth/entitlement contract integrated without direct Firestore access.
5. Loading, empty, error and offline states implemented.
6. Accessibility, remote and keyboard behavior checked.
7. Automated/source tests pass.
8. Preview integration tests pass against an approved isolated Preview backend.
9. Physical-device tests pass.
10. Rollback to existing Mobile 7.4 remains verified.

## Work performed for this report

- Re-checked PR #348 and its current head; it remains open and draft.
- Inspected the current Mobile manifest and launcher declaration; the WebView `MainActivity` remains the launcher and the Native shell remains non-launcher.
- Counted the checked-in Native bundled catalog: 50 TV and 17 Radio entries.
- Inspected the legacy `mainv` app source and Native catalog/Home source.
- Located and inspected the separate private Inbox repository and its UI, Auth gate, key API routes, Premium lookup, Firebase verification, server transaction context and migration inventory.
- Made no app-code, Production, Firebase, database, Vercel environment, Android TV, or APK changes in this audit.

## Final decision

**Do not publish, merge, or switch the Mobile launcher to the Native shell.** The requested feature set has not been completed. The remaining work is implementation plus isolated Preview and physical-device verification; it cannot honestly be reported as complete from the current source state.
