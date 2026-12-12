package ink.pengfei.douyin.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.view.View;
import android.widget.LinearLayout;

public class IconView extends View {
    public static final int HOME = 0, SEARCH = 1, FILTER = 2, USER = 3, PLAY = 4, PLUS = 5,
            HEART = 6, STAR = 7, BACK = 8, NEXT = 9, HISTORY = 10, SETTING = 11, PAUSE = 12,
            EPISODES = 13, PREVIOUS = 14, CLOSE = 15, CHECK = 16, DOWNLOAD = 17, PHONE = 18,
            REFRESH = 19, COMMENT = 20, SPEED = 21, QUALITY = 22, LOCATE = 23, CHEVRON_RIGHT = 24,
            REWIND = 25, FAST_FORWARD = 26, TRASH = 27, HIDE_CONTROLS = 28, WIFI_OFF = 29,
            ALERT = 30, DANMAKU = 31, RANK = 32, DISCOVER = 33, LOGOUT = 34, MORE = 35,
            SLIDERS = 36, APPEARANCE = 37, STORAGE = 38, INFO = 39, PLAY_CIRCLE = 40, LOCK = 41,
            MOON = 42, SUN = 43, LIVE = 44, FRIENDS = 45, SHARE = 46,
            FULLSCREEN = 47, EXIT_FULLSCREEN = 48, COLLECT = 49;

    private final IconDrawable icon;
    private int baseColor;
    private int shadowColor;
    private float shadowDx, shadowDy;
    private final int sizePx;

    public IconView(Context c, int type, int sizeDp) {
        super(c);
        baseColor = Ui.TEXT_2;
        icon = new IconDrawable(type, baseColor);
        int size = Ui.dp(c, sizeDp);
        sizePx = size;
        setLayoutParams(new LinearLayout.LayoutParams(size, size));
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    }

    /**
     * 必须自己量：View 的默认 onMeasure 在 AT_MOST 下会直接取父给的尺寸，
     * 一旦外层用 wrap_content 添加，图标就会被撑成整块区域（安卓 4 上尤其明显）。
     */
    @Override protected void onMeasure(int widthSpec, int heightSpec) {
        int w = sizePx, h = sizePx;
        android.view.ViewGroup.LayoutParams lp = getLayoutParams();
        if (lp != null) {
            if (lp.width > 0) w = lp.width;
            if (lp.height > 0) h = lp.height;
        }
        setMeasuredDimension(resolveSize(w, widthSpec), resolveSize(h, heightSpec));
    }

    public void setColor(int color) { baseColor = color; icon.setColor(color); invalidate(); }
    public void setType(int type) { icon.setType(type); invalidate(); }
    public void setFilled(boolean filled) { icon.setFilled(filled); invalidate(); }

    /**
     * 轻量投影：4.4 的硬件加速不支持给路径加 setShadowLayer，所以自己先画一遍深色偏移轮廓当阴影。
     * 只在需要时开启（触屏版右侧按钮），多一次绘制、换一点立体感。
     */
    public void setSoftShadow(int color, float dxDp, float dyDp) {
        shadowColor = color;
        shadowDx = Ui.dp(getContext(), dxDp);
        shadowDy = Ui.dp(getContext(), dyDp);
        invalidate();
    }

    @Override protected void onDraw(Canvas canvas) {
        icon.setBounds(0, 0, getWidth(), getHeight());
        if ((shadowColor >>> 24) != 0) {
            int save = canvas.save();
            canvas.translate(shadowDx, shadowDy);
            icon.setColor(shadowColor);
            icon.setBounds(0, 0, getWidth(), getHeight());
            icon.draw(canvas);
            canvas.restoreToCount(save);
            icon.setColor(baseColor);
            icon.setBounds(0, 0, getWidth(), getHeight());
        }
        icon.draw(canvas);
    }

    public static int withAlpha(int color, int alpha) { return (color & 0x00ffffff) | ((alpha & 255) << 24); }

    public static int blend(int c1, int c2, float t) {
        t = Math.max(0, Math.min(1, t));
        return Color.argb(
                (int) (Color.alpha(c1) + (Color.alpha(c2) - Color.alpha(c1)) * t),
                (int) (Color.red(c1) + (Color.red(c2) - Color.red(c1)) * t),
                (int) (Color.green(c1) + (Color.green(c2) - Color.green(c1)) * t),
                (int) (Color.blue(c1) + (Color.blue(c2) - Color.blue(c1)) * t));
    }
}
