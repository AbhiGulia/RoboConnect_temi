package com.abhimanyu.roboconnect;

import android.app.Dialog;
import android.app.Service;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.os.Handler;
import android.os.IBinder;
import android.content.SharedPreferences;
import android.util.Log;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

//import com.google.gson.Gson;

import androidx.annotation.NonNull;

import com.robotemi.sdk.Robot;
import com.robotemi.sdk.face.ContactModel;
import com.robotemi.sdk.face.OnFaceRecognizedListener;
import com.robotemi.sdk.listeners.OnGoToLocationStatusChangedListener;
import com.robotemi.sdk.listeners.OnRobotReadyListener;


import org.eclipse.paho.client.mqttv3.DisconnectedBufferOptions;
import org.eclipse.paho.client.mqttv3.IMqttActionListener;
import org.eclipse.paho.client.mqttv3.IMqttDeliveryToken;
import org.eclipse.paho.client.mqttv3.IMqttMessageListener;
import org.eclipse.paho.client.mqttv3.IMqttToken;
import org.eclipse.paho.client.mqttv3.MqttCallbackExtended;
import org.eclipse.paho.client.mqttv3.MqttConnectOptions;
import org.eclipse.paho.client.mqttv3.MqttMessage;

import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import java.util.concurrent.Semaphore;


public class RoboConnectService extends Service implements OnGoToLocationStatusChangedListener, OnFaceRecognizedListener, OnRobotReadyListener {
    private final String[] MqttProtocol = new String[]{"wss", "ssl", "tcp"};
    private SharedPreferences.Editor ManageServiceEditor;
    private Handler handler = new Handler();
    private TreeMap<String, String> appNamesPackagePair;
    private String MQTTBaseTopic = "RoboConnect/TemiRobot";
    private MqttHandler mqttHandler;
    private String currentApp = "", currentLocation = "";
    private Robot robot;

    private final Semaphore executeSemaphore = new Semaphore(1, true);
    private long timeSinceSemaphore = System. currentTimeMillis();


    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {

        // Get a list of all installed apps
        List<PackageInfo> packageInfos = getPackageManager().getInstalledPackages(0);

        // Create a map of all apps(appName and packageName) that have launchIntent while skipping the current app
        appNamesPackagePair = new TreeMap<>();
        for (PackageInfo packageInfo : packageInfos) {
            String packageName = packageInfo.packageName;
            Intent launchIntent = getPackageManager().getLaunchIntentForPackage(packageName);
            if (launchIntent == null || packageName.equals (getPackageName() )) {
                continue;
            }
            appNamesPackagePair.put(packageInfo.applicationInfo.loadLabel(getPackageManager()).toString(), packageName);
        }

        StringBuffer AppListToSend = new StringBuffer();
        for (Map.Entry<String, String> node : appNamesPackagePair.entrySet()) {
            if(node.getKey().equals(appNamesPackagePair.lastKey()))
                AppListToSend.append(node.getKey()).append("=").append(node.getKey());
            else
                AppListToSend.append(node.getKey()).append("=").append(node.getKey()).append(",");
        }

        StringBuffer locationListToSend = new StringBuffer();
        List<String> savedLocations = robot.getLocations();
        for(String location : savedLocations){
            if(location.equals(savedLocations.get(savedLocations.size()-1))){
                locationListToSend.append(location).append("=").append(location);
            }
            else{
                locationListToSend.append(location).append("=").append(location).append(",");
            }
        }

        mqttHandler.addNode("launchHandler", "Launch Handler", "Handler");
        mqttHandler.addProperty("launchHandler", "launchApp", "Launch App", "string", "", "true");
        mqttHandler.addProperty("launchHandler", "serviceGoTo", "Go-To Location", "string", "", "true");
        mqttHandler.addProperty("launchHandler", "serviceFollowMe", "Follow Me", "enum", "start,abort", "true");
        mqttHandler.addProperty("launchHandler", "serviceFaceRecognition", "Recognise Face", "string", "", "true");

        mqttHandler.addNode("statusHandler", "Status Handler", "Handler");
        mqttHandler.addProperty("statusHandler", "battery", "Battery Level", "string", "", "false");

        boolean sub = mqttHandler.MqttSubscribe("/launchHandler/launchApp", 2, LaunchApp, true);
        sub = mqttHandler.MqttSubscribe("/launchHandler/serviceGoTo", 2, gotolocation, true);
        sub = mqttHandler.MqttSubscribe("/launchHandler/serviceFollowMe", 2, FollowMe, true);
        sub = mqttHandler.MqttSubscribe("/launchHandler/serviceFaceRecognition", 2, FaceRecognition, true);
        sub = mqttHandler.MqttSubscribe("/launchHandler/serviceAskUser", 2, AskUser, true);


        mqttHandler.InitDevice(MQTTBaseTopic, "4.0.0", "Temi Robot", "");


        mqttHandler.MqttPublish("/launchHandler/launchApp", AppListToSend.toString(), 1, true);
        mqttHandler.MqttPublish("/launchHandler/serviceGoTo", locationListToSend.toString(), 1, true);
        mqttHandler.MqttPublish("/launchHandler/serviceFollowMe", "", 1, true);
        mqttHandler.MqttPublish("/launchHandler/serviceFaceRecognition", "ON=ON,OFF=OFF", 1, true);


        /*handler.postDelayed(new Runnable() {
            @Override
            public void run() {
                try {
                    MqttMessage mqttMessage = new MqttMessage("".getBytes());
                    if(mqttclient.isConnected())
                        mqttclient.publish("Robot/Ping", mqttMessage);

                } catch (MqttException e) {
                    e.printStackTrace();
                }

                // Reschedule the ping.
                handler.postDelayed(this, 4500);
            }
        }, 4500);*/

        // Start the service.
        return Service.START_STICKY;
    }

    @Override
    public IBinder onBind(Intent intent) {
        // Not implemented.
        return null;
    }

    @Override
    public void onCreate() {

        robot = Robot.getInstance();
        // Initialize the service.
        SharedPreferences mqttsharedPreferences = getSharedPreferences("MqttCredentials", MODE_PRIVATE);
        SharedPreferences ManageServiceSharedPreferences = getSharedPreferences("Service_preferences", MODE_PRIVATE);
        ManageServiceEditor = ManageServiceSharedPreferences.edit();
        ManageServiceEditor.putInt("ServiceConnected", 0);
        ManageServiceEditor.commit();

        String ClientID = mqttsharedPreferences.getString("ClientID", "");
        int ProtocolSelection = mqttsharedPreferences.getInt("ProtocolSelection", 0);
        String url = mqttsharedPreferences.getString("url", "");
        String Port = mqttsharedPreferences.getString("Port", "");
        boolean Authentication = mqttsharedPreferences.getBoolean("Authentication", false);
        String LoginID = mqttsharedPreferences.getString("LoginID", "");
        String Password = mqttsharedPreferences.getString("Password", "");

        if (ClientID.isEmpty() || url.isEmpty() || Port.isEmpty()) {
            stopSelf();
        }

        mqttHandler = new MqttHandler(this, ClientID, MqttProtocol[ProtocolSelection], url, Port);

        // Set up the connection options
        MqttConnectOptions connectOptions = new MqttConnectOptions();
        connectOptions.setAutomaticReconnect(true);
        connectOptions.setConnectionTimeout(15);
        connectOptions.setKeepAliveInterval(60);
        //Todo: talk with professor about setCleanSession ture or false
        connectOptions.setCleanSession(true);
        connectOptions.setAutomaticReconnect(true);
        connectOptions.setMaxInflight(50);

        if(Authentication){
            connectOptions.setUserName(LoginID);
            connectOptions.setPassword(Password.toCharArray());
        }

        // Setting up the callback for the client
        MqttCallbackExtended callBack = new MqttCallbackExtended() {
            @Override
            public void connectionLost(Throwable cause) {
                ManageServiceEditor.putInt("ServiceConnected", 1);
                ManageServiceEditor.commit();
                Log.e("RoboConnectService", "Connection lost to Mqtt Broker");
            }

            @Override
            public void messageArrived(String topic, MqttMessage message) throws Exception {
                Log.e("ExtendedCallback", "also gets called");
                // messageHandler(topic, message);
            }

            @Override
            public void deliveryComplete(IMqttDeliveryToken token) {

            }

            @Override
            public void connectComplete(boolean reconnect, String serverURI) {
                ManageServiceEditor.putInt("ServiceConnected", -1);
                ManageServiceEditor.commit();
                Log.d("RoboConnectService", "Connected to broker");
            }
        };

        // Setting up the actionListener for the client
        IMqttActionListener mqttActionListener = new IMqttActionListener() {
            @Override
            public void onSuccess(IMqttToken asyncActionToken) {
                DisconnectedBufferOptions disconnectOptions = new DisconnectedBufferOptions();
                disconnectOptions.setBufferEnabled(true);
                disconnectOptions.setBufferSize(1024);
                disconnectOptions.setDeleteOldestMessages(false);
                disconnectOptions.setPersistBuffer(true);
                mqttHandler.MqttBufferOptions(disconnectOptions);
            }
            @Override
            public void onFailure(IMqttToken asyncActionToken, Throwable exception) {
                ManageServiceEditor.putInt("ServiceConnected", 0);
                ManageServiceEditor.commit();
                Log.e("RoboConnectService", "Error connecting to broker");
                stopSelf();
            }

        };

        // Connect to the broker
        boolean c = mqttHandler.MqttConnect(connectOptions, callBack,  mqttActionListener);


    }


    @Override
    public void onDestroy() {
        // Stop the service.
        mqttHandler.MqttDisconnect();
        super.onDestroy();
        ManageServiceEditor.putInt("ServiceConnected", 0);
        ManageServiceEditor.commit();
        Toast.makeText(this, "Service Destroyed", Toast.LENGTH_SHORT).show();
        Log.e("RoboConnect service","Service Destroyed");
    }

    IMqttMessageListener LaunchApp = new IMqttMessageListener(){
        @Override
        public void messageArrived(String topic, MqttMessage message) throws Exception {
            try {

                Log.d(topic,message.toString());
                String packagename = appNamesPackagePair.get(message.toString());
                if(packagename !=null) {
                    executeSemaphore.acquire();
                    Intent launchApp = getPackageManager().getLaunchIntentForPackage(packagename);
                    startActivity(launchApp);
                    giveSemaphore();
                } else {
                    Log.e("Launch App", "The received message doesn't contain a valid app name");
                }

            } catch (Exception e) {
                e.printStackTrace();
            }
        }
    };

    IMqttMessageListener gotolocation = new IMqttMessageListener(){
        @Override
        public void messageArrived(String topic, MqttMessage message) throws Exception {
            try{
                Log.d(topic,message.toString());
                if(robot.getLocations().contains(message.toString())){
                    executeSemaphore.acquire();
                    Log.d("GoTo Service", "semaphore acquired");
                    robot.addOnGoToLocationStatusChangedListener(RoboConnectService.this);
                    robot.goTo(message.toString(), false, null, null);
                }else{
                    Log.e("GoTo Service", "unable to find location : " + message.toString() + " in current location list");
                }
            }catch (Exception e){
                e.printStackTrace();
            }
        }
    };
    @Override
    public void onGoToLocationStatusChanged(@NonNull String location, @NonNull String status, int descriptionId, @NonNull String description) {
        if(status.equals(OnGoToLocationStatusChangedListener.COMPLETE)){
            robot.removeOnGoToLocationStatusChangedListener(this);
            giveSemaphore();
            Log.d("GoTo Service", "semaphore released");
        }
    }

    IMqttMessageListener FollowMe = new IMqttMessageListener(){
        @Override
        public void messageArrived(String topic, MqttMessage message) throws Exception {
            Log.d(topic, message.toString());
            if(message.toString().equals("ON")){
                executeSemaphore.acquire();
                Log.d("FollowMe", "semaphore acquired");
                robot.beWithMe();
                giveSemaphore();
                Log.d("FollowMe", "semaphore released");
            }
        }
    };

    IMqttMessageListener FaceRecognition = new IMqttMessageListener(){
        @Override
        public void messageArrived(String topic, MqttMessage message) throws Exception {
            Log.d(topic, message.toString());
            if(message.toString().equals("ON")){
                executeSemaphore.acquire();
                Log.d("FaceRecognition", "semaphore acquired");
                robot.addOnFaceRecognizedListener(RoboConnectService.this);
                robot.startFaceRecognition();

            }
        }
    };
    @Override
    public void onFaceRecognized(@NonNull List<ContactModel> list) {
        robot.removeOnFaceRecognizedListener(this);
        giveSemaphore();
        Log.d("FaceRecognition", "semaphore released");
    }

    IMqttMessageListener AskUser = new IMqttMessageListener(){
        @Override
        public void messageArrived(String topic, MqttMessage message) throws Exception {
            Log.d(topic, message.toString());
            try{
                Runnable runnable;
                String[] parts = message.toString().split("\\[|\\]|,");
                String question = parts[0]; // The first part is the question
                String[] options = Arrays.copyOfRange(parts, 1, parts.length); // The remaining parts are the options

                // Create a custom dialog with a custom view
                Dialog dialog = new Dialog(getApplicationContext());
                dialog.setContentView(R.layout.popup); // Your custom layout file
                Objects.requireNonNull(dialog.getWindow()).setType(WindowManager.LayoutParams.TYPE_SYSTEM_ALERT); // This flag is required to show the dialog from a service
                //dialog.getWindow().setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT)); // This makes the dialog background transparent

                // Get the views from the custom layout
                TextView textView = dialog.findViewById(R.id.textView_test);
                LinearLayout buttonLayout = dialog.findViewById(R.id.buttonLayout_test);

                // Set the text for the question
                textView.setText(question);


                Button closebtn = dialog.findViewById(R.id.close_button);
                closebtn.setOnClickListener(v -> dialog.dismiss());

                // handler to remove popup after set amount of time
                handler = new Handler();
                runnable = () -> {
                    // Hide the popup after the timeout
                    dialog.dismiss();
                };

                View.OnClickListener btn_listener = view -> {
                    //send mqtt message
                    Button button = (Button) view;
                    // Get the text of the button
                    String text = button.getText().toString();
                    Log.d("Button on click", text);
                    dialog.dismiss();
                    handler.removeCallbacks(runnable);
                };

                // Dynamically create buttons for the options and add them to the layout
                for (String option : options) {
                    Button button = new Button(getApplicationContext());
                    button.setText(option);
                    button.setOnClickListener(btn_listener);
                    buttonLayout.addView(button);
                }

                // Show the dialog
                dialog.show();

                // Start the timer
                handler.postDelayed(runnable, 30000);
            } catch (Exception e){
                Log.e("Error", "Error while displaying dialogue : ", e);
            }
        }
    };

    private void giveSemaphore(){
        if(executeSemaphore.availablePermits()<1){
            executeSemaphore.release();
        }
    }

    @Override
    public void onRobotReady(boolean b) {

    }
}



/*
public void publish(String topic, String message) {
        try {
            MqttMessage mqttMessage = new MqttMessage(message.getBytes());
            mqttclient.publish(topic, mqttMessage);
        } catch (MqttException e) {
            e.printStackTrace();
        }
    }

    public void subscribe(String topic, int qos) {
        try {
            mqttclient.subscribe(topic, qos, new IMqttMessageListener() {
                @Override
                public void messageArrived(String topic, MqttMessage message) throws Exception {
                    String messageString = new String(message.getPayload());
                    Toast.makeText(context, messageString, Toast.LENGTH_LONG).show();
                }
            });
        } catch (MqttException e) {
            e.printStackTrace();
        }
    }
 */

//Collections.sort(appNamesPackagePair);
       /* for (TreeMap.Entry<String, String> entry : appNamesPackagePair.entrySet()) {
            Log.d(entry.getKey(),entry.getValue());
        }
        //Log.d("app Names",appNamesPackagePair.keySet().toString());
        //Log.d("packages",appNamesPackagePair.values().toString());
        try {
            String packagename = appNamesPackagePair.get(appNamesPackagePair.firstKey());
            ;
            Intent launchApp = getPackageManager().getLaunchIntentForPackage(packagename);
            startActivity(launchApp);
        } catch (Exception e) {
            e.printStackTrace();
        }

        Type listType = new TypeToken<List<String>>() {}.getType();
        List<String> myList = new Gson().fromJson(jsonappNames, listType);
        Log.d("appNames after",myList.toString());

        Log.d("Message arrived","Topic: " + topic + "  Message: " + message.toString() );

*/