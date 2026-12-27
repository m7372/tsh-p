package com.shot.premium;

import android.content.Context;
import android.content.SharedPreferences;
import android.net.Uri;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedInputStream;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.SecureRandom;
import java.security.cert.CertificateException;
import java.security.cert.X509Certificate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import javax.net.ssl.HostnameVerifier;
import javax.net.ssl.HttpsURLConnection;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLSession;
import javax.net.ssl.TrustManager;
import javax.net.ssl.X509TrustManager;

public class Engine {
    public static final String VHOST = Core.VHOST;
    private static final int MAX_PLAYLIST = 8 * 1024 * 1024;
    private static final int MAX_JSON = 24 * 1024 * 1024;
    private static final long CLOUD_TTL = 5 * 60 * 1000L;
    private static final String CLOUD_BASE = "https://alammna.us.ci/";
    private static final String MASTER_KEY_HEX = "94282f69a51c202ee37c0aa8bb5958df2dcab4378e88c5200c5cf057012d0746";
    private static final String FALLBACK_CODE = "2027";

    private static SSLContext trustAllCtx;

    private final Context ctx;
    private final SharedPreferences prefs;
    private JSONArray groups;
    private final Object lock = new Object();

    private static class Xt {
        String host, user, pass;
        Xt(String host, String user, String pass) { this.host = host; this.user = user; this.pass = pass; }
    }

    private static final Map<String, Xt> SOURCES = new LinkedHashMap<>();
    static {
        SOURCES.put("al1", new Xt("http://dana4kpro.com:8080", "HassanJari", "95f8d3d57"));
        SOURCES.put("al2", new Xt("http://a.norzro.cfd:80", "8667593288", "2505245402"));
        SOURCES.put("al3", new Xt("http://servx.pro:80", "0372625282samir", "92626267222samir"));
        SOURCES.put("al4", new Xt("http://vipxtv.net:80", "hamdye0312", "elsaqqah1222"));
        SOURCES.put("al5", new Xt("http://t77ert.top:8080", "Simo070326", "4p83XFqLdiXTzOr"));
    }

    private static final String PACKAGES_JSON = "["
            + "{\"id\":\"builtin_1\",\"name\":\"باقة | شوت بريميوم 1\",\"type\":\"soon\",\"vip\":1},"
            + "{\"id\":\"builtin_2\",\"name\":\"باقة | شوت بريميوم 2\",\"type\":\"soon\",\"vip\":2},"
            + "{\"id\":\"builtin_3\",\"name\":\"باقة | شوت بريميوم 3\",\"type\":\"soon\",\"vip\":3},"
            + "{\"id\":\"builtin_4\",\"name\":\"باقة | شوت بريميوم 4\",\"type\":\"soon\",\"vip\":4},"
            + "{\"id\":\"builtin_5\",\"name\":\"باقة | شوت بريميوم 5\",\"type\":\"soon\",\"vip\":0},"
            + "{\"id\":\"al1\",\"name\":\"باقة | شوت بريميوم 6\",\"type\":\"xtream\",\"src\":\"al1\"},"
            + "{\"id\":\"al2\",\"name\":\"باقة | شوت بريميوم 7\",\"type\":\"xtream\",\"src\":\"al2\"},"
            + "{\"id\":\"al3\",\"name\":\"باقة | شوت بريميوم 8\",\"type\":\"xtream\",\"src\":\"al3\"},"
            + "{\"id\":\"al4\",\"name\":\"باقة | شوت بريميوم 9\",\"type\":\"xtream\",\"src\":\"al4\"},"
            + "{\"id\":\"al5\",\"name\":\"باقة | شوت بريميوم 10\",\"type\":\"xtream\",\"src\":\"al5\"},"
            + "{\"id\":\"al6\",\"name\":\"باقة | شوت بريميوم 11\",\"type\":\"soon\",\"vip\":0},"
            + "{\"id\":\"alammna\",\"name\":\"باقة | شوت بريميوم 12\",\"type\":\"builtin\",\"src\":\"alammna\"}"
            + "]";

    public Engine(Context context) {
        this.ctx = context.getApplicationContext();
        this.prefs = ctx.getSharedPreferences("shot", Context.MODE_PRIVATE);
    }

    // ------------------------------------------------------------- assets

    public WebResourceResponse asset(String name, String mime) {
        try {
            InputStream in = ctx.getAssets().open(name);
            return new WebResourceResponse(mime, "utf-8", 200, "OK", corsHeaders(), in);
        } catch (Exception e) {
            return simple(404, "Not Found", "text/plain", "missing asset");
        }
    }

    private static Map<String, String> corsHeaders() {
        Map<String, String> h = new HashMap<>();
        h.put("Access-Control-Allow-Origin", "*");
        h.put("Cache-Control", "no-store");
        return h;
    }

    public WebResourceResponse json(String body) {
        try {
            byte[] b = body.getBytes("UTF-8");
            Map<String, String> h = new HashMap<>();
            h.put("Content-Type", "application/json; charset=utf-8");
            h.put("Content-Length", String.valueOf(b.length));
            h.put("Cache-Control", "no-store");
            h.put("Access-Control-Allow-Origin", "*");
            return new WebResourceResponse("application/json", "utf-8", 200, "OK", h, new ByteArrayInputStream(b));
        } catch (Exception e) {
            return simple(500, "Internal Server Error", "application/json", Core.errorJson("خطأ داخلي"));
        }
    }

    // ------------------------------------------------------- crypto/cloud

    private static byte[] hexBytes(String hex) {
        int n = hex.length() / 2;
        byte[] out = new byte[n];
        for (int i = 0; i < n; i++) {
            out[i] = (byte) Integer.parseInt(hex.substring(i * 2, i * 2 + 2), 16);
        }
        return out;
    }

    private static byte[] decryptCloud(String raw) throws Exception {
        JSONObject j = new JSONObject(raw);
        byte[] nonce = android.util.Base64.decode(j.getString("nonce"), android.util.Base64.DEFAULT);
        byte[] data = android.util.Base64.decode(j.getString("data"), android.util.Base64.DEFAULT);
        Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
        c.init(Cipher.DECRYPT_MODE, new SecretKeySpec(hexBytes(MASTER_KEY_HEX), "AES"), new GCMParameterSpec(128, nonce));
        return c.doFinal(data);
    }

    private String cloudJson(String name, boolean force) {
        String key = "cloud_" + name;
        long ts = prefs.getLong(key + "_ts", 0L);
        String cached = prefs.getString(key, null);
        if (!force && cached != null && System.currentTimeMillis() - ts < CLOUD_TTL) return cached;
        try {
            String raw = httpGetText(CLOUD_BASE + name, null, 4 * 1024 * 1024);
            String plain = new String(decryptCloud(raw), "UTF-8");
            prefs.edit().putString(key, plain).putLong(key + "_ts", System.currentTimeMillis()).apply();
            return plain;
        } catch (Exception e) {
            if (cached != null) return cached;
            return null;
        }
    }

    // ------------------------------------------------------------ session

    private String allowedRaw() {
        return prefs.getString("allowed", "");
    }

    private boolean isAllowed(String id) {
        String a = allowedRaw();
        if (a == null || a.isEmpty()) return false;
        if (a.equals("*")) return true;
        for (String s : a.split(",")) {
            if (s.trim().equals(id)) return true;
        }
        return false;
    }

    private String sessionJson() {
        JSONObject o = new JSONObject();
        try {
            String code = prefs.getString("code", "");
            o.put("activated", !code.isEmpty());
            o.put("code", code);
            o.put("allowed", allowedRaw());
            o.put("expires", prefs.getString("expires", ""));
            o.put("name", prefs.getString("sub_name", ""));
        } catch (Exception ignored) { }
        return o.toString();
    }

    private String packagesJson() {
        try {
            JSONArray src = new JSONArray(PACKAGES_JSON);
            JSONArray out = new JSONArray();
            for (int i = 0; i < src.length(); i++) {
                JSONObject p = src.getJSONObject(i);
                boolean allowed = isAllowed(p.getString("id"));
                p.put("locked", !allowed);
                if ("xtream".equals(p.optString("type"))) {
                    Xt x = SOURCES.get(p.optString("src"));
                    if (x != null) {
                        p.put("host", x.host);
                        p.put("user", x.user);
                    }
                }
                out.put(p);
            }
            return out.toString();
        } catch (Exception e) {
            return "[]";
        }
    }

    private String activate(String code) {
        try {
            if (code == null) code = "";
            code = code.trim();
            if (code.isEmpty()) return Core.errorJson("أدخل كود التفعيل");
            String codesRaw = cloudJson("codes.json", true);
            if (codesRaw == null) return Core.errorJson("تعذر الاتصال بالسيرفر");
            JSONObject codes = new JSONObject(codesRaw);
            JSONArray arr = codes.optJSONArray("codes");
            String allowed = null;
            String expires = "";
            String subName = "";
            if (arr != null) {
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject c = arr.getJSONObject(i);
                    if (!c.optBoolean("enabled", true)) continue;
                    if (!code.equalsIgnoreCase(c.optString("code"))) continue;
                    JSONArray pl = c.optJSONArray("playlists");
                    StringBuilder sb = new StringBuilder();
                    if (pl != null) {
                        for (int k = 0; k < pl.length(); k++) {
                            String v = pl.getString(k);
                            if (sb.length() > 0) sb.append(',');
                            sb.append(v);
                        }
                    }
                    if (sb.length() == 0) sb.append("*");
                    allowed = sb.toString();
                    expires = c.optString("expires_at", "");
                    subName = c.optString("name", "");
                    break;
                }
            }
            if (allowed == null) {
                String subsRaw = cloudJson("subscriptions.json", true);
                if (subsRaw != null) {
                    JSONObject subs = new JSONObject(subsRaw);
                    JSONObject sc = subs.optJSONObject("codes");
                    if (sc != null && sc.has(code)) {
                        JSONObject entry = sc.getJSONObject(code);
                        String status = entry.optString("status", "");
                        if ("active".equalsIgnoreCase(status)) {
                            allowed = "*";
                            expires = entry.optString("expires", "");
                            subName = "اشتراك بريميوم";
                        }
                    }
                }
            }
            if (code.equals(FALLBACK_CODE) && allowed == null) {
                allowed = "*";
                subName = "الكود الشامل (جميع الباقات)";
            }
            if (allowed == null) return Core.errorJson("كود التفعيل غير صحيح أو منتهي");
            prefs.edit()
                    .putString("code", code)
                    .putString("allowed", allowed)
                    .putString("expires", expires)
                    .putString("sub_name", subName)
                    .apply();
            return sessionJson();
        } catch (Exception e) {
            return Core.errorJson("فشل التحقق: " + e.getMessage());
        }
    }

    // ----------------------------------------------------------- catalog

    private JSONArray groups() throws Exception {
        synchronized (lock) {
            if (groups != null) return groups;
            String text = httpAssetText("catalog.json", MAX_JSON);
            groups = new JSONObject(text).getJSONArray("groups");
            return groups;
        }
    }

    private String httpAssetText(String name, int max) throws Exception {
        InputStream in = ctx.getAssets().open(name);
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        byte[] buf = new byte[16384];
        int n;
        long total = 0;
        while ((n = in.read(buf)) > 0) {
            total += n;
            if (total > max) break;
            bos.write(buf, 0, n);
        }
        in.close();
        return new String(bos.toByteArray(), "UTF-8");
    }

    private String builtinCats() {
        try {
            JSONArray g = groups();
            JSONArray out = new JSONArray();
            for (int i = 0; i < g.length(); i++) {
                JSONObject grp = g.getJSONObject(i);
                JSONObject o = new JSONObject();
                o.put("id", i);
                o.put("name", grp.optString("n"));
                o.put("count", grp.optJSONArray("c") == null ? 0 : grp.optJSONArray("c").length());
                out.put(o);
            }
            return out.toString();
        } catch (Exception e) {
            return Core.errorJson("تعذر تحميل مكتبة القنوات");
        }
    }

    private String builtinList(String catStr, String q, int page, int size) {
        try {
            JSONArray g = groups();
            String query = q == null ? "" : q.trim().toLowerCase(Locale.ROOT);
            JSONArray out = new JSONArray();
            int total = 0;
            int start = Math.max(0, (page - 1) * size);
            if (!query.isEmpty()) {
                for (int i = 0; i < g.length(); i++) {
                    JSONObject grp = g.getJSONObject(i);
                    JSONArray chs = grp.optJSONArray("c");
                    if (chs == null) continue;
                    for (int k = 0; k < chs.length(); k++) {
                        JSONObject ch = chs.getJSONObject(k);
                        if (!ch.optString("n").toLowerCase(Locale.ROOT).contains(query)) continue;
                        if (total >= start && out.length() < size) {
                            JSONObject o = copyCh(ch);
                            o.put("group", grp.optString("n"));
                            out.put(o);
                        }
                        total++;
                    }
                }
            } else {
                int cat = parseInt(catStr, 0);
                if (cat < 0 || cat >= g.length()) cat = 0;
                JSONObject grp = g.getJSONObject(cat);
                JSONArray chs = grp.optJSONArray("c");
                if (chs != null) {
                    total = chs.length();
                    for (int k = start; k < chs.length() && out.length() < size; k++) {
                        out.put(copyCh(chs.getJSONObject(k)));
                    }
                }
            }
            JSONObject res = new JSONObject();
            res.put("total", total);
            res.put("page", page);
            res.put("size", size);
            res.put("items", out);
            return res.toString();
        } catch (Exception e) {
            return Core.errorJson("تعذر تحميل القنوات");
        }
    }

    private static JSONObject copyCh(JSONObject ch) throws Exception {
        JSONObject o = new JSONObject();
        o.put("n", ch.optString("n"));
        o.put("u", ch.optString("u"));
        String logo = ch.optString("l", "");
        if (!logo.isEmpty()) o.put("l", logo);
        return o;
    }

    // ----------------------------------------------------------- xtream

    private static String xtBase(Xt x) {
        String h = x.host;
        if (!h.startsWith("http://") && !h.startsWith("https://")) h = "http://" + h;
        while (h.endsWith("/")) h = h.substring(0, h.length() - 1);
        return h;
    }

    private String xtreamApi(String src, String action, String extra) {
        Xt x = SOURCES.get(src);
        if (x == null) return Core.errorJson("مصدر غير معروف");
        try {
            String url = xtBase(x) + "/player_api.php?username=" + Core.enc(x.user) + "&password=" + Core.enc(x.pass);
            if (action != null && !action.isEmpty()) url += "&action=" + Core.enc(action);
            if (extra != null && !extra.isEmpty()) url += extra;
            String body = httpGetText(url, null, MAX_JSON);
            if (body == null || body.trim().isEmpty()) return Core.errorJson("المصدر لا يستجيب حالياً");
            body = body.trim();
            if (!(body.startsWith("{") || body.startsWith("["))) return Core.errorJson("استجابة غير صالحة من المصدر");
            return body;
        } catch (Exception e) {
            return Core.errorJson("تعذر الوصول إلى المصدر: " + e.getMessage());
        }
    }

    private String xtreamSearch(String src, String q) {
        try {
            String query = q == null ? "" : q.trim().toLowerCase(Locale.ROOT);
            if (query.isEmpty()) return Core.errorJson("أدخل كلمة البحث");
            Xt x = SOURCES.get(src);
            if (x == null) return Core.errorJson("مصدر غير معروف");
            JSONArray live = filterStreams(fetchArr(src, "get_live_streams", null), query, "live", 60);
            JSONArray vod = filterStreams(fetchArr(src, "get_vod_streams", null), query, "vod", 60);
            JSONArray series = filterStreams(fetchArr(src, "get_series", null), query, "series", 60);
            JSONObject res = new JSONObject();
            res.put("live", live);
            res.put("vod", vod);
            res.put("series", series);
            return res.toString();
        } catch (Exception e) {
            return Core.errorJson("فشل البحث: " + e.getMessage());
        }
    }

    private JSONArray fetchArr(String src, String action, String cat) throws Exception {
        Xt x = SOURCES.get(src);
        String url = xtBase(x) + "/player_api.php?username=" + Core.enc(x.user) + "&password=" + Core.enc(x.pass)
                + "&action=" + Core.enc(action);
        if (cat != null && !cat.isEmpty()) url += "&category_id=" + Core.enc(cat);
        String body = httpGetText(url, null, MAX_JSON);
        if (body == null || body.trim().isEmpty()) return new JSONArray();
        return new JSONArray(body.trim());
    }

    private static JSONArray filterStreams(JSONArray arr, String q, String kind, int limit) {
        JSONArray out = new JSONArray();
        if (arr == null) return out;
        for (int i = 0; i < arr.length() && out.length() < limit; i++) {
            JSONObject s = arr.optJSONObject(i);
            if (s == null) continue;
            String name = s.optString("name", "");
            if (!name.toLowerCase(Locale.ROOT).contains(q)) continue;
            try {
                JSONObject o = new JSONObject();
                o.put("name", name);
                if ("live".equals(kind)) {
                    o.put("id", s.optString("stream_id", ""));
                    o.put("icon", s.optString("stream_icon", ""));
                    o.put("cat", s.optString("category_id", ""));
                } else if ("vod".equals(kind)) {
                    o.put("id", s.optString("stream_id", ""));
                    o.put("icon", s.optString("stream_icon", ""));
                    o.put("cat", s.optString("category_id", ""));
                    o.put("ext", s.optString("container_extension", "mp4"));
                } else {
                    o.put("id", s.optString("series_id", ""));
                    o.put("icon", s.optString("cover", ""));
                    o.put("cat", s.optString("category_id", ""));
                    o.put("plot", s.optString("plot", ""));
                }
                out.put(o);
            } catch (Exception ignored) { }
        }
        return out;
    }

    private String xtreamPlay(String src, String kind, String id, String ext) {
        try {
            Xt x = SOURCES.get(src);
            if (x == null) return Core.errorJson("مصدر غير معروف");
            if (id == null || id.isEmpty()) return Core.errorJson("معرف غير صالح");
            String target;
            String base = xtBase(x);
            if ("live".equals(kind)) {
                String e = (ext == null || ext.isEmpty()) ? "m3u8" : ext;
                target = base + "/live/" + Core.enc(x.user) + "/" + Core.enc(x.pass) + "/" + id + "." + e;
            } else if ("movie".equals(kind)) {
                String e = (ext == null || ext.isEmpty()) ? "mp4" : ext;
                target = base + "/movie/" + Core.enc(x.user) + "/" + Core.enc(x.pass) + "/" + id + "." + e;
            } else {
                String e = (ext == null || ext.isEmpty()) ? "mp4" : ext;
                target = base + "/series/" + Core.enc(x.user) + "/" + Core.enc(x.pass) + "/" + id + "." + e;
            }
            JSONObject o = new JSONObject();
            o.put("url", "/proxy?u=" + Core.enc(target) + "&s=" + Core.enc(src));
            return o.toString();
        } catch (Exception e) {
            return Core.errorJson("فشل تجهيز الرابط");
        }
    }

    // ------------------------------------------------------------- api

    public WebResourceResponse handleApi(String path, Uri u) {
        try {
            if (path.equals("/api/ping")) return json("{\"ok\":true,\"app\":\"shotpremium\"}");
            if (path.equals("/api/meta")) return json("{\"name\":\"" + Core.jsonStr(Core.APP_NAME) + "\",\"version\":\"1.0\"}");
            if (path.equals("/api/bootstrap")) {
                JSONObject o = new JSONObject();
                o.put("app", Core.APP_NAME);
                o.put("version", "1.0");
                o.put("packages", new JSONArray(packagesJson()));
                o.put("session", new JSONObject(sessionJson()));
                return json(o.toString());
            }
            if (path.equals("/api/activate")) {
                return json(activate(u.getQueryParameter("code")));
            }
            if (path.equals("/api/logout")) {
                prefs.edit().remove("code").remove("allowed").remove("expires").remove("sub_name").apply();
                return json(sessionJson());
            }
            if (path.equals("/api/builtin/cats")) return json(builtinCats());
            if (path.equals("/api/builtin/list")) {
                return json(builtinList(u.getQueryParameter("cat"), u.getQueryParameter("q"),
                        parseInt(u.getQueryParameter("page"), 1), clamp(parseInt(u.getQueryParameter("size"), 60), 1, 200)));
            }
            if (path.equals("/api/play")) {
                return json(xtreamPlay(u.getQueryParameter("src"), u.getQueryParameter("kind"),
                        u.getQueryParameter("id"), u.getQueryParameter("ext")));
            }
            if (path.equals("/api/x")) {
                String src = u.getQueryParameter("src");
                String action = u.getQueryParameter("action");
                String cat = u.getQueryParameter("cat");
                String id = u.getQueryParameter("id");
                String q = u.getQueryParameter("q");
                if ("search".equals(action)) return json(xtreamSearch(src, q));
                if (action == null || action.isEmpty()) return json(Core.errorJson("إجراء غير محدد"));
                StringBuilder extra = new StringBuilder();
                if (cat != null && !cat.isEmpty()) extra.append("&category_id=").append(Core.enc(cat));
                if (id != null && !id.isEmpty()) extra.append("&series_id=").append(Core.enc(id));
                if ("get_short_epg".equals(action)) {
                    extra.setLength(0);
                    extra.append("&stream_id=").append(Core.enc(id == null ? "" : id));
                    String lim = u.getQueryParameter("limit");
                    if (lim != null && !lim.isEmpty()) extra.append("&limit=").append(Core.enc(lim));
                }
                return json(xtreamApi(src, action, extra.toString()));
            }
            return json(Core.errorJson("مسار غير معروف"));
        } catch (Exception e) {
            return json(Core.errorJson(String.valueOf(e.getMessage())));
        }
    }

    private static int parseInt(String s, int d) {
        if (s == null) return d;
        try { return Integer.parseInt(s.trim()); } catch (Exception e) { return d; }
    }

    private static int clamp(int v, int lo, int hi) {
        return v < lo ? lo : (v > hi ? hi : v);
    }

    // ---------------------------------------------------------- http

    private static class Upstream {
        HttpURLConnection conn;
        int code;
        String finalUrl;
        String contentType;
        InputStream stream;
    }

    private static synchronized SSLContext trustAll() {
        if (trustAllCtx == null) {
            try {
                TrustManager[] tm = new TrustManager[]{new X509TrustManager() {
                    public void checkClientTrusted(X509Certificate[] chain, String authType) throws CertificateException { }
                    public void checkServerTrusted(X509Certificate[] chain, String authType) throws CertificateException { }
                    public X509Certificate[] getAcceptedIssuers() { return new X509Certificate[0]; }
                }};
                SSLContext sc = SSLContext.getInstance("TLS");
                sc.init(null, tm, new SecureRandom());
                trustAllCtx = sc;
            } catch (Exception e) {
                trustAllCtx = null;
            }
        }
        return trustAllCtx;
    }

    private static final HostnameVerifier ALLOW_HOSTS = new HostnameVerifier() {
        public boolean verify(String hostname, SSLSession session) { return true; }
    };

    private static Upstream fetch(String target, Map<String, String> headers, String range) throws Exception {
        String cur = target;
        String lastErr = null;
        for (int hop = 0; hop < 7; hop++) {
            HttpURLConnection c = null;
            try {
                c = (HttpURLConnection) new URL(cur).openConnection();
                if (c instanceof HttpsURLConnection) {
                    SSLContext sc = trustAll();
                    if (sc != null) ((HttpsURLConnection) c).setSSLSocketFactory(sc.getSocketFactory());
                    ((HttpsURLConnection) c).setHostnameVerifier(ALLOW_HOSTS);
                }
                c.setInstanceFollowRedirects(false);
                c.setConnectTimeout(15000);
                c.setReadTimeout(30000);
                c.setUseCaches(false);
                for (Map.Entry<String, String> e : headers.entrySet()) {
                    try { c.setRequestProperty(e.getKey(), e.getValue()); } catch (Exception ignored) { }
                }
                c.setRequestProperty("Accept-Encoding", "identity");
                if (range != null && !range.isEmpty()) c.setRequestProperty("Range", range);
                c.setRequestProperty("Connection", "close");
                int code = c.getResponseCode();
                if (code == 301 || code == 302 || code == 303 || code == 307 || code == 308) {
                    String loc = c.getHeaderField("Location");
                    if (loc != null && !loc.isEmpty()) {
                        String next = Core.resolve(cur, loc);
                        c.disconnect();
                        cur = next;
                        continue;
                    }
                }
                Upstream up = new Upstream();
                up.conn = c;
                up.code = code;
                up.finalUrl = cur;
                String ct = c.getContentType();
                up.contentType = ct == null ? "" : ct;
                InputStream in = code >= 400 ? c.getErrorStream() : c.getInputStream();
                if (in == null) in = new ByteArrayInputStream(new byte[0]);
                up.stream = in;
                return up;
            } catch (Exception e) {
                lastErr = e.getClass().getSimpleName() + (e.getMessage() == null ? "" : ": " + e.getMessage());
                if (c != null) {
                    try { c.disconnect(); } catch (Exception ignored) { }
                }
                if (hop >= 1) break;
            }
        }
        throw new IOException(lastErr == null ? "فشل الاتصال" : lastErr);
    }

    private static String httpGetText(String url, Map<String, String> headers, int max) throws Exception {
        Map<String, String> h = headers == null ? new TreeMap<>(String.CASE_INSENSITIVE_ORDER) : new TreeMap<>(headers);
        if (!h.containsKey("User-Agent")) h.put("User-Agent", Core.DEFAULT_UA);
        Upstream up = fetch(url, h, null);
        try {
            BufferedInputStream bin = new BufferedInputStream(up.stream, 16384);
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            byte[] buf = new byte[16384];
            int n;
            int total = 0;
            while ((n = bin.read(buf)) > 0) {
                total += n;
                if (total > max) break;
                bos.write(buf, 0, n);
            }
            bin.close();
            if (up.code >= 400) throw new IOException("HTTP " + up.code);
            return new String(bos.toByteArray(), "UTF-8");
        } finally {
            try { up.conn.disconnect(); } catch (Exception ignored) { }
        }
    }

    private static boolean looksLikeM3u8(byte[] head, int n) {
        if (n <= 0) return false;
        try {
            String s = new String(head, 0, n, "UTF-8");
            int i = 0;
            while (i < s.length() && (s.charAt(i) == '\uFEFF' || s.charAt(i) == ' ' || s.charAt(i) == '\n' || s.charAt(i) == '\r' || s.charAt(i) == '\t')) i++;
            String rest = s.substring(i);
            return rest.startsWith("#EXTM3U") || rest.startsWith("#EXT-X");
        } catch (Exception e) {
            return false;
        }
    }

    private static int readHead(InputStream in, byte[] buf) throws IOException {
        int total = 0;
        while (total < buf.length) {
            int n = in.read(buf, total, buf.length - total);
            if (n < 0) break;
            total += n;
        }
        return total;
    }

    private static String readAllText(InputStream in, int max) throws IOException {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        byte[] buf = new byte[16384];
        int n;
        int total = 0;
        while ((n = in.read(buf)) > 0) {
            total += n;
            if (total > max) break;
            bos.write(buf, 0, n);
        }
        return new String(bos.toByteArray(), "UTF-8");
    }

    private static String reason(int code) {
        switch (code) {
            case 200: return "OK";
            case 206: return "Partial Content";
            case 301: return "Moved Permanently";
            case 302: return "Found";
            case 304: return "Not Modified";
            case 400: return "Bad Request";
            case 401: return "Unauthorized";
            case 403: return "Forbidden";
            case 404: return "Not Found";
            case 405: return "Method Not Allowed";
            case 416: return "Range Not Satisfiable";
            case 429: return "Too Many Requests";
            case 500: return "Internal Server Error";
            case 502: return "Bad Gateway";
            case 503: return "Service Unavailable";
            case 504: return "Gateway Timeout";
            default: return "Status " + code;
        }
    }

    public WebResourceResponse simple(int code, String reason, String mime, String body) {
        try {
            byte[] b = body == null ? new byte[0] : body.getBytes("UTF-8");
            Map<String, String> h = new HashMap<>();
            h.put("Content-Type", mime + "; charset=utf-8");
            h.put("Content-Length", String.valueOf(b.length));
            h.put("Access-Control-Allow-Origin", "*");
            h.put("Cache-Control", "no-store");
            return new WebResourceResponse(mime, "utf-8", code, reason, h, new ByteArrayInputStream(b));
        } catch (Exception e) {
            return new WebResourceResponse("text/plain", "utf-8", 500, "Error", new HashMap<String, String>(), new ByteArrayInputStream(new byte[0]));
        }
    }

    // --------------------------------------------------------------- proxy

    public WebResourceResponse handleProxy(WebResourceRequest request, Uri u) {
        String uParam = u.getQueryParameter("u");
        if (uParam == null || !(uParam.startsWith("http://") || uParam.startsWith("https://"))) {
            return simple(400, "Bad Request", "text/plain", "رابط غير صالح");
        }
        String src = u.getQueryParameter("s");
        String suffix = "&s=" + Core.enc(src == null ? "" : src);
        Map<String, String> headers = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        headers.put("User-Agent", Core.DEFAULT_UA);
        String ref = u.getQueryParameter("ref");
        if (ref != null && !ref.isEmpty()) headers.put("Referer", ref);
        String ua = u.getQueryParameter("ua");
        if (ua != null && !ua.isEmpty()) headers.put("User-Agent", ua);
        String ck = u.getQueryParameter("ck");
        if (ck != null && !ck.isEmpty()) headers.put("Cookie", ck);
        String org = u.getQueryParameter("org");
        if (org != null && !org.isEmpty()) headers.put("Origin", org);
        headers.put("Accept", "*/*");

        Map<String, String> reqH = request == null ? null : request.getRequestHeaders();
        String range = null;
        if (reqH != null) {
            for (Map.Entry<String, String> e : reqH.entrySet()) {
                if (e.getKey() != null && e.getKey().equalsIgnoreCase("range")) { range = e.getValue(); break; }
            }
        }

        Upstream up = null;
        try {
            up = fetch(uParam, headers, range);
            String lowType = up.contentType.toLowerCase(Locale.ROOT);
            BufferedInputStream bin = new BufferedInputStream(up.stream, 16384);
            bin.mark(64);
            byte[] head = new byte[24];
            int hn = readHead(bin, head);
            bin.reset();
            boolean hls = up.code < 400 && (lowType.contains("mpegurl") || lowType.contains("m3u8") || looksLikeM3u8(head, hn));

            if (hls) {
                String text = readAllText(bin, MAX_PLAYLIST);
                try { bin.close(); } catch (Exception ignored) { }
                try { up.conn.disconnect(); } catch (Exception ignored) { }
                String rewritten = Core.rewriteM3u8(text, up.finalUrl, suffix);
                byte[] b = rewritten.getBytes("UTF-8");
                Map<String, String> h = new HashMap<>();
                h.put("Content-Type", "application/vnd.apple.mpegurl; charset=utf-8");
                h.put("Content-Length", String.valueOf(b.length));
                h.put("Cache-Control", "no-store");
                h.put("Access-Control-Allow-Origin", "*");
                return new WebResourceResponse("application/vnd.apple.mpegurl", "utf-8", 200, "OK", h, new ByteArrayInputStream(b));
            }

            String mime = up.contentType;
            if (mime == null || mime.isEmpty() || mime.contains(";")) {
                String baseMime = mime == null ? "" : mime;
                int semi = baseMime.indexOf(';');
                if (semi >= 0) baseMime = baseMime.substring(0, semi);
                mime = baseMime.trim();
            }
            if (mime.isEmpty()) mime = guessMime(uParam);
            Map<String, String> h = new HashMap<>();
            h.put("Content-Type", up.contentType != null && !up.contentType.isEmpty() ? up.contentType : mime);
            String len = up.conn.getHeaderField("Content-Length");
            if (len != null) h.put("Content-Length", len);
            String cr = up.conn.getHeaderField("Content-Range");
            if (cr != null) h.put("Content-Range", cr);
            String ar = up.conn.getHeaderField("Accept-Ranges");
            h.put("Accept-Ranges", ar != null ? ar : "bytes");
            String etag = up.conn.getHeaderField("ETag");
            if (etag != null) h.put("ETag", etag);
            String lm = up.conn.getHeaderField("Last-Modified");
            if (lm != null) h.put("Last-Modified", lm);
            h.put("Access-Control-Allow-Origin", "*");
            if (up.code == 200 || up.code == 206) h.put("Cache-Control", "no-store");
            final HttpURLConnection connRef = up.conn;
            InputStream wrapped = new FilterInputStream(bin) {
                public void close() throws IOException {
                    try { super.close(); } catch (Exception ignored) { }
                    try { connRef.disconnect(); } catch (Exception ignored) { }
                }
            };
            return new WebResourceResponse(mime, null, up.code, reason(up.code), h, wrapped);
        } catch (Exception e) {
            if (up != null) {
                try { if (up.stream != null) up.stream.close(); } catch (Exception ignored) { }
                try { if (up.conn != null) up.conn.disconnect(); } catch (Exception ignored) { }
            }
            String msg = e.getMessage();
            if (msg == null) msg = e.getClass().getSimpleName();
            return simple(502, "Bad Gateway", "text/plain", "تعذر الوصول إلى المصدر: " + msg);
        }
    }

    private static String guessMime(String url) {
        String p = url.toLowerCase(Locale.ROOT);
        int q = p.indexOf('?');
        if (q >= 0) p = p.substring(0, q);
        if (p.endsWith(".mp3")) return "audio/mpeg";
        if (p.endsWith(".mp4")) return "video/mp4";
        if (p.endsWith(".ts")) return "video/mp2t";
        if (p.endsWith(".m3u8")) return "application/vnd.apple.mpegurl";
        return "application/octet-stream";
    }
}
