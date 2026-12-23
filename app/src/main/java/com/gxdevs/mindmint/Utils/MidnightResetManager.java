package com.gxdevs.mindmint.Utils;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.util.Log;

import androidx.preference.PreferenceManager;

import com.gxdevs.mindmint.Services.AppUsageAccessibilityService;
import com.gxdevs.mindmint.db.MindMintRoomDatabase;
import com.gxdevs.mindmint.db.dao.DailyStatsDao;
import com.gxdevs.mindmint.db.entities.DailyStatsEntity;

import java.util.TimeZone;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

public class MidnightResetManager {
    private static final String TAG = "MidnightResetManager";
    private static final String KEY_LAST_RESET_DATE = "last_midnight_reset_date";

    /** The day is counted in this time zone until it ends, so changing the zone can't end it early. */
    private static final String KEY_RESET_ZONE = "last_midnight_reset_zone";

    /**
     * Starts a new day when the date has really changed. A day only ever ends going forwards, and
     * only by the {@link TrustedClock}: moving the phone's date can't wipe today's usage.
     */
    public static synchronized void checkAndPerformReset(Context context) {
        SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(context);
        long now = TrustedClock.wallTime(context);
        TimeZone zone = TimeZone.getDefault();
        String today = DateUtils.format(now, zone);
        String last = prefs.getString(KEY_LAST_RESET_DATE, "");
        TimeZone lastZone = TimeZone.getTimeZone(prefs.getString(KEY_RESET_ZONE, zone.getID()));

        boolean firstRun = last.isEmpty();
        boolean newDay = today.compareTo(last) > 0 && DateUtils.format(now, lastZone).compareTo(last) > 0;
        // The date was once set too far ahead. Without this no day would ever end until then.
        boolean lastIsInFuture = last.compareTo(DateUtils.format(now + 24 * 60 * 60 * 1000L, zone)) > 0;
        if (!firstRun && !newDay && !lastIsInFuture) return;

        if (newDay && !firstRun) performReset(context, last);
        prefs.edit().putString(KEY_LAST_RESET_DATE, today).putString(KEY_RESET_ZONE, zone.getID()).apply();
    }

    /** @param day the day (yyyy-MM-dd) that the usage collected so far belongs to */
    private static void performReset(Context context, String day) {
        Log.d(TAG, "Starting performReset...");
        SharedPreferences sharedPreferences = PreferenceManager.getDefaultSharedPreferences(context);
        MindMintRoomDatabase db = MindMintRoomDatabase.getInstance(context);

        long totalScreenTimeSec = 0;
        long totalScrolls = 0;

        // Iterate all prefs to find usage data
        Map<String, ?> allEntries = sharedPreferences.getAll();
        for (Map.Entry<String, ?> entry : allEntries.entrySet()) {
            String key = entry.getKey();
            Object value = entry.getValue();

            if (key.endsWith("_time") && value instanceof Integer) {
                totalScreenTimeSec += (Integer) value;
            } else if (key.endsWith("_scrolls") && value instanceof Long) {
                totalScrolls += (Long) value;
            }
        }

        // The phone may have been off since, so this isn't always yesterday
        try {
            DailyStatsDao dailyStatsDao = db.dailyStatsDao();
            DailyStatsEntity stats = dailyStatsDao.getByDate(day);

            if (stats == null) {
                stats = new DailyStatsEntity();
                stats.date = day;
            }

            stats.total_screen_time_seconds = Math.max(stats.total_screen_time_seconds, totalScreenTimeSec);
            stats.total_scrolls = Math.max(stats.total_scrolls, totalScrolls);

            long dayStart = DateUtils.getStartOfDayMs(day);
            long dayEnd = DateUtils.getEndOfDayMs(day);

            int tasksCompleted = db.taskDao().getCompletedCountForDate(dayStart, dayEnd);
            int habitsCompleted = db.habitCompletionDao().getUniqueHabitsCompletedForDate(dayStart, dayEnd);

            stats.tasks_completed = tasksCompleted;
            stats.habits_completed = habitsCompleted;

            dailyStatsDao.insertOrReplace(stats);
            Log.d(TAG, "Saved stats for " + day + ": ScreenTime=" + totalScreenTimeSec + "s, Scrolls=" + totalScrolls);

        } catch (Exception e) {
            Log.e(TAG, "Error saving daily stats", e);
        }

        Set<String> keysToRemove = new HashSet<>();
        SharedPreferences.Editor editor = sharedPreferences.edit();

        // Re-scan for keys to remove (time, scrolls, internal flags)
        for (String key : allEntries.keySet()) {
            if (key.endsWith("_time") || key.endsWith("_scrolls") ||
                    key.startsWith("app_view_accumulated_time_ms_") ||
                    key.startsWith("last_view_reminder_timestamp_") ||
                    key.startsWith("last_reminder_timestamp_app_tag_") ||
                    key.startsWith("reminder_view_accumulated_time_cycle_ms_app_tag_") ||
                    key.startsWith("reminder_ignored_count_") ||
                    key.equals("TotalFocusedTime")) {

                keysToRemove.add(key);
            }
        }

        if (!keysToRemove.isEmpty()) {
            for (String key : keysToRemove) {
                editor.remove(key);
            }
            editor.apply();
            Log.d(TAG, "Cleared " + keysToRemove.size() + " preference keys.");
        }

        try {
            long todayStart = DateUtils.getStartOfTodayMs();
            db.habitDao().resetDailyHabitProgress(todayStart);
            Log.d(TAG, "Reset daily habit progress.");
        } catch (Exception e) {
            Log.e(TAG, "Error resetting habit progress", e);
        }

        try {
            StatsManager statsManager = new StatsManager(context);
            statsManager.checkAndUpdateStreaksAtMidnight();
            statsManager.updateTodayStats(); // This initializes Today's empty row
            Log.d(TAG, "Updated streaks and daily stats.");
        } catch (Exception e) {
            Log.e(TAG, "Error updating streaks/stats", e);
        }

        // If service is running, it needs to reload from the (now empty) prefs
        Intent internalRefreshIntent = new Intent(AppUsageAccessibilityService.ACTION_REFRESH_DAILY_STATE_INTERNAL);
        internalRefreshIntent.setPackage(context.getPackageName());
        context.sendBroadcast(internalRefreshIntent);

        Log.d(TAG, "Midnight reset completed successfully.");
    }
}
