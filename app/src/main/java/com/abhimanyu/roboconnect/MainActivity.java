package com.abhimanyu.roboconnect;

import android.app.ActivityManager;
import android.app.AppOpsManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.provider.Settings;
import android.text.Editable;
import android.text.TextWatcher;
import android.util.Log;
import android.view.View;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.AutoCompleteTextView;
import android.widget.Button;
import android.widget.CompoundButton;
import android.widget.EditText;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.widget.SwitchCompat;
import androidx.localbroadcastmanager.content.LocalBroadcastManager;

import com.google.android.material.textfield.TextInputLayout;


public class MainActivity extends AppCompatActivity {

    final boolean[] Authentication = new boolean[1];
    final int[] ProtocolSelection = new int[1];
    private SharedPreferences MqttsharedPreferences, ManageServiceSharedPreferences;
    private EditText DeviceNameEditText, urlEditText, PortEditText, LoginEditText, PasswordEditText, resultTextView;
    private SwitchCompat TrustCertificatesSwitch, authenticationSwitch;
    private Button StartServiceButton;
    private TextInputLayout LoginTextInputLayout, PasswordTextInputlayout;
    private Handler handler = new Handler();

    private boolean hasUsageStatsPermission(Context context) {
        AppOpsManager appOps = (AppOpsManager) context.getSystemService(Context.APP_OPS_SERVICE);
        int mode = appOps.checkOpNoThrow(
                AppOpsManager.OPSTR_GET_USAGE_STATS,
                android.os.Process.myUid(),
                context.getPackageName()
        );
        return mode == AppOpsManager.MODE_ALLOWED;
    }

    private BroadcastReceiver resultReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (RoboConnectService.ACTION_UPDATE_RESULT.equals(intent.getAction())) {
                String result = intent.getStringExtra(RoboConnectService.EXTRA_RESULT_TEXT);
                if (resultTextView != null && result != null) {
                    resultTextView.append(result + "\n"); // Append or setText
                    Log.d("MainActivity", "Received result: " + result);
                }
            }
        }
    };


    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        if (!Settings.canDrawOverlays(this)) {
            Intent intent = new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:" + getPackageName()));
            //startActivityForResult(intent, 101);
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(intent);
        }
        if (!hasUsageStatsPermission(this)) {
            Intent intent = new Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS);
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(intent);
        }


        MqttsharedPreferences = getSharedPreferences("MqttCredentials", MODE_PRIVATE);
        ManageServiceSharedPreferences = getSharedPreferences("Service_preferences", MODE_PRIVATE);

        DeviceNameEditText = findViewById(R.id.DeviceNameEditText);
        AutoCompleteTextView ProtocolSelector = findViewById(R.id.ProtocolSelector);
        TrustCertificatesSwitch = findViewById(R.id.TrustCertificatesSwitch);
        urlEditText = findViewById(R.id.urlEditText);
        PortEditText = findViewById(R.id.PortEditText);
        authenticationSwitch = findViewById(R.id.AuthenticationSwitch);
        LoginTextInputLayout = findViewById(R.id.LoginTextInputLayout);
        LoginEditText = findViewById(R.id.LoginEditText);
        PasswordTextInputlayout = findViewById(R.id.PasswordTextInputlayout);
        PasswordEditText = findViewById(R.id.PasswordEditText);
        StartServiceButton = findViewById(R.id.StartServiceButton);
        resultTextView = findViewById(R.id.ResultTextView);

        //retrieving values from shared preferences
        DeviceNameEditText.setText(MqttsharedPreferences.getString("DeviceName", ""));
        ProtocolSelection[0] = MqttsharedPreferences.getInt("ProtocolSelection", 0);
        String[] ProtocolList = getResources().getStringArray(R.array.spinner_items);
        ProtocolSelector.setText(ProtocolList[ProtocolSelection[0]]);
        urlEditText.setText(MqttsharedPreferences.getString("url", ""));
        PortEditText.setText(MqttsharedPreferences.getString("Port", ""));
        authenticationSwitch.setChecked(MqttsharedPreferences.getBoolean("Authentication", false));
        LoginEditText.setText(MqttsharedPreferences.getString("LoginID", ""));
        PasswordEditText.setText(MqttsharedPreferences.getString("Password", ""));

        //Creating adapter for custom material spinner
        ArrayAdapter<String> ProtocolAdapter = new ArrayAdapter<>(this, R.layout.dropdownmenu, getResources().getStringArray(R.array.spinner_items));
        ProtocolSelector.setAdapter(ProtocolAdapter);

        // Setting up initial  UI based on retrieved values
        if(ProtocolSelection[0]==1) {
            TrustCertificatesSwitch.setVisibility(View.VISIBLE);
            TrustCertificatesSwitch.setChecked(MqttsharedPreferences.getBoolean("TrustCertificates", false));
        }
        if(authenticationSwitch.isChecked()) {
            LoginTextInputLayout.setVisibility(View.VISIBLE);
            PasswordTextInputlayout.setVisibility(View.VISIBLE);
        }


        // adding listener to the text fields
        DeviceNameEditText.addTextChangedListener(textWatcher);
        urlEditText.addTextChangedListener(textWatcher);
        PortEditText.addTextChangedListener(textWatcher);
        LoginEditText.addTextChangedListener(textWatcher);
        PasswordEditText.addTextChangedListener(textWatcher);
        // setting up the listeners for buttons and  scroller
        ProtocolSelector.setOnItemClickListener(this::protocolSelector);
        TrustCertificatesSwitch.setOnCheckedChangeListener(this::trustCertificatesSwitch);
        authenticationSwitch.setOnCheckedChangeListener(this::authenticationSwitch);


        // Set an onClickListener for the StartServicebutton.
        StartServiceButton.setOnClickListener(v -> {
            if (!isServiceRunning()){
                startService();
            } else{
                stopService();
            }
        });

        handler.postDelayed(new Runnable() {
            @Override
            public void run() {
                // Check if the service is running.
                int connectStatus = ManageServiceSharedPreferences.getInt("ServiceConnected", 0);
                if(!isServiceRunning()) connectStatus = 0;
                switch (connectStatus) {
                    case -1: StartServiceButton.setText("Stop Service");
                        StartServiceButton.setBackgroundColor(getResources().getColor(R.color.red_error));
                        StartServiceButton.setEnabled(true);
                        break;
                    case 0: StartServiceButton.setText("Start Service");
                        StartServiceButton.setBackgroundColor(getResources().getColor(R.color.purple_500));
                        StartServiceButton.setEnabled(true);
                        break;
                    case 1: StartServiceButton.setText("Reconnecting");
                        StartServiceButton.setBackgroundColor(getResources().getColor(R.color.red_error));
                        StartServiceButton.setEnabled(false);
                        break;
                    default: ;
                }
                //Log.d("every 2 sec", "val = " + connectStatus);
                // Reschedule the check.
                handler.postDelayed(this, 2000);
            }
        }, 2000);

    }

    // stopping the service if user changes the Connection Credentials
    private final TextWatcher textWatcher = new TextWatcher() {
        @Override
        public void beforeTextChanged(CharSequence charSequence, int i, int i1, int i2) {}
        @Override
        public void onTextChanged(CharSequence charSequence, int i, int i1, int i2) {
            stopService();
        }
        @Override
        public void afterTextChanged(Editable editable) {}
    };


    // Logic for Protocol Selector
    private void protocolSelector(AdapterView<?> adapterView, View view, int selectedIndex, long l) {
        // Toast.makeText(MainActivity.this, adapter.getItem(selectedIndex).toString(), Toast.LENGTH_SHORT).show();
        ProtocolSelection[0] = selectedIndex;
        stopService();
        if (selectedIndex == 1) {
            TrustCertificatesSwitch.setVisibility(View.VISIBLE);
        } else {
            TrustCertificatesSwitch.setChecked(false);
            TrustCertificatesSwitch.setVisibility(View.GONE);
        }
    }

    // Logic for TrustCertification Switch
    private void trustCertificatesSwitch(CompoundButton buttonView, boolean isChecked){
        if(!isChecked) stopService();
    }

    // Logic for Authentication Switch
    private void authenticationSwitch(CompoundButton buttonView, boolean isChecked) {
        stopService();
        Authentication[0] = isChecked;
        // If the switch is turned on, make the textfields visible.
        if (isChecked) {
            LoginTextInputLayout.setVisibility(View.VISIBLE);
            PasswordTextInputlayout.setVisibility(View.VISIBLE);

        } else {
            // If the switch is turned off, make the textfields invisible.
            LoginTextInputLayout.setVisibility(View.GONE);
            PasswordTextInputlayout.setVisibility(View.GONE);
        }
    }

    // Checking if the service is already running
    private boolean isServiceRunning() {
        ActivityManager activityManager = (ActivityManager) getSystemService(Context.ACTIVITY_SERVICE);
        for (ActivityManager.RunningServiceInfo runningServiceInfo : activityManager.getRunningServices(Integer.MAX_VALUE)) {
            if (RoboConnectService.class.getName().equals(runningServiceInfo.service.getClassName())) {
                return true;
            }
        }
        return false;
    }

    // Starting the service if user clicks the StartServiceButton
    private void startService() {

        String DeviceName = DeviceNameEditText.getText().toString();
        String url = urlEditText.getText().toString();
        String Port = PortEditText.getText().toString();
        String LoginID = LoginEditText.getText().toString();
        String Password = PasswordEditText.getText().toString();

        if (DeviceName.isEmpty() || url.isEmpty() || Port.isEmpty()) {
            Toast.makeText(MainActivity.this, "Please fill in all fields", Toast.LENGTH_SHORT).show();
            return;
        } else if (ProtocolSelection[0] == 1 && !TrustCertificatesSwitch.isChecked()) {
            Toast.makeText(MainActivity.this, "Connection can't be made without trusting Certificates", Toast.LENGTH_LONG).show();
            return;
        }else if(Authentication[0] && (LoginID.isEmpty() || Password.isEmpty())) {
            Toast.makeText(MainActivity.this, "Please fill in Authentication Details", Toast.LENGTH_SHORT).show();
            return;
        }



        SharedPreferences.Editor MqttEditor = MqttsharedPreferences.edit();
        MqttEditor.putString("DeviceName", DeviceName);
        MqttEditor.putInt("ProtocolSelection", ProtocolSelection[0]);
        MqttEditor.putBoolean("TrustCertificates", TrustCertificatesSwitch.isChecked());
        MqttEditor.putString("url", url);
        MqttEditor.putString("Port", Port);
        MqttEditor.putBoolean("Authentication", authenticationSwitch.isChecked());
        MqttEditor.putString("LoginID", LoginID);
        MqttEditor.putString("Password", Password);
        MqttEditor.commit();

        SharedPreferences.Editor ManageServiceEditor = ManageServiceSharedPreferences.edit();
        ManageServiceEditor.putBoolean("StartService", true);
        ManageServiceEditor.putInt("ServiceConnected", -2);
        ManageServiceEditor.apply();
        StartServiceButton.setText("Starting Service");
        StartServiceButton.setBackgroundColor(getResources().getColor(R.color.purple_500));
        StartServiceButton.setEnabled(false);

        Intent RoboConnectServiceintent = new Intent(this, RoboConnectService.class);
        startService(RoboConnectServiceintent);
    }

    // logic for stopping the service
    private void stopService() {
        SharedPreferences.Editor ManageServiceEditor = ManageServiceSharedPreferences.edit();
        ManageServiceEditor.putBoolean("StartService", false);
        ManageServiceEditor.apply();
        if(isServiceRunning()) {
            Intent RoboConnectServiceintent = new Intent(this, RoboConnectService.class);
            stopService(RoboConnectServiceintent);
        }
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
    }

    @Override
    protected void onStart() {
        super.onStart();
        LocalBroadcastManager.getInstance(this).registerReceiver(resultReceiver,
                new IntentFilter(RoboConnectService.ACTION_UPDATE_RESULT));
    }

    @Override
    protected void onStop() {
        super.onStop();
        LocalBroadcastManager.getInstance(this).unregisterReceiver(resultReceiver);
    }



}
