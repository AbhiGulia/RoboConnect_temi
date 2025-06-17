package com.abhimanyu.roboconnect;

import android.util.Log;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.Arrays;
import java.util.List;
import java.util.Map;


public class Device {

    private static final List<String> SUPPORTED_ENTITY_PLATFORMS = Arrays.asList( "binary_sensor", "button", "event", "notify", "number", "select", "sensor", "switch", "text" );

    private static JSONObject deviceData;
    public Device(String[] identifiers, String name,
                  String manufacturer, String model,
                  String swVersion, String hwVersion) throws JSONException {
        deviceData =  new JSONObject()
                .put("ids", new JSONArray(identifiers))
                .put("name", name)
                .put("mf", manufacturer)
                .put("mdl", model)
                .put("sw", swVersion)
                .put("hw", hwVersion);
    }
    public Device(String[] identifiers, String name,
                  String manufacturer, String model,
                  String swVersion, String hwVersion, Map<String, Object> optional) throws JSONException {
        deviceData =  new JSONObject()
                .put("identifiers", new JSONArray(identifiers))
                .put("name", name)
                .put("mf", manufacturer)
                .put("mdl", model)
                .put("sw", swVersion)
                .put("hw", hwVersion);
        addOptionalFields(deviceData, optional);

    }

    // Sensor entity
    public static JSONObject addEntity(String name, String uniqueId, String commandTopic,
                                       String stateTopic, String entityPlatform, String availabilityTopic, JSONObject entityAvailability,
                                       JSONObject device, int qos, boolean retain, Map<String, Object> optional) throws JSONException {
        if (entityPlatform == null || !SUPPORTED_ENTITY_PLATFORMS.contains(entityPlatform)){
            throw new IllegalArgumentException("Invalid entity platform: " + entityPlatform);
        };
        // Common device metadata
        String baseTopic = "homeassistant";
        JSONObject config = new JSONObject()
                .put("~", baseTopic + "/" + entityPlatform + "/" + deviceData.get("name") + "_" + uniqueId)
                .put("name", name)
                .put("uniq_id", deviceData.get("name") + "_" + uniqueId)
                .put("stat_t", "~" + stateTopic)
                .put("dev", device)
                .put("qos", qos)
                .put("retain", retain);


        if (commandTopic != null) config.put("cmd_t", "~" + commandTopic);
        if(entityAvailability != null) config.put("avty", entityAvailability);
        else if(availabilityTopic != null) config.put("avty_t", "~" + availabilityTopic);
        addOptionalFields(config, optional);
        return config;
    }
    public static JSONObject entityAvailability(String payload_available, String payload_not_available, String topic) throws JSONException {
        JSONObject availability = new JSONObject()
                .put("topic", topic);
        if(payload_available != null) availability.put("pl_avail", payload_available);
        if(payload_not_available != null) availability.put("pl_not_avail", payload_not_available);

        return availability;
    }


    // Helper method for optional fields
    private static void addOptionalFields(JSONObject config, Map<String, Object> optional) throws JSONException {
        if (optional == null) return;

        for (Map.Entry<String, Object> entry : optional.entrySet()) {
            config.put(entry.getKey(), entry.getValue());
        }
    }
}

