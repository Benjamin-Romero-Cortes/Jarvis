package cl.benjamin.jarvis.assistant;

import android.content.Intent;
import android.os.Bundle;
import android.os.RemoteException;
import android.speech.RecognitionService;
import android.speech.SpeechRecognizer;

/**
 * Componente requerido por Android para validar un VoiceInteractionService.
 * El reconocimiento interactivo del prototipo sigue delegándose al proveedor
 * de voz instalado mediante RecognizerIntent.
 */
public class JarvisRecognitionService extends RecognitionService {
    @Override
    protected void onStartListening(Intent recognizerIntent, Callback listener) {
        try {
            Bundle ready = new Bundle();
            listener.readyForSpeech(ready);
            listener.error(SpeechRecognizer.ERROR_CLIENT);
        } catch (RemoteException ignored) {
            // El cliente de reconocimiento dejó de estar disponible.
        }
    }

    @Override
    protected void onCancel(Callback listener) {
        // No existe una sesión propia que cancelar en este prototipo.
    }

    @Override
    protected void onStopListening(Callback listener) {
        try {
            listener.error(SpeechRecognizer.ERROR_CLIENT);
        } catch (RemoteException ignored) {
            // El cliente de reconocimiento dejó de estar disponible.
        }
    }
}
