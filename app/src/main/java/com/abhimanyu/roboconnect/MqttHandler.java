package com.abhimanyu.roboconnect;

import java.lang.annotation.Retention;
import static java.lang.annotation.RetentionPolicy.SOURCE;

import android.content.Context;
import android.util.Log;
import android.widget.Toast;

import androidx.annotation.StringDef;

import org.eclipse.paho.client.mqttv3.DisconnectedBufferOptions;
import org.eclipse.paho.client.mqttv3.IMqttActionListener;
import org.eclipse.paho.client.mqttv3.IMqttMessageListener;
import org.eclipse.paho.client.mqttv3.IMqttToken;
import org.eclipse.paho.client.mqttv3.MqttAsyncClient;
import org.eclipse.paho.client.mqttv3.MqttCallbackExtended;
import org.eclipse.paho.client.mqttv3.MqttConnectOptions;
import org.eclipse.paho.client.mqttv3.MqttException;
import org.eclipse.paho.client.mqttv3.MqttMessage;
import org.eclipse.paho.client.mqttv3.persist.MemoryPersistence;

import java.nio.charset.StandardCharsets;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

public class MqttHandler {
    private Context context;
    public static final String WSS = "wss", SSL = "ssl", TCP = "tcp";

    private final String brokerUri, clientId;
    private MqttAsyncClient mqttClient;
    private IMqttToken connectToken;
    private  final LinkedHashMap<String, String> nodeInfo = new LinkedHashMap<>(), propertyInfo = new LinkedHashMap<>();
    private String mqttBaseTopic = "RoboConnect/";
    private String nodes = "";

    @Retention(SOURCE)
    @StringDef({WSS, SSL, TCP})
    public @interface MqttProtocol { }
    public MqttHandler(Context context, String clientId, @MqttProtocol String MqttProtocol, String brokerUrl, String port){
        this.context = context;
        this.brokerUri = MqttProtocol + "://" + brokerUrl + ":" + port;
        this.clientId = clientId;
        this.mqttBaseTopic = this.mqttBaseTopic + clientId;
    }

    public boolean MqttConnect(MqttConnectOptions connectOptions, MqttCallbackExtended mqttCallback_Extended, IMqttActionListener mqttActionListener){
        try {
            if (mqttClient != null && mqttClient.isConnected()) {
                mqttClient.disconnect();
            }

            /* Last will will be used in case of an ungraceful disconnect */
            //Todo: this may create an error on runtime. create private connectOptions and use this keyword and update setWill to that variable
            connectOptions.setWill(mqttBaseTopic + "/$state", "lost".getBytes(), 1, false);

            // Initialize the MQTT client
            //Todo: check different MqttAsyncClient initializations
            mqttClient = new MqttAsyncClient(brokerUri, clientId, new MemoryPersistence());
            mqttClient.setCallback(mqttCallback_Extended);

            connectToken = mqttClient.connect(connectOptions, null, mqttActionListener);
            connectToken.waitForCompletion();
            return true;
        } catch (MqttException e) {
            e.printStackTrace();
            return false;
        }
    }

    public boolean MqttDisconnect(){
        try {
            if(mqttClient.isConnected()) {
                PublishStateChange(MqttHandler.DISCONNECTED);
                //mqttClient.publish(mqttBaseTopic + "/$state", "disconnected".getBytes(), 2, false);
                mqttClient.disconnect();
            }
            return true;
        } catch (MqttException e) {
            Toast.makeText(context, "Error connecting to service", Toast.LENGTH_LONG).show();
            e.printStackTrace();
            return false;
        }
    }

    public void MqttBufferOptions(DisconnectedBufferOptions bufferOptions){
        mqttClient.setBufferOpts(bufferOptions);
    }


    public boolean addNode(String node, String name, String type){
        if(!nodes.contains(node)){
            if(nodes.isEmpty())
                nodes = node;
            else nodes += "," + node;
            nodeInfo.put("/" + node + "/$name", name);
            nodeInfo.put("/" + node + "/$type", type);
            nodeInfo.put("/" + node + "/$properties", "");
            return true;
        }
        else{
            Log.e("Add New Node", "node already exists");
            return false;
        }
    }
    public boolean addProperty(String node, String property, String name, String datatype, String format) {
        if(nodes.contains(node) && !Objects.requireNonNull(nodeInfo.get("/" + node + "/$properties")).contains(property)){
            if(Objects.requireNonNull(nodeInfo.get("/" + node + "/$properties")).isEmpty())
                nodeInfo.put("/" + node + "/$properties", nodeInfo.get("/" + node + "/$properties") + property);
            else nodeInfo.put("/" + node + "/$properties", nodeInfo.get("/" + node + "/$properties") + "," + property);
            propertyInfo.put("/" + node + "/" + property + "/$name", name);
            propertyInfo.put("/" + node + "/" + property + "/$settable", "false");
            propertyInfo.put("/" + node + "/" + property + "/$format", format);
            propertyInfo.put("/" + node + "/" + property + "/$datatype", datatype);

            return true;
        }
        else{
            Log.e("Add New Property", "error in adding property");
            return false;
        }
    }

    public boolean addProperty(String node, String property, String name, String datatype, String format, int qos, IMqttMessageListener listener) {
        if(nodes.contains(node) && !Objects.requireNonNull(nodeInfo.get("/" + node + "/$properties")).contains(property)){
            if(Objects.requireNonNull(nodeInfo.get("/" + node + "/$properties")).isEmpty())
                nodeInfo.put("/" + node + "/$properties", nodeInfo.get("/" + node + "/$properties") + property);
            else nodeInfo.put("/" + node + "/$properties", nodeInfo.get("/" + node + "/$properties") + "," + property);
            propertyInfo.put("/" + node + "/" + property + "/$name", name);
            propertyInfo.put("/" + node + "/" + property + "/$settable", "true");
            propertyInfo.put("/" + node + "/" + property + "/$format", format);
            propertyInfo.put("/" + node + "/" + property + "/$datatype", datatype);

            MqttSubscribe("/" + node + "/" + property, qos, listener, true);
            return true;
        }
        else{
            Log.e("Add New Property", "error in adding property");
            return false;
        }
    }

    public boolean InitDevice(String deviceName, String version, String extentions){
        if (mqttClient != null && mqttClient.isConnected()) {
            try {
                mqttClient.publish(mqttBaseTopic + "/$state", MqttHandler.INIT.getBytes(StandardCharsets.UTF_8), 1, true);
                mqttClient.publish(mqttBaseTopic + "/$homie", version.getBytes(StandardCharsets.UTF_8), 1, true);
                mqttClient.publish(mqttBaseTopic + "/$name", deviceName.getBytes(StandardCharsets.UTF_8), 1, true);
                mqttClient.publish(mqttBaseTopic + "/$extensions", extentions.getBytes(StandardCharsets.UTF_8), 1, true);
                mqttClient.publish(mqttBaseTopic + "/$nodes", nodes.getBytes(StandardCharsets.UTF_8), 1, true);
                for (Map.Entry<String, String> node : nodeInfo.entrySet()) {
                    mqttClient.publish(mqttBaseTopic + node.getKey(), node.getValue().getBytes(StandardCharsets.UTF_8), 1, true);
                }
                for (Map.Entry<String, String> property : propertyInfo.entrySet()) {
                    mqttClient.publish(mqttBaseTopic + property.getKey(), property.getValue().getBytes(StandardCharsets.UTF_8), 1, true);
                }
                mqttClient.publish(mqttBaseTopic + "/$state", MqttHandler.READY.getBytes(StandardCharsets.UTF_8), 1, true);
                return true;
            } catch (MqttException e) {
                Toast.makeText(context, "Error while Initializing device", Toast.LENGTH_LONG).show();
                e.printStackTrace();
                return false;
            }
        } else{
            Toast.makeText(context, "Broker is not connected", Toast.LENGTH_LONG).show();
            return false;
        }
    }

    @Retention(SOURCE)
    @StringDef({INIT, READY, DISCONNECTED, SLEEPING, LOST, ALERT})
    public @interface deviceState { }
    public static final String INIT = "init", READY = "ready", DISCONNECTED = "disconnected", SLEEPING = "sleeping", LOST = "lost", ALERT = "alert";
    public void PublishStateChange(@deviceState String deviceState){
        if (mqttClient != null && mqttClient.isConnected()){
            try{
                mqttClient.publish(mqttBaseTopic + "/$state", deviceState.getBytes(StandardCharsets.UTF_8), 1, true);
            }catch(MqttException e){
                Log.e("Update State", "Error encountered while updating state");
                e.printStackTrace();
            }
        }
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
                Toast.makeText(context, "Error while Publishing to : " + mqttBaseTopic + topic, Toast.LENGTH_LONG).show();
                e.printStackTrace();
                return false;
            }
        }
        return false;
    }

    public boolean MqttSubscribe(String topic, int qos, IMqttMessageListener listener, boolean isProperty){
        final boolean[] connectionstatus = {false};
        try{
            if(isProperty)
                topic = mqttBaseTopic + topic + "/set";
            mqttClient.subscribe(topic, qos, null, new IMqttActionListener() {
                @Override
                public void onSuccess(IMqttToken asyncActionToken) { connectionstatus[0] = true;}
                @Override
                public void onFailure(IMqttToken asyncActionToken, Throwable exception) { connectionstatus[0] = false; }
            }, listener);
            Log.d("Subscribed to Topic", topic);
        }catch(MqttException e){
            connectionstatus[0] = true;
        }
        return connectionstatus[0];
    }

    public boolean isConnected(){
        return mqttClient.isConnected();
    }



}

 /*
     MqttPublish("/launchHandler/launchApp/$meta/$mainkey-ids", "stateDescription", 1, false);
     MqttPublish("/launchHandler/launchApp/$tags", "state", 1, false);

    MqttPublish("/launchHandler/launchApp/$meta/stateDescription/$key", "stateDescription", 1, false);
    MqttPublish("/launchHandler/launchApp/$meta/stateDescription/$value", "test", 1, false);

    MqttPublish("/launchHandler/launchApp/$meta/alexa/$subkey-ids", "type,step-speed", 2, false);

    MqttPublish("/launchHandler/launchApp/$meta/alexa/type/$key", "type", 2, false);
    MqttPublish("/launchHandler/launchApp/$meta/alexa/type/$value", "oscillating", 2, false);
    MqttPublish("/launchHandler/launchApp/$meta/alexa/type/$key", "step-speed", 2, false);
    MqttPublish("/launchHandler/launchApp/$meta/alexa/type/$value", "3", 2, false);

    */



/*
    REFERENCES:
        https://developer.android.com/reference/android/support/annotation/StringDef
        https://stackoverflow.com/questions/11466799/how-to-display-a-toast-message-in-from-a-class-that-doesnt-extend-activity
 */
