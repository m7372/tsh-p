package com.shot.premium;

import java.io.UnsupportedEncodingException;
import java.net.URLEncoder;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class Core {
    public static final String VHOST = "app.shot";
    public static final String APP_NAME = "شوت بريميوم";
    public static final String DEFAULT_UA = "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36";

    private static final Pattern URI_ATTR = Pattern.compile("URI=\"([^\"]*)\"");

    private Core() { }

    public static String enc(String s) {
        try {
            return URLEncoder.encode(s, "UTF-8").replace("+", "%20");
        } catch (UnsupportedEncodingException e) {
            return s;
        }
    }

    public static String resolve(String base, String ref) {
        try {
            return new java.net.URI(base).resolve(ref).toString();
        } catch (Exception e) {
            try {
                if (ref.startsWith("http://") || ref.startsWith("https://")) return ref;
                if (ref.startsWith("//")) {
                    int i = base.indexOf("://");
                    String scheme = i > 0 ? base.substring(0, i) : "http";
                    return scheme + ":" + ref;
                }
                if (ref.startsWith("/")) {
                    int i = base.indexOf("://");
                    int slash = base.indexOf('/', i + 3);
                    return slash > 0 ? base.substring(0, slash) + ref : base + ref;
                }
                int q = base.indexOf('?');
                String clean = q >= 0 ? base.substring(0, q) : base;
                int slash = clean.lastIndexOf('/');
                return slash > 0 ? clean.substring(0, slash + 1) + ref : clean + "/" + ref;
            } catch (Exception ignored) {
                return ref;
            }
        }
    }

    public static String rewriteM3u8(String text, String baseUrl, String suffix) {
        StringBuilder sb = new StringBuilder(text.length() + 256);
        String[] lines = text.split("\n", -1);
        for (int n = 0; n < lines.length; n++) {
            String line = lines[n];
            if (n > 0) sb.append("\n");
            String s = line.trim();
            if (s.isEmpty()) { sb.append(line); continue; }
            if (s.startsWith("#")) {
                if (s.contains("URI=\"")) {
                    Matcher m = URI_ATTR.matcher(line);
                    StringBuffer out = new StringBuffer();
                    while (m.find()) {
                        String raw = m.group(1);
                        String low = raw.toLowerCase(Locale.ROOT);
                        String rep = raw;
                        if (!raw.isEmpty() && !low.startsWith("data:") && !low.startsWith("skd:") && !low.startsWith("blob:")) {
                            String abs = resolve(baseUrl, raw);
                            if (abs.startsWith("http://") || abs.startsWith("https://")) {
                                rep = "/proxy?u=" + enc(abs) + suffix;
                            }
                        }
                        m.appendReplacement(out, Matcher.quoteReplacement("URI=\"" + rep + "\""));
                    }
                    m.appendTail(out);
                    sb.append(out);
                } else {
                    sb.append(line);
                }
            } else {
                String abs = resolve(baseUrl, s);
                if (abs.startsWith("http://") || abs.startsWith("https://")) {
                    sb.append("/proxy?u=").append(enc(abs)).append(suffix);
                } else {
                    sb.append(line);
                }
            }
        }
        return sb.toString();
    }

    public static String jsonStr(String s) {
        if (s == null) return "";
        StringBuilder sb = new StringBuilder(s.length() + 16);
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '"': sb.append("\\\""); break;
                case '\\': sb.append("\\\\"); break;
                case '\n': sb.append("\\n"); break;
                case '\r': sb.append("\\r"); break;
                case '\t': sb.append("\\t"); break;
                case '\b': sb.append("\\b"); break;
                case '\f': sb.append("\\f"); break;
                default:
                    if (c < 0x20) sb.append(String.format("\\u%04x", (int) c));
                    else sb.append(c);
            }
        }
        return sb.toString();
    }

    public static String errorJson(String msg) {
        return "{\"ok\":false,\"error\":\"" + jsonStr(msg == null ? "خطأ" : msg) + "\"}";
    }
}
