package com.dotlauncher;

import android.app.Activity;
import android.app.KeyguardManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Color;
import android.os.BatteryManager;
import android.os.Build;
import android.os.Bundle;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.webkit.JavascriptInterface;
import android.webkit.WebView;

import org.json.JSONArray;
import org.json.JSONObject;

/** Циферблат поверх системного экрана блокировки. Свайп вверх — обычная разблокировка (PIN/отпечаток). */
public class LockActivity extends Activity {
    private WebView web;
    private KeyguardManager km;

    private final BroadcastReceiver present = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) { close(); }
    };

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        km = (KeyguardManager) getSystemService(KEYGUARD_SERVICE);
        if (Build.VERSION.SDK_INT >= 27) setShowWhenLocked(true);
        else getWindow().addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED);
        Window w = getWindow();
        w.setStatusBarColor(Color.TRANSPARENT);
        w.setNavigationBarColor(Color.TRANSPARENT);
        w.getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);

        web = new WebView(this);
        web.setBackgroundColor(Color.TRANSPARENT);
        web.getSettings().setJavaScriptEnabled(true);
        web.getSettings().setDomStorageEnabled(true);
        web.getSettings().setAllowFileAccess(true);
        web.addJavascriptInterface(new Bridge(), "Android");
        web.loadUrl("file:///android_asset/lock.html");
        setContentView(web);

        IntentFilter f = new IntentFilter(Intent.ACTION_USER_PRESENT);
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(present, f, Context.RECEIVER_EXPORTED);
        else registerReceiver(present, f);
    }

    @Override protected void onNewIntent(Intent i) { super.onNewIntent(i); js("window.onShow&&onShow()"); }

    @Override protected void onResume() {
        super.onResume();
        web.onResume();
        web.resumeTimers();
        js("window.onShow&&onShow()");
    }

    @Override protected void onPause() {
        web.onPause();
        super.onPause();
    }

    @Override protected void onDestroy() {
        try { unregisterReceiver(present); } catch (Exception ignored) {}
        super.onDestroy();
    }

    @Override public void onBackPressed() { /* на экране блокировки «Назад» ничего не делает */ }

    private void js(String code) { web.post(() -> web.evaluateJavascript(code, null)); }

    private void close() {
        finish();
        overridePendingTransition(0, android.R.anim.fade_out);
    }

    public class Bridge {
        @JavascriptInterface public void unlock() {
            runOnUiThread(() -> {
                if (Build.VERSION.SDK_INT >= 26 && km.isKeyguardLocked()) {
                    km.requestDismissKeyguard(LockActivity.this, new KeyguardManager.KeyguardDismissCallback() {
                        @Override public void onDismissSucceeded() { close(); }
                        @Override public void onDismissCancelled() { js("window.onUnlockCancel&&onUnlockCancel()"); }
                        @Override public void onDismissError() { close(); }
                    });
                } else close();
            });
        }

        @JavascriptInterface public String info() {
            try {
                JSONObject o = new JSONObject();
                BatteryManager bm = (BatteryManager) getSystemService(BATTERY_SERVICE);
                o.put("batt", bm == null ? 0 : bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY));
                NotifService ns = NotifService.instance;
                int n = 0;
                if (ns != null) n = new JSONArray(ns.listJson()).length();
                o.put("notif", n);
                return o.toString();
            } catch (Exception e) { return "{}"; }
        }
    }
}
