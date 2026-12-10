package cl.benjamin.jarvis;

import android.Manifest;
import android.app.NotificationManager;
import android.app.PendingIntent;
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
import android.provider.ContactsContract;
import android.telephony.SmsManager;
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
import java.util.TimeZone;

import cl.benjamin.jarvis.modes.ModeConfig;
import cl.benjamin.jarvis.modes.ModeRepository;
import cl.benjamin.jarvis.notifications.JarvisNotificationService;

public class MainActivity extends AppCompatActivity implements TextToSpeech.OnInitListener {
    private static final String ACTION_VOICE_ASSIST = "android.intent.action.VOICE_ASSIST";
    private static final String ACTION_VOICE_COMMAND = "android.intent.action.VOICE_COMMAND";
    private static final int REQUEST_MICROPHONE = 11;
    private static final int REQUEST_CAMERA = 12;
    private static final int REQUEST_CALENDAR = 13;
    private static final int REQUEST_PRO_PERMISSIONS = 14;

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
    private PendingMessage pendingMessage;
    private PendingEvent pendingEvent;
    private int conversationTurnsRemaining;
    private String lastTopic;

    private static class PendingMessage {
        String contact;
        String phone;
        String body;
        boolean whatsapp;
    }

    private static class PendingEvent {
        String title;
        Long startMillis;
        int reminderMinutes = 60;
        String waitingFor;
    }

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
            Button permissionsButton = findViewById(R.id.permissionsButton);
            listenButton.setOnClickListener(view -> startConversation());
            assistantButton.setOnClickListener(view -> requestAssistantRole());
            modesButton.setOnClickListener(view ->
                    startActivity(new Intent(this, ModesActivity.class)));
            permissionsButton.setOnClickListener(view -> requestProPermissions());
        }

        autoListen = shouldAutoListen(getIntent());
        if (autoListen) conversationTurnsRemaining = 5;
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

    private void startConversation() {
        conversationTurnsRemaining = 5;
        beginListening();
    }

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
        if (shouldAutoListen(intent)) {
            conversationTurnsRemaining = 5;
            statusText.postDelayed(this::beginListening, 250);
        }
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
                conversationTurnsRemaining = 0;
                listenAfterSpeech = false;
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
                if (matches != null && !matches.isEmpty()) {
                    if (conversationTurnsRemaining > 0) conversationTurnsRemaining--;
                    executeCommand(matches.get(0));
                }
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

        if (isConversationEndCommand(command)) {
            endConversation();
            respond("Entendido, señor. Estaré disponible cuando me necesite.");
            return;
        }
        if (handlePendingConversation(spokenText, command)) return;
        if (handlePendingConfirmation(command)) return;
        if (handleModeIntent(command)) return;

        if (containsAny(command, "lee mis notificaciones", "que notificaciones tengo",
                "resume mis notificaciones", "notificaciones nuevas")) {
            readNotifications();
        } else if (isMessageCommand(command)) {
            prepareMessage(spokenText, command);
        } else if (isCalendarCreationCommand(command)) {
            prepareCalendarEvent(spokenText, command);
        } else if (containsAny(command, "eventos tengo hoy", "que tengo hoy",
                "agenda de hoy", "calendario de hoy")) {
            lastTopic = "calendar";
            respond(eventsForDay(0));
        } else if (containsAny(command, "eventos tengo manana", "que tengo manana",
                "agenda de manana", "calendario de manana")
                || ("calendar".equals(lastTopic) && containsAny(command, "y manana", "manana"))) {
            lastTopic = "calendar";
            respond(eventsForDay(1));
        } else if (command.contains("hola") || command.equals("jarvis")) {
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

    private boolean handlePendingConversation(String spokenText, String command) {
        if (pendingMessage != null) {
            if (isYes(command)) {
                PendingMessage message = pendingMessage;
                pendingMessage = null;
                deliverMessage(message);
            } else if (isNo(command)) {
                pendingMessage = null;
                respond("Mensaje cancelado, señor.");
            } else {
                respondAndContinue("¿Desea que envíe ese mensaje? Responda sí o no.");
            }
            return true;
        }

        if (pendingEvent != null) {
            if ("title".equals(pendingEvent.waitingFor)) {
                pendingEvent.title = spokenText.trim();
                pendingEvent.waitingFor = "time";
                respondAndContinue("¿Para qué día y hora debo programarlo?");
                return true;
            }
            if ("time".equals(pendingEvent.waitingFor)) {
                Long parsed = parseEventTime(command);
                if (parsed == null) {
                    respondAndContinue("No entendí la fecha y hora. Por ejemplo: mañana a las quince horas.");
                } else {
                    pendingEvent.startMillis = parsed;
                    pendingEvent.waitingFor = "confirm";
                    confirmPendingEvent();
                }
                return true;
            }
            if ("confirm".equals(pendingEvent.waitingFor)) {
                if (isYes(command)) {
                    PendingEvent event = pendingEvent;
                    pendingEvent = null;
                    createCalendarEvent(event);
                } else if (isNo(command)) {
                    pendingEvent = null;
                    respond("Evento cancelado, señor.");
                } else {
                    respondAndContinue("¿Desea que guarde el evento? Responda sí o no.");
                }
                return true;
            }
        }
        return false;
    }

    private boolean isYes(String command) {
        return containsAny(command, "si", "por supuesto", "hazlo", "confirmo", "correcto",
                "envialo", "guardalo", "dale");
    }

    private boolean isNo(String command) {
        return containsAny(command, "no", "cancelar", "cancela", "mejor no", "dejalo");
    }

    private void readNotifications() {
        if (!JarvisNotificationService.isConnected()) {
            respond("Necesito acceso a notificaciones. Abra JARVIS y pulse Permisos inteligentes.");
            return;
        }
        List<String> summaries = JarvisNotificationService.summaries(5);
        if (summaries.isEmpty()) {
            respond("No tiene notificaciones pendientes, señor.");
            return;
        }
        StringBuilder message = new StringBuilder("Tiene ").append(summaries.size())
                .append(summaries.size() == 1 ? " notificación. " : " notificaciones. ");
        for (int i = 0; i < summaries.size(); i++) {
            if (i > 0) message.append(" Siguiente: ");
            message.append(summaries.get(i)).append(".");
        }
        respond(message.toString());
    }

    private boolean isMessageCommand(String command) {
        return containsAny(command, "envia un mensaje", "manda un mensaje", "envia un sms",
                "manda un sms", "escribe a", "mensaje por whatsapp");
    }

    private void prepareMessage(String original, String command) {
        if (ActivityCompat.checkSelfPermission(this, Manifest.permission.READ_CONTACTS)
                != PackageManager.PERMISSION_GRANTED) {
            respond("Necesito permiso para consultar contactos. Abra JARVIS y pulse Permisos inteligentes.");
            return;
        }

        Pattern pattern = Pattern.compile(
                "(?i)(?:env[ií]a|manda|escribe)(?: un)?(?: mensaje| sms)?\\s+a\\s+(.+?)\\s+(?:diciendo|que diga|con el mensaje)\\s+(.+)");
        Matcher matcher = pattern.matcher(original.trim());
        if (!matcher.find()) {
            respond("Diga, por ejemplo: envía un SMS a Pablo diciendo llegaré tarde.");
            return;
        }

        String contact = matcher.group(1).trim();
        String body = matcher.group(2).trim();
        boolean whatsapp = command.contains("whatsapp");
        contact = contact.replaceAll("(?i)\\s+por\\s+whatsapp", "").trim();
        String phone = resolvePhone(contact);
        if (phone == null) {
            respond("No encontré a " + contact + " en sus contactos.");
            return;
        }

        pendingMessage = new PendingMessage();
        pendingMessage.contact = contact;
        pendingMessage.phone = phone;
        pendingMessage.body = body;
        pendingMessage.whatsapp = whatsapp;
        String channel = whatsapp ? "por WhatsApp" : "por SMS";
        respondAndContinue("Enviaré a " + contact + " " + channel + ": " + body
                + ". ¿Desea que continúe?");
    }

    private String resolvePhone(String name) {
        String[] projection = { ContactsContract.CommonDataKinds.Phone.NUMBER };
        String selection = ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME + " LIKE ?";
        try (Cursor cursor = getContentResolver().query(
                ContactsContract.CommonDataKinds.Phone.CONTENT_URI, projection,
                selection, new String[]{"%" + name + "%"}, null)) {
            if (cursor != null && cursor.moveToFirst()) return cursor.getString(0);
        } catch (Exception ignored) { }
        return null;
    }

    private void deliverMessage(PendingMessage message) {
        if (message.whatsapp) {
            String number = message.phone.replaceAll("[^0-9]", "");
            if (number.length() == 9) number = "56" + number;
            Intent whatsapp = new Intent(Intent.ACTION_VIEW,
                    Uri.parse("https://wa.me/" + number + "?text=" + Uri.encode(message.body)));
            endConversation();
            respondThenLaunch("Abriendo WhatsApp con el mensaje preparado, señor.", whatsapp);
            return;
        }

        if (ActivityCompat.checkSelfPermission(this, Manifest.permission.SEND_SMS)
                != PackageManager.PERMISSION_GRANTED) {
            respond("Necesito permiso de SMS. Abra JARVIS y pulse Permisos inteligentes.");
            return;
        }
        try {
            SmsManager sms = SmsManager.getDefault();
            ArrayList<String> parts = sms.divideMessage(message.body);
            sms.sendMultipartTextMessage(message.phone, null, parts, null, null);
            respond("Mensaje enviado a " + message.contact + ", señor.");
        } catch (Exception exception) {
            respond("No pude enviar el mensaje.");
        }
    }

    private boolean isCalendarCreationCommand(String command) {
        return containsAny(command, "crea un evento", "crear un evento", "agrega un evento",
                "programa un evento", "crea una reunion", "agenda una reunion",
                "crea una cita", "agrega al calendario");
    }

    private void prepareCalendarEvent(String original, String command) {
        if (ActivityCompat.checkSelfPermission(this, Manifest.permission.WRITE_CALENDAR)
                != PackageManager.PERMISSION_GRANTED) {
            respond("Necesito acceso al calendario. Abra JARVIS y pulse Permisos inteligentes.");
            return;
        }
        pendingEvent = new PendingEvent();
        pendingEvent.title = parseEventTitle(original);
        pendingEvent.startMillis = parseEventTime(command);
        pendingEvent.reminderMinutes = parseReminderMinutes(command);

        if (pendingEvent.title == null || pendingEvent.title.trim().isEmpty()) {
            pendingEvent.waitingFor = "title";
            respondAndContinue("¿Cómo quiere llamar al evento?");
        } else if (pendingEvent.startMillis == null) {
            pendingEvent.waitingFor = "time";
            respondAndContinue("¿Para qué día y hora debo programarlo?");
        } else {
            pendingEvent.waitingFor = "confirm";
            confirmPendingEvent();
        }
    }

    private String parseEventTitle(String original) {
        Matcher named = Pattern.compile(
                "(?i)(?:llamado|titulado|que se llame)\\s+(.+?)(?=\\s+(?:hoy|mañana|el día|el \\d|a las|con recordatorio)|$)")
                .matcher(original);
        if (named.find()) return named.group(1).trim();
        return null;
    }

    private Long parseEventTime(String command) {
        Matcher time = Pattern.compile("(?:a las|alas)\\s*(\\d{1,2})(?:[: ](\\d{2}))?")
                .matcher(command);
        if (!time.find()) return null;
        int hour = Integer.parseInt(time.group(1));
        int minute = time.group(2) == null ? 0 : Integer.parseInt(time.group(2));
        if (containsAny(command, "de la tarde", "de la noche") && hour < 12) hour += 12;
        if (hour > 23 || minute > 59) return null;

        java.util.Calendar calendar = java.util.Calendar.getInstance();
        calendar.set(java.util.Calendar.SECOND, 0);
        calendar.set(java.util.Calendar.MILLISECOND, 0);
        if (command.contains("manana")) calendar.add(java.util.Calendar.DAY_OF_MONTH, 1);
        Matcher date = Pattern.compile("(?:el|para el)\\s*(\\d{1,2})[/-](\\d{1,2})(?:[/-](\\d{2,4}))?")
                .matcher(command);
        boolean hasExplicitDate = date.find();
        if (hasExplicitDate) {
            int day = Integer.parseInt(date.group(1));
            int month = Integer.parseInt(date.group(2)) - 1;
            int year = date.group(3) == null ? calendar.get(java.util.Calendar.YEAR)
                    : Integer.parseInt(date.group(3));
            if (year < 100) year += 2000;
            calendar.set(year, month, day);
        }
        calendar.set(java.util.Calendar.HOUR_OF_DAY, hour);
        calendar.set(java.util.Calendar.MINUTE, minute);
        if (!command.contains("hoy") && !command.contains("manana") && !hasExplicitDate
                && calendar.getTimeInMillis() < System.currentTimeMillis()) {
            calendar.add(java.util.Calendar.DAY_OF_MONTH, 1);
        }
        return calendar.getTimeInMillis();
    }

    private int parseReminderMinutes(String command) {
        Matcher minutes = Pattern.compile("(\\d+)\\s*minutos? antes").matcher(command);
        if (minutes.find()) return Integer.parseInt(minutes.group(1));
        Matcher hours = Pattern.compile("(\\d+)\\s*horas? antes").matcher(command);
        if (hours.find()) return Integer.parseInt(hours.group(1)) * 60;
        if (command.contains("una hora antes")) return 60;
        return 60;
    }

    private void confirmPendingEvent() {
        Date start = new Date(pendingEvent.startMillis);
        String when = new SimpleDateFormat("EEEE d 'de' MMMM 'a las' HH:mm", locale())
                .format(start);
        respondAndContinue("Crearé el evento " + pendingEvent.title + " para el " + when
                + " y le avisaré " + reminderDescription(pendingEvent.reminderMinutes)
                + ". ¿Desea guardarlo?");
    }

    private String reminderDescription(int minutes) {
        if (minutes == 60) return "una hora antes";
        if (minutes % 60 == 0) return (minutes / 60) + " horas antes";
        return minutes + " minutos antes";
    }

    private void createCalendarEvent(PendingEvent event) {
        Long calendarId = firstWritableCalendarId();
        if (calendarId == null) {
            respond("No encontré un calendario disponible para guardar el evento.");
            return;
        }
        try {
            android.content.ContentValues values = new android.content.ContentValues();
            values.put(CalendarContract.Events.CALENDAR_ID, calendarId);
            values.put(CalendarContract.Events.TITLE, event.title);
            values.put(CalendarContract.Events.DTSTART, event.startMillis);
            values.put(CalendarContract.Events.DTEND, event.startMillis + 60 * 60 * 1000L);
            values.put(CalendarContract.Events.EVENT_TIMEZONE, TimeZone.getDefault().getID());
            values.put(CalendarContract.Events.HAS_ALARM, 1);
            Uri uri = getContentResolver().insert(CalendarContract.Events.CONTENT_URI, values);
            if (uri == null) throw new IllegalStateException("No event URI");
            long eventId = android.content.ContentUris.parseId(uri);
            android.content.ContentValues reminder = new android.content.ContentValues();
            reminder.put(CalendarContract.Reminders.EVENT_ID, eventId);
            reminder.put(CalendarContract.Reminders.MINUTES, event.reminderMinutes);
            reminder.put(CalendarContract.Reminders.METHOD, CalendarContract.Reminders.METHOD_ALERT);
            getContentResolver().insert(CalendarContract.Reminders.CONTENT_URI, reminder);
            respond("Evento guardado. Se lo recordaré "
                    + reminderDescription(event.reminderMinutes) + ", señor.");
        } catch (Exception exception) {
            respond("No pude guardar el evento en el calendario.");
        }
    }

    private Long firstWritableCalendarId() {
        String[] projection = { CalendarContract.Calendars._ID };
        String selection = CalendarContract.Calendars.VISIBLE + "=1 AND "
                + CalendarContract.Calendars.SYNC_EVENTS + "=1";
        try (Cursor cursor = getContentResolver().query(CalendarContract.Calendars.CONTENT_URI,
                projection, selection, null, null)) {
            if (cursor != null && cursor.moveToFirst()) return cursor.getLong(0);
        } catch (Exception ignored) { }
        return null;
    }

    private void endConversation() {
        conversationTurnsRemaining = 0;
        listenAfterSpeech = false;
    }

    private boolean isConversationEndCommand(String command) {
        String cleanCommand = command.replaceAll("[^a-z0-9 ]", " ")
                .replaceAll("\\s+", " ")
                .trim();
        return cleanCommand.equals("gracias")
                || cleanCommand.equals("muchas gracias")
                || containsAny(cleanCommand, "gracias jarvis", "muchas gracias jarvis",
                "eso es todo", "eso seria todo", "adios jarvis", "hasta luego jarvis",
                "termina la conversacion", "finaliza la conversacion", "puedes irte");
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
        return eventsForDay(0);
    }

    private String eventsForDay(int dayOffset) {
        java.util.Calendar start = java.util.Calendar.getInstance();
        start.add(java.util.Calendar.DAY_OF_MONTH, dayOffset);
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
                    if (count == 0) events.append(dayOffset == 0
                            ? "Para hoy tiene: " : "Para mañana tiene: ");
                    else events.append("; ");
                    events.append(title).append(" a las ")
                            .append(new SimpleDateFormat("HH:mm", locale()).format(new Date(begin)));
                    count++;
                }
            }
        } catch (Exception ignored) { }
        if (count == 0) return dayOffset == 0
                ? "No tiene eventos programados para hoy."
                : "No tiene eventos programados para mañana.";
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
        endConversation();
        respond(message);
        statusText.postDelayed(() -> {
            try { startActivity(intent); }
            catch (Exception exception) { respond("No pude completar esa acción."); }
        }, 450);
    }

    private void respond(String message) {
        statusText.setText(message);
        if (conversationTurnsRemaining > 0) listenAfterSpeech = true;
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

    private void requestProPermissions() {
        List<String> missing = new ArrayList<>();
        String[] permissions = { Manifest.permission.READ_CONTACTS, Manifest.permission.SEND_SMS,
                Manifest.permission.READ_CALENDAR, Manifest.permission.WRITE_CALENDAR };
        for (String permission : permissions) {
            if (ActivityCompat.checkSelfPermission(this, permission)
                    != PackageManager.PERMISSION_GRANTED) missing.add(permission);
        }
        if (!missing.isEmpty()) {
            ActivityCompat.requestPermissions(this, missing.toArray(new String[0]),
                    REQUEST_PRO_PERMISSIONS);
        } else {
            openNotificationAccess();
        }
    }

    private void openNotificationAccess() {
        try {
            startActivity(new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS));
        } catch (Exception exception) {
            respond("No pude abrir el acceso a notificaciones.");
        }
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
        } else if (requestCode == REQUEST_PRO_PERMISSIONS) {
            openNotificationAccess();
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
