package com.campusnet.autologin;

import android.os.Handler;
import android.os.Looper;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * 进程内日志缓冲: 服务线程写入, 界面订阅刷新。最多保留 300 条, 密码不落日志。
 */
public final class LogStore {

    public interface Listener {
        void onLog(String line);
    }

    private static final int MAX = 300;
    private static final LogStore INSTANCE = new LogStore();

    private final List<String> entries = new ArrayList<>();
    private final CopyOnWriteArrayList<Listener> listeners = new CopyOnWriteArrayList<>();
    private final Handler main = new Handler(Looper.getMainLooper());
    private final SimpleDateFormat fmt = new SimpleDateFormat("HH:mm:ss", Locale.CHINA);

    private LogStore() {
    }

    public static LogStore get() {
        return INSTANCE;
    }

    public synchronized void add(String level, String msg, String secret) {
        String line = fmt.format(new Date()) + " [" + level + "] " + redact(msg, secret);
        synchronized (entries) {
            entries.add(line);
            while (entries.size() > MAX) {
                entries.remove(0);
            }
        }
        for (Listener l : listeners) {
            main.post(() -> l.onLog(line));
        }
    }

    public void info(String msg) { add("INFO", msg, null); }
    public void warn(String msg) { add("WARN", msg, null); }
    public void error(String msg) { add("ERROR", msg, null); }

    public synchronized List<String> snapshot() {
        synchronized (entries) {
            return new ArrayList<>(entries);
        }
    }

    public void addListener(Listener l) { listeners.add(l); }
    public void removeListener(Listener l) { listeners.remove(l); }

    private static String redact(String text, String secret) {
        if (text == null) return "";
        if (secret != null && !secret.isEmpty() && text.contains(secret)) {
            text = text.replace(secret, "***");
        }
        return text;
    }
}
