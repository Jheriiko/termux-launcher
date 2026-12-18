package com.termux.app;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.List;
import java.util.Locale;
import java.util.Properties;

/**
 * Pide a la IA de Termux (la configurada con: tdev ia ...) el texto de una respuesta.
 * Solo genera texto: no ejecuta comandos ni acciones, asi un mensaje ajeno no puede controlar el telefono.
 */
final class AutoReplyAi {

    private AutoReplyAi() {
    }

    /** hist: pares {rol, texto} con rol "user" o "assistant"; debe terminar en "user". */
    static String reply(String system, List<String[]> hist) throws Exception {
        File f = new File(com.termux.shared.termux.TermuxConstants.TERMUX_HOME_DIR_PATH, ".termux-dev/ia.conf");
        Properties p = new Properties();
        if (f.exists()) {
            InputStreamReader r = new InputStreamReader(new FileInputStream(f), "UTF-8");
            try {
                p.load(r);
            } finally {
                r.close();
            }
        }
        String prov = p.getProperty("proveedor", "openai").trim().toLowerCase(Locale.ROOT);
        String key = p.getProperty("clave", "").trim();
        if (key.length() == 0) throw new Exception("la IA no tiene clave (usa: tdev ia clave TU_CLAVE)");
        String model = p.getProperty("modelo", "").trim();
        String custom = p.getProperty("url", "").trim();
        while (custom.endsWith("/")) custom = custom.substring(0, custom.length() - 1);

        String out;
        if ("claude".equals(prov)) {
            if (model.length() == 0) model = "claude-sonnet-4-5";
            JSONObject body = new JSONObject();
            body.put("model", model);
            body.put("max_tokens", 600);
            body.put("system", system);
            JSONArray msgs = new JSONArray();
            for (String[] m : hist) msgs.put(new JSONObject().put("role", m[0]).put("content", m[1]));
            body.put("messages", msgs);
            String url = custom.length() > 0 ? custom : "https://api.anthropic.com/v1/messages";
            JSONObject r = new JSONObject(post(url, new String[][]{{"x-api-key", key}, {"anthropic-version", "2023-06-01"}}, body.toString()));
            JSONArray c = r.getJSONArray("content");
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < c.length(); i++) {
                JSONObject b = c.getJSONObject(i);
                if ("text".equals(b.optString("type"))) sb.append(b.optString("text"));
            }
            out = sb.toString();
        } else if ("gemini".equals(prov)) {
            if (model.length() == 0) model = "gemini-2.0-flash";
            JSONObject body = new JSONObject();
            JSONObject sys = new JSONObject();
            sys.put("parts", new JSONArray().put(new JSONObject().put("text", system)));
            body.put("systemInstruction", sys);
            JSONArray contents = new JSONArray();
            for (String[] m : hist) {
                JSONObject o = new JSONObject();
                o.put("role", "assistant".equals(m[0]) ? "model" : "user");
                o.put("parts", new JSONArray().put(new JSONObject().put("text", m[1])));
                contents.put(o);
            }
            body.put("contents", contents);
            String url = "https://generativelanguage.googleapis.com/v1beta/models/" + model + ":generateContent";
            JSONObject r = new JSONObject(post(url, new String[][]{{"x-goog-api-key", key}}, body.toString()));
            JSONArray parts = r.getJSONArray("candidates").getJSONObject(0).getJSONObject("content").getJSONArray("parts");
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < parts.length(); i++) sb.append(parts.getJSONObject(i).optString("text"));
            out = sb.toString();
        } else {
            String base = custom;
            if (base.length() == 0) {
                if ("nvidia".equals(prov)) base = "https://integrate.api.nvidia.com/v1";
                else if ("openrouter".equals(prov)) base = "https://openrouter.ai/api/v1";
                else base = "https://api.openai.com/v1";
            }
            if (model.length() == 0) {
                if ("nvidia".equals(prov)) model = "meta/llama-3.1-70b-instruct";
                else if ("openrouter".equals(prov)) model = "openai/gpt-4o-mini";
                else model = "gpt-4o-mini";
            }
            JSONObject body = new JSONObject();
            body.put("model", model);
            body.put("temperature", 0.5);
            JSONArray msgs = new JSONArray();
            msgs.put(new JSONObject().put("role", "system").put("content", system));
            for (String[] m : hist) msgs.put(new JSONObject().put("role", m[0]).put("content", m[1]));
            body.put("messages", msgs);
            JSONObject r = new JSONObject(post(base + "/chat/completions", new String[][]{{"Authorization", "Bearer " + key}}, body.toString()));
            out = r.getJSONArray("choices").getJSONObject(0).getJSONObject("message").getString("content");
        }
        out = out == null ? "" : out.trim();
        if (out.length() > 1200) out = out.substring(0, 1200);
        if (out.length() == 0) throw new Exception("la IA devolvio una respuesta vacia");
        return out;
    }

    private static String post(String urlStr, String[][] headers, String body) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(urlStr).openConnection();
        c.setConnectTimeout(20000);
        c.setReadTimeout(60000);
        c.setRequestMethod("POST");
        c.setDoOutput(true);
        c.setRequestProperty("Content-Type", "application/json");
        for (String[] h : headers) c.setRequestProperty(h[0], h[1]);
        OutputStream os = c.getOutputStream();
        os.write(body.getBytes("UTF-8"));
        os.close();
        int code = c.getResponseCode();
        InputStream is = code >= 400 ? c.getErrorStream() : c.getInputStream();
        String s = "";
        if (is != null) {
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = is.read(buf)) > 0) bo.write(buf, 0, n);
            is.close();
            s = bo.toString("UTF-8");
        }
        if (code >= 400) throw new Exception("HTTP " + code + ": " + (s.length() > 200 ? s.substring(0, 200) : s));
        return s;
    }
}
