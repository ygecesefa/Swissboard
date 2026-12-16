package com.emre.usbhid;

import android.Manifest;
import android.annotation.TargetApi;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.IBinder;

/** Bluetooth klavye bağlantısını açık tutar: Android, uygulama önde değilken kaydı yoksa siler. */
@TargetApi(28)
public class BtService extends Service {
    private static final String STOP = "stop";

    static boolean supported() { return Build.VERSION.SDK_INT >= 28; }

    static boolean permitted(Context c) {
        return Build.VERSION.SDK_INT < 31
                || (c.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED
                && c.checkSelfPermission(Manifest.permission.BLUETOOTH_ADVERTISE) == PackageManager.PERMISSION_GRANTED);
    }

    /** Ayara göre servisi başlat/durdur. Yalnız uygulama öndeyken çağrılmalı. */
    static void sync(Context c, Settings s) {
        if (!supported()) return;
        Intent i = new Intent(c, BtService.class);
        if (s.wireless() && permitted(c)) {
            try { c.startService(i); } catch (IllegalStateException ignored) {}
        } else c.stopService(i);
    }

    @Override public IBinder onBind(Intent i) { return null; }

    @Override public int onStartCommand(Intent in, int flags, int id) {
        if (in != null && STOP.equals(in.getAction())) { stopSelf(); return START_NOT_STICKY; }
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        nm.createNotificationChannel(new NotificationChannel("bt", L.t("Bluetooth keyboard", "Bluetooth klavye"), NotificationManager.IMPORTANCE_LOW));
        PendingIntent open = PendingIntent.getActivity(this, 0,
                new Intent(this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP), PendingIntent.FLAG_IMMUTABLE);
        PendingIntent stop = PendingIntent.getService(this, 1, new Intent(this, BtService.class).setAction(STOP), PendingIntent.FLAG_IMMUTABLE);
        Notification n = new Notification.Builder(this, "bt")
                .setSmallIcon(android.R.drawable.stat_sys_data_bluetooth)
                .setContentTitle(L.t("Bluetooth keyboard is on", "Bluetooth klavye açık"))
                .setContentIntent(open).setOngoing(true)
                .addAction(new Notification.Action.Builder(null, L.t("Disconnect", "Bağlantıyı kes"), stop).build())
                .build();
        try {
            if (Build.VERSION.SDK_INT >= 29) startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE);
            else startForeground(1, n);
        } catch (RuntimeException ignored) {} // ön plan servisi reddedilirse uygulama açıkken yine çalışır
        BtHid.get(this).start();
        return START_NOT_STICKY;
    }

    @Override public void onTaskRemoved(Intent i) { stopSelf(); }

    @Override public void onDestroy() {
        BtHid.get(this).stop();
        super.onDestroy();
    }
}
