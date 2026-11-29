package com.navree.openmuse;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;

/**
 * A foreground service that keeps OpenMuse alive while a task runs (the
 * agent keeps working after it opens other apps and our activity goes to the
 * background). Shows progress and a Stop button, then lets go when idle.
 */
public class MuseService extends Service {
    public static final String ACTION_STOP_TASK = "com.navree.openmuse.STOP_TASK";
    private static final String CHANNEL = "work";
    private static final Handler main = new Handler(Looper.getMainLooper());
    private static volatile MuseService instance;

    private final Runnable idleStop = () -> {
        Brain b = Brain.peek();
        if (b == null || !b.agent.busy()) {
            stopForeground(true);
            stopSelf();
        }
    };

    public static MuseService get() { return instance; }

    /** Best effort: Android may refuse to start a foreground service from the background; the task runs anyway. */
    static void start(Context c) {
        try {
            Intent i = new Intent(c, MuseService.class);
            if (Build.VERSION.SDK_INT >= 26) c.startForegroundService(i);
            else c.startService(i);
        } catch (Exception e) {
            AppLog.i("service: not started (" + e.getClass().getSimpleName() + "); continuing without it");
        }
    }

    static void stopTask() {
        Brain b = Brain.peek();
        if (b != null) b.stop();
    }

    /** Updates the notification after an agent state change. */
    static void refresh() {
        main.post(() -> {
            MuseService s = instance;
            if (s == null) return;
            try {
                ((NotificationManager) s.getSystemService(NOTIFICATION_SERVICE)).notify(1, s.build());
            } catch (Exception ignored) {}
            Brain b = Brain.peek();
            main.removeCallbacks(s.idleStop);
            if (b == null || !b.agent.busy()) main.postDelayed(s.idleStop, 60000);
        });
    }

    @Override public IBinder onBind(Intent intent) { return null; }

    @Override public void onCreate() {
        super.onCreate();
        instance = this;
        channel();
        try {
            if (Build.VERSION.SDK_INT >= 34) startForeground(1, build(), ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
            else startForeground(1, build());
        } catch (Exception e) {
            AppLog.i("service: startForeground failed: " + e);
        }
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && ACTION_STOP_TASK.equals(intent.getAction())) {
            stopTask();
            AppLog.i("task stopped from the notification");
        }
        refresh();
        return START_NOT_STICKY; // a task can't resume after the process dies; the journal marks it interrupted
    }

    @Override public void onDestroy() {
        main.removeCallbacks(idleStop);
        instance = null;
        super.onDestroy();
    }

    private void channel() {
        if (Build.VERSION.SDK_INT < 26) return;
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        nm.createNotificationChannel(new NotificationChannel(CHANNEL, "OpenMuse at work", NotificationManager.IMPORTANCE_LOW));
        nm.createNotificationChannel(new NotificationChannel("attention", "OpenMuse needs you", NotificationManager.IMPORTANCE_HIGH));
    }

    private Notification build() {
        Brain b = Brain.peek();
        boolean busy = b != null && b.agent.busy();
        Notification.Builder nb = Build.VERSION.SDK_INT >= 26 ? new Notification.Builder(this, CHANNEL) : new Notification.Builder(this);
        Intent open = new Intent(this, MainActivity.class).setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        PendingIntent pOpen = PendingIntent.getActivity(this, 0, open, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        String text;
        if (busy) {
            String phase = b.lastPhase;
            text = "Step " + b.lastStep + " · " + (phase.equals("acting") && !b.lastSummary.isEmpty() ? b.lastSummary
                    : phase.equals("asking") ? "Waiting for you" : "Thinking");
        } else text = "Ready";
        nb.setSmallIcon(R.drawable.ic_stat)
                .setContentTitle(busy ? "OpenMuse is working" : "OpenMuse")
                .setContentText(text)
                .setOngoing(busy)
                .setOnlyAlertOnce(true)
                .setContentIntent(pOpen);
        if (busy) {
            Intent stop = new Intent(this, MuseService.class).setAction(ACTION_STOP_TASK);
            PendingIntent pStop = PendingIntent.getService(this, 1, stop, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
            nb.addAction(new Notification.Action.Builder(null, "Stop", pStop).build());
        }
        return nb.build();
    }

    /** A heads-up notification when a task ends while the user is elsewhere. */
    void notifyAttention(String title, String text) {
        try {
            NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
            Notification.Builder nb = Build.VERSION.SDK_INT >= 26 ? new Notification.Builder(this, "attention") : new Notification.Builder(this);
            Intent open = new Intent(this, MainActivity.class).setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
            PendingIntent p = PendingIntent.getActivity(this, 2, open, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
            nb.setSmallIcon(R.drawable.ic_stat).setContentTitle(title).setContentText(text)
                    .setStyle(new Notification.BigTextStyle().bigText(text))
                    .setAutoCancel(true).setContentIntent(p);
            nm.notify(2, nb.build());
        } catch (Exception e) {
            AppLog.i("notify: " + e);
        }
    }
}
