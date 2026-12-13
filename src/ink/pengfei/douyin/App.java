package ink.pengfei.douyin;

import android.app.Activity;
import android.app.Application;
import android.os.Bundle;

import ink.pengfei.douyin.net.CookieStore;
import ink.pengfei.douyin.net.DouyinApi;
import ink.pengfei.douyin.util.AccountVault;
import ink.pengfei.douyin.util.Diag;
import ink.pengfei.douyin.util.ShareHub;
import ink.pengfei.douyin.util.Store;

public class App extends Application {
    private static App instance;
    private static Activity currentActivity;
    private static volatile boolean coldStartAccountPicked = false;
    private static volatile boolean guestMode = false;
    private DouyinApi api;
    private Store store;
    private AccountVault accounts;

    @Override
    public void onCreate() {
        super.onCreate();
        instance = this;
        Diag.init(this);
        final Thread.UncaughtExceptionHandler prevHandler = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler((t, e) -> {
            try {
                Diag.e("crash", "Uncaught on " + t.getName(), e);
                java.io.File f = new java.io.File(getCacheDir(), "last_crash.txt");
                try (java.io.PrintWriter pw = new java.io.PrintWriter(new java.io.FileWriter(f))) {
                    pw.println("Thread: " + t.getName());
                    e.printStackTrace(pw);
                }
            } catch (Throwable ignored) {}
            if (prevHandler != null) prevHandler.uncaughtException(t, e);
        });
        registerActivityLifecycleCallbacks(new ActivityLifecycleCallbacks() {
            @Override public void onActivityResumed(Activity a) { currentActivity = a; }
            @Override public void onActivityPaused(Activity a) {
                if (currentActivity == a) currentActivity = null;
            }
            @Override public void onActivityCreated(Activity a, Bundle b) { }
            @Override public void onActivityStarted(Activity a) { }
            @Override public void onActivityStopped(Activity a) { }
            @Override public void onActivitySaveInstanceState(Activity a, Bundle b) { }
            @Override public void onActivityDestroyed(Activity a) { }
        });
        store = new Store(this);
        api = new DouyinApi(new CookieStore(this));
        accounts = new AccountVault(this, api, store);
        accounts.syncCurrentSessionToVault();
        try {
            android.content.SharedPreferences up = getSharedPreferences("update_prefs", MODE_PRIVATE);
            android.content.pm.PackageInfo pi = getPackageManager().getPackageInfo(getPackageName(), 0);
            int ver = android.os.Build.VERSION.SDK_INT >= 28 ? (int) pi.getLongVersionCode() : pi.versionCode;
            if (up.getInt("last_seen_app_version", 0) != ver) {
                up.edit().putInt("last_seen_app_version", ver).remove("update_last_check").commit();
            }
        } catch (Throwable ignored) {}
        ShareHub.start(store);
        new Thread(new Runnable() {
            @Override public void run() {
                while (true) {
                    try {
                        Thread.sleep(15 * 60 * 1000L);
                    } catch (InterruptedException e) {
                        return;
                    }
                    try {
                        if (coldStartAccountPicked && !api.isAddingAccount()) {
                            api.bootstrap();
                            if (api.loggedIn()) api.selfName();
                            accounts.syncCurrentSessionToVault();
                        }
                    } catch (Exception ignored) {
                    }
                }
            }
        }, "session-heartbeat").start();
    }

    public static App get() {
        return instance;
    }

    public static Activity currentActivity() {
        return currentActivity;
    }

    public DouyinApi api() {
        return api;
    }

    public Store store() {
        return store;
    }

    public AccountVault accounts() {
        return accounts;
    }

    public static boolean isColdStartAccountPicked() {
        return coldStartAccountPicked;
    }

    public static void markColdStartAccountPicked() {
        coldStartAccountPicked = true;
    }

    public static void resetColdStartAccountGate() {
        coldStartAccountPicked = false;
    }

    public static boolean isGuestMode() {
        return guestMode;
    }

    public static void setGuestMode(boolean on) {
        guestMode = on;
    }
}
