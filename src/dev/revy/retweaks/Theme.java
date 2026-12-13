package dev.revy.retweaks;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.graphics.Typeface;
import android.view.animation.PathInterpolator;

final class Theme {
    static final PathInterpolator OUT = new PathInterpolator(0.16f, 1f, 0.3f, 1f);
    static final PathInterpolator OUT2 = new PathInterpolator(0.25f, 1f, 0.5f, 1f);

    private static Typeface serif, serifItalic, sans, sansMed;

    final boolean dark;
    final int bg, fg, muted, line, line2, soft, ok, err, info;

    Theme(Context c) {
        SharedPreferences sp = c.getSharedPreferences("rt", Context.MODE_PRIVATE);
        int mode = sp.getInt("theme", 0); // 0=auto, 1=dark, 2=light
        if (mode == 1) {
            dark = true;
        } else if (mode == 2) {
            dark = false;
        } else {
            dark = (c.getResources().getConfiguration().uiMode
                    & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
        }
        if (dark) {
            bg = 0xFF0C0C0D;
            fg = 0xFFF3F1EC;
            muted = 0xFF77756F;
            line = 0x1AFFFFFF;
            line2 = 0x42FFFFFF;
            soft = 0x0DFFFFFF;
            ok = 0xFF7AD9A3;
            err = 0xFFFF7A7A;
            info = 0xFF8FA2FF;
        } else {
            bg = 0xFFF3F1EC;
            fg = 0xFF0C0C0D;
            muted = 0xFF8F8C86;
            line = 0x1A000000;
            line2 = 0x47000000;
            soft = 0x0D000000;
            ok = 0xFF2E9D62;
            err = 0xFFD94A4A;
            info = 0xFF4B5FE0;
        }
    }

    static boolean toggle(Context c, boolean currentlyDark) {
        boolean nextDark = !currentlyDark;
        c.getSharedPreferences("rt", Context.MODE_PRIVATE)
                .edit().putInt("theme", nextDark ? 1 : 2).apply();
        return nextDark;
    }

    static Typeface serif(Context c) {
        if (serif == null) serif = Typeface.createFromAsset(c.getAssets(), "fonts/instrument_serif.ttf");
        return serif;
    }

    static Typeface serifItalic(Context c) {
        if (serifItalic == null) serifItalic = Typeface.createFromAsset(c.getAssets(), "fonts/instrument_serif_italic.ttf");
        return serifItalic;
    }

    static Typeface sans(Context c) {
        if (sans == null) {
            try {
                sans = new Typeface.Builder(c.getAssets(), "fonts/inter_tight.ttf")
                        .setFontVariationSettings("'wght' 400").build();
            } catch (Throwable t) {
                sans = Typeface.createFromAsset(c.getAssets(), "fonts/inter_tight.ttf");
            }
        }
        return sans;
    }

    static Typeface sansMed(Context c) {
        if (sansMed == null) {
            try {
                sansMed = new Typeface.Builder(c.getAssets(), "fonts/inter_tight.ttf")
                        .setFontVariationSettings("'wght' 500").build();
            } catch (Throwable t) {
                sansMed = sans(c);
            }
        }
        return sansMed;
    }

    static int dp(Context c, float v) {
        return Math.round(v * c.getResources().getDisplayMetrics().density);
    }

    static int lerpColor(int a, int b, float t) {
        int aa = (a >>> 24) & 0xFF, ar = (a >>> 16) & 0xFF, ag = (a >>> 8) & 0xFF, ab = a & 0xFF;
        int ba = (b >>> 24) & 0xFF, br = (b >>> 16) & 0xFF, bgc = (b >>> 8) & 0xFF, bb = b & 0xFF;
        return ((int) (aa + (ba - aa) * t) << 24)
                | ((int) (ar + (br - ar) * t) << 16)
                | ((int) (ag + (bgc - ag) * t) << 8)
                | (int) (ab + (bb - ab) * t);
    }
}
