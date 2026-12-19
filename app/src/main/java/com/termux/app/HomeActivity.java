package com.termux.app;
import android.app.ActivityManager;
import android.content.Context;
import java.text.SimpleDateFormat;
import java.util.Date;

import android.widget.ScrollView;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.content.pm.ResolveInfo;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.net.ConnectivityManager;
import android.net.NetworkInfo;
import android.net.Uri;
import android.os.BatteryManager;
import android.os.Bundle;
import android.os.Handler;
import android.provider.Settings;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.DragEvent;
import android.view.GestureDetector;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.AdapterView;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.GridView;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextClock;
import android.widget.TextView;
import android.widget.Toast;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Escritorio estilo Windows 11 (v19, configurable con tdev): iconos arrastrables, carpetas, widget de reloj y clima,
 * recientes, modo claro, ajustes rapidos, bandeja con bateria y red, y atajos de teclado.
 */
public class HomeActivity extends Activity {

    private static final String PREFS = "directoria_home";
    private static final String KEY_PINS = "pins";
    private static final String KEY_ORDER = "order";
    private static final String KEY_FOLDERS = "folders";
    private static final String KEY_RECENT = "recent";
    private static final String KEY_THEME = "theme";
    private static final String KEY_ICON = "iconsize";
    private static final String KEY_HINT = "hint_v19";
    private static final String KEY_LIGHT = "light";
    private static final String KEY_WIDGET = "widget_on";
    private static final String KEY_WTXT = "weather_txt";
    private static final String KEY_WTIME = "weather_time";
    private static final String DEFAULT_PIN = "com.anthropic.claude";
    private static final String PKG_TERMINAL = "__terminal__";
    private static final String PKG_SETTINGS = "__settings__";
    private static final int TASKBAR_H = 52;
    private static final int MAX_RECENTS = 8;

    private static final int[][] THEMES = new int[][]{
            {0xFF0B2F7A, 0xFF1C7BD6, 0xFF7CCBF5},
            {0xFF1B1B2F, 0xFF3D2C6B, 0xFF8E54E9},
            {0xFF0F3D2E, 0xFF1E8449, 0xFF82E0AA},
            {0xFF4A1C1C, 0xFFC0392B, 0xFFF5B041},
            {0xFF111111, 0xFF2C3E50, 0xFF566573},
            {0xFF0A1F44, 0xFF00A8A8, 0xFFE0F7FA}
    };
    private static final String[] THEME_NAMES = new String[]{
            "Azul Windows", "Violeta", "Bosque", "Atardecer", "Grafito", "Océano"
    };
    private static final int[] ICON_SIZES = new int[]{44, 52, 64};
    private static final String[] ICON_NAMES = new String[]{
            "Pequeño", "Mediano", "Grande"
    };

    private static class AppEntry {
        String label;
        String pkg;
        String token;
        Drawable icon;
        boolean folder;
        String folderId;
        int cat = -1;
    }

    private static class Folder {
        String id;
        String name;
        List<String> pkgs = new ArrayList<String>();
    }

    private interface TextCb {
        void done(String s);
    }

    private final List<AppEntry> all = new ArrayList<AppEntry>();
    private final List<AppEntry> shown = new ArrayList<AppEntry>();
    private final List<AppEntry> desk = new ArrayList<AppEntry>();
    private final List<String> order = new ArrayList<String>();
    private final List<Folder> folders = new ArrayList<Folder>();
    private final List<String> recents = new ArrayList<String>();

    private AppEntry terminalEntry;
    private AppEntry settingsEntry;

    private AppAdapter startAdapter;
    private AppAdapter deskAdapter;
    private GridView desktop;
    private FrameLayout.LayoutParams desktopLp;
    private LinearLayout taskbarPins;
    private LinearLayout pinsRow;
    private LinearLayout recentsRow;
    private TextView recentsLabel;
    private HorizontalScrollView recentsScroll;
    private LinearLayout startMenu;
    private LinearLayout quickPanel;
    private LinearLayout widget;
    private TextView weatherText;
    private EditText search;
    private FrameLayout root;
    private TextView netText;
    private TextView batText;
    private AlertDialog folderDialog;

    private int theme = 0;
    private int iconIdx = 1;
    private boolean light = false;
    private boolean widgetOn = true;

    // Interfaz v40 (se configura con tdev dock, blur, radio y fuente)
    private boolean dockFloat = true;
    private boolean blurOn = true;
    private int radiusM = 14;
    private float fontScale = 1f;
    private boolean startClosing = false;
    private boolean weatherBusy = false;
    private String dragToken = null;

    // Teclado fisico
    private GridView startGrid;
    private int kbIndex = 0;
    private boolean kbActive = false;
    private boolean metaHeld = false;
    private boolean metaUsed = false;

    // Paleta (cambia con el modo claro)
    private int cPanel;
    private int cStroke;
    private int cField;
    private int cText;
    private int cSub;
    private int cHint;
    private int cTaskbar;
    private int cLogo;
    private int cWidgetBg;

    // ---- v45: insignias, categorias, widgets de Android y atajos ----
    private static final int AW_HOST_ID = 1045;
    private static final int REQ_AW_BIND = 4501;
    private static final int REQ_AW_CONFIG = 4502;
    private static final String KEY_AWIDS = "awids";
    private android.appwidget.AppWidgetManager awm;
    private android.appwidget.AppWidgetHost awh;
    private HorizontalScrollView awStrip;
    private LinearLayout awRow;
    private boolean awBuilt = false;
    private int awPendingId = -1;
    private int catSel = 0;
    private final List<TextView> catChips = new ArrayList<TextView>();
    private int lastBadgeVer = -1;

    /** Dibuja el icono con un globo rojo con el numero de notificaciones sin leer. */
    private static class BadgeDrawable extends Drawable {
        private final Drawable base;
        private final int count;
        private final Paint bg = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint tx = new Paint(Paint.ANTI_ALIAS_FLAG);

        BadgeDrawable(Drawable base, int count) {
            this.base = base;
            this.count = count;
            bg.setColor(0xFFE53935);
            tx.setColor(Color.WHITE);
            tx.setTypeface(Typeface.DEFAULT_BOLD);
            tx.setTextAlign(Paint.Align.CENTER);
        }

        @Override
        public void draw(Canvas c) {
            android.graphics.Rect b = getBounds();
            android.graphics.Rect old = base.copyBounds();
            base.setBounds(b);
            base.draw(c);
            base.setBounds(old);
            float r = Math.max(b.width(), b.height()) * 0.21f;
            String s = count > 99 ? "99+" : String.valueOf(count);
            float halfW = s.length() > 2 ? r * 1.5f : (s.length() > 1 ? r * 1.2f : r);
            float cx = b.right - halfW * 0.75f;
            float cy = b.top + r * 0.8f;
            c.drawRoundRect(new RectF(cx - halfW, cy - r, cx + halfW, cy + r), r, r, bg);
            tx.setTextSize(r * (s.length() > 1 ? 1.05f : 1.3f));
            Paint.FontMetrics fm = tx.getFontMetrics();
            c.drawText(s, cx, cy - (fm.ascent + fm.descent) / 2f, tx);
        }

        @Override
        public void setAlpha(int a) {
        }

        @Override
        public void setColorFilter(android.graphics.ColorFilter f) {
        }

        @Override
        public int getOpacity() {
            return android.graphics.PixelFormat.TRANSLUCENT;
        }

        @Override
        public int getIntrinsicWidth() {
            return base.getIntrinsicWidth();
        }

        @Override
        public int getIntrinsicHeight() {
            return base.getIntrinsicHeight();
        }
    }

    private int badgeOf(String pkg) {
        if (pkg == null || pkg.startsWith("__") || pkg.startsWith("f:")) return 0;
        Integer n = AutoReplyService.BADGES.get(pkg);
        return n == null ? 0 : n.intValue();
    }

    private Drawable iconFor(AppEntry e) {
        int n = e.folder ? 0 : badgeOf(e.pkg);
        return n > 0 ? new BadgeDrawable(e.icon, n) : e.icon;
    }

    private void refreshTiles(ViewGroup g) {
        if (g == null) return;
        for (int i = 0; i < g.getChildCount(); i++) {
            View ch = g.getChildAt(i);
            Object tg = ch.getTag();
            if (!(tg instanceof AppEntry)) continue;
            AppEntry te = (AppEntry) tg;
            if (ch instanceof ImageView) {
                ((ImageView) ch).setImageDrawable(iconFor(te));
            } else if (ch instanceof LinearLayout && ((LinearLayout) ch).getChildCount() > 0
                    && ((LinearLayout) ch).getChildAt(0) instanceof ImageView) {
                ((ImageView) ((LinearLayout) ch).getChildAt(0)).setImageDrawable(iconFor(te));
            }
        }
    }

    /** Se llama cada 5 s: solo toca la pantalla si cambio el conteo de notificaciones. */
    private void refreshBadges() {
        int v = AutoReplyService.badgeVer;
        if (v == lastBadgeVer) return;
        lastBadgeVer = v;
        if (iosRow != null) { refreshTiles(iosRow); refreshTiles(iosDock); }
        if (deskAdapter != null) deskAdapter.notifyDataSetChanged();
        if (startAdapter != null) startAdapter.notifyDataSetChanged();
        refreshTiles(taskbarPins);
        refreshTiles(pinsRow);
        refreshTiles(recentsRow);
    }

    private int catGroup(int c) {
        if (c == 4) return 1;                 // social
        if (c == 0) return 2;                 // juegos
        if (c == 1 || c == 2 || c == 3) return 3; // audio, video, imagen
        if (c == 7) return 4;                 // productividad
        return 5;                             // otras
    }

    private View catBar() {
        HorizontalScrollView hs = new HorizontalScrollView(this);
        hs.setHorizontalScrollBarEnabled(false);
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setPadding(0, dp(8), 0, dp(2));
        String[] names = new String[]{"Todas", "Sociales", "Juegos", "Multimedia", "Trabajo", "Otras"};
        catChips.clear();
        for (int i = 0; i < names.length; i++) {
            final int idx = i;
            TextView tv = new TextView(this);
            tv.setText(names[i]);
            tv.setTextSize(fs(12));
            tv.setPadding(dp(12), dp(6), dp(12), dp(6));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.rightMargin = dp(6);
            tv.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    catSel = idx;
                    styleChips();
                    applyFilter();
                }
            });
            catChips.add(tv);
            row.addView(tv, lp);
        }
        hs.addView(row);
        styleChips();
        return hs;
    }

    private void styleChips() {
        for (int i = 0; i < catChips.size(); i++) {
            TextView tv = catChips.get(i);
            boolean on = i == catSel;
            GradientDrawable g = new GradientDrawable();
            g.setCornerRadius(dp(16));
            g.setColor(on ? cLogo : cField);
            tv.setBackground(g);
            tv.setTextColor(on ? (light ? Color.WHITE : Color.parseColor("#06202F")) : cText);
        }
    }

    // ---------------- Widgets de Android (AppWidgetHost) ----------------

    private List<Integer> awIds() {
        List<Integer> l = new ArrayList<Integer>();
        String s = prefs().getString(KEY_AWIDS, "");
        for (String p : s.split(",")) {
            if (p.length() == 0) continue;
            try {
                l.add(Integer.valueOf(p));
            } catch (Exception ignored) {
            }
        }
        return l;
    }

    private void saveAwIds(List<Integer> l) {
        StringBuilder sb = new StringBuilder();
        for (Integer i : l) {
            if (sb.length() > 0) sb.append(',');
            sb.append(i.intValue());
        }
        prefs().edit().putString(KEY_AWIDS, sb.toString()).apply();
        awBuilt = false;
    }

    private void rebuildWidgets() {
        if (awRow == null || awm == null || awh == null) return;
        awRow.removeAllViews();
        List<Integer> ids = awIds();
        List<Integer> okIds = new ArrayList<Integer>();
        float dens = getResources().getDisplayMetrics().density;
        for (Integer id : ids) {
            try {
                android.appwidget.AppWidgetProviderInfo info = awm.getAppWidgetInfo(id.intValue());
                if (info == null) {
                    try {
                        awh.deleteAppWidgetId(id.intValue());
                    } catch (Exception ignored) {
                    }
                    continue;
                }
                android.appwidget.AppWidgetHostView hv = awh.createView(this, id.intValue(), info);
                int wDp = Math.max(160, Math.min(320, (int) (info.minWidth / dens)));
                int hDp = Math.max(100, Math.min(160, (int) (info.minHeight / dens)));
                hv.updateAppWidgetSize(null, wDp, hDp, wDp, hDp);
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(wDp), dp(hDp));
                lp.rightMargin = dp(8);
                lp.topMargin = dp(4);
                awRow.addView(hv, lp);
                okIds.add(id);
            } catch (Throwable ex) {
                devLog("widget " + id + ": " + ex);
            }
        }
        if (okIds.size() != ids.size()) saveAwIds(okIds);
        awBuilt = true;
        applyWidget();
    }

    private void pickWidget() {
        try {
            final List<android.appwidget.AppWidgetProviderInfo> ps =
                    new ArrayList<android.appwidget.AppWidgetProviderInfo>(awm.getInstalledProviders());
            if (ps.isEmpty()) {
                note("No hay widgets instalados");
                return;
            }
            final PackageManager pm = getPackageManager();
            Collections.sort(ps, new Comparator<android.appwidget.AppWidgetProviderInfo>() {
                @Override
                public int compare(android.appwidget.AppWidgetProviderInfo a,
                                   android.appwidget.AppWidgetProviderInfo b) {
                    return String.valueOf(a.loadLabel(pm)).compareToIgnoreCase(
                            String.valueOf(b.loadLabel(pm)));
                }
            });
            String[] names = new String[ps.size()];
            for (int i = 0; i < names.length; i++) {
                android.appwidget.AppWidgetProviderInfo p = ps.get(i);
                String app = p.provider.getPackageName();
                try {
                    app = String.valueOf(pm.getApplicationLabel(pm.getApplicationInfo(app, 0)));
                } catch (Exception ignored) {
                }
                names[i] = String.valueOf(p.loadLabel(pm)) + "  ·  " + app;
            }
            newBuilder()
                    .setTitle("Elige un widget")
                    .setItems(names, new DialogInterface.OnClickListener() {
                        @Override
                        public void onClick(DialogInterface dialog, int which) {
                            addWidget(ps.get(which));
                        }
                    })
                    .show();
        } catch (Throwable t2) {
            note("No pude listar los widgets");
        }
    }

    private void addWidget(android.appwidget.AppWidgetProviderInfo info) {
        try {
            cancelPendingWidget();
            int id = awh.allocateAppWidgetId();
            awPendingId = id;
            if (awm.bindAppWidgetIdIfAllowed(id, info.provider)) {
                configureWidget(id, info);
            } else {
                Intent i = new Intent(android.appwidget.AppWidgetManager.ACTION_APPWIDGET_BIND);
                i.putExtra(android.appwidget.AppWidgetManager.EXTRA_APPWIDGET_ID, id);
                i.putExtra(android.appwidget.AppWidgetManager.EXTRA_APPWIDGET_PROVIDER, info.provider);
                startActivityForResult(i, REQ_AW_BIND);
            }
        } catch (Throwable t2) {
            cancelPendingWidget();
            note("No pude agregar el widget");
        }
    }

    private void configureWidget(int id, android.appwidget.AppWidgetProviderInfo info) {
        if (info.configure != null) {
            try {
                awh.startAppWidgetConfigureActivityForResult(this, id, 0, REQ_AW_CONFIG, null);
                return;
            } catch (Throwable t2) {
                // si no se puede configurar, se agrega tal cual
            }
        }
        finishWidget(id);
    }

    private void finishWidget(int id) {
        List<Integer> l = awIds();
        l.add(Integer.valueOf(id));
        saveAwIds(l);
        awPendingId = -1;
        rebuildWidgets();
        note("Widget agregado. Desliza la tira para ver todos.");
    }

    private void cancelPendingWidget() {
        if (awPendingId != -1 && awh != null) {
            try {
                awh.deleteAppWidgetId(awPendingId);
            } catch (Exception ignored) {
            }
        }
        awPendingId = -1;
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req != REQ_AW_BIND && req != REQ_AW_CONFIG) return;
        int id = awPendingId;
        if (data != null) {
            id = data.getIntExtra(android.appwidget.AppWidgetManager.EXTRA_APPWIDGET_ID, id);
        }
        if (res != RESULT_OK || id == -1) {
            cancelPendingWidget();
            return;
        }
        if (req == REQ_AW_BIND) {
            android.appwidget.AppWidgetProviderInfo info = awm.getAppWidgetInfo(id);
            if (info == null) {
                cancelPendingWidget();
                note("Android no permitió ese widget");
            } else {
                awPendingId = id;
                configureWidget(id, info);
            }
        } else {
            finishWidget(id);
        }
    }

    private void removeWidgetDialog() {
        final List<Integer> ids = awIds();
        if (ids.isEmpty()) {
            note("No hay widgets agregados");
            return;
        }
        String[] names = new String[ids.size()];
        for (int i = 0; i < names.length; i++) {
            android.appwidget.AppWidgetProviderInfo info = awm.getAppWidgetInfo(ids.get(i).intValue());
            names[i] = info != null ? String.valueOf(info.loadLabel(getPackageManager()))
                    : "Widget " + ids.get(i);
        }
        newBuilder()
                .setTitle("Quitar widget")
                .setItems(names, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        int id = ids.get(which).intValue();
                        try {
                            awh.deleteAppWidgetId(id);
                        } catch (Exception ignored) {
                        }
                        ids.remove(which);
                        saveAwIds(ids);
                        rebuildWidgets();
                    }
                })
                .show();
    }

    @Override
    protected void onStart() {
        super.onStart();
        try {
            if (awh != null) awh.startListening();
        } catch (Throwable ignored) {
        }
    }

    @Override
    protected void onStop() {
        super.onStop();
        try {
            if (awh != null) awh.stopListening();
        } catch (Throwable ignored) {
        }
    }

    // ---------------- Atajos de las apps (mantener pulsado) ----------------

    private void showAppShortcuts(final AppEntry e) {
        if (android.os.Build.VERSION.SDK_INT < 25) {
            note("Los atajos requieren Android 7.1 o más");
            return;
        }
        try {
            final android.content.pm.LauncherApps la =
                    (android.content.pm.LauncherApps) getSystemService(LAUNCHER_APPS_SERVICE);
            if (la == null || !la.hasShortcutHostPermission()) {
                note("Para ver atajos, Termux debe ser el launcher predeterminado");
                return;
            }
            android.content.pm.LauncherApps.ShortcutQuery q =
                    new android.content.pm.LauncherApps.ShortcutQuery();
            q.setPackage(e.pkg);
            q.setQueryFlags(android.content.pm.LauncherApps.ShortcutQuery.FLAG_MATCH_DYNAMIC
                    | android.content.pm.LauncherApps.ShortcutQuery.FLAG_MATCH_MANIFEST
                    | android.content.pm.LauncherApps.ShortcutQuery.FLAG_MATCH_PINNED);
            final List<android.content.pm.ShortcutInfo> l =
                    la.getShortcuts(q, android.os.Process.myUserHandle());
            if (l == null || l.isEmpty()) {
                note("Esta app no tiene atajos");
                return;
            }
            String[] names = new String[l.size()];
            for (int i = 0; i < names.length; i++) {
                CharSequence sl = l.get(i).getShortLabel();
                names[i] = sl != null ? sl.toString() : l.get(i).getId();
            }
            newBuilder()
                    .setTitle(e.label)
                    .setItems(names, new DialogInterface.OnClickListener() {
                        @Override
                        public void onClick(DialogInterface dialog, int which) {
                            try {
                                la.startShortcut(l.get(which), null, null);
                            } catch (Exception ex) {
                                note("No pude abrir el atajo");
                            }
                        }
                    })
                    .show();
        } catch (Throwable t2) {
            note("No pude leer los atajos");
        }
    }

    private final Handler handler = new Handler();
    private final Runnable ticker = new Runnable() {
        @Override
        public void run() {
            updateStatus();
            refreshBadges();
            if (checkDev()) return;
            handler.postDelayed(this, 5000);
        }
    };

    private float fs(float v) {
        return Math.max(v, DevUi.TEXT_MIN) * fontScale;
    }

    private int rS() {
        return dp(Math.round(radiusM * 0.6f));
    }

    private int rM() {
        return dp(radiusM);
    }

    private int rL() {
        return dp(Math.round(radiusM * 1.4f));
    }

    private int barH() {
        return dockFloat ? TASKBAR_H + 14 : TASKBAR_H;
    }

    private void loadUi() {
        dockFloat = !"barra".equalsIgnoreCase(confRaw("dock", "flotante"));
        String bl = confRaw("blur", "1");
        blurOn = !("0".equals(bl) || "no".equalsIgnoreCase(bl));
        try {
            float dm = getResources().getDisplayMetrics().density;
            radiusM = Math.round(getResources().getDimension(com.termux.R.dimen.dev_radius_m) / dm);
        } catch (Throwable e) {
            radiusM = 14;
        }
        try {
            int r = Integer.parseInt(confRaw("radio", String.valueOf(radiusM)).trim());
            if (r >= 0 && r <= 32) radiusM = r;
        } catch (Exception e) {
            // se queda el valor por defecto
        }
        fontScale = 1f;
        try {
            int p = Integer.parseInt(confRaw("fuente", "100").trim());
            if (p >= 80 && p <= 130) fontScale = p / 100f;
        } catch (Exception e) {
            fontScale = 1f;
        }
    }

    /** Aviso corto y no intrusivo (reemplaza al Toast en el escritorio). */
    private void note(String msg) {
        if (root == null) {
            Toast.makeText(this, msg, Toast.LENGTH_SHORT).show();
            return;
        }
        DevUi.snack(root, msg, null, null, cPanel, cText, Color.parseColor("#4CC2FF"), dp(barH()));
    }

    /** Aviso con botón Activar que lleva directo a los ajustes de accesibilidad. */
    private void needA11y(String msg) {
        if (root == null) {
            Toast.makeText(this, msg, Toast.LENGTH_LONG).show();
            return;
        }
        DevUi.snack(root, msg, "Activar", new Runnable() {
            @Override
            public void run() {
                try {
                    startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS));
                } catch (Exception e) {
                    note("No pude abrir los ajustes de accesibilidad");
                }
            }
        }, cPanel, cText, Color.parseColor("#4CC2FF"), dp(barH()));
    }

    private SharedPreferences prefs() {
        return getSharedPreferences(PREFS, MODE_PRIVATE);
    }

    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density + 0.5f);
    }

    private void initPalette() {
        if (light) {
            cPanel = Color.parseColor("#F5F3F3F3");
            cStroke = Color.parseColor("#D0D0D0");
            cField = Color.parseColor("#E1E1E1");
            cText = Color.parseColor("#1B1B1B");
            cSub = Color.parseColor("#555555");
            cHint = Color.parseColor("#777777");
            cTaskbar = Color.parseColor("#F0F3F3F3");
            cLogo = Color.parseColor("#0078D4");
            cWidgetBg = Color.parseColor("#D9FFFFFF");
        } else {
            cPanel = Color.parseColor("#F5232323");
            cStroke = Color.parseColor("#3A3A3A");
            cField = Color.parseColor("#333333");
            cText = Color.WHITE;
            cSub = Color.parseColor("#CCCCCC");
            cHint = Color.parseColor("#A0A0A0");
            cTaskbar = Color.parseColor("#F0202020");
            cLogo = Color.parseColor("#4CC2FF");
            cWidgetBg = Color.parseColor("#80000000");
        }
        if (barOverride != 0) cTaskbar = barOverride;
        if (accentOverride != 0) cLogo = accentOverride;
    }

    private Drawable copyDrawable(Drawable d) {
        Drawable.ConstantState cs = d.getConstantState();
        return cs != null ? cs.newDrawable().mutate() : d;
    }

    private Drawable glyphIcon(String glyph, int bg) {
        int s = dp(56);
        Bitmap b = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setColor(bg);
        c.drawRoundRect(new RectF(0, 0, s, s), s * 0.22f, s * 0.22f, p);
        p.setColor(Color.WHITE);
        p.setTypeface(Typeface.DEFAULT_BOLD);
        p.setTextSize(s * 0.42f);
        p.setTextAlign(Paint.Align.CENTER);
        Paint.FontMetrics fm = p.getFontMetrics();
        c.drawText(glyph, s / 2f, s / 2f - (fm.ascent + fm.descent) / 2f, p);
        return new BitmapDrawable(getResources(), b);
    }

    private Drawable folderIcon(Folder fo) {
        int s = dp(56);
        Bitmap b = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setColor(Color.parseColor("#66FFFFFF"));
        c.drawRoundRect(new RectF(0, 0, s, s), s * 0.22f, s * 0.22f, p);
        int pad = s / 10;
        int cell = (s - 3 * pad) / 2;
        int n = 0;
        for (String pkg : fo.pkgs) {
            if (n >= 4) break;
            AppEntry a = find(pkg);
            if (a == null) continue;
            Drawable d = copyDrawable(a.icon);
            int col = n % 2;
            int row = n / 2;
            int l = pad + col * (cell + pad);
            int t = pad + row * (cell + pad);
            d.setBounds(l, t, l + cell, t + cell);
            d.draw(c);
            n++;
        }
        return new BitmapDrawable(getResources(), b);
    }

    private View startLogo() {
        return new View(this) {
            @Override
            protected void onDraw(Canvas c) {
                Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
                p.setColor(cLogo);
                float w = getWidth();
                float h = getHeight();
                float side = Math.min(w, h) * 0.34f;
                float gap = side * 0.12f;
                float x0 = (w - (2 * side + gap)) / 2f;
                float y0 = (h - (2 * side + gap)) / 2f;
                for (int r = 0; r < 2; r++) {
                    for (int k = 0; k < 2; k++) {
                        float l = x0 + k * (side + gap);
                        float t = y0 + r * (side + gap);
                        c.drawRect(l, t, l + side, t + side, p);
                    }
                }
            }
        };
    }

    // ------------------------------------------------------------------
    // Estado guardado: orden del escritorio, carpetas y recientes
    // ------------------------------------------------------------------

    private String clean(String s) {
        if (s == null) return "";
        return s.replace("|", " ").replace(";", " ").replace(",", " ").trim();
    }

    private void loadState() {
        SharedPreferences sp = prefs();

        folders.clear();
        String fs = sp.getString(KEY_FOLDERS, "");
        for (String part : fs.split(";")) {
            if (part.length() == 0) continue;
            String[] f = part.split("\\|", -1);
            if (f.length < 2) continue;
            Folder fo = new Folder();
            fo.id = f[0];
            fo.name = f[1];
            if (f.length > 2) {
                for (String p : f[2].split(",")) {
                    if (p.length() > 0) fo.pkgs.add(p);
                }
            }
            folders.add(fo);
        }

        order.clear();
        String os = sp.getString(KEY_ORDER, null);
        if (os == null) {
            order.add(PKG_TERMINAL);
            order.add(PKG_SETTINGS);
            String legacy = sp.getString(KEY_PINS, null);
            if (legacy == null) {
                order.add(DEFAULT_PIN);
            } else {
                for (String p : legacy.split(",")) {
                    if (p.length() > 0 && !order.contains(p)) order.add(p);
                }
            }
        } else {
            for (String p : os.split(",")) {
                if (p.length() > 0 && !order.contains(p)) order.add(p);
            }
        }

        recents.clear();
        String rs = sp.getString(KEY_RECENT, "");
        for (String p : rs.split(",")) {
            if (p.length() > 0 && !recents.contains(p)) recents.add(p);
        }
    }

    private void saveOrder() {
        prefs().edit().putString(KEY_ORDER, TextUtils.join(",", order)).apply();
    }

    private void saveRecents() {
        prefs().edit().putString(KEY_RECENT, TextUtils.join(",", recents)).apply();
    }

    private void saveFolders() {
        StringBuilder sb = new StringBuilder();
        for (Folder fo : folders) {
            if (sb.length() > 0) sb.append(";");
            sb.append(fo.id).append("|").append(clean(fo.name)).append("|")
                    .append(TextUtils.join(",", fo.pkgs));
        }
        prefs().edit().putString(KEY_FOLDERS, sb.toString()).apply();
    }

    private Folder findFolder(String id) {
        for (Folder fo : folders) {
            if (fo.id.equals(id)) return fo;
        }
        return null;
    }

    private Folder folderOf(String pkg) {
        for (Folder fo : folders) {
            if (fo.pkgs.contains(pkg)) return fo;
        }
        return null;
    }

    private boolean isOnDesktop(String pkg) {
        return order.contains(pkg) || folderOf(pkg) != null;
    }

    // ------------------------------------------------------------------
    // Motor configurable (v11): ~/.termux-dev/escritorio.conf
    // Se edita con el comando tdev o con nano. Los cambios se aplican solos.
    // ------------------------------------------------------------------

    private static boolean pendingShot = false;
    private long confStamp = -1;
    private int iconOverride = 0;
    private int[] customWall = null;
    private String wallImage = "";
    private int barOverride = 0;
    private int accentOverride = 0;
    private final Set<String> hiddenPkgs = new HashSet<String>();
    private final Map<String, String> renames = new HashMap<String, String>();

    private final Runnable shotTask = new Runnable() {
        @Override
        public void run() {
            takeShot();
        }
    };

    /** Lee una clave de escritorio.conf (opciones que no pasan por loadConf). */
    private String confRaw(String key, String def) {
        try {
            File f = confFile();
            if (!f.exists()) return def;
            BufferedReader r = new BufferedReader(new InputStreamReader(new FileInputStream(f), "UTF-8"));
            String line;
            String found = null;
            while ((line = r.readLine()) != null) {
                line = line.trim();
                if (line.startsWith(key + "=")) found = line.substring(key.length() + 1).trim();
            }
            r.close();
            if (found != null && found.length() > 0) return found;
        } catch (Exception e) {
            // se usa el valor por defecto
        }
        return def;
    }

    private void openJarvis() {
        try {
            Intent i = new Intent(this, AiActivity.class);
            i.addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT);
            startActivity(i);
        } catch (Exception e) {
            note("No se pudo abrir Jarvis Voz");
        }
    }

    private void openAi() {
        try {
            Intent i = new Intent(this, AiActivity.class);
            i.addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT);
            startActivity(i);
        } catch (Exception e) {
            note("No se pudo abrir el asistente");
        }
    }

    private void openWhatsApp() {
        try {
            Intent i = new Intent(this, WhatsAppChatActivity.class);
            i.addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT);
            startActivity(i);
        } catch (Exception e) {
            note("No se pudo abrir WhatsApp Bot");
        }
    }

    private void openAutoReply() {
        try {
            Intent i = new Intent(this, AutoReplyActivity.class);
            i.addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT);
            startActivity(i);
        } catch (Exception e) {
            note("No se pudo abrir la autorespuesta");
        }
    }

    /** Gesto de la barra inferior: arriba = recientes; de lado = app anterior (recientes dos veces). */
    private void systemGesture(boolean lateral) {
        DevAccessibilityService s = DevAccessibilityService.instance;
        if (s == null) {
            needA11y("Activa la accesibilidad \"Termux Dev\" para los gestos de abajo");
            return;
        }
        s.global(3);
        if (lateral) {
            long delay = 280;
            try {
                delay = Long.parseLong(confRaw("gestos_retraso", "280").trim());
            } catch (Exception e) {
                delay = 280;
            }
            if (delay < 100) delay = 100;
            if (delay > 1000) delay = 1000;
            new android.os.Handler().postDelayed(new Runnable() {
                @Override
                public void run() {
                    DevAccessibilityService t = DevAccessibilityService.instance;
                    if (t != null) t.global(3);
                }
            }, delay);
        }
    }

    private void lockScreenNow() {
        DevAccessibilityService s = DevAccessibilityService.instance;
        if (s == null) {
            needA11y("Activa la accesibilidad \"Termux Dev\" para bloquear con doble toque");
        } else if (!s.global(8)) {
            note("Este Android no permite bloquear así");
        }
    }

    private View aiButton() {
        TextView t = new TextView(this);
        t.setText("\u2726");
        t.setTextSize(fs(20));
        t.setTextColor(Color.parseColor("#4CC2FF"));
        t.setGravity(Gravity.CENTER);
        DevUi.press(t);
        t.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openAi();
            }
        });
        return t;
    }

    private File devDir() {
        File d = new File(new File(getFilesDir(), "home"), ".termux-dev");
        if (!d.exists()) d.mkdirs();
        return d;
    }

    private File confFile() {
        return new File(devDir(), "escritorio.conf");
    }

    private long confKey(File f) {
        return f.lastModified() * 31L + f.length();
    }

    private void devLog(String msg) {
        try {
            File f = new File(devDir(), "escritorio.log");
            if (f.length() > 64 * 1024) f.delete();
            Writer w = new OutputStreamWriter(new FileOutputStream(f, true), "UTF-8");
            String t = new java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.ROOT)
                    .format(new java.util.Date());
            w.write(t + "  " + msg + "\n");
            w.close();
        } catch (Exception ignored) {
        }
    }

    private void writeText(File f, String text) throws Exception {
        Writer w = new OutputStreamWriter(new FileOutputStream(f), "UTF-8");
        w.write(text);
        w.close();
    }

    private int iconSize() {
        return iconOverride > 0 ? iconOverride : ICON_SIZES[iconIdx];
    }

    private int confColor(String v, String key) {
        if (v == null || v.length() == 0) return 0;
        try {
            return Color.parseColor(v);
        } catch (Exception e) {
            devLog(key + ": color no válido (usa #RRGGBB o #AARRGGBB): " + v);
            return 0;
        }
    }

    private void writeDefaultConf(File f) {
        StringBuilder sb = new StringBuilder();
        sb.append("# Escritorio v19. Edita con tdev o con nano. Se aplica solo al volver al escritorio.\n");
        sb.append("# Si una clave falta o queda vacía, se usa lo elegido en Personalizar.\n");
        sb.append("# fondo: 0 Azul Windows, 1 Violeta, 2 Bosque, 3 Atardecer, 4 Grafito, 5 Océano\n");
        sb.append("fondo=").append(theme).append("\n");
        sb.append("# fondo_colores: 2 o 3 colores #RRGGBB separados por coma (gana sobre fondo)\n");
        sb.append("fondo_colores=\n");
        sb.append("# fondo_imagen: imagen dentro de Termux, ej. .termux-dev/fondo.jpg (gana sobre todo)\n");
        sb.append("fondo_imagen=\n");
        sb.append("# modo: claro u oscuro\n");
        sb.append("modo=").append(light ? "claro" : "oscuro").append("\n");
        sb.append("# iconos: tamaño en dp, de 36 a 96\n");
        sb.append("iconos=").append(ICON_SIZES[iconIdx]).append("\n");
        sb.append("# widget: 1 muestra reloj y clima, 0 lo oculta\n");
        sb.append("widget=").append(widgetOn ? "1" : "0").append("\n");
        sb.append("# barra y acento: #RRGGBB o #AARRGGBB (vacío = normal)\n");
        sb.append("barra=\n");
        sb.append("acento=\n");
        sb.append("# ocultar: paquetes separados por coma que no se muestran\n");
        sb.append("ocultar=\n");
        sb.append("# nombre.PAQUETE=Etiqueta cambia el nombre visible, ej. nombre.com.whatsapp=WA\n");
        try {
            writeText(f, sb.toString());
            devLog("Creado escritorio.conf con los valores actuales");
        } catch (Exception e) {
            devLog("No pude crear escritorio.conf: " + e);
        }
    }

    private void loadConf() {
        File f = confFile();
        if (!f.exists()) writeDefaultConf(f);
        if (!f.exists()) return;
        confStamp = confKey(f);
        Map<String, String> m = new HashMap<String, String>();
        try {
            BufferedReader r = new BufferedReader(
                    new InputStreamReader(new FileInputStream(f), "UTF-8"));
            String line;
            while ((line = r.readLine()) != null) {
                line = line.trim();
                if (line.length() == 0 || line.startsWith("#")) continue;
                int eq = line.indexOf('=');
                if (eq <= 0) {
                    devLog("Línea ignorada: " + line);
                    continue;
                }
                m.put(line.substring(0, eq).trim(), line.substring(eq + 1).trim());
            }
            r.close();
        } catch (Exception e) {
            devLog("No pude leer escritorio.conf: " + e);
            return;
        }

        SharedPreferences.Editor ed = prefs().edit();
        String v = m.get("fondo");
        if (v != null && v.length() > 0) {
            try {
                int t = Integer.parseInt(v);
                if (t >= 0 && t < THEMES.length) {
                    theme = t;
                    ed.putInt(KEY_THEME, t);
                } else {
                    devLog("fondo fuera de rango (0-" + (THEMES.length - 1) + "): " + v);
                }
            } catch (Exception e) {
                devLog("fondo no es un número: " + v);
            }
        }

        customWall = null;
        v = m.get("fondo_colores");
        if (v != null && v.length() > 0) {
            List<Integer> cs = new ArrayList<Integer>();
            for (String c : v.split(",")) {
                int col = confColor(c.trim(), "fondo_colores");
                if (col != 0) cs.add(col);
            }
            if (cs.size() >= 2) {
                customWall = new int[cs.size()];
                for (int i = 0; i < cs.size(); i++) customWall[i] = cs.get(i);
            } else {
                devLog("fondo_colores necesita al menos 2 colores válidos");
            }
        }

        v = m.get("fondo_imagen");
        wallImage = v != null ? v : "";

        v = m.get("modo");
        if ("claro".equalsIgnoreCase(v)) {
            light = true;
        } else if ("oscuro".equalsIgnoreCase(v)) {
            light = false;
        } else if (v != null && v.length() > 0) {
            devLog("modo debe ser claro u oscuro: " + v);
        }
        ed.putBoolean(KEY_LIGHT, light);

        iconOverride = 0;
        v = m.get("iconos");
        if (v != null && v.length() > 0) {
            try {
                int s = Integer.parseInt(v);
                if (s >= 36 && s <= 96) iconOverride = s;
                else devLog("iconos debe estar entre 36 y 96: " + v);
            } catch (Exception e) {
                devLog("iconos no es un número: " + v);
            }
        }

        v = m.get("widget");
        if (v != null && v.length() > 0) {
            widgetOn = !("0".equals(v) || "no".equalsIgnoreCase(v));
            ed.putBoolean(KEY_WIDGET, widgetOn);
        }

        barOverride = confColor(m.get("barra"), "barra");
        accentOverride = confColor(m.get("acento"), "acento");

        hiddenPkgs.clear();
        v = m.get("ocultar");
        if (v != null) {
            for (String p : v.split(",")) {
                if (p.trim().length() > 0) hiddenPkgs.add(p.trim());
            }
        }

        renames.clear();
        for (Map.Entry<String, String> en : m.entrySet()) {
            if (en.getKey().startsWith("nombre.") && en.getValue().length() > 0) {
                renames.put(en.getKey().substring(7), en.getValue());
            }
        }
        ed.apply();
        devLog("Configuración aplicada (" + m.size() + " claves)");
    }

    /** Cambia claves del archivo desde Personalizar. Recibe pares clave, valor. */
    private void confSet(String... kv) {
        File f = confFile();
        if (!f.exists()) writeDefaultConf(f);
        try {
            List<String> lines = new ArrayList<String>();
            BufferedReader r = new BufferedReader(
                    new InputStreamReader(new FileInputStream(f), "UTF-8"));
            String line;
            while ((line = r.readLine()) != null) lines.add(line);
            r.close();
            for (int i = 0; i + 1 < kv.length; i += 2) {
                boolean done = false;
                for (int j = 0; j < lines.size(); j++) {
                    if (lines.get(j).trim().startsWith(kv[i] + "=")) {
                        lines.set(j, kv[i] + "=" + kv[i + 1]);
                        done = true;
                        break;
                    }
                }
                if (!done) lines.add(kv[i] + "=" + kv[i + 1]);
                devLog("Personalizar: " + kv[i] + "=" + kv[i + 1]);
            }
            writeText(f, TextUtils.join("\n", lines) + "\n");
            confStamp = confKey(f);
        } catch (Exception e) {
            devLog("No pude guardar en escritorio.conf: " + e);
        }
    }

    /** Revisa cambios hechos desde la terminal. Devuelve true si va a recargar. */
    private boolean checkDev() {
        File f = confFile();
        if (f.exists() && confKey(f) != confStamp) {
            devLog("Cambios detectados en escritorio.conf; recargando");
            pendingShot = true;
            recreate();
            return true;
        }
        File req = new File(devDir(), "pedir_captura");
        if (req.exists()) {
            req.delete();
            pendingShot = true;
        }
        if (pendingShot) {
            pendingShot = false;
            handler.removeCallbacks(shotTask);
            handler.postDelayed(shotTask, 1200);
        }
        return false;
    }

    private void takeShot() {
        try {
            View v = getWindow().getDecorView();
            int w = v.getWidth();
            int h = v.getHeight();
            if (w <= 0 || h <= 0) return;
            Bitmap b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
            v.draw(new Canvas(b));
            File out = new File(devDir(), "captura.png");
            FileOutputStream os = new FileOutputStream(out);
            b.compress(Bitmap.CompressFormat.PNG, 100, os);
            os.close();
            b.recycle();
            devLog("Captura guardada en .termux-dev/captura.png");
        } catch (Throwable e) {
            devLog("No pude guardar la captura: " + e);
        }
    }

    private Drawable loadWallImage() {
        try {
            String p = wallImage;
            if (p.startsWith("~/")) p = p.substring(2);
            File f = p.startsWith("/") ? new File(p) : new File(new File(getFilesDir(), "home"), p);
            if (!f.canRead()) {
                devLog("No puedo leer fondo_imagen: " + f.getAbsolutePath());
                return null;
            }
            int sw = getResources().getDisplayMetrics().widthPixels;
            int sh = getResources().getDisplayMetrics().heightPixels;
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(f.getAbsolutePath(), o);
            if (o.outWidth <= 0 || o.outHeight <= 0) {
                devLog("fondo_imagen no es una imagen válida: " + f.getAbsolutePath());
                return null;
            }
            int sample = 1;
            while (o.outWidth / (sample * 2) >= sw && o.outHeight / (sample * 2) >= sh) sample *= 2;
            BitmapFactory.Options o2 = new BitmapFactory.Options();
            o2.inSampleSize = sample;
            Bitmap src = BitmapFactory.decodeFile(f.getAbsolutePath(), o2);
            if (src == null) return null;
            float scale = Math.max((float) sw / src.getWidth(), (float) sh / src.getHeight());
            int cw = Math.min(src.getWidth(), Math.round(sw / scale));
            int ch = Math.min(src.getHeight(), Math.round(sh / scale));
            int x = (src.getWidth() - cw) / 2;
            int y = (src.getHeight() - ch) / 2;
            Bitmap crop = Bitmap.createBitmap(src, x, y, cw, ch);
            Bitmap fin = Bitmap.createScaledBitmap(crop, sw, sh, true);
            return new BitmapDrawable(getResources(), fin);
        } catch (Throwable e) {
            devLog("Error al cargar fondo_imagen: " + e);
            return null;
        }
    }

    private void showTdevHelp() {
        newBuilder()
                .setTitle("Configurar desde la terminal")
                .setMessage("Abre la Terminal y escribe tdev para ver todos los comandos.\n\n"
                        + "Ejemplos:\n"
                        + "tdev fondo colores '#101820' '#2255AA'\n"
                        + "tdev fondo imagen ~/storage/dcim/foto.jpg\n"
                        + "tdev iconos 60\n"
                        + "tdev ocultar com.ejemplo.app\n"
                        + "tdev deshacer\n\n"
                        + "Los cambios se aplican solos al volver al escritorio.")
                .setPositiveButton("Entendido", null)
                .show();
    }

    // ------------------------------------------------------------------
    // Construccion de la interfaz
    // ------------------------------------------------------------------

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        try {
            java.io.File vdir = new java.io.File(getFilesDir(), "home/.termux-dev");
            vdir.mkdirs();
            java.io.FileWriter vw = new java.io.FileWriter(new java.io.File(vdir, "launcher-version"));
            vw.write("v50\n");
            vw.close();
        } catch (Exception ev) {
        }
        getWindow().setStatusBarColor(Color.parseColor("#0B3D91"));
        getWindow().setNavigationBarColor(Color.parseColor("#202020"));

        SharedPreferences sp = prefs();
        theme = sp.getInt(KEY_THEME, 0);
        if (theme < 0 || theme >= THEMES.length) theme = 0;
        iconIdx = sp.getInt(KEY_ICON, 1);
        if (iconIdx < 0 || iconIdx >= ICON_SIZES.length) iconIdx = 1;
        light = sp.getBoolean(KEY_LIGHT, false);
        widgetOn = sp.getBoolean(KEY_WIDGET, true);
        loadConf();
        loadUi();
        initPalette();
        if (blurOn) cPanel = (cPanel & 0x00FFFFFF) | 0xDD000000;
        loadState();

        terminalEntry = new AppEntry();
        terminalEntry.pkg = PKG_TERMINAL;
        terminalEntry.token = PKG_TERMINAL;
        terminalEntry.label = "Terminal";
        terminalEntry.icon = glyphIcon(">_", Color.parseColor("#2B2B2B"));

        settingsEntry = new AppEntry();
        settingsEntry.pkg = PKG_SETTINGS;
        settingsEntry.token = PKG_SETTINGS;
        settingsEntry.label = "Configuración";
        settingsEntry.icon = glyphIcon("⚙", Color.parseColor("#0078D4"));

        root = new FrameLayout(this) {
            private float gx;
            private float gy;
            private boolean gTrack = false;
            private boolean gFired = false;

            @Override
            public boolean onInterceptTouchEvent(MotionEvent ev) {
                if ("0".equals(confRaw("gestos_sistema", "1"))) return false;
                int a = ev.getActionMasked();
                if (a == MotionEvent.ACTION_DOWN) {
                    gTrack = ev.getY() > getHeight() - dp(40);
                    gFired = false;
                    gx = ev.getX();
                    gy = ev.getY();
                    return false;
                }
                if (gTrack && !gFired && a == MotionEvent.ACTION_MOVE) {
                    float dx = ev.getX() - gx;
                    float up = gy - ev.getY();
                    if (up > dp(36) && up > Math.abs(dx)) {
                        gFired = true;
                        systemGesture(false);
                        return true;
                    }
                    if (Math.abs(dx) > dp(36)) {
                        gFired = true;
                        systemGesture(true);
                        return true;
                    }
                }
                return false;
            }

            @Override
            public boolean onTouchEvent(MotionEvent ev) {
                return gTrack;
            }
        };
        applyTheme();
        root.setFitsSystemWindows(true);
        root.setFocusable(true);
        root.setFocusableInTouchMode(true);

        // ---- Escritorio (iconos) ----
        desktop = new GridView(this);
        desktop.setNumColumns(GridView.AUTO_FIT);
        desktop.setColumnWidth(dp(iconSize() + 34));
        desktop.setStretchMode(GridView.STRETCH_COLUMN_WIDTH);
        desktop.setVerticalSpacing(dp(10));
        desktop.setPadding(dp(8), dp(12), dp(8), dp(12));
        desktop.setClipToPadding(false);
        desktop.setSelector(android.R.color.transparent);
        final GestureDetector gd = new GestureDetector(this,
                new GestureDetector.SimpleOnGestureListener() {
                    @Override
                    public void onLongPress(MotionEvent e) {
                        int pos = desktop.pointToPosition((int) e.getX(), (int) e.getY());
                        if (pos == AdapterView.INVALID_POSITION) showPersonalize();
                    }

                    @Override
                    public boolean onFling(MotionEvent e1, MotionEvent e2, float vx, float vy) {
                        if (e1 == null || e2 == null) return false;
                        if (!"0".equals(confRaw("gestos", "1"))
                                && e1.getY() - e2.getY() > dp(110)
                                && Math.abs(vy) > 500
                                && Math.abs(e2.getX() - e1.getX()) < dp(140)
                                && desktop.pointToPosition((int) e1.getX(), (int) e1.getY())
                                == AdapterView.INVALID_POSITION) {
                            showStart();
                            return true;
                        }
                        if (!"0".equals(confRaw("gestos_abajo", "1"))
                                && e2.getY() - e1.getY() > dp(110)
                                && vy > 500
                                && Math.abs(e2.getX() - e1.getX()) < dp(140)
                                && desktop.pointToPosition((int) e1.getX(), (int) e1.getY())
                                == AdapterView.INVALID_POSITION) {
                            DevAccessibilityService sv = DevAccessibilityService.instance;
                            if (sv == null) {
                                needA11y("Para bajar las notificaciones con un gesto, activa la accesibilidad de Termux Dev");
                            } else if (!sv.global(4)) {
                                note("Android no permiti\u00f3 abrir las notificaciones");
                            }
                            return true;
                        }
                        return false;
                    }

                    @Override
                    public boolean onDoubleTap(MotionEvent e) {
                        if (!"bloquear".equals(confRaw("doble_toque", "nada"))) return false;
                        if (desktop.pointToPosition((int) e.getX(), (int) e.getY())
                                != AdapterView.INVALID_POSITION) return false;
                        lockScreenNow();
                        return true;
                    }
                });
        desktop.setOnTouchListener(new View.OnTouchListener() {
            @Override
            public boolean onTouch(View v, MotionEvent ev) {
                gd.onTouchEvent(ev);
                if (ev.getAction() == MotionEvent.ACTION_DOWN) hideStart();
                return false;
            }
        });
        desktop.setOnDragListener(new View.OnDragListener() {
            @Override
            public boolean onDrag(View v, DragEvent ev) {
                if (ev.getAction() == DragEvent.ACTION_DROP) {
                    handleDrop((int) ev.getX(), (int) ev.getY());
                } else if (ev.getAction() == DragEvent.ACTION_DRAG_ENDED) {
                    dragToken = null;
                }
                return true;
            }
        });
        deskAdapter = new AppAdapter(desk, 0, null);
        desktop.setAdapter(deskAdapter);
        desktopLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
        desktopLp.bottomMargin = dp(barH());
        root.addView(desktop, desktopLp);

        // ---- Tira de widgets de Android ----
        awm = android.appwidget.AppWidgetManager.getInstance(this);
        awh = new android.appwidget.AppWidgetHost(this, AW_HOST_ID);
        awStrip = new HorizontalScrollView(this);
        awStrip.setHorizontalScrollBarEnabled(false);
        awStrip.setVisibility(View.GONE);
        awRow = new LinearLayout(this);
        awRow.setOrientation(LinearLayout.HORIZONTAL);
        awStrip.addView(awRow);
        FrameLayout.LayoutParams awlp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(168), Gravity.TOP);
        awlp.leftMargin = dp(10);
        awlp.rightMargin = dp(10);
        root.addView(awStrip, awlp);

        // ---- Widget de reloj y clima ----
        widget = new LinearLayout(this);
        widget.setOrientation(LinearLayout.HORIZONTAL);
        widget.setGravity(Gravity.CENTER_VERTICAL);
        widget.setPadding(dp(16), dp(10), dp(16), dp(10));
        GradientDrawable wBg = new GradientDrawable();
        wBg.setColor(cWidgetBg);
        wBg.setCornerRadius(rM());
        widget.setBackground(wBg);
        int wText = light ? Color.parseColor("#1B1B1B") : Color.WHITE;
        int wSub = light ? Color.parseColor("#444444") : Color.parseColor("#DDDDDD");

        LinearLayout wLeft = new LinearLayout(this);
        wLeft.setOrientation(LinearLayout.VERTICAL);
        TextClock bigTime = new TextClock(this);
        bigTime.setFormat24Hour("HH:mm");
        bigTime.setFormat12Hour("h:mm");
        bigTime.setTextSize(fs(34));
        bigTime.setTextColor(wText);
        wLeft.addView(bigTime);
        TextClock bigDate = new TextClock(this);
        bigDate.setFormat24Hour("EEEE, d 'de' MMMM");
        bigDate.setFormat12Hour("EEEE, d 'de' MMMM");
        bigDate.setTextSize(fs(13));
        bigDate.setTextColor(wSub);
        wLeft.addView(bigDate);
        widget.addView(wLeft, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        weatherText = new TextView(this);
        weatherText.setTextSize(fs(13));
        weatherText.setTextColor(wText);
        weatherText.setGravity(Gravity.RIGHT);
        widget.addView(weatherText, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        widget.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                hideStart();
                weatherText.setText("Actualizando…");
                fetchWeather(true);
            }
        });
        FrameLayout.LayoutParams wlp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP);
        wlp.leftMargin = dp(10);
        wlp.rightMargin = dp(10);
        wlp.topMargin = dp(10);
        root.addView(widget, wlp);
        showWeather(false);
        applyWidget();

        // ---- Menu Inicio ----
        startMenu = new LinearLayout(this);
        startMenu.setOrientation(LinearLayout.VERTICAL);
        startMenu.setPadding(dp(14), dp(14), dp(14), dp(10));
        GradientDrawable smBg = new GradientDrawable();
        smBg.setColor(cPanel);
        smBg.setCornerRadius(rM());
        smBg.setStroke(dp(1), cStroke);
        startMenu.setBackground(smBg);
        startMenu.setVisibility(View.GONE);

        search = new EditText(this);
        search.setHint("Escribe aquí para buscar");
        search.setHintTextColor(cHint);
        search.setTextColor(cText);
        search.setSingleLine(true);
        search.setTextSize(fs(14));
        search.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        GradientDrawable sBg = new GradientDrawable();
        sBg.setColor(cField);
        sBg.setCornerRadius(rL());
        search.setBackground(sBg);
        search.setPadding(dp(16), dp(10), dp(16), dp(10));
        search.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int a, int b, int c) {
            }

            @Override
            public void onTextChanged(CharSequence s, int a, int b, int c) {
                applyFilter();
            }

            @Override
            public void afterTextChanged(Editable s) {
            }
        });
        search.setOnEditorActionListener(new TextView.OnEditorActionListener() {
            @Override
            public boolean onEditorAction(TextView v, int actionId, KeyEvent ev) {
                if (!shown.isEmpty()) {
                    launchSelected();
                } else {
                    String q = search.getText().toString().trim();
                    if (q.length() > 0) webSearch(q);
                }
                return true;
            }
        });
        startMenu.addView(search);
        startMenu.addView(catBar());

        startMenu.addView(sectionLabel("Fijadas"));
        HorizontalScrollView pinScroll = new HorizontalScrollView(this);
        pinScroll.setHorizontalScrollBarEnabled(false);
        pinsRow = new LinearLayout(this);
        pinsRow.setOrientation(LinearLayout.HORIZONTAL);
        pinScroll.addView(pinsRow);
        startMenu.addView(pinScroll);

        recentsLabel = sectionLabel("Recientes");
        startMenu.addView(recentsLabel);
        recentsScroll = new HorizontalScrollView(this);
        recentsScroll.setHorizontalScrollBarEnabled(false);
        recentsRow = new LinearLayout(this);
        recentsRow.setOrientation(LinearLayout.HORIZONTAL);
        recentsScroll.addView(recentsRow);
        startMenu.addView(recentsScroll);

        startMenu.addView(sectionLabel("Todas las aplicaciones"));
        startGrid = new GridView(this);
        startGrid.setNumColumns(GridView.AUTO_FIT);
        startGrid.setColumnWidth(dp(76));
        startGrid.setStretchMode(GridView.STRETCH_COLUMN_WIDTH);
        startGrid.setVerticalSpacing(dp(6));
        startGrid.setSelector(android.R.color.transparent);
        startAdapter = new AppAdapter(shown, 1, null);
        startGrid.setAdapter(startAdapter);
        startMenu.addView(startGrid, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        LinearLayout footer = new LinearLayout(this);
        footer.setOrientation(LinearLayout.HORIZONTAL);
        footer.setPadding(0, dp(8), 0, 0);
        footer.addView(footerButton(">_  Terminal", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                hideStart();
                openTerminal();
            }
        }), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        footer.addView(footerButton("⚙  Ajustes", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                hideStart();
                openSettings();
            }
        }), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        footer.addView(footerButton("\u2726  IA", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                hideStart();
                openAi();
            }
        }), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        footer.addView(footerButton("★  Personalizar", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                hideStart();
                showPersonalize();
            }
        }), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        footer.addView(footerButton("\uD83D\uDCAC  Auto", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                hideStart();
                try {
                    startActivity(new Intent(HomeActivity.this, AutoReplyActivity.class));
                } catch (Exception e) {
                    note("No se pudo abrir la autorespuesta");
                }
            }
        }), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        startMenu.addView(footer);
        LinearLayout footer2 = new LinearLayout(this);
        footer2.setOrientation(LinearLayout.HORIZONTAL);
        footer2.setPadding(0, dp(4), 0, 0);
        footer2.addView(footerButton("\uD83D\uDCC1  Archivos", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                hideStart();
                openFiles();
            }
        }), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        footer2.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 4f));
        startMenu.addView(footer2);

        FrameLayout.LayoutParams slp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                (int) (getResources().getDisplayMetrics().heightPixels * 0.70f),
                Gravity.BOTTOM);
        slp.leftMargin = dp(10);
        slp.rightMargin = dp(10);
        slp.bottomMargin = dp(barH() + 8);
        root.addView(startMenu, slp);

        // ---- Panel de ajustes rapidos (se abre tocando la bandeja) ----
        quickPanel = new LinearLayout(this);
        quickPanel.setOrientation(LinearLayout.VERTICAL);
        quickPanel.setPadding(dp(12), dp(8), dp(12), dp(12));
        GradientDrawable qBg = new GradientDrawable();
        qBg.setColor(cPanel);
        qBg.setCornerRadius(rM());
        qBg.setStroke(dp(1), cStroke);
        quickPanel.setBackground(qBg);
        quickPanel.setVisibility(View.GONE);
        quickPanel.addView(sectionLabel("Ajustes rápidos"));
        quickPanel.addView(quickRow(
                new String[]{"Wi-Fi", "Bluetooth", "Pantalla"},
                new String[]{Settings.ACTION_WIFI_SETTINGS, Settings.ACTION_BLUETOOTH_SETTINGS,
                        Settings.ACTION_DISPLAY_SETTINGS}));
        quickPanel.addView(quickRow(
                new String[]{"Sonido", "Batería", "Apps"},
                new String[]{Settings.ACTION_SOUND_SETTINGS, Intent.ACTION_POWER_USAGE_SUMMARY,
                        Settings.ACTION_APPLICATION_SETTINGS}));
        FrameLayout.LayoutParams qlp = new FrameLayout.LayoutParams(
                dp(290), ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM | Gravity.RIGHT);
        qlp.rightMargin = dp(10);
        qlp.bottomMargin = dp(barH() + 8);
        root.addView(quickPanel, qlp);

        // ---- Barra de tareas ----
        LinearLayout taskbar = new LinearLayout(this);
        taskbar.setOrientation(LinearLayout.HORIZONTAL);
        taskbar.setGravity(Gravity.CENTER_VERTICAL);
        if (dockFloat) {
            GradientDrawable tbBg = new GradientDrawable();
            tbBg.setColor(cTaskbar);
            tbBg.setCornerRadius(rL());
            tbBg.setStroke(dp(1), cStroke);
            taskbar.setBackground(tbBg);
            taskbar.setElevation(dp(10));
            taskbar.setPadding(dp(14), 0, dp(14), 0);
        } else {
            taskbar.setBackgroundColor(cTaskbar);
            taskbar.setPadding(dp(8), 0, dp(8), 0);
        }

        taskbar.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1f));

        LinearLayout center = new LinearLayout(this);
        center.setOrientation(LinearLayout.HORIZONTAL);
        center.setGravity(Gravity.CENTER_VERTICAL);

        View logo = startLogo();
        logo.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                toggleStart();
            }
        });
        DevUi.press(logo);
        center.addView(logo, new LinearLayout.LayoutParams(dp(44), dp(44)));

        center.addView(taskIcon(terminalEntry));
        center.addView(aiButton(), new LinearLayout.LayoutParams(dp(44), dp(44)));

        taskbarPins = new LinearLayout(this);
        taskbarPins.setOrientation(LinearLayout.HORIZONTAL);
        center.addView(taskbarPins);

        taskbar.addView(center, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // Bandeja: red + bateria, y reloj con fecha
        LinearLayout tray = new LinearLayout(this);
        tray.setOrientation(LinearLayout.HORIZONTAL);
        tray.setGravity(Gravity.RIGHT | Gravity.CENTER_VERTICAL);
        tray.setPadding(dp(6), 0, dp(2), 0);
        tray.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                toggleQuick();
            }
        });

        LinearLayout status = new LinearLayout(this);
        status.setOrientation(LinearLayout.VERTICAL);
        status.setGravity(Gravity.RIGHT | Gravity.CENTER_VERTICAL);
        netText = new TextView(this);
        netText.setTextSize(fs(10));
        netText.setTextColor(cSub);
        status.addView(netText, rightLp());
        batText = new TextView(this);
        batText.setTextSize(fs(12));
        batText.setTextColor(cText);
        status.addView(batText, rightLp());
        LinearLayout.LayoutParams stlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        stlp.rightMargin = dp(10);
        tray.addView(status, stlp);

        LinearLayout clockCol = new LinearLayout(this);
        clockCol.setOrientation(LinearLayout.VERTICAL);
        clockCol.setGravity(Gravity.RIGHT | Gravity.CENTER_VERTICAL);

        TextClock time = new TextClock(this);
        time.setFormat24Hour("HH:mm");
        time.setFormat12Hour("h:mm a");
        time.setTextSize(fs(12));
        time.setTextColor(cText);
        clockCol.addView(time, rightLp());

        TextClock date = new TextClock(this);
        date.setFormat24Hour("d/M/yyyy");
        date.setFormat12Hour("d/M/yyyy");
        date.setTextSize(fs(11));
        date.setTextColor(cSub);
        clockCol.addView(date, rightLp());
        tray.addView(clockCol);

        taskbar.addView(tray, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT));

        FrameLayout.LayoutParams tlp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(TASKBAR_H), Gravity.BOTTOM);
        if (dockFloat) {
            tlp.leftMargin = dp(12);
            tlp.rightMargin = dp(12);
            tlp.bottomMargin = dp(10);
        }
        root.addView(taskbar, tlp);

        setContentView(root);
        iosSetup();
        root.requestFocus();
        updateStatus();

        if (!sp.getBoolean(KEY_HINT, false)) {
            sp.edit().putBoolean(KEY_HINT, true).apply();
            Toast.makeText(this,
                    "Novedad v19: icono IA (\u2726) en la barra, gestos y acciones del teléfono. "
                            + "Escribe tdev en la Terminal para ver los comandos",
                    Toast.LENGTH_LONG).show();
        }
    }

    private LinearLayout.LayoutParams rightLp() {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.gravity = Gravity.RIGHT;
        return lp;
    }

    private TextView sectionLabel(String text) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextColor(cText);
        tv.setTextSize(fs(13));
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        tv.setPadding(dp(4), dp(12), 0, dp(6));
        return tv;
    }

    private TextView footerButton(String text, View.OnClickListener l) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextColor(cText);
        tv.setTextSize(fs(13));
        tv.setGravity(Gravity.CENTER);
        tv.setSingleLine(true);
        tv.setPadding(dp(6), dp(10), dp(6), dp(10));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(cField);
        bg.setCornerRadius(rS());
        tv.setBackground(bg);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.leftMargin = dp(4);
        lp.rightMargin = dp(4);
        tv.setLayoutParams(lp);
        tv.setOnClickListener(l);
        DevUi.press(tv);
        return tv;
    }

    private LinearLayout quickRow(String[] names, final String[] actions) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setPadding(0, dp(4), 0, dp(4));
        for (int i = 0; i < names.length; i++) {
            final String action = actions[i];
            TextView b = footerButton(names[i], new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    hideStart();
                    openSystem(action);
                }
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            lp.leftMargin = dp(4);
            lp.rightMargin = dp(4);
            row.addView(b, lp);
        }
        return row;
    }

    private ImageView taskIcon(final AppEntry e) {
        ImageView iv = new ImageView(this);
        iv.setLayoutParams(new LinearLayout.LayoutParams(dp(44), dp(44)));
        iv.setPadding(dp(7), dp(7), dp(7), dp(7));
        iv.setImageDrawable(iconFor(e));
        iv.setTag(e);
        DevUi.press(iv);
        iv.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                launchEntry(e);
            }
        });
        return iv;
    }

    // ------------------------------------------------------------------
    // Ciclo de vida
    // ------------------------------------------------------------------

    @Override
    protected void onResume() {
        super.onResume();
        if (checkDev()) return;
        loadApps();
        if (!awBuilt) rebuildWidgets();
        handler.removeCallbacks(ticker);
        handler.post(ticker);
        fetchWeather(false);
    }

    @Override
    protected void onPause() {
        super.onPause();
        handler.removeCallbacks(ticker);
        handler.removeCallbacks(shotTask);
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        hideStart();
        root.requestFocus();
    }

    // ------------------------------------------------------------------
    // Teclado fisico
    // ------------------------------------------------------------------

    private Drawable kbHighlight() {
        GradientDrawable d = new GradientDrawable();
        d.setColor(cField);
        d.setCornerRadius(rS());
        d.setStroke(dp(2), Color.parseColor("#4CC2FF"));
        return d;
    }

    private boolean startOpen() {
        return startMenu != null && startMenu.getVisibility() == View.VISIBLE && !startClosing;
    }

    private void launchSelected() {
        if (shown.isEmpty()) return;
        int i = kbIndex;
        if (i < 0) i = 0;
        if (i >= shown.size()) i = shown.size() - 1;
        launchEntry(shown.get(i));
    }

    private void moveSel(int delta) {
        if (shown.isEmpty()) return;
        if (!kbActive) {
            kbActive = true;
            kbIndex = 0;
        } else {
            int n = kbIndex + delta;
            if (n < 0) n = 0;
            if (n >= shown.size()) n = shown.size() - 1;
            kbIndex = n;
        }
        startAdapter.notifyDataSetChanged();
        startGrid.smoothScrollToPosition(kbIndex);
    }

    private void lastApp() {
        if (recents.isEmpty()) {
            note("Aún no has abierto ninguna app");
            return;
        }
        hideStart();
        launch(recents.get(0));
    }

    private void typeIntoSearch(char ch) {
        if (!startOpen()) {
            quickPanel.setVisibility(View.GONE);
            showStart();
        }
        search.requestFocus();
        search.append(String.valueOf(ch));
        search.setSelection(search.getText().length());
    }

    private void showShortcuts() {
        String t = "Tecla Windows (un toque): abrir o cerrar Inicio\n"
                + "Escribir una letra: buscar apps\n"
                + "Flechas arriba/abajo o Tab: moverte por los resultados\n"
                + "Flechas izquierda/derecha: moverte (con el buscador vacío)\n"
                + "Enter: abrir lo seleccionado\n"
                + "Esc: cerrar menús\n"
                + "Alt+Tab: volver a la última app\n"
                + "Ctrl+Alt+T: abrir la Terminal\n"
                + "Ctrl+P: Personalizar\n"
                + "Win+S: buscar\n"
                + "Win+A: ajustes rápidos\n"
                + "Win+I: configuración del teléfono\n"
                + "F1 o Ctrl+/: esta ayuda";
        newBuilder()
                .setTitle("Atajos de teclado")
                .setMessage(t)
                .setPositiveButton("Cerrar", null)
                .show();
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent ev) {
        int code = ev.getKeyCode();
        boolean down = ev.getAction() == KeyEvent.ACTION_DOWN;

        // Tecla Windows: un toque abre o cierra Inicio; con otra tecla es un atajo.
        if (code == KeyEvent.KEYCODE_META_LEFT || code == KeyEvent.KEYCODE_META_RIGHT) {
            if (down) {
                if (ev.getRepeatCount() == 0) {
                    metaHeld = true;
                    metaUsed = false;
                }
            } else {
                boolean tap = metaHeld && !metaUsed;
                metaHeld = false;
                metaUsed = false;
                if (tap) toggleStart();
            }
            return true;
        }
        if (!down) return super.dispatchKeyEvent(ev);

        boolean ctrl = ev.isCtrlPressed();
        boolean alt = ev.isAltPressed();
        boolean meta = ev.isMetaPressed();
        boolean shift = ev.isShiftPressed();
        boolean first = ev.getRepeatCount() == 0;

        if (meta) {
            metaUsed = true;
            if (first) {
                if (code == KeyEvent.KEYCODE_I) {
                    hideStart();
                    openSettings();
                    return true;
                } else if (code == KeyEvent.KEYCODE_A) {
                    toggleQuick();
                    return true;
                } else if (code == KeyEvent.KEYCODE_S) {
                    if (!startOpen()) showStart();
                    search.requestFocus();
                    return true;
                }
            }
            return super.dispatchKeyEvent(ev);
        }

        if (first) {
            if (alt && !ctrl && code == KeyEvent.KEYCODE_TAB) {
                lastApp();
                return true;
            }
            if (ctrl && alt && code == KeyEvent.KEYCODE_T) {
                hideStart();
                openTerminal();
                return true;
            }
            if (ctrl && !alt && code == KeyEvent.KEYCODE_P) {
                hideStart();
                showPersonalize();
                return true;
            }
            if (code == KeyEvent.KEYCODE_F1
                    || (ctrl && code == KeyEvent.KEYCODE_SLASH)) {
                showShortcuts();
                return true;
            }
        }

        boolean open = startOpen();
        boolean quick = quickPanel != null && quickPanel.getVisibility() == View.VISIBLE;

        if (code == KeyEvent.KEYCODE_ESCAPE) {
            if (open || quick) {
                hideStart();
                return true;
            }
            return super.dispatchKeyEvent(ev);
        }

        if (open) {
            if (code == KeyEvent.KEYCODE_ENTER || code == KeyEvent.KEYCODE_NUMPAD_ENTER) {
                if (!shown.isEmpty()) {
                    launchSelected();
                } else {
                    String q = search.getText().toString().trim();
                    if (q.length() > 0) webSearch(q);
                }
                return true;
            }
            int cols = Math.max(1, startGrid.getNumColumns());
            if (code == KeyEvent.KEYCODE_DPAD_DOWN) {
                moveSel(cols);
                return true;
            }
            if (code == KeyEvent.KEYCODE_DPAD_UP) {
                moveSel(-cols);
                return true;
            }
            if (code == KeyEvent.KEYCODE_TAB) {
                moveSel(shift ? -1 : 1);
                return true;
            }
            if ((code == KeyEvent.KEYCODE_DPAD_RIGHT || code == KeyEvent.KEYCODE_DPAD_LEFT)
                    && search.getText().length() == 0) {
                moveSel(code == KeyEvent.KEYCODE_DPAD_RIGHT ? 1 : -1);
                return true;
            }
        }

        // Escribir una letra o numero abre Inicio y la manda al buscador.
        if (!ctrl && !alt && ev.isPrintingKey() && !quick) {
            int uc = ev.getUnicodeChar(ev.getMetaState());
            boolean typingInSearch = open && search.hasFocus();
            if (!typingInSearch && uc >= 32 && uc != 127 && uc < 0xFFFF
                    && !(uc == ' ' && !open)) {
                typeIntoSearch((char) uc);
                return true;
            }
        }
        return super.dispatchKeyEvent(ev);
    }

    @Override
    public void onBackPressed() {
        // Predeterminado: Atrás solo cierra menús. Abierto como app normal: lo manda al fondo.
        boolean menus = startOpen()
                || (quickPanel != null && quickPanel.getVisibility() == View.VISIBLE);
        hideStart();
        if (!menus && !isDefaultHome()) moveTaskToBack(true);
    }

    private boolean isDefaultHome() {
        try {
            Intent h = new Intent(Intent.ACTION_MAIN);
            h.addCategory(Intent.CATEGORY_HOME);
            ResolveInfo ri = getPackageManager().resolveActivity(h, PackageManager.MATCH_DEFAULT_ONLY);
            return ri != null && ri.activityInfo != null
                    && getPackageName().equals(ri.activityInfo.packageName);
        } catch (Exception e) {
            return true;
        }
    }

    private void applyTheme() {
        if (wallImage.length() > 0) {
            Drawable img = loadWallImage();
            if (img != null) {
                root.setBackground(img);
                return;
            }
        }
        int[] cols = customWall != null ? customWall : THEMES[theme];
        GradientDrawable wall = new GradientDrawable(GradientDrawable.Orientation.TL_BR, cols);
        root.setBackground(wall);
    }

    private void applyWidget() {
        widget.setVisibility(widgetOn ? View.VISIBLE : View.GONE);
        if (iosPager != null) {
            if (awStrip != null) awStrip.setVisibility(awRow.getChildCount() > 0 ? View.VISIBLE : View.GONE);
            return;
        }
        int top = widgetOn ? dp(108) : 0;
        int sh = 0;
        if (awStrip != null) {
            if (awRow.getChildCount() > 0) {
                sh = dp(172);
                FrameLayout.LayoutParams alp = (FrameLayout.LayoutParams) awStrip.getLayoutParams();
                alp.topMargin = top;
                awStrip.setLayoutParams(alp);
                awStrip.setVisibility(View.VISIBLE);
            } else {
                awStrip.setVisibility(View.GONE);
            }
        }
        desktopLp.topMargin = top + sh;
        desktop.setLayoutParams(desktopLp);
    }

    // ------------------------------------------------------------------
    // Estado del sistema: bateria, red y clima
    // ------------------------------------------------------------------

    private void updateStatus() {
        if (batText == null || netText == null) return;
        try {
            Intent b = registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
            if (b != null) {
                int level = b.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
                int scale = b.getIntExtra(BatteryManager.EXTRA_SCALE, -1);
                int st = b.getIntExtra(BatteryManager.EXTRA_STATUS, -1);
                boolean charging = st == BatteryManager.BATTERY_STATUS_CHARGING
                        || st == BatteryManager.BATTERY_STATUS_FULL;
                int pct = (scale > 0 && level >= 0) ? (level * 100 / scale) : -1;
                String txt = pct >= 0 ? (pct + "%") : "--";
                if (charging) txt = "⚡ " + txt;
                batText.setText(txt);
                batText.setTextColor((pct >= 0 && pct <= 15 && !charging)
                        ? Color.parseColor("#FF6B6B") : cText);
            }
        } catch (Exception ignored) {
        }
        String net = "Sin conexión";
        try {
            ConnectivityManager cm = (ConnectivityManager) getSystemService(CONNECTIVITY_SERVICE);
            NetworkInfo ni = cm != null ? cm.getActiveNetworkInfo() : null;
            if (ni != null && ni.isConnected()) {
                if (ni.getType() == ConnectivityManager.TYPE_WIFI) net = "Wi-Fi";
                else if (ni.getType() == ConnectivityManager.TYPE_MOBILE) net = "Datos";
                else net = "Red";
            }
        } catch (Exception ignored) {
        }
        netText.setText(net);
    }

    private void showWeather(boolean failed) {
        if (weatherText == null) return;
        String txt = prefs().getString(KEY_WTXT, null);
        if (txt == null) {
            weatherText.setText(failed
                    ? "Clima no disponible\n(toca para reintentar)"
                    : "Cargando clima…");
            return;
        }
        String[] parts = txt.split("\\|");
        if (parts.length < 4) {
            weatherText.setText("Clima no disponible");
            return;
        }
        String temp = parts[1].trim().replace("+", "");
        weatherText.setText(parts[0].trim() + " " + temp + "\n"
                + parts[2].trim() + "\n" + parts[3].trim());
    }

    private void fetchWeather(boolean force) {
        if (!widgetOn || weatherBusy) return;
        SharedPreferences sp = prefs();
        long last = sp.getLong(KEY_WTIME, 0);
        boolean haveCache = sp.getString(KEY_WTXT, null) != null;
        if (!force && haveCache && System.currentTimeMillis() - last < 20L * 60L * 1000L) return;
        weatherBusy = true;
        new Thread(new Runnable() {
            @Override
            public void run() {
                String res = null;
                HttpURLConnection c = null;
                try {
                    URL u = new URL("https://wttr.in/?format=%25c%7C%25t%7C%25C%7C%25l&lang=es");
                    c = (HttpURLConnection) u.openConnection();
                    c.setConnectTimeout(8000);
                    c.setReadTimeout(8000);
                    c.setRequestProperty("User-Agent", "curl/8.0");
                    if (c.getResponseCode() == 200) {
                        BufferedReader br = new BufferedReader(
                                new InputStreamReader(c.getInputStream(), "UTF-8"));
                        String line = br.readLine();
                        br.close();
                        if (line != null && line.split("\\|").length >= 4) res = line.trim();
                    }
                } catch (Exception ignored) {
                } finally {
                    if (c != null) c.disconnect();
                }
                final String out = res;
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        weatherBusy = false;
                        if (out != null) {
                            prefs().edit().putString(KEY_WTXT, out)
                                    .putLong(KEY_WTIME, System.currentTimeMillis()).apply();
                        }
                        showWeather(out == null);
                    }
                });
            }
        }).start();
    }

    // ------------------------------------------------------------------
    // Menus y acciones basicas
    // ------------------------------------------------------------------

    private void toggleStart() {
        quickPanel.setVisibility(View.GONE);
        if (startOpen()) hideStart();
        else showStart();
    }

    private void toggleQuick() {
        boolean open = quickPanel.getVisibility() == View.VISIBLE;
        hideStart();
        if (!open) {
            quickPanel.animate().cancel();
            quickPanel.setAlpha(0f);
            quickPanel.setTranslationY(dp(24));
            quickPanel.setVisibility(View.VISIBLE);
            quickPanel.animate().alpha(1f).translationY(0f).setDuration(170)
                    .setInterpolator(new android.view.animation.DecelerateInterpolator()).start();
        }
    }

    private void showStart() {
        kbActive = false;
        search.setText("");
        refreshRecents();
        startMenu.animate().cancel();
        startClosing = false;
        startMenu.setAlpha(0f);
        startMenu.setTranslationY(dp(48));
        startMenu.setVisibility(View.VISIBLE);
        startMenu.animate().alpha(1f).translationY(0f).setDuration(200)
                .setInterpolator(new android.view.animation.DecelerateInterpolator()).start();
        if (blurOn) {
            DevUi.blur(desktop, dp(14));
            DevUi.blur(widget, dp(14));
        }
        if (getResources().getConfiguration().keyboard != Configuration.KEYBOARD_NOKEYS) {
            search.requestFocus();
        }
    }

    private void hideStart() {
        if (startMenu == null) return;
        if (startMenu.getVisibility() == View.VISIBLE && !startClosing) {
            startClosing = true;
            startMenu.animate().cancel();
            startMenu.animate().alpha(0f).translationY(dp(48)).setDuration(140)
                    .withEndAction(new Runnable() {
                        @Override
                        public void run() {
                            if (startClosing) {
                                startMenu.setVisibility(View.GONE);
                                startClosing = false;
                            }
                        }
                    }).start();
            DevUi.blur(desktop, 0f);
            DevUi.blur(widget, 0f);
        }
        if (quickPanel != null) quickPanel.setVisibility(View.GONE);
        InputMethodManager imm = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
        if (imm != null) imm.hideSoftInputFromWindow(search.getWindowToken(), 0);
        root.requestFocus();
    }

    private void openTerminal() {
        try {
            Intent i = new Intent();
            i.setClassName(getPackageName(), "com.termux.app.TermuxActivity");
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(i);
        } catch (Exception e) {
            note("No se pudo abrir la terminal");
        }
    }

    private void openFiles() {
        try {
            startActivity(new Intent(this, FileManagerActivity.class));
        } catch (Exception e) {
            note("No se pudo abrir el gestor de archivos");
        }
    }

    private void openSettings() {
        openSystem(Settings.ACTION_SETTINGS);
    }

    private void openSystem(String action) {
        try {
            Intent i = new Intent(action);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(i);
        } catch (Exception e) {
            note("No disponible en este teléfono");
        }
    }

    private void openAppInfo(String pkg) {
        try {
            Intent i = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.parse("package:" + pkg));
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(i);
        } catch (Exception e) {
            note("No disponible");
        }
    }

    private void webSearch(String q) {
        try {
            Intent i = new Intent(Intent.ACTION_VIEW,
                    Uri.parse("https://www.google.com/search?q=" + Uri.encode(q)));
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            hideStart();
            startActivity(i);
        } catch (Exception e) {
            note("No se pudo abrir el navegador");
        }
    }

    private void launchEntry(AppEntry e) {
        hideStart();
        if ("x:ia".equals(e.pkg)) {
            openAi();
        } else if ("x:auto".equals(e.pkg)) {
            startActivity(new Intent(this, AutoReplyActivity.class));
        } else if ("x:files".equals(e.pkg)) {
            openFiles();
        } else if ("x:custom".equals(e.pkg)) {
            showPersonalize();
        } else if ("x:linux".equals(e.pkg)) {
            openLinux();
        } else if (e.folder) {
            Folder fo = findFolder(e.folderId);
            if (fo != null) openFolder(fo);
        } else if (PKG_TERMINAL.equals(e.pkg)) {
            openTerminal();
        } else if (PKG_SETTINGS.equals(e.pkg)) {
            openSettings();
        } else {
            launch(e.pkg);
        }
    }

    private void openLinux() {
        try {
            Intent i = new Intent();
            i.setClassName(getPackageName(), "com.termux.x11.MainActivity");
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(i);
        } catch (Exception e) {
            note("Termux:X11 no está en este APK");
        }
    }

    private void launch(String pkg) {
        Intent i = getPackageManager().getLaunchIntentForPackage(pkg);
        if (i == null) {
            note("No se puede abrir esa app");
            return;
        }
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            startActivity(i);
            addRecent(pkg);
        } catch (Exception e) {
            note("No se puede abrir esa app");
        }
    }

    private void addRecent(String pkg) {
        recents.remove(pkg);
        recents.add(0, pkg);
        while (recents.size() > MAX_RECENTS) recents.remove(recents.size() - 1);
        saveRecents();
    }

    // ------------------------------------------------------------------
    // Dialogos
    // ------------------------------------------------------------------

    private AlertDialog.Builder newBuilder() {
        return new AlertDialog.Builder(this, light
                ? android.R.style.Theme_DeviceDefault_Light_Dialog_Alert
                : android.R.style.Theme_DeviceDefault_Dialog_Alert);
    }

    private void promptText(String title, String initial, final TextCb cb) {
        final EditText input = new EditText(this);
        input.setSingleLine(true);
        input.setText(initial);
        input.setSelection(input.getText().length());
        newBuilder()
                .setTitle(title)
                .setView(input)
                .setPositiveButton("Aceptar", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        cb.done(input.getText().toString());
                    }
                })
                .setNegativeButton("Cancelar", null)
                .show();
    }


    private void showProModes() {
        final String[] names = new String[]{
                "Trabajo (claro, azul)",
                "Estudio (oscuro, verde azulado)",
                "Noche AMOLED (oscuro profundo)",
                "Ahorro (negro puro sin imagen)"
        };
        final String[] ids = new String[]{"trabajo", "estudio", "noche", "ahorro"};
        newBuilder()
                .setTitle("Modos Pro")
                .setItems(names, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        String id = ids[which];
                        if ("trabajo".equals(id)) {
                            light = true;
                            prefs().edit().putBoolean(KEY_LIGHT, true).apply();
                            confSet("modo", "claro");
                            confSet("acento", "#0050EF");
                            confSet("oscurecer", "25");
                        } else if ("estudio".equals(id)) {
                            light = false;
                            prefs().edit().putBoolean(KEY_LIGHT, false).apply();
                            confSet("modo", "oscuro");
                            confSet("acento", "#00ABA9");
                            confSet("oscurecer", "45");
                        } else if ("noche".equals(id)) {
                            light = false;
                            prefs().edit().putBoolean(KEY_LIGHT, false).apply();
                            confSet("modo", "oscuro");
                            confSet("acento", "#6A00FF");
                            confSet("oscurecer", "75");
                        } else {
                            light = false;
                            wallImage = "";
                            prefs().edit().putBoolean(KEY_LIGHT, false).apply();
                            confSet("modo", "oscuro");
                            confSet("acento", "#647687");
                            confSet("fondo_imagen", "");
                            confSet("oscurecer", "90");
                        }
                        Toast.makeText(HomeActivity.this, "Modo aplicado: " + names[which], Toast.LENGTH_SHORT).show();
                        recreate();
                    }
                })
                .show();
    }

    private void runProTool(final String cmd) {
        Toast.makeText(HomeActivity.this, "Ejecutando tdev-pro " + cmd + "...", Toast.LENGTH_SHORT).show();
        new Thread(new Runnable() {
            @Override
            public void run() {
                String msg = "Listo";
                try {
                    Process p = new ProcessBuilder(
                            "/data/data/com.termux/files/usr/bin/bash", "-c",
                            "export PATH=$HOME/.local/bin:$PATH; tdev-pro " + cmd)
                            .redirectErrorStream(true)
                            .start();
                    BufferedReader br = new BufferedReader(new InputStreamReader(p.getInputStream(), "UTF-8"));
                    StringBuilder sb = new StringBuilder();
                    String ln;
                    while ((ln = br.readLine()) != null) {
                        if (sb.length() > 0) sb.append(" ");
                        sb.append(ln.trim());
                    }
                    br.close();
                    p.waitFor();
                    String out = sb.toString();
                    if (out.length() > 90) out = out.substring(0, 90) + "...";
                    msg = out.length() > 0 ? out : "Completado";
                } catch (Exception e) {
                    msg = "Error: " + e.getMessage();
                }
                final String finalMsg = msg;
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        Toast.makeText(HomeActivity.this, finalMsg, Toast.LENGTH_LONG).show();
                        if ("rotar".equals(cmd)) recreate();
                    }
                });
            }
        }).start();
    }

    private void showPersonalize() {
        final String[] opts = new String[]{
                "Cambiar fondo",
                "Modos Pro (Trabajo / Estudio / Noche / Ahorro)",
                "Rotar fondo y acento",
                "Respaldar apariencia (ZIP)",
                "Tamaño de iconos: " + ICON_NAMES[iconIdx],
                light ? "Cambiar a modo oscuro" : "Cambiar a modo claro",
                widgetOn ? "Ocultar widget de reloj y clima" : "Mostrar widget de reloj y clima",
                "Nueva carpeta",
                "Atajos de teclado",
                "Activar Teclado Dev",
                "Activar accesibilidad de Termux",
                "Configurar desde la terminal (tdev)",
                "Asistente IA",
                "Configuración del teléfono",
                "Agregar widget de Android",
                "Quitar widget de Android"
        };
        newBuilder()
                .setTitle("Personalizar")
                .setItems(opts, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        if (which == 0) {
                            showThemePicker();
                        } else if (which == 1) {
                            showProModes();
                        } else if (which == 2) {
                            runProTool("rotar");
                        } else if (which == 3) {
                            runProTool("backup");
                        } else if (which == 4) {
                            iconIdx = (iconIdx + 1) % ICON_SIZES.length;
                            iconOverride = 0;
                            prefs().edit().putInt(KEY_ICON, iconIdx).apply();
                            confSet("iconos", String.valueOf(ICON_SIZES[iconIdx]));
                            desktop.setColumnWidth(dp(iconSize() + 34));
                            deskAdapter = new AppAdapter(desk, 0, null);
                            desktop.setAdapter(deskAdapter);
                            Toast.makeText(HomeActivity.this,
                                    "Iconos: " + ICON_NAMES[iconIdx], Toast.LENGTH_SHORT).show();
                        } else if (which == 5) {
                            prefs().edit().putBoolean(KEY_LIGHT, !light).apply();
                            confSet("modo", light ? "oscuro" : "claro");
                            recreate();
                        } else if (which == 6) {
                            widgetOn = !widgetOn;
                            prefs().edit().putBoolean(KEY_WIDGET, widgetOn).apply();
                            confSet("widget", widgetOn ? "1" : "0");
                            applyWidget();
                            fetchWeather(false);
                        } else if (which == 7) {
                            promptText("Nueva carpeta", "Carpeta", new TextCb() {
                                @Override
                                public void done(String s) {
                                    createFolder(s);
                                    rebuildDesk();
                                }
                            });
                        } else if (which == 8) {
                            showShortcuts();
                        } else if (which == 9) {
                            openSystem(Settings.ACTION_INPUT_METHOD_SETTINGS);
                        } else if (which == 10) {
                            openSystem(Settings.ACTION_ACCESSIBILITY_SETTINGS);
                        } else if (which == 11) {
                            showTdevHelp();
                        } else if (which == 12) {
                            openAi();
                        } else if (which == 13) {
                            openSettings();
                        } else if (which == 14) {
                            pickWidget();
                        } else {
                            removeWidgetDialog();
                        }
                    }
                })
                .show();
    }

    private void showThemePicker() {
        newBuilder()
                .setTitle("Fondo de pantalla")
                .setItems(THEME_NAMES, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        theme = which;
                        customWall = null;
                        wallImage = "";
                        prefs().edit().putInt(KEY_THEME, theme).apply();
                        confSet("fondo", String.valueOf(which), "fondo_colores", "", "fondo_imagen", "");
                        applyTheme();
                    }
                })
                .show();
    }

    // ------------------------------------------------------------------
    // Carga de apps y construccion del escritorio
    // ------------------------------------------------------------------

    // v19: no recargar todo cada vez que vuelves al escritorio (causaba lentitud y toques perdidos)
    private volatile boolean loadingApps = false;
    private volatile boolean appsReady = false;
    private volatile String appsSig = "";
    private final Map<String, Drawable> iconCache = new HashMap<String, Drawable>();

    private void loadApps() {
        if (loadingApps) return;
        loadingApps = true;
        new Thread(new Runnable() {
            @Override
            public void run() {
              try {
                PackageManager pm = getPackageManager();
                Intent main = new Intent(Intent.ACTION_MAIN, null);
                main.addCategory(Intent.CATEGORY_LAUNCHER);
                List<ResolveInfo> ris = pm.queryIntentActivities(main, 0);
                java.util.TreeSet<String> names = new java.util.TreeSet<String>();
                for (ResolveInfo r0 : ris) names.add(r0.activityInfo.packageName);
                final String sig = names.toString();
                if (appsReady && sig.equals(appsSig)) return; // nada cambio: no se toca el escritorio
                final List<AppEntry> list = new ArrayList<AppEntry>();
                StringBuilder dump = new StringBuilder();
                Set<String> seen = new HashSet<String>();
                for (ResolveInfo ri : ris) {
                    String pkg = ri.activityInfo.packageName;
                    if (!seen.add(pkg)) continue;
                    String lbl = String.valueOf(ri.loadLabel(pm));
                    dump.append(pkg).append('|').append(clean(lbl)).append('\n');
                    if (hiddenPkgs.contains(pkg)) continue;
                    AppEntry e = new AppEntry();
                    e.pkg = pkg;
                    e.token = pkg;
                    String rn = renames.get(pkg);
                    e.label = rn != null ? rn : lbl;
                    Drawable ic = iconCache.get(pkg);
                    if (ic == null) {
                        ic = ri.loadIcon(pm);
                        iconCache.put(pkg, ic);
                    }
                    e.icon = ic;
                    try {
                        e.cat = android.os.Build.VERSION.SDK_INT >= 26
                                ? ri.activityInfo.applicationInfo.category : -1;
                    } catch (Throwable ignored) {
                    }
                    list.add(e);
                }
                try {
                    writeText(new File(devDir(), "apps.txt"), dump.toString());
                } catch (Exception ignored) {
                }
                Collections.sort(list, new Comparator<AppEntry>() {
                    @Override
                    public int compare(AppEntry a, AppEntry b) {
                        return a.label.compareToIgnoreCase(b.label);
                    }
                });
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        all.clear();
                        all.addAll(list);
                        applyFilter();
                        rebuildDesk();
                        appsSig = sig;
                        appsReady = true;
                    }
                });
              } finally {
                loadingApps = false;
              }
            }
        }).start();
    }

    private void applyFilter() {
        String q = search.getText().toString().trim().toLowerCase(Locale.getDefault());
        shown.clear();
        for (AppEntry e : all) {
            boolean okCat = q.length() > 0 || catSel == 0 || catGroup(e.cat) == catSel;
            if (okCat && (q.length() == 0 || e.label.toLowerCase(Locale.getDefault()).contains(q))) {
                shown.add(e);
            }
        }
        kbIndex = 0;
        kbActive = q.length() > 0;
        startAdapter.notifyDataSetChanged();
    }

    private AppEntry find(String pkg) {
        for (AppEntry e : all) {
            if (e.pkg.equals(pkg)) return e;
        }
        return null;
    }

    private int maxTaskbarPins() {
        float widthDp = getResources().getDisplayMetrics().widthPixels
                / getResources().getDisplayMetrics().density;
        int n = (int) ((widthDp - 16 - 110 - 88) / 44);
        if (n < 1) n = 1;
        if (n > 5) n = 5;
        return n;
    }

    private AppEntry folderEntry(Folder fo) {
        AppEntry e = new AppEntry();
        e.folder = true;
        e.folderId = fo.id;
        e.pkg = "f:" + fo.id;
        e.token = e.pkg;
        e.label = fo.name;
        e.icon = folderIcon(fo);
        return e;
    }

    /** Pedidos de "tdev escritorio": cada pedido se aplica una sola vez (así se puede quitar un icono después). */
    private void applyDeskCommands() {
        if (all.isEmpty()) return;
        SharedPreferences sp = prefs();
        boolean changed = false;
        String t = confRaw("escritorio_todas", "");
        if (t.length() > 0 && !t.equals(sp.getString("desk_todas_done", ""))) {
            Set<String> inFolder = new HashSet<String>();
            for (Folder fo : folders) inFolder.addAll(fo.pkgs);
            for (AppEntry e : all) {
                if (getPackageName().equals(e.pkg)) continue;
                if (!order.contains(e.pkg) && !inFolder.contains(e.pkg)) {
                    order.add(e.pkg);
                    changed = true;
                }
            }
            sp.edit().putString("desk_todas_done", t).apply();
        }
        String a = confRaw("escritorio_agregar", "");
        int c = a.indexOf(':');
        if (c > 0 && !a.equals(sp.getString("desk_add_done", ""))) {
            for (String p : a.substring(c + 1).split(",")) {
                p = p.trim();
                if (p.length() > 0 && find(p) != null && !order.contains(p)) {
                    order.add(p);
                    changed = true;
                }
            }
            sp.edit().putString("desk_add_done", a).apply();
        }
        if (changed) saveOrder();
        try {
            writeText(new File(devDir(), "escritorio.txt"), TextUtils.join("\n", order) + "\n");
        } catch (Exception ignored) {
        }
    }

    // ---- v51 Pro: escritorio vertical + Spotlight + Centro de Control + Navegacion fluida ----
    private HorizontalScrollView iosPager;
    private ScrollView iosMainScroll;
    private LinearLayout iosRow, iosDock, iosToday, iosMainCol, iosTopNav, iosSearchBar;
    private EditText iosSearchInput;
    private String iosFilterQuery = "";
    private int iosPage = 0;
    private String iosMoving;

    private TextView makeTopPill(String text, boolean active, View.OnClickListener l) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextColor(Color.WHITE);
        tv.setTextSize(12f);
        tv.setTypeface(null, Typeface.BOLD);
        tv.setGravity(Gravity.CENTER);
        tv.setPadding(dp(10), dp(6), dp(10), dp(6));
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(16));
        bg.setColor(active ? Color.parseColor("#6B4FD8") : Color.parseColor("#44141821"));
        tv.setBackground(bg);
        tv.setOnClickListener(l);
        return tv;
    }

    private void showControlCenter() {
        String ramInfo = "N/D";
        try {
            ActivityManager am = (ActivityManager) getSystemService(Context.ACTIVITY_SERVICE);
            ActivityManager.MemoryInfo mi = new ActivityManager.MemoryInfo();
            if (am != null) {
                am.getMemoryInfo(mi);
                long freeMb = mi.availMem / (1024L * 1024L);
                long totalMb = mi.totalMem / (1024L * 1024L);
                ramInfo = freeMb + " MB libres / " + totalMb + " MB";
            }
        } catch (Exception ignored) {}

        String battInfo = "N/D";
        try {
            Intent batt = registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
            if (batt != null) {
                int lvl = batt.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
                int scale = batt.getIntExtra(BatteryManager.EXTRA_SCALE, 100);
                if (lvl >= 0 && scale > 0) battInfo = ((lvl * 100) / scale) + "%";
            }
        } catch (Exception ignored) {}

        boolean a11yOn = (DevAccessibilityService.instance != null);
        String msg = "Batería: " + battInfo + "   |   RAM: " + ramInfo + "\n"
                + "Accesibilidad Termux Dev: " + (a11yOn ? "ACTIVA" : "INACTIVA");

        String[] opts = new String[]{
            "💬 AutoResponder (Configurar / Activar)",
            "✦ Asistente IA",
            "🖥 Servidor X11 / Linux",
            "📁 Gestor de Archivos",
            "♿ Ajustes de Accesibilidad",
            "⌨ Cambiar Teclado (Teclado Dev)",
            "★ Personalizar Escritorio",
            ">_ Abrir Terminal Termux"
        };
        new AlertDialog.Builder(this)
                .setTitle("Centro de Control • Termux Dev\n" + msg)
                .setItems(opts, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        if (which == 0) openAutoReply();
                        else if (which == 1) openAi();
                        else if (which == 2) openLinux();
                        else if (which == 3) openFiles();
                        else if (which == 4) {
                            try { startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)); }
                            catch (Exception e) { note("No se pudo abrir accesibilidad"); }
                        } else if (which == 5) {
                            try {
                                InputMethodManager imm = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
                                if (imm != null) imm.showInputMethodPicker();
                            } catch (Exception e) { note("No se pudo abrir selector de teclado"); }
                        } else if (which == 6) showPersonalize();
                        else if (which == 7) openTerminal();
                    }
                })
                .setNegativeButton("Cerrar", null)
                .show();
    }

    private void runSpotlightCommand(String raw) {
        String q = raw == null ? "" : raw.trim();
        if (q.isEmpty()) return;
        if (q.startsWith(">")) {
            String cmd = q.substring(1).trim();
            if (cmd.isEmpty()) return;
            try {
                File f = new File(devDir(), "spotlight_cmd.sh");
                FileOutputStream out = new FileOutputStream(f);
                out.write((cmd + "\n").getBytes("UTF-8"));
                out.close();
                note("Orden enviada a Termux: " + cmd);
                openTerminal();
            } catch (Exception e) {
                note("Error al guardar orden: " + e.getMessage());
            }
        } else if (q.startsWith("?")) {
            String prompt = q.substring(1).trim();
            if (prompt.isEmpty()) return;
            try {
                File f = new File(devDir(), "ia_prefill.txt");
                FileOutputStream out = new FileOutputStream(f);
                out.write(prompt.getBytes("UTF-8"));
                out.close();
            } catch (Exception ignored) {}
            openAi();
        } else {
            String low = q.toLowerCase(Locale.ROOT);
            for (AppEntry a : all) {
                if (a.label != null && a.label.toLowerCase(Locale.ROOT).contains(low)) {
                    launchEntry(a);
                    return;
                }
            }
            note("Sin coincidencias para: " + q);
        }
    }

    private void iosSetup() {
        if ("0".equals(confRaw("iphone", "1"))) return;
        View bar = (View) taskbarPins;
        while (bar.getParent() != root) bar = (View) bar.getParent();
        bar.setVisibility(View.GONE);
        desktop.setVisibility(View.GONE);
        final int w = getResources().getDisplayMetrics().widthPixels;

        iosTopNav = new LinearLayout(this);
        iosTopNav.setOrientation(LinearLayout.HORIZONTAL);
        iosTopNav.setPadding(dp(12), dp(8), dp(12), dp(4));
        View.OnClickListener[] _hpL = new View.OnClickListener[] {
            new View.OnClickListener() { @Override public void onClick(View v) { if (iosMainScroll != null) iosMainScroll.smoothScrollTo(0, 0); } },
            new View.OnClickListener() { @Override public void onClick(View v) { openAi(); } },
            new View.OnClickListener() { @Override public void onClick(View v) { openAutoReply(); } },
            new View.OnClickListener() { @Override public void onClick(View v) { showControlCenter(); } }
        };
        String[] _hpT = new String[] { "🏠 Inicio", "✦ IA", "💬 Auto", "⚙ Control" };
        for (int _pi = 0; _pi < _hpT.length; _pi++) {
            LinearLayout.LayoutParams _plp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            _plp.setMargins(dp(3), 0, dp(3), 0);
            iosTopNav.addView(makeTopPill(_hpT[_pi], _pi == 0, _hpL[_pi]), _plp);
        }
        FrameLayout.LayoutParams topLp = new FrameLayout.LayoutParams(-1, -2, Gravity.TOP);
        root.addView(iosTopNav, 0, topLp);

        iosPager = new HorizontalScrollView(this) {
            private float x, y;
            @Override
            public boolean dispatchTouchEvent(MotionEvent e) {
                if (e.getActionMasked() == MotionEvent.ACTION_DOWN) {
                    x = e.getX();
                    y = e.getY();
                }
                boolean r = super.dispatchTouchEvent(e);
                if (e.getActionMasked() == MotionEvent.ACTION_UP) {
                    float dx = e.getX() - x, dy = e.getY() - y;
                    if (iosMainScroll != null && iosMainScroll.getScrollY() == 0
                            && dy > dp(110) && dy > 2 * Math.abs(dx)) {
                        if (x < w / 3f) iosSystem(4);
                        else if (x > w * 2 / 3f) showControlCenter();
                        else showStart();
                    } else if (Math.abs(dx) > dp(65) && Math.abs(dx) > Math.abs(dy) * 1.5f) {
                        if (dx < 0) {
                            openJarvis();
                        } else {
                            openWhatsApp();
                            overridePendingTransition(android.R.anim.slide_in_left, android.R.anim.slide_out_right);
                        }
                    }
                }
                return r;
            }
        };
        iosPager.setHorizontalScrollBarEnabled(false);
        iosPager.setFillViewport(true);
        iosRow = new LinearLayout(this);
        iosPager.addView(iosRow, new ViewGroup.LayoutParams(w, -1));
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(-1, -1);
        lp.topMargin = dp(44);
        lp.bottomMargin = dp(186);
        root.addView(iosPager, 1, lp);

        iosSearchBar = new LinearLayout(this);
        iosSearchBar.setOrientation(LinearLayout.HORIZONTAL);
        iosSearchBar.setGravity(Gravity.CENTER_VERTICAL);
        iosSearchBar.setPadding(dp(12), dp(2), dp(8), dp(2));
        GradientDrawable sbBg = new GradientDrawable();
        sbBg.setColor(0x88141821);
        sbBg.setCornerRadius(dp(22));
        iosSearchBar.setBackground(sbBg);

        iosSearchInput = new EditText(this);
        iosSearchInput.setHint("Buscar app, > comando, ? IA");
        iosSearchInput.setHintTextColor(0xBBCCCCCC);
        iosSearchInput.setTextColor(Color.WHITE);
        iosSearchInput.setTextSize(13f);
        iosSearchInput.setSingleLine(true);
        iosSearchInput.setBackgroundColor(Color.TRANSPARENT);
        iosSearchInput.setImeOptions(EditorInfo.IME_ACTION_GO);
        iosSearchInput.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
                iosFilterQuery = s == null ? "" : s.toString().trim();
                iosRenderGridOnly();
            }
            @Override public void afterTextChanged(Editable s) {}
        });
        iosSearchInput.setOnEditorActionListener(new TextView.OnEditorActionListener() {
            @Override
            public boolean onEditorAction(TextView v, int actionId, KeyEvent event) {
                if (actionId == EditorInfo.IME_ACTION_GO || actionId == EditorInfo.IME_ACTION_DONE
                        || (event != null && event.getKeyCode() == KeyEvent.KEYCODE_ENTER)) {
                    runSpotlightCommand(v.getText().toString());
                    return true;
                }
                return false;
            }
        });
        iosSearchBar.addView(iosSearchInput, new LinearLayout.LayoutParams(0, dp(40), 1f));

        TextView clearBtn = new TextView(this);
        clearBtn.setText("✕");
        clearBtn.setTextColor(Color.WHITE);
        clearBtn.setPadding(dp(8), dp(6), dp(8), dp(6));
        clearBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                iosSearchInput.setText("");
                iosFilterQuery = "";
                iosRenderGridOnly();
            }
        });
        iosSearchBar.addView(clearBtn);

        FrameLayout.LayoutParams sbLp = new FrameLayout.LayoutParams(-1, dp(44), Gravity.BOTTOM);
        sbLp.setMargins(dp(16), 0, dp(16), dp(134));
        root.addView(iosSearchBar, 2, sbLp);

        iosDock = new LinearLayout(this);
        GradientDrawable g = new GradientDrawable();
        g.setColor(0x55FFFFFF);
        g.setCornerRadius(dp(34));
        iosDock.setBackground(g);
        iosDock.setPadding(dp(8), dp(12), dp(8), dp(8));
        FrameLayout.LayoutParams d = new FrameLayout.LayoutParams(-1, dp(98), Gravity.BOTTOM);
        d.setMargins(dp(12), 0, dp(12), dp(28));
        root.addView(iosDock, 3, d);

        iosToday = new LinearLayout(this);
        iosToday.setOrientation(LinearLayout.VERTICAL);
        iosToday.setPadding(dp(6), dp(4), dp(6), dp(8));
        root.removeView(widget);
        root.removeView(awStrip);
        iosToday.addView(widget, new LinearLayout.LayoutParams(-1, -2));
        iosToday.addView(awStrip, new LinearLayout.LayoutParams(-1, dp(172)));

        iosMainScroll = new ScrollView(this);
        iosMainScroll.setVerticalScrollBarEnabled(false);
        iosMainCol = new LinearLayout(this);
        iosMainCol.setOrientation(LinearLayout.VERTICAL);
        iosMainCol.setPadding(dp(8), dp(6), dp(8), dp(24));
        iosMainScroll.addView(iosMainCol, new ViewGroup.LayoutParams(-1, -2));
        iosRow.addView(iosMainScroll, new LinearLayout.LayoutParams(w, -1));

        iosRender();
    }

    private void iosSystem(int action) {
        DevAccessibilityService a = DevAccessibilityService.instance;
        if (a == null) needA11y("Activa la accesibilidad \"Termux Dev\" para este gesto");
        else a.global(action);
    }

    private void iosGo(final int p) {
        iosPage = 0;
        if (iosPager != null) {
            iosPager.post(new Runnable() {
                @Override
                public void run() {
                    iosPager.scrollTo(0, 0);
                }
            });
        }
    }

    private View iosTile(final AppEntry e, boolean label) {
        View t = newTile(58, 11.5f, false);
        bind(t, e, 1, null);
        View icon = ((LinearLayout) t).getChildAt(0);
        icon.setOutlineProvider(new android.view.ViewOutlineProvider() {
            @Override
            public void getOutline(View v, android.graphics.Outline o) {
                o.setRoundRect(0, 0, v.getWidth(), v.getHeight(), v.getWidth() * 0.23f);
            }
        });
        icon.setClipToOutline(badgeOf(e.token) == 0);
        if (!label) ((LinearLayout) t).getChildAt(1).setVisibility(View.GONE);
        t.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (iosMoving == null || (e.pkg != null && e.pkg.startsWith("x:"))) {
                    iosMoving = null;
                    launchEntry(e);
                    return;
                }
                String src = iosMoving;
                iosMoving = null;
                if (!order.contains(e.token)) order.add(e.token);
                if (!order.contains(src)) order.add(src);
                reorder(src, e.token);
                saveOrder();
                rebuildDesk();
            }
        });
        t.setOnLongClickListener(new View.OnLongClickListener() {
            @Override
            public boolean onLongClick(View v) {
                if (e.pkg != null && e.pkg.startsWith("x:")) return true;
                new AlertDialog.Builder(HomeActivity.this).setTitle(e.label)
                        .setItems(new String[] {"Opciones", "Mover", "Personalizar"},
                                new android.content.DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(android.content.DialogInterface di, int i) {
                        if (i == 0) openTileMenu(e);
                        else if (i == 2) showPersonalize();
                        else {
                            iosMoving = e.token;
                            note("Toca el icono donde quieres ponerlo");
                        }
                    }
                }).show();
                return true;
            }
        });
        return t;
    }

    private LinearLayout iosNewPage(int w) {
        LinearLayout p = new LinearLayout(this);
        p.setOrientation(LinearLayout.VERTICAL);
        p.setPadding(dp(8), dp(16), dp(8), 0);
        iosRow.addView(p, new LinearLayout.LayoutParams(w, -1));
        return p;
    }

    private void iosGrid(LinearLayout p, List<AppEntry> list) {
        LinearLayout line = null;
        for (int i = 0; i < list.size(); i++) {
            if (i % 4 == 0) {
                line = new LinearLayout(this);
                p.addView(line, new LinearLayout.LayoutParams(-1, dp(94)));
            }
            line.addView(iosTile(list.get(i), true), new LinearLayout.LayoutParams(
                    (getResources().getDisplayMetrics().widthPixels - dp(16)) / 4, -2));
        }
    }

    private AppEntry iosShortcut(String id, String label, String glyph, String color) {
        AppEntry e = new AppEntry();
        e.pkg = id;
        e.token = id;
        e.label = label;
        e.icon = glyphIcon(glyph, Color.parseColor(color));
        return e;
    }

    private void iosRenderGridOnly() {
        if (iosMainCol == null) return;
        if (iosToday.getParent() != null) ((ViewGroup) iosToday.getParent()).removeView(iosToday);
        iosMainCol.removeAllViews();

        List<AppEntry> items = new ArrayList<AppEntry>(desk);
        for (AppEntry a : all) {
            if (!isOnDesktop(a.token) && folderOf(a.token) == null) items.add(a);
        }
        int dockApps = Math.min(3, items.size());

        String q = iosFilterQuery == null ? "" : iosFilterQuery.toLowerCase(Locale.ROOT);
        if (q.isEmpty()) {
            iosMainCol.addView(iosToday, new LinearLayout.LayoutParams(-1, -2));
        }

        List<AppEntry> gridItems = new ArrayList<AppEntry>();
        AppEntry[] sys = new AppEntry[]{
            iosShortcut("x:ia", "Asistente IA", "\u2726", "#6B4FD8"),
            iosShortcut("x:auto", "AutoResponder", "\uD83D\uDCAC", "#1F9D55"),
            iosShortcut("x:files", "Archivos", "\uD83D\uDCC1", "#D98A00"),
            iosShortcut("x:linux", "Linux", "\uD83D\uDC27", "#3B3B3B")
        };
        for (AppEntry s : sys) {
            if (q.isEmpty() || s.label.toLowerCase(Locale.ROOT).contains(q)) gridItems.add(s);
        }
        List<AppEntry> pool = q.isEmpty() ? items.subList(dockApps, items.size()) : all;
        for (AppEntry a : pool) {
            if (q.isEmpty() || (a.label != null && a.label.toLowerCase(Locale.ROOT).contains(q))) {
                gridItems.add(a);
            }
        }
        iosGrid(iosMainCol, gridItems);
    }

    private void iosRender() {
        if (iosPager == null || iosMainCol == null) return;
        iosDock.removeAllViews();

        List<AppEntry> items = new ArrayList<AppEntry>(desk);
        for (AppEntry a : all) {
            if (!isOnDesktop(a.token) && folderOf(a.token) == null) items.add(a);
        }
        int dockApps = Math.min(3, items.size());
        for (int i = 0; i < dockApps; i++) {
            iosDock.addView(iosTile(items.get(i), false), new LinearLayout.LayoutParams(0, -2, 1f));
        }
        iosDock.addView(iosTile(iosShortcut("x:custom", "Personalizar", "\u2605", "#5A6472"), false),
                new LinearLayout.LayoutParams(0, -2, 1f));

        iosRenderGridOnly();
        iosGo(0);
    }

    private void rebuildDesk() {
        applyDeskCommands();
        pinsRow.removeAllViews();
        taskbarPins.removeAllViews();
        desk.clear();
        int max = maxTaskbarPins();
        int n = 0;
        for (String token : order) {
            if (PKG_TERMINAL.equals(token)) {
                desk.add(terminalEntry);
            } else if (PKG_SETTINGS.equals(token)) {
                desk.add(settingsEntry);
            } else if (token.startsWith("f:")) {
                Folder fo = findFolder(token.substring(2));
                if (fo != null) desk.add(folderEntry(fo));
            } else {
                AppEntry found = find(token);
                if (found == null) continue;
                desk.add(found);
                View t = newTile(48, 11f, true);
                t.setLayoutParams(new LinearLayout.LayoutParams(
                        dp(76), ViewGroup.LayoutParams.WRAP_CONTENT));
                bind(t, found, 1, null);
                pinsRow.addView(t);
                if (n < max) {
                    taskbarPins.addView(taskIcon(found));
                    n++;
                }
            }
        }
        deskAdapter.notifyDataSetChanged();
        refreshRecents();
        iosRender();
    }

    private void refreshRecents() {
        if (recentsRow == null) return;
        recentsRow.removeAllViews();
        for (String pkg : recents) {
            AppEntry a = find(pkg);
            if (a == null) continue;
            View t = newTile(48, 11f, true);
            t.setLayoutParams(new LinearLayout.LayoutParams(
                    dp(76), ViewGroup.LayoutParams.WRAP_CONTENT));
            bind(t, a, 1, null);
            recentsRow.addView(t);
        }
        int vis = recentsRow.getChildCount() > 0 ? View.VISIBLE : View.GONE;
        recentsLabel.setVisibility(vis);
        recentsScroll.setVisibility(vis);
    }

    private View newTile(int iconDp, float textSp, boolean onPanel) {
        LinearLayout t = new LinearLayout(this);
        t.setOrientation(LinearLayout.VERTICAL);
        t.setGravity(Gravity.CENTER_HORIZONTAL);
        t.setPadding(dp(4), dp(6), dp(4), dp(6));
        DevUi.press(t);

        ImageView iv = new ImageView(this);
        iv.setLayoutParams(new LinearLayout.LayoutParams(dp(iconDp), dp(iconDp)));
        t.addView(iv);

        TextView tv = new TextView(this);
        if (onPanel) {
            tv.setTextColor(cText);
        } else {
            tv.setTextColor(Color.WHITE);
            tv.setShadowLayer(4f, 1f, 1f, Color.BLACK);
        }
        tv.setTextSize(fs(textSp));
        tv.setGravity(Gravity.CENTER);
        tv.setMaxLines(1);
        tv.setEllipsize(TextUtils.TruncateAt.END);
        tv.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        t.addView(tv);
        return t;
    }

    /** ctx: 0 = escritorio, 1 = panel (Inicio, fijadas, recientes), 2 = dentro de una carpeta. */
    private void bind(View tile, final AppEntry e, final int ctx, final Folder fo) {
        LinearLayout t = (LinearLayout) tile;
        ((ImageView) t.getChildAt(0)).setImageDrawable(iconFor(e));
        t.setTag(e);
        ((TextView) t.getChildAt(1)).setText(e.label);
        t.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (ctx == 2 && folderDialog != null) folderDialog.dismiss();
                launchEntry(e);
            }
        });
        t.setOnLongClickListener(new View.OnLongClickListener() {
            @Override
            public boolean onLongClick(View v) {
                DevUi.haptic(v);
                if (ctx == 0) {
                    dragToken = e.token;
                    try {
                        v.startDrag(ClipData.newPlainText("tile", e.token),
                                new View.DragShadowBuilder(v), null, 0);
                    } catch (Exception ex) {
                        dragToken = null;
                        openTileMenu(e);
                    }
                } else if (ctx == 2) {
                    showMemberOptions(e, fo);
                } else {
                    showOptions(e);
                }
                return true;
            }
        });
    }

    private void openTileMenu(AppEntry e) {
        if (e.folder) {
            Folder fo = findFolder(e.folderId);
            if (fo != null) showFolderOptions(fo);
        } else {
            showOptions(e);
        }
    }

    // ------------------------------------------------------------------
    // Arrastrar y soltar en el escritorio
    // ------------------------------------------------------------------

    private void handleDrop(int x, int y) {
        if (dragToken == null) return;
        String src = dragToken;
        dragToken = null;
        int pos = desktop.pointToPosition(x, y);
        if (pos == AdapterView.INVALID_POSITION || pos < 0 || pos >= desk.size()) return;
        AppEntry target = desk.get(pos);
        if (target.token.equals(src)) {
            // Soltado donde estaba: abre el menu del icono.
            openTileMenu(target);
            return;
        }
        boolean srcIsApp = !PKG_TERMINAL.equals(src) && !PKG_SETTINGS.equals(src)
                && !src.startsWith("f:");
        if (target.folder && srcIsApp) {
            Folder fo = findFolder(target.folderId);
            if (fo != null) {
                addToFolder(fo, src);
                return;
            }
        }
        reorder(src, target.token);
    }

    private void reorder(String src, String tgt) {
        int si = order.indexOf(src);
        int ti = order.indexOf(tgt);
        if (si < 0 || ti < 0) return;
        order.remove(si);
        int ni = order.indexOf(tgt);
        if (si < ti) ni++;
        order.add(ni, src);
        saveOrder();
        rebuildDesk();
    }

    // ------------------------------------------------------------------
    // Carpetas y opciones de apps
    // ------------------------------------------------------------------

    private Folder createFolder(String name) {
        Folder fo = new Folder();
        fo.id = Long.toString(System.currentTimeMillis(), 36);
        String n = clean(name);
        fo.name = n.length() > 0 ? n : "Carpeta";
        folders.add(fo);
        order.add("f:" + fo.id);
        saveFolders();
        saveOrder();
        return fo;
    }

    private void addToFolder(Folder fo, String pkg) {
        order.remove(pkg);
        for (Folder other : folders) {
            other.pkgs.remove(pkg);
        }
        if (!fo.pkgs.contains(pkg)) fo.pkgs.add(pkg);
        saveFolders();
        saveOrder();
        rebuildDesk();
    }

    private void removeFromDesktop(String pkg) {
        order.remove(pkg);
        for (Folder other : folders) {
            other.pkgs.remove(pkg);
        }
        saveFolders();
        saveOrder();
        rebuildDesk();
    }

    private void moveToFolderDialog(final AppEntry e) {
        final List<String> names = new ArrayList<String>();
        for (Folder fo : folders) names.add(fo.name);
        names.add("+ Nueva carpeta");
        newBuilder()
                .setTitle("Mover a carpeta")
                .setItems(names.toArray(new String[0]), new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        if (which < folders.size()) {
                            addToFolder(folders.get(which), e.pkg);
                        } else {
                            promptText("Nueva carpeta", "Carpeta", new TextCb() {
                                @Override
                                public void done(String s) {
                                    Folder nf = createFolder(s);
                                    addToFolder(nf, e.pkg);
                                }
                            });
                        }
                    }
                })
                .show();
    }

    private void showOptions(final AppEntry e) {
        if (e.folder || PKG_TERMINAL.equals(e.pkg) || PKG_SETTINGS.equals(e.pkg)) return;
        final boolean onDesk = isOnDesktop(e.pkg);
        String[] opts = new String[]{
                onDesk ? "Quitar del escritorio" : "Anclar al escritorio y la barra",
                "Mover a carpeta…",
                "Información de la app",
                "Desinstalar",
                "Atajos de la app…"
        };
        newBuilder()
                .setTitle(e.label)
                .setItems(opts, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        if (which == 0) {
                            if (onDesk) {
                                removeFromDesktop(e.pkg);
                            } else {
                                order.add(e.pkg);
                                saveOrder();
                                rebuildDesk();
                            }
                        } else if (which == 1) {
                            moveToFolderDialog(e);
                        } else if (which == 2) {
                            openAppInfo(e.pkg);
                        } else if (which == 4) {
                            showAppShortcuts(e);
                        } else {
                            if (e.pkg.equals(getPackageName())) {
                                Toast.makeText(HomeActivity.this,
                                        "Esta es tu terminal y escritorio; no se desinstala desde aquí",
                                        Toast.LENGTH_LONG).show();
                            } else {
                                try {
                                    Intent i = new Intent(Intent.ACTION_DELETE,
                                            Uri.parse("package:" + e.pkg));
                                    i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                                    startActivity(i);
                                } catch (Exception ex) {
                                    Toast.makeText(HomeActivity.this,
                                            "No se pudo desinstalar", Toast.LENGTH_SHORT).show();
                                }
                            }
                        }
                    }
                })
                .show();
    }

    private void showFolderOptions(final Folder fo) {
        String[] opts = new String[]{"Abrir", "Renombrar", "Eliminar carpeta"};
        newBuilder()
                .setTitle(fo.name)
                .setItems(opts, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        if (which == 0) {
                            openFolder(fo);
                        } else if (which == 1) {
                            promptText("Renombrar carpeta", fo.name, new TextCb() {
                                @Override
                                public void done(String s) {
                                    String n = clean(s);
                                    if (n.length() > 0) fo.name = n;
                                    saveFolders();
                                    rebuildDesk();
                                }
                            });
                        } else {
                            // Las apps de la carpeta vuelven al escritorio.
                            String token = "f:" + fo.id;
                            int idx = order.indexOf(token);
                            if (idx >= 0) {
                                order.remove(idx);
                                order.addAll(idx, fo.pkgs);
                            } else {
                                order.addAll(fo.pkgs);
                            }
                            folders.remove(fo);
                            saveFolders();
                            saveOrder();
                            rebuildDesk();
                        }
                    }
                })
                .show();
    }

    private void openFolder(final Folder fo) {
        final List<AppEntry> members = new ArrayList<AppEntry>();
        for (String pkg : fo.pkgs) {
            AppEntry a = find(pkg);
            if (a != null) members.add(a);
        }
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(12), dp(8), dp(12), dp(4));
        if (members.isEmpty()) {
            TextView empty = new TextView(this);
            empty.setText("Carpeta vacía. Mantén pulsada una app y elige "
                    + "\"Mover a carpeta\".");
            empty.setTextColor(cText);
            empty.setPadding(dp(4), dp(12), dp(4), dp(12));
            box.addView(empty);
        } else {
            GridView g = new GridView(this);
            g.setNumColumns(3);
            g.setVerticalSpacing(dp(6));
            g.setSelector(android.R.color.transparent);
            g.setAdapter(new AppAdapter(members, 2, fo));
            int rows = Math.min(3, (members.size() + 2) / 3);
            box.addView(g, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, dp(rows * 100)));
        }
        folderDialog = newBuilder()
                .setTitle(fo.name)
                .setView(box)
                .setPositiveButton("Cerrar", null)
                .create();
        folderDialog.show();
    }

    private void showMemberOptions(final AppEntry e, final Folder fo) {
        if (fo == null) return;
        String[] opts = new String[]{"Sacar de la carpeta", "Información de la app"};
        newBuilder()
                .setTitle(e.label)
                .setItems(opts, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        if (which == 0) {
                            fo.pkgs.remove(e.pkg);
                            if (!order.contains(e.pkg)) order.add(e.pkg);
                            saveFolders();
                            saveOrder();
                            if (folderDialog != null) folderDialog.dismiss();
                            rebuildDesk();
                        } else {
                            openAppInfo(e.pkg);
                        }
                    }
                })
                .show();
    }

    // ------------------------------------------------------------------
    // Adaptador
    // ------------------------------------------------------------------

    private class AppAdapter extends BaseAdapter {
        private final List<AppEntry> data;
        private final int mode;
        private final Folder folder;

        AppAdapter(List<AppEntry> data, int mode, Folder folder) {
            this.data = data;
            this.mode = mode;
            this.folder = folder;
        }

        @Override
        public int getCount() {
            return data.size();
        }

        @Override
        public Object getItem(int i) {
            return data.get(i);
        }

        @Override
        public long getItemId(int i) {
            return i;
        }

        @Override
        public View getView(int i, View convertView, ViewGroup parent) {
            View t = convertView != null ? convertView
                    : newTile(mode == 0 ? iconSize() : 48, 11f, mode != 0);
            bind(t, data.get(i), mode, folder);
            if (mode == 1 && data == shown) {
                t.setBackground(kbActive && i == kbIndex ? kbHighlight() : null);
            }
            return t;
        }
    }
}
