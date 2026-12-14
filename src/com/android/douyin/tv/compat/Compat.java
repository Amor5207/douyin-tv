package com.android.douyin.tv.compat;

import android.view.View;
import android.view.Window;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.content.res.ColorStateList;

/**
 * API 19 兼容层：所有 API 21+ 才有的 UI 接口统一走反射，
 * 保证 dex 里不出现 4.4 不存在的类/方法引用（Dalvik 校验阶段会直接崩）。
 */
public final class Compat {
    private Compat() {}

    public static void noFocusHighlight(View v) {
        if (v == null) return;
        try {
            View.class.getMethod("setDefaultFocusHighlightEnabled", boolean.class).invoke(v, Boolean.FALSE);
        } catch (Throwable ignored) { }
    }

    public static void translationZ(View v, float z) {
        if (v == null) return;
        try {
            View.class.getMethod("setTranslationZ", float.class).invoke(v, Float.valueOf(z));
        } catch (Throwable ignored) { }
    }

    public static void elevation(View v, float e) {
        if (v == null) return;
        try {
            View.class.getMethod("setElevation", float.class).invoke(v, Float.valueOf(e));
        } catch (Throwable ignored) { }
    }

    public static void fontFeature(TextView tv, String feature) {
        if (tv == null) return;
        try {
            TextView.class.getMethod("setFontFeatureSettings", String.class).invoke(tv, feature);
        } catch (Throwable ignored) { }
    }

    public static void transparentBars(Window w) {
        if (w == null) return;
        try {
            Window.class.getMethod("setStatusBarColor", int.class)
                    .invoke(w, Integer.valueOf(0x00000000));
        } catch (Throwable ignored) { }
        try {
            Window.class.getMethod("setNavigationBarColor", int.class)
                    .invoke(w, Integer.valueOf(0x00000000));
        } catch (Throwable ignored) { }
    }
}
