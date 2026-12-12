package com.termux.app;

import android.app.Activity;
import android.content.ContentUris;
import android.content.Intent;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.ContactsContract;
import android.provider.MediaStore;
import android.util.LruCache;
import android.view.GestureDetector;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AbsListView;
import android.widget.AdapterView;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import android.widget.GridView;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Hubs estilo Windows Phone: Contactos, Fotos y Musica, con pivotes que se deslizan. */
public class HubActivity extends Activity {

    private static class Entry {
        String title = "";
        String sub = "";
        Uri uri;
        int kind = 0; // 1 = artista
    }

    private LumiaTheme th;
    private String hub = "contactos";
    private String[] pivots;
    private int cur = 0;
    private String artistFilter = null;
    private TextView empty;
    private ListView list;
    private GridView grid;
    private FrameLayout content;
    private final List<TextView> pivotViews = new ArrayList<TextView>();
    private final List<Entry> data = new ArrayList<Entry>();
    private BaseAdapter listAdapter;
    private BaseAdapter gridAdapter;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final ExecutorService pool = Executors.newFixedThreadPool(3);
    private final LruCache<String, Bitmap> cache = new LruCache<String, Bitmap>(80);
    private GestureDetector gd;
    private boolean askedPerm = false;
    private int loadGen = 0;
    private int cellPx = 200;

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
        String h = getIntent().getStringExtra("hub");
        if (h != null) hub = h;
        if (hub.equals("fotos")) pivots = new String[]{"recientes", "cámara"};
        else if (hub.equals("musica")) pivots = new String[]{"canciones", "artistas"};
        else pivots = new String[]{"todos", "favoritos"};

        getWindow().setStatusBarColor(th.light ? 0xFFE6E6E6 : 0xFF000000);
        getWindow().setNavigationBarColor(th.barBg);
        if (Build.VERSION.SDK_INT >= 23 && th.light) {
            getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR);
        }
        cellPx = (getResources().getDisplayMetrics().widthPixels - dp(36) - dp(6)) / 3;

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(th.bg);
        root.setFitsSystemWindows(true);
        root.setPadding(dp(18), dp(6), dp(18), 0);

        TextView title = new TextView(this);
        title.setText(hub.equals("musica") ? "música" : hub);
        title.setTextColor(th.fg);
        title.setTextSize(44);
        title.setTypeface(thin());
        root.addView(title);

        HorizontalScrollView hs = new HorizontalScrollView(this);
        hs.setHorizontalScrollBarEnabled(false);
        LinearLayout pv = new LinearLayout(this);
        pv.setOrientation(LinearLayout.HORIZONTAL);
        for (int i = 0; i < pivots.length; i++) {
            final int idx = i;
            TextView t = new TextView(this);
            t.setText(pivots[i]);
            t.setTextSize(26);
            t.setTypeface(thin());
            t.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    artistFilter = null;
                    selectPivot(idx);
                }
            });
            LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            plp.rightMargin = dp(22);
            pv.addView(t, plp);
            pivotViews.add(t);
        }
        hs.addView(pv);
        root.addView(hs);

        content = new FrameLayout(this);
        list = new ListView(this);
        list.setDivider(null);
        list.setVerticalScrollBarEnabled(false);
        listAdapter = new ListAdapter();
        list.setAdapter(listAdapter);
        list.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            @Override
            public void onItemClick(AdapterView<?> p, View v, int pos, long id) {
                openEntry(pos);
            }
        });
        grid = new GridView(this);
        grid.setNumColumns(3);
        grid.setHorizontalSpacing(dp(3));
        grid.setVerticalSpacing(dp(3));
        grid.setVerticalScrollBarEnabled(false);
        gridAdapter = new GridAdapter();
        grid.setAdapter(gridAdapter);
        grid.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            @Override
            public void onItemClick(AdapterView<?> p, View v, int pos, long id) {
                openEntry(pos);
            }
        });
        empty = new TextView(this);
        empty.setTextColor(th.sub);
        empty.setTextSize(17);
        empty.setGravity(Gravity.CENTER);
        empty.setPadding(dp(20), dp(20), dp(20), dp(20));
        content.addView(list, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        content.addView(grid, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        content.addView(empty, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        root.addView(content, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        setContentView(root);

        gd = new GestureDetector(this, new GestureDetector.SimpleOnGestureListener() {
            @Override
            public boolean onFling(MotionEvent e1, MotionEvent e2, float vx, float vy) {
                if (e1 == null || e2 == null) return false;
                float dx = e2.getX() - e1.getX();
                float dy = e2.getY() - e1.getY();
                if (Math.abs(dx) > dp(70) && Math.abs(dx) > Math.abs(dy) * 1.6f && Math.abs(vx) > 400) {
                    int n = cur + (dx < 0 ? 1 : -1);
                    if (n >= 0 && n < pivots.length) {
                        artistFilter = null;
                        selectPivot(n);
                    }
                    return true;
                }
                return false;
            }
        });
        selectPivot(0);
    }

    @Override
    public boolean dispatchTouchEvent(MotionEvent ev) {
        if (gd != null) gd.onTouchEvent(ev);
        return super.dispatchTouchEvent(ev);
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        pool.shutdownNow();
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        load();
    }

    private void selectPivot(int i) {
        int dir = i >= cur ? 1 : -1;
        cur = i;
        for (int k = 0; k < pivotViews.size(); k++) {
            TextView t = pivotViews.get(k);
            t.setTextColor(k == cur ? th.fg : th.sub);
            String label = pivots[k];
            if (k == 0 && hub.equals("musica") && artistFilter != null) label = artistFilter;
            t.setText(label);
        }
        content.setTranslationX(dir * dp(40));
        content.setAlpha(0f);
        content.animate().translationX(0f).alpha(1f).setDuration(200).start();
        load();
    }

    private void setEmpty(String msg) {
        empty.setText(msg);
        empty.setVisibility(View.VISIBLE);
        list.setVisibility(View.GONE);
        grid.setVisibility(View.GONE);
    }

    private void requestPerm() {
        if (askedPerm || Build.VERSION.SDK_INT < 23) return;
        askedPerm = true;
        String perm;
        if (hub.equals("contactos")) perm = "android.permission.READ_CONTACTS";
        else if (Build.VERSION.SDK_INT >= 33) {
            perm = hub.equals("fotos") ? "android.permission.READ_MEDIA_IMAGES" : "android.permission.READ_MEDIA_AUDIO";
        } else perm = "android.permission.READ_EXTERNAL_STORAGE";
        try {
            requestPermissions(new String[]{perm}, 7);
        } catch (Exception e) {
            // sin dialogo
        }
    }

    private void load() {
        final int gen = ++loadGen;
        final int p = cur;
        final String af = artistFilter;
        setEmpty("cargando\u2026");
        new Thread(new Runnable() {
            @Override
            public void run() {
                final List<Entry> out = new ArrayList<Entry>();
                boolean denied = false;
                try {
                    if (hub.equals("fotos")) queryPhotos(p, out);
                    else if (hub.equals("musica")) queryMusic(p, af, out);
                    else queryContacts(p, out);
                } catch (SecurityException se) {
                    denied = true;
                } catch (Exception e) {
                    // se muestra vacio
                }
                final boolean den = denied;
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        if (gen != loadGen) return;
                        show(out, den);
                    }
                });
            }
        }).start();
    }

    private void show(List<Entry> out, boolean denied) {
        data.clear();
        data.addAll(out);
        listAdapter.notifyDataSetChanged();
        gridAdapter.notifyDataSetChanged();
        if (denied || out.isEmpty()) {
            requestPerm();
            setEmpty(denied ? "Concede el permiso en la ventana que aparece y vuelve a abrir." : "nada por aquí todavía");
            return;
        }
        empty.setVisibility(View.GONE);
        boolean photos = hub.equals("fotos");
        grid.setVisibility(photos ? View.VISIBLE : View.GONE);
        list.setVisibility(photos ? View.GONE : View.VISIBLE);
    }

    private void queryContacts(int p, List<Entry> out) {
        String sel = p == 1 ? ContactsContract.Contacts.STARRED + "=1" : null;
        Cursor c = getContentResolver().query(ContactsContract.Contacts.CONTENT_URI,
                new String[]{ContactsContract.Contacts._ID, ContactsContract.Contacts.LOOKUP_KEY,
                        ContactsContract.Contacts.DISPLAY_NAME_PRIMARY},
                sel, null, ContactsContract.Contacts.DISPLAY_NAME_PRIMARY + " COLLATE LOCALIZED ASC");
        if (c == null) return;
        try {
            while (c.moveToNext() && out.size() < 1500) {
                String n = c.getString(2);
                if (n == null || n.trim().length() == 0) continue;
                Entry e = new Entry();
                e.title = n;
                e.uri = ContactsContract.Contacts.getLookupUri(c.getLong(0), c.getString(1));
                out.add(e);
            }
        } finally {
            c.close();
        }
    }

    private void queryPhotos(int p, List<Entry> out) {
        Uri base = MediaStore.Images.Media.EXTERNAL_CONTENT_URI;
        String sel = null;
        String[] args = null;
        if (p == 1) {
            sel = MediaStore.Images.Media.BUCKET_DISPLAY_NAME + "=?";
            args = new String[]{"Camera"};
        }
        Cursor c = getContentResolver().query(base, new String[]{MediaStore.Images.Media._ID},
                sel, args, MediaStore.Images.Media.DATE_ADDED + " DESC");
        if (c == null) return;
        try {
            while (c.moveToNext() && out.size() < 150) {
                Entry e = new Entry();
                e.uri = ContentUris.withAppendedId(base, c.getLong(0));
                out.add(e);
            }
        } finally {
            c.close();
        }
    }

    private void queryMusic(int p, String af, List<Entry> out) {
        Uri base = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI;
        String sel = MediaStore.Audio.Media.IS_MUSIC + "!=0";
        String[] args = null;
        if (p == 0 && af != null) {
            sel += " AND " + MediaStore.Audio.Media.ARTIST + "=?";
            args = new String[]{af};
        }
        Cursor c = getContentResolver().query(base,
                new String[]{MediaStore.Audio.Media._ID, MediaStore.Audio.Media.TITLE, MediaStore.Audio.Media.ARTIST},
                sel, args, MediaStore.Audio.Media.TITLE + " COLLATE LOCALIZED ASC");
        if (c == null) return;
        TreeMap<String, Integer> artists = new TreeMap<String, Integer>(String.CASE_INSENSITIVE_ORDER);
        try {
            while (c.moveToNext() && out.size() < 2000) {
                String t = c.getString(1);
                String a = c.getString(2);
                if (a == null || a.equals("<unknown>")) a = "";
                if (p == 0) {
                    Entry e = new Entry();
                    e.title = t == null ? "" : t;
                    e.sub = a;
                    e.uri = ContentUris.withAppendedId(base, c.getLong(0));
                    out.add(e);
                } else if (a.length() > 0) {
                    Integer n = artists.get(a);
                    artists.put(a, n == null ? 1 : n + 1);
                }
            }
        } finally {
            c.close();
        }
        if (p == 1) {
            for (Map.Entry<String, Integer> en : artists.entrySet()) {
                Entry e = new Entry();
                e.title = en.getKey();
                e.sub = en.getValue() + (en.getValue() == 1 ? " canción" : " canciones");
                e.kind = 1;
                out.add(e);
            }
        }
    }

    private void openEntry(int pos) {
        if (pos < 0 || pos >= data.size()) return;
        Entry e = data.get(pos);
        if (e.kind == 1) {
            artistFilter = e.title;
            selectPivot(0);
            return;
        }
        try {
            Intent i = new Intent(Intent.ACTION_VIEW);
            if (hub.equals("fotos")) i.setDataAndType(e.uri, "image/*");
            else if (hub.equals("musica")) i.setDataAndType(e.uri, "audio/*");
            else i.setData(e.uri);
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivity(i);
        } catch (Exception ex) {
            Toast.makeText(this, "No hay app para abrir esto", Toast.LENGTH_SHORT).show();
        }
    }

    private Bitmap thumb(Uri u, int size) {
        try {
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            InputStream in = getContentResolver().openInputStream(u);
            if (in == null) return null;
            BitmapFactory.decodeStream(in, null, o);
            in.close();
            int s = 1;
            while (o.outWidth / (s * 2) >= size && o.outHeight / (s * 2) >= size) s *= 2;
            BitmapFactory.Options o2 = new BitmapFactory.Options();
            o2.inSampleSize = s;
            in = getContentResolver().openInputStream(u);
            if (in == null) return null;
            Bitmap bm = BitmapFactory.decodeStream(in, null, o2);
            in.close();
            return bm;
        } catch (Exception e) {
            return null;
        }
    }

    private class ListAdapter extends BaseAdapter {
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
            Entry e = data.get(i);
            LinearLayout row = new LinearLayout(HubActivity.this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(0, dp(6), 0, dp(6));
            TextView box = new TextView(HubActivity.this);
            box.setBackgroundColor(th.accent);
            box.setTextColor(0xFFFFFFFF);
            box.setTextSize(22);
            box.setGravity(Gravity.CENTER);
            String ini = e.title.length() > 0 ? e.title.substring(0, 1).toUpperCase() : "?";
            box.setText(hub.equals("musica") && e.kind == 0 ? "\u266A" : ini);
            row.addView(box, new LinearLayout.LayoutParams(dp(52), dp(52)));
            LinearLayout col = new LinearLayout(HubActivity.this);
            col.setOrientation(LinearLayout.VERTICAL);
            TextView t = new TextView(HubActivity.this);
            t.setText(e.title);
            t.setTextColor(th.fg);
            t.setTextSize(20);
            t.setTypeface(thin());
            t.setSingleLine(true);
            col.addView(t);
            if (e.sub.length() > 0) {
                TextView s = new TextView(HubActivity.this);
                s.setText(e.sub);
                s.setTextColor(th.sub);
                s.setTextSize(14);
                s.setSingleLine(true);
                col.addView(s);
            }
            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            clp.leftMargin = dp(14);
            row.addView(col, clp);
            return row;
        }
    }

    private class GridAdapter extends BaseAdapter {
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
            final Entry e = data.get(i);
            final ImageView iv;
            if (convert instanceof ImageView) {
                iv = (ImageView) convert;
            } else {
                iv = new ImageView(HubActivity.this);
                iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
                iv.setLayoutParams(new AbsListView.LayoutParams(cellPx, cellPx));
            }
            final String key = String.valueOf(e.uri);
            iv.setTag(key);
            Bitmap hit = cache.get(key);
            if (hit != null) {
                iv.setImageBitmap(hit);
            } else {
                iv.setImageDrawable(null);
                iv.setBackgroundColor(th.light ? 0xFFDDDDDD : 0xFF2A2A2A);
                final Uri u = e.uri;
                pool.execute(new Runnable() {
                    @Override
                    public void run() {
                        final Bitmap bm = thumb(u, cellPx);
                        if (bm == null) return;
                        cache.put(key, bm);
                        ui.post(new Runnable() {
                            @Override
                            public void run() {
                                if (key.equals(iv.getTag())) iv.setImageBitmap(bm);
                            }
                        });
                    }
                });
            }
            return iv;
        }
    }
}
