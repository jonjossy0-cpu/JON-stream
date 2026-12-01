const test = require("node:test");
const assert = require("node:assert/strict");
const fs = require("node:fs");
const path = require("node:path");

const root = path.resolve(__dirname, "..");
const html = fs.readFileSync(path.join(root, "index.html"), "utf8");
const gradle = fs.readFileSync(path.join(root, "android/app/build.gradle"), "utf8");
const activity = fs.readFileSync(path.join(root, "android/app/src/mobile/java/com/jonstream/app/MainActivity.java"), "utf8");
const tvActivity = fs.readFileSync(path.join(root, "android/app/src/tv/java/com/jonstream/app/MainActivity.java"), "utf8");

function between(source, start, end) {
  const from = source.indexOf(start);
  assert.ok(from >= 0, "missing source marker: " + start);
  const to = source.indexOf(end, from + start.length);
  assert.ok(to > from, "missing end marker: " + end);
  return source.slice(from, to);
}

test("Premium radio Firebase mapping preserves canonical server channel identifiers", () => {
  const mapping = between(html, "if(Array.isArray(remote.radio))", "const merged=[...stations,...incoming]");
  for (const field of ["id", "premiumChannelId", "playbackChannelId", "channelId"]) {
    assert.match(mapping, new RegExp(field + ":x\\." + field));
  }
});

test("Premium ticket requests require a verified Firebase user and ID token", () => {
  const helper = between(html, "window.jonGetPremiumPlaybackUrl=async channel=>", "const $=id=>document.getElementById(id)");
  assert.match(helper, /auth\.currentUser/);
  assert.match(helper, /user\.emailVerified/);
  assert.match(helper, /await user\.getIdToken\(\)/);
  assert.match(helper, /Authorization":"Bearer "\+token/);
  assert.match(helper, /method:"POST"/);
});

test("Packaged Mobile requires an explicitly configured HTTPS Preview API origin", () => {
  const helper = between(html, "window.jonGetPremiumPlaybackUrl=async channel=>", "const $=id=>document.getElementById(id)");
  assert.match(helper, /window\.location\.hostname==="appassets\.androidplatform\.net"/);
  assert.ok(helper.includes('const githubPages=/(^|\\\\.)github\\\\.io$/i.test(window.location.hostname);'));
  assert.match(helper, /\(packagedApp\|\|githubPages\)\?configuredOrigin:window\.location\.origin/);
  assert.match(helper, /if\(!apiOrigin\)throw new Error/);
  assert.match(helper, /parsedOrigin\.protocol!=="https:"/);
  assert.match(gradle, /project\.findProperty\("jonPremiumApiOrigin"\)/);
  assert.match(gradle, /buildConfigField "String", "JON_PREMIUM_API_ORIGIN"/);
  assert.match(activity, /BuildConfig\.JON_PREMIUM_API_ORIGIN/);
  assert.match(activity, /window\.JON_PREMIUM_API_ORIGIN=/);
});

test("Premium playback accepts only a ticketed same-origin HLS gateway URL", () => {
  const helper = between(html, "window.jonGetPremiumPlaybackUrl=async channel=>", "const $=id=>document.getElementById(id)");
  assert.match(helper, /playback\.origin!==parsedOrigin\.origin/);
  assert.match(helper, /playback\.pathname!=="\/api\/hls"/);
  assert.match(helper, /playback\.searchParams\.get\("channelId"\)/);
  assert.match(helper, /playback\.searchParams\.get\("ticket"\)/);
  assert.doesNotMatch(helper, /return\s*\{\s*url:\s*source/);
});

test("Premium station selection obtains a ticket before native playback", () => {
  const selection = between(html, "async function selectStation(index,ticketPlayback", "function pauseRadio()");
  assert.match(selection, /if\(isPremium&&!ticketPlayback\)/);
  assert.match(selection, /await getPremiumPlaybackUrl\(requestedStation\)/);
  assert.match(selection, /selectStation\(index,true,securePlayback\.url/);
  assert.match(selection, /jonPremiumOriginalUrl:requestedStation\.url/);
});

test("Premium ticket refresh checks expiry and prevents stale selection races", () => {
  assert.match(html, /let radioPremiumAuthorizationRequest=0/);
  assert.match(html, /authorizationRequest=\+\+radioPremiumAuthorizationRequest/);
  assert.match(html, /authorizationRequest!==radioPremiumAuthorizationRequest/);
  assert.match(html, /radioPremiumAuthorizationRequest\+\+/);
  assert.match(html, /jonPremiumTicketExpiresAt/);
  assert.match(html, /stationBeingRefreshed/);
  assert.match(html, /expiresAt<=Math\.floor\(Date\.now\(\)\/1000\)\+45/);
});

test("Preview API traffic never falls back to the Production API from packaged WebViews", () => {
  assert.match(html, /host==="appassets\.androidplatform\.net"/);
  assert.match(html, /host\.endsWith\("\.vercel\.app"\)\?location\.origin/);
  assert.match(html, /window\.JON_STREAM_API_BASE=apiBase/);
  assert.match(html, /if\(!apiOrigin\)/);
  assert.match(html, /location\.hostname === "appassets\.androidplatform\.net" \? ""/);
  assert.match(html, /window\.JON_SESSION_API_BASE \|\| window\.JON_STREAM_API_BASE/);
  assert.match(html, /if\(apiBase\)return apiBase\+"\/api\/hls\?url="/);
  assert.doesNotMatch(html, /fetch\(["']https:\/\/jon-stream\.vercel\.app\/api\//);
  assert.doesNotMatch(html, /https:\/\/jon-stream\.vercel\.app\/api\/subscription\//);
});

test("Mobile and TV WebViews receive their configured API origin before HTML scripts run", () => {
  for (const source of [activity, tvActivity]) {
    assert.match(source, /launchUrl = HOME/);
    assert.match(source, /launchUrl \+= \(launchUrl\.contains\("\?"\) \? "&" : "\?"\) \+ "apiOrigin=" \+ Uri\.encode\(configuredOrigin\)/);
    assert.match(source, /window\.JON_STREAM_API_BASE=/);
    assert.match(source, /window\.JON_PREMIUM_API_ORIGIN=/);
  }
});
