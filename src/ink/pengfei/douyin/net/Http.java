package ink.pengfei.douyin.net;

import java.io.IOException;
import java.net.InetAddress;
import java.net.Inet6Address;
import java.net.UnknownHostException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import okhttp3.Dns;
import okhttp3.Headers;
import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;
import okhttp3.ResponseBody;

/**
 * 统一走 OkHttp：4.4 老设备上 HttpURLConnection 只会挑 IPv6 地址，
 * 没有 v6 路由时直接 EHOSTUNREACH；这里用自带 Dns 强制只取 IPv4。
 */
public final class Http {
    public static final String UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36";

    public static final class Resp {
        public int status;
        public String url;
        public String text;
        public byte[] bytes;
        public Map<String, List<String>> headers;
        public String header(String name) {
            if (headers == null) return null;
            for (Map.Entry<String, List<String>> e : headers.entrySet()) {
                if (e.getKey() != null && e.getKey().equalsIgnoreCase(name) && e.getValue() != null && !e.getValue().isEmpty()) {
                    return e.getValue().get(0);
                }
            }
            return null;
        }
    }

    private static final MediaType FORM = MediaType.parse("application/x-www-form-urlencoded; charset=utf-8");

    /** 只保留 IPv4 地址；没有 A 记录时退回原始列表。 */
    private static final Dns IPV4_ONLY = new Dns() {
        @Override public List<InetAddress> lookup(String hostname) throws UnknownHostException {
            List<InetAddress> all = Dns.SYSTEM.lookup(hostname);
            List<InetAddress> v4 = new ArrayList<>(all.size());
            for (InetAddress a : all) {
                if (!(a instanceof Inet6Address)) v4.add(a);
            }
            return v4.isEmpty() ? all : v4;
        }
    };

    private static final OkHttpClient FOLLOW = new OkHttpClient.Builder()
            .dns(IPV4_ONLY)
            .connectTimeout(12, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .writeTimeout(20, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .followRedirects(true)
            .followSslRedirects(true)
            .build();

    private static final OkHttpClient NO_FOLLOW = FOLLOW.newBuilder()
            .followRedirects(false)
            .followSslRedirects(false)
            .build();

    /** 播放/直播用：读超时放宽，弱网电视不至于中途断流。 */
    private static final OkHttpClient MEDIA = FOLLOW.newBuilder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .build();

    private Http() {}

    public static OkHttpClient client() { return FOLLOW; }

    public static OkHttpClient mediaClient() { return MEDIA; }

    public static Resp request(String method, String url, Map<String, String> headers, String body,
                               CookieStore cookies, boolean follow, boolean binary) throws IOException {
        return request(method, url, headers, body == null ? null : body.getBytes(StandardCharsets.UTF_8),
                cookies, follow, binary);
    }

    public static Resp request(String method, String url, Map<String, String> headers, byte[] body,
                               CookieStore cookies, boolean follow, boolean binary) throws IOException {
        Headers.Builder hb = new Headers.Builder();
        hb.set("User-Agent", UA);
        hb.set("Accept-Language", "zh-CN,zh;q=0.9");
        hb.set("Accept-Encoding", "identity");
        if (cookies != null) {
            String ck = cookies.headerFor(url);
            if (!ck.isEmpty()) hb.set("Cookie", ck);
        }
        if (headers != null) {
            for (Map.Entry<String, String> e : headers.entrySet()) {
                if (e.getKey() != null && e.getValue() != null) hb.set(e.getKey(), e.getValue());
            }
        }
        RequestBody reqBody = body == null ? null : RequestBody.create(FORM, body);
        Request req = new Request.Builder()
                .url(url)
                .headers(hb.build())
                .method(method, reqBody)
                .build();

        Response resp = (follow ? FOLLOW : NO_FOLLOW).newCall(req).execute();
        try {
            Resp r = new Resp();
            r.status = resp.code();
            r.url = resp.request().url().toString();
            Map<String, List<String>> hm = new LinkedHashMap<>();
            for (String name : resp.headers().names()) hm.put(name, resp.headers().values(name));
            r.headers = hm;
            if (cookies != null) cookies.mergeResponseHeaders(r.url, hm);
            ResponseBody rb = resp.body();
            byte[] data = rb == null ? new byte[0] : rb.bytes();
            r.bytes = data;
            if (!binary) r.text = new String(data, StandardCharsets.UTF_8);
            return r;
        } finally {
            resp.close();
        }
    }

    public static Resp get(String url, Map<String, String> headers, CookieStore cookies) throws IOException {
        return request("GET", url, headers, (String) null, cookies, true, false);
    }

    public static Resp getNoRedirect(String url, Map<String, String> headers, CookieStore cookies) throws IOException {
        return request("GET", url, headers, (String) null, cookies, false, false);
    }

    public static Resp postForm(String url, Map<String, String> headers, String body, CookieStore cookies) throws IOException {
        return request("POST", url, headers, body, cookies, true, false);
    }

    public static Resp postFormNoRedirect(String url, Map<String, String> headers, String body,
                                          CookieStore cookies) throws IOException {
        return request("POST", url, headers, body, cookies, false, false);
    }

    public static Resp getBytes(String url, Map<String, String> headers, CookieStore cookies) throws IOException {
        return request("GET", url, headers, (String) null, cookies, true, true);
    }

    public static Resp postBytes(String url, Map<String, String> headers, byte[] body,
                                 CookieStore cookies) throws IOException {
        return request("POST", url, headers, body, cookies, true, true);
    }
/** JS encodeURIComponent equivalent for ASCII/UTF-8. */
    public static String enc(String s) {
        if (s == null) return "";
        try {
            byte[] bytes = s.getBytes(StandardCharsets.UTF_8);
            StringBuilder sb = new StringBuilder(bytes.length * 3);
            for (byte b : bytes) {
                int c = b & 0xff;
                if ((c >= 'A' && c <= 'Z') || (c >= 'a' && c <= 'z') || (c >= '0' && c <= '9')
                        || c == '-' || c == '_' || c == '.' || c == '!' || c == '~'
                        || c == '*' || c == '\'' || c == '(' || c == ')') {
                    sb.append((char) c);
                } else {
                    sb.append('%');
                    sb.append(Character.toUpperCase(Character.forDigit((c >> 4) & 0xf, 16)));
                    sb.append(Character.toUpperCase(Character.forDigit(c & 0xf, 16)));
                }
            }
            return sb.toString();
        } catch (Exception e) {
            return s;
        }
    }

    public static String query(Map<String, String> params) {
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, String> e : params.entrySet()) {
            if (e.getValue() == null) continue;
            if (sb.length() > 0) sb.append('&');
            sb.append(enc(e.getKey())).append('=').append(enc(e.getValue()));
        }
        return sb.toString();
    }

    public static Map<String, String> map(Object... kv) {
        Map<String, String> m = new LinkedHashMap<>();
        for (int i = 0; i + 1 < kv.length; i += 2) m.put(String.valueOf(kv[i]), String.valueOf(kv[i + 1]));
        return m;
    }
}
