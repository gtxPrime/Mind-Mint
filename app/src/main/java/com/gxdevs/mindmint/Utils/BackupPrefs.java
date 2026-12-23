package com.gxdevs.mindmint.Utils;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * Turns SharedPreferences values into typed JSON and back, and decides which keys a backup may touch.
 * No Android dependencies, so the rules can be unit-tested.
 */
public final class BackupPrefs {

    private static final String TYPE = "t";
    private static final String VALUE = "v";

    /**
     * Never exported and never imported: locks, PINs, blocker strength, running sessions, clock
     * anchors and today's usage counters. Restoring any of these would let a backup file undo a lock.
     */
    private static final Set<String> PROTECTED_KEYS = new HashSet<>(Arrays.asList(
            "pref_settings_lock_enabled",
            "pref_settings_lock_type",
            "pref_settings_custom_pin",
            "settings_lock_password",
            "requirePasswordToChangeSettings",
            "pref_blocker_intensity",
            "pref_blocker_challenge_type",
            "pref_blocker_trigger_type",
            "pref_remind_doom_scrolling_enabled",
            "pref_block_after_wasted_time_enabled",
            "pref_max_seen_timestamp",
            "pref_admin_guard_trusted_token_ms",
            "pref_focus_is_locked_in",
            "pref_focus_linked_task_id",
            "pref_focus_is_open_ended",
            "last_midnight_reset_date",
            "last_midnight_reset_zone",
            "isServicePaused",
            "resumeTime",
            "pause_resume_trusted",
            "keepServiceAlive",
            "total_estimated_wasted_time",
            "pref_blocker_db_migrated"));

    private static final String[] PROTECTED_PREFIXES = {
            "pref_pin_",
            "pref_settings_oneday_lock_",
            "pref_blocker_oneday_lock_",
            "pref_blocker_10min_window_",
            "pref_10min_window_",
            "pref_pending_weaken_",
            "trusted_clock_",
            "app_view_accumulated_time_ms_",
            "last_view_reminder_timestamp_",
            "last_reminder_timestamp_app_tag_",
            "reminder_view_accumulated_time_cycle_ms_app_tag_",
            "reminder_ignored_count_"};

    /** Blocking lists: a backup can add entries but never remove any. */
    private static final Set<String> BLOCK_LISTS = new HashSet<>(Arrays.asList(
            "custom_blocked_apps_set",
            "pref_blocked_domains_set",
            "pref_blocked_exact_urls_set"));

    /** Blocking switches: a backup can turn them on but never off. */
    private static final Set<String> BLOCK_SWITCHES = new HashSet<>(Arrays.asList(
            "pref_block_adult_sites_enabled",
            "pref_block_browsers_doom_enabled",
            "ytSwitchState",
            "instaSwitchState",
            "snapSwitchState",
            "facebookSwitchState",
            "linkedinSwitchState",
            "redditSwitchState",
            "tiktokSwitchState",
            "twitterSwitchState"));

    /** Limits and exceptions: only restored when this phone has no value of its own. */
    private static final Set<String> ONLY_IF_ABSENT = new HashSet<>(Arrays.asList(
            "pref_locked_in_extra_whitelist",
            "pref_block_after_wasted_time_hours",
            "pref_remind_doom_scrolling_minutes",
            "pref_daily_scroll_limit",
            "pref_temp_lock_limit_type",
            "pref_temp_lock_friction_enabled",
            "pref_temp_lock_reminders_enabled",
            "pref_reminder_friction_enabled",
            "pref_blocker_bypass_duration_minutes",
            "blocking_popup_duration_seconds"));

    /** Version 1 backups stored no type, so keys known to hold a Long are listed here. */
    private static final Set<String> LEGACY_LONG_KEYS = new HashSet<>(Arrays.asList(
            "pref_daily_scroll_limit",
            "pref_lock_in_total_ms",
            "pref_lock_in_saved_ms"));

    private BackupPrefs() {
    }

    public static boolean isProtected(String key) {
        if (key == null || PROTECTED_KEYS.contains(key)) return true;
        if (key.endsWith("_time") || key.endsWith("_scrolls")) return true;
        for (String prefix : PROTECTED_PREFIXES) {
            if (key.startsWith(prefix)) return true;
        }
        return false;
    }

    /** True when a full restore must leave the phone's current value in place if the backup lacks it. */
    public static boolean isBlockingRule(String key) {
        return BLOCK_LISTS.contains(key) || BLOCK_SWITCHES.contains(key) || ONLY_IF_ABSENT.contains(key);
    }

    /**
     * Combines a backup value with the phone's current one so that blocking never gets weaker.
     *
     * @return the value to store
     */
    public static Object resolve(String key, Object current, Object incoming) {
        if (current == null || incoming == null) return incoming;
        if (BLOCK_LISTS.contains(key) && current instanceof Set && incoming instanceof Set) {
            Set<Object> union = new HashSet<>((Set<?>) current);
            union.addAll((Set<?>) incoming);
            return union;
        }
        if (BLOCK_SWITCHES.contains(key) && current instanceof Boolean && incoming instanceof Boolean) {
            return (Boolean) current || (Boolean) incoming;
        }
        if (isBlockingRule(key)) return current;
        return incoming;
    }

    public static JsonObject encode(Map<String, ?> prefs) {
        JsonObject out = new JsonObject();
        for (Map.Entry<String, ?> entry : prefs.entrySet()) {
            if (isProtected(entry.getKey()) || entry.getValue() == null) continue;
            JsonObject typed = encodeValue(entry.getValue());
            if (typed != null) out.add(entry.getKey(), typed);
        }
        return out;
    }

    private static JsonObject encodeValue(Object value) {
        JsonObject typed = new JsonObject();
        if (value instanceof Boolean) {
            typed.addProperty(TYPE, "b");
            typed.addProperty(VALUE, (Boolean) value);
        } else if (value instanceof Integer) {
            typed.addProperty(TYPE, "i");
            typed.addProperty(VALUE, (Integer) value);
        } else if (value instanceof Long) {
            typed.addProperty(TYPE, "l");
            typed.addProperty(VALUE, (Long) value);
        } else if (value instanceof Float) {
            typed.addProperty(TYPE, "f");
            typed.addProperty(VALUE, (Float) value);
        } else if (value instanceof String) {
            typed.addProperty(TYPE, "s");
            typed.addProperty(VALUE, (String) value);
        } else if (value instanceof Set) {
            JsonArray array = new JsonArray();
            for (Object item : (Set<?>) value) {
                if (item instanceof String) array.add((String) item);
            }
            typed.addProperty(TYPE, "ss");
            typed.add(VALUE, array);
        } else {
            return null;
        }
        return typed;
    }

    /**
     * Reads one value from a backup. Accepts the typed format and the untyped version 1 format.
     *
     * @param existing current value on this phone, used to pick the right number type for old backups
     * @return the value, or null when it can't be read
     */
    public static Object decode(String key, JsonElement element, Object existing) {
        if (element == null || element.isJsonNull()) return null;
        try {
            if (element.isJsonObject()) {
                JsonObject typed = element.getAsJsonObject();
                if (!typed.has(TYPE) || !typed.has(VALUE)) return null;
                JsonElement value = typed.get(VALUE);
                switch (typed.get(TYPE).getAsString()) {
                    case "b":
                        return value.getAsBoolean();
                    case "i":
                        return value.getAsInt();
                    case "l":
                        return value.getAsLong();
                    case "f":
                        return value.getAsFloat();
                    case "s":
                        return value.getAsString();
                    case "ss":
                        return toStringSet(value.getAsJsonArray());
                    default:
                        return null;
                }
            }
            if (element.isJsonArray()) return toStringSet(element.getAsJsonArray());
            JsonPrimitive primitive = element.getAsJsonPrimitive();
            if (primitive.isBoolean()) return primitive.getAsBoolean();
            if (primitive.isString()) return primitive.getAsString();
            return decodeLegacyNumber(key, primitive, existing);
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static Object decodeLegacyNumber(String key, JsonPrimitive number, Object existing) {
        if (existing instanceof Integer) return (int) number.getAsDouble();
        if (existing instanceof Long) return (long) number.getAsDouble();
        if (existing instanceof Float) return number.getAsFloat();
        String text = number.getAsString();
        // Floats were always written with a decimal point ("1.0"); ints and longs never were.
        if (text.indexOf('.') >= 0 || text.indexOf('e') >= 0 || text.indexOf('E') >= 0) {
            return number.getAsFloat();
        }
        long value = Long.parseLong(text);
        if (LEGACY_LONG_KEYS.contains(key) || value > Integer.MAX_VALUE || value < Integer.MIN_VALUE) {
            return value;
        }
        return (int) value;
    }

    private static Set<String> toStringSet(JsonArray array) {
        Set<String> set = new HashSet<>();
        for (JsonElement item : array) {
            if (item.isJsonPrimitive()) set.add(item.getAsString());
        }
        return set;
    }
}
