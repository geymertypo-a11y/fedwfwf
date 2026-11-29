package com.dotlauncher;

import android.app.Notification;
import android.app.PendingIntent;
import android.os.Bundle;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.HashSet;
import java.util.Set;

/** Читает уведомления для шторки лаунчера (если пользователь дал доступ). */
public class NotifService extends NotificationListenerService {
    static volatile NotifService instance;

    @Override public void onListenerConnected() { instance = this; ping(); }
    @Override public void onListenerDisconnected() { if (instance == this) instance = null; }
    @Override public void onDestroy() { if (instance == this) instance = null; super.onDestroy(); }
    @Override public void onNotificationPosted(StatusBarNotification sbn) { ping(); }
    @Override public void onNotificationRemoved(StatusBarNotification sbn) { ping(); }

    private static void ping() {
        MainActivity a = MainActivity.instance;
        if (a != null) a.js("window.onNotifs&&onNotifs()");
    }

    private static String str(Bundle e, String k) {
        CharSequence c = e.getCharSequence(k);
        return c == null ? "" : c.toString();
    }

    String listJson() {
        JSONArray arr = new JSONArray();
        MainActivity a = MainActivity.instance;
        try {
            StatusBarNotification[] all = getActiveNotifications();
            if (all == null) return "[]";
            Set<String> groupsWithChildren = new HashSet<>();
            for (StatusBarNotification s : all)
                if ((s.getNotification().flags & Notification.FLAG_GROUP_SUMMARY) == 0) groupsWithChildren.add(s.getGroupKey());
            for (StatusBarNotification s : all) {
                Notification n = s.getNotification();
                boolean summary = (n.flags & Notification.FLAG_GROUP_SUMMARY) != 0;
                if (summary && groupsWithChildren.contains(s.getGroupKey())) continue;
                Bundle e = n.extras;
                String title = str(e, Notification.EXTRA_TITLE);
                String text = str(e, Notification.EXTRA_BIG_TEXT);
                if (text.isEmpty()) text = str(e, Notification.EXTRA_TEXT);
                if (title.isEmpty() && text.isEmpty()) continue;
                JSONObject o = new JSONObject();
                o.put("k", s.getKey());
                o.put("p", s.getPackageName());
                o.put("app", a != null ? a.appLabel(s.getPackageName()) : s.getPackageName());
                o.put("t", title);
                o.put("x", text.length() > 300 ? text.substring(0, 300) + "…" : text);
                o.put("w", s.getPostTime());
                o.put("c", s.isClearable());
                o.put("i", a != null ? a.appIcon(s.getPackageName()) : "");
                arr.put(o);
            }
        } catch (Exception ignored) {}
        return arr.toString();
    }

    private StatusBarNotification find(String key) {
        try {
            for (StatusBarNotification s : getActiveNotifications()) if (s.getKey().equals(key)) return s;
        } catch (Exception ignored) {}
        return null;
    }

    void open(String key) {
        StatusBarNotification s = find(key);
        if (s == null) return;
        PendingIntent pi = s.getNotification().contentIntent;
        try { if (pi != null) pi.send(); } catch (Exception ignored) {}
        if ((s.getNotification().flags & Notification.FLAG_AUTO_CANCEL) != 0) dismiss(key);
    }

    void dismiss(String key) { try { cancelNotification(key); } catch (Exception ignored) {} }

    void clearAll() { try { cancelAllNotifications(); } catch (Exception ignored) {} }
}
