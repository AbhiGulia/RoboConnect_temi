package com.example.roboconnect;

import android.app.Service;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.os.Handler;
import android.os.IBinder;
import android.content.SharedPreferences;
import android.util.Log;
import android.widget.Toast;

//import com.google.gson.Gson;

import org.eclipse.paho.client.mqttv3.DisconnectedBufferOptions;
import org.eclipse.paho.client.mqttv3.IMqttActionListener;
import org.eclipse.paho.client.mqttv3.IMqttDeliveryToken;
import org.eclipse.paho.client.mqttv3.IMqttMessageListener;
import org.eclipse.paho.client.mqttv3.IMqttToken;
import org.eclipse.paho.client.mqttv3.MqttCallbackExtended;
import org.eclipse.paho.client.mqttv3.MqttConnectOptions;
import org.eclipse.paho.client.mqttv3.MqttMessage;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;


public class RoboConnectService extends Service {
    private final String[] MqttProtocol = new String[]{"wss", "ssl", "tcp"};
    private SharedPreferences.Editor ManageServiceEditor;
    private Handler handler = new Handler();
    private TreeMap<String, String> appNamesPackagePair;
    private String MQTTBaseTopic = "RoboConnect/TemiRobot/";
    private MqttHandler mqttHandler;
    private String ListVerifier = "";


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

        ListVerifier += "TemiRobotAppList";
        String AppListToSend = "TemiRobotAppList::";
        for (Map.Entry<String, String> node : appNamesPackagePair.entrySet()) {
            if(node.getKey().equals(appNamesPackagePair.lastKey()))
                AppListToSend += node.getKey() + "=" + node.getKey();
            else
                AppListToSend += node.getKey() + "=" + node.getKey() + ",";
        }



        IMqttMessageListener LaunchApp = new IMqttMessageListener(){
            @Override
            public void messageArrived(String topic, MqttMessage message) throws Exception {
                try {
                    Log.d(topic,message.toString());
                    String packagename = appNamesPackagePair.get(message.toString());
                    if(packagename !=null) {
                        Intent launchApp = getPackageManager().getLaunchIntentForPackage(packagename);
                        startActivity(launchApp);
                    } else {
                        Log.e("Launch App", "The received message doesn't contain a valid app name");
                    }
                } catch (Exception e) {
                    e.printStackTrace();
                }
            }
        };

        mqttHandler.addNode("launchHandler", "Launch Handler", "Handler");
        mqttHandler.addProperty("launchHandler", "launchApp", "Launch App", "string", "", "true");
        mqttHandler.addProperty("launchHandler", "serviceGoTo", "Go-To Location", "string", "", "true");

        mqttHandler.addNode("verifier", "Verification Handler", "Handler");
        mqttHandler.addProperty("verifier", "verificationList", "verification List", "string", "", "false");

        boolean sub = mqttHandler.MqttSubscribe("/launchHandler/launchApp", 2, LaunchApp, true);
        mqttHandler.MqttSubscribe("RoboConnect/TemiRobot/test", 2, LaunchApp, false);


        mqttHandler.InitDevice("RoboConnect/TemiRobot", "4.0.0", "Temi Robot", "");

        mqttHandler.MqttPublish("/launchHandler/launchApp", AppListToSend, 1, false);
        mqttHandler.MqttPublish("/verifier/verificationList", ListVerifier, 1, false);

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
        connectOptions.setMaxInflight(30);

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