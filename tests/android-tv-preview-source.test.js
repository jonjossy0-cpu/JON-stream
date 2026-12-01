const test = require("node:test");
const assert = require("node:assert/strict");
const fs = require("node:fs");
const path = require("node:path");

const root = path.resolve(__dirname, "..");
const read = file => fs.readFileSync(path.join(root, file), "utf8");
const rootHtml = read("index.html");
const tvHtml = read("android/app/src/main/assets/index.html");
const tvManifest = read("android/app/src/tv/AndroidManifest.xml");
const tvActivity = read("android/app/src/tv/java/com/jonstream/app/MainActivity.java");
const gradle = read("android/app/build.gradle");

test("TV packages the current Plus HTML source without dropping TV-only UX", () => {
  assert.equal(tvHtml, rootHtml, "TV fallback HTML must stay synchronized with the approved Plus source");
  assert.match(tvHtml, /jonGetEthiopianDate/);
  assert.match(tvHtml, /Intl\.DateTimeFormat\("am-ET-u-ca-ethiopic"/);
  assert.match(tvHtml, /jonCreateAdvancedPin/);
  assert.match(tvHtml, /jonStreamParentalPin/);
  assert.match(tvHtml, /tvFullscreenPrevious/);
  assert.match(tvHtml, /tvFullscreenNext/);
  assert.match(tvHtml, /jonInboxNavLink/);
  assert.match(tvHtml, /jonPremiumPlaybackEnforcement/);
});

test("TV app launches the branch-packaged WebView instead of the old GitHub Pages TWA", () => {
  assert.match(tvManifest, /android:name="\.MainActivity"/);
  assert.match(tvManifest, /android:name="android\.intent\.category\.LEANBACK_LAUNCHER"/);
  assert.doesNotMatch(tvManifest, /trusted\.LauncherActivity/);
  assert.doesNotMatch(tvManifest, /jonjossy0-cpu\.github\.io/);
  assert.match(tvActivity, /HOME = "https:\/\/appassets\.androidplatform\.net\/assets\/index\.html"/);
  assert.match(tvActivity, /loadHome\(\)/);
});

test("TV keeps native remote, clock, immersive playback and screen-awake behavior", () => {
  for (const marker of [
    "dispatchKeyEvent(KeyEvent event)",
    "moveFocus(String direction)",
    "addDigit(int digit)",
    "channelStep(int direction)",
    "mediaKey(String action)",
    "CURRENT_VERSION_CODE = 9",
    "FLAG_KEEP_SCREEN_ON",
    "onShowCustomView",
    "onHideCustomView",
    "ethiopiaTime",
    "utcTime"
  ]) assert.ok(tvActivity.includes(marker), "missing TV behavior: " + marker);
});

test("TV Premium API origin is explicit and fail-closed for packaged WebView", () => {
  assert.match(gradle, /project\.findProperty\("jonPremiumApiOrigin"\)/);
  const tvFlavor = gradle.slice(gradle.indexOf("        tv {"), gradle.indexOf("    signingConfigs"));
  assert.match(tvFlavor, /buildConfigField "String", "JON_PREMIUM_API_ORIGIN"/);
  assert.match(tvActivity, /BuildConfig\.JON_PREMIUM_API_ORIGIN/);
  assert.match(tvActivity, /window\.JON_PREMIUM_API_ORIGIN=/);
});

test("TV Inbox opens in a separate in-app WebView while Home radio stays alive", () => {
  assert.match(tvActivity, /private WebView inboxWebView/);
  assert.match(tvActivity, /private void openInboxInApp\(Uri uri\)/);
  assert.match(tvActivity, /jon-stream-inbox\.vercel\.app/);
  assert.match(tvActivity, /Keep the Home WebView alive underneath Inbox/);
  assert.match(tvActivity, /inboxLayer\.bringToFront\(\)/);
  assert.match(tvActivity, /closeInboxInApp\(\)/);
  assert.match(tvActivity, /inboxWebView\.onPause\(\)/);
  assert.match(tvActivity, /inboxWebView\.onResume\(\)/);
  assert.match(tvActivity, /inbox_webview_state/);
});

test("TV Inbox media permissions are limited to the official Inbox origin", () => {
  assert.match(tvActivity, /if \(!isInboxUrl\(request\.getOrigin\(\)\)\)/);
  assert.match(tvActivity, /PermissionRequest\.RESOURCE_AUDIO_CAPTURE/);
  assert.match(tvActivity, /PermissionRequest\.RESOURCE_VIDEO_CAPTURE/);
  assert.match(tvActivity, /Manifest\.permission\.RECORD_AUDIO/);
  assert.match(tvActivity, /Manifest\.permission\.CAMERA/);
  assert.match(tvActivity, /onShowFileChooser/);
  assert.match(tvActivity, /onRequestPermissionsResult/);
  assert.match(tvManifest, /android\.permission\.CAMERA/);
  assert.match(tvManifest, /android\.permission\.RECORD_AUDIO/);
  assert.match(tvManifest, /android\.hardware\.camera\.any.*required="false"/);
  assert.match(tvManifest, /android\.hardware\.microphone.*required="false"/);
});


test("TV debug Preview build does not contact the production mainv updater", () => {
  const check = tvActivity.slice(tvActivity.indexOf("private void checkForUpdate()"), tvActivity.indexOf("private void showUpdateDialog("));
  assert.match(check, /if \(BuildConfig\.DEBUG\) return;/);
  assert.match(check, /UPDATE_URL/);
  assert.match(tvActivity, /UPDATE_URL = "https:\\/\\/raw\\.githubusercontent\\.com\\/jonjossy0-cpu\\/JON-stream\\/mainv\\/android\\/update\\.json"/);
});
