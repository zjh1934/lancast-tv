package com.lancast.tv;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.IBinder;

/** 前台服务：让电视端在后台常驻监听，手机随时可以发起投屏。 */
public class ReceiverService extends Service {
    private static final String CHANNEL = "lancast_tv";

    @Override
    public void onCreate() {
        super.onCreate();
        try {
            startForeground(1, buildNotification());
        } catch (Throwable ignored) {
        }
        ReceiverCore.get(this).start();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        return START_STICKY;
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    private Notification buildNotification() {
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm != null) {
                NotificationChannel ch = new NotificationChannel(CHANNEL, "后台投屏", NotificationManager.IMPORTANCE_LOW);
                nm.createNotificationChannel(ch);
            }
        }
        Intent open = new Intent(this, MainActivity.class);
        int flags = Build.VERSION.SDK_INT >= 23 ? PendingIntent.FLAG_IMMUTABLE : 0;
        PendingIntent pi = PendingIntent.getActivity(this, 0, open, flags);
        Notification.Builder b;
        if (Build.VERSION.SDK_INT >= 26) {
            b = new Notification.Builder(this, CHANNEL);
        } else {
            b = new Notification.Builder(this);
        }
        b.setContentTitle("后台投屏 · 电视端运行中");
        b.setContentText("等待手机发起投屏");
        b.setSmallIcon(R.drawable.ic_stat);
        b.setContentIntent(pi);
        b.setOngoing(true);
        return b.build();
    }
}
