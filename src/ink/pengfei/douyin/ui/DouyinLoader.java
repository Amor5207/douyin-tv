package ink.pengfei.douyin.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.os.SystemClock;
import android.util.AttributeSet;
import android.view.View;

/**
 * 抖音官方那款加载动画：左右两个小白球相向移动，移动过程中沿竖直方向压扁再复原，
 * 两个球相交时叠在一起，随后交换位置，如此反复。
 * 只用一个 Paint + 自绘循环，不用 ValueAnimator，老机器上开销也小。
 */
public class DouyinLoader extends View {
    /** 每段动画：先停顿一下，再平移+压扁。 */
    private static final int WAIT = 160;
    private static final int MOVE = 380;
    private static final int CYCLE = WAIT + MOVE;

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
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
        paint.setColor(0xFFFFFFFF);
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
        float r = size * 0.17f;            // 球的半径，两球相切时总跨度 4r

        long elapsed = SystemClock.uptimeMillis() - startTime;
        long cycles = elapsed / CYCLE;
        int phase = (int) (elapsed % CYCLE);
        float p = 0f;                       // 0 = 还没动，1 = 完全交换位置
        if (phase > WAIT) {
            float t = (phase - WAIT) / (float) MOVE;
            p = (1f - (float) Math.cos(Math.PI * t)) / 2f;   // 缓入缓出
        }
        boolean ltr = cycles % 2 == 0;      // 每个周期换一次方向，看起来不会断
        float move = 2f * r * p;            // 每个球的位移量
        float ax = ltr ? cx - r + move : cx + r - move;
        float bx = ltr ? cx + r - move : cx - r + move;
        // 移动时压扁到 0.5 再复原
        float squash = 1f - 0.5f * (float) Math.sin(Math.PI * p);

        drawBall(canvas, ax, cy, r, squash);
        drawBall(canvas, bx, cy, r, squash);
    }

    private void drawBall(Canvas canvas, float x, float cy, float r, float squash) {
        canvas.save();
        canvas.scale(squash, 1f, x, cy);
        canvas.drawCircle(x, cy, r, paint);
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
