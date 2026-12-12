const test = require("node:test");
const assert = require("node:assert/strict");
const fs = require("node:fs");
const path = require("node:path");

const html = fs.readFileSync(path.join(__dirname, "..", "index.html"), "utf8");

test("Premium Radio requires a verified server-issued playback ticket", () => {
  assert.match(html, /if\(isPremium&&!ticketPlayback\)/);
  assert.match(html, /window\.jonGetPremiumPlaybackUrl\(requestedStation\)/);
  assert.match(html, /currentStation=ticketPlayback\?/);
  assert.match(html, /Sign in with a verified email first/);
});

test("Radio metadata carries only an explicit private catalog channel identifier", () => {
  assert.match(html, /premiumChannelId:\[x\.premiumChannelId,x\.playbackChannelId,x\.channelId\]\.find\(v=>typeof v==='string'&&v\.trim\(\)\)\|\|''/);
  assert.match(html, /const channelId=String\(requestedStation\.premiumChannelId\|\|requestedStation\.playbackChannelId\|\|requestedStation\.channelId\|\|''\)\.trim\(\)/);
});

test("fresh Firestore Radio metadata takes precedence over bundled entries", () => {
  assert.match(html, /const merged=\[\.\.\.incoming,\.\.\.stations\]/);
});

test("Premium Radio bypasses the native raw-URL queue and uses the ticketed WebView URL", () => {
  assert.match(html, /String\(currentStation\.accessTier\|\|"free"\)\.toLowerCase\(\)!=="premium" && !window\.__jonNativeRadioFallback/);
  assert.match(html, /let playableStations=stations\.filter\(station=>\s*String\(station\.accessTier\|\|"free"\)\.toLowerCase\(\)!=="premium"\s*\)/);
  assert.match(html, /backupUrls:\[\],backupStreams:\[\],backupUrl:"",gatewayUrl:"",gatewayURL:"",proxyUrl:"",proxyURL:"",hlsGateway:"",hlsUrl:""/);
});

test("subscription status and playback-ticket requests resolve against the active deployment", () => {
  assert.match(html, /new URL\("\/api\/subscription\/status",window\.location\.origin\)/);
  assert.match(html, /new URL\("\/api\/subscription\/playback-ticket",window\.location\.origin\)/);
});
