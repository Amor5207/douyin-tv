package ink.pengfei.douyin.util;

import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 播放地址预探测：并行用真实请求头请求每个候选的前 2 字节。
 *
 * 抖音同一视频会给出多条播放地址，其中一部分域名在电视上稳定 403。
 * 逐个交给 ExoPlayer 试会每条白白等 1 秒左右；这里先并行判定可达性，
 * 把可达地址排到前面，首页、我的、历史等入口都用同一套顺序，避免
 * 「改了这个入口快、那个入口又慢」。
 */
public final class PlayProbe {
    private static final ExecutorService POOL = Executors.newFixedThreadPool(6, r -> {
        Thread t = new Thread(r, "dytv-probe");
        t.setDaemon(true);
        t.setPriority(Thread.MIN_PRIORITY);
        return t;
    });

    public interface Callback {
        /** good 为可达地址（按完成先后），可能为空；无论结果如何都会回调一次。 */
        void onProbed(List<String> good);
    }

    private PlayProbe() {}

    public static void probe(final List<String> urls, final String cookie, final long timeoutMs,
                             final Callback callback) {
        if (urls == null || urls.isEmpty()) {
            callback.onProbed(Collections.<String>emptyList());
            return;
        }
        final List<String> snapshot = new ArrayList<>(urls);
        final Set<String> good = Collections.synchronizedSet(new LinkedHashSet<String>());
        final CountDownLatch done = new CountDownLatch(snapshot.size());
        final AtomicBoolean finished = new AtomicBoolean();
        final AtomicInteger completed = new AtomicInteger();

        for (int i = 0; i < snapshot.size(); i++) {
            final int index = i;
            final String url = snapshot.get(i);
            POOL.execute(() -> {
                boolean ok = reachable(url, cookie);
                if (ok) good.add(url);
                completed.incrementAndGet();
                done.countDown();
                // 首个地址有结论就立即回调：可用则无需再等，不可用则已有更好选择。
                if (index == 0) finish(good, finished, callback);
            });
        }
        // 兜底：超时或全部完成时回调，避免慢域名拖住起播。
        POOL.execute(() -> {
            try {
                done.await(timeoutMs, TimeUnit.MILLISECONDS);
            } catch (InterruptedException ignored) {
            }
            finish(good, finished, callback);
        });
    }

    private static void finish(Set<String> good, AtomicBoolean finished, Callback callback) {
        if (!finished.compareAndSet(false, true)) return;
        synchronized (good) {
            callback.onProbed(new ArrayList<>(good));
        }
    }

    /** 把可达地址按原顺序排到前面，其余保持原顺序。 */
    public static List<String> reorder(List<String> urls, List<String> good) {
        if (urls == null || urls.isEmpty() || good == null || good.isEmpty()) return urls;
        List<String> out = new ArrayList<>(urls.size());
        for (String u : urls) if (good.contains(u)) out.add(u);
        for (String u : urls) if (!good.contains(u)) out.add(u);
        return out;
    }

    private static boolean reachable(String url, String cookie) {
        HttpURLConnection c = null;
        InputStream in = null;
        try {
            c = (HttpURLConnection) new URL(url).openConnection();
            c.setConnectTimeout(1600);
            c.setReadTimeout(1600);
            c.setInstanceFollowRedirects(true);
            c.setRequestMethod("GET");
            c.setRequestProperty("User-Agent", ink.pengfei.douyin.net.Http.UA);
            c.setRequestProperty("Referer", "https://www.douyin.com/");
            c.setRequestProperty("Origin", "https://www.douyin.com");
            c.setRequestProperty("Accept", "*/*");
            c.setRequestProperty("Range", "bytes=0-1");
            if (cookie != null && !cookie.isEmpty()) c.setRequestProperty("Cookie", cookie);
            int code = c.getResponseCode();
            if (code == 200 || code == 206) {
                in = c.getInputStream();
                byte[] buf = new byte[2];
                return in.read(buf) >= 0;
            }
            return false;
        } catch (Throwable ignored) {
            return false;
        } finally {
            if (in != null) { try { in.close(); } catch (Throwable ignored) {} }
            if (c != null) c.disconnect();
        }
    }
}
