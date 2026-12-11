package ink.pengfei.douyin.util;

import java.util.HashMap;
import java.util.Map;

import ink.pengfei.douyin.model.UserProfile;
import ink.pengfei.douyin.net.DouyinApi;

/**
 * 作者资料 + 首屏作品的共用缓存。
 * 创作者侧栏和作者主页要的是同一组接口（profile + postPage 第一页），
 * 两处共用一份内存和一个 TTL，既不重复请求，也不各存一份。
 *
 * 只留最近 6 个作者、3 分钟：首屏 20 条作品带着播放地址，体积不小，
 * 再多就是拿内存换那几秒，不划算。
 */
public final class ProfileCache {
    public static final class Entry {
        public final UserProfile profile;
        public final DouyinApi.AwemePage page;
        public final long at;

        Entry(UserProfile profile, DouyinApi.AwemePage page) {
            this.profile = profile;
            this.page = page;
            this.at = System.currentTimeMillis();
        }
    }

    private static final int MAX_ENTRIES = 6;
    private static final long TTL_MS = 180000L;
    private static final Map<String, Entry> CACHE = new HashMap<>();

    private ProfileCache() {}

    public static synchronized Entry get(String secUid) {
        if (secUid == null || secUid.isEmpty()) return null;
        Entry e = CACHE.get(secUid);
        if (e == null) return null;
        if (System.currentTimeMillis() - e.at > TTL_MS) {
            CACHE.remove(secUid);
            return null;
        }
        return e;
    }

    public static synchronized void put(String secUid, UserProfile profile, DouyinApi.AwemePage page) {
        if (secUid == null || secUid.isEmpty() || (profile == null && page == null)) return;
        if (!CACHE.containsKey(secUid) && CACHE.size() >= MAX_ENTRIES) {
            String oldest = null;
            long oldestAt = Long.MAX_VALUE;
            for (Map.Entry<String, Entry> en : CACHE.entrySet()) {
                if (en.getValue().at < oldestAt) {
                    oldestAt = en.getValue().at;
                    oldest = en.getKey();
                }
            }
            if (oldest != null) CACHE.remove(oldest);
        }
        CACHE.put(secUid, new Entry(profile, page));
    }

    public static synchronized void clear() {
        CACHE.clear();
    }
}
