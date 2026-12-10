const test = require("node:test");
const assert = require("node:assert/strict");
const fs = require("node:fs");
const vm = require("node:vm");

const html = fs.readFileSync("index.html", "utf8");
const match = html.match(/<script>([\s\S]*?)<\/script>/i);
if (!match) throw new Error("Public app-data loader script was not found");
const loaderSource = match[1];

async function boot({ cachedValue = null, fetchImpl } = {}) {
  const store = new Map();
  if (cachedValue !== null) store.set("jonPublicAppDataCache", cachedValue);
  const events = [];
  const listeners = {};
  const window = {
    location: { origin: "https://preview.example", hostname: "preview.example" },
    dispatchEvent(event) { events.push(event); },
    addEventListener(name, fn) { (listeners[name] ||= []).push(fn); }
  };
  const document = {
    readyState: "complete",
    hidden: false,
    addEventListener(name, fn) { (listeners["document:" + name] ||= []).push(fn); }
  };
  class CustomEvent {
    constructor(type, init = {}) { this.type = type; this.detail = init.detail; }
  }
  const localStorage = {
    getItem(key) { return store.has(key) ? store.get(key) : null; },
    setItem(key, value) { store.set(key, value); }
  };
  const context = {
    window, document, localStorage, CustomEvent,
    location: window.location,
    fetch: fetchImpl || (async () => ({ ok: true, json: async () => ({ data: { tv: [], radio: [] } }) })),
    console: { error() {} },
    Date, JSON, Array, Object, String, Error
  };
  vm.runInNewContext(loaderSource, context, { timeout: 1000 });
  await new Promise(resolve => setImmediate(resolve));
  await new Promise(resolve => setImmediate(resolve));
  return { store, events, listeners, window };
}

test("loads public app data once and stores only the public payload locally", async () => {
  let calls = 0;
  const data = { tv: [{ id: "mock-tv" }], radio: [{ id: "mock-radio" }] };
  const state = await boot({
    fetchImpl: async () => {
      calls++;
      return { ok: true, json: async () => ({ data }) };
    }
  });
  assert.equal(calls, 1);
  assert.deepEqual(JSON.parse(state.store.get("jonPublicAppDataCache")).data, data);
  assert.ok(state.events.some(event => event.type === "jon-firebase-data"));
});

test("restores the last successful public cache immediately and keeps it on API failure", async () => {
  const cached = { tv: [{ id: "cached-tv" }], radio: [] };
  const state = await boot({
    cachedValue: JSON.stringify({ data: cached, savedAt: 123 }),
    fetchImpl: async () => ({ ok: false, status: 503 })
  });
  assert.deepEqual(state.window.__JON_FIREBASE_DATA, cached);
  assert.equal(JSON.parse(state.store.get("jonPublicAppDataCache")).data.tv[0].id, "cached-tv");
  assert.ok(state.events.some(event => event.type === "jon-firebase-error"));
});

test("rejects malformed local cache and still loads valid server data", async () => {
  let calls = 0;
  const state = await boot({
    cachedValue: JSON.stringify({ data: [] }),
    fetchImpl: async () => {
      calls++;
      return { ok: true, json: async () => ({ data: { tv: [], radio: [] } }) };
    }
  });
  assert.equal(calls, 1);
  assert.deepEqual(state.window.__JON_FIREBASE_DATA, { tv: [], radio: [] });
});

test("coalesces simultaneous refresh events while a request is in flight", async () => {
  let calls = 0;
  let release;
  const pending = new Promise(resolve => { release = resolve; });
  const state = await boot({
    fetchImpl: async () => {
      calls++;
      await pending;
      return { ok: true, json: async () => ({ data: { tv: [], radio: [] } }) };
    }
  });
  // The startup request is still pending; focus/online events reuse that request.
  for (const name of ["focus", "online"]) {
    for (const fn of state.listeners[name] || []) fn();
  }
  assert.equal(calls, 1);
  release();
  await new Promise(resolve => setImmediate(resolve));
});
