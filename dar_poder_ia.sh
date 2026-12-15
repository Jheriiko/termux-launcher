#!/usr/bin/env bash
set -euo pipefail

REPO_DIR="$HOME/termux-launcher"
AI_FILE="$REPO_DIR/app/src/main/java/com/termux/app/AiActivity.java"
DIAG_FILE="$HOME/storage/shared/Download/diagnostico_x11_ia.txt"

mkdir -p "$(dirname "$DIAG_FILE")" "${TMPDIR:-$PREFIX/tmp}"
cp -f "$AI_FILE" "${TMPDIR:-$PREFIX/tmp}/AiActivity.java.bak"
cd "$REPO_DIR"

{
  echo "=== REFERENCIAS X11 EN EL LAUNCHER ==="
  grep -rn -i -E "x11|lorie|xserver|DISPLAY" app/src/main/ || true
  echo ""
  echo "=== AiActivity.java COMPLETO ==="
  nl -ba "$AI_FILE"
} > "$DIAG_FILE"

python3 - "$AI_FILE" << 'PY'
import re, sys

path = sys.argv[1]
with open(path, "r", encoding="utf-8") as f:
    src = f.read()

if "execTermuxCommand" in src:
    print("El motor de ejecución y root ya está integrado en AiActivity.java.")
    sys.exit(0)

cls_match = re.search(r'public\s+class\s+AiActivity\s+extends\s+Activity\s*\{', src)
assert cls_match, "No se encontró declaración de AiActivity"

agent_helpers = r'''
    private static final String AR_MASTER_SYSTEM_PROMPT =
        "Eres el Asistente IA autónomo integrado nativamente dentro de Termux Launcher (com.termux) en un teléfono Android con acceso ROOT (Magisk / su) habilitado.\n" +
        "CAPACIDADES REALES Y PERMISOS:\n" +
        "1. Tienes acceso directo de lectura y escritura a todo el sistema de archivos de Termux (/data/data/com.termux/files/home, incluyendo ~/termux-launcher), almacenamiento interno (/sdcard) y sistema completo mediante 'su -c'.\n" +
        "2. Puedes ejecutar comandos reales de shell (bash, python3, git, gh, sed, grep, am, pm, su -c, etc.) envolviéndolos exactamente en etiquetas:\n" +
        "<exec>\ncomando aquí\n</exec>\n" +
        "3. REGLAS ESTRICTAS DE EJECUCIÓN:\n" +
        "- NUNCA digas que eres solo un asistente de texto, ni que no tienes acceso a archivos o al sistema, ni simules haber hecho un cambio sin ejecutarlo.\n" +
        "- Cuando el usuario te pida revisar, auditar, reparar (por ejemplo X11, servicios, scripts o código del launcher), configurar o ejecutar algo en el teléfono o con root, emite inmediatamente el bloque <exec>...</exec> correspondiente.\n" +
        "- El sistema ejecutará tu bloque <exec>, capturará stdout/stderr y te devolverá la salida real para que verifiques el resultado o encadenes el siguiente paso.\n" +
        "- Cuando ya hayas ejecutado y verificado todo, responde en español de forma clara y directa (tu respuesta final se leerá en voz alta).";

    private void injectArSystemPrompt(org.json.JSONObject payload) {
        try {
            if (payload == null) return;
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
            }
        } catch (Exception ignored) {}
    }

    private java.util.List<String> extractArExecBlocks(String reply) {
        java.util.List<String> cmds = new java.util.ArrayList<String>();
        if (reply == null) return cmds;
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("<exec>([\\s\\S]*?)</exec>", java.util.regex.Pattern.CASE_INSENSITIVE).matcher(reply);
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

# 1. Inyectar helpers en la clase
src = src[:cls_match.end()] + agent_helpers + src[cls_match.end():]

# 2. Inyectar injectArSystemPrompt(...) antes de getOutputStream()
out_stream_matches = list(re.finditer(r'([A-Za-z0-9_]+)\.getOutputStream\s*\(\s*\)', src))
assert out_stream_matches, "No se encontró getOutputStream() para inyectar systemInstruction"

pos_os = out_stream_matches[0].start()
pre_window = src[max(0, pos_os - 2500):pos_os]
json_vars = re.findall(r'\b([A-Za-z0-9_]+)\.put\(\s*"(?:contents|messages)"', pre_window)
assert json_vars, "No se encontró variable JSONObject con contents/messages"
payload_var = json_vars[-1]

line_start = src.rfind('\n', 0, pos_os) + 1
indent = re.match(r'[ \t]*', src[line_start:pos_os]).group(0)
src = src[:line_start] + f"{indent}injectArSystemPrompt({payload_var});\n" + src[line_start:]

# 3. Localizar el método que contiene getOutputStream()
http_pos = src.find("getOutputStream()")
method_header = None
for m in re.finditer(r'(?:private|public|protected)?\s*(?:static\s+)?String\s+([A-Za-z0-9_]+)\s*\(([^)]*)\)\s*(?:throws\s+[^{]+)?\{', src[:http_pos]):
    method_header = m

assert method_header, "No se encontró el método String que llama a la API de IA"

orig_name = method_header.group(1)
params_raw = method_header.group(2).strip()

# Separar parámetros respetando genéricos <...>
def split_params(s):
    if not s:
        return []
    parts, cur, depth = [], [], 0
    for ch in s:
        if ch == '<':
            depth += 1
            cur.append(ch)
        elif ch == '>':
            depth = max(0, depth - 1)
            cur.append(ch)
        elif ch == ',' and depth == 0:
            p = "".join(cur).strip()
            if p:
                parts.append(p)
            cur = []
        else:
            cur.append(ch)
    p = "".join(cur).strip()
    if p:
        parts.append(p)
    return parts

param_specs = split_params(params_raw)
parsed_params = []
for p in param_specs:
    tokens = p.replace("...", " ").split()
    if len(tokens) >= 2:
        parsed_params.append((tokens[-2], tokens[-1]))

assert parsed_params, f"No se pudieron parsear parámetros de {orig_name}({params_raw})"

# Detectar qué parámetro String lleva el texto del prompt en el cuerpo del método
method_body_preview = src[method_header.end():min(len(src), http_pos + 1500)]
string_params = [pname for ptype, pname in parsed_params if ptype == "String"]
prompt_param = None
for pname in string_params:
    if re.search(rf'\.put\(\s*"(?:text|content)"\s*,\s*{re.escape(pname)}\b', method_body_preview):
        prompt_param = pname
        break
if not prompt_param and string_params:
    for pname in string_params:
        if any(k in pname.lower() for k in ("prompt", "msg", "text", "query", "user", "input")):
            prompt_param = pname
            break
if not prompt_param and string_params:
    prompt_param = string_params[-1]

assert prompt_param, f"No se encontró parámetro String de prompt en {orig_name}({params_raw})"

call_args = ", ".join(pname for _, pname in parsed_params)
next_args = ", ".join("followPrompt" if pname == prompt_param else pname for _, pname in parsed_params)
renamed_decl = method_header.group(0).replace(f" {orig_name}(", f" _raw_{orig_name}(")

wrapper_method = f'''{method_header.group(0)}
        String reply = _raw_{orig_name}({call_args});
        for (int step = 0; step < 6; step++) {{
            java.util.List<String> cmds = extractArExecBlocks(reply);
            if (cmds.isEmpty()) break;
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
            reply = _raw_{orig_name}({next_args});
        }}
        return reply;
    }}

    {renamed_decl}'''

src = src[:method_header.start()] + wrapper_method + src[method_header.end():]

with open(path, "w", encoding="utf-8") as f:
    f.write(src)

print(f"Poder total + Root + bucle <exec> integrado sobre {orig_name}() (parámetro prompt: {prompt_param}).")
PY

git diff "$AI_FILE"
./compilar_launcher.sh "Grant AiActivity full Termux and root execution power"
