package cl.benjamin.jarvis;

import android.Manifest;
import android.app.NotificationManager;
import android.content.Intent;
import android.graphics.Color;
import android.os.Bundle;
import android.provider.Settings;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;
import android.content.pm.PackageManager;

import java.util.ArrayList;
import java.util.List;

import cl.benjamin.jarvis.modes.ModeConfig;
import cl.benjamin.jarvis.modes.ModeRepository;

public class ModesActivity extends AppCompatActivity {
    private final List<ModeConfig> modes = new ArrayList<>();
    private Spinner modeSpinner;
    private EditText nameInput;
    private EditText hintsInput;
    private EditText responseInput;
    private CheckBox askCheck;
    private CheckBox silentCheck;
    private CheckBox dndCheck;
    private CheckBox calendarCheck;
    private CheckBox batteryCheck;
    private boolean loading;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        modes.addAll(ModeRepository.load(this));
        buildUi();
        refreshSpinner(0);
    }

    private void buildUi() {
        ScrollView scroll = new ScrollView(this);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(24), dp(28), dp(24), dp(36));
        root.setBackgroundColor(Color.rgb(6, 20, 29));
        scroll.addView(root);

        TextView title = text("MODOS Y RUTINAS", 27, Color.rgb(67, 217, 255));
        root.addView(title);
        root.addView(text("Cree rutinas que JARVIS pueda sugerir según el contexto.",
                14, Color.rgb(156, 199, 212)));

        modeSpinner = new Spinner(this);
        root.addView(modeSpinner, marginParams(56, 22));
        modeSpinner.setOnItemSelectedListener(new SimpleItemSelectedListener(position -> {
            if (!loading) loadMode(position);
        }));

        Button newButton = new Button(this);
        newButton.setText("NUEVO MODO");
        newButton.setOnClickListener(view -> clearForm());
        root.addView(newButton, marginParams(54, 10));

        nameInput = input("Nombre del modo", false);
        hintsInput = input("Contextos separados por coma: trabajo, oficina, pega…", true);
        responseInput = input("Respuesta: Sí, señor. Activando…", true);
        root.addView(nameInput, marginParams(58, 18));
        root.addView(hintsInput, marginParams(90, 10));
        root.addView(responseInput, marginParams(82, 10));

        askCheck = check("Preguntar cuando JARVIS solo infiera la intención", true);
        silentCheck = check("Poner llamadas y notificaciones en silencio", false);
        dndCheck = check("Activar No molestar", false);
        calendarCheck = check("Leer los eventos del calendario de hoy", false);
        batteryCheck = check("Informar el nivel de batería", false);
        root.addView(askCheck);
        root.addView(silentCheck);
        root.addView(dndCheck);
        root.addView(calendarCheck);
        root.addView(batteryCheck);

        Button saveButton = new Button(this);
        saveButton.setText("GUARDAR MODO");
        saveButton.setOnClickListener(view -> saveMode());
        root.addView(saveButton, marginParams(62, 20));

        Button deleteButton = new Button(this);
        deleteButton.setText("ELIMINAR MODO SELECCIONADO");
        deleteButton.setOnClickListener(view -> deleteSelected());
        root.addView(deleteButton, marginParams(58, 10));

        setContentView(scroll);
    }

    private void refreshSpinner(int selected) {
        loading = true;
        List<String> names = new ArrayList<>();
        for (ModeConfig mode : modes) names.add(mode.name);
        modeSpinner.setAdapter(new ArrayAdapter<>(this,
                android.R.layout.simple_spinner_dropdown_item, names));
        if (!modes.isEmpty()) modeSpinner.setSelection(Math.max(0,
                Math.min(selected, modes.size() - 1)));
        loading = false;
        if (!modes.isEmpty()) loadMode(modeSpinner.getSelectedItemPosition());
    }

    private void loadMode(int position) {
        if (position < 0 || position >= modes.size()) return;
        ModeConfig mode = modes.get(position);
        nameInput.setText(mode.name);
        hintsInput.setText(mode.hints);
        responseInput.setText(mode.response);
        askCheck.setChecked(mode.askWhenInferred);
        silentCheck.setChecked(mode.silentPhone);
        dndCheck.setChecked(mode.doNotDisturb);
        calendarCheck.setChecked(mode.readCalendar);
        batteryCheck.setChecked(mode.reportBattery);
    }

    private void clearForm() {
        modeSpinner.setSelection(0);
        nameInput.setText("");
        hintsInput.setText("");
        responseInput.setText("Sí, señor. Activando el modo.");
        askCheck.setChecked(true);
        silentCheck.setChecked(false);
        dndCheck.setChecked(false);
        calendarCheck.setChecked(false);
        batteryCheck.setChecked(false);
        nameInput.requestFocus();
    }

    private void saveMode() {
        String name = nameInput.getText().toString().trim();
        if (name.isEmpty()) {
            Toast.makeText(this, "Ingrese un nombre para el modo", Toast.LENGTH_SHORT).show();
            return;
        }
        ModeConfig mode = new ModeConfig();
        mode.name = name;
        mode.hints = hintsInput.getText().toString().trim();
        mode.response = responseInput.getText().toString().trim();
        mode.askWhenInferred = askCheck.isChecked();
        mode.silentPhone = silentCheck.isChecked();
        mode.doNotDisturb = dndCheck.isChecked();
        mode.readCalendar = calendarCheck.isChecked();
        mode.reportBattery = batteryCheck.isChecked();

        int existing = -1;
        for (int i = 0; i < modes.size(); i++) {
            if (modes.get(i).name.equalsIgnoreCase(name)) existing = i;
        }
        if (existing >= 0) modes.set(existing, mode);
        else {
            modes.add(mode);
            existing = modes.size() - 1;
        }
        ModeRepository.save(this, modes);
        refreshSpinner(existing);
        requestDndAccessIfNeeded(mode);
        if (mode.readCalendar && ContextCompat.checkSelfPermission(this,
                Manifest.permission.READ_CALENDAR) != PackageManager.PERMISSION_GRANTED) {
            ActivityCompat.requestPermissions(this,
                    new String[]{Manifest.permission.READ_CALENDAR}, 40);
        }
        Toast.makeText(this, "Modo guardado", Toast.LENGTH_SHORT).show();
    }

    private void requestDndAccessIfNeeded(ModeConfig mode) {
        NotificationManager manager = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (mode.doNotDisturb && !manager.isNotificationPolicyAccessGranted()) {
            startActivity(new Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS));
        }
    }

    private void deleteSelected() {
        int position = modeSpinner.getSelectedItemPosition();
        if (position < 0 || position >= modes.size()) return;
        modes.remove(position);
        if (modes.isEmpty()) modes.add(ModeRepository.defaultWorkMode());
        ModeRepository.save(this, modes);
        refreshSpinner(0);
    }

    private EditText input(String hint, boolean multiline) {
        EditText edit = new EditText(this);
        edit.setHint(hint);
        edit.setHintTextColor(Color.rgb(109, 168, 183));
        edit.setTextColor(Color.WHITE);
        edit.setSingleLine(!multiline);
        edit.setPadding(dp(14), dp(8), dp(14), dp(8));
        return edit;
    }

    private CheckBox check(String label, boolean checked) {
        CheckBox box = new CheckBox(this);
        box.setText(label);
        box.setTextColor(Color.rgb(189, 236, 247));
        box.setTextSize(15);
        box.setChecked(checked);
        box.setPadding(0, dp(9), 0, dp(9));
        return box;
    }

    private TextView text(String value, int size, int color) {
        TextView view = new TextView(this);
        view.setText(value);
        view.setTextSize(size);
        view.setTextColor(color);
        view.setPadding(0, dp(6), 0, dp(6));
        return view;
    }

    private ViewGroup.LayoutParams marginParams(int height, int top) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(height));
        params.topMargin = dp(top);
        return params;
    }

    private int dp(int value) {
        return (int) (value * getResources().getDisplayMetrics().density);
    }
}
