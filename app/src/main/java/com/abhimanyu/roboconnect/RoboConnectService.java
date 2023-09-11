package com.abhimanyu.roboconnect;

import android.app.Service;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.os.Handler;
import android.os.IBinder;
import android.content.SharedPreferences;
import android.util.Log;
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

import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.Semaphore;


public class RoboConnectService extends Service implements OnGoToLocationStatusChangedListener, OnFaceRecognizedListener, OnRobotReadyListener {
    private final String[] MqttProtocol = new String[]{"wss", "ssl", "tcp"};
    private SharedPreferences.Editor ManageServiceEditor;
    private Handler handler = new Handler();
    private TreeMap<String, String> appNamesPackagePair;
    private String MQTTBaseTopic = "RoboConnect/TemiRobot";
    private MqttHandler mqttHandler;
    private String msgVerifier = "MsgFromTemiRobot::";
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

        String AppListToSend = msgVerifier;
        for (Map.Entry<String, String> node : appNamesPackagePair.entrySet()) {
            if(node.getKey().equals(appNamesPackagePair.lastKey()))
                AppListToSend += node.getKey() + "=" + node.getKey();
            else
                AppListToSend += node.getKey() + "=" + node.getKey() + ",";
        }

        String locationListToSend = msgVerifier;
        List<String> savedLocations = robot.getLocations();
        for(String location : savedLocations){
            if(location.equals(savedLocations.get(savedLocations.size()-1))){
                locationListToSend += location + "=" + location;
            }
            else{
                locationListToSend += location + "=" + location + ",";
            }
        }

        mqttHandler.addNode("launchHandler", "Launch Handler", "Handler");
        mqttHandler.addProperty("launchHandler", "launchApp", "Launch App", "string", "", "true");
        mqttHandler.addProperty("launchHandler", "serviceGoTo", "Go-To Location", "string", "", "true");
        mqttHandler.addProperty("launchHandler", "serviceFollowMe", "Follow Me", "string", "", "true");
        mqttHandler.addProperty("launchHandler", "serviceFaceRecognition", "Recognise Face", "string", "", "true");

        mqttHandler.addNode("verifier", "Verification Handler", "Handler");
        mqttHandler.addProperty("verifier", "verifier", "verification Code", "string", "", "false");

        boolean sub = mqttHandler.MqttSubscribe("/launchHandler/launchApp", 2, LaunchApp, true);
        sub = mqttHandler.MqttSubscribe("/launchHandler/serviceGoTo", 2, gotolocation, true);
        sub = mqttHandler.MqttSubscribe("/launchHandler/serviceFollowMe", 2, FollowMe, true);
        sub = mqttHandler.MqttSubscribe("/launchHandler/serviceFaceRecognition", 2, FaceRecognition, true);


        mqttHandler.InitDevice(MQTTBaseTopic, "4.0.0", "Temi Robot", "");

        mqttHandler.MqttPublish("/verifier/verifier", msgVerifier, 1, true);
        mqttHandler.MqttPublish("/launchHandler/launchApp", AppListToSend, 1, true);
        mqttHandler.MqttPublish("/launchHandler/serviceGoTo", locationListToSend, 1, true);
        mqttHandler.MqttPublish("/launchHandler/serviceFollowMe", msgVerifier+"ON=ON,OFF=OFF", 1, true);
        mqttHandler.MqttPublish("/launchHandler/serviceFaceRecognition", msgVerifier+"ON=ON,OFF=OFF", 1, true);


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