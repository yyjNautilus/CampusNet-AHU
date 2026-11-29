package com.campusnet.autologin;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Build;

/** 开机自启: 配置允许时拉起守护服务。 */
public class BootReceiver extends BroadcastReceiver {

    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null || !Intent.ACTION_BOOT_COMPLETED.equals(intent.getAction())) return;
        SettingsStore sp = new SettingsStore(context);
        if (!sp.isAutoBoot() || !sp.isComplete()) return;
        Intent svc = new Intent(context, PortalService.class);
        svc.setAction(PortalService.ACTION_START);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context.startForegroundService(svc);
        } else {
            context.startService(svc);
        }
    }
}
