package com.gxdevs.mindmint.Utils;

import android.content.Context;
import android.content.SharedPreferences;

import androidx.annotation.NonNull;
import androidx.preference.PreferenceManager;

import java.util.Calendar;

/** Timed locks. Every duration is measured with {@link TrustedClock}, never with the phone's own clock. */
public class ChallengeLockManager {

    // Keys
    public static final String PREF_SETTINGS_LOCK_TYPE = "pref_settings_lock_type";
    public static final String PREF_BLOCKER_CHALLENGE_TYPE = "pref_blocker_challenge_type";
    public static final String PREF_BLOCKER_BYPASS_DURATION_MIN = "pref_blocker_bypass_duration_minutes";
    public static final String PREF_BLOCKER_INTENSITY = "pref_blocker_intensity";
    public static final String PREF_BLOCKER_TRIGGER_TYPE = "pref_blocker_trigger_type";

    // Start times. "_millis" is the wall clock (for display and old installs), "_trusted" is what counts.
    private static final String MILLIS = "_millis";
    private static final String TRUSTED = "_trusted";
    private static final String PIN_RESET_START = "pref_pin_reset_cooldown_start";
    private static final String SETTINGS_ONEDAY_START = "pref_settings_oneday_lock_start";
    private static final String PERMANENT_RELEASE_START = "pref_pending_weaken_start";
    private static final String BLOCKER_ONEDAY_MILLIS_PREFIX = "pref_blocker_oneday_lock_start_millis_";
    private static final String BLOCKER_ONEDAY_TRUSTED_PREFIX = "pref_blocker_oneday_lock_start_trusted_";
    private static final String WINDOW_GRANT_PREFIX = "pref_10min_window_grant_trusted_";

    private static final long DAY_MS = 24 * 60 * 60 * 1000L;

    private final SharedPreferences prefs;
    private final Context context;

    public ChallengeLockManager(@NonNull Context context) {
        Context app = context.getApplicationContext();
        this.context = app != null ? app : context;
        this.prefs = PreferenceManager.getDefaultSharedPreferences(this.context);
    }

    // --- Timing ---

    private void start(String millisKey, String trustedKey) {
        prefs.edit()
                .putLong(millisKey, TrustedClock.wallTime(context))
                .putLong(trustedKey, TrustedClock.now(context))
                .apply();
    }

    /** Milliseconds since {@link #start}, or -1 when it was never started. */
    private long elapsedSince(String millisKey, String trustedKey) {
        long startWall = prefs.getLong(millisKey, 0L);
        if (startWall <= 0) return -1;
        long now = TrustedClock.now(context);
        if (!prefs.contains(trustedKey)) {
            // Started by an app version that only stored the wall clock.
            long passed = Math.max(0, Math.min(DAY_MS, TrustedClock.wallTime(context) - startWall));
            prefs.edit().putLong(trustedKey, now - passed).apply();
            return passed;
        }
        long passed = now - prefs.getLong(trustedKey, 0L);
        if (passed < 0) {
            // The clock's history was lost, for example when moving to a new phone. Count from now.
            prefs.edit().putLong(trustedKey, now).apply();
            return 0;
        }
        return passed;
    }

    private long remaining(String millisKey, String trustedKey, long durationMs) {
        long passed = elapsedSince(millisKey, trustedKey);
        return passed < 0 ? 0 : Math.max(0, durationMs - passed);
    }

    // --- Blocker Bypass Duration ---

    public int getBypassDurationMinutes() {
        return prefs.getInt(PREF_BLOCKER_BYPASS_DURATION_MIN, 10);
    }

    public void setBypassDurationMinutes(int minutes) {
        prefs.edit().putInt(PREF_BLOCKER_BYPASS_DURATION_MIN, minutes).apply();
    }

    // --- PIN Reset Cooldown ---

    public void startPinResetCooldown() {
        start(PIN_RESET_START + MILLIS, PIN_RESET_START + TRUSTED);
    }

    public boolean isPinResetCooldownActive() {
        return getPinResetRemainingMs() > 0;
    }

    /** The 24-hour wait was started and is over, so the PIN may be reset. */
    public boolean isPinResetAllowed() {
        return elapsedSince(PIN_RESET_START + MILLIS, PIN_RESET_START + TRUSTED) >= DAY_MS;
    }

    public long getPinResetRemainingMs() {
        return remaining(PIN_RESET_START + MILLIS, PIN_RESET_START + TRUSTED, DAY_MS);
    }

    public void clearPinResetCooldown() {
        clear(PIN_RESET_START);
    }

    private void clear(String key) {
        prefs.edit().remove(key + MILLIS).remove(key + TRUSTED).remove(key + "_elapsed").apply();
    }

    // --- 1-Day Lock Settings ---

    public void startSettingsOneDayLock() {
        start(SETTINGS_ONEDAY_START + MILLIS, SETTINGS_ONEDAY_START + TRUSTED);
    }

    public boolean isSettingsOneDayLockActive() {
        return getSettingsOneDayLockRemainingMs() > 0;
    }

    public long getSettingsOneDayLockRemainingMs() {
        return remaining(SETTINGS_ONEDAY_START + MILLIS, SETTINGS_ONEDAY_START + TRUSTED, DAY_MS);
    }

    // --- Leaving Permanent mode: takes a day, then stays open for a day ---

    public void startPermanentRelease() {
        start(PERMANENT_RELEASE_START + MILLIS, PERMANENT_RELEASE_START + TRUSTED);
    }

    public boolean isPermanentReleasePending() {
        return getPermanentReleaseRemainingMs() > 0;
    }

    public long getPermanentReleaseRemainingMs() {
        return remaining(PERMANENT_RELEASE_START + MILLIS, PERMANENT_RELEASE_START + TRUSTED, DAY_MS);
    }

    public boolean isPermanentReleaseReady() {
        long passed = elapsedSince(PERMANENT_RELEASE_START + MILLIS, PERMANENT_RELEASE_START + TRUSTED);
        return passed >= DAY_MS && passed < 2 * DAY_MS;
    }

    public void clearPermanentRelease() {
        clear(PERMANENT_RELEASE_START);
    }

    // --- 1-Day Lock Blocker ---

    public void startBlockerOneDayLock(String packageName) {
        start(BLOCKER_ONEDAY_MILLIS_PREFIX + packageName, BLOCKER_ONEDAY_TRUSTED_PREFIX + packageName);
    }

    public boolean isBlockerOneDayLockActive(String packageName) {
        return getBlockerOneDayLockRemainingMs(packageName) > 0;
    }

    public long getBlockerOneDayLockRemainingMs(String packageName) {
        String millisKey = BLOCKER_ONEDAY_MILLIS_PREFIX + packageName;
        long startWall = prefs.getLong(millisKey, 0L);
        if (startWall <= 0) return 0;

        long duration = DAY_MS;
        if (prefs.getInt(PREF_BLOCKER_INTENSITY, 0) == 3) {
            // Temp Lock ends at midnight of the day it started.
            Calendar cal = Calendar.getInstance();
            cal.setTimeInMillis(startWall);
            cal.set(Calendar.HOUR_OF_DAY, 0);
            cal.set(Calendar.MINUTE, 0);
            cal.set(Calendar.SECOND, 0);
            cal.set(Calendar.MILLISECOND, 0);
            cal.add(Calendar.DAY_OF_YEAR, 1);
            duration = cal.getTimeInMillis() - startWall;
        }
        return remaining(millisKey, BLOCKER_ONEDAY_TRUSTED_PREFIX + packageName, duration);
    }

    // --- 10-Min Window blocker tracker ---

    /** True until a full day has passed since the last 10-minute window was granted for this app. */
    public boolean hasUsed10MinWindowToday(String packageName) {
        String key = WINDOW_GRANT_PREFIX + packageName;
        if (!prefs.contains(key)) return false;
        long now = TrustedClock.now(context);
        long passed = now - prefs.getLong(key, 0L);
        if (passed < 0) {
            prefs.edit().putLong(key, now).apply();
            return true;
        }
        return passed < DAY_MS;
    }

    public void mark10MinWindowUsed(String packageName) {
        prefs.edit().putLong(WINDOW_GRANT_PREFIX + packageName, TrustedClock.now(context)).apply();
    }
}
