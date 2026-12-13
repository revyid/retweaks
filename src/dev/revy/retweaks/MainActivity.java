package dev.revy.retweaks;

import android.animation.ArgbEvaluator;
import android.animation.ValueAnimator;
import android.app.Activity;
import android.os.Build;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.view.WindowInsetsController;
import android.widget.FrameLayout;
import android.widget.ScrollView;

public class MainActivity extends Activity {
    private RetweaksPanel panel;
    private ScrollView scroll;
    private Theme currentTheme;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        currentTheme = new Theme(this);
        Window w = getWindow();
        w.setDecorFitsSystemWindows(false);

        FrameLayout container = new FrameLayout(this);
        container.setBackgroundColor(currentTheme.bg);

        scroll = new ScrollView(this);
        scroll.setBackgroundColor(currentTheme.bg);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setOverScrollMode(View.OVER_SCROLL_NEVER);

        Widgets.ToastOverlay toasts = new Widgets.ToastOverlay(this, currentTheme);
        panel = new RetweaksPanel(this, currentTheme, false, toasts, null);
        scroll.addView(panel.root, new FrameLayout.LayoutParams(-1, -2));
        container.addView(scroll, new FrameLayout.LayoutParams(-1, -1));

        final View statusBarGuard = new View(this);
        statusBarGuard.setBackgroundColor(currentTheme.bg);
        statusBarGuard.setElevation(Theme.dp(this, 4));
        container.addView(statusBarGuard, new FrameLayout.LayoutParams(-1, 0, Gravity.TOP));

        panel.setThemeChangeCallback(newTh -> {
            ValueAnimator bgAnim = ValueAnimator.ofObject(new ArgbEvaluator(), currentTheme.bg, newTh.bg);
            bgAnim.setDuration(360);
            bgAnim.addUpdateListener(a -> {
                int col = (int) a.getAnimatedValue();
                container.setBackgroundColor(col);
                scroll.setBackgroundColor(col);
                statusBarGuard.setBackgroundColor(col);
            });
            bgAnim.start();
            currentTheme = newTh;
            updateSystemBars(newTh);
        });

        FrameLayout.LayoutParams tlp = new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        container.addView(toasts, tlp);

        final int side = Theme.dp(this, 22);
        container.setOnApplyWindowInsetsListener((v, insets) -> {
            int top = insets.getSystemWindowInsetTop();
            int bot = insets.getSystemWindowInsetBottom();
            FrameLayout.LayoutParams sglp = (FrameLayout.LayoutParams) statusBarGuard.getLayoutParams();
            if (sglp.height != top) {
                sglp.height = top;
                statusBarGuard.setLayoutParams(sglp);
            }
            panel.root.setPadding(side, top + Theme.dp(this, 18), side, bot + Theme.dp(this, 36));
            toasts.setPadding(0, 0, 0, bot + Theme.dp(this, 16));
            return insets;
        });

        setContentView(container);
        container.post(() -> {
            updateSystemBars(currentTheme);
            checkAndRequestStartupPermissions();
        });
    }

    private void updateSystemBars(Theme th) {
        try {
            if (Build.VERSION.SDK_INT >= 30 && getWindow() != null && getWindow().getDecorView() != null) {
                WindowInsetsController ic = getWindow().getDecorView().getWindowInsetsController();
                if (ic != null) {
                    int mask = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                            | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
                    ic.setSystemBarsAppearance(th.dark ? 0 : mask, mask);
                }
            }
        } catch (Throwable ignored) {}
    }


    private void checkAndRequestStartupPermissions() {
        if (android.os.Build.VERSION.SDK_INT >= 33) {
            if (checkSelfPermission("android.permission.POST_NOTIFICATIONS")
                    != android.content.pm.PackageManager.PERMISSION_GRANTED) {
                getSharedPreferences("retweaks", MODE_PRIVATE).edit().putBoolean("asked_notif_perm", true).apply();
                requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"}, 1001);
            }
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (panel != null) panel.refresh(false);
    }

    @Override
    protected void onPause() {
        super.onPause();
        if (panel != null) panel.onHostPause();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (panel != null) panel.onHostResume();
    }
}
