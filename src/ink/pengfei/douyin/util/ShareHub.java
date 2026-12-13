package ink.pengfei.douyin.util;

import ink.pengfei.douyin.net.Http;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URL;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.Enumeration;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** 局域网手机遥控伴侣与分享投屏中转服务。 */
public final class ShareHub {
    public interface SearchListener {
        void onSearchKeyword(String keyword);
    }

    public interface RemoteListener {
        void onSearchKeyword(String keyword);
        void onCastVideo(String awemeId, String fromName);
        void onCastLive(String webRid);
        void onRemoteKey(String key);
        void onRemoteTab(int tabIndex);
        default String getStatusJson() { return "{}"; }
        default boolean onSwitchAccount(String accountId) { return false; }
    }

    private static final Pattern URL_PAT = Pattern.compile("https?://[^\\s<>，。！？\"']+", Pattern.CASE_INSENSITIVE);
    private static final Pattern VIDEO_ID_PAT = Pattern.compile("(?:/video/|/note/|[?&]modal_id=)(\\d{6,22})(?:[/?&#]|$)");
    private static final Pattern LIVE_PATH_PAT = Pattern.compile("(?:^/|/live/)(\\d{1,22})(?:[/?&#]|$)");
    private static final Pattern LIVE_HOST_PAT = Pattern.compile("live\\.douyin\\.com/(\\d{1,22})(?:[/?&#]|$)", Pattern.CASE_INSENSITIVE);

    private static ShareHub instance;
    private final Store store;
    private volatile int port = 8899;
    private volatile boolean running;
    private volatile SearchListener searchListener;
    private volatile RemoteListener remoteListener;
    private final ThreadPoolExecutor clients = new ThreadPoolExecutor(2, 2, 0,
            TimeUnit.SECONDS, new ArrayBlockingQueue<>(8));

    private ShareHub(Store store) {
        this.store = store;
    }

    public static synchronized void start(Store store) {
        if (instance != null) return;
        instance = new ShareHub(store);
        instance.boot();
    }

    public static ShareHub get() {
        return instance;
    }

    public void setSearchListener(SearchListener listener) {
        this.searchListener = listener;
    }

    public void setRemoteListener(RemoteListener listener) {
        this.remoteListener = listener;
    }

    public int port() {
        return port;
    }

    public String lanUrl() {
        return "http://" + lanIp() + ":" + port + "/";
    }

    public String searchUrl() {
        return "http://" + lanIp() + ":" + port + "/?tab=search";
    }

    public String shareUrl(String code) {
        return "http://" + lanIp() + ":" + port + "/?tab=cast&code=" + Http.enc(code);
    }

    private void boot() {
        Thread t = new Thread(() -> {
            for (int p = 8899; p <= 8909; p++) {
                try {
                    ServerSocket ss = new ServerSocket(p);
                    port = p;
                    running = true;
                    acceptLoop(ss);
                    return;
                } catch (Exception ignored) {
                }
            }
        }, "share-hub");
        t.setDaemon(true);
        t.start();
    }

    private void acceptLoop(final ServerSocket ss) {
        while (running) {
            try {
                final Socket s = ss.accept();
                try {
                    clients.execute(() -> handle(s));
                } catch (RejectedExecutionException e) {
                    s.close();
                }
            } catch (Exception ignored) {
            }
        }
    }

    private void handle(Socket s) {
        try {
            s.setSoTimeout(5000);
            InputStream in = s.getInputStream();
            ByteArrayOutputStream head = new ByteArrayOutputStream();
            int trail = 0, c, count = 0;
            while ((c = in.read()) >= 0 && count++ < 16384) {
                head.write(c);
                trail = (trail << 8) | (c & 0xff);
                if (trail == 0x0D0A0D0A || (trail & 0xFFFF) == 0x0A0A) break;
            }
            String header = new String(head.toByteArray(), StandardCharsets.ISO_8859_1);
            String[] lines = header.split("\r\n");
            String[] first = lines.length > 0 ? lines[0].split(" ") : new String[0];
            if (first.length < 2) return;
            String target = first[1];
            int contentLength = 0;
            for (String line : lines) {
                if (line.toLowerCase(Locale.ROOT).startsWith("content-length:")) {
                    try { contentLength = Integer.parseInt(line.substring(15).trim()); } catch (Exception ignored) {}
                }
            }
            String body = "";
            if (contentLength > 0) {
                byte[] buf = new byte[Math.min(contentLength, 32768)];
                int read = 0;
                while (read < buf.length) {
                    int n = in.read(buf, read, buf.length - read);
                    if (n < 0) break;
                    read += n;
                }
                body = new String(buf, 0, read, StandardCharsets.UTF_8);
            }
            String path = target;
            String query = "";
            int q = target.indexOf('?');
            if (q >= 0) {
                path = target.substring(0, q);
                query = target.substring(q + 1);
            }

            if (path.equals("/favicon.ico")) {
                s.getOutputStream().write("HTTP/1.1 204 No Content\r\nConnection: close\r\n\r\n".getBytes(StandardCharsets.ISO_8859_1));
                s.close();
                return;
            }

            String resp;
            String type = "text/html; charset=utf-8";
            int code = 200;

            if (path.equals("/") || path.equals("/index.html")) {
                resp = pageCompanion(param(query, "tab"));
            } else if (path.equals("/search")) {
                resp = pageCompanion("search");
            } else if (path.equals("/api/remote")) {
                type = "application/json; charset=utf-8";
                resp = handleRemoteApi(query, body);
            } else if (path.equals("/api/status")) {
                type = "application/json; charset=utf-8";
                RemoteListener rl = remoteListener;
                resp = rl != null ? rl.getStatusJson() : "{}";
            } else if (path.equals("/api/crash")) {
                type = "text/plain; charset=utf-8";
                String crash = ink.pengfei.douyin.App.lastCrashText();
                resp = crash.isEmpty() ? "(no crash log recorded)\n" : crash;
            } else if (path.equals("/api/switch_account")) {
                type = "application/json; charset=utf-8";
                String aid = firstNonEmpty(param(query, "id"), param(body, "id")).trim();
                RemoteListener rl = remoteListener;
                boolean ok = !aid.isEmpty() && rl != null && rl.onSwitchAccount(aid);
                resp = "{\"ok\":" + ok + ",\"id\":\"" + escJson(aid) + "\"}";
            } else if (path.equals("/api/cast")) {
                type = "application/json; charset=utf-8";
                resp = handleCastApi(query, body);
            } else if (path.equals("/api/search")) {
                type = "application/json; charset=utf-8";
                resp = handleSearchApi(query, body);
            } else if (path.equals("/do_search")) {
                String kw = firstNonEmpty(param(query, "q"), param(body, "q")).trim();
                if (kw.isEmpty()) {
                    resp = pageMsg("请输入搜索关键词", "关键词不能为空。", false, "/search");
                } else {
                    dispatchSearch(kw);
                    resp = pageMsg("已发送到电视搜索", "电视端正在搜索「" + kw + "」。", true, "/search");
                }
            } else if (path.equals("/send")) {
                CastResult cr = executeCast(
                        firstNonEmpty(param(query, "text"), param(body, "text")),
                        firstNonEmpty(param(query, "from"), param(body, "from")),
                        firstNonEmpty(param(query, "mode"), param(body, "mode")));
                resp = pageMsg(cr.ok ? "已发送到电视" : "没有识别到内容", cr.message, cr.ok, "/?tab=cast");
            } else if (path.equals("/api/inbox")) {
                type = "application/json; charset=utf-8";
                resp = inboxJson();
            } else {
                code = 404;
                resp = pageMsg("页面不存在", "", false, "/");
            }

            byte[] data = resp.getBytes(StandardCharsets.UTF_8);
            OutputStream out = s.getOutputStream();
            String statusLine = code == 200 ? "HTTP/1.1 200 OK" : "HTTP/1.1 404 Not Found";
            String h = statusLine + "\r\nContent-Type: " + type + "\r\nContent-Length: " + data.length
                    + "\r\nConnection: close\r\nCache-Control: no-store\r\n\r\n";
            out.write(h.getBytes(StandardCharsets.ISO_8859_1));
            out.write(data);
            out.flush();
        } catch (Exception ignored) {
        } finally {
            try { s.close(); } catch (Exception ignored) {}
        }
    }

    private String handleRemoteApi(String query, String body) {
        RemoteListener rl = remoteListener;
        String tabStr = firstNonEmpty(param(query, "tab"), param(body, "tab")).trim();
        if (!tabStr.isEmpty()) {
            try {
                int idx = Integer.parseInt(tabStr);
                if (rl != null) rl.onRemoteTab(idx);
                return "{\"ok\":true,\"tab\":" + idx + "}";
            } catch (NumberFormatException ignored) {
                return "{\"ok\":false,\"error\":\"bad tab\"}";
            }
        }
        String key = firstNonEmpty(param(query, "key"), param(body, "key")).trim().toLowerCase(Locale.ROOT);
        if (key.isEmpty()) return "{\"ok\":false,\"error\":\"missing key\"}";
        if (rl != null) rl.onRemoteKey(key);
        return "{\"ok\":true,\"key\":\"" + escJson(key) + "\"}";
    }

    private String handleSearchApi(String query, String body) {
        String kw = firstNonEmpty(param(query, "q"), param(body, "q")).trim();
        if (kw.isEmpty()) return "{\"ok\":false,\"error\":\"请输入搜索关键词\"}";
        dispatchSearch(kw);
        return "{\"ok\":true,\"keyword\":\"" + escJson(kw) + "\"}";
    }

    private String handleCastApi(String query, String body) {
        CastResult cr = executeCast(
                firstNonEmpty(param(query, "text"), param(body, "text")),
                firstNonEmpty(param(query, "from"), param(body, "from")),
                firstNonEmpty(param(query, "mode"), param(body, "mode")));
        return "{\"ok\":" + cr.ok + ",\"kind\":\"" + escJson(cr.kind)
                + "\",\"id\":\"" + escJson(cr.id)
                + "\",\"message\":\"" + escJson(cr.message) + "\"}";
    }

    private void dispatchSearch(String kw) {
        store.addSearchHistory(kw);
        RemoteListener rl = remoteListener;
        if (rl != null) {
            rl.onSearchKeyword(kw);
            return;
        }
        SearchListener sl = searchListener;
        if (sl != null) sl.onSearchKeyword(kw);
    }

    private static final class CastResult {
        final boolean ok;
        final String kind;
        final String id;
        final String message;

        CastResult(boolean ok, String kind, String id, String message) {
            this.ok = ok;
            this.kind = kind;
            this.id = id;
            this.message = message;
        }
    }

    private CastResult executeCast(String rawText, String rawFrom, String rawMode) {
        String text = rawText == null ? "" : rawText.trim();
        String from = (rawFrom == null || rawFrom.trim().isEmpty()) ? "手机遥控" : rawFrom.trim();
        String mode = rawMode == null ? "auto" : rawMode.trim().toLowerCase(Locale.ROOT);
        if (text.isEmpty()) return new CastResult(false, "", "", "请粘贴抖音视频 / 直播分享链接或直播间号");

        Target t = resolveTarget(text, mode);
        if (t == null) {
            return new CastResult(false, "", "", "未识别到抖音视频或直播间，请确认分享口令 / 链接完整");
        }

        RemoteListener rl = remoteListener;
        if ("live".equals(t.kind)) {
            if (rl != null) rl.onCastLive(t.id);
            return new CastResult(true, "live", t.id, "已在电视打开直播间 " + t.id);
        }

        ink.pengfei.douyin.model.Friend friend = new ink.pengfei.douyin.model.Friend();
        friend.id = "lan:" + from;
        friend.name = from;
        friend.source = "lan";
        friend.lastActive = System.currentTimeMillis();
        store.upsertFriend(friend);
        Store.ShareEntry e = new Store.ShareEntry();
        e.awemeId = t.id;
        e.fromId = friend.id;
        e.fromName = friend.name;
        e.time = System.currentTimeMillis();
        store.addShare(e);
        if (rl != null) rl.onCastVideo(t.id, friend.name);
        return new CastResult(true, "video", t.id, "已投送视频至电视播放（并存入「收到的视频」）");
    }

    private static final class Target {
        final String kind;
        final String id;

        Target(String kind, String id) {
            this.kind = kind;
            this.id = id;
        }
    }

    private static Target resolveTarget(String text, String mode) {
        String trimmed = text.trim();
        if ("live".equals(mode) && trimmed.matches("\\d{1,22}")) {
            return new Target("live", trimmed);
        }
        if ("video".equals(mode) && trimmed.matches("\\d{6,22}")) {
            return new Target("video", trimmed);
        }
        Matcher lmDirect = LIVE_HOST_PAT.matcher(text);
        if (lmDirect.find()) return new Target("live", lmDirect.group(1));

        Matcher m = URL_PAT.matcher(text);
        while (m.find()) {
            try {
                URL url = new URL(m.group());
                for (int i = 0; i < 6 && isShareHost(url); i++) {
                    Target parsed = targetFromUrl(url);
                    if (parsed != null) return parsed;
                    Http.Resp r = Http.getNoRedirect(url.toString(), null, null);
                    String location = r.header("Location");
                    if (location == null || r.status < 300 || r.status >= 400) break;
                    url = new URL(url, location);
                }
            } catch (Exception ignored) {
            }
        }
        if (trimmed.matches("\\d{16,22}")) return new Target("video", trimmed);
        if (trimmed.matches("\\d{1,15}")) return new Target("live", trimmed);
        return null;
    }

    private static Target targetFromUrl(URL url) {
        String host = url.getHost().toLowerCase(Locale.ROOT);
        String file = url.getFile() == null ? "" : url.getFile();
        if (host.equals("live.douyin.com")) {
            Matcher lm = LIVE_PATH_PAT.matcher(file);
            if (lm.find()) return new Target("live", lm.group(1));
        }
        if (host.equals("webcast.amemv.com")) {
            Matcher wm = Pattern.compile("[?&](?:web_rid|room_id)=(\\d{1,22})").matcher(file);
            if (wm.find()) return new Target("live", wm.group(1));
        }
        Matcher vm = VIDEO_ID_PAT.matcher(file);
        if (vm.find()) return new Target("video", vm.group(1));
        return null;
    }

    private static boolean isShareHost(URL url) {
        if (!"https".equals(url.getProtocol()) && !"http".equals(url.getProtocol())) return false;
        if (url.getUserInfo() != null) return false;
        String host = url.getHost().toLowerCase(Locale.ROOT);
        return host.equals("v.douyin.com") || host.equals("www.douyin.com")
                || host.equals("douyin.com") || host.equals("www.iesdouyin.com")
                || host.equals("live.douyin.com") || host.equals("webcast.amemv.com");
    }

    private String inboxJson() {
        List<Store.ShareEntry> list = store.shares();
        StringBuilder sb = new StringBuilder("[");
        for (int i = 0; i < list.size(); i++) {
            if (i > 0) sb.append(',');
            sb.append("{\"id\":\"").append(list.get(i).awemeId)
                    .append("\",\"from\":\"").append(escJson(list.get(i).fromName))
                    .append("\",\"time\":").append(list.get(i).time).append('}');
        }
        return sb.append(']').toString();
    }

    private static String firstNonEmpty(String a, String b) {
        return (a != null && !a.trim().isEmpty()) ? a : (b == null ? "" : b);
    }

    private static String param(String query, String name) {
        if (query == null) return "";
        for (String part : query.split("&")) {
            int i = part.indexOf('=');
            if (i > 0 && part.substring(0, i).equals(name)) {
                try {
                    return URLDecoder.decode(part.substring(i + 1), "UTF-8");
                } catch (Exception e) {
                    return part.substring(i + 1);
                }
            }
        }
        return "";
    }

    private static String esc(String s) {
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;");
    }

    private static String escJson(String s) {
        if (s == null) return "";
        return s.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", " ").replace("\r", "");
    }

    private String pageCompanion(String initialTab) {
        String tab = "search".equals(initialTab) ? "search" : ("cast".equals(initialTab) ? "cast" : "remote");
        return "<!DOCTYPE html><html><head><meta charset=\"utf-8\">"
                + "<meta name=\"viewport\" content=\"width=device-width,initial-scale=1,maximum-scale=1,user-scalable=no\">"
                + "<title>抖音TV 手机遥控</title><style>"
                + ":root{--bg:#090a0d;--card:#13151b;--fill:#1c1f28;--line:rgba(255,255,255,.11);--text:#f4f5f7;--muted:#8c93a3;--ivory:#f6f4ef;--ink:#0b0c10;--red:#fe2c55;--gold:#f5b841}"
                + "*{box-sizing:border-box;-webkit-tap-highlight-color:transparent;user-select:none}"
                + "body{margin:0;background:var(--bg);color:var(--text);font-family:-apple-system,'PingFang SC',sans-serif;padding:12px 14px 32px}"
                + ".wrap{max-width:460px;margin:0 auto}"
                + ".top{display:flex;align-items:center;justify-content:space-between;margin-bottom:10px;padding:2px 2px}"
                + ".brand{font-size:19px;font-weight:800;letter-spacing:.3px}.brand span{color:var(--red)}"
                + ".pill-acct{font-size:12px;color:var(--ivory);background:var(--fill);border:1px solid var(--line);padding:5px 11px;border-radius:999px;max-width:170px;overflow:hidden;text-overflow:ellipsis;white-space:nowrap}"
                + ".now{display:flex;align-items:center;gap:10px;background:var(--card);border:1px solid var(--line);border-radius:14px;padding:10px 12px;margin-bottom:10px}"
                + ".dot{width:8px;height:8px;border-radius:50%;background:var(--red);flex:0 0 8px}"
                + ".dot.idle{background:#525866}"
                + ".now-txt{min-width:0;flex:1}"
                + ".now-title{font-size:13.5px;font-weight:600;white-space:nowrap;overflow:hidden;text-overflow:ellipsis}"
                + ".now-sub{font-size:11.5px;color:var(--muted);margin-top:2px;white-space:nowrap;overflow:hidden;text-overflow:ellipsis}"
                + ".nav{display:grid;grid-template-columns:repeat(3,1fr);gap:6px;background:var(--card);padding:4px;border-radius:14px;border:1px solid var(--line);margin-bottom:10px}"
                + ".nav button{background:none;border:0;color:var(--muted);padding:9px 6px;border-radius:10px;font-size:13.5px;font-weight:700}"
                + ".nav button.on{background:var(--ivory);color:var(--ink)}"
                + ".card{background:var(--card);border:1px solid var(--line);border-radius:18px;padding:14px}"
                + ".hint{color:var(--muted);font-size:12.5px;line-height:1.5;margin:0 0 10px}"
                + ".tabs5{display:grid;grid-template-columns:repeat(5,1fr);gap:6px;margin-bottom:12px}"
                + ".tbtn{background:var(--fill);border:1px solid var(--line);color:var(--text);border-radius:10px;padding:9px 2px;font-size:12.5px;font-weight:600}"
                + ".tbtn.on{background:var(--ivory);color:var(--ink);border-color:var(--ivory)}"
                + ".mode-row{display:flex;justify-content:space-between;align-items:center;margin-bottom:8px}"
                + ".mode-lbl{font-size:12px;color:var(--muted)}"
                + ".mode-sw{background:var(--fill);border:1px solid var(--line);color:var(--ivory);border-radius:999px;padding:5px 12px;font-size:12px;font-weight:600}"
                + ".pad{height:196px;border-radius:20px;background:radial-gradient(circle at 50% 45%,#1f2330,#141720);border:1px solid var(--line);display:flex;flex-direction:column;align-items:center;justify-content:center;touch-action:none;margin-bottom:12px;position:relative}"
                + ".pad-icon{font-size:26px;opacity:.75;margin-bottom:6px}"
                + ".pad-tip{font-size:12px;color:var(--muted);text-align:center;line-height:1.6}"
                + ".dpad{display:none;grid-template-columns:repeat(3,1fr);gap:10px;max-width:248px;margin:4px auto 14px}"
                + ".dkey{height:58px;border-radius:16px;border:1px solid var(--line);background:var(--fill);color:var(--text);font-size:19px;font-weight:700}"
                + ".dkey.ok{background:var(--ivory);color:var(--ink);border-color:var(--ivory);font-size:15px}"
                + ".dkey.empty{visibility:hidden}"
                + ".qacts{display:grid;grid-template-columns:repeat(4,1fr);gap:8px;margin-bottom:10px}"
                + ".qbtn{height:44px;border-radius:12px;border:1px solid var(--line);background:var(--fill);color:var(--text);font-size:12.5px;font-weight:600}"
                + ".qbtn.red{border-color:rgba(254,44,85,.35);color:#ff708c}"
                + ".qbtn.gold{border-color:rgba(245,184,65,.35);color:var(--gold)}"
                + ".acts2{display:grid;grid-template-columns:1fr 1fr 1fr;gap:8px}"
                + ".act{height:42px;border-radius:12px;border:1px solid var(--line);background:var(--fill);color:var(--text);font-size:13px;font-weight:600}"
                + ".tbtn:active,.dkey:active,.act:active,.qbtn:active,.pri:active,.sec:active{transform:scale(.96);opacity:.85}"
                + "input,textarea{width:100%;background:var(--bg);border:1px solid var(--line);color:#fff;border-radius:12px;padding:12px;font-size:15px;margin:0 0 10px;font-family:inherit;user-select:text}"
                + "textarea{min-height:90px;resize:vertical}"
                + ".pri{width:100%;height:46px;border:0;border-radius:12px;background:var(--red);color:#fff;font-size:15px;font-weight:700}"
                + ".sec{width:100%;height:42px;border:1px solid var(--line);border-radius:12px;background:var(--ivory);color:var(--ink);font-size:14px;font-weight:700;margin-bottom:10px}"
                + ".seg{display:grid;grid-template-columns:repeat(3,1fr);gap:6px;margin-bottom:10px}"
                + ".seg button{height:34px;border-radius:9px;border:1px solid var(--line);background:var(--bg);color:var(--muted);font-size:12.5px;font-weight:600}"
                + ".seg button.on{background:rgba(254,44,85,.18);border-color:var(--red);color:#fff}"
                + ".toast{margin-top:10px;padding:10px 12px;border-radius:10px;font-size:12.5px;display:none}"
                + ".toast.ok{display:block;background:rgba(246,244,239,.12);color:var(--ivory)}"
                + ".toast.err{display:block;background:rgba(254,44,85,.16);color:#ff8ea3}"
                + ".sec-h{font-size:13px;font-weight:700;color:var(--muted);margin:14px 0 8px}"
                + ".alist{display:flex;flex-direction:column;gap:8px}"
                + ".arow{display:flex;align-items:center;justify-content:space-between;background:var(--fill);border:1px solid var(--line);border-radius:12px;padding:10px 12px}"
                + ".arow.on{border-color:var(--ivory)}"
                + ".aname{font-size:14px;font-weight:700}.atag{font-size:11.5px;color:var(--muted);margin-top:2px}"
                + ".abtn{background:var(--ivory);color:var(--ink);border:0;border-radius:999px;padding:6px 12px;font-size:12px;font-weight:700}"
                + ".abtn.cur{background:transparent;color:var(--muted);border:1px solid var(--line)}"
                + ".hist{display:flex;flex-direction:column;gap:6px;margin-top:8px}"
                + ".hrow{display:flex;align-items:center;justify-content:space-between;background:var(--bg);border:1px solid var(--line);border-radius:10px;padding:8px 10px;font-size:12.5px}"
                + "</style></head><body><div class=\"wrap\">"
                + "<div class=\"top\"><div class=\"brand\">抖音<span>TV</span> 遥控伴侣</div><div class=\"pill-acct\" id=\"acct-pill\" onclick=\"showTab('search')\">连接中…</div></div>"
                + "<div class=\"now\"><div class=\"dot idle\" id=\"now-dot\"></div><div class=\"now-txt\"><div class=\"now-title\" id=\"now-title\">等待同步电视播放状态</div><div class=\"now-sub\" id=\"now-sub\">同一 Wi-Fi 下零安装秒控</div></div></div>"
                + "<div class=\"nav\"><button data-t=\"remote\">遥控器</button><button data-t=\"cast\">一键投屏</button><button data-t=\"search\">搜片 / 切号</button></div>"
                + "<div class=\"card\" id=\"p-remote\">"
                + "<div class=\"tabs5\"><button class=\"tbtn\" data-i=\"0\" onclick=\"tab(0)\">直播</button><button class=\"tbtn\" data-i=\"1\" onclick=\"tab(1)\">关注</button><button class=\"tbtn\" data-i=\"2\" onclick=\"tab(2)\">推荐</button><button class=\"tbtn\" data-i=\"3\" onclick=\"tab(3)\">搜索</button><button class=\"tbtn\" data-i=\"4\" onclick=\"tab(4)\">我的</button></div>"
                + "<div class=\"mode-row\"><span class=\"mode-lbl\" id=\"mode-lbl\">手势触控板 · 滑动切视频 / 进度</span><button class=\"mode-sw\" id=\"mode-sw\" onclick=\"togglePadMode()\">切换方向键</button></div>"
                + "<div class=\"pad\" id=\"touchpad\"><div class=\"pad-icon\">✦</div><div class=\"pad-tip\">上滑 / 下滑 · 切换视频<br>左滑 / 右滑 · 快退 / 快进 10 秒<br>单击暂停 · 双击点赞</div></div>"
                + "<div class=\"dpad\" id=\"dpad\">"
                + "<button class=\"dkey empty\"></button><button class=\"dkey\" onclick=\"k('up')\">▲</button><button class=\"dkey empty\"></button>"
                + "<button class=\"dkey\" onclick=\"k('left')\">◀</button><button class=\"dkey ok\" onclick=\"k('ok')\">确认</button><button class=\"dkey\" onclick=\"k('right')\">▶</button>"
                + "<button class=\"dkey empty\"></button><button class=\"dkey\" onclick=\"k('down')\">▼</button><button class=\"dkey empty\"></button>"
                + "</div>"
                + "<div class=\"qacts\">"
                + "<button class=\"qbtn red\" onclick=\"k('like')\">♥ 点赞</button>"
                + "<button class=\"qbtn gold\" onclick=\"k('collect')\">★ 收藏</button>"
                + "<button class=\"qbtn\" onclick=\"k('comments')\">💬 评论</button>"
                + "<button class=\"qbtn\" onclick=\"k('follow')\">＋ 关注</button>"
                + "</div>"
                + "<div class=\"acts2\">"
                + "<button class=\"act\" onclick=\"k('back')\">返回</button>"
                + "<button class=\"act\" onclick=\"k('playpause')\">播放/暂停</button>"
                + "<button class=\"act\" onclick=\"k('danmaku')\">弹幕开关</button>"
                + "</div>"
                + "<div class=\"toast\" id=\"m-remote\"></div></div>"
                + "<div class=\"card\" id=\"p-cast\" style=\"display:none\">"
                + "<p class=\"hint\">在抖音 App 点「分享 → 复制链接」，回到这里一键投到电视，支持短视频口令与直播间直达。</p>"
                + "<button class=\"sec\" onclick=\"pasteAndCast()\">⚡ 读取剪贴板并立即投屏</button>"
                + "<div class=\"seg\" id=\"cmode\"><button type=\"button\" data-m=\"auto\" class=\"on\">自动识别</button><button type=\"button\" data-m=\"live\">直播间</button><button type=\"button\" data-m=\"video\">短视频</button></div>"
                + "<textarea id=\"ctext\" placeholder=\"粘贴抖音分享口令、v.douyin.com 链接、live.douyin.com 链接或直播间号\"></textarea>"
                + "<input id=\"cfrom\" placeholder=\"发送者备注（可选，默认：手机遥控）\">"
                + "<button class=\"pri\" onclick=\"castNow()\">立即投送到电视</button>"
                + "<div class=\"toast\" id=\"m-cast\"></div>"
                + "<div class=\"sec-h\">最近投送记录</div><div class=\"hist\" id=\"cast-hist\"></div></div>"
                + "<div class=\"card\" id=\"p-search\" style=\"display:none\">"
                + "<p class=\"hint\">用手机键盘直接输入，免去电视打字烦恼。</p>"
                + "<input id=\"sq\" placeholder=\"输入想搜索的视频或博主关键词…\">"
                + "<button class=\"pri\" onclick=\"searchNow()\">发送到电视搜索</button>"
                + "<div class=\"toast\" id=\"m-search\"></div>"
                + "<div class=\"sec-h\">电视多账号一键免密切换</div><div class=\"alist\" id=\"acct-list\"></div></div>"
                + "</div><script>"
                + "var curMode='auto',curTab='" + tab + "',padMode='touch';"
                + "function showTab(t){curTab=t;document.querySelectorAll('.nav button').forEach(function(b){b.classList.toggle('on',b.dataset.t===t)});['remote','cast','search'].forEach(function(x){document.getElementById('p-'+x).style.display=x===t?'block':'none';});if(t==='cast')loadHist();if(t==='search')pollStatus();}"
                + "document.querySelectorAll('.nav button').forEach(function(b){b.onclick=function(){showTab(b.dataset.t)};});showTab(curTab);"
                + "document.querySelectorAll('#cmode button').forEach(function(b){b.onclick=function(){curMode=b.dataset.m;document.querySelectorAll('#cmode button').forEach(function(x){x.classList.toggle('on',x===b)});};});"
                + "function togglePadMode(){padMode=padMode==='touch'?'dpad':'touch';document.getElementById('touchpad').style.display=padMode==='touch'?'flex':'none';document.getElementById('dpad').style.display=padMode==='dpad'?'grid':'none';document.getElementById('mode-sw').textContent=padMode==='touch'?'切换方向键':'切换触控板';document.getElementById('mode-lbl').textContent=padMode==='touch'?'手势触控板 · 滑动切视频 / 进度':'传统方向键 · 精准菜单控制';}"
                + "function msg(id,ok,t){var e=document.getElementById(id);e.className='toast '+(ok?'ok':'err');e.textContent=t;clearTimeout(e._t);e._t=setTimeout(function(){e.style.display='none';e.className='toast';},2600);}"
                + "function k(key){if(navigator.vibrate)navigator.vibrate(12);fetch('/api/remote?key='+encodeURIComponent(key)).then(r=>r.json()).then(d=>{if(!d.ok)msg('m-remote',false,d.error||'发送失败');});}"
                + "function tab(i){fetch('/api/remote?tab='+i).then(r=>r.json()).then(d=>{msg('m-remote',d.ok,d.ok?'已切换页面':'切换失败');pollStatus();});}"
                + "function castText(tx){var fr=document.getElementById('cfrom').value.trim();if(!tx){msg('m-cast',false,'请先粘贴分享内容');return;}msg('m-cast',true,'正在解析并打开…');fetch('/api/cast',{method:'POST',headers:{'Content-Type':'application/x-www-form-urlencoded'},body:'mode='+encodeURIComponent(curMode)+'&from='+encodeURIComponent(fr)+'&text='+encodeURIComponent(tx)}).then(r=>r.json()).then(d=>{msg('m-cast',d.ok,d.message||(d.ok?'已打开':'失败'));if(d.ok){loadHist();pollStatus();}}).catch(()=>msg('m-cast',false,'连接电视失败'));}"
                + "function castNow(){castText(document.getElementById('ctext').value.trim());}"
                + "function pasteAndCast(){if(!navigator.clipboard||!navigator.clipboard.readText){msg('m-cast',false,'当前浏览器不支持自动读剪贴板，请长按下方输入框粘贴');return;}navigator.clipboard.readText().then(function(t){if(!t||!t.trim()){msg('m-cast',false,'剪贴板为空');return;}document.getElementById('ctext').value=t;castText(t.trim());}).catch(function(){msg('m-cast',false,'请授权剪贴板权限，或手动粘贴到下方输入框');});}"
                + "function searchNow(){var q=document.getElementById('sq').value.trim();if(!q){msg('m-search',false,'请输入关键词');return;}fetch('/api/search?q='+encodeURIComponent(q)).then(r=>r.json()).then(d=>msg('m-search',d.ok,d.ok?'电视正在搜索：「'+d.keyword+'」':(d.error||'失败'))).catch(()=>msg('m-search',false,'连接电视失败'));}"
                + "function switchAcct(id){fetch('/api/switch_account?id='+encodeURIComponent(id)).then(r=>r.json()).then(d=>{msg('m-search',d.ok,d.ok?'已切换电视账号，正在刷新推荐流…':'切换失败');if(d.ok)setTimeout(pollStatus,900);});}"
                + "function loadHist(){fetch('/api/inbox').then(r=>r.json()).then(list=>{var el=document.getElementById('cast-hist');if(!list||!list.length){el.innerHTML='<div class=\"hint\">暂无投送记录</div>';return;}el.innerHTML=list.slice(0,6).map(function(x){return '<div class=\"hrow\"><span>视频 '+x.id+' · '+(x.from||'手机')+'</span><button class=\"abtn\" onclick=\"castText(\\''+x.id+'\\')\">重播</button></div>';}).join('');}).catch(()=>{});}"
                + "function pollStatus(){fetch('/api/status').then(r=>r.json()).then(s=>{document.getElementById('acct-pill').textContent=s.account?('账号 · '+s.account):'未登录';var dot=document.getElementById('now-dot');dot.className='dot'+(s.playing?'':' idle');document.getElementById('now-title').textContent=s.title||'电视已连接';document.getElementById('now-sub').textContent=s.sub||'就绪';document.querySelectorAll('.tbtn').forEach(function(b){b.classList.toggle('on',Number(b.dataset.i)===s.tab);});if(s.accounts){var al=document.getElementById('acct-list');al.innerHTML=s.accounts.length?s.accounts.map(function(a){return '<div class=\"arow'+(a.active?' on':'')+'\"><div><div class=\"aname\">'+a.name+'</div><div class=\"atag\">'+(a.active?'当前观看中':'免密直连')+'</div></div><button class=\"abtn'+(a.active?' cur':'')+'\" '+(a.active?'disabled':'onclick=\"switchAcct(\\''+a.id+'\\')\"')+'>'+(a.active?'使用中':'切换')+'</button></div>';}).join(''):'<div class=\"hint\">电视端尚未保存账号，请先在电视扫码登录</div>';}}).catch(()=>{});}"
                + "(function(){var pad=document.getElementById('touchpad'),sx=0,sy=0,st=0,lastTap=0;pad.addEventListener('touchstart',function(e){if(!e.touches[0])return;sx=e.touches[0].clientX;sy=e.touches[0].clientY;st=Date.now();},{passive:true});pad.addEventListener('touchend',function(e){if(!e.changedTouches[0])return;var dx=e.changedTouches[0].clientX-sx,dy=e.changedTouches[0].clientY-sy,dt=Date.now()-st;if(Math.abs(dx)<18&&Math.abs(dy)<18&&dt<260){var now=Date.now();if(now-lastTap<300){lastTap=0;k('like');msg('m-remote',true,'♥ 已点赞');}else{lastTap=now;setTimeout(function(){if(lastTap===now){k('playpause');}},310);}return;}if(Math.abs(dy)>Math.abs(dx)){k(dy<0?'down':'up');}else{k(dx>0?'seek_fwd':'seek_back');}},{passive:true});})();"
                + "document.getElementById('sq').addEventListener('keydown',function(e){if(e.key==='Enter')searchNow();});"
                + "pollStatus();setInterval(pollStatus,3000);"
                + "</script></body></html>";
    }

    private static String pageMsg(String title, String detail, boolean ok, String backHref) {
        return "<!DOCTYPE html><html><head><meta charset=\"utf-8\"><meta name=\"viewport\" content=\"width=device-width,initial-scale=1\"><title>抖音TV</title>"
                + "<style>body{margin:0;font-family:-apple-system,'PingFang SC',sans-serif;background:#0d0e12;color:#f5f6fa;padding:24px}"
                + ".card{max-width:460px;margin:0 auto;background:#171920;border:1px solid #2e323f;border-radius:18px;padding:22px}"
                + "a{color:#25f4ee}</style></head><body><div class=\"card\"><h2>" + (ok ? "✓ " : "") + esc(title)
                + "</h2><p>" + esc(detail) + "</p><p><a href=\"" + backHref + "\">返回遥控伴侣</a></p></div></body></html>";
    }

    public static String lanIp() {
        try {
            Enumeration<NetworkInterface> ifs = NetworkInterface.getNetworkInterfaces();
            for (NetworkInterface ni : Collections.list(ifs)) {
                if (!ni.isUp() || ni.isLoopback()) continue;
                for (InetAddress addr : Collections.list(ni.getInetAddresses())) {
                    if (addr instanceof Inet4Address && addr.isSiteLocalAddress()) return addr.getHostAddress();
                }
            }
        } catch (Exception ignored) {
        }
        return "127.0.0.1";
    }
}
