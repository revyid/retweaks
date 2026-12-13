package dev.revy.retweaks;

import android.animation.ValueAnimator;
import android.app.Activity;
import android.app.ActivityManager;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.os.BatteryManager;
import android.os.Build;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.os.StatFs;
import android.provider.Settings;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.util.DisplayMetrics;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.io.BufferedReader;
import java.io.FileReader;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * Clean, Calm Universal Android UI (AOSP, Pixel, HyperOS, ColorOS, OxygenOS, NothingOS, Funtouch, One UI):
 * - 4 Clear Tabs: System | Screen | Apps | Engine
 * - Compact clutter-free Popup vs Editorial Full App
 * - Progressive disclosure (collapsible Accordions) so nothing overwhelms the screen
 * - Dynamic physical resolution & refresh-rate detection for ANY Android phone/tablet
 * - Automatic grey-out & lock for ADB-only sections when Wireless ADB is disconnected
 */
final class RetweaksPanel {
    interface ThemeChangeCallback { void onThemeChanged(Theme newTheme); }

    private static final class TweakItem {
        final String key, label;
        final LinearLayout row;
        final TextView title, desc;
        final View divider;
        final Widgets.PillSwitch sw;
        TweakItem(String k, String l, LinearLayout r, TextView t, TextView d, View div, Widgets.PillSwitch s) {
            key = k; label = l; row = r; title = t; desc = d; divider = div; sw = s;
        }
    }

    private static final class Accordion {
        final LinearLayout wrap, header, body;
        final View topDiv;
        final TextView title, badge, plus;
        boolean open = false;
        Accordion(LinearLayout w, View td, LinearLayout h, TextView t, TextView b, TextView p, LinearLayout bd) {
            wrap = w; topDiv = td; header = h; title = t; badge = b; plus = p; body = bd;
        }
    }

    private static final class AppEntry {
        final String label, pkg;
        final boolean system;
        boolean enabled;
        AppEntry(String l, String p, boolean sys, boolean en) {
            label = l; pkg = p; system = sys; enabled = en;
        }
    }

    final LinearLayout root;
    private final Activity act;
    private final boolean popup;
    private final Widgets.ToastOverlay toasts;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final int[] nativeRes;   // [physW, physH] dynamically detected on any phone
    private final int stockDpi;      // dynamically detected ro.sf.lcd_density
    private final int maxHwHz;       // dynamically detected 60 / 90 / 120 / 144 Hz
    private final String osName;     // HyperOS / ColorOS / OxygenOS / One UI / Android
    private final String socName;

    private Theme th;
    private ThemeChangeCallback themeCb;
    private boolean tickerRunning = false;
    private int adbState = 0; // 0=offline, 1=needs_pair, 2=online
    private boolean updatingInputs = false;

    // Shared themed views
    private final List<View> dividers = new ArrayList<>();
    private final List<TextView> sectionCaps = new ArrayList<>();
    private final List<Accordion> accordions = new ArrayList<>();
    private final List<TweakItem> items = new ArrayList<>();

    // Header & Hero
    private View grabber;
    private TextView brandCap, themeBtn, closeBtn, heroTitle, heroSub;
    private Decor.CreationBanner creationBanner;
    private Decor.MeanderView meanderL, meanderR;
    private TextView creationCap;
    private Decor.RomanNiche romanNiche;
    private Decor.LaurelDivider laurelDivider;
    private LinearLayout permCard;
    private TextView permTitle, permSub, permActBtn1, permActBtn2, footerLeft, footerRight;
    private LinearLayout permBtnRow;

    // Profile Segmented Control
    private Widgets.SegmentedBar segBar;

    // 4 Spacious Tabs: System | Screen | Apps | Engine
    private static final int TAB_COUNT = 4;
    private final TextView[] tabBtns = new TextView[TAB_COUNT];
    private final LinearLayout[] tabPanels = new LinearLayout[TAB_COUNT];
    private View tabBaseLine, tabBar;
    private int activeTab = 0;

    // Tab 0: System
    private LinearLayout memStripCard;
    private TextView memStripTitle, memStripSub, freeRamBtn;
    private final String[] dnsLabels = {"Default", "1.1.1.1", "AdGuard", "Quad9", "Mullvad"};
    private final TextView[] dnsChips = new TextView[5];
    private final int[] procLimVals = {8, 16, 32};
    private final String[] procLimLabels = {"8 · Tight", "16 · Balanced", "32 · Default"};
    private final TextView[] procLimChips = new TextView[3];

    // Tab 1: Screen (Universal)
    private final float[] animValues = {0f, 0.25f, 0.5f, 1f};
    private final String[] animLabels = {"0×", "0.25×", "0.5×", "1×"};
    private final TextView[] animChips = new TextView[4];
    private TextView[] hzChips;
    private final float[] fontValues = {0.85f, 1.0f, 1.15f};
    private final String[] fontLabels = {"Small", "Default", "Large"};
    private final TextView[] fontChips = new TextView[3];
    private final int[] ptrVals = {0, 4, 7};
    private final String[] ptrLabels = {"Normal", "Fast", "Max"};
    private final TextView[] ptrChips = new TextView[3];
    private final int[] timeoutSecs = {15, 30, 60, 300};
    private final String[] timeoutLabels = {"15s", "30s", "1m", "5m"};
    private final TextView[] timeoutChips = new TextView[4];
    private final int[] lpVals = {250, 400, 500};
    private final String[] lpLabels = {"250ms Fast", "400ms Bal", "500ms Stock"};
    private final TextView[] lpChips = new TextView[3];
    private final String[] immLabels = {"Normal", "No Status", "No Nav", "Fullscreen"};
    private final TextView[] immChips = new TextView[4];

    private Accordion resAdbAcc;
    private LinearLayout adbDisplayLockBox;
    private TextView activeResSummaryTxt;
    private final TextView[] resScaleChips = new TextView[3]; // 75%, 85%, 100%
    private final TextView[] dpiScaleChips = new TextView[3]; // Compact, Stock, Large
    private EditText customDpiInput;
    private View customDpiLine;
    private TextView applyDpiBtn, resetDispBtn;

    // Tab 2: Apps
    private EditText appSearchInput;
    private View appSearchLine;
    private TextView filterUserChip, filterSysChip, filterDisabledChip, appCountTxt;
    private LinearLayout appListContainer;
    private int appFilterMode = 0;
    private List<AppEntry> allAppsCache = null;

    // Tab 3: Engine (Clean Live Telemetry + Guided ADB Shell)
    private final LinearLayout[] statBoxes = new LinearLayout[4];
    private final TextView[] statNums = new TextView[4];
    private final TextView[] statSubs = new TextView[4];
    private final TextView[] statCaps = new TextView[4];
    private TextView hwSummaryTxt;

    private LinearLayout shellStatusCard, shellSetupRow, adbShellActionsBox;

    private TextView shellStateTitle, shellStateSub, autoConnBtn, pairEasyBtn, openDevBtn;
    private int compileModeIdx = 0; // 0=speed-profile, 1=verify, 2=everything
    private final String[] compileModes = {"speed-profile -a", "speed-profile -f -a", "verify -f -a"};
    private final String[] compileModeLabels = {"Balanced", "Force Rebuild", "Reclaim GB"};
    private final TextView[] compileModeChips = new TextView[3];
    private final List<TextView> actionTitles = new ArrayList<>();
    private final List<TextView> actionDescs = new ArrayList<>();
    private TextView compileBtn, trimCacheBtn, fstrimBtn, deepKillBtn, forceDozeBtn, resetBatBtn;

    private LinearLayout progressWrap, consoleCard;
    private View progressTrack, progressFill;
    private TextView progressPctTxt, activeTaskBannerTxt, consoleLogTxt, copyLogBtn;
    private EditText hostInput, portInput, customCmdInput;
    private View hostLine, portLine, customCmdLine;
    private TextView autoDetectEpBtn, selfGrantBtn, runCustomCmdBtn;
    private Accordion termAcc;

    private final ShellRunner.Listener shellListener = new ShellRunner.Listener() {
        @Override
        public void onStateChanged(boolean busy, boolean showProg, int pct, String title, String logText, Boolean lastOk) {
            if (consoleLogTxt == null) return;
            progressWrap.setVisibility((busy && showProg) ? View.VISIBLE : View.GONE);
            boolean hasRun = busy || (title != null && !title.isEmpty() && lastOk != null);
            consoleCard.setVisibility((hasRun || (termAcc != null && termAcc.open)) ? View.VISIBLE : View.GONE);
            if (busy) {
                activeTaskBannerTxt.setVisibility(View.VISIBLE);
                activeTaskBannerTxt.setText("Running · " + title + (showProg ? (" (" + pct + "%)") : "..."));
                activeTaskBannerTxt.setTextColor(th.info);
            } else if (hasRun) {
                activeTaskBannerTxt.setVisibility(View.VISIBLE);
                activeTaskBannerTxt.setText((Boolean.TRUE.equals(lastOk) ? "Done · " : "Failed · ") + title);
                activeTaskBannerTxt.setTextColor(Boolean.TRUE.equals(lastOk) ? th.ok : th.err);
                String ep = LocalAdb.savedHost(act) + ":" + LocalAdb.savedPort(act);
                if (Boolean.TRUE.equals(lastOk)) {
                    if ("Wireless Paired".equals(title)) {
                        probeAdbStatus();
                    } else {
                        setAdbUiState(2, ep);
                    }
                } else if (logText != null && (logText.toUpperCase().contains("CERTIFICATE_UNKNOWN") || logText.contains("paired yet"))) {
                    setAdbUiState(1, ep);
                } else {
                    setAdbUiState(0, ep);
                }
            } else {
                activeTaskBannerTxt.setVisibility(View.GONE);
            }
            setProgressPct(pct);
            consoleLogTxt.setText(logText);
        }
    };

    private final Runnable liveTicker = new Runnable() {
        @Override
        public void run() {
            if (!tickerRunning) return;
            updateLiveTelemetry();
            handler.postDelayed(this, 1000);
        }
    };

    RetweaksPanel(Activity act, Theme th, boolean popup, Widgets.ToastOverlay toasts, Runnable onClose) {
        this.act = act;
        this.th = th;
        this.popup = popup;
        this.toasts = toasts;
        this.nativeRes = Tweaks.detectPhysicalResolution(act);
        this.stockDpi = Tweaks.detectStockDpi();
        this.maxHwHz = Tweaks.detectMaxHardwareHz(act);
        this.osName = Tweaks.detectOsLabel();
        this.socName = Tweaks.detectSocLabel();

        root = new LinearLayout(act);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setFocusable(true);
        root.setFocusableInTouchMode(true);

        // 0. Grabber (Popup only)
        if (popup) {
            LinearLayout gz = new LinearLayout(act);
            gz.setGravity(Gravity.CENTER);
            gz.setPadding(0, dp(0), 0, dp(14));
            grabber = new View(act);
            gz.addView(grabber, new LinearLayout.LayoutParams(dp(38), dp(4)));
            root.addView(gz, new LinearLayout.LayoutParams(-1, -2));
        }

        // 1. Clean Top Bar
        LinearLayout header = new LinearLayout(act);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);

        if (popup) {
            // Ultra-clean single-line title inside Popup so controls appear immediately!
            heroTitle = new TextView(act);
            heroTitle.setTypeface(Theme.serif(act));
            heroTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 30f);
            heroTitle.setIncludeFontPadding(false);
            header.addView(heroTitle, new LinearLayout.LayoutParams(0, -2, 1f));
        } else {
            brandCap = Widgets.cap(act, "Retweaks · v1.0", th);
            header.addView(brandCap, new LinearLayout.LayoutParams(0, -2, 1f));
        }

        themeBtn = Widgets.pillButton(act, "Theme", th, false, true, this::toggleTheme);
        header.addView(themeBtn);

        if (popup) {
            closeBtn = Widgets.pillButton(act, "Close", th, false, false, onClose);
            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(-2, -2);
            clp.leftMargin = dp(6);
            header.addView(closeBtn, clp);
        }
        LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(-1, -2);
        hlp.bottomMargin = dp(popup ? 10 : 18);
        root.addView(header, hlp);

        // 2. Editorial Hero (Full App only — keeps Popup ultra-focused and uncluttered!)
        if (!popup) {
            LinearLayout hero = new LinearLayout(act);
            hero.setOrientation(LinearLayout.VERTICAL);

            heroTitle = new TextView(act);
            heroTitle.setTypeface(Theme.serif(act));
            heroTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 54f);
            heroTitle.setIncludeFontPadding(false);
            hero.addView(heroTitle);

            heroSub = new TextView(act);
            heroSub.setText(Build.MODEL + " · " + osName + " · " + socName);
            heroSub.setTypeface(Theme.sans(act));
            heroSub.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.2f);
            LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(-1, -2);
            slp.topMargin = dp(4);
            hero.addView(heroSub, slp);

            creationBanner = new Decor.CreationBanner(act, th, false);
            LinearLayout.LayoutParams cblp = new LinearLayout.LayoutParams(-1, -2);
            cblp.topMargin = dp(10);
            hero.addView(creationBanner, cblp);

            LinearLayout capRow = new LinearLayout(act);
            capRow.setOrientation(LinearLayout.HORIZONTAL);
            capRow.setGravity(Gravity.CENTER);
            meanderL = new Decor.MeanderView(act, th);
            capRow.addView(meanderL, new LinearLayout.LayoutParams(dp(40), dp(9)));
            creationCap = new TextView(act);
            creationCap.setText("QUIET · UNIVERSAL · CONTROL");
            creationCap.setTypeface(Theme.serif(act));
            creationCap.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f);
            creationCap.setLetterSpacing(0.22f);
            creationCap.setPadding(dp(10), 0, dp(10), 0);
            capRow.addView(creationCap);
            meanderR = new Decor.MeanderView(act, th);
            capRow.addView(meanderR, new LinearLayout.LayoutParams(dp(40), dp(9)));
            LinearLayout.LayoutParams crlp = new LinearLayout.LayoutParams(-1, -2);
            crlp.topMargin = dp(6);
            hero.addView(capRow, crlp);

            LinearLayout.LayoutParams herolp = new LinearLayout.LayoutParams(-1, -2);
            herolp.bottomMargin = dp(18);
            root.addView(hero, herolp);
        }

        // 3. Smart Permission Checklist Banner (auto-prompts & guides user if ANY permission is missing, hides when all granted!)
        permCard = new LinearLayout(act);
        permCard.setOrientation(LinearLayout.VERTICAL);
        permCard.setPadding(dp(16), dp(13), dp(16), dp(13));
        permTitle = new TextView(act);
        permTitle.setText("Permissions Required");
        permTitle.setTypeface(Theme.sansMed(act));
        permTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
        permCard.addView(permTitle);

        permSub = new TextView(act);
        permSub.setTypeface(Theme.sans(act));
        permSub.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.8f);
        LinearLayout.LayoutParams pslp = new LinearLayout.LayoutParams(-1, -2);
        pslp.topMargin = dp(3);
        permCard.addView(permSub, pslp);

        permBtnRow = new LinearLayout(act);
        permBtnRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams pbrlp = new LinearLayout.LayoutParams(-1, -2);
        pbrlp.topMargin = dp(10);

        permActBtn1 = Widgets.pillButton(act, "Allow Notifications", th, true, false, this::requestNotifPermissionSmart);
        permBtnRow.addView(permActBtn1);

        permActBtn2 = Widgets.pillButton(act, "Allow System Settings", th, false, false, () -> {
            try {
                act.startActivity(new Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS,
                        android.net.Uri.parse("package:" + act.getPackageName())).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            } catch (Throwable ignored) {}
        });
        LinearLayout.LayoutParams p2lp = new LinearLayout.LayoutParams(-2, -2);
        p2lp.leftMargin = dp(8);
        permBtnRow.addView(permActBtn2, p2lp);

        permCard.addView(permBtnRow, pbrlp);
        LinearLayout.LayoutParams pmlp = new LinearLayout.LayoutParams(-1, -2);
        pmlp.bottomMargin = dp(12);
        root.addView(permCard, pmlp);

        // 4. Universal 3-Preset Bar: Eco | Balanced | Perform
        final String[] profNames = {"Eco Profile", "Balanced Profile", "Performance Profile"};
        segBar = new Widgets.SegmentedBar(act, th, new String[]{"Eco", "Balanced", "Perform"}, idx -> {
            if (!Tweaks.hasPerm(act)) {
                toasts.show("Setup needed", "Grant WRITE_SECURE_SETTINGS in Engine tab.", th.err);
                return;
            }
            Tweaks.applyProfile(act, idx);
            refresh(true);
            toasts.show(profNames[idx], idx == 2 ? "0.5× crisp motion, scans muted." : (idx == 0 ? "Battery saver on, sync paused." : "Standard smooth defaults."), th.ok);
        });
        LinearLayout.LayoutParams sglp = new LinearLayout.LayoutParams(-1, -2);
        sglp.bottomMargin = dp(popup ? 10 : 16);
        root.addView(segBar, sglp);

        // 5. 4 Spacious Tabs: System | Screen | Apps | Engine
        FrameLayout tabHeaderWrap = new FrameLayout(act);
        LinearLayout tabRow = new LinearLayout(act);
        tabRow.setOrientation(LinearLayout.HORIZONTAL);
        String[] tNames = {"System", "Screen", "Apps", "Engine"};
        for (int i = 0; i < TAB_COUNT; i++) {
            final int ti = i;
            TextView tb = new TextView(act);
            tb.setText(tNames[i]);
            tb.setTypeface(Theme.sansMed(act));
            tb.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.8f);
            tb.setGravity(Gravity.CENTER);
            tb.setPadding(dp(4), dp(12), dp(4), dp(12));
            tb.setOnClickListener(v -> selectTab(ti, true));
            tabRow.addView(tb, new LinearLayout.LayoutParams(0, -2, 1f));
            tabBtns[i] = tb;
        }
        tabHeaderWrap.addView(tabRow, new FrameLayout.LayoutParams(-1, -2));

        tabBaseLine = new View(act);
        tabHeaderWrap.addView(tabBaseLine, new FrameLayout.LayoutParams(-1, Math.max(1, dp(1)), Gravity.BOTTOM));

        tabBar = new View(act);
        tabHeaderWrap.addView(tabBar, new FrameLayout.LayoutParams(dp(64), Math.max(2, dp(1.6f)), Gravity.BOTTOM | Gravity.LEFT));
        root.addView(tabHeaderWrap, new LinearLayout.LayoutParams(-1, -2));

        int savedTab = act.getSharedPreferences("rt", Context.MODE_PRIVATE).getInt("last_tab_v2", 0);
        if (ShellRunner.isBusy()) savedTab = 3; // auto-focus Engine tab if a task is running
        activeTab = Math.max(0, Math.min(TAB_COUNT - 1, savedTab));

        FrameLayout panelHost = new FrameLayout(act);
        tabPanels[0] = buildSystemTab();
        tabPanels[1] = buildScreenTab();
        tabPanels[2] = buildAppsTab();
        tabPanels[3] = buildEngineTab();
        for (int i = 0; i < TAB_COUNT; i++) {
            tabPanels[i].setVisibility(i == activeTab ? View.VISIBLE : View.GONE);
            panelHost.addView(tabPanels[i], new FrameLayout.LayoutParams(-1, -2));
        }
        root.addView(panelHost, new LinearLayout.LayoutParams(-1, -2));

        // 6. Calm Footer
        if (!popup) {
            laurelDivider = new Decor.LaurelDivider(act, th);
            root.addView(laurelDivider, topMarginLp(22, -2));

            LinearLayout footer = new LinearLayout(act);
            footer.setOrientation(LinearLayout.HORIZONTAL);
            footer.setGravity(Gravity.CENTER_VERTICAL);
            footer.setPadding(0, dp(14), 0, dp(4));
            footerLeft = Widgets.cap(act, "Version 1.0 · Universal", th);
            footer.addView(footerLeft, new LinearLayout.LayoutParams(0, -2, 1f));
            footerRight = new TextView(act);
            footerRight.setTypeface(Theme.serif(act));
            footerRight.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f);
            footer.addView(footerRight);
            root.addView(footer);
        }

        applyTheme();
        refresh(false);
        if (activeTab == 2) ensureAppsLoaded();
        root.post(() -> moveTabIndicator(false));
        runStaggerEntrance();
    }

    void setThemeChangeCallback(ThemeChangeCallback cb) { this.themeCb = cb; }

    void onHostResume() {
        refresh(false);
        applyAdbLockVisuals();
        probeAdbStatus();
        ShellRunner.addListener(act, shellListener);
        if (!tickerRunning) {
            tickerRunning = true;
            handler.removeCallbacks(liveTicker);
            handler.post(liveTicker);
        }
    }

    void onHostPause() {
        tickerRunning = false;
        handler.removeCallbacks(liveTicker);
        ShellRunner.removeListener(shellListener);
    }

    // ==================== TAB 0: SYSTEM (CALM & ESSENTIAL) ====================
    private LinearLayout buildSystemTab() {
        LinearLayout box = new LinearLayout(act);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(0, dp(12), 0, dp(4));

        // 1. Live Memory Strip Card (1-glance Free RAM + 1-tap Clean)
        memStripCard = new LinearLayout(act);
        memStripCard.setOrientation(LinearLayout.HORIZONTAL);
        memStripCard.setGravity(Gravity.CENTER_VERTICAL);
        memStripCard.setPadding(dp(16), dp(13), dp(14), dp(13));

        LinearLayout mCol = new LinearLayout(act);
        mCol.setOrientation(LinearLayout.VERTICAL);
        memStripTitle = new TextView(act);
        memStripTitle.setText("Memory Available");
        memStripTitle.setTypeface(Theme.sansMed(act));
        memStripTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
        mCol.addView(memStripTitle);

        memStripSub = new TextView(act);
        memStripSub.setText("Reading live memory...");
        memStripSub.setTypeface(Theme.sans(act));
        memStripSub.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
        mCol.addView(memStripSub);
        memStripCard.addView(mCol, new LinearLayout.LayoutParams(0, -2, 1f));

        freeRamBtn = Widgets.pillButton(act, "Free RAM", th, true, false, this::runOfflineRamClean);
        memStripCard.addView(freeRamBtn);
        LinearLayout.LayoutParams mclp = new LinearLayout.LayoutParams(-1, -2);
        mclp.bottomMargin = dp(8);
        box.addView(memStripCard, mclp);

        // 2. Core System Toggles (5 clean rows — universal on all Android ROMs)
        addTweakRow(box, "saver", "Battery Saver", "Limit background wakeups and CPU boost", true);
        addTweakRow(box, "disableSync", "Pause Account Sync", "Stop automatic background cloud polling", true);
        addTweakRow(box, "quietScan", "Mute Radio Scanning", "Block hidden Wi-Fi and BLE location scans", true);
        addTweakRow(box, "headsUpOff", "Focus Mode (No Popups)", "Silence floating heads-up banners while active", true);
        addTweakRow(box, "stayAwake", "Stay Awake on Charger", "Keep display on while plugged into power", false);

        // 3. Collapsible Accordion: Network DNS & Background Process Limit
        Accordion netAcc = makeAccordion("Network & Background Limits", null);
        box.addView(netAcc.wrap);

        netAcc.body.addView(trackedCap("Private DNS Resolver"), topBottomLp(4, 8));
        LinearLayout dnsRow1 = new LinearLayout(act);
        dnsRow1.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout dnsRow2 = new LinearLayout(act);
        dnsRow2.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams dr2lp = new LinearLayout.LayoutParams(-1, -2);
        dr2lp.topMargin = dp(7);
        for (int i = 0; i < 5; i++) {
            final int idx = i;
            TextView chip = makeChip(dnsLabels[i], () -> {
                if (!Tweaks.hasPerm(act)) { toasts.show("Setup needed", "Grant WRITE_SECURE_SETTINGS.", th.err); return; }
                Tweaks.setDnsMode(act, idx);
                refresh(true);
                toasts.show("Private DNS · " + dnsLabels[idx], "DNS resolver updated.", th.info);
            });
            LinearLayout targetRow = i < 3 ? dnsRow1 : dnsRow2;
            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(0, -2, 1f);
            if (i != 0 && i != 3) clp.leftMargin = dp(8);
            targetRow.addView(chip, clp);
            dnsChips[i] = chip;
        }
        netAcc.body.addView(dnsRow1);
        netAcc.body.addView(dnsRow2, dr2lp);

        netAcc.body.addView(trackedCap("Cached Background App Limit"), topBottomLp(14, 8));
        LinearLayout plRow = new LinearLayout(act);
        plRow.setOrientation(LinearLayout.HORIZONTAL);
        for (int i = 0; i < 3; i++) {
            final int idx = i;
            TextView chip = makeChip(procLimLabels[i], () -> {
                if (!Tweaks.hasPerm(act)) { toasts.show("Setup needed", "Grant WRITE_SECURE_SETTINGS.", th.err); return; }
                Tweaks.setCachedProcLimit(act, procLimVals[idx]);
                refresh(true);
                toasts.show("Cache Limit · " + procLimVals[idx], "Updated Android ActivityManager cache cap.", th.ok);
            });
            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(0, -2, 1f);
            if (i > 0) clp.leftMargin = dp(8);
            plRow.addView(chip, clp);
            procLimChips[i] = chip;
        }
        netAcc.body.addView(plRow);

        netAcc.body.addView(trackedDivider(), topMarginLp(12, 1));
        addTweakRow(netAcc.body, "wifiLowLat", "Wi-Fi Low-Latency Gaming", "Disable Wi-Fi radio power-save bursts for steady ping", true);
        addTweakRow(netAcc.body, "mobAlwaysOn", "Mobile Data Fast Handover", "Keep cellular active on Wi-Fi (turn off to save battery)", true);
        addTweakRow(netAcc.body, "noCaptive", "Block Captive Portal Pings", "Stop background Google connectivity check probes", false);

        // 4. Collapsible Accordion: Deep Doze, AI Battery & Wake Sensors
        Accordion dozeAcc = makeAccordion("Deep Doze, AI Battery & Sensors", null);
        box.addView(dozeAcc.wrap);
        addTweakRow(dozeAcc.body, "fastDoze", "Aggressive Deep Doze (30s)", "Enter deep standby 30s after screen-off for near-0% drain", true);
        addTweakRow(dozeAcc.body, "adaptBat", "Adaptive Battery Management", "Android AI background app bucket prioritization", true);
        addTweakRow(dozeAcc.body, "muteWake", "Disable Lift-to-Wake Sensors", "Prevent pocket motion from waking screen accidentally", true);
        addTweakRow(dozeAcc.body, "protBat", "Battery Charge Protection (85%)", "Cap full charge to reduce lithium cycle wear", true);
        addTweakRow(dozeAcc.body, "noRamPlus", "Disable Virtual RAM / RAM Plus", "Turn off slow disk-backed RAM expansion (reboot to apply)", true);
        addTweakRow(dozeAcc.body, "noPhantom", "Disable Phantom Process Killer", "Stop Android 12+ from killing heavy background tasks", false);

        return box;
    }

    // ==================== TAB 1: SCREEN (UNIVERSAL DISPLAY & MOTION) ====================
    private LinearLayout buildScreenTab() {
        LinearLayout box = new LinearLayout(act);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(0, dp(12), 0, dp(4));

        // 1. Animation Speed (4 clean single-row pills: 0x | 0.25x | 0.5x | 1x)
        box.addView(trackedCap("Transition & Animator Speed"), topBottomLp(2, 8));
        LinearLayout animRow = new LinearLayout(act);
        animRow.setOrientation(LinearLayout.HORIZONTAL);
        for (int i = 0; i < 4; i++) {
            final int idx = i;
            TextView chip = makeChip(animLabels[i], () -> {
                if (!Tweaks.hasPerm(act)) { toasts.show("Setup needed", "Grant WRITE_SECURE_SETTINGS.", th.err); return; }
                Tweaks.setAnim(act, animValues[idx]);
                refresh(true);
                toasts.show("Motion · " + animLabels[idx], "System transition scale updated.", th.info);
            });
            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(0, -2, 1f);
            if (i > 0) clp.leftMargin = dp(7);
            animRow.addView(chip, clp);
            animChips[i] = chip;
        }
        box.addView(animRow);

        // 2. Universal Refresh Rate Selector (adapts to 60Hz, 90Hz, 120Hz, 144Hz panels!)
        box.addView(trackedCap("Display Refresh Rate · " + maxHwHz + "Hz Panel"), topBottomLp(14, 8));
        LinearLayout hzRow = new LinearLayout(act);
        hzRow.setOrientation(LinearLayout.HORIZONTAL);
        final String[] hzNames = maxHwHz > 62
                ? new String[]{"Adaptive", "60Hz Eco", maxHwHz + "Hz Peak"}
                : new String[]{"Adaptive", "60Hz Smooth"};
        hzChips = new TextView[hzNames.length];
        for (int i = 0; i < hzNames.length; i++) {
            final int mode = (maxHwHz <= 62 && i == 1) ? 2 : i;
            TextView chip = makeChip(hzNames[i], () -> {
                Tweaks.setRefreshRateMode(act, mode, maxHwHz);
                refresh(true);
                toasts.show("Refresh Rate · " + hzNames[mode == 2 && maxHwHz <= 62 ? 1 : mode], "Applied across AOSP & OEM display keys.", th.ok);
            });
            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(0, -2, 1f);
            if (i > 0) clp.leftMargin = dp(8);
            hzRow.addView(chip, clp);
            hzChips[i] = chip;
        }
        box.addView(hzRow);

        box.addView(trackedDivider(), topMarginLp(14, 1));

        // 3. Universal Visual Switches (4 clean rows — no OEM-specific jargon)
        addTweakRow(box, "disableBlur", "Disable Compositor Blur", "Turn off window-level blur & heavy translucency", true);
        addTweakRow(box, "extraDim", "Extra Night Dimmer", "Lower screen luminance below hardware minimum", true);
        addTweakRow(box, "grayscale", "Monochrome Display", "Hardware grayscale filter for reading & focus", true);
        addTweakRow(box, "autoRot", "Auto-Rotate Screen", "Rotate display orientation using accelerometer", true);
        addTweakRow(box, "hiContrast", "High-Contrast Crisp Text", "Sharpen glyph outlines for outdoor legibility", true);
        addTweakRow(box, "haptics", "Touch Haptics & Audio", "System tap vibration and touch sound effects", true);
        addTweakRow(box, "safeVol", "Bypass Headphone Volume Warning", "Skip annoying safe-audio popup when raising volume", true);
        addTweakRow(box, "showTap", "Show Visual Touch Taps", "Display touch indicator dot for screen recordings", false);

        // 4. Collapsible Accordion: Typography, Touch & Sleep Timeout
        Accordion typoAcc = makeAccordion("Typography, Touch & Sleep", null);
        box.addView(typoAcc.wrap);

        typoAcc.body.addView(trackedCap("Font Size"), topBottomLp(4, 8));
        LinearLayout fRow = new LinearLayout(act);
        fRow.setOrientation(LinearLayout.HORIZONTAL);
        for (int i = 0; i < 3; i++) {
            final int idx = i;
            TextView chip = makeChip(fontLabels[i], () -> {
                Tweaks.setFontScale(act, fontValues[idx]);
                refresh(true);
                toasts.show("Font · " + fontLabels[idx], "System font scale set to " + fontValues[idx] + "×.", th.info);
            });
            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(0, -2, 1f);
            if (i > 0) clp.leftMargin = dp(8);
            fRow.addView(chip, clp);
            fontChips[i] = chip;
        }
        typoAcc.body.addView(fRow);

        typoAcc.body.addView(trackedCap("Touch Pointer Speed"), topBottomLp(14, 8));
        LinearLayout pRow = new LinearLayout(act);
        pRow.setOrientation(LinearLayout.HORIZONTAL);
        for (int i = 0; i < 3; i++) {
            final int idx = i;
            TextView chip = makeChip(ptrLabels[i], () -> {
                Tweaks.setPointerSpeed(act, ptrVals[idx]);
                refresh(true);
                toasts.show("Touch · " + ptrLabels[idx], "Pointer sensitivity updated.", th.ok);
            });
            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(0, -2, 1f);
            if (i > 0) clp.leftMargin = dp(8);
            pRow.addView(chip, clp);
            ptrChips[i] = chip;
        }
        typoAcc.body.addView(pRow);

        typoAcc.body.addView(trackedCap("Screen Sleep Timeout"), topBottomLp(14, 8));
        LinearLayout toRow = new LinearLayout(act);
        toRow.setOrientation(LinearLayout.HORIZONTAL);
        for (int i = 0; i < 4; i++) {
            final int idx = i;
            TextView chip = makeChip(timeoutLabels[i], () -> {
                boolean ok = Tweaks.setScreenTimeoutSec(act, timeoutSecs[idx]);
                refresh(true);
                toasts.show(ok ? ("Sleep · " + timeoutLabels[idx]) : "Permission needed",
                        ok ? "Screen timeout updated." : "Allow Modify System Settings.", ok ? th.ok : th.err);
            });
            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(0, -2, 1f);
            if (i > 0) clp.leftMargin = dp(7);
            toRow.addView(chip, clp);
            timeoutChips[i] = chip;
        }
        typoAcc.body.addView(toRow);

        typoAcc.body.addView(trackedCap("Long-Press Hold Delay"), topBottomLp(14, 8));
        LinearLayout lpRow = new LinearLayout(act);
        lpRow.setOrientation(LinearLayout.HORIZONTAL);
        for (int i = 0; i < 3; i++) {
            final int idx = i;
            TextView chip = makeChip(lpLabels[i], () -> {
                if (!Tweaks.hasPerm(act)) { toasts.show("Setup needed", "Grant WRITE_SECURE_SETTINGS.", th.err); return; }
                Tweaks.setLongPressMs(act, lpVals[idx]);
                refresh(true);
                toasts.show("Long-Press · " + lpVals[idx] + "ms", "Touch hold threshold updated.", th.ok);
            });
            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(0, -2, 1f);
            if (i > 0) clp.leftMargin = dp(8);
            lpRow.addView(chip, clp);
            lpChips[i] = chip;
        }
        typoAcc.body.addView(lpRow);

        typoAcc.body.addView(trackedCap("Immersive System Bars"), topBottomLp(14, 8));
        LinearLayout imRow = new LinearLayout(act);
        imRow.setOrientation(LinearLayout.HORIZONTAL);
        for (int i = 0; i < 4; i++) {
            final int idx = i;
            TextView chip = makeChip(immLabels[i], () -> {
                if (!Tweaks.hasPerm(act)) { toasts.show("Setup needed", "Grant WRITE_SECURE_SETTINGS.", th.err); return; }
                Tweaks.setImmersiveMode(act, idx);
                refresh(true);
                toasts.show("Immersive · " + immLabels[idx], "Window policy updated.", th.info);
            });
            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(0, -2, 1f);
            if (i > 0) clp.leftMargin = dp(6);
            imRow.addView(chip, clp);
            immChips[i] = chip;
        }
        typoAcc.body.addView(imRow);

        // 5. Collapsible Accordion: Dynamic Resolution & DPI Scaler (ADB — auto-locked when offline)
        resAdbAcc = makeAccordion("Resolution & Density", "ADB LOCKED");
        box.addView(resAdbAcc.wrap);

        adbDisplayLockBox = new LinearLayout(act);
        adbDisplayLockBox.setOrientation(LinearLayout.VERTICAL);

        activeResSummaryTxt = Widgets.cap(act, readCurrentResString(), th);
        adbDisplayLockBox.addView(activeResSummaryTxt, topBottomLp(2, 8));

        // Universal dynamic percentages of native physical screen (works on 720p, 1080p, 1440p, tablets!)
        final int w75 = even(nativeRes[0] * 0.75f), h75 = even(nativeRes[1] * 0.75f), d75 = Math.round(stockDpi * 0.75f);
        final int w85 = even(nativeRes[0] * 0.85f), h85 = even(nativeRes[1] * 0.85f), d85 = Math.round(stockDpi * 0.85f);
        final String[] scaleLabels = {"75% (" + w75 + "p)", "85% (" + w85 + "p)", "100% Native"};
        final String[] scaleCmds = {
                "wm size " + w75 + "x" + h75 + " && wm density " + d75,
                "wm size " + w85 + "x" + h85 + " && wm density " + d85,
                "wm size reset && wm density reset"
        };

        LinearLayout rsRow = new LinearLayout(act);
        rsRow.setOrientation(LinearLayout.HORIZONTAL);
        for (int i = 0; i < 3; i++) {
            final int idx = i;
            TextView chip = makeChip(scaleLabels[i], () -> applyDisplayShell("Resolution · " + scaleLabels[idx], scaleCmds[idx]));
            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(0, -2, 1f);
            if (i > 0) clp.leftMargin = dp(8);
            rsRow.addView(chip, clp);
            resScaleChips[i] = chip;
        }
        adbDisplayLockBox.addView(rsRow);

        // Proportional DPI presets (Compact 88%, Stock 100%, Large 112%)
        adbDisplayLockBox.addView(trackedCap("Density Scale (DPI)"), topBottomLp(14, 8));
        final int dpiCompact = Math.max(180, Math.round(stockDpi * 0.88f));
        final int dpiLarge = Math.min(560, Math.round(stockDpi * 1.12f));
        final String[] dNames = {"Compact (" + dpiCompact + ")", "Stock (" + stockDpi + ")", "Large (" + dpiLarge + ")"};
        final String[] dCmds = {"wm density " + dpiCompact, "wm density reset", "wm density " + dpiLarge};

        LinearLayout dpRow = new LinearLayout(act);
        dpRow.setOrientation(LinearLayout.HORIZONTAL);
        for (int i = 0; i < 3; i++) {
            final int idx = i;
            TextView chip = makeChip(dNames[i], () -> applyDisplayShell("DPI · " + dNames[idx], dCmds[idx]));
            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(0, -2, 1f);
            if (i > 0) clp.leftMargin = dp(8);
            dpRow.addView(chip, clp);
            dpiScaleChips[i] = chip;
        }
        adbDisplayLockBox.addView(dpRow);

        // Custom DPI input + Apply + Safe Reset
        LinearLayout cDpiRow = new LinearLayout(act);
        cDpiRow.setOrientation(LinearLayout.HORIZONTAL);
        cDpiRow.setGravity(Gravity.BOTTOM);
        LinearLayout.LayoutParams cdlp = new LinearLayout.LayoutParams(-1, -2);
        cdlp.topMargin = dp(10);

        LinearLayout dpiInWrap = new LinearLayout(act);
        dpiInWrap.setOrientation(LinearLayout.VERTICAL);
        int minSafeDpi = Math.max(160, Math.round(stockDpi * 0.65f));
        int maxSafeDpi = Math.min(600, Math.round(stockDpi * 1.45f));
        customDpiInput = makeUnderlineInput("", true);
        customDpiInput.setHint("Custom DPI (" + minSafeDpi + "–" + maxSafeDpi + ")");
        dpiInWrap.addView(customDpiInput);
        customDpiLine = trackedDivider();
        dpiInWrap.addView(customDpiLine);
        cDpiRow.addView(dpiInWrap, new LinearLayout.LayoutParams(0, -2, 1f));

        applyDpiBtn = Widgets.pillButton(act, "Apply", th, false, false, () -> {
            if (adbState != 2) { toasts.show("Locked · ADB Offline", "Connect Wireless ADB in Engine tab.", th.err); return; }
            String v = customDpiInput.getText().toString().trim();
            if (v.isEmpty()) return;
            int dpi = stockDpi;
            try { dpi = Integer.parseInt(v); } catch (Throwable ignored) {}
            if (dpi < minSafeDpi || dpi > maxSafeDpi) {
                toasts.show("Out of Safe Range", "Keep DPI between " + minSafeDpi + " and " + maxSafeDpi + ".", th.err);
                return;
            }
            applyDisplayShell("Custom DPI · " + dpi, "wm density " + dpi);
        });
        LinearLayout.LayoutParams adlp = new LinearLayout.LayoutParams(-2, -2);
        adlp.leftMargin = dp(8);
        cDpiRow.addView(applyDpiBtn, adlp);

        resetDispBtn = Widgets.pillButton(act, "Reset", th, false, false,
                () -> applyDisplayShell("Default Display", "wm size reset && wm density reset"));
        LinearLayout.LayoutParams rdlp = new LinearLayout.LayoutParams(-2, -2);
        rdlp.leftMargin = dp(6);
        cDpiRow.addView(resetDispBtn, rdlp);

        adbDisplayLockBox.addView(cDpiRow, cdlp);
        resAdbAcc.body.addView(adbDisplayLockBox);

        return box;
    }

    private static int even(float v) {
        int n = Math.round(v);
        return (n % 2 == 0) ? n : (n + 1);
    }

    private String readCurrentResString() {
        DisplayMetrics dm = act.getResources().getDisplayMetrics();
        int w = Math.min(dm.widthPixels, dm.heightPixels);
        int h = Math.max(dm.widthPixels, dm.heightPixels);
        return "Current: " + w + "×" + h + " · " + dm.densityDpi + " dpi (Native " + nativeRes[0] + "×" + nativeRes[1] + ")";
    }

    private void applyDisplayShell(String label, String cmd) {
        if (adbState != 2) {
            toasts.show("Locked · ADB Offline", "Connect Wireless Debugging in Engine tab first.", th.err);
            return;
        }
        runQuickAppShell(label, cmd, () -> {
            handler.postDelayed(() -> {
                if (activeResSummaryTxt != null) activeResSummaryTxt.setText(readCurrentResString());
                refresh(false);
            }, 350);
            toasts.show(label, "Display updated.", th.ok);
        });
    }

    // ==================== TAB 2: UNIVERSAL APPS CONTROLLER ====================
    private LinearLayout buildAppsTab() {
        LinearLayout box = new LinearLayout(act);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(0, dp(12), 0, dp(6));

        appSearchInput = new EditText(act);
        appSearchInput.setBackground(null);
        appSearchInput.setSingleLine(true);
        appSearchInput.setHint("Search apps or packages...");
        appSearchInput.setTypeface(Theme.sans(act));
        appSearchInput.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f);
        appSearchInput.setPadding(dp(2), dp(8), dp(2), dp(8));
        box.addView(appSearchInput);
        appSearchLine = trackedDivider();
        box.addView(appSearchLine);

        appSearchInput.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override public void afterTextChanged(Editable s) { renderAppsList(); }
        });

        LinearLayout fRow = new LinearLayout(act);
        fRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams frlp = new LinearLayout.LayoutParams(-1, -2);
        frlp.topMargin = dp(10);
        frlp.bottomMargin = dp(8);

        filterUserChip = makeChip("Installed", () -> { appFilterMode = 0; renderAppsList(); });
        filterSysChip = makeChip("System", () -> { appFilterMode = 1; renderAppsList(); });
        filterDisabledChip = makeChip("Frozen", () -> { appFilterMode = 2; renderAppsList(); });

        fRow.addView(filterUserChip, new LinearLayout.LayoutParams(0, -2, 1f));
        LinearLayout.LayoutParams c2 = new LinearLayout.LayoutParams(0, -2, 1f); c2.leftMargin = dp(6);
        fRow.addView(filterSysChip, c2);
        LinearLayout.LayoutParams c3 = new LinearLayout.LayoutParams(0, -2, 1f); c3.leftMargin = dp(6);
        fRow.addView(filterDisabledChip, c3);
        box.addView(fRow, frlp);

        appCountTxt = Widgets.cap(act, "Loading...", th);
        box.addView(appCountTxt, topBottomLp(0, 6));

        appListContainer = new LinearLayout(act);
        appListContainer.setOrientation(LinearLayout.VERTICAL);
        box.addView(appListContainer);

        return box;
    }

    private void ensureAppsLoaded() {
        if (allAppsCache != null) { renderAppsList(); return; }
        appCountTxt.setText("SCANNING PACKAGES...");
        new Thread(() -> {
            PackageManager pm = act.getPackageManager();
            List<ApplicationInfo> raw = pm.getInstalledApplications(PackageManager.MATCH_DISABLED_COMPONENTS);
            List<AppEntry> list = new ArrayList<>(raw.size());
            String self = act.getPackageName();
            for (ApplicationInfo ai : raw) {
                if (ai.packageName.equals(self)) continue;
                boolean sys = (ai.flags & ApplicationInfo.FLAG_SYSTEM) != 0;
                CharSequence cs = pm.getApplicationLabel(ai);
                list.add(new AppEntry(cs != null ? cs.toString() : ai.packageName, ai.packageName, sys, ai.enabled));
            }
            Collections.sort(list, (a, b) -> a.label.compareToIgnoreCase(b.label));
            allAppsCache = list;
            handler.post(this::renderAppsList);
        }).start();
    }

    private void renderAppsList() {
        styleFilterChip(filterUserChip, appFilterMode == 0);
        styleFilterChip(filterSysChip, appFilterMode == 1);
        styleFilterChip(filterDisabledChip, appFilterMode == 2);
        if (allAppsCache == null) return;

        appListContainer.removeAllViews();
        String q = appSearchInput.getText().toString().trim().toLowerCase();
        List<AppEntry> matched = new ArrayList<>();
        for (AppEntry e : allAppsCache) {
            if (appFilterMode == 0 && e.system) continue;
            if (appFilterMode == 1 && !e.system) continue;
            if (appFilterMode == 2 && e.enabled) continue;
            if (!q.isEmpty() && !e.label.toLowerCase().contains(q) && !e.pkg.toLowerCase().contains(q)) continue;
            matched.add(e);
        }

        int shown = Math.min(matched.size(), 30);
        boolean shellReady = (adbState == 2);
        appCountTxt.setText(matched.size() + " APPS" + (shellReady ? "" : " · CONNECT ADB IN ENGINE TAB TO UNLOCK FREEZE/BOOST"));

        for (int i = 0; i < shown; i++) {
            final AppEntry app = matched.get(i);
            LinearLayout card = new LinearLayout(act);
            card.setOrientation(LinearLayout.VERTICAL);
            card.setPadding(dp(2), dp(11), dp(2), dp(11));

            TextView name = new TextView(act);
            name.setText(app.label + (app.enabled ? "" : " · FROZEN"));
            name.setTypeface(Theme.sansMed(act));
            name.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.2f);
            name.setTextColor(app.enabled ? th.fg : th.err);
            card.addView(name);

            TextView pkg = new TextView(act);
            pkg.setText(app.pkg);
            pkg.setTypeface(Theme.sans(act));
            pkg.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.2f);
            pkg.setTextColor(th.muted);
            card.addView(pkg);

            LinearLayout actions = new LinearLayout(act);
            actions.setOrientation(LinearLayout.HORIZONTAL);
            LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(-1, -2);
            alp.topMargin = dp(8);

            // 1. Stop (Always works offline)
            TextView stopB = Widgets.pillButton(act, "Stop", th, false, false, () -> {
                ActivityManager am = (ActivityManager) act.getSystemService(Context.ACTIVITY_SERVICE);
                if (am != null) am.killBackgroundProcesses(app.pkg);
                if (adbState == 2) runQuickAppShell("Force Stop " + app.label, "am force-stop " + app.pkg, null);
                toasts.show("Stopped · " + app.label, adbState == 2 ? "Force-stopped." : "Background process killed.", th.ok);
            });
            actions.addView(stopB);

            // 2. Universal Game/App Performance Boost (Android 12+ Game Mode + speed-profile compile for that single app!)
            TextView boostB = Widgets.pillButton(act, "Boost", th, false, false, () -> {
                if (adbState != 2) { toasts.show("Locked · ADB Offline", "Connect Wireless ADB in Engine tab.", th.err); return; }
                String cmd = "(cmd game mode performance " + app.pkg + " 2>/dev/null || cmd game set --mode 2 " + app.pkg + " 2>/dev/null || true) && cmd package compile -m speed -f " + app.pkg;
                toasts.show("Boosting " + app.label + "...", "Compiling native ART code + Game Performance mode.", th.info);
                runQuickAppShell("Boost " + app.label, cmd, () ->
                        toasts.show("Boosted · " + app.label, "Compiled with full speed & performance profile.", th.ok));
            });
            boostB.setAlpha(shellReady ? 1f : 0.34f);
            LinearLayout.LayoutParams lBoost = new LinearLayout.LayoutParams(-2, -2); lBoost.leftMargin = dp(6);
            actions.addView(boostB, lBoost);

            // 3. Restrict Background
            TextView bgB = Widgets.pillButton(act, "Restrict", th, false, false, () -> {
                if (adbState != 2) { toasts.show("Locked · ADB Offline", "Connect Wireless ADB in Engine tab.", th.err); return; }
                String cmd = "cmd appops set " + app.pkg + " RUN_IN_BACKGROUND deny && cmd appops set " + app.pkg + " RUN_ANY_IN_BACKGROUND deny && am set-standby-bucket " + app.pkg + " restricted";
                runQuickAppShell("Restrict " + app.label, cmd, () ->
                        toasts.show("Restricted · " + app.label, "Background wakeups blocked.", th.ok));
            });
            bgB.setAlpha(shellReady ? 1f : 0.34f);
            LinearLayout.LayoutParams l2 = new LinearLayout.LayoutParams(-2, -2); l2.leftMargin = dp(6);
            actions.addView(bgB, l2);

            // 4. Freeze / Enable
            TextView frzB = Widgets.pillButton(act, app.enabled ? "Freeze" : "Enable", th, !app.enabled && shellReady, false, () -> {
                if (adbState != 2) { toasts.show("Locked · ADB Offline", "Connect Wireless ADB in Engine tab.", th.err); return; }
                final boolean targetEnable = !app.enabled;
                String cmd = targetEnable ? ("pm enable " + app.pkg) : ("pm disable-user --user 0 " + app.pkg);
                runQuickAppShell((targetEnable ? "Enable " : "Freeze ") + app.label, cmd, () -> {
                    app.enabled = targetEnable;
                    renderAppsList();
                    toasts.show(app.label, targetEnable ? "App enabled." : "App frozen.", th.ok);
                });
            });
            frzB.setAlpha(shellReady ? 1f : 0.34f);
            LinearLayout.LayoutParams l3 = new LinearLayout.LayoutParams(-2, -2); l3.leftMargin = dp(6);
            actions.addView(frzB, l3);

            // 5. Offline APK Backup Extractor (saves directly to Downloads/Retweaks/)
            TextView apkB = Widgets.pillButton(act, "APK", th, false, false, () -> {
                toasts.show("Extracting APK...", app.label, th.info);
                new Thread(() -> {
                    try {
                        final String saved = Tweaks.extractAppApk(act, app.pkg, app.label);
                        handler.post(() -> toasts.show("APK Backed Up", saved, th.ok));
                    } catch (final Throwable err) {
                        handler.post(() -> toasts.show("Backup Failed", err.getMessage(), th.err));
                    }
                }).start();
            });
            LinearLayout.LayoutParams lApk = new LinearLayout.LayoutParams(-2, -2); lApk.leftMargin = dp(6);
            actions.addView(apkB, lApk);

            // 6. System App Info (100% offline!)
            TextView infoB = Widgets.pillButton(act, "Info", th, false, true, () -> {
                try {
                    Intent i2 = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                            android.net.Uri.parse("package:" + app.pkg)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    act.startActivity(i2);
                } catch (Throwable ignored) {}
            });
            LinearLayout.LayoutParams l4 = new LinearLayout.LayoutParams(-2, -2); l4.leftMargin = dp(4);
            actions.addView(infoB, l4);

            HorizontalScrollView hsv = new HorizontalScrollView(act);
            hsv.setHorizontalScrollBarEnabled(false);
            hsv.setOverScrollMode(View.OVER_SCROLL_NEVER);
            hsv.addView(actions, new FrameLayout.LayoutParams(-2, -2));
            card.addView(hsv, alp);
            appListContainer.addView(card);
            if (i < shown - 1) {
                View d = divider();
                d.setBackgroundColor(th.line);
                appListContainer.addView(d);
            }
        }
    }

    // ==================== TAB 3: ENGINE (2x2 LIVE TELEMETRY + CLEAN ADB SHELL) ====================
    private LinearLayout buildEngineTab() {
        LinearLayout box = new LinearLayout(act);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(0, dp(12), 0, dp(6));

        // 1. Spacious 2x2 Live Telemetry Grid (Calm, readable at a glance)
        String[] caps = {"Available RAM", "Battery", "Thermal & Power", "Free Storage"};
        for (int r = 0; r < 2; r++) {
            LinearLayout grid = new LinearLayout(act);
            grid.setOrientation(LinearLayout.HORIZONTAL);
            for (int c = 0; c < 2; c++) {
                int i = r * 2 + c;
                LinearLayout card = new LinearLayout(act);
                card.setOrientation(LinearLayout.VERTICAL);
                card.setPadding(dp(15), dp(13), dp(15), dp(13));

                TextView cp = Widgets.cap(act, caps[i], th);
                cp.setTextSize(TypedValue.COMPLEX_UNIT_SP, 9.5f);
                card.addView(cp);

                TextView num = new TextView(act);
                num.setText("--");
                num.setTypeface(Theme.serif(act));
                num.setTextSize(TypedValue.COMPLEX_UNIT_SP, 28f);
                num.setIncludeFontPadding(false);
                LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(-2, -2);
                nlp.topMargin = dp(4);
                card.addView(num, nlp);

                TextView sub = new TextView(act);
                sub.setText("--");
                sub.setTypeface(Theme.sans(act));
                sub.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.2f);
                card.addView(sub);

                LinearLayout.LayoutParams klp = new LinearLayout.LayoutParams(0, -2, 1f);
                if (c == 1) klp.leftMargin = dp(8);
                grid.addView(card, klp);

                statBoxes[i] = card;
                statCaps[i] = cp;
                statNums[i] = num;
                statSubs[i] = sub;
            }
            LinearLayout.LayoutParams glp = new LinearLayout.LayoutParams(-1, -2);
            if (r == 1) glp.topMargin = dp(8);
            box.addView(grid, glp);
        }

        // 2. Smart ADB Shell Engine Status Card
        shellStatusCard = new LinearLayout(act);
        shellStatusCard.setOrientation(LinearLayout.VERTICAL);
        shellStatusCard.setPadding(dp(16), dp(14), dp(16), dp(14));
        LinearLayout.LayoutParams sclp = new LinearLayout.LayoutParams(-1, -2);
        sclp.topMargin = dp(12);

        LinearLayout stTop = new LinearLayout(act);
        stTop.setOrientation(LinearLayout.HORIZONTAL);
        stTop.setGravity(Gravity.CENTER_VERTICAL);

        LinearLayout stTextCol = new LinearLayout(act);
        stTextCol.setOrientation(LinearLayout.VERTICAL);
        shellStateTitle = new TextView(act);
        shellStateTitle.setText("Checking ADB Engine...");
        shellStateTitle.setTypeface(Theme.sansMed(act));
        shellStateTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
        stTextCol.addView(shellStateTitle);

        shellStateSub = new TextView(act);
        shellStateSub.setText("Wireless Debugging bridge");
        shellStateSub.setTypeface(Theme.sans(act));
        shellStateSub.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.8f);
        stTextCol.addView(shellStateSub);
        stTop.addView(stTextCol, new LinearLayout.LayoutParams(0, -2, 1f));

        autoConnBtn = Widgets.pillButton(act, "Scan", th, false, false, () -> {
            shellStateTitle.setText("Scanning Wireless ADB...");
            shellStateSub.setText("Auto-detecting active Wireless Debugging port...");
            probeAdbStatus();
        });
        stTop.addView(autoConnBtn);
        shellStatusCard.addView(stTop);

        shellSetupRow = new LinearLayout(act);
        shellSetupRow.setOrientation(LinearLayout.VERTICAL);
        shellSetupRow.setVisibility(View.GONE);
        LinearLayout.LayoutParams srlp = new LinearLayout.LayoutParams(-1, -2);
        srlp.topMargin = dp(12);

        openDevBtn = Widgets.pillButton(act, "Open Developer Options", th, true, false, () -> {
            try {
                act.startActivity(new Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            } catch (Throwable ignored) {}
        });
        shellSetupRow.addView(openDevBtn, new LinearLayout.LayoutParams(-1, -2));

        pairEasyBtn = Widgets.pillButton(act, "Pair New Code (1-Time Setup)", th, true, false, () -> {
            if (!hasNotifPerm()) {
                toasts.show("Allow Notifications First", "Pairing requires notification permission to type the 6-digit code.", th.err);
                requestNotifPermissionSmart();
                return;
            }
            Intent svc = new Intent(act, PairingService.class).setAction(PairingService.ACTION_START);
            act.startForegroundService(svc);
            toasts.show("Pairing Notification Sent!", "Check top notification bar → Open Wireless Debugging → Pair with code.", th.ok);
            handler.postDelayed(() -> {
                try {
                    act.startActivity(new Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS)
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                } catch (Throwable ignored) {}
            }, 500);
        });
        LinearLayout.LayoutParams pelp = new LinearLayout.LayoutParams(-1, -2);
        pelp.topMargin = dp(8);
        shellSetupRow.addView(pairEasyBtn, pelp);
        shellStatusCard.addView(shellSetupRow, srlp);
        box.addView(shellStatusCard, sclp);

        // Live Task Progress & Output Console (auto-shown when running or completed)
        activeTaskBannerTxt = new TextView(act);
        activeTaskBannerTxt.setTypeface(Theme.sansMed(act));
        activeTaskBannerTxt.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
        activeTaskBannerTxt.setVisibility(View.GONE);
        box.addView(activeTaskBannerTxt, topMarginLp(10, -2));

        progressWrap = new LinearLayout(act);
        progressWrap.setOrientation(LinearLayout.HORIZONTAL);
        progressWrap.setGravity(Gravity.CENTER_VERTICAL);
        progressWrap.setVisibility(View.GONE);
        LinearLayout.LayoutParams prlp = new LinearLayout.LayoutParams(-1, -2);
        prlp.topMargin = dp(6);

        FrameLayout pTrackBox = new FrameLayout(act);
        progressTrack = new View(act);
        pTrackBox.addView(progressTrack, new FrameLayout.LayoutParams(-1, dp(3), Gravity.CENTER_VERTICAL));
        progressFill = new View(act);
        pTrackBox.addView(progressFill, new FrameLayout.LayoutParams(0, dp(3), Gravity.CENTER_VERTICAL | Gravity.LEFT));
        progressWrap.addView(pTrackBox, new LinearLayout.LayoutParams(0, dp(10), 1f));

        progressPctTxt = new TextView(act);
        progressPctTxt.setTypeface(Theme.sansMed(act));
        progressPctTxt.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        progressPctTxt.setGravity(Gravity.END);
        progressPctTxt.setText("0%");
        LinearLayout.LayoutParams pplp = new LinearLayout.LayoutParams(dp(42), -2);
        pplp.leftMargin = dp(10);
        progressWrap.addView(progressPctTxt, pplp);
        box.addView(progressWrap, prlp);

        consoleCard = new LinearLayout(act);
        consoleCard.setOrientation(LinearLayout.VERTICAL);
        consoleCard.setPadding(dp(14), dp(11), dp(14), dp(11));
        consoleCard.setVisibility(View.GONE);
        box.addView(consoleCard, topMarginLp(10, -2));

        LinearLayout cHead = new LinearLayout(act);
        cHead.setOrientation(LinearLayout.HORIZONTAL);
        cHead.setGravity(Gravity.CENTER_VERTICAL);
        cHead.addView(trackedCap("Shell Output"), new LinearLayout.LayoutParams(0, -2, 1f));
        copyLogBtn = Widgets.cap(act, "COPY", th);
        copyLogBtn.setPadding(dp(8), dp(2), dp(4), dp(2));
        copyLogBtn.setOnClickListener(v -> {
            ClipboardManager cm = (ClipboardManager) act.getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm != null && consoleLogTxt.getText() != null) {
                cm.setPrimaryClip(ClipData.newPlainText("shell", consoleLogTxt.getText()));
                toasts.show("Copied", "Shell output copied to clipboard.", th.ok);
            }
        });
        cHead.addView(copyLogBtn);
        LinearLayout.LayoutParams chlp = new LinearLayout.LayoutParams(-1, -2);
        chlp.bottomMargin = dp(6);
        consoleCard.addView(cHead, chlp);

        consoleLogTxt = new TextView(act);
        consoleLogTxt.setTypeface(android.graphics.Typeface.MONOSPACE);
        consoleLogTxt.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.8f);
        consoleLogTxt.setTextIsSelectable(true);
        consoleCard.addView(consoleLogTxt);

        // 3. ADB Maintenance Actions (Auto-greyed & locked when offline!)
        adbShellActionsBox = new LinearLayout(act);
        adbShellActionsBox.setOrientation(LinearLayout.VERTICAL);

        // Compiler mode chips: Balanced (speed-profile) | Quick Verify | Full Speed (everything)
        adbShellActionsBox.addView(trackedCap("ART Compiler Profile"), topBottomLp(14, 8));
        LinearLayout cmRow = new LinearLayout(act);
        cmRow.setOrientation(LinearLayout.HORIZONTAL);
        for (int i = 0; i < 3; i++) {
            final int idx = i;
            TextView chip = makeChip(compileModeLabels[i], () -> {
                compileModeIdx = idx;
                refreshCompileChips();
            });
            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(0, -2, 1f);
            if (i > 0) clp.leftMargin = dp(8);
            cmRow.addView(chip, clp);
            compileModeChips[i] = chip;
        }
        adbShellActionsBox.addView(cmRow);

        compileBtn = addActionRow(adbShellActionsBox, "Run ART Package Compiler",
                "Balanced speeds up apps; 'Reclaim GB' shrinks bloated ART files", "Run ART", true,
                () -> triggerShellTask("ART (" + compileModeLabels[compileModeIdx] + ")",
                        "cmd package compile -m " + compileModes[compileModeIdx], true));
        adbShellActionsBox.addView(trackedDivider());

        trimCacheBtn = addActionRow(adbShellActionsBox, "Purge All Reclaimable Caches",
                "Sweep temporary cache blocks across storage", "Clean", false,
                () -> triggerShellTask("Purge Caches", "pm trim-caches 999G && df -h /data | tail -1", false));
        adbShellActionsBox.addView(trackedDivider());

        fstrimBtn = addActionRow(adbShellActionsBox, "Flash Storage FSTRIM",
                "Trim unused NAND blocks to restore UFS/eMMC write speed", "Trim", false,
                () -> triggerShellTask("Flash FSTRIM", "sm fstrim && echo 'Storage FSTRIM completed.'", false));
        adbShellActionsBox.addView(trackedDivider());

        deepKillBtn = addActionRow(adbShellActionsBox, "Flush Dormant Processes",
                "Clear all cached background processes via ActivityManager", "Flush", false,
                () -> triggerShellTask("Flush Processes", "am kill-all && echo 'All cached background processes cleared.'", false));
        adbShellActionsBox.addView(trackedDivider());

        forceDozeBtn = addActionRow(adbShellActionsBox, "Force Deep Doze Immediately",
                "Put device into deep idle sleep mode right now", "Doze", false,
                () -> triggerShellTask("Force Deep Doze", "dumpsys deviceidle force-idle && echo 'Device entered Deep Doze idle state.'", false));
        adbShellActionsBox.addView(trackedDivider());

        resetBatBtn = addActionRow(adbShellActionsBox, "Recalibrate Battery Statistics",
                "Reset batterystats fuel-gauge usage history", "Reset", false,
                () -> triggerShellTask("Reset Battery Stats", "dumpsys batterystats --reset && echo 'Battery usage stats recalibrated.'", false));

        box.addView(adbShellActionsBox);

        // 4. Collapsible Accordion: Terminal & Manual Endpoint
        termAcc = makeAccordion("Terminal & Manual Endpoint", null);
        termAcc.header.setOnClickListener(v -> {
            toggleAccordion(termAcc);
            if (termAcc.open) consoleCard.setVisibility(View.VISIBLE);
        });
        box.addView(termAcc.wrap);

        LinearLayout epRow = new LinearLayout(act);
        epRow.setOrientation(LinearLayout.HORIZONTAL);
        epRow.setGravity(Gravity.BOTTOM);

        LinearLayout hostWrap = new LinearLayout(act);
        hostWrap.setOrientation(LinearLayout.VERTICAL);
        hostWrap.addView(trackedCap("Host / IP"));
        hostInput = makeUnderlineInput(LocalAdb.savedHost(act), false);
        hostWrap.addView(hostInput);
        hostLine = trackedDivider();
        hostWrap.addView(hostLine);
        epRow.addView(hostWrap, new LinearLayout.LayoutParams(0, -2, 1.8f));

        LinearLayout portWrap = new LinearLayout(act);
        portWrap.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams pwlp = new LinearLayout.LayoutParams(0, -2, 1f);
        pwlp.leftMargin = dp(12);
        portWrap.addView(trackedCap("Port"));
        portInput = makeUnderlineInput(String.valueOf(LocalAdb.savedPort(act)), true);
        portWrap.addView(portInput);
        portLine = trackedDivider();
        portWrap.addView(portLine);
        epRow.addView(portWrap, pwlp);
        termAcc.body.addView(epRow);

        TextWatcher persistWatcher = new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override public void afterTextChanged(Editable s) { saveInputs(); }
        };
        hostInput.addTextChangedListener(persistWatcher);
        portInput.addTextChangedListener(persistWatcher);

        LinearLayout epBtns = new LinearLayout(act);
        epBtns.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams eblp = new LinearLayout.LayoutParams(-1, -2);
        eblp.topMargin = dp(10);

        autoDetectEpBtn = Widgets.pillButton(act, "Auto-Detect Port", th, false, false, () -> {
            LocalAdb.discoverWirelessPort(act, (fh, fp) -> handler.post(() -> {
                syncEndpointInputs(fh + ":" + fp);
                saveInputs();
                probeAdbStatus();
            }));
        });
        epBtns.addView(autoDetectEpBtn, new LinearLayout.LayoutParams(0, -2, 1f));

        selfGrantBtn = Widgets.pillButton(act, "Self-Grant Perms", th, false, false,
                () -> triggerShellTask("Self-Grant Permissions",
                        "pm grant dev.revy.retweaks android.permission.WRITE_SECURE_SETTINGS && appops set dev.revy.retweaks WRITE_SETTINGS allow && echo 'All Retweaks permissions granted.'", false));
        LinearLayout.LayoutParams sgl = new LinearLayout.LayoutParams(0, -2, 1f);
        sgl.leftMargin = dp(8);
        epBtns.addView(selfGrantBtn, sgl);
        termAcc.body.addView(epBtns, eblp);

        termAcc.body.addView(trackedCap("Run Shell Command"), topBottomLp(14, 4));
        LinearLayout cmdRow = new LinearLayout(act);
        cmdRow.setOrientation(LinearLayout.HORIZONTAL);
        cmdRow.setGravity(Gravity.BOTTOM);

        LinearLayout cmdWrap = new LinearLayout(act);
        cmdWrap.setOrientation(LinearLayout.VERTICAL);
        customCmdInput = makeUnderlineInput(ShellRunner.lastCustomCmd(act), false);
        customCmdInput.setTypeface(android.graphics.Typeface.MONOSPACE);
        customCmdInput.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.2f);
        cmdWrap.addView(customCmdInput);
        customCmdLine = trackedDivider();
        cmdWrap.addView(customCmdLine);
        cmdRow.addView(cmdWrap, new LinearLayout.LayoutParams(0, -2, 1f));

        runCustomCmdBtn = Widgets.pillButton(act, "Run", th, true, false, () -> {
            String cmd = customCmdInput.getText().toString().trim();
            if (!cmd.isEmpty()) {
                String fullCmd = cmd.contains("2>&1") ? cmd : ("(" + cmd + ") 2>&1");
                consoleCard.setVisibility(View.VISIBLE);
                triggerShellTask("Shell Command", fullCmd, false);
            }
        });
        LinearLayout.LayoutParams rclp = new LinearLayout.LayoutParams(-2, -2);
        rclp.leftMargin = dp(8);
        cmdRow.addView(runCustomCmdBtn, rclp);
        termAcc.body.addView(cmdRow);

        // 5. Collapsible Accordion: Hardware & OS Details (with Roman Niche ornament)
        Accordion hwAcc = makeAccordion("Device & OS Details", null);
        box.addView(hwAcc.wrap);

        LinearLayout hwRow = new LinearLayout(act);
        hwRow.setOrientation(LinearLayout.HORIZONTAL);
        hwRow.setGravity(Gravity.CENTER_VERTICAL);
        romanNiche = new Decor.RomanNiche(act, th);
        LinearLayout.LayoutParams rnlp = new LinearLayout.LayoutParams(dp(66), dp(86));
        rnlp.rightMargin = dp(14);
        hwRow.addView(romanNiche, rnlp);

        hwSummaryTxt = new TextView(act);
        hwSummaryTxt.setTypeface(Theme.sans(act));
        hwSummaryTxt.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.2f);
        hwSummaryTxt.setLineSpacing(dp(3), 1f);
        hwRow.addView(hwSummaryTxt, new LinearLayout.LayoutParams(0, -2, 1f));
        hwAcc.body.addView(hwRow);

        return box;
    }

    // ==================== SHARED UI BUILDERS ====================
    private Accordion makeAccordion(String label, String optionalBadge) {
        LinearLayout wrap = new LinearLayout(act);
        wrap.setOrientation(LinearLayout.VERTICAL);

        View td = trackedDivider();
        wrap.addView(td, topMarginLp(10, 1));

        LinearLayout head = new LinearLayout(act);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.setPadding(dp(2), dp(14), dp(4), dp(14));

        TextView title = new TextView(act);
        title.setText(label);
        title.setTypeface(Theme.sansMed(act));
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.2f);
        head.addView(title, new LinearLayout.LayoutParams(0, -2, 1f));

        TextView badge = null;
        if (optionalBadge != null) {
            badge = Widgets.cap(act, optionalBadge, th);
            badge.setTextSize(TypedValue.COMPLEX_UNIT_SP, 9f);
            badge.setPadding(dp(8), dp(3), dp(8), dp(3));
            LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(-2, -2);
            blp.rightMargin = dp(10);
            head.addView(badge, blp);
        }

        TextView plus = new TextView(act);
        plus.setText("+");
        plus.setTypeface(Theme.sans(act));
        plus.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f);
        head.addView(plus);
        wrap.addView(head);

        LinearLayout body = new LinearLayout(act);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setVisibility(View.GONE);
        body.setPadding(dp(2), dp(2), dp(2), dp(10));
        wrap.addView(body);

        final Accordion acc = new Accordion(wrap, td, head, title, badge, plus, body);
        head.setOnClickListener(v -> toggleAccordion(acc));
        accordions.add(acc);
        return acc;
    }

    private void toggleAccordion(Accordion acc) {
        acc.open = !acc.open;
        acc.plus.animate().rotation(acc.open ? 45f : 0f).setDuration(240).setInterpolator(Theme.OUT).start();
        if (acc.open) {
            acc.body.setAlpha(0f);
            acc.body.setTranslationY(dp(6));
            acc.body.setVisibility(View.VISIBLE);
            acc.body.animate().alpha(1f).translationY(0f).setDuration(240).setInterpolator(Theme.OUT).start();
        } else {
            acc.body.setVisibility(View.GONE);
        }
    }

    private TextView addActionRow(LinearLayout parent, String title, String subtitle, String btnText, boolean primary, Runnable action) {
        LinearLayout row = new LinearLayout(act);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(2), dp(13), dp(2), dp(13));

        LinearLayout meta = new LinearLayout(act);
        meta.setOrientation(LinearLayout.VERTICAL);
        TextView t = new TextView(act);
        t.setText(title);
        t.setTypeface(Theme.sans(act));
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f);
        meta.addView(t);
        actionTitles.add(t);

        TextView d = new TextView(act);
        d.setText(subtitle);
        d.setTypeface(Theme.sans(act));
        d.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.8f);
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(-1, -2);
        dlp.topMargin = dp(2);
        meta.addView(d, dlp);
        actionDescs.add(d);

        row.addView(meta, new LinearLayout.LayoutParams(0, -2, 1f));

        TextView btn = Widgets.pillButton(act, btnText, th, primary, false, action);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(-2, -2);
        blp.leftMargin = dp(12);
        row.addView(btn, blp);
        parent.addView(row);
        return btn;
    }

    private void addTweakRow(LinearLayout parent, String key, String label, String subtitle, boolean withDiv) {
        LinearLayout row = new LinearLayout(act);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(2), dp(13), dp(2), dp(13));

        LinearLayout meta = new LinearLayout(act);
        meta.setOrientation(LinearLayout.VERTICAL);
        TextView t = new TextView(act);
        t.setText(label);
        t.setTypeface(Theme.sans(act));
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.8f);
        meta.addView(t);

        TextView d = new TextView(act);
        d.setText(subtitle);
        d.setTypeface(Theme.sans(act));
        d.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(-1, -2);
        dlp.topMargin = dp(2);
        meta.addView(d, dlp);
        row.addView(meta, new LinearLayout.LayoutParams(0, -2, 1f));

        final Widgets.PillSwitch sw = new Widgets.PillSwitch(act, th);
        LinearLayout.LayoutParams swlp = new LinearLayout.LayoutParams(-2, -2);
        swlp.leftMargin = dp(14);
        row.addView(sw, swlp);

        row.setOnTouchListener((v, e) -> {
            int a = e.getActionMasked();
            if (a == MotionEvent.ACTION_DOWN) {
                sw.setPressedStretch(true);
                v.animate().scaleX(0.985f).scaleY(0.985f).setDuration(120).setInterpolator(Theme.OUT).start();
            } else if (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL) {
                sw.setPressedStretch(false);
                v.animate().scaleX(1f).scaleY(1f).setDuration(220).setInterpolator(Theme.OUT).start();
            }
            return false;
        });

        row.setOnClickListener(v -> {
            if (!Tweaks.hasPerm(act) && !"haptics".equals(key)) {
                toasts.show("Setup needed", "Grant WRITE_SECURE_SETTINGS in Engine tab.", th.err);
                return;
            }
            boolean next = !sw.isChecked();
            toggleKey(key, next);
            refresh(true);
            toasts.show(label, next ? "Enabled" : "Disabled", next ? th.ok : th.muted);
        });

        parent.addView(row, new LinearLayout.LayoutParams(-1, -2));
        View div = null;
        if (withDiv) {
            div = trackedDivider();
            parent.addView(div);
        }
        items.add(new TweakItem(key, label, row, t, d, div, sw));
    }

    private TextView makeChip(String text, Runnable onClick) {
        TextView chip = new TextView(act);
        chip.setText(text);
        chip.setTypeface(Theme.sansMed(act));
        chip.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.8f);
        chip.setGravity(Gravity.CENTER);
        chip.setPadding(dp(8), dp(9), dp(8), dp(9));
        chip.setOnTouchListener((v, e) -> {
            int a = e.getActionMasked();
            if (a == MotionEvent.ACTION_DOWN) v.animate().scaleX(0.95f).scaleY(0.95f).setDuration(120).start();
            else if (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL) v.animate().scaleX(1f).scaleY(1f).setDuration(200).start();
            return false;
        });
        chip.setOnClickListener(v -> onClick.run());
        return chip;
    }

    private EditText makeUnderlineInput(String initial, boolean numeric) {
        EditText et = new EditText(act);
        et.setBackground(null);
        et.setSingleLine(true);
        if (numeric) et.setInputType(InputType.TYPE_CLASS_NUMBER);
        et.setTypeface(Theme.sans(act));
        et.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
        et.setPadding(0, dp(5), 0, dp(6));
        et.setText(initial);
        return et;
    }

    private TextView trackedCap(String text) {
        TextView tv = Widgets.cap(act, text, th);
        sectionCaps.add(tv);
        return tv;
    }

    private View trackedDivider() {
        View v = divider();
        dividers.add(v);
        return v;
    }

    // ==================== LOCKING, PROBING & EXECUTION ====================
    private void applyAdbLockVisuals() {
        boolean ready = (adbState == 2);
        float dim = ready ? 1f : 0.35f;
        if (adbDisplayLockBox != null) adbDisplayLockBox.setAlpha(dim);
        if (adbShellActionsBox != null) adbShellActionsBox.setAlpha(dim);
        if (selfGrantBtn != null) selfGrantBtn.setAlpha(dim);
        if (runCustomCmdBtn != null) runCustomCmdBtn.setAlpha(dim);
        if (resAdbAcc != null && resAdbAcc.badge != null) {
            resAdbAcc.badge.setText(ready ? "ADB READY" : "ADB LOCKED");
            resAdbAcc.badge.setTextColor(ready ? th.ok : th.muted);
            resAdbAcc.badge.setBackground(Widgets.pill(0, ready ? th.ok : th.line2, Math.max(1, dp(1)), dp(99)));
        }
        if (activeTab == 2 && allAppsCache != null) renderAppsList();
    }

    private void setAdbUiState(int state, String ep) {
        adbState = state;
        applyAdbLockVisuals();
        if (shellStateTitle == null) return;
        boolean alreadyPaired = LocalAdb.isPaired(act);
        if (state == 2) {
            shellStateTitle.setText("ADB Shell Connected");
            shellStateSub.setText("Authorized · " + ep + " (Auto-synced)");
            shellSetupRow.setVisibility(View.GONE);
            autoConnBtn.setText("CHECK");
        } else if (state == 1) {
            shellStateTitle.setText("Pairing Required (1-Time)");
            shellStateSub.setText("Port " + ep + " rejected key — tap Pair New Code below");
            shellSetupRow.setVisibility(View.VISIBLE);
            openDevBtn.setVisibility(View.GONE);
            pairEasyBtn.setVisibility(View.VISIBLE);
            autoConnBtn.setText("VERIFY");
        } else if (alreadyPaired) {
            // Already paired before reboot! Just needs Wireless Debugging toggled ON & mDNS Auto-Scan (NO pairing code needed!)
            shellStateTitle.setText("Paired · Waiting for Wireless ADB");
            shellStateSub.setText("Turn ON Wireless Debugging, then tap Scan (no pairing code needed)");
            shellSetupRow.setVisibility(View.VISIBLE);
            openDevBtn.setVisibility(View.VISIBLE);
            pairEasyBtn.setVisibility(View.GONE);
            autoConnBtn.setText("SCAN");
        } else {
            shellStateTitle.setText("ADB Shell Offline");
            shellStateSub.setText("Pair Wireless Debugging once to unlock ADB tools");
            shellSetupRow.setVisibility(View.VISIBLE);
            openDevBtn.setVisibility(View.GONE);
            pairEasyBtn.setVisibility(View.VISIBLE);
            autoConnBtn.setText("SCAN");
        }
    }

    private void probeAdbStatus() {
        new Thread(() -> {
            final String res = LocalAdb.quickCheck(act);
            handler.post(() -> {
                if (res != null && res.startsWith("OK:")) {
                    String ep = res.substring(3);
                    syncEndpointInputs(ep);
                    setAdbUiState(2, ep);
                } else if (res != null && res.startsWith("PAIR:")) {
                    String ep = res.substring(5);
                    syncEndpointInputs(ep);
                    setAdbUiState(1, ep);
                } else {
                    setAdbUiState(0, LocalAdb.savedHost(act) + ":" + LocalAdb.savedPort(act));
                    LocalAdb.discoverWirelessPort(act, (fh, fp) -> new Thread(() -> {
                        LocalAdb.saveEndpoint(act, fh, fp);
                        final String r2 = LocalAdb.quickCheck(act);
                        handler.post(() -> {
                            syncEndpointInputs(fh + ":" + fp);
                            if (r2 != null && r2.startsWith("OK:")) {
                                setAdbUiState(2, r2.substring(3));
                                refresh(false);
                            } else if (r2 != null && r2.startsWith("PAIR:")) {
                                setAdbUiState(1, r2.substring(5));
                            }
                        });
                    }).start());
                }
            });
        }).start();
    }

    private void syncEndpointInputs(String ep) {
        int colon = ep != null ? ep.lastIndexOf(':') : -1;
        if (colon > 0 && hostInput != null && portInput != null) {
            updatingInputs = true;
            try {
                hostInput.setText(ep.substring(0, colon));
                portInput.setText(ep.substring(colon + 1));
            } finally {
                updatingInputs = false;
            }
        }
    }

    private void triggerShellTask(String title, String cmd, boolean isCompile) {
        if (adbState != 2) {
            toasts.show("Locked · ADB Offline", "Enable Wireless Debugging & pair/scan above first.", th.err);
            return;
        }
        if (ShellRunner.isBusy()) {
            toasts.show("Task running", "Watch live progress above.", th.info);
            return;
        }
        saveInputs();
        ShellRunner.startTask(act, title, cmd, isCompile);
        toasts.show(title + " Started", "Continues in background even if closed.", th.info);
    }

    private void runQuickAppShell(String title, String cmd, Runnable onSuccessUi) {
        if (ShellRunner.isBusy()) {
            toasts.show("Shell busy", "Wait for active task to finish.", th.info);
            return;
        }
        final String host = LocalAdb.savedHost(act);
        final int port = LocalAdb.savedPort(act);
        new Thread(() -> {
            try {
                final StringBuilder out = new StringBuilder();
                LocalAdb.execShell(act, host, port, cmd, line -> out.append(line).append('\n'));
                ShellRunner.appendExternalLog(act, title, "$ " + cmd + "\n" + out.toString().trim(), true);
                handler.post(() -> { if (onSuccessUi != null) onSuccessUi.run(); });
            } catch (Throwable e) {
                handler.post(() -> toasts.show("ADB Offline", "Connect Wireless ADB in Engine tab.", th.err));
            }
        }).start();
    }

    private void runOfflineRamClean() {
        freeRamBtn.setEnabled(false);
        freeRamBtn.setText("...");
        new Thread(() -> {
            final long[] res = Tweaks.freeBackgroundRam(act);
            handler.post(() -> {
                freeRamBtn.setEnabled(true);
                freeRamBtn.setText("FREE RAM");
                updateLiveTelemetry();
                String msg = res[1] > 0
                        ? ("Freed +" + res[1] + " MB across " + res[0] + " apps.")
                        : ("Trimmed " + res[0] + " background packages.");
                toasts.show("Memory Cleaned", msg, th.ok);
            });
        }).start();
    }

    private void saveInputs() {
        if (updatingInputs || hostInput == null || portInput == null) return;
        String h = hostInput.getText().toString().trim();
        String pStr = portInput.getText().toString().trim();
        if (h.isEmpty()) h = "127.0.0.1";
        int p = 38055;
        try { p = Integer.parseInt(pStr); } catch (Throwable ignored) {}
        if (p > 0 && p <= 65535) LocalAdb.saveEndpoint(act, h, p);
    }

    private void setProgressPct(int pct) {
        if (progressPctTxt == null || progressFill == null) return;
        progressPctTxt.setText(pct + "%");
        View parent = (View) progressFill.getParent();
        if (parent != null) {
            parent.post(() -> {
                int w = parent.getWidth();
                if (w > 0) {
                    FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) progressFill.getLayoutParams();
                    lp.width = Math.round(w * (pct / 100f));
                    progressFill.setLayoutParams(lp);
                }
            });
        }
    }

    // ==================== NAVIGATION, THEME & TELEMETRY ====================
    private void selectTab(int idx, boolean animate) {
        if (idx == activeTab) return;
        final LinearLayout prev = tabPanels[activeTab];
        final LinearLayout next = tabPanels[idx];
        int dir = idx > activeTab ? 1 : -1;
        activeTab = idx;
        act.getSharedPreferences("rt", Context.MODE_PRIVATE).edit().putInt("last_tab_v2", idx).apply();

        updateTabColors();
        moveTabIndicator(animate);
        if (idx == 2) ensureAppsLoaded();
        if (idx == 3) { probeAdbStatus(); updateLiveTelemetry(); }

        if (!animate) {
            prev.setVisibility(View.GONE);
            next.setVisibility(View.VISIBLE);
            return;
        }
        prev.animate().cancel();
        next.animate().cancel();
        prev.setVisibility(View.GONE);
        next.setAlpha(0f);
        next.setTranslationY(dp(8) * dir);
        next.setVisibility(View.VISIBLE);
        next.animate().alpha(1f).translationY(0f).setDuration(250).setInterpolator(Theme.OUT).start();
    }

    private void moveTabIndicator(boolean animate) {
        TextView target = tabBtns[activeTab];
        if (target == null || target.getWidth() == 0) return;
        final float toX = target.getLeft();
        final int toW = target.getWidth();
        FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) tabBar.getLayoutParams();
        if (!animate) {
            lp.width = toW;
            tabBar.setLayoutParams(lp);
            tabBar.setTranslationX(toX);
            return;
        }
        final float fromX = tabBar.getTranslationX();
        final int fromW = tabBar.getWidth();
        ValueAnimator va = ValueAnimator.ofFloat(0f, 1f);
        va.setDuration(300);
        va.setInterpolator(Theme.OUT);
        va.addUpdateListener(a -> {
            float f = (float) a.getAnimatedValue();
            tabBar.setTranslationX(fromX + (toX - fromX) * f);
            FrameLayout.LayoutParams clp = (FrameLayout.LayoutParams) tabBar.getLayoutParams();
            clp.width = Math.round(fromW + (toW - fromW) * f);
            tabBar.setLayoutParams(clp);
        });
        va.start();
    }

    private void toggleTheme() {
        Theme.toggle(act, th.dark);
        th = new Theme(act);
        toasts.setTheme(th);
        applyTheme();
        refresh(false);
        if (activeTab == 2) renderAppsList();
        if (themeCb != null) themeCb.onThemeChanged(th);
        toasts.show(th.dark ? "Dark palette" : "Warm light palette", "Theme updated.", th.info);
    }

    private void applyTheme() {
        if (grabber != null) grabber.setBackground(Widgets.pill(th.line2, 0, 0, dp(99)));
        if (brandCap != null) brandCap.setTextColor(th.muted);
        Widgets.applyButtonTheme(act, themeBtn, th, false, true);
        if (closeBtn != null) Widgets.applyButtonTheme(act, closeBtn, th, false, false);

        heroTitle.setTextColor(th.fg);
        heroTitle.setText(Widgets.serifTitle(act, "Retweaks", th.fg));
        if (heroSub != null) heroSub.setTextColor(th.muted);
        if (creationBanner != null) creationBanner.setTheme(th);
        if (meanderL != null) meanderL.setTheme(th);
        if (meanderR != null) meanderR.setTheme(th);
        if (creationCap != null) creationCap.setTextColor(th.muted);

        permCard.setBackground(Widgets.pill(th.soft, th.err, Math.max(1, dp(1)), dp(16)));
        permTitle.setTextColor(th.err);
        permSub.setTextColor(th.muted);
        Widgets.applyButtonTheme(act, permActBtn1, th, true, false);
        Widgets.applyButtonTheme(act, permActBtn2, th, false, false);

        segBar.setTheme(th);
        tabBaseLine.setBackgroundColor(th.line);
        tabBar.setBackgroundColor(th.fg);
        updateTabColors();

        for (View d : dividers) d.setBackgroundColor(th.line);
        for (TextView c : sectionCaps) c.setTextColor(th.muted);
        for (Accordion acc : accordions) {
            acc.title.setTextColor(th.fg);
            acc.plus.setTextColor(th.muted);
            if (acc.badge != null) {
                acc.badge.setTextColor(adbState == 2 ? th.ok : th.muted);
                acc.badge.setBackground(Widgets.pill(0, adbState == 2 ? th.ok : th.line2, Math.max(1, dp(1)), dp(99)));
            }
        }

        memStripCard.setBackground(Widgets.pill(th.soft, th.line, Math.max(1, dp(1)), dp(18)));
        memStripTitle.setTextColor(th.fg);
        memStripSub.setTextColor(th.muted);
        Widgets.applyButtonTheme(act, freeRamBtn, th, true, false);

        for (TweakItem it : items) {
            it.title.setTextColor(th.fg);
            it.desc.setTextColor(th.muted);
            it.sw.setTheme(th);
        }

        activeResSummaryTxt.setTextColor(th.muted);
        customDpiInput.setTextColor(th.fg);
        customDpiInput.setHintTextColor(th.muted);
        customDpiLine.setBackgroundColor(th.line2);
        Widgets.applyButtonTheme(act, applyDpiBtn, th, false, false);
        Widgets.applyButtonTheme(act, resetDispBtn, th, false, false);

        appSearchInput.setTextColor(th.fg);
        appSearchInput.setHintTextColor(th.muted);
        appSearchLine.setBackgroundColor(th.line2);
        appCountTxt.setTextColor(th.muted);

        for (int i = 0; i < 4; i++) {
            statBoxes[i].setBackground(Widgets.pill(0, th.line, Math.max(1, dp(1)), dp(18)));
            statCaps[i].setTextColor(th.muted);
            statNums[i].setTextColor(th.fg);
            statSubs[i].setTextColor(th.muted);
        }

        shellStatusCard.setBackground(Widgets.pill(th.soft, th.line, Math.max(1, dp(1)), dp(18)));

        shellStateTitle.setTextColor(th.fg);
        shellStateSub.setTextColor(th.muted);
        Widgets.applyButtonTheme(act, autoConnBtn, th, false, false);
        Widgets.applyButtonTheme(act, openDevBtn, th, true, false);
        Widgets.applyButtonTheme(act, pairEasyBtn, th, true, false);

        for (TextView t : actionTitles) t.setTextColor(th.fg);
        for (TextView d : actionDescs) d.setTextColor(th.muted);
        Widgets.applyButtonTheme(act, compileBtn, th, true, false);
        Widgets.applyButtonTheme(act, trimCacheBtn, th, false, false);
        Widgets.applyButtonTheme(act, fstrimBtn, th, false, false);
        Widgets.applyButtonTheme(act, deepKillBtn, th, false, false);
        Widgets.applyButtonTheme(act, forceDozeBtn, th, false, false);
        Widgets.applyButtonTheme(act, resetBatBtn, th, false, false);
        refreshCompileChips();

        progressTrack.setBackground(Widgets.pill(th.line2, 0, 0, dp(99)));
        progressFill.setBackground(Widgets.pill(th.fg, 0, 0, dp(99)));
        progressPctTxt.setTextColor(th.fg);
        consoleCard.setBackground(Widgets.pill(th.soft, th.line, Math.max(1, dp(1)), dp(14)));
        copyLogBtn.setTextColor(th.fg);
        consoleLogTxt.setTextColor(th.muted);

        hostInput.setTextColor(th.fg);
        portInput.setTextColor(th.fg);
        hostLine.setBackgroundColor(th.line2);
        portLine.setBackgroundColor(th.line2);
        Widgets.applyButtonTheme(act, autoDetectEpBtn, th, false, false);
        Widgets.applyButtonTheme(act, selfGrantBtn, th, false, false);
        customCmdInput.setTextColor(th.fg);
        customCmdLine.setBackgroundColor(th.line2);
        Widgets.applyButtonTheme(act, runCustomCmdBtn, th, true, false);

        if (romanNiche != null) romanNiche.setTheme(th);
        if (hwSummaryTxt != null) hwSummaryTxt.setTextColor(th.muted);
        if (laurelDivider != null) laurelDivider.setTheme(th);
        if (footerLeft != null) footerLeft.setTextColor(th.muted);
        if (footerRight != null) {
            footerRight.setTextColor(th.fg);
            footerRight.setText(Widgets.serifTitle(act, "Crafted by Revy", th.fg));
        }
    }

    private void refreshCompileChips() {
        for (int i = 0; i < 3; i++) {
            if (compileModeChips[i] != null) styleFilterChip(compileModeChips[i], i == compileModeIdx);
        }
    }

    private void styleFilterChip(TextView chip, boolean sel) {
        if (chip == null) return;
        chip.setTextColor(sel ? th.bg : th.fg);
        chip.setBackground(Widgets.pill(sel ? th.fg : 0, sel ? th.fg : th.line2, Math.max(1, dp(1)), dp(99)));
    }

    private void updateTabColors() {
        for (int i = 0; i < TAB_COUNT; i++) {
            if (tabBtns[i] != null) tabBtns[i].setTextColor(i == activeTab ? th.fg : th.muted);
        }
    }


    private boolean hasNotifPerm() {
        android.app.NotificationManager nm = act.getSystemService(android.app.NotificationManager.class);
        if (nm != null && !nm.areNotificationsEnabled()) return false;
        if (Build.VERSION.SDK_INT >= 33) {
            return act.checkSelfPermission("android.permission.POST_NOTIFICATIONS")
                    == PackageManager.PERMISSION_GRANTED;
        }
        return true;
    }

    private void requestNotifPermissionSmart() {
        android.content.SharedPreferences sp = act.getSharedPreferences("retweaks", Context.MODE_PRIVATE);
        boolean askedBefore = sp.getBoolean("asked_notif_perm", false);
        if (Build.VERSION.SDK_INT >= 33 && act.checkSelfPermission("android.permission.POST_NOTIFICATIONS")
                != PackageManager.PERMISSION_GRANTED
                && (!askedBefore || act.shouldShowRequestPermissionRationale("android.permission.POST_NOTIFICATIONS"))) {
            sp.edit().putBoolean("asked_notif_perm", true).apply();
            act.requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"}, 1001);
            return;
        }
        try {
            Intent i = new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                    .putExtra(Settings.EXTRA_APP_PACKAGE, act.getPackageName())
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            act.startActivity(i);
        } catch (Throwable t) {
            if (Build.VERSION.SDK_INT >= 33) {
                act.requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"}, 1001);
            }
        }
    }

    void refresh(boolean animate) {
        boolean granted = Tweaks.hasPerm(act);
        boolean notifOk = hasNotifPerm();
        boolean writeSysOk = Settings.System.canWrite(act);
        if (granted && notifOk && writeSysOk) {
            permCard.setVisibility(View.GONE);
        } else {
            permCard.setVisibility(View.VISIBLE);
            permActBtn1.setVisibility(!notifOk ? View.VISIBLE : View.GONE);
            permActBtn2.setVisibility(!writeSysOk ? View.VISIBLE : View.GONE);
            permBtnRow.setVisibility((!notifOk || !writeSysOk) ? View.VISIBLE : View.GONE);
            StringBuilder missing = new StringBuilder();
            int step = 1;
            if (!notifOk) missing.append(step++).append(". Allow Notifications (required for Wireless Pairing & background progress)\n");
            if (!writeSysOk) missing.append(step++).append(". Allow Modify System Settings (required for Hz, Font & Timeout)\n");
            if (!granted) missing.append(step).append(". Pair Wireless Debugging in Engine tab -> Self-Grant Perms");
            permSub.setText(missing.toString().trim());
        }

        boolean saver = Tweaks.saver(act);
        boolean disableSync = !Tweaks.sync();
        boolean quietScan = Tweaks.scanOff(act);
        boolean huOff = Tweaks.headsUpOff(act);
        boolean awake = Tweaks.stayAwake(act);
        boolean noBlur = Tweaks.disableSystemBlur(act);
        boolean exDim = Tweaks.extraDim(act);
        boolean gray = Tweaks.grayscale(act);
        boolean hapt = Tweaks.haptics(act);
        boolean fDoze = Tweaks.fastDoze(act);
        boolean adBat = Tweaks.adaptiveBattery(act);
        boolean mWake = Tweaks.muteWakeSensors(act);
        boolean wLow = Tweaks.wifiLowLatency(act);
        boolean mOn = Tweaks.mobileDataAlwaysOn(act);
        boolean noCap = Tweaks.blockCaptivePing(act);
        boolean aRot = Tweaks.autoRotate(act);
        boolean hiCon = Tweaks.highContrastText(act);
        boolean pBat = Tweaks.protectBattery85(act);
        boolean noRp = Tweaks.disableRamPlus(act);
        boolean noPh = Tweaks.disablePhantomKiller(act);
        boolean sVol = Tweaks.bypassSafeVolume(act);
        boolean sTap = Tweaks.showTouches(act);

        float permAlpha = granted ? 1f : 0.38f;
        segBar.setAlpha(permAlpha);
        for (TweakItem it : items) {
            it.row.setAlpha(("haptics".equals(it.key) || "autoRot".equals(it.key) || "showTap".equals(it.key)) ? 1f : permAlpha);
            boolean on = false;
            switch (it.key) {
                case "saver": on = saver; break;
                case "disableSync": on = disableSync; break;
                case "quietScan": on = quietScan; break;
                case "headsUpOff": on = huOff; break;
                case "stayAwake": on = awake; break;
                case "disableBlur": on = noBlur; break;
                case "extraDim": on = exDim; break;
                case "grayscale": on = gray; break;
                case "haptics": on = hapt; break;
                case "fastDoze": on = fDoze; break;
                case "adaptBat": on = adBat; break;
                case "muteWake": on = mWake; break;
                case "wifiLowLat": on = wLow; break;
                case "mobAlwaysOn": on = mOn; break;
                case "noCaptive": on = noCap; break;
                case "autoRot": on = aRot; break;
                case "hiContrast": on = hiCon; break;
                case "protBat": on = pBat; break;
                case "noRamPlus": on = noRp; break;
                case "noPhantom": on = noPh; break;
                case "safeVol": on = sVol; break;
                case "showTap": on = sTap; break;
            }
            it.sw.setChecked(on, animate);
        }

        segBar.setSelected(Tweaks.activeProfile(act), animate);

        int dns = Tweaks.dnsMode(act);
        for (int i = 0; i < 5; i++) styleFilterChip(dnsChips[i], i == dns);

        int procLim = Tweaks.cachedProcLimit(act);
        for (int i = 0; i < 3; i++) styleFilterChip(procLimChips[i], procLim <= procLimVals[i] && (i == 0 || procLim > procLimVals[i - 1]));

        float anim = Math.round(Tweaks.anim(act) * 100f) / 100f;
        for (int i = 0; i < 4; i++) styleFilterChip(animChips[i], Math.abs(animValues[i] - anim) < 0.08f);

        int hzMode = Tweaks.refreshRateMode(act, maxHwHz);
        if (hzChips != null) {
            for (int i = 0; i < hzChips.length; i++) {
                boolean sel = (hzChips.length == 2) ? ((i == 0 && hzMode == 0) || (i == 1 && hzMode != 0)) : (i == hzMode);
                styleFilterChip(hzChips[i], sel);
            }
        }

        float fScale = Tweaks.fontScale(act);
        for (int i = 0; i < 3; i++) styleFilterChip(fontChips[i], Math.abs(fontValues[i] - fScale) < 0.06f);

        int ptrSpd = Tweaks.pointerSpeed(act);
        for (int i = 0; i < 3; i++) styleFilterChip(ptrChips[i], ptrSpd == ptrVals[i]);

        int toSec = Tweaks.screenTimeoutSec(act);
        for (int i = 0; i < 4; i++) styleFilterChip(timeoutChips[i], Math.abs(timeoutSecs[i] - toSec) <= 5);
        int lpMs = Tweaks.longPressMs(act);
        for (int i = 0; i < 3; i++) styleFilterChip(lpChips[i], Math.abs(lpVals[i] - lpMs) <= 45);
        int imm = Tweaks.immersiveMode(act);
        for (int i = 0; i < 4; i++) styleFilterChip(immChips[i], i == imm);

        // Dynamic resolution & DPI chip highlighting
        DisplayMetrics dm = act.getResources().getDisplayMetrics();
        int curW = Math.min(dm.widthPixels, dm.heightPixels);
        float ratio = nativeRes[0] > 0 ? (curW / (float) nativeRes[0]) : 1f;
        styleFilterChip(resScaleChips[0], ratio < 0.80f);
        styleFilterChip(resScaleChips[1], ratio >= 0.80f && ratio < 0.93f);
        styleFilterChip(resScaleChips[2], ratio >= 0.93f);

        styleFilterChip(dpiScaleChips[0], dm.densityDpi < stockDpi - 12);
        styleFilterChip(dpiScaleChips[1], Math.abs(dm.densityDpi - stockDpi) <= 12);
        styleFilterChip(dpiScaleChips[2], dm.densityDpi > stockDpi + 12);
        if (activeResSummaryTxt != null) activeResSummaryTxt.setText(readCurrentResString());

        refreshCompileChips();
        updateLiveTelemetry();
    }

    void updateLiveTelemetry() {
        long memTotalKb = 0, memAvailKb = 0, swapTotalKb = 0, swapFreeKb = 0;
        try (BufferedReader br = new BufferedReader(new FileReader("/proc/meminfo"), 1024)) {
            String line;
            int found = 0;
            while ((line = br.readLine()) != null && found < 4) {
                if (line.startsWith("MemTotal:")) { memTotalKb = parseKb(line); found++; }
                else if (line.startsWith("MemAvailable:")) { memAvailKb = parseKb(line); found++; }
                else if (line.startsWith("SwapTotal:")) { swapTotalKb = parseKb(line); found++; }
                else if (line.startsWith("SwapFree:")) { swapFreeKb = parseKb(line); found++; }
            }
        } catch (Throwable ignored) {}

        if (memTotalKb <= 0) {
            ActivityManager am = (ActivityManager) act.getSystemService(Context.ACTIVITY_SERVICE);
            ActivityManager.MemoryInfo mi = new ActivityManager.MemoryInfo();
            if (am != null) am.getMemoryInfo(mi);
            memTotalKb = mi.totalMem / 1024L;
            memAvailKb = mi.availMem / 1024L;
        }

        long totalMb = memTotalKb / 1024L;
        long availMb = memAvailKb / 1024L;
        long usedMb = Math.max(0L, totalMb - availMb);
        long swapUsedMb = Math.max(0L, (swapTotalKb - swapFreeKb) / 1024L);
        int pctUsed = totalMb > 0 ? Math.min(100, Math.round((usedMb * 100f) / totalMb)) : 0;

        // Update System tab memory strip
        if (memStripTitle != null) {
            memStripTitle.setText(availMb + " MB Free");
            memStripSub.setText(usedMb + " / " + totalMb + " MB used (" + pctUsed + "%)");
        }

        Intent batIntent = act.registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        int batLvl = 0, voltageMv = 0, status = 0;
        float tempC = 0f;
        if (batIntent != null) {
            batLvl = batIntent.getIntExtra(BatteryManager.EXTRA_LEVEL, 0);
            tempC = batIntent.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) / 10f;
            voltageMv = batIntent.getIntExtra(BatteryManager.EXTRA_VOLTAGE, 0);
            status = batIntent.getIntExtra(BatteryManager.EXTRA_STATUS, 0);
        }
        boolean charging = (status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL);

        BatteryManager bm = (BatteryManager) act.getSystemService(Context.BATTERY_SERVICE);
        int curUa = bm != null ? bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW) : 0;
        boolean validCur = (curUa != Integer.MIN_VALUE && curUa != Integer.MAX_VALUE && curUa != 0);
        int curMa = validCur ? (Math.abs(curUa) > 10000 ? (curUa / 1000) : curUa) : 0;
        float watts = validCur ? Math.abs((curMa / 1000f) * (voltageMv / 1000f)) : 0f;

        StatFs sf = new StatFs(Environment.getDataDirectory().getPath());
        float freeGb = sf.getAvailableBytes() / (1024f * 1024f * 1024f);
        float totalGb = sf.getTotalBytes() / (1024f * 1024f * 1024f);

        // 4 Spacious Live Cards
        statNums[0].setText(availMb + " MB");
        statSubs[0].setText(pctUsed + "% used · Swap " + (swapUsedMb >= 1024 ? String.format(Locale.US, "%.1fG", swapUsedMb / 1024f) : (swapUsedMb + "M")));

        statNums[1].setText(batLvl + "%");
        statSubs[1].setText((charging ? "Charging · " : "Discharging · ") + String.format(Locale.US, "%.2fV", voltageMv / 1000f));

        statNums[2].setText(String.format(Locale.US, "%.1f°C", tempC));
        statSubs[2].setText(validCur ? (curMa + " mA · " + String.format(Locale.US, "%.1f W", watts)) : (tempC >= 40f ? "Warm · Throttle guard" : "Normal operating temp"));

        statNums[3].setText(String.format(Locale.US, "%.1f GB", freeGb));
        statSubs[3].setText("of " + String.format(Locale.US, "%.0f GB", totalGb) + " internal");

        if (hwSummaryTxt != null) {
            DisplayMetrics dm = act.getResources().getDisplayMetrics();
            hwSummaryTxt.setText(Build.MANUFACTURER.toUpperCase(Locale.US) + " " + Build.MODEL
                    + "\nOS: " + osName + " (API " + Build.VERSION.SDK_INT + ")"
                    + "\nSoC: " + socName + " · " + Runtime.getRuntime().availableProcessors() + " Cores"
                    + "\nPanel: " + dm.widthPixels + "×" + dm.heightPixels + " @ " + dm.densityDpi + " dpi · " + maxHwHz + "Hz");
        }
    }

    private static long parseKb(String line) {
        int i = 0, n = line.length();
        while (i < n && !Character.isDigit(line.charAt(i))) i++;
        long val = 0;
        while (i < n && Character.isDigit(line.charAt(i))) {
            val = val * 10 + (line.charAt(i) - '0');
            i++;
        }
        return val;
    }

    private void toggleKey(String key, boolean on) {
        switch (key) {
            case "saver": Tweaks.setSaver(act, on); break;
            case "disableSync": Tweaks.setSync(!on); break;
            case "quietScan": Tweaks.setScan(act, !on); break;
            case "headsUpOff": Tweaks.setHeadsUpOff(act, on); break;
            case "stayAwake": Tweaks.setStayAwake(act, on); break;
            case "disableBlur": Tweaks.setDisableSystemBlur(act, on); break;
            case "extraDim": Tweaks.setExtraDim(act, on); break;
            case "grayscale": Tweaks.setGrayscale(act, on); break;
            case "haptics": Tweaks.setHaptics(act, on); break;
            case "fastDoze": Tweaks.setFastDoze(act, on); break;
            case "adaptBat": Tweaks.setAdaptiveBattery(act, on); break;
            case "muteWake": Tweaks.setMuteWakeSensors(act, on); break;
            case "wifiLowLat": Tweaks.setWifiLowLatency(act, on); break;
            case "mobAlwaysOn": Tweaks.setMobileDataAlwaysOn(act, on); break;
            case "noCaptive": Tweaks.setBlockCaptivePing(act, on); break;
            case "autoRot": Tweaks.setAutoRotate(act, on); break;
            case "hiContrast": Tweaks.setHighContrastText(act, on); break;
            case "protBat": Tweaks.setProtectBattery85(act, on); break;
            case "noRamPlus": Tweaks.setDisableRamPlus(act, on); break;
            case "noPhantom":
                Tweaks.setDisablePhantomKiller(act, on);
                if (adbState == 2) {
                    String dcCmd = on
                            ? "cmd device_config set_sync_disabled_for_tests persistent 2>/dev/null; cmd device_config put activity_manager max_phantom_processes 2147483647"
                            : "cmd device_config put activity_manager max_phantom_processes 32; cmd device_config set_sync_disabled_for_tests none 2>/dev/null";
                    runQuickAppShell("Phantom Process Limit", dcCmd, null);
                }
                break;
            case "safeVol": Tweaks.setBypassSafeVolume(act, on); break;
            case "showTap": Tweaks.setShowTouches(act, on); break;
        }
    }

    private void runStaggerEntrance() {
        int n = root.getChildCount();
        int delay = 0;
        for (int i = 0; i < n; i++) {
            View ch = root.getChildAt(i);
            if (ch.getVisibility() != View.VISIBLE) continue;
            ch.setAlpha(0f);
            ch.setTranslationY(dp(10));
            ch.animate().alpha(1f).translationY(0f).setStartDelay(delay).setDuration(320).setInterpolator(Theme.OUT).start();
            delay += 24;
        }
    }

    private LinearLayout.LayoutParams topMarginLp(float topDp, int h) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, h == 1 ? Math.max(1, dp(1)) : h);
        lp.topMargin = dp(topDp);
        return lp;
    }

    private LinearLayout.LayoutParams topBottomLp(float topDp, float botDp) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = dp(topDp);
        lp.bottomMargin = dp(botDp);
        return lp;
    }

    private View divider() {
        View v = new View(act);
        v.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, dp(1))));
        return v;
    }

    private int dp(float v) { return Theme.dp(act, v); }
}
