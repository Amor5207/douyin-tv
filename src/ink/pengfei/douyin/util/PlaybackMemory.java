package ink.pengfei.douyin.util;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 本次运行 App 期间（进程内存级）的视频播放进度记忆。
 * 仅保存在内存中，不落盘，应用进程退出后自动清空。
 */
public final class PlaybackMemory {
    private static final int MAX_ENTRIES = 500;
    /** 播放不足 1 秒时不记录进度，避免刚切入即滑走留下无意义的微弱偏移。 */
    private static final long MIN_SAVE_MS = 1000L;
    /** 距离视频结尾不足 1.5 秒视为已看完，清除记忆以便下次退回时重头播放。 */
    private static final long END_THRESHOLD_MS = 1500L;

    private static final Map<String, Long> POSITIONS = new LinkedHashMap<String, Long>(128, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, Long> eldest) {
            return size() > MAX_ENTRIES;
        }
    };

    private PlaybackMemory() {}

    public static synchronized long get(String awemeId) {
        if (awemeId == null || awemeId.isEmpty()) return 0L;
        Long pos = POSITIONS.get(awemeId);
        return pos == null || pos <= 0L ? 0L : pos;
    }

    public static synchronized void save(String awemeId, long positionMs, long durationMs) {
        if (awemeId == null || awemeId.isEmpty()) return;
        if (positionMs < MIN_SAVE_MS) {
            POSITIONS.remove(awemeId);
            return;
        }
        if (durationMs > 0L) {
            long endMargin = durationMs <= 3000L ? Math.min(800L, durationMs / 3L) : END_THRESHOLD_MS;
            if (positionMs >= durationMs - endMargin) {
                POSITIONS.remove(awemeId);
                return;
            }
        }
        POSITIONS.put(awemeId, positionMs);
    }

    public static synchronized void clear(String awemeId) {
        if (awemeId == null || awemeId.isEmpty()) return;
        POSITIONS.remove(awemeId);
    }

    public static synchronized void clearAll() {
        POSITIONS.clear();
    }
}
