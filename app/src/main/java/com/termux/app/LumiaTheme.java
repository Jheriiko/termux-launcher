package com.termux.app;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStreamReader;

/** Tema compartido (modo claro/oscuro, acento, fondo) leido de las mismas fuentes que HomeActivity. */
public class LumiaTheme {
    public boolean light = false;
    public int accent = 0xFF0050EF;
    public int bg = 0xFF000000;
    public int fg = 0xFFFFFFFF;
    public int sub = 0xFFA0A0A0;
    public int barBg = 0xFF1B1B1B;
    public String wallImage = "";

    public static LumiaTheme load(Context c) {
        LumiaTheme t = new LumiaTheme();
        SharedPreferences sp = c.getSharedPreferences("directoria_home", Context.MODE_PRIVATE);
        t.light = sp.getBoolean("light", false);
        t.accent = sp.getInt("metro_accent", 0xFF0050EF);
        try {
            File f = new File(new File(new File(c.getFilesDir(), "home"), ".termux-dev"), "escritorio.conf");
            if (f.exists()) {
                BufferedReader r = new BufferedReader(new InputStreamReader(new FileInputStream(f), "UTF-8"));
                String line;
                while ((line = r.readLine()) != null) {
                    line = line.trim();
                    int eq = line.indexOf('=');
                    if (line.length() == 0 || line.startsWith("#") || eq <= 0) continue;
                    String k = line.substring(0, eq).trim();
                    String v = line.substring(eq + 1).trim();
                    if (k.equals("modo")) {
                        if (v.equalsIgnoreCase("claro")) t.light = true;
                        else if (v.equalsIgnoreCase("oscuro")) t.light = false;
                    } else if (k.equals("acento") && v.length() > 0) {
                        try {
                            t.accent = Color.parseColor(v) | 0xFF000000;
                        } catch (Exception e) {
                            // color no valido
                        }
                    } else if (k.equals("fondo_imagen")) {
                        t.wallImage = v;
                    }
                }
                r.close();
            }
        } catch (Exception e) {
            // valores por defecto
        }
        t.bg = t.light ? 0xFFFFFFFF : 0xFF000000;
        t.fg = t.light ? 0xFF000000 : 0xFFFFFFFF;
        t.sub = t.light ? 0xFF666666 : 0xFFA0A0A0;
        t.barBg = t.light ? 0xFFE6E6E6 : 0xFF1B1B1B;
        return t;
    }

    /** Carga la imagen de fondo recortada al tamano de pantalla; null si no se puede. */
    public static Drawable wall(Context c, String path, int sw, int sh) {
        try {
            String p = path;
            if (p.startsWith("~/")) p = p.substring(2);
            File f = p.startsWith("/") ? new File(p) : new File(new File(c.getFilesDir(), "home"), p);
            if (!f.canRead()) return null;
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
            return new BitmapDrawable(c.getResources(), Bitmap.createScaledBitmap(crop, sw, sh, true));
        } catch (Throwable e) {
            return null;
        }
    }
}
