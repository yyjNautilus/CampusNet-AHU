package com.campusnet.autologin;

import android.util.Base64;

import org.json.JSONArray;
import org.json.JSONObject;

import java.net.URI;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 门户探测与登录核心, 逐段对应 Windows 版 campus_net.py。
 * 不含任何安卓系统 API, 便于在本地用 JVM 单元测试协议分支。
 */
public final class PortalEngine {

    private PortalEngine() {
    }

    static final List<String> DRCOM_MARKERS = Arrays.asList(
            "dr.com", "drcom", "doctorcom", "哆点", "dodot", "webloginid",
            "authloginpath", "acsetting", "authuserfield");

    static final List<String> DEFAULT_PROBES = Arrays.asList(
            "http://wifi.vivo.com.cn/generate_204",
            "http://www.msftconnecttest.com/redirect",
            "http://captive.apple.com/hotspot-detect.html",
            "http://detectportal.firefox.com/success.txt");

    static final Map<Integer, String> DRCOM_RET_TEXT = new HashMap<>();
    static {
        DRCOM_RET_TEXT.put(0, "成功");
        DRCOM_RET_TEXT.put(1, "账号或密码不对");
        DRCOM_RET_TEXT.put(2, "该 IP 已经在线");
        DRCOM_RET_TEXT.put(3, "系统忙");
        DRCOM_RET_TEXT.put(4, "未知错误");
        DRCOM_RET_TEXT.put(5, "REQ_CHALLENGE 失败");
        DRCOM_RET_TEXT.put(6, "REQ_CHALLENGE 超时");
        DRCOM_RET_TEXT.put(7, "认证失败");
        DRCOM_RET_TEXT.put(8, "认证超时");
        DRCOM_RET_TEXT.put(9, "下线失败");
        DRCOM_RET_TEXT.put(10, "下线超时");
        DRCOM_RET_TEXT.put(11, "其他错误");
    }

    // ------------------------------------------------------------------
    // 配置快照
    // ------------------------------------------------------------------

    public static final class Cfg {
        public String username = "";
        public String password = "";
        public String accountSuffix = "";
        public String portalType = "auto";
        public String probeUrls = "";
        public String loginUrl = "";
        public String userField = "";
        public String passField = "";
        public String passEncode = "base64";
        public String extraFields = "";

        public List<String> probeList() {
            List<String> out = new ArrayList<>();
            if (probeUrls != null) {
                for (String s : probeUrls.split(",")) {
                    if (!s.trim().isEmpty()) out.add(s.trim());
                }
            }
            if (out.isEmpty()) out.addAll(DEFAULT_PROBES);
            return out;
        }
    }

    public static final class Input {
        public final String name;
        public final String type;
        public final String value;
        public Input(String name, String type, String value) {
            this.name = name; this.type = type; this.value = value;
        }
    }

    public static final class Form {
        public String action;
        public String method;
        public List<Input> inputs = new ArrayList<>();
    }

    public static final class PortalInfo {
        public String loginUrl;
        public String type = "generic";
        public String pageUrl;
        public Form form;
        public Map<String, Object> drcom;
        public String fatal;
    }

    public static final class LoginRequest {
        public String url;
        public Map<String, String> data = new LinkedHashMap<>();
        public String method = "POST";
    }

    // ------------------------------------------------------------------
    // 基础工具
    // ------------------------------------------------------------------

    static String enc(String s) {
        try {
            return URLEncoder.encode(s == null ? "" : s, StandardCharsets.UTF_8.name());
        } catch (Exception e) {
            return s == null ? "" : s;
        }
    }

    static String dec(String s) {
        try {
            return URLDecoder.decode(s == null ? "" : s, StandardCharsets.UTF_8.name());
        } catch (Exception e) {
            return s == null ? "" : s;
        }
    }

    static Map<String, String> parseQuery(String url) {
        Map<String, String> m = new LinkedHashMap<>();
        if (url == null) return m;
        int q = url.indexOf('?');
        if (q < 0) return m;
        String frag = url.substring(q + 1);
        int h = frag.indexOf('#');
        if (h >= 0) frag = frag.substring(0, h);
        for (String pair : frag.split("&")) {
            if (pair.isEmpty()) continue;
            int eq = pair.indexOf('=');
            String k = eq > 0 ? dec(pair.substring(0, eq)) : dec(pair);
            String v = eq > 0 ? dec(pair.substring(eq + 1)) : "";
            m.put(k.toLowerCase(), v);
        }
        return m;
    }

    static String resolve(String base, String action) {
        if (action == null || action.isEmpty()) return base;
        if (action.startsWith("http://") || action.startsWith("https://")) return action;
        try {
            return URI.create(base).resolve(action).toString();
        } catch (Exception e) {
            return action.startsWith("/") ? hostRoot(base) + action : base;
        }
    }

    private static String hostRoot(String url) {
        try {
            URI u = URI.create(url);
            String port = u.getPort() == -1 ? "" : ":" + u.getPort();
            return u.getScheme() + "://" + u.getHost() + port;
        } catch (Exception e) {
            return "";
        }
    }

    static String jsVar(String text, String name, String def) {
        Pattern p = Pattern.compile(
                "\\b" + Pattern.quote(name) + "\\s*=\\s*['\"]?([^'\"\\s;]*)['\"]?\\s*;",
                Pattern.CASE_INSENSITIVE);
        Matcher m = p.matcher(text == null ? "" : text);
        return m.find() ? m.group(1) : def;
    }

    static boolean looksLikeLoginPage(String text) {
        String t = (text == null ? "" : text).toLowerCase();
        if (t.contains("eportal") || t.contains("drcom") || t.contains("dr.com") || t.contains("认证成功页")) {
            return true;
        }
        String[] keys = {"登录", "登陆", "认证", "login", "password", "密码", "账号"};
        int hits = 0;
        for (String k : keys) {
            if (t.contains(k.toLowerCase())) hits++;
        }
        return hits >= 2;
    }

    static String encodePassword(String pwd, String mode) {
        if (pwd == null || pwd.isEmpty()) return "";
        if ("raw".equals(mode)) return pwd;
        if ("urlencode".equals(mode)) return enc(pwd);
        return Base64.encodeToString(pwd.getBytes(StandardCharsets.UTF_8), Base64.NO_WRAP);
    }

    static Map<String, String> parseExtraFields(String text) {
        Map<String, String> out = new LinkedHashMap<>();
        if (text == null) return out;
        for (String part : text.split(",")) {
            part = part.trim();
            if (part.isEmpty() || !part.contains("=")) continue;
            int eq = part.indexOf('=');
            out.put(part.substring(0, eq).trim(), part.substring(eq + 1).trim());
        }
        return out;
    }

    // ------------------------------------------------------------------
    // 联网探测 / 门户探测
    // ------------------------------------------------------------------

    public static final class NetState {
        public boolean online;
        public String redirect;
    }

    public static NetState checkInternet(PortalClient client, Cfg cfg) {
        NetState st = new NetState();
        for (String url : cfg.probeList()) {
            PortalClient.Response r;
            try {
                r = client.get(url, null);
            } catch (Exception e) {
                continue;
            }
            if (r.code == 301 || r.code == 302 || r.code == 303 || r.code == 307 || r.code == 308) {
                String loc = r.header("Location");
                if (loc != null && !loc.isEmpty()) {
                    st.online = false;
                    st.redirect = loc;
                    return st;
                }
                continue;
            }
            if (r.code == 204) {
                st.online = true;
                return st;
            }
            if (r.code == 200) {
                String body = r.bodyText();
                if (looksLikeLoginPage(body)) {
                    st.online = false;
                    st.redirect = r.url;
                    return st;
                }
                st.online = true;
                return st;
            }
        }
        return st;
    }

    public static PortalInfo detectPortal(PortalClient client, Cfg cfg) {
        for (String url : cfg.probeList()) {
            PortalClient.Response r;
            try {
                r = client.get(url, null);
            } catch (Exception e) {
                continue;
            }
            if (r.code == 301 || r.code == 302 || r.code == 303 || r.code == 307 || r.code == 308) {
                String loc = r.header("Location");
                if (loc != null && !loc.isEmpty()) return analyzePortal(client, loc);
            } else if (r.code == 200) {
                if (looksLikeLoginPage(r.bodyText())) return analyzePortal(client, r.url);
                return null; // 能直接上网
            } else if (r.code == 204) {
                return null;
            }
        }
        return null;
    }

    static PortalInfo analyzePortal(PortalClient client, String loginUrl) {
        PortalInfo info = new PortalInfo();
        info.loginUrl = loginUrl;
        info.pageUrl = loginUrl;
        String page = "";
        try {
            PortalClient.Response r = client.get(loginUrl, null);
            page = r.bodyText();
            info.pageUrl = r.url;
        } catch (Exception e) {
            LogStore.get().warn("门户页面获取异常: " + e.getMessage());
        }
        String low = (loginUrl + " " + page).toLowerCase();
        boolean drcomMarker = false;
        for (String m : DRCOM_MARKERS) {
            if (low.contains(m)) { drcomMarker = true; break; }
        }
        if (drcomMarker) {
            info.type = "drcom";
            info.drcom = parseDrcomPage(page, info.pageUrl);
        } else if (low.contains("eportal")) {
            info.type = "srun";
        } else if (low.contains("drcom")) {
            info.type = "drcom";
            info.drcom = parseDrcomPage(page, info.pageUrl);
        }
        info.form = parseForm(page, info.pageUrl);
        return info;
    }

    // ------------------------------------------------------------------
    // Dr.COM 页面解析
    // ------------------------------------------------------------------

    @SuppressWarnings("unchecked")
    static Map<String, Object> parseDrcomPage(String pageHtml, String pageUrl) {
        Map<String, Object> d = new LinkedHashMap<>();
        Map<String, String> q = parseQuery(pageUrl);
        URI u;
        String host = "";
        int port = -1;
        try {
            u = URI.create(pageUrl == null ? "" : pageUrl);
            host = u.getHost() == null ? "" : u.getHost();
            port = u.getPort();
        } catch (Exception ignore) {
            u = null;
        }

        String server = firstNonEmpty(jsVar(pageHtml, "authloginIP", ""), jsVar(pageHtml, "v4serip", ""), host);
        String portStr = jsVar(pageHtml, "authloginport", "");
        if (portStr.isEmpty() || "0".equals(portStr)) {
            portStr = port == -1 ? "801" : String.valueOf(port);
        }
        String scheme = "1".equals(jsVar(pageHtml, "enHttps", "0")) ? "https" : "http";
        if (server.startsWith("http://") || server.startsWith("https://")) {
            try {
                URI sp = URI.create(server);
                scheme = sp.getScheme() == null ? scheme : sp.getScheme();
                server = sp.getHost() == null ? host : sp.getHost();
                if (portStr.isEmpty() || "0".equals(portStr)) {
                    portStr = sp.getPort() == -1 ? "801" : String.valueOf(sp.getPort());
                }
            } catch (Exception ignore) {
            }
        }

        List<String> bases = new ArrayList<>();
        final String fScheme = scheme;
        final String fPort = portStr;
        java.util.function.Consumer<String> addBase = h -> {
            if (h == null || h.isEmpty()) return;
            String b = fScheme + "://" + h + ":" + fPort + "/eportal/";
            if (!bases.contains(b)) bases.add(b);
        };
        addBase.accept(server);
        addBase.accept(host);
        // 801/80 兜底
        if (!server.isEmpty()) {
            String b801 = fScheme + "://" + server + ":801/eportal/";
            String b80 = fScheme + "://" + server + ":80/eportal/";
            if (!bases.contains(b801)) bases.add(b801);
            if (!bases.contains(b80)) bases.add(b80);
        }

        String userIp = firstNonEmpty(q.get("wlanuserip"), q.get("userip"), q.get("wlan_user_ip"),
                jsVar(pageHtml, "v46ip", ""), jsVar(pageHtml, "ss5", ""));
        String acIp = firstNonEmpty(q.get("wlanacip"), q.get("wlan_ac_ip"), jsVar(pageHtml, "ss6", ""));
        String acName = firstNonEmpty(q.get("wlanacname"), q.get("wlan_ac_name"));
        String mac = jsVar(pageHtml, "ss4", "");
        if (mac.isEmpty()) mac = jsVar(pageHtml, "usermac", "");
        mac = mac.replaceAll("[^0-9a-fA-F]", "");
        if (mac.isEmpty()) mac = "000000000000";

        String suffix = "";
        Matcher cm = Pattern.compile("carrier\\s*=\\s*'(\\{.*?\\})'\\s*;", Pattern.CASE_INSENSITIVE | Pattern.DOTALL)
                .matcher(pageHtml == null ? "" : pageHtml);
        if (cm.find()) {
            try {
                JSONObject root = new JSONObject(cm.group(1));
                JSONObject yys = root.optJSONObject("yys");
                if (yys != null) {
                    String defaultId = String.valueOf(yys.optString("defaultID", "1"));
                    JSONArray data = yys.optJSONArray("data");
                    if (data != null) {
                        for (int i = 0; i < data.length(); i++) {
                            JSONObject it = data.getJSONObject(i);
                            if (defaultId.equals(String.valueOf(it.optString("id", "")))) {
                                suffix = it.optString("suffix", "");
                                break;
                            }
                        }
                    }
                }
            } catch (Exception ignore) {
            }
        }
        if (suffix.isEmpty()) suffix = jsVar(pageHtml, "accountSuffix", "");

        d.put("server", server);
        d.put("port", portStr);
        d.put("scheme", scheme);
        d.put("base", bases.isEmpty() ? "" : bases.get(0));
        d.put("bases", bases);
        d.put("acsetting_path", jsVar(pageHtml, "authloginpath", "/eportal/?c=ACSetting&a=Login"));
        d.put("user_field", jsVar(pageHtml, "authuserfield", "DDDDD"));
        d.put("pass_field", jsVar(pageHtml, "authpassfield", "upass"));
        d.put("login_method", jsVar(pageHtml, "loginMethod", "1"));
        d.put("user_ip", userIp == null ? "" : userIp);
        d.put("ac_ip", acIp == null ? "" : acIp);
        d.put("ac_name", acName == null ? "" : acName);
        d.put("mac", mac);
        d.put("suffix", suffix == null ? "" : suffix);
        d.put("js_version", jsVar(pageHtml, "jsVersion", "3.3.2"));
        return d;
    }

    private static String firstNonEmpty(String... vals) {
        for (String v : vals) {
            if (v != null && !v.isEmpty()) return v;
        }
        return "";
    }

    // ------------------------------------------------------------------
    // 通用表单解析
    // ------------------------------------------------------------------

    static Form parseForm(String pageHtml, String pageUrl) {
        if (pageHtml == null || pageHtml.isEmpty()) return null;
        Matcher forms = Pattern.compile("<form\\b([^>]*)>(.*?)</form>",
                Pattern.CASE_INSENSITIVE | Pattern.DOTALL).matcher(pageHtml);
        List<String[]> all = new ArrayList<>();
        while (forms.find()) all.add(new String[]{forms.group(1), forms.group(2)});
        if (all.isEmpty()) return null;

        String[] chosen = all.get(0);
        for (String[] f : all) {
            if (Pattern.compile("<input[^>]+type=[\"']?password", Pattern.CASE_INSENSITIVE).matcher(f[1]).find()) {
                chosen = f; break;
            }
        }
        String attrs = chosen[0];
        String inner = chosen[1];

        Form form = new Form();
        Matcher am = Pattern.compile("action\\s*=\\s*[\"']?([^\"'\\s>]+)", Pattern.CASE_INSENSITIVE).matcher(attrs);
        form.action = am.find() ? resolve(pageUrl, am.group(1)) : pageUrl;
        Matcher mm = Pattern.compile("method\\s*=\\s*[\"']?(\\w+)", Pattern.CASE_INSENSITIVE).matcher(attrs);
        form.method = mm.find() ? mm.group(1).toLowerCase() : "get";

        Matcher tags = Pattern.compile("<input\\b([^>]*)>", Pattern.CASE_INSENSITIVE).matcher(inner);
        while (tags.find()) {
            String tag = tags.group(1);
            Matcher nm = Pattern.compile("name\\s*=\\s*[\"']?([^\"'\\s>]+)", Pattern.CASE_INSENSITIVE).matcher(tag);
            if (!nm.find()) continue;
            Matcher tm = Pattern.compile("type\\s*=\\s*[\"']?(\\w+)", Pattern.CASE_INSENSITIVE).matcher(tag);
            String type = tm.find() ? tm.group(1).toLowerCase() : "text";
            Matcher vm = Pattern.compile("value\\s*=\\s*[\"']([^\"']*)[\"']", Pattern.CASE_INSENSITIVE).matcher(tag);
            boolean hasVal = vm.find();
            if (!hasVal) {
                vm = Pattern.compile("value\\s*=\\s*([^\\s>]+)", Pattern.CASE_INSENSITIVE).matcher(tag);
                hasVal = vm.find();
            }
            String val = hasVal ? vm.group(1) : "";
            form.inputs.add(new Input(nm.group(1), type, val));
        }
        return form;
    }

    // ------------------------------------------------------------------
    // 字段名推断 (供界面自动回填)
    // ------------------------------------------------------------------

    /** 推断账号输入框的字段名; 找不到返回空串 */
    public static String guessUserField(Form f) {
        if (f == null) return "";
        Pattern p = Pattern.compile("(user|login|account|uid|username|学号|账号|id)", Pattern.CASE_INSENSITIVE);
        for (Input it : f.inputs) {
            if ("hidden".equals(it.type) || "password".equals(it.type)) continue;
            if (p.matcher(it.name).find()) return it.name;
        }
        String fb = fallbackUserField(f);
        return fb == null ? "" : fb;
    }

    /** 推断密码输入框的字段名; 找不到返回空串 */
    public static String guessPassField(Form f) {
        if (f == null) return "";
        for (Input it : f.inputs) {
            if ("password".equals(it.type)) return it.name;
        }
        Pattern p = Pattern.compile("(pass|pwd|password|密码)", Pattern.CASE_INSENSITIVE);
        for (Input it : f.inputs) {
            if ("hidden".equals(it.type)) continue;
            if (p.matcher(it.name).find()) return it.name;
        }
        return "";
    }

    static String fallbackUserField(Form f) {
        if (f == null) return null;
        Pattern skip = Pattern.compile("(captcha|vcode|yzm|verify|rand|code)", Pattern.CASE_INSENSITIVE);
        String other = null;
        for (Input it : f.inputs) {
            if (!"text".equals(it.type) && !"email".equals(it.type)
                    && !"tel".equals(it.type) && !"number".equals(it.type)) continue;
            if (skip.matcher(it.name).find()) continue;
            if ("text".equals(it.type)) return it.name;
            if (other == null) other = it.name;
        }
        return other;
    }

    static String fallbackPassField(Form f) {
        if (f == null) return null;
        for (Input it : f.inputs) {
            if ("password".equals(it.type)) return it.name;
        }
        return null;
    }

    // ------------------------------------------------------------------
    // 登录请求构造
    // ------------------------------------------------------------------

    static final List<String> SRUN_ECHO = Arrays.asList(
            "user_ip", "user_mac", "wlan_user_ip", "wlan_user_mac", "wlan_ac_ip", "wlan_ac_name",
            "nas_ip", "nas_id", "success_url", "fail_url", "login_method", "mac", "ip");

    static LoginRequest buildLoginRequest(Cfg cfg, PortalInfo info) {
        Map<String, String> extra = parseExtraFields(cfg.extraFields);
        String ptype = cfg.portalType;

        if ("custom".equals(ptype)) {
            LoginRequest req = new LoginRequest();
            req.url = !cfg.loginUrl.isEmpty() ? cfg.loginUrl
                    : (info.form != null ? info.form.action : info.pageUrl);
            if (req.url == null || req.url.isEmpty()) {
                throw new IllegalStateException("自定义模式需要填写登录页地址");
            }
            String customUser = cfg.userField.isEmpty() ? guessUserField(info.form) : cfg.userField;
            if (!customUser.isEmpty()) req.data.put(customUser, cfg.username);
            String customPass = cfg.passField.isEmpty() ? guessPassField(info.form) : cfg.passField;
            if (!customPass.isEmpty()) {
                req.data.put(customPass, encodePassword(cfg.password, cfg.passEncode));
            }
            req.data.putAll(extra);
            return req;
        }

        if ("srun".equals(ptype) || ("auto".equals(ptype) && "srun".equals(info.type))) {
            String pageUrl = info.pageUrl != null ? info.pageUrl : info.loginUrl;
            URI p = URI.create(pageUrl == null ? "" : pageUrl);
            String base = p.getScheme() + "://" + p.getHost();
            Map<String, String> q = parseQuery(pageUrl);
            Map<String, String> echo = new LinkedHashMap<>();
            for (String k : SRUN_ECHO) {
                if (q.containsKey(k)) echo.put(k, q.get(k));
            }
            StringBuilder postUrl = new StringBuilder(base + "/eportal/?c=Portal&a=login");
            if (!echo.isEmpty()) {
                postUrl.append("&");
                appendQuery(postUrl, echo);
            }
            LoginRequest req = new LoginRequest();
            req.url = postUrl.toString();
            req.data.put("login_user", cfg.username);
            req.data.put("login_password", encodePassword(cfg.password, cfg.passEncode));
            req.data.put("save_user", cfg.password.isEmpty() ? "0" : "1");
            req.data.put("is_auto_login", "0");
            req.data.putAll(extra);
            return req;
        }

        if (info.form == null) {
            throw new IllegalStateException("登录页未解析到表单, 请检查登录页地址或改用自定义模式");
        }
        Pattern uRe = cfg.userField.isEmpty()
                ? Pattern.compile("(user|login|account|uid|username|学号|账号|id)", Pattern.CASE_INSENSITIVE)
                : Pattern.compile(Pattern.quote(cfg.userField), Pattern.CASE_INSENSITIVE);
        Pattern pRe = cfg.passField.isEmpty()
                ? Pattern.compile("(pass|pwd|password|密码)", Pattern.CASE_INSENSITIVE)
                : Pattern.compile(Pattern.quote(cfg.passField), Pattern.CASE_INSENSITIVE);

        LoginRequest req = new LoginRequest();
        req.url = info.form.action;
        boolean userSent = false, passSent = false;
        for (Input it : info.form.inputs) {
            String n = it.name, t = it.type;
            if (Arrays.asList("submit", "button", "image", "reset", "file").contains(t)) continue;
            if ("hidden".equals(t)) {
                req.data.put(n, it.value);
            } else if (pRe.matcher(n).find() && !passSent) {
                req.data.put(n, encodePassword(cfg.password, cfg.passEncode));
                passSent = true;
            } else if (uRe.matcher(n).find() && !userSent) {
                req.data.put(n, cfg.username);
                userSent = true;
            } else if (extra.containsKey(n)) {
                req.data.put(n, extra.get(n));
            } else {
                req.data.put(n, it.value);
            }
        }
        // 字段名太怪导致没认出来时, 按 type=password / 第一个文本框兜底, 不至于漏发账号密码
        if (!passSent && cfg.password != null && !cfg.password.isEmpty()) {
            String fb = fallbackPassField(info.form);
            if (fb != null && !req.data.containsKey(fb)) {
                req.data.put(fb, encodePassword(cfg.password, cfg.passEncode));
                passSent = true;
            }
        }
        if (!userSent && cfg.username != null && !cfg.username.isEmpty()) {
            String fb = fallbackUserField(info.form);
            if (fb != null && !req.data.containsKey(fb)) {
                req.data.put(fb, cfg.username);
                userSent = true;
            }
        }
        req.data.putAll(extra);
        if ("get".equals(info.form.method)) {
            StringBuilder url = new StringBuilder(info.form.action);
            url.append(url.toString().contains("?") ? "&" : "?");
            appendQuery(url, req.data);
            req.url = url.toString();
            req.data = new LinkedHashMap<>();
            req.method = "GET";
        }
        return req;
    }

    private static void appendQuery(StringBuilder sb, Map<String, String> data) {
        boolean first = true;
        for (Map.Entry<String, String> e : data.entrySet()) {
            if (!first) sb.append("&");
            first = false;
            sb.append(enc(e.getKey())).append('=').append(enc(e.getValue() == null ? "" : e.getValue()));
        }
    }

    // ------------------------------------------------------------------
    // 应答解析
    // ------------------------------------------------------------------

    static JSONObject extractJson(String text) {
        if (text == null || text.isEmpty()) return null;
        Matcher m = Pattern.compile("\\{.*\\}", Pattern.DOTALL).matcher(text);
        if (!m.find()) return null;
        try {
            JSONObject o = new JSONObject(m.group(0));
            return o;
        } catch (Exception e) {
            return null;
        }
    }

    static String maybeB64(String s) {
        s = (s == null ? "" : s).trim();
        if (s.length() >= 8 && s.length() % 4 == 0 && s.matches("[A-Za-z0-9+/=]+")) {
            try {
                String out = new String(Base64.decode(s, Base64.NO_WRAP), StandardCharsets.UTF_8);
                if (!out.isEmpty() && out.chars().allMatch(c -> c > 31 && !Character.isISOControl(c))) {
                    return s + " (" + out + ")";
                }
            } catch (Exception ignore) {
            }
        }
        return s;
    }

    static boolean verifyOnline(PortalClient client, Cfg cfg, int rounds) {
        int n = Math.max(1, rounds);
        for (int i = 0; i < n; i++) {
            try { Thread.sleep(1500); } catch (InterruptedException ignore) { }
            NetState st;
            try {
                st = checkInternet(client, cfg);
            } catch (Exception e) {
                st = new NetState();
            }
            if (st.online) return true;
        }
        return false;
    }

    // ------------------------------------------------------------------
    // Dr.COM 登录
    // ------------------------------------------------------------------

    static List<String> drcomAccounts(Cfg cfg, Map<String, Object> d) {
        String base = cfg.username == null ? "" : cfg.username.trim();
        List<String> out = new ArrayList<>();
        if (base.isEmpty()) return out;
        if (base.contains("@")) { out.add(base); return out; }
        String confSuffix = cfg.accountSuffix == null ? "" : cfg.accountSuffix.trim();
        String pageSuffix = d == null ? "" : String.valueOf(d.getOrDefault("suffix", ""));
        if (!confSuffix.isEmpty()) {
            out.add(base + confSuffix);
            out.add(base);
        } else {
            out.add(base);
            if (!pageSuffix.isEmpty()) out.add(base + pageSuffix);
        }
        // 部分 Dr.COM 门户要求账号带 ",0," 前缀, 作为兜底账号再试一轮
        out.add(",0," + base);
        return out;
    }

    @SuppressWarnings("unchecked")
    static boolean drcomLogin(PortalClient client, Cfg cfg, PortalInfo info) {
        Map<String, Object> d = info.drcom == null ? new LinkedHashMap<>() : info.drcom;
        Map<String, String> extra = parseExtraFields(cfg.extraFields);
        List<String> bases = new ArrayList<>();
        if (extra.containsKey("drcom_base")) {
            bases.add(extra.get("drcom_base"));
        } else {
            Object b = d.get("bases");
            if (b instanceof List) {
                for (Object o : (List<Object>) b) bases.add(String.valueOf(o));
            }
            if (bases.isEmpty() && d.get("base") != null) bases.add(String.valueOf(d.get("base")));
            if (bases.isEmpty()) {
                String pageUrl = info.pageUrl != null ? info.pageUrl : info.loginUrl;
                try {
                    URI p = URI.create(pageUrl == null ? "" : pageUrl);
                    if (p.getHost() != null) {
                        bases.add("http://" + p.getHost() + ":" + (p.getPort() == -1 ? 801 : p.getPort()) + "/eportal/");
                    }
                } catch (Exception ignore) {
                }
            }
        }
        if (cfg.password == null || cfg.password.isEmpty()) {
            LogStore.get().error("未配置密码, 无法登录 Dr.COM 门户");
            info.fatal = "未配置密码";
            return false;
        }
        List<String> accounts = drcomAccounts(cfg, d);
        if (accounts.isEmpty()) {
            LogStore.get().error("未配置账号, 无法登录 Dr.COM 门户");
            info.fatal = "未配置账号";
            return false;
        }

        Integer lastRc = null;

        // 页面自己声明了 ACSetting 登录路径(老版 Dr.COM 门户, 安大 172.16.253.3 就是这种)时,
        // 直接走表单登录: 老的 /eportal/?c=Portal&a=login 在这类门户上只会返回 HTTP 500 错误页,
        // 白白多打一次请求, 日志里还多一段看不懂的 HTML。
        String declaredPath = String.valueOf(d.getOrDefault("acsetting_path", ""));
        String portalid = String.valueOf(d.getOrDefault("portalid", ""));
        if (!declaredPath.isEmpty() && portalid.trim().isEmpty()) {
            LogStore.get().info("门户声明使用 ACSetting 表单登录, 直接走表单路径");
            String base0 = bases.isEmpty() ? null : bases.get(0);
            for (String account : accounts) {
                if (acsettingLogin(client, cfg, info, d, account, base0)) return true;
            }
            return false;
        }

        for (String base : bases) {
            boolean reachable = false;
            for (String account : accounts) {
                Map<String, String> params = new LinkedHashMap<>();
                params.put("c", "Portal");
                params.put("a", "login");
                params.put("login_method", String.valueOf(d.getOrDefault("login_method", "1")));
                params.put("user_account", account);
                params.put("user_password", cfg.password);
                params.put("wlan_user_ip", String.valueOf(d.getOrDefault("user_ip", "")));
                params.put("wlan_user_ipv6", "");
                params.put("wlan_user_mac", String.valueOf(d.getOrDefault("mac", "000000000000")));
                params.put("wlan_ac_ip", String.valueOf(d.getOrDefault("ac_ip", "")));
                params.put("wlan_ac_name", String.valueOf(d.getOrDefault("ac_name", "")));
                params.put("jsVersion", String.valueOf(d.getOrDefault("js_version", "3.3.2")));
                params.put("callback", "dr1003");
                params.put("terminal_type", "1");
                params.put("lang", "zh-cn");
                StringBuilder url = new StringBuilder(base.endsWith("/") ? base.substring(0, base.length() - 1) : base);
                url.append("/?");
                appendQuery(url, params);
                LogStore.get().info("门户登录(Dr.COM): 账号=" + account + " 接口=" + url.toString().split("\\?")[0]);

                PortalClient.Response r;
                try {
                    r = client.get(url.toString(), info.pageUrl);
                } catch (Exception e) {
                    LogStore.get().warn("该地址连不通(" + e.getMessage() + "), 换下一个地址");
                    break;
                }
                reachable = true;
                String body = r.bodyText();
                JSONObject js = extractJson(body);
                if (js == null) {
                    LogStore.get().warn("Dr.COM 接口未返回 JSON(HTTP " + r.code
                            + "), 响应片段: " + body.substring(0, Math.min(300, body.length())));
                    LogStore.get().warn("改试 ACSetting 表单登录");
                    return acsettingLogin(client, cfg, info, d, account, base);
                }
                String res = String.valueOf(js.optString("result", "")).toLowerCase();
                int rc;
                if (js.isNull("ret_code")) {
                    rc = Integer.MIN_VALUE;
                } else {
                    try { rc = js.getInt("ret_code"); }
                    catch (Exception e) { rc = Integer.MIN_VALUE; }
                }
                lastRc = rc == Integer.MIN_VALUE ? null : rc;
                if (res.equals("1") || res.equals("ok") || res.equals("success") || rc == 0) {
                    LogStore.get().info("门户登录成功 (Dr.COM, 账号 " + account + ")");
                    return true;
                }
                if (rc == 2) {
                    LogStore.get().info("门户提示该 IP 已在线(视为已登录), 继续验证连通性");
                    return true;
                }
                String text = rc != Integer.MIN_VALUE ? DRCOM_RET_TEXT.get(rc) : "";
                String detail = maybeB64(js.optString("msg", ""));
                LogStore.get().warn("Dr.COM 返回 ret_code=" + rc + "(" + text + ")"
                        + (detail.isEmpty() ? "" : " 消息: " + detail));
                if (rc == 1) continue;
                break;
            }
            if (reachable) break;
        }
        if (lastRc != null && lastRc == 1) {
            info.fatal = "账号或密码不对";
            LogStore.get().error("账号或密码不对。请核对账号/密码; 若学校要求服务类型, 在高级设置填账号后缀(如 @xyw)");
        }
        return false;
    }

    static boolean acsettingLogin(PortalClient client, Cfg cfg, PortalInfo info,
                                  Map<String, Object> d, String account, String base) {
        String path = String.valueOf(d.getOrDefault("acsetting_path", "/eportal/?c=ACSetting&a=Login"));
        String url;
        if (path.startsWith("http://") || path.startsWith("https://")) {
            url = path;
        } else {
            String root;
            if (base != null && !base.isEmpty()) {
                int idx = base.lastIndexOf("/eportal");
                root = idx >= 0 ? base.substring(0, idx)
                        : String.format("%s://%s:%s", d.getOrDefault("scheme", "http"),
                                d.getOrDefault("server", ""), d.getOrDefault("port", "801"));
            } else {
                root = String.format("%s://%s:%s", d.getOrDefault("scheme", "http"),
                        d.getOrDefault("server", ""), d.getOrDefault("port", "801"));
            }
            if (!path.startsWith("/")) path = "/" + path;
            url = root + path;
        }
        Map<String, String> params = new LinkedHashMap<>();
        params.put("c", "ACSetting");
        params.put("a", "Login");
        params.put("protocol", "http:");
        params.put("hostname", String.valueOf(d.getOrDefault("server", "")));
        params.put("iTermType", "1");
        params.put("wlanuserip", String.valueOf(d.getOrDefault("user_ip", "")));
        params.put("wlanacip", String.valueOf(d.getOrDefault("ac_ip", "")));
        params.put("wlanacname", String.valueOf(d.getOrDefault("ac_name", "")));
        params.put("mac", String.valueOf(d.getOrDefault("mac", "000000000000")));
        params.put("ip", String.valueOf(d.getOrDefault("user_ip", "")));
        params.put("enAdvert", "0");
        params.put("queryACIP", "0");
        params.put("loginMethod", String.valueOf(d.getOrDefault("login_method", "1")));
        StringBuilder urlb = new StringBuilder(url);
        urlb.append(url.contains("?") ? "&" : "?");
        appendQuery(urlb, params);

        String uf = String.valueOf(d.getOrDefault("user_field", "DDDDD"));
        String pf = String.valueOf(d.getOrDefault("pass_field", "upass"));
        Map<String, String> data = new LinkedHashMap<>();
        data.put(uf, account);
        data.put(pf, cfg.password);
        data.put("R1", "0");
        data.put("R2", "");
        data.put("R3", "0");
        data.put("R6", "0");
        data.put("para", "00");
        data.put("0MKKey", "123456");
        LogStore.get().info("ACSetting 表单登录: POST " + urlb.toString().split("\\?")[0]);
        try {
            PortalClient.Response r = client.post(urlb.toString(), data, info.pageUrl);
            String body = r.bodyText();
            if (body.contains("Dr.COMWebLoginID_3") || body.contains("认证成功") || body.contains("登录成功")) {
                LogStore.get().info("门户登录成功 (Dr.COM/ACSetting)");
                return true;
            }
            JSONObject js = extractJson(body);
            if (js != null) {
                String res = String.valueOf(js.optString("result", "")).toLowerCase();
                if (res.equals("1") || res.equals("ok") || res.equals("success")) {
                    LogStore.get().info("门户登录成功 (Dr.COM/ACSetting)");
                    return true;
                }
            }
            LogStore.get().warn("ACSetting 登录响应: " + body.substring(0, Math.min(300, body.length())));
            String drMsg = extractDrcomMsg(body);
            if (!drMsg.isEmpty()) {
                if (drMsg.contains("已在线") || drMsg.contains("已经在线")) {
                    LogStore.get().info("门户提示终端已在线(视为已登录): " + drMsg);
                    return true;
                }
                LogStore.get().error("门户返回: " + drMsg);
                if (drMsg.contains("账号") || drMsg.contains("密码")) {
                    LogStore.get().warn("这表示门户认为账号或密码不对: 请核对学号与门户密码; 若密码里有中文/空格, 请手动重填");
                    info.fatal = "账号或密码不对";
                }
            }
        } catch (Exception e) {
            LogStore.get().error("登录请求异常: " + e.getMessage());
        }
        return false;
    }

    /** 从 Dr.COM 的 `Msg=01;...msga='...'` 里摘出提示语 */
    static String extractDrcomMsg(String body) {
        if (body == null || body.isEmpty()) return "";
        int i = body.indexOf("msga=");
        if (i < 0) return "";
        int q = i + 5;
        if (q >= body.length()) return "";
        char quote = body.charAt(q);
        if (quote != '\'' && quote != '"') return "";
        int end = body.indexOf(quote, q + 1);
        if (end < 0) return "";
        return body.substring(q + 1, end).trim();
    }

    // ------------------------------------------------------------------
    // 单次登录入口
    // ------------------------------------------------------------------

    public static boolean tryPortalLogin(PortalClient client, Cfg cfg, PortalInfo info) {
        if (info == null) {
            LogStore.get().warn("未探测到门户信息, 跳过登录");
            return false;
        }
        String ptype = info.type;
        boolean useDrcom = "drcom".equals(cfg.portalType) || ("auto".equals(cfg.portalType) && "drcom".equals(ptype));
        if (useDrcom) {
            boolean ok = drcomLogin(client, cfg, info);
            if (ok) {
                if (verifyOnline(client, cfg, 3)) {
                    LogStore.get().info("门户登录成功, 网络已连通");
                } else {
                    LogStore.get().warn("门户已接受登录, 但暂时仍无法上网(稍后自动复核)");
                }
            }
            return ok;
        }

        LoginRequest req;
        try {
            req = buildLoginRequest(cfg, info);
        } catch (Exception e) {
            LogStore.get().error("构造登录请求失败: " + e.getMessage());
            return false;
        }
        LogStore.get().info("门户登录: " + req.method + " " + req.url + " (" + ptype + ")");
        try {
            PortalClient.Response r = "GET".equals(req.method)
                    ? client.get(req.url, info.pageUrl)
                    : client.post(req.url, req.data, info.pageUrl);
            String body = r.bodyText();
            LogStore.get().info("门户响应: HTTP " + r.code + " -> " + r.url);
            if (verifyOnline(client, cfg, 2)) {
                LogStore.get().info("门户登录成功, 网络已连通");
                return true;
            }
            LogStore.get().warn("门户登录后仍无法上网, 请检查: 账号密码 / 门户类型 / 密码编码 / 日志");
            return false;
        } catch (Exception e) {
            LogStore.get().error("登录请求异常: " + e.getMessage());
            return false;
        }
    }

    /** 守护会话: 记录探测结果、失败次数与冷却时间, 对应 Windows 版 Engine。 */
    public static final class Session {
        private PortalInfo portalInfo;
        private long probedAt;
        private int fails;
        private String fatal;
        private long lastTry;

        public boolean ensureLogin(PortalClient client, Cfg cfg) {
            long now = System.currentTimeMillis();
            long cooldown;
            if (fatal != null) {
                cooldown = 1800_000L;
            } else if (fails == 0) {
                cooldown = 20_000L;
            } else {
                cooldown = Math.min(30_000L * fails, 600_000L);
            }
            if (now - lastTry < cooldown) return false;
            lastTry = now;

            if (portalInfo == null || now - probedAt > 300_000L || fails >= 2) {
                portalInfo = detectPortal(client, cfg);
                probedAt = now;
            }
            if (portalInfo == null) {
                LogStore.get().info("未探测到登录门户(可能无需登录, 或网络本身不通)");
                return false;
            }
            LogStore.get().info("门户: " + portalInfo.type + " -> "
                    + (portalInfo.pageUrl != null ? portalInfo.pageUrl : portalInfo.loginUrl));
            boolean ok = tryPortalLogin(client, cfg, portalInfo);
            if (ok) {
                fails = 0;
                fatal = null;
            } else {
                fails++;
                fatal = portalInfo.fatal;
                if (fatal != null) {
                    LogStore.get().error("登录被拒绝(" + fatal + "), 30 分钟内不再重试, 请修改配置后重新保存");
                }
            }
            return ok;
        }

        public void resetFails() {
            fails = 0;
            fatal = null;
        }
    }
}
