package com.gxdevs.mindmint.Utils;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Build;

import androidx.annotation.NonNull;
import androidx.preference.PreferenceManager;

import com.gxdevs.mindmint.Receivers.ServiceResumeReceiver;

/** The only place that pauses and resumes blocking. */
public final class PauseManager {

    public static final String PREF_PAUSED = "isServicePaused";
    /** Wall clock time blocking resumes. Shown on screen. */
    public static final String PREF_RESUME_TIME = "resumeTime";
    /** The same moment on the {@link TrustedClock}, so turning the clock back can't extend a pause. */
    private static final String PREF_RESUME_TRUSTED = "pause_resume_trusted";

    private PauseManager() {
    }

    /** @return false when blocking can't be paused right now */
    public static boolean pause(@NonNull Context context, long durationMs) {
        if (durationMs <= 0 || !ProtectionRules.canPause(context)) return false;
        long resumeAt = System.currentTimeMillis() + durationMs;
        prefs(context).edit()
                .putBoolean(PREF_PAUSED, true)
                .putLong(PREF_RESUME_TIME, resumeAt)
                .putLong(PREF_RESUME_TRUSTED, TrustedClock.now(context) + durationMs)
                .apply();
        schedule(context, resumeAt);
        return true;
    }

    public static void resume(@NonNull Context context) {
        prefs(context).edit()
                .putBoolean(PREF_PAUSED, false)
                .putLong(PREF_RESUME_TIME, 0)
                .remove(PREF_RESUME_TRUSTED)
                .apply();
        AlarmManager alarms = context.getSystemService(AlarmManager.class);
        if (alarms != null) alarms.cancel(resumeIntent(context));
    }

    /**
     * Checks the end time itself instead of waiting for the alarm, which the system can delay or
     * drop. Ends the pause when its time is up or when Permanent or Lock-In has been turned on.
     */
    public static boolean isPaused(@NonNull Context context) {
        SharedPreferences prefs = prefs(context);
        if (!prefs.getBoolean(PREF_PAUSED, false)) return false;
        boolean expired = System.currentTimeMillis() >= prefs.getLong(PREF_RESUME_TIME, 0)
                || (prefs.contains(PREF_RESUME_TRUSTED)
                && TrustedClock.now(context) >= prefs.getLong(PREF_RESUME_TRUSTED, 0));
        if (expired || !ProtectionRules.canPause(context)) {
            resume(context);
            return false;
        }
        return true;
    }

    /** Alarms don't survive a reboot or an app update. */
    public static void restoreAlarm(@NonNull Context context) {
        if (isPaused(context)) schedule(context, prefs(context).getLong(PREF_RESUME_TIME, 0));
    }

    private static void schedule(Context context, long resumeAt) {
        AlarmManager alarms = context.getSystemService(AlarmManager.class);
        if (alarms == null) return;
        PendingIntent intent = resumeIntent(context);
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || alarms.canScheduleExactAlarms()) {
            alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, resumeAt, intent);
        } else {
            alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, resumeAt, intent);
        }
    }

    private static PendingIntent resumeIntent(Context context) {
        return PendingIntent.getBroadcast(context, 0, new Intent(context, ServiceResumeReceiver.class),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    private static SharedPreferences prefs(Context context) {
        return PreferenceManager.getDefaultSharedPreferences(context);
    }
}
