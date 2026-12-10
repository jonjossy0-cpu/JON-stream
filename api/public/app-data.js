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

    // Keep browser caching disabled, but allow Vercel's shared CDN to reuse
    // this public response briefly. Stale-while-revalidate keeps cache misses
    // from forcing every client in the same region to wait for Firestore.
    res.setHeader("Cache-Control", "no-store");
    res.setHeader("Vercel-CDN-Cache-Control", "public, s-maxage=60, stale-while-revalidate=300");
    res.setHeader("Content-Type", "application/json; charset=utf-8");
    return res.status(200).json({ data });
  } catch (error) {
    console.error("Public app data API failed:", error && error.message);
    res.setHeader("Cache-Control", "no-store");
    return res.status(503).json({ error: "App data is temporarily unavailable" });
  }
};
