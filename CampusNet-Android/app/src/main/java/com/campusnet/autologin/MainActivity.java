package com.campusnet.autologin;

import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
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
    private Button btnTest, btnToggle, btnUpdate;
    private TextView tvLog, tvUpdate;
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
        tvUpdate = findViewById(R.id.tv_update);
        tvLog = findViewById(R.id.tv_log);

        setupSpinner(spnPortal, PORTAL_OPTS);
        setupSpinner(spnEncode, ENCODE_OPTS);
        load();

        btnTest.setOnClickListener(v -> onTest());
        btnToggle.setOnClickListener(v -> onToggle());
        btnUpdate.setOnClickListener(v -> onUpdate());

        LogStore.get().addListener(this::appendLog);
        for (String line : LogStore.get().snapshot()) appendLog(line);

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"}, 100);
        }
        checkUpdate();
        refreshToggle();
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
        new Thread(() -> {
            PortalEngine.Cfg cfg = store.toCfg();
            PortalClient client = new PortalClient();
            PortalEngine.PortalInfo info = PortalEngine.detectPortal(client, cfg);
            final boolean ok;
            if (info == null) {
                ok = true;
                runOnUiThread(() -> Toast.makeText(this, "当前已可上网, 无需登录", Toast.LENGTH_SHORT).show());
            } else {
                ok = PortalEngine.tryPortalLogin(client, cfg, info);
            }
            runOnUiThread(() -> {
                btnTest.setEnabled(true);
                Toast.makeText(this, ok ? "登录成功" : "登录失败, 请看运行日志", Toast.LENGTH_SHORT).show();
            });
        }).start();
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
