package com.android.douyin.tv.ui.widget;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.widget.FrameLayout;

import com.android.douyin.tv.ui.Ui;

/**
 * 圆角/圆形裁切容器：子视图（封面图、头像、渐变、角标）全部裁成圆角或正圆。
 * 统一用 clipPath 实现（API 19 可用的老接口），并绘制严格同心的聚焦环。
 */
public class RoundFrame extends FrameLayout {
    private final float fixedRadius;
    private final boolean circle;
    private final Path clip = new Path();
    private final Path ring = new Path();
    private final RectF rect = new RectF();
    private final RectF ringRect = new RectF();
    private final RectF ringHole = new RectF();
    private final Paint ringPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    /** 填充色：必须画在裁切之后，否则方角会露在圆角外面（4.4 上尤其明显）。 */
    private int fillColor;
    private boolean ringOn;
    private float ringWidth;

    public RoundFrame(Context c, float radiusDp) {
        super(c);
        this.circle = radiusDp < 0;
        this.fixedRadius = circle ? 0f : Ui.dp(c, radiusDp);
    }

    /**
     * 背景色不能在 View 自带的 background 上画：那一层在 dispatchDraw 之前绘制，不受圆角裁剪，
     * 圆角外面会露出直角色块，看起来就像头像/封面还是方的。
     */
    @Override public void setBackgroundColor(int color) {
        fillColor = color;
        super.setBackgroundColor(0);
        invalidate();
    }

    public static RoundFrame circle(Context c) {
        return new RoundFrame(c, -1f);
    }

    /** 聚焦环：与圆角裁切严格同心（外轮廓 - 内轮廓），不会出现四角对不齐。 */
    public void setRing(boolean on, int color, float widthDp) {
        ringOn = on;
        ringPaint.setColor(color);
        ringWidth = Ui.dp(getContext(), widthDp);
        invalidate();
    }

    private float radiusFor(int w, int h) {
        return circle ? Math.min(w, h) / 2f : fixedRadius;
    }

    @Override protected void dispatchDraw(Canvas canvas) {
        int save = canvas.save();
        float r = radiusFor(getWidth(), getHeight());
        clip.reset();
        rect.set(0, 0, getWidth(), getHeight());
        clip.addRoundRect(rect, r, r, Path.Direction.CW);
        try {
            canvas.clipPath(clip);
        } catch (Throwable ignored) {
        }
        if ((fillColor >>> 24) != 0) {
            fillPaint.setColor(fillColor);
            canvas.drawPath(clip, fillPaint);
        }
        super.dispatchDraw(canvas);
        drawRing(canvas);
        canvas.restoreToCount(save);
    }

    private void drawRing(Canvas canvas) {
        if (!ringOn || ringWidth <= 0) return;
        float w = getWidth(), h = getHeight(), s = ringWidth;
        float r = radiusFor(getWidth(), getHeight());
        ring.reset();
        ring.setFillType(Path.FillType.EVEN_ODD);
        ringRect.set(0, 0, w, h);
        ring.addRoundRect(ringRect, r, r, Path.Direction.CW);
        ringHole.set(s, s, w - s, h - s);
        float inner = Math.max(0, r - s);
        ring.addRoundRect(ringHole, inner, inner, Path.Direction.CW);
        canvas.drawPath(ring, ringPaint);
    }
}
