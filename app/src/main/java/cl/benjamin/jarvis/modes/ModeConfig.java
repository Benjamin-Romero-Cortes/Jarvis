package cl.benjamin.jarvis.modes;

import org.json.JSONException;
import org.json.JSONObject;

public class ModeConfig {
    public String name = "";
    public String hints = "";
    public String response = "Sí, señor. Activando el modo.";
    public boolean askWhenInferred = true;
    public boolean silentPhone;
    public boolean doNotDisturb;
    public boolean readCalendar;
    public boolean reportBattery;

    public JSONObject toJson() throws JSONException {
        return new JSONObject()
                .put("name", name)
                .put("hints", hints)
                .put("response", response)
                .put("askWhenInferred", askWhenInferred)
                .put("silentPhone", silentPhone)
                .put("doNotDisturb", doNotDisturb)
                .put("readCalendar", readCalendar)
                .put("reportBattery", reportBattery);
    }

    public static ModeConfig fromJson(JSONObject json) {
        ModeConfig mode = new ModeConfig();
        mode.name = json.optString("name");
        mode.hints = json.optString("hints");
        mode.response = json.optString("response", "Sí, señor. Activando el modo.");
        mode.askWhenInferred = json.optBoolean("askWhenInferred", true);
        mode.silentPhone = json.optBoolean("silentPhone");
        mode.doNotDisturb = json.optBoolean("doNotDisturb");
        mode.readCalendar = json.optBoolean("readCalendar");
        mode.reportBattery = json.optBoolean("reportBattery");
        return mode;
    }
}
