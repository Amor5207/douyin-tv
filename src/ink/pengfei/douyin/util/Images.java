package ink.pengfei.douyin.util;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.util.LruCache;
import android.widget.ImageView;

import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;

public final class Images {
    // 老设备 CPU 核少，线程开太多只会互相抢时间片；按核数取 2~3 个
    private static final int POOL_SIZE = Math.max(2, Math.min(3,
            Runtime.getRuntime().availableProcessors()));
    private static final java.util.concurrent.ExecutorService IMAGE_POOL =
            java.util.concurrent.Executors.newFixedThreadPool(POOL_SIZE, r -> {
                Thread t = new Thread(r, "dytv-img");
                t.setPriority(Thread.MIN_PRIORITY);
                t.setDaemon(true);
                return t;
            });
    private static final int MAX_IMAGE_BYTES = 6 * 1024 * 1024;
    private static final int CACHE_BYTES = (int) Math.min(16L * 1024 * 1024,
            Math.max(6L * 1024 * 1024, Runtime.getRuntime().maxMemory() / 12L));
    private static final LruCache<String, Bitmap> CACHE = new LruCache<String, Bitmap>(CACHE_BYTES) {
        @Override protected int sizeOf(String key, Bitmap value) {
            return value == null || value.isRecycled() ? 0 : value.getByteCount();
        }
    };
    /** 同一个 URL 正在加载时，后来的请求挂在这里等结果，避免重复下载和解码。 */
    private static final java.util.Map<String, java.util.List<Runnable>> PENDING =
            new java.util.concurrent.ConcurrentHashMap<>();
    /** 下载/解码失败过的 key，短时间内不再重复尝试。 */
    private static final java.util.Map<String, Long> FAILED =
            new java.util.concurrent.ConcurrentHashMap<>();
    private static final long FAIL_TTL_MS = 30_000L;
    /** 触摸版滚动时不做淡入动画：老 GPU 上省掉大量临时重绘。 */
    private static volatile boolean noFade = false;

    public static void setNoFade(boolean value) {
        noFade = value;
    }

    private Images() {}

    public static void clear() {
        CACHE.evictAll();
    }

    public static long usedBytes() {
        return CACHE.size();
    }

    public static int cacheCount() {
        return CACHE.snapshot().size();
    }

    public static void preload(final String url, final int widthPx) {
        if (url == null || url.isEmpty()) return;
        final String key = url + "#" + widthPx + "#0";
        if (CACHE.get(key) != null) return;
        if (recentlyFailed(key)) return;
        synchronized (PENDING) {
            if (PENDING.containsKey(key)) return;
            PENDING.put(key, new java.util.ArrayList<Runnable>(1));
        }
        IMAGE_POOL.execute(() -> {
            final Bitmap loaded = fetchAndDecode(url, key, widthPx, 0);
            if (loaded == null) markFailed(key);
            java.util.List<Runnable> pending;
            synchronized (PENDING) {
                pending = PENDING.remove(key);
            }
            if (pending != null) {
                for (Runnable r : pending) Async.ui(r);
            }
        });
    }

    public static void load(final String url, final ImageView view, final int widthPx, final int radiusPx) {
        if (url == null || url.isEmpty()) return;
        final String key = url + "#" + widthPx + "#" + radiusPx;
        final Bitmap cached = CACHE.get(key);
        view.setTag(key);
        view.animate().cancel();
        if (cached != null && !cached.isRecycled()) {
            view.setAlpha(1f);
            view.setImageBitmap(cached);
            return;
        }
        if (recentlyFailed(key)) {
            view.setImageDrawable(null);
            return;
        }
        view.setImageDrawable(null);
        // 加入同 key 的等待队列：只让第一个请求真正下载解码
        Runnable apply = () -> {
            final Bitmap loaded = CACHE.get(key);
            if (loaded != null && !loaded.isRecycled() && key.equals(view.getTag())) {
                view.animate().cancel();
                if (!noFade) {
                    view.setAlpha(0f);
                    view.setImageBitmap(loaded);
                    view.animate().alpha(1f).setDuration(160)
                            .setInterpolator(ink.pengfei.douyin.ui.Ui.ease()).start();
                } else {
                    view.setAlpha(1f);
                    view.setImageBitmap(loaded);
                }
            }
        };
        synchronized (PENDING) {
            java.util.List<Runnable> list = PENDING.get(key);
            if (list != null) {
                list.add(apply);
                return;
            }
            list = new java.util.ArrayList<>(2);
            list.add(apply);
            PENDING.put(key, list);
        }
        IMAGE_POOL.execute(() -> {
            final Bitmap loaded = fetchAndDecode(url, key, widthPx, radiusPx);
            java.util.List<Runnable> pending;
            synchronized (PENDING) {
                pending = PENDING.remove(key);
            }
            if (loaded == null) {
                markFailed(key);
                return;
            }
            // 等待队列里可能有多个 view，各自 setTag 校验后自己上屏
            if (pending != null) {
                for (Runnable r : pending) Async.ui(r);
            } else {
                Async.ui(apply);
            }
        });
    }

    private static boolean recentlyFailed(String key) {
        Long at = FAILED.get(key);
        if (at == null) return false;
        if (System.currentTimeMillis() - at < FAIL_TTL_MS) return true;
        FAILED.remove(key);
        return false;
    }

    private static void markFailed(String key) {
        if (FAILED.size() > 256) FAILED.clear();
        FAILED.put(key, System.currentTimeMillis());
    }

    private static Bitmap fetchAndDecode(String url, String key, int widthPx, int radiusPx) {
        Bitmap cached = CACHE.get(key);
        if (cached != null && !cached.isRecycled()) return cached;
        try {
            ink.pengfei.douyin.net.Http.Resp resp = ink.pengfei.douyin.net.Http.request(
                    "GET", url, ink.pengfei.douyin.net.Http.map("Referer", "https://www.douyin.com/"),
                    (byte[]) null, null, true, true);
            if (resp.status >= 400 || resp.bytes == null || resp.bytes.length == 0) return null;
            byte[] data = resp.bytes;
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            BitmapFactory.decodeByteArray(data, 0, data.length, bounds);
            int cap = widthPx > 420 ? Math.min(widthPx, 960) : 420;
            int targetWidth = widthPx > 0 ? Math.min(widthPx, cap) : 420;
            int sample = 1;
            if (bounds.outWidth > 0) {
                while (bounds.outWidth / (sample * 2) >= targetWidth) sample *= 2;
            }
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inSampleSize = sample;
            if (radiusPx == 0) {
                o.inPreferredConfig = Bitmap.Config.RGB_565;
            }
            Bitmap bmp = BitmapFactory.decodeByteArray(data, 0, data.length, o);
            if (bmp != null) {
                if (bmp.getWidth() > targetWidth) {
                    int h = Math.max(1, bmp.getHeight() * targetWidth / bmp.getWidth());
                    Bitmap scaled = Bitmap.createScaledBitmap(bmp, targetWidth, h, true);
                    if (scaled != bmp) bmp.recycle();
                    bmp = scaled;
                }
                if (radiusPx != 0) bmp = round(bmp, radiusPx);
                CACHE.put(key, bmp);
                return bmp;
            }
        } catch (OutOfMemoryError oom) {
            CACHE.trimToSize(CACHE.size() / 2);
        } catch (Throwable ignored) {
        }
        return null;
    }

    private static byte[] read(HttpURLConnection c) throws Exception {
        try (InputStream is = c.getInputStream()) {
            java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
            byte[] buf = new byte[16384];
            int n, total = 0;
            while ((n = is.read(buf)) > 0) {
                total += n;
                if (total > MAX_IMAGE_BYTES) return null;
                bos.write(buf, 0, n);
            }
            return bos.toByteArray();
        }
    }

    private static Bitmap round(Bitmap src, int radiusPx) {
        int w = src.getWidth(), h = src.getHeight();
        Bitmap out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(out);
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        paint.setShader(new android.graphics.BitmapShader(src, android.graphics.Shader.TileMode.CLAMP, android.graphics.Shader.TileMode.CLAMP));
        Path path = new Path();
        if (radiusPx < 0) {
            canvas.drawCircle(w / 2f, h / 2f, Math.min(w, h) / 2f, paint);
        } else {
            path.addRoundRect(new RectF(0, 0, w, h), radiusPx, radiusPx, Path.Direction.CW);
            canvas.drawPath(path, paint);
        }
        src.recycle();
        return out;
    }

    public static Bitmap qr(String text, int size) {
        try {
            java.util.Map<com.google.zxing.EncodeHintType, Object> hints = new java.util.HashMap<>();
            hints.put(com.google.zxing.EncodeHintType.MARGIN, 1);
            com.google.zxing.qrcode.QRCodeWriter writer = new com.google.zxing.qrcode.QRCodeWriter();
            com.google.zxing.common.BitMatrix matrix = writer.encode(
                    text, com.google.zxing.BarcodeFormat.QR_CODE, size, size, hints);
            Bitmap bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
            for (int y = 0; y < size; y++) {
                for (int x = 0; x < size; x++) {
                    bmp.setPixel(x, y, matrix.get(x, y) ? 0xFF000000 : 0xFFFFFFFF);
                }
            }
            return bmp;
        } catch (Exception e) {
            return null;
        }
    }
}
