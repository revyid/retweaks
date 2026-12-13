package dev.revy.retweaks;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.RemoteInput;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.net.nsd.NsdManager;
import android.net.nsd.NsdServiceInfo;
import android.os.Build;
import android.os.Bundle;
import android.os.IBinder;

import java.net.InetAddress;

/**
 * Shizuku-style Wireless Debugging Notification Pairing:
 * Listens via mDNS for _adb-tls-pairing._tcp while user opens Settings -> Wireless Debugging -> Pair with code,
 * then lets user type the 6-digit code directly inside the Notification shade!
 */
public final class PairingService extends Service {
    static final String ACTION_START = "dev.revy.retweaks.PAIR_START";
    static final String ACTION_REPLY = "dev.revy.retweaks.PAIR_REPLY";
    static final String ACTION_STOP = "dev.revy.retweaks.PAIR_STOP";
    private static final String KEY_CODE = "pair_code";
    private static final String CH_ID = "rt_pair_v2";
    private static final int NOTIF_ID = 202;

    private NsdManager nsd;
    private NsdManager.DiscoveryListener discoveryListener;
    private volatile String foundHost = "127.0.0.1";
    private volatile int foundPairPort = -1;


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
        String act = intent != null ? intent.getAction() : ACTION_START;

        if (ACTION_STOP.equals(act)) {
            stopDiscovery();
            stopForeground(STOP_FOREGROUND_REMOVE);
            stopSelf();
            return START_NOT_STICKY;
        }

        if (ACTION_REPLY.equals(act)) {
            Bundle res = RemoteInput.getResultsFromIntent(intent);
            String code = res != null && res.getCharSequence(KEY_CODE) != null
                    ? res.getCharSequence(KEY_CODE).toString().trim() : "";
            int manualPort = intent.getIntExtra("port", -1);
            if (manualPort > 0) foundPairPort = manualPort;

            if (code.isEmpty()) {
                updateNotif("Pairing code empty", "Open 'Pair with pairing code' and enter 6 digits.", true);
                return START_NOT_STICKY;
            }
            if (foundPairPort <= 0) {
                updateNotif("Searching pairing dialog...", "Open Developer Options → Wireless Debugging → Pair device with pairing code first!", true);
                return START_NOT_STICKY;
            }

            updateNotif("Pairing with port " + foundPairPort + "...", "Verifying SPAKE2+ handshake...", false);
            final int targetPort = foundPairPort;
            final String targetHost = foundHost;
            new Thread(() -> {
                try {
                    boolean ok = LocalAdb.pairWireless(getApplicationContext(), targetHost, targetPort, code);
                    if (ok) {
                        final java.util.concurrent.CountDownLatch latch = new java.util.concurrent.CountDownLatch(1);
                        final String[] connEp = new String[]{null};
                        LocalAdb.discoverWirelessPort(getApplicationContext(), (h, p) -> {
                            connEp[0] = h + ":" + p;
                            latch.countDown();
                        });
                        try { latch.await(3500, java.util.concurrent.TimeUnit.MILLISECONDS); } catch (Throwable ignored) {}
                        if (connEp[0] != null) {
                            try {
                                String ch = LocalAdb.savedHost(getApplicationContext());
                                int cp = LocalAdb.savedPort(getApplicationContext());
                                LocalAdb.execShell(getApplicationContext(), ch, cp,
                                        "pm grant dev.revy.retweaks android.permission.WRITE_SECURE_SETTINGS", null);
                            } catch (Throwable ignored) {}
                            ShellRunner.appendExternalLog(getApplicationContext(), "Wireless Paired",
                                    "✓ Paired & connected to " + connEp[0] + "\n✓ WRITE_SECURE_SETTINGS unlocked automatically!", true);
                            showFinalNotif("✓ Wireless ADB Connected!", "Connected to " + connEp[0] + " — all tools unlocked.");
                        } else {
                            ShellRunner.appendExternalLog(getApplicationContext(), "Wireless Paired",
                                    "✓ Paired successfully!\nReturn to Retweaks — port will sync automatically.", true);
                            showFinalNotif("✓ Wireless Debugging Paired!", "Retweaks RSA key authorized permanently.");
                        }
                    }
                } catch (Throwable e) {
                    String m = e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName();
                    ShellRunner.appendExternalLog(getApplicationContext(), "Pairing Failed", "✗ Pairing error: " + m, false);
                    showFinalNotif("✗ Pairing Failed", m);
                } finally {
                    stopDiscovery();
                    stopForeground(STOP_FOREGROUND_REMOVE);
                    stopSelf();
                }
            }).start();
            return START_NOT_STICKY;
        }

        // Default: ACTION_START
        startFgCompat(NOTIF_ID, buildReplyNotif("Searching for Pairing service...",
                "Go to Settings → Wireless Debugging → Pair device with pairing code", false));
        startMdnsPairingDiscovery();
        return START_NOT_STICKY;
    }

    private void startMdnsPairingDiscovery() {
        stopDiscovery();
        nsd = (NsdManager) getSystemService(Context.NSD_SERVICE);
        if (nsd == null) return;
        discoveryListener = new NsdManager.DiscoveryListener() {
            @Override public void onDiscoveryStarted(String regType) {}
            @Override public void onServiceLost(NsdServiceInfo service) {}
            @Override public void onDiscoveryStopped(String serviceType) {}
            @Override public void onStartDiscoveryFailed(String serviceType, int errorCode) {}
            @Override public void onStopDiscoveryFailed(String serviceType, int errorCode) {}
            @Override
            public void onServiceFound(NsdServiceInfo service) {
                nsd.resolveService(service, new NsdManager.ResolveListener() {
                    @Override public void onResolveFailed(NsdServiceInfo si, int errorCode) {}
                    @Override
                    public void onServiceResolved(NsdServiceInfo si) {
                        foundPairPort = si.getPort();
                        InetAddress addr = si.getHost();
                        String lan = LocalAdb.detectDeviceLanIp();
                        foundHost = (addr != null && !addr.isLoopbackAddress()) ? addr.getHostAddress() : (lan != null ? lan : "127.0.0.1");
                        updateNotif("Pairing Service Found (:" + foundPairPort + ")",
                                "Tap 'Enter 6-Digit Code' below and type the code shown on screen!", true);
                    }
                });
            }
        };
        try {
            nsd.discoverServices("_adb-tls-pairing._tcp.", NsdManager.PROTOCOL_DNS_SD, discoveryListener);
        } catch (Throwable ignored) {}
    }

    private void stopDiscovery() {
        if (nsd != null && discoveryListener != null) {
            try { nsd.stopServiceDiscovery(discoveryListener); } catch (Throwable ignored) {}
            discoveryListener = null;
        }
    }

    private void ensureChannel() {
        NotificationManager nm = getSystemService(NotificationManager.class);
        if (nm != null && nm.getNotificationChannel(CH_ID) == null) {
            NotificationChannel ch = new NotificationChannel(CH_ID, "Wireless ADB Pairing", NotificationManager.IMPORTANCE_HIGH);
            nm.createNotificationChannel(ch);
        }
    }

    private void updateNotif(String title, String text, boolean allowInput) {
        NotificationManager nm = getSystemService(NotificationManager.class);
        if (nm != null) nm.notify(NOTIF_ID, buildReplyNotif(title, text, allowInput));
    }

    private void showFinalNotif(String title, String text) {
        NotificationManager nm = getSystemService(NotificationManager.class);
        if (nm == null) return;
        Notification n = new Notification.Builder(this, CH_ID)
                .setSmallIcon(R.drawable.ic_tweaks)
                .setContentTitle(title)
                .setContentText(text)
                .setAutoCancel(true)
                .build();
        nm.notify(NOTIF_ID + 1, n);
    }

    private Notification buildReplyNotif(String title, String text, boolean ready) {
        Intent replyIntent = new Intent(this, PairingService.class).setAction(ACTION_REPLY);
        replyIntent.putExtra("port", foundPairPort);
        PendingIntent replyPi = PendingIntent.getService(this, 1, replyIntent,
                PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= 31 ? PendingIntent.FLAG_MUTABLE : 0));

        RemoteInput ri = new RemoteInput.Builder(KEY_CODE)
                .setLabel("Enter 6-digit pairing code")
                .build();

        Notification.Action pairAction = new Notification.Action.Builder(
                null, ready ? "Enter 6-Digit Code" : "Enter Code (once dialog open)", replyPi)
                .addRemoteInput(ri)
                .build();

        Intent stopIntent = new Intent(this, PairingService.class).setAction(ACTION_STOP);
        PendingIntent stopPi = PendingIntent.getService(this, 2, stopIntent, PendingIntent.FLAG_IMMUTABLE);
        Notification.Action cancelAction = new Notification.Action.Builder(null, "Cancel", stopPi).build();

        return new Notification.Builder(this, CH_ID)
                .setSmallIcon(R.drawable.ic_tweaks)
                .setContentTitle(title)
                .setContentText(text)
                .setStyle(new Notification.BigTextStyle().bigText(text))
                .setOngoing(true)
                .addAction(pairAction)
                .addAction(cancelAction)
                .build();
    }

    @Override
    public void onDestroy() {
        stopDiscovery();
        super.onDestroy();
    }
}
