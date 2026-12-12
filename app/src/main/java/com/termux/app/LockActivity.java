package com.termux.app;

import android.app.Activity;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.os.BatteryManager;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.GestureDetector;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextClock;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Pantalla de bloqueo estilo Lumia: hora grande y avisos por app. Desliza hacia arriba para salir. */
public class LockActivity extends Activity {

    private LumiaTheme th;
    private FrameLayout root;
    private LinearLayout notifBox;
    private TextView batTv;
    private GestureDetector gd;

    private final Runnable listener = new Runnable() {
        @Override
        public void run() {
            runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    reload();
                }
            });
        }
    };

    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density + 0.5f);
    }

    private Typeface thin() {
        return Typeface.create("sans-serif-light", Typeface.NORMAL);
    }

    private FrameLayout.LayoutParams mp() {
        return new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
    }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        th = LumiaTheme.load(this);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED
                | WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON
                | WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                | View.SYSTEM_UI_FLAG_FULLSCREEN
                | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);

        int sw = getResources().getDisplayMetrics().widthPixels;
        int sh = getResources().getDisplayMetrics().heightPixels;
        root = new FrameLayout(this);
        Drawable wall = th.wallImage.length() > 0 ? LumiaTheme.wall(this, th.wallImage, sw, sh) : null;
        if (wall != null) {
            ImageView iv = new ImageView(this);
            iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
            iv.setImageDrawable(wall);
            root.addView(iv, mp());
            View shade = new View(this);
            shade.setBackgroundColor(0x66000000);
            root.addView(shade, mp());
        } else {
            root.setBackground(new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                    new int[]{0xFF000000, th.accent}));
        }

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(dp(26), dp(54), dp(26), dp(26));

        TextClock time = new TextClock(this);
        time.setFormat24Hour("HH:mm");
        time.setFormat12Hour("h:mm");
        time.setTextColor(0xFFFFFFFF);
        time.setTypeface(thin());
        time.setTextSize(96);
        time.setIncludeFontPadding(false);
        col.addView(time);

        TextClock date = new TextClock(this);
        date.setFormat24Hour("EEEE, d 'de' MMMM");
        date.setFormat12Hour("EEEE, d 'de' MMMM");
        date.setTextColor(0xFFFFFFFF);
        date.setTextSize(20);
        col.addView(date);

        notifBox = new LinearLayout(this);
        notifBox.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        nlp.topMargin = dp(40);
        col.addView(notifBox, nlp);
        root.addView(col, mp());

        batTv = new TextView(this);
        batTv.setTextColor(0xFFFFFFFF);
        batTv.setTextSize(15);
        FrameLayout.LayoutParams blp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP | Gravity.END);
        blp.topMargin = dp(14);
        blp.rightMargin = dp(18);
        root.addView(batTv, blp);

        TextView hint = new TextView(this);
        hint.setText("desliza hacia arriba para salir");
        hint.setTextColor(0xB3FFFFFF);
        hint.setTextSize(14);
        FrameLayout.LayoutParams hlp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        hlp.bottomMargin = dp(30);
        root.addView(hint, hlp);

        setContentView(root);

        gd = new GestureDetector(this, new GestureDetector.SimpleOnGestureListener() {
            @Override
            public boolean onFling(MotionEvent e1, MotionEvent e2, float vx, float vy) {
                if (e1 == null || e2 == null) return false;
                float dy = e2.getY() - e1.getY();
                float dx = e2.getX() - e1.getX();
                if (dy < -dp(100) && Math.abs(dy) > Math.abs(dx)) {
                    unlock();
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
        super.onResume();
        LumiaNotifService.addListener(listener);
        reload();
    }

    @Override
    protected void onPause() {
        super.onPause();
        LumiaNotifService.removeListener(listener);
    }

    @Override
    public void onBackPressed() {
        unlock();
    }

    private void unlock() {
        root.animate().translationY(-root.getHeight()).alpha(0f).setDuration(260)
                .withEndAction(new Runnable() {
                    @Override
                    public void run() {
                        finish();
                    }
                }).start();
    }

    private void reload() {
        try {
            Intent bi = registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
            if (bi != null) {
                int level = bi.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
                int scale = bi.getIntExtra(BatteryManager.EXTRA_SCALE, -1);
                int st = bi.getIntExtra(BatteryManager.EXTRA_STATUS, -1);
                boolean ch = st == BatteryManager.BATTERY_STATUS_CHARGING || st == BatteryManager.BATTERY_STATUS_FULL;
                if (scale > 0 && level >= 0) batTv.setText((ch ? "\u26A1" : "") + (level * 100 / scale) + "%");
            }
        } catch (Exception e) {
            // sin dato
        }

        notifBox.removeAllViews();
        Map<String, Integer> counts = new LinkedHashMap<String, Integer>();
        Map<String, LumiaNotifService.Item> lastBy = new LinkedHashMap<String, LumiaNotifService.Item>();
        List<LumiaNotifService.Item> items = LumiaNotifService.items();
        for (LumiaNotifService.Item it : items) {
            Integer c = counts.get(it.pkg);
            counts.put(it.pkg, c == null ? 1 : c + 1);
            if (!lastBy.containsKey(it.pkg)) lastBy.put(it.pkg, it);
        }
        PackageManager pm = getPackageManager();
        List<String> pkgs = new ArrayList<String>(counts.keySet());
        int shown = 0;
        for (String pkg : pkgs) {
            if (shown >= 5) break;
            shown++;
            LumiaNotifService.Item it = lastBy.get(pkg);
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(0, dp(7), 0, dp(7));

            ImageView ic = new ImageView(this);
            try {
                ic.setImageDrawable(pm.getApplicationIcon(pkg));
            } catch (Exception e) {
                // sin icono
            }
            row.addView(ic, new LinearLayout.LayoutParams(dp(38), dp(38)));

            LinearLayout txt = new LinearLayout(this);
            txt.setOrientation(LinearLayout.VERTICAL);
            String label;
            try {
                label = String.valueOf(pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)));
            } catch (Exception e) {
                label = pkg;
            }
            TextView l1 = new TextView(this);
            l1.setText(label + "   " + counts.get(pkg));
            l1.setTextColor(0xFFFFFFFF);
            l1.setTextSize(17);
            l1.setSingleLine(true);
            txt.addView(l1);
            String body = it.title.length() > 0 ? it.title : "";
            if (it.text.length() > 0) body = body.length() > 0 ? body + ": " + it.text : it.text;
            if (body.length() > 0) {
                TextView l2 = new TextView(this);
                l2.setText(body);
                l2.setTextColor(0xCCFFFFFF);
                l2.setTextSize(14);
                l2.setSingleLine(true);
                l2.setEllipsize(TextUtils.TruncateAt.END);
                txt.addView(l2);
            }
            LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            tlp.leftMargin = dp(12);
            row.addView(txt, tlp);
            notifBox.addView(row);
        }
    }
}
