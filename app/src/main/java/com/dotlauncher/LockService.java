package com.dotlauncher;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.IBinder;
import android.provider.Settings;

/** Ждёт выключения экрана и заранее кладёт циферблат поверх экрана блокировки. */
public class LockService extends Service {
    private static final String CH = "lock";

    static SharedPreferences prefs(Context c) { return c.getSharedPreferences("dl", MODE_PRIVATE); }
    static boolean enabled(Context c) { return prefs(c).getBoolean("lock", false); }

    static void setEnabled(Context c, boolean on) {
        prefs(c).edit().putBoolean("lock", on).apply();
        Intent i = new Intent(c, LockService.class);
        if (on) {
            if (Build.VERSION.SDK_INT >= 26) c.startForegroundService(i); else c.startService(i);
        } else c.stopService(i);
    }

    static boolean canShow(Context c) {
        return Build.VERSION.SDK_INT < 29 || Settings.canDrawOverlays(c);
    }

    private final BroadcastReceiver screenOff = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) {
            if (!enabled(c) || !canShow(c)) return;
            try {
                startActivity(new Intent(c, LockActivity.class)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_NO_ANIMATION));
            } catch (Exception ignored) {}
        }
    };

    @Override public void onCreate() {
        super.onCreate();
        IntentFilter f = new IntentFilter(Intent.ACTION_SCREEN_OFF);
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(screenOff, f, Context.RECEIVER_EXPORTED);
        else registerReceiver(screenOff, f);
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        Notification.Builder b;
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationChannel ch = new NotificationChannel(CH, "Циферблат на экране блокировки", NotificationManager.IMPORTANCE_MIN);
            ch.setShowBadge(false);
            nm.createNotificationChannel(ch);
            b = new Notification.Builder(this, CH);
        } else b = new Notification.Builder(this);
        PendingIntent pi = PendingIntent.getActivity(this, 0, new Intent(this, MainActivity.class), PendingIntent.FLAG_IMMUTABLE);
        Notification n = b.setSmallIcon(R.drawable.ic_dots)
                .setContentTitle("Циферблат на экране блокировки")
                .setContentText("Работает. Выключить — в настройках лаунчера.")
                .setContentIntent(pi)
                .setOngoing(true)
                .build();
        if (Build.VERSION.SDK_INT >= 34) startForeground(7, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
        else startForeground(7, n);
        if (!enabled(this)) stopSelf();
        return START_STICKY;
    }

    @Override public void onDestroy() {
        try { unregisterReceiver(screenOff); } catch (Exception ignored) {}
        super.onDestroy();
    }

    @Override public IBinder onBind(Intent intent) { return null; }

    /** Запуск после перезагрузки телефона. */
    public static class Boot extends BroadcastReceiver {
        @Override public void onReceive(Context c, Intent i) {
            if (enabled(c)) {
                try { setEnabled(c, true); } catch (Exception ignored) {}
            }
        }
    }
}
