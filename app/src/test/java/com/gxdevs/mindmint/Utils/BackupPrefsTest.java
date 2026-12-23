package com.gxdevs.mindmint.Utils;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import org.junit.Test;

import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

public class BackupPrefsTest {

    private static Set<String> set(String... items) {
        return new HashSet<>(Arrays.asList(items));
    }

    @Test
    public void everyTypeSurvivesARoundTrip() {
        Map<String, Object> prefs = new HashMap<>();
        prefs.put("bool", true);
        prefs.put("int", 7);
        prefs.put("long", 7L);
        prefs.put("float", 2.0f);
        prefs.put("string", "7");
        prefs.put("set", set("a", "b"));
        JsonObject json = JsonParser.parseString(BackupPrefs.encode(prefs).toString()).getAsJsonObject();
        assertEquals(prefs.keySet(), json.keySet());
        for (Map.Entry<String, Object> e : prefs.entrySet()) {
            assertEquals(e.getValue(), BackupPrefs.decode(e.getKey(), json.get(e.getKey()), null));
        }
    }

    @Test
    public void locksAreNeverExported() {
        Map<String, Object> prefs = new HashMap<>();
        for (String key : new String[]{"pref_blocker_intensity", "pref_settings_custom_pin", "pref_focus_is_locked_in",
                "isServicePaused", "com.app_time", "com.app_scrolls", "pref_blocker_oneday_lock_x"}) {
            assertTrue(key, BackupPrefs.isProtected(key));
            prefs.put(key, 1);
        }
        assertEquals(0, BackupPrefs.encode(prefs).size());
        assertFalse(BackupPrefs.isProtected("theme"));
    }

    @Test
    public void importNeverWeakensBlocking() {
        assertEquals(set("a", "b"), BackupPrefs.resolve("custom_blocked_apps_set", set("a"), set("b")));
        assertEquals(true, BackupPrefs.resolve("pref_block_adult_sites_enabled", true, false));
        assertEquals(true, BackupPrefs.resolve("pref_block_adult_sites_enabled", false, true));
        assertEquals(50L, BackupPrefs.resolve("pref_daily_scroll_limit", 50L, 900L));
        assertEquals("dark", BackupPrefs.resolve("theme", "light", "dark"));
    }

    @Test
    public void oldUntypedNumbersKeepTheirType() {
        assertEquals(5, BackupPrefs.decode("x", JsonParser.parseString("5.0"), 1));
        assertEquals(100L, BackupPrefs.decode("pref_daily_scroll_limit", JsonParser.parseString("100"), null));
        assertEquals(1.0f, BackupPrefs.decode("x", JsonParser.parseString("1.0"), null));
    }

    @Test
    public void damagedValuesAreSkipped() {
        assertNull(BackupPrefs.decode("x", JsonParser.parseString("{\"t\":\"i\",\"v\":\"abc\"}"), null));
        assertNull(BackupPrefs.decode("x", JsonParser.parseString("{\"t\":\"zz\",\"v\":1}"), null));
        assertNull(BackupPrefs.decode("x", null, null));
    }
}
