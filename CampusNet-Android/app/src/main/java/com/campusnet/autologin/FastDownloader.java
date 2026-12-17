package com.campusnet.autologin;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.RandomAccessFile;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicLong;

/**
 * 可复用高速下载器 (Android)。
 *
 * 策略:
 *   1. 先探测服务端是否支持 Range 分段; 支持则按 8 段并发下载, 各写各的文件偏移;
 *   2. 不支持分段则回退单连接流式下载;
 *   3. 完成后校验大小(若调用方提供), 再原子改名。
 *
 * 后续别的安卓软件也可以直接复制本类复用, 只依赖 JDK + 安卓系统 API 无。
 */
public final class FastDownloader {

    private static final int SEGMENTS = 8;
    private static final int CONNECT_TIMEOUT = 10_000;
    private static final int READ_TIMEOUT = 15_000;

    public interface Progress {
        void onProgress(long done, long total);
    }

    private FastDownloader() {
    }

    public static File download(String url, File dest, long expectedSize, Progress cb)
            throws Exception {
        File part = new File(dest.getParentFile(), dest.getName() + ".part");

        long total = getContentLength(url);
        boolean rangeSupported = supportsRange(url);
        // 小于 1MB 不走分段, 避免小文件退化出单字节请求
        if (rangeSupported && total > 1024L * 1024L) {
            downloadSegments(url, part, total, cb);
        } else {
            downloadSingle(url, part, cb);
        }

        if (expectedSize > 0 && part.length() != expectedSize) {
            throw new Exception("下载大小不符: 期望 " + expectedSize + ", 实际 " + part.length());
        }
        if (dest.exists()) dest.delete();
        if (!part.renameTo(dest)) throw new Exception("文件落盘失败");
        return dest;
    }

    private static long getContentLength(String url) throws Exception {
        HttpURLConnection conn = null;
        try {
            conn = open(url);
            return conn.getContentLength();
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    private static boolean supportsRange(String url) {
        HttpURLConnection conn = null;
        try {
            conn = open(url);
            conn.setRequestProperty("Range", "bytes=0-0");
            int code = conn.getResponseCode();
            return code == HttpURLConnection.HTTP_PARTIAL;
        } catch (Exception e) {
            return false;
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    private static HttpURLConnection open(String url) throws Exception {
        HttpURLConnection conn = (HttpURLConnection) new URL(url).openConnection();
        conn.setConnectTimeout(CONNECT_TIMEOUT);
        conn.setReadTimeout(READ_TIMEOUT);
        conn.setRequestProperty("User-Agent", "CampusNet-AHU");
        return conn;
    }

    private static void downloadSegments(String url, File part, long total, Progress cb)
            throws Exception {
        RandomAccessFile raf = new RandomAccessFile(part, "rw");
        raf.setLength(total);
        raf.close();

        long seg = total / SEGMENTS;
        CountDownLatch latch = new CountDownLatch(SEGMENTS);
        AtomicLong done = new AtomicLong(0);
        final Exception[] err = new Exception[1];

        for (int i = 0; i < SEGMENTS; i++) {
            final long start = i * seg;
            final long end = (i == SEGMENTS - 1) ? total - 1 : (start + seg - 1);
            Thread t = new Thread(() -> {
                HttpURLConnection conn = null;
                InputStream in = null;
                try {
                    conn = open(url);
                    conn.setRequestProperty("Range", "bytes=" + start + "-" + end);
                    int code = conn.getResponseCode();
                    if (code != HttpURLConnection.HTTP_PARTIAL) {
                        throw new Exception("分段下载未返回 206, HTTP " + code);
                    }
                    in = conn.getInputStream();
                    RandomAccessFile out = new RandomAccessFile(part, "rw");
                    out.seek(start);
                    byte[] buf = new byte[8192];
                    int n;
                    try {
                        while ((n = in.read(buf)) != -1) {
                            out.write(buf, 0, n);
                            done.addAndGet(n);
                            if (cb != null) cb.onProgress(done.get(), total);
                        }
                    } finally {
                        out.close();
                    }
                } catch (Exception e) {
                    err[0] = e;
                } finally {
                    if (in != null) try { in.close(); } catch (Exception ignore) { }
                    if (conn != null) conn.disconnect();
                    latch.countDown();
                }
            });
            t.start();
        }
        latch.await();
        if (err[0] != null) throw err[0];
    }

    private static void downloadSingle(String url, File part, Progress cb) throws Exception {
        HttpURLConnection conn = open(url);
        int code = conn.getResponseCode();
        if (code != HttpURLConnection.HTTP_OK) throw new Exception("HTTP " + code);
        long total = conn.getContentLength();
        long done = 0;
        try (InputStream in = conn.getInputStream();
             FileOutputStream out = new FileOutputStream(part)) {
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) != -1) {
                out.write(buf, 0, n);
                done += n;
                if (cb != null) cb.onProgress(done, total > 0 ? total : done);
            }
        } finally {
            conn.disconnect();
        }
    }
}
