package com.jonstream.app;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** Offline-only tests for Admin/local catalog merge rules. */
public final class NativeCatalogRepositoryTest {

    @Test
    public void remoteTvOverridesBundledByStableIdAndKeepsAdminMetadata() throws Exception {
        JSONObject bundled = new JSONObject()
                .put("tv", new JSONArray()
                        .put(new JSONObject().put("id", "channel-1").put("name", "Old Name")
                                .put("url", "https://old.example/live.m3u8"))
                        .put(new JSONObject().put("id", "local-2").put("name", "Local")
                                .put("url", "https://local.example/live.m3u8")))
                .put("radio", new JSONArray());
        JSONObject remote = new JSONObject()
                .put("tv", new JSONArray()
                        .put(new JSONObject().put("id", "channel-1").put("name", "Updated Name")
                                .put("url", "https://new.example/live.m3u8").put("country", "Ethiopia")
                                .put("category", "News").put("accessTier", "premium")
                                .put("backupUrls", new JSONArray().put("https://backup.example/live.m3u8"))
                                .put("enabled", true)))
                .put("radio", new JSONArray());

        JSONObject merged = NativeCatalogRepository.mergeCatalogs(bundled, remote);
        JSONArray tv = merged.getJSONArray("tv");

        assertEquals(2, tv.length());
        assertEquals("Updated Name", tv.getJSONObject(0).getString("name"));
        assertEquals("premium", tv.getJSONObject(0).getString("accessTier"));
        assertEquals("Ethiopia", tv.getJSONObject(0).getString("country"));
        assertEquals("https://backup.example/live.m3u8",
                tv.getJSONObject(0).getJSONArray("backupUrls").getString(0));
        assertEquals("Local", tv.getJSONObject(1).getString("name"));
    }

    @Test
    public void disabledAndInvalidRemoteTvRowsAreExcluded() throws Exception {
        JSONObject bundled = new JSONObject().put("tv", new JSONArray()).put("radio", new JSONArray());
        JSONObject remote = new JSONObject()
                .put("tv", new JSONArray()
                        .put(new JSONObject().put("id", "disabled").put("name", "Disabled")
                                .put("url", "https://disabled.example/live").put("enabled", false))
                        .put(new JSONObject().put("id", "bad-scheme").put("name", "Bad")
                                .put("url", "rtmp://bad.example/live"))
                        .put(new JSONObject().put("id", "valid").put("name", "Valid")
                                .put("url", "https://valid.example/live")))
                .put("radio", new JSONArray());

        JSONArray tv = NativeCatalogRepository.mergeCatalogs(bundled, remote).getJSONArray("tv");
        assertEquals(1, tv.length());
        assertEquals("Valid", tv.getJSONObject(0).getString("name"));
    }

    @Test
    public void bundledRadioWinsDuplicateUrlAndRemoteMetadataIsPreserved() throws Exception {
        JSONObject bundled = new JSONObject()
                .put("tv", new JSONArray())
                .put("radio", new JSONArray()
                        .put(new JSONObject().put("name", "Bundled Station")
                                .put("url", "https://radio.example/live").put("country", "Ethiopia")));
        JSONObject remote = new JSONObject()
                .put("tv", new JSONArray())
                .put("radio", new JSONArray()
                        .put(new JSONObject().put("id", "duplicate").put("name", "Admin Duplicate")
                                .put("url", "https://radio.example/live").put("enabled", true))
                        .put(new JSONObject().put("id", "remote-2").put("name", "Remote Station")
                                .put("url", "https://remote.example/live").put("accessTier", "premium")
                                .put("logo", "https://cdn.example/logo.png").put("enabled", true))
                        .put(new JSONObject().put("id", "disabled").put("name", "Disabled Station")
                                .put("url", "https://disabled.example/live").put("enabled", false)));

        JSONArray radio = NativeCatalogRepository.mergeCatalogs(bundled, remote).getJSONArray("radio");
        assertEquals(2, radio.length());
        assertEquals("Bundled Station", radio.getJSONObject(0).getString("name"));
        assertEquals("Remote Station", radio.getJSONObject(1).getString("name"));
        assertEquals("premium", radio.getJSONObject(1).getString("accessTier"));
        assertEquals("https://cdn.example/logo.png", radio.getJSONObject(1).getString("logo"));
    }

    @Test
    public void fallbackTvIdentityUsesNameAndUrlWhenIdIsMissing() throws Exception {
        JSONObject bundled = new JSONObject()
                .put("tv", new JSONArray().put(new JSONObject().put("name", "Same")
                        .put("url", "https://same.example/live")))
                .put("radio", new JSONArray());
        JSONObject remote = new JSONObject()
                .put("tv", new JSONArray().put(new JSONObject().put("name", "Same")
                        .put("url", "https://same.example/live").put("country", "Ethiopia")))
                .put("radio", new JSONArray());

        JSONArray tv = NativeCatalogRepository.mergeCatalogs(bundled, remote).getJSONArray("tv");
        assertEquals(1, tv.length());
        assertEquals("Ethiopia", tv.getJSONObject(0).getString("country"));
    }

    @Test
    public void remoteRadioRowsWithInvalidUrlsAreExcluded() throws Exception {
        JSONObject bundled = new JSONObject().put("tv", new JSONArray()).put("radio", new JSONArray());
        JSONObject remote = new JSONObject()
                .put("tv", new JSONArray())
                .put("radio", new JSONArray()
                        .put(new JSONObject().put("name", "FTP").put("url", "ftp://radio.example/live"))
                        .put(new JSONObject().put("name", "Valid").put("url", "https://radio.example/live")));

        JSONArray radio = NativeCatalogRepository.mergeCatalogs(bundled, remote).getJSONArray("radio");
        assertEquals(1, radio.length());
        assertEquals("Valid", radio.getJSONObject(0).getString("name"));
        assertFalse(radio.getJSONObject(0).has("unused"));
        assertTrue(radio.getJSONObject(0).getString("url").startsWith("https://"));
    }
}
