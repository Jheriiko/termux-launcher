package com.termux.app;

import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.bluetooth.BluetoothAdapter;
import android.content.BroadcastReceiver;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraManager;
import android.location.Location;
import android.location.LocationManager;
import android.media.AudioManager;
import android.net.ConnectivityManager;
import android.net.NetworkInfo;
import android.net.Uri;
import android.net.wifi.WifiInfo;
import android.net.wifi.WifiManager;
import android.os.BatteryManager;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.Vibrator;
import android.provider.ContactsContract;
import android.provider.Settings;
import android.speech.tts.TextToSpeech;
import android.telephony.SmsManager;
import android.widget.Toast;

import java.io.File;
import java.io.FileOutputStream;
import java.util.Locale;

/**
 * Bus de acciones del telefono. Se usa desde la terminal con: tdev accion NOMBRE [argumento]
 * El resultado queda en ~/.termux-dev/resultado.txt (tdev lo muestra).
 * Se desactiva con: tdev acciones no
 */
public class DevActionReceiver extends BroadcastReceiver {

    private static boolean torchOn = false;
    private static TextToSpeech tts;
    private static boolean ttsReady = false;
    private static String ttsPending = null;
    private static int notifId = 100;

    @Override
    public void onReceive(Context ctx, Intent in) {
        String a = in.getStringExtra("accion");
        String arg = in.getStringExtra("arg");
        if (a == null) a = "";
        if (arg == null) arg = "";
        String res;
        try {
            if (new File(devDir(ctx), "acciones.off").exists()) {
                res = "ERROR: las acciones están desactivadas (tdev acciones si)";
            } else {
                res = handle(ctx.getApplicationContext(), a.trim().toLowerCase(Locale.ROOT), arg.trim());
            }
        } catch (Throwable t) {
            res = "ERROR: " + t;
        }
        writeResult(ctx, res);
    }

    private File devDir(Context ctx) {
        File d = new File(new File(ctx.getFilesDir(), "home"), ".termux-dev");
        if (!d.exists()) d.mkdirs();
        return d;
    }

    private void writeResult(Context ctx, String s) {
        try {
            File tmp = new File(devDir(ctx), "resultado.tmp");
            FileOutputStream o = new FileOutputStream(tmp);
            o.write((s + "\n").getBytes("UTF-8"));
            o.close();
            tmp.renameTo(new File(devDir(ctx), "resultado.txt"));
        } catch (Exception e) {
            // sin resultado
        }
    }

    private boolean has(Context ctx, String perm) {
        if (Build.VERSION.SDK_INT < 23) return true;
        return ctx.checkSelfPermission(perm) == PackageManager.PERMISSION_GRANTED;
    }

    private boolean truthy(String s, boolean def) {
        String v = s.trim().toLowerCase(Locale.ROOT);
        if (v.length() == 0) return def;
        return v.equals("on") || v.equals("1") || v.equals("si") || v.equals("s\u00ed")
                || v.equals("true") || v.equals("encender");
    }

    private String handle(final Context ctx, String a, String arg) throws Exception {
        if (a.equals("ayuda") || a.length() == 0) {
            return "Acciones: linterna [on|off], vibrar [ms], volumen [musica|timbre|alarma|notificacion] [nivel], "
                    + "brillo 0-255, portapapeles [texto], toast TEXTO, notificacion [titulo|]texto, bateria, red, "
                    + "wifi on|off, bluetooth on|off, ubicacion, abrir PAQUETE, url DIRECCION, decir TEXTO, "
                    + "sms NUMERO|TEXTO, llamar NUMERO, contactos [nombre], atras, inicio, recientes, "
                    + "notificaciones, ajustes_rapidos, bloquear, captura_pantalla, diagnostico, barrer, pendientes, barrido_estado, barrido_on, barrido_off, barrido_intervalo, "
                    + "escribir TEXTO, escribir_enter TEXTO, enter, borrar [N], linux";
        }

        if (a.equals("linterna")) {
            if (Build.VERSION.SDK_INT < 23) return "ERROR: la linterna necesita Android 6 o más";
            CameraManager cm = (CameraManager) ctx.getSystemService(Context.CAMERA_SERVICE);
            String id = null;
            for (String s : cm.getCameraIdList()) {
                Boolean f = cm.getCameraCharacteristics(s).get(CameraCharacteristics.FLASH_INFO_AVAILABLE);
                if (f != null && f.booleanValue()) {
                    id = s;
                    break;
                }
            }
            if (id == null) return "ERROR: este teléfono no tiene flash";
            boolean on = arg.length() == 0 ? !torchOn : truthy(arg, true);
            cm.setTorchMode(id, on);
            torchOn = on;
            return "Linterna " + (on ? "encendida" : "apagada");
        }

        if (a.equals("vibrar")) {
            long ms = 300;
            try {
                ms = Long.parseLong(arg);
            } catch (Exception e) {
                ms = 300;
            }
            if (ms < 10) ms = 10;
            if (ms > 5000) ms = 5000;
            Vibrator v = (Vibrator) ctx.getSystemService(Context.VIBRATOR_SERVICE);
            v.vibrate(ms);
            return "Vibró " + ms + " ms";
        }

        if (a.equals("volumen")) {
            AudioManager am = (AudioManager) ctx.getSystemService(Context.AUDIO_SERVICE);
            String[] names = {"musica", "timbre", "alarma", "notificacion", "llamada"};
            int[] streams = {AudioManager.STREAM_MUSIC, AudioManager.STREAM_RING, AudioManager.STREAM_ALARM,
                    AudioManager.STREAM_NOTIFICATION, AudioManager.STREAM_VOICE_CALL};
            if (arg.length() == 0) {
                StringBuilder sb = new StringBuilder();
                for (int i = 0; i < names.length; i++) {
                    sb.append(names[i]).append(": ").append(am.getStreamVolume(streams[i]))
                            .append("/").append(am.getStreamMaxVolume(streams[i])).append("\n");
                }
                return sb.toString().trim();
            }
            String[] t = arg.split("\\s+");
            int stream = AudioManager.STREAM_MUSIC;
            String levelStr = t[t.length - 1];
            if (t.length >= 2) {
                for (int i = 0; i < names.length; i++) if (names[i].equals(t[0])) stream = streams[i];
            }
            int level = Integer.parseInt(levelStr);
            int max = am.getStreamMaxVolume(stream);
            if (level < 0) level = 0;
            if (level > max) level = max;
            am.setStreamVolume(stream, level, 0);
            return "Volumen " + level + "/" + max;
        }

        if (a.equals("brillo")) {
            if (Build.VERSION.SDK_INT >= 23 && !Settings.System.canWrite(ctx)) {
                Intent i = new Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:" + ctx.getPackageName()));
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                ctx.startActivity(i);
                return "ERROR: falta el permiso para cambiar ajustes. Acéptalo en la pantalla que se abrió y repite.";
            }
            int v = Integer.parseInt(arg.trim());
            if (v < 0) v = 0;
            if (v > 255) v = 255;
            ContentResolver cr = ctx.getContentResolver();
            Settings.System.putInt(cr, Settings.System.SCREEN_BRIGHTNESS_MODE,
                    Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL);
            Settings.System.putInt(cr, Settings.System.SCREEN_BRIGHTNESS, v);
            return "Brillo " + v + "/255";
        }

        if (a.equals("portapapeles")) {
            ClipboardManager cb = (ClipboardManager) ctx.getSystemService(Context.CLIPBOARD_SERVICE);
            if (arg.length() == 0 || arg.equals("get")) {
                ClipData d = cb.getPrimaryClip();
                if (d == null || d.getItemCount() == 0) return "(vacío o Android no dejó leerlo en segundo plano)";
                CharSequence t = d.getItemAt(0).coerceToText(ctx);
                return t == null ? "(vacío)" : t.toString();
            }
            cb.setPrimaryClip(ClipData.newPlainText("tdev", arg));
            return "Copiado al portapapeles";
        }

        if (a.equals("toast")) {
            final String msg = arg;
            new Handler(Looper.getMainLooper()).post(new Runnable() {
                @Override
                public void run() {
                    Toast.makeText(ctx, msg, Toast.LENGTH_LONG).show();
                }
            });
            return "Mostrado";
        }

        if (a.equals("notificacion")) {
            String title = "tdev";
            String text = arg;
            int bar = arg.indexOf('|');
            if (bar >= 0) {
                title = arg.substring(0, bar);
                text = arg.substring(bar + 1);
            }
            NotificationManager nm = (NotificationManager) ctx.getSystemService(Context.NOTIFICATION_SERVICE);
            android.app.Notification.Builder b;
            if (Build.VERSION.SDK_INT >= 26) {
                nm.createNotificationChannel(new NotificationChannel("dev", "Avisos de tdev",
                        NotificationManager.IMPORTANCE_DEFAULT));
                b = new android.app.Notification.Builder(ctx, "dev");
            } else {
                b = new android.app.Notification.Builder(ctx);
            }
            b.setSmallIcon(ctx.getApplicationInfo().icon);
            b.setContentTitle(title);
            b.setContentText(text);
            nm.notify(notifId++, b.build());
            return "Notificación enviada";
        }

        if (a.equals("bateria")) {
            Intent b = ctx.registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
            if (b == null) return "ERROR: sin datos de batería";
            int level = b.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
            int scale = b.getIntExtra(BatteryManager.EXTRA_SCALE, 100);
            int status = b.getIntExtra(BatteryManager.EXTRA_STATUS, -1);
            int plugged = b.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0);
            int temp = b.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0);
            int volt = b.getIntExtra(BatteryManager.EXTRA_VOLTAGE, 0);
            boolean charging = status == BatteryManager.BATTERY_STATUS_CHARGING
                    || status == BatteryManager.BATTERY_STATUS_FULL;
            return "Batería " + (level * 100 / scale) + "%, " + (charging ? "cargando" : "sin cargar")
                    + (plugged != 0 ? " (conectado)" : "") + ", " + (temp / 10.0) + " °C, " + volt + " mV";
        }

        if (a.equals("red")) {
            ConnectivityManager cm = (ConnectivityManager) ctx.getSystemService(Context.CONNECTIVITY_SERVICE);
            NetworkInfo ni = cm.getActiveNetworkInfo();
            StringBuilder sb = new StringBuilder();
            if (ni == null || !ni.isConnected()) {
                sb.append("Sin conexión");
            } else {
                sb.append("Conectado por ").append(ni.getTypeName());
            }
            WifiManager wm = (WifiManager) ctx.getSystemService(Context.WIFI_SERVICE);
            if (wm != null && wm.isWifiEnabled()) {
                WifiInfo wi = wm.getConnectionInfo();
                if (wi != null) {
                    sb.append("\nWi-Fi: ").append(wi.getSSID()).append(", señal ").append(wi.getRssi())
                            .append(" dBm, ").append(wi.getLinkSpeed()).append(" Mbps");
                }
            } else {
                sb.append("\nWi-Fi apagado");
            }
            return sb.toString();
        }

        if (a.equals("wifi")) {
            WifiManager wm = (WifiManager) ctx.getSystemService(Context.WIFI_SERVICE);
            boolean on = truthy(arg, true);
            boolean ok = wm.setWifiEnabled(on);
            return ok ? "Wi-Fi " + (on ? "encendido" : "apagado")
                    : "ERROR: Android no deja cambiar el Wi-Fi desde una app en esta versión";
        }

        if (a.equals("bluetooth")) {
            BluetoothAdapter ad = BluetoothAdapter.getDefaultAdapter();
            if (ad == null) return "ERROR: este teléfono no tiene Bluetooth";
            boolean on = truthy(arg, true);
            boolean ok = on ? ad.enable() : ad.disable();
            return ok ? "Bluetooth " + (on ? "encendido" : "apagado")
                    : "ERROR: Android no deja cambiar el Bluetooth desde una app en esta versión";
        }

        if (a.equals("ubicacion")) {
            if (!has(ctx, "android.permission.ACCESS_FINE_LOCATION")) {
                return "ERROR: falta el permiso de ubicación (tdev permisos)";
            }
            LocationManager lm = (LocationManager) ctx.getSystemService(Context.LOCATION_SERVICE);
            Location best = null;
            String[] provs = {LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER,
                    LocationManager.PASSIVE_PROVIDER};
            for (String p : provs) {
                try {
                    Location l = lm.getLastKnownLocation(p);
                    if (l != null && (best == null || l.getTime() > best.getTime())) best = l;
                } catch (Exception e) {
                    // proveedor no disponible
                }
            }
            if (best == null) return "Sin ubicación guardada todavía. Abre un mapa un momento y repite.";
            long secs = (System.currentTimeMillis() - best.getTime()) / 1000;
            return best.getLatitude() + "," + best.getLongitude() + " (±" + (int) best.getAccuracy()
                    + " m, hace " + secs + " s, " + best.getProvider() + ")";
        }

        if (a.equals("abrir")) {
            Intent i = ctx.getPackageManager().getLaunchIntentForPackage(arg);
            if (i == null) return "ERROR: no encuentro la app " + arg + " (mira: tdev apps)";
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            ctx.startActivity(i);
            return "Abierta " + arg;
        }

        if (a.equals("linux")) {
            try {
                Intent li = new Intent();
                li.setClassName(ctx.getPackageName(), "com.termux.x11.MainActivity");
                li.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                ctx.startActivity(li);
                return "Abierto Termux:X11";
            } catch (Exception ex) {
                return "ERROR: Termux:X11 no está dentro de este APK: " + ex;
            }
        }

        if (a.equals("url")) {
            Intent i = new Intent(Intent.ACTION_VIEW, Uri.parse(arg));
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            ctx.startActivity(i);
            return "Abierta " + arg;
        }

        if (a.equals("decir")) {
            final String txt = arg;
            if (tts == null) {
                ttsPending = txt;
                tts = new TextToSpeech(ctx, new TextToSpeech.OnInitListener() {
                    @Override
                    public void onInit(int status) {
                        if (status == TextToSpeech.SUCCESS) {
                            ttsReady = true;
                            tts.setLanguage(new Locale("es"));
                            if (ttsPending != null) {
                                tts.speak(ttsPending, TextToSpeech.QUEUE_ADD, null, "dev");
                                ttsPending = null;
                            }
                        }
                    }
                });
            } else if (ttsReady) {
                tts.speak(txt, TextToSpeech.QUEUE_ADD, null, "dev");
            } else {
                ttsPending = txt;
            }
            return "Hablando";
        }

        if (a.equals("sms")) {
            if (!has(ctx, "android.permission.SEND_SMS")) return "ERROR: falta el permiso de SMS (tdev permisos)";
            int bar = arg.indexOf('|');
            if (bar < 1) return "ERROR: usa: tdev accion sms NUMERO|TEXTO";
            String num = arg.substring(0, bar).trim();
            String text = arg.substring(bar + 1);
            SmsManager.getDefault().sendTextMessage(num, null, text, null, null);
            return "SMS enviado a " + num;
        }

        if (a.equals("llamar")) {
            Intent i;
            if (has(ctx, "android.permission.CALL_PHONE")) {
                i = new Intent(Intent.ACTION_CALL, Uri.parse("tel:" + Uri.encode(arg)));
            } else {
                i = new Intent(Intent.ACTION_DIAL, Uri.parse("tel:" + Uri.encode(arg)));
            }
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            ctx.startActivity(i);
            return "Llamando a " + arg;
        }

        if (a.equals("contactos")) {
            if (!has(ctx, "android.permission.READ_CONTACTS")) {
                return "ERROR: falta el permiso de contactos (tdev permisos)";
            }
            Cursor c = ctx.getContentResolver().query(
                    ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                    new String[]{ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
                            ContactsContract.CommonDataKinds.Phone.NUMBER},
                    ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME + " LIKE ?",
                    new String[]{"%" + arg + "%"},
                    ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME + " ASC");
            if (c == null) return "ERROR: no pude leer los contactos";
            StringBuilder sb = new StringBuilder();
            int n = 0;
            while (c.moveToNext() && n < 25) {
                sb.append(c.getString(0)).append(" | ").append(c.getString(1)).append("\n");
                n++;
            }
            c.close();
            return n == 0 ? "Sin resultados" : sb.toString().trim();
        }

        if (a.equals("diagnostico")) {
            StringBuilder sb = new StringBuilder();
            sb.append("Telefono: ").append(Build.MANUFACTURER).append(" ").append(Build.MODEL)
                    .append(" | Android ").append(Build.VERSION.RELEASE)
                    .append(" (SDK ").append(Build.VERSION.SDK_INT).append(")\n");
            PackageManager pm = ctx.getPackageManager();
            Intent hi = new Intent(Intent.ACTION_MAIN);
            hi.addCategory(Intent.CATEGORY_HOME);
            android.content.pm.ResolveInfo cur = pm.resolveActivity(hi, 0);
            sb.append("Launcher actual: ")
                    .append(cur == null ? "?" : cur.activityInfo.packageName + "/" + cur.activityInfo.name).append("\n");
            sb.append("Launchers instalados:\n");
            String nativePkg = null;
            for (android.content.pm.ResolveInfo ri : pm.queryIntentActivities(hi, 0)) {
                String p = ri.activityInfo.packageName;
                sb.append("  ").append(p).append("/").append(ri.activityInfo.name).append("\n");
                if (!p.equals(ctx.getPackageName()) && nativePkg == null) nativePkg = p;
            }
            android.content.ContentResolver cr = ctx.getContentResolver();
            sb.append("navigation_mode (0=3 botones, 1=2 botones, 2=gestos): ")
                    .append(android.provider.Settings.Secure.getInt(cr, "navigation_mode", -1)).append("\n");
            String[] keys = {"navigationbar_is_min", "gesture_navigation", "swipe_up_to_switch_apps_enabled",
                    "hn_gesture_navi_mode", "gesture_mode", "navigation_bar_mode"};
            for (String k : keys) {
                int v1 = android.provider.Settings.Secure.getInt(cr, k, -99);
                int v2 = android.provider.Settings.Global.getInt(cr, k, -99);
                int v3 = android.provider.Settings.System.getInt(cr, k, -99);
                if (v1 != -99 || v2 != -99 || v3 != -99) {
                    sb.append(k).append(": secure=").append(v1).append(" global=").append(v2)
                            .append(" system=").append(v3).append("\n");
                }
            }
            sb.append("Paquetes relacionados:\n");
            for (android.content.pm.PackageInfo pi : pm.getInstalledPackages(0)) {
                String n = pi.packageName.toLowerCase(Locale.ROOT);
                if (n.contains("launcher") || n.contains("systemui") || n.contains("quickstep")
                        || n.contains("recents") || n.contains("gesture") || n.contains("navigation")) {
                    sb.append("  ").append(pi.packageName).append("\n");
                }
            }
            if (nativePkg != null) {
                sb.append("Detalle de ").append(nativePkg).append(":\n");
                try {
                    android.content.pm.PackageInfo pi = pm.getPackageInfo(nativePkg,
                            PackageManager.GET_ACTIVITIES | PackageManager.GET_SERVICES
                                    | PackageManager.GET_RECEIVERS | PackageManager.GET_PERMISSIONS);
                    sb.append("  version: ").append(pi.versionName).append("\n");
                    if (pi.activities != null) {
                        for (android.content.pm.ActivityInfo ai : pi.activities) sb.append("  activity: ").append(ai.name).append("\n");
                    }
                    if (pi.services != null) {
                        for (android.content.pm.ServiceInfo si : pi.services) sb.append("  service: ").append(si.name).append("\n");
                    }
                    if (pi.receivers != null) {
                        for (android.content.pm.ActivityInfo ai : pi.receivers) sb.append("  receiver: ").append(ai.name).append("\n");
                    }
                    if (pi.requestedPermissions != null) {
                        for (String rp : pi.requestedPermissions) sb.append("  permiso: ").append(rp).append("\n");
                    }
                } catch (Exception e) {
                    sb.append("  no pude leerlo: ").append(e).append("\n");
                }
            }
            return sb.toString().trim();
        }

        // v30: escribir con el Teclado Dev en el campo que tenga el cursor
        if (a.equals("escribir") || a.equals("escribir_enter")) {
            if (arg.length() == 0) return "ERROR: usa: tdev accion " + a + " TEXTO";
            return DevKeyboardService.iaEscribir(arg, a.equals("escribir_enter"));
        }
        if (a.equals("enter")) return DevKeyboardService.iaEnter();
    if (a.equals("barrer")) return AutoReplyService.barrer();
        if (a.equals("pendientes")) return AutoReplyService.pendientesDetalle();
        if (a.equals("barrido_estado")) return AutoReplyService.estadoBarrido();
        if (a.equals("barrido_on")) return AutoReplyService.configurarBarrido(Boolean.TRUE, null);
        if (a.equals("barrido_off")) return AutoReplyService.configurarBarrido(Boolean.FALSE, null);
        if (a.equals("barrido_intervalo")) {
            try {
                int s = Integer.parseInt(arg.trim());
                return AutoReplyService.configurarBarrido(null, s);
            } catch (Exception e) {
                return "ERROR: usa: tdev accion barrido_intervalo SEGUNDOS (mínimo 15)";
            }
        }
        if (a.equals("borrar")) {
            int n = 1;
            try { if (arg.length() > 0) n = Integer.parseInt(arg.trim()); } catch (Exception e) { return "ERROR: usa: tdev accion borrar [N]"; }
            if (n < 1) n = 1;
            if (n > 500) n = 500;
            return DevKeyboardService.iaBorrar(n);
        }

        // Acciones globales del sistema (usan el servicio de accesibilidad de Termux Dev)
        int g = 0;
        if (a.equals("atras")) g = 1;
        else if (a.equals("inicio")) g = 2;
        else if (a.equals("recientes")) g = 3;
        else if (a.equals("notificaciones")) g = 4;
        else if (a.equals("ajustes_rapidos")) g = 5;
        else if (a.equals("bloquear")) g = 8;
        else if (a.equals("captura_pantalla")) g = 9;
        if (g != 0) {
            DevAccessibilityService s = DevAccessibilityService.instance;
            if (s == null) return "ERROR: activa la accesibilidad \"Termux Dev\" en Ajustes";
            return s.global(g) ? "Hecho: " + a : "ERROR: Android no permitió la acción " + a;
        }

        return "ERROR: acción desconocida: " + a + " (tdev accion ayuda)";
    }
}
