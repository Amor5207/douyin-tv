package ink.pengfei.douyin.ui;

import android.content.Context;
import android.graphics.SurfaceTexture;
import android.media.MediaPlayer;
import android.view.Gravity;
import android.view.Surface;
import android.view.TextureView;
import android.widget.FrameLayout;

import ink.pengfei.douyin.util.Diag;

/**
 * 图文里的「动图」（抖音把实况图存成一小段短视频挂在图片下面）：
 * 盖在静态首帧之上，用系统解码器静音循环播放，比例按 FIT 居中，和静态图的呈现一致。
 *
 * 只在当前这张确实是动图时才建解码器；切图、暂停、翻页、离开都立刻释放，
 * 所以静态图文仍然是零开销，也不会和点播那套播放器抢状态。
 */
final class LivePhotoView extends TextureView implements TextureView.SurfaceTextureListener {
    private Surface surface;
    private MediaPlayer mp;
    private String url = "";        // 正在播的地址
    private int videoW, videoH;
    private boolean wantPlay;

    LivePhotoView(Context c) {
        super(c);
        setOpaque(true);
        setVisibility(GONE);
        setSurfaceTextureListener(this);
    }

    /** 播这张动图。传空或不支持时等于 stop()。 */
    void play(String incoming) {
        final String u = incoming == null ? "" : incoming;
        wantPlay = !u.isEmpty();
        if (!wantPlay) {
            stop();
            return;
        }
        if (u.equals(url) && mp != null) {
            setVisibility(VISIBLE);
            try {
                if (!mp.isPlaying()) mp.start();
            } catch (Exception ignored) {}
            return;
        }
        release();
        url = u;
        if (!isAvailable()) return;      // 纹理还没就绪，等 onSurfaceTextureAvailable 再来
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
                if (mp != m || !wantPlay) return;
                Diag.i("image", "live prepared host=" + Diag.host(u));
                applyAspect();
                setVisibility(VISIBLE);
                try {
                    m.start();
                } catch (Exception e) {
                    Diag.i("image", "live start fail " + e.getClass().getSimpleName());
                }
            });
            p.setOnErrorListener((m, what, extra) -> {
                Diag.i("image", "live error " + what + "/" + extra);
                if (mp == m) stop();
                return true;
            });
            p.setDataSource(u);
            mp = p;
            p.prepareAsync();
        } catch (Throwable t) {
            Diag.i("image", "live open fail " + t.getClass().getSimpleName());
            try {
                p.release();
            } catch (Exception ignored) {}
            stop();
        }
    }

    /** 停下并释放解码器（保留最后一张画面就不留了，静态首帧本来就在下面垫着）。 */
    void stop() {
        wantPlay = false;
        release();
        setVisibility(GONE);
    }

    private void release() {
        url = "";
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

    /** 保持和静态图一样的比例：等比缩到容器内居中，不留拉伸。 */
    private void applyAspect() {
        if (videoW <= 0 || videoH <= 0) return;
        int cw = getWidth();
        int ch = getHeight();
        if (cw <= 0 || ch <= 0) return;
        float scale = Math.min(cw / (float) videoW, ch / (float) videoH);
        int w = Math.max(1, Math.round(videoW * scale));
        int h = Math.max(1, Math.round(videoH * scale));
        android.view.ViewGroup.LayoutParams raw = getLayoutParams();
        if (!(raw instanceof FrameLayout.LayoutParams)) return;
        FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) raw;
        if (lp.width == w && lp.height == h) return;
        lp.width = w;
        lp.height = h;
        lp.gravity = Gravity.CENTER;
        setLayoutParams(lp);
    }

    // ------------------------------------------------------------ 纹理生命周期

    @Override
    public void onSurfaceTextureAvailable(SurfaceTexture st, int w, int h) {
        if (wantPlay && mp == null && !url.isEmpty()) {
            String again = url;
            url = "";
            play(again);
        }
    }

    @Override
    public void onSurfaceTextureSizeChanged(SurfaceTexture st, int w, int h) {
        applyAspect();
    }

    @Override
    public boolean onSurfaceTextureDestroyed(SurfaceTexture st) {
        release();
        return true;
    }

    @Override
    public void onSurfaceTextureUpdated(SurfaceTexture st) {
    }
}
