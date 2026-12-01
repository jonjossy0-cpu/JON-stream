# JON Stream Plus — Source Integration Audit

Date: 2026-12-01  
Branch: `rebuild/jon-stream-plus-2026-12-01`  
Baseline: `mainv` (no production changes)

## Scope and safety

This is a read-only source audit recorded on the rebuild branch. It does not modify the production website, Firebase configuration/data, production APIs, existing distributed APKs, or the baseline branch. No Firebase runtime calls were made.

## Verified source integration points

### Mobile WebView

File: `android/app/src/mobile/java/com/jonstream/app/MainActivity.java`

- The app loads the packaged `index.html` through `WebViewAssetLoader` at `https://appassets.androidplatform.net/assets/index.html`.
- JavaScript and DOM storage are enabled.
- The current `shouldOverrideUrlLoading` returns `false` only for the local app-assets home URL. Other navigations are sent to Android `ACTION_VIEW`, which opens external browser/app handling.
- Therefore the current native navigation policy is a direct cause of Inbox leaving the app when the web page navigates to the Inbox domain.
- The Mobile Gradle task generates the packaged HTML from the repository-root `index.html`; editing the stale `android/app/src/main/assets/index.html` would not reliably change the Mobile build output.
- Existing WebView behavior must be preserved while adding a strict HTTPS host allowlist. The Inbox domain is `jon-stream-inbox.vercel.app`; authentication redirects and required subresources must be mapped before changing navigation policy.

### Radio player

File: repository-root `index.html`

Verified integration points:

- Audio element: `#radioPlayer`.
- Current station state: `currentStation`.
- Source selection: `loadRadioCurrentSource()`.
- Station selection: `selectStation(index)`.
- Playback: `playCurrent()`, `pauseRadio()`, `stopRadio()`.
- Transport: `previousStation()`, `nextStation()`, `stepRadioStation(direction)`.
- Player state events: `playing`, `pause`, `ended`, `waiting`, and `error`.
- Premium access is checked before selecting a premium station.

These are the correct JavaScript/native integration points for a Media3 bridge. The bridge must not duplicate station selection, bypass the Premium check, or independently fetch station catalogs. It must receive only the currently selected station's already-authorized playback URL and metadata, and it must synchronize play/pause/next/previous state with the existing page.

### Existing foreground service

File: `android/app/src/main/java/com/jonstream/app/BackgroundPlaybackService.java`

- The current service posts a generic ongoing notification.
- It does not own an ExoPlayer instance, MediaSession, queue, audio focus handling, or media action receivers.
- Both Mobile and TV activities currently start this generic service during app launch, not specifically after a user starts radio playback.
- This is not a complete background-audio implementation. Replacing it requires coordinated changes to service, manifest, Gradle dependencies, native bridge, and the existing HTML player. Do not merely add notification buttons that do not control the real player.

### Android TV

Files:
- `android/app/src/tv/AndroidManifest.xml`
- `android/app/src/tv/java/com/jonstream/app/MainActivity.java`

- TV is a Trusted Web Activity (TWA) launched at the existing GitHub Pages URL.
- The TV source has a separate activity and update-check logic; it must not be assumed identical to Mobile.
- The current TV navigation policy also opens non-local URLs externally. Inbox-in-app support therefore needs a deliberate TV-compatible navigation decision, not just a Mobile-only patch.
- The TV update checker points at the existing `mainv` update metadata. It must not be redirected to the rebuild branch or production metadata during development.

## Implementation order and hard gates

1. Map Inbox sign-in/session behavior and redirect hosts from the Inbox source before changing WebView navigation. Keep the Premium gate intact.
2. Implement one Media3 playback owner and a narrow JS bridge around the existing radio functions. Preserve existing station ordering, Premium checks, HLS behavior, reconnect logic, and visible controls.
3. Start the media foreground service only for user-initiated playback; stop/release it when playback is stopped. Use a real MediaSession and real transport callbacks.
4. Keep Mobile and TV changes isolated where their packaging/navigation architecture differs.
5. Only then update SDK/Gradle targets and release packaging after checking the wrapper, CI JDK, signing configuration, and flavor-specific target requirements.

## Not yet implemented or verified

- No application source code has been changed in this audit.
- No Media3 dependency or service has been added.
- Inbox has not yet been embedded.
- No APK/AAB has been built.
- No emulator or physical-device test has been run.
- No 24-hour stability test has been run.
- No signing-key or published-package upgrade compatibility has been verified.

All items above remain explicit release blockers until supported by build/test evidence.
