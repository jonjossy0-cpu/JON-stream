"use strict";

const { get } = require("@vercel/blob");

module.exports = async function handler(req, res) {
  res.setHeader("Access-Control-Allow-Origin", "*");
  res.setHeader("Access-Control-Allow-Methods", "GET, HEAD, OPTIONS");
  res.setHeader("Access-Control-Allow-Headers", "Content-Type");

  if (req.method === "OPTIONS") {
    res.setHeader("Cache-Control", "no-store");
    return res.status(204).end();
  }
  if (req.method !== "GET" && req.method !== "HEAD") {
    res.setHeader("Allow", "GET, HEAD, OPTIONS");
    res.setHeader("Cache-Control", "no-store");
    return res.status(405).json({ error: "Method not allowed" });
  }

  try {
    if (!process.env.BLOB_READ_WRITE_TOKEN) {
      res.setHeader("Cache-Control", "no-store");
      return res.status(503).json({ error: "Public data storage is not configured" });
    }
    const blob = await get("public-app-data.json", { access: "public" });
    if (!blob) {
      res.setHeader("Cache-Control", "no-store");
      return res.status(503).json({ error: "Public data snapshot has not been published" });
    }
    const payload = await new Response(blob.stream).json();
    if (!payload || !payload.data || typeof payload.data !== "object" || Array.isArray(payload.data)) {
      throw new Error("Stored public snapshot is invalid");
    }

    res.setHeader("Cache-Control", "no-store");
    res.setHeader("Vercel-CDN-Cache-Control", "public, s-maxage=60, stale-while-revalidate=300");
    res.setHeader("Content-Type", "application/json; charset=utf-8");
    return res.status(200).json(payload);
  } catch (error) {
    console.error("Public app data storage read failed:", error && error.message);
    res.setHeader("Cache-Control", "no-store");
    return res.status(503).json({ error: "Public app data is temporarily unavailable" });
  }
};
