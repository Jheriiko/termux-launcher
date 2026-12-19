package com.termux.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.TimePickerDialog;
import android.content.DialogInterface;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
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

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStreamReader;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** Pantalla de la autorespuesta: panel AutoResponder 100% basado en Bot Multi-Cuenta. */
public class AutoReplyActivity extends Activity {

    private static final String TERMUX_HOME = "/data/data/com.termux/files/home";
    private static final String TERMUX_PREFIX = "/data/data/com.termux/files/usr";
    private static final String DEV_DIR = TERMUX_HOME + "/.termux-dev";

    private static final int C_BG = 0xFF0F1419;
    private static final int C_CARD = 0xFF1A222B;
    private static final int C_FIELD = 0xFF263340;
    private static final int C_TEXT = 0xFFE8EEF4;
    private static final int C_SUB = 0xFF9AA8B6;
    private static final int C_OK = 0xFF25D366;
    private static final int C_WARN = 0xFFFF6B5E;

    private float swipeStartX, swipeStartY;
    private AutoReplyService.Cfg c;
    private LinearLayout box;
    private ScrollView scroll;

    private interface Setter {
        void set(String v);
    }

    private File arConfDir() {
        File d = new File(DEV_DIR);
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
            File parent = f.getParentFile();
            if (parent != null && !parent.exists()) parent.mkdirs();
            FileOutputStream fos = new FileOutputStream(f);
            fos.write(text.getBytes("UTF-8"));
            fos.close();
        } catch (Exception ignored) {
        }
    }

    private void writeSecretFile(File f, String text) {
        try {
            File parent = f.getParentFile();
            if (parent != null && !parent.exists()) parent.mkdirs();
            FileOutputStream fos = new FileOutputStream(f);
            fos.write(text.getBytes("UTF-8"));
            fos.close();
            f.setReadable(false, false);
            f.setReadable(true, true);
            f.setWritable(false, false);
            f.setWritable(true, true);
            f.setExecutable(false, false);
        } catch (Exception ignored) {
        }
    }

    private org.json.JSONObject readJsonFile(File f) {
        try {
            if (!f.exists()) return new org.json.JSONObject();
            String raw = readSmallFile(f, "{}").trim();
            if (raw.length() == 0) return new org.json.JSONObject();
            return new org.json.JSONObject(raw);
        } catch (Exception e) {
            return new org.json.JSONObject();
        }
    }

    private void saveJsonField(File f, String key, String value) {
        try {
            org.json.JSONObject jo = readJsonFile(f);
            jo.put(key, value);
            writeSecretFile(f, jo.toString(2));
        } catch (Exception ignored) {
        }
    }

    private void runShellCtl(final String scriptPath, final String... args) {
        new Thread(new Runnable() {
            @Override
            public void run() {
                String msg;
                try {
                    String resolvedScript = scriptPath;
                    if (resolvedScript.startsWith("~/")) {
                        resolvedScript = TERMUX_HOME + resolvedScript.substring(1);
                    }
                    List<String> cmd = new ArrayList<String>();
                    cmd.add(TERMUX_PREFIX + "/bin/bash");
                    cmd.add(resolvedScript);
                    if (args != null) {
                        for (String a : args) {
                            if (a != null) cmd.add(a);
                        }
                    }
                    ProcessBuilder pb = new ProcessBuilder(cmd);
                    Map<String, String> env = pb.environment();
                    env.put("HOME", TERMUX_HOME);
                    env.put("PREFIX", TERMUX_PREFIX);
                    env.put("PATH", TERMUX_PREFIX + "/bin:/system/bin:/system/xbin");
                    env.put("LD_LIBRARY_PATH", TERMUX_PREFIX + "/lib");
                    pb.redirectErrorStream(true);
                    Process p = pb.start();
                    BufferedReader br = new BufferedReader(new InputStreamReader(p.getInputStream(), "UTF-8"));
                    StringBuilder sb = new StringBuilder();
                    String ln;
                    while ((ln = br.readLine()) != null) {
                        if (sb.length() > 0) sb.append(" ");
                        sb.append(ln.trim());
                    }
                    br.close();
                    p.waitFor();
                    String fallback = (args != null && args.length > 0) ? args[0] : scriptPath;
                    msg = sb.length() > 0 ? sb.toString() : ("Listo: " + fallback);
                } catch (Exception e) {
                    msg = "Error ejecutando control: " + e.getMessage();
                }
                final String outMsg = msg;
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        Toast.makeText(AutoReplyActivity.this, outMsg, Toast.LENGTH_LONG).show();
                        render();
                    }
                });
            }
        }).start();
    }

    private void runTgCtl(final String cmd) {
        runShellCtl(TERMUX_HOME + "/.local/bin/tg-userbot-ctl", cmd);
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

    private void showTgLoginDialog(final int slot) {
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setPadding(dp(18), dp(10), dp(18), dp(4));

        layout.addView(text("Ingresa el número de teléfono con código de país (ej. +573001234567):", 12, C_SUB, false));
        final EditText phoneInput = edit("", "+573001234567", false, InputType.TYPE_CLASS_PHONE, null);
        layout.addView(phoneInput);

        new AlertDialog.Builder(this)
                .setTitle("Telegram C" + slot + " — Paso 1: Teléfono")
                .setView(layout)
                .setPositiveButton("Enviar código", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int w) {
                        final String phone = phoneInput.getText().toString().trim();
                        if (phone.length() == 0) {
                            Toast.makeText(AutoReplyActivity.this, "Ingresa un número válido", Toast.LENGTH_SHORT).show();
                            return;
                        }
                        runShellCtl(TERMUX_HOME + "/.local/bin/tg-account-ctl", "send-code", String.valueOf(slot), phone);
                        showTgVerifyDialog(slot);
                    }
                })
                .setNegativeButton("Cancelar", null)
                .show();
    }

    private void showTgVerifyDialog(final int slot) {
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setPadding(dp(18), dp(10), dp(18), dp(4));

        layout.addView(text("Código de verificación de Telegram:", 12, C_SUB, false));
        final EditText codeInput = edit("", "12345", false, InputType.TYPE_CLASS_NUMBER, null);
        layout.addView(codeInput);

        layout.addView(text("Contraseña 2FA (opcional, si tu cuenta la usa):", 12, C_SUB, false));
        final EditText twoFaInput = edit("", "Contraseña 2FA", false, InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD, null);
        layout.addView(twoFaInput);

        new AlertDialog.Builder(this)
                .setTitle("Telegram C" + slot + " — Paso 2: Confirmar")
                .setView(layout)
                .setPositiveButton("Confirmar", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int w) {
                        final String code = codeInput.getText().toString().trim();
                        final String twoFa = twoFaInput.getText().toString();
                        if (code.length() == 0) {
                            Toast.makeText(AutoReplyActivity.this, "Ingresa el código de Telegram", Toast.LENGTH_SHORT).show();
                            return;
                        }
                        if (twoFa != null && twoFa.length() > 0) {
                            runShellCtl(TERMUX_HOME + "/.local/bin/tg-account-ctl", "verify", String.valueOf(slot), code, twoFa);
                        } else {
                            runShellCtl(TERMUX_HOME + "/.local/bin/tg-account-ctl", "verify", String.valueOf(slot), code);
                        }
                    }
                })
                .setNegativeButton("Cancelar", null)
                .show();
    }

    private String selectedPromptChannel = "tg1"; private int readCfQuotaToday() { try { File f = new File(arConfDir(), "cf_quota_today.json"); org.json.JSONObject jo = readJsonFile(f); String today = new java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(new java.util.Date()); if (today.equals(jo.optString("day", ""))) { return jo.optInt("count", 0); } } catch (Exception ignored) {} return 0; } private int countTgSessions() { String[] sessNames = new String[]{"tg_userbot.session", "tg_cuenta2.session", "tg_cuenta3.session"}; int n = 0; for (int i = 0; i < sessNames.length; i++) { if (new File(arConfDir(), sessNames[i]).exists()) n++; } return n; } private void runUpdateLauncherApk() { Toast.makeText(AutoReplyActivity.this, "Buscando ultima compilacion en verde...", Toast.LENGTH_SHORT).show(); new Thread(new Runnable() { @Override public void run() { String msg; try { String script = "set -e; OUT=\"/sdcard/Pictures/Screenshots/termux-launcher-latest.apk\"; TMP=\"$HOME/.cache/tl-update\"; rm -rf \"$TMP\"; mkdir -p \"$TMP\" /sdcard/Pictures/Screenshots; RID=$(gh run list -R Jheriiko/termux-launcher -s success -L 1 --json databaseId -q '.[0].databaseId'); if [ -z \"$RID\" ] || [ \"$RID\" = \"null\" ]; then echo \"No hay ejecuciones en verde\"; exit 1; fi; gh run download \"$RID\" -R Jheriiko/termux-launcher -D \"$TMP\"; APK=$(find \"$TMP\" -name \"*.apk\" | head -n 1); if [ -z \"$APK\" ]; then echo \"APK no encontrado en run $RID\"; exit 1; fi; cp \"$APK\" \"$OUT\"; termux-open \"$OUT\" >/dev/null 2>&1 || true; echo \"APK listo (run #$RID): $OUT\""; List<String> cmd = new ArrayList<String>(); cmd.add(TERMUX_PREFIX + "/bin/bash"); cmd.add("-lc"); cmd.add(script); ProcessBuilder pb = new ProcessBuilder(cmd); Map<String, String> env = pb.environment(); env.put("HOME", TERMUX_HOME); env.put("PREFIX", TERMUX_PREFIX); env.put("PATH", TERMUX_PREFIX + "/bin:/system/bin:/system/xbin"); env.put("LD_LIBRARY_PATH", TERMUX_PREFIX + "/lib"); pb.redirectErrorStream(true); Process p = pb.start(); BufferedReader br = new BufferedReader(new InputStreamReader(p.getInputStream(), "UTF-8")); StringBuilder sb = new StringBuilder(); String ln; while ((ln = br.readLine()) != null) { if (sb.length() > 0) sb.append(" "); sb.append(ln.trim()); } br.close(); p.waitFor(); msg = sb.length() > 0 ? sb.toString() : "Actualizacion finalizada"; } catch (Exception e) { msg = "Error al actualizar APK: " + e.getMessage(); } final String outMsg = msg; runOnUiThread(new Runnable() { @Override public void run() { Toast.makeText(AutoReplyActivity.this, outMsg, Toast.LENGTH_LONG).show(); } }); } }).start(); } private void saveBotProInt(File f, String key, String val, int defVal) { try { org.json.JSONObject jo = readJsonFile(f); int parsed = defVal; try { parsed = Integer.parseInt(val.trim()); } catch (Exception ignored) {} if (parsed < 0) parsed = 0; jo.put(key, parsed); writeSecretFile(f, jo.toString(2)); } catch (Exception ignored) {} } private void injectProCards() {
        if (box == null) return;

        // Navegación superior
        LinearLayout navBar = new LinearLayout(this);
        navBar.setOrientation(LinearLayout.HORIZONTAL);
        navBar.setPadding(0, 0, 0, dp(10));
        LinearLayout.LayoutParams nlp1 = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        nlp1.setMargins(dp(3), 0, dp(3), 0);
        navBar.addView(makeArChip("🏠 Inicio", C_FIELD, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Intent i = new Intent(AutoReplyActivity.this, HomeActivity.class);
                i.addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT);
                startActivity(i);
            }
        }), nlp1);
        LinearLayout.LayoutParams nlp2 = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        nlp2.setMargins(dp(3), 0, dp(3), 0);
        navBar.addView(makeArChip("✦ IA", C_FIELD, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Intent i = new Intent(AutoReplyActivity.this, AiActivity.class);
                i.addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT);
                startActivity(i);
                overridePendingTransition(android.R.anim.slide_in_left, android.R.anim.slide_out_right);
            }
        }), nlp2);
        LinearLayout.LayoutParams nlp3 = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        nlp3.setMargins(dp(3), 0, dp(3), 0);
        navBar.addView(makeArChip("💬 AutoResponder", 0xFF1F9D55, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
            }
        }), nlp3);
        LinearLayout.LayoutParams nlp4 = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        nlp4.setMargins(dp(3), 0, dp(3), 0);
        navBar.addView(makeArChip("📱 WA", 0xFF00A884, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Intent i = new Intent(AutoReplyActivity.this, WhatsAppChatActivity.class);
                i.addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT);
                startActivity(i);
            }
        }), nlp4);
        box.addView(navBar, 0);

        // Perfiles rápidos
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
            LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            plp.setMargins(dp(2), 0, dp(2), 0);
            row1.addView(makeArChip(pr[0], sel ? 0xFF25D366 : C_FIELD, new View.OnClickListener() {
                @Override
                public void onClick(View v) {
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

        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        clp.setMargins(0, 0, 0, dp(10));
        if (profCard.getParent() == box) {
            box.removeView(profCard);
            box.addView(profCard, Math.min(1, box.getChildCount()), clp);
        }

        // Tarjeta Telegram Bot (hasta 3 cuentas) - modo fijado a "userbot"
        final File tgCfgFile = new File(arConfDir(), "telegram_userbot.json");
        final File tgStatusFile = new File(arConfDir(), "tg_userbot.status");
        try {
            org.json.JSONObject jo = readJsonFile(tgCfgFile);
            if (!"userbot".equals(jo.optString("mode", ""))) {
                jo.put("mode", "userbot");
                writeSecretFile(tgCfgFile, jo.toString(2));
            }
        } catch (Exception ignored) {
        }
        String tgSt = readSmallFile(tgStatusFile, "DETENIDO").trim();

        LinearLayout tgCard = card("✈️ Telegram Bot (hasta 3 cuentas)");
        TextView tgInfo = new TextView(this);
        tgInfo.setText("Estado: " + tgSt + "\nModo fijo: userbot (sin notificaciones)");
        tgInfo.setTextColor(C_SUB);
        tgInfo.setTextSize(12f);
        tgInfo.setPadding(0, 0, 0, dp(8));
        tgCard.addView(tgInfo);

        String[] tgSessionFiles = new String[]{"tg_userbot.session", "tg_cuenta2.session", "tg_cuenta3.session"};
        for (int i = 0; i < 3; i++) {
            final int slot = i + 1;
            File sess = new File(arConfDir(), tgSessionFiles[i]);
            boolean connected = sess.exists();

            LinearLayout slotRow = new LinearLayout(this);
            slotRow.setOrientation(LinearLayout.VERTICAL);
            slotRow.setPadding(dp(10), dp(8), dp(10), dp(8));
            GradientDrawable sg = new GradientDrawable();
            sg.setColor(C_FIELD);
            sg.setCornerRadius(dp(10));
            slotRow.setBackground(sg);
            LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            slp.topMargin = dp(6);
            slotRow.setLayoutParams(slp);

            TextView stTv = text("C" + slot + " (" + tgSessionFiles[i] + "): " + (connected ? "✅ Conectada" : "⚪ Sin vincular"),
                    13, connected ? C_OK : C_SUB, true);
            slotRow.addView(stTv);
            slotRow.addView(makeArChip("+ Registrar / Re-vincular C" + slot, 0xFF0088CC, new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    showTgLoginDialog(slot);
                }
            }));
            tgCard.addView(slotRow);
        }

        LinearLayout tgBtns = new LinearLayout(this);
        tgBtns.setOrientation(LinearLayout.HORIZONTAL);
        tgBtns.setPadding(0, dp(10), 0, 0);
        LinearLayout.LayoutParams blp1 = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        blp1.setMargins(dp(2), 0, dp(2), 0);
        tgBtns.addView(makeArChip("▶ Iniciar Telegram (3 cuentas)", 0xFF1F9D55, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                runTgCtl("start");
            }
        }), blp1);
        LinearLayout.LayoutParams blp2 = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        blp2.setMargins(dp(2), 0, dp(2), 0);
        tgBtns.addView(makeArChip("⏹ Detener Telegram", 0xFFB00020, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                runTgCtl("stop");
            }
        }), blp2);
        tgCard.addView(tgBtns);

        if (tgCard.getParent() == box) {
            box.removeView(tgCard);
            box.addView(tgCard, Math.min(2, box.getChildCount()), clp);
        }

        LinearLayout quotaCard = card("📊 Cuota y Estado Pro"); int cfCountToday = readCfQuotaToday(); quotaCard.addView(text("Cloudflare imágenes hoy: " + cfCountToday + " / ~230 gratis", 13, C_TEXT, true)); int tgSessCount = countTgSessions(); quotaCard.addView(text("Estado Telegram (tg_userbot.status): " + tgSt + " | Cuentas con .session: " + tgSessCount + "/3", 12, C_SUB, false)); LinearLayout.LayoutParams qblp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT); qblp.topMargin = dp(8); quotaCard.addView(makeArChip("🔄 Actualizar Launcher (APK)", 0xFF0088CC, new View.OnClickListener() { @Override public void onClick(View v) { runUpdateLauncherApk(); } }), qblp); if (quotaCard.getParent() == box) { box.removeView(quotaCard); box.addView(quotaCard, Math.min(3, box.getChildCount()), clp); } final File chPromptsFile = new File(arConfDir(), "channel_prompts.json"); final org.json.JSONObject chPromptsJo = readJsonFile(chPromptsFile); LinearLayout chCard = card("🎭 Prompt por Cuenta + Memoria Pro"); LinearLayout chRow = new LinearLayout(this); chRow.setOrientation(LinearLayout.HORIZONTAL); chRow.setPadding(0, dp(6), 0, dp(6)); String[][] chOpts = new String[][]{{"C1", "tg1"}, {"C2", "tg2"}, {"C3", "tg3"}, {"WhatsApp", "whatsapp"}}; for (int ci = 0; ci < chOpts.length; ci++) { final String chLabel = chOpts[ci][0]; final String chKey = chOpts[ci][1]; boolean chSel = chKey.equals(selectedPromptChannel); LinearLayout.LayoutParams chlp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f); chlp.setMargins(dp(2), 0, dp(2), 0); chRow.addView(makeArChip(chLabel, chSel ? 0xFF25D366 : C_FIELD, new View.OnClickListener() { @Override public void onClick(View v) { selectedPromptChannel = chKey; render(); } }), chlp); } chCard.addView(chRow); chCard.addView(text("Prompt para " + selectedPromptChannel + " (si está vacío usa el prompt general):", 12, C_SUB, false)); final EditText chPromptEdit = editRaw(chPromptsJo.optString(selectedPromptChannel, ""), "Escribe el prompt específico para esta cuenta...", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE, null); chPromptEdit.setMinLines(3); chPromptEdit.setGravity(Gravity.TOP | Gravity.START); chCard.addView(chPromptEdit); LinearLayout.LayoutParams svlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT); svlp.topMargin = dp(8); chCard.addView(makeArChip("Guardar prompt de cuenta", 0xFF1F9D55, new View.OnClickListener() { @Override public void onClick(View v) { saveJsonField(chPromptsFile, selectedPromptChannel, chPromptEdit.getText().toString().trim()); Toast.makeText(AutoReplyActivity.this, "Prompt guardado para " + selectedPromptChannel, Toast.LENGTH_SHORT).show(); } }), svlp); final File botProFile = new File(arConfDir(), "bot_pro.json"); final org.json.JSONObject botProJo = readJsonFile(botProFile); chCard.addView(text("Memoria corta (mensajes recordados por contacto, default 6):", 12, C_SUB, false)); chCard.addView(editRaw(String.valueOf(botProJo.optInt("memory_turns", 6)), "6", InputType.TYPE_CLASS_NUMBER, new Setter() { @Override public void set(String v) { saveBotProInt(botProFile, "memory_turns", v, 6); } })); chCard.addView(text("Pausa si respondes manualmente (minutos, default 45):", 12, C_SUB, false)); chCard.addView(editRaw(String.valueOf(botProJo.optInt("human_pause_min", 45)), "45", InputType.TYPE_CLASS_NUMBER, new Setter() { @Override public void set(String v) { saveBotProInt(botProFile, "human_pause_min", v, 45); } })); if (chCard.getParent() == box) { box.removeView(chCard); box.addView(chCard, Math.min(4, box.getChildCount()), clp); } // Tarjeta WhatsApp Bot (Oficial + No Oficial)
        final File waBotFile = new File(arConfDir(), "wa_bot.json");
        final File waCloudFile = new File(arConfDir(), "wa_cloud.json");
        org.json.JSONObject waBotJo = readJsonFile(waBotFile);
        final String waMode = "baileys".equalsIgnoreCase(waBotJo.optString("mode", "cloud")) ? "baileys" : "cloud";

        LinearLayout waCard = card("💬 WhatsApp Bot (Oficial + No Oficial)");
        LinearLayout waModes = new LinearLayout(this);
        waModes.setOrientation(LinearLayout.HORIZONTAL);
        waModes.setPadding(0, dp(6), 0, dp(6));

        LinearLayout.LayoutParams wlp1 = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        wlp1.setMargins(dp(2), 0, dp(2), 0);
        waModes.addView(makeArChip("☁️ Oficial (Cloud API)", "cloud".equals(waMode) ? 0xFF25D366 : C_FIELD, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                saveJsonField(waBotFile, "mode", "cloud");
                Toast.makeText(AutoReplyActivity.this, "WhatsApp modo: cloud", Toast.LENGTH_SHORT).show();
                render();
            }
        }), wlp1);

        LinearLayout.LayoutParams wlp2 = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        wlp2.setMargins(dp(2), 0, dp(2), 0);
        waModes.addView(makeArChip("🔗 No oficial (Baileys)", "baileys".equals(waMode) ? 0xFFE67E22 : C_FIELD, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                saveJsonField(waBotFile, "mode", "baileys");
                Toast.makeText(AutoReplyActivity.this, "WhatsApp modo: baileys", Toast.LENGTH_SHORT).show();
                render();
            }
        }), wlp2);
        waCard.addView(waModes);

        if ("cloud".equals(waMode)) {
            org.json.JSONObject cloudJo = readJsonFile(waCloudFile);
            waCard.addView(text("Sin riesgo de baneo; usa Meta Developers + Webhook HTTPS", 12, C_OK, false));
            waCard.addView(text("phone_number_id:", 12, C_SUB, false));
            waCard.addView(editRaw(cloudJo.optString("phone_number_id", ""), "Ej: 123456789012345", InputType.TYPE_CLASS_TEXT, new Setter() {
                @Override
                public void set(String v) {
                    saveJsonField(waCloudFile, "phone_number_id", v.trim());
                }
            }));
            waCard.addView(text("access_token:", 12, C_SUB, false));
            waCard.addView(editRaw(cloudJo.optString("access_token", ""), "Token permanente o temporal", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD, new Setter() {
                @Override
                public void set(String v) {
                    saveJsonField(waCloudFile, "access_token", v.trim());
                }
            }));
            waCard.addView(text("verify_token:", 12, C_SUB, false));
            waCard.addView(editRaw(cloudJo.optString("verify_token", ""), "Token de verificación del webhook", InputType.TYPE_CLASS_TEXT, new Setter() {
                @Override
                public void set(String v) {
                    saveJsonField(waCloudFile, "verify_token", v.trim());
                }
            }));
        } else {
            waCard.addView(text("⚠ No oficial: usa un número secundario por riesgo de bloqueo", 12, C_WARN, true));
            waCard.addView(text("phone:", 12, C_SUB, false));
            final EditText waPhoneEdit = editRaw(waBotJo.optString("phone", ""), "+573001234567", InputType.TYPE_CLASS_PHONE, new Setter() {
                @Override
                public void set(String v) {
                    saveJsonField(waBotFile, "phone", v.trim());
                }
            });
            waCard.addView(waPhoneEdit);

            LinearLayout waBtns = new LinearLayout(this);
            waBtns.setOrientation(LinearLayout.HORIZONTAL);
            waBtns.setPadding(0, dp(8), 0, 0);
            LinearLayout.LayoutParams wblp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            wblp.setMargins(dp(2), 0, dp(2), 0);
            waBtns.addView(makeArChip("🔗 Vincular por código", 0xFF0088CC, new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    String phone = waPhoneEdit.getText().toString().trim();
                    saveJsonField(waBotFile, "phone", phone);
                    runShellCtl("~/.local/bin/wa-baileys-ctl", "pair", phone);
                }
            }), wblp);
            waBtns.addView(makeArChip("▶ Iniciar WA Bot", 0xFF1F9D55, new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    runShellCtl("~/.local/bin/wa-baileys-ctl", "start");
                }
            }), wblp);
            waBtns.addView(makeArChip("⏹ Detener WA Bot", 0xFFB00020, new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    runShellCtl("~/.local/bin/wa-baileys-ctl", "stop");
                }
            }), wblp);
            waCard.addView(waBtns);
        }

        if (waCard.getParent() == box) {
            box.removeView(waCard);
            box.addView(waCard, Math.min(3, box.getChildCount()), clp);
        }

        // Tarjeta Messenger Bot (Página Oficial Meta)
        final File msgFile = new File(arConfDir(), "messenger_bot.json");
        org.json.JSONObject msgJo = readJsonFile(msgFile);
        LinearLayout msgCard = card("💙 Messenger Bot (Página Oficial Meta)");
        msgCard.addView(text("Solo Páginas de Facebook (API oficial)", 12, C_SUB, false));
        msgCard.addView(text("page_id:", 12, C_SUB, false));
        msgCard.addView(editRaw(msgJo.optString("page_id", ""), "ID de la Página de Facebook", InputType.TYPE_CLASS_TEXT, new Setter() {
            @Override
            public void set(String v) {
                saveJsonField(msgFile, "page_id", v.trim());
            }
        }));
        msgCard.addView(text("page_access_token:", 12, C_SUB, false));
        msgCard.addView(editRaw(msgJo.optString("page_access_token", ""), "Token de acceso de la Página", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD, new Setter() {
            @Override
            public void set(String v) {
                saveJsonField(msgFile, "page_access_token", v.trim());
            }
        }));

        if (msgCard.getParent() == box) {
            box.removeView(msgCard);
            box.addView(msgCard, Math.min(4, box.getChildCount()), clp);
        }

        // Registro en vivo de autorespuestas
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
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        blp.setMargins(dp(3), 0, dp(3), 0);
        logBtns.addView(makeArChip("🔄 Actualizar", C_FIELD, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                render();
            }
        }), blp);
        logBtns.addView(makeArChip("🧹 Limpiar registro", 0xFF8B2635, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                writeSmallFile(logFile, "");
                render();
            }
        }), blp);
        logCard.addView(logBtns);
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
                    Intent i = new Intent(this, WhatsAppChatActivity.class);
                    i.addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT);
                    startActivity(i);
                }
                return true;
            }
        }
        return super.dispatchTouchEvent(ev);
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
        setContentView(scroll); ensureBotScripts();
    }
    private void ensureBotScripts() { try { String home = "/data/data/com.termux/files/home"; File dev = new File(home, ".termux-dev"); File bin = new File(home, ".local/bin"); dev.mkdirs(); bin.mkdirs(); File f1 = new File(dev, "tg_account_ctl.py"); if (!f1.exists()) { String py = "#!/usr/bin/env python3\nimport os, sys, json, asyncio\nfrom telethon import TelegramClient\nfrom telethon.errors import SessionPasswordNeededError\nHOME = os.path.expanduser(\"~\")\nDEV = os.path.join(HOME, \".termux-dev\")\nCFG = os.path.join(DEV, \"telegram_userbot.json\")\nPENDING = os.path.join(DEV, \"tg_login_pending.json\")\ndef load_api():\n    with open(CFG, \"r\", encoding=\"utf-8\") as f:\n        d = json.load(f)\n    return int(d[\"api_id\"]), str(d[\"api_hash\"])\ndef session_path(slot):\n    return os.path.join(DEV, f\"tg_slot_{slot}\")\ndef load_pending():\n    if not os.path.exists(PENDING):\n        return {}\n    with open(PENDING, \"r\", encoding=\"utf-8\") as f:\n        return json.load(f)\ndef save_pending(d):\n    os.umask(0o077)\n    with open(PENDING, \"w\", encoding=\"utf-8\") as f:\n        json.dump(d, f)\nasync def send_code(slot, phone):\n    api_id, api_hash = load_api()\n    c = TelegramClient(session_path(slot), api_id, api_hash)\n    await c.connect()\n    res = await c.send_code_request(phone)\n    p = load_pending()\n    p[str(slot)] = {\"phone\": phone, \"hash\": res.phone_code_hash}\n    save_pending(p)\n    await c.disconnect()\n    print(\"OK send_code\", slot)\nasync def verify(slot, code, pwd=None):\n    api_id, api_hash = load_api()\n    p = load_pending().get(str(slot), {})\n    c = TelegramClient(session_path(slot), api_id, api_hash)\n    await c.connect()\n    try:\n        await c.sign_in(phone=p.get(\"phone\", \"\"), code=code, phone_code_hash=p.get(\"hash\", \"\"))\n    except SessionPasswordNeededError:\n        if not pwd:\n            raise\n        await c.sign_in(password=pwd)\n    await c.disconnect()\n    print(\"OK verify\", slot)\nasync def main():\n    if len(sys.argv) < 3:\n        sys.exit(1)\n    cmd, slot = sys.argv[1], int(sys.argv[2])\n    if slot not in (1, 2, 3):\n        sys.exit(2)\n    if cmd in (\"send_code\", \"send-code\"):\n        await send_code(slot, sys.argv[3])\n    elif cmd == \"verify\":\n        await verify(slot, sys.argv[3], sys.argv[4] if len(sys.argv) > 4 else None)\nif __name__ == \"__main__\":\n    asyncio.run(main())\n"; FileOutputStream o1 = new FileOutputStream(f1); o1.write(py.getBytes("UTF-8")); o1.close(); f1.setExecutable(true, false); } File f2 = new File(bin, "tg-account-ctl"); if (!f2.exists()) { String s2 = "#!/data/data/com.termux/files/usr/bin/bash\nexec python3 \"$HOME/.termux-dev/tg_account_ctl.py\" \"$@\"\n"; FileOutputStream o2 = new FileOutputStream(f2); o2.write(s2.getBytes("UTF-8")); o2.close(); f2.setExecutable(true, false); } File f3 = new File(bin, "wa-baileys-ctl"); if (!f3.exists()) { String s3 = "#!/data/data/com.termux/files/usr/bin/bash\necho \"Baileys pendiente de instalar servicio Node.js. Accion: $1\"\n"; FileOutputStream o3 = new FileOutputStream(f3); o3.write(s3.getBytes("UTF-8")); o3.close(); f3.setExecutable(true, false); } } catch (Exception ignored) {} }
    @Override
    protected void onResume() {
        super.onResume();
        render();
    }

    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density + 0.5f);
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
        if (bold) t.setTypeface(t.getTypeface(), Typeface.BOLD);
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

    private EditText editRaw(String value, String hint, int inputType, final Setter s) {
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
        e.setInputType(inputType);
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
                }
            });
        }
        return e;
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

        box.addView(text("\uD83D\uDCAC  AutoResponder Bot", 24, C_TEXT, true));
        box.addView(text("Panel multi-cuenta basado en Bots: Telegram (3 cuentas), WhatsApp (Oficial/Baileys) y Messenger.", 13, C_SUB, false));

        // ---- Estado general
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
            }
        });
        st.addView(sw);
        st.addView(button("Ahorro de batería", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                try {
                    startActivity(new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS));
                } catch (Exception e) {
                    Toast.makeText(AutoReplyActivity.this, "No pude abrir los ajustes", Toast.LENGTH_SHORT).show();
                }
            }
        }));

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

        // ---- Opciones anti-spam
        LinearLayout op = card("Opciones anti-spam");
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
        ct.addView(text("Un nombre o número por línea.", 12, C_SUB, false));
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
}
