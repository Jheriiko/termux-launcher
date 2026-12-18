package com.termux.app;
import android.graphics.Typeface;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.TimePickerDialog;
import android.content.DialogInterface;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.provider.Settings;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.CompoundButton;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.TimePicker;
import android.widget.Toast;

/** Pantalla de la autorespuesta: todo se guarda al instante. */
public class AutoReplyActivity extends Activity {

    private float swipeStartX, swipeStartY;

    private File arConfDir() {
        File d = new File(new File(getFilesDir(), "home"), ".termux-dev");
        if (!d.exists()) d.mkdirs();
        return d;
    }

    private String readSmallFile(File f, String def) {
        try {
            if (!f.exists()) return def;
            byte[] b = new byte[(int) Math.min(f.length(), 16384)];
            FileInputStream fis = new FileInputStream(f);
            int n = fis.read(b);
            fis.close();
            return n > 0 ? new String(b, 0, n, "UTF-8") : def;
        } catch (Exception e) {
            return def;
        }
    }

    private void writeSmallFile(File f, String text) {
        try {
            FileOutputStream fos = new FileOutputStream(f);
            fos.write(text.getBytes("UTF-8"));
            fos.close();
        } catch (Exception ignored) {}
    }

    private TextView makeArChip(String label, int color, View.OnClickListener l) {
        TextView tv = new TextView(this);
        tv.setText(label);
        tv.setTextColor(Color.WHITE);
        tv.setTextSize(12f);
        tv.setTypeface(null, Typeface.BOLD);
        tv.setGravity(Gravity.CENTER);
        tv.setPadding(dp(10), dp(7), dp(10), dp(7));
        GradientDrawable g = new GradientDrawable();
        g.setCornerRadius(dp(12));
        g.setColor(color);
        tv.setBackground(g);
        tv.setOnClickListener(l);
        return tv;
    }

    private void injectProCards() {
        if (box == null) return;

        LinearLayout navBar = new LinearLayout(this);
        navBar.setOrientation(LinearLayout.HORIZONTAL);
        navBar.setPadding(0, 0, 0, dp(10));
        LinearLayout.LayoutParams nlp1 = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        nlp1.setMargins(dp(3), 0, dp(3), 0);
        navBar.addView(makeArChip("🏠 Inicio", C_FIELD, new View.OnClickListener() {
            @Override public void onClick(View v) {
                Intent i = new Intent(AutoReplyActivity.this, HomeActivity.class);
                i.addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT);
                startActivity(i);
            }
        }), nlp1);
        LinearLayout.LayoutParams nlp2 = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        nlp2.setMargins(dp(3), 0, dp(3), 0);
        navBar.addView(makeArChip("✦ IA", C_FIELD, new View.OnClickListener() {
            @Override public void onClick(View v) {
                Intent i = new Intent(AutoReplyActivity.this, AiActivity.class);
                i.addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT);
                startActivity(i);
                overridePendingTransition(android.R.anim.slide_in_left, android.R.anim.slide_out_right);
            }
        }), nlp2);
        LinearLayout.LayoutParams nlp3 = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        nlp3.setMargins(dp(3), 0, dp(3), 0);
        navBar.addView(makeArChip("💬 AutoResponder", 0xFF1F9D55, new View.OnClickListener() {
            @Override public void onClick(View v) {}
        }), nlp3);
        box.addView(navBar, 0);

        final File profFile = new File(arConfDir(), "autoreply_profile.conf");
        String curProf = readSmallFile(profFile, "trabajo").trim();

        LinearLayout profCard = card("Perfiles Rápidos y Filtros Pro");
        LinearLayout row1 = new LinearLayout(this);
        row1.setOrientation(LinearLayout.HORIZONTAL);
        String[][] profs = new String[][]{
            {"💼 Trabajo", "trabajo", "Responde de forma amable, profesional y orientada a ventas/servicios."},
            {"🏠 Personal", "personal", "Responde cercano, cordial y natural como amigo."},
            {"⛔ Ocupado", "ocupado", "Indica brevemente que estoy ocupado en este momento y responderé pronto."},
            {"🤖 IA Libre", "ia_libre", "Actúa como asistente inteligente completo y resuelve cualquier duda."}
        };
        for (final String[] pr : profs) {
            boolean sel = curProf.startsWith(pr[1]);
            LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(0, -2, 1f);
            plp.setMargins(dp(2), 0, dp(2), 0);
            row1.addView(makeArChip(pr[0], sel ? 0xFF25D366 : C_FIELD, new View.OnClickListener() {
                @Override public void onClick(View v) {
                    writeSmallFile(profFile, pr[1] + "\n" + pr[2]);
                    Toast.makeText(AutoReplyActivity.this, "Perfil activo: " + pr[0], Toast.LENGTH_SHORT).show();
                    render();
                }
            }), plp);
        }
        profCard.addView(row1);

        TextView desc = new TextView(this);
        desc.setText("Instrucción del perfil: " + readSmallFile(profFile, "trabajo\nModo profesional activo"));
        desc.setTextColor(C_SUB);
        desc.setTextSize(12f);
        desc.setPadding(0, dp(8), 0, 0);
        profCard.addView(desc);

        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(-1, -2);
        clp.setMargins(0, 0, 0, dp(10));
        if (profCard != null && profCard.getParent() instanceof android.view.ViewGroup) {
            ((android.view.ViewGroup) profCard.getParent()).removeView(profCard);
        }
        android.view.View profTarget = (profCard.getParent() == box)
                ? profCard
                : (profCard.getParent() instanceof android.view.View && ((android.view.View) profCard.getParent()).getParent() == box)
                    ? (android.view.View) profCard.getParent()
                    : null;
        if (profTarget != null) {
            box.removeView(profTarget);
            box.addView(profTarget, Math.min(1, box.getChildCount()), clp);
        } else if (profCard.getParent() == null) {
            box.addView(profCard, Math.min(1, box.getChildCount()), clp);
        }

        // Tarjeta Telegram: 2 métodos de respuesta (Notificaciones / Userbot / Híbrido)
        final File tgCfgFile = new File("/data/data/com.termux/files/home/.termux-dev/telegram_userbot.json");
        final File tgStatusFile = new File("/data/data/com.termux/files/home/.termux-dev/tg_userbot.status");
        String tgCurMode = "hybrid";
        try {
            if (tgCfgFile.exists()) {
                org.json.JSONObject jo = new org.json.JSONObject(readSmallFile(tgCfgFile, "{}"));
                tgCurMode = jo.optString("mode", "hybrid").trim().toLowerCase();
            }
        } catch (Exception ignored) {}
        String tgSt = readSmallFile(tgStatusFile, "DETENIDO").trim();

        LinearLayout tgCard = card("Telegram: 2 métodos de respuesta");
        TextView tgInfo = new TextView(this);
        tgInfo.setText("Estado Userbot: " + tgSt + "\nModo activo: " + tgCurMode);
        tgInfo.setTextColor(C_SUB);
        tgInfo.setTextSize(12f);
        tgInfo.setPadding(0, 0, 0, dp(8));
        tgCard.addView(tgInfo);

        LinearLayout tgModes = new LinearLayout(this);
        tgModes.setOrientation(LinearLayout.HORIZONTAL);
        String[][] tgOpts = new String[][]{
            {"🔔 Notif.", "notifications"},
            {"🤖 Userbot", "userbot"},
            {"⚡ Híbrido", "hybrid"}
        };
        for (final String[] opt : tgOpts) {
            boolean active = opt[1].equals(tgCurMode);
            LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0, -2, 1f);
            tlp.setMargins(dp(2), 0, dp(2), 0);
            tgModes.addView(makeArChip(opt[0], active ? 0xFF0088CC : C_FIELD, new View.OnClickListener() {
                @Override public void onClick(View v) {
                    try {
                        org.json.JSONObject jo = tgCfgFile.exists()
                                ? new org.json.JSONObject(readSmallFile(tgCfgFile, "{}"))
                                : new org.json.JSONObject();
                        jo.put("mode", opt[1]);
                        writeSmallFile(tgCfgFile, jo.toString(2));
                        Toast.makeText(AutoReplyActivity.this, "Telegram modo: " + opt[1], Toast.LENGTH_SHORT).show();
                        render();
                    } catch (Exception e) {
                        Toast.makeText(AutoReplyActivity.this, "Error guardando modo: " + e.getMessage(), Toast.LENGTH_SHORT).show();
                    }
                }
            }), tlp);
        }
        tgCard.addView(tgModes);

        LinearLayout tgBtns = new LinearLayout(this);
        tgBtns.setOrientation(LinearLayout.HORIZONTAL);
        tgBtns.setPadding(0, dp(8), 0, 0);
        LinearLayout.LayoutParams blp1 = new LinearLayout.LayoutParams(0, -2, 1f);
        blp1.setMargins(dp(2), 0, dp(2), 0);
        tgBtns.addView(makeArChip("▶ Iniciar Userbot", 0xFF1F9D55, new View.OnClickListener() {
            @Override public void onClick(View v) {
                runTgCtl("start");
            }
        }), blp1);
        LinearLayout.LayoutParams blp2 = new LinearLayout.LayoutParams(0, -2, 1f);
        blp2.setMargins(dp(2), 0, dp(2), 0);
        tgBtns.addView(makeArChip("⏹ Detener Userbot", 0xFFB00020, new View.OnClickListener() {
            @Override public void onClick(View v) {
                runTgCtl("stop");
            }
        }), blp2);
        tgCard.addView(tgBtns);

        LinearLayout.LayoutParams tgClp = new LinearLayout.LayoutParams(-1, -2);
        tgClp.setMargins(0, 0, 0, dp(10));
        android.view.View tgTarget = (tgCard.getParent() == box)
                ? tgCard
                : (tgCard.getParent() instanceof android.view.View && ((android.view.View) tgCard.getParent()).getParent() == box)
                    ? (android.view.View) tgCard.getParent()
                    : null;
        if (tgTarget != null) {
            box.removeView(tgTarget);
            box.addView(tgTarget, Math.min(2, box.getChildCount()), tgClp);
        } else if (tgCard.getParent() == null) {
            box.addView(tgCard, Math.min(2, box.getChildCount()), tgClp);
        }

        LinearLayout logCard = card("Registro en Vivo de Autorespuestas");
        final File logFile = new File(arConfDir(), "autoreply.log");
        String logs = readSmallFile(logFile, "Aún no hay respuestas registradas en autoreply.log");
        if (logs.length() > 1400) logs = logs.substring(logs.length() - 1400);
        TextView logTv = new TextView(this);
        logTv.setText(logs);
        logTv.setTextColor(C_TEXT);
        logTv.setTextSize(11.5f);
        logCard.addView(logTv);

        LinearLayout logBtns = new LinearLayout(this);
        logBtns.setOrientation(LinearLayout.HORIZONTAL);
        logBtns.setPadding(0, dp(8), 0, 0);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(0, -2, 1f);
        blp.setMargins(dp(3), 0, dp(3), 0);
        logBtns.addView(makeArChip("🔄 Actualizar", C_FIELD, new View.OnClickListener() {
            @Override public void onClick(View v) { render(); }
        }), blp);
        logBtns.addView(makeArChip("🧹 Limpiar registro", 0xFF8B2635, new View.OnClickListener() {
            @Override public void onClick(View v) {
                writeSmallFile(logFile, "");
                render();
            }
        }), blp);
        logCard.addView(logBtns);
        if (logCard.getParent() == null) {
            box.addView(logCard, clp);
        }
    }

    @Override
    public boolean dispatchTouchEvent(android.view.MotionEvent ev) {
        if (ev.getActionMasked() == android.view.MotionEvent.ACTION_DOWN) {
            swipeStartX = ev.getX();
            swipeStartY = ev.getY();
        } else if (ev.getActionMasked() == android.view.MotionEvent.ACTION_UP) {
            float dx = ev.getX() - swipeStartX;
            float dy = ev.getY() - swipeStartY;
            float minSwipe = 75f * getResources().getDisplayMetrics().density;
            if (Math.abs(dx) > minSwipe && Math.abs(dx) > Math.abs(dy) * 1.6f) {
                if (dx > 0) {
                    Intent i = new Intent(this, AiActivity.class);
                    i.addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT);
                    startActivity(i);
                    overridePendingTransition(android.R.anim.slide_in_left, android.R.anim.slide_out_right);
                } else {
                    Intent i = new Intent(this, HomeActivity.class);
                    i.addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT);
                    startActivity(i);
                }
                return true;
            }
        }
        return super.dispatchTouchEvent(ev);
    }




    private static final int C_BG = 0xFF0F1419;
    private static final int C_CARD = 0xFF1A222B;
    private static final int C_FIELD = 0xFF263340;
    private static final int C_TEXT = 0xFFE8EEF4;
    private static final int C_SUB = 0xFF9AA8B6;
    private static final int C_OK = 0xFF25D366;
    private static final int C_WARN = 0xFFFF6B5E;

    private AutoReplyService.Cfg c;
    private LinearLayout box;
    private ScrollView scroll;

    private interface Setter {
        void set(String v);
    }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        scroll = new ScrollView(this);
        scroll.setBackgroundColor(C_BG);
        scroll.setFillViewport(true);
        box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(14), dp(28), dp(14), dp(40));
        scroll.addView(box, new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        setContentView(scroll);
    }

    @Override
    protected void onResume() {
        super.onResume();
        render();
    }

    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density + 0.5f);
    }

    private boolean listenerEnabled() {
        try {
            String s = Settings.Secure.getString(getContentResolver(), "enabled_notification_listeners");
            return s != null && s.contains(getPackageName());
        } catch (Exception e) {
            return false;
        }
    }

    // ---------------------------------------------------------------- UI helpers
    private LinearLayout card(String title) {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setPadding(dp(14), dp(12), dp(14), dp(14));
        GradientDrawable g = new GradientDrawable();
        g.setColor(C_CARD);
        g.setCornerRadius(dp(14));
        l.setBackground(g);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(12);
        box.addView(l, lp);
        if (title != null) {
            TextView t = text(title, 16, C_TEXT, true);
            l.addView(t);
        }
        return l;
    }

    private TextView text(String s, int size, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(size);
        t.setTextColor(color);
        if (bold) t.setTypeface(t.getTypeface(), android.graphics.Typeface.BOLD);
        t.setPadding(0, dp(3), 0, dp(3));
        return t;
    }

    private Button button(String s, View.OnClickListener l) {
        Button bt = new Button(this);
        bt.setText(s);
        bt.setAllCaps(false);
        bt.setTextColor(C_TEXT);
        bt.setTextSize(13);
        GradientDrawable g = new GradientDrawable();
        g.setColor(C_FIELD);
        g.setCornerRadius(dp(10));
        bt.setBackground(g);
        bt.setOnClickListener(l);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(42));
        lp.topMargin = dp(6);
        lp.rightMargin = dp(6);
        bt.setLayoutParams(lp);
        return bt;
    }

    private EditText edit(String value, String hint, boolean multi, int inputType, final Setter s) {
        EditText e = new EditText(this);
        e.setText(value);
        e.setHint(hint);
        e.setHintTextColor(C_SUB);
        e.setTextColor(C_TEXT);
        e.setTextSize(14);
        e.setPadding(dp(10), dp(8), dp(10), dp(8));
        GradientDrawable g = new GradientDrawable();
        g.setColor(C_FIELD);
        g.setCornerRadius(dp(10));
        e.setBackground(g);
        if (multi) {
            e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
            e.setMinLines(3);
            e.setGravity(Gravity.TOP | Gravity.START);
        } else {
            e.setInputType(inputType);
        }
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(6);
        e.setLayoutParams(lp);
        if (s != null) {
            e.addTextChangedListener(new TextWatcher() {
                @Override
                public void beforeTextChanged(CharSequence a, int b, int c2, int d) {
                }

                @Override
                public void onTextChanged(CharSequence a, int b, int c2, int d) {
                }

                @Override
                public void afterTextChanged(Editable ed) {
                    s.set(ed.toString());
                    AutoReplyService.save(c);
                }
            });
        }
        return e;
    }

    private int toInt(String v, int def) {
        try {
            return Integer.parseInt(v.trim());
        } catch (Exception e) {
            return def;
        }
    }

    private String hhmm(int m) {
        return String.format(java.util.Locale.US, "%02d:%02d", m / 60, m % 60);
    }

    // ---------------------------------------------------------------- Pantalla
    private void render() {
        c = AutoReplyService.load();
        box.removeAllViews();

        box.addView(text("\uD83D\uDCAC  Autorespuesta", 24, C_TEXT, true));
        box.addView(text("Contesta solo los mensajes que te llegan por notificación, como WhatsAuto.", 13, C_SUB, false));

        // ---- Estado
        LinearLayout st = card(null);
        Switch sw = new Switch(this);
        sw.setText("Autorespuesta activada");
        sw.setTextColor(C_TEXT);
        sw.setTextSize(16);
        sw.setChecked(c.enabled);
        sw.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(CompoundButton v, boolean on) {
                c.enabled = on;
                AutoReplyService.save(c);
                AutoReplyService.rescheduleSweep();
                if (on && AutoReplyService.connected) {
                    AutoReplyService.barrer();
                }
            }
        });
        st.addView(sw);
        boolean perm = listenerEnabled();
        if (perm) {
            st.addView(text("\u2705 Acceso a notificaciones concedido" + (AutoReplyService.connected ? " · servicio conectado" : " · esperando conexión"), 13, C_OK, false));
        } else {
            st.addView(text("\u26A0 Falta el acceso a notificaciones. Sin él no puedo ver ni contestar mensajes.", 13, C_WARN, false));
        }
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.addView(button(perm ? "Ajustes de acceso" : "Dar permiso", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                try {
                    startActivity(new Intent("android.settings.ACTION_NOTIFICATION_LISTENER_SETTINGS"));
                } catch (Exception e) {
                    Toast.makeText(AutoReplyActivity.this, "No pude abrir los ajustes", Toast.LENGTH_SHORT).show();
                }
            }
        }));
        row.addView(button("Ahorro de batería", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                try {
                    startActivity(new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS));
                } catch (Exception e) {
                    Toast.makeText(AutoReplyActivity.this, "No pude abrir los ajustes", Toast.LENGTH_SHORT).show();
                }
            }
        }));
        st.addView(row);
        if (!perm) {
            st.addView(text("Si Android dice \"ajuste restringido\": Ajustes > Apps > Termux > menú ⋮ > Permitir ajustes restringidos, y vuelve a intentarlo.", 12, C_SUB, false));
        }

        // ---- Mensaje predeterminado
        LinearLayout md = card("Mensaje predeterminado");
        md.addView(text("Se envía cuando ninguna regla coincide. Variables: {nombre} {hora} {fecha} {dia} {mensaje}", 12, C_SUB, false));
        md.addView(edit(c.defaultReply, "Ej: Hola {nombre}, te respondo más tarde", true, 0, new Setter() {
            @Override
            public void set(String v) {
                c.defaultReply = v;
            }
        }));

        // ---- Respuesta con IA
        LinearLayout ai = card("Responder con la IA de Termux");
        Switch aiSw = new Switch(this);
        aiSw.setText("Contestar con IA");
        aiSw.setTextColor(C_TEXT);
        aiSw.setChecked(c.aiMode);
        aiSw.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(CompoundButton v, boolean on) {
                c.aiMode = on;
                AutoReplyService.save(c);
            }
        });
        ai.addView(aiSw);
        ai.addView(text("Usa la clave y el modelo de: tdev ia. Solo escribe texto, no ejecuta comandos. Las reglas de palabra clave tienen prioridad; si la IA falla se envía el mensaje predeterminado.", 12, C_SUB, false));
        ai.addView(text("Instrucciones para la IA:", 12, C_SUB, false));
        ai.addView(edit(c.aiPrompt, "Cómo debe contestar", true, 0, new Setter() {
            @Override
            public void set(String v) {
                c.aiPrompt = v;
            }
        }));
        ai.addView(button("Restaurar instrucciones", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                c.aiPrompt = AutoReplyService.DEFAULT_AI_PROMPT;
                AutoReplyService.save(c);
                render();
            }
        }));

        // ---- Apps
        LinearLayout ap = card("Apps que contesto");
        for (int i = 0; i < AutoReplyService.APPS.length; i++) {
            final String pkg = AutoReplyService.APPS[i][0];
            CheckBox cb = new CheckBox(this);
            cb.setText(AutoReplyService.APPS[i][1]);
            cb.setTextColor(C_TEXT);
            cb.setChecked(c.apps.contains(pkg));
            cb.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
                @Override
                public void onCheckedChanged(CompoundButton v, boolean on) {
                    if (on) c.apps.add(pkg);
                    else c.apps.remove(pkg);
                    AutoReplyService.save(c);
                }
            });
            ap.addView(cb);
        }

        // ---- Horario
        LinearLayout hr = card("Horario");
        RadioGroup rg = new RadioGroup(this);
        String[] modes = {"Siempre", "Solo dentro de este horario", "Solo fuera de este horario"};
        for (int i = 0; i < modes.length; i++) {
            RadioButton rb = new RadioButton(this);
            rb.setText(modes[i]);
            rb.setTextColor(C_TEXT);
            rb.setId(1000 + i);
            rg.addView(rb);
        }
        rg.check(1000 + c.scheduleMode);
        rg.setOnCheckedChangeListener(new RadioGroup.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(RadioGroup g, int id) {
                c.scheduleMode = id - 1000;
                AutoReplyService.save(c);
            }
        });
        hr.addView(rg);
        LinearLayout tr = new LinearLayout(this);
        tr.setOrientation(LinearLayout.HORIZONTAL);
        final Button bFrom = button("Desde " + hhmm(c.fromMin), null);
        final Button bTo = button("Hasta " + hhmm(c.toMin), null);
        bFrom.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                new TimePickerDialog(AutoReplyActivity.this, new TimePickerDialog.OnTimeSetListener() {
                    @Override
                    public void onTimeSet(TimePicker p, int h, int m) {
                        c.fromMin = h * 60 + m;
                        AutoReplyService.save(c);
                        bFrom.setText("Desde " + hhmm(c.fromMin));
                    }
                }, c.fromMin / 60, c.fromMin % 60, true).show();
            }
        });
        bTo.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                new TimePickerDialog(AutoReplyActivity.this, new TimePickerDialog.OnTimeSetListener() {
                    @Override
                    public void onTimeSet(TimePicker p, int h, int m) {
                        c.toMin = h * 60 + m;
                        AutoReplyService.save(c);
                        bTo.setText("Hasta " + hhmm(c.toMin));
                    }
                }, c.toMin / 60, c.toMin % 60, true).show();
            }
        });
        tr.addView(bFrom);
        tr.addView(bTo);
        hr.addView(tr);
        LinearLayout dr = new LinearLayout(this);
        dr.setOrientation(LinearLayout.HORIZONTAL);
        String[] dn = {"L", "M", "X", "J", "V", "S", "D"};
        final int[] idx = {1, 2, 3, 4, 5, 6, 0};
        for (int i = 0; i < 7; i++) {
            final int di = idx[i];
            final TextView d = text(dn[i], 14, C_TEXT, true);
            d.setGravity(Gravity.CENTER);
            d.setPadding(0, dp(10), 0, dp(10));
            paintDay(d, c.days[di]);
            d.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    c.days[di] = !c.days[di];
                    AutoReplyService.save(c);
                    paintDay(d, c.days[di]);
                }
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            lp.leftMargin = dp(2);
            lp.rightMargin = dp(2);
            lp.topMargin = dp(8);
            dr.addView(d, lp);
        }
        hr.addView(dr);

        // ---- Barrido de pendientes
        LinearLayout swp = card("Barrido de pendientes");
        final int pendCount = AutoReplyService.contarPendientes();
        String pendTxt = !AutoReplyService.connected
                ? "Servicio desconectado (no puedo contar pendientes aún)"
                : (pendCount == 0
                    ? "✅ Sin notificaciones pendientes"
                    : "📬 Pendientes sin responder: " + pendCount);
        swp.addView(text(pendTxt, 13, pendCount > 0 ? C_WARN : C_OK, true));
        Switch swSweep = new Switch(this);
        swSweep.setText("Barrido automático");
        swSweep.setTextColor(C_TEXT);
        swSweep.setChecked(c.sweepEnabled);
        swSweep.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(CompoundButton v, boolean on) {
                c.sweepEnabled = on;
                AutoReplyService.save(c);
                AutoReplyService.rescheduleSweep();
            }
        });
        swp.addView(swSweep);
        swp.addView(text("Intervalo de barrido automático (segundos, mínimo 15)", 12, C_SUB, false));
        swp.addView(edit(String.valueOf(c.sweepIntervalSec), "60", false, InputType.TYPE_CLASS_NUMBER, new Setter() {
            @Override
            public void set(String v) {
                int s = toInt(v, 60);
                c.sweepIntervalSec = s < 15 ? 15 : s;
                AutoReplyService.rescheduleSweep();
            }
        }));
        LinearLayout swpRow = new LinearLayout(this);
        swpRow.setOrientation(LinearLayout.HORIZONTAL);
        swpRow.addView(button("🔄 Barrer pendientes ahora", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                String msg = AutoReplyService.barrer();
                Toast.makeText(AutoReplyActivity.this, msg, Toast.LENGTH_LONG).show();
                box.postDelayed(new Runnable() {
                    @Override
                    public void run() {
                        render();
                    }
                }, 1500);
            }
        }));
        swp.addView(swpRow);

        // ---- Opciones
        LinearLayout op = card("Opciones");
        CheckBox cg = new CheckBox(this);
        cg.setText("Ignorar grupos");
        cg.setTextColor(C_TEXT);
        cg.setChecked(c.ignoreGroups);
        cg.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(CompoundButton v, boolean on) {
                c.ignoreGroups = on;
                AutoReplyService.save(c);
            }
        });
        op.addView(cg);
        op.addView(text("Esperar entre respuestas al mismo contacto (minutos, 0 = sin espera)", 12, C_SUB, false));
        op.addView(edit(String.valueOf(c.cooldownMin), "60", false, InputType.TYPE_CLASS_NUMBER, new Setter() {
            @Override
            public void set(String v) {
                c.cooldownMin = toInt(v, 0);
            }
        }));
        op.addView(text("Máximo de respuestas por contacto al día (0 = sin límite)", 12, C_SUB, false));
        op.addView(edit(String.valueOf(c.maxPerDay), "3", false, InputType.TYPE_CLASS_NUMBER, new Setter() {
            @Override
            public void set(String v) {
                c.maxPerDay = toInt(v, 0);
            }
        }));
        op.addView(text("Retraso antes de contestar (segundos)", 12, C_SUB, false));
        op.addView(edit(String.valueOf(c.delaySec), "3", false, InputType.TYPE_CLASS_NUMBER, new Setter() {
            @Override
            public void set(String v) {
                c.delaySec = toInt(v, 0);
            }
        }));

        // ---- Contactos
        LinearLayout ct = card("Contactos");
        RadioGroup cr = new RadioGroup(this);
        String[] cm = {"Contestar a todos", "Solo a los de la lista", "A todos menos los de la lista"};
        for (int i = 0; i < cm.length; i++) {
            RadioButton rb = new RadioButton(this);
            rb.setText(cm[i]);
            rb.setTextColor(C_TEXT);
            rb.setId(2000 + i);
            cr.addView(rb);
        }
        cr.check(2000 + c.contactMode);
        cr.setOnCheckedChangeListener(new RadioGroup.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(RadioGroup g, int id) {
                c.contactMode = id - 2000;
                AutoReplyService.save(c);
            }
        });
        ct.addView(cr);
        ct.addView(text("Un nombre por línea, tal como sale en la notificación.", 12, C_SUB, false));
        StringBuilder cs = new StringBuilder();
        for (String s : c.contacts) cs.append(s).append("\n");
        ct.addView(edit(cs.toString().trim(), "Mamá\nJuan Pérez", true, 0, new Setter() {
            @Override
            public void set(String v) {
                c.contacts.clear();
                for (String line : v.split("\n")) {
                    if (line.trim().length() > 0) c.contacts.add(line.trim());
                }
            }
        }));

        // ---- Reglas
        LinearLayout rl = card("Respuestas por palabra clave");
        rl.addView(text("La primera regla que coincida gana. Si ninguna coincide, se usa el mensaje predeterminado.", 12, C_SUB, false));
        final String[] tn = {"contiene", "es exactamente", "empieza con", "regex"};
        for (int i = 0; i < c.rules.size(); i++) {
            final int ri = i;
            final AutoReplyService.Rule r = c.rules.get(i);
            LinearLayout item = new LinearLayout(this);
            item.setOrientation(LinearLayout.VERTICAL);
            item.setPadding(dp(10), dp(8), dp(10), dp(8));
            GradientDrawable g = new GradientDrawable();
            g.setColor(C_FIELD);
            g.setCornerRadius(dp(10));
            item.setBackground(g);
            LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            ilp.topMargin = dp(8);
            item.setLayoutParams(ilp);
            item.addView(text("Si " + tn[Math.max(0, Math.min(3, r.type))] + " «" + r.pattern + "»", 14, r.on ? C_TEXT : C_SUB, true));
            item.addView(text("→ " + r.reply, 13, C_SUB, false));
            item.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    editRule(ri);
                }
            });
            rl.addView(item);
        }
        rl.addView(button("+ Agregar regla", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                c.rules.add(new AutoReplyService.Rule());
                AutoReplyService.save(c);
                editRule(c.rules.size() - 1);
            }
        }));

        // ---- Registro
        LinearLayout lg = card("Registro de respuestas");
        String log = AutoReplyService.tailLog(15);
        lg.addView(text(log.length() == 0 ? "Aún no hay respuestas." : log, 11, C_SUB, false));
        LinearLayout lr = new LinearLayout(this);
        lr.setOrientation(LinearLayout.HORIZONTAL);
        lr.addView(button("Actualizar", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                render();
            }
        }));
        lr.addView(button("Borrar registro", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                AutoReplyService.clearLog();
                render();
            }
        }));
        lg.addView(lr);
        lg.addView(text("Archivo de configuración: ~/.termux-dev/autoresponder.json", 11, C_SUB, false));
    
        injectProCards();
    }

    private void paintDay(TextView d, boolean on) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(on ? C_OK : C_FIELD);
        g.setCornerRadius(dp(8));
        d.setBackground(g);
        d.setTextColor(on ? Color.BLACK : C_SUB);
    }

    private void editRule(final int index) {
        if (index < 0 || index >= c.rules.size()) return;
        final AutoReplyService.Rule r = c.rules.get(index);
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setPadding(dp(18), dp(10), dp(18), dp(4));

        final CheckBox on = new CheckBox(this);
        on.setText("Regla activa");
        on.setChecked(r.on);
        l.addView(on);

        final Spinner sp = new Spinner(this);
        sp.setAdapter(new ArrayAdapter<String>(this, android.R.layout.simple_spinner_dropdown_item,
                new String[]{"contiene", "es exactamente", "empieza con", "regex"}));
        sp.setSelection(Math.max(0, Math.min(3, r.type)));
        l.addView(sp);

        final EditText pat = edit(r.pattern, "Palabra o frase (ej: precio)", false, InputType.TYPE_CLASS_TEXT, null);
        l.addView(pat);
        final EditText rep = edit(r.reply, "Respuesta (puedes usar {nombre} {hora}...)", true, 0, null);
        l.addView(rep);

        new AlertDialog.Builder(this)
                .setTitle("Regla")
                .setView(l)
                .setPositiveButton("Guardar", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int w) {
                        r.on = on.isChecked();
                        r.type = sp.getSelectedItemPosition();
                        r.pattern = pat.getText().toString().trim();
                        r.reply = rep.getText().toString();
                        AutoReplyService.save(c);
                        render();
                    }
                })
                .setNeutralButton("Eliminar", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int w) {
                        c.rules.remove(index);
                        AutoReplyService.save(c);
                        render();
                    }
                })
                .setNegativeButton("Cancelar", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int w) {
                        AutoReplyService.Rule rr = c.rules.get(index);
                        if (rr.pattern.length() == 0 && rr.reply.length() == 0) {
                            c.rules.remove(index);
                            AutoReplyService.save(c);
                        }
                        render();
                    }
                })
                .show();
    }

    private void runTgCtl(final String cmd) {
        new Thread(new Runnable() {
            @Override public void run() {
                String msg;
                try {
                    ProcessBuilder pb = new ProcessBuilder(
                        "/data/data/com.termux/files/usr/bin/bash",
                        "/data/data/com.termux/files/home/.local/bin/tg-userbot-ctl",
                        cmd
                    );
                    java.util.Map<String, String> env = pb.environment();
                    env.put("HOME", "/data/data/com.termux/files/home");
                    env.put("PREFIX", "/data/data/com.termux/files/usr");
                    env.put("PATH", "/data/data/com.termux/files/usr/bin:/system/bin:/system/xbin");
                    env.put("LD_LIBRARY_PATH", "/data/data/com.termux/files/usr/lib");
                    pb.redirectErrorStream(true);
                    Process p = pb.start();
                    java.io.BufferedReader br = new java.io.BufferedReader(new java.io.InputStreamReader(p.getInputStream(), "UTF-8"));
                    StringBuilder sb = new StringBuilder();
                    String ln;
                    while ((ln = br.readLine()) != null) {
                        if (sb.length() > 0) sb.append(" ");
                        sb.append(ln.trim());
                    }
                    br.close();
                    p.waitFor();
                    msg = sb.length() > 0 ? sb.toString() : ("Listo: " + cmd);
                } catch (Exception e) {
                    msg = "Error Userbot: " + e.getMessage();
                }
                final String outMsg = msg;
                runOnUiThread(new Runnable() {
                    @Override public void run() {
                        Toast.makeText(AutoReplyActivity.this, outMsg, Toast.LENGTH_SHORT).show();
                        render();
                    }
                });
            }
        }).start();
    }
}
