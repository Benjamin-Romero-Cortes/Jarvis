package cl.benjamin.jarvis;

import android.Manifest;
import android.app.Activity;
import android.app.role.RoleManager;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.BatteryManager;
import android.os.Bundle;
import android.provider.MediaStore;
import android.provider.Settings;
import android.speech.RecognizerIntent;
import android.speech.tts.TextToSpeech;
import android.widget.Button;
import android.widget.TextView;

import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.app.ActivityCompat;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.Locale;

public class MainActivity extends AppCompatActivity implements TextToSpeech.OnInitListener {
    private static final String ACTION_VOICE_ASSIST = "android.intent.action.VOICE_ASSIST";
    private static final String ACTION_VOICE_COMMAND = "android.intent.action.VOICE_COMMAND";
    private static final int REQUEST_SPEECH = 10;
    private static final int REQUEST_MICROPHONE = 11;

    private TextView statusText;
    private TextToSpeech textToSpeech;
    private boolean autoListen;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        statusText = findViewById(R.id.statusText);
        Button listenButton = findViewById(R.id.listenButton);
        Button assistantButton = findViewById(R.id.assistantButton);
        textToSpeech = new TextToSpeech(this, this);

        listenButton.setOnClickListener(view -> beginListening());
        assistantButton.setOnClickListener(view -> requestAssistantRole());
        autoListen = getIntent().getBooleanExtra("AUTO_LISTEN", false);

        if (Intent.ACTION_ASSIST.equals(getIntent().getAction())
                || ACTION_VOICE_ASSIST.equals(getIntent().getAction())
                || ACTION_VOICE_COMMAND.equals(getIntent().getAction())) {
            autoListen = true;
        }
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        if (intent.getBooleanExtra("AUTO_LISTEN", false)
                || Intent.ACTION_ASSIST.equals(intent.getAction())
                || ACTION_VOICE_ASSIST.equals(intent.getAction())
                || ACTION_VOICE_COMMAND.equals(intent.getAction())) {
            statusText.postDelayed(this::beginListening, 350);
        }
    }

    private void requestAssistantRole() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            RoleManager roleManager = getSystemService(RoleManager.class);
            if (roleManager != null && roleManager.isRoleAvailable(RoleManager.ROLE_ASSISTANT)) {
                if (roleManager.isRoleHeld(RoleManager.ROLE_ASSISTANT)) {
                    respond("JARVIS ya es el asistente predeterminado.");
                } else {
                    startActivityForResult(
                            roleManager.createRequestRoleIntent(RoleManager.ROLE_ASSISTANT),
                            12);
                }
                return;
            }
        }

        try {
            startActivity(new Intent(Settings.ACTION_VOICE_INPUT_SETTINGS));
        } catch (Exception exception) {
            startActivity(new Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS));
        }
    }

    @Override
    public void onInit(int status) {
        if (status == TextToSpeech.SUCCESS) {
            textToSpeech.setLanguage(new Locale("es", "CL"));
            textToSpeech.setSpeechRate(0.95f);
            if (autoListen) {
                speak("A su servicio.");
                statusText.postDelayed(this::beginListening, 700);
            }
        }
    }

    private void beginListening() {
        if (ActivityCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO)
                != PackageManager.PERMISSION_GRANTED) {
            ActivityCompat.requestPermissions(this,
                    new String[]{Manifest.permission.RECORD_AUDIO}, REQUEST_MICROPHONE);
            return;
        }

        Intent intent = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
        intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
        intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE, "es-CL");
        intent.putExtra(RecognizerIntent.EXTRA_PROMPT, "¿Qué necesita?");
        statusText.setText("Escuchando…");

        try {
            startActivityForResult(intent, REQUEST_SPEECH);
        } catch (Exception exception) {
            respond("No encontré un servicio de reconocimiento de voz instalado.");
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, @Nullable Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != REQUEST_SPEECH) return;

        if (resultCode == Activity.RESULT_OK && data != null) {
            ArrayList<String> results = data.getStringArrayListExtra(
                    RecognizerIntent.EXTRA_RESULTS);
            if (results != null && !results.isEmpty()) {
                executeCommand(results.get(0));
                return;
            }
        }
        statusText.setText("No alcancé a escuchar. Inténtelo nuevamente.");
    }

    private void executeCommand(String spokenText) {
        String command = spokenText.toLowerCase(new Locale("es", "CL"));
        statusText.setText("Usted: " + spokenText);

        if (command.contains("hola") || command.contains("jarvis")) {
            respond("Hola, Benjamin. ¿En qué puedo ayudar?");
        } else if (command.contains("hora")) {
            String time = new SimpleDateFormat("HH:mm", new Locale("es", "CL"))
                    .format(new Date());
            respond("Son las " + time + ".");
        } else if (command.contains("batería") || command.contains("bateria")) {
            BatteryManager manager = (BatteryManager) getSystemService(BATTERY_SERVICE);
            int level = manager.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY);
            respond("La batería está al " + level + " por ciento.");
        } else if (command.contains("cámara") || command.contains("camara")) {
            respond("Abriendo la cámara.");
            startActivity(new Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA));
        } else if (command.contains("ajustes") || command.contains("configuración")) {
            respond("Abriendo los ajustes.");
            startActivity(new Intent(Settings.ACTION_SETTINGS));
        } else {
            respond("Escuché: " + spokenText + ". Todavía no tengo una acción para esa orden.");
        }
    }

    private void respond(String message) {
        statusText.setText(message);
        speak(message);
    }

    private void speak(String message) {
        if (textToSpeech != null) {
            textToSpeech.speak(message, TextToSpeech.QUEUE_FLUSH, null, "jarvis_reply");
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions,
                                           int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQUEST_MICROPHONE && grantResults.length > 0
                && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
            beginListening();
        } else if (requestCode == REQUEST_MICROPHONE) {
            respond("Necesito permiso para usar el micrófono.");
        }
    }

    @Override
    protected void onDestroy() {
        if (textToSpeech != null) {
            textToSpeech.stop();
            textToSpeech.shutdown();
        }
        super.onDestroy();
    }
}
