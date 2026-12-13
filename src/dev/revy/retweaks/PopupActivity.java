package dev.revy.retweaks;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.app.Activity;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.VelocityTracker;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.Window;
import android.widget.FrameLayout;
import android.widget.ScrollView;

/** Native 60fps draggable bottom-sheet popup launched from Quick Settings Tile. */
public class PopupActivity extends Activity {
    private RetweaksPanel panel;
    private View scrim;
    private FrameLayout sheet;
    private Decor.CreationBanner backdropArt;
    private ScrollView sheetScroll;
    private Theme currentTheme;
    private boolean closing = false;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        overridePendingTransition(0, 0);
        currentTheme = new Theme(this);
        Window w = getWindow();
        w.setDecorFitsSystemWindows(false);

        DraggableRoot root = new DraggableRoot();

        scrim = new View(this);
        scrim.setBackgroundColor(0x8C000000);
        scrim.setAlpha(0f);
        scrim.setOnClickListener(v -> animateClose());
        root.addView(scrim, new FrameLayout.LayoutParams(-1, -1));

        sheet = new FrameLayout(this);
        applySheetBg(currentTheme);
        sheet.setClickable(true);
        sheet.setClipChildren(true);
        sheet.setElevation(Theme.dp(this, 16));

        // Ambient background art + glowing animated stipple spark behind Popup UI!
        backdropArt = new Decor.CreationBanner(this, currentTheme, true);
        FrameLayout.LayoutParams artLp = new FrameLayout.LayoutParams(-1, -2, Gravity.TOP);
        artLp.topMargin = Theme.dp(this, 22);
        sheet.addView(backdropArt, artLp);

        sheetScroll = new ScrollView(this);
        sheetScroll.setVerticalScrollBarEnabled(false);
        sheetScroll.setOverScrollMode(View.OVER_SCROLL_NEVER);

        Widgets.ToastOverlay toasts = new Widgets.ToastOverlay(this, currentTheme);
        panel = new RetweaksPanel(this, currentTheme, true, toasts, this::animateClose);
        panel.setThemeChangeCallback(newTh -> {
            currentTheme = newTh;
            applySheetBg(newTh);
            if (backdropArt != null) backdropArt.setTheme(newTh);
        });

        sheetScroll.addView(panel.root, new FrameLayout.LayoutParams(-1, -2));
        sheet.addView(sheetScroll, new FrameLayout.LayoutParams(-1, -2));

        int maxH = Math.round(getResources().getDisplayMetrics().heightPixels * 0.86f);
        FrameLayout.LayoutParams slp = new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM);
        root.addView(sheet, slp);
        sheetScroll.setLayoutParams(new FrameLayout.LayoutParams(-1, -2));

        FrameLayout.LayoutParams tlp = new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        root.addView(toasts, tlp);

        final int side = Theme.dp(this, 22);
        root.setOnApplyWindowInsetsListener((v, insets) -> {
            int bot = insets.getSystemWindowInsetBottom();
            panel.root.setPadding(side, Theme.dp(this, 16), side, bot + Theme.dp(this, 24));
            toasts.setPadding(0, 0, 0, bot + Theme.dp(this, 14));
            return insets;
        });

        setContentView(root);

        // Cap sheet height to 86% screen & animate open on RenderThread
        sheet.post(() -> {
            checkAndRequestStartupPermissions();
            if (sheet.getHeight() > maxH) {
                FrameLayout.LayoutParams clp = (FrameLayout.LayoutParams) sheet.getLayoutParams();
                clp.height = maxH;
                sheet.setLayoutParams(clp);
            }
            float h = Math.max(sheet.getHeight(), Theme.dp(this, 360));
            sheet.setTranslationY(h);
            scrim.animate().alpha(1f).setDuration(320).setInterpolator(Theme.OUT).start();
            sheet.animate().translationY(0f).setDuration(400).setInterpolator(Theme.OUT).start();
        });
    }

    private void applySheetBg(Theme th) {
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(th.bg);
        float r = Theme.dp(this, 26);
        bg.setCornerRadii(new float[]{r, r, r, r, 0, 0, 0, 0});
        bg.setStroke(Math.max(1, Theme.dp(this, 1)), th.line2);
        sheet.setBackground(bg);
    }

    private void animateClose() {
        if (closing) return;
        closing = true;
        float h = Math.max(sheet.getHeight(), Theme.dp(this, 380));
        scrim.animate().alpha(0f).setDuration(240).setInterpolator(Theme.OUT2).start();
        sheet.animate().translationY(h).setDuration(260).setInterpolator(Theme.OUT2)
                .setListener(new AnimatorListenerAdapter() {
                    @Override public void onAnimationEnd(Animator animation) {
                        finish();
                        overridePendingTransition(0, 0);
                    }
                }).start();
    }

    @Override
    public void onBackPressed() {
        animateClose();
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

    @Override
    protected void onStop() {
        super.onStop();
        if (!isFinishing()) {
            finish();
            overridePendingTransition(0, 0);
        }
    }

    /** Intercepts downward swipe gestures on the sheet smoothly without fighting inner scroll. */
    private final class DraggableRoot extends FrameLayout {
        private final int slop = ViewConfiguration.get(PopupActivity.this).getScaledTouchSlop();
        private float downX, downY;
        private boolean dragging = false;
        private boolean startedInsideSheet = false;
        private boolean startedInTopHeader = false;
        private VelocityTracker vt;

        DraggableRoot() { super(PopupActivity.this); }

        @Override
        public boolean onInterceptTouchEvent(MotionEvent e) {
            if (closing) return false;
            int a = e.getActionMasked();
            if (a == MotionEvent.ACTION_DOWN) {
                dragging = false;
                downX = e.getRawX();
                downY = e.getRawY();
                int[] loc = new int[2];
                sheet.getLocationOnScreen(loc);
                startedInsideSheet = downY >= loc[1];
                startedInTopHeader = startedInsideSheet && (downY - loc[1]) <= Theme.dp(PopupActivity.this, 88);
                if (vt != null) vt.recycle();
                vt = VelocityTracker.obtain();
                vt.addMovement(e);
                return false;
            } else if (a == MotionEvent.ACTION_MOVE && startedInsideSheet) {
                if (vt != null) vt.addMovement(e);
                float dy = e.getRawY() - downY;
                float dx = e.getRawX() - downX;
                boolean atTop = sheetScroll == null || !sheetScroll.canScrollVertically(-1);
                if (dy > slop && Math.abs(dy) > Math.abs(dx) && (startedInTopHeader || atTop)) {
                    dragging = true;
                    sheet.animate().cancel();
                    scrim.animate().cancel();
                    return true;
                }
            }
            return false;
        }

        @Override
        public boolean onTouchEvent(MotionEvent e) {
            if (!dragging || closing) return super.onTouchEvent(e);
            if (vt != null) vt.addMovement(e);
            int a = e.getActionMasked();
            if (a == MotionEvent.ACTION_MOVE) {
                float dy = e.getRawY() - downY;
                float offset = dy > 0 ? dy : dy * 0.16f;
                sheet.setTranslationY(offset);
                float h = Math.max(1f, sheet.getHeight());
                float prog = Math.min(1f, Math.max(0f, offset / h));
                scrim.setAlpha(1f - prog * 0.85f);
                return true;
            } else if (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL) {
                dragging = false;
                float dy = e.getRawY() - downY;
                float vy = 0f;
                if (vt != null) {
                    vt.computeCurrentVelocity(1000);
                    vy = vt.getYVelocity();
                    vt.recycle();
                    vt = null;
                }
                float threshold = Math.min(Theme.dp(PopupActivity.this, 120), sheet.getHeight() * 0.25f);
                if (dy > threshold || (dy > Theme.dp(PopupActivity.this, 32) && vy > 850f)) {
                    animateClose();
                } else {
                    sheet.animate().translationY(0f).setDuration(340).setInterpolator(Theme.OUT).start();
                    scrim.animate().alpha(1f).setDuration(300).setInterpolator(Theme.OUT).start();
                }
                return true;
            }
            return true;
        }
    }
}
