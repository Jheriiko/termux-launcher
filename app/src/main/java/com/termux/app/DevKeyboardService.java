package com.termux.app;

import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.inputmethodservice.InputMethodService;
import android.os.Handler;
import android.os.SystemClock;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputConnection;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileWriter;
import java.io.InputStreamReader;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;

/**
 * Teclado para desarrolladores (etapa 1): letras en espanol, fila de Esc/Tab/Ctrl/Alt/flechas,
 * simbolos de consola siempre a mano y aspecto estilo Windows 11.
 * Configuracion editable desde la terminal: ~/.termux-dev/teclado.conf
 */
public class DevKeyboardService extends InputMethodService {

    private static final String[] D1 = {"Esc", "Tab", "Ctrl", "Alt", "\u2190", "\u2193", "\u2191", "\u2192", "IA"};
    private static final String[] D2 = {"|", "~", "/", "\\", "-", "_", "$", "\"", "'", "&"};
    private static final String[] L1 = {"q", "w", "e", "r", "t", "y", "u", "i", "o", "p"};
    private static final String[] L2 = {"a", "s", "d", "f", "g", "h", "j", "k", "l", "\u00f1"};
    private static final String[] L3 = {"z", "x", "c", "v", "b", "n", "m"};
    private static final String[] S1 = {"1", "2", "3", "4", "5", "6", "7", "8", "9", "0"};
    private static final String[] S2 = {"@", "#", "%", "*", "+", "=", "(", ")", "!", "?"};
    private static final String[] S3 = {"{", "}", "[", "]", "<", ">", ";", ":", "`"};

    private final Handler handler = new Handler();
    private final Map<String, String> longMap = new HashMap<String, String>();

    // Dictado por voz (v19): DictadoActivity deja aqui el texto reconocido.
    static volatile String pendingDictado = null;
    static volatile DevKeyboardService instance = null;

    private LinearLayout root;
    private int layer = 0;
    private int shift = 0;
    private long lastShift = 0;
    private boolean ctrl = false;
    private boolean alt = false;
    private boolean ctrlLocked = false;
    private boolean altLocked = false;
    private int repeatCode = 0;
    private java.util.List<String> bashCommands = new java.util.ArrayList<>();
    private long bashCommandsLoaded = 0;

    // Configuracion (se lee de ~/.termux-dev/teclado.conf)
    private boolean vibrate = true;
    private int heightPct = 100;
    private String themePref = "auto";

    private int cBg;
    private int cKey;
    private int cSpecial;
    private int cText;
    private int cAccent;

    private final Runnable repeater = new Runnable() {
        @Override
        public void run() {
            sendKey(repeatCode, 0);
            handler.postDelayed(this, 60);
        }
    };

    @Override
    public void onCreate() {
        super.onCreate();
        instance = this;
        longMap.put("a", "\u00e1");
        longMap.put("e", "\u00e9");
        longMap.put("i", "\u00ed");
        longMap.put("o", "\u00f3");
        longMap.put("u", "\u00fa");
        longMap.put("?", "\u00bf");
        longMap.put("!", "\u00a1");
        longMap.put("\u00f1", "\u00d1");
    }

    @Override
    public void onDestroy() {
        listening = false;
        destroyRecognizer();
        if (instance == this) instance = null;
        super.onDestroy();
    }

    /** Lo llama DictadoActivity al terminar: escribe el texto cuando el teclado ya tiene campo activo. */
    // v30: la IA escribe en el campo con el cursor usando este mismo teclado.
    static String iaEscribir(String texto, boolean enter) {
        DevKeyboardService k = instance;
        if (k == null) return "ERROR: Teclado Dev no esta activo. Activalo en Ajustes > Teclado en pantalla y elígelo como teclado actual.";
        InputConnection ic = k.getCurrentInputConnection();
        if (ic == null) return "ERROR: no hay un campo de texto con el cursor. Toca un campo de texto con Teclado Dev abierto y repite.";
        k.commit(texto);
        if (enter) k.pressEnter();
        return "Hecho: escribi " + texto.length() + " caracteres en el campo activo" + (enter ? " y pulse enter" : "");
    }

    static String iaEnter() {
        DevKeyboardService k = instance;
        if (k == null) return "ERROR: Teclado Dev no esta activo.";
        if (k.getCurrentInputConnection() == null) return "ERROR: no hay un campo de texto con el cursor.";
        k.pressEnter();
        return "Hecho: enter";
    }

    static String iaBorrar(int n) {
        DevKeyboardService k = instance;
        if (k == null) return "ERROR: Teclado Dev no esta activo.";
        InputConnection ic = k.getCurrentInputConnection();
        if (ic == null) return "ERROR: no hay un campo de texto con el cursor.";
        ic.deleteSurroundingText(n, 0);
        if (k.typed.length() >= n) k.typed.setLength(k.typed.length() - n); else k.typed.setLength(0);
        return "Hecho: borre " + n + " caracteres antes del cursor";
    }

    static void deliverDictado() {
        final DevKeyboardService k = instance;
        if (k == null) return;
        int[] delays = {300, 900, 2000};
        for (int i = 0; i < delays.length; i++) {
            k.handler.postDelayed(new Runnable() {
                @Override
                public void run() {
                    k.commitPending();
                }
            }, delays[i]);
        }
    }

    // ------------------------------------------------------------------
    // Dictado silencioso (v19): sin ventana de Google. Toca el microfono para empezar y otra vez para parar.
    // ------------------------------------------------------------------

    private android.speech.SpeechRecognizer sr;
    private android.content.Intent recIntent;
    private boolean listening = false;
    private int emptyRuns = 0;
    private TextView micView;

    private final Runnable restartRec = new Runnable() {
        @Override
        public void run() {
            if (listening && sr != null && recIntent != null) {
                try {
                    sr.startListening(recIntent);
                } catch (Exception e) {
                    stopListening(false);
                }
            }
        }
    };

    private final Runnable destroyRec = new Runnable() {
        @Override
        public void run() {
            if (!listening) destroyRecognizer();
        }
    };

    private void openDictWindow(boolean askPermission) {
        try {
            Intent di = new Intent(DevKeyboardService.this, DictadoActivity.class);
            di.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            if (askPermission) di.putExtra("permiso", true);
            startActivity(di);
        } catch (Exception e) {
            Toast.makeText(this, "No se pudo abrir el dictado", Toast.LENGTH_SHORT).show();
        }
    }

    private void micPressed() {
        if (listening) {
            stopListening(true);
            return;
        }
        if ("2".equals(kbProp("dictado", "1"))) {
            openDictWindow(false);
            return;
        }
        if (android.os.Build.VERSION.SDK_INT >= 23
                && checkSelfPermission(android.Manifest.permission.RECORD_AUDIO)
                != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            Toast.makeText(this, "Concede el permiso del micrófono y toca 🎤 otra vez", Toast.LENGTH_LONG).show();
            openDictWindow(true);
            return;
        }
        if (!android.speech.SpeechRecognizer.isRecognitionAvailable(this)) {
            Toast.makeText(this, "Sin reconocimiento de voz silencioso; abro el de Google", Toast.LENGTH_SHORT).show();
            openDictWindow(false);
            return;
        }
        startListening();
    }

    private void startListening() {
        try {
            if (sr == null) {
                sr = android.speech.SpeechRecognizer.createSpeechRecognizer(this);
                sr.setRecognitionListener(new android.speech.RecognitionListener() {
                    @Override
                    public void onReadyForSpeech(android.os.Bundle p) {
                    }

                    @Override
                    public void onBeginningOfSpeech() {
                    }

                    @Override
                    public void onRmsChanged(float v) {
                    }

                    @Override
                    public void onBufferReceived(byte[] b) {
                    }

                    @Override
                    public void onEndOfSpeech() {
                    }

                    @Override
                    public void onPartialResults(android.os.Bundle p) {
                    }

                    @Override
                    public void onEvent(int t, android.os.Bundle p) {
                    }

                    @Override
                    public void onError(int e) {
                        if (!listening) return;
                        if (e == android.speech.SpeechRecognizer.ERROR_NO_MATCH
                                || e == android.speech.SpeechRecognizer.ERROR_SPEECH_TIMEOUT) {
                            emptyRuns++;
                            if (emptyRuns >= 2) {
                                stopListening(false);
                            } else {
                                handler.postDelayed(restartRec, 250);
                            }
                            return;
                        }
                        stopListening(false);
                        Toast.makeText(DevKeyboardService.this, "Dictado: error " + e
                                + " (prueba: tdev teclado dictado ventana)", Toast.LENGTH_LONG).show();
                    }

                    @Override
                    public void onResults(android.os.Bundle r) {
                        java.util.ArrayList<String> l = r.getStringArrayList(
                                android.speech.SpeechRecognizer.RESULTS_RECOGNITION);
                        if (l != null && !l.isEmpty() && l.get(0).trim().length() > 0) {
                            emptyRuns = 0;
                            commit(l.get(0).trim() + " ");
                        } else {
                            emptyRuns++;
                        }
                        if (listening) {
                            if (emptyRuns >= 2) stopListening(false);
                            else handler.postDelayed(restartRec, 150);
                        }
                    }
                });
            }
            recIntent = new Intent(android.speech.RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
            recIntent.putExtra(android.speech.RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                    android.speech.RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
            recIntent.putExtra(android.speech.RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault().toLanguageTag());
            recIntent.putExtra(android.speech.RecognizerIntent.EXTRA_CALLING_PACKAGE, getPackageName());
            emptyRuns = 0;
            listening = true;
            handler.removeCallbacks(destroyRec);
            sr.startListening(recIntent);
            render();
        } catch (Exception e) {
            stopListening(false);
            Toast.makeText(this, "No pude iniciar el dictado: " + e, Toast.LENGTH_LONG).show();
        }
    }

    /** flush=true: deja terminar lo que alcanzaste a decir antes de cerrar. */
    private void stopListening(boolean flush) {
        boolean was = listening;
        listening = false;
        handler.removeCallbacks(restartRec);
        if (flush && sr != null) {
            try {
                sr.stopListening();
            } catch (Exception e) {
                // se destruye abajo
            }
            handler.postDelayed(destroyRec, 2500);
        } else {
            destroyRecognizer();
        }
        if (was) render();
    }

    private void destroyRecognizer() {
        if (sr != null) {
            try {
                sr.cancel();
                sr.destroy();
            } catch (Exception e) {
                // nada
            }
            sr = null;
        }
    }

    @Override
    public void onFinishInputView(boolean finishingInput) {
        super.onFinishInputView(finishingInput);
        handler.removeCallbacks(restartRec);
        listening = false;
        destroyRecognizer();
    }

    private void commitPending() {
        String t = pendingDictado;
        if (t == null || t.length() == 0) return;
        InputConnection ic = getCurrentInputConnection();
        if (ic == null) return;
        pendingDictado = null;
        commit(t);
    }

    @Override
    public View onCreateInputView() {
        root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        loadConfig();
        render();
        return root;
    }

    @Override
    public void onStartInputView(EditorInfo info, boolean restarting) {
        super.onStartInputView(info, restarting);
        ctrl = false;
        alt = false;
        typed.setLength(0);
        if (shift == 1) shift = 0;
        loadConfig();
        render();
        commitPending();
    }

    // ------------------------------------------------------------------
    // Configuracion
    // ------------------------------------------------------------------

    private void loadConfig() {
        vibrate = true;
        heightPct = 100;
        themePref = "auto";
        try {
            File dir = new File(new File(getFilesDir(), "home"), ".termux-dev");
            File f = new File(dir, "teclado.conf");
            if (!f.exists()) {
                dir.mkdirs();
                FileWriter w = new FileWriter(f);
                w.write("# Teclado Dev. Edita con nano o con echo y vuelve a abrir el teclado.\n");
                w.write("# vibrar: 1 vibra al tocar, 0 no vibra\n");
                w.write("vibrar=1\n");
                w.write("# altura: porcentaje del alto de las teclas (70 a 140)\n");
                w.write("altura=100\n");
                w.write("# tema: auto (igual que el launcher), claro u oscuro\n");
                w.write("tema=auto\n");
                w.close();
            }
            Properties p = new Properties();
            FileInputStream in = new FileInputStream(f);
            p.load(in);
            in.close();
            vibrate = !"0".equals(p.getProperty("vibrar", "1").trim());
            try {
                heightPct = Integer.parseInt(p.getProperty("altura", "100").trim());
            } catch (Exception e) {
                heightPct = 100;
            }
            if (heightPct < 70) heightPct = 70;
            if (heightPct > 140) heightPct = 140;
            themePref = p.getProperty("tema", "auto").trim().toLowerCase(Locale.ROOT);
        } catch (Exception e) {
            // Sin acceso al archivo: se usan los valores por defecto.
        }
        boolean light;
        if ("claro".equals(themePref)) {
            light = true;
        } else if ("oscuro".equals(themePref)) {
            light = false;
        } else {
            SharedPreferences sp = getSharedPreferences("directoria_home", MODE_PRIVATE);
            light = sp.getBoolean("light", false);
        }
        if (light) {
            cBg = Color.parseColor("#F3F3F3");
            cKey = Color.parseColor("#FFFFFF");
            cSpecial = Color.parseColor("#E1E1E1");
            cText = Color.parseColor("#1B1B1B");
        } else {
            cBg = Color.parseColor("#202020");
            cKey = Color.parseColor("#3B3B3B");
            cSpecial = Color.parseColor("#2C2C2C");
            cText = Color.WHITE;
        }
        cAccent = Color.parseColor("#0078D4");
    }

    // ------------------------------------------------------------------
    // Dibujo del teclado
    // ------------------------------------------------------------------

    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density + 0.5f);
    }

    private int hpx(int baseDp) {
        return dp(baseDp * heightPct / 100);
    }

    private void render() {
        if (root == null) return;
        root.removeAllViews();
        root.setBackgroundColor(cBg);
        root.setPadding(dp(3), dp(4), dp(3), dp(4));

        addSugRow();
        root.addView(devRow1());
        root.addView(rowOf(D2, 34, null));
        if (layer == 0) {
            root.addView(letterRow(L1, 44));
            root.addView(letterRow(L2, 44));
            root.addView(lettersThird());
        } else {
            root.addView(rowOf(S1, 44, null));
            root.addView(rowOf(S2, 44, null));
            root.addView(symbolsThird());
        }
        root.addView(bottomRow());
        root.addView(handleBar());
        updateSuggestions();
    }

    /** Barra inferior: arrastra hacia arriba para agrandar el teclado y hacia abajo para achicarlo. */
    private View handleBar() {
        LinearLayout box = new LinearLayout(this);
        box.setGravity(Gravity.CENTER);
        box.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(22)));
        View bar = new View(this);
        GradientDrawable d = new GradientDrawable();
        d.setColor((cText & 0x00FFFFFF) | 0x77000000);
        d.setCornerRadius(dp(3));
        bar.setBackground(d);
        bar.setLayoutParams(new LinearLayout.LayoutParams(dp(56), dp(5)));
        box.addView(bar);
        box.setOnTouchListener(new View.OnTouchListener() {
            private float startY;
            private int startPct;

            @Override
            public boolean onTouch(View v, MotionEvent e) {
                int a = e.getActionMasked();
                if (a == MotionEvent.ACTION_DOWN) {
                    startY = e.getRawY();
                    startPct = heightPct;
                    v.getParent().requestDisallowInterceptTouchEvent(true);
                    return true;
                } else if (a == MotionEvent.ACTION_MOVE) {
                    float dyDp = (startY - e.getRawY()) / getResources().getDisplayMetrics().density;
                    int np = startPct + Math.round(dyDp / 2.9f);
                    if (np < 70) np = 70;
                    if (np > 140) np = 140;
                    if (np != heightPct) {
                        heightPct = np;
                        applyHeights();
                    }
                    return true;
                } else if (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL) {
                    saveHeight();
                    return true;
                }
                return true;
            }
        });
        return box;
    }

    private void applyHeights() {
        if (root == null) return;
        for (int i = 0; i < root.getChildCount(); i++) {
            View c = root.getChildAt(i);
            Object t = c.getTag();
            if (t instanceof Integer) {
                ViewGroup.LayoutParams lp = c.getLayoutParams();
                lp.height = hpx(((Integer) t).intValue());
                c.setLayoutParams(lp);
            }
        }
        root.requestLayout();
    }

    /** Guarda la altura elegida con el dedo en teclado.conf (la misma que cambia: tdev teclado altura). */
    private void saveHeight() {
        try {
            File f = new File(devDirKb(), "teclado.conf");
            StringBuilder sb = new StringBuilder();
            boolean done = false;
            if (f.exists()) {
                BufferedReader br = new BufferedReader(new InputStreamReader(new FileInputStream(f), "UTF-8"));
                String line;
                while ((line = br.readLine()) != null) {
                    if (line.trim().startsWith("altura=")) {
                        if (!done) sb.append("altura=").append(heightPct).append("\n");
                        done = true;
                    } else {
                        sb.append(line).append("\n");
                    }
                }
                br.close();
            }
            if (!done) sb.append("altura=").append(heightPct).append("\n");
            FileWriter w = new FileWriter(f);
            w.write(sb.toString());
            w.close();
        } catch (Exception e) {
            // si no se puede guardar, queda solo para esta sesion
        }
    }

    private LinearLayout newRow(int heightDp) {
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, hpx(heightDp)));
        r.setTag(Integer.valueOf(heightDp));
        return r;
    }

    private TextView key(String label, float weight, int bg, int fg, float sp) {
        TextView t = new TextView(this);
        t.setText(label);
        t.setTextColor(fg);
        t.setTextSize(sp);
        t.setGravity(Gravity.CENTER);
        t.setTypeface(Typeface.DEFAULT);
        GradientDrawable d = new GradientDrawable();
        d.setColor(bg);
        d.setCornerRadius(dp(7));
        t.setBackground(d);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.MATCH_PARENT, weight);
        lp.setMargins(dp(2), dp(2), dp(2), dp(2));
        t.setLayoutParams(lp);
        return t;
    }

    private void tap(View v) {
        if (vibrate) v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
    }

    /** Fila de teclas de texto normales. */
    private LinearLayout rowOf(String[] keys, int heightDp, String unused) {
        LinearLayout r = newRow(heightDp);
        for (int i = 0; i < keys.length; i++) {
            r.addView(textKey(keys[i], 1f, cKey, heightDp < 40 ? 13f : 17f));
        }
        return r;
    }

    private LinearLayout letterRow(String[] keys, int heightDp) {
        LinearLayout r = newRow(heightDp);
        for (int i = 0; i < keys.length; i++) {
            String k = keys[i];
            String shown = shift > 0 ? k.toUpperCase(Locale.getDefault()) : k;
            r.addView(textKey(shown, 1f, cKey, 17f));
        }
        return r;
    }

    private View textKey(final String label, float weight, int bg, float sp) {
        TextView t = key(label, weight, bg, cText, sp);
        t.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                tap(v);
                typeText(label);
            }
        });
        final String lower = label.toLowerCase(Locale.ROOT);
        if (longMap.containsKey(lower)) {
            t.setOnLongClickListener(new View.OnLongClickListener() {
                @Override
                public boolean onLongClick(View v) {
                    tap(v);
                    String alt2 = longMap.get(lower);
                    if (!lower.equals(label)) alt2 = alt2.toUpperCase(Locale.getDefault());
                    commit(alt2);
                    afterKey();
                    return true;
                }
            });
        }
        return t;
    }

    private View specialKey(String label, float weight, int bg, int fg, float sp,
                            View.OnClickListener l) {
        TextView t = key(label, weight, bg, fg, sp);
        t.setOnClickListener(l);
        return t;
    }

    private View repeatKey(String label, float weight, final int code) {
        TextView t = key(label, weight, cSpecial, cText, 17f);
        t.setOnTouchListener(new View.OnTouchListener() {
            @Override
            public boolean onTouch(View v, MotionEvent e) {
                int a = e.getAction();
                if (a == MotionEvent.ACTION_DOWN) {
                    tap(v);
                    v.setPressed(true);
                    repeatCode = code;
                    sendKey(code, 0);
                    handler.removeCallbacks(repeater);
                    handler.postDelayed(repeater, 400);
                    return true;
                } else if (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL) {
                    v.setPressed(false);
                    handler.removeCallbacks(repeater);
                    return true;
                }
                return true;
            }
        });
        return t;
    }

    private LinearLayout devRow1() {
        LinearLayout r = newRow(36);
        r.addView(specialKey("Esc", 1f, cSpecial, cText, 13f, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                tap(v);
                sendKey(KeyEvent.KEYCODE_ESCAPE, 0);
            }
        }));
        r.addView(specialKey("Tab", 1f, cSpecial, cText, 13f, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                tap(v);
                sendKey(KeyEvent.KEYCODE_TAB, 0);
            }
        }));
        r.addView(specialKey("Ctrl", 1f, ctrl ? cAccent : cSpecial,
                ctrl ? Color.WHITE : cText, 13f, new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        tap(v);
                        ctrl = !ctrl;
                        render();
                    }
                }));
        r.addView(specialKey("Alt", 1f, alt ? cAccent : cSpecial,
                alt ? Color.WHITE : cText, 13f, new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        tap(v);
                        alt = !alt;
                        render();
                    }
                }));
        r.addView(repeatKey("\u2190", 1f, KeyEvent.KEYCODE_DPAD_LEFT));
        r.addView(repeatKey("\u2193", 1f, KeyEvent.KEYCODE_DPAD_DOWN));
        r.addView(repeatKey("\u2191", 1f, KeyEvent.KEYCODE_DPAD_UP));
        r.addView(repeatKey("\u2192", 1f, KeyEvent.KEYCODE_DPAD_RIGHT));
        View iaKey = specialKey("IA", 1f, cAccent, Color.WHITE, 13f, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                tap(v);
                try {
                    Intent ai = new Intent(DevKeyboardService.this, AiActivity.class);
                    ai.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    startActivity(ai);
                } catch (Exception e) {
                    Toast.makeText(DevKeyboardService.this, "No se pudo abrir el asistente",
                            Toast.LENGTH_SHORT).show();
                }
            }
        });
        iaKey.setOnLongClickListener(new View.OnLongClickListener() {
            @Override
            public boolean onLongClick(View v) {
                tap(v);
                checkAccessibility();
                return true;
            }
        });
        r.addView(iaKey);
        r.addView(specialKey("\uD83D\uDCCE", 1f, cSpecial, cText, 15f, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                tap(v);
                try {
                    Intent ai = new Intent(DevKeyboardService.this, AiActivity.class);
                    ai.putExtra("adjuntar", true);
                    ai.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    startActivity(ai);
                } catch (Exception e) {
                    Toast.makeText(DevKeyboardService.this, "No se pudo abrir el asistente",
                            Toast.LENGTH_SHORT).show();
                }
            }
        }));
        return r;
    }

    private LinearLayout lettersThird() {
        LinearLayout r = newRow(44);
        r.addView(specialKey("\u21e7", 1.5f, shift > 0 ? cAccent : cSpecial,
                shift > 0 ? Color.WHITE : cText, 18f, new View.OnClickListener() {
                    @Override public void onClick(View v) { tap(v); handleStickyKey("Shift", new boolean[]{false}, new boolean[]{shift>0}, v); shift = shift==2?0:(shift==0?1:2); render(); } }));
        for (int i = 0; i < L3.length; i++) {
            String k = L3[i];
            String shown = shift > 0 ? k.toUpperCase(Locale.getDefault()) : k;
            r.addView(textKey(shown, 1f, cKey, 17f));
        }
        r.addView(repeatKey("\u232b", 1.5f, KeyEvent.KEYCODE_DEL));
        return r;
    }

    private LinearLayout symbolsThird() {
        LinearLayout r = newRow(44);
        for (int i = 0; i < S3.length; i++) {
            r.addView(textKey(S3[i], 1f, cKey, 17f));
        }
        r.addView(repeatKey("\u232b", 1.5f, KeyEvent.KEYCODE_DEL));
        return r;
    }

    private LinearLayout bottomRow() {
        LinearLayout r = newRow(44);
        r.addView(specialKey(layer == 0 ? "?123" : "ABC", 1.5f, cSpecial, cText, 14f,
                new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        tap(v);
                        layer = layer == 0 ? 1 : 0;
                        render();
                    }
                }));
        // Ctrl key with sticky
        r.addView(specialKey("Ctrl", 1.5f, (ctrl || ctrlLocked) ? cAccent : cSpecial,
                (ctrl || ctrlLocked) ? Color.WHITE : cText, 14f,
                new View.OnClickListener() {
                    @Override public void onClick(View v) { tap(v); handleStickyKey("Ctrl", new boolean[]{ctrlLocked}, new boolean[]{ctrl}, v); ctrl = !ctrl; ctrlLocked = false; render(); } }));
        // Alt key with sticky
        r.addView(specialKey("Alt", 1.5f, (alt || altLocked) ? cAccent : cSpecial,
                (alt || altLocked) ? Color.WHITE : cText, 14f,
                new View.OnClickListener() {
                    @Override public void onClick(View v) { tap(v); handleStickyKey("Alt", new boolean[]{altLocked}, new boolean[]{alt}, v); alt = !alt; altLocked = false; render(); } }));
        r.addView(textKey(",", 1f, cKey, 17f));
        boolean dictado = !"0".equals(kbProp("dictado", "1"));
        micView = null;
        if (dictado) {
            micView = key("\uD83C\uDFA4", 1f, listening ? cAccent : cSpecial,
                    listening ? Color.WHITE : cText, 17f);
            micView.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    tap(v);
                    micPressed();
                }
            });
            r.addView(micView);
        }
        r.addView(specialKey("\u2726\uD83C\uDFA4", 1f, cAccent, Color.WHITE, 15f, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                tap(v);
                try {
                    Intent di = new Intent(DevKeyboardService.this, DictadoActivity.class);
                    di.putExtra("ia", true);
                    di.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    startActivity(di);
                } catch (Exception e) {
                    Toast.makeText(DevKeyboardService.this, "No se pudo abrir la voz para la IA",
                            Toast.LENGTH_SHORT).show();
                }
            }
        }));
        r.addView(specialKey("espacio", dictado ? 2f : 3f, cKey, cText, 14f, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                tap(v);
                typeText(" ");
            }
        }));
        r.addView(textKey(".", 1f, cKey, 17f));
        r.addView(specialKey("\u21b5", 1.5f, cAccent, Color.WHITE, 20f, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                tap(v);
                pressEnter();
            }
        }));
        return r;
    }

    // ------------------------------------------------------------------
    // Escritura
    // ------------------------------------------------------------------

    private int meta() {
        int m = 0;
        if (ctrl) m |= KeyEvent.META_CTRL_ON | KeyEvent.META_CTRL_LEFT_ON;
        if (alt) m |= KeyEvent.META_ALT_ON | KeyEvent.META_ALT_LEFT_ON;
        return m;
    }

    private void commit(String s) {
        InputConnection ic = getCurrentInputConnection();
        if (ic != null) ic.commitText(s, 1);
        typed.append(s);
        updateSuggestions();
    }

    private void typeText(String s) {
        if ((ctrl || alt) && s.length() == 1) {
            char c = Character.toLowerCase(s.charAt(0));
            int code = 0;
            if (c >= 'a' && c <= 'z') code = KeyEvent.KEYCODE_A + (c - 'a');
            else if (c >= '0' && c <= '9') code = KeyEvent.KEYCODE_0 + (c - '0');
            if (code != 0) {
                sendKey(code, meta());
                afterKey();
                return;
            }
        }
        commit(s);
        afterKey();
    }

    /** Despues de cada tecla: Ctrl, Alt y Shift de un solo uso se apagan. */
    private void afterKey() {
        boolean changed = false;
        if (ctrl || alt) {
            ctrl = false;
            alt = false;
            changed = true;
        }
        if (shift == 1) {
            shift = 0;
            changed = true;
        }
        if (changed) render();
    }

    private void sendKey(int code, int meta) {
        InputConnection ic = getCurrentInputConnection();
        if (ic == null || code == 0) return;
        trackKey(code, meta);
        long t = SystemClock.uptimeMillis();
        ic.sendKeyEvent(new KeyEvent(t, t, KeyEvent.ACTION_DOWN, code, 0, meta));
        ic.sendKeyEvent(new KeyEvent(t, t, KeyEvent.ACTION_UP, code, 0, meta));
    }

    private void pressEnter() {
        trackKey(KeyEvent.KEYCODE_ENTER, 0);
        InputConnection ic = getCurrentInputConnection();
        EditorInfo ei = getCurrentInputEditorInfo();
        if (ic != null && ei != null
                && (ei.inputType & android.text.InputType.TYPE_MASK_CLASS)
                != android.text.InputType.TYPE_NULL
                && (ei.imeOptions & EditorInfo.IME_FLAG_NO_ENTER_ACTION) == 0) {
            int action = ei.imeOptions & EditorInfo.IME_MASK_ACTION;
            if (action != EditorInfo.IME_ACTION_NONE
                    && action != EditorInfo.IME_ACTION_UNSPECIFIED) {
                ic.performEditorAction(action);
                return;
            }
        }
        sendKey(KeyEvent.KEYCODE_ENTER, meta());
        afterKey();
    }

    // ------------------------------------------------------------------
    // Sugerencias: rutas, favoritos y comandos usados (v19)
    // ------------------------------------------------------------------

    private final StringBuilder typed = new StringBuilder();
    private LinearLayout sugBox;

    private File devDirKb() {
        File d = new File(new File(getFilesDir(), "home"), ".termux-dev");
        if (!d.exists()) d.mkdirs();
        return d;
    }

    private String kbProp(String key, String def) {
        try {
            File f = new File(devDirKb(), "teclado.conf");
            if (!f.exists()) return def;
            Properties p = new Properties();
            FileInputStream in = new FileInputStream(f);
            p.load(in);
            in.close();
            return p.getProperty(key, def).trim();
        } catch (Exception e) {
            return def;
        }
    }

    private void addSugRow() {
        sugBox = null;
        if (!"1".equals(kbProp("sugerencias", "1"))) return;
        android.widget.HorizontalScrollView hs = new android.widget.HorizontalScrollView(this);
        hs.setHorizontalScrollBarEnabled(false);
        sugBox = new LinearLayout(this);
        sugBox.setOrientation(LinearLayout.HORIZONTAL);
        sugBox.setGravity(Gravity.CENTER_VERTICAL);
        hs.addView(sugBox);
        hs.setTag(Integer.valueOf(36));
        root.addView(hs, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, hpx(36)));
    }

    private java.util.List<String[]> readFavs() {
        java.util.List<String[]> out = new java.util.ArrayList<String[]>();
        try {
            File f = new File(devDirKb(), "favoritos.txt");
            if (!f.exists()) {
                FileWriter w = new FileWriter(f);
                w.write("estado|git status\n");
                w.write("listar|ls -la\n");
                w.write("actualizar|pkg update && pkg upgrade -y\n");
                w.write("github|gh auth status\n");
                w.write("espacio|df -h ~\n");
                w.close();
            }
            java.io.BufferedReader r = new java.io.BufferedReader(
                    new java.io.InputStreamReader(new FileInputStream(f), "UTF-8"));
            String line;
            while ((line = r.readLine()) != null) {
                int bar = line.indexOf('|');
                if (bar > 0 && bar < line.length() - 1) {
                    out.add(new String[]{line.substring(0, bar).trim(), line.substring(bar + 1).trim()});
                }
            }
            r.close();
        } catch (Exception e) {
            // sin favoritos
        }
        return out;
    }

    private java.util.List<String> frequentLines(String prefix) {
        java.util.List<String> out = new java.util.ArrayList<String>();
        if (!"1".equals(kbProp("historial", "1"))) return out;
        try {
            File f = new File(devDirKb(), "historial.txt");
            if (!f.exists()) return out;
            Map<String, Integer> count = new HashMap<String, Integer>();
            java.io.BufferedReader r = new java.io.BufferedReader(
                    new java.io.InputStreamReader(new FileInputStream(f), "UTF-8"));
            String line;
            while ((line = r.readLine()) != null) {
                if (line.length() > prefix.length() && line.startsWith(prefix)) {
                    Integer c = count.get(line);
                    count.put(line, c == null ? 1 : c + 1);
                }
            }
            r.close();
            java.util.List<Map.Entry<String, Integer>> es =
                    new java.util.ArrayList<Map.Entry<String, Integer>>(count.entrySet());
            java.util.Collections.sort(es, new java.util.Comparator<Map.Entry<String, Integer>>() {
                @Override
                public int compare(Map.Entry<String, Integer> a, Map.Entry<String, Integer> b) {
                    return b.getValue() - a.getValue();
                }
            });
            for (int i = 0; i < es.size() && i < 5; i++) out.add(es.get(i).getKey());
        } catch (Exception e) {
            // sin historial
        }
        return out;
    }

    private void addChip(String label, final String insert, final boolean enterToo) {
        TextView t = new TextView(this);
        t.setText(label);
        t.setTextSize(13);
        t.setTextColor(cText);
        t.setSingleLine(true);
        t.setGravity(Gravity.CENTER);
        t.setPadding(dp(12), 0, dp(12), 0);
        GradientDrawable d = new GradientDrawable();
        d.setColor(cSpecial);
        d.setCornerRadius(dp(6));
        t.setBackgroundDrawable(d);
        t.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                tap(v);
                commit(insert);
            }
        });
        if (enterToo) {
            t.setOnLongClickListener(new View.OnLongClickListener() {
                @Override
                public boolean onLongClick(View v) {
                    tap(v);
                    commit(insert);
                    pressEnter();
                    return true;
                }
            });
        }
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT);
        lp.setMargins(dp(2), dp(3), dp(2), dp(3));
        sugBox.addView(t, lp);
    }

    private void updateSuggestions() {
        if (sugBox == null) return;
        sugBox.removeAllViews();
        String t = typed.toString();
        int shown = 0;
        if (t.length() == 0) {
            for (String[] fv : readFavs()) {
                addChip(fv[0], fv[1], true);
                if (++shown >= 14) break;
            }
            return;
        }
        int sp = t.lastIndexOf(' ');
        String tok = t.substring(sp + 1);
        // Rutas
        int sl = tok.lastIndexOf('/');
        if (sl >= 0 || tok.equals("~")) {
            if (sl < 0) {
                addChip("~/", "/", false);
                return;
            }
            String dirStr = tok.substring(0, sl + 1);
            String pre = tok.substring(sl + 1);
            File home = new File(getFilesDir(), "home");
            File dir;
            if (dirStr.startsWith("~/")) dir = new File(home, dirStr.substring(2));
            else if (dirStr.startsWith("/")) dir = new File(dirStr);
            else dir = new File(home, dirStr);
            String[] names = dir.list();
            if (names != null) {
                java.util.Arrays.sort(names);
                for (String n : names) {
                    if (n.startsWith(pre) && !(pre.length() == 0 && n.startsWith("."))) {
                        File c = new File(dir, n);
                        String suffix = n.substring(pre.length()) + (c.isDirectory() ? "/" : "");
                        if (suffix.length() == 0) continue;
                        addChip(n + (c.isDirectory() ? "/" : ""), suffix, false);
                        if (++shown >= 14) break;
                    }
                }
            }
            return;
        }
        // Historial y favoritos que empiezan igual
        for (String line : frequentLines(t)) {
            addChip(line, line.substring(t.length()), false);
            if (++shown >= 10) break;
        }
        // Autocompletado bash: solo si estamos al inicio de línea o después de espacio
        if (t.trim().isEmpty() || t.endsWith(" ")) {
            for (String cmd : bashSuggestions(tok)) {
                addChip(cmd, cmd.substring(tok.length()) + " ", false);
                if (++shown >= 14) break;
            }
        }
        for (String[] fv : readFavs()) {
            if (fv[1].startsWith(t) && fv[1].length() > t.length()) {
                addChip(fv[0], fv[1].substring(t.length()), false);
                if (++shown >= 14) break;
            }
        }
    }

    private void trackKey(int code, int meta) {
        if ((meta & (KeyEvent.META_CTRL_ON | KeyEvent.META_ALT_ON)) != 0) {
            typed.setLength(0);
        } else if (code == KeyEvent.KEYCODE_DEL) {
            if (typed.length() > 0) typed.setLength(typed.length() - 1);
        } else if (code == KeyEvent.KEYCODE_ENTER) {
            saveHistory(typed.toString().trim());
            typed.setLength(0);
        } else if (code == KeyEvent.KEYCODE_ESCAPE || code == KeyEvent.KEYCODE_TAB
                || (code >= KeyEvent.KEYCODE_DPAD_UP && code <= KeyEvent.KEYCODE_DPAD_RIGHT)) {
            typed.setLength(0);
        }
        updateSuggestions();
    }

    private void saveHistory(String line) {
        if (line.length() < 3 || line.length() > 300) return;
        if (!"1".equals(kbProp("historial", "1"))) return;
        String low = line.toLowerCase(Locale.ROOT);
        if (low.contains("pass") || low.contains("token") || low.contains("clave")
                || low.contains("secret") || low.contains("ghp_") || low.contains("sk-")
                || low.contains("key=")) return;
        try {
            File f = new File(devDirKb(), "historial.txt");
            if (f.length() > 100000) f.delete();
            FileWriter w = new FileWriter(f, true);
            w.write(line + "\n");
            w.close();
        } catch (Exception e) {
            // sin historial
        }
    }

    /** Carga comandos bash desde PATH, aliases y builtins. Cache 5 min. */
    private void loadBashCommands() {
        long now = System.currentTimeMillis();
        if (!bashCommands.isEmpty() && now - bashCommandsLoaded < 300000) return;
        bashCommands.clear();
        try {
            // Builtins comunes
            String[] builtins = {"cd", "ls", "cp", "mv", "rm", "mkdir", "rmdir", "cat", "grep", "find",
                "git", "pkg", "apt", "python", "python3", "node", "npm", "curl", "wget",
                "ssh", "scp", "rsync", "tar", "gzip", "gunzip", "unzip", "vim", "nano",
                "htop", "ps", "kill", "df", "du", "free", "ping", "ip", "chmod", "chown",
                "sudo", "su", "exit", "clear", "history", "alias", "unalias", "export",
                "source", ".", "bg", "fg", "jobs", "nohup", "screen", "tmux", "man",
                "which", "whereis", "type", "help", "echo", "printf", "read", "printf"};
            for (String b : builtins) bashCommands.add(b);
            // PATH
            String path = System.getenv("PATH");
            if (path != null) {
                for (String dir : path.split(":")) {
                    File d = new File(dir);
                    if (d.isDirectory()) {
                        String[] files = d.list();
                        if (files != null) {
                            for (String f : files) {
                                if (f.matches("^[a-zA-Z0-9_.-]+$")) bashCommands.add(f);
                            }
                        }
                    }
                }
            }
            // Aliases de ~/.bashrc
            File bashrc = new File(System.getenv("HOME") + "/.bashrc");
            if (bashrc.exists()) {
                BufferedReader br = new BufferedReader(new InputStreamReader(new FileInputStream(bashrc), "UTF-8"));
                String line;
                while ((line = br.readLine()) != null) {
                    line = line.trim();
                    if (line.startsWith("alias ")) {
                        int eq = line.indexOf('=');
                        if (eq > 6) {
                            String alias = line.substring(6, eq).trim();
                            if (alias.matches("^[a-zA-Z0-9_.-]+$")) bashCommands.add(alias);
                        }
                    }
                }
                br.close();
            }
            bashCommandsLoaded = now;
        } catch (Exception e) {
            // silencioso
        }
    }

    /** Devuelve sugerencias de comandos bash que empiezan por prefix. */
    private java.util.List<String> bashSuggestions(String prefix) {
        loadBashCommands();
        java.util.List<String> out = new java.util.ArrayList<>();
        String low = prefix.toLowerCase(Locale.ROOT);
        for (String cmd : bashCommands) {
            if (cmd.toLowerCase(Locale.ROOT).startsWith(low)) {
                out.add(cmd);
                if (out.size() >= 8) break;
            }
        }
        return out;
    }

    /** Maneja sticky keys: doble toque en Ctrl/Alt/Shift los bloquea. */
    private void handleStickyKey(String keyName, boolean[] locked, boolean[] active, View keyView) {
        long now = SystemClock.uptimeMillis();
        if (locked[0]) {
            locked[0] = false;
            active[0] = false;
        } else if (now - lastShift < 400) { // reuso lastShift como timestamp genérico
            locked[0] = true;
            active[0] = true;
        } else {
            active[0] = !active[0];
        }
        lastShift = now;
        render();
    }

    /** Prueba de conexion con la accesibilidad (etapa 1: solo informa). */
    private void checkAccessibility() {
        DevAccessibilityService s = DevAccessibilityService.instance;
        String msg;
        if (s == null) {
            msg = "Accesibilidad apagada. Actívala en Ajustes > Accesibilidad > Termux Dev";
        } else {
            String t = s.readScreen();
            if (t == null) {
                msg = "Accesibilidad activa, pero Termux no está al frente";
            } else {
                msg = "Accesibilidad activa: leí " + t.length() + " caracteres de Termux";
            }
        }
        Toast.makeText(this, msg, Toast.LENGTH_LONG).show();
    }
}
