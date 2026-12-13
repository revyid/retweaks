package dev.revy.retweaks;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Process-wide persistent Shell Task Manager:
 * Survives closing PopupActivity or MainActivity, keeps progress %, active task title,
 * and console log alive in memory AND persisted to SharedPreferences.
 */
final class ShellRunner {
    interface Listener {
        void onStateChanged(boolean busy, boolean showProgress, int pct, String title, String logText, Boolean lastOk);
    }

    private static final String PREF = "rt_shell_state";
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final List<Listener> LISTENERS = new CopyOnWriteArrayList<>();

    private static volatile boolean busy = false;
    private static volatile boolean showProgress = false;
    private static volatile int progressPct = 0;
    private static volatile String activeTitle = "";
    private static volatile String currentLog = "";
    private static volatile Boolean lastSuccess = null;
    private static boolean initialized = false;

    static synchronized void init(Context c) {
        if (initialized) return;
        initialized = true;
        SharedPreferences sp = c.getSharedPreferences(PREF, Context.MODE_PRIVATE);
        currentLog = sp.getString("last_log", "Ready · Saved endpoint: " + LocalAdb.savedHost(c) + ":" + LocalAdb.savedPort(c));
        activeTitle = sp.getString("last_title", "");
        progressPct = sp.getInt("last_pct", 0);
    }

    static void addListener(Context c, Listener l) {
        init(c);
        if (!LISTENERS.contains(l)) LISTENERS.add(l);
        l.onStateChanged(busy, showProgress, progressPct, activeTitle, currentLog, lastSuccess);
    }

    static void removeListener(Listener l) {
        LISTENERS.remove(l);
    }

    static boolean isBusy() { return busy; }

    static void appendExternalLog(Context c, String title, String log, boolean ok) {
        init(c);
        activeTitle = title;
        currentLog = log;
        lastSuccess = ok;
        persist(c);
        notifyAllListeners();
    }

    static void startTask(Context appCtx, String title, String cmd, boolean trackCompileProgress) {
        final Context c = appCtx.getApplicationContext();
        init(c);
        if (busy) return;

        busy = true;
        showProgress = trackCompileProgress;
        progressPct = 0;
        activeTitle = title;
        lastSuccess = null;
        final String host = LocalAdb.savedHost(c);
        final int port = LocalAdb.savedPort(c);
        currentLog = "$ " + cmd + "\nConnecting to " + host + ":" + port + "...";

        // Save custom command history
        c.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit().putString("last_cmd", cmd).apply();
        persist(c);
        notifyAllListeners();

        // Start foreground service so Android never kills the task when Popup closes
        Intent svc = new Intent(c, ShellService.class);
        svc.putExtra("title", title);
        svc.putExtra("cmd", cmd);
        svc.putExtra("compile", trackCompileProgress);
        try {
            c.startForegroundService(svc);
        } catch (Throwable t) {
            runInternal(c, title, cmd, trackCompileProgress, null);
        }
    }

    static String lastCustomCmd(Context c) {
        return c.getSharedPreferences(PREF, Context.MODE_PRIVATE).getString("last_cmd", "dumpsys battery | head -12");
    }

    interface ServiceHook {
        void onProgress(int pct, String line);
        void onDone(boolean ok, String summary);
    }

    static void runInternal(final Context c, final String title, final String cmd,
                            final boolean isCompile, final ServiceHook hook) {
        final String host = LocalAdb.savedHost(c);
        final int port = LocalAdb.savedPort(c);
        final int totalPkgs = Math.max(1, c.getPackageManager().getInstalledPackages(0).size());
        final int[] count = {0};
        final List<String> tail = new ArrayList<>();
        tail.add("$ " + cmd);

        new Thread(() -> {
            try {
                LocalAdb.execShell(c, host, port, cmd, line -> {
                    if (isCompile && (line.contains("Success") || line.contains("Failure") || line.startsWith("["))) {
                        count[0]++;
                        progressPct = Math.min(99, Math.round((count[0] * 100f) / totalPkgs));
                    }
                    synchronized (tail) {
                        tail.add(line);
                        int maxLines = isCompile ? 12 : 160;
                        if (tail.size() > maxLines) tail.remove(1);
                        StringBuilder sb = new StringBuilder();
                        for (int i = 0; i < tail.size(); i++) {
                            if (i > 0) sb.append('\n');
                            sb.append(tail.get(i));
                        }
                        currentLog = sb.toString();
                    }
                    if (hook != null) hook.onProgress(progressPct, line);
                    MAIN.post(ShellRunner::notifyAllListeners);
                });

                busy = false;
                if (isCompile) progressPct = 100;
                lastSuccess = true;
                String doneLine = tail.size() <= 1
                        ? "\n(completed with empty stdout)"
                        : ("\n— Exit OK" + (isCompile ? (" · " + count[0] + " packages") : ""));
                currentLog = currentLog + doneLine;

                // Automatically unlock 127.0.0.1:5555 offline mode if connected over Wi-Fi TLS port!
                persist(c);
                if (hook != null) hook.onDone(true, isCompile ? ("Compiled " + count[0] + " apps") : "Completed");
                MAIN.post(ShellRunner::notifyAllListeners);
            } catch (final Throwable err) {
                busy = false;
                lastSuccess = false;
                String msg = err.getMessage() != null ? err.getMessage() : err.getClass().getSimpleName();
                currentLog = "✗ Connection failed (" + host + ":" + port + "):\n" + msg
                        + "\n\nUse 'Pair Wireless (Notif)' once or tap 'Auto-Scan Wi-Fi'.";
                persist(c);
                if (hook != null) hook.onDone(false, "Failed: " + msg);
                MAIN.post(ShellRunner::notifyAllListeners);
            }
        }).start();
    }

    private static void persist(Context c) {
        c.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit()
                .putString("last_log", currentLog)
                .putString("last_title", activeTitle)
                .putInt("last_pct", progressPct)
                .apply();
    }

    private static void notifyAllListeners() {
        for (Listener l : LISTENERS) {
            l.onStateChanged(busy, showProgress, progressPct, activeTitle, currentLog, lastSuccess);
        }
    }
}
