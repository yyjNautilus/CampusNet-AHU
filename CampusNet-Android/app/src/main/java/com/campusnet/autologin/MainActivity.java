package com.campusnet.autologin;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Typeface;
import android.os.Build;
import android.os.Bundle;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;

public class MainActivity extends Activity {

    private static final String[] PORTAL_OPTS = {"auto", "drcom", "srun", "generic", "custom"};
    private static final String[] ENCODE_OPTS = {"base64", "raw", "urlencode"};

    private EditText etUsername, etPassword, etSuffix, etPoll, etProbes, etLoginUrl,
            etUserField, etPassField, etExtra;
    private Spinner spnPortal, spnEncode;
    private CheckBox cbBoot;
    private Button btnTest, btnToggle, btnUpdate, btnDetect, btnLogView, btnLogCopy;
    private TextView tvLog, tvUpdate;
    private ScrollView svLog;
    private SettingsStore store;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);
        store = new SettingsStore(this);

        etUsername = findViewById(R.id.et_username);
        etPassword = findViewById(R.id.et_password);
        etSuffix = findViewById(R.id.et_suffix);
        etPoll = findViewById(R.id.et_poll);
        etProbes = findViewById(R.id.et_probes);
        etLoginUrl = findViewById(R.id.et_login_url);
        etUserField = findViewById(R.id.et_user_field);
        etPassField = findViewById(R.id.et_pass_field);
        etExtra = findViewById(R.id.et_extra);
        spnPortal = findViewById(R.id.spn_portal);
        spnEncode = findViewById(R.id.spn_pass_encode);
        cbBoot = findViewById(R.id.cb_boot);
        btnTest = findViewById(R.id.btn_test);
        btnToggle = findViewById(R.id.btn_toggle);
        btnUpdate = findViewById(R.id.btn_update);
        btnDetect = findViewById(R.id.btn_detect);
        tvUpdate = findViewById(R.id.tv_update);
        tvLog = findViewById(R.id.tv_log);
        svLog = findViewById(R.id.sv_log);
        btnLogView = findViewById(R.id.btn_log_view);
        btnLogCopy = findViewById(R.id.btn_log_copy);

        setupSpinner(spnPortal, PORTAL_OPTS);
        setupSpinner(spnEncode, ENCODE_OPTS);
        load();

        btnTest.setOnClickListener(v -> onTest());
        btnToggle.setOnClickListener(v -> onToggle());
        btnUpdate.setOnClickListener(v -> onUpdate());
        btnDetect.setOnClickListener(v -> onDetect());
        btnLogView.setOnClickListener(v -> showLogDialog());
        btnLogCopy.setOnClickListener(v -> copyLog());

        LogStore.get().addListener(this::appendLog);
        for (String line : LogStore.get().snapshot()) appendLog(line);

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"}, 100);
        }
        checkUpdate();
        refreshToggle();
        if (etLoginUrl.getText().toString().trim().isEmpty()) autoFillLoginUrl();
    }

    /** 打开应用时后台探测一次, 把当前的登录页地址自动写进输入框(不覆盖用户手填的) */
    private void autoFillLoginUrl() {
        final PortalEngine.Cfg cfg = cfgFromUi();
        new Thread(() -> {
            PortalEngine.PortalInfo info = null;
            try {
                info = PortalEngine.detectPortal(new PortalClient(), cfg);
            } catch (Exception ignore) {
            }
            final PortalEngine.PortalInfo fi = info;
            if (fi == null) return;
            runOnUiThread(() -> {
                if (!etLoginUrl.getText().toString().trim().isEmpty()) return;
                fillDetected(fi);
                String url = etLoginUrl.getText().toString().trim();
                if (!url.isEmpty()) LogStore.get().info("已自动填入登录页地址: " + url);
            });
        }).start();
    }

    private void setupSpinner(Spinner s, String[] opts) {
        ArrayAdapter<String> adapter = new ArrayAdapter<>(this,
                android.R.layout.simple_spinner_dropdown_item, opts);
        s.setAdapter(adapter);
    }

    private void load() {
        etUsername.setText(store.getUsername());
        etPassword.setText(store.getPassword());
        etSuffix.setText(store.getAccountSuffix());
        etPoll.setText(String.valueOf(store.getPollInterval()));
        etProbes.setText(store.getProbeUrls());
        etLoginUrl.setText(store.getLoginUrl());
        etUserField.setText(store.getUserField());
        etPassField.setText(store.getPassField());
        etExtra.setText(store.getExtraFields());
        cbBoot.setChecked(store.isAutoBoot());
        setSelection(spnPortal, store.getPortalType(), PORTAL_OPTS);
        setSelection(spnEncode, store.getPassEncode(), ENCODE_OPTS);
        cleanupFieldNames();
    }

    /**
     * 老版本里"用户名字段/密码字段"容易被当成第二套账号密码填写, 明文存进 SharedPreferences。
     * 这里把误填的账号/密码从字段名里摘掉, 只保留像字段名的值(字母数字下划线)。
     */
    private void cleanupFieldNames() {
        String user = etUsername.getText().toString().trim();
        String pwd = etPassword.getText().toString();
        String uf = etUserField.getText().toString().trim();
        String pf = etPassField.getText().toString().trim();
        boolean changed = false;
        if (!uf.isEmpty() && (!isFieldName(uf) || uf.equals(user) || looksLikeCredential(uf))) {
            etUserField.setText("");
            store.setUserField("");
            changed = true;
        }
        if (!pf.isEmpty() && (!isFieldName(pf) || pf.equals(pwd) || looksLikeCredential(pf))) {
            etPassField.setText("");
            store.setPassField("");
            changed = true;
        }
        if (changed) {
            Toast.makeText(this, "已清掉“字段名”里误填的账号/密码, 那里只填网页字段名", Toast.LENGTH_LONG).show();
        }
    }

    /**
     * 判断一个值更像"学号/密码"而不是网页字段名。
     * 1.4.1 的判定过宽: 学号串、带连字符的密码串这类值能通过字段名正则, 于是一直留在这两个框里。
     */
    private boolean looksLikeCredential(String v) {
        if (v == null || v.isEmpty()) return false;
        if (v.matches("^[A-Za-z]\\d{6,}$")) return true;      // E12345678、D1234567 这类学号
        if (v.matches("^\\d{8,}$")) return true;               // 纯数字学号
        if (v.length() >= 12 && v.matches(".*[-_].*") && v.matches(".*\\d.*")) return true; // 形如密码串
        if (v.matches(".*[a-z].*") && v.matches(".*[A-Z].*") && v.matches(".*\\d.*")) return true; // 大小写数字混排
        return v.length() > 24;
    }

    /** 网页表单字段名: 字母数字下划线中划线, 不含 @ 空格 中文 */
    private boolean isFieldName(String v) {
        return v.matches("[A-Za-z0-9_.\\-\\[\\]]{1,32}");
    }

    private boolean save() {
        String username = etUsername.getText().toString().trim();
        String password = etPassword.getText().toString();
        if (username.isEmpty() || password.isEmpty()) {
            Toast.makeText(this, "请填写学号和门户密码", Toast.LENGTH_SHORT).show();
            return false;
        }
        store.setUsername(username);
        store.setPassword(password);

        // 字段名只接受"网页字段名", 防止把密码明文塞进设置里
        String uf = etUserField.getText().toString().trim();
        String pf = etPassField.getText().toString().trim();
        if (!uf.isEmpty() && !isFieldName(uf)) {
            Toast.makeText(this, "“用户名字段名”要填网页字段名(如 DDDDD), 账号请填在上方“校园网账号”", Toast.LENGTH_LONG).show();
            etUserField.requestFocus();
            return false;
        }
        if (!pf.isEmpty() && !isFieldName(pf)) {
            Toast.makeText(this, "“密码字段名”要填网页字段名(如 upass), 密码请填在上方“门户密码”", Toast.LENGTH_LONG).show();
            etPassField.requestFocus();
            return false;
        }
        if (!pf.isEmpty() && (pf.equals(password) || pf.equals(username))) {
            Toast.makeText(this, "“密码字段名”里不要填账号密码, 留空即可自动识别", Toast.LENGTH_LONG).show();
            etPassField.requestFocus();
            return false;
        }
        store.setAccountSuffix(etSuffix.getText().toString());
        store.setLoginUrl(etLoginUrl.getText().toString());
        store.setUserField(etUserField.getText().toString());
        store.setPassField(etPassField.getText().toString());
        store.setExtraFields(etExtra.getText().toString());
        store.setProbeUrls(etProbes.getText().toString());
        store.setPortalType((String) spnPortal.getSelectedItem());
        store.setPassEncode((String) spnEncode.getSelectedItem());
        store.setAutoBoot(cbBoot.isChecked());
        try {
            store.setPollInterval(Integer.parseInt(etPoll.getText().toString().trim()));
        } catch (NumberFormatException ignore) {
            store.setPollInterval(30);
        }
        return true;
    }

    private void onTest() {
        if (!save()) return;
        btnTest.setEnabled(false);
        btnDetect.setEnabled(false);
        new Thread(() -> {
            PortalEngine.Cfg cfg = store.toCfg();
            PortalClient client = new PortalClient();
            PortalEngine.PortalInfo info = PortalEngine.detectPortal(client, cfg);
            final boolean ok;
            if (info == null) {
                ok = true;
                runOnUiThread(() -> Toast.makeText(this, "当前已可上网, 无需登录", Toast.LENGTH_SHORT).show());
            } else {
                runOnUiThread(() -> fillDetected(info));
                ok = PortalEngine.tryPortalLogin(client, cfg, info);
            }
            runOnUiThread(() -> {
                btnTest.setEnabled(true);
                btnDetect.setEnabled(true);
                Toast.makeText(this, ok ? "登录成功" : "登录失败, 请看运行日志", Toast.LENGTH_SHORT).show();
            });
        }).start();
    }

    /** 只探测门户, 把真实登录页地址和字段名回填到输入框, 不提交登录 */
    private void onDetect() {
        btnDetect.setEnabled(false);
        Toast.makeText(this, "正在探测登录页…", Toast.LENGTH_SHORT).show();
        final PortalEngine.Cfg cfg = cfgFromUi();
        new Thread(() -> {
            PortalEngine.PortalInfo info = null;
            try {
                info = PortalEngine.detectPortal(new PortalClient(), cfg);
            } catch (Exception e) {
                LogStore.get().error("探测登录页异常: " + e.getMessage());
            }
            final PortalEngine.PortalInfo fi = info;
            runOnUiThread(() -> {
                btnDetect.setEnabled(true);
                if (fi == null) {
                    Toast.makeText(this, "没探测到登录页(当前可能已能上网)", Toast.LENGTH_LONG).show();
                    return;
                }
                fillDetected(fi);
                String url = fi.pageUrl != null && !fi.pageUrl.isEmpty() ? fi.pageUrl : fi.loginUrl;
                Toast.makeText(this, "已填入登录页: " + url, Toast.LENGTH_LONG).show();
            });
        }).start();
    }

    /** 把探测到的登录页地址 / 网页字段名写回输入框, 不用用户手抄 */
    private void fillDetected(PortalEngine.PortalInfo info) {
        if (info == null) return;
        String url = info.pageUrl != null && !info.pageUrl.isEmpty() ? info.pageUrl : info.loginUrl;
        if (url != null && !url.isEmpty()) etLoginUrl.setText(url);
        if (etUserField.getText().toString().trim().isEmpty()) {
            String uf = PortalEngine.guessUserField(info.form);
            if (!uf.isEmpty()) etUserField.setText(uf);
        }
        if (etPassField.getText().toString().trim().isEmpty()) {
            String pf = PortalEngine.guessPassField(info.form);
            if (!pf.isEmpty()) etPassField.setText(pf);
        }
    }

    /** 用界面当前内容拼一份配置, 用于"探测登录页"(不需要先保存账号密码) */
    private PortalEngine.Cfg cfgFromUi() {
        PortalEngine.Cfg c = new PortalEngine.Cfg();
        c.username = etUsername.getText().toString().trim();
        c.password = etPassword.getText().toString();
        c.accountSuffix = etSuffix.getText().toString().trim();
        c.portalType = (String) spnPortal.getSelectedItem();
        c.probeUrls = etProbes.getText().toString();
        c.loginUrl = etLoginUrl.getText().toString().trim();
        c.userField = etUserField.getText().toString().trim();
        c.passField = etPassField.getText().toString().trim();
        c.passEncode = (String) spnEncode.getSelectedItem();
        c.extraFields = etExtra.getText().toString().trim();
        return c;
    }

    private void onToggle() {
        if (store.isServiceRunning()) {
            stopService(new Intent(this, PortalService.class));
        } else {
            if (!save()) return;
            Intent svc = new Intent(this, PortalService.class);
            svc.setAction(PortalService.ACTION_START);
            startForegroundService(svc);
        }
        tvLog.postDelayed(this::refreshToggle, 300);
    }

    private void refreshToggle() {
        btnToggle.setText(store.isServiceRunning() ? "停止守护" : "启动守护");
    }

    private void setSelection(Spinner s, String val, String[] opts) {
        for (int i = 0; i < opts.length; i++) {
            if (opts[i].equals(val)) { s.setSelection(i); return; }
        }
    }

    private void appendLog(String line) {
        tvLog.append(line + "\n");
        if (svLog != null) svLog.post(() -> svLog.fullScroll(ScrollView.FOCUS_DOWN));
    }

    /** 把内存里的全部日志拼成一段文本 */
    private String logText() {
        StringBuilder sb = new StringBuilder();
        for (String line : LogStore.get().snapshot()) sb.append(line).append('\n');
        if (sb.length() == 0) sb.append("(暂无日志)");
        return sb.toString();
    }

    /** 一键复制全部日志到剪贴板, 解决日志框不能选中复制的问题 */
    private void copyLog() {
        ClipboardManager cm = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
        if (cm == null) {
            Toast.makeText(this, "剪贴板不可用", Toast.LENGTH_SHORT).show();
            return;
        }
        cm.setPrimaryClip(ClipData.newPlainText("CampusNet 运行日志", logText()));
        Toast.makeText(this, "日志已复制, 可直接粘贴发送", Toast.LENGTH_SHORT).show();
    }

    /** 弹窗查看完整日志: 可上下滚动, 可长按选中复制, 也可一键复制全部 */
    private void showLogDialog() {
        final int pad = (int) (12 * getResources().getDisplayMetrics().density);
        final TextView tv = new TextView(this);
        tv.setText(logText());
        tv.setTextIsSelectable(true);
        tv.setTypeface(Typeface.MONOSPACE);
        tv.setTextSize(12f);
        tv.setPadding(pad, pad, pad, pad);

        final ScrollView sv = new ScrollView(this);
        sv.setFillViewport(true);
        sv.setBackgroundColor(0xFFF7F9FC);
        sv.addView(tv, new ScrollView.LayoutParams(
                ScrollView.LayoutParams.MATCH_PARENT, ScrollView.LayoutParams.WRAP_CONTENT));

        new AlertDialog.Builder(this)
                .setTitle("完整运行日志")
                .setView(sv)
                .setPositiveButton("复制全部", (d, w) -> copyLog())
                .setNegativeButton("关闭", null)
                .show();
    }

    // ---- 应用更新 ----

    private void checkUpdate() {
        new Thread(() -> {
            final UpdateManager.Release rel;
            try {
                rel = UpdateManager.checkLatest();
            } catch (Exception e) {
                LogStore.get().warn("检查更新失败: " + e.getMessage());
                runOnUiThread(() -> tvUpdate.setText("更新检查失败"));
                return;
            }
            runOnUiThread(() -> {
                if (rel != null && !rel.apkUrl.isEmpty() && isNewer(rel.tag)) {
                    tvUpdate.setText("发现新版本 " + rel.tag);
                    btnUpdate.setEnabled(true);
                } else {
                    tvUpdate.setText("已是最新版本");
                }
            });
        }).start();
    }

    private void onUpdate() {
        btnUpdate.setEnabled(false);
        tvUpdate.setText("正在下载…");
        new Thread(() -> {
            try {
                UpdateManager.Release rel = UpdateManager.checkLatest();
                File apk = UpdateManager.downloadApk(this, rel.apkUrl, rel.apkName,
                        (done, total) -> runOnUiThread(() -> tvUpdate.setText(
                                total > 0 ? "下载中 " + (done * 100 / total) + "%" : "下载中…")));
                runOnUiThread(() -> {
                    tvUpdate.setText("下载完成, 准备安装");
                    UpdateManager.installApk(this, apk);
                });
            } catch (Exception e) {
                LogStore.get().error("更新下载失败: " + e.getMessage());
                runOnUiThread(() -> {
                    tvUpdate.setText("更新失败, 请看日志");
                    btnUpdate.setEnabled(true);
                });
            }
        }).start();
    }

    private boolean isNewer(String tag) {
        int[] a = parseVer(BuildConfig.VERSION_NAME);
        int[] b = parseVer(tag);
        for (int i = 0; i < 3; i++) {
            if (b[i] != a[i]) return b[i] > a[i];
        }
        return false;
    }

    private int[] parseVer(String v) {
        int[] out = {0, 0, 0};
        if (v == null) return out;
        // 兼容 v1.4.1 / android-v1.4.1 / CampusNet v1.4.1 等写法: 取第一段 x.y[.z]
        java.util.regex.Matcher m = java.util.regex.Pattern
                .compile("(\\d+)\\.(\\d+)(?:\\.(\\d+))?").matcher(v);
        if (m.find()) {
            try { out[0] = Integer.parseInt(m.group(1)); } catch (NumberFormatException ignore) { }
            try { out[1] = Integer.parseInt(m.group(2)); } catch (NumberFormatException ignore) { }
            if (m.group(3) != null) {
                try { out[2] = Integer.parseInt(m.group(3)); } catch (NumberFormatException ignore) { }
            }
            return out;
        }
        String[] p = v.replaceFirst("^v", "").split("[^0-9]+");
        for (int i = 0; i < Math.min(3, p.length); i++) {
            try { out[i] = Integer.parseInt(p[i]); } catch (NumberFormatException ignore) { }
        }
        return out;
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == 100 && grantResults.length > 0
                && grantResults[0] != PackageManager.PERMISSION_GRANTED) {
            Toast.makeText(this, "未通知权限不影响登录, 但守护时状态栏不显示图标", Toast.LENGTH_LONG).show();
        }
    }
}
