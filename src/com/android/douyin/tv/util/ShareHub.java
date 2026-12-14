package com.android.douyin.tv.util;

import com.android.douyin.tv.net.Http;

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
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/** Tiny LAN relay: phone opens the TV page, pastes a share link, TV receives it. */
public final class ShareHub {
    public interface SearchListener {
        void onSearchKeyword(String keyword);
    }

    /** 手机页顶部那行状态：宿主给一句中文（账号 / 正在播放），这里负责包成 JSON。 */
    public interface StatusListener {
        String statusText();
    }

    private static ShareHub instance;
    private final Store store;
    private volatile int port = 8899;
    private volatile boolean running;
    private volatile SearchListener searchListener;
    private volatile StatusListener statusListener;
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

    public void setStatusListener(StatusListener listener) {
        this.statusListener = listener;
    }

    public int port() {
        return port;
    }

    public String lanUrl() {
        return "http://" + lanIp() + ":" + port + "/";
    }

    public String searchUrl() {
        return "http://" + lanIp() + ":" + port + "/search";
    }

    public String shareUrl(String code) {
        return "http://" + lanIp() + ":" + port + "/s?code=" + Http.enc(code);
    }

    private void boot() {
        Thread t = new Thread(new Runnable() {
            @Override public void run() {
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
            String method = first[0];
            String target = first[1];
            int contentLength = 0;
            for (String line : lines) {
                if (line.toLowerCase().startsWith("content-length:")) {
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
            String resp;
            String type = "text/html; charset=utf-8";
            if (path.equals("/") || path.equals("/index.html")) {
                resp = pageHome();
            } else if (path.equals("/search")) {
                resp = pageSearch("");
            } else if (path.equals("/do_search")) {
                resp = doSearch(query, body, false);
            } else if (path.equals("/send")) {
                resp = sendLink(query, body, false);
            } else if (path.equals("/api/status")) {
                // 手机页面每 1.5 秒拉一次：电视在播什么、登的哪个号，手机上不用手动刷新
                type = "application/json; charset=utf-8";
                StatusListener sl = statusListener;
                resp = "{\"text\":\"" + escJson(sl == null ? "电视已连接" : sl.statusText()) + "\"}";
            } else if (path.equals("/api/search")) {
                type = "application/json; charset=utf-8";
                resp = doSearch(query, body, true);
            } else if (path.equals("/api/send")) {
                type = "application/json; charset=utf-8";
                resp = sendLink(query, body, true);
            } else if (path.equals("/api/inbox")) {
                type = "application/json; charset=utf-8";
                resp = inboxJson();
            } else if (path.equals("/favicon.ico")) {
                s.getOutputStream().write("HTTP/1.1 204 No Content\r\nConnection: close\r\n\r\n".getBytes(StandardCharsets.ISO_8859_1));
                s.close();
                return;
            } else {
                resp = pageMsg("页面不存在", "", false);
            }
            byte[] data = resp.getBytes(StandardCharsets.UTF_8);
            OutputStream out = s.getOutputStream();
            String h = "HTTP/1.1 200 OK\r\nContent-Type: " + type + "\r\nContent-Length: " + data.length
                    + "\r\nConnection: close\r\nCache-Control: no-store\r\n\r\n";
            out.write(h.getBytes(StandardCharsets.ISO_8859_1));
            out.write(data);
            out.flush();
        } catch (Exception ignored) {
        } finally {
            try { s.close(); } catch (Exception ignored) {}
        }
    }

    /** 关键词搜索：表单页走整页刷新，/api/search 走 JSON（手机页面原地显示结果）。 */
    private String doSearch(String query, String body, boolean json) {
        String kw = param(query, "q");
        if (kw.isEmpty()) kw = param(body, "q");
        kw = kw.trim();
        if (kw.isEmpty()) {
            return json ? jsonMsg(false, "请输入搜索关键词") : pageSearch("请输入搜索关键词");
        }
        store.addSearchHistory(kw);
        SearchListener sl = searchListener;
        if (sl != null) sl.onSearchKeyword(kw);
        return json ? jsonMsg(true, "电视正在搜索：「" + kw + "」")
                : pageSearch("已发送到电视搜索：「" + kw + "」");
    }

    /** 分享链接投送：表单页走整页刷新，/api/send 走 JSON。 */
    private String sendLink(String query, String body, boolean json) {
        String text = param(query, "text");
        if (text.isEmpty()) text = param(body, "text");
        String from = param(query, "from");
        if (from.isEmpty()) from = param(body, "from");
        String id = awemeIdFrom(text);
        if (id.isEmpty()) {
            return json ? jsonMsg(false, "没识别到视频，请粘贴抖音分享链接")
                    : pageMsg("没有识别到视频", "请在手机上粘贴抖音分享链接后重试。", false);
        }
        if (from.isEmpty()) from = "手机朋友";
        Store.ShareEntry e = new Store.ShareEntry();
        e.awemeId = id;
        e.fromId = "lan:" + from;
        e.fromName = from;
        e.time = System.currentTimeMillis();
        store.addShare(e);
        return json ? jsonMsg(true, "已发送到电视，正在打开…")
                : pageMsg("已发送到电视", "在电视「收到的视频」中播放。", true);
    }

    private static String jsonMsg(boolean ok, String message) {
        return "{\"ok\":" + ok + ",\"message\":\"" + escJson(message) + "\"}";
    }

    private static String escJson(String s) {
        if (s == null) return "";
        return s.replace("\\", "\\\\").replace("\"", "\\\"")
                .replace("\r", "").replace("\n", "\\n");
    }

    private String inboxJson() {
        List<Store.ShareEntry> list = store.shares();
        StringBuilder sb = new StringBuilder("[");
        for (int i = 0; i < list.size(); i++) {
            if (i > 0) sb.append(',');
            sb.append("{\"id\":\"").append(list.get(i).awemeId)
                    .append("\",\"from\":\"").append(esc(list.get(i).fromName))
                    .append("\",\"time\":").append(list.get(i).time).append('}');
        }
        return sb.append(']').toString();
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

    private static String shell(String body) {
        return "<!DOCTYPE html><html><head><meta charset=\"utf-8\">"
                + "<meta name=\"viewport\" content=\"width=device-width,initial-scale=1\">"
                + "<title>抖音TV 手机中转</title><style>"
                + "body{margin:0;font-family:-apple-system,'PingFang SC',sans-serif;background:#0e0e12;color:#f4f4f7;padding:24px}"
                + ".card{max-width:520px;margin:0 auto;background:#17171e;border-radius:18px;padding:22px}"
                + "h1{font-size:22px;margin:0 0 6px}.red{color:#fe2c55}p{color:#a9a9b3;font-size:14px;line-height:1.6}"
                + "input,textarea{width:100%;box-sizing:border-box;background:#0e0e12;border:1px solid #2a2a33;color:#fff;"
                + "border-radius:12px;padding:12px;font-size:15px;margin:10px 0}"
                + "button{width:100%;background:#fe2c55;border:0;color:#fff;border-radius:12px;padding:13px;font-size:16px;font-weight:600}"
                + "a{color:#25f4ee;word-break:break-all}.st{font-size:13px;color:#9fe9d8;background:#10211f;border-radius:10px;"
                + "padding:9px 12px;margin:0 0 16px}.msg{font-size:14px;color:#25f4ee;margin:10px 0;min-height:20px}"
                + ".code{font-size:26px;letter-spacing:3px;font-weight:700;margin:10px 0;color:#25f4ee}"
                + "</style></head><body><div class=\"card\">"
                + "<div class=\"st\" id=\"st\">正在连接电视…</div>" + body
                // 页面自己每 3 秒问一次电视状态；老 WebView 没有 fetch 就退化成原来的整页提交
                + "<script>"
                + "function poll(){if(!window.fetch||document.hidden)return;fetch('/api/status').then(function(r){return r.json()})"
                + ".then(function(d){document.getElementById('st').textContent=d.text||'电视已连接';})"
                + ".catch(function(){document.getElementById('st').textContent='电视未连接（确认手机和电视在同一 Wi-Fi）';});}"
                + "function lanPost(u,f,mid){if(!window.fetch)return true;var p=[];"
                + "for(var i=0;i<f.elements.length;i++){var e=f.elements[i];if(!e.name)continue;"
                + "p.push(encodeURIComponent(e.name)+'='+encodeURIComponent(e.value));}"
                + "var m=document.getElementById(mid);m.textContent='正在发送…';m.style.color='#a9a9b3';"
                + "fetch(u,{method:'POST',headers:{'Content-Type':'application/x-www-form-urlencoded'},body:p.join('&')})"
                + ".then(function(r){return r.json()}).then(function(d){m.textContent=(d.ok?'✓ ':'')+(d.message||'');"
                + "m.style.color=d.ok?'#25f4ee':'#ff7a8a';if(d.ok)poll();})"
                + ".catch(function(){m.textContent='连接电视失败，请刷新重试';m.style.color='#ff7a8a';});return false;}"
                + "poll();setInterval(poll,3000);document.addEventListener('visibilitychange',poll);"
                + "</script></div></body></html>";
    }

    private String pageHome() {
        return shell("<h1>抖音<span class=\"red\">TV</span> 手机中转</h1>"
                + "<p>粘贴抖音分享链接，然后在电视「收到的视频」中播放。</p>"
                + "<form onsubmit=\"return lanPost('/api/send',this,'msg')\" action=\"/send\" method=\"get\">"
                + "<input name=\"from\" placeholder=\"你的名字（电视上显示）\">"
                + "<input name=\"text\" placeholder=\"粘贴 v.douyin.com 链接 / 视频链接\">"
                + "<button type=\"submit\">发送到电视</button></form>"
                + "<div class=\"msg\" id=\"msg\"></div>"
                + "<p style=\"margin-top:16px\"><a href=\"/search\">→ 切换到「手机输入搜索关键词」</a></p>");
    }

    private String pageSearch(String notice) {
        String tip = (notice != null && !notice.isEmpty())
                ? "<p style=\"color:#25f4ee;font-weight:600\">✓ " + esc(notice) + "</p>"
                : "<p>输入关键词点击搜索，电视/投影仪将立刻展示搜索结果。</p>";
        return shell("<h1>抖音<span class=\"red\">TV</span> 手机搜片</h1>"
                + tip
                + "<form onsubmit=\"return lanPost('/api/search',this,'msg')\" action=\"/do_search\" method=\"get\">"
                + "<input name=\"q\" autofocus placeholder=\"输入想搜索的抖音视频或博主…\" required>"
                + "<button type=\"submit\">发送到电视搜索</button></form>"
                + "<div class=\"msg\" id=\"msg\"></div>"
                + "<p style=\"margin-top:16px\"><a href=\"/\">← 切换到「分享链接投送」</a></p>");
    }

    private String pageMsg(String title, String detail, boolean ok) {
        return shell("<h1>" + (ok ? "<span class=\"red\">✓</span> " : "") + esc(title) + "</h1>"
                + "<p>" + esc(detail) + "</p><p><a href=\"/\">返回</a></p>");
    }

    private static String awemeIdFrom(String text) {
        if (text == null) return "";
        if (text.trim().matches("\\d{6,22}")) return text.trim();
        java.util.regex.Matcher m = java.util.regex.Pattern
                .compile("https?://[^\\s<>，。！？]+").matcher(text);
        while (m.find()) {
            try {
                URL url = new URL(m.group());
                for (int i = 0; i < 5 && isShareHost(url); i++) {
                    String id = idIn(url.getFile());
                    if (!id.isEmpty()) return id;
                    if (!"v.douyin.com".equalsIgnoreCase(url.getHost())) break;
                    Http.Resp r = Http.getNoRedirect(url.toString(), null, null);
                    String location = r.header("Location");
                    if (location == null || r.status < 300 || r.status >= 400) break;
                    url = new URL(url, location);
                }
            } catch (Exception ignored) {
            }
        }
        return "";
    }

    private static boolean isShareHost(URL url) {
        if (!"https".equals(url.getProtocol()) || url.getUserInfo() != null
                || (url.getPort() != -1 && url.getPort() != 443)) return false;
        String host = url.getHost().toLowerCase(java.util.Locale.ROOT);
        return host.equals("v.douyin.com") || host.equals("www.douyin.com")
                || host.equals("douyin.com") || host.equals("www.iesdouyin.com");
    }

    private static String idIn(String path) {
        java.util.regex.Matcher m = java.util.regex.Pattern
                .compile("(?:/video/|[?&]modal_id=)(\\d{6,22})(?:[/?&#]|$)")
                .matcher(path);
        return m.find() ? m.group(1) : "";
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
