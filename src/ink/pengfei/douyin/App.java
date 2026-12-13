package ink.pengfei.douyin;

import android.app.Activity;
import android.app.ActivityManager;
import android.app.Application;
import android.content.ComponentCallbacks2;
import android.os.Build;
import android.os.Bundle;

import ink.pengfei.douyin.net.CookieStore;
import ink.pengfei.douyin.net.DouyinApi;
import ink.pengfei.douyin.util.AccountVault;
import ink.pengfei.douyin.util.Diag;
import ink.pengfei.douyin.util.Images;
import ink.pengfei.douyin.util.ShareHub;
import ink.pengfei.douyin.util.Store;
import ink.pengfei.douyin.util.VideoCache;

public class App extends Application {
    private static App instance;
    private static Activity currentActivity;
    private static volatile boolean coldStartAccountPicked = false;
    private static volatile boolean guestMode = false;
    private static volatile Boolean lowRamCached;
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

    /**
     * 低内存/老旧电视判定（如 1GB RAM / 128MB 堆 / Android 6.0 机顶盒与老款电视）：
     * 命中后收紧播放器缓冲、禁用后台多页与视频预载，避免起播数秒内 OOM 或被系统 LMK 杀进程。
     */
    public static boolean isLowRamDevice() {
        Boolean cached = lowRamCached;
        if (cached != null) return cached;
        boolean low = Build.VERSION.SDK_INT <= 23
                || Runtime.getRuntime().maxMemory() <= 192L * 1024L * 1024L;
        try {
            App app = instance;
            if (!low && app != null) {
                ActivityManager am = (ActivityManager) app.getSystemService(ACTIVITY_SERVICE);
                if (am != null) {
                    if (am.isLowRamDevice()) {
                        low = true;
                    } else {
                        ActivityManager.MemoryInfo mi = new ActivityManager.MemoryInfo();
                        am.getMemoryInfo(mi);
                        if (mi.totalMem > 0 && mi.totalMem <= 1536L * 1024L * 1024L) {
                            low = true;
                        }
                    }
                }
            }
        } catch (Throwable ignored) {}
        lowRamCached = low;
        return low;
    }

    public static String lastCrashText() {
        try {
            App app = instance;
            if (app == null) return "";
            java.io.File f = new java.io.File(app.getCacheDir(), "last_crash.txt");
            if (!f.isFile() || f.length() <= 0) return "";
            byte[] buf = new byte[(int) Math.min(f.length(), 32768L)];
            try (java.io.FileInputStream in = new java.io.FileInputStream(f)) {
                int n = in.read(buf);
                return n > 0 ? new String(buf, 0, n, "UTF-8") : "";
            }
        } catch (Throwable ignored) {
            return "";
        }
    }

    @Override
    public void onTrimMemory(int level) {
        super.onTrimMemory(level);
        if (level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL
                || level >= ComponentCallbacks2.TRIM_MEMORY_BACKGROUND) {
            Images.clear();
            VideoCache.cancelPreload();
        } else if (level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW) {
            Images.trimToHalf();
            VideoCache.cancelPreload();
        }
    }

    @Override
    public void onLowMemory() {
        super.onLowMemory();
        Images.clear();
        VideoCache.cancelPreload();
    }
}
