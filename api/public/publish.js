"use strict";

const { put } = require("@vercel/blob");
const { requireUser, requireAdmin, setCors } = require("../_lib/firebaseAdmin");
const { selectPublicAppData } = require("../_lib/publicAppData");

module.exports = async function handler(req, res) {
  if (setCors(req, res)) return;
  res.setHeader("Cache-Control", "no-store");
  if (req.method !== "POST") {
    res.setHeader("Allow", "POST, OPTIONS");
    return res.status(405).json({ error: "Method not allowed" });
  }

  try {
    const decoded = await requireUser(req);
    requireAdmin(decoded);
    if (!process.env.BLOB_READ_WRITE_TOKEN) {
      return res.status(503).json({ error: "Public data storage is not configured" });
    }
    const source = req.body && typeof req.body === "object" && !Array.isArray(req.body) ? req.body.data : null;
    if (!source || typeof source !== "object" || Array.isArray(source)) {
      return res.status(400).json({ error: "A public app data object is required" });
    }
    const data = selectPublicAppData(source);
    const body = JSON.stringify({ data, publishedAt: new Date().toISOString() });
    if (Buffer.byteLength(body, "utf8") > 4 * 1024 * 1024) {
      return res.status(413).json({ error: "Public app data snapshot is too large" });
    }
    const blob = await put("public-app-data.json", body, {
      access: "public",
      addRandomSuffix: false,
      allowOverwrite: true,
      contentType: "application/json",
      cacheControlMaxAge: 60,
      token: process.env.BLOB_READ_WRITE_TOKEN
    });
    return res.status(200).json({ ok: true, pathname: blob.pathname, publishedAt: new Date().toISOString() });
  } catch (error) {
    const status = Number(error && error.status) || 500;
    if (status >= 500) console.error("Public app data publish failed:", error && error.message);
    return res.status(status).json({ error: status >= 500 ? "Public data snapshot could not be published" : error.message });
  }
};
