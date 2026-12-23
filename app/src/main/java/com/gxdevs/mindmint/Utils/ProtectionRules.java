package com.gxdevs.mindmint.Utils;

import android.content.Context;
import android.content.SharedPreferences;

import androidx.annotation.NonNull;
import androidx.preference.PreferenceManager;

import com.gxdevs.mindmint.Services.FocusService;

/** Decides when blocking may not be weakened at all, whatever PIN or challenge the user can pass. */
public final class ProtectionRules {

    public static final int INTENSITY_NONE = 0;
    public static final int INTENSITY_FRICTION = 1;
    public static final int INTENSITY_REMINDER = 2;
    public static final int INTENSITY_TEMP_LOCK = 3;
    public static final int INTENSITY_PERMANENT = 4;

    private ProtectionRules() {
    }

    public static boolean isLockInRunning(@NonNull Context context) {
        return PreferenceManager.getDefaultSharedPreferences(context)
                .getBoolean(FocusService.PREF_IS_LOCKED_IN, false);
    }

    public static boolean isPermanent(@NonNull Context context) {
        return PreferenceManager.getDefaultSharedPreferences(context)
                .getInt(ChallengeLockManager.PREF_BLOCKER_INTENSITY, 0) >= INTENSITY_PERMANENT;
    }

    /** Permanent mode is on and its 24-hour release wait hasn't finished. */
    public static boolean isPermanentlyLocked(@NonNull Context context) {
        return isPermanent(context) && !new ChallengeLockManager(context).isPermanentReleaseReady();
    }

    public static boolean isWeakeningForbidden(@NonNull Context context) {
        return isLockInRunning(context) || isPermanentlyLocked(context);
    }

    /** The level numbers aren't in order of strictness: Reminder (2) blocks less than Friction (1). */
    public static boolean isWeakerLevel(@NonNull Context context, int from, int to) {
        SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(context);
        return isWeakerLevel(from, to,
                prefs.getBoolean("pref_reminder_friction_enabled", false),
                prefs.getBoolean("pref_temp_lock_friction_enabled", false));
    }

    static boolean isWeakerLevel(int from, int to, boolean reminderAsks, boolean tempLockAsks) {
        if (from == to || from == INTENSITY_NONE || to == INTENSITY_PERMANENT) return false;
        if (to == INTENSITY_NONE || from == INTENSITY_PERMANENT) return true;
        if (from == INTENSITY_TEMP_LOCK) return true; // Gives up the daily limit
        return asksOnOpen(from, reminderAsks, tempLockAsks) && !asksOnOpen(to, reminderAsks, tempLockAsks);
    }

    private static boolean asksOnOpen(int level, boolean reminderAsks, boolean tempLockAsks) {
        return level == INTENSITY_FRICTION
                || level == INTENSITY_REMINDER && reminderAsks
                || level == INTENSITY_TEMP_LOCK && tempLockAsks;
    }

    /** Blocking can never be paused in Permanent mode, not even during its release window. */
    public static boolean canPause(@NonNull Context context) {
        return !isLockInRunning(context) && !isPermanent(context);
    }
}
