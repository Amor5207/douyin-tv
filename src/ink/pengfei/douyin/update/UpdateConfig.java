package ink.pengfei.douyin.update;

import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;

/**
 * 检查更新的唯一配置点。应用 ID 取自运行时包名，版本号取自安装包自身。
 */
final class UpdateConfig {
    private UpdateConfig() {}

    /**
     * 更新登记服务（走边缘加速）。
     * 已置空：作者自建的 update.pengfei.ink 不再访问，应用只与 douyin.com 通信。
     * 代码链路保留，需要恢复自动更新时把原地址 "https://update.pengfei.ink" 填回来即可。
     */
    static volatile String BASE = "";

    /** 更新服务是否启用；地址为空即停用，所有检查/下载入口直接短路。 */
    static boolean enabled() {
        String b = BASE;
        return b != null && !b.isEmpty();
    }

    /** 渠道由安装包清单的 douyin.update.channel 决定（stable / test），默认正式版。 */
    static String channel(Context c) {
        try {
            ApplicationInfo ai = c.getPackageManager().getApplicationInfo(c.getPackageName(), PackageManager.GET_META_DATA);
            String v = ai.metaData == null ? null : ai.metaData.getString("douyin.update.channel");
            if (v != null && v.matches("[a-z][a-z0-9_-]{0,19}")) return v;
        } catch (Throwable ignored) {}
        return "stable";
    }

    /** 自动检查的最短间隔（测试渠道 1 分钟，方便反复验证更新流程）。 */
    static long checkInterval(Context c) {
        return "test".equals(channel(c)) ? 60_000L : CHECK_INTERVAL_MS;
    }

    static final long CHECK_INTERVAL_MS = 10 * 60_000L;
    static final int CONNECT_TIMEOUT_MS = 4_000, READ_TIMEOUT_MS = 6_000;
}
