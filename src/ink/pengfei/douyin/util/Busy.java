package ink.pengfei.douyin.util;

/**
 * 起播让路闸：视频刚开始播的那两三秒是老电视最吃紧的时刻（解码器 + 音频输出 + 首帧渲染都在抢 CPU，
 * 磁盘还在被预载写）。这段时间让封面下载解码、后续视频预载先等一等，避免声音开头卡一下。
 */
public final class Busy {
    /** 让路最多等这么久，超时照常执行，免得图片永远不出现。 */
    private static final long MAX_HOLD_MS = 900L;
    private static volatile long sUntil = 0L;

    private Busy() {}

    /** 声明接下来 ms 毫秒内是敏感期，非关键任务让行。 */
    public static void defer(long ms) {
        long target = System.currentTimeMillis() + ms;
        if (target > sUntil) sUntil = target;
    }

    public static boolean busy() {
        return System.currentTimeMillis() < sUntil;
    }

    /** 让路（带超时）：敏感期过去或等够上限就继续。 */
    public static void yield() {
        long deadline = System.currentTimeMillis() + MAX_HOLD_MS;
        while (busy()) {
            long left = deadline - System.currentTimeMillis();
            if (left <= 0) return;
            try {
                Thread.sleep(Math.min(50L, left));
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            }
        }
    }
}
