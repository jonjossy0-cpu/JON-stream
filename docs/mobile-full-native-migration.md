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
