package com.termux.app;

import android.app.Activity;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;
import java.util.Locale;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

/**
 * Pantalla dedicada exclusivamente a Jarvis en modo voz continua.
 * Carrusel: Inicio <-> Jarvis <-> IA <-> Auto
 */
public class JarvisVoiceActivity extends Activity {

    private static final String PREFS = "ai_voice_prefs";
    private static final String KEY_ON = "smart_speaker_on";
    public static volatile boolean isVisible = false;

    private View micCircle;
    private TextView micIcon;
    private TextView tvStatus;
    private TextView tvHint;
    private TextView tvLastCmd;
    private final java.util.ArrayList<String> miniHist = new java.util.ArrayList<String>();
    private TextView tvModeSub;

    private float swipeStartX = 0f;
    private float swipeStartY = 0f;
    private boolean receiverRegistered = false;
    private TextToSpeech localTts;
    private boolean localTtsReady = false;
    // Frases en cola: solo se avisa "terminé de hablar" cuando la cola llega a 0 (evita escucharse a sí mismo).
    private final java.util.concurrent.atomic.AtomicInteger ttsPending = new java.util.concurrent.atomic.AtomicInteger(0);

    private final BroadcastReceiver stateReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (intent == null) return;
            String act = intent.getAction();
            if (SmartSpeakerService.BROADCAST_STATE.equals(act)) {
                String st = intent.getStringExtra("state");
                float rms = intent.getFloatExtra("rms", 0f);
                String hint = intent.getStringExtra("hint");
                renderState(st, rms, hint);
            } else if (SmartSpeakerService.BROADCAST_COMMAND.equals(act)) {
                String cmd = intent.getStringExtra("command");
                if (cmd != null && cmd.trim().length() > 0) {
                    miniHist.add("Tú: " + cmd.trim());
                    while (miniHist.size() > 3) miniHist.remove(0);
                    StringBuilder mh = new StringBuilder();
                    for (int k = 0; k < miniHist.size(); k++) {
                        if (k > 0) mh.append("\n");
                        mh.append(miniHist.get(k));
                    }
                    tvLastCmd.setText(mh.toString());
                    tvStatus.setText("Pensando / Respondiendo…");
                    tvHint.setText("Ejecutando con Jarvis (Termux / Root / Autoresponder)");
                    setMicColor("#F59E0B", "#78350F");
                    // Mantener esta pantalla visible sin saltar a AiActivity
                }
            } else if ("com.termux.app.MARIBEL_REPLY".equals(act)) {
                String rep = intent.getStringExtra("reply");
                if (rep != null && rep.trim().length() > 0) {
                    String shortRep = rep.trim();
                    if (shortRep.length() > 140) shortRep = shortRep.substring(0, 137) + "...";
                    miniHist.add("Maribel: " + shortRep);
                    while (miniHist.size() > 3) miniHist.remove(0);
                    StringBuilder mh = new StringBuilder();
                    for (int k = 0; k < miniHist.size(); k++) {
                        if (k > 0) mh.append("\n");
                        mh.append(miniHist.get(k));
                    }
                    tvLastCmd.setText(mh.toString());
                    speakLocal(rep.trim());
                }
            } else if (SmartSpeakerService.BROADCAST_STOP_SPEAKING.equals(act)) {
                try { if (localTts != null) localTts.stop(); } catch (Throwable ignore) {}
                ttsPending.set(0);
                notifySpeaker(SmartSpeakerService.ACTION_TTS_DONE);
                renderState("LISTENING", 0f, "Vuelvo a escucharte…");
            }
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        buildUi();
        initLocalTts();
    }

    private void initLocalTts() {
        try {
            localTts = new TextToSpeech(this, new TextToSpeech.OnInitListener() {
                @Override
                public void onInit(int status) {
                    if (status == TextToSpeech.SUCCESS) {
                        localTtsReady = true;
                        int res = localTts.setLanguage(new Locale("es", "CO"));
                        if (res == TextToSpeech.LANG_MISSING_DATA || res == TextToSpeech.LANG_NOT_SUPPORTED) {
                            localTts.setLanguage(new Locale("es", "ES"));
                        }
                        localTts.setSpeechRate(1.02f);
                        localTts.setOnUtteranceProgressListener(new UtteranceProgressListener() {
                            @Override public void onStart(String id) {
                                notifySpeaker(SmartSpeakerService.ACTION_TTS_START);
                            }
                            @Override public void onDone(String id) {
                                finishOneUtterance();
                            }
                            @Override public void onError(String id) {
                                finishOneUtterance();
                            }
                        });
                    }
                }
            });
        } catch (Throwable ignore) {}
    }

    private void finishOneUtterance() {
        if (ttsPending.decrementAndGet() <= 0) {
            ttsPending.set(0);
            notifySpeaker(SmartSpeakerService.ACTION_TTS_DONE);
        }
    }

    private void notifySpeaker(String action) {
        try {
            Intent si = new Intent(this, SmartSpeakerService.class);
            si.setAction(action);
            startService(si);
        } catch (Throwable ignore) {}
    }

    private void speakLocal(String raw) {
        if (raw == null || raw.trim().length() == 0) return;
        String clean = raw.replaceAll("```[\\s\\S]*?```", " ").replaceAll("[*_#`]+", "").trim();
        if (clean.length() == 0) return;
        if (localTts != null && localTtsReady) {
            setMicColor("#1D4ED8", "#60A5FA");
            tvStatus.setText("Hablando…");
            tvHint.setText("Respondiendo en voz alta");
            ttsPending.incrementAndGet();
            int rc;
            if (Build.VERSION.SDK_INT >= 21) {
                rc = localTts.speak(clean, TextToSpeech.QUEUE_ADD, null, "jv_" + System.currentTimeMillis());
            } else {
                rc = localTts.speak(clean, TextToSpeech.QUEUE_ADD, null);
            }
            if (rc != TextToSpeech.SUCCESS) finishOneUtterance();
        }
    }

    @Override
    protected void onDestroy() {
        try {
            if (localTts != null) {
                localTts.stop();
                localTts.shutdown();
            }
        } catch (Throwable ignore) {}
        super.onDestroy();
    }

    @Override
    protected void onResume() {
        super.onResume();
        isVisible = true;
        // Escucha continua: que la pantalla no se apague mientras Jarvis está en primer plano.
        getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        if (!receiverRegistered) {
            IntentFilter f = new IntentFilter();
            f.addAction(SmartSpeakerService.BROADCAST_STATE);
            f.addAction(SmartSpeakerService.BROADCAST_COMMAND);
            f.addAction(SmartSpeakerService.BROADCAST_STOP_SPEAKING);
            f.addAction("com.termux.app.MARIBEL_REPLY");
            if (Build.VERSION.SDK_INT >= 33) {
                registerReceiver(stateReceiver, f, Context.RECEIVER_NOT_EXPORTED);
            } else {
                registerReceiver(stateReceiver, f);
            }
            receiverRegistered = true;
        }
        syncFromService();
    }

    @Override
    protected void onPause() {
        isVisible = false;
        getWindow().clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        if (receiverRegistered) {
            try {
                unregisterReceiver(stateReceiver);
            } catch (Throwable ignore) {
            }
            receiverRegistered = false;
        }
        super.onPause();
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    private void buildUi() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Color.parseColor("#0B111A"));

        // Barra superior del carrusel: Inicio <-> Jarvis <-> IA <-> Auto
        LinearLayout topBar = new LinearLayout(this);
        topBar.setOrientation(LinearLayout.HORIZONTAL);
        topBar.setPadding(dp(8), dp(10), dp(8), dp(6));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        lp.setMargins(dp(3), 0, dp(3), 0);

        topBar.addView(makeChip("🏠 Inicio", "#263340", new View.OnClickListener() {
            @Override public void onClick(View v) { goHome(); }
        }), lp);
        topBar.addView(makeChip("🎙 Jarvis", "#0EA5A4", new View.OnClickListener() {
            @Override public void onClick(View v) {}
        }), lp);
        topBar.addView(makeChip("✦ IA", "#263340", new View.OnClickListener() {
            @Override public void onClick(View v) { goAi(); }
        }), lp);
        topBar.addView(makeChip("💬 Auto", "#263340", new View.OnClickListener() {
            @Override public void onClick(View v) { goAuto(); }
        }), lp);
        root.addView(topBar, new LinearLayout.LayoutParams(-1, -2));

        // Cuerpo centrado
        LinearLayout center = new LinearLayout(this);
        center.setOrientation(LinearLayout.VERTICAL);
        center.setGravity(Gravity.CENTER);
        center.setPadding(dp(24), dp(16), dp(24), dp(32));

        TextView title = new TextView(this);
        title.setText("JARVIS VOZ");
        title.setTextColor(Color.parseColor("#E2E8F0"));
        title.setTextSize(26);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setLetterSpacing(0.12f);
        title.setGravity(Gravity.CENTER);
        center.addView(title);

        tvModeSub = new TextView(this);
        tvModeSub.setText("Modo continuo · Apagado manual");
        tvModeSub.setTextColor(Color.parseColor("#64748B"));
        tvModeSub.setTextSize(13);
        tvModeSub.setGravity(Gravity.CENTER);
        tvModeSub.setPadding(0, dp(4), 0, dp(36));
        center.addView(tvModeSub);

        // Botón circular gigante de micrófono (210dp)
        FrameLayout micWrap = new FrameLayout(this);
        int size = dp(210);
        FrameLayout.LayoutParams wrapLp = new FrameLayout.LayoutParams(size, size);
        wrapLp.gravity = Gravity.CENTER;

        micCircle = new View(this);
        micWrap.addView(micCircle, new FrameLayout.LayoutParams(size, size));

        micIcon = new TextView(this);
        micIcon.setText("🎙");
        micIcon.setTextSize(68);
        micIcon.setGravity(Gravity.CENTER);
        micWrap.addView(micIcon, new FrameLayout.LayoutParams(-1, -1, Gravity.CENTER));

        micWrap.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                toggleJarvis();
            }
        });
        center.addView(micWrap, new LinearLayout.LayoutParams(size, size));

        tvStatus = new TextView(this);
        tvStatus.setText("Jarvis apagado");
        tvStatus.setTextColor(Color.parseColor("#F8FAFC"));
        tvStatus.setTextSize(20);
        tvStatus.setTypeface(Typeface.DEFAULT_BOLD);
        tvStatus.setGravity(Gravity.CENTER);
        tvStatus.setPadding(0, dp(32), 0, dp(8));
        center.addView(tvStatus);

        tvHint = new TextView(this);
        tvHint.setText("Toca el micrófono para activar la escucha continua.\nNo se apagará hasta que lo toques de nuevo.");
        tvHint.setTextColor(Color.parseColor("#94A3B8"));
        tvHint.setTextSize(13);
        tvHint.setGravity(Gravity.CENTER);
        center.addView(tvHint);

        tvLastCmd = new TextView(this);
        tvLastCmd.setText("");
        tvLastCmd.setTextColor(Color.parseColor("#38BDF8"));
        tvLastCmd.setTextSize(14);
        tvLastCmd.setGravity(Gravity.CENTER);
        tvLastCmd.setPadding(dp(12), dp(26), dp(12), 0);
        center.addView(tvLastCmd);

        TextView btnQuiet = makeChip("⏹ Callar (seguir escuchando)", "#334155", new View.OnClickListener() {
            @Override public void onClick(View v) {
                try {
                    Intent b = new Intent(SmartSpeakerService.BROADCAST_STOP_SPEAKING);
                    b.setPackage(getPackageName());
                    sendBroadcast(b);
                } catch (Throwable ignore) {}
                Toast.makeText(JarvisVoiceActivity.this, "Silenciado", Toast.LENGTH_SHORT).show();
            }
        });
        LinearLayout.LayoutParams qLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        qLp.topMargin = dp(20);
        center.addView(btnQuiet, qLp);

        root.addView(center, new LinearLayout.LayoutParams(-1, 0, 1f));

        // Pie informativo discreto
        TextView footer = new TextView(this);
        footer.setText("Acceso completo: Termux · Root (su -c) · Autoresponder");
        footer.setTextColor(Color.parseColor("#475569"));
        footer.setTextSize(11);
        footer.setGravity(Gravity.CENTER);
        footer.setPadding(dp(12), dp(8), dp(12), dp(14));
        root.addView(footer, new LinearLayout.LayoutParams(-1, -2));

        setContentView(root);
        setMicColor("#1E293B", "#334155");
    }

    private TextView makeChip(String label, String bgHex, View.OnClickListener listener) {
        TextView tv = new TextView(this);
        tv.setText(label);
        tv.setTextColor(Color.WHITE);
        tv.setTextSize(12);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        tv.setGravity(Gravity.CENTER);
        tv.setPadding(dp(6), dp(9), dp(6), dp(9));
        GradientDrawable gd = new GradientDrawable();
        gd.setColor(Color.parseColor(bgHex));
        gd.setCornerRadius(dp(14));
        tv.setBackground(gd);
        tv.setOnClickListener(listener);
        return tv;
    }

    private void setMicColor(String fillHex, String strokeHex) {
        GradientDrawable gd = new GradientDrawable();
        gd.setShape(GradientDrawable.OVAL);
        gd.setColor(Color.parseColor(fillHex));
        gd.setStroke(dp(5), Color.parseColor(strokeHex));
        micCircle.setBackground(gd);
    }

    private void toggleJarvis() {
        SharedPreferences sp = getSharedPreferences(PREFS, MODE_PRIVATE);
        if (SmartSpeakerService.isRunning) {
            sp.edit().putBoolean(KEY_ON, false).apply();
            try {
                stopService(new Intent(this, SmartSpeakerService.class));
            } catch (Throwable ignore) {
            }
            renderOff();
            Toast.makeText(this, "Jarvis desactivado", Toast.LENGTH_SHORT).show();
        } else {
            sp.edit().putBoolean(KEY_ON, true).apply();
            try {
                Intent si = new Intent(this, SmartSpeakerService.class);
                if (Build.VERSION.SDK_INT >= 26) {
                    startForegroundService(si);
                } else {
                    startService(si);
                }
                renderState("LISTENING", 0f, "Háblame cuando quieras…");
                Toast.makeText(this, "Jarvis escuchando en modo continuo", Toast.LENGTH_SHORT).show();
            } catch (Throwable t) {
                Toast.makeText(this, "Error iniciando Jarvis: " + t.getMessage(), Toast.LENGTH_LONG).show();
                renderOff();
            }
        }
    }

    private void syncFromService() {
        if (SmartSpeakerService.isRunning) {
            String st = SmartSpeakerService.currentState;
            renderState(st == null ? "LISTENING" : st, 0f, "Háblame natural o dame una orden");
        } else {
            renderOff();
        }
    }

    private void renderOff() {
        micCircle.animate().scaleX(1f).scaleY(1f).setDuration(150).start();
        setMicColor("#1E293B", "#334155");
        tvStatus.setText("Jarvis apagado");
        tvHint.setText("Toca el micrófono para activar la escucha continua.\nNo se apagará hasta que lo toques de nuevo.");
        tvModeSub.setText("Modo continuo · Apagado manual");
    }

    private void renderState(String state, float rms, String hint) {
        if (!SmartSpeakerService.isRunning) {
            renderOff();
            return;
        }
        String s = state == null ? "LISTENING" : state.toUpperCase();
        float scale = 1f;
        if (rms > 0f) {
            scale = 1f + Math.min(0.14f, Math.max(0f, rms) * 0.015f);
        }
        micCircle.animate().scaleX(scale).scaleY(scale).setDuration(90).start();

        if (s.contains("SPEAK")) {
            setMicColor("#1D4ED8", "#60A5FA");
            tvStatus.setText("Hablando…");
            tvHint.setText(hint != null && hint.length() > 0 ? hint : "Respondiendo en voz alta");
        } else if (s.contains("THINK") || s.contains("PROCESS")) {
            setMicColor("#B45309", "#FBBF24");
            tvStatus.setText("Pensando / Ejecutando…");
            tvHint.setText(hint != null && hint.length() > 0 ? hint : "Trabajando en tu orden");
        } else {
            setMicColor("#0F766E", "#2DD4BF");
            tvStatus.setText("Escuchando…");
            tvHint.setText(hint != null && hint.length() > 0 ? hint : "Toca el micrófono para apagar manualmente");
        }
        tvModeSub.setText("ON · Escucha continua activa");
    }

    private void goHome() {
        Intent i = new Intent(this, HomeActivity.class);
        i.addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT);
        startActivity(i);
        overridePendingTransition(android.R.anim.slide_in_left, android.R.anim.slide_out_right);
    }

    private void goAi() {
        Intent i = new Intent(this, AiActivity.class);
        i.addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT);
        startActivity(i);
    }

    private void goAuto() {
        Intent i = new Intent(this, AutoReplyActivity.class);
        i.addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT);
        startActivity(i);
    }

    @Override
    public boolean dispatchTouchEvent(MotionEvent ev) {
        if (ev.getActionMasked() == MotionEvent.ACTION_DOWN) {
            swipeStartX = ev.getX();
            swipeStartY = ev.getY();
        } else if (ev.getActionMasked() == MotionEvent.ACTION_UP) {
            float dx = ev.getX() - swipeStartX;
            float dy = ev.getY() - swipeStartY;
            float minSwipe = 75f * getResources().getDisplayMetrics().density;
            if (Math.abs(dx) > minSwipe && Math.abs(dx) > Math.abs(dy) * 1.6f) {
                if (dx < 0) {
                    goAi();
                } else {
                    goHome();
                }
                return true;
            }
        }
        return super.dispatchTouchEvent(ev);
    }
}
