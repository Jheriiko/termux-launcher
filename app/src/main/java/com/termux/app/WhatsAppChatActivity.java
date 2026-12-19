package com.termux.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;

public class WhatsAppChatActivity extends Activity {
    private static final String API_BASE = "http://127.0.0.1:8787";
    private static final int C_BG = Color.parseColor("#0B141A");
    private static final int C_HEADER = Color.parseColor("#1F2C34");
    private static final int C_CARD = Color.parseColor("#111B21");
    private static final int C_IN = Color.parseColor("#202C33");
    private static final int C_OUT_AI = Color.parseColor("#005C4B");
    private static final int C_OUT_ME = Color.parseColor("#0E7C66");
    private static final int C_ACCENT = Color.parseColor("#00A884");
    private static final int C_TEXT = Color.parseColor("#E9EDEF");
    private static final int C_SUB = Color.parseColor("#8696A0");
    private static final int C_NAV = Color.parseColor("#263340");

    private LinearLayout listScreen, chatScreen, listContainer, msgContainer;
    private ScrollView msgScroll;
    private TextView statusTxt, chatTitle, chatModeBtn;
    private EditText inputBox;
    private String activeChatId = null;
    private boolean activeAutoAi = true, running = false;
    private float swipeStartX = 0f, swipeStartY = 0f;
    private final Handler handler = new Handler(Looper.getMainLooper());

    private final Runnable poller = new Runnable() {
        @Override
        public void run() {
            if (!running) return;
            if (activeChatId == null) loadChats();
            else loadMessages(activeChatId, false);
            handler.postDelayed(this, 4000);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(C_BG);

        LinearLayout navBar = new LinearLayout(this);
        navBar.setOrientation(LinearLayout.HORIZONTAL);
        navBar.setPadding(dp(8), dp(8), dp(8), dp(6));
        navBar.setBackgroundColor(C_HEADER);
        navBar.addView(makeChip("Inicio", C_NAV, v -> goTo(HomeActivity.class, false)), navLp());
        navBar.addView(makeChip("IA", C_NAV, v -> goTo(AiActivity.class, true)), navLp());
        navBar.addView(makeChip("Auto", C_NAV, v -> goTo(AutoReplyActivity.class, true)), navLp());
        navBar.addView(makeChip("WA", C_ACCENT, v -> showList()), navLp());
        root.addView(navBar, new LinearLayout.LayoutParams(-1, -2));

        buildListScreen();
        buildChatScreen();
        root.addView(listScreen, new LinearLayout.LayoutParams(-1, 0, 1f));
        root.addView(chatScreen, new LinearLayout.LayoutParams(-1, 0, 1f));
        chatScreen.setVisibility(View.GONE);
        setContentView(root);
    }

    @Override protected void onResume() { super.onResume(); running = true; handler.removeCallbacks(poller); handler.post(poller); }
    @Override protected void onPause() { running = false; handler.removeCallbacks(poller); super.onPause(); }
    @Override protected void onDestroy() { running = false; handler.removeCallbacks(poller); super.onDestroy(); }
    @Override public void onBackPressed() { if (activeChatId != null) showList(); else super.onBackPressed(); }

    @Override
    public boolean dispatchTouchEvent(MotionEvent ev) {
        if (ev.getActionMasked() == MotionEvent.ACTION_DOWN) {
            swipeStartX = ev.getX();
            swipeStartY = ev.getY();
        } else if (ev.getActionMasked() == MotionEvent.ACTION_UP) {
            float dx = ev.getX() - swipeStartX, dy = ev.getY() - swipeStartY;
            float minSwipe = 75f * getResources().getDisplayMetrics().density;
            if (activeChatId == null && Math.abs(dx) > minSwipe && Math.abs(dx) > Math.abs(dy) * 1.6f) {
                if (dx > 0) goTo(AutoReplyActivity.class, true);
                else goTo(HomeActivity.class, false);
                return true;
            }
        }
        return super.dispatchTouchEvent(ev);
    }

    private void buildListScreen() {
        listScreen = new LinearLayout(this);
        listScreen.setOrientation(LinearLayout.VERTICAL);
        listScreen.setBackgroundColor(C_CARD);

        LinearLayout hdr = new LinearLayout(this);
        hdr.setOrientation(LinearLayout.HORIZONTAL);
        hdr.setGravity(Gravity.CENTER_VERTICAL);
        hdr.setPadding(dp(14), dp(10), dp(10), dp(10));
        hdr.setBackgroundColor(C_BG);

        LinearLayout titleBox = new LinearLayout(this);
        titleBox.setOrientation(LinearLayout.VERTICAL);
        TextView t = new TextView(this);
        t.setText("WhatsApp Bot");
        t.setTextColor(C_TEXT);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 19);
        t.setTypeface(null, Typeface.BOLD);
        statusTxt = new TextView(this);
        statusTxt.setText("Conectando a Termux...");
        statusTxt.setTextColor(C_SUB);
        statusTxt.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        titleBox.addView(t);
        titleBox.addView(statusTxt);
        hdr.addView(titleBox, new LinearLayout.LayoutParams(0, -2, 1f));

        LinearLayout.LayoutParams pLp = new LinearLayout.LayoutParams(-2, -2);
        pLp.setMargins(dp(4), 0, dp(4), 0);
        hdr.addView(makeSmallBtn("Prompt", C_IN, v -> openPromptDialog()), pLp);
        hdr.addView(makeSmallBtn("Refrescar", C_ACCENT, v -> loadChats()), new LinearLayout.LayoutParams(-2, -2));
        listScreen.addView(hdr, new LinearLayout.LayoutParams(-1, -2));

        ScrollView sv = new ScrollView(this);
        listContainer = new LinearLayout(this);
        listContainer.setOrientation(LinearLayout.VERTICAL);
        listContainer.setPadding(dp(8), dp(6), dp(8), dp(16));
        sv.addView(listContainer);
        listScreen.addView(sv, new LinearLayout.LayoutParams(-1, 0, 1f));
    }

    private void buildChatScreen() {
        chatScreen = new LinearLayout(this);
        chatScreen.setOrientation(LinearLayout.VERTICAL);
        chatScreen.setBackgroundColor(C_BG);

        LinearLayout hdr = new LinearLayout(this);
        hdr.setOrientation(LinearLayout.HORIZONTAL);
        hdr.setGravity(Gravity.CENTER_VERTICAL);
        hdr.setPadding(dp(10), dp(8), dp(10), dp(8));
        hdr.setBackgroundColor(C_HEADER);

        TextView back = new TextView(this);
        back.setText("<");
        back.setTextColor(C_TEXT);
        back.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20);
        back.setTypeface(null, Typeface.BOLD);
        back.setPadding(dp(8), dp(4), dp(12), dp(4));
        back.setOnClickListener(v -> showList());
        hdr.addView(back);

        chatTitle = new TextView(this);
        chatTitle.setText("Chat");
        chatTitle.setTextColor(C_TEXT);
        chatTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        chatTitle.setTypeface(null, Typeface.BOLD);
        chatTitle.setSingleLine(true);
        chatTitle.setEllipsize(TextUtils.TruncateAt.END);
        hdr.addView(chatTitle, new LinearLayout.LayoutParams(0, -2, 1f));

        chatModeBtn = makeSmallBtn("IA ON", C_OUT_AI, v -> toggleChatMode());
        hdr.addView(chatModeBtn, new LinearLayout.LayoutParams(-2, -2));
        chatScreen.addView(hdr, new LinearLayout.LayoutParams(-1, -2));

        msgScroll = new ScrollView(this);
        msgContainer = new LinearLayout(this);
        msgContainer.setOrientation(LinearLayout.VERTICAL);
        msgContainer.setPadding(dp(10), dp(8), dp(10), dp(8));
        msgScroll.addView(msgContainer);
        chatScreen.addView(msgScroll, new LinearLayout.LayoutParams(-1, 0, 1f));

        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(dp(8), dp(6), dp(8), dp(8));
        bar.setBackgroundColor(C_BG);

        inputBox = new EditText(this);
        inputBox.setHint("Escribe un mensaje manual...");
        inputBox.setHintTextColor(C_SUB);
        inputBox.setTextColor(C_TEXT);
        inputBox.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        inputBox.setPadding(dp(14), dp(10), dp(14), dp(10));
        inputBox.setBackground(roundRect(C_IN, 22));
        bar.addView(inputBox, new LinearLayout.LayoutParams(0, -2, 1f));

        LinearLayout.LayoutParams sLp = new LinearLayout.LayoutParams(-2, -2);
        sLp.setMargins(dp(8), 0, 0, 0);
        bar.addView(makeSmallBtn("Enviar", C_ACCENT, v -> sendManual()), sLp);
        chatScreen.addView(bar, new LinearLayout.LayoutParams(-1, -2));
    }

    private void showList() {
        activeChatId = null;
        chatScreen.setVisibility(View.GONE);
        listScreen.setVisibility(View.VISIBLE);
        loadChats();
    }

    private void openChat(String id, String name, boolean autoAi) {
        activeChatId = id;
        activeAutoAi = autoAi;
        chatTitle.setText(TextUtils.isEmpty(name) ? id : name);
        updateModeBtn();
        listScreen.setVisibility(View.GONE);
        chatScreen.setVisibility(View.VISIBLE);
        loadMessages(id, true);
    }

    private void updateModeBtn() {
        chatModeBtn.setText(activeAutoAi ? "IA ON" : "Manual");
        chatModeBtn.setBackground(roundRect(activeAutoAi ? C_OUT_AI : Color.parseColor("#B45309"), 16));
    }

    private void loadChats() {
        new Thread(() -> {
            final String resp = httpGet(API_BASE + "/api/chats");
            handler.post(() -> {
                if (resp == null) {
                    statusTxt.setText("Offline: inicia wa-cloud-ctl en Termux");
                    statusTxt.setTextColor(Color.parseColor("#F59E0B"));
                    return;
                }
                try {
                    JSONArray arr = new JSONObject(resp).optJSONArray("chats");
                    int total = arr == null ? 0 : arr.length();
                    statusTxt.setText("Online - " + total + " chats");
                    statusTxt.setTextColor(C_ACCENT);
                    listContainer.removeAllViews();
                    if (total == 0) {
                        TextView empty = new TextView(WhatsAppChatActivity.this);
                        empty.setText("Aun no hay conversaciones guardadas.");
                        empty.setTextColor(C_SUB);
                        empty.setPadding(dp(14), dp(24), dp(14), dp(14));
                        listContainer.addView(empty);
                        return;
                    }
                    for (int i = 0; i < total; i++) {
                        JSONObject c = arr.getJSONObject(i);
                        final String id = c.optString("id", ""), name = c.optString("name", id);
                        final String last = c.optString("last_text", ""), time = c.optString("last_time", "");
                        final boolean autoAi = c.optBoolean("auto_ai", true);

                        LinearLayout row = new LinearLayout(WhatsAppChatActivity.this);
                        row.setOrientation(LinearLayout.VERTICAL);
                        row.setPadding(dp(14), dp(12), dp(14), dp(12));
                        row.setBackground(roundRect(C_IN, 12));
                        LinearLayout.LayoutParams rLp = new LinearLayout.LayoutParams(-1, -2);
                        rLp.setMargins(0, dp(3), 0, dp(3));

                        LinearLayout top = new LinearLayout(WhatsAppChatActivity.this);
                        top.setGravity(Gravity.CENTER_VERTICAL);
                        TextView tvName = new TextView(WhatsAppChatActivity.this);
                        tvName.setText(TextUtils.isEmpty(name) ? id : name);
                        tvName.setTextColor(C_TEXT);
                        tvName.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
                        tvName.setTypeface(null, Typeface.BOLD);
                        top.addView(tvName, new LinearLayout.LayoutParams(0, -2, 1f));

                        TextView badge = new TextView(WhatsAppChatActivity.this);
                        badge.setText(autoAi ? "IA" : "Manual");
                        badge.setTextColor(Color.WHITE);
                        badge.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
                        badge.setPadding(dp(8), dp(2), dp(8), dp(2));
                        badge.setBackground(roundRect(autoAi ? C_OUT_AI : Color.parseColor("#B45309"), 10));
                        top.addView(badge);

                        LinearLayout bot = new LinearLayout(WhatsAppChatActivity.this);
                        bot.setPadding(0, dp(4), 0, 0);
                        TextView tvLast = new TextView(WhatsAppChatActivity.this);
                        tvLast.setText(last);
                        tvLast.setTextColor(C_SUB);
                        tvLast.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
                        tvLast.setSingleLine(true);
                        tvLast.setEllipsize(TextUtils.TruncateAt.END);
                        bot.addView(tvLast, new LinearLayout.LayoutParams(0, -2, 1f));

                        TextView tvTime = new TextView(WhatsAppChatActivity.this);
                        tvTime.setText(time);
                        tvTime.setTextColor(C_SUB);
                        tvTime.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
                        bot.addView(tvTime);

                        row.addView(top);
                        row.addView(bot);
                        row.setOnClickListener(v -> openChat(id, name, autoAi));
                        listContainer.addView(row, rLp);
                    }
                } catch (Exception e) {
                    statusTxt.setText("Error leyendo chats");
                }
            });
        }).start();
    }

    private void loadMessages(final String chatId, final boolean scrollDown) {
        new Thread(() -> {
            String enc = chatId;
            try { enc = URLEncoder.encode(chatId, "UTF-8"); } catch (Exception ignored) {}
            final String resp = httpGet(API_BASE + "/api/messages?chat=" + enc);
            handler.post(() -> {
                if (resp == null || !chatId.equals(activeChatId)) return;
                try {
                    JSONObject obj = new JSONObject(resp);
                    activeAutoAi = obj.optBoolean("auto_ai", true);
                    updateModeBtn();
                    JSONArray arr = obj.optJSONArray("messages");
                    msgContainer.removeAllViews();
                    if (arr != null) {
                        for (int i = 0; i < arr.length(); i++) {
                            JSONObject m = arr.getJSONObject(i);
                            addBubble(m.optString("role", "in"), m.optString("text", ""), m.optString("time", ""));
                        }
                    }
                    if (scrollDown) msgScroll.post(() -> msgScroll.fullScroll(View.FOCUS_DOWN));
                } catch (Exception ignored) {}
            });
        }).start();
    }

    private void addBubble(String role, String text, String time) {
        boolean isOut = "ai".equals(role) || "me".equals(role);
        LinearLayout wrap = new LinearLayout(this);
        wrap.setGravity(isOut ? Gravity.END : Gravity.START);
        LinearLayout.LayoutParams wLp = new LinearLayout.LayoutParams(-1, -2);
        wLp.setMargins(0, dp(3), 0, dp(3));

        LinearLayout b = new LinearLayout(this);
        b.setOrientation(LinearLayout.VERTICAL);
        b.setPadding(dp(12), dp(8), dp(12), dp(6));
        b.setBackground(roundRect(isOut ? ("me".equals(role) ? C_OUT_ME : C_OUT_AI) : C_IN, 12));

        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextColor(C_TEXT);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        tv.setMaxWidth(dp(260));
        b.addView(tv);

        TextView meta = new TextView(this);
        meta.setText(("me".equals(role) ? "Tu - " : ("ai".equals(role) ? "IA - " : "")) + time);
        meta.setTextColor(Color.parseColor("#B0BEC5"));
        meta.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10);
        meta.setGravity(Gravity.END);
        b.addView(meta);

        wrap.addView(b);
        msgContainer.addView(wrap, wLp);
    }

    private void toggleChatMode() {
        if (activeChatId == null) return;
        final boolean target = !activeAutoAi;
        new Thread(() -> {
            try {
                JSONObject body = new JSONObject().put("chat", activeChatId).put("auto_ai", target);
                final String resp = httpPost(API_BASE + "/api/mode", body.toString());
                handler.post(() -> {
                    if (resp != null) {
                        activeAutoAi = target;
                        updateModeBtn();
                        toast(target ? "IA activada" : "Modo manual activado");
                    } else {
                        toast("No se pudo conectar con wa-cloud-ctl");
                    }
                });
            } catch (Exception ignored) {}
        }).start();
    }

    private void sendManual() {
        if (activeChatId == null) return;
        final String text = inputBox.getText().toString().trim();
        if (text.isEmpty()) return;
        inputBox.setText("");
        new Thread(() -> {
            try {
                JSONObject body = new JSONObject().put("to", activeChatId).put("text", text);
                final String resp = httpPost(API_BASE + "/api/send", body.toString());
                handler.post(() -> {
                    if (resp != null) loadMessages(activeChatId, true);
                    else toast("Error enviando por Cloud API");
                });
            } catch (Exception ignored) {}
        }).start();
    }

    private void openPromptDialog() {
        new Thread(() -> {
            final String resp = httpGet(API_BASE + "/api/prompt");
            String cur = "";
            try { if (resp != null) cur = new JSONObject(resp).optString("prompt", ""); } catch (Exception ignored) {}
            final String init = cur;
            handler.post(() -> {
                final EditText et = new EditText(WhatsAppChatActivity.this);
                et.setText(init);
                et.setMinLines(4);
                et.setMaxLines(10);
                new AlertDialog.Builder(WhatsAppChatActivity.this)
                    .setTitle("Personalidad WhatsApp IA")
                    .setView(et)
                    .setPositiveButton("Guardar", (DialogInterface d, int w) -> new Thread(() -> {
                        try {
                            final String r = httpPost(API_BASE + "/api/prompt",
                                new JSONObject().put("prompt", et.getText().toString().trim()).toString());
                            handler.post(() -> toast(r != null ? "Prompt guardado" : "Error guardando prompt"));
                        } catch (Exception ignored) {}
                    }).start())
                    .setNegativeButton("Cancelar", null)
                    .show();
            });
        }).start();
    }

    private String httpGet(String urlStr) {
        HttpURLConnection c = null;
        try {
            c = (HttpURLConnection) new URL(urlStr).openConnection();
            c.setConnectTimeout(3000);
            c.setReadTimeout(4000);
            if (c.getResponseCode() >= 200 && c.getResponseCode() < 300) return readStream(c.getInputStream());
        } catch (Exception ignored) {} finally { if (c != null) c.disconnect(); }
        return null;
    }

    private String httpPost(String urlStr, String jsonBody) {
        HttpURLConnection c = null;
        try {
            c = (HttpURLConnection) new URL(urlStr).openConnection();
            c.setRequestMethod("POST");
            c.setDoOutput(true);
            c.setConnectTimeout(4000);
            c.setReadTimeout(8000);
            c.setRequestProperty("Content-Type", "application/json");
            OutputStream os = c.getOutputStream();
            os.write(jsonBody.getBytes("UTF-8"));
            os.flush();
            os.close();
            if (c.getResponseCode() >= 200 && c.getResponseCode() < 300) return readStream(c.getInputStream());
        } catch (Exception ignored) {} finally { if (c != null) c.disconnect(); }
        return null;
    }

    private String readStream(InputStream is) throws Exception {
        BufferedReader br = new BufferedReader(new InputStreamReader(is, "UTF-8"));
        StringBuilder sb = new StringBuilder();
        String line;
        while ((line = br.readLine()) != null) sb.append(line);
        br.close();
        return sb.toString();
    }

    private void goTo(Class<?> cls, boolean left) {
        Intent i = new Intent(this, cls);
        i.addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT);
        startActivity(i);
        if (left) overridePendingTransition(android.R.anim.slide_in_left, android.R.anim.slide_out_right);
    }

    private TextView makeChip(String text, int bg, View.OnClickListener l) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextColor(Color.WHITE);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        tv.setTypeface(null, Typeface.BOLD);
        tv.setGravity(Gravity.CENTER);
        tv.setPadding(dp(6), dp(8), dp(6), dp(8));
        tv.setBackground(roundRect(bg, 16));
        tv.setOnClickListener(l);
        return tv;
    }

    private TextView makeSmallBtn(String text, int bg, View.OnClickListener l) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextColor(Color.WHITE);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        tv.setTypeface(null, Typeface.BOLD);
        tv.setPadding(dp(12), dp(7), dp(12), dp(7));
        tv.setBackground(roundRect(bg, 14));
        tv.setOnClickListener(l);
        return tv;
    }

    private LinearLayout.LayoutParams navLp() {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1f);
        lp.setMargins(dp(3), 0, dp(3), 0);
        return lp;
    }

    private GradientDrawable roundRect(int color, int radiusDp) {
        GradientDrawable gd = new GradientDrawable();
        gd.setColor(color);
        gd.setCornerRadius(dp(radiusDp));
        return gd;
    }

    private int dp(int v) { return Math.round(v * getResources().getDisplayMetrics().density); }
    private void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_SHORT).show(); }
}
