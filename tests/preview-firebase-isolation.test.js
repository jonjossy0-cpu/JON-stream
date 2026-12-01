const test = require("node:test");
const assert = require("node:assert/strict");
const fs = require("node:fs");
const path = require("node:path");

const root = path.resolve(__dirname, "..");
const read = file => fs.readFileSync(path.join(root, file), "utf8");
const html = read("index.html");
const firebaseAdmin = read("api/_lib/firebaseAdmin.js");
const mobileActivity = read("android/app/src/mobile/java/com/jonstream/app/MainActivity.java");
const tvActivity = read("android/app/src/tv/java/com/jonstream/app/MainActivity.java");

test("Vercel Preview Firebase Admin requires a separately named non-Production project", () => {
  assert.match(firebaseAdmin, /const isPreview = process\.env\.VERCEL_ENV === "preview"/);
  assert.match(firebaseAdmin, /JON_PREVIEW_FIREBASE_PROJECT_ID/);
  assert.match(firebaseAdmin, /expectedProjectId === "jon-stream"/);
  assert.match(firebaseAdmin, /actualProjectId !== expectedProjectId/);
  assert.match(firebaseAdmin, /refusing to connect to Production Firebase/);
  assert.match(firebaseAdmin, /if \(!isPreview && admin\.apps\.length\) return admin\.app\(\)/);
});

test("Unconfigured Vercel and Android debug previews disable all Firebase API traffic", () => {
  assert.match(html, /const previewHost=host\.endsWith\("\.vercel\.app"\)&&!productionHosts\.has\(host\)/);
  assert.match(html, /const previewMode=params\.get\("jonPreview"\)==="1"\|\|previewHost/);
  assert.match(html, /const previewBackendEnabled=previewMode&&window\.JON_PREVIEW_API_ENABLED===true&&previewConfig/);
  assert.match(html, /window\.__JON_PREVIEW_BACKEND_DISABLED=!!previewBackendDisabled/);
  assert.match(html, /const apiBase=previewBackendDisabled\?"":/);
  assert.match(html, /if \(window\.__JON_PREVIEW_BACKEND_DISABLED\)/);
  assert.match(html, /if\(authPanel && !window\.__JON_PREVIEW_BACKEND_DISABLED\)/);
  assert.match(html, /status:"preview-disabled"/);
});

test("Mobile and TV debug builds identify themselves as Preview before HTML scripts run", () => {
  for (const activity of [mobileActivity, tvActivity]) {
    assert.match(activity, /if \(BuildConfig\.DEBUG\) \{\s*launchUrl \+= "\?jonPreview=1";/);
    assert.match(activity, /webView\.loadUrl\(launchUrl\)/);
  }
});
