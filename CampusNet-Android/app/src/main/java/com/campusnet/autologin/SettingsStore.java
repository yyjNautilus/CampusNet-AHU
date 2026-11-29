package com.campusnet.autologin;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.List;

/**
 * 配置读写。对应 Windows 版 Config, 去掉 WiFi/PPPoE/校外策略等安卓不需要的字段。
 * 密码经 {@link Crypto} 加密后存放。
 */
public final class SettingsStore {

    private static final String PREF = "campusnet_prefs";

    public static final String K_USERNAME = "username";
    public static final String K_PASSWORD = "password_enc";
    public static final String K_SUFFIX = "account_suffix";
    public static final String K_PORTAL_TYPE = "portal_type";
    public static final String K_PROBE_URLS = "probe_urls";
    public static final String K_LOGIN_URL = "login_url";
    public static final String K_USER_FIELD = "user_field";
    public static final String K_PASS_FIELD = "pass_field";
    public static final String K_PASS_ENCODE = "pass_encode";
    public static final String K_EXTRA = "extra_fields";
    public static final String K_POLL = "poll_interval";
    public static final String K_AUTO_BOOT = "auto_start_boot";
    public static final String K_SERVICE_RUNNING = "service_running";

    public static final List<String> DEFAULT_PROBES = PortalEngine.DEFAULT_PROBES;

    private final SharedPreferences sp;

    public SettingsStore(Context ctx) {
        this.sp = ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE);
    }

    public String getUsername() { return sp.getString(K_USERNAME, ""); }
    public void setUsername(String v) { sp.edit().putString(K_USERNAME, v == null ? "" : v.trim()).apply(); }

    public String getPassword() {
        try { return Crypto.decrypt(sp.getString(K_PASSWORD, "")); }
        catch (Exception e) { return ""; }
    }
    public void setPassword(String v) {
        try { sp.edit().putString(K_PASSWORD, Crypto.encrypt(v == null ? "" : v)).apply(); }
        catch (Exception e) { /* Keystore 不可用时不落盘 */ }
    }

    public String getAccountSuffix() { return sp.getString(K_SUFFIX, ""); }
    public void setAccountSuffix(String v) { sp.edit().putString(K_SUFFIX, v == null ? "" : v.trim()).apply(); }

    public String getPortalType() { return sp.getString(K_PORTAL_TYPE, "auto"); }
    public void setPortalType(String v) { sp.edit().putString(K_PORTAL_TYPE, v).apply(); }

    public String getProbeUrls() { return sp.getString(K_PROBE_URLS, String.join(",", DEFAULT_PROBES)); }
    public void setProbeUrls(String v) { sp.edit().putString(K_PROBE_URLS, v).apply(); }

    public String getLoginUrl() { return sp.getString(K_LOGIN_URL, ""); }
    public void setLoginUrl(String v) { sp.edit().putString(K_LOGIN_URL, v == null ? "" : v.trim()).apply(); }

    public String getUserField() { return sp.getString(K_USER_FIELD, ""); }
    public void setUserField(String v) { sp.edit().putString(K_USER_FIELD, v == null ? "" : v.trim()).apply(); }

    public String getPassField() { return sp.getString(K_PASS_FIELD, ""); }
    public void setPassField(String v) { sp.edit().putString(K_PASS_FIELD, v == null ? "" : v.trim()).apply(); }

    public String getPassEncode() { return sp.getString(K_PASS_ENCODE, "base64"); }
    public void setPassEncode(String v) { sp.edit().putString(K_PASS_ENCODE, v).apply(); }

    public String getExtraFields() { return sp.getString(K_EXTRA, ""); }
    public void setExtraFields(String v) { sp.edit().putString(K_EXTRA, v == null ? "" : v.trim()).apply(); }

    public int getPollInterval() {
        int v = sp.getInt(K_POLL, 30);
        return Math.max(5, v);
    }
    public void setPollInterval(int v) { sp.edit().putInt(K_POLL, Math.max(5, v)).apply(); }

    public boolean isAutoBoot() { return sp.getBoolean(K_AUTO_BOOT, true); }
    public void setAutoBoot(boolean v) { sp.edit().putBoolean(K_AUTO_BOOT, v).apply(); }

    public boolean isServiceRunning() { return sp.getBoolean(K_SERVICE_RUNNING, false); }
    public void setServiceRunning(boolean v) { sp.edit().putBoolean(K_SERVICE_RUNNING, v).apply(); }

    public boolean isComplete() {
        return !getUsername().isEmpty() && !getPassword().isEmpty();
    }

    public PortalEngine.Cfg toCfg() {
        PortalEngine.Cfg c = new PortalEngine.Cfg();
        c.username = getUsername();
        c.password = getPassword();
        c.accountSuffix = getAccountSuffix();
        c.portalType = getPortalType();
        c.probeUrls = getProbeUrls();
        c.loginUrl = getLoginUrl();
        c.userField = getUserField();
        c.passField = getPassField();
        c.passEncode = getPassEncode();
        c.extraFields = getExtraFields();
        return c;
    }
}
