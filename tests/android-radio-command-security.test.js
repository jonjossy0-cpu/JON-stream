const test = require("node:test");
const assert = require("node:assert/strict");
const fs = require("node:fs");
const path = require("node:path");

const root = path.resolve(__dirname, "..");
const helper = fs.readFileSync(path.join(root, "android/app/src/mobile/java/com/jonstream/app/RadioCommandAuthenticator.java"), "utf8");
const activity = fs.readFileSync(path.join(root, "android/app/src/mobile/java/com/jonstream/app/MainActivity.java"), "utf8");
const service = fs.readFileSync(path.join(root, "android/app/src/mobile/java/com/jonstream/app/MobileRadioPlaybackService.java"), "utf8");

test("radio command authentication uses a non-exportable Android Keystore HMAC key", () => {
  assert.match(helper, /KeyStore\.getInstance\("AndroidKeyStore"\)/);
  assert.match(helper, /KeyGenerator\.getInstance\(\s*KeyProperties\.KEY_ALGORITHM_HMAC_SHA256/);
  assert.match(helper, /Mac\.getInstance\("HmacSHA256"\)/);
  assert.match(helper, /MessageDigest\.isEqual\(expected, actual\)/);
});

test("radio command signatures are timestamp-bound and expire quickly", () => {
  assert.match(helper, /MAX_AGE_MS\s*=\s*30_000L/);
  assert.match(helper, /Math\.abs\(System\.currentTimeMillis\(\) - timestamp\) > MAX_AGE_MS/);
  assert.match(helper, /EXTRA_TIMESTAMP/);
  assert.match(helper, /EXTRA_SIGNATURE/);
});

test("MobileActivity signs every app-originated radio service command before starting the service", () => {
  const signCalls = activity.match(/RadioCommandAuthenticator\.sign\(this, intent\)/g) || [];
  assert.equal(signCalls.length, 2, "PLAY and PAUSE/STOP/VOLUME paths must both sign their intents");
  assert.match(activity, /if \(Build\.VERSION\.SDK_INT >= Build\.VERSION_CODES\.O\) startForegroundService\(intent\)/);
  assert.match(activity, /startService\(intent\)/);
});

test("radio service verifies app commands before processing them", () => {
  const verifyAt = service.indexOf("RadioCommandAuthenticator.verify(this, intent)");
  const superAt = service.indexOf("super.onStartCommand(intent, flags, startId)");
  assert.ok(verifyAt >= 0, "service must verify signed app commands");
  assert.ok(superAt > verifyAt, "verification must happen before MediaSessionService command processing");
});

test("untrusted MediaSession controllers cannot connect or issue custom station commands", () => {
  assert.match(service, /if \(!controller\.isTrusted\(\)\)\s*\{\s*return Futures\.immediateFuture\(MediaSession\.ConnectionResult\.reject\(\)\);/);
  assert.match(service, /if \(!controller\.isTrusted\(\)\)\s*\{\s*return Futures\.immediateFuture\(new SessionResult\(SessionResult\.RESULT_ERROR_PERMISSION_DENIED\)\);/);
});
