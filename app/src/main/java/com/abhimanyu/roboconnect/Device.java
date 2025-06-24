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

    private JSONObject deviceData;
    private final String baseTopic;
    public Device(String baseTopic, String[] identifiers, String name,
                  String manufacturer, String model,
                  String swVersion, String hwVersion, Map<String, Object> optional) throws JSONException {
        this.baseTopic = baseTopic;
        deviceData =  new JSONObject()
                .put("identifiers", new JSONArray(identifiers))
                .put("name", name)
                .put("mf", manufacturer)
                .put("mdl", model)
                .put("sw", swVersion)
                .put("hw", hwVersion);
        if(optional != null) addOptionalFields(deviceData, optional);

    }

    // Sensor entity
    public JSONObject createEntity(String name, String uniqueId, String commandTopic,
                                       String stateTopic, String entityPlatform, JSONObject entityAvailability,
                                       int qos, boolean retain, Map<String, Object> optional) throws JSONException {
        if (entityPlatform == null || !SUPPORTED_ENTITY_PLATFORMS.contains(entityPlatform)){
            throw new IllegalArgumentException("Invalid entity platform: " + entityPlatform);
        };
        // Common device metadata

        String unique_id = deviceData.optString("name").trim().replace(" ", "_") + "_--_" + uniqueId;
        JSONObject config = new JSONObject()
                .put("~", this.baseTopic + "/" + entityPlatform + "/" + unique_id)
                .put("name", name)
                .put("uniq_id", unique_id)
                .put("dev", deviceData)
                .put("qos", qos)
                .put("retain", retain);

        if(stateTopic != null) config.put("stat_t", "~/" + stateTopic);
        if (commandTopic != null) config.put("cmd_t", "~/" + commandTopic);
        if(entityAvailability != null) config.put("avty", entityAvailability);
        else config.put("avty_t", baseTopic + "/" + deviceData.get("name").toString().trim().replace(" ", "_") + "/availability");
        addOptionalFields(config, optional);
        return config;
    }
    public JSONObject entityAvailability(String payload_available, String payload_not_available, String topic) throws JSONException {
        JSONObject availability = new JSONObject()
                .put("topic", topic);
        if(payload_available != null) availability.put("pl_avail", payload_available);
        if(payload_not_available != null) availability.put("pl_not_avail", payload_not_available);

        return availability;
    }

    public String getDeviceName() {
        return deviceData.optString("name").trim().replace(" ", "_");
    }


    // Helper method for optional fields
    private static void addOptionalFields(JSONObject config, Map<String, Object> optional) throws JSONException {
        if (optional == null) return;

        for (Map.Entry<String, Object> entry : optional.entrySet()) {
            config.put(entry.getKey(), entry.getValue());
        }
    }
}

class DeviceEntityConfiguration {
    private final String name;
    private final String uniqueId;
    private final String commandTopic;
    private final String stateTopic;
    private final String entityPlatform;
    private final JSONObject entityAvailability;
    private final int qos;
    private final boolean retain;
    private final Map<String, Object> optional;
    private final String deviceName = RoboConnectService.getDeviceName();

    public DeviceEntityConfiguration(String name, String uniqueId, String commandTopic,
                               String stateTopic, String entityPlatform,
                               JSONObject entityAvailability, int qos,
                               boolean retain, Map<String, Object> optional) {
        this.name = name;
        this.uniqueId = uniqueId;
        this.commandTopic = commandTopic;
        this.stateTopic = stateTopic;
        this.entityPlatform = entityPlatform;
        this.entityAvailability = entityAvailability;
        this.qos = qos;
        this.retain = retain;
        this.optional = optional;
    }

    // Getters for each field…
    public String getName() { return name; }
    public String getUniqueId() { return uniqueId; }
    public String getCommandTopic() { return commandTopic; }
    public String getStateTopic() { return stateTopic; }
    public String getEntityPlatform() { return entityPlatform; }
    public JSONObject getEntityAvailability() { return entityAvailability; }
    public int getQos() { return qos; }
    public boolean isRetain() { return retain; }
    public Map<String, Object> getOptional() { return optional; }
    public String getConfigTopic() {
        return String.format("%s/%s_--_%s/config", entityPlatform, deviceName, uniqueId);
    }

    public String getSubscribeTopic() {
        return (commandTopic == null) ? null :
                String.format("%s/%s_--_%s/set", entityPlatform, deviceName, uniqueId);
    }

    public String getPublishTopic() {
        return (stateTopic == null) ? null :
                String.format("%s/%s_--_%s/state", entityPlatform, deviceName, uniqueId);
    }

}

