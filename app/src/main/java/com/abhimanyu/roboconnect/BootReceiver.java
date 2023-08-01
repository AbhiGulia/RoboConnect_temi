package com.abhimanyu.roboconnect;

import static android.content.Context.MODE_PRIVATE;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;

import java.util.Objects;

public class BootReceiver extends BroadcastReceiver {

    @Override
    public void onReceive(Context context, Intent intent) {
        if (Objects.equals(intent.getAction(), Intent.ACTION_BOOT_COMPLETED)) {
            SharedPreferences ManageServiceSharedPreferences = context.getSharedPreferences("Service_preferences", MODE_PRIVATE);
            // Start the service when the device boots up
            if(ManageServiceSharedPreferences.getBoolean("StartService", false)) {
                Intent serviceIntent = new Intent(context, RoboConnectService.class);
                context.startService(serviceIntent);
            }
        }
    }
}

