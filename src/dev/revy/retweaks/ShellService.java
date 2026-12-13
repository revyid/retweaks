package dev.revy.retweaks;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.IBinder;

/** Keeps long-running ADB tasks (like 3-minute speed-profile compilation) alive when UI/Popup closes. */
public final class ShellService extends Service {
    private static final String CH_ID = "rt_shell";
    private static final int NOTIF_ID = 101;


    private void startFgCompat(int id, Notification n) {
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(id, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC);
        } else {
            startForeground(id, n);
        }
    }

    @Override
    public IBinder onBind(Intent intent) { return null; }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        ensureChannel();
        if (intent == null) {
            stopSelf();
            return START_NOT_STICKY;
        }
        final String title = intent.getStringExtra("title");
        final String cmd = intent.getStringExtra("cmd");
        final boolean isCompile = intent.getBooleanExtra("compile", false);

        startFgCompat(NOTIF_ID, buildNotif(title != null ? title : "Running Shell Task", "Starting...", 0, isCompile, true));

        final NotificationManager nm = getSystemService(NotificationManager.class);
        final long[] lastUpdate = {0};

        ShellRunner.runInternal(getApplicationContext(), title, cmd, isCompile, new ShellRunner.ServiceHook() {
            @Override
            public void onProgress(int pct, String line) {
                long now = System.currentTimeMillis();
                if (nm != null && now - lastUpdate[0] > 450) {
                    lastUpdate[0] = now;
                    nm.notify(NOTIF_ID, buildNotif(title, line, pct, isCompile, true));
                }
            }

            @Override
            public void onDone(boolean ok, String summary) {
                stopForeground(STOP_FOREGROUND_REMOVE);
                if (nm != null) {
                    nm.notify(NOTIF_ID + 1, buildNotif((ok ? "✓ " : "✗ ") + title, summary, 100, false, false));
                }
                stopSelf();
            }
        });

        return START_NOT_STICKY;
    }

    private void ensureChannel() {
        NotificationManager nm = getSystemService(NotificationManager.class);
        if (nm != null && nm.getNotificationChannel(CH_ID) == null) {
            NotificationChannel ch = new NotificationChannel(CH_ID, "Retweaks Background Tasks", NotificationManager.IMPORTANCE_LOW);
            nm.createNotificationChannel(ch);
        }
    }

    private Notification buildNotif(String title, String sub, int pct, boolean progress, boolean ongoing) {
        Intent open = new Intent(this, MainActivity.class);
        PendingIntent pi = PendingIntent.getActivity(this, 0, open, PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder b = new Notification.Builder(this, CH_ID)
                .setSmallIcon(R.drawable.ic_tweaks)
                .setContentTitle(title)
                .setContentText(sub)
                .setContentIntent(pi)
                .setOngoing(ongoing)
                .setOnlyAlertOnce(true);
        if (progress) {
            b.setProgress(100, pct, pct <= 0);
        }
        return b.build();
    }
}
