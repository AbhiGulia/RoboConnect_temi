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
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

//import com.google.gson.Gson;

import androidx.annotation.NonNull;

import com.robotemi.sdk.Robot;
import com.robotemi.sdk.Robot.AsrListener;
import com.robotemi.sdk.TtsRequest;
import com.robotemi.sdk.face.ContactModel;
import com.robotemi.sdk.face.OnFaceRecognizedListener;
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
import org.eclipse.paho.client.mqttv3.MqttCallbackExtended;
import org.eclipse.paho.client.mqttv3.MqttConnectOptions;
import org.eclipse.paho.client.mqttv3.MqttMessage;

import java.lang.reflect.Method;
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

import me.grantland.widget.AutofitHelper;


public class RoboConnectService extends Service implements OnGoToLocationStatusChangedListener, OnFaceRecognizedListener, OnRobotReadyListener, OnCurrentPositionChangedListener, AsrListener {
    private final String[] MqttProtocol = {"tcp", "ssl", "wss"};
    private SharedPreferences.Editor ManageServiceEditor;
    private Handler handler = new Handler();
    private TreeMap<String, String> appNamesPackagePair;
    private String MQTTBaseTopic = "RoboConnect/";
    private String DeviceName = "Temi Robot", ClientID = "Temi_Robot";
    private MqttHandler mqttHandler;
    private String currentApp = "", currentLocation = "";
    private Dialog dialog;
    private String qid;
    private String[] askUserOptions;
    private Runnable popupTimeoutRunnable;
    private Robot robot;

    private final Semaphore executeSemaphore = new Semaphore(1, true);
    private long timeSinceSemaphore = System. currentTimeMillis();
    private boolean blocking = true;
    private static volatile Queue<FuncParamMap> executorQueue = new LinkedList<>();


    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {

        robot.addOnGoToLocationStatusChangedListener(RoboConnectService.this);
        robot.addOnFaceRecognizedListener(RoboConnectService.this);
        robot.addAsrListener(RoboConnectService.this);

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
                AppListToSend.append(node.getKey());
            else
                AppListToSend.append(node.getKey()).append(",");
        }

        StringBuffer locationListToSend = new StringBuffer();
        List<String> savedLocations = robot.getLocations();
        for(String location : savedLocations){
            if(location.equals(savedLocations.get(savedLocations.size()-1))){
                locationListToSend.append(location);
            }
            else{
                locationListToSend.append(location).append(",");
            }
        }
        Log.d("apps", AppListToSend.toString().split(",")[0]);

        mqttHandler.addNode("serviceHandler", "Service Handler", "Handler");
        mqttHandler.addProperty("serviceHandler", "App", "App", "enum", AppListToSend.toString(), 2, messageListener);
        mqttHandler.addProperty("serviceHandler", "serviceGoTo", "Go-To Location", "enum", locationListToSend.toString(), 2, messageListener);
        mqttHandler.addProperty("serviceHandler", "serviceFollowMe", "Follow Me", "enum", "start,abort", 2, messageListener);
        mqttHandler.addProperty("serviceHandler", "serviceFaceRecognition", "Recognise Face", "string", "", 2, messageListener);
        mqttHandler.addProperty("serviceHandler", "serviceTellUser", "Tell User", "string", "", 2, messageListener);
        mqttHandler.addProperty("serviceHandler", "serviceAskUser", "Ask User", "string", "", 2, messageListener);
        mqttHandler.addProperty("serviceHandler", "serviceBlocking", "Blocking", "enum", "on,off", 2, messageListener);

        mqttHandler.addNode("statusHandler", "Status Handler", "Handler");
        mqttHandler.addProperty("statusHandler", "batteryStatus", "Battery Status", "string", "");
        mqttHandler.addProperty("statusHandler", "askUserResult", "Ask User Result", "string", "");
        mqttHandler.addProperty("statusHandler", "LocationStatus", "Location Status", "string", "");
        mqttHandler.addProperty("statusHandler", "PositionStatus", "Position Status", "string", "");

        /*boolean sub = mqttHandler.MqttSubscribe("/serviceHandler/App", 2, messageListener, true);
        sub = mqttHandler.MqttSubscribe("/serviceHandler/serviceGoTo", 2, messageListener, true);
        sub = mqttHandler.MqttSubscribe("/serviceHandler/serviceFollowMe", 2, messageListener, true);
        sub = mqttHandler.MqttSubscribe("/serviceHandler/serviceFaceRecognition", 2, messageListener, true);
        sub = mqttHandler.MqttSubscribe("/serviceHandler/serviceAskUser", 2, messageListener, true);
        sub = mqttHandler.MqttSubscribe("/serviceHandler/serviceBlocking", 2, messageListener, true);*/


        mqttHandler.InitDevice("Temi Robot", "4.0.0",  "");


        //mqttHandler.MqttPublish("/serviceHandler/App", AppListToSend.toString(), 1, true);
        //mqttHandler.MqttPublish("/serviceHandler/serviceGoTo", locationListToSend.toString(), 1, true);
        mqttHandler.MqttPublish("/serviceHandler/serviceFollowMe", "", 1, true);
        mqttHandler.MqttPublish("/serviceHandler/serviceFaceRecognition", "ON=ON,OFF=OFF", 1, true);
        //mqttHandler.MqttPublish("/statusHandler/battery", "99", 1, true);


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

        String DeviceName = mqttsharedPreferences.getString("DeviceName", "");
        int ProtocolSelection = mqttsharedPreferences.getInt("ProtocolSelection", 0);
        String url = mqttsharedPreferences.getString("url", "");
        String Port = mqttsharedPreferences.getString("Port", "");
        boolean Authentication = mqttsharedPreferences.getBoolean("Authentication", false);
        String LoginID = mqttsharedPreferences.getString("LoginID", "");
        String Password = mqttsharedPreferences.getString("Password", "");

        ClientID = DeviceName.trim().replaceAll(" ", "_");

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
        connectOptions.setMaxInflight(150);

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
        robot.removeOnGoToLocationStatusChangedListener(RoboConnectService.this);
        robot.removeOnFaceRecognizedListener(RoboConnectService.this);
        robot.removeAsrListener(RoboConnectService.this);
        mqttHandler.MqttDisconnect();
        super.onDestroy();
        ManageServiceEditor.putInt("ServiceConnected", 0);
        ManageServiceEditor.commit();
        Toast.makeText(this, "Service Destroyed", Toast.LENGTH_SHORT).show();
        Log.e("RoboConnect service","Service Destroyed");
    }


    IMqttMessageListener messageListener = new IMqttMessageListener(){
        @Override
        public void messageArrived(String topic, MqttMessage message) throws Exception {
            try{
                Log.d(topic, message.toString());
                String functionName = topic.toString().split("/")[3];
                if(executorQueue.isEmpty()){
                    executorQueue.add(new FuncParamMap(functionName, message.toString()));
                    new Thread(() -> {
                        executeQueueFunctions();
                    }).start();

                }else{
                    executorQueue.add(new FuncParamMap(functionName, message.toString()));
                }


            } catch (Exception e) {
                e.printStackTrace();
            }
        }
    };


    private void executeQueueFunctions(){
        if (!executorQueue.isEmpty()) {
            // Remove the element from the front of the queue and print it
            FuncParamMap funcParamset = executorQueue.poll();
            String function = funcParamset.function;
            String parameter = funcParamset.parameter;

            try {
                acquireSemaphore();
                // Get the method by name
                Method method = this.getClass().getDeclaredMethod(function, String.class);

                // Invoke the method with parameters
                method.invoke(this, parameter);
            } catch (Exception e) {
                e.printStackTrace();
                releaseSemaphore();
            }
            // Recursively print the rest of the queue
            executeQueueFunctions();
        }
    }

    private void App(String appName){
        try {
            Log.d("Launcing App",appName);
            String packagename = appNamesPackagePair.get(appName);
            if(packagename !=null) {
                Intent launchApp = getPackageManager().getLaunchIntentForPackage(packagename);
                startActivity(launchApp);
                releaseSemaphore();
            } else {
                Log.e("Launch App", "The received message doesn't contain a valid app name");
            }

        } catch (Exception e) {
            e.printStackTrace();
        }

    }
    private void serviceGoTo(String location){
        try{
            Log.d("Go-To Location",location);
            if(robot.getLocations().contains(location.trim())){
                robot.goTo(location.trim(), false, null, null);
            }else{
                Log.e("GoTo Service", "unable to find location : " + location + " in current location list");
            }
        }catch (Exception e){
            e.printStackTrace();
        }
    }

    @Override
    public void onGoToLocationStatusChanged(@NonNull String location, @NonNull String status, int descriptionId, @NonNull String description) {
        if(status.equals(OnGoToLocationStatusChangedListener.COMPLETE)){
            releaseSemaphore();
            Log.d("GoTo Service", "semaphore released");
        }
    }




    private void serviceFollowMe(String state){
        try {
            Log.d("Follow user", state);
            if (state.equalsIgnoreCase("START")) {
                robot.beWithMe();
                releaseSemaphore();
                Log.d("FollowMe", "semaphore released");
            } else if (state.equalsIgnoreCase("ABORT")) {
                robot.stopMovement();
                releaseSemaphore();
                Log.d("FollowMe", "semaphore released");
            }
        } catch (Exception e){
            e.printStackTrace();
        }
    }



    private void serviceFaceRecognition(String state){
        try{
            Log.d("Face Recognition", state);
            if(state.equalsIgnoreCase("START")){
                if (robot.checkSelfPermission(Permission.FACE_RECOGNITION) == Permission.GRANTED) {
                    robot.startFaceRecognition();
                }
                else{
                    releaseSemaphore();
                    Toast.makeText(RoboConnectService.this, "Please grant permission to use face recognition", Toast.LENGTH_LONG);
                }

            }
            else if(state.equalsIgnoreCase("ABORT")){
                robot.stopFaceRecognition();
                releaseSemaphore();
            }
        } catch (Exception e){
            e.printStackTrace();
        }
    }

    @Override
    public void onFaceRecognized(@NonNull List<ContactModel> list) {
        releaseSemaphore();
        Log.d("FaceRecognition", "semaphore released");
    }




    private void serviceAskUser(String message){
        //12::what would you like?[button::Tea, coffee]
        Log.d("Ask User", message);
        mqttHandler.MqttPublish("/statusHandler/askUserResult", "-1::waiting for response", 1, true);
        try{
            String[] parts = message.split("::|\\[|\\]|::");

            // check if valid format
            if(parts.length == 4){

                qid = parts[0].trim(); // The first part is the question id
                String question = parts[1].trim(); // The second part is the question
                String type = parts[2].trim(); // The third part is the question type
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
                            releaseSemaphore();
                        });

                        // handler to remove popup after set amount of time
                        handler = new Handler();
                        popupTimeoutRunnable = () -> {
                            // Hide the popup after the timeout
                            dialog.dismiss();
                            releaseSemaphore();
                        };

                        //check for a valid input type and display data
                        if(type.equalsIgnoreCase("button") || type.equalsIgnoreCase("buttons") ){ // buttons for options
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
                                mqttHandler.MqttPublish("/statusHandler/askUserResult", qid + "::" + option, 1, true);
                                Log.d("Button on click", qid + "::" + option);
                                robot.finishConversation();
                                dialog.dismiss();
                                releaseSemaphore();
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
                        else if(type.equalsIgnoreCase("likecart")){
                            // Check if the second item is a valid range
                            if (askUserOptions.length == 2 ) {
                                int min = Integer.parseInt(askUserOptions[0]);
                                int max = Integer.parseInt(askUserOptions[1]);
                            }
                        }
                        else if(type.equalsIgnoreCase("list")){ // single option from long list

                        }
                        else if(type.equalsIgnoreCase("checkbox")){ // multiple options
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
            Log.e("Error", "Error while displaying dialogue : ", e);
        }
    }


    @Override
    public void onAsrResult(@NonNull String s) {
        try{
            boolean found = false;
            Log.d("ask user reasult", s);
            for(String option : askUserOptions){
                if(s.toLowerCase(Locale.getDefault()).contains(option.toLowerCase().trim())) {
                    robot.finishConversation();
                    mqttHandler.MqttPublish("/statusHandler/askUserResult", qid + "::" + option.trim(), 1, true);
                    Log.d("asr result", qid + "::" + option);
                    dialog.dismiss();
                    releaseSemaphore();
                    handler.removeCallbacks(popupTimeoutRunnable);
                    found = true;
                    break;
                }
            }
            if(!found){
                robot.askQuestion("I didn't understood. can you please repeat your answer?");
               // todo: add OnConversationStatusChangedListener() to release the semaphore if the user didn't answer the question or stops asr
                // worth adding the releaseSemaphore() to cross button on the in the ask question dialog.
                // then we don't have add the OnConversationStatusChangedListener() as the sempahore will be auto released after 30 secs.
            }

        }catch (Exception e){
            e.printStackTrace();
        }
    }



    private void serviceTellUser(String message){
        try{

            robot.speak(TtsRequest.create(message, true));
            //TODO: release sempahore after message delivery
            // doing it with delay right now.
            TimeUnit.SECONDS.wait(7);
            releaseSemaphore();
        } catch (InterruptedException e){
            e.printStackTrace();
        }

    }

    private void serviceBlocking(String state){
        Log.d("Start Blocking", state);
        try {
            if (state.equalsIgnoreCase("ON")) {
                blocking = true;
            } else if (state.equalsIgnoreCase("OFF")) {
                blocking = false;
            }
            releaseSemaphore();
        } catch (Exception e){
            e.printStackTrace();
        }
    }

    @Override
    public void onCurrentPositionChanged(@NonNull Position position) {
        mqttHandler.MqttPublish("/statusHandler/PositionStatus", position.toString(), 1, true);
    }




    private void acquireSemaphore() throws InterruptedException {
        executeSemaphore.acquire();
        if(blocking == false){
            executeSemaphore.release();
        }
    }
    private void releaseSemaphore(){
        if(executeSemaphore.availablePermits()<1){
            executeSemaphore.release();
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