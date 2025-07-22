package com.abhimanyu.roboconnect;

import static android.content.Context.MODE_PRIVATE;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
//import android.content.SharedPreferences;
import android.content.SharedPreferences;
import android.util.Log;
//import android.widget.Toast;


import java.util.Objects;

public class BootReceiver extends BroadcastReceiver {
    Context context;
    @Override
    public void onReceive(Context context, Intent intent) {
        this.context = context;
        Log.d("BOOT", "device booted");
        try{
            SharedPreferences ManageServiceSharedPreferences = context.getSharedPreferences("Service_preferences", MODE_PRIVATE);
            // Start the service when the device boots up
            if(ManageServiceSharedPreferences.getBoolean("StartService", false)) {
                Intent serviceIntent = new Intent(context, RoboConnectService.class);
                context.startService(serviceIntent);
                Log.d("BOOT", "Service Started");
            } else {
                Log.d("BOOT", "failed to get context or required preferences.");
            }
        } catch(Exception e){
            e.printStackTrace();
        }
    }

}

