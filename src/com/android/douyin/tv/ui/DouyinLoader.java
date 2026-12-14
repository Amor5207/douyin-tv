package com.android.douyin.tv.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.os.SystemClock;
import android.util.AttributeSet;
import android.view.View;

/**
 * 抖音官方那款加载动画：青色、红色两颗等大球相切起步，相向移动，移动中压扁到 0.5 再复原，
 * 两球重叠的区域压成黑色，相遇后交换位置，下一轮反向。
 * 只用一个 Paint 组 + 自绘循环，不挂 ValueAnimator；交集 Path 复用，只在两球真正相交时才求交。
 */
public class DouyinLoader extends View {
    /** 每段动画：先停顿一下，再平移 + 压扁。 */
    private static final int WAIT = 160;
    private static final int MOVE = 380;
    private static final int CYCLE = WAIT + MOVE;

    private static final int COLOR_CYAN = 0xFF25F4EE;
    private static final int COLOR_RED = 0xFFFE2C55;
    private static final int COLOR_BLACK = 0xFF000000;

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path pathA = new Path();
    private final Path pathB = new Path();
    private final Path inter = new Path();
    private long startTime;
    private boolean running;

    private final Runnable tick = new Runnable() {
        @Override public void run() {
            if (!running) return;
            invalidate();
            postDelayed(this, 16);
        }
    };

    public DouyinLoader(Context c) {
        this(c, null);
    }

    public DouyinLoader(Context c, AttributeSet attrs) {
        super(c, attrs);
        paint.setStyle(Paint.Style.FILL);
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
        float r = size * 0.17f;            // 球半径，两球相切时总跨度 4r

        long elapsed = SystemClock.uptimeMillis() - startTime;
        long cycles = elapsed / CYCLE;
        int phase = (int) (elapsed % CYCLE);
        float p = 0f;                       // 0 = 还没动，1 = 完全交换位置
        if (phase > WAIT) {
            float t = (phase - WAIT) / (float) MOVE;
            p = (1f - (float) Math.cos(Math.PI * t)) / 2f;   // 缓入缓出
        }
        boolean ltr = cycles % 2 == 0;      // 每周期换一次方向，画面不断
        float move = 2f * r * p;
        float cyanX = ltr ? cx - r + move : cx + r - move;
        float redX = ltr ? cx + r - move : cx - r + move;
        float squash = 1f - 0.5f * (float) Math.sin(Math.PI * p);

        paint.setColor(COLOR_CYAN);
        drawBall(canvas, cyanX, cy, r, squash, paint);
        paint.setColor(COLOR_RED);
        drawBall(canvas, redX, cy, r, squash, paint);

        // 只有两球真正交叠时才构造交集，相切/分离时跳过求交
        if (Math.abs(cyanX - redX) < 2f * r) {
            pathA.reset();
            pathB.reset();
            pathA.addCircle(cyanX, cy, r, Path.Direction.CCW);
            pathB.addCircle(redX, cy, r, Path.Direction.CCW);
            inter.op(pathA, pathB, Path.Op.INTERSECT);
            paint.setColor(COLOR_BLACK);
            canvas.drawPath(inter, paint);
        }
    }

    private void drawBall(Canvas canvas, float x, float cy, float r, float squash, Paint p) {
        canvas.save();
        canvas.scale(squash, 1f, x, cy);
        canvas.drawCircle(x, cy, r, p);
        canvas.restore();
    }

    public void start() {
        if (running) return;
        running = true;
        startTime = SystemClock.uptimeMillis();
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
        if (visibility == VISIBLE && isAttachedToWindow()) {
            startTime = SystemClock.uptimeMillis();
            start();
        } else if (visibility != VISIBLE) {
            stop();
        }
    }
}
