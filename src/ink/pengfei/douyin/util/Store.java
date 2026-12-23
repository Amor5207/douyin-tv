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

    public Store(Context c) {
        prefs = c.getSharedPreferences("data", Context.MODE_PRIVATE);
    }

    private String recentPrefKey() {
        String acct = feedAccountKey();
        String key = "recent_" + acct;
        if (!"anon".equals(acct) && !prefs.contains(key) && prefs.contains("recent")) {
            String legacy = prefs.getString("recent", "[]");
            prefs.edit().putString(key, legacy).remove("recent").apply();
        }
        return key;
    }

    public synchronized void addRecent(Aweme a) {
        if (a == null) return;
        try {
            String key = recentPrefKey();
            JSONArray arr = recentJson(key);
            JSONArray out = new JSONArray();
            out.put(awemeJson(a));
            for (int i = 0; i < arr.length() && out.length() < 120; i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o != null && !a.id.equals(o.optString("id"))) out.put(o);
            }
            prefs.edit().putString(key, out.toString()).apply();
        } catch (Exception ignored) {}
    }

    public List<Aweme> recent() {
        List<Aweme> out = new ArrayList<>();
        JSONArray arr = recentJson(recentPrefKey());
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o == null) continue;
            Aweme a = new Aweme();
            a.id = o.optString("id");
            a.desc = o.optString("desc");
            a.cover = o.optString("cover");
            a.authorName = o.optString("author");
            a.authorUid = o.optString("authorUid", "");
            a.authorSecUid = o.optString("secUid");
            a.authorAvatar = o.optString("authorAvatar", "");
            a.videoWidth = o.optInt("videoWidth");
            a.videoHeight = o.optInt("videoHeight");
            a.durationMs = o.optLong("duration");
            a.createTime = o.optLong("createTime");
            a.videoUri = o.optString("uri");
            a.userDigged = o.optInt("userDigged");
            a.userCollected = o.optInt("userCollected");
            a.diggCount = o.optLong("diggCount");
            a.commentCount = o.optLong("commentCount");
            a.collectCount = o.optLong("collectCount");
            a.shareCount = o.optLong("shareCount");
            a.ipAttribution = o.optString("ipAttribution", "");
            a.musicTitle = o.optString("musicTitle", "");
            JSONArray urls = o.optJSONArray("urls");
            if (urls != null) {
                for (int k = 0; k < urls.length(); k++) a.playUrls.add(urls.optString(k));
            }
            if (!a.id.isEmpty()) out.add(a);
        }
        return out;
    }

    private JSONArray recentJson(String key) {
        try {
            return new JSONArray(prefs.getString(key, "[]"));
        } catch (Exception e) {
            return new JSONArray();
        }
    }

    public void clearRecent() {
        prefs.edit().remove(recentPrefKey()).apply();
    }

    private JSONObject awemeJson(Aweme a) throws Exception {
        JSONObject o = new JSONObject();
        o.put("id", a.id);
        o.put("desc", a.desc);
        o.put("cover", a.cover);
        o.put("author", a.authorName);
        o.put("authorUid", a.authorUid);
        o.put("secUid", a.authorSecUid);
        o.put("authorAvatar", a.authorAvatar);
        o.put("videoWidth", a.videoWidth);
        o.put("videoHeight", a.videoHeight);
        o.put("duration", a.durationMs);
        o.put("createTime", a.createTime);
        o.put("uri", a.videoUri);
        o.put("userDigged", a.userDigged);
        o.put("userCollected", a.userCollected);
        o.put("diggCount", a.diggCount);
        o.put("commentCount", a.commentCount);
        o.put("collectCount", a.collectCount);
        o.put("shareCount", a.shareCount);
        if (a.ipAttribution != null && !a.ipAttribution.isEmpty()) o.put("ipAttribution", a.ipAttribution);
        if (a.musicTitle != null && !a.musicTitle.isEmpty()) o.put("musicTitle", a.musicTitle);
        JSONArray urls = new JSONArray();
        for (int i = 0; i < Math.min(a.playUrls.size(), 3); i++) urls.put(a.playUrls.get(i));
        o.put("urls", urls);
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
        return lastAccountNameFor(feedAccountKey());
    }

    public String lastAccountNameFor(String acctKey) {
        String key = "account_" + (acctKey == null || acctKey.isEmpty() ? "anon" : acctKey);
        String v = prefs.getString(key, "");
        if (!v.isEmpty()) return v;
        return prefs.getString("account", "");
    }

    public void setAccountName(String name) {
        String clean = name == null ? "" : name;
        String acct = feedAccountKey();
        SharedPreferences.Editor ed = prefs.edit().putString("account", clean);
        if (!"anon".equals(acct)) ed.putString("account_" + acct, clean);
        ed.apply();
    }

    public String lastAccountAvatar() {
        return lastAccountAvatarFor(feedAccountKey());
    }

    public String lastAccountAvatarFor(String acctKey) {
        String key = "account_avatar_" + (acctKey == null || acctKey.isEmpty() ? "anon" : acctKey);
        String v = prefs.getString(key, "");
        if (!v.isEmpty()) return v;
        return prefs.getString("account_avatar", "");
    }

    public void setAccountAvatar(String url) {
        String clean = url == null ? "" : url;
        String acct = feedAccountKey();
        SharedPreferences.Editor ed = prefs.edit().putString("account_avatar", clean);
        if (!"anon".equals(acct)) ed.putString("account_avatar_" + acct, clean);
        ed.apply();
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
        return prefs.getString("quality", "auto");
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

    /** 双播放器首帧预热。非低内存设备默认开启以实现 0ms 无感切视频，异常自动降级。 */
    public boolean standbyPreload() {
        return prefs.getBoolean("standby_preload", true);
    }

    public void setStandbyPreload(boolean value) {
        prefs.edit().putBoolean("standby_preload", value).apply();
    }

    public boolean danmakuOn() {
        return prefs.getBoolean("dm_on", true);
    }    public void setDanmakuOn(boolean value) {
        prefs.edit().putBoolean("dm_on", value).apply();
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

    /** 应用界面字号比例，独立于弹幕字号。 */
    public int uiFontScalePercent() {
        return Math.max(100, Math.min(150, prefs.getInt("ui_font_scale_percent", 100)));
    }

    public void setUiFontScalePercent(int value) {
        prefs.edit().putInt("ui_font_scale_percent", Math.max(100, Math.min(150, value))).apply();
    }

    public int danmakuAlpha() {
        return prefs.getInt("dm_alpha", 2);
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

    public static final int[] FEED_MAX_AGE_DAYS = {0, 60, 30, 14, 7};
    public static final String[] FEED_MAX_AGE_LABELS = {
            "不限时间", "仅看近 60 天", "仅看近 30 天", "仅看近 14 天", "仅看近 7 天"
    };

    public int feedMaxAgeDays() {
        return prefs.getInt("feed_max_age_days", 30);
    }

    public void setFeedMaxAgeDays(int days) {
        prefs.edit().putInt("feed_max_age_days", Math.max(0, days)).apply();
    }

    public int feedMaxAgeIndex() {
        int cur = feedMaxAgeDays();
        for (int i = 0; i < FEED_MAX_AGE_DAYS.length; i++) {
            if (FEED_MAX_AGE_DAYS[i] == cur) return i;
        }
        return 2; // 默认近 30 天
    }

    public String feedMaxAgeLabel() {
        return FEED_MAX_AGE_LABELS[feedMaxAgeIndex()];
    }

    /** 只读拉取云端观看历史用于本机推荐流去重（不向手机写入任何记录）。 */
    public boolean pullCloudHistory() {
        return prefs.getBoolean("pull_cloud_history_dedup", true);
    }

    public void setPullCloudHistory(boolean value) {
        prefs.edit().putBoolean("pull_cloud_history_dedup", value).apply();
    }

    /** 将本机刷过的视频回传给抖音服务端（帮助推荐算法收敛、不再反复推同批旧视频）。 */
    public boolean syncWatchHistory() {
        return prefs.getBoolean("sync_watch_history_v2", true);
    }

    public void setSyncWatchHistory(boolean value) {
        prefs.edit().putBoolean("sync_watch_history_v2", value).apply();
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

    /** 直播响度增强增益（dB）：0 关闭，默认 6 dB，用于拉平短视频切直播的音量落差。 */
    public int liveAudioGainDb() {
        int db = prefs.getInt("live_audio_gain_db", 6);
        return (db == 0 || db == 6 || db == 9 || db == 12) ? db : 6;
    }

    public void setLiveAudioGainDb(int db) {
        prefs.edit().putInt("live_audio_gain_db", Math.max(0, Math.min(12, db))).apply();
    }

    /** 冷启动是否展示多账号选择页；关闭后直接进入上次活跃账号播放。 */
    public boolean startupAccountPicker() {
        return prefs.getBoolean("startup_account_picker", true);
    }

    public void setStartupAccountPicker(boolean on) {
        prefs.edit().putBoolean("startup_account_picker", on).apply();
    }

    /** 指定的启动默认账号 ID；非空时冷启动跳过选号页，直接以该账号进入播放。 */
    public String defaultAccountId() {
        return prefs.getString("default_account_id", "");
    }

    public void setDefaultAccountId(String id) {
        prefs.edit().putString("default_account_id", id == null ? "" : id.trim()).apply();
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

    private static final int MAX_SEEN_FEED_IDS = 5000;
    private String mergedSeenForAcct = "";

    public String currentAccountKey() {
        return feedAccountKey();
    }

    private String feedAccountKey() {
        try {
            ink.pengfei.douyin.App app = ink.pengfei.douyin.App.get();
            if (app != null) {
                if (app.api() != null && !app.api().isAddingAccount()) {
                    String uid = app.api().cookies().get("uid_tt");
                    if (uid == null || uid.isEmpty()) uid = app.api().cookies().get("uid_tt_ss");
                    if (uid != null && !uid.isEmpty()) return uid;
                }
                if (app.accounts() != null) {
                    String active = app.accounts().activeAccountId();
                    if (active != null && !active.isEmpty()) return active;
                }
            }
        } catch (Throwable ignored) {}
        String name = prefs.getString("account", "");
        return name == null || name.isEmpty() ? "anon" : name;
    }

    private LinkedHashSet<String> readSeenFeedIds(String key) {
        LinkedHashSet<String> seen = new LinkedHashSet<>();
        String raw = prefs.getString(key, "");
        if (raw == null || raw.isEmpty()) return seen;
        for (String id : raw.split(",")) if (!id.isEmpty()) seen.add(id);
        return seen;
    }

    /** 兼容合并早期按昵称/anon分桶保存的已看记录（仅在首个旧账号未建桶时迁移一次，不把多账号数据混串）。 */
    private void mergeLegacySeenBucketsLocked(String primaryKey) {
        if (primaryKey == null || primaryKey.isEmpty() || "anon".equals(primaryKey)) return;
        if (primaryKey.equals(mergedSeenForAcct)) return;
        mergedSeenForAcct = primaryKey;
        if (prefs.getBoolean("legacy_seen_migrated_v2", false)) return;

        String targetPrefKey = "feed_seen_" + primaryKey;
        LinkedHashSet<String> merged = new LinkedHashSet<>();
        String name = prefs.getString("account", "");
        if (name != null && !name.isEmpty() && !name.equals(primaryKey)) {
            merged.addAll(readSeenFeedIds("feed_seen_" + name));
        }
        merged.addAll(readSeenFeedIds("feed_seen_anon"));
        merged.addAll(readSeenFeedIds(targetPrefKey));
        if (!merged.isEmpty()) {
            writeSeenFeedIdsLocked(targetPrefKey, merged);
        }

        String refreshKey = "feed_refresh_" + primaryKey;
        int curIdx = prefs.getInt(refreshKey, 1);
        int maxIdx = curIdx;
        if (name != null && !name.isEmpty()) {
            maxIdx = Math.max(maxIdx, prefs.getInt("feed_refresh_" + name, 1));
        }
        maxIdx = Math.max(maxIdx, prefs.getInt("feed_refresh_anon", 1));
        SharedPreferences.Editor ed = prefs.edit().putBoolean("legacy_seen_migrated_v2", true);
        if (maxIdx > curIdx) ed.putInt(refreshKey, maxIdx);
        ed.apply();
    }

    private void writeSeenFeedIdsLocked(String prefKey, LinkedHashSet<String> seen) {
        Iterator<String> oldest = seen.iterator();
        while (seen.size() > MAX_SEEN_FEED_IDS) {
            oldest.next();
            oldest.remove();
        }
        StringBuilder raw = new StringBuilder(seen.size() * 20);
        for (String id : seen) {
            if (raw.length() > 0) raw.append(',');
            raw.append(id);
        }
        prefs.edit().putString(prefKey, raw.toString()).apply();
    }

    public synchronized Set<String> seenFeedIds() {
        String acct = feedAccountKey();
        mergeLegacySeenBucketsLocked(acct);
        LinkedHashSet<String> seen = readSeenFeedIds("feed_seen_" + acct);
        for (Aweme a : recent()) {
            if (a != null && a.id != null && !a.id.isEmpty()) seen.add(a.id);
        }
        return seen;
    }

    public synchronized List<String> recentSeenTail(int maxCount) {
        String acct = feedAccountKey();
        mergeLegacySeenBucketsLocked(acct);
        LinkedHashSet<String> seen = readSeenFeedIds("feed_seen_" + acct);
        if (seen.isEmpty() || maxCount <= 0) return Collections.emptyList();
        List<String> all = new ArrayList<>(seen);
        int from = Math.max(0, all.size() - maxCount);
        return new ArrayList<>(all.subList(from, all.size()));
    }

    public synchronized void markFeedSeen(String awemeId) {
        if (awemeId == null || awemeId.isEmpty()) return;
        markFeedSeen(Collections.singleton(awemeId));
    }

    public synchronized void markFeedSeen(Collection<String> ids) {
        if (ids == null || ids.isEmpty()) return;
        String acct = feedAccountKey();
        mergeLegacySeenBucketsLocked(acct);
        String key = "feed_seen_" + acct;
        LinkedHashSet<String> seen = readSeenFeedIds(key);
        boolean changed = false;
        for (String id : ids) {
            if (id != null && !id.isEmpty() && id.indexOf(',') < 0) {
                // 若已存在则移到队尾（LRU 保鲜），避免近期重刷到的 ID 因排在队首被过早淘汰
                if (seen.remove(id)) {
                    seen.add(id);
                    changed = true;
                } else if (seen.add(id)) {
                    changed = true;
                }
            }
        }
        if (!changed) return;
        writeSeenFeedIdsLocked(key, seen);
    }

    public synchronized int nextFeedRefreshIndex() {
        String acct = feedAccountKey();
        mergeLegacySeenBucketsLocked(acct);
        String key = "feed_refresh_" + acct;
        int next = prefs.getInt(key, 1);
        prefs.edit().putInt(key, next >= 9999 ? 1 : next + 1).apply();
        return next;
    }

    public int unreadMessages() {
        return prefs.getInt("msg_unread", 0);
    }

    public void setUnreadMessages(int value) {
        prefs.edit().putInt("msg_unread", Math.max(0, value)).apply();
    }

    private String searchHistoryPrefKey() {
        String acct = feedAccountKey();
        String key = "search_history_" + acct;
        if (!"anon".equals(acct) && !prefs.contains(key) && prefs.contains("search_history")) {
            prefs.edit().putString(key, prefs.getString("search_history", "[]"))
                    .remove("search_history").apply();
        }
        return key;
    }

    public List<String> searchHistory() {
        List<String> out = new ArrayList<>();
        try {
            JSONArray arr = new JSONArray(prefs.getString(searchHistoryPrefKey(), "[]"));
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
        String key = searchHistoryPrefKey();
        List<String> prev = searchHistory();
        JSONArray out = new JSONArray();
        out.put(kw);
        for (String item : prev) {
            if (!kw.equals(item) && out.length() < 12) out.put(item);
        }
        prefs.edit().putString(key, out.toString()).apply();
    }

    public void clearSearchHistory() {
        prefs.edit().remove(searchHistoryPrefKey()).apply();
    }

    public static final class LiveShortcut {
        public final String webRid;
        public final String label;

        public LiveShortcut(String webRid, String label) {
            this.webRid = webRid == null ? "" : webRid;
            this.label = label == null ? "" : label;
        }
    }

    public List<LiveShortcut> recentLiveRooms() {
        List<LiveShortcut> out = new ArrayList<>();
        try {
            JSONArray arr = new JSONArray(prefs.getString("recent_live_rooms", "[]"));
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o == null) continue;
                String rid = o.optString("rid", "").trim();
                String label = o.optString("label", "").trim();
                if (!rid.isEmpty()) {
                    out.add(new LiveShortcut(rid, label.isEmpty() ? ("房间 " + rid) : label));
                }
            }
        } catch (Exception ignored) {}
        return out;
    }

    public synchronized void addRecentLiveRoom(String webRid, String label) {
        if (webRid == null) return;
        String rid = webRid.trim();
        if (rid.isEmpty()) return;
        String title = (label == null || label.trim().isEmpty()) ? ("房间 " + rid) : label.trim();
        List<LiveShortcut> prev = recentLiveRooms();
        JSONArray out = new JSONArray();
        try {
            JSONObject first = new JSONObject();
            first.put("rid", rid);
            first.put("label", title);
            out.put(first);
            for (LiveShortcut sc : prev) {
                if (!rid.equals(sc.webRid) && out.length() < 12) {
                    JSONObject item = new JSONObject();
                    item.put("rid", sc.webRid);
                    item.put("label", sc.label);
                    out.put(item);
                }
            }
            prefs.edit().putString("recent_live_rooms", out.toString()).apply();
        } catch (Exception ignored) {}
    }

    /** 移除某个保存的账号时同步清理该账号的本机隔离缓存。 */
    public synchronized void clearAccountData(String accountId) {
        if (accountId == null || accountId.isEmpty()) return;
        prefs.edit()
                .remove("recent_" + accountId)
                .remove("search_history_" + accountId)
                .remove("feed_seen_" + accountId)
                .remove("feed_refresh_" + accountId)
                .remove("account_" + accountId)
                .remove("account_avatar_" + accountId)
                .apply();
    }
}
