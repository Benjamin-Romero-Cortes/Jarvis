package cl.benjamin.jarvis.modes;

import android.content.Context;

import org.json.JSONArray;

import java.util.ArrayList;
import java.util.List;

public class ModeRepository {
    private static final String PREFS = "jarvis_modes";
    private static final String KEY = "modes";

    public static List<ModeConfig> load(Context context) {
        String raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getString(KEY, "");
        List<ModeConfig> modes = new ArrayList<>();
        try {
            JSONArray array = new JSONArray(raw);
            for (int i = 0; i < array.length(); i++) {
                modes.add(ModeConfig.fromJson(array.getJSONObject(i)));
            }
        } catch (Exception ignored) { }
        if (modes.isEmpty()) modes.add(defaultWorkMode());
        return modes;
    }

    public static void save(Context context, List<ModeConfig> modes) {
        JSONArray array = new JSONArray();
        for (ModeConfig mode : modes) {
            try { array.put(mode.toJson()); } catch (Exception ignored) { }
        }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit().putString(KEY, array.toString()).apply();
    }

    public static ModeConfig defaultWorkMode() {
        ModeConfig mode = new ModeConfig();
        mode.name = "Trabajo";
        mode.hints = "trabajo, oficina, pega, laboratorio, jornada laboral";
        mode.response = "Sí, señor. Activando el modo trabajo.";
        mode.askWhenInferred = true;
        mode.silentPhone = true;
        mode.readCalendar = true;
        mode.reportBattery = true;
        return mode;
    }
}
