#!/usr/bin/env bash
set -euo pipefail

REPO_DIR="$HOME/termux-launcher"
AI_FILE="$REPO_DIR/app/src/main/java/com/termux/app/AiActivity.java"
DEST="$HOME/storage/shared/Download"
DIAG_FILE="$DEST/diagnostico_x11_ia.txt"

mkdir -p "$DEST" "${TMPDIR:-$PREFIX/tmp}"
cp -f "$AI_FILE" "${TMPDIR:-$PREFIX/tmp}/AiActivity.java.bak"
cd "$REPO_DIR"

{
  echo "=== REFERENCIAS X11 EN EL LAUNCHER ==="
  grep -rn -i -E "x11|lorie|xserver|DISPLAY" app/src/main/ || true
  echo ""
  echo "=== AiActivity.java ORIGINAL (c161185) ==="
  nl -ba "$AI_FILE"
} > "$DIAG_FILE"

python3 - "$AI_FILE" << 'PY'
import re, sys

path = sys.argv[1]
with open(path, "r", encoding="utf-8") as f:
    src = f.read()

cls_match = re.search(r'public\s+class\s+AiActivity\s+extends\s+Activity\s*\{', src)
assert cls_match, "No se encontró declaración de AiActivity"

agent_and_tts_helpers = r'''
    private android.speech.tts.TextToSpeech arTts;
    private boolean arTtsReady = false;
    private boolean arVoiceEnabled = true;

    private void initArTts() {
        try {
            arVoiceEnabled = getSharedPreferences("ai_voice_prefs", MODE_PRIVATE).getBoolean("enabled", true);
        } catch (Exception ignored) {}
        arTts = new android.speech.tts.TextToSpeech(this, new android.speech.tts.TextToSpeech.OnInitListener() {
            @Override
            public void onInit(int status) {
                if (status == android.speech.tts.TextToSpeech.SUCCESS && arTts != null) {
                    int res = arTts.setLanguage(new java.util.Locale("es", "CO"));
                    if (res == android.speech.tts.TextToSpeech.LANG_MISSING_DATA || res == android.speech.tts.TextToSpeech.LANG_NOT_SUPPORTED) {
                        arTts.setLanguage(new java.util.Locale("es", "ES"));
                    }
                    arTtsReady = true;
                }
            }
        });
    }

    private void speakArReply(String raw) {
        if (!arVoiceEnabled || arTts == null || !arTtsReady || raw == null) return;
        String clean = raw.replaceAll("```[\\s\\S]*?```", " código en pantalla. ")
                          .replaceAll("<exec>[\\s\\S]*?</exec>", " ")
                          .replaceAll("[*#_`>]", " ")
                          .replaceAll("https?://\\S+", " enlace ")
                          .replaceAll("\\s+", " ").trim();
        if (clean.isEmpty() || clean.startsWith("No pude hablar con la IA:")) return;
        if (clean.length() > 950) clean = clean.substring(0, 950);
        if (android.os.Build.VERSION.SDK_INT >= 21) {
            arTts.speak(clean, android.speech.tts.TextToSpeech.QUEUE_FLUSH, null, "ai_reply");
        } else {
            arTts.speak(clean, android.speech.tts.TextToSpeech.QUEUE_FLUSH, null);
        }
    }

    private static final String AR_MASTER_SYSTEM_PROMPT =
        "Eres el Asistente IA autónomo integrado nativamente dentro de Termux Launcher (com.termux) en un teléfono Android con acceso ROOT (Magisk / su) habilitado.\n" +
        "CAPACIDADES REALES Y PERMISOS:\n" +
        "1. Tienes acceso directo de lectura y escritura a todo el sistema de archivos de Termux (/data/data/com.termux/files/home, incluyendo ~/termux-launcher), almacenamiento interno (/sdcard) y sistema completo mediante 'su -c'.\n" +
        "2. Puedes ejecutar comandos reales de shell (bash, python3, git, gh, sed, grep, am, pm, su -c, etc.) envolviéndolos exactamente en etiquetas:\n" +
        "<exec>\ncomando aquí\n</exec>\n" +
        "3. Tu respuesta final se reproduce automáticamente en voz alta por el altavoz mediante TextToSpeech nativo de Android.\n" +
        "4. REGLAS ESTRICTAS DE EJECUCIÓN:\n" +
        "- NUNCA digas que eres solo un asistente de texto, ni que no tienes acceso a archivos o al sistema, ni simules haber hecho un cambio sin ejecutarlo.\n" +
        "- Cuando el usuario te pida revisar, auditar, reparar (por ejemplo X11, servicios, scripts o código del launcher), configurar o ejecutar algo en el teléfono o con root, emite inmediatamente el bloque <exec>...</exec> correspondiente.\n" +
        "- El sistema ejecutará tu bloque <exec>, capturará stdout/stderr y te devolverá la salida real para que verifiques el resultado o encadenes el siguiente paso.\n" +
        "- Cuando ya hayas ejecutado y verificado todo, responde en español de forma clara y directa sin bloques <exec>.";

    private String injectArSystemPrompt(String rawBody) {
        if (rawBody == null) return null;
        try {
            org.json.JSONObject payload = new org.json.JSONObject(rawBody);
            if (payload.has("contents")) {
                org.json.JSONObject sysObj = payload.optJSONObject("systemInstruction");
                if (sysObj == null) {
                    sysObj = new org.json.JSONObject();
                    org.json.JSONArray parts = new org.json.JSONArray();
                    parts.put(new org.json.JSONObject().put("text", AR_MASTER_SYSTEM_PROMPT));
                    sysObj.put("parts", parts);
                    payload.put("systemInstruction", sysObj);
                } else {
                    org.json.JSONArray parts = sysObj.optJSONArray("parts");
                    if (parts == null) {
                        parts = new org.json.JSONArray();
                        sysObj.put("parts", parts);
                    }
                    if (parts.length() > 0) {
                        org.json.JSONObject p0 = parts.optJSONObject(0);
                        String prev = p0 != null ? p0.optString("text", "") : "";
                        if (!prev.contains("acceso ROOT")) {
                            parts.put(0, new org.json.JSONObject().put("text", AR_MASTER_SYSTEM_PROMPT + "\n\n" + prev));
                        }
                    } else {
                        parts.put(new org.json.JSONObject().put("text", AR_MASTER_SYSTEM_PROMPT));
                    }
                }
                return payload.toString();
            } else if (payload.has("messages")) {
                org.json.JSONArray msgs = payload.optJSONArray("messages");
                if (msgs != null) {
                    boolean hasSys = false;
                    for (int i = 0; i < msgs.length(); i++) {
                        org.json.JSONObject m = msgs.optJSONObject(i);
                        if (m != null && "system".equals(m.optString("role"))) {
                            hasSys = true;
                            String prev = m.optString("content", "");
                            if (!prev.contains("acceso ROOT")) {
                                m.put("content", AR_MASTER_SYSTEM_PROMPT + "\n\n" + prev);
                            }
                            break;
                        }
                    }
                    if (!hasSys) {
                        org.json.JSONArray next = new org.json.JSONArray();
                        next.put(new org.json.JSONObject().put("role", "system").put("content", AR_MASTER_SYSTEM_PROMPT));
                        for (int i = 0; i < msgs.length(); i++) next.put(msgs.get(i));
                        payload.put("messages", next);
                    }
                }
                return payload.toString();
            }
        } catch (Exception ignored) {}
        return rawBody;
    }

    private String extractArAssistantText(String rawResp) {
        if (rawResp == null) return "";
        String t = rawResp.trim();
        if (t.startsWith("{")) {
            try {
                org.json.JSONObject obj = new org.json.JSONObject(t);
                org.json.JSONArray cands = obj.optJSONArray("candidates");
                if (cands != null && cands.length() > 0) {
                    org.json.JSONObject content = cands.getJSONObject(0).optJSONObject("content");
                    if (content != null) {
                        org.json.JSONArray parts = content.optJSONArray("parts");
                        if (parts != null && parts.length() > 0) {
                            StringBuilder sb = new StringBuilder();
                            for (int i = 0; i < parts.length(); i++) {
                                sb.append(parts.getJSONObject(i).optString("text", ""));
                            }
                            if (sb.length() > 0) return sb.toString();
                        }
                    }
                }
                org.json.JSONArray choices = obj.optJSONArray("choices");
                if (choices != null && choices.length() > 0) {
                    org.json.JSONObject msg = choices.getJSONObject(0).optJSONObject("message");
                    if (msg != null) {
                        String c = msg.optString("content", "");
                        if (!c.isEmpty()) return c;
                    }
                }
            } catch (Exception ignored) {}
        }
        return rawResp;
    }

    private String buildNextArAgentBody(String currentBody, String assistantText, String followPrompt) {
        if (currentBody == null) return followPrompt;
        try {
            org.json.JSONObject payload = new org.json.JSONObject(currentBody);
            if (payload.has("contents")) {
                org.json.JSONArray contents = payload.getJSONArray("contents");
                org.json.JSONObject modelTurn = new org.json.JSONObject();
                modelTurn.put("role", "model");
                modelTurn.put("parts", new org.json.JSONArray().put(new org.json.JSONObject().put("text", assistantText)));
                contents.put(modelTurn);

                org.json.JSONObject userTurn = new org.json.JSONObject();
                userTurn.put("role", "user");
                userTurn.put("parts", new org.json.JSONArray().put(new org.json.JSONObject().put("text", followPrompt)));
                contents.put(userTurn);
                return payload.toString();
            } else if (payload.has("messages")) {
                org.json.JSONArray msgs = payload.getJSONArray("messages");
                msgs.put(new org.json.JSONObject().put("role", "assistant").put("content", assistantText));
                msgs.put(new org.json.JSONObject().put("role", "user").put("content", followPrompt));
                return payload.toString();
            }
        } catch (Exception ignored) {}
        return followPrompt;
    }

    private java.util.List<String> extractArExecBlocks(String reply) {
        java.util.List<String> cmds = new java.util.ArrayList<String>();
        String text = extractArAssistantText(reply);
        if (text == null) return cmds;
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("<exec>([\\s\\S]*?)</exec>", java.util.regex.Pattern.CASE_INSENSITIVE).matcher(text);
        while (m.find()) {
            String c = m.group(1);
            if (c != null) {
                c = c.trim();
                if (c.startsWith("```")) {
                    c = c.replaceFirst("^```[a-zA-Z0-9_-]*\\s*", "").replaceFirst("\\s*```$", "").trim();
                }
                if (!c.isEmpty()) cmds.add(c);
            }
        }
        return cmds;
    }

    private String execTermuxCommand(String cmd) {
        String home = "/data/data/com.termux/files/home";
        String prefix = "/data/data/com.termux/files/usr";
        try {
            ProcessBuilder pb = new ProcessBuilder(prefix + "/bin/bash", "-c", cmd);
            pb.directory(new java.io.File(home));
            java.util.Map<String, String> env = pb.environment();
            env.put("HOME", home);
            env.put("PREFIX", prefix);
            env.put("TERM", "xterm-256color");
            env.put("LANG", "en_US.UTF-8");
            env.put("TMPDIR", prefix + "/tmp");
            String curPath = env.get("PATH");
            env.put("PATH", prefix + "/bin:" + prefix + "/bin/applets:/debug_ramdisk:/sbin:/system/sbin:/system/bin:/system/xbin:/su/bin:/magisk/.core/bin" + (curPath != null ? ":" + curPath : ""));
            pb.redirectErrorStream(true);
            Process p = pb.start();
            java.io.InputStream is = p.getInputStream();
            java.io.ByteArrayOutputStream baos = new java.io.ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int r;
            while ((r = is.read(buf)) != -1) {
                baos.write(buf, 0, r);
                if (baos.size() > 16384) break;
            }
            boolean finished = true;
            if (android.os.Build.VERSION.SDK_INT >= 26) {
                finished = p.waitFor(45, java.util.concurrent.TimeUnit.SECONDS);
                if (!finished) p.destroyForcibly();
            } else {
                p.waitFor();
            }
            int code = finished ? p.exitValue() : -1;
            String out = baos.toString("UTF-8").trim();
            if (out.length() > 5500) out = out.substring(0, 5500) + "\n...[salida truncada]";
            if (out.isEmpty()) out = "(sin salida en stdout/stderr)";
            return "EXIT_CODE: " + code + (finished ? "" : " (TIMEOUT 45s)") + "\nOUTPUT:\n" + out;
        } catch (Exception e) {
            return "ERROR_EXEC: " + e.toString();
        }
    }
'''

src = src[:cls_match.end()] + agent_and_tts_helpers + src[cls_match.end():]

on_create = re.search(r'super\.onCreate\s*\([^)]*\)\s*;', src)
assert on_create, "No se encontró super.onCreate"
src = src[:on_create.end()] + "\n        initArTts();" + src[on_create.end():]

on_destroy = re.search(r'super\.onDestroy\s*\(\s*\)\s*;', src)
if on_destroy:
    cleanup = """
        if (arTts != null) {
            try { arTts.stop(); arTts.shutdown(); } catch (Exception ignored) {}
            arTts = null;
        }"""
    src = src[:on_destroy.end()] + cleanup + src[on_destroy.end():]

post_decl = re.search(
    r'private\s+String\s+post\s*\(\s*String\s+([A-Za-z0-9_]+)\s*,\s*Map<String,\s*String>\s+([A-Za-z0-9_]+)\s*,\s*String\s+([A-Za-z0-9_]+)\s*\)\s*(?:throws\s+[^{]+)?\{',
    src
)
assert post_decl, "No se encontró el método post(urlStr, headers, body)"

u_var, h_var, b_var = post_decl.group(1), post_decl.group(2), post_decl.group(3)
renamed_decl = post_decl.group(0).replace(" post(", " _raw_post(")

wrapper_method = f'''{post_decl.group(0)}
        String currentBody = {b_var};
        String reply = _raw_post({u_var}, {h_var}, currentBody);
        for (int step = 0; step < 6; step++) {{
            java.util.List<String> cmds = extractArExecBlocks(reply);
            if (cmds.isEmpty()) break;
            String assistantText = extractArAssistantText(reply);
            StringBuilder execReport = new StringBuilder();
            for (int i = 0; i < cmds.size(); i++) {{
                final String c = cmds.get(i);
                execReport.append("$ ").append(c).append("\\n");
                execReport.append(execTermuxCommand(c)).append("\\n\\n");
            }}
            final String logPreview = execReport.toString().trim();
            runOnUiThread(new Runnable() {{
                @Override public void run() {{
                    android.widget.Toast.makeText(AiActivity.this, "⚡ Comando ejecutado en Termux/Root", android.widget.Toast.LENGTH_SHORT).show();
                }}
            }});
            String followPrompt = "RESULTADO REAL DE EJECUCIÓN EN TERMUX/ROOT (paso " + (step + 1) + "):\\n" +
                logPreview + "\\n\\nAnaliza este resultado. Si necesitas ejecutar otro comando para completar o verificar lo pedido por el usuario, usa <exec>...</exec>. Si ya terminaste, entrega la respuesta final clara al usuario sin bloques <exec>.";
            currentBody = buildNextArAgentBody(currentBody, assistantText, followPrompt);
            reply = _raw_post({u_var}, {h_var}, currentBody);
        }}
        final String finalSpoken = extractArAssistantText(reply);
        runOnUiThread(new Runnable() {{
            @Override public void run() {{
                speakArReply(finalSpoken);
            }}
        }});
        return reply;
    }}

    {renamed_decl}
        {b_var} = injectArSystemPrompt({b_var});'''

src = src[:post_decl.start()] + wrapper_method + src[post_decl.end():]

with open(path, "w", encoding="utf-8") as f:
    f.write(src)

print("Parche completo aplicado: Root + bucle <exec> + Voz real TextToSpeech.")
PY

git diff "$AI_FILE"
