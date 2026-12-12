package com.termux.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.BatteryManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.provider.Settings;
import android.text.Editable;
import android.text.SpannableStringBuilder;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.text.style.RelativeSizeSpan;
import android.util.TypedValue;
import android.view.DragEvent;
import android.view.GestureDetector;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.InputMethodManager;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ScrollView;
import android.widget.TextClock;
import android.widget.TextView;
import android.widget.Toast;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.net.HttpURLConnection;
import java.net.URL;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.TreeSet;

/**
 * Escritorio estilo Windows Phone / Nokia Lumia (v45).
 * Pantalla de inicio con mosaicos vivos (small, medium, wide), lista de aplicaciones con letras
 * y salto por letra, modo edicion (arrastrar, cambiar tamano, desanclar), barra inferior con menu "...",
 * color de enfasis y tema claro/oscuro. Sigue leyendo ~/.termux-dev/escritorio.conf (tdev).
 */
public class HomeActivity extends Activity {

    private static final String PREFS = "directoria_home";
    private static final String K_TILES = "metro_tiles";
    private static final String K_ACCENT = "metro_accent";
    private static final String K_LIGHT = "light";
    private static final String K_WTXT = "weather_txt";
    private static final String K_WTIME = "weather_time";
    private static final int BAR_H = 56;

    private static final int[] ACC = {
            0xFFA4C400, 0xFF60A917, 0xFF008A00, 0xFF00ABA9, 0xFF1BA1E2, 0xFF0050EF,
            0xFF6A00FF, 0xFFAA00FF, 0xFFF472D0, 0xFFD80073, 0xFFA20025, 0xFFE51400,
            0xFFFA6800, 0xFFF0A30A, 0xFFE3C800, 0xFF825A2C, 0xFF6D8764, 0xFF647687
    };
    private static final String[] ACC_NAMES = {
            "lima", "verde", "esmeralda", "verde azulado", "cian", "cobalto",
            "índigo", "violeta", "rosa", "magenta", "carmesí", "rojo",
            "naranja", "ámbar", "amarillo", "marrón", "musgo", "acero"
    };

    private static class Tile {
        String id;
        int size; // 0 small, 1 medium, 2 wide

        Tile(String i, int s) {
            id = i;
            size = s;
        }
    }

    private static class App {
        String label;
        String pkg;
        Drawable icon;
    }

    private static class Row {
        boolean header;
        String letter;
        App app;
    }

    private static boolean pendingShot = false;

    private final List<Tile> tiles = new ArrayList<Tile>();
    private final List<App> all = new ArrayList<App>();
    private final List<Row> rows = new ArrayList<Row>();
    private final List<FrameLayout> flippers = new ArrayList<FrameLayout>();
    private final List<TextView> weatherViews = new ArrayList<TextView>();
    private final List<TextView> batViews = new ArrayList<TextView>();
    private final Map<String, String> cfg = new HashMap<String, String>();
    private final Set<String> hiddenPkgs = new HashSet<String>();
    private final Map<String, String> renames = new HashMap<String, String>();
    private final Map<String, Drawable> iconCache = new HashMap<String, Drawable>();
    private final Handler handler = new Handler();
    private final Random rnd = new Random();

    private FrameLayout root;
    private FrameLayout pagesBox;
    private ScrollView startScroll;
    private FrameLayout tilesBox;
    private LinearLayout appsPage;
    private ListView appsList;
    private EditText searchBox;
    private BaseAdapter appsAdapter;
    private LinearLayout bar;
    private LinearLayout editBar;
    private TextView arrowTv;
    private FrameLayout menuScrim;
    private ScrollView menuScroll;
    private LinearLayout menuList;
    private GestureDetector gd;

    private boolean light = false;
    private int accent = ACC[5];
    private int bg;
    private int fg;
    private int sub;
    private int barBg;
    private String wallImage = "";
    private int[] wallColors = null;
    private long confStamp = -1;

    private int page = 0;
    private boolean editing = false;
    private boolean appsReady = false;
    private boolean firstAnim = true;
    private volatile boolean loadingApps = false;
    private volatile String appsSig = "";
    private boolean weatherBusy = false;
    private Tile dragTile = null;
    private ImageView wallView = null;
    private boolean turnedOut = false;

    private final Runnable rebuildTask = new Runnable() {
        @Override
        public void run() {
            if (!editing && tilesBox != null) buildTiles(false);
        }
    };

    private final Runnable notifRefresh = new Runnable() {
        @Override
        public void run() {
            handler.removeCallbacks(rebuildTask);
            handler.postDelayed(rebuildTask, 400);
        }
    };

    private final Runnable turnstileGuard = new Runnable() {
        @Override
        public void run() {
            if (turnedOut && hasWindowFocus()) {
                turnedOut = false;
                turnstileIn();
            }
        }
    };

    // ------------------------------------------------------------------
    // Utilidades
    // ------------------------------------------------------------------

    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density + 0.5f);
    }

    private int screenW() {
        return getResources().getDisplayMetrics().widthPixels;
    }

    private int screenH() {
        return getResources().getDisplayMetrics().heightPixels;
    }

    private Typeface thin() {
        return Typeface.create("sans-serif-light", Typeface.NORMAL);
    }

    private SharedPreferences prefs() {
        return getSharedPreferences(PREFS, MODE_PRIVATE);
    }

    private void toast(String s) {
        Toast.makeText(this, s, Toast.LENGTH_SHORT).show();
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

    private void writeText(File f, String text) throws Exception {
        Writer w = new OutputStreamWriter(new FileOutputStream(f), "UTF-8");
        w.write(text);
        w.close();
    }

    private AlertDialog.Builder newBuilder() {
        return new AlertDialog.Builder(this, light
                ? android.R.style.Theme_DeviceDefault_Light_Dialog_Alert
                : android.R.style.Theme_DeviceDefault_Dialog_Alert);
    }

    // ------------------------------------------------------------------
    // Configuracion (escritorio.conf, compartida con tdev)
    // ------------------------------------------------------------------

    private void loadConf() {
        cfg.clear();
        hiddenPkgs.clear();
        renames.clear();
        wallImage = "";
        wallColors = null;
        File f = confFile();
        if (!f.exists()) {
            try {
                writeText(f, "# Escritorio v45 (Lumia). Edita con tdev o con nano.\n"
                        + "modo=" + (prefs().getBoolean(K_LIGHT, false) ? "claro" : "oscuro") + "\n"
                        + "acento=\nocultar=\nfondo_imagen=\nfondo_colores=\n");
            } catch (Exception e) {
                // sin archivo
            }
        }
        if (f.exists()) {
            confStamp = confKey(f);
            try {
                BufferedReader r = new BufferedReader(new InputStreamReader(new FileInputStream(f), "UTF-8"));
                String line;
                while ((line = r.readLine()) != null) {
                    line = line.trim();
                    if (line.length() == 0 || line.startsWith("#")) continue;
                    int eq = line.indexOf('=');
                    if (eq <= 0) continue;
                    cfg.put(line.substring(0, eq).trim(), line.substring(eq + 1).trim());
                }
                r.close();
            } catch (Exception e) {
                // se usan valores por defecto
            }
        }
        SharedPreferences sp = prefs();
        String m = cfg.get("modo");
        if ("claro".equalsIgnoreCase(m)) light = true;
        else if ("oscuro".equalsIgnoreCase(m)) light = false;
        else light = sp.getBoolean(K_LIGHT, false);

        accent = sp.getInt(K_ACCENT, ACC[5]);
        String ac = cfg.get("acento");
        if (ac != null && ac.length() > 0) {
            try {
                accent = Color.parseColor(ac) | 0xFF000000;
            } catch (Exception e) {
                // color no valido
            }
        }
        String hid = cfg.get("ocultar");
        if (hid != null) {
            for (String p : hid.split(",")) if (p.trim().length() > 0) hiddenPkgs.add(p.trim());
        }
        for (Map.Entry<String, String> en : cfg.entrySet()) {
            if (en.getKey().startsWith("nombre.") && en.getValue().length() > 0) {
                renames.put(en.getKey().substring(7), en.getValue());
            }
        }
        String wi = cfg.get("fondo_imagen");
        if (wi != null) wallImage = wi;
        String wc = cfg.get("fondo_colores");
        if (wc != null && wc.length() > 0) {
            List<Integer> cs = new ArrayList<Integer>();
            for (String c : wc.split(",")) {
                try {
                    cs.add(Color.parseColor(c.trim()));
                } catch (Exception e) {
                    // ignorar
                }
            }
            if (cs.size() >= 2) {
                wallColors = new int[cs.size()];
                for (int i = 0; i < cs.size(); i++) wallColors[i] = cs.get(i);
            }
        }
    }

    private void confSet(String key, String value) {
        File f = confFile();
        try {
            List<String> lines = new ArrayList<String>();
            if (f.exists()) {
                BufferedReader r = new BufferedReader(new InputStreamReader(new FileInputStream(f), "UTF-8"));
                String line;
                while ((line = r.readLine()) != null) lines.add(line);
                r.close();
            }
            boolean done = false;
            for (int j = 0; j < lines.size(); j++) {
                if (lines.get(j).trim().startsWith(key + "=")) {
                    lines.set(j, key + "=" + value);
                    done = true;
                    break;
                }
            }
            if (!done) lines.add(key + "=" + value);
            writeText(f, TextUtils.join("\n", lines) + "\n");
            confStamp = confKey(f);
        } catch (Exception e) {
            // sin guardar
        }
    }

    private boolean checkDev() {
        File f = confFile();
        if (f.exists() && confKey(f) != confStamp) {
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

    private final Runnable shotTask = new Runnable() {
        @Override
        public void run() {
            try {
                View v = getWindow().getDecorView();
                int w = v.getWidth();
                int h = v.getHeight();
                if (w <= 0 || h <= 0) return;
                Bitmap b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
                v.draw(new android.graphics.Canvas(b));
                FileOutputStream os = new FileOutputStream(new File(devDir(), "captura.png"));
                b.compress(Bitmap.CompressFormat.PNG, 100, os);
                os.close();
                b.recycle();
            } catch (Throwable e) {
                // sin captura
            }
        }
    };

    // ------------------------------------------------------------------
    // Ciclo de vida
    // ------------------------------------------------------------------

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        try {
            FileOutputStream o = new FileOutputStream(new File(devDir(), "launcher-version"));
            o.write("v46 lumia\n".getBytes("UTF-8"));
            o.close();
        } catch (Exception e) {
            // nada
        }
        loadConf();
        bg = light ? 0xFFFFFFFF : 0xFF000000;
        fg = light ? 0xFF000000 : 0xFFFFFFFF;
        sub = light ? 0xFF666666 : 0xFFA0A0A0;
        barBg = light ? 0xFFE6E6E6 : 0xFF1B1B1B;
        getWindow().setStatusBarColor(light ? 0xFFE6E6E6 : 0xFF000000);
        getWindow().setNavigationBarColor(barBg);
        if (Build.VERSION.SDK_INT >= 23 && light) {
            getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR);
        }
        buildUi();
        loadTiles();
        buildTiles(false);
        gd = new GestureDetector(this, new GestureDetector.SimpleOnGestureListener() {
            @Override
            public boolean onFling(MotionEvent e1, MotionEvent e2, float vx, float vy) {
                if (e1 == null || e2 == null || editing || menuOpen()) return false;
                float dx = e2.getX() - e1.getX();
                float dy = e2.getY() - e1.getY();
                if (Math.abs(dx) > dp(70) && Math.abs(dx) > Math.abs(dy) * 1.6f && Math.abs(vx) > 400) {
                    if (dx < 0 && page == 0) showPage(1);
                    else if (dx > 0 && page == 1) showPage(0);
                    return true;
                }
                return false;
            }
        });
    }

    @Override
    public boolean dispatchTouchEvent(MotionEvent ev) {
        if (gd != null) gd.onTouchEvent(ev);
        return super.dispatchTouchEvent(ev);
    }

    @Override
    protected void onResume() {
        LumiaNotifService.addListener(notifRefresh);
        if (turnedOut) {
            turnedOut = false;
            turnstileIn();
        }
        super.onResume();
        if (checkDev()) return;
        loadApps();
        handler.removeCallbacks(ticker);
        handler.post(ticker);
        handler.removeCallbacks(flipTicker);
        handler.postDelayed(flipTicker, 2500);
        fetchWeather(false);
    }

    @Override
    protected void onPause() {
        LumiaNotifService.removeListener(notifRefresh);
        super.onPause();
        handler.removeCallbacks(ticker);
        handler.removeCallbacks(flipTicker);
        handler.removeCallbacks(shotTask);
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        closeMenu();
        if (editing) exitEdit();
        if (page == 1) showPage(0);
        else startScroll.smoothScrollTo(0, 0);
    }

    @Override
    public void onBackPressed() {
        if (menuOpen()) {
            closeMenu();
        } else if (editing) {
            exitEdit();
        } else if (page == 1) {
            showPage(0);
        }
        // En un escritorio, Atras en Inicio no hace nada.
    }

    private final Runnable ticker = new Runnable() {
        @Override
        public void run() {
            updateLive();
            if (checkDev()) return;
            handler.postDelayed(this, 5000);
        }
    };

    private final Runnable flipTicker = new Runnable() {
        @Override
        public void run() {
            if (!editing && page == 0 && !menuOpen() && !flippers.isEmpty()) {
                final FrameLayout f = flippers.get(rnd.nextInt(flippers.size()));
                flip(f);
                handler.postDelayed(new Runnable() {
                    @Override
                    public void run() {
                        if (f.getParent() != null && f.getChildCount() >= 2
                                && f.getChildAt(0).getVisibility() != View.VISIBLE) flip(f);
                    }
                }, 2800);
            }
            handler.postDelayed(this, 3400);
        }
    };

    // ------------------------------------------------------------------
    // Interfaz
    // ------------------------------------------------------------------

    private void applyBackground() {
        if (wallImage.length() > 0) {
            Drawable d = loadWallImage();
            if (d != null) {
                root.setBackgroundColor(bg);
                wallView = new ImageView(this);
                wallView.setScaleType(ImageView.ScaleType.CENTER_CROP);
                wallView.setImageDrawable(d);
                wallView.setScaleX(1.12f);
                wallView.setScaleY(1.12f);
                root.addView(wallView, 0, new FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
                return;
            }
        }
        if (wallColors != null) {
            root.setBackground(new GradientDrawable(GradientDrawable.Orientation.TL_BR, wallColors));
        } else {
            root.setBackgroundColor(bg);
        }
    }

    private Drawable loadWallImage() {
        try {
            String p = wallImage;
            if (p.startsWith("~/")) p = p.substring(2);
            File f = p.startsWith("/") ? new File(p) : new File(new File(getFilesDir(), "home"), p);
            if (!f.canRead()) return null;
            int sw = screenW();
            int sh = screenH();
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(f.getAbsolutePath(), o);
            if (o.outWidth <= 0 || o.outHeight <= 0) return null;
            int sample = 1;
            while (o.outWidth / (sample * 2) >= sw && o.outHeight / (sample * 2) >= sh) sample *= 2;
            BitmapFactory.Options o2 = new BitmapFactory.Options();
            o2.inSampleSize = sample;
            Bitmap src = BitmapFactory.decodeFile(f.getAbsolutePath(), o2);
            if (src == null) return null;
            float scale = Math.max((float) sw / src.getWidth(), (float) sh / src.getHeight());
            int cw = Math.min(src.getWidth(), Math.round(sw / scale));
            int ch = Math.min(src.getHeight(), Math.round(sh / scale));
            Bitmap crop = Bitmap.createBitmap(src, (src.getWidth() - cw) / 2, (src.getHeight() - ch) / 2, cw, ch);
            return new BitmapDrawable(getResources(), Bitmap.createScaledBitmap(crop, sw, sh, true));
        } catch (Throwable e) {
            return null;
        }
    }

    private TextView circleButton(String glyph, View.OnClickListener l) {
        TextView t = new TextView(this);
        t.setText(glyph);
        t.setTextColor(fg);
        t.setTextSize(16);
        t.setGravity(Gravity.CENTER);
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.OVAL);
        g.setColor(0x00000000);
        g.setStroke(dp(2), fg);
        t.setBackground(g);
        t.setOnClickListener(l);
        return t;
    }

    private FrameLayout barSlot(TextView circle) {
        FrameLayout slot = new FrameLayout(this);
        slot.addView(circle, new FrameLayout.LayoutParams(dp(40), dp(40), Gravity.CENTER));
        return slot;
    }

    private void buildUi() {
        root = new FrameLayout(this);
        root.setFitsSystemWindows(true);
        applyBackground();

        pagesBox = new FrameLayout(this);
        FrameLayout.LayoutParams plp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
        plp.bottomMargin = dp(BAR_H);
        root.addView(pagesBox, plp);

        // ---- Pagina 1: Inicio (mosaicos) ----
        startScroll = new ScrollView(this);
        startScroll.setVerticalScrollBarEnabled(false);
        startScroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        startScroll.getViewTreeObserver().addOnScrollChangedListener(
                new android.view.ViewTreeObserver.OnScrollChangedListener() {
                    @Override
                    public void onScrollChanged() {
                        if (wallView != null) wallView.setTranslationY(-startScroll.getScrollY() * 0.10f);
                    }
                });
        tilesBox = new FrameLayout(this);
        startScroll.addView(tilesBox, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(600)));
        tilesBox.setOnDragListener(new View.OnDragListener() {
            @Override
            public boolean onDrag(View v, DragEvent ev) {
                int a = ev.getAction();
                if (a == DragEvent.ACTION_DRAG_STARTED) return dragTile != null;
                if (a == DragEvent.ACTION_DRAG_LOCATION) {
                    float vy = ev.getY() - startScroll.getScrollY();
                    if (vy < dp(90)) startScroll.scrollBy(0, -dp(14));
                    else if (vy > startScroll.getHeight() - dp(90)) startScroll.scrollBy(0, dp(14));
                    return true;
                }
                if (a == DragEvent.ACTION_DROP) {
                    dropAt(ev.getX(), ev.getY());
                    return true;
                }
                if (a == DragEvent.ACTION_DRAG_ENDED) {
                    dragTile = null;
                    buildTiles(false);
                    return true;
                }
                return true;
            }
        });
        pagesBox.addView(startScroll, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // ---- Pagina 2: Aplicaciones ----
        appsPage = new LinearLayout(this);
        appsPage.setOrientation(LinearLayout.VERTICAL);
        appsPage.setPadding(dp(16), dp(12), dp(16), 0);
        appsPage.setBackgroundColor(light ? 0xF2FFFFFF : 0xF2000000);
        appsPage.setVisibility(View.GONE);
        appsPage.setClickable(true);
        TextView head = new TextView(this);
        head.setText("aplicaciones");
        head.setTextColor(fg);
        head.setTextSize(34);
        head.setTypeface(thin());
        appsPage.addView(head);
        searchBox = new EditText(this);
        searchBox.setHint("buscar");
        searchBox.setHintTextColor(sub);
        searchBox.setTextColor(fg);
        searchBox.setSingleLine(true);
        searchBox.setTextSize(17);
        GradientDrawable sbg = new GradientDrawable();
        sbg.setColor(0x00000000);
        sbg.setStroke(dp(2), sub);
        searchBox.setBackground(sbg);
        searchBox.setPadding(dp(12), dp(8), dp(12), dp(8));
        searchBox.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int a, int b, int c) {
            }

            @Override
            public void onTextChanged(CharSequence s, int a, int b, int c) {
                rebuildRows();
            }

            @Override
            public void afterTextChanged(Editable s) {
            }
        });
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        slp.topMargin = dp(8);
        slp.bottomMargin = dp(6);
        appsPage.addView(searchBox, slp);
        appsList = new ListView(this);
        appsList.setDivider(null);
        appsList.setVerticalScrollBarEnabled(false);
        appsAdapter = new RowAdapter();
        appsList.setAdapter(appsAdapter);
        appsPage.addView(appsList, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        pagesBox.addView(appsPage, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // ---- Barra inferior ----
        bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setBackgroundColor(barBg);
        TextView searchBtn = circleButton("\uD83D\uDD0D", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showPage(1);
                searchBox.requestFocus();
                InputMethodManager imm = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
                if (imm != null) imm.showSoftInput(searchBox, 0);
            }
        });
        arrowTv = circleButton("\u2192", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showPage(page == 0 ? 1 : 0);
            }
        });
        TextView moreBtn = circleButton("\u2022\u2022\u2022", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (menuOpen()) closeMenu();
                else showMainMenu();
            }
        });
        bar.addView(barSlot(searchBtn), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));
        bar.addView(barSlot(arrowTv), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));
        bar.addView(barSlot(moreBtn), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));
        root.addView(bar, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(BAR_H), Gravity.BOTTOM));

        editBar = new LinearLayout(this);
        editBar.setOrientation(LinearLayout.HORIZONTAL);
        editBar.setGravity(Gravity.CENTER);
        editBar.setBackgroundColor(accent);
        TextView done = new TextView(this);
        done.setText("\u2713  listo");
        done.setTextColor(Color.WHITE);
        done.setTextSize(20);
        done.setTypeface(thin());
        done.setGravity(Gravity.CENTER);
        done.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                exitEdit();
            }
        });
        editBar.addView(done, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        editBar.setVisibility(View.GONE);
        root.addView(editBar, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(BAR_H), Gravity.BOTTOM));

        // ---- Menu superpuesto ----
        menuScrim = new FrameLayout(this);
        menuScrim.setBackgroundColor(0x88000000);
        menuScrim.setVisibility(View.GONE);
        menuScrim.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                closeMenu();
            }
        });
        menuScroll = new ScrollView(this);
        menuScroll.setBackgroundColor(barBg);
        menuList = new LinearLayout(this);
        menuList.setOrientation(LinearLayout.VERTICAL);
        menuList.setPadding(0, dp(8), 0, dp(8));
        menuScroll.addView(menuList, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        menuScroll.setClickable(true);
        menuScrim.addView(menuScroll, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM));
        FrameLayout.LayoutParams mlp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
        mlp.bottomMargin = dp(BAR_H);
        root.addView(menuScrim, mlp);

        setContentView(root);
    }

    private void showPage(final int p) {
        if (p == page) return;
        page = p;
        int w = screenW();
        if (p == 1) {
            appsPage.setVisibility(View.VISIBLE);
            appsPage.setTranslationX(w);
            appsPage.animate().translationX(0f).setDuration(240).start();
            startScroll.animate().translationX(-w / 3f).alpha(0f).setDuration(240).start();
            arrowTv.setText("\u2190");
        } else {
            hideKeyboard();
            appsPage.animate().translationX(w).setDuration(240).withEndAction(new Runnable() {
                @Override
                public void run() {
                    if (page == 0) appsPage.setVisibility(View.GONE);
                }
            }).start();
            startScroll.animate().translationX(0f).alpha(1f).setDuration(240).start();
            arrowTv.setText("\u2192");
        }
    }

    private void hideKeyboard() {
        InputMethodManager imm = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
        if (imm != null && searchBox != null) imm.hideSoftInputFromWindow(searchBox.getWindowToken(), 0);
    }

    // ------------------------------------------------------------------
    // Mosaicos: estado
    // ------------------------------------------------------------------

    private void loadTiles() {
        tiles.clear();
        String s = prefs().getString(K_TILES, null);
        if (s == null) {
            tiles.add(new Tile("__clock__", 2));
            tiles.add(new Tile("__weather__", 1));
            tiles.add(new Tile("__terminal__", 1));
            tiles.add(new Tile("__ai__", 1));
            tiles.add(new Tile("__files__", 1));
            tiles.add(new Tile("__auto__", 1));
            tiles.add(new Tile("__settings__", 1));
            tiles.add(new Tile("__battery__", 0));
            tiles.add(new Tile("com.anthropic.claude", 1));
            saveTiles();
        } else {
            for (String part : s.split(",")) {
                int c = part.lastIndexOf(':');
                if (c <= 0) continue;
                try {
                    int sz = Integer.parseInt(part.substring(c + 1));
                    if (sz < 0 || sz > 2) sz = 1;
                    tiles.add(new Tile(part.substring(0, c), sz));
                } catch (Exception e) {
                    // se ignora
                }
            }
        }
    }

    private void saveTiles() {
        StringBuilder sb = new StringBuilder();
        for (Tile t : tiles) {
            if (sb.length() > 0) sb.append(",");
            sb.append(t.id).append(":").append(t.size);
        }
        prefs().edit().putString(K_TILES, sb.toString()).apply();
    }

    private Tile findTile(String id) {
        for (Tile t : tiles) if (t.id.equals(id)) return t;
        return null;
    }

    private App find(String pkg) {
        for (App a : all) if (a.pkg.equals(pkg)) return a;
        return null;
    }

    private boolean renderable(Tile t) {
        if (t.id.startsWith("__")) return true;
        return appsReady && find(t.id) != null;
    }

    private String[] special(String id) {
        if (id.equals("__terminal__")) return new String[]{"terminal", ">_"};
        if (id.equals("__settings__")) return new String[]{"ajustes", "\u2699"};
        if (id.equals("__ai__")) return new String[]{"asistente", "\u2726"};
        if (id.equals("__auto__")) return new String[]{"autorespuesta", "\uD83D\uDCAC"};
        if (id.equals("__files__")) return new String[]{"archivos", "\uD83D\uDCC1"};
        if (id.equals("__clock__")) return new String[]{"reloj", ""};
        if (id.equals("__weather__")) return new String[]{"clima", ""};
        if (id.equals("__battery__")) return new String[]{"batería", ""};
        if (id.equals("__center__")) return new String[]{"actividades", "\uD83D\uDD14"};
        if (id.equals("__lock__")) return new String[]{"bloqueo", "\uD83D\uDD12"};
        if (id.equals("__contacts__")) return new String[]{"contactos", "\uD83D\uDC64"};
        if (id.equals("__photos__")) return new String[]{"fotos", "\uD83D\uDDBC"};
        if (id.equals("__music__")) return new String[]{"música", "\uD83C\uDFB5"};
        return null;
    }

    private String labelOf(Tile t) {
        String[] sp = special(t.id);
        if (sp != null) return sp[0];
        App a = find(t.id);
        return a != null ? a.label : t.id;
    }

    /** Pedidos de "tdev escritorio todas|agregar": se aplican una sola vez. */
    private void applyDeskCommands() {
        SharedPreferences sp = prefs();
        boolean changed = false;
        String t = cfg.get("escritorio_todas");
        if (t != null && t.length() > 0 && !t.equals(sp.getString("desk_todas_done", ""))) {
            for (App a : all) {
                if (getPackageName().equals(a.pkg)) continue;
                if (findTile(a.pkg) == null) {
                    tiles.add(new Tile(a.pkg, 0));
                    changed = true;
                }
            }
            sp.edit().putString("desk_todas_done", t).apply();
        }
        String ag = cfg.get("escritorio_agregar");
        if (ag != null) {
            int c = ag.indexOf(':');
            if (c > 0 && !ag.equals(sp.getString("desk_add_done", ""))) {
                for (String p : ag.substring(c + 1).split(",")) {
                    p = p.trim();
                    if (p.length() > 0 && find(p) != null && findTile(p) == null) {
                        tiles.add(new Tile(p, 1));
                        changed = true;
                    }
                }
                sp.edit().putString("desk_add_done", ag).apply();
            }
        }
        if (changed) saveTiles();
        try {
            StringBuilder sb = new StringBuilder();
            for (Tile x : tiles) sb.append(x.id).append("\n");
            writeText(new File(devDir(), "escritorio.txt"), sb.toString());
        } catch (Exception e) {
            // ignorar
        }
    }

    // ------------------------------------------------------------------
    // Mosaicos: dibujo
    // ------------------------------------------------------------------

    private void buildTiles(boolean animate) {
        if (tilesBox == null) return;
        tilesBox.removeAllViews();
        flippers.clear();
        weatherViews.clear();
        batViews.clear();
        int margin = dp(10);
        int gap = dp(6);
        int cell = (screenW() - 2 * margin - 3 * gap) / 4;
        int top = dp(14);
        List<boolean[]> grid = new ArrayList<boolean[]>();
        int n = 0;
        for (Tile t : tiles) {
            if (!renderable(t)) continue;
            int cw = t.size == 2 ? 4 : (t.size == 1 ? 2 : 1);
            int ch = t.size == 0 ? 1 : 2;
            int pr = 0;
            int pc = 0;
            boolean placed = false;
            for (int r = 0; !placed; r++) {
                while (grid.size() < r + ch) grid.add(new boolean[4]);
                for (int c = 0; c + cw <= 4 && !placed; c++) {
                    boolean free = true;
                    for (int i = 0; i < ch && free; i++) {
                        for (int j = 0; j < cw; j++) {
                            if (grid.get(r + i)[c + j]) {
                                free = false;
                                break;
                            }
                        }
                    }
                    if (free) {
                        pr = r;
                        pc = c;
                        placed = true;
                        for (int i = 0; i < ch; i++) for (int j = 0; j < cw; j++) grid.get(r + i)[c + j] = true;
                    }
                }
            }
            int wpx = cw * cell + (cw - 1) * gap;
            int hpx = ch * cell + (ch - 1) * gap;
            FrameLayout f = makeTile(t, wpx, hpx);
            FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(wpx, hpx);
            lp.leftMargin = margin + pc * (cell + gap);
            lp.topMargin = top + pr * (cell + gap);
            tilesBox.addView(f, lp);
            if (animate) {
                f.setAlpha(0f);
                f.setPivotX(0f);
                f.setRotationY(70f);
                f.animate().alpha(1f).rotationY(0f).setDuration(330).setStartDelay(n * 40L).start();
            }
            n++;
        }
        int height = top + grid.size() * (cell + gap) + dp(40);
        int minH = screenH();
        tilesBox.setLayoutParams(new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Math.max(height, minH)));
        updateLive();
    }

    private int tileColor() {
        return wallImage.length() > 0 ? ((accent & 0x00FFFFFF) | 0xCC000000) : accent;
    }

    private FrameLayout makeTile(final Tile t, int w, int h) {
        final FrameLayout f = new FrameLayout(this);
        f.setBackgroundColor(tileColor());
        f.setTag(t);
        f.setCameraDistance(8000f * getResources().getDisplayMetrics().density);
        f.addView(withBadge(frontFace(t, w, h), t));
        View back = (t.size > 0 && !t.id.equals("__clock__") && !t.id.equals("__weather__")
                && !t.id.equals("__battery__")) ? backFace(t) : null;
        if (back != null) {
            back.setVisibility(View.GONE);
            f.addView(back);
            flippers.add(f);
        }
        f.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (!editing) activate(t);
            }
        });
        f.setOnLongClickListener(new View.OnLongClickListener() {
            @Override
            public boolean onLongClick(View v) {
                if (!editing) enterEdit();
                dragTile = t;
                try {
                    v.startDrag(ClipData.newPlainText("tile", t.id), new View.DragShadowBuilder(v), null, 0);
                    v.setAlpha(0.3f);
                } catch (Exception e) {
                    dragTile = null;
                }
                return true;
            }
        });
        f.setOnTouchListener(new View.OnTouchListener() {
            @Override
            public boolean onTouch(View v, MotionEvent ev) {
                if (editing) return false;
                int a = ev.getActionMasked();
                if (a == MotionEvent.ACTION_DOWN) {
                    float nx = (ev.getX() / Math.max(1, v.getWidth())) - 0.5f;
                    float ny = (ev.getY() / Math.max(1, v.getHeight())) - 0.5f;
                    v.animate().scaleX(0.95f).scaleY(0.95f).rotationY(nx * 24f).rotationX(-ny * 24f)
                            .setDuration(90).start();
                } else if (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL) {
                    v.animate().scaleX(1f).scaleY(1f).rotationY(0f).rotationX(0f).setDuration(140).start();
                }
                return false;
            }
        });
        if (editing) {
            f.setScaleX(0.93f);
            f.setScaleY(0.93f);
            addEditOverlays(f, t);
        }
        return f;
    }

    private TextView whiteLabel(String s, float sp) {
        TextView tv = new TextView(this);
        tv.setText(s);
        tv.setTextColor(Color.WHITE);
        tv.setTextSize(sp);
        tv.setSingleLine(true);
        tv.setEllipsize(TextUtils.TruncateAt.END);
        return tv;
    }

    private View frontFace(Tile t, int w, int h) {
        String id = t.id;
        int minSide = Math.min(w, h);

        if (id.equals("__clock__")) {
            LinearLayout l = new LinearLayout(this);
            l.setOrientation(LinearLayout.VERTICAL);
            l.setGravity(Gravity.BOTTOM | Gravity.START);
            l.setPadding(dp(12), dp(6), dp(12), dp(8));
            TextClock tc = new TextClock(this);
            tc.setFormat24Hour("HH:mm");
            tc.setFormat12Hour("h:mm");
            tc.setTextColor(Color.WHITE);
            tc.setTypeface(thin());
            tc.setTextSize(t.size == 0 ? 18 : (t.size == 1 ? 40 : 56));
            l.addView(tc);
            if (t.size > 0) {
                TextClock d = new TextClock(this);
                d.setFormat24Hour("EEEE, d 'de' MMMM");
                d.setFormat12Hour("EEEE, d 'de' MMMM");
                d.setTextColor(Color.WHITE);
                d.setTextSize(14);
                l.addView(d);
            }
            return l;
        }

        if (id.equals("__weather__")) {
            TextView tv = new TextView(this);
            tv.setTag(Integer.valueOf(t.size));
            tv.setTextColor(Color.WHITE);
            tv.setTextSize(13);
            tv.setGravity(Gravity.BOTTOM | Gravity.START);
            tv.setPadding(dp(10), dp(6), dp(10), dp(8));
            weatherViews.add(tv);
            setWeatherText(tv, false);
            return tv;
        }

        if (id.equals("__battery__")) {
            TextView tv = new TextView(this);
            tv.setTag(Integer.valueOf(t.size));
            tv.setTextColor(Color.WHITE);
            tv.setTypeface(thin());
            tv.setTextSize(t.size == 0 ? 16 : 34);
            tv.setGravity(Gravity.CENTER);
            batViews.add(tv);
            setBatteryText(tv);
            return tv;
        }

        FrameLayout f2 = new FrameLayout(this);
        String[] sp = special(id);
        int bottom = t.size > 0 ? dp(14) : 0;
        if (sp != null) {
            TextView g = new TextView(this);
            g.setText(sp[1]);
            g.setTextColor(Color.WHITE);
            g.setGravity(Gravity.CENTER);
            g.setTextSize(TypedValue.COMPLEX_UNIT_PX, minSide * (t.size == 0 ? 0.5f : 0.34f));
            FrameLayout.LayoutParams glp = new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
            glp.bottomMargin = bottom;
            f2.addView(g, glp);
        } else {
            App a = find(id);
            ImageView iv = new ImageView(this);
            if (a != null) iv.setImageDrawable(a.icon);
            int sz = t.size == 0 ? (int) (w * 0.62f) : Math.min(dp(64), (int) (minSide * 0.4f));
            FrameLayout.LayoutParams ilp = new FrameLayout.LayoutParams(sz, sz, Gravity.CENTER);
            ilp.bottomMargin = bottom;
            f2.addView(iv, ilp);
        }
        if (t.size > 0) {
            TextView lb = whiteLabel(labelOf(t), 13);
            FrameLayout.LayoutParams llp = new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                    Gravity.BOTTOM | Gravity.START);
            llp.leftMargin = dp(8);
            llp.bottomMargin = dp(6);
            llp.rightMargin = dp(8);
            f2.addView(lb, llp);
        }
        return f2;
    }

    private View backFace(Tile t) {
        TextView tv = new TextView(this);
        tv.setText(backText(t));
        tv.setMaxLines(4);
        tv.setEllipsize(TextUtils.TruncateAt.END);
        tv.setTextColor(Color.WHITE);
        tv.setTextSize(t.size == 2 ? 26 : 19);
        tv.setTypeface(thin());
        tv.setGravity(Gravity.CENTER);
        tv.setPadding(dp(8), dp(8), dp(8), dp(8));
        return tv;
    }

    private void flip(final FrameLayout f) {
        if (editing || f.getChildCount() < 2) return;
        f.animate().rotationX(90f).setDuration(220).withEndAction(new Runnable() {
            @Override
            public void run() {
                View a = f.getChildAt(0);
                View b = f.getChildAt(1);
                boolean toBack = a.getVisibility() == View.VISIBLE;
                a.setVisibility(toBack ? View.GONE : View.VISIBLE);
                b.setVisibility(toBack ? View.VISIBLE : View.GONE);
                f.setRotationX(-90f);
                f.animate().rotationX(0f).setDuration(220).start();
            }
        }).start();
    }

    private void addEditOverlays(final FrameLayout f, final Tile t) {
        TextView x = badge("\u2715");
        FrameLayout.LayoutParams xlp = new FrameLayout.LayoutParams(dp(30), dp(30), Gravity.TOP | Gravity.END);
        xlp.topMargin = dp(4);
        xlp.rightMargin = dp(4);
        x.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                tiles.remove(t);
                saveTiles();
                buildTiles(false);
            }
        });
        f.addView(x, xlp);
        TextView r = badge("\u2194");
        FrameLayout.LayoutParams rlp = new FrameLayout.LayoutParams(dp(30), dp(30), Gravity.BOTTOM | Gravity.END);
        rlp.bottomMargin = dp(4);
        rlp.rightMargin = dp(4);
        r.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                t.size = (t.size + 1) % 3;
                saveTiles();
                buildTiles(false);
            }
        });
        f.addView(r, rlp);
    }

    private TextView badge(String glyph) {
        TextView b = new TextView(this);
        b.setText(glyph);
        b.setTextColor(0xFF000000);
        b.setTextSize(15);
        b.setGravity(Gravity.CENTER);
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.OVAL);
        g.setColor(0xDDFFFFFF);
        b.setBackground(g);
        return b;
    }

    private void dropAt(float x, float y) {
        if (dragTile == null) return;
        Tile target = null;
        for (int i = 0; i < tilesBox.getChildCount(); i++) {
            View c = tilesBox.getChildAt(i);
            if (x >= c.getLeft() && x <= c.getRight() && y >= c.getTop() && y <= c.getBottom()) {
                Object tag = c.getTag();
                if (tag instanceof Tile) target = (Tile) tag;
                break;
            }
        }
        if (target == null || target == dragTile) return;
        int from = tiles.indexOf(dragTile);
        int to = tiles.indexOf(target);
        if (from < 0 || to < 0) return;
        tiles.remove(from);
        tiles.add(to, dragTile);
        saveTiles();
    }

    private void enterEdit() {
        if (editing) return;
        editing = true;
        if (page == 1) showPage(0);
        bar.setVisibility(View.GONE);
        editBar.setVisibility(View.VISIBLE);
        buildTiles(false);
    }

    private void exitEdit() {
        if (!editing) return;
        editing = false;
        editBar.setVisibility(View.GONE);
        bar.setVisibility(View.VISIBLE);
        buildTiles(false);
    }

    private void activate(Tile t) {
        String id = t.id;
        if (id.equals("__terminal__")) openTerminal();
        else if (id.equals("__settings__")) openSystem(Settings.ACTION_SETTINGS);
        else if (id.equals("__ai__")) openActivity(AiActivity.class, "el asistente");
        else if (id.equals("__auto__")) openActivity(AutoReplyActivity.class, "la autorespuesta");
        else if (id.equals("__files__")) openActivity(FileManagerActivity.class, "el gestor de archivos");
        else if (id.equals("__clock__")) openSystem("android.intent.action.SHOW_ALARMS");
        else if (id.equals("__center__")) openActivity(ActivityCenterActivity.class, "el centro de actividades");
        else if (id.equals("__lock__")) openActivity(LockActivity.class, "la pantalla de bloqueo");
        else if (id.equals("__contacts__")) openHub("contactos");
        else if (id.equals("__photos__")) openHub("fotos");
        else if (id.equals("__music__")) openHub("musica");
        else if (id.equals("__battery__")) openSystem(Intent.ACTION_POWER_USAGE_SUMMARY);
        else if (id.equals("__weather__")) {
            toast("Actualizando clima\u2026");
            fetchWeather(true);
        } else launch(id);
    }

    // ------------------------------------------------------------------
    // Datos vivos: bateria y clima
    // ------------------------------------------------------------------

    private void setBatteryText(TextView tv) {
        int size = ((Integer) tv.getTag()).intValue();
        try {
            Intent b = registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
            if (b != null) {
                int level = b.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
                int scale = b.getIntExtra(BatteryManager.EXTRA_SCALE, -1);
                int st = b.getIntExtra(BatteryManager.EXTRA_STATUS, -1);
                boolean ch = st == BatteryManager.BATTERY_STATUS_CHARGING || st == BatteryManager.BATTERY_STATUS_FULL;
                int pct = (scale > 0 && level >= 0) ? (level * 100 / scale) : -1;
                String s = pct >= 0 ? pct + "%" : "--";
                if (ch) s = "\u26A1" + s;
                tv.setText(size == 0 ? s : s + (size > 0 ? "\nbatería" : ""));
                return;
            }
        } catch (Exception e) {
            // sin dato
        }
        tv.setText("--");
    }

    private void setWeatherText(TextView tv, boolean failed) {
        int size = ((Integer) tv.getTag()).intValue();
        String txt = prefs().getString(K_WTXT, null);
        if (txt == null) {
            tv.setText(failed ? "clima no disponible" : "cargando clima\u2026");
            return;
        }
        String[] p = txt.split("\\|");
        if (p.length < 4) {
            tv.setText("clima no disponible");
            return;
        }
        String big = p[0].trim() + " " + p[1].trim().replace("+", "");
        if (size == 0) {
            tv.setText(big);
            return;
        }
        SpannableStringBuilder sb = new SpannableStringBuilder(big + "\n" + p[2].trim() + "\n" + p[3].trim());
        sb.setSpan(new RelativeSizeSpan(2.3f), 0, big.length(), 0);
        tv.setText(sb);
    }

    private void updateLive() {
        for (TextView tv : batViews) setBatteryText(tv);
        for (TextView tv : weatherViews) setWeatherText(tv, false);
    }

    private void fetchWeather(boolean force) {
        if (weatherBusy) return;
        SharedPreferences sp = prefs();
        long last = sp.getLong(K_WTIME, 0);
        boolean have = sp.getString(K_WTXT, null) != null;
        if (!force && have && System.currentTimeMillis() - last < 20L * 60L * 1000L) return;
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
                        BufferedReader br = new BufferedReader(new InputStreamReader(c.getInputStream(), "UTF-8"));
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
                            prefs().edit().putString(K_WTXT, out).putLong(K_WTIME, System.currentTimeMillis()).apply();
                        }
                        for (TextView tv : weatherViews) setWeatherText(tv, out == null);
                    }
                });
            }
        }).start();
    }

    // ------------------------------------------------------------------
    // Aplicaciones
    // ------------------------------------------------------------------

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
                    TreeSet<String> names = new TreeSet<String>();
                    for (ResolveInfo r0 : ris) names.add(r0.activityInfo.packageName);
                    final String sig = names.toString() + hiddenPkgs + renames;
                    if (appsReady && sig.equals(appsSig)) return;
                    final List<App> list = new ArrayList<App>();
                    StringBuilder dump = new StringBuilder();
                    Set<String> seen = new HashSet<String>();
                    for (ResolveInfo ri : ris) {
                        String pkg = ri.activityInfo.packageName;
                        if (!seen.add(pkg)) continue;
                        String lbl = String.valueOf(ri.loadLabel(pm));
                        dump.append(pkg).append('|').append(lbl.replace("|", " ").replace("\n", " ")).append('\n');
                        if (hiddenPkgs.contains(pkg)) continue;
                        App a = new App();
                        a.pkg = pkg;
                        String rn = renames.get(pkg);
                        a.label = rn != null ? rn : lbl;
                        Drawable ic = iconCache.get(pkg);
                        if (ic == null) {
                            ic = ri.loadIcon(pm);
                            iconCache.put(pkg, ic);
                        }
                        a.icon = ic;
                        list.add(a);
                    }
                    try {
                        writeText(new File(devDir(), "apps.txt"), dump.toString());
                    } catch (Exception ignored) {
                    }
                    Collections.sort(list, new Comparator<App>() {
                        @Override
                        public int compare(App x, App y) {
                            return x.label.compareToIgnoreCase(y.label);
                        }
                    });
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            all.clear();
                            all.addAll(list);
                            appsSig = sig;
                            appsReady = true;
                            applyDeskCommands();
                            rebuildRows();
                            if (!editing) {
                                buildTiles(firstAnim);
                                firstAnim = false;
                            }
                        }
                    });
                } finally {
                    loadingApps = false;
                }
            }
        }).start();
    }

    private String letterOf(String label) {
        if (label == null || label.length() == 0) return "#";
        String n = Normalizer.normalize(label.substring(0, 1), Normalizer.Form.NFD).replaceAll("\\p{M}", "");
        if (n.matches("[A-Za-z]")) return n.toUpperCase(Locale.ROOT);
        return "#";
    }

    private void rebuildRows() {
        rows.clear();
        String q = searchBox == null ? "" : searchBox.getText().toString().trim().toLowerCase(Locale.getDefault());
        String last = "";
        for (App a : all) {
            if (q.length() > 0) {
                if (!a.label.toLowerCase(Locale.getDefault()).contains(q)) continue;
                Row r = new Row();
                r.app = a;
                rows.add(r);
                continue;
            }
            String l = letterOf(a.label);
            if (!l.equals(last)) {
                Row h = new Row();
                h.header = true;
                h.letter = l;
                rows.add(h);
                last = l;
            }
            Row r = new Row();
            r.app = a;
            rows.add(r);
        }
        if (appsAdapter != null) appsAdapter.notifyDataSetChanged();
    }

    private class RowAdapter extends BaseAdapter {
        @Override
        public int getCount() {
            return rows.size();
        }

        @Override
        public Object getItem(int i) {
            return rows.get(i);
        }

        @Override
        public long getItemId(int i) {
            return i;
        }

        @Override
        public int getViewTypeCount() {
            return 2;
        }

        @Override
        public int getItemViewType(int i) {
            return rows.get(i).header ? 0 : 1;
        }

        @Override
        public View getView(int i, View convert, ViewGroup parent) {
            final Row r = rows.get(i);
            if (r.header) {
                TextView t = convert instanceof TextView ? (TextView) convert : new TextView(HomeActivity.this);
                t.setText(r.letter.toLowerCase(Locale.ROOT));
                t.setTextColor(accent);
                t.setTextSize(28);
                t.setTypeface(thin());
                t.setGravity(Gravity.CENTER);
                GradientDrawable g = new GradientDrawable();
                g.setColor(0x00000000);
                g.setStroke(dp(2), accent);
                t.setBackground(g);
                AbsListViewLp(t);
                final String letter = r.letter;
                t.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        showLetterJump();
                    }
                });
                return t;
            }
            LinearLayout row;
            ImageView iv;
            TextView lb;
            if (convert instanceof LinearLayout) {
                row = (LinearLayout) convert;
                FrameLayout box = (FrameLayout) row.getChildAt(0);
                iv = (ImageView) box.getChildAt(0);
                lb = (TextView) row.getChildAt(1);
            } else {
                row = new LinearLayout(HomeActivity.this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setPadding(0, dp(6), 0, dp(6));
                FrameLayout box = new FrameLayout(HomeActivity.this);
                box.setBackgroundColor(accent);
                iv = new ImageView(HomeActivity.this);
                box.addView(iv, new FrameLayout.LayoutParams(dp(38), dp(38), Gravity.CENTER));
                row.addView(box, new LinearLayout.LayoutParams(dp(54), dp(54)));
                lb = new TextView(HomeActivity.this);
                lb.setTextColor(fg);
                lb.setTextSize(21);
                lb.setTypeface(thin());
                lb.setSingleLine(true);
                lb.setEllipsize(TextUtils.TruncateAt.END);
                LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                llp.leftMargin = dp(14);
                row.addView(lb, llp);
            }
            iv.setImageDrawable(r.app.icon);
            lb.setText(r.app.label);
            row.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    launch(r.app.pkg);
                }
            });
            row.setOnLongClickListener(new View.OnLongClickListener() {
                @Override
                public boolean onLongClick(View v) {
                    appMenu(r.app);
                    return true;
                }
            });
            return row;
        }

        private void AbsListViewLp(View v) {
            v.setLayoutParams(new ListView.LayoutParams(dp(54), dp(54)));
        }
    }

    private void showLetterJump() {
        final Set<String> have = new HashSet<String>();
        final Map<String, Integer> pos = new HashMap<String, Integer>();
        for (int i = 0; i < rows.size(); i++) {
            Row r = rows.get(i);
            if (r.header) {
                have.add(r.letter);
                pos.put(r.letter, i);
            }
        }
        String[] letters = new String[27];
        for (int i = 0; i < 26; i++) letters[i] = String.valueOf((char) ('A' + i));
        letters[26] = "#";
        final AlertDialog[] dlg = new AlertDialog[1];
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(dp(12), dp(12), dp(12), dp(12));
        LinearLayout rowL = null;
        for (int i = 0; i < letters.length; i++) {
            if (i % 4 == 0) {
                rowL = new LinearLayout(this);
                rowL.setOrientation(LinearLayout.HORIZONTAL);
                col.addView(rowL);
            }
            final String L = letters[i];
            boolean on = have.contains(L);
            TextView t = new TextView(this);
            t.setText(L.toLowerCase(Locale.ROOT));
            t.setTextSize(26);
            t.setTypeface(thin());
            t.setGravity(Gravity.CENTER);
            t.setTextColor(on ? Color.WHITE : (light ? 0xFF999999 : 0xFF666666));
            t.setBackgroundColor(on ? accent : (light ? 0xFFDDDDDD : 0xFF2A2A2A));
            if (on) {
                t.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        dlg[0].dismiss();
                        appsList.setSelection(pos.get(L).intValue());
                    }
                });
            }
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(64), dp(64));
            lp.setMargins(dp(3), dp(3), dp(3), dp(3));
            rowL.addView(t, lp);
        }
        ScrollView sv = new ScrollView(this);
        sv.addView(col);
        dlg[0] = newBuilder().setTitle("ir a").setView(sv).show();
    }

    private void appMenu(final App a) {
        final boolean pinned = findTile(a.pkg) != null;
        List<String> labels = new ArrayList<String>();
        List<Runnable> acts = new ArrayList<Runnable>();
        labels.add(pinned ? "quitar de inicio" : "anclar a inicio");
        acts.add(new Runnable() {
            @Override
            public void run() {
                if (pinned) {
                    tiles.remove(findTile(a.pkg));
                } else {
                    tiles.add(new Tile(a.pkg, 1));
                }
                saveTiles();
                buildTiles(false);
                toast(pinned ? "Quitada de Inicio" : "Anclada a Inicio");
            }
        });
        labels.add("información de la app");
        acts.add(new Runnable() {
            @Override
            public void run() {
                try {
                    Intent i = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + a.pkg));
                    i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    startActivity(i);
                } catch (Exception e) {
                    toast("No disponible");
                }
            }
        });
        labels.add("desinstalar");
        acts.add(new Runnable() {
            @Override
            public void run() {
                if (a.pkg.equals(getPackageName())) {
                    toast("Esta es tu terminal y escritorio; no se desinstala desde aquí");
                    return;
                }
                try {
                    Intent i = new Intent(Intent.ACTION_DELETE, Uri.parse("package:" + a.pkg));
                    i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    startActivity(i);
                } catch (Exception e) {
                    toast("No se pudo desinstalar");
                }
            }
        });
        showMenu(a.label, labels, acts);
    }

    private void launch(String pkg) {
        if (page == 0 && !editing && getPackageManager().getLaunchIntentForPackage(pkg) != null) turnstileOut();
        launch2(pkg);
    }

    private void launch2(String pkg) {
        Intent i = getPackageManager().getLaunchIntentForPackage(pkg);
        if (i == null) {
            toast("No se puede abrir esa app");
            return;
        }
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            startActivity(i);
        } catch (Exception e) {
            toast("No se puede abrir esa app");
        }
    }

    private View withBadge(View face, Tile t) {
        if (editing) return face;
        int n = 0;
        LumiaNotifService.Item last = null;
        if (t.id.equals("__center__")) {
            n = LumiaNotifService.totalCount();
        } else if (!t.id.startsWith("__")) {
            n = LumiaNotifService.count(t.id);
            last = LumiaNotifService.last(t.id);
        }
        if (n <= 0) return face;
        FrameLayout fl = new FrameLayout(this);
        fl.addView(face, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        TextView b = new TextView(this);
        b.setText(String.valueOf(n > 99 ? 99 : n));
        b.setTextColor(Color.WHITE);
        b.setTypeface(thin());
        b.setTextSize(t.size == 0 ? 13 : 24);
        b.setGravity(Gravity.CENTER);
        b.setPadding(dp(7), 0, dp(7), 0);
        b.setBackgroundColor(0x77000000);
        FrameLayout.LayoutParams blp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP | Gravity.END);
        blp.topMargin = dp(4);
        blp.rightMargin = dp(4);
        fl.addView(b, blp);
        if (t.size == 2 && last != null) {
            String body = last.title.length() > 0 ? last.title : "";
            if (last.text.length() > 0) body = body.length() > 0 ? body + "\n" + last.text : last.text;
            if (body.length() > 0) {
                TextView m = new TextView(this);
                m.setText(body);
                m.setTextColor(Color.WHITE);
                m.setTextSize(13);
                m.setMaxLines(2);
                m.setEllipsize(TextUtils.TruncateAt.END);
                FrameLayout.LayoutParams mlp = new FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                        Gravity.TOP | Gravity.START);
                mlp.leftMargin = dp(10);
                mlp.topMargin = dp(8);
                mlp.rightMargin = dp(56);
                fl.addView(m, mlp);
            }
        }
        return fl;
    }

    private String backText(Tile t) {
        if (!t.id.startsWith("__")) {
            LumiaNotifService.Item it = LumiaNotifService.last(t.id);
            if (it != null) {
                String s = it.title.length() > 0 ? it.title : labelOf(t);
                if (it.text.length() > 0) s = s + "\n" + it.text;
                return s;
            }
        }
        return labelOf(t);
    }

    private void openHub(String which) {
        try {
            Intent i = new Intent(this, HubActivity.class);
            i.putExtra("hub", which);
            startActivity(i);
        } catch (Exception e) {
            toast("No se pudo abrir");
        }
    }

    private void pinHubs() {
        String[] ids = {"__center__", "__contacts__", "__photos__", "__music__", "__lock__"};
        int[] sz = {1, 1, 1, 1, 0};
        boolean ch = false;
        for (int i = 0; i < ids.length; i++) {
            if (findTile(ids[i]) == null) {
                tiles.add(new Tile(ids[i], sz[i]));
                ch = true;
            }
        }
        if (ch) {
            saveTiles();
            buildTiles(true);
            toast("Hubs anclados a Inicio");
        } else {
            toast("Ya están en Inicio");
        }
    }

    private void turnstileOut() {
        if (page != 0 || startScroll == null) return;
        turnedOut = true;
        startScroll.setCameraDistance(8000f * getResources().getDisplayMetrics().density);
        startScroll.setPivotX(0f);
        startScroll.setPivotY(startScroll.getHeight() / 2f);
        startScroll.animate().rotationY(-65f).alpha(0f).setDuration(170).start();
        handler.removeCallbacks(turnstileGuard);
        handler.postDelayed(turnstileGuard, 1200);
    }

    private void turnstileIn() {
        if (page != 0 || startScroll == null) return;
        startScroll.setPivotX(0f);
        startScroll.setPivotY(startScroll.getHeight() / 2f);
        startScroll.setRotationY(55f);
        startScroll.setAlpha(0f);
        startScroll.animate().rotationY(0f).alpha(1f).setDuration(260).start();
    }

    private void openTerminal() {
        try {
            Intent i = new Intent();
            i.setClassName(getPackageName(), "com.termux.app.TermuxActivity");
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(i);
        } catch (Exception e) {
            toast("No se pudo abrir la terminal");
        }
    }

    private void openActivity(Class<?> c, String what) {
        try {
            startActivity(new Intent(this, c));
        } catch (Exception e) {
            toast("No se pudo abrir " + what);
        }
    }

    private void openSystem(String action) {
        try {
            Intent i = new Intent(action);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(i);
        } catch (Exception e) {
            toast("No disponible en este teléfono");
        }
    }

    // ------------------------------------------------------------------
    // Menu "..." (hoja inferior)
    // ------------------------------------------------------------------

    private boolean menuOpen() {
        return menuScrim != null && menuScrim.getVisibility() == View.VISIBLE;
    }

    private void closeMenu() {
        if (menuScrim != null) menuScrim.setVisibility(View.GONE);
    }

    private void showMenu(String title, List<String> labels, final List<Runnable> acts) {
        menuList.removeAllViews();
        int n = labels.size();
        if (title != null) {
            TextView tt = new TextView(this);
            tt.setText(title);
            tt.setTextColor(accent);
            tt.setTextSize(15);
            tt.setPadding(dp(22), dp(10), dp(22), dp(6));
            menuList.addView(tt);
        }
        for (int i = 0; i < n; i++) {
            final int idx = i;
            TextView t = new TextView(this);
            t.setText(labels.get(i));
            t.setTextColor(fg);
            t.setTextSize(20);
            t.setTypeface(thin());
            t.setPadding(dp(22), dp(11), dp(22), dp(11));
            t.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    closeMenu();
                    acts.get(idx).run();
                }
            });
            menuList.addView(t);
        }
        int want = n * dp(50) + dp(title != null ? 56 : 24);
        int maxH = (int) (screenH() * 0.6f);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Math.min(want, maxH), Gravity.BOTTOM);
        menuScroll.setLayoutParams(lp);
        menuScroll.scrollTo(0, 0);
        menuScrim.setVisibility(View.VISIBLE);
        menuScroll.setTranslationY(dp(40));
        menuScroll.setAlpha(0f);
        menuScroll.animate().translationY(0f).alpha(1f).setDuration(180).start();
    }

    private void showMainMenu() {
        final List<String> l = new ArrayList<String>();
        final List<Runnable> a = new ArrayList<Runnable>();
        l.add("editar inicio");
        a.add(new Runnable() {
            @Override
            public void run() {
                enterEdit();
            }
        });
        l.add("personalizar");
        a.add(new Runnable() {
            @Override
            public void run() {
                showCustomizeMenu();
            }
        });
        l.add("cortana · asistente ia");
        a.add(new Runnable() {
            @Override
            public void run() {
                openActivity(AiActivity.class, "el asistente");
            }
        });
        l.add("autorespuesta");
        a.add(new Runnable() {
            @Override
            public void run() {
                openActivity(AutoReplyActivity.class, "la autorespuesta");
            }
        });
        l.add("archivos");
        a.add(new Runnable() {
            @Override
            public void run() {
                openActivity(FileManagerActivity.class, "el gestor de archivos");
            }
        });
        l.add("terminal");
        a.add(new Runnable() {
            @Override
            public void run() {
                openTerminal();
            }
        });
        l.add("centro de actividades");
        a.add(new Runnable() {
            @Override
            public void run() {
                openActivity(ActivityCenterActivity.class, "el centro de actividades");
            }
        });
        l.add("pantalla de bloqueo");
        a.add(new Runnable() {
            @Override
            public void run() {
                openActivity(LockActivity.class, "la pantalla de bloqueo");
            }
        });
        l.add("contactos");
        a.add(new Runnable() {
            @Override
            public void run() {
                openHub("contactos");
            }
        });
        l.add("fotos");
        a.add(new Runnable() {
            @Override
            public void run() {
                openHub("fotos");
            }
        });
        l.add("música");
        a.add(new Runnable() {
            @Override
            public void run() {
                openHub("musica");
            }
        });
        l.add("anclar hubs a inicio");
        a.add(new Runnable() {
            @Override
            public void run() {
                pinHubs();
            }
        });
        l.add("activar contadores de mosaicos");
        a.add(new Runnable() {
            @Override
            public void run() {
                openSystem("android.settings.ACTION_NOTIFICATION_LISTENER_SETTINGS");
            }
        });
        l.add("ajustes del teléfono");
        a.add(new Runnable() {
            @Override
            public void run() {
                showPhoneSettingsMenu();
            }
        });
        l.add("acerca de");
        a.add(new Runnable() {
            @Override
            public void run() {
                newBuilder().setTitle("Escritorio Lumia v46")
                        .setMessage("Mosaicos vivos, lista de aplicaciones con letras y color de énfasis.\n\n"
                                + "Mantén pulsado un mosaico para editar Inicio: arrastra para reordenar, \u2194 cambia el tamaño, \u2715 lo quita.\n"
                                + "Desliza a la izquierda para ver las aplicaciones; toca una letra para saltar.\n\n"
                                + "También se configura desde la terminal: tdev ayuda")
                        .setPositiveButton("Entendido", null).show();
            }
        });
        showMenu(null, l, a);
    }

    private void showCustomizeMenu() {
        final List<String> l = new ArrayList<String>();
        final List<Runnable> a = new ArrayList<Runnable>();
        l.add("color de énfasis");
        a.add(new Runnable() {
            @Override
            public void run() {
                showAccentPicker();
            }
        });
        l.add(light ? "tema oscuro" : "tema claro");
        a.add(new Runnable() {
            @Override
            public void run() {
                prefs().edit().putBoolean(K_LIGHT, !light).apply();
                confSet("modo", light ? "oscuro" : "claro");
                recreate();
            }
        });
        l.add("fondo de pantalla");
        a.add(new Runnable() {
            @Override
            public void run() {
                newBuilder().setTitle("Fondo de pantalla")
                        .setMessage("Los mosaicos se vuelven semitransparentes sobre una foto.\n\n"
                                + "En la Terminal:\n"
                                + "tdev fondo imagen ~/storage/dcim/foto.jpg\n"
                                + "tdev fondo colores '#101820' '#2255AA'\n"
                                + "tdev fondo 0   (quita la imagen)")
                        .setPositiveButton("Entendido", null).show();
            }
        });
        l.add("restablecer mosaicos");
        a.add(new Runnable() {
            @Override
            public void run() {
                newBuilder().setTitle("¿Restablecer Inicio?")
                        .setMessage("Se vuelve a la disposición original de mosaicos.")
                        .setPositiveButton("Restablecer", new android.content.DialogInterface.OnClickListener() {
                            @Override
                            public void onClick(android.content.DialogInterface d, int w) {
                                prefs().edit().remove(K_TILES).apply();
                                loadTiles();
                                buildTiles(true);
                            }
                        })
                        .setNegativeButton("Cancelar", null).show();
            }
        });
        showMenu("personalizar", l, a);
    }

    private void showPhoneSettingsMenu() {
        final String[] names = {"general", "wi-fi", "bluetooth", "pantalla", "sonido", "batería", "aplicaciones",
                "ubicación", "fecha y hora", "accesibilidad (Termux Dev)", "activar Teclado Dev"};
        final String[] acts = {Settings.ACTION_SETTINGS, Settings.ACTION_WIFI_SETTINGS, Settings.ACTION_BLUETOOTH_SETTINGS,
                Settings.ACTION_DISPLAY_SETTINGS, Settings.ACTION_SOUND_SETTINGS, Intent.ACTION_POWER_USAGE_SUMMARY,
                Settings.ACTION_APPLICATION_SETTINGS, Settings.ACTION_LOCATION_SOURCE_SETTINGS,
                Settings.ACTION_DATE_SETTINGS, Settings.ACTION_ACCESSIBILITY_SETTINGS,
                Settings.ACTION_INPUT_METHOD_SETTINGS};
        List<String> l = new ArrayList<String>();
        List<Runnable> a = new ArrayList<Runnable>();
        for (int i = 0; i < names.length; i++) {
            final String act = acts[i];
            l.add(names[i]);
            a.add(new Runnable() {
                @Override
                public void run() {
                    openSystem(act);
                }
            });
        }
        showMenu("ajustes", l, a);
    }

    private void showAccentPicker() {
        final AlertDialog[] dlg = new AlertDialog[1];
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(dp(10), dp(10), dp(10), dp(10));
        LinearLayout rowL = null;
        for (int i = 0; i < ACC.length; i++) {
            if (i % 4 == 0) {
                rowL = new LinearLayout(this);
                rowL.setOrientation(LinearLayout.HORIZONTAL);
                col.addView(rowL);
            }
            final int c = ACC[i];
            TextView t = new TextView(this);
            t.setBackgroundColor(c);
            t.setText(c == accent ? "\u2713" : "");
            t.setTextColor(Color.WHITE);
            t.setTextSize(22);
            t.setGravity(Gravity.CENTER);
            t.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    dlg[0].dismiss();
                    prefs().edit().putInt(K_ACCENT, c).apply();
                    confSet("acento", String.format(Locale.ROOT, "#%06X", c & 0xFFFFFF));
                    recreate();
                }
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(64), dp(64));
            lp.setMargins(dp(3), dp(3), dp(3), dp(3));
            rowL.addView(t, lp);
        }
        ScrollView sv = new ScrollView(this);
        sv.addView(col);
        dlg[0] = newBuilder().setTitle("color de énfasis").setView(sv).show();
    }
}
