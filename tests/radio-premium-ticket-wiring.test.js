const test = require("node:test");
const assert = require("node:assert/strict");
const fs = require("node:fs");
const path = require("node:path");

const html = fs.readFileSync(path.join(__dirname, "..", "index.html"), "utf8");

test("Radio sync preserves an explicit private Premium channel key", () => {
  assert.match(html, /premiumChannelId:\[x\.premiumChannelId,x\.playbackChannelId,x\.channelId\]\.find\(v=>typeof v==='string'&&v\.trim\(\)\)\|\|''/);
  assert.match(html, /const channelId=requestedStation\.premiumChannelId\|\|requestedStation\.playbackChannelId\|\|requestedStation\.channelId\|\|''/);
});

test("fresh Radio metadata takes precedence over bundled rows with the same URL", () => {
  assert.match(html, /const merged=\[\.\.\.incoming,\.\.\.stations\]/);
  assert.match(html, /const k=String\(x\.url\|\|''\)\.trim\(\)/);
});

test("Radio Premium authorization remains server-ticket based and Free stations keep the existing path", () => {
  assert.match(html, /if\(isPremium&&!ticketPlayback\)/);
  assert.match(html, /window\.jonGetPremiumPlaybackUrl\(requestedStation\)/);
  assert.match(html, /currentStation=ticketPlayback\?/);
  assert.match(html, /accessTier:String\(x\.accessTier\|\|'free'\)\.toLowerCase\(\)==='premium'\?'premium':'free'/);
});
