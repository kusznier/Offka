package app.kusz.wakeprobe;

import android.content.Intent;
import android.os.Bundle;
import android.service.voice.*;
import java.io.FileDescriptor;
import java.io.PrintWriter;

public class Probe extends VoiceInteractionService {
    private volatile boolean ready;

    @Override public void onReady() {
        super.onReady();
        ready = true;
    }

    @Override public void onShutdown() {
        ready = false;
        super.onShutdown();
    }

    @Override protected void dump(FileDescriptor fd, PrintWriter out, String[] args) {
        out.println("WakeProbe ready=" + ready);
        if (!ready) return;
        for (String p : new String[]{"RECORD_AUDIO", "CAPTURE_AUDIO_HOTWORD",
                "MANAGE_SOUND_TRIGGER", "MANAGE_VOICE_KEYPHRASES"}) {
            out.println(p + " granted=" + (checkSelfPermission("android.permission." + p) == 0));
        }
        Intent enroll = new Intent("com.android.intent.action.MANAGE_VOICE_KEYPHRASES");
        out.println("Visible enrollment handlers=" + getPackageManager().queryIntentActivities(enroll, 0).size());
        out.println("AlwaysOnHotwordDetector unavailable in public SDK 37.1; phrase recognition untested");
    }

    public static class Unavailable extends android.speech.RecognitionService {
        @Override protected void onStartListening(Intent intent, Callback callback) {
            try {
                callback.error(android.speech.SpeechRecognizer.ERROR_CLIENT);
            } catch (android.os.RemoteException ignored) {}
        }
        @Override protected void onStopListening(Callback callback) {}
        @Override protected void onCancel(Callback callback) {}
    }

    public static class Sessions extends VoiceInteractionSessionService {
        @Override public VoiceInteractionSession onNewSession(Bundle args) {
            return new VoiceInteractionSession(this);
        }
    }
}
