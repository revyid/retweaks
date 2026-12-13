package dev.revy.retweaks;

import android.app.Activity;
import android.app.ActivityManager;
import android.content.ContentResolver;
import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.graphics.Point;
import android.os.BatteryManager;
import android.os.Build;
import android.provider.Settings;
import android.view.Display;

import java.lang.reflect.Method;
import java.util.List;

/** Universal Android System Tweaks (AOSP, Pixel, HyperOS/MIUI, ColorOS/OxygenOS, NothingOS, Funtouch, One UI). */
final class Tweaks {
    private Tweaks() {}

    static boolean hasPerm(Context c) {
        return c.checkSelfPermission("android.permission.WRITE_SECURE_SETTINGS")
                == PackageManager.PERMISSION_GRANTED;
    }

    private static int getGlobalInt(Context c, String key, int def) {
        try { return Settings.Global.getInt(c.getContentResolver(), key, def); }
        catch (Throwable t) { return def; }
    }

    private static float getGlobalFloat(Context c, String key, float def) {
        try { return Settings.Global.getFloat(c.getContentResolver(), key, def); }
        catch (Throwable t) { return def; }
    }

    private static String getGlobalStr(Context c, String key) {
        try { return Settings.Global.getString(c.getContentResolver(), key); }
        catch (Throwable t) { return null; }
    }

    private static int getSecureInt(Context c, String key, int def) {
        try { return Settings.Secure.getInt(c.getContentResolver(), key, def); }
        catch (Throwable t) { return def; }
    }

    private static int getSystemInt(Context c, String key, int def) {
        try { return Settings.System.getInt(c.getContentResolver(), key, def); }
        catch (Throwable t) { return def; }
    }

    private static float getSystemFloat(Context c, String key, float def) {
        try { return Settings.System.getFloat(c.getContentResolver(), key, def); }
        catch (Throwable t) { return def; }
    }

    // --- Universal OS / Skin & Hardware Detection ---
    static String getSysProp(String key) {
        try {
            Method m = Class.forName("android.os.SystemProperties").getMethod("get", String.class, String.class);
            String v = (String) m.invoke(null, key, "");
            return v != null ? v.trim() : "";
        } catch (Throwable t) {
            return "";
        }
    }

    static String detectOsLabel() {
        if (!getSysProp("ro.miui.ui.version.name").isEmpty() || !getSysProp("ro.mi.os.version.name").isEmpty()) {
            String hyper = getSysProp("ro.mi.os.version.name");
            return !hyper.isEmpty() ? ("HyperOS " + hyper) : ("MIUI " + getSysProp("ro.miui.ui.version.name"));
        }
        if (!getSysProp("ro.build.version.opporom").isEmpty() || !getSysProp("ro.oplus.version.base").isEmpty()) {
            String oxy = getSysProp("ro.oxygen.version");
            return !oxy.isEmpty() ? ("OxygenOS " + oxy) : "ColorOS / Oplus";
        }
        if (!getSysProp("ro.vivo.os.build.display.id").isEmpty()) {
            return getSysProp("ro.vivo.os.build.display.id");
        }
        if (!getSysProp("ro.nothing.version.id").isEmpty()) {
            return "Nothing OS";
        }
        String oneUi = getSysProp("ro.build.version.oneui");
        if (!oneUi.isEmpty()) {
            try {
                int v = Integer.parseInt(oneUi);
                return "One UI " + (v / 10000) + "." + ((v % 10000) / 100);
            } catch (Throwable ignored) { return "One UI"; }
        }
        return "Android " + Build.VERSION.RELEASE;
    }

    static String detectSocLabel() {
        if (Build.VERSION.SDK_INT >= 31 && Build.SOC_MODEL != null && !Build.SOC_MODEL.equals(Build.UNKNOWN)) {
            return Build.SOC_MODEL;
        }
        String p = getSysProp("ro.board.platform");
        return !p.isEmpty() ? p.toUpperCase() : Build.HARDWARE;
    }

    static int[] detectPhysicalResolution(Activity act) {
        try {
            Display d = act.getWindowManager().getDefaultDisplay();
            Display.Mode[] modes = d.getSupportedModes();
            int maxW = 0, maxH = 0;
            if (modes != null) {
                for (Display.Mode m : modes) {
                    int w = Math.min(m.getPhysicalWidth(), m.getPhysicalHeight());
                    int h = Math.max(m.getPhysicalWidth(), m.getPhysicalHeight());
                    if (w * h > maxW * maxH) { maxW = w; maxH = h; }
                }
            }
            if (maxW > 0 && maxH > 0) return new int[]{maxW, maxH};
            Point pt = new Point();
            d.getRealSize(pt);
            return new int[]{Math.min(pt.x, pt.y), Math.max(pt.x, pt.y)};
        } catch (Throwable t) {
            android.util.DisplayMetrics dm = act.getResources().getDisplayMetrics();
            return new int[]{Math.min(dm.widthPixels, dm.heightPixels), Math.max(dm.widthPixels, dm.heightPixels)};
        }
    }

    static int detectStockDpi() {
        String lcd = getSysProp("ro.sf.lcd_density");
        if (!lcd.isEmpty()) {
            try { return Integer.parseInt(lcd); } catch (Throwable ignored) {}
        }
        return 320;
    }

    static int detectMaxHardwareHz(Activity act) {
        int maxHz = 60;
        try {
            Display.Mode[] modes = act.getWindowManager().getDefaultDisplay().getSupportedModes();
            if (modes != null) {
                for (Display.Mode m : modes) {
                    int hz = Math.round(m.getRefreshRate());
                    if (hz > maxHz) maxHz = hz;
                }
            }
        } catch (Throwable ignored) {}
        return maxHz;
    }

    // --- Power & Profiles ---
    static boolean saver(Context c) {
        return getGlobalInt(c, "low_power", 0) == 1;
    }

    static void setSaver(Context c, boolean on) {
        try { Settings.Global.putInt(c.getContentResolver(), "low_power", on ? 1 : 0); } catch (Throwable ignored) {}
    }

    static boolean scanOff(Context c) {
        return getGlobalInt(c, "wifi_scan_always_enabled", 1) == 0
                && getGlobalInt(c, "ble_scan_always_enabled", 1) == 0;
    }

    static void setScan(Context c, boolean enabled) {
        int v = enabled ? 1 : 0;
        try {
            Settings.Global.putInt(c.getContentResolver(), "wifi_scan_always_enabled", v);
            Settings.Global.putInt(c.getContentResolver(), "ble_scan_always_enabled", v);
        } catch (Throwable ignored) {}
    }

    static boolean sync() {
        try { return ContentResolver.getMasterSyncAutomatically(); }
        catch (Throwable t) { return true; }
    }

    static void setSync(boolean on) {
        try { ContentResolver.setMasterSyncAutomatically(on); } catch (Throwable ignored) {}
    }

    static float anim(Context c) {
        return getGlobalFloat(c, Settings.Global.WINDOW_ANIMATION_SCALE, 1f);
    }

    static void setAnim(Context c, float scale) {
        ContentResolver r = c.getContentResolver();
        try {
            Settings.Global.putFloat(r, Settings.Global.WINDOW_ANIMATION_SCALE, scale);
            Settings.Global.putFloat(r, Settings.Global.TRANSITION_ANIMATION_SCALE, scale);
            Settings.Global.putFloat(r, Settings.Global.ANIMATOR_DURATION_SCALE, scale);
        } catch (Throwable ignored) {}
    }

    static boolean perf(Context c) {
        return !saver(c) && scanOff(c) && anim(c) <= 0.55f;
    }

    static void setPerf(Context c, boolean on) {
        applyProfile(c, on ? 2 : 1);
    }

    static boolean eco(Context c) {
        return saver(c) && !sync();
    }

    static void setEco(Context c, boolean on) {
        applyProfile(c, on ? 0 : 1);
    }

    static int activeProfile(Context c) {
        boolean sv = saver(c);
        boolean sy = sync();
        float an = anim(c);
        if (sv && !sy) return 0;
        if (!sv && an <= 0.55f && scanOff(c)) return 2;
        return 1;
    }

    static void applyProfile(Context c, int idx) {
        if (idx == 0) {
            setSaver(c, true);
            setSync(false);
            setScan(c, false);
            setAnim(c, 0.5f);
        } else if (idx == 1) {
            setSaver(c, false);
            setSync(true);
            setScan(c, false);
            setAnim(c, 1.0f);
        } else if (idx == 2) {
            setSaver(c, false);
            setScan(c, false);
            setAnim(c, 0.5f);
        }
    }

    // --- Universal Display, Refresh Rate & Accessibility ---
    static int refreshRateMode(Context c, int hwMaxHz) {
        float minHz = getSystemFloat(c, "min_refresh_rate", 0f);
        float peakHz = getSystemFloat(c, "peak_refresh_rate", hwMaxHz);
        if (minHz >= hwMaxHz - 2f && minHz >= 59f) return 2;
        if (peakHz <= 61f && hwMaxHz > 62) return 1;
        return c.getSharedPreferences("rt", Context.MODE_PRIVATE).getInt("hz_mode", 0);
    }

    static void setRefreshRateMode(Context c, int mode, int hwMaxHz) {
        c.getSharedPreferences("rt", Context.MODE_PRIVATE).edit().putInt("hz_mode", mode).apply();
        ContentResolver r = c.getContentResolver();
        float minVal = (mode == 2) ? hwMaxHz : 0f;
        float maxVal = (mode == 1) ? 60f : hwMaxHz;
        try { Settings.System.putFloat(r, "min_refresh_rate", minVal); } catch (Throwable ignored) {}
        try { Settings.System.putFloat(r, "peak_refresh_rate", maxVal); } catch (Throwable ignored) {}
        try { Settings.System.putInt(r, "user_refresh_rate", Math.round(maxVal)); } catch (Throwable ignored) {}
        try { Settings.Secure.putInt(r, "miui_refresh_rate", Math.round(maxVal)); } catch (Throwable ignored) {}
        try { Settings.Secure.putInt(r, "oplus_customize_screen_refresh_rate", mode == 1 ? 2 : (mode == 2 ? 1 : 0)); } catch (Throwable ignored) {}
    }

    static boolean grayscale(Context c) {
        return getSecureInt(c, "accessibility_display_daltonizer_enabled", 0) == 1
                && getSecureInt(c, "accessibility_display_daltonizer", -1) == 0;
    }

    static void setGrayscale(Context c, boolean on) {
        ContentResolver r = c.getContentResolver();
        try {
            if (on) {
                Settings.Secure.putInt(r, "accessibility_display_daltonizer", 0);
                Settings.Secure.putInt(r, "accessibility_display_daltonizer_enabled", 1);
            } else {
                Settings.Secure.putInt(r, "accessibility_display_daltonizer_enabled", 0);
            }
        } catch (Throwable ignored) {}
    }

    static boolean extraDim(Context c) {
        int fb = c.getSharedPreferences("rt", Context.MODE_PRIVATE).getBoolean("extra_dim", false) ? 1 : 0;
        return getSecureInt(c, "reduce_bright_colors_activated", fb) == 1;
    }

    static void setExtraDim(Context c, boolean on) {
        c.getSharedPreferences("rt", Context.MODE_PRIVATE).edit().putBoolean("extra_dim", on).apply();
        try { Settings.Secure.putInt(c.getContentResolver(), "reduce_bright_colors_activated", on ? 1 : 0); }
        catch (Throwable ignored) {}
    }

    static boolean disableSystemBlur(Context c) {
        return getGlobalInt(c, "disable_window_blurs", 0) == 1;
    }

    static void setDisableSystemBlur(Context c, boolean disableBlur) {
        int v = disableBlur ? 1 : 0;
        c.getSharedPreferences("rt", Context.MODE_PRIVATE).edit().putBoolean("red_trans", disableBlur).apply();
        try { Settings.Global.putInt(c.getContentResolver(), "disable_window_blurs", v); } catch (Throwable ignored) {}
        try { Settings.Global.putInt(c.getContentResolver(), "accessibility_reduce_transparency", v); } catch (Throwable ignored) {}
        try { Settings.System.putInt(c.getContentResolver(), "accessibility_reduce_transparency", v); } catch (Throwable ignored) {}
    }

    static boolean headsUpOff(Context c) {
        return getGlobalInt(c, "heads_up_notifications_enabled", 1) == 0;
    }

    static void setHeadsUpOff(Context c, boolean blockHeadsUp) {
        try { Settings.Global.putInt(c.getContentResolver(), "heads_up_notifications_enabled", blockHeadsUp ? 0 : 1); }
        catch (Throwable ignored) {}
    }

    static boolean haptics(Context c) {
        return getSystemInt(c, Settings.System.HAPTIC_FEEDBACK_ENABLED, 1) == 1;
    }

    static void setHaptics(Context c, boolean on) {
        try {
            Settings.System.putInt(c.getContentResolver(), Settings.System.HAPTIC_FEEDBACK_ENABLED, on ? 1 : 0);
            Settings.System.putInt(c.getContentResolver(), Settings.System.SOUND_EFFECTS_ENABLED, on ? 1 : 0);
        } catch (Throwable ignored) {}
    }

    static boolean stayAwake(Context c) {
        return getGlobalInt(c, Settings.Global.STAY_ON_WHILE_PLUGGED_IN, 0) != 0;
    }

    static void setStayAwake(Context c, boolean on) {
        try {
            Settings.Global.putInt(c.getContentResolver(), Settings.Global.STAY_ON_WHILE_PLUGGED_IN,
                    on ? (BatteryManager.BATTERY_PLUGGED_AC | BatteryManager.BATTERY_PLUGGED_USB | BatteryManager.BATTERY_PLUGGED_WIRELESS) : 0);
        } catch (Throwable ignored) {}
    }

    static float fontScale(Context c) {
        return getSystemFloat(c, Settings.System.FONT_SCALE, 1.0f);
    }

    static void setFontScale(Context c, float scale) {
        try { Settings.System.putFloat(c.getContentResolver(), Settings.System.FONT_SCALE, scale); } catch (Throwable ignored) {}
        try { Settings.Global.putFloat(c.getContentResolver(), "font_scale", scale); } catch (Throwable ignored) {}
    }

    static int pointerSpeed(Context c) {
        return getSystemInt(c, "pointer_speed", 0);
    }

    static void setPointerSpeed(Context c, int speed) {
        int clamped = Math.max(-7, Math.min(7, speed));
        try { Settings.System.putInt(c.getContentResolver(), "pointer_speed", clamped); }
        catch (Throwable ignored) {}
    }

    static int cachedProcLimit(Context c) {
        String v = getGlobalStr(c, "activity_manager_constants");
        if (v != null && v.contains("max_cached_processes=")) {
            try {
                int i = v.indexOf("max_cached_processes=") + 21;
                int e = v.indexOf(',', i);
                String num = (e > i ? v.substring(i, e) : v.substring(i)).trim();
                return Integer.parseInt(num);
            } catch (Throwable ignored) {}
        }
        return 32;
    }

    static void setCachedProcLimit(Context c, int max) {
        try { Settings.Global.putString(c.getContentResolver(), "activity_manager_constants", "max_cached_processes=" + max); }
        catch (Throwable ignored) {}
    }

    static int dnsMode(Context c) {
        String mode = getGlobalStr(c, "private_dns_mode");
        String spec = getGlobalStr(c, "private_dns_specifier");
        if (!"hostname".equals(mode) || spec == null) return 0;
        if (spec.contains("adguard")) return 2;
        if (spec.contains("quad9")) return 3;
        if (spec.contains("mullvad")) return 4;
        if (spec.contains("one.one") || spec.contains("cloudflare")) return 1;
        return 0;
    }

    static void setDnsMode(Context c, int idx) {
        ContentResolver r = c.getContentResolver();
        String[] hosts = {null, "one.one.one.one", "dns.adguard-dns.com", "dns.quad9.net", "adblock.dns.mullvad.net"};
        try {
            if (idx >= 1 && idx < hosts.length) {
                Settings.Global.putString(r, "private_dns_specifier", hosts[idx]);
                Settings.Global.putString(r, "private_dns_mode", "hostname");
            } else {
                Settings.Global.putString(r, "private_dns_mode", "opportunistic");
            }
        } catch (Throwable ignored) {}
    }

    // --- Extra Universal System, Doze, Network & Input Tweaks ---
    static boolean fastDoze(Context c) {
        String v = getGlobalStr(c, "device_idle_constants");
        if (v != null && v.contains("inactive_to=30000")) return true;
        return c.getSharedPreferences("rt", Context.MODE_PRIVATE).getBoolean("fast_doze", false);
    }

    static void setFastDoze(Context c, boolean on) {
        c.getSharedPreferences("rt", Context.MODE_PRIVATE).edit().putBoolean("fast_doze", on).apply();
        String constants = on
                ? "inactive_to=30000,sensing_to=0,locating_to=0,location_accuracy=20.0,motion_inactive_to=0,idle_after_inactive_to=0,idle_pending_to=60000,max_idle_pending_to=120000,idle_pending_factor=2.0,idle_to=1800000,max_idle_to=21600000,idle_factor=2.0"
                : null;
        try { Settings.Global.putString(c.getContentResolver(), "device_idle_constants", constants); }
        catch (Throwable ignored) {}
    }

    static boolean adaptiveBattery(Context c) {
        return getGlobalInt(c, "adaptive_battery_management_enabled", 1) == 1;
    }

    static void setAdaptiveBattery(Context c, boolean on) {
        try { Settings.Global.putInt(c.getContentResolver(), "adaptive_battery_management_enabled", on ? 1 : 0); }
        catch (Throwable ignored) {}
    }

    static boolean muteWakeSensors(Context c) {
        int fb = c.getSharedPreferences("rt", Context.MODE_PRIVATE).getBoolean("mute_wake", false) ? 0 : 1;
        return getSecureInt(c, "wake_gesture_enabled", fb) == 0;
    }

    static void setMuteWakeSensors(Context c, boolean mute) {
        c.getSharedPreferences("rt", Context.MODE_PRIVATE).edit().putBoolean("mute_wake", mute).apply();
        int v = mute ? 0 : 1;
        try { Settings.Secure.putInt(c.getContentResolver(), "wake_gesture_enabled", v); } catch (Throwable ignored) {}
        try { Settings.Secure.putInt(c.getContentResolver(), "doze_pulse_on_pick_up", v); } catch (Throwable ignored) {}
    }

    static boolean wifiLowLatency(Context c) {
        int fb = c.getSharedPreferences("rt", Context.MODE_PRIVATE).getBoolean("wifi_low_lat", false) ? 0 : 1;
        return getGlobalInt(c, "wifi_power_save", fb) == 0;
    }

    static void setWifiLowLatency(Context c, boolean lowLat) {
        c.getSharedPreferences("rt", Context.MODE_PRIVATE).edit().putBoolean("wifi_low_lat", lowLat).apply();
        ContentResolver r = c.getContentResolver();
        try { Settings.Global.putInt(r, "wifi_sleep_policy", 2); } catch (Throwable ignored) {}
        try { Settings.Global.putInt(r, "wifi_power_save", lowLat ? 0 : 1); } catch (Throwable ignored) {}
    }

    static boolean mobileDataAlwaysOn(Context c) {
        return getGlobalInt(c, "mobile_data_always_on", 1) == 1;
    }

    static void setMobileDataAlwaysOn(Context c, boolean on) {
        try { Settings.Global.putInt(c.getContentResolver(), "mobile_data_always_on", on ? 1 : 0); }
        catch (Throwable ignored) {}
    }

    static boolean blockCaptivePing(Context c) {
        return getGlobalInt(c, "captive_portal_mode", 1) == 0;
    }

    static void setBlockCaptivePing(Context c, boolean block) {
        try { Settings.Global.putInt(c.getContentResolver(), "captive_portal_mode", block ? 0 : 1); }
        catch (Throwable ignored) {}
    }

    static int longPressMs(Context c) {
        return getSecureInt(c, "long_press_timeout", 400);
    }

    static void setLongPressMs(Context c, int ms) {
        try { Settings.Secure.putInt(c.getContentResolver(), "long_press_timeout", ms); }
        catch (Throwable ignored) {}
    }

    static int immersiveMode(Context c) {
        String v = getGlobalStr(c, "policy_control");
        if (v == null || v.isEmpty() || "null*".equals(v)) return 0;
        if (v.contains("immersive.full")) return 3;
        if (v.contains("immersive.navigation")) return 2;
        if (v.contains("immersive.status")) return 1;
        return 0;
    }

    static void setImmersiveMode(Context c, int idx) {
        String[] rules = {null, "immersive.status=*", "immersive.navigation=*", "immersive.full=*"};
        try { Settings.Global.putString(c.getContentResolver(), "policy_control", idx >= 0 && idx < rules.length ? rules[idx] : null); }
        catch (Throwable ignored) {}
    }

    static boolean autoRotate(Context c) {
        return getSystemInt(c, Settings.System.ACCELEROMETER_ROTATION, 0) == 1;
    }

    static void setAutoRotate(Context c, boolean on) {
        try { Settings.System.putInt(c.getContentResolver(), Settings.System.ACCELEROMETER_ROTATION, on ? 1 : 0); }
        catch (Throwable ignored) {}
    }

    static boolean highContrastText(Context c) {
        return getSecureInt(c, "high_text_contrast_enabled", 0) == 1;
    }

    static void setHighContrastText(Context c, boolean on) {
        try { Settings.Secure.putInt(c.getContentResolver(), "high_text_contrast_enabled", on ? 1 : 0); }
        catch (Throwable ignored) {}
    }


    static boolean disableRamPlus(Context c) {
        // Samsung ram_expand_size == 0 or Oplus/Xiaomi virtual ram disabled
        int mb = getGlobalInt(c, "ram_expand_size", -1);
        if (mb != -1) return mb == 0;
        return c.getSharedPreferences("rt", Context.MODE_PRIVATE).getBoolean("no_ram_plus", false);
    }

    static void setDisableRamPlus(Context c, boolean disable) {
        c.getSharedPreferences("rt", Context.MODE_PRIVATE).edit().putBoolean("no_ram_plus", disable).apply();
        ContentResolver r = c.getContentResolver();
        try { Settings.Global.putInt(r, "ram_expand_size", disable ? 0 : 2048); } catch (Throwable ignored) {}
    }

    static boolean protectBattery85(Context c) {
        int v = getGlobalInt(c, "protect_battery", -1);
        if (v != -1) return v >= 1;
        return c.getSharedPreferences("rt", Context.MODE_PRIVATE).getBoolean("prot_bat", false);
    }

    static void setProtectBattery85(Context c, boolean on) {
        c.getSharedPreferences("rt", Context.MODE_PRIVATE).edit().putBoolean("prot_bat", on).apply();
        ContentResolver r = c.getContentResolver();
        try { Settings.Global.putInt(r, "protect_battery", on ? 1 : 0); } catch (Throwable ignored) {}
        try { Settings.System.putInt(r, "protect_battery", on ? 1 : 0); } catch (Throwable ignored) {}
    }

    static boolean disablePhantomKiller(Context c) {
        int v = getGlobalInt(c, "settings_enable_monitor_phantom_procs", 1);
        return v == 0;
    }

    static void setDisablePhantomKiller(Context c, boolean disableKiller) {
        try { Settings.Global.putInt(c.getContentResolver(), "settings_enable_monitor_phantom_procs", disableKiller ? 0 : 1); }
        catch (Throwable ignored) {}
    }

    static boolean bypassSafeVolume(Context c) {
        return getGlobalInt(c, "audio_safe_volume_state", 3) == 2;
    }

    static void setBypassSafeVolume(Context c, boolean bypass) {
        try { Settings.Global.putInt(c.getContentResolver(), "audio_safe_volume_state", bypass ? 2 : 3); }
        catch (Throwable ignored) {}
    }

    static boolean showTouches(Context c) {
        return getSystemInt(c, "show_touches", 0) == 1;
    }

    static void setShowTouches(Context c, boolean show) {
        try { Settings.System.putInt(c.getContentResolver(), "show_touches", show ? 1 : 0); }
        catch (Throwable ignored) {}
    }

    /** 100% Offline APK Extractor: saves base APK of any app into Downloads/Retweaks/<Label>.apk via MediaStore! */
    static String extractAppApk(Context c, String pkgName, String appLabel) throws Exception {
        ApplicationInfo ai = c.getPackageManager().getApplicationInfo(pkgName, 0);
        java.io.File src = new java.io.File(ai.sourceDir);
        String cleanName = appLabel.replaceAll("[^a-zA-Z0-9._-]", "_") + "_" + pkgName + ".apk";

        android.content.ContentValues cv = new android.content.ContentValues();
        cv.put(android.provider.MediaStore.MediaColumns.DISPLAY_NAME, cleanName);
        cv.put(android.provider.MediaStore.MediaColumns.MIME_TYPE, "application/vnd.android.package-archive");
        cv.put(android.provider.MediaStore.MediaColumns.RELATIVE_PATH, android.os.Environment.DIRECTORY_DOWNLOADS + "/Retweaks");

        android.net.Uri uri = c.getContentResolver().insert(android.provider.MediaStore.Downloads.EXTERNAL_CONTENT_URI, cv);
        if (uri == null) throw new IllegalStateException("Cannot create output file in Downloads/Retweaks");

        try (java.io.InputStream in = new java.io.FileInputStream(src);
             java.io.OutputStream out = c.getContentResolver().openOutputStream(uri)) {
            byte[] buf = new byte[65536];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
        }
        return "Download/Retweaks/" + cleanName;
    }

    static int screenTimeoutSec(Context c) {
        int ms = getSystemInt(c, Settings.System.SCREEN_OFF_TIMEOUT, 30000);
        return Math.max(15, ms / 1000);
    }

    static boolean setScreenTimeoutSec(Context c, int sec) {
        try { return Settings.System.putInt(c.getContentResolver(), Settings.System.SCREEN_OFF_TIMEOUT, sec * 1000); }
        catch (Throwable t) { return false; }
    }

    static long[] freeBackgroundRam(Context c) {
        ActivityManager am = (ActivityManager) c.getSystemService(Context.ACTIVITY_SERVICE);
        if (am == null) return new long[]{0, 0};
        ActivityManager.MemoryInfo before = new ActivityManager.MemoryInfo();
        am.getMemoryInfo(before);

        PackageManager pm = c.getPackageManager();
        List<ApplicationInfo> apps = pm.getInstalledApplications(0);
        String self = c.getPackageName();
        int count = 0;
        for (ApplicationInfo ai : apps) {
            String pkg = ai.packageName;
            if (pkg.equals(self) || pkg.contains("systemui") || pkg.contains("launcher") || pkg.contains("inputmethod")) {
                continue;
            }
            if ((ai.flags & ApplicationInfo.FLAG_SYSTEM) == 0
                    || pkg.contains("chrome") || pkg.contains("youtube") || pkg.contains("browser")) {
                try {
                    am.killBackgroundProcesses(pkg);
                    count++;
                } catch (Throwable ignored) {}
            }
        }
        try { Thread.sleep(160); } catch (InterruptedException ignored) {}
        ActivityManager.MemoryInfo after = new ActivityManager.MemoryInfo();
        am.getMemoryInfo(after);
        long freedMb = Math.max(0L, (after.availMem - before.availMem) / (1024L * 1024L));
        return new long[]{count, freedMb};
    }
}
