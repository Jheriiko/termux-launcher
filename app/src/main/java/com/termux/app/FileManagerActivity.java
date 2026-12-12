package com.termux.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.MimeTypeMap;
import android.widget.AdapterView;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;
import androidx.core.content.FileProvider;
import java.io.BufferedInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

public class FileManagerActivity extends Activity {

    private static final int C_BG = 0xFF14161A;
    private static final int C_PANEL = 0xFF1E2127;
    private static final int C_CHIP = 0xFF2A2F38;
    private static final int C_TEXT = 0xFFECEFF4;
    private static final int C_DIM = 0xFF9AA3B0;
    private static final int C_ACCENT = 0xFF4C8DFF;
    private static final int C_SEL = 0xFF2A3F66;
    private static final int C_DANGER = 0xFFB3433F;

    private interface StrCb {
        void ok(String s);
    }

    private static List<File> clip = new ArrayList<File>();
    private static boolean clipMove = false;

    private File homeDir, prefixDir, extDir, cur;
    private boolean pickMode = false;
    private boolean showHidden = false;
    private int sortMode = 0;
    private final String[] sortNames = {"Nombre", "Tamaño", "Fecha"};
    private final List<File> items = new ArrayList<File>();
    private List<File> found = null;
    private String foundQuery = "";
    private final LinkedHashSet<String> sel = new LinkedHashSet<String>();
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final SimpleDateFormat df = new SimpleDateFormat("dd/MM/yy HH:mm", Locale.getDefault());

    private ListView list;
    private BaseAdapter adapter;
    private TextView pathView, infoView, selCount, pasteBtn, sortBtn, hiddenBtn;
    private LinearLayout selBar;

    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density + 0.5f);
    }

    private void toast(String s) {
        Toast.makeText(this, s, Toast.LENGTH_SHORT).show();
    }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        pickMode = getIntent().getBooleanExtra("elegir", false);
        File base = new File("/data/data/com.termux/files");
        if (!base.isDirectory()) base = getFilesDir();
        homeDir = new File(base, "home");
        prefixDir = new File(base, "usr");
        extDir = Environment.getExternalStorageDirectory();
        String d = getIntent().getStringExtra("dir");
        if (d != null && new File(d).isDirectory()) cur = new File(d);
        else cur = homeDir;
        if (!cur.isDirectory()) cur = base;
        if (Build.VERSION.SDK_INT >= 23) {
            try {
                if (checkSelfPermission(android.Manifest.permission.READ_EXTERNAL_STORAGE)
                        != android.content.pm.PackageManager.PERMISSION_GRANTED) {
                    requestPermissions(new String[]{android.Manifest.permission.READ_EXTERNAL_STORAGE,
                            android.Manifest.permission.WRITE_EXTERNAL_STORAGE}, 77);
                }
            } catch (Exception e) {
            }
        }
        buildUi();
        refresh();
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] perms, int[] res) {
        super.onRequestPermissionsResult(code, perms, res);
        refresh();
    }

    // ---------------------------------------------------------------- UI

    private TextView tv(String t, int sp, int color, boolean bold) {
        TextView v = new TextView(this);
        v.setText(t);
        v.setTextSize(sp);
        v.setTextColor(color);
        if (bold) v.setTypeface(Typeface.DEFAULT_BOLD);
        return v;
    }

    private TextView chip(String t, int bg, View.OnClickListener l) {
        TextView v = tv(t, 13, C_TEXT, false);
        v.setPadding(dp(12), dp(8), dp(12), dp(8));
        v.setGravity(Gravity.CENTER);
        GradientDrawable g = new GradientDrawable();
        g.setColor(bg);
        g.setCornerRadius(dp(10));
        v.setBackground(g);
        v.setOnClickListener(l);
        return v;
    }

    private void addChip(LinearLayout parent, TextView c) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.rightMargin = dp(6);
        parent.addView(c, lp);
    }

    private HorizontalScrollView hscroll(LinearLayout inner) {
        HorizontalScrollView h = new HorizontalScrollView(this);
        h.setHorizontalScrollBarEnabled(false);
        h.setPadding(dp(10), dp(4), dp(4), dp(4));
        h.addView(inner);
        return h;
    }

    private View.OnClickListener goTo(final File f) {
        return new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (f.isDirectory()) {
                    go(f);
                } else {
                    toast("Esa carpeta no existe en este teléfono");
                }
            }
        };
    }

    private void buildUi() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(C_BG);

        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.setPadding(dp(14), dp(12), dp(10), dp(4));
        TextView title = tv(pickMode ? "\uD83D\uDCC1  Elegir archivos" : "\uD83D\uDCC1  Archivos", 18, C_TEXT, true);
        head.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        head.addView(chip("\u2715", C_CHIP, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                finish();
            }
        }));
        root.addView(head);

        pathView = tv("", 12, C_DIM, false);
        pathView.setSingleLine(true);
        pathView.setEllipsize(TextUtils.TruncateAt.START);
        pathView.setPadding(dp(14), 0, dp(14), dp(2));
        root.addView(pathView);

        LinearLayout quick = new LinearLayout(this);
        quick.setOrientation(LinearLayout.HORIZONTAL);
        addChip(quick, chip("\uD83C\uDFE0 Inicio", C_CHIP, goTo(homeDir)));
        addChip(quick, chip("\u2699 Termux", C_CHIP, goTo(prefixDir)));
        addChip(quick, chip("/ Raíz", C_CHIP, goTo(new File("/"))));
        addChip(quick, chip("\uD83D\uDCF1 Teléfono", C_CHIP, goTo(extDir)));
        addChip(quick, chip("\u2B07 Descargas", C_CHIP, goTo(new File(extDir, "Download"))));
        addChip(quick, chip("\uD83D\uDCF7 DCIM", C_CHIP, goTo(new File(extDir, "DCIM"))));
        addChip(quick, chip("\uD83D\uDDBC Imágenes", C_CHIP, goTo(new File(extDir, "Pictures"))));
        addChip(quick, chip("\uD83D\uDCC4 Documentos", C_CHIP, goTo(new File(extDir, "Documents"))));
        root.addView(hscroll(quick));

        LinearLayout acts = new LinearLayout(this);
        acts.setOrientation(LinearLayout.HORIZONTAL);
        addChip(acts, chip("\u2B06 Subir", C_PANEL, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                goUp();
            }
        }));
        if (!pickMode) {
            addChip(acts, chip("\uFF0B Carpeta", C_PANEL, new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    newFolder();
                }
            }));
        }
        addChip(acts, chip("\uD83D\uDD0D Buscar", C_PANEL, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                searchDialog();
            }
        }));
        sortBtn = chip("\u2195 Nombre", C_PANEL, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                sortMode = (sortMode + 1) % 3;
                refresh();
            }
        });
        addChip(acts, sortBtn);
        hiddenBtn = chip("\uD83D\uDC41 Ocultos: no", C_PANEL, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showHidden = !showHidden;
                refresh();
            }
        });
        addChip(acts, hiddenBtn);
        if (!pickMode) {
            pasteBtn = chip("\uD83D\uDCCB Pegar", C_ACCENT, new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    paste();
                }
            });
            addChip(acts, pasteBtn);
        } else {
            pasteBtn = new TextView(this);
            pasteBtn.setVisibility(View.GONE);
            addChip(acts, chip("\uD83D\uDCC2 Selector de Android", C_PANEL, new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    Intent r = new Intent();
                    r.putExtra("saf", true);
                    setResult(RESULT_OK, r);
                    finish();
                }
            }));
        }
        root.addView(hscroll(acts));

        infoView = tv("", 12, C_DIM, false);
        infoView.setPadding(dp(14), dp(2), dp(14), dp(4));
        root.addView(infoView);

        list = new ListView(this);
        list.setDivider(null);
        list.setBackgroundColor(C_BG);
        adapter = new BaseAdapter() {
            @Override
            public int getCount() {
                return shown().size();
            }

            @Override
            public Object getItem(int i) {
                return shown().get(i);
            }

            @Override
            public long getItemId(int i) {
                return i;
            }

            @Override
            public View getView(int pos, View convert, ViewGroup parent) {
                LinearLayout row;
                TextView icon, name, info, check;
                if (convert == null) {
                    row = new LinearLayout(FileManagerActivity.this);
                    row.setOrientation(LinearLayout.HORIZONTAL);
                    row.setGravity(Gravity.CENTER_VERTICAL);
                    row.setPadding(dp(14), dp(9), dp(14), dp(9));
                    icon = tv("", 22, C_TEXT, false);
                    icon.setGravity(Gravity.CENTER);
                    row.addView(icon, new LinearLayout.LayoutParams(dp(40), ViewGroup.LayoutParams.WRAP_CONTENT));
                    LinearLayout col = new LinearLayout(FileManagerActivity.this);
                    col.setOrientation(LinearLayout.VERTICAL);
                    name = tv("", 15, C_TEXT, false);
                    name.setSingleLine(true);
                    name.setEllipsize(TextUtils.TruncateAt.MIDDLE);
                    info = tv("", 11, C_DIM, false);
                    info.setSingleLine(true);
                    col.addView(name);
                    col.addView(info);
                    row.addView(col, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                    check = tv("\u2714", 18, C_ACCENT, true);
                    row.addView(check);
                    row.setTag(new TextView[]{icon, name, info, check});
                } else {
                    row = (LinearLayout) convert;
                }
                TextView[] h = (TextView[]) row.getTag();
                File f = shown().get(pos);
                h[0].setText(iconFor(f));
                String nm = f.getName();
                if (found != null) {
                    String ap = f.getAbsolutePath();
                    String cp = cur.getAbsolutePath();
                    if (ap.startsWith(cp + "/")) nm = ap.substring(cp.length() + 1);
                }
                h[1].setText(nm);
                String date = df.format(new Date(f.lastModified()));
                h[2].setText(f.isDirectory() ? date : fmtSize(f.length()) + "  \u00B7  " + date);
                boolean on = sel.contains(f.getAbsolutePath());
                h[3].setVisibility(on ? View.VISIBLE : View.INVISIBLE);
                row.setBackgroundColor(on ? C_SEL : C_BG);
                return row;
            }
        };
        list.setAdapter(adapter);
        list.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            @Override
            public void onItemClick(AdapterView<?> p, View v, int pos, long id) {
                List<File> s = shown();
                if (pos < 0 || pos >= s.size()) return;
                File f = s.get(pos);
                if (!sel.isEmpty() || (pickMode && !f.isDirectory())) {
                    toggle(f);
                } else if (f.isDirectory()) {
                    go(f);
                } else {
                    openFile(f);
                }
            }
        });
        list.setOnItemLongClickListener(new AdapterView.OnItemLongClickListener() {
            @Override
            public boolean onItemLongClick(AdapterView<?> p, View v, int pos, long id) {
                List<File> s = shown();
                if (pos < 0 || pos >= s.size()) return true;
                toggle(s.get(pos));
                return true;
            }
        });
        root.addView(list, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        // ---- barra de seleccion ----
        LinearLayout sb = new LinearLayout(this);
        sb.setOrientation(LinearLayout.HORIZONTAL);
        sb.setGravity(Gravity.CENTER_VERTICAL);
        selCount = tv("0", 13, C_TEXT, true);
        selCount.setPadding(dp(4), 0, dp(10), 0);
        sb.addView(selCount);
        if (pickMode) {
            addChip(sb, chip("\u2714 Elegir", C_ACCENT, new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    pickDone();
                }
            }));
        } else {
            addChip(sb, chip("Copiar", C_CHIP, new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    toClip(false);
                }
            }));
            addChip(sb, chip("Mover", C_CHIP, new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    toClip(true);
                }
            }));
            addChip(sb, chip("Borrar", C_DANGER, new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    deleteSel();
                }
            }));
            addChip(sb, chip("Renombrar", C_CHIP, new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    renameSel();
                }
            }));
            addChip(sb, chip("Extraer ZIP", C_CHIP, new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    extractSel();
                }
            }));
            addChip(sb, chip(">_ Terminal", C_CHIP, new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    toTerminal();
                }
            }));
            addChip(sb, chip("\u2726 IA", C_CHIP, new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    sendToAi();
                }
            }));
        }
        addChip(sb, chip("Todo", C_CHIP, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                for (File f : shown()) sel.add(f.getAbsolutePath());
                updateUi();
            }
        }));
        addChip(sb, chip("\u2715", C_CHIP, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                sel.clear();
                updateUi();
            }
        }));
        HorizontalScrollView sbs = hscroll(sb);
        sbs.setBackgroundColor(C_PANEL);
        selBar = new LinearLayout(this);
        selBar.setOrientation(LinearLayout.VERTICAL);
        selBar.addView(sbs);
        selBar.setVisibility(View.GONE);
        root.addView(selBar);

        setContentView(root);
    }

    // ------------------------------------------------------------ datos

    private List<File> shown() {
        return found != null ? found : items;
    }

    private void go(File d) {
        cur = d;
        found = null;
        sel.clear();
        refresh();
        list.setSelection(0);
    }

    private void goUp() {
        found = null;
        File p = cur.getParentFile();
        if (p != null) {
            cur = p;
            sel.clear();
            refresh();
            list.setSelection(0);
        } else {
            refresh();
        }
    }

    private void refresh() {
        items.clear();
        File[] fs = cur.listFiles();
        boolean denied = (fs == null);
        if (fs != null) {
            for (int i = 0; i < fs.length; i++) {
                File f = fs[i];
                if (!showHidden && f.getName().startsWith(".")) continue;
                items.add(f);
            }
        }
        Collections.sort(items, new Comparator<File>() {
            @Override
            public int compare(File a, File b) {
                boolean da = a.isDirectory();
                boolean db = b.isDirectory();
                if (da != db) return da ? -1 : 1;
                if (sortMode == 1 && !da) {
                    int c = Long.compare(b.length(), a.length());
                    if (c != 0) return c;
                } else if (sortMode == 2) {
                    int c = Long.compare(b.lastModified(), a.lastModified());
                    if (c != 0) return c;
                }
                return a.getName().compareToIgnoreCase(b.getName());
            }
        });
        if (found != null) {
            pathView.setText("\uD83D\uDD0D \u00AB" + foundQuery + "\u00BB en " + cur.getAbsolutePath());
            infoView.setText(found.size() + " resultados (toca \u2B06 para salir de la búsqueda)");
        } else {
            pathView.setText(cur.getAbsolutePath());
            if (denied) {
                infoView.setText("Sin acceso a esta carpeta (Android la bloquea o falta el permiso de almacenamiento)");
            } else {
                int nd = 0;
                for (int i = 0; i < items.size(); i++) if (items.get(i).isDirectory()) nd++;
                infoView.setText(nd + " carpetas  \u00B7  " + (items.size() - nd) + " archivos");
            }
        }
        updateUi();
    }

    private void updateUi() {
        sortBtn.setText("\u2195 " + sortNames[sortMode]);
        hiddenBtn.setText(showHidden ? "\uD83D\uDC41 Ocultos: sí" : "\uD83D\uDC41 Ocultos: no");
        if (!pickMode) {
            if (clip.isEmpty()) {
                pasteBtn.setVisibility(View.GONE);
            } else {
                pasteBtn.setVisibility(View.VISIBLE);
                pasteBtn.setText("\uD83D\uDCCB Pegar (" + clip.size() + (clipMove ? ", mover)" : ", copiar)"));
            }
        }
        selBar.setVisibility(sel.isEmpty() ? View.GONE : View.VISIBLE);
        selCount.setText(sel.size() + " sel.");
        adapter.notifyDataSetChanged();
    }

    private void toggle(File f) {
        String p = f.getAbsolutePath();
        if (sel.contains(p)) sel.remove(p);
        else sel.add(p);
        updateUi();
    }

    private List<File> selFiles() {
        List<File> r = new ArrayList<File>();
        for (String p : sel) r.add(new File(p));
        return r;
    }

    @Override
    public void onBackPressed() {
        if (!sel.isEmpty()) {
            sel.clear();
            updateUi();
        } else if (found != null) {
            found = null;
            refresh();
        } else {
            finish();
        }
    }

    // ------------------------------------------------------------ utilidades

    private String iconFor(File f) {
        if (f.isDirectory()) return "\uD83D\uDCC1";
        String n = f.getName().toLowerCase(Locale.ROOT);
        String[] img = {".jpg", ".jpeg", ".png", ".gif", ".webp", ".bmp", ".heic"};
        String[] vid = {".mp4", ".mkv", ".webm", ".3gp", ".mov", ".avi"};
        String[] aud = {".mp3", ".m4a", ".ogg", ".wav", ".flac", ".opus", ".aac"};
        String[] zip = {".zip", ".tar", ".gz", ".xz", ".bz2", ".7z", ".rar", ".tgz"};
        String[] txt = {".txt", ".md", ".log", ".json", ".xml", ".csv", ".yml", ".yaml", ".conf", ".ini",
                ".py", ".java", ".js", ".html", ".css", ".kt", ".gradle", ".toml", ".properties", ".cfg"};
        for (int i = 0; i < img.length; i++) if (n.endsWith(img[i])) return "\uD83D\uDDBC";
        for (int i = 0; i < vid.length; i++) if (n.endsWith(vid[i])) return "\uD83C\uDFAC";
        for (int i = 0; i < aud.length; i++) if (n.endsWith(aud[i])) return "\uD83C\uDFB5";
        for (int i = 0; i < zip.length; i++) if (n.endsWith(zip[i])) return "\uD83D\uDDDC";
        for (int i = 0; i < txt.length; i++) if (n.endsWith(txt[i])) return "\uD83D\uDCDD";
        if (n.endsWith(".pdf")) return "\uD83D\uDCD5";
        if (n.endsWith(".apk")) return "\uD83D\uDCE6";
        if (n.endsWith(".sh")) return "\u2699";
        return "\uD83D\uDCC4";
    }

    private String fmtSize(long b) {
        if (b < 1024) return b + " B";
        double k = b / 1024.0;
        if (k < 1024) return String.format(Locale.US, "%.1f KB", k);
        double m = k / 1024.0;
        if (m < 1024) return String.format(Locale.US, "%.1f MB", m);
        return String.format(Locale.US, "%.2f GB", m / 1024.0);
    }

    private String mimeOf(File f) {
        String n = f.getName().toLowerCase(Locale.ROOT);
        int dot = n.lastIndexOf('.');
        if (dot >= 0) {
            String e = n.substring(dot + 1);
            String m = MimeTypeMap.getSingleton().getMimeTypeFromExtension(e);
            if (m != null) return m;
            String[] t = {"sh", "log", "conf", "md", "py", "kt", "java", "gradle", "toml", "ini", "cfg", "yml", "yaml", "properties"};
            for (int i = 0; i < t.length; i++) if (t[i].equals(e)) return "text/plain";
        }
        return "*/*";
    }

    private boolean isSymlink(File f) {
        try {
            File p = f.getParentFile();
            if (p == null) return false;
            File c = new File(p.getCanonicalFile(), f.getName());
            return !c.getCanonicalFile().equals(c.getAbsoluteFile());
        } catch (IOException e) {
            return false;
        }
    }

    private File unique(File dir, String name) {
        File t = new File(dir, name);
        if (!t.exists()) return t;
        String base = name;
        String ext = "";
        int dot = name.lastIndexOf('.');
        if (dot > 0) {
            base = name.substring(0, dot);
            ext = name.substring(dot);
        }
        int i = 1;
        while (true) {
            t = new File(dir, base + " (copia" + (i == 1 ? "" : " " + i) + ")" + ext);
            if (!t.exists()) return t;
            i++;
        }
    }

    private void copyRec(File s, File d) throws IOException {
        if (s.isDirectory()) {
            if (isSymlink(s)) return;
            if (!d.exists() && !d.mkdirs()) throw new IOException("no pude crear " + d.getName());
            File[] k = s.listFiles();
            if (k != null) {
                for (int i = 0; i < k.length; i++) copyRec(k[i], new File(d, k[i].getName()));
            }
        } else {
            FileInputStream in = new FileInputStream(s);
            FileOutputStream out = new FileOutputStream(d);
            try {
                byte[] buf = new byte[65536];
                int n;
                while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            } finally {
                in.close();
                out.close();
            }
        }
    }

    private boolean deleteRec(File f) {
        boolean ok = true;
        if (f.isDirectory() && !isSymlink(f)) {
            File[] k = f.listFiles();
            if (k != null) {
                for (int i = 0; i < k.length; i++) if (!deleteRec(k[i])) ok = false;
            }
        }
        if (!f.delete()) ok = false;
        return ok;
    }

    private void ask(String title, String initial, final StrCb cb) {
        final EditText et = new EditText(this);
        et.setSingleLine(true);
        et.setText(initial);
        et.setSelection(initial.length());
        new AlertDialog.Builder(this)
                .setTitle(title)
                .setView(et)
                .setPositiveButton("Aceptar", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int w) {
                        String s = et.getText().toString().trim();
                        if (s.length() > 0) cb.ok(s);
                    }
                })
                .setNegativeButton("Cancelar", null)
                .show();
    }

    // ------------------------------------------------------------ acciones

    private void openFile(File f) {
        try {
            Uri u = FileProvider.getUriForFile(this, "com.termux.devfiles", f);
            Intent i = new Intent(Intent.ACTION_VIEW);
            i.setDataAndType(u, mimeOf(f));
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivity(i);
        } catch (android.content.ActivityNotFoundException e) {
            toast("No hay una app para abrir este archivo");
        } catch (Exception e) {
            toast("No se pudo abrir: " + e.getMessage());
        }
    }

    private void newFolder() {
        ask("Carpeta nueva", "", new StrCb() {
            @Override
            public void ok(String s) {
                if (s.indexOf('/') >= 0) {
                    toast("El nombre no puede llevar /");
                    return;
                }
                File d = new File(cur, s);
                if (d.exists()) {
                    toast("Ya existe");
                } else if (d.mkdirs()) {
                    refresh();
                } else {
                    toast("No se pudo crear la carpeta");
                }
            }
        });
    }

    private void toClip(boolean move) {
        if (sel.isEmpty()) return;
        clip = selFiles();
        clipMove = move;
        sel.clear();
        updateUi();
        toast(clip.size() + (move ? " para mover. Ve a la carpeta destino y toca Pegar" : " para copiar. Ve a la carpeta destino y toca Pegar"));
    }

    private void paste() {
        if (clip.isEmpty()) return;
        final File dst = cur;
        final List<File> src = new ArrayList<File>(clip);
        final boolean move = clipMove;
        toast(move ? "Moviendo..." : "Copiando...");
        new Thread(new Runnable() {
            @Override
            public void run() {
                int ok = 0;
                String err = "";
                String dstPath = dst.getAbsolutePath() + "/";
                for (int i = 0; i < src.size(); i++) {
                    File s = src.get(i);
                    try {
                        if (!s.exists()) continue;
                        if (s.isDirectory() && dstPath.startsWith(s.getAbsolutePath() + "/")) {
                            err = "No se puede pegar una carpeta dentro de sí misma";
                            continue;
                        }
                        if (move && s.getParentFile() != null && s.getParentFile().equals(dst)) continue;
                        File t = unique(dst, s.getName());
                        if (move) {
                            if (!s.renameTo(t)) {
                                copyRec(s, t);
                                deleteRec(s);
                            }
                        } else {
                            copyRec(s, t);
                        }
                        ok++;
                    } catch (Exception e) {
                        err = s.getName() + ": " + e.getMessage();
                    }
                }
                final int fok = ok;
                final String ferr = err;
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        if (move) clip = new ArrayList<File>();
                        toast(fok + " listo(s)" + (ferr.length() > 0 ? ". " + ferr : ""));
                        refresh();
                    }
                });
            }
        }).start();
    }

    private void deleteSel() {
        if (sel.isEmpty()) return;
        final List<File> fs = selFiles();
        new AlertDialog.Builder(this)
                .setTitle("¿Borrar " + fs.size() + " elemento(s)?")
                .setMessage("Se borran para siempre (las carpetas con todo lo que tienen dentro).")
                .setPositiveButton("Borrar", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int w) {
                        sel.clear();
                        new Thread(new Runnable() {
                            @Override
                            public void run() {
                                int bad = 0;
                                for (int i = 0; i < fs.size(); i++) if (!deleteRec(fs.get(i))) bad++;
                                final int fbad = bad;
                                ui.post(new Runnable() {
                                    @Override
                                    public void run() {
                                        toast(fbad == 0 ? "Borrado" : "No se pudo borrar todo (" + fbad + ")");
                                        if (found != null) found = null;
                                        refresh();
                                    }
                                });
                            }
                        }).start();
                    }
                })
                .setNegativeButton("Cancelar", null)
                .show();
    }

    private void renameSel() {
        if (sel.size() != 1) {
            toast("Selecciona un solo elemento para renombrar");
            return;
        }
        final File f = selFiles().get(0);
        ask("Renombrar", f.getName(), new StrCb() {
            @Override
            public void ok(String s) {
                if (s.indexOf('/') >= 0) {
                    toast("El nombre no puede llevar /");
                    return;
                }
                File n = new File(f.getParentFile(), s);
                if (n.exists()) {
                    toast("Ya existe uno con ese nombre");
                } else if (f.renameTo(n)) {
                    sel.clear();
                    if (found != null) found = null;
                    refresh();
                } else {
                    toast("No se pudo renombrar");
                }
            }
        });
    }

    private int extractZip(File z, File outDir) throws IOException {
        outDir.mkdirs();
        String root = outDir.getCanonicalPath();
        ZipInputStream zin = new ZipInputStream(new BufferedInputStream(new FileInputStream(z)));
        int n = 0;
        try {
            ZipEntry e;
            while ((e = zin.getNextEntry()) != null) {
                File t = new File(outDir, e.getName());
                String cp = t.getCanonicalPath();
                if (!cp.startsWith(root + File.separator) && !cp.equals(root)) continue;
                if (e.isDirectory()) {
                    t.mkdirs();
                } else {
                    File p = t.getParentFile();
                    if (p != null) p.mkdirs();
                    FileOutputStream fo = new FileOutputStream(t);
                    try {
                        byte[] buf = new byte[65536];
                        int r;
                        while ((r = zin.read(buf)) > 0) fo.write(buf, 0, r);
                    } finally {
                        fo.close();
                    }
                    n++;
                }
                zin.closeEntry();
            }
        } finally {
            zin.close();
        }
        return n;
    }

    private void extractSel() {
        if (sel.size() != 1) {
            toast("Selecciona un solo ZIP");
            return;
        }
        final File z = selFiles().get(0);
        String low = z.getName().toLowerCase(Locale.ROOT);
        if (z.isDirectory() || !(low.endsWith(".zip") || low.endsWith(".apk") || low.endsWith(".jar"))) {
            toast("Solo se extraen .zip (también .apk y .jar)");
            return;
        }
        String base = z.getName();
        int dot = base.lastIndexOf('.');
        if (dot > 0) base = base.substring(0, dot);
        final File out = unique(z.getParentFile(), base);
        toast("Extrayendo...");
        new Thread(new Runnable() {
            @Override
            public void run() {
                String msg;
                try {
                    int n = extractZip(z, out);
                    msg = n + " archivos extraídos en " + out.getName();
                } catch (Exception e) {
                    msg = "No se pudo extraer: " + e.getMessage();
                }
                final String fm = msg;
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        toast(fm);
                        sel.clear();
                        refresh();
                    }
                });
            }
        }).start();
    }

    private void searchDialog() {
        ask("Buscar en " + cur.getName() + " y subcarpetas", "", new StrCb() {
            @Override
            public void ok(String s) {
                final String q = s.toLowerCase(Locale.ROOT);
                final File start = cur;
                toast("Buscando...");
                new Thread(new Runnable() {
                    @Override
                    public void run() {
                        final List<File> res = new ArrayList<File>();
                        searchRec(start, q, res, 0);
                        ui.post(new Runnable() {
                            @Override
                            public void run() {
                                found = res;
                                foundQuery = q;
                                sel.clear();
                                refresh();
                                if (res.size() >= 500) toast("Mostrando los primeros 500");
                            }
                        });
                    }
                }).start();
            }
        });
    }

    private void searchRec(File d, String q, List<File> out, int depth) {
        if (out.size() >= 500 || depth > 12) return;
        File[] k = d.listFiles();
        if (k == null) return;
        for (int i = 0; i < k.length && out.size() < 500; i++) {
            File f = k[i];
            if (!showHidden && f.getName().startsWith(".")) continue;
            if (f.getName().toLowerCase(Locale.ROOT).indexOf(q) >= 0) out.add(f);
            if (f.isDirectory() && !isSymlink(f)) searchRec(f, q, out, depth + 1);
        }
    }

    private void toTerminal() {
        File d = cur;
        if (sel.size() == 1) {
            File f = selFiles().get(0);
            d = f.isDirectory() ? f : f.getParentFile();
        }
        if (d == null) d = cur;
        String cmd = "cd '" + d.getAbsolutePath().replace("'", "'\\''") + "'";
        try {
            ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
            cm.setPrimaryClip(ClipData.newPlainText("cd", cmd));
        } catch (Exception e) {
        }
        try {
            Intent i = new Intent();
            i.setClassName(getPackageName(), "com.termux.app.TermuxActivity");
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(i);
            toast("Copiado. En la terminal, mantén pulsado y elige Pegar, luego Enter");
        } catch (Exception e) {
            toast("No se pudo abrir la terminal");
        }
    }

    private String[] selFilePaths(boolean onlyFiles) {
        List<String> r = new ArrayList<String>();
        for (String p : sel) {
            File f = new File(p);
            if (onlyFiles && f.isDirectory()) continue;
            r.add(p);
        }
        return r.toArray(new String[r.size()]);
    }

    private void sendToAi() {
        String[] ps = selFilePaths(true);
        if (ps.length == 0) {
            toast("Elige archivos (las carpetas no se envían)");
            return;
        }
        try {
            Intent i = new Intent(this, AiActivity.class);
            i.putExtra("rutas", ps);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(i);
            sel.clear();
            updateUi();
        } catch (Exception e) {
            toast("No se pudo abrir el asistente");
        }
    }

    private void pickDone() {
        String[] ps = selFilePaths(true);
        if (ps.length == 0) {
            toast("Toca los archivos que quieras (se marcan con \u2714)");
            return;
        }
        Intent r = new Intent();
        r.putExtra("rutas", ps);
        setResult(RESULT_OK, r);
        finish();
    }
}
