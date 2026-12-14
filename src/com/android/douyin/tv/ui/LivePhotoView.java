package com.android.douyin.tv.ui;

import android.content.Context;
import android.graphics.SurfaceTexture;
import android.media.MediaPlayer;
import android.view.Gravity;
import android.view.Surface;
import android.view.TextureView;
import android.widget.FrameLayout;

import com.android.douyin.tv.util.Diag;

/**
 * 图文里的「动图」（实况图）：抖音把实况图存成一小段短视频挂在图片下面，
 * 官方是进到那张就自动循环播放，这里照做同一套，静音与否按作品本身的音轨来。
 *
 * 两个要点：
 * 1) 图层用「可见但全透明」而不是 GONE —— TextureView 不参与布局就不会创建 SurfaceTexture，
 *    setSurface 会失败，动图永远起不来（这是 tv120 那张图为静止的真实原因）；
 * 2) 只在当前这张确实是动图时才建解码器，切图、暂停、离开立刻释放，
 *    静态图文仍然是零开销，也不会和点播那套播放器抢状态。
 */
final class LivePhotoView extends TextureView implements TextureView.SurfaceTextureListener {
    private Surface surface;
    private MediaPlayer mp;
    /** 期望播放的地址（stop 时清空）。 */
    private String pending = "";
    /** 当前解码器绑定的地址。 */
    private String bound = "";
    private int videoW, videoH;
    /** 画面可用的左区宽度（右侧面板展开时画面让位）：>0 表示贴着左侧区内居中。 */
    private int clipWidth = -1;

    LivePhotoView(Context c) {
        super(c);
        setOpaque(true);
        setAlpha(0f);
        setSurfaceTextureListener(this);
    }

    /** 播这张动图。传空等于 stop()。 */
    void play(String incoming) {
        final String u = incoming == null ? "" : incoming;
        pending = u;
        if (u.isEmpty()) {
            stop();
            return;
        }
        if (u.equals(bound) && mp != null) {
            // 同一个地址：只是在暂停/继续，不用重建解码器
            try {
                if (!mp.isPlaying()) mp.start();
            } catch (Exception ignored) {}
            setAlpha(1f);
            return;
        }
        releasePlayer();
        if (!isAvailable()) {
            Diag.i("image", "live wait surface");
            return;          // 纹理还没就绪，onSurfaceTextureAvailable 里会补上
        }
        start(u);
    }

    /** 停下并释放解码器；静态首帧本来就在下面垫着，不会黑。 */
    void stop() {
        pending = "";
        releasePlayer();
        setAlpha(0f);
    }

    private void start(String u) {
        MediaPlayer p = new MediaPlayer();
        try {
            Surface s = new Surface(getSurfaceTexture());
            surface = s;
            p.setSurface(s);
            p.setLooping(true);
            p.setOnVideoSizeChangedListener((m, w, h) -> {
                videoW = w;
                videoH = h;
                applyAspect();
            });
            p.setOnPreparedListener(m -> {
                if (mp != m || pending.isEmpty()) return;
                Diag.i("image", "live prepared " + m.getVideoWidth() + "x" + m.getVideoHeight()
                        + " host=" + Diag.host(u));
                setAlpha(1f);
                applyAspect();
                post(this::applyAspect);       // 刚变可见时还是旧尺寸，布局后量一次
                try {
                    m.start();
                } catch (Exception e) {
                    Diag.i("image", "live start fail " + e.getClass().getSimpleName());
                }
            });
            p.setOnErrorListener((m, what, extra) -> {
                Diag.i("image", "live error " + what + "/" + extra + " host=" + Diag.host(u));
                if (mp == m) stop();
                return true;
            });
            p.setDataSource(u);
            mp = p;
            bound = u;
            p.prepareAsync();
        } catch (Throwable t) {
            Diag.i("image", "live open fail " + t.getClass().getSimpleName() + " host=" + Diag.host(u));
            try {
                p.release();
            } catch (Exception ignored) {}
            stop();
        }
    }

    private void releasePlayer() {
        bound = "";
        MediaPlayer p = mp;
        mp = null;
        if (p != null) {
            try {
                p.stop();
            } catch (Exception ignored) {}
            try {
                p.release();
            } catch (Exception ignored) {}
        }
        if (surface != null) {
            try {
                surface.release();
            } catch (Exception ignored) {}
            surface = null;
        }
        videoW = videoH = 0;
    }

    /** 和静态图一样等比缩到容器内居中，不留拉伸。clipWidth>0 时缩到左侧那块画面区里。 */
    private void applyAspect() {
        if (videoW <= 0 || videoH <= 0) return;
        int pw = getParent() instanceof android.view.View
                ? ((android.view.View) getParent()).getWidth() : getWidth();
        int ph = getParent() instanceof android.view.View
                ? ((android.view.View) getParent()).getHeight() : getHeight();
        if (pw <= 0 || ph <= 0) return;
        int areaW = clipWidth > 0 ? Math.min(clipWidth, pw) : pw;
        float scale = Math.min(areaW / (float) videoW, ph / (float) videoH);
        int w = Math.max(1, Math.round(videoW * scale));
        int h = Math.max(1, Math.round(videoH * scale));
        android.view.ViewGroup.LayoutParams raw = getLayoutParams();
        if (!(raw instanceof FrameLayout.LayoutParams)) return;
        FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) raw;
        int left = clipWidth > 0 ? Math.max(0, (areaW - w) / 2) : 0;
        int gravity = clipWidth > 0 ? (Gravity.LEFT | Gravity.CENTER_VERTICAL) : Gravity.CENTER;
        if (lp.width == w && lp.height == h && lp.gravity == gravity && lp.leftMargin == left) return;
        lp.width = w;
        lp.height = h;
        lp.gravity = gravity;
        lp.leftMargin = left;
        setLayoutParams(lp);
    }

    /** 右侧面板开合时由 VideoPage 通知画面可用宽度（-1 或 0 表示整屏）。 */
    void setClipWidth(int w) {
        int v = w > 0 ? w : -1;
        if (clipWidth == v) return;
        clipWidth = v;
        applyAspect();
    }

    // ------------------------------------------------------------ 纹理生命周期

    @Override
    public void onSurfaceTextureAvailable(SurfaceTexture st, int w, int h) {
        Diag.i("image", "live surface ready " + w + "x" + h + " want=" + !pending.isEmpty());
        if (!pending.isEmpty() && mp == null) start(pending);
    }

    @Override
    public void onSurfaceTextureSizeChanged(SurfaceTexture st, int w, int h) {
        applyAspect();
    }

    @Override
    public boolean onSurfaceTextureDestroyed(SurfaceTexture st) {
        releasePlayer();
        return true;
    }

    @Override
    public void onSurfaceTextureUpdated(SurfaceTexture st) {
    }
}
