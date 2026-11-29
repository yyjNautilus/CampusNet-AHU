package com.campusnet.autologin;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.os.Build;
import android.os.IBinder;
import android.os.PowerManager;

/**
 * 前台守护服务: 按轮询间隔探测门户, 掉线自动重登。
 * 不做 WiFi 连接管理, 网络连接交给系统。
 */
public class PortalService extends Service {

    public static final String ACTION_START = "com.campusnet.action.START";
    public static final String ACTION_STOP = "com.campusnet.action.STOP";

    private static final String CHANNEL_ID = "campusnet_daemon";
    private static final int NOTIF_ID = 1001;

    public static volatile String state = "未运行";

    private Thread worker;
    private volatile boolean stopped;
    private PowerManager.WakeLock wakeLock;
    private final PortalEngine.Session session = new PortalEngine.Session();

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public void onCreate() {
        super.onCreate();
        createChannel();
        acquireWakeLock();
        startWorker();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        String action = intent == null ? ACTION_START : intent.getAction();
        if (ACTION_STOP.equals(action)) {
            stopSelf();
            return START_NOT_STICKY;
        }
        startForeground(NOTIF_ID, buildNotification("守护运行中"));
        new SettingsStore(this).setServiceRunning(true);
        state = "守护运行中";
        return START_STICKY;
    }

    private void startWorker() {
        stopped = false;
        worker = new Thread(() -> {
            while (!stopped) {
                SettingsStore sp = new SettingsStore(PortalService.this);
                PortalEngine.Cfg cfg = sp.toCfg();
                PortalClient client = new PortalClient();
                try {
                    PortalEngine.NetState st = PortalEngine.checkInternet(client, cfg);
                    if (st.online) {
                        session.resetFails();
                        updateState("已在线");
                    } else {
                        LogStore.get().info("未连通" + (st.redirect != null ? ", 门户: " + st.redirect : ""));
                        session.ensureLogin(client, cfg);
                    }
                } catch (Exception e) {
                    LogStore.get().error("检测异常: " + e.getMessage());
                }
                int interval = sp.getPollInterval();
                sleep(interval * 1000L);
            }
        }, "campusnet-daemon");
        worker.start();
    }

    private void updateState(String s) {
        state = s;
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (nm != null) nm.notify(NOTIF_ID, buildNotification(s));
    }

    private void acquireWakeLock() {
        PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "campusnet:daemon");
        wakeLock.acquire();
    }

    private void createChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel ch = new NotificationChannel(
                    CHANNEL_ID, getString(R.string.channel_name), NotificationManager.IMPORTANCE_LOW);
            ch.setDescription(getString(R.string.channel_desc));
            NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
            if (nm != null) nm.createNotificationChannel(ch);
        }
    }

    private Notification buildNotification(String text) {
        Intent open = new Intent(this, MainActivity.class);
        PendingIntent pi = PendingIntent.getActivity(this, 0, open,
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.M
                        ? PendingIntent.FLAG_IMMUTABLE : PendingIntent.FLAG_UPDATE_CURRENT);
        Notification.Builder b = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                ? new Notification.Builder(this, CHANNEL_ID)
                : new Notification.Builder(this);
        return b.setSmallIcon(R.drawable.ic_launcher)
                .setContentTitle(getString(R.string.app_name))
                .setContentText(text)
                .setContentIntent(pi)
                .setOngoing(true)
                .build();
    }

    private void sleep(long ms) {
        try { Thread.sleep(ms); } catch (InterruptedException ignore) { }
    }

    @Override
    public void onDestroy() {
        stopped = true;
        if (worker != null) worker.interrupt();
        if (wakeLock != null && wakeLock.isHeld()) wakeLock.release();
        new SettingsStore(this).setServiceRunning(false);
        state = "未运行";
        super.onDestroy();
    }
}
