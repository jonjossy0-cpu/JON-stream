"use strict";

const { getServices } = require("../_lib/firebaseAdmin");
const { selectPublicAppData } = require("../_lib/publicAppData");

module.exports = async function handler(req, res) {
  // This endpoint serves only the app's public configuration. It never accepts
  // credentials and deliberately uses wildcard CORS so the shared CDN cache
  // does not vary by the requesting website's Origin.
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
    const { db } = getServices();
    const snapshot = await db.collection("jonStream").doc("appData").get();

    if (!snapshot.exists) {
      res.setHeader("Cache-Control", "no-store");
      return res.status(404).json({ error: "Public app data is not configured" });
    }

    const data = selectPublicAppData(snapshot.data());

    // Public app data is identical for every visitor. Cache it at Vercel's CDN
    // for a short window to reduce Firestore reads while keeping Admin changes
    // visible quickly. Serve stale data during background revalidation and,
    // if Firestore is temporarily unavailable, for a bounded recovery window.
    // Browser caching remains disabled; only Vercel's CDN stores this response.
    res.setHeader("Cache-Control", "public, max-age=0, must-revalidate");
    res.setHeader("Vercel-CDN-Cache-Control", "public, s-maxage=30, stale-while-revalidate=60, stale-if-error=86400");
    res.setHeader("Content-Type", "application/json; charset=utf-8");
    return res.status(200).json({ data });
  } catch (error) {
    console.error("Public app data API failed:", error && error.message);
    res.setHeader("Cache-Control", "no-store");
    return res.status(503).json({ error: "App data is temporarily unavailable" });
  }
};
