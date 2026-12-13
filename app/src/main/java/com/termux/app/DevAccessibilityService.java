package com.termux.app;

import android.accessibilityservice.AccessibilityService;
import android.content.Intent;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;

/**
 * Accesibilidad de Termux Dev. La pantalla solo se lee si es de esta app.
 * Las notificaciones se guardan en ~/.termux-dev/notificaciones.log con los codigos ocultos.
 */
public class DevAccessibilityService extends AccessibilityService {

    public static volatile DevAccessibilityService instance;

    private static final int MAX_CHARS = 30000;
    private static final int MAX_DEPTH = 40;

    @Override
    protected void onServiceConnected() {
        super.onServiceConnected();
        instance = this;
    }

    @Override
    public boolean onUnbind(Intent intent) {
        instance = null;
        return super.onUnbind(intent);
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        if (event.getEventType() != AccessibilityEvent.TYPE_NOTIFICATION_STATE_CHANGED) return;
        android.os.Parcelable data = event.getParcelableData();
        if (!(data instanceof android.app.Notification)) return; // los toasts no cuentan
        String pkg = String.valueOf(event.getPackageName());
        if (getPackageName().equals(pkg)) return;
        try {
            saveNotification(pkg, (android.app.Notification) data);
        } catch (Exception e) {
            android.util.Log.w("DevA11y", "No se pudo guardar la notificacion", e);
        }
    }

    private String lastNotification = "";

    private void saveNotification(String pkg, android.app.Notification n) throws java.io.IOException {
        java.io.File dir = new java.io.File(com.termux.shared.termux.TermuxConstants.TERMUX_HOME_DIR_PATH, ".termux-dev");
        if (new java.io.File(dir, "notis.off").exists()) return;
        if (!dir.isDirectory() && !dir.mkdirs()) return;
        CharSequence title = n.extras.getCharSequence(android.app.Notification.EXTRA_TITLE);
        CharSequence text = n.extras.getCharSequence(android.app.Notification.EXTRA_BIG_TEXT);
        if (text == null) text = n.extras.getCharSequence(android.app.Notification.EXTRA_TEXT);
        if (text == null) text = n.tickerText;
        if (title == null && text == null) return;
        String line = pkg + " | " + clean(title) + " | " + clean(text);
        if (line.equals(lastNotification)) return;
        lastNotification = line;
        java.io.File log = new java.io.File(dir, "notificaciones.log");
        if (log.length() > 200000) {
            log.renameTo(new java.io.File(dir, "notificaciones.log.1"));
        }
        String when = new java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.US).format(new java.util.Date());
        java.io.Writer w = new java.io.OutputStreamWriter(new java.io.FileOutputStream(log, true), "UTF-8");
        try {
            w.write(when + " | " + line + "\n");
        } finally {
            w.close();
        }
    }

    /** Una sola linea, y sin secuencias de 4 a 8 digitos (codigos de verificacion). */
    private static String clean(CharSequence c) {
        if (c == null) return "";
        String t = c.toString().replaceAll("\\s+", " ").trim();
        if (t.length() > 500) t = t.substring(0, 500);
        return t.replaceAll("(?<!\\d)\\d(?:[ -]?\\d){3,7}(?!\\d)", "[codigo oculto]");
    }

    @Override
    public void onInterrupt() {
    }

    /** Acciones globales del sistema (atras, inicio, recientes, bloquear...). */
    public boolean global(int action) {
        if (action >= 8 && android.os.Build.VERSION.SDK_INT < 28) return false;
        return performGlobalAction(action);
    }

    /** Devuelve el texto visible de Termux, o null si Termux no esta al frente. */
    public String readScreen() {
        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root == null) return null;
        CharSequence pkg = root.getPackageName();
        if (pkg == null || !getPackageName().equals(pkg.toString())) {
            root.recycle();
            return null;
        }
        StringBuilder sb = new StringBuilder();
        collect(root, sb, 0);
        root.recycle();
        return sb.toString();
    }

    private void collect(AccessibilityNodeInfo node, StringBuilder sb, int depth) {
        if (node == null || depth > MAX_DEPTH || sb.length() > MAX_CHARS) return;
        CharSequence t = node.getText();
        if (t == null || t.length() == 0) t = node.getContentDescription();
        if (t != null && t.length() > 0) {
            sb.append(t).append('\n');
        }
        int n = node.getChildCount();
        for (int i = 0; i < n; i++) {
            AccessibilityNodeInfo c = node.getChild(i);
            if (c != null) {
                collect(c, sb, depth + 1);
                c.recycle();
            }
        }
    }
}
