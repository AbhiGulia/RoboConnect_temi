package com.abhimanyu.roboconnect;

import android.app.Dialog;
import android.app.Service;
import android.app.usage.UsageStats;
import android.app.usage.UsageStatsManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.net.Uri;

import android.os.Handler;
import android.os.IBinder;
import android.content.SharedPreferences;
import android.util.Log;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.robotemi.sdk.BatteryData;
import com.robotemi.sdk.Robot;
import com.robotemi.sdk.Robot.AsrListener;
import com.robotemi.sdk.TtsRequest;
import com.robotemi.sdk.face.ContactModel;
import com.robotemi.sdk.face.OnFaceRecognizedListener;
import com.robotemi.sdk.listeners.OnBatteryStatusChangedListener;
import com.robotemi.sdk.listeners.OnBeWithMeStatusChangedListener;
import com.robotemi.sdk.listeners.OnGoToLocationStatusChangedListener;
import com.robotemi.sdk.listeners.OnRobotReadyListener;
import com.robotemi.sdk.navigation.listener.OnCurrentPositionChangedListener;
import com.robotemi.sdk.navigation.model.Position;
import com.robotemi.sdk.permission.Permission;


import org.eclipse.paho.client.mqttv3.DisconnectedBufferOptions;
import org.eclipse.paho.client.mqttv3.IMqttActionListener;
import org.eclipse.paho.client.mqttv3.IMqttDeliveryToken;
import org.eclipse.paho.client.mqttv3.IMqttMessageListener;
import org.eclipse.paho.client.mqttv3.IMqttToken;
import org.eclipse.paho.client.mqttv3.MqttAsyncClient;
import org.eclipse.paho.client.mqttv3.MqttCallbackExtended;
import org.eclipse.paho.client.mqttv3.MqttConnectOptions;
import org.eclipse.paho.client.mqttv3.MqttException;
import org.eclipse.paho.client.mqttv3.MqttMessage;
import org.eclipse.paho.client.mqttv3.persist.MemoryPersistence;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Locale;
import java.util.concurrent.TimeUnit;
import java.util.Arrays;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Queue;
import java.util.TreeMap;
import java.util.concurrent.Semaphore;

//import me.grantland.widget.AutofitHelper;


public class RoboConnectService extends Service implements OnGoToLocationStatusChangedListener, OnFaceRecognizedListener, OnRobotReadyListener, OnCurrentPositionChangedListener, AsrListener, OnBeWithMeStatusChangedListener, OnBatteryStatusChangedListener {
    private static final String TAG = "RoboConnectService";
    private final String[] MqttProtocol = {"tcp", "ssl", "wss"};
    private SharedPreferences.Editor ManageServiceEditor;
    private Handler handler = new Handler();
    private TreeMap<String, String> appNamesPackagePair;
    private String mqttBaseTopic = "homeassistant/";
    private MqttAsyncClient mqttClient;
    private IMqttToken connectToken;
    private String brokerUri;
    private static String clientId;
    private String currentApp = "", currentLocation = "", currentFunction = "";
    private Dialog dialog;
    private String qid, ask_user_input_type;
    private String[] askUserOptions;
    private Runnable popupTimeoutRunnable;
    private Robot robot;

    private Device TemiRobotInfo;

    private final Semaphore taskSemaphore = new Semaphore(1, true);
    private long timeSinceSemaphore = System. currentTimeMillis();
    private static boolean blocking = true;
    private static volatile Queue<FuncParamMap> executorQueue = new LinkedList<>();

    private static volatile Queue<FuncParamMap> emergencyExecutorQueue = new LinkedList<>();
    private final Object queueLock = new Object();
    private String currentExecutingFunction = null; // To help callbacks identify the current task
    private Thread taskQueueThread;
    private static volatile boolean isEmergency = false;

    private Map<String, DeviceEntityConfiguration> entityConfigs;

    public static String getDeviceName(){
        return clientId;
    }


    // Helper class for queue items

    /*private String getForegroundApp() {

        UsageStatsManager usageStatsManager = (UsageStatsManager) getSystemService(USAGE_STATS_SERVICE);
        long currentTime = System.currentTimeMillis();
        // Query stats for the last 5 seconds
        List<UsageStats> stats = usageStatsManager.queryUsageStats(
                UsageStatsManager.INTERVAL_BEST,
                currentTime - 5000,
                currentTime
        );

        if (stats == null) return null;

        UsageStats mostRecent = null;
        for (UsageStats stat : stats) {
            if (mostRecent == null || stat.getLastTimeUsed() > mostRecent.getLastTimeUsed()) {
                mostRecent = stat;
            }
        }
        return mostRecent != null ? mostRecent.getPackageName() : null;
    }*/
    private String getForegroundApp(Context context) {
        String currentApp = null;
        UsageStatsManager usm = (UsageStatsManager) context.getSystemService(Context.USAGE_STATS_SERVICE);
        long time = System.currentTimeMillis();
        // Query stats for the last minute
        List<UsageStats> stats = usm.queryUsageStats(UsageStatsManager.INTERVAL_DAILY, time - 60 * 1000, time);
        if (stats != null && !stats.isEmpty()) {
            UsageStats recentStats = null;
            for (UsageStats usageStats : stats) {
                if (recentStats == null || usageStats.getLastTimeUsed() > recentStats.getLastTimeUsed()) {
                    recentStats = usageStats;
                }
            }
            if (recentStats != null) {
                try{
                    currentApp = getPackageManager().getApplicationLabel(getPackageManager().getApplicationInfo(recentStats.getPackageName(), 0)).toString();
                }catch(Exception e){
                    e.printStackTrace();
                }
                //currentApp = recentStats.getPackageName();
            }
        }
        return currentApp;
    }


    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {

        robot.addOnGoToLocationStatusChangedListener(RoboConnectService.this);
        robot.addOnFaceRecognizedListener(RoboConnectService.this);


        // Get a list of all installed apps
        List<PackageInfo> packageInfos = getPackageManager().getInstalledPackages(0);

        // Create a map of all apps(appName and packageName) that have launchIntent while skipping the current app
        appNamesPackagePair = new TreeMap<>();
        for (PackageInfo packageInfo : packageInfos) {
            String packageName = packageInfo.packageName;
            Intent launchIntent = getPackageManager().getLaunchIntentForPackage(packageName);
            if (launchIntent == null) {
                continue;
            }
            appNamesPackagePair.put(packageInfo.applicationInfo.loadLabel(getPackageManager()).toString(), packageName);
        }

        // Create a JSONArray for app names
        JSONArray appNamesArray = new JSONArray();
        for (String appName : appNamesPackagePair.keySet()) {
            appNamesArray.put(appName); // Directly add app name to the JSON array
        }


        JSONArray locationListArray = new JSONArray();
        List<String> savedLocations = robot.getLocations();
        for (String location : savedLocations) {
            locationListArray.put(location); // Add each location to the JSON array
        }

        //Log.d("apps", AppListToSend.toString().split(",")[0]);
        try {
            Map<String, Object> appOptional = Map.of("options", appNamesArray);
            Map<String, Object> locationOptional = Map.of("options", locationListArray);
            Map<String, Object> followMeOptional = Map.of("enabled_by_default ", false, "payload_off", "abort", "payload_on", "start");
            Map<String, Object> emergencyOptional = Map.of("enabled_by_default ", false, "payload_press", "abort");
            Map<String, Object> AskUserOptional = Map.of("pattern", "^[0-9]+::.+\\[(button|dropdown)::.+\\]$");

            entityConfigs.put("serviceApp", new DeviceEntityConfiguration("App", "serviceApp", "set", "state", "select", null, 1, false, appOptional));
            entityConfigs.put("serviceLaunchSite", new DeviceEntityConfiguration("Launch Site", "serviceLaunchSite", "set", "state", "text", null, 1, false, null));
            entityConfigs.put("serviceLocation", new DeviceEntityConfiguration("Location", "serviceLocation", "set", "state", "select", null, 1, false, locationOptional));
            entityConfigs.put("serviceFollowMe", new DeviceEntityConfiguration("Follow Me", "serviceFollowMe", "set", "state", "switch", null, 1, false, followMeOptional));
            entityConfigs.put("serviceFaceRecognition", new DeviceEntityConfiguration("Face Recognition", "serviceFaceRecognition", "set", "state", "switch", null, 1, false, followMeOptional));
            entityConfigs.put("serviceBlocking", new DeviceEntityConfiguration("Blocking", "serviceBlocking", "set", "state", "switch", null, 1, false, followMeOptional));
            entityConfigs.put("serviceEmergencyOverride", new DeviceEntityConfiguration("Emergency Override", "serviceEmergencyOverride", "set", "state", "button", null, 1, false, emergencyOptional));
            entityConfigs.put("serviceTellUser", new DeviceEntityConfiguration("Tell User", "serviceTellUser", "set", "state", "text", null, 1, false, null));
            entityConfigs.put("serviceAskUser", new DeviceEntityConfiguration("Ask User", "serviceAskUser", "set", "state", "text", null, 1, false, AskUserOptional));

            entityConfigs.put("batteryStatus", new DeviceEntityConfiguration("Battery Status", "batteryStatus", null, "state", "text", null, 1, false, null));
            entityConfigs.put("askUserResult", new DeviceEntityConfiguration("Ask User Result", "askUserResult", null, "state", "text", null, 1, false, null));
            entityConfigs.put("LocationStatus", new DeviceEntityConfiguration("Location Status", "LocationStatus", null, "state", "text", null, 1, false, null));
            entityConfigs.put("PositionStatus", new DeviceEntityConfiguration("Position Status", "PositionStatus", null, "state", "text", null, 1, false, null));



            // Assuming TemiRobotInfo is already instantiated
            for (DeviceEntityConfiguration cfg : entityConfigs.values()) {
                JSONObject configJson = TemiRobotInfo.createEntity(
                        cfg.getName(),
                        cfg.getUniqueId(),
                        cfg.getCommandTopic(),
                        cfg.getStateTopic(),
                        cfg.getEntityPlatform(),
                        cfg.getEntityAvailability(),
                        cfg.getQos(),
                        cfg.isRetain(),
                        cfg.getOptional()
                );

                // Construct the MQTT config topic dynamically
                String topic = cfg.getEntityPlatform() + "/"+clientId+"_--_" + cfg.getUniqueId() + "/config";
                MqttPublish(cfg.getConfigTopic(), configJson.toString(), 1, true);
                if(cfg.getCommandTopic() != null){
                    //mqttClient.subscribe(mqttBaseTopic + cfg.getEntityPlatform() + "/"+clientId+"_--_" + cfg.getUniqueId() + "/set", 2);
                    mqttClient.subscribe(mqttBaseTopic + cfg.getSubscribeTopic(), 2, messageListener);
                }
                Log.d(TAG, configJson.toString(2));
            }


            /*
            JSONObject serviceApp = TemiRobotInfo.createEntity("App", "serviceApp", "set", "state", "select", null, 1, false, appOptional);
            JSONObject serviceLaunchSite = TemiRobotInfo.createEntity("Launch Site", "serviceLaunchSite", "set", "state", "text", null, 1, false, null);
            JSONObject serviceLocation = TemiRobotInfo.createEntity("Location", "serviceLocation", "set", "state", "select", null, 1, false, locationOptional);
            JSONObject serviceFollowMe = TemiRobotInfo.createEntity("Follow Me", "serviceFollowMe", "set", "state", "switch", null, 1, false, followMeOptional);
            JSONObject serviceFaceRecognition = TemiRobotInfo.createEntity("Face Recognition", "serviceFaceRecognition", "set", "state", "switch", null, 1, false, followMeOptional);
            JSONObject serviceBlocking = TemiRobotInfo.createEntity("Blocking", "serviceBlocking", "set", "state", "switch", null, 1, false, followMeOptional);
            JSONObject serviceEmergencyOverride = TemiRobotInfo.createEntity("Emergency Override", "serviceEmergencyOverride", "set", "state", "button", null, 1, false, emergencyOptional);
            JSONObject serviceTellUser = TemiRobotInfo.createEntity("Tell User", "serviceTellUser", "set", "state", "text", null, 1, false, null);
            JSONObject serviceAskUser = TemiRobotInfo.createEntity("Ask User", "serviceAskUser", "set", "state", "text", null, 1, false, AskUserOptional);

            JSONObject batteryStatus = TemiRobotInfo.createEntity("Battery Status", "batteryStatus", null, "state", "text", null, 1, false, null);
            JSONObject askUserResult = TemiRobotInfo.createEntity("Ask User Result", "askUserResult", null, "state", "text", null, 1, false, null);
            JSONObject LocationStatus = TemiRobotInfo.createEntity("Location Status", "LocationStatus", null, "state", "text", null, 1, false, null);
            JSONObject PositionStatus = TemiRobotInfo.createEntity("Position Status", "PositionStatus", null, "state", "text", null, 1, false, null);




            Log.d(TAG, serviceApp.toString(2));

            MqttPublish("select/"+clientId+"_--_serviceApp/config", serviceApp.toString(), 1, true);
            MqttPublish("select/"+clientId+"_--_serviceLocation/config", serviceLocation.toString(), 1, true);
            MqttPublish("text/"+clientId+"_--_serviceLaunchSite/config", serviceLaunchSite.toString(), 1, true);
            MqttPublish("switch/"+clientId+"_--_serviceFollowMe/config", serviceFollowMe.toString(), 1, true);
            MqttPublish("switch/"+clientId+"_--_serviceFaceRecognition/config", serviceFaceRecognition.toString(), 1, true);
            MqttPublish("switch/"+clientId+"_--_serviceBlocking/config", serviceBlocking.toString(), 1, true);
            MqttPublish("button/"+clientId+"_--_serviceEmergencyOverride/config", serviceEmergencyOverride.toString(), 1, true);
            MqttPublish("text/"+clientId+"_--_serviceTellUser/config", serviceTellUser.toString(), 1, true);
            MqttPublish("text/"+clientId+"_--_serviceAskUser/config", serviceAskUser.toString(), 1, true);

            MqttPublish("text/"+clientId+"_--_batteryStatus/config", batteryStatus.toString(), 1, true);
            MqttPublish("text/"+clientId+"_--_askUserResult/config", askUserResult.toString(), 1, true);
            MqttPublish("text/"+clientId+"_--_LocationStatus/config", LocationStatus.toString(), 1, true);
            MqttPublish("text/"+clientId+"_--_PositionStatus/config", PositionStatus.toString(), 1, true);




            mqttClient.subscribe(mqttBaseTopic + "text/"+clientId+"_--_serviceLaunchSite/set", 2, messageListener);
            mqttClient.subscribe(mqttBaseTopic + "select/"+clientId+"_--_serviceApp/set", 2, messageListener);
            mqttClient.subscribe(mqttBaseTopic + "select/"+clientId+"_--_serviceLocation/set", 2, messageListener);
            mqttClient.subscribe(mqttBaseTopic + "switch/"+clientId+"_--_serviceFollowMe/set", 2, messageListener);
            mqttClient.subscribe(mqttBaseTopic + "switch/"+clientId+"_--_serviceFaceRecognition/set", 2, messageListener);
            mqttClient.subscribe(mqttBaseTopic + "switch/"+clientId+"_--_serviceBlocking/set", 2, messageListener);
            mqttClient.subscribe(mqttBaseTopic + "button/"+clientId+"_--_serviceEmergencyOverride/set", 2, messageListener);
            mqttClient.subscribe(mqttBaseTopic + "text/"+clientId+"_--_serviceTellUser/set", 2, messageListener);
            mqttClient.subscribe(mqttBaseTopic + "text/"+clientId+"_--_serviceAskUser/set", 2, messageListener);*/



            String currentApp = getForegroundApp(this);
            if (currentApp != null) MqttPublish(Objects.requireNonNull(entityConfigs.get("serviceApp")).getPublishTopic(),getForegroundApp(this), 1, true);
            MqttPublish(Objects.requireNonNull(entityConfigs.get("serviceEmergencyOverride")).getPublishTopic(), "abort", 1, true);

            //MqttPublish("select/"+clientId+"_--_serviceLocation/state", r, 1, true);
            MqttPublish(clientId+"/availability","online", 1, true);


        } catch (JSONException | MqttException e) {
            throw new RuntimeException(e);
        }



        /*mqttHandler.addNode("serviceHandler", "Service Handler", "Handler");
        mqttHandler.addProperty("serviceHandler", "serviceApp", "App", "enum", AppListToSend.toString(), 2, messageListener);
        mqttHandler.addProperty("serviceHandler", "serviceLaunchSite", "Launch Site", "string", "", 2, messageListener);
        mqttHandler.addProperty("serviceHandler", "serviceLocation", "Location", "enum", locationListToSend.toString(), 2, messageListener);
        mqttHandler.addProperty("serviceHandler", "serviceFollowMe", "Follow Me", "enum", "start,abort", 2, messageListener);
        mqttHandler.addProperty("serviceHandler", "serviceFaceRecognition", "Recognise Face", "enum", "start,abort", 2, messageListener);
        mqttHandler.addProperty("serviceHandler", "serviceTellUser", "Tell User", "string", "", 2, messageListener);
        mqttHandler.addProperty("serviceHandler", "serviceAskUser", "Ask User", "string", "", 2, messageListener);
        mqttHandler.addProperty("serviceHandler", "serviceBlocking", "Blocking", "enum", "on,off", 2, messageListener);
        mqttHandler.addProperty("serviceHandler", "serviceEmergencyOverride", "Emergency Override", "enum", "on,off", 2, messageListener);

        mqttHandler.addNode("statusHandler", "Status Handler", "Handler");
        mqttHandler.addProperty("statusHandler", "batteryStatus", "Battery Status", "string", "");
        mqttHandler.addProperty("statusHandler", "askUserResult", "Ask User Result", "string", "");
        mqttHandler.addProperty("statusHandler", "LocationStatus", "Location Status", "string", "");
        mqttHandler.addProperty("statusHandler", "PositionStatus", "Position Status", "string", "");

        boolean sub = mqttHandler.MqttSubscribe("/serviceHandler/App", 2, messageListener, true);
        sub = mqttHandler.MqttSubscribe("/serviceHandler/serviceGoTo", 2, messageListener, true);
        sub = mqttHandler.MqttSubscribe("/serviceHandler/serviceFollowMe", 2, messageListener, true);
        sub = mqttHandler.MqttSubscribe("/serviceHandler/serviceFaceRecognition", 2, messageListener, true);
        sub = mqttHandler.MqttSubscribe("/serviceHandler/serviceAskUser", 2, messageListener, true);
        sub = mqttHandler.MqttSubscribe("/serviceHandler/serviceBlocking", 2, messageListener, true);


        mqttHandler.InitDevice("Temi Robot", "4.0.0",  "");*/


        //MqttPublish("/serviceHandler/App", AppListToSend.toString(), 1, true);
        //MqttPublish("/serviceHandler/serviceGoTo", locationListToSend.toString(), 1, true);
        //MqttPublish("/serviceHandler/serviceFollowMe", "", 1, true);
        //MqttPublish("/serviceHandler/serviceEmergencyOverride", "off", 1, true);
        //MqttPublish("/statusHandler/batteryStatus", "" + Objects.requireNonNull(robot.getBatteryData()).getBatteryPercentage(), 1, true);




        handler.postDelayed(new Runnable() {
            @Override
            public void run() {
                try {
                    String mqttMessage = "";
                    if(mqttClient.isConnected())
                        try{
                            MqttPublish(Objects.requireNonNull(entityConfigs.get("batteryStatus")).getPublishTopic(), "" + Objects.requireNonNull(robot.getBatteryData()).getBatteryPercentage(), 1, true);
                            String getApp = getForegroundApp(RoboConnectService.this);
                            if (getApp != null && !getApp.equals(currentApp) ) {
                                currentApp = getApp;
                                Log.i("ForegroundApp", "Current app: " + currentApp);
                                MqttPublish( Objects.requireNonNull(entityConfigs.get("serviceApp")).getPublishTopic(), currentApp, 1, true);
                                // Do something with the app name
                            }
                        }catch(Exception e){
                            e.printStackTrace();
                        }


                } catch (Exception e) {
                    e.printStackTrace();
                }

                // Reschedule the ping.
                handler.postDelayed(this, 15000);
            }
        }, 15000);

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

        String DeviceName = mqttsharedPreferences.getString("DeviceName", robot.getNickName());
        int ProtocolSelection = mqttsharedPreferences.getInt("ProtocolSelection", 0);
        String url = mqttsharedPreferences.getString("url", "");
        String Port = mqttsharedPreferences.getString("Port", "");
        boolean Authentication = mqttsharedPreferences.getBoolean("Authentication", false);
        String LoginID = mqttsharedPreferences.getString("LoginID", "");
        String Password = mqttsharedPreferences.getString("Password", "");

        entityConfigs = new HashMap<>();

        clientId = DeviceName.trim().replaceAll(" ", "_");

        if (clientId.isEmpty() || url.isEmpty() || Port.isEmpty()) {
            stopSelf();
        }
        brokerUri = MqttProtocol[ProtocolSelection]+ "://" + url + ":" + Port;

        // Set up the connection options
        MqttConnectOptions connectOptions = new MqttConnectOptions();
        connectOptions.setAutomaticReconnect(true);
        connectOptions.setConnectionTimeout(15);
        connectOptions.setKeepAliveInterval(60);
        //Todo: talk with professor about setCleanSession ture or false
        connectOptions.setCleanSession(true);
        connectOptions.setAutomaticReconnect(true);
        connectOptions.setMaxInflight(150);
        /* Last will will be used in case of an ungraceful disconnect */
        //Todo: this may create an error on runtime. create private connectOptions and use this keyword and update setWill to that variable
        connectOptions.setWill(mqttBaseTopic +clientId+"/availability", "lost".getBytes(), 1, false);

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
                Log.d("RoboConnectService", "Connection lost to Mqtt Broker");
            }

            @Override
            public void messageArrived(String topic, MqttMessage message) {
                Log.e("ExtendedCallback", "Primary Callback for the mqtt Message not found");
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
                mqttClient.setBufferOpts(disconnectOptions);
            }
            @Override
            public void onFailure(IMqttToken asyncActionToken, Throwable exception) {
                ManageServiceEditor.putInt("ServiceConnected", 0);
                ManageServiceEditor.commit();
                Log.e("RoboConnectService", "Error connecting to broker");
                stopSelf();
            }

        };
        String identifiers[] = {clientId};
        // Connect to the broker
        try {
            mqttClient = new MqttAsyncClient(brokerUri, clientId, new MemoryPersistence());
            mqttClient.setCallback(callBack);
            connectToken = mqttClient.connect(connectOptions, null, mqttActionListener);
            connectToken.waitForCompletion();
            TemiRobotInfo =  new Device("homeassistant", identifiers, DeviceName, "RoboTemi", "TEMI_V1", robot.getRoboxVersion(), robot.getSerialNumber(), null);

        } catch (MqttException | JSONException e) {
            throw new RuntimeException(e);
        }


    }


    @Override
    public void onDestroy() {
        // Stop the service.
        robot.removeOnGoToLocationStatusChangedListener(RoboConnectService.this);
        robot.removeOnFaceRecognizedListener(RoboConnectService.this);
        robot.removeAsrListener(RoboConnectService.this);
        if(mqttClient.isConnected()){
            try {
                mqttClient.disconnect();
                mqttClient.close();
            } catch (MqttException e) {
                Toast.makeText(this, "Error Disconnecting to service", Toast.LENGTH_LONG).show();
                throw new RuntimeException(e);
            }
        }

        ManageServiceEditor.putInt("ServiceConnected", 0);
        ManageServiceEditor.commit();
        Toast.makeText(this, "Service Destroyed", Toast.LENGTH_SHORT).show();
        Log.e("RoboConnect service","Service Destroyed");
        super.onDestroy();
    }

    public boolean MqttPublish(String topic, String msg, int qos , boolean retained){
        if (mqttClient != null && mqttClient.isConnected()){
            MqttMessage message = new MqttMessage(msg.getBytes(StandardCharsets.UTF_8));
            message.setQos(qos);
            message.setRetained(retained);
            try{
                mqttClient.publish(mqttBaseTopic + topic, message);
                Log.d(topic, msg);
                return true;
            } catch (MqttException e) {
                Toast.makeText(this, "Error while Publishing to : " + mqttBaseTopic + topic, Toast.LENGTH_LONG).show();
                e.printStackTrace();
                return false;
            }
        }
        else{
            Log.d(TAG, "MqttPublish: Error while publishing");
        }
        return false;
    }

    //todo:: we were facing problems where if the user interacts with the robot while it is executing a task, then the whole system stops working as the semaphore will not
    // be released and thus the operation will halt
    // so to combat that situation, we created a message queue that listens to the messages send by the smart home platform and then it needs to implement a timeout function of
    // some time that releases semaphore after some time
    // we need:
    // a better way to implement this
    // either with handler and looper
    // ..
    // the idea was that if the user interacts with the robot in between the function execution, then we can just flush the list and release the semaphore
    // a better way is to go through the list of instruction to be executed, and if obstructed, then go to the last location instruction and after any user interactions
    // like ask user and tell user . this ensures that the instructions will be executed even if the instructions flow is interrupted
    // using a execution list instead of handler is gain control over this re-initiate the instruction flow
    // to implement this:
    // pop each message from the queue and add it to an executedQueue;
    // if executorQueue is empty : empty the executedQueue  -> no error occurred while execution
    // if something happened to stop the execution, go to last location instruction after user interaction instruction to prevent redoing the tasks
    // and start executing the list
    // because of how instruction are added and executed in a fragmented manner, it is difficult to know when an error occurred and that's the main thing to implement here
    // may be solved with an implementation with acquireTaskSemaphore(<functionName>) and releaseTaskSemaphore with(<functionName>) with global function name is a great idea to ensure that
    // semaphore is released by the same function as it is acquired by
    // ---if semaphore is released by a timeout or any other function, error occurred in execution
    // may be due to user interaction
    IMqttMessageListener messageListener = (topic, message) -> {
        Log.d(TAG, "MQTT Message Received - Topic: " + topic + ", Message: " + message);
        try {
            String[] topicParts = topic.trim().split("/");
            if (topicParts.length > 2) { // Ensure topic structure is as expected
                String functionName = topicParts[2].split("_--_")[1].trim();
                if(functionName.equals("serviceEmergencyOverride") && message.toString().trim().equalsIgnoreCase("abort")){
                    isEmergency = true;
                    Log.d(TAG, "Emergency override: queue cleared");
                    executorQueue.clear();
                    releaseTaskSemaphore("serviceEmergencyOverride");
                    taskQueueThread.interrupt();
                    return;
                }
                FuncParamMap newTask = new FuncParamMap(functionName, message.toString().trim());


                //executorQueue.add(newTask);
                Log.d(TAG, "Task added to queue: " + functionName);
                if(executorQueue.isEmpty()){
                    executorQueue.add(newTask);
                    taskQueueThread = new Thread(this::processTaskQueue);
                    taskQueueThread.start();
                }else{
                        executorQueue.add(newTask);
                }
            } else {
                Log.w(TAG, "Received message on unexpected topic structure: " + topic);
            }
        } catch (Exception e) {
            Log.e(TAG, "Error handling MQTT message", e);
        }
    };


    private void processTaskQueue(){
        //String currentMethodName = Thread.currentThread().getStackTrace()[1].getMethodName();
        while (!executorQueue.isEmpty()) {

            try {
                // Remove the element from the front of the queue and print it
                FuncParamMap taskToExecute = null;
                    taskToExecute = executorQueue.poll(); // Get the next task from the queue

                if (taskToExecute != null) {
                    String function = taskToExecute.function;
                    String parameter = taskToExecute.parameter;
                    acquireTaskSemaphore(function);
                    /*if (isEmergency) {
                        isEmergency = false;
                        //MqttPublish(Objects.requireNonNull(entityConfigs.get("serviceEmergencyOverride")).getPublishTopic(), "off", 1, true);
                        //releaseTaskSemaphore("serviceEmergencyOverride");
                        break;
                    }*/
                    currentFunction = function;
                    // Get the method by name
                    Method method = this.getClass().getDeclaredMethod(function, String.class);

                    // Invoke the method with parameters
                    method.invoke(this, parameter);
                }
            } catch (Exception e) {
                e.printStackTrace();
                releaseTaskSemaphore("processTaskQueue");
            }
        }
    }

    private void serviceApp(String appName){
        //String currentMethodName = Thread.currentThread().getStackTrace()[1].getMethodName();
        try {
            Log.d("Launcing App",appName);
            String packagename = appNamesPackagePair.get(appName);
            if(packagename !=null) {
                Intent launchApp = getPackageManager().getLaunchIntentForPackage(packagename);
                startActivity(launchApp);

                releaseTaskSemaphore("serviceApp");
            } else {
                Log.e("Launch App", "The received message doesn't contain a valid app name");
            }

        } catch (Exception e) {
            releaseTaskSemaphore("serviceApp" + "Error");
            e.printStackTrace();
        }

    }

    private void serviceLaunchSite(String url){
        //String currentMethodName = Thread.currentThread().getStackTrace()[1].getMethodName();
        try {
            Log.d("Launcing site",url);
            url = url.trim();
            if (!url.startsWith("http://") && !url.startsWith("https://"))
                url = "http://" + url;
            Intent browserIntent = new Intent(Intent.ACTION_VIEW, Uri.parse(url));
            browserIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK); // Add this flag

            startActivity(browserIntent);

            releaseTaskSemaphore("serviceLaunchSite");
        } catch (Exception e) {
            releaseTaskSemaphore("serviceLaunchSite" + "Error");
            e.printStackTrace();
        }
    }


    private void serviceLocation(String location){
        //String currentMethodName = Thread.currentThread().getStackTrace()[1].getMethodName();
        try{
            Log.d("Go-To Location",location);
            if(robot.getLocations().contains(location.trim())){
                robot.goTo(location.trim(), false, null, null);
            }else{
                Log.e("GoTo Service", "unable to find location : " + location + " in current location list");
                releaseTaskSemaphore("serviceLocation");
            }
        }catch (Exception e){
            releaseTaskSemaphore("serviceLocation" + "Error");
            e.printStackTrace();
        }
    }

    @Override
    public void onGoToLocationStatusChanged(@NonNull String location, @NonNull String status, int descriptionId, @NonNull String description) {
        if (status.equals(OnGoToLocationStatusChangedListener.COMPLETE)) {
            MqttPublish(Objects.requireNonNull(entityConfigs.get("serviceLocation")).getPublishTopic(), location, 1, true);
            if (currentFunction.trim().equalsIgnoreCase("serviceLocation")) {
                releaseTaskSemaphore("serviceLocation");
                Log.d("GoTo Service", "semaphore released");
            }
        }
        else if(status.equals(OnGoToLocationStatusChangedListener.ABORT)){
            //MqttPublish("select/"+clientId+"_--_serviceLocation/state", "Abort", 1, true);
            Log.e(TAG, "onGoToLocationStatusChanged: error while going to "+  location);
            if (currentFunction.trim().equalsIgnoreCase("serviceLocation")) {
                releaseTaskSemaphore("serviceLocation");
                Log.d("GoTo Service", "semaphore released");
            }

        }
    }




    private void serviceFollowMe(String state){
        //String currentMethodName = Thread.currentThread().getStackTrace()[1].getMethodName();
        try {
            Log.d("Follow user", state);
            if (state.equalsIgnoreCase("START")) {
                robot.beWithMe();
                releaseTaskSemaphore("serviceFollowMe");
                Log.d("FollowMe", "semaphore released");
            } else if (state.equalsIgnoreCase("ABORT")) {
                robot.stopMovement();
                releaseTaskSemaphore("serviceFollowMe");
                Log.d("FollowMe", "semaphore released");
            }
        } catch (Exception e){
            releaseTaskSemaphore("serviceFollowMe" + "Error");
            e.printStackTrace();
        }
    }

    @Override
    public void onBeWithMeStatusChanged(@NonNull String s) {
        MqttPublish(Objects.requireNonNull(entityConfigs.get("serviceFollowMe")).getPublishTopic(), s, 1, true);
        if (currentFunction.equals("serviceFollowMe")) {
            releaseTaskSemaphore("serviceFollowMe");
            Log.d("FollowMe", "semaphore released");
        }
    }




    private void serviceFaceRecognition(String state){
        //String currentMethodName = Thread.currentThread().getStackTrace()[1].getMethodName();
        try{
            Log.d("Face Recognition", state);
            if(state.equalsIgnoreCase("START")){
                if (robot.checkSelfPermission(Permission.FACE_RECOGNITION) == Permission.GRANTED) {
                    robot.startFaceRecognition();
                }
                else{
                    releaseTaskSemaphore("serviceFaceRecognition");
                    Toast.makeText(RoboConnectService.this, "Please grant permission to use face recognition", Toast.LENGTH_LONG).show();
                }

            }
            else if(state.equalsIgnoreCase("ABORT")){
                robot.stopFaceRecognition();
                releaseTaskSemaphore("serviceFaceRecognition");
            }
        } catch (Exception e){
            releaseTaskSemaphore("serviceFaceRecognition" + "Error");
            e.printStackTrace();
        }
    }

    @Override
    public void onFaceRecognized(@NonNull List<ContactModel> list) {
        if(currentFunction.trim().equalsIgnoreCase("serviceFaceRecognition")){
            releaseTaskSemaphore("serviceFaceRecognition");
        }
        Log.d("FaceRecognition", "semaphore released");
    }




    private void serviceAskUser(String message){
        robot.addAsrListener(RoboConnectService.this);
        //String currentMethodName = Thread.currentThread().getStackTrace()[1].getMethodName();
        //12::what would you like?[button::Tea, coffee]
        Log.d("Ask User", message);
        MqttPublish(Objects.requireNonNull(entityConfigs.get("askUserResult")).getPublishTopic(), "-1::waiting for response", 1, true);
        try{
            String[] parts = message.split("::|\\[|]");

            // check if valid format
            if(parts.length == 4){

                qid = parts[0].trim(); // The first part is the question id
                String question = parts[1].trim(); // The second part is the question
                ask_user_input_type = parts[2].trim(); // The third part is the question type
                askUserOptions = parts[3].split(","); // The remaining parts are the options
                final String[] Speechoptions = {" "};
                handler.post(new Runnable() {
                    @Override
                    public void run() {


                        // Create a custom dialog with a custom view
                        dialog = new Dialog(getApplicationContext());
                        dialog.setContentView(R.layout.popup); // Your custom layout file
                        Objects.requireNonNull(dialog.getWindow()).setType(WindowManager.LayoutParams.TYPE_SYSTEM_ALERT); // This flag is required to show the dialog from a service
                        //dialog.getWindow().setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT)); // This makes the dialog background transparent
                        // Set the dialog to full screen
                        Window window = dialog.getWindow();
                        if (window != null) {
                            WindowManager.LayoutParams layoutParams = new WindowManager.LayoutParams();
                            layoutParams.copyFrom(window.getAttributes());
                            layoutParams.width = WindowManager.LayoutParams.MATCH_PARENT;
                            layoutParams.height = WindowManager.LayoutParams.MATCH_PARENT;
                            window.setAttributes(layoutParams);
                        }

                        // Get the views from the custom layout
                        TextView textView = dialog.findViewById(R.id.askUser_textView);
                        LinearLayout inputLayout = dialog.findViewById(R.id.askUser_inputLayout);
                        Button closebtn = dialog.findViewById(R.id.askUser_close_button);

                        // Set the text for the question
                        textView.setText(question);

                        //close popup when close button is clicked
                        closebtn.setOnClickListener(v -> {
                            dialog.dismiss();
                            robot.removeAsrListener(RoboConnectService.this);
                            MqttPublish(Objects.requireNonNull(entityConfigs.get("askUserResult")).getPublishTopic(),  "Warning::2:: Close button pressed.", 1, true);
                            releaseTaskSemaphore("serviceAskUser");
                        });

                        // handler to remove popup after set amount of time
                        handler = new Handler();
                        popupTimeoutRunnable = () -> {
                            // Hide the popup after the timeout
                            dialog.dismiss();
                            robot.removeAsrListener(RoboConnectService.this);
                            MqttPublish(Objects.requireNonNull(entityConfigs.get("askUserResult")).getPublishTopic(),  "Warning::1:: dialog window timed out.", 1, true);
                            releaseTaskSemaphore("serviceAskUser");
                        };

                        //check for a valid input type and display data
                        if(ask_user_input_type.equalsIgnoreCase("button") || ask_user_input_type.equalsIgnoreCase("buttons") ){ // buttons for options
                            if (askUserOptions.length > 1) {
                                String lastItem = askUserOptions[askUserOptions.length - 1];
                                String[] allButLast = Arrays.copyOf(askUserOptions, askUserOptions.length - 1);
                                Speechoptions[0] = String.join(" ", allButLast) + " or " + lastItem;
                            } else if (askUserOptions.length == 1) {
                                Speechoptions[0] = askUserOptions[0];
                            }
                            View.OnClickListener btn_listener = view -> {
                                //send mqtt message
                                Button button = (Button) view;
                                // Get the text of the button
                                String option = button.getText().toString();
                                MqttPublish(Objects.requireNonNull(entityConfigs.get("askUserResult")).getPublishTopic(), qid + "::" + option, 1, true);
                                Log.d("Button on click", qid + "::" + option);
                                robot.finishConversation();
                                dialog.dismiss();
                                releaseTaskSemaphore("serviceAskUser");
                                handler.removeCallbacks(popupTimeoutRunnable);
                            };

                            // Dynamically create buttons for the options and add them to the layout
                            for (String option : askUserOptions) {
                                Button button = new Button(getApplicationContext());
                                button.setText(option.trim());
                                button.setOnClickListener(btn_listener);
                                button.setHeight(100);
                                button.setTextSize(35);
                                // Create LayoutParams for the Button
                                LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                                        LinearLayout.LayoutParams.WRAP_CONTENT,  // Width
                                        LinearLayout.LayoutParams.WRAP_CONTENT);  // Height

                                // Set the Button's left and right margins
                                if (params instanceof ViewGroup.MarginLayoutParams) {
                                    ((ViewGroup.MarginLayoutParams) params).leftMargin = 25;  // Left margin
                                    ((ViewGroup.MarginLayoutParams) params).rightMargin = 25;  // Right margin
                                }
                                button.setLayoutParams(params);
                                //AutofitHelper.create(button);
                                inputLayout.addView(button);
                            }
                        }
                        else if(ask_user_input_type.equalsIgnoreCase("chat")){
                            if(askUserOptions[0].equalsIgnoreCase("end") || askUserOptions[0].equalsIgnoreCase("stop")){
                                robot.finishConversation();
                                robot.removeAsrListener(RoboConnectService.this);
                                FuncParamMap newTask = new FuncParamMap("serviceTellUser", question.toLowerCase().trim());
                                executorQueue.add(newTask);
                                releaseTaskSemaphore("serviceAskUser");
                                return;
                            }
                        }
                        else if(ask_user_input_type.equalsIgnoreCase("slider") ){ // to implement both slider and likert
                            int min = 0,max = 0;
                            double step = 1;
                            if(askUserOptions.length == 1){
                                max = Integer.parseInt(askUserOptions[0]);
                            }
                            else if (askUserOptions.length == 2 ) {
                                min = Integer.parseInt(askUserOptions[0]);
                                max = Integer.parseInt(askUserOptions[1]);
                            }
                            else if (askUserOptions.length == 3) {
                                min = Integer.parseInt(askUserOptions[0]);
                                max = Integer.parseInt(askUserOptions[1]);
                                step = Double.parseDouble(askUserOptions[2]);
                            }
                        }
                        else if(ask_user_input_type.equalsIgnoreCase("rangeSlider")){
                            int min = 0,max = 0;
                            double step = 1;
                            if(askUserOptions.length == 1){
                                max = Integer.parseInt(askUserOptions[0]);
                            }
                            else if (askUserOptions.length == 2 ) {
                                min = Integer.parseInt(askUserOptions[0]);
                                max = Integer.parseInt(askUserOptions[1]);
                            }
                            else if (askUserOptions.length == 3) {
                                min = Integer.parseInt(askUserOptions[0]);
                                max = Integer.parseInt(askUserOptions[1]);
                                step = Double.parseDouble(askUserOptions[2]);
                            }
                        }

                        else if(ask_user_input_type.equalsIgnoreCase("list")){ // single option from long list

                        }
                        else if(ask_user_input_type.equalsIgnoreCase("checkbox")){ // multiple options
                            // add a submit button
                        }



                        // Show the dialog
                        dialog.show();
                        robot.askQuestion(question +  Speechoptions[0]);
                        // Start the timer
                        handler.postDelayed(popupTimeoutRunnable, 30000);

                    }
                });
            }
            else{
                Toast.makeText(getApplicationContext(), "RoboConnect: wrong askUser format", Toast.LENGTH_LONG).show();
            }
        } catch (Exception e){
            releaseTaskSemaphore("serviceAskUser" + "Error");
            Log.e("Error", "Error while displaying dialogue : ", e);
        }
    }


    @Override
    public void onAsrResult(@NonNull String s) {
        //String currentMethodName = Thread.currentThread().getStackTrace()[1].getMethodName();
        try{
            boolean found = false;
            Log.d("ask user result", s);
            if(ask_user_input_type.equalsIgnoreCase("chat")){
                if(askUserOptions[0].equalsIgnoreCase("start") || askUserOptions[0].equalsIgnoreCase("continue") || askUserOptions[0].equalsIgnoreCase("begin")){
                    robot.finishConversation();
                    robot.removeAsrListener(RoboConnectService.this);
                    MqttPublish(Objects.requireNonNull(entityConfigs.get("askUserResult")).getPublishTopic(), qid + "::" + s.trim(), 1, true);
                    Log.d("asr result", qid + "::" + s.trim());
                    dialog.dismiss();
                    releaseTaskSemaphore("onAsrResult");
                    handler.removeCallbacks(popupTimeoutRunnable);
                }
            } else{
                for(String option : askUserOptions){
                    if(s.trim().toLowerCase(Locale.getDefault()).contains(option.toLowerCase().trim())) {
                        found = true;
                        robot.finishConversation();
                        robot.removeAsrListener(RoboConnectService.this);
                        MqttPublish(Objects.requireNonNull(entityConfigs.get("askUserResult")).getPublishTopic(), qid + "::" + option.trim(), 1, true);
                        Log.d("asr result", qid + "::" + option);
                        dialog.dismiss();
                        releaseTaskSemaphore("onAsrResult");
                        handler.removeCallbacks(popupTimeoutRunnable);
                        break;
                    }
                }
                if(!found){
                    robot.askQuestion("I didn't understood. can you please repeat your answer?");
                    // todo: add OnConversationStatusChangedListener() to release the semaphore if the user didn't answer the question or stops asr
                    // worth adding the releaseTaskSemaphore() to cross button on the in the ask question dialog.
                    // then we don't have add the OnConversationStatusChangedListener() as the sempahore will be auto released after 30 secs.
                }
            }
        }catch (Exception e){
            releaseTaskSemaphore("onAsrResult" + "Error");
            e.printStackTrace();
        }
    }



    private void serviceTellUser(String message){
        //String currentMethodName = Thread.currentThread().getStackTrace()[1].getMethodName();
        try{

            robot.speak(TtsRequest.create(message, true));
            //TODO: release sempahore after message delivery
            // doing it with delay right now.
            TimeUnit.SECONDS.sleep(7);
            releaseTaskSemaphore("serviceTellUser");
        } catch (InterruptedException e){
            Log.d("timeunit", "Interrupted");
            releaseTaskSemaphore("serviceTellUser" + "Error");
            e.printStackTrace();
        }

    }

    private void serviceBlocking(String state){
        //String currentMethodName = Thread.currentThread().getStackTrace()[1].getMethodName();
        Log.d("Start Blocking", state);
        try {
            if (state.equalsIgnoreCase("ON")) {
                blocking = true;
            } else if (state.equalsIgnoreCase("OFF")) {
                blocking = false;
            }
            releaseTaskSemaphore("serviceBlocking");
        } catch (Exception e){
            e.printStackTrace();
            releaseTaskSemaphore("serviceBlocking" + "Error");
        }
    }

    @Override
    public void onCurrentPositionChanged(@NonNull Position position) {
        MqttPublish(Objects.requireNonNull(entityConfigs.get("PositionStatus")).getPublishTopic(), position.toString(), 1, true);
    }

    @Override
    public void onBatteryStatusChanged(@Nullable BatteryData batteryData) {
        if (batteryData == null) {
            MqttPublish(Objects.requireNonNull(entityConfigs.get("batteryStatus")).getPublishTopic(), "Error while reading battery data", 1, true);
        }
        else if(batteryData.isCharging()){
            MqttPublish(Objects.requireNonNull(entityConfigs.get("batteryStatus")).getPublishTopic(), "" + batteryData.getBatteryPercentage() + " % and charging.", 1, true);
        }
        else {
            MqttPublish(Objects.requireNonNull(entityConfigs.get("batteryStatus")).getPublishTopic(), "" + batteryData.getBatteryPercentage() + " % and not charging.", 1, true);
        }

    }



    // --- Custom Semaphore Management ---
    // Try to acquire. Only call this right before an operation that needs it.
    private boolean acquireTaskSemaphore(String functionName) {
        Log.d(TAG, "Attempting to acquire semaphore for: " + functionName);
        try {
            if(blocking){
                // Potentially use a timeout for acquisition if needed, though careful with blocking the processing thread.
                taskSemaphore.acquire();
                if(isEmergency){
                    isEmergency = false;
                    Log.d(TAG, "acquireTaskSemaphore: Semaphore released by the Emergency override");
                    taskSemaphore.release();
                    return false;
                }
                currentExecutingFunction = functionName; // Set which function holds the semaphore
                Log.d(TAG, "Semaphore acquired for: " + functionName);
            }
            return true;
        } catch (InterruptedException e) {
            Log.e(TAG, "Semaphore acquisition interrupted for: " + functionName, e);
            Thread.currentThread().interrupt(); // Restore interruption status
            return false;
        }
    }
    // Release semaphore. Only call this when the specific async operation is truly complete or failed.
    private void releaseTaskSemaphore(String functionName) {
        if(taskSemaphore.availablePermits() < 1){
            taskSemaphore.release();
            if (currentExecutingFunction != null ) {
                if(currentExecutingFunction.equals(functionName)){
                    Log.d(TAG, "Semaphore released by: " + functionName);
                    currentExecutingFunction = null;
                }
                else{
                    // This case is problematic: means semaphore might be released by wrong context or unexpectedly
                    // If it doesn't match, it means a different function's callback is trying to release a semaphore
                    // it didn't acquire, or the state is out of sync.
                    // For safety, only the acquirer should release. If currentExecutingFunction is null, it's an unmatched release.
                    Log.w(TAG, "Attempted to release semaphore by " + functionName + " but current holder is " + currentExecutingFunction + ". Error in sequential queue execution.");
                }

            } else {
                // If no one claims to hold it, but it was acquired
                // Cautiously release if it seems stuck, but this is risky
                Log.w(TAG, "Forcefully released semaphore as no function claimed it.");

            }
        }
    }

    @Override
    public void onRobotReady(boolean b) {

    }



}

class FuncParamMap {
    final String function;
    final String parameter;

    public FuncParamMap(String function, String parameter) {
        this.function = function;
        this.parameter = parameter;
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