package com.android.douyin.tv.util;

import android.content.Context;
import android.os.Build;

import java.io.File;
import java.io.FileWriter;
import java.io.PrintWriter;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * 轻量诊断日志：写入应用外部文件目录，供用户通过 ADB 导出。
 * 只记录播放器状态、host、错误码等排障信息，不记录 URL 参数、Cookie 或令牌。
 */
public final class Diag {
    private static final Object LOCK = new Object();
    private static final long MAX_BYTES = 1024L * 1024L;
    private static final SimpleDateFormat TIME =
            new SimpleDateFormat("MM-dd HH:mm:ss.SSS", Locale.US);

    /**
     * 日志落盘改到独立低优先级线程：原来每条日志都在调用线程里 open/write/close 一次文件，
     * 而 onRenderedFirstFrame / onVideoSizeChanged / onDroppedVideoFrames 都跑在 ExoPlayer 的
     * 播放线程上，老电视的 eMMC 一次写入就是 10ms 量级，正好落在起播那几帧上 → 掉帧。
     */
    private static final java.util.concurrent.LinkedBlockingQueue<String> QUEUE =
            new java.util.concurrent.LinkedBlockingQueue<>(2048);
    private static volatile boolean writerStarted;

    private static File file;

    private Diag() {}

    public static void init(Context c) {
        synchronized (LOCK) {
            if (file != null) return;
            try {
                File dir = c.getExternalFilesDir("logs");
                if (dir == null) dir = new File(c.getFilesDir(), "logs");
                if (!dir.exists()) dir.mkdirs();
                file = new File(dir, "dytv.log");
                rotateIfNeeded();
            } catch (Throwable ignored) {
            }
        }
        String version = "";
        try {
            version = c.getPackageManager().getPackageInfo(c.getPackageName(), 0).versionName;
        } catch (Throwable ignored) {
        }
        i("app", "start version=" + version + " sdk=" + Build.VERSION.SDK_INT
                + " brand=" + Build.BRAND + " model=" + Build.MODEL);
        String abi = Build.CPU_ABI == null ? "?" : Build.CPU_ABI;
        i("app", "abi=" + abi + " heap=" + (Runtime.getRuntime().maxMemory() / 1024L / 1024L) + "MB"
                + " preload=" + safePreload(c));
    }

    private static String safePreload(Context c) {
        try {
            return String.valueOf(c.getSharedPreferences("data", Context.MODE_PRIVATE)
                    .getBoolean("preload", true));
        } catch (Throwable t) {
            return "?";
        }
    }

    public static String path() {
        synchronized (LOCK) {
            return file == null ? "" : file.getAbsolutePath();
        }
    }

    public static String host(String url) {
        if (url == null || url.isEmpty()) return "?";
        try {
            String h = android.net.Uri.parse(url).getHost();
            return h == null || h.isEmpty() ? "?" : h;
        } catch (Throwable t) {
            return "?";
        }
    }

    public static void i(String tag, String msg) {
        write("I", tag, msg, null);
    }

    public static void w(String tag, String msg) {
        write("W", tag, msg, null);
    }

    public static void e(String tag, String msg) {
        write("E", tag, msg, null);
    }

    public static void e(String tag, String msg, Throwable error) {
        write("E", tag, msg, error);
    }

    private static void write(String level, String tag, String msg, Throwable error) {
        String line = TIME.format(new Date()) + " " + level + "/" + tag + ": " + msg;
        if (error != null) {
            java.io.StringWriter sw = new java.io.StringWriter();
            error.printStackTrace(new PrintWriter(sw));
            line = line + "\n" + sw.toString();
        }
        ensureWriter();
        // 队列满（比如磁盘卡死）就直接丢掉文件那一份，绝不阻塞播放线程。
        QUEUE.offer(line);
        String logTag = tag.startsWith("dytv-") ? tag : "dytv-" + tag;
        try {
            if (error == null) {
                if ("W".equals(level)) android.util.Log.w(logTag, msg);
                else if ("E".equals(level)) android.util.Log.e(logTag, msg);
                else android.util.Log.i(logTag, msg);
            } else {
                android.util.Log.e(logTag, msg, error);
            }
        } catch (Throwable ignored) {
        }
    }

    private static void ensureWriter() {
        if (writerStarted) return;
        synchronized (LOCK) {
            if (writerStarted) return;
            writerStarted = true;
            Thread t = new Thread(new Runnable() {
                @Override public void run() {
                    while (true) {
                        String line;
                        try {
                            line = QUEUE.take();
                        } catch (InterruptedException e) {
                            return;
                        }
                        appendToFile(line);
                    }
                }
            }, "dytv-diag");
            t.setDaemon(true);
            t.setPriority(Thread.MIN_PRIORITY);
            t.start();
        }
    }

    private static void appendToFile(String line) {
        synchronized (LOCK) {
            if (file == null) return;
            try {
                rotateIfNeeded();
                try (FileWriter fw = new FileWriter(file, true);
                     PrintWriter pw = new PrintWriter(fw)) {
                    pw.println(line);
                }
            } catch (Throwable ignored) {
            }
        }
    }

    private static void rotateIfNeeded() {
        if (file == null || file.length() <= MAX_BYTES) return;
        try {
            File old = new File(file.getParentFile(), "dytv.log.1");
            if (old.exists()) old.delete();
            file.renameTo(old);
        } catch (Throwable ignored) {
        }
    }
}
