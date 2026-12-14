package ink.pengfei.douyin.util;

import android.content.Context;
import android.content.SharedPreferences;

import ink.pengfei.douyin.model.Aweme;
import ink.pengfei.douyin.model.UserProfile;
import ink.pengfei.douyin.net.CookieStore;
import ink.pengfei.douyin.net.DouyinApi;

import org.json.JSONArray;
import org.json.JSONObject;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * 多账号免密凭证保险箱：
 * - 保存每个已扫码账号的完整 Cookie Jar、TicketGuard 票据及绑定的 ECDSA P-256 密钥对；
 * - 固定账号卡片排列顺序以便大屏遥控器肌肉记忆，同时记住上次使用的活跃账号；
 * - 支持 0 秒免扫码无密码一键切换、添加新账号取消回滚及单账号移除。
 */
public final class AccountVault {
    public static final class AccountRecord {
        public String id = "";
        public String uid = "";
        public String secUid = "";
        public String nickname = "";
        public String avatar = "";
        public String signature = "";
        public long lastUsedAt;
        public JSONObject snapshot = new JSONObject();

        public String displayName() {
            if (nickname != null && !nickname.trim().isEmpty()) return nickname.trim();
            if (uid != null && uid.length() > 4) return "抖音用户 " + uid.substring(uid.length() - 4);
            return "抖音账号";
        }

        public boolean hasValidSession() {
            if (snapshot == null) return false;
            String jar = snapshot.optString("jar", "");
            if (jar.isEmpty()) return false;
            String invalid = snapshot.optString("invalid_session", "");
            String sid = extractCookieFromJar(jar, "sessionid");
            if (sid.isEmpty()) sid = extractCookieFromJar(jar, "sessionid_ss");
            return !sid.isEmpty() && !sid.equals(invalid);
        }

        JSONObject toJson() {
            JSONObject o = new JSONObject();
            try {
                o.put("id", id);
                o.put("uid", uid);
                o.put("secUid", secUid);
                o.put("nickname", nickname);
                o.put("avatar", avatar);
                o.put("signature", signature);
                o.put("lastUsedAt", lastUsedAt);
                o.put("snapshot", snapshot == null ? new JSONObject() : snapshot);
            } catch (Exception ignored) {}
            return o;
        }

        static AccountRecord fromJson(JSONObject o) {
            if (o == null) return null;
            AccountRecord r = new AccountRecord();
            r.id = o.optString("id", "");
            r.uid = o.optString("uid", "");
            r.secUid = o.optString("secUid", "");
            r.nickname = o.optString("nickname", "");
            r.avatar = o.optString("avatar", "");
            r.signature = o.optString("signature", "");
            r.lastUsedAt = o.optLong("lastUsedAt", 0L);
            JSONObject snap = o.optJSONObject("snapshot");
            r.snapshot = snap == null ? new JSONObject() : snap;
            return r.id.isEmpty() ? null : r;
        }
    }

    private final SharedPreferences prefs;
    private final DouyinApi api;
    private final Store store;
    private final List<AccountRecord> records = new ArrayList<>();
    private String activeId = "";
    private String stashedAccountId = null;

    public AccountVault(Context context, DouyinApi api, Store store) {
        this.prefs = context.getSharedPreferences("accounts_vault", Context.MODE_PRIVATE);
        this.api = api;
        this.store = store;
        loadLocked();
    }

    private synchronized void loadLocked() {
        records.clear();
        activeId = prefs.getString("active_id", "");
        String raw = prefs.getString("records", "[]");
        try {
            JSONArray arr = new JSONArray(raw);
            for (int i = 0; i < arr.length(); i++) {
                AccountRecord r = AccountRecord.fromJson(arr.optJSONObject(i));
                if (r != null) records.add(r);
            }
        } catch (Exception ignored) {}
    }

    private synchronized void saveLocked() {
        JSONArray arr = new JSONArray();
        for (AccountRecord r : records) arr.put(r.toJson());
        prefs.edit()
                .putString("active_id", activeId == null ? "" : activeId)
                .putString("records", arr.toString())
                .apply();
    }

    public synchronized String activeAccountId() {
        return activeId == null ? "" : activeId;
    }

    public synchronized int count() {
        return records.size();
    }

    public synchronized List<AccountRecord> list() {
        List<AccountRecord> copy = new ArrayList<>(records.size());
        for (AccountRecord r : records) {
            AccountRecord c = AccountRecord.fromJson(r.toJson());
            if (c != null) copy.add(c);
        }
        return copy;
    }

    public synchronized AccountRecord activeRecord() {
        AccountRecord r = findByIdLocked(activeId);
        return r == null ? null : AccountRecord.fromJson(r.toJson());
    }

    private AccountRecord findByIdLocked(String id) {
        if (id == null || id.isEmpty()) return null;
        for (AccountRecord r : records) {
            if (id.equals(r.id)) return r;
        }
        return null;
    }

    private AccountRecord findMatchingLocked(String candidateId, String uid, String secUid, String sessionId) {
        for (AccountRecord r : records) {
            if (candidateId != null && !candidateId.isEmpty() && candidateId.equals(r.id)) return r;
            if (uid != null && !uid.isEmpty() && uid.equals(r.uid)) return r;
            if (secUid != null && !secUid.isEmpty() && secUid.equals(r.secUid)) return r;
            if (uid != null && !uid.isEmpty() && uid.equals(r.id)) return r;
            if (sessionId != null && !sessionId.isEmpty() && r.snapshot != null) {
                String jar = r.snapshot.optString("jar", "");
                String savedSid = extractCookieFromJar(jar, "sessionid");
                if (savedSid.isEmpty()) savedSid = extractCookieFromJar(jar, "sessionid_ss");
                if (sessionId.equals(savedSid)) return r;
            }
        }
        return null;
    }

    /** 将当前 CookieStore 中活跃的登录会话同步入库（支持旧版本单账号无感升级迁移）。 */
    public synchronized void syncCurrentSessionToVault() {
        if (api == null || api.isAddingAccount()) return;
        CookieStore cs = api.cookies();
        String sid = cs.get("sessionid");
        if (sid == null || sid.isEmpty()) sid = cs.get("sessionid_ss");
        if (sid == null || sid.isEmpty()) return;

        JSONObject snap = cs.exportSnapshot();
        if (!api.loggedIn()) {
            // 当前会话在服务端已失效：同步失效标记到对应卡片，保留卡片供用户点击重登，不误删账号卡片
            AccountRecord cur = findMatchingLocked(activeId, null, null, sid);
            if (cur != null) {
                cur.snapshot = snap;
                saveLocked();
            }
            return;
        }

        String uidCookie = cs.get("uid_tt");
        if (uidCookie == null || uidCookie.isEmpty()) uidCookie = cs.get("uid_tt_ss");
        String canonicalId = (uidCookie != null && !uidCookie.isEmpty()) ? uidCookie : ("sid_" + shortHash(sid));

        AccountRecord rec = findMatchingLocked(canonicalId, null, null, sid);
        if (rec == null) {
            rec = new AccountRecord();
            rec.id = canonicalId;
            rec.lastUsedAt = System.currentTimeMillis();
            records.add(rec);
        }
        rec.snapshot = snap;
        if (rec.lastUsedAt <= 0L) rec.lastUsedAt = System.currentTimeMillis();
        activeId = rec.id;

        if (store != null) {
            String savedName = store.lastAccountNameFor(rec.id);
            if ((rec.nickname == null || rec.nickname.isEmpty()) && savedName != null && !savedName.isEmpty()) {
                rec.nickname = savedName;
            }
            String savedAvatar = store.lastAccountAvatarFor(rec.id);
            if ((rec.avatar == null || rec.avatar.isEmpty()) && savedAvatar != null && !savedAvatar.isEmpty()) {
                rec.avatar = savedAvatar;
            }
        }
        saveLocked();
    }

    /** 当 selfUser() 拉回真实昵称/头像/UID 时同步更新当前活跃账号卡片。 */
    public synchronized void updateActiveProfile(UserProfile up) {
        if (up == null || api == null || api.isAddingAccount() || !api.loggedIn()) return;
        CookieStore cs = api.cookies();
        String sid = cs.get("sessionid");
        if (sid == null || sid.isEmpty()) sid = cs.get("sessionid_ss");
        String uidCookie = cs.get("uid_tt");
        if (uidCookie == null || uidCookie.isEmpty()) uidCookie = cs.get("uid_tt_ss");
        String canonicalId = (uidCookie != null && !uidCookie.isEmpty()) ? uidCookie
                : (!up.uid.isEmpty() ? up.uid : ("sid_" + shortHash(sid == null ? "" : sid)));

        AccountRecord rec = findMatchingLocked(activeId.isEmpty() ? canonicalId : activeId, up.uid, up.secUid, sid);
        if (rec == null) {
            rec = new AccountRecord();
            rec.id = canonicalId;
            records.add(rec);
        }
        if (!up.uid.isEmpty()) rec.uid = up.uid;
        if (!up.secUid.isEmpty()) rec.secUid = up.secUid;
        if (!up.nickname.isEmpty()) rec.nickname = up.nickname;
        if (!up.avatar.isEmpty()) rec.avatar = up.avatar;
        if (up.signature != null && !up.signature.isEmpty()) rec.signature = up.signature;
        rec.snapshot = cs.exportSnapshot();
        if (rec.lastUsedAt <= 0L) rec.lastUsedAt = System.currentTimeMillis();
        activeId = rec.id;
        deduplicateRecordsLocked(rec);
        saveLocked();
    }

    /** 扫码登录完成时提交新账号（若扫的是已存在的同 UID 账号则原位更新凭证与昵称）。 */
    public synchronized AccountRecord commitNewlyLoggedInAccount(UserProfile up) {
        stashedAccountId = null;
        api.setAddingAccount(false);
        CookieStore cs = api.cookies();
        String sid = cs.get("sessionid");
        if (sid == null || sid.isEmpty()) sid = cs.get("sessionid_ss");
        String uidCookie = cs.get("uid_tt");
        if (uidCookie == null || uidCookie.isEmpty()) uidCookie = cs.get("uid_tt_ss");
        String profileUid = up == null ? "" : up.uid;
        String profileSec = up == null ? "" : up.secUid;

        String canonicalId = (uidCookie != null && !uidCookie.isEmpty()) ? uidCookie
                : (!profileUid.isEmpty() ? profileUid : ("sid_" + shortHash(sid == null ? "" : sid)));

        AccountRecord rec = findMatchingLocked(canonicalId, profileUid, profileSec, sid);
        if (rec == null) {
            rec = new AccountRecord();
            rec.id = canonicalId;
            records.add(rec);
        }
        if (up != null) {
            if (!up.uid.isEmpty()) rec.uid = up.uid;
            if (!up.secUid.isEmpty()) rec.secUid = up.secUid;
            if (!up.nickname.isEmpty()) rec.nickname = up.nickname;
            if (!up.avatar.isEmpty()) rec.avatar = up.avatar;
            if (up.signature != null && !up.signature.isEmpty()) rec.signature = up.signature;
        }
        rec.lastUsedAt = System.currentTimeMillis();
        rec.snapshot = cs.exportSnapshot();
        activeId = rec.id;
        deduplicateRecordsLocked(rec);
        saveLocked();

        if (store != null) {
            if (!rec.nickname.isEmpty()) store.setAccountName(rec.nickname);
            if (!rec.avatar.isEmpty()) store.setAccountAvatar(rec.avatar);
            api.seedRecentGids(store.recentSeenTail(20));
        }
        PlaybackMemory.clearAll();
        Aweme.resetAuto4kCap();
        Diag.i("account", "committed account id=" + rec.id + " name=" + rec.displayName()
                + " total=" + records.size());
        return AccountRecord.fromJson(rec.toJson());
    }

    private void deduplicateRecordsLocked(AccountRecord primary) {
        if (primary == null) return;
        for (int i = records.size() - 1; i >= 0; i--) {
            AccountRecord other = records.get(i);
            if (other == primary) continue;
            boolean sameId = !primary.id.isEmpty() && primary.id.equals(other.id);
            boolean sameUid = !primary.uid.isEmpty() && primary.uid.equals(other.uid);
            boolean sameSec = !primary.secUid.isEmpty() && primary.secUid.equals(other.secUid);
            if (sameId || sameUid || sameSec) {
                if (primary.nickname.isEmpty() && !other.nickname.isEmpty()) primary.nickname = other.nickname;
                if (primary.avatar.isEmpty() && !other.avatar.isEmpty()) primary.avatar = other.avatar;
                records.remove(i);
            }
        }
    }

    /** 0 秒免密切换到指定已保存账号。返回 false 表示该账号凭证已失效需重新扫码。 */
    public synchronized boolean activateAccount(String accountId) {
        syncCurrentSessionToVault();
        AccountRecord target = findByIdLocked(accountId);
        if (target == null || !target.hasValidSession()) return false;

        stashedAccountId = null;
        activeId = target.id;
        target.lastUsedAt = System.currentTimeMillis();
        saveLocked();

        api.restoreAccountSnapshot(target.snapshot);
        if (!api.loggedIn()) return false;

        if (store != null) {
            store.setAccountName(target.nickname);
            store.setAccountAvatar(target.avatar);
            api.seedRecentGids(store.recentSeenTail(20));
        }
        PlaybackMemory.clearAll();
        Aweme.resetAuto4kCap();
        Diag.i("account", "activated account id=" + target.id + " name=" + target.displayName());
        return true;
    }

    /** 进入「添加新账号」扫码流程前暂存当前活跃账号，并准备独立干净的新会话环境。 */
    public synchronized void beginAddAccount() {
        syncCurrentSessionToVault();
        stashedAccountId = activeId;
        api.prepareForAddAccount();
    }

    /** 用户在「添加新账号」扫码页按返回取消时，无损回滚到进入前的原账号。 */
    public synchronized void cancelAddAccount() {
        api.setAddingAccount(false);
        String restoreId = stashedAccountId;
        stashedAccountId = null;
        if (restoreId != null && !restoreId.isEmpty()) {
            AccountRecord prev = findByIdLocked(restoreId);
            if (prev != null && prev.hasValidSession()) {
                activeId = prev.id;
                saveLocked();
                api.restoreAccountSnapshot(prev.snapshot);
                if (store != null) {
                    store.setAccountName(prev.nickname);
                    store.setAccountAvatar(prev.avatar);
                    api.seedRecentGids(store.recentSeenTail(20));
                }
                return;
            }
        }
        // 原先并无有效活跃账号
        api.logout();
    }

    /** 从此电视永久移除某个保存的账号及其本机专属历史记录。 */
    public synchronized void removeAccount(String accountId) {
        if (accountId == null || accountId.isEmpty()) return;
        for (int i = records.size() - 1; i >= 0; i--) {
            if (accountId.equals(records.get(i).id)) {
                records.remove(i);
            }
        }
        if (store != null) {
            store.clearAccountData(accountId);
            if (accountId.equals(store.defaultAccountId())) {
                store.setDefaultAccountId("");
            }
        }
        if (accountId.equals(activeId)) {
            activeId = "";
            saveLocked();
            api.logout();
            PlaybackMemory.clearAll();
            if (!records.isEmpty()) {
                // 预选最近一次使用过的其余有效账号作为下次选号默认焦点
                AccountRecord best = null;
                for (AccountRecord r : records) {
                    if (best == null || r.lastUsedAt > best.lastUsedAt) best = r;
                }
                if (best != null) {
                    activeId = best.id;
                    saveLocked();
                }
            }
        } else {
            saveLocked();
        }
    }

    /** 返回最近一次使用的推荐默认聚焦账号索引。 */
    public synchronized int preferredFocusIndex() {
        if (records.isEmpty()) return 0;
        if (activeId != null && !activeId.isEmpty()) {
            for (int i = 0; i < records.size(); i++) {
                if (activeId.equals(records.get(i).id)) return i;
            }
        }
        int bestIdx = 0;
        long bestTs = Long.MIN_VALUE;
        for (int i = 0; i < records.size(); i++) {
            if (records.get(i).lastUsedAt > bestTs) {
                bestTs = records.get(i).lastUsedAt;
                bestIdx = i;
            }
        }
        return bestIdx;
    }

    private static String extractCookieFromJar(String jar, String name) {
        if (jar == null || jar.isEmpty() || name == null) return "";
        String prefix = name + "=";
        for (String part : jar.split(";;")) {
            if (part.startsWith(prefix)) return part.substring(prefix.length());
        }
        return "";
    }

    private static String shortHash(String input) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest((input == null ? "" : input).getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder(16);
            for (int i = 0; i < 8 && i < digest.length; i++) {
                sb.append(String.format(Locale.US, "%02x", digest[i] & 0xff));
            }
            return sb.toString();
        } catch (Exception e) {
            return String.valueOf(Math.abs((input == null ? "" : input).hashCode()));
        }
    }
}
