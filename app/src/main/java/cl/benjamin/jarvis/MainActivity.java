package cl.benjamin.jarvis;

import android.Manifest;
import android.app.role.RoleManager;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraManager;
import android.media.AudioManager;
import android.media.ToneGenerator;
import android.net.Uri;
import android.os.BatteryManager;
import android.os.Build;
import android.os.Bundle;
import android.provider.AlarmClock;
import android.provider.MediaStore;
import android.provider.Settings;
import android.speech.RecognitionListener;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;
import android.speech.tts.TextToSpeech;
import android.view.KeyEvent;
import android.view.View;
import android.widget.Button;
import android.widget.ProgressBar;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.app.ActivityCompat;

import java.text.Normalizer;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class MainActivity extends AppCompatActivity implements TextToSpeech.OnInitListener {
    private static final String ACTION_VOICE_ASSIST = "android.intent.action.VOICE_ASSIST";
    private static final String ACTION_VOICE_COMMAND = "android.intent.action.VOICE_COMMAND";
    private static final int REQUEST_MICROPHONE = 11;
    private static final int REQUEST_CAMERA = 12;

    private TextView statusText;
    private TextView transcriptText;
    private ProgressBar listeningIndicator;
    private TextToSpeech textToSpeech;
    private SpeechRecognizer speechRecognizer;
    private ToneGenerator toneGenerator;
    private boolean autoListen;
    private boolean torchEnabled;
    private boolean pendingTorch;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        statusText = findViewById(R.id.statusText);
        transcriptText = findViewById(R.id.transcriptText);
        listeningIndicator = findViewById(R.id.listeningIndicator);
        Button listenButton = findViewById(R.id.listenButton);
        Button assistantButton = findViewById(R.id.assistantButton);

        textToSpeech = new TextToSpeech(this, this);
        toneGenerator = new ToneGenerator(AudioManager.STREAM_MUSIC, 55);
        configureSpeechRecognizer();

        listenButton.setOnClickListener(view -> beginListening());
        assistantButton.setOnClickListener(view -> requestAssistantRole());
        autoListen = shouldAutoListen(getIntent());
    }

    private boolean shouldAutoListen(Intent intent) {
        String action = intent.getAction();
        return intent.getBooleanExtra("AUTO_LISTEN", false)
                || Intent.ACTION_ASSIST.equals(action)
                || ACTION_VOICE_ASSIST.equals(action)
                || ACTION_VOICE_COMMAND.equals(action);
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        if (shouldAutoListen(intent)) statusText.postDelayed(this::beginListening, 250);
    }

    private void configureSpeechRecognizer() {
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            statusText.setText("No hay un servicio de voz disponible");
            return;
        }
        speechRecognizer = SpeechRecognizer.createSpeechRecognizer(this);
        speechRecognizer.setRecognitionListener(new RecognitionListener() {
            @Override public void onReadyForSpeech(Bundle params) {
                statusText.setText("Escuchando");
                listeningIndicator.setVisibility(View.VISIBLE);
            }
            @Override public void onBeginningOfSpeech() { statusText.setText("Le escucho…"); }
            @Override public void onRmsChanged(float rmsdB) { }
            @Override public void onBufferReceived(byte[] buffer) { }
            @Override public void onEndOfSpeech() { statusText.setText("Procesando…"); }
            @Override public void onError(int error) {
                listeningIndicator.setVisibility(View.INVISIBLE);
                if (error == SpeechRecognizer.ERROR_NO_MATCH
                        || error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT) {
                    statusText.setText("No alcancé a escuchar");
                } else {
                    statusText.setText("No pude iniciar la escucha. Intente nuevamente.");
                }
            }
            @Override public void onResults(Bundle results) {
                listeningIndicator.setVisibility(View.INVISIBLE);
                ArrayList<String> matches = results.getStringArrayList(
                        SpeechRecognizer.RESULTS_RECOGNITION);
                if (matches != null && !matches.isEmpty()) executeCommand(matches.get(0));
            }
            @Override public void onPartialResults(Bundle partialResults) {
                ArrayList<String> partial = partialResults.getStringArrayList(
                        SpeechRecognizer.RESULTS_RECOGNITION);
                if (partial != null && !partial.isEmpty()) transcriptText.setText(partial.get(0));
            }
            @Override public void onEvent(int eventType, Bundle params) { }
        });
    }

    private void beginListening() {
        if (ActivityCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO)
                != PackageManager.PERMISSION_GRANTED) {
            ActivityCompat.requestPermissions(this,
                    new String[]{Manifest.permission.RECORD_AUDIO}, REQUEST_MICROPHONE);
            return;
        }
        if (speechRecognizer == null) {
            configureSpeechRecognizer();
            if (speechRecognizer == null) return;
        }
        if (textToSpeech != null) textToSpeech.stop();
        speechRecognizer.cancel();
        toneGenerator.startTone(ToneGenerator.TONE_PROP_BEEP, 110);

        Intent intent = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
        intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
        intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE, "es-CL");
        intent.putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true);
        intent.putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3);
        transcriptText.setText("Diga una orden");
        statusText.postDelayed(() -> speechRecognizer.startListening(intent), 160);
    }

    private void executeCommand(String spokenText) {
        String command = normalize(spokenText);
        transcriptText.setText("“" + spokenText + "”");

        if (command.contains("hola") || command.equals("jarvis")) {
            respond(greeting() + ", Benjamin. ¿En qué puedo ayudar?");
        } else if (command.contains("hora")) {
            respond("Son las " + new SimpleDateFormat("HH:mm", locale()).format(new Date()) + ".");
        } else if (command.contains("fecha") || command.contains("que dia")) {
            respond("Hoy es " + new SimpleDateFormat("EEEE d 'de' MMMM", locale())
                    .format(new Date()) + ".");
        } else if (command.contains("bateria")) {
            BatteryManager manager = (BatteryManager) getSystemService(BATTERY_SERVICE);
            int level = manager.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY);
            respond("La batería está al " + level + " por ciento.");
        } else if (command.contains("linterna") || command.contains("luz")) {
            toggleTorch();
        } else if (command.contains("sube el volumen") || command.contains("mas volumen")) {
            changeVolume(AudioManager.ADJUST_RAISE, "Subiendo el volumen.");
        } else if (command.contains("baja el volumen") || command.contains("menos volumen")) {
            changeVolume(AudioManager.ADJUST_LOWER, "Bajando el volumen.");
        } else if (command.contains("silencio") || command.contains("silenciar")) {
            changeVolume(AudioManager.ADJUST_MUTE, "Silenciando.");
        } else if (containsAny(command, "pausa", "pausar musica", "deten la musica")) {
            mediaKey(KeyEvent.KEYCODE_MEDIA_PAUSE, "Pausando.");
        } else if (containsAny(command, "reproduce", "continuar musica", "reanuda")) {
            mediaKey(KeyEvent.KEYCODE_MEDIA_PLAY, "Reproduciendo.");
        } else if (containsAny(command, "siguiente cancion", "siguiente tema")) {
            mediaKey(KeyEvent.KEYCODE_MEDIA_NEXT, "Siguiente.");
        } else if (containsAny(command, "cancion anterior", "tema anterior")) {
            mediaKey(KeyEvent.KEYCODE_MEDIA_PREVIOUS, "Volviendo a la anterior.");
        } else if (command.contains("temporizador")) {
            setTimer(command);
        } else if (command.contains("alarma")) {
            setAlarm(command);
        } else if (command.startsWith("busca ") || command.startsWith("buscar ")
                || command.startsWith("investiga ")) {
            searchWeb(spokenText);
        } else if (command.contains("abre ") || command.contains("abrir ")) {
            openRequestedApp(command);
        } else if (command.contains("camara")) {
            respondThenLaunch("Abriendo la cámara.",
                    new Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA));
        } else if (command.contains("ajustes") || command.contains("configuracion")) {
            respondThenLaunch("Abriendo los ajustes.", new Intent(Settings.ACTION_SETTINGS));
        } else {
            respond("Entendí la solicitud, pero esa función todavía no está disponible.");
        }
    }

    private void openRequestedApp(String command) {
        Map<String, String> apps = new HashMap<>();
        apps.put("whatsapp", "com.whatsapp");
        apps.put("spotify", "com.spotify.music");
        apps.put("youtube", "com.google.android.youtube");
        apps.put("instagram", "com.instagram.android");
        apps.put("chatgpt", "com.openai.chatgpt");
        apps.put("gmail", "com.google.android.gm");
        apps.put("correo", "com.google.android.gm");
        apps.put("mapas", "com.google.android.apps.maps");
        apps.put("maps", "com.google.android.apps.maps");

        for (Map.Entry<String, String> app : apps.entrySet()) {
            if (command.contains(app.getKey())) {
                Intent launch = getPackageManager().getLaunchIntentForPackage(app.getValue());
                if (launch != null) respondThenLaunch("Abriendo " + app.getKey() + ".", launch);
                else respond("No encuentro " + app.getKey() + " instalado.");
                return;
            }
        }
        if (command.contains("camara")) {
            respondThenLaunch("Abriendo la cámara.",
                    new Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA));
        } else if (command.contains("ajustes") || command.contains("configuracion")) {
            respondThenLaunch("Abriendo los ajustes.", new Intent(Settings.ACTION_SETTINGS));
        } else {
            respond("Todavía no conozco esa aplicación.");
        }
    }

    private void changeVolume(int direction, String response) {
        AudioManager audio = (AudioManager) getSystemService(AUDIO_SERVICE);
        audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, direction, AudioManager.FLAG_SHOW_UI);
        respond(response);
    }

    private void mediaKey(int keyCode, String response) {
        AudioManager audio = (AudioManager) getSystemService(AUDIO_SERVICE);
        audio.dispatchMediaKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, keyCode));
        audio.dispatchMediaKeyEvent(new KeyEvent(KeyEvent.ACTION_UP, keyCode));
        respond(response);
    }

    private void toggleTorch() {
        if (ActivityCompat.checkSelfPermission(this, Manifest.permission.CAMERA)
                != PackageManager.PERMISSION_GRANTED) {
            pendingTorch = true;
            ActivityCompat.requestPermissions(this, new String[]{Manifest.permission.CAMERA},
                    REQUEST_CAMERA);
            return;
        }
        try {
            CameraManager manager = (CameraManager) getSystemService(CAMERA_SERVICE);
            for (String id : manager.getCameraIdList()) {
                Boolean flash = manager.getCameraCharacteristics(id)
                        .get(CameraCharacteristics.FLASH_INFO_AVAILABLE);
                Integer facing = manager.getCameraCharacteristics(id)
                        .get(CameraCharacteristics.LENS_FACING);
                if (Boolean.TRUE.equals(flash) && facing != null
                        && facing == CameraCharacteristics.LENS_FACING_BACK) {
                    torchEnabled = !torchEnabled;
                    manager.setTorchMode(id, torchEnabled);
                    respond(torchEnabled ? "Linterna encendida." : "Linterna apagada.");
                    return;
                }
            }
            respond("No encontré una linterna disponible.");
        } catch (Exception exception) {
            respond("No pude controlar la linterna.");
        }
    }

    private void setTimer(String command) {
        int amount = firstNumber(command, 5);
        boolean hours = command.contains("hora");
        Intent timer = new Intent(AlarmClock.ACTION_SET_TIMER)
                .putExtra(AlarmClock.EXTRA_LENGTH, amount * (hours ? 3600 : 60))
                .putExtra(AlarmClock.EXTRA_MESSAGE, "Temporizador de JARVIS")
                .putExtra(AlarmClock.EXTRA_SKIP_UI, false);
        respondThenLaunch("Configurando un temporizador de " + amount
                + (hours ? " horas." : " minutos."), timer);
    }

    private void setAlarm(String command) {
        String tail = command.substring(command.indexOf("alarma") + 6);
        Matcher time = Pattern.compile("(?:a las|para las)?\\s*(\\d{1,2})(?:[: ](\\d{2}))?")
                .matcher(tail);
        if (!time.find()) {
            respond("Dígame la hora de la alarma.");
            return;
        }
        int hour = Math.min(23, Integer.parseInt(time.group(1)));
        int minute = time.group(2) == null ? 0 : Math.min(59, Integer.parseInt(time.group(2)));
        Intent alarm = new Intent(AlarmClock.ACTION_SET_ALARM)
                .putExtra(AlarmClock.EXTRA_HOUR, hour)
                .putExtra(AlarmClock.EXTRA_MINUTES, minute)
                .putExtra(AlarmClock.EXTRA_MESSAGE, "Alarma de JARVIS")
                .putExtra(AlarmClock.EXTRA_SKIP_UI, false);
        respondThenLaunch("Configurando la alarma para las "
                + String.format(locale(), "%02d:%02d.", hour, minute), alarm);
    }

    private void searchWeb(String original) {
        String query = original.replaceFirst("(?i)^(busca|buscar|investiga)\\s+", "");
        if (query.trim().isEmpty()) {
            respond("¿Qué desea buscar?");
            return;
        }
        Intent search = new Intent(Intent.ACTION_WEB_SEARCH).putExtra("query", query);
        if (search.resolveActivity(getPackageManager()) == null) {
            search = new Intent(Intent.ACTION_VIEW,
                    Uri.parse("https://www.google.com/search?q=" + Uri.encode(query)));
        }
        respondThenLaunch("Buscando " + query + ".", search);
    }

    private int firstNumber(String command, int fallback) {
        Matcher matcher = Pattern.compile("\\d+").matcher(command);
        return matcher.find() ? Integer.parseInt(matcher.group()) : fallback;
    }

    private boolean containsAny(String value, String... options) {
        for (String option : options) if (value.contains(option)) return true;
        return false;
    }

    private String greeting() {
        int hour = Integer.parseInt(new SimpleDateFormat("H", locale()).format(new Date()));
        if (hour < 12) return "Buenos días";
        if (hour < 20) return "Buenas tardes";
        return "Buenas noches";
    }

    private String normalize(String value) {
        return Normalizer.normalize(value.toLowerCase(locale()), Normalizer.Form.NFD)
                .replaceAll("\\p{M}", "");
    }

    private Locale locale() { return new Locale("es", "CL"); }

    private void respondThenLaunch(String message, Intent intent) {
        respond(message);
        statusText.postDelayed(() -> {
            try { startActivity(intent); }
            catch (Exception exception) { respond("No pude completar esa acción."); }
        }, 450);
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

    private void requestAssistantRole() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            RoleManager roleManager = getSystemService(RoleManager.class);
            if (roleManager != null && roleManager.isRoleAvailable(RoleManager.ROLE_ASSISTANT)) {
                if (roleManager.isRoleHeld(RoleManager.ROLE_ASSISTANT)) {
                    respond("JARVIS ya es el asistente predeterminado.");
                } else {
                    startActivity(roleManager.createRequestRoleIntent(RoleManager.ROLE_ASSISTANT));
                }
                return;
            }
        }
        startActivity(new Intent(Settings.ACTION_VOICE_INPUT_SETTINGS));
    }

    @Override
    public void onInit(int status) {
        if (status == TextToSpeech.SUCCESS) {
            textToSpeech.setLanguage(locale());
            textToSpeech.setSpeechRate(0.93f);
            if (autoListen) statusText.postDelayed(this::beginListening, 300);
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions,
                                           int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        boolean granted = grantResults.length > 0
                && grantResults[0] == PackageManager.PERMISSION_GRANTED;
        if (requestCode == REQUEST_MICROPHONE) {
            if (granted) beginListening();
            else respond("Necesito permiso para usar el micrófono.");
        } else if (requestCode == REQUEST_CAMERA) {
            if (granted && pendingTorch) {
                pendingTorch = false;
                toggleTorch();
            } else if (!granted) {
                respond("Necesito permiso de cámara para controlar la linterna.");
            }
        }
    }

    @Override
    protected void onDestroy() {
        if (speechRecognizer != null) speechRecognizer.destroy();
        if (toneGenerator != null) toneGenerator.release();
        if (textToSpeech != null) {
            textToSpeech.stop();
            textToSpeech.shutdown();
        }
        super.onDestroy();
    }
}
