package com.gxdevs.mindmint.Receivers;

import com.gxdevs.mindmint.Services.FocusService;
import com.gxdevs.mindmint.Utils.MidnightResetManager;
import com.gxdevs.mindmint.Utils.PauseManager;
import static com.gxdevs.mindmint.Utils.Utils.isAccessibilityPermissionGranted;
import static com.gxdevs.mindmint.Utils.Utils.isKeepAlive;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.util.Log;

import com.gxdevs.mindmint.Utils.AlarmUtils;
import com.gxdevs.mindmint.Utils.FocusScheduleManager;
import com.gxdevs.mindmint.Utils.WarningUtils;

/** Alarms are lost after a reboot or an app update, and a running session has to be picked up again. */
public class BootCompletedReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null) return;
        String action = intent.getAction();
        if (Intent.ACTION_BOOT_COMPLETED.equals(action) || Intent.ACTION_MY_PACKAGE_REPLACED.equals(action)) {
            PauseManager.restoreAlarm(context);
            FocusService.restoreIfNeeded(context);
            MidnightResetManager.checkAndPerformReset(context);

            PendingResult pending = goAsync();
            new Thread(() -> {
                try {
                    new FocusScheduleManager(context).rescheduleAll();
                } catch (Exception e) {
                    Log.e("BootCompletedReceiver", "Failed to reschedule focus alarms", e);
                } finally {
                    pending.finish();
                }
            }).start();

            if (isKeepAlive(context)) {
                if (!isAccessibilityPermissionGranted(context)) {
                    WarningUtils.showPermissionWarning(context);
                    AlarmUtils.scheduleAlarm(context);
                }
            }
        }
    }
}


