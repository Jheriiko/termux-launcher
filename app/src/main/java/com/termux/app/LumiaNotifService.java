package com.termux.app;

import android.app.Notification;
import android.app.PendingIntent;
import android.os.Bundle;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Lee las notificaciones activas para los contadores de los mosaicos, el centro de actividades
 * y la pantalla de bloqueo. Requiere dar "acceso a notificaciones" una vez en Ajustes.
 */
public class LumiaNotifService extends NotificationListenerService {

    public static class Item {
        public String key = "";
        public String pkg = "";
        public String title = "";
        public String text = "";
        public long time = 0L;
        public PendingIntent intent = null;
    }

    private static final Object LOCK = new Object();
    private static List<Item> current = new ArrayList<Item>();
    private static final List<Runnable> listeners = new CopyOnWriteArrayList<Runnable>();
    private static volatile LumiaNotifService instance = null;

    public static void addListener(Runnable r) {
        if (r != null && !listeners.contains(r)) listeners.add(r);
    }

    public static void removeListener(Runnable r) {
        if (r != null) listeners.remove(r);
    }

    public static List<Item> items() {
        synchronized (LOCK) {
            return new ArrayList<Item>(current);
        }
    }

    public static int totalCount() {
        synchronized (LOCK) {
            return current.size();
        }
    }

    public static int count(String pkg) {
        int n = 0;
        synchronized (LOCK) {
            for (Item it : current) if (it.pkg.equals(pkg)) n++;
        }
        return n;
    }

    /** La notificacion mas reciente de un paquete (la lista esta ordenada de nueva a vieja). */
    public static Item last(String pkg) {
        synchronized (LOCK) {
            for (Item it : current) if (it.pkg.equals(pkg)) return it;
        }
        return null;
    }

    public static void dismissKey(String key) {
        LumiaNotifService s = instance;
        if (s == null || key == null) return;
        try {
            s.cancelNotification(key);
        } catch (Exception e) {
            // sin permiso o servicio caido
        }
    }

    public static void dismissAll() {
        LumiaNotifService s = instance;
        if (s == null) return;
        try {
            s.cancelAllNotifications();
        } catch (Exception e) {
            // sin permiso o servicio caido
        }
    }

    @Override
    public void onListenerConnected() {
        instance = this;
        refresh();
    }

    @Override
    public void onListenerDisconnected() {
        instance = null;
    }

    @Override
    public void onNotificationPosted(StatusBarNotification sbn) {
        refresh();
    }

    @Override
    public void onNotificationRemoved(StatusBarNotification sbn) {
        refresh();
    }

    private void refresh() {
        List<Item> list = new ArrayList<Item>();
        try {
            StatusBarNotification[] arr = getActiveNotifications();
            if (arr != null) {
                for (StatusBarNotification s : arr) {
                    Notification n = s.getNotification();
                    if (n == null) continue;
                    if (s.isOngoing()) continue;
                    if ((n.flags & Notification.FLAG_GROUP_SUMMARY) != 0) continue;
                    if (getPackageName().equals(s.getPackageName())) continue;
                    Item it = new Item();
                    it.key = s.getKey();
                    it.pkg = s.getPackageName();
                    it.time = s.getPostTime();
                    it.intent = n.contentIntent;
                    Bundle ex = n.extras;
                    if (ex != null) {
                        CharSequence t = ex.getCharSequence(Notification.EXTRA_TITLE);
                        CharSequence x = ex.getCharSequence(Notification.EXTRA_TEXT);
                        if (t != null) it.title = t.toString();
                        if (x != null) it.text = x.toString();
                    }
                    list.add(it);
                }
            }
        } catch (Exception e) {
            // sin acceso todavia
        }
        Collections.sort(list, new Comparator<Item>() {
            @Override
            public int compare(Item a, Item b) {
                return a.time == b.time ? 0 : (a.time > b.time ? -1 : 1);
            }
        });
        synchronized (LOCK) {
            current = list;
        }
        for (Runnable r : listeners) {
            try {
                r.run();
            } catch (Exception e) {
                // un oyente roto no debe afectar a los demas
            }
        }
    }
}
