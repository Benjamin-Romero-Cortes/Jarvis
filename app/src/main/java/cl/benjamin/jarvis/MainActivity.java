package cl.benjamin.jarvis;

import android.Manifest;
import android.app.NotificationManager;
import android.app.role.RoleManager;
import android.content.Intent;
import android.content.ComponentName;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.database.Cursor;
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
import android.provider.CalendarContract;
import android.speech.RecognitionListener;
import android.speech.RecognitionService;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;
import android.graphics.Color;
import android.view.KeyEvent;
import android.view.View;
import android.widget.Button;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.FrameLayout;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.app.ActivityCompat;

import java.text.Normalizer;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import cl.benjamin.jarvis.modes.ModeConfig;
import cl.benjamin.jarvis.modes.ModeRepository;

public class MainActivity extends AppCompatActivity implements TextToSpeech.OnInitListener {
    private static final String ACTION_VOICE_ASSIST = "android.intent.action.VOICE_ASSIST";
    private static final String ACTION_VOICE_COMMAND = "android.intent.action.VOICE_COMMAND";
    private static final int REQUEST_MICROPHONE = 11;
    private static final int REQUEST_CAMERA = 12;
    private static final int REQUEST_CALENDAR = 13;

    private TextView statusText;
    private TextView transcriptText;
    private ProgressBar listeningIndicator;
    private TextToSpeech textToSpeech;
    private SpeechRecognizer speechRecognizer;
    private ToneGenerator toneGenerator;
    private boolean autoListen;
    private boolean torchEnabled;
    private boolean pendingTorch;
    private boolean listenAfterSpeech;
    private String pendingModeName;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (isHandsFree()) {
            FrameLayout transparent = new FrameLayout(this);
            transparent.setBackgroundColor(Color.TRANSPARENT);
            setContentView(transparent);
            statusText = new TextView(this);
            statusText.setText("JARVIS");
            statusText.setTextColor(Color.rgb(67, 217, 255));
            statusText.setTextSize(16);
            statusText.setGravity(android.view.Gravity.CENTER);
            FrameLayout.LayoutParams badge = new FrameLayout.LayoutParams(
                    dp(150), dp(52), android.view.Gravity.TOP | android.view.Gravity.CENTER_HORIZONTAL);
            badge.topMargin = dp(70);
            statusText.setBackgroundColor(Color.argb(220, 6, 20, 29));
            transparent.addView(statusText, badge);
            transcriptText = new TextView(this);
            listeningIndicator = new ProgressBar(this);
        } else {
            setContentView(R.layout.activity_main);
            statusText = findViewById(R.id.statusText);
            transcriptText = findViewById(R.id.transcriptText);
            listeningIndicator = findViewById(R.id.listeningIndicator);
            Button listenButton = findViewById(R.id.listenButton);
            Button assistantButton = findViewById(R.id.assistantButton);
            Button modesButton = findViewById(R.id.modesButton);
            listenButton.setOnClickListener(view -> beginListening());
            assistantButton.setOnClickListener(view -> requestAssistantRole());
            modesButton.setOnClickListener(view ->
                    startActivity(new Intent(this, ModesActivity.class)));
        }

        autoListen = shouldAutoListen(getIntent());
        textToSpeech = new TextToSpeech(this, this);
        textToSpeech.setOnUtteranceProgressListener(new UtteranceProgressListener() {
            @Override public void onStart(String utteranceId) { }
            @Override public void onError(String utteranceId) { }
            @Override public void onDone(String utteranceId) {
                runOnUiThread(() -> {
                    if (listenAfterSpeech) {
                        listenAfterSpeech = false;
                        beginListening();
                    } else if (isHandsFree()) {
                        finish();
                    }
                });
            }
        });
        toneGenerator = new ToneGenerator(AudioManager.STREAM_MUSIC, 55);
        configureSpeechRecognizer();
        if (autoListen) statusText.postDelayed(this::beginListening, 500);
    }

    protected boolean isHandsFree() { return false; }

    private int dp(int value) {
        return (int) (value * getResources().getDisplayMetrics().density);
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
        ComponentName engine = findExternalRecognitionService();
        speechRecognizer = engine == null
                ? SpeechRecognizer.createSpeechRecognizer(this)
                : SpeechRecognizer.createSpeechRecognizer(this, engine);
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
                    if (isHandsFree()) respond("No alcancé a escuchar, señor.");
                    else statusText.setText("No alcancé a escuchar");
                } else {
                    if (isHandsFree()) respond("No pude iniciar la escucha, señor.");
                    else statusText.setText("No pude iniciar la escucha. Intente nuevamente.");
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

    private ComponentName findExternalRecognitionService() {
        String configured = Settings.Secure.getString(
                getContentResolver(), "voice_recognition_service");
        ComponentName selected = configured == null
                ? null : ComponentName.unflattenFromString(configured);
        if (selected != null && !getPackageName().equals(selected.getPackageName())) {
            return selected;
        }

        Intent query = new Intent(RecognitionService.SERVICE_INTERFACE);
        List<ResolveInfo> services = getPackageManager().queryIntentServices(query, 0);
        ComponentName fallback = null;
        for (ResolveInfo info : services) {
            if (info.serviceInfo == null
                    || getPackageName().equals(info.serviceInfo.packageName)) continue;
            ComponentName candidate = new ComponentName(
                    info.serviceInfo.packageName, info.serviceInfo.name);
            if (info.serviceInfo.packageName.contains("google")) return candidate;
            if (fallback == null) fallback = candidate;
        }
        return fallback;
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

        if (handlePendingConfirmation(command)) return;
        if (handleModeIntent(command)) return;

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

    private boolean handlePendingConfirmation(String command) {
        if (pendingModeName == null) return false;
        if (containsAny(command, "si", "por supuesto", "hazlo", "activalo", "dale")) {
            ModeConfig mode = findMode(pendingModeName);
            pendingModeName = null;
            if (mode != null) activateMode(mode);
            return true;
        }
        if (containsAny(command, "no", "todavia no", "cancelar", "mejor no")) {
            pendingModeName = null;
            respond("Entendido, señor. No lo activaré.");
            return true;
        }
        respondAndContinue("No entendí la confirmación. ¿Desea que lo active?");
        return true;
    }

    private boolean handleModeIntent(String command) {
        boolean explicitVerb = containsAny(command, "activa", "activar", "inicia", "iniciar",
                "pon el modo", "enciende el modo");
        boolean arrivalContext = containsAny(command, "llegando", "casi llego", "ya llegue",
                "estoy en", "entrando", "comenzar", "empiezo", "preparame");

        for (ModeConfig mode : ModeRepository.load(this)) {
            String modeName = normalize(mode.name);
            boolean mentionsName = command.contains(modeName)
                    || command.contains("modo " + modeName);
            int hintMatches = 0;
            for (String hint : mode.hints.split(",")) {
                String normalizedHint = normalize(hint.trim());
                if (!normalizedHint.isEmpty() && command.contains(normalizedHint)) hintMatches++;
            }

            if (explicitVerb && (mentionsName || hintMatches > 0)) {
                activateMode(mode);
                return true;
            }
            if (hintMatches > 0 && arrivalContext) {
                if (mode.askWhenInferred) {
                    pendingModeName = mode.name;
                    respondAndContinue("¿Quiere que active el modo " + mode.name + ", señor?");
                } else {
                    activateMode(mode);
                }
                return true;
            }
        }
        return false;
    }

    private ModeConfig findMode(String name) {
        for (ModeConfig mode : ModeRepository.load(this)) {
            if (mode.name.equalsIgnoreCase(name)) return mode;
        }
        return null;
    }

    private void activateMode(ModeConfig mode) {
        StringBuilder summary = new StringBuilder(mode.response.isEmpty()
                ? "Activando el modo " + mode.name + "." : mode.response);

        AudioManager audio = (AudioManager) getSystemService(AUDIO_SERVICE);
        if (mode.silentPhone) {
            try { audio.setRingerMode(AudioManager.RINGER_MODE_SILENT); }
            catch (SecurityException ignored) { }
        }

        if (mode.doNotDisturb) {
            NotificationManager notifications =
                    (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
            if (notifications.isNotificationPolicyAccessGranted()) {
                notifications.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_PRIORITY);
            } else if (!isHandsFree()) {
                startActivity(new Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS));
            } else {
                summary.append(" Necesito autorización para activar No molestar.");
            }
        }

        if (mode.reportBattery) {
            BatteryManager battery = (BatteryManager) getSystemService(BATTERY_SERVICE);
            summary.append(" La batería está al ")
                    .append(battery.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY))
                    .append(" por ciento.");
        }

        if (mode.readCalendar) {
            if (ActivityCompat.checkSelfPermission(this, Manifest.permission.READ_CALENDAR)
                    == PackageManager.PERMISSION_GRANTED) {
                summary.append(" ").append(todayEvents());
            } else if (!isHandsFree()) {
                ActivityCompat.requestPermissions(this,
                        new String[]{Manifest.permission.READ_CALENDAR}, REQUEST_CALENDAR);
                summary.append(" Autorice el calendario para leer sus eventos.");
            } else {
                summary.append(" Abra JARVIS una vez para autorizar el calendario.");
            }
        }
        respond(summary.toString());
    }

    private String todayEvents() {
        java.util.Calendar start = java.util.Calendar.getInstance();
        start.set(java.util.Calendar.HOUR_OF_DAY, 0);
        start.set(java.util.Calendar.MINUTE, 0);
        start.set(java.util.Calendar.SECOND, 0);
        java.util.Calendar end = (java.util.Calendar) start.clone();
        end.add(java.util.Calendar.DAY_OF_MONTH, 1);

        Uri.Builder builder = CalendarContract.Instances.CONTENT_URI.buildUpon();
        android.content.ContentUris.appendId(builder, start.getTimeInMillis());
        android.content.ContentUris.appendId(builder, end.getTimeInMillis());
        String[] projection = { CalendarContract.Instances.TITLE,
                CalendarContract.Instances.BEGIN };
        StringBuilder events = new StringBuilder();
        int count = 0;
        try (Cursor cursor = getContentResolver().query(builder.build(), projection,
                null, null, CalendarContract.Instances.BEGIN + " ASC")) {
            if (cursor != null) {
                while (cursor.moveToNext() && count < 5) {
                    String title = cursor.getString(0);
                    long begin = cursor.getLong(1);
                    if (count == 0) events.append("Para hoy tiene: ");
                    else events.append("; ");
                    events.append(title).append(" a las ")
                            .append(new SimpleDateFormat("HH:mm", locale()).format(new Date(begin)));
                    count++;
                }
            }
        } catch (Exception ignored) { }
        if (count == 0) return "No tiene eventos programados para hoy.";
        return events.append(".").toString();
    }

    private void respondAndContinue(String message) {
        listenAfterSpeech = true;
        respond(message);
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
