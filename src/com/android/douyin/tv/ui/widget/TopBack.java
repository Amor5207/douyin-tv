package com.android.douyin.tv.ui.widget;

import android.content.Context;
import android.view.Gravity;
import android.view.MotionEvent;
import android.widget.FrameLayout;

import com.android.douyin.tv.ui.IconView;
import com.android.douyin.tv.ui.Ui;

/**
 * 左上角返回钮：页内播放层（喜欢/我的页作品）和子列表（创作者作品、合集）共用这一套样式，
 * 免得两处各写一份，大小、底色、图标尺寸逐渐走样。
 */
public final class TopBack {
    /** 圆钮直径（dp）。 */
    public static final int BOX_DP = 40;
    /** 返回箭头边长（dp）。 */
    public static final int ICON_DP = 22;

    private TopBack() {}

    /**
     * 造一个返回钮：半透明黑圆底 + 白色箭头，按下变淡、抬手回调。
     * 触摸自己吃掉（播放层整块接管手势，交给 onClick 可能被吞）。
     */
    public static FrameLayout create(Context c, final Runnable onTap) {
        FrameLayout box = new FrameLayout(c);
        box.setClickable(true);
        box.setFocusable(false);
        box.setContentDescription("返回");
        box.setBackground(Ui.round(c, 0x66000000, BOX_DP / 2f));
        IconView icon = new IconView(c, IconView.BACK, ICON_DP);
        icon.setColor(0xFFFFFFFF);
        icon.setFocusable(false);
        icon.setClickable(false);
        box.addView(icon, new FrameLayout.LayoutParams(
                Ui.dp(c, ICON_DP), Ui.dp(c, ICON_DP), Gravity.CENTER));
        box.setOnTouchListener((v, e) -> {
            int action = e.getActionMasked();
            if (action == MotionEvent.ACTION_DOWN) {
                v.setAlpha(0.55f);
            } else if (action == MotionEvent.ACTION_UP) {
                v.setAlpha(1f);
                if (onTap != null) onTap.run();
            } else if (action == MotionEvent.ACTION_CANCEL) {
                v.setAlpha(1f);
            }
            return true;
        });
        // 触摸已被上面吃掉；这里兜住鼠标/遥控这类不开触摸的点击
        box.setOnClickListener(v -> {
            if (onTap != null) onTap.run();
        });
        return box;
    }

    /** 摆位：左上角贴边距（dp）。 */
    public static FrameLayout.LayoutParams place(Context c, int leftDp, int topDp) {
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                Ui.dp(c, BOX_DP), Ui.dp(c, BOX_DP), Gravity.TOP | Gravity.START);
        lp.leftMargin = Ui.dp(c, leftDp);
        lp.topMargin = Ui.dp(c, topDp);
        return lp;
    }
}
