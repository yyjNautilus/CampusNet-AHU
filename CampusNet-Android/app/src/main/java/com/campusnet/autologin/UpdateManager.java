package com.campusnet.autologin;

import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Environment;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;

/**
 * 应用自更新: 查 GitHub 最新 Release -> 流式下载 APK -> 跳系统安装页确认安装。
 * 安卓系统限制: 下载完成后必须由用户在系统安装界面确认, 无法静默自更新。
 */
public final class UpdateManager {

    public static final String REPO = "yyjNautilus/CampusNet-AHU";
    private static final String API =
            "https://api.github.com/repos/" + REPO + "/releases/latest";

    // 下载镜像兜底: 空串=直连, 其余为加速前缀, 与 Windows 端保持一致
    private static final String[] MIRRORS = {"", "https://gh-proxy.com/", "https://ghproxy.net/"};

    private UpdateManager() {
    }

    public static final class Release {
        public String tag = "";
        public String notesUrl = "";
        public String apkUrl = "";
        public String apkName = "";
        public long size = 0;
    }

    /** 拉取最新 Release; 失败抛异常由调用方落日志。 */
    public static Release checkLatest() throws Exception {
        HttpURLConnection conn = (HttpURLConnection) new URL(API).openConnection();
        conn.setConnectTimeout(8000);
        conn.setReadTimeout(8000);
        conn.setRequestProperty("User-Agent", "CampusNet-AHU");
        int code = conn.getResponseCode();
        if (code != 200) throw new Exception("HTTP " + code);

        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        try (InputStream in = conn.getInputStream()) {
            byte[] buf = new byte[4096];
            int n;
            while ((n = in.read(buf)) != -1) bos.write(buf, 0, n);
        }
        JSONObject root = new JSONObject(new String(bos.toByteArray(), "UTF-8"));

        Release rel = new Release();
        rel.tag = root.optString("tag_name", "");
        rel.notesUrl = root.optString("html_url", "");
        JSONArray assets = root.optJSONArray("assets");
        if (assets != null) {
            for (int i = 0; i < assets.length(); i++) {
                JSONObject a = assets.getJSONObject(i);
                String name = a.optString("name", "");
                if (name.toLowerCase().endsWith(".apk")) {
                    rel.apkName = name;
                    rel.apkUrl = a.optString("browser_download_url", "");
                    rel.size = a.optLong("size", 0);
                    break;
                }
            }
        }
        return rel;
    }

    /** 流式下载 APK 到应用外部下载目录, 直连失败按镜像兜底; 返回本地文件。 */
    public static File downloadApk(Context ctx, String url, String name, FastDownloader.Progress cb)
            throws Exception {
        File dir = new File(ctx.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS),
                "CampusNet-update");
        if (!dir.exists()) dir.mkdirs();
        File dest = new File(dir, name);
        Exception last = null;
        for (String prefix : MIRRORS) {
            String u = prefix.isEmpty() ? url : prefix.replaceAll("/$", "") + "/" + url;
            try {
                return FastDownloader.download(u, dest, 0, cb);
            } catch (Exception e) {
                last = e;
                File part = new File(dest.getParentFile(), dest.getName() + ".part");
                if (part.exists()) part.delete();
            }
        }
        throw last != null ? last : new Exception("下载失败");
    }

    /** 跳系统安装页, 由用户确认后覆盖安装。 */
    public static void installApk(Context ctx, File apk) {
        Uri uri = androidx.core.content.FileProvider.getUriForFile(
                ctx, ctx.getPackageName() + ".fileprovider", apk);
        Intent i = new Intent(Intent.ACTION_INSTALL_PACKAGE);
        i.setData(uri);
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        ctx.startActivity(i);
    }
}
