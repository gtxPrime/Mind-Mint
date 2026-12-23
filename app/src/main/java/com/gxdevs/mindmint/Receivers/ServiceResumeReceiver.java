package com.gxdevs.mindmint.Receivers;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.widget.Toast;

import com.gxdevs.mindmint.Utils.PauseManager;

public class ServiceResumeReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        PauseManager.resume(context);
        Toast.makeText(context, "Blocking resumed", Toast.LENGTH_SHORT).show();
    }
}
