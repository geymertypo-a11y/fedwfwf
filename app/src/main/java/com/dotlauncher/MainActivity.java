package com.dotlauncher;

import android.app.ActivityManager;
import android.app.NotificationManager;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.drawable.Drawable;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraManager;
import android.net.Uri;
import android.os.BatteryManager;
import android.os.Build;
import android.os.Bundle;
import android.os.PowerManager;
import android.provider.Settings;
import android.util.Base64;
import android.view.Display;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.webkit.JavascriptInterface;
import android.webkit.WebSettings;
import android.webkit.WebView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Главный экран: показывает assets/index.html поверх обоев телефона. */
public class MainActivity extends android.app.Activity {
    static MainActivity instance;

    private WebView web;
    private volatile int version = 0;
    private volatile String cache = null;
    private boolean lowEnd = false;
    private String torchId = null;
    private volatile boolean torchOn = false;
    private CameraManager cam;
    private final Map<String, String> iconCache = new HashMap<>();

    private final BroadcastReceiver pkgReceiver = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) { refreshAppsAsync(); }
    };

    private final CameraManager.TorchCallback torchCb = new CameraManager.TorchCallback() {
        @Override public void onTorchModeChanged(String id, boolean enabled) {
            if (id.equals(torchId)) { torchOn = enabled; js("window.onQs&&onQs()"); }
        }
    };

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        instance = this;
        Window w = getWindow();
        w.setStatusBarColor(Color.TRANSPARENT);
        w.setNavigationBarColor(Color.TRANSPARENT);
        w.getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);

        ActivityManager am = (ActivityManager) getSystemService(ACTIVITY_SERVICE);
        ActivityManager.MemoryInfo mi = new ActivityManager.MemoryInfo();
        am.getMemoryInfo(mi);
        lowEnd = am.isLowRamDevice() || mi.totalMem < 5L * 1024 * 1024 * 1024
                || Runtime.getRuntime().availableProcessors() < 6;

        web = new WebView(this);
        web.setBackgroundColor(Color.TRANSPARENT);
        web.setVerticalScrollBarEnabled(false);
        web.setOverScrollMode(View.OVER_SCROLL_NEVER);
        web.setLayerType(View.LAYER_TYPE_HARDWARE, null);
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setAllowFileAccess(true);
        s.setCacheMode(WebSettings.LOAD_CACHE_ELSE_NETWORK);
        web.addJavascriptInterface(new Bridge(), "Android");
        web.loadUrl("file:///android_asset/index.html");
        setContentView(web);
        prefer120();

        IntentFilter f = new IntentFilter();
        f.addAction(Intent.ACTION_PACKAGE_ADDED);
        f.addAction(Intent.ACTION_PACKAGE_REMOVED);
        f.addAction(Intent.ACTION_PACKAGE_CHANGED);
        f.addDataScheme("package");
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(pkgReceiver, f, Context.RECEIVER_EXPORTED);
        else registerReceiver(pkgReceiver, f);

        try {
            cam = (CameraManager) getSystemService(CAMERA_SERVICE);
            for (String id : cam.getCameraIdList()) {
                Boolean fl = cam.getCameraCharacteristics(id).get(CameraCharacteristics.FLASH_INFO_AVAILABLE);
                if (fl != null && fl) { torchId = id; break; }
            }
            cam.registerTorchCallback(torchCb, null);
        } catch (Exception ignored) {}

        // Список приложений сразу из кэша на диске, а свежий — в фоне.
        File cf = cacheFile();
        if (cf.exists()) cache = readFile(cf);
        refreshAppsAsync();
        if (LockService.enabled(this)) { try { LockService.setEnabled(this, true); } catch (Exception ignored) {} }
    }

    @Override protected void onDestroy() {
        try { unregisterReceiver(pkgReceiver); } catch (Exception ignored) {}
        try { if (cam != null) cam.unregisterTorchCallback(torchCb); } catch (Exception ignored) {}
        if (instance == this) instance = null;
        super.onDestroy();
    }

    @Override protected void onResume() {
        super.onResume();
        web.onResume();
        web.resumeTimers();
        prefer120();
        js("window.onResumeApp&&onResumeApp()");
    }

    @Override protected void onPause() {
        // Пока открыто другое приложение, лаунчер полностью спит.
        web.onPause();
        web.pauseTimers();
        super.onPause();
    }

    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        js("window.onHome&&onHome()");
    }

    @Override public void onBackPressed() { js("window.onBack&&onBack()"); }

    @Override public void onTrimMemory(int level) {
        super.onTrimMemory(level);
        if (level >= TRIM_MEMORY_MODERATE) iconCache.clear();
    }

    void js(final String code) {
        final WebView v = web;
        if (v == null) return;
        v.post(() -> v.evaluateJavascript(code, null));
    }

    private void start(Intent i) {
        runOnUiThread(() -> {
            try { startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); } catch (Exception ignored) {}
        });
    }

    private void startAny(Intent... list) {
        runOnUiThread(() -> {
            for (Intent i : list) {
                try { startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); return; } catch (Exception ignored) {}
            }
        });
    }

    private Display display() {
        return Build.VERSION.SDK_INT >= 30 ? getDisplay() : getWindowManager().getDefaultDisplay();
    }

    /** Просим у экрана самый быстрый режим при текущем разрешении (120 Гц там, где он есть). */
    private void prefer120() {
        try {
            Display d = display();
            Display.Mode cur = d.getMode(), best = cur;
            for (Display.Mode m : d.getSupportedModes()) {
                if (m.getPhysicalWidth() == cur.getPhysicalWidth()
                        && m.getPhysicalHeight() == cur.getPhysicalHeight()
                        && m.getRefreshRate() > best.getRefreshRate()) best = m;
            }
            WindowManager.LayoutParams lp = getWindow().getAttributes();
            lp.preferredDisplayModeId = best.getModeId();
            lp.preferredRefreshRate = best.getRefreshRate();
            getWindow().setAttributes(lp);
        } catch (Exception ignored) {}
    }

    private File cacheFile() { return new File(getFilesDir(), "apps.json"); }

    private static String readFile(File f) {
        try (FileInputStream in = new FileInputStream(f)) {
            byte[] b = new byte[(int) f.length()];
            int off = 0, n;
            while (off < b.length && (n = in.read(b, off, b.length - off)) > 0) off += n;
            return new String(b, 0, off, StandardCharsets.UTF_8);
        } catch (Exception e) { return null; }
    }

    private void refreshAppsAsync() {
        new Thread(() -> {
            String fresh = buildApps();
            if (!fresh.equals(cache)) {
                cache = fresh;
                version++;
                try (FileOutputStream out = new FileOutputStream(cacheFile())) {
                    out.write(fresh.getBytes(StandardCharsets.UTF_8));
                } catch (Exception ignored) {}
                js("window.onResumeApp&&onResumeApp()");
            }
        }).start();
    }

    private String iconB64(Drawable d, int size) {
        Bitmap b = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        Canvas cv = new Canvas(b);
        d.setBounds(0, 0, size, size);
        d.draw(cv);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        b.compress(Bitmap.CompressFormat.WEBP, 90, out);
        b.recycle();
        return Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP);
    }

    String appIcon(String pkg) {
        synchronized (iconCache) {
            String c = iconCache.get(pkg);
            if (c != null) return c;
        }
        String r = "";
        try { r = iconB64(getPackageManager().getApplicationIcon(pkg), 64); } catch (Exception ignored) {}
        synchronized (iconCache) { iconCache.put(pkg, r); }
        return r;
    }

    String appLabel(String pkg) {
        try {
            PackageManager pm = getPackageManager();
            return String.valueOf(pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)));
        } catch (Exception e) { return pkg; }
    }

    private String buildApps() {
        PackageManager pm = getPackageManager();
        Intent main = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
        List<ResolveInfo> list = pm.queryIntentActivities(main, 0);
        JSONArray arr = new JSONArray();
        int size = lowEnd ? 96 : 120;
        for (ResolveInfo ri : list) {
            String pkg = ri.activityInfo.packageName;
            if (pkg.equals(getPackageName())) continue;
            try {
                JSONObject o = new JSONObject();
                o.put("n", String.valueOf(ri.loadLabel(pm)));
                o.put("p", pkg);
                o.put("c", ri.activityInfo.name);
                o.put("i", iconB64(ri.loadIcon(pm), size));
                arr.put(o);
            } catch (Exception ignored) {}
        }
        return arr.toString();
    }

    private boolean notifAccess() {
        String s = Settings.Secure.getString(getContentResolver(), "enabled_notification_listeners");
        return s != null && s.contains(new ComponentName(this, NotifService.class).flattenToString());
    }

    /** Методы, доступные странице как window.Android.* */
    public class Bridge {
        @JavascriptInterface public int version() { return version; }

        @JavascriptInterface public String apps() {
            String c = cache;
            if (c == null) { c = buildApps(); cache = c; }
            return c;
        }

        @JavascriptInterface public String device() {
            try {
                JSONObject o = new JSONObject();
                o.put("model", Build.MODEL);
                o.put("brand", Build.MANUFACTURER);
                o.put("sdk", Build.VERSION.SDK_INT);
                o.put("lowEnd", lowEnd);
                float max = 0;
                for (Display.Mode m : display().getSupportedModes()) max = Math.max(max, m.getRefreshRate());
                o.put("maxHz", Math.round(max));
                return o.toString();
            } catch (Exception e) { return "{}"; }
        }

        @JavascriptInterface public void launch(String pkg, String cls) {
            start(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
                    .setClassName(pkg, cls).addFlags(Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED));
        }

        @JavascriptInterface public void info(String pkg) {
            start(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + pkg)));
        }

        @JavascriptInterface public void uninstall(String pkg) {
            start(new Intent(Intent.ACTION_DELETE, Uri.parse("package:" + pkg)));
        }

        @JavascriptInterface public void wallpaper() {
            start(Intent.createChooser(new Intent(Intent.ACTION_SET_WALLPAPER), "Обои"));
        }

        @JavascriptInterface public void settings() { start(new Intent(Settings.ACTION_SETTINGS)); }

        @JavascriptInterface public void homeSettings() { start(new Intent(Settings.ACTION_HOME_SETTINGS)); }

        @JavascriptInterface public int battery() {
            BatteryManager bm = (BatteryManager) getSystemService(BATTERY_SERVICE);
            return bm == null ? 0 : bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY);
        }

        @JavascriptInterface public String batteryInfo() {
            try {
                Intent b = registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
                JSONObject o = new JSONObject();
                if (b != null) {
                    int lvl = b.getIntExtra(BatteryManager.EXTRA_LEVEL, -1), sc = b.getIntExtra(BatteryManager.EXTRA_SCALE, 100);
                    o.put("level", sc > 0 ? lvl * 100 / sc : lvl);
                    o.put("temp", b.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) / 10.0);
                    o.put("status", b.getIntExtra(BatteryManager.EXTRA_STATUS, 0));
                    o.put("plugged", b.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0));
                }
                Display d = display();
                o.put("hz", Math.round(d.getRefreshRate()));
                float max = 0;
                for (Display.Mode m : d.getSupportedModes()) max = Math.max(max, m.getRefreshRate());
                o.put("maxHz", Math.round(max));
                o.put("saver", ((PowerManager) getSystemService(POWER_SERVICE)).isPowerSaveMode());
                return o.toString();
            } catch (Exception e) { return "{}"; }
        }

        @JavascriptInterface public void openDisplay() { start(new Intent(Settings.ACTION_DISPLAY_SETTINGS)); }
        @JavascriptInterface public void openBatteryUsage() {
            startAny(new Intent(Intent.ACTION_POWER_USAGE_SUMMARY), new Intent(Settings.ACTION_BATTERY_SAVER_SETTINGS));
        }
        @JavascriptInterface public void openSaver() { start(new Intent(Settings.ACTION_BATTERY_SAVER_SETTINGS)); }

        /* ---------- экран блокировки ---------- */

        @JavascriptInterface public String lockStatus() {
            try {
                JSONObject o = new JSONObject();
                o.put("enabled", LockService.enabled(MainActivity.this));
                o.put("overlay", LockService.canShow(MainActivity.this));
                o.put("notifPerm", Build.VERSION.SDK_INT < 33
                        || checkSelfPermission("android.permission.POST_NOTIFICATIONS") == PackageManager.PERMISSION_GRANTED);
                return o.toString();
            } catch (Exception e) { return "{}"; }
        }

        @JavascriptInterface public void setLock(boolean on) {
            runOnUiThread(() -> {
                try { LockService.setEnabled(MainActivity.this, on); } catch (Exception ignored) {}
                if (on && Build.VERSION.SDK_INT >= 33
                        && checkSelfPermission("android.permission.POST_NOTIFICATIONS") != PackageManager.PERMISSION_GRANTED)
                    requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"}, 1);
            });
        }

        @JavascriptInterface public void askOverlay() {
            start(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + getPackageName())));
        }

        @JavascriptInterface public void previewLock() {
            start(new Intent(MainActivity.this, LockActivity.class));
        }

        /* ---------- шторка: быстрые кнопки ---------- */

        @JavascriptInterface public String qs() {
            try {
                JSONObject o = new JSONObject();
                o.put("torch", torchOn);
                o.put("hasTorch", torchId != null);
                boolean w = Settings.System.canWrite(MainActivity.this);
                o.put("canWrite", w);
                o.put("bright", Settings.System.getInt(getContentResolver(), Settings.System.SCREEN_BRIGHTNESS, 128));
                o.put("auto", Settings.System.getInt(getContentResolver(), Settings.System.SCREEN_BRIGHTNESS_MODE, 0) == 1);
                o.put("rotate", Settings.System.getInt(getContentResolver(), Settings.System.ACCELEROMETER_ROTATION, 0) == 1);
                NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
                o.put("dndAccess", nm.isNotificationPolicyAccessGranted());
                o.put("dnd", nm.getCurrentInterruptionFilter() > NotificationManager.INTERRUPTION_FILTER_ALL);
                o.put("notifAccess", notifAccess());
                return o.toString();
            } catch (Exception e) { return "{}"; }
        }

        @JavascriptInterface public void torch(boolean on) {
            try { if (torchId != null) cam.setTorchMode(torchId, on); } catch (Exception ignored) {}
        }

        @JavascriptInterface public void askWrite() {
            start(new Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:" + getPackageName())));
        }

        @JavascriptInterface public void setBright(int v) {
            if (!Settings.System.canWrite(MainActivity.this)) return;
            int val = Math.max(1, Math.min(255, v));
            Settings.System.putInt(getContentResolver(), Settings.System.SCREEN_BRIGHTNESS_MODE, 0);
            Settings.System.putInt(getContentResolver(), Settings.System.SCREEN_BRIGHTNESS, val);
        }

        @JavascriptInterface public void setAuto(boolean on) {
            if (Settings.System.canWrite(MainActivity.this))
                Settings.System.putInt(getContentResolver(), Settings.System.SCREEN_BRIGHTNESS_MODE, on ? 1 : 0);
        }

        @JavascriptInterface public void setRotate(boolean on) {
            if (Settings.System.canWrite(MainActivity.this))
                Settings.System.putInt(getContentResolver(), Settings.System.ACCELEROMETER_ROTATION, on ? 1 : 0);
        }

        @JavascriptInterface public void setDnd(boolean on) {
            NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
            if (nm.isNotificationPolicyAccessGranted())
                nm.setInterruptionFilter(on ? NotificationManager.INTERRUPTION_FILTER_PRIORITY : NotificationManager.INTERRUPTION_FILTER_ALL);
            else start(new Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS));
        }

        @JavascriptInterface public void panel(String which) {
            switch (which) {
                case "wifi":
                    if (Build.VERSION.SDK_INT >= 29) startAny(new Intent(Settings.Panel.ACTION_WIFI), new Intent(Settings.ACTION_WIFI_SETTINGS));
                    else start(new Intent(Settings.ACTION_WIFI_SETTINGS));
                    break;
                case "net":
                    if (Build.VERSION.SDK_INT >= 29) startAny(new Intent(Settings.Panel.ACTION_INTERNET_CONNECTIVITY), new Intent(Settings.ACTION_DATA_ROAMING_SETTINGS));
                    else start(new Intent(Settings.ACTION_DATA_ROAMING_SETTINGS));
                    break;
                case "volume":
                    if (Build.VERSION.SDK_INT >= 29) startAny(new Intent(Settings.Panel.ACTION_VOLUME), new Intent(Settings.ACTION_SOUND_SETTINGS));
                    else start(new Intent(Settings.ACTION_SOUND_SETTINGS));
                    break;
                case "bt": start(new Intent(Settings.ACTION_BLUETOOTH_SETTINGS)); break;
                case "loc": start(new Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS)); break;
                case "notif": start(new Intent("android.settings.ACTION_NOTIFICATION_LISTENER_SETTINGS")); break;
                case "dnd": start(new Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS)); break;
                default: start(new Intent(Settings.ACTION_SETTINGS));
            }
        }

        /** Открыть системную шторку Android. */
        @JavascriptInterface public void systemShade() {
            runOnUiThread(() -> {
                try {
                    Object sb = getSystemService("statusbar");
                    Class.forName("android.app.StatusBarManager").getMethod("expandNotificationsPanel").invoke(sb);
                } catch (Exception ignored) {}
            });
        }

        /* ---------- шторка: уведомления ---------- */

        @JavascriptInterface public String notifs() {
            NotifService ns = NotifService.instance;
            return ns == null ? "[]" : ns.listJson();
        }

        @JavascriptInterface public void openNotif(String key) {
            NotifService ns = NotifService.instance;
            if (ns != null) ns.open(key);
        }

        @JavascriptInterface public void dismiss(String key) {
            NotifService ns = NotifService.instance;
            if (ns != null) ns.dismiss(key);
        }

        @JavascriptInterface public void clearAll() {
            NotifService ns = NotifService.instance;
            if (ns != null) ns.clearAll();
        }
    }
}
