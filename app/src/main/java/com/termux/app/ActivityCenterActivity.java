package com.termux.app;

import android.app.Activity;
import android.app.PendingIntent;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Typeface;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.text.TextUtils;
import android.text.format.DateUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Centro de actividades: ajustes rapidos y notificaciones, estilo Windows Phone. */
public class ActivityCenterActivity extends Activity {

    private LumiaTheme th;
    private ListView list;
    private TextView hint;
    private BaseAdapter adapter;
    private final List<LumiaNotifService.Item> data = new ArrayList<LumiaNotifService.Item>();
    private final Map<String, String> labels = new HashMap<String, String>();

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

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        th = LumiaTheme.load(this);
        getWindow().setStatusBarColor(th.light ? 0xFFE6E6E6 : 0xFF000000);
        getWindow().setNavigationBarColor(th.barBg);
        if (Build.VERSION.SDK_INT >= 23 && th.light) {
            getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR);
        }

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(th.bg);
        root.setFitsSystemWindows(true);
        root.setPadding(dp(16), dp(10), dp(16), dp(8));

        TextView title = new TextView(this);
        title.setText("centro de actividades");
        title.setTextColor(th.fg);
        title.setTextSize(30);
        title.setTypeface(thin());
        root.addView(title);

        LinearLayout quick = new LinearLayout(this);
        quick.setOrientation(LinearLayout.HORIZONTAL);
        String[] names = {"wi-fi", "bluetooth", "pantalla", "sonido"};
        final String[] acts = {Settings.ACTION_WIFI_SETTINGS, Settings.ACTION_BLUETOOTH_SETTINGS,
                Settings.ACTION_DISPLAY_SETTINGS, Settings.ACTION_SOUND_SETTINGS};
        for (int i = 0; i < names.length; i++) {
            final String act = acts[i];
            TextView q = new TextView(this);
            q.setText(names[i]);
            q.setTextColor(0xFFFFFFFF);
            q.setTextSize(14);
            q.setGravity(Gravity.CENTER);
            q.setBackgroundColor(th.accent);
            q.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    openSettings(act);
                }
            });
            LinearLayout.LayoutParams qlp = new LinearLayout.LayoutParams(0, dp(64), 1f);
            qlp.setMargins(dp(3), dp(10), dp(3), dp(6));
            quick.addView(q, qlp);
        }
        root.addView(quick);

        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        TextView nh = new TextView(this);
        nh.setText("notificaciones");
        nh.setTextColor(th.accent);
        nh.setTextSize(18);
        head.addView(nh, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView clear = new TextView(this);
        clear.setText("borrar todo");
        clear.setTextColor(th.fg);
        clear.setTextSize(16);
        clear.setPadding(dp(10), dp(8), dp(4), dp(8));
        clear.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                LumiaNotifService.dismissAll();
                data.clear();
                adapter.notifyDataSetChanged();
                updateHint();
            }
        });
        head.addView(clear);
        LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hlp.topMargin = dp(8);
        root.addView(head, hlp);

        hint = new TextView(this);
        hint.setTextColor(th.sub);
        hint.setTextSize(16);
        hint.setPadding(0, dp(14), 0, dp(14));
        hint.setVisibility(View.GONE);
        root.addView(hint);

        list = new ListView(this);
        list.setDivider(null);
        list.setVerticalScrollBarEnabled(false);
        adapter = new RowAdapter();
        list.setAdapter(adapter);
        root.addView(list, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        setContentView(root);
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

    private void openSettings(String action) {
        try {
            Intent i = new Intent(action);
            startActivity(i);
        } catch (Exception e) {
            Toast.makeText(this, "No disponible en este teléfono", Toast.LENGTH_SHORT).show();
        }
    }

    private boolean listenerEnabled() {
        try {
            String s = Settings.Secure.getString(getContentResolver(), "enabled_notification_listeners");
            return s != null && s.contains(getPackageName() + "/" + LumiaNotifService.class.getName());
        } catch (Exception e) {
            return false;
        }
    }

    private void reload() {
        data.clear();
        data.addAll(LumiaNotifService.items());
        adapter.notifyDataSetChanged();
        updateHint();
    }

    private void updateHint() {
        if (!listenerEnabled()) {
            hint.setText("Toca aquí para activar el acceso a notificaciones y verlas en este centro.");
            hint.setVisibility(View.VISIBLE);
            hint.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    openSettings("android.settings.ACTION_NOTIFICATION_LISTENER_SETTINGS");
                }
            });
        } else if (data.isEmpty()) {
            hint.setText("sin notificaciones nuevas");
            hint.setVisibility(View.VISIBLE);
            hint.setOnClickListener(null);
        } else {
            hint.setVisibility(View.GONE);
        }
    }

    private String appLabel(String pkg) {
        String l = labels.get(pkg);
        if (l != null) return l;
        try {
            PackageManager pm = getPackageManager();
            l = String.valueOf(pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)));
        } catch (Exception e) {
            l = pkg;
        }
        labels.put(pkg, l);
        return l;
    }

    private class RowAdapter extends BaseAdapter {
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
        public View getView(int i, View convert, ViewGroup parent) {
            final LumiaNotifService.Item it = data.get(i);
            LinearLayout wrap = new LinearLayout(ActivityCenterActivity.this);
            wrap.setOrientation(LinearLayout.VERTICAL);
            wrap.setPadding(0, 0, 0, dp(6));
            LinearLayout row = new LinearLayout(ActivityCenterActivity.this);
            row.setOrientation(LinearLayout.VERTICAL);
            row.setBackgroundColor(th.light ? 0xFFEDEDED : 0xFF1B1B1B);
            row.setPadding(dp(12), dp(8), dp(12), dp(8));

            TextView app = new TextView(ActivityCenterActivity.this);
            app.setText(appLabel(it.pkg) + "  \u00B7  "
                    + DateUtils.getRelativeTimeSpanString(it.time, System.currentTimeMillis(),
                    DateUtils.MINUTE_IN_MILLIS).toString());
            app.setTextColor(th.accent);
            app.setTextSize(12);
            row.addView(app);

            if (it.title.length() > 0) {
                TextView t = new TextView(ActivityCenterActivity.this);
                t.setText(it.title);
                t.setTextColor(th.fg);
                t.setTextSize(18);
                t.setSingleLine(true);
                t.setEllipsize(TextUtils.TruncateAt.END);
                row.addView(t);
            }
            if (it.text.length() > 0) {
                TextView x = new TextView(ActivityCenterActivity.this);
                x.setText(it.text);
                x.setTextColor(th.sub);
                x.setTextSize(15);
                x.setMaxLines(2);
                x.setEllipsize(TextUtils.TruncateAt.END);
                row.addView(x);
            }
            row.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    if (it.intent != null) {
                        try {
                            it.intent.send();
                        } catch (PendingIntent.CanceledException e) {
                            // la app ya no acepta el aviso
                        }
                    }
                    LumiaNotifService.dismissKey(it.key);
                    data.remove(it);
                    notifyDataSetChanged();
                    updateHint();
                }
            });
            row.setOnLongClickListener(new View.OnLongClickListener() {
                @Override
                public boolean onLongClick(View v) {
                    LumiaNotifService.dismissKey(it.key);
                    data.remove(it);
                    notifyDataSetChanged();
                    updateHint();
                    return true;
                }
            });
            wrap.addView(row, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            return wrap;
        }
    }
}
