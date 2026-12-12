package ink.pengfei.douyin.util;

import android.content.Context;
import android.content.SharedPreferences;

import ink.pengfei.douyin.model.Aweme;
import ink.pengfei.douyin.model.Friend;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

public final class Store {
    public static class ShareEntry {
        public String awemeId = "";
        public String title = "";
        public String fromId = "";
        public String fromName = "";
        public boolean outgoing;
        public long time;

        public JSONObject toJson() {
            JSONObject o = new JSONObject();
            try {
                o.put("id", awemeId);
                o.put("title", title);
                o.put("fromId", fromId);
                o.put("fromName", fromName);
                o.put("outgoing", outgoing);
                o.put("time", time);
            } catch (Exception ignored) {}
            return o;
        }

        public static ShareEntry from(JSONObject o) {
            ShareEntry e = new ShareEntry();
            e.awemeId = o.optString("id", "");
            e.title = o.optString("title", "");
            e.fromId = o.optString("fromId", "");
            e.fromName = o.optString("fromName", "");
            e.outgoing = o.optBoolean("outgoing", false);
            e.time = o.optLong("time");
            return e;
        }
    }

    private final SharedPreferences prefs;
    /** 最近观看的后台写线程：JSON 解析/序列化不进主线程。 */
    private static final java.util.concurrent.ExecutorService RECENT_EXEC =
            java.util.concurrent.Executors.newSingleThreadExecutor(r -> {
                Thread t = new Thread(r, "recent-writer");
                t.setDaemon(true);
                t.setPriority(Thread.MIN_PRIORITY);
                return t;
            });
    /** 已看过的 feed 集合常驻内存，避免每切一条视频都重新 split 上千个 id。 */
    private String seenCacheKey;
    private LinkedHashSet<String> seenCache;

    public Store(Context c) {
        prefs = c.getSharedPreferences("data", Context.MODE_PRIVATE);
    }

    public void addRecent(Aweme a) {
        if (a == null || a.id == null || a.id.isEmpty()) return;
        final JSONObject item;
        try {
            item = awemeJson(a);
        } catch (Exception e) {
            return;
        }
        if (item == null) return;
        final String id = a.id;
        // 解析旧列表 + 重新序列化 60 条都在后台做，切视频时不再占用主线程
        RECENT_EXEC.execute(() -> {
            try {
                JSONArray arr = recentJson();
                JSONArray out = new JSONArray();
                out.put(item);
                for (int i = 0; i < arr.length() && out.length() < 60; i++) {
                    JSONObject o = arr.optJSONObject(i);
                    if (o != null && !id.equals(o.optString("id"))) out.put(o);
                }
                prefs.edit().putString("recent", out.toString()).apply();
            } catch (Exception ignored) {
            }
        });
    }

    public List<Aweme> recent() {
        List<Aweme> out = new ArrayList<>();
        JSONArray arr = recentJson();
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o == null) continue;
            Aweme a = new Aweme();
            a.id = o.optString("id");
            a.desc = o.optString("desc");
            a.cover = o.optString("cover");
            a.originCover = o.optString("originCover");
            a.authorName = o.optString("author");
            a.authorUid = o.optString("authorUid", "");
            a.authorSecUid = o.optString("secUid");
            a.authorAvatar = o.optString("authorAvatar", "");
            a.videoWidth = o.optInt("videoWidth");
            a.videoHeight = o.optInt("videoHeight");
            a.durationMs = o.optLong("duration");
            a.videoUri = o.optString("uri");
            a.userDigged = o.optInt("userDigged");
            a.diggCount = o.optLong("diggCount");
            // 评论/转发数也要随作品一起存，否则从最近观看、喜欢列表点进去会显示 0
            a.commentCount = o.optLong("commentCount");
            a.shareCount = o.optLong("shareCount");
            JSONArray urls = o.optJSONArray("urls");
            if (urls != null) {
                for (int k = 0; k < urls.length(); k++) a.playUrls.add(urls.optString(k));
            }
            JSONArray imgs = o.optJSONArray("images");
            if (imgs != null) {
                for (int k = 0; k < imgs.length(); k++) {
                    String u = imgs.optString(k);
                    if (!u.isEmpty()) a.imageUrls.add(u);
                }
                a.images = !a.imageUrls.isEmpty();
                // 图文的背景音乐跟着作品一起存，最近观看里重开也还有声
                a.musicUrl = o.optString("musicUrl", "");
                a.musicTitle = o.optString("musicTitle", "");
            }
            if (!a.id.isEmpty()) out.add(a);
        }
        return out;
    }

    private JSONArray recentJson() {
        try {
            return new JSONArray(prefs.getString("recent", "[]"));
        } catch (Exception e) {
            return new JSONArray();
        }
    }

    public void clearRecent() {
        prefs.edit().remove("recent").apply();
    }

    private JSONObject awemeJson(Aweme a) throws Exception {
        JSONObject o = new JSONObject();
        o.put("id", a.id);
        o.put("desc", a.desc);
        o.put("cover", a.cover);
        o.put("originCover", a.originCover);
        o.put("author", a.authorName);
        o.put("authorUid", a.authorUid);
        o.put("secUid", a.authorSecUid);
        o.put("authorAvatar", a.authorAvatar);
        o.put("videoWidth", a.videoWidth);
        o.put("videoHeight", a.videoHeight);
        o.put("duration", a.durationMs);
        o.put("uri", a.videoUri);
        o.put("userDigged", a.userDigged);
        o.put("diggCount", a.diggCount);
        o.put("commentCount", a.commentCount);
        o.put("shareCount", a.shareCount);
        JSONArray urls = new JSONArray();
        for (int i = 0; i < Math.min(a.playUrls.size(), 3); i++) urls.put(a.playUrls.get(i));
        o.put("urls", urls);
        // 图文也要能从最近观看 / 收藏重新打开，最多存 9 张，别把 prefs 撑大
        if (a.images && !a.imageUrls.isEmpty()) {
            JSONArray imgs = new JSONArray();
            for (int i = 0; i < Math.min(a.imageUrls.size(), 9); i++) imgs.put(a.imageUrls.get(i));
            o.put("images", imgs);
            if (a.musicUrl != null && !a.musicUrl.isEmpty()) {
                o.put("musicUrl", a.musicUrl);
                o.put("musicTitle", a.musicTitle);
            }
        }
        return o;
    }

    public synchronized void addShare(ShareEntry e) {
        if (e == null || e.awemeId.isEmpty()) return;
        try {
            JSONArray arr = sharesJson();
            JSONArray out = new JSONArray();
            JSONObject jo = e.toJson();
            out.put(jo);
            for (int i = 0; i < arr.length() && out.length() < 80; i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o == null) continue;
                boolean same = e.awemeId.equals(o.optString("id"))
                        && e.fromId.equals(o.optString("fromId"))
                        && e.outgoing == o.optBoolean("outgoing", false);
                if (!same) out.put(o);
            }
            prefs.edit().putString("shares", out.toString()).apply();
        } catch (Exception ignored) {}
    }

    public List<ShareEntry> sharesFor(String friendId) {
        List<ShareEntry> out = new ArrayList<>();
        for (ShareEntry e : shares()) {
            if (friendId != null && !friendId.isEmpty() && friendId.equals(e.fromId)) out.add(e);
        }
        return out;
    }

    public List<ShareEntry> shares() {
        List<ShareEntry> out = new ArrayList<>();
        JSONArray arr = sharesJson();
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o != null) out.add(ShareEntry.from(o));
        }
        return out;
    }

    public synchronized void renameShare(String awemeId, String title) {
        try {
            JSONArray arr = sharesJson();
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o != null && awemeId.equals(o.optString("id"))) o.put("title", title);
            }
            prefs.edit().putString("shares", arr.toString()).apply();
        } catch (Exception ignored) {}
    }

    private JSONArray sharesJson() {
        try {
            return new JSONArray(prefs.getString("shares", "[]"));
        } catch (Exception e) {
            return new JSONArray();
        }
    }

    public String lastAccountName() {
        return prefs.getString("account", "");
    }

    public void setAccountName(String name) {
        prefs.edit().putString("account", name).apply();
    }

    public String lastAccountAvatar() {
        return prefs.getString("account_avatar", "");
    }

    public void setAccountAvatar(String url) {
        prefs.edit().putString("account_avatar", url == null ? "" : url).apply();
    }

    public List<Friend> friends() {
        List<Friend> out = new ArrayList<>();
        try {
            JSONArray arr = new JSONArray(prefs.getString("friends", "[]"));
            for (int i = 0; i < arr.length(); i++) {
                Friend f = Friend.from(arr.optJSONObject(i));
                if (f != null) out.add(f);
            }
        } catch (Exception ignored) {}
        java.util.Collections.sort(out, new java.util.Comparator<Friend>() {
            @Override public int compare(Friend a, Friend b) {
                return Long.compare(b.lastActive, a.lastActive);
            }
        });
        return out;
    }

    public Friend friend(String id) {
        for (Friend f : friends()) {
            if (f.id.equals(id) || (!f.secUid.isEmpty() && f.secUid.equals(id))) return f;
        }
        return null;
    }

    public synchronized Friend upsertFriend(Friend f) {
        if (f == null || (f.id.isEmpty() && f.name.isEmpty())) return null;
        if (f.id.isEmpty()) f.id = f.name;
        try {
            JSONArray arr = new JSONArray(prefs.getString("friends", "[]"));
            JSONArray out = new JSONArray();
            Friend existing = null;
            for (int i = 0; i < arr.length(); i++) {
                Friend old = Friend.from(arr.optJSONObject(i));
                if (old != null && (old.id.equals(f.id) || (!f.secUid.isEmpty() && old.secUid.equals(f.secUid)))) {
                    existing = old;
                } else if (old != null) {
                    out.put(old.toJson());
                }
            }
            if (existing != null) {
                if (f.name.isEmpty()) f.name = existing.name;
                if (f.avatar.isEmpty()) f.avatar = existing.avatar;
                if (f.secUid.isEmpty()) f.secUid = existing.secUid;
                f.lastActive = Math.max(f.lastActive, existing.lastActive);
            }
            out.put(f.toJson());
            prefs.edit().putString("friends", out.toString()).apply();
            return f;
        } catch (Exception e) {
            return f;
        }
    }

    public String quality() {
        // API19 老电视默认给 720P：1080P/4K 解码容易掉帧，"自动"还会挑最高档。
        String q = prefs.getString("quality", null);
        if (q == null) return "720p";
        // 老版本默认是 "auto"，第一次读到就顺手改成 720P；用户之后主动选"自动"不会被再覆盖。
        if ("auto".equals(q) && !prefs.getBoolean("quality_seeded", false)) {
            prefs.edit().putString("quality", "720p").putBoolean("quality_seeded", true).apply();
            return "720p";
        }
        return q;
    }

    public void setQuality(String q) {
        prefs.edit().putString("quality", q).apply();
    }

    public boolean preload() {
        return prefs.getBoolean("preload", true);
    }

    public void setPreload(boolean value) {
        prefs.edit().putBoolean("preload", value).apply();
    }

    /** 双播放器首帧预热。会额外占用一路硬解，默认关闭，仅确认设备支持多路硬解时开启。 */
    public boolean standbyPreload() {
        return prefs.getBoolean("standby_preload", false);
    }

    /** 视频卡片尺寸档位：0 最小 / 1 小 / 2 中 / 3 大 / 4 最大。 */
    /** 界面字号档位：0 小 / 1 标准 / 2 大 / 3 特大 / 4 超大；默认 2（比旧默认大一档）。 */
    public int textScaleIndex() {
        int v = prefs.getInt("text_scale", 2);
        return Math.max(0, Math.min(4, v));
    }

    public void setTextScaleIndex(int value) {
        prefs.edit().putInt("text_scale", Math.max(0, Math.min(4, value))).apply();
    }
    public int cardSize() {
        return prefs.getInt("card_size", 2);
    }

    public void setCardSize(int value) {
        prefs.edit().putInt("card_size", value).apply();
    }

    /**
     * 播放条（进度条）显示方式：0=跟随控制层显隐（默认），1=常驻，2=不显示（只有快进快退时闪出来）。
     */
    public int seekMode() {
        if (!prefs.contains("seek_mode")) {
            // 老版本只存过布尔值，迁移一次
            return prefs.getBoolean("seek_persistent", false) ? 1 : 0;
        }
        int v = prefs.getInt("seek_mode", 0);
        return v < 0 || v > 2 ? 0 : v;
    }

    public void setSeekMode(int value) {
        int v = value < 0 ? 0 : (value > 2 ? 2 : value);
        prefs.edit().putInt("seek_mode", v).putBoolean("seek_persistent", v == 1).apply();
    }

    /** 播放条是否常驻（仅模式 1）。 */
    public boolean seekPersistent() {
        return seekMode() == 1;
    }

    public void setSeekPersistent(boolean value) {
        setSeekMode(value ? 1 : 0);
    }

    public void setStandbyPreload(boolean value) {
        prefs.edit().putBoolean("standby_preload", value).apply();
    }

    public boolean danmakuOn() {
        // 抖音作品本身没有滚动弹幕，这里滚的是评论区内容，默认关闭，由用户自行打开。
        if (!prefs.getBoolean("dm_seeded", false)) {
            prefs.edit().putBoolean("dm_on", false).putBoolean("dm_seeded", true).apply();
            return false;
        }
        return prefs.getBoolean("dm_on", false);
    }

    public void setDanmakuOn(boolean value) {
        prefs.edit().putBoolean("dm_on", value).putBoolean("dm_seeded", true).apply();
    }

    /** 播放流（推荐/关注）里是否放图文作品，默认关闭：图文不占解码器，但会改变流的长度构成。 */
    public boolean imagesInFeed() {
        return prefs.getBoolean("img_feed", false);
    }

    public void setImagesInFeed(boolean value) {
        prefs.edit().putBoolean("img_feed", value).apply();
    }

    public int danmakuSpeed() {
        return prefs.getInt("dm_speed", 1);
    }

    public void setDanmakuSpeed(int value) {
        prefs.edit().putInt("dm_speed", value).apply();
    }

    public int danmakuSize() {
        return prefs.getInt("dm_size", 1);
    }

    public void setDanmakuSize(int value) {
        prefs.edit().putInt("dm_size", value).apply();
    }

    public int danmakuAlpha() {
        // 10 档（10%~100%），默认 80% 与旧版 75% 观感接近
        return prefs.getInt("dm_alpha", 7);
    }

    public void setDanmakuAlpha(int value) {
        prefs.edit().putInt("dm_alpha", value).apply();
    }

    public int speedIndex() {
        return prefs.getInt("speed", 0);
    }

    public void setSpeedIndex(int value) {
        prefs.edit().putInt("speed", value).apply();
    }

    public boolean autoNext() {
        return prefs.getBoolean("auto_next", true);
    }

    public void setAutoNext(boolean value) {
        prefs.edit().putBoolean("auto_next", value).apply();
    }

    public String liveQuality() {
        return prefs.getString("live_quality", "auto");
    }

    public void setLiveQuality(String q) {
        prefs.edit().putString("live_quality", q).apply();
    }

    public int liveProtocol() {
        return prefs.getInt("live_protocol_v2", 1);
    }

    public void setLiveProtocol(int mode) {
        prefs.edit().putInt("live_protocol_v2", mode).apply();
    }

    // ---- 消息角标：记住看过的分享视频，未看过的数量显示在「消息」图标上

    private String seenKey() {
        String name = lastAccountName();
        return "msg_seen_" + (name == null || name.isEmpty() ? "anon" : name);
    }

    public java.util.Set<String> messagesSeen() {
        java.util.Set<String> out = new java.util.HashSet<>();
        String raw = prefs.getString(seenKey(), "");
        if (raw == null || raw.isEmpty()) return out;
        for (String id : raw.split(",")) if (!id.isEmpty()) out.add(id);
        return out;
    }

    /** 把已看过的分享视频记入已读，最多保留最近 300 条。 */
    public void markMessagesSeen(java.util.Collection<String> ids) {
        if (ids == null || ids.isEmpty()) return;
        java.util.LinkedHashSet<String> seen = new java.util.LinkedHashSet<>(messagesSeen());
        seen.addAll(ids);
        while (seen.size() > 300) {
            java.util.Iterator<String> it = seen.iterator();
            it.next();
            it.remove();
        }
        StringBuilder sb = new StringBuilder();
        for (String id : seen) {
            if (sb.length() > 0) sb.append(',');
            sb.append(id);
        }
        prefs.edit().putString(seenKey(), sb.toString()).apply();
    }

    private String feedAccountKey() {
        String name = lastAccountName();
        return name == null || name.isEmpty() ? "anon" : name;
    }

    private LinkedHashSet<String> readSeenFeedIds(String key) {
        LinkedHashSet<String> seen = new LinkedHashSet<>();
        String raw = prefs.getString(key, "");
        if (raw == null || raw.isEmpty()) return seen;
        for (String id : raw.split(",")) if (!id.isEmpty()) seen.add(id);
        return seen;
    }

    /** 已看集合只解析一次，之后挂在内存里增量维护。 */
    private LinkedHashSet<String> seenFor(String key) {
        if (seenCache != null && key.equals(seenCacheKey)) return seenCache;
        seenCache = readSeenFeedIds(key);
        seenCacheKey = key;
        return seenCache;
    }

    public synchronized Set<String> seenFeedIds() {
        Set<String> seen = new LinkedHashSet<>(seenFor("feed_seen_" + feedAccountKey()));
        for (Aweme a : recent()) seen.add(a.id);
        return seen;
    }

    public synchronized void markFeedSeen(String awemeId) {
        markFeedSeen(Collections.singleton(awemeId));
    }

    public synchronized void markFeedSeen(Collection<String> ids) {
        if (ids == null || ids.isEmpty()) return;
        String key = "feed_seen_" + feedAccountKey();
        LinkedHashSet<String> seen = seenFor(key);
        boolean changed = false;
        for (String id : ids) {
            if (id != null && !id.isEmpty() && id.indexOf(',') < 0 && seen.add(id)) changed = true;
        }
        if (!changed) return;
        Iterator<String> oldest = seen.iterator();
        while (seen.size() > 1000) {
            oldest.next();
            oldest.remove();
        }
        StringBuilder raw = new StringBuilder();
        for (String id : seen) {
            if (raw.length() > 0) raw.append(',');
            raw.append(id);
        }
        prefs.edit().putString(key, raw.toString()).apply();
    }

    public synchronized int nextFeedRefreshIndex() {
        String key = "feed_refresh_" + feedAccountKey();
        int next = prefs.getInt(key, 1);
        prefs.edit().putInt(key, next == 9999 ? 1 : next + 1).apply();
        return next;
    }

    public int unreadMessages() {
        return prefs.getInt("msg_unread", 0);
    }

    public void setUnreadMessages(int value) {
        prefs.edit().putInt("msg_unread", Math.max(0, value)).apply();
    }

    public List<String> searchHistory() {
        List<String> out = new ArrayList<>();
        try {
            JSONArray arr = new JSONArray(prefs.getString("search_history", "[]"));
            for (int i = 0; i < arr.length(); i++) {
                String s = arr.optString(i, "").trim();
                if (!s.isEmpty()) out.add(s);
            }
        } catch (Exception ignored) {}
        return out;
    }

    public synchronized void addSearchHistory(String keyword) {
        if (keyword == null) return;
        String kw = keyword.trim();
        if (kw.isEmpty()) return;
        List<String> prev = searchHistory();
        JSONArray out = new JSONArray();
        out.put(kw);
        for (String item : prev) {
            if (!kw.equals(item) && out.length() < 12) out.put(item);
        }
        prefs.edit().putString("search_history", out.toString()).apply();
    }

    public void clearSearchHistory() {
        prefs.edit().remove("search_history").apply();
    }
}
