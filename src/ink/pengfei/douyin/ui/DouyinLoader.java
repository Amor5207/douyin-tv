package ink.pengfei.douyin.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.util.AttributeSet;
import android.view.View;

/**
 * 抖音样式的加载圈：一大一小两个开口圆弧反向旋转，代替系统默认的 ProgressBar。
 * 用 postDelayed 自绘，不用动画框架，老机器上开销很小。
 */
public class DouyinLoader extends View {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final android.graphics.RectF oval = new android.graphics.RectF();
    private float angle;
    private boolean running;

    private final Runnable tick = new Runnable() {
        @Override public void run() {
            if (!running) return;
            angle += 7f;
            if (angle >= 360f) angle -= 360f;
            invalidate();
            postDelayed(this, 16);
        }
    };

    public DouyinLoader(Context c) {
        this(c, null);
    }

    public DouyinLoader(Context c, AttributeSet attrs) {
        super(c, attrs);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeCap(Paint.Cap.ROUND);
        setWillNotDraw(false);
    }

    @Override protected void onMeasure(int wSpec, int hSpec) {
        int def = Ui.dp(getContext(), 28);
        int w = resolveSize(def, wSpec);
        int h = resolveSize(def, hSpec);
        int size = Math.min(w, h);
        setMeasuredDimension(size, size);
    }

    @Override protected void onDraw(Canvas canvas) {
        int size = Math.min(getWidth(), getHeight());
        if (size <= 0) return;
        float cx = getWidth() / 2f;
        float cy = getHeight() / 2f;
        float outerR = size / 2f - size * 0.07f;
        float stroke = Math.max(2f, size * 0.085f);
        paint.setStrokeWidth(stroke);

        // 外圈：亮一些，扫 268 度
        paint.setColor(0xFFFFFFFF);
        oval.set(cx - outerR, cy - outerR, cx + outerR, cy + outerR);
        canvas.drawArc(oval, angle, 268f, false, paint);

        // 内圈：暗一些，半径更小，反方向转
        float innerR = outerR * 0.56f;
        paint.setColor(0x99FFFFFF);
        oval.set(cx - innerR, cy - innerR, cx + innerR, cy + innerR);
        canvas.drawArc(oval, -angle * 1.6f - 40f, 200f, false, paint);
    }

    public void start() {
        if (running) return;
        running = true;
        removeCallbacks(tick);
        post(tick);
    }

    public void stop() {
        running = false;
        removeCallbacks(tick);
    }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        if (getVisibility() == VISIBLE) start();
    }

    @Override protected void onDetachedFromWindow() {
        stop();
        super.onDetachedFromWindow();
    }

    @Override public void setVisibility(int visibility) {
        super.setVisibility(visibility);
        if (visibility == VISIBLE && isAttachedToWindow()) start();
        else if (visibility != VISIBLE) stop();
    }
}
