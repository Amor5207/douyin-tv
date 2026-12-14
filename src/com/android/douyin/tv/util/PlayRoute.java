package com.android.douyin.tv.util;

import android.content.Context;
import android.content.SharedPreferences;

import com.android.douyin.tv.App;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

/**
 * 播放线路记忆：按域名记住最近一次成功起播的耗时（EWMA）与失败次数，
 * 下次优先用快的线路；变慢或失败后分数自然变差，下一次会重新走探测并记下新的最快线路。
 */
public final class PlayRoute {
    private static final String FILE = "play_route";
    private static final int NEUTRAL_MS = 1300;
    private static final int DEAD_MS = 8000;
    /** 低于这个首帧耗时视为「可信线路」，下次直接开播，不再等待探测。 */
    private static final int TRUST_MS = 1500;

    private PlayRoute() {}

    private static SharedPreferences prefs() {
        return App.get().getSharedPreferences(FILE, Context.MODE_PRIVATE);
    }

    private static String key(String url, String field) {
        return "r_" + field + "_" + Diag.host(url);
    }

    public static int scoreOf(String url) {
        SharedPreferences p = prefs();
        int ok = p.getInt(key(url, "ok"), 0);
        int fail = p.getInt(key(url, "fail"), 0);
        int ewma = p.getInt(key(url, "ms"), 0);
        if (fail >= 2 && fail > ok) return DEAD_MS;
        if (ok <= 0 || ewma <= 0) return NEUTRAL_MS;
        return ewma;
    }

    /** 线路最近稳定成功且够快：可以直接开播，跳过等待探测。 */
    public static boolean isTrusted(String url) {
        if (url == null) return false;
        SharedPreferences p = prefs();
        int ok = p.getInt(key(url, "ok"), 0);
        int fail = p.getInt(key(url, "fail"), 0);
        int ewma = p.getInt(key(url, "ms"), 0);
        // 最近一次起播必须是成功的（fail 由 recordSuccess 清零）：一旦慢过或失败，
        // 立即失去「可信」资格，下次重新探测并记下当时最快的线路。
        return ok > 0 && fail == 0 && ewma > 0 && ewma <= TRUST_MS;
    }

    /** 按记忆分数稳定排序：快且成功的在前，未知居中，失败过的靠后。 */
    public static List<String> sort(List<String> urls) {
        if (urls == null || urls.size() < 2) return urls;
        final List<String> copy = new ArrayList<>(urls);
        Collections.sort(copy, new Comparator<String>() {
            @Override public int compare(String a, String b) {
                return Integer.compare(scoreOf(a), scoreOf(b));
            }
        });
        return copy;
    }

    public static void recordSuccess(String url, long elapsedMs) {
        if (url == null || elapsedMs <= 0) return;
        SharedPreferences p = prefs();
        int ok = p.getInt(key(url, "ok"), 0);
        int ewma = p.getInt(key(url, "ms"), 0);
        int next = ewma <= 0 ? (int) Math.min(Integer.MAX_VALUE, elapsedMs)
                : (int) ((ewma * 3L + elapsedMs) / 4L);
        p.edit()
                .putInt(key(url, "ms"), next)
                .putInt(key(url, "ok"), Math.min(999, ok + 1))
                .putInt(key(url, "fail"), 0)
                .putLong(key(url, "at"), System.currentTimeMillis())
                .apply();
    }

    public static void recordFailure(String url) {
        if (url == null) return;
        SharedPreferences p = prefs();
        int fail = p.getInt(key(url, "fail"), 0);
        p.edit().putInt(key(url, "fail"), Math.min(999, fail + 1)).apply();
    }
}
