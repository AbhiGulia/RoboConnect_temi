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

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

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

    String tmpmessage1 = "{\n  \"name\": \"Current Temperature\",\n  \"device_class\": \"temperature\",\n  \"state_topic\": \"your_device/sensor/temperature/state\",\n  \"unit_of_measurement\": \"°C\",\n  \"unique_id\": \"temp_device_temperature\",\n  \"device\": {\n    \"identifiers\": [\"temperature_device_123\"],\n    \"name\": \"Temperature Controller\",\n    \"manufacturer\": \"YourBrand\",\n    \"model\": \"v1.0\",\n    \"sw_version\": \"1.0.0\"\n  }\n}";
    String tmpmessage2 = "{\n  \"name\": \"Humidity\",\n  \"device_class\": \"humidity\",\n  \"state_topic\": \"your_device/sensor/humidity/state\",\n  \"unit_of_measurement\": \"%\",\n  \"unique_id\": \"temp_device_humidity\",\n  \"device\": {\n    \"identifiers\": [\"temperature_device_123\"],\n    \"name\": \"Temperature Controller\",\n    \"manufacturer\": \"YourBrand\",\n    \"model\": \"v1.0\",\n    \"sw_version\": \"1.0.0\"\n  }\n}";

    String tmpmessage3 = "{\n  \"name\": \"Target Temperature\",\n  \"cmd_t\": \"your_device/select/temperature_setting/set\",\n  \"stat_t\": \"your_device/select/temperature_setting/state\",\n  \"ops\": [\"1\", \"2\", \"3\", \"4\", \"5\", \"6\", \"7\", \"8\", \"9\", \"10\"],\n  \"uniq_id\": \"temp_device_setpoint\",\n  \"dev\": {\n    \"ids\": [\"temperature_device_123\"]\n  }\n}";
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


/*class device{
    private String Identifier;
    private String Name;
    private String manufacturer;
    private String model;
    private String model_id;
    private String Serial_number;
    private String hw_version;
    private String sw_version;
    private String configuration_url;

}

public class device {
    // Common device metadata
    public static JSONObject deviceData;
    public device(String[] identifiers, String name,
                                          String manufacturer, String model,
                                          String swVersion, String hwVersion) throws JSONException {
        deviceData =  new JSONObject()
                .put("identifiers", new JSONArray(identifiers))
                .put("name", name)
                .put("mf", manufacturer)
                .put("mdl", model)
                .put("sw", swVersion)
                .put("hw", hwVersion);
    }
    public device(String[] identifiers, String name,
                  String manufacturer, String model, String model_id,
                  String swVersion, String hwVersion) throws JSONException {
        deviceData =  new JSONObject()
                .put("identifiers", new JSONArray(identifiers))
                .put("name", name)
                .put("mf", manufacturer)
                .put("mdl", model)
                .put("mdl_id", model_id)
                .put("sw", swVersion)
                .put("hw", hwVersion);
    }

    // Sensor entity
    public static JSONObject createSensor(String name, String uniqueId, String stateTopic,
                                          String deviceClass, String unit,
                                          JSONObject device, Map<String, Object> optional) {
        JSONObject config = new JSONObject()
                .put("name", name)
                .put("unique_id", uniqueId)
                .put("state_topic", stateTopic)
                .put("device", device);

        if (deviceClass != null) config.put("device_class", deviceClass);
        if (unit != null) config.put("unit_of_measurement", unit);
        addOptionalFields(config, optional);
        return config;
    }

    // Select entity
    public static JSONObject createSelect(String name, String uniqueId, String commandTopic,
                                          String stateTopic, String[] options,
                                          JSONObject device, Map<String, Object> optional) {
        JSONObject config = new JSONObject()
                .put("name", name)
                .put("unique_id", uniqueId)
                .put("command_topic", commandTopic)
                .put("state_topic", stateTopic)
                .put("options", new JSONArray(options))
                .put("device", device);

        addOptionalFields(config, optional);
        return config;
    }

    // Number entity
    public static JSONObject createNumber(String name, String uniqueId, String commandTopic,
                                          String stateTopic, double min, double max, double step,
                                          JSONObject device, Map<String, Object> optional) {
        JSONObject config = new JSONObject()
                .put("name", name)
                .put("unique_id", uniqueId)
                .put("command_topic", commandTopic)
                .put("state_topic", stateTopic)
                .put("min", min)
                .put("max", max)
                .put("step", step)
                .put("device", device);

        addOptionalFields(config, optional);
        return config;
    }

    // Binary Sensor entity
    public static JSONObject createBinarySensor(String name, String uniqueId, String stateTopic,
                                                String deviceClass, String payloadOn, String payloadOff,
                                                JSONObject device, Map<String, Object> optional) {
        JSONObject config = new JSONObject()
                .put("name", name)
                .put("unique_id", uniqueId)
                .put("state_topic", stateTopic)
                .put("device", device);

        if (deviceClass != null) config.put("device_class", deviceClass);
        if (payloadOn != null) config.put("payload_on", payloadOn);
        if (payloadOff != null) config.put("payload_off", payloadOff);
        addOptionalFields(config, optional);
        return config;
    }

    // Helper method for optional fields
    private static void addOptionalFields(JSONObject config, Map<String, Object> optional) {
        if (optional == null) return;

        for (Map.Entry<String, Object> entry : optional.entrySet()) {
            config.put(entry.getKey(), entry.getValue());
        }
    }
}
*/