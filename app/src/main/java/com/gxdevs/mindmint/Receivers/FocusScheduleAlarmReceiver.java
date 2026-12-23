package com.gxdevs.mindmint.Receivers;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.util.Log;

import androidx.core.app.NotificationCompat;

import com.gxdevs.mindmint.Activities.FocusMode;
import com.gxdevs.mindmint.R;
import com.gxdevs.mindmint.Services.FocusService;
import com.gxdevs.mindmint.Utils.FocusScheduleManager;
import com.gxdevs.mindmint.db.MindMintRoomDatabase;
import com.gxdevs.mindmint.db.entities.FocusScheduleEntity;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * Fires when a focus schedule is due. Shows a notification with a Cancel button and starts the
 * session a few seconds later unless the user cancels it.
 */
public class FocusScheduleAlarmReceiver extends BroadcastReceiver {
    private static final String TAG = "FocusScheduleAlarm";
    public static final String EXTRA_SCHEDULE_ID = "scheduleId";
    public static final String ACTION_CANCEL = "com.gxdevs.mindmint.action.CANCEL_SCHEDULE_FIRE";
    private static final int NOTIF_ID_BASE = 200_000;
    private static final String CHANNEL_ID = "ScheduledFocusChannel";
    /** A receiver may run for 10 seconds, so the wait has to stay below that. */
    private static final int CANCEL_WINDOW_SECONDS = 7;

    /** Sessions waiting to start, by schedule id. */
    private static final Map<Integer, CountDownLatch> PENDING = new ConcurrentHashMap<>();

    @Override
    public void onReceive(Context context, Intent intent) {
        int scheduleId = intent.getIntExtra(EXTRA_SCHEDULE_ID, -1);
        if (scheduleId == -1) return;

        if (ACTION_CANCEL.equals(intent.getAction())) {
            CountDownLatch waiting = PENDING.get(scheduleId);
            if (waiting != null) waiting.countDown();
            cancelNotification(context, scheduleId);
            return;
        }

        // Holding the broadcast open keeps the phone awake and the process alive until the start.
        PendingResult pendingResult = goAsync();
        new Thread(() -> {
            try {
                fire(context, scheduleId);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            } finally {
                PENDING.remove(scheduleId);
                pendingResult.finish();
            }
        }, "focus-schedule").start();
    }

    private void fire(Context context, int scheduleId) throws InterruptedException {
        FocusScheduleEntity schedule = MindMintRoomDatabase.getInstance(context)
                .focusScheduleDao().getById(scheduleId);
        if (schedule == null || schedule.isEnabled == 0) return; // Deleted or disabled
        new FocusScheduleManager(context).setSchedule(schedule); // Next time, whatever happens now
        if (FocusService.isPublicFocusRun) return; // Never interrupt a running session

        CountDownLatch cancelled = new CountDownLatch(1);
        PENDING.put(scheduleId, cancelled);
        showPreNotification(context, schedule);
        if (cancelled.await(CANCEL_WINDOW_SECONDS, TimeUnit.SECONDS)) return;
        startFocusSession(context, schedule);
    }

    private static void cancelNotification(Context context, int scheduleId) {
        NotificationManager nm = context.getSystemService(NotificationManager.class);
        if (nm != null) nm.cancel(NOTIF_ID_BASE + scheduleId);
    }

    private void showPreNotification(Context context, FocusScheduleEntity schedule) {
        NotificationManager nm = (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm == null) return;

        NotificationChannel channel = new NotificationChannel(
                CHANNEL_ID,
                "Scheduled Focus",
                NotificationManager.IMPORTANCE_HIGH
        );
        channel.setDescription("Notifications before auto-starting scheduled focus sessions");
        nm.createNotificationChannel(channel);

        Intent cancelIntent = new Intent(context, FocusScheduleAlarmReceiver.class);
        cancelIntent.setAction(ACTION_CANCEL);
        cancelIntent.putExtra(EXTRA_SCHEDULE_ID, schedule.id);
        PendingIntent cancelPi = PendingIntent.getBroadcast(
                context, schedule.id, cancelIntent, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        String label = schedule.label != null && !schedule.label.isEmpty() ? schedule.label : "Scheduled Session";
        String title = "🧠 Focus Time: " + label;
        String text = "Starting in " + CANCEL_WINDOW_SECONDS + " seconds. Tap Cancel to skip this session.";

        Notification notification = new NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(R.drawable.focus_yoga)
                .setContentTitle(title)
                .setContentText(text)
                .setStyle(new NotificationCompat.BigTextStyle().bigText(text))
                .setPriority(NotificationCompat.PRIORITY_MAX)
                .setCategory(NotificationCompat.CATEGORY_ALARM)
                .setDefaults(Notification.DEFAULT_ALL)
                .setAutoCancel(false)
                .setOngoing(true)
                .addAction(R.drawable.x, "Cancel Session", cancelPi)
                .build();

        nm.notify(NOTIF_ID_BASE + schedule.id, notification);
    }

    private void startFocusSession(Context context, FocusScheduleEntity schedule) {
        // Start FocusService
        long durationMs = schedule.durationMinutes * 60000L;
        Intent serviceIntent = new Intent(context, FocusService.class);
        serviceIntent.setAction(FocusService.ACTION_START_FOREGROUND_SERVICE);
        serviceIntent.putExtra("durationInMillis", durationMs);
        serviceIntent.putExtra(FocusService.EXTRA_IS_LOCKED_IN, schedule.isLockedIn == 1);
        serviceIntent.putExtra("topicName", schedule.label != null && !schedule.label.isEmpty() ? schedule.label : "Scheduled Focus");

        // Pass global Pomodoro configurations
        android.content.SharedPreferences prefs = androidx.preference.PreferenceManager.getDefaultSharedPreferences(context);
        boolean isPomodoro = prefs.getBoolean("pref_pomodoro_enabled", false);
        long focusInterval = prefs.getInt("pref_focus_duration", 25) * 60 * 1000L;
        long breakInterval = prefs.getInt("pref_break_duration", 5) * 60 * 1000L;
        
        serviceIntent.putExtra("isPomodoroEnabled", isPomodoro);
        serviceIntent.putExtra("pomodoroFocusInterval", focusInterval);
        serviceIntent.putExtra("pomodoroBreakInterval", breakInterval);

        try {
            context.startForegroundService(serviceIntent);
        } catch (IllegalStateException e) {
            // Without the exact alarm permission Android may refuse a start from the background.
            Log.w(TAG, "Couldn't start the scheduled session", e);
            showTapToStart(context, schedule.id, serviceIntent);
            return;
        }
        cancelNotification(context, schedule.id);

        // Open FocusMode activity
        Intent focusIntent = new Intent(context, FocusMode.class);
        focusIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        context.startActivity(focusIntent);
    }

    private void showTapToStart(Context context, int scheduleId, Intent serviceIntent) {
        PendingIntent start = PendingIntent.getForegroundService(context, NOTIF_ID_BASE + scheduleId, serviceIntent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        NotificationManager nm = context.getSystemService(NotificationManager.class);
        if (nm == null) return;
        nm.notify(NOTIF_ID_BASE + scheduleId, new NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(R.drawable.focus_yoga)
                .setContentTitle("Time to focus")
                .setContentText("Tap to start your scheduled session")
                .setContentIntent(start)
                .setAutoCancel(true)
                .build());
    }
}
