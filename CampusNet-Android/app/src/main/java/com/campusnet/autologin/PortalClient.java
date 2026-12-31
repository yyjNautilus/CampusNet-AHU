package com.campusnet.autologin;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.GZIPInputStream;

/**
 * 极简 HTTP 客户端, 对应 Windows 版 NetClient。
 * 不自动跟随重定向(探测门户需要读 30x 的 Location), 保留会话 Cookie。
 */
public final class PortalClient {

    public static final String UA =
            "Mozilla/5.0 (Linux; Android 13; Pixel 6) AppleWebKit/537.36 "
                    + "(KHTML, like Gecko) Chrome/124.0.0.0 Mobile Safari/537.36";

    private final Map<String, String> cookies = new HashMap<>();
    private final int timeout;

    public PortalClient() {
        this(8000);
    }

    public PortalClient(int timeoutMs) {
        this.timeout = timeoutMs;
    }

    public static final class Response {
        public final int code;
        public final String url;
        public final byte[] body;
        public final Map<String, String> headers;
        private String text;

        Response(int code, String url, byte[] body, Map<String, String> headers) {
            this.code = code;
            this.url = url;
            this.body = body;
            this.headers = headers;
        }

        public String header(String name) {
            return headers == null ? null : headers.get(name.toLowerCase());
        }

        public String bodyText() {
            if (text == null) {
                String ct = header("content-type");
                if (ct != null) {
                    String low = ct.toLowerCase();
                    if (low.contains("gb2312") || low.contains("gbk") || low.contains("gb18030")) {
                        try {
                            text = new String(body, "GB18030");
                        } catch (Exception ignore) {
                            // 落到下面的自动识别
                        }
                    }
                }
                if (text == null) text = decode(body);
            }
            return text;
        }
    }

    public Response get(String url, String referer) throws IOException {
        return request("GET", url, null, referer);
    }

    public Response post(String url, Map<String, String> data, String referer) throws IOException {
        return request("POST", url, data, referer);
    }

    private Response request(String method, String url, Map<String, String> data, String referer)
            throws IOException {
        URI uri = URI.create(url);
        HttpURLConnection conn = (HttpURLConnection) uri.toURL().openConnection();
        conn.setRequestMethod(method);
        conn.setInstanceFollowRedirects(false);
        conn.setConnectTimeout(timeout);
        conn.setReadTimeout(timeout);
        conn.setRequestProperty("User-Agent", UA);
        conn.setRequestProperty("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8");
        conn.setRequestProperty("Accept-Language", "zh-CN,zh;q=0.9");
        conn.setRequestProperty("Connection", "close");
        if (referer != null && !referer.isEmpty()) {
            conn.setRequestProperty("Referer", referer);
        }
        if (!cookies.isEmpty()) {
            StringBuilder sb = new StringBuilder();
            for (Map.Entry<String, String> e : cookies.entrySet()) {
                if (sb.length() > 0) sb.append("; ");
                sb.append(e.getKey()).append('=').append(e.getValue());
            }
            conn.setRequestProperty("Cookie", sb.toString());
        }

        byte[] payload = null;
        if (data != null && !data.isEmpty()) {
            StringBuilder form = new StringBuilder();
            for (Map.Entry<String, String> e : data.entrySet()) {
                if (form.length() > 0) form.append('&');
                form.append(URLEncoder.encode(e.getKey(), StandardCharsets.UTF_8.name()));
                form.append('=');
                form.append(URLEncoder.encode(e.getValue() == null ? "" : e.getValue(), StandardCharsets.UTF_8.name()));
            }
            payload = form.toString().getBytes(StandardCharsets.UTF_8);
            conn.setRequestProperty("Content-Type", "application/x-www-form-urlencoded");
            conn.setRequestProperty("Content-Length", String.valueOf(payload.length));
        }

        if (payload != null) {
            conn.setDoOutput(true);
            try (OutputStream os = conn.getOutputStream()) {
                os.write(payload);
            }
        }

        int code = conn.getResponseCode();
        Map<String, String> headers = new HashMap<>();
        Map<String, List<String>> raw = conn.getHeaderFields();
        if (raw != null) {
            for (Map.Entry<String, List<String>> e : raw.entrySet()) {
                if (e.getKey() == null) continue;
                List<String> vals = e.getValue();
                if (vals != null && !vals.isEmpty()) {
                    headers.put(e.getKey().toLowerCase(), vals.get(0));
                }
            }
        }
        storeCookies(raw);

        byte[] body = readBody(conn, code);
        return new Response(code, conn.getURL().toString(), body, headers);
    }

    private byte[] readBody(HttpURLConnection conn, int code) {
        InputStream is = null;
        try {
            is = (code >= 400) ? conn.getErrorStream() : conn.getInputStream();
            if (is == null) return new byte[0];
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int n;
            while ((n = is.read(buf)) != -1) {
                bos.write(buf, 0, n);
            }
            byte[] out = bos.toByteArray();
            if (out.length >= 2 && out[0] == (byte) 0x1f && out[1] == (byte) 0x8b) {
                try (GZIPInputStream gz = new GZIPInputStream(new java.io.ByteArrayInputStream(out))) {
                    bos.reset();
                    while ((n = gz.read(buf)) != -1) bos.write(buf, 0, n);
                    out = bos.toByteArray();
                } catch (IOException ignore) {
                }
            }
            return out;
        } catch (IOException e) {
            return new byte[0];
        } finally {
            if (is != null) try { is.close(); } catch (IOException ignore) { }
        }
    }

    private void storeCookies(Map<String, List<String>> raw) {
        if (raw == null) return;
        List<String> setCookies = raw.get("Set-Cookie");
        if (setCookies == null) setCookies = raw.get("set-cookie");
        if (setCookies == null) return;
        for (String sc : setCookies) {
            if (sc == null) continue;
            int semi = sc.indexOf(';');
            String pair = semi >= 0 ? sc.substring(0, semi) : sc;
            int eq = pair.indexOf('=');
            if (eq > 0) {
                cookies.put(pair.substring(0, eq).trim(), pair.substring(eq + 1).trim());
            }
        }
    }

    static String decode(byte[] b) {
        if (b == null || b.length == 0) return "";
        // 先按严格 UTF-8 解: 遇到非法字节会抛异常(老写法 new String(b, UTF_8) 不会抛, 只会变成乱码问号),
        // 抛了就说明是 GBK/GB2312 页面(安大门户就是这么返回的), 改用 GB18030 解。
        try {
            java.nio.charset.CharsetDecoder dec = StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(java.nio.charset.CodingErrorAction.REPORT)
                    .onUnmappableCharacter(java.nio.charset.CodingErrorAction.REPORT);
            return dec.decode(java.nio.ByteBuffer.wrap(b)).toString();
        } catch (Exception e) {
            try {
                return new String(b, "GB18030");
            } catch (Exception e2) {
                return new String(b, StandardCharsets.UTF_8);
            }
        }
    }
}
