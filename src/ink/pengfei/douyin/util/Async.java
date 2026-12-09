package ink.pengfei.douyin.util;

import android.os.Handler;
import android.os.Looper;

import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

public final class Async {
    public interface Fn<T> { T run() throws Exception; }
    public interface Cb<T> { void done(T value, Exception error); }

    private static final AtomicInteger FG_SEQ = new AtomicInteger();
    private static final AtomicInteger BG_SEQ = new AtomicInteger();

    /** 前景高优交互线程池：承载推荐流加载、搜索、详情换源、点赞等用户直接感知的请求。 */
    private static final ThreadPoolExecutor POOL = createForegroundPool();
    /** 低优后台线程池：承载观看历史上报、评论弹幕拉取、后台静默同步等，满载自动丢弃最旧任务，绝不阻塞前景操作。 */
    private static final ThreadPoolExecutor BG_POOL = createBackgroundPool();
    /** 登录/扫码走独立线程池：首页播放任务把公共池占满时也不能挡住登录。 */
    private static final ExecutorService LOGIN_POOL = Executors.newCachedThreadPool(r -> {
        Thread t = new Thread(r, "login-io");
        t.setDaemon(true);
        t.setPriority(Thread.NORM_PRIORITY);
        return t;
    });
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private static ThreadPoolExecutor createForegroundPool() {
        ThreadPoolExecutor tp = new ThreadPoolExecutor(
                8, 8, 30L, TimeUnit.SECONDS,
                new LinkedBlockingQueue<>(),
                r -> {
                    Thread t = new Thread(r, "dytv-io-" + FG_SEQ.incrementAndGet());
                    t.setDaemon(true);
                    t.setPriority(Thread.NORM_PRIORITY);
                    return t;
                });
        tp.allowCoreThreadTimeOut(true);
        return tp;
    }

    private static ThreadPoolExecutor createBackgroundPool() {
        ThreadPoolExecutor tp = new ThreadPoolExecutor(
                2, 2, 30L, TimeUnit.SECONDS,
                new ArrayBlockingQueue<>(20),
                r -> {
                    Thread t = new Thread(r, "dytv-bg-" + BG_SEQ.incrementAndGet());
                    t.setDaemon(true);
                    t.setPriority(Thread.MIN_PRIORITY);
                    return t;
                },
                new ThreadPoolExecutor.DiscardOldestPolicy());
        tp.allowCoreThreadTimeOut(true);
        return tp;
    }

    private Async() {}

    public static <T> void run(final Fn<T> fn, final Cb<T> cb) {
        submit(POOL, fn, cb);
    }

    public static <T> void runBg(final Fn<T> fn, final Cb<T> cb) {
        submit(BG_POOL, fn, cb);
    }

    public static <T> void runLogin(final Fn<T> fn, final Cb<T> cb) {
        submit(LOGIN_POOL, fn, cb);
    }

    private static <T> void submit(final ExecutorService pool, final Fn<T> fn, final Cb<T> cb) {
        pool.execute(new Runnable() {
            @Override public void run() {
                T value = null;
                Exception err = null;
                try {
                    value = fn.run();
                } catch (Exception e) {
                    err = e;
                } catch (Throwable t) {
                    err = new RuntimeException(t);
                }
                final T v = value;
                final Exception e = err;
                if (cb != null) {
                    MAIN.post(new Runnable() {
                        @Override public void run() {
                            cb.done(v, e);
                        }
                    });
                }
            }
        });
    }

    public static void ui(Runnable r) {
        MAIN.post(r);
    }

    public static void uiDelayed(Runnable r, long delayMs) {
        MAIN.postDelayed(r, delayMs);
    }

    public static void sleep(long ms) {
        try { Thread.sleep(ms); } catch (InterruptedException ignored) {}
    }
}
