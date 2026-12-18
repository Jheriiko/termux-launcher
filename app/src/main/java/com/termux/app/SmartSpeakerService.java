package com.termux.app;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraManager;
import android.media.AudioManager;
import android.media.ToneGenerator;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.provider.Settings;
import android.speech.RecognitionListener;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import java.util.ArrayList;
import java.util.Locale;

public class SmartSpeakerService extends Service {

    public static final String ACTION_START = "com.termux.app.SMART_SPEAKER_START";
    public static final String ACTION_STOP = "com.termux.app.SMART_SPEAKER_STOP";
    public static final String ACTION_TTS_START = "com.termux.app.SMART_SPEAKER_TTS_START";
    public static final String ACTION_TTS_DONE = "com.termux.app.SMART_SPEAKER_TTS_DONE";
    public static final String ACTION_TRIGGER_NOW = "com.termux.app.SMART_SPEAKER_TRIGGER_NOW";
    public static final String ACTION_BARGE_IN = "com.termux.app.SMART_SPEAKER_BARGE_IN";

    public static final String BROADCAST_STATE = "com.termux.app.SMART_SPEAKER_STATE";
    public static final String BROADCAST_COMMAND = "com.termux.app.SMART_SPEAKER_COMMAND";
    public static final String BROADCAST_STOP_SPEAKING = "com.termux.app.SMART_SPEAKER_STOP_SPEAKING";

    public static final String STATE_OFF = "OFF";
    public static final String STATE_WAKE_WAIT = "WAKE_WAIT";
    public static final String STATE_LISTENING_CMD = "LISTENING_CMD";
    public static final String STATE_PROCESSING = "PROCESSING";
    public static final String STATE_SPEAKING = "SPEAKING";

    private static final String CHANNEL_ID = "termux_smart_speaker_ch";
    private static final int NOTIF_ID = 9401;

    public static volatile boolean isRunning = false;
    public static volatile String currentState = STATE_OFF;

    private SpeechRecognizer recognizer;
    private PowerManager.WakeLock wakeLock;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private boolean isListening = false;
    private boolean activeCommandMode = false;
    private boolean followUpTurn = false;
    private long lastWakeTimestamp = 0L;

    private WindowManager windowManager;
    private FloatingBubbleView floatingBubble;
    private WindowManager.LayoutParams bubbleParams;

    private static class FloatingBubbleView extends View {
        private final Paint pGlow = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint pRing = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint pCore = new Paint(Paint.ANTI_ALIAS_FLAG);
        private String mode = STATE_WAKE_WAIT;
        private float level = 0.25f;
        private float phase = 0f;

        public FloatingBubbleView(Context ctx) {
            super(ctx);
            pRing.setStyle(Paint.Style.STROKE);
            pRing.setStrokeWidth(4.5f);
            pCore.setStyle(Paint.Style.FILL);
        }

        public void setVisual(String st, float rms) {
            this.mode = st != null ? st : STATE_WAKE_WAIT;
            this.level = Math.min(1f, Math.max(0.2f, rms / 10f));
            this.phase += 0.4f;
            invalidate();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            float cx = getWidth() / 2f;
            float cy = getHeight() / 2f;
            float r = Math.min(cx, cy) - 4f;
            if (r <= 4f) return;

            int c1 = 0xFF00E5FF;
            int c2 = 0xFF7C4DFF;
            if (STATE_LISTENING_CMD.equals(mode)) {
                c1 = 0xFF00E676;
                c2 = 0xFF00B0FF;
            } else if (STATE_PROCESSING.equals(mode)) {
                c1 = 0xFFFFAB00;
                c2 = 0xFFD500F9;
            } else if (STATE_SPEAKING.equals(mode)) {
                c1 = 0xFF1DE9B6;
                c2 = 0xFF2979FF;
            }

            pCore.setColor(0xDD0F172A);
            canvas.drawCircle(cx, cy, r * 0.85f, pCore);

            pGlow.setShader(new RadialGradient(
                cx, cy, r,
                new int[]{c1, c2, 0x00000000},
                new float[]{0.15f, 0.65f, 1f},
                Shader.TileMode.CLAMP
            ));
            canvas.drawCircle(cx, cy, r, pGlow);

            float pulse = (float) (0.82 + 0.18 * Math.sin(phase) * level);
            pRing.setColor(c1);
            canvas.drawCircle(cx, cy, r * 0.68f * pulse, pRing);
        }
    }

    private final Runnable listenRunnable = new Runnable() {
        @Override
        public void run() {
            startListeningCycle();
        }
    };

    private final Runnable followUpTimeoutRunnable = new Runnable() {
        @Override
        public void run() {
            if (isRunning && !STATE_SPEAKING.equals(currentState)) {
                activeCommandMode = true;
                followUpTurn = false;
                setState(STATE_LISTENING_CMD, 0f, "Te escucho...");
                scheduleListen(250);
            }
        }
    };

    private static final long WAKE_TIMEOUT_MS = 10 * 60 * 1000L;
    private static final long WAKE_RENEW_MS = 9 * 60 * 1000L;

    // Renueva el WakeLock mientras el altavoz esté activo; si el servicio muere, caduca solo.
    private final Runnable wakeRenewRunnable = new Runnable() {
        @Override
        public void run() {
            if (!isRunning) return;
            try {
                if (wakeLock != null) wakeLock.acquire(WAKE_TIMEOUT_MS);
            } catch (Exception ignored) {}
            handler.postDelayed(this, WAKE_RENEW_MS);
        }
    };

    @Override
    public void onCreate() {
        super.onCreate();
        createNotifChannel();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        String action = intent != null ? intent.getAction() : ACTION_START;
        if (ACTION_STOP.equals(action)) {
            shutdownSpeaker();
            stopSelf();
            return START_NOT_STICKY;
        }
        if (ACTION_TTS_START.equals(action)) {
            handler.removeCallbacks(listenRunnable);
            handler.removeCallbacks(followUpTimeoutRunnable);
            stopListeningInternal();
            setState(STATE_SPEAKING, 0f, "Respondiendo (toca para interrumpir)...");
            return START_STICKY;
        }
        if (ACTION_TTS_DONE.equals(action)) {
            if (isRunning) {
                activeCommandMode = true;
                followUpTurn = true;
                playChime(ToneGenerator.TONE_PROP_ACK, 90);
                setState(STATE_LISTENING_CMD, 0f, "Te escucho...");
                handler.removeCallbacks(followUpTimeoutRunnable);
                handler.postDelayed(followUpTimeoutRunnable, 45000);
                scheduleListen(320);
            }
            return START_STICKY;
        }
        if (ACTION_BARGE_IN.equals(action)) {
            Intent stopTts = new Intent(BROADCAST_STOP_SPEAKING);
            stopTts.setPackage(getPackageName());
            sendBroadcast(stopTts);
            if (!isRunning) bootSpeaker();
            setState(STATE_WAKE_WAIT, 0f, "Interrumpido");
            triggerActiveCapture(null);
            return START_STICKY;
        }
        if (ACTION_TRIGGER_NOW.equals(action)) {
            if (STATE_SPEAKING.equals(currentState)) {
                Intent stopTts = new Intent(BROADCAST_STOP_SPEAKING);
                stopTts.setPackage(getPackageName());
                sendBroadcast(stopTts);
            }
            if (!isRunning) bootSpeaker();
            triggerActiveCapture(null);
            return START_STICKY;
        }

        if (!isRunning) {
            bootSpeaker();
        }
        return START_STICKY;
    }

    private void showFloatingBubble() {
        try {
            if (floatingBubble != null) return;
            if (Build.VERSION.SDK_INT >= 23 && !Settings.canDrawOverlays(this)) return;

            windowManager = (WindowManager) getSystemService(WINDOW_SERVICE);
            if (windowManager == null) return;

            float density = getResources().getDisplayMetrics().density;
            int sizePx = (int) (56 * density);

            int layoutType = Build.VERSION.SDK_INT >= 26
                ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                : WindowManager.LayoutParams.TYPE_PHONE;

            bubbleParams = new WindowManager.LayoutParams(
                sizePx,
                sizePx,
                layoutType,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT
            );
            bubbleParams.gravity = Gravity.TOP | Gravity.END;
            bubbleParams.x = (int) (14 * density);
            bubbleParams.y = (int) (180 * density);

            floatingBubble = new FloatingBubbleView(this);
            floatingBubble.setOnTouchListener(new View.OnTouchListener() {
                private int initialX, initialY;
                private float initialTouchX, initialTouchY;
                private boolean moved = false;

                @Override
                public boolean onTouch(View v, MotionEvent event) {
                    switch (event.getAction()) {
                        case MotionEvent.ACTION_DOWN:
                            initialX = bubbleParams.x;
                            initialY = bubbleParams.y;
                            initialTouchX = event.getRawX();
                            initialTouchY = event.getRawY();
                            moved = false;
                            return true;
                        case MotionEvent.ACTION_MOVE:
                            int dx = (int) (initialTouchX - event.getRawX());
                            int dy = (int) (event.getRawY() - initialTouchY);
                            if (Math.abs(dx) > 10 || Math.abs(dy) > 10) {
                                moved = true;
                                bubbleParams.x = initialX + dx;
                                bubbleParams.y = initialY + dy;
                                try { windowManager.updateViewLayout(floatingBubble, bubbleParams); } catch (Exception ignored) {}
                            }
                            return true;
                        case MotionEvent.ACTION_UP:
                            if (!moved) {
                                if (STATE_SPEAKING.equals(currentState)) {
                                    Intent bi = new Intent(SmartSpeakerService.this, SmartSpeakerService.class);
                                    bi.setAction(ACTION_BARGE_IN);
                                    startService(bi);
                                } else {
                                    triggerActiveCapture(null);
                                }
                            }
                            return true;
                    }
                    return false;
                }
            });

            windowManager.addView(floatingBubble, bubbleParams);
        } catch (Exception ignored) {
            floatingBubble = null;
        }
    }

    private void removeFloatingBubble() {
        try {
            if (windowManager != null && floatingBubble != null) {
                windowManager.removeView(floatingBubble);
            }
        } catch (Exception ignored) {}
        floatingBubble = null;
    }

    private void bootSpeaker() {
        isRunning = true;
        getSharedPreferences("ai_voice_prefs", MODE_PRIVATE).edit().putBoolean("smart_speaker_on", true).apply();
        startForegroundCompat(buildNotification("Maribel / Jarvis · charla continua"));
        showFloatingBubble();
        try {
            PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
            if (pm != null && (wakeLock == null || !wakeLock.isHeld())) {
                wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "TermuxLauncher::SmartSpeakerWakeLock");
                wakeLock.setReferenceCounted(false);
                wakeLock.acquire(WAKE_TIMEOUT_MS);
                handler.removeCallbacks(wakeRenewRunnable);
                handler.postDelayed(wakeRenewRunnable, WAKE_RENEW_MS);
            }
        } catch (Exception ignored) {}

        activeCommandMode = true;
        followUpTurn = false;
        setState(STATE_LISTENING_CMD, 0f, "Te escucho...");
        scheduleListen(200);
    }

    private void shutdownSpeaker() {
        isRunning = false;
        activeCommandMode = false;
        followUpTurn = false;
        getSharedPreferences("ai_voice_prefs", MODE_PRIVATE).edit().putBoolean("smart_speaker_on", false).apply();
        handler.removeCallbacks(listenRunnable);
        handler.removeCallbacks(followUpTimeoutRunnable);
        handler.removeCallbacks(wakeRenewRunnable);
        stopListeningInternal();
        destroyRecognizer();
        removeFloatingBubble();
        try {
            if (wakeLock != null && wakeLock.isHeld()) wakeLock.release();
        } catch (Exception ignored) {}
        setState(STATE_OFF, 0f, "Altavoz apagado");
    }

    private void startForegroundCompat(Notification notification) {
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(NOTIF_ID, notification, 128);
        } else {
            startForeground(NOTIF_ID, notification);
        }
    }

    private void createNotifChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationChannel ch = new NotificationChannel(
                CHANNEL_ID,
                "Altavoz Inteligente Jarvis",
                NotificationManager.IMPORTANCE_LOW
            );
            ch.setDescription("Escucha continua manos libres estilo Siri/Alexa");
            NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm != null) nm.createNotificationChannel(ch);
        }
    }

    private Notification buildNotification(String text) {
        Intent openIntent = new Intent(this, AiActivity.class);
        openIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        int piFlags = Build.VERSION.SDK_INT >= 23 ? PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT : PendingIntent.FLAG_UPDATE_CURRENT;
        PendingIntent contentPi = PendingIntent.getActivity(this, 10, openIntent, piFlags);

        Intent stopIntent = new Intent(this, SmartSpeakerService.class);
        stopIntent.setAction(ACTION_STOP);
        PendingIntent stopPi = PendingIntent.getService(this, 11, stopIntent, piFlags);

        Notification.Builder b = Build.VERSION.SDK_INT >= 26
            ? new Notification.Builder(this, CHANNEL_ID)
            : new Notification.Builder(this);

        b.setContentTitle("Jarvis Pro · Altavoz Inteligente")
         .setContentText(text)
         .setSmallIcon(android.R.drawable.ic_btn_speak_now)
         .setContentIntent(contentPi)
         .setOngoing(true)
         .addAction(android.R.drawable.ic_media_pause, "Apagar", stopPi);

        return b.build();
    }

    private void updateNotification(String text) {
        try {
            NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm != null && isRunning) nm.notify(NOTIF_ID, buildNotification(text));
        } catch (Exception ignored) {}
    }

    private void setState(String state, float rms, String hint) {
        currentState = state;
        updateNotification(hint);
        if (floatingBubble != null) {
            floatingBubble.setVisual(state, rms);
        }
        Intent i = new Intent(BROADCAST_STATE);
        i.setPackage(getPackageName());
        i.putExtra("state", state);
        i.putExtra("rms", rms);
        i.putExtra("hint", hint);
        sendBroadcast(i);
    }

    private void playChime(int toneType, int durationMs) {
        try {
            ToneGenerator tg = new ToneGenerator(AudioManager.STREAM_MUSIC, 85);
            tg.startTone(toneType, durationMs);
            handler.postDelayed(new Runnable() {
                @Override public void run() {
                    try { tg.release(); } catch (Exception ignored) {}
                }
            }, durationMs + 150);
        } catch (Exception ignored) {}
    }

    private void scheduleListen(long delayMs) {
        handler.removeCallbacks(listenRunnable);
        if (isRunning && !STATE_SPEAKING.equals(currentState)) {
            handler.postDelayed(listenRunnable, delayMs);
        }
    }

    private void stopListeningInternal() {
        isListening = false;
        if (recognizer != null) {
            try { recognizer.cancel(); } catch (Exception ignored) {}
        }
    }

    private void destroyRecognizer() {
        isListening = false;
        if (recognizer != null) {
            try { recognizer.destroy(); } catch (Exception ignored) {}
            recognizer = null;
        }
    }

    private String extractWakeCommand(String raw) {
        if (raw == null) return null;
        String norm = raw.toLowerCase(Locale.ROOT)
            .replace("á", "a").replace("é", "e").replace("í", "i").replace("ó", "o").replace("ú", "u")
            .replaceAll("[,.;:!?¿¡]", " ").replaceAll("\\s+", " ").trim();

        String[] wakes = new String[] {
            "oye maribel", "hey maribel", "ok maribel", "hola maribel", "maribel",
            "oye jarvis", "hey jarvis", "ok jarvis", "hola jarvis", "jarvis",
            "oye termux", "hey termux", "ok termux", "hola termux",
            "oye siri", "alexa"
        };
        for (String w : wakes) {
            if (norm.equals(w)) return "";
            if (norm.startsWith(w + " ")) {
                return norm.substring(w.length()).trim();
            }
            int idx = norm.indexOf(w);
            if (idx >= 0 && idx <= 12) {
                return norm.substring(idx + w.length()).trim();
            }
        }
        return null;
    }

    private void triggerActiveCapture(String immediateCmd) {
        handler.removeCallbacks(followUpTimeoutRunnable);
        if (immediateCmd != null && !immediateCmd.isEmpty()) {
            playChime(ToneGenerator.TONE_PROP_BEEP2, 140);
            activeCommandMode = false;
            followUpTurn = false;
            dispatchUserCommand(immediateCmd);
            return;
        }
        long now = System.currentTimeMillis();
        if (now - lastWakeTimestamp < 800L && activeCommandMode) return;
        lastWakeTimestamp = now;

        activeCommandMode = true;
        followUpTurn = false;
        stopListeningInternal();
        playChime(ToneGenerator.TONE_PROP_BEEP2, 160);
        setState(STATE_LISTENING_CMD, 0f, "✨ Te escucho...");
        bringAssistantToFront(null);
        scheduleListen(300);
    }

    private boolean handleInstantDeviceAction(String cmdLower) {
        try {
            if (cmdLower.contains("apagar altavoz") || cmdLower.contains("apaga el altavoz") ||
                cmdLower.contains("detener altavoz") || cmdLower.contains("apagate jarvis")) {
                shutdownSpeaker();
                stopSelf();
                return true;
            }
            if ((cmdLower.contains("enciende") || cmdLower.contains("prende") || cmdLower.contains("activar")) && cmdLower.contains("linterna")) {
                setTorch(true);
                dispatchUserCommand("Enciende la linterna [acción ejecutada: linterna encendida]");
                return true;
            }
            if ((cmdLower.contains("apaga") || cmdLower.contains("desactiva")) && cmdLower.contains("linterna")) {
                setTorch(false);
                dispatchUserCommand("Apaga la linterna [acción ejecutada: linterna apagada]");
                return true;
            }
            if (cmdLower.contains("sube el volumen") || cmdLower.contains("subir volumen")) {
                AudioManager am = (AudioManager) getSystemService(Context.AUDIO_SERVICE);
                if (am != null) {
                    am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_RAISE, AudioManager.FLAG_SHOW_UI);
                    am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_RAISE, 0);
                }
                dispatchUserCommand("Sube el volumen [acción ejecutada: volumen subido]");
                return true;
            }
            if (cmdLower.contains("baja el volumen") || cmdLower.contains("bajar volumen")) {
                AudioManager am = (AudioManager) getSystemService(Context.AUDIO_SERVICE);
                if (am != null) {
                    am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_LOWER, AudioManager.FLAG_SHOW_UI);
                    am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_LOWER, 0);
                }
                dispatchUserCommand("Baja el volumen [acción ejecutada: volumen bajado]");
                return true;
            }
        } catch (Exception ignored) {}
        return false;
    }

    private void setTorch(boolean enabled) {
        if (Build.VERSION.SDK_INT >= 23) {
            try {
                CameraManager cm = (CameraManager) getSystemService(Context.CAMERA_SERVICE);
                if (cm != null) {
                    for (String id : cm.getCameraIdList()) {
                        Boolean hasFlash = cm.getCameraCharacteristics(id).get(CameraCharacteristics.FLASH_INFO_AVAILABLE);
                        if (hasFlash != null && hasFlash) {
                            cm.setTorchMode(id, enabled);
                            break;
                        }
                    }
                }
            } catch (Exception ignored) {}
        }
    }

    private void dispatchUserCommand(String command) {
        setState(STATE_PROCESSING, 0f, "⚡ Procesando orden...");
        bringAssistantToFront(command);
        Intent b = new Intent(BROADCAST_COMMAND);
        b.setPackage(getPackageName());
        b.putExtra("command", command);
        sendBroadcast(b);
    }

    private void bringAssistantToFront(String command) {
        try {
            Intent i = new Intent(this, AiActivity.class);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT);
            if (command != null && !command.isEmpty()) {
                i.putExtra("voice_command", command);
            }
            startActivity(i);
        } catch (Exception ignored) {}
    }

    private void startListeningCycle() {
        if (!isRunning || isListening || STATE_SPEAKING.equals(currentState)) return;
        try {
            if (recognizer == null) {
                recognizer = SpeechRecognizer.createSpeechRecognizer(this);
                recognizer.setRecognitionListener(new RecognitionListener() {
                    @Override public void onReadyForSpeech(Bundle params) {
                        isListening = true;
                        if (activeCommandMode) {
                            setState(STATE_LISTENING_CMD, 1f, followUpTurn ? "Te escucho..." : "✨ Dime qué necesitas...");
                        } else {
                            setState(STATE_LISTENING_CMD, 0f, "Te escucho...");
                        }
                    }
                    @Override public void onBeginningOfSpeech() {
                        if (activeCommandMode) {
                            handler.removeCallbacks(followUpTimeoutRunnable);
                            setState(STATE_LISTENING_CMD, 5f, "🗣️ Escuchando orden...");
                        }
                    }
                    @Override public void onRmsChanged(float rmsdB) {
                        if (activeCommandMode && isListening) {
                            float rms = Math.max(0f, rmsdB);
                            if (floatingBubble != null) floatingBubble.setVisual(STATE_LISTENING_CMD, rms);
                            Intent i = new Intent(BROADCAST_STATE);
                            i.setPackage(getPackageName());
                            i.putExtra("state", STATE_LISTENING_CMD);
                            i.putExtra("rms", rms);
                            i.putExtra("hint", "🗣️ Escuchando orden...");
                            sendBroadcast(i);
                        }
                    }
                    @Override public void onBufferReceived(byte[] buffer) {}
                    @Override public void onEndOfSpeech() {
                        isListening = false;
                    }
                    @Override public void onError(int error) {
                        isListening = false;
                        if (!isRunning || STATE_SPEAKING.equals(currentState)) return;
                        if (error == SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS) {
                            shutdownSpeaker();
                            stopSelf();
                            return;
                        }
                        if (activeCommandMode) {
                            activeCommandMode = false;
                            followUpTurn = false;
                            setState(STATE_LISTENING_CMD, 0f, "Te escucho...");
                        }
                        if (error == SpeechRecognizer.ERROR_RECOGNIZER_BUSY || error == SpeechRecognizer.ERROR_CLIENT) {
                            destroyRecognizer();
                            scheduleListen(750);
                        } else {
                            scheduleListen(250);
                        }
                    }
                    @Override public void onPartialResults(Bundle partialResults) {
                        if (!isRunning || activeCommandMode) return;
                        ArrayList<String> list = partialResults != null
                            ? partialResults.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION) : null;
                        if (list != null && !list.isEmpty()) {
                            String wakeRest = extractWakeCommand(list.get(0));
                            if (wakeRest != null && wakeRest.isEmpty()) {
                                triggerActiveCapture(null);
                            }
                        }
                    }
                    @Override public void onResults(Bundle results) {
                        isListening = false;
                        if (!isRunning) return;
                        ArrayList<String> list = results != null
                            ? results.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION) : null;
                        String heard = (list != null && !list.isEmpty()) ? list.get(0).trim() : "";

                        if (heard.isEmpty()) {
                            setState(STATE_LISTENING_CMD, 0f, "Te escucho...");
                            scheduleListen(250);
                            return;
                        }
                        handler.removeCallbacks(followUpTimeoutRunnable);
                        String wakeRest = extractWakeCommand(heard);
                        if (wakeRest != null && wakeRest.isEmpty()) {
                            activeCommandMode = true;
                            followUpTurn = true;
                            playChime(ToneGenerator.TONE_PROP_ACK, 90);
                            setState(STATE_LISTENING_CMD, 0f, "Dime, te escucho...");
                            scheduleListen(220);
                            return;
                        }
                        String finalCmd = (wakeRest != null && !wakeRest.isEmpty()) ? wakeRest : heard;
                        activeCommandMode = true;
                        followUpTurn = true;
                        if (!handleInstantDeviceAction(finalCmd.toLowerCase(Locale.ROOT))) {
                            dispatchUserCommand(finalCmd);
                        } else {
                            setState(STATE_LISTENING_CMD, 0f, "Te escucho...");
                            scheduleListen(250);
                        }
                    }
                    @Override public void onEvent(int eventType, Bundle params) {}
                });
            }

            Intent intent = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
            intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
            intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE, "es-CO");
            intent.putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true);
            intent.putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1);
            intent.putExtra(
                RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS,
                activeCommandMode ? 1700L : 900L
            );
            isListening = true;
            recognizer.startListening(intent);
        } catch (Exception e) {
            isListening = false;
            destroyRecognizer();
            scheduleListen(1000);
        }
    }

    @Override
    public void onDestroy() {
        shutdownSpeaker();
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
