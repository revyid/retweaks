package dev.revy.retweaks;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.drawable.GradientDrawable;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.TextPaint;
import android.text.style.MetricAffectingSpan;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Native custom views replicating Hello UI Kit with 60fps hardware-accelerated animations. */
final class Widgets {

    /** Custom italic + half-opacity span for "Retweaks." period. */
    static SpannableString serifTitle(Context c, String word, int fg) {
        SpannableString ss = new SpannableString(word + ".");
        final int half = (fg & 0x00FFFFFF) | 0x80000000;
        final android.graphics.Typeface it = Theme.serifItalic(c);
        ss.setSpan(new MetricAffectingSpan() {
            @Override public void updateDrawState(TextPaint tp) {
                tp.setTypeface(it);
                tp.setColor(half);
            }
            @Override public void updateMeasureState(TextPaint tp) {
                tp.setTypeface(it);
            }
        }, word.length(), word.length() + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        return ss;
    }

    static GradientDrawable pill(int fill, int stroke, int strokePx, float radiusPx) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(fill);
        d.setCornerRadius(radiusPx);
        if (strokePx > 0) d.setStroke(strokePx, stroke);
        return d;
    }

    static TextView cap(Context c, String txt, Theme th) {
        TextView t = new TextView(c);
        t.setText(txt.toUpperCase());
        t.setTypeface(Theme.sansMed(c));
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f);
        t.setLetterSpacing(0.15f);
        t.setTextColor(th.muted);
        return t;
    }

    /** Pill button with scale-down feedback on touch. */
    static TextView pillButton(Context c, String label, Theme th, boolean primary, boolean ghost, Runnable onClick) {
        TextView b = new TextView(c);
        b.setText(label.toUpperCase());
        b.setTypeface(Theme.sansMed(c));
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f);
        b.setLetterSpacing(0.14f);
        b.setGravity(Gravity.CENTER);
        b.setSingleLine(true);
        b.setEllipsize(android.text.TextUtils.TruncateAt.END);
        int ph = Theme.dp(c, 15), pv = Theme.dp(c, 8);
        b.setPadding(ph, pv, ph, pv);
        applyButtonTheme(c, b, th, primary, ghost);
        b.setOnTouchListener((v, e) -> {
            int a = e.getActionMasked();
            if (a == MotionEvent.ACTION_DOWN) {
                v.animate().scaleX(0.94f).scaleY(0.94f).setDuration(140).setInterpolator(Theme.OUT).start();
            } else if (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL) {
                v.animate().scaleX(1f).scaleY(1f).setDuration(240).setInterpolator(Theme.OUT).start();
            }
            return false;
        });
        b.setOnClickListener(v -> { if (onClick != null) onClick.run(); });
        return b;
    }

    static void applyButtonTheme(Context c, TextView b, Theme th, boolean primary, boolean ghost) {
        float r = Theme.dp(c, 999);
        if (primary) {
            b.setTextColor(th.bg);
            b.setBackground(pill(th.fg, 0, 0, r));
        } else if (ghost) {
            b.setTextColor(th.fg);
            b.setBackground(pill(0, 0, 0, r));
        } else {
            b.setTextColor(th.fg);
            b.setBackground(pill(0, th.line2, Math.max(1, Theme.dp(c, 1)), r));
        }
    }

    /** Custom 46x27dp Hello UI Kit pill switch with thumb stretch on press and smooth slide. */
    static final class PillSwitch extends View {
        private final Paint trackPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint borderPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint thumbPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF rect = new RectF();
        private Theme th;
        private boolean checked;
        private float progress; // 0..1
        private float stretch;  // 0..1 when pressed
        private ValueAnimator anim, pressAnim;

        PillSwitch(Context c, Theme th) {
            super(c);
            this.th = th;
            borderPaint.setStyle(Paint.Style.STROKE);
            borderPaint.setStrokeWidth(Math.max(1f, c.getResources().getDisplayMetrics().density));
        }

        void setTheme(Theme th) {
            this.th = th;
            invalidate();
        }

        boolean isChecked() { return checked; }

        void setChecked(boolean c, boolean animate) {
            if (this.checked == c && (anim == null || !anim.isRunning())) {
                progress = c ? 1f : 0f;
                invalidate();
                return;
            }
            this.checked = c;
            if (anim != null) anim.cancel();
            float target = c ? 1f : 0f;
            if (!animate) {
                progress = target;
                invalidate();
                return;
            }
            anim = ValueAnimator.ofFloat(progress, target);
            anim.setDuration(380);
            anim.setInterpolator(Theme.OUT);
            anim.addUpdateListener(a -> {
                progress = (float) a.getAnimatedValue();
                invalidate();
            });
            anim.start();
        }

        void setPressedStretch(boolean down) {
            if (pressAnim != null) pressAnim.cancel();
            pressAnim = ValueAnimator.ofFloat(stretch, down ? 1f : 0f);
            pressAnim.setDuration(down ? 140 : 240);
            pressAnim.setInterpolator(Theme.OUT);
            pressAnim.addUpdateListener(a -> {
                stretch = (float) a.getAnimatedValue();
                invalidate();
            });
            pressAnim.start();
        }

        @Override
        protected void onMeasure(int wSpec, int hSpec) {
            setMeasuredDimension(Theme.dp(getContext(), 46), Theme.dp(getContext(), 27));
        }

        @Override
        protected void onDraw(Canvas canvas) {
            float w = getWidth(), h = getHeight();
            float stroke = borderPaint.getStrokeWidth();
            float half = stroke * 0.5f;
            rect.set(half, half, w - half, h - half);
            float r = h * 0.5f;

            trackPaint.setColor(Theme.lerpColor(0x00000000, th.fg, progress));
            canvas.drawRoundRect(rect, r, r, trackPaint);

            borderPaint.setColor(Theme.lerpColor(th.line2, th.fg, progress));
            canvas.drawRoundRect(rect, r, r, borderPaint);

            float pad = Theme.dp(getContext(), 4f);
            float thumbD = h - pad * 2f;
            float extra = Theme.dp(getContext(), 3.5f) * stretch;
            float thumbW = thumbD + extra;
            float travel = w - pad * 2f - thumbW;
            float left = pad + travel * progress;
            rect.set(left, pad, left + thumbW, pad + thumbD);

            thumbPaint.setColor(Theme.lerpColor(th.fg, th.bg, progress));
            canvas.drawRoundRect(rect, thumbD * 0.5f, thumbD * 0.5f, thumbPaint);
        }
    }

    /** Gliding Segmented Control (Extreme / Saver / Perform). */
    static final class SegmentedBar extends FrameLayout {
        interface Listener { void onSelect(int index); }

        private final View indicator;
        private final LinearLayout row;
        private final TextView[] btns;
        private Theme th;
        private int selected = -1;
        private ValueAnimator slideAnim;

        SegmentedBar(Context c, Theme th, String[] labels, Listener listener) {
            super(c);
            this.th = th;
            int pad = Theme.dp(c, 4);
            setPadding(pad, pad, pad, pad);
            setBackground(pill(0, th.line, Math.max(1, Theme.dp(c, 1)), Theme.dp(c, 99)));

            indicator = new View(c);
            indicator.setBackground(pill(th.fg, 0, 0, Theme.dp(c, 99)));
            indicator.setAlpha(0f);
            addView(indicator, new LayoutParams(0, Theme.dp(c, 36)));

            row = new LinearLayout(c);
            row.setOrientation(LinearLayout.HORIZONTAL);
            btns = new TextView[labels.length];
            for (int i = 0; i < labels.length; i++) {
                final int idx = i;
                TextView tv = new TextView(c);
                tv.setText(labels[i].toUpperCase());
                tv.setTypeface(Theme.sansMed(c));
                tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f);
                tv.setLetterSpacing(0.13f);
                tv.setGravity(Gravity.CENTER);
                int pv = Theme.dp(c, 10);
                tv.setPadding(0, pv, 0, pv);
                tv.setTextColor(th.muted);
                tv.setOnClickListener(v -> { if (listener != null) listener.onSelect(idx); });
                btns[i] = tv;
                row.addView(tv, new LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f));
            }
            addView(row, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
        }

        void setTheme(Theme th) {
            this.th = th;
            setBackground(pill(0, th.line, Math.max(1, Theme.dp(getContext(), 1)), Theme.dp(getContext(), 99)));
            indicator.setBackground(pill(th.fg, 0, 0, Theme.dp(getContext(), 99)));
            updateColors();
        }

        private void updateColors() {
            for (int i = 0; i < btns.length; i++) {
                btns[i].setTextColor(i == selected ? th.bg : th.muted);
            }
        }

        void setSelected(int idx, boolean animate) {
            this.selected = idx;
            updateColors();
            post(() -> moveIndicator(animate));
        }

        private void moveIndicator(boolean animate) {
            if (selected < 0 || selected >= btns.length) {
                indicator.animate().alpha(0f).setDuration(180).start();
                return;
            }
            TextView target = btns[selected];
            int w = target.getWidth();
            float tx = target.getLeft();
            if (w <= 0) return;

            int h = row.getHeight();
            ViewGroup.LayoutParams lp = indicator.getLayoutParams();
            if (lp.width != w || (h > 0 && lp.height != h)) {
                lp.width = w;
                if (h > 0) lp.height = h;
                indicator.setLayoutParams(lp);
            }
            if (!animate || indicator.getAlpha() < 0.5f) {
                if (slideAnim != null) slideAnim.cancel();
                indicator.setTranslationX(tx);
                indicator.setAlpha(1f);
            } else {
                if (slideAnim != null) slideAnim.cancel();
                slideAnim = ValueAnimator.ofFloat(indicator.getTranslationX(), tx);
                slideAnim.setDuration(420);
                slideAnim.setInterpolator(Theme.OUT);
                slideAnim.addUpdateListener(a -> indicator.setTranslationX((float) a.getAnimatedValue()));
                slideAnim.start();
            }
        }
    }

    /** Native Toast stack with FLIP shift and swipe-to-dismiss (left/right/down) — zero blur. */
    static final class ToastOverlay extends LinearLayout {
        private Theme th;

        ToastOverlay(Context c, Theme th) {
            super(c);
            this.th = th;
            setOrientation(VERTICAL);
            setGravity(Gravity.CENTER_HORIZONTAL | Gravity.BOTTOM);
            setClipChildren(false);
            setClipToPadding(false);
            setElevation(Theme.dp(c, 36));
            setTranslationZ(Theme.dp(c, 36));
        }

        void setTheme(Theme th) { this.th = th; }

        void show(String title, String msg, int dotColor) {
            Context c = getContext();
            if (getChildCount() >= 3) dismissChild(getChildAt(0));

            final LinearLayout card = new LinearLayout(c);
            card.setOrientation(HORIZONTAL);
            card.setGravity(Gravity.CENTER_VERTICAL);
            int ph = Theme.dp(c, 16), pv = Theme.dp(c, 12);
            card.setPadding(ph, pv, ph, pv);
            card.setBackground(pill(th.fg, 0, 0, Theme.dp(c, 16)));
            card.setElevation(Theme.dp(c, 8));

            LinearLayout tx = new LinearLayout(c);
            tx.setOrientation(VERTICAL);
            TextView tb = new TextView(c);
            tb.setText(title);
            tb.setTypeface(Theme.sansMed(c));
            tb.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
            tb.setTextColor(th.bg);
            tx.addView(tb);

            if (msg != null && !msg.isEmpty()) {
                TextView tm = new TextView(c);
                tm.setText(msg);
                tm.setTypeface(Theme.sans(c));
                tm.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
                tm.setTextColor((th.bg & 0x00FFFFFF) | 0xA8000000);
                tx.addView(tm);
            }
            card.addView(tx, new LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f));

            LayoutParams lp = new LayoutParams(Math.min(
                    c.getResources().getDisplayMetrics().widthPixels - Theme.dp(c, 40),
                    Theme.dp(c, 340)), LayoutParams.WRAP_CONTENT);
            lp.topMargin = Theme.dp(c, 8);

            card.setAlpha(0f);
            card.setTranslationY(Theme.dp(c, 20));
            card.setScaleX(0.96f);
            card.setScaleY(0.96f);
            addView(card, lp);

            card.animate().alpha(1f).translationY(0f).scaleX(1f).scaleY(1f)
                    .setDuration(340).setInterpolator(Theme.OUT).start();

            final Runnable autoDismiss = () -> dismissChild(card);
            card.postDelayed(autoDismiss, 2300);

            // Swipe left/right/down or tap to dismiss
            card.setOnTouchListener(new OnTouchListener() {
                float sx, sy, dx, dy;
                boolean moved;
                @Override
                public boolean onTouch(View v, MotionEvent e) {
                    int a = e.getActionMasked();
                    if (a == MotionEvent.ACTION_DOWN) {
                        v.removeCallbacks(autoDismiss);
                        sx = e.getRawX();
                        sy = e.getRawY();
                        dx = dy = 0;
                        moved = false;
                        return true;
                    } else if (a == MotionEvent.ACTION_MOVE) {
                        dx = e.getRawX() - sx;
                        dy = Math.max(0f, e.getRawY() - sy);
                        if (Math.abs(dx) > Theme.dp(c, 5) || dy > Theme.dp(c, 5)) moved = true;
                        v.setTranslationX(dx);
                        v.setTranslationY(dy);
                        float fade = Math.max(0.15f, 1f - (Math.abs(dx) + dy) / Theme.dp(c, 180));
                        v.setAlpha(fade);
                        return true;
                    } else if (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL) {
                        if (!moved) {
                            dismissChild(v);
                        } else if (Math.abs(dx) > Theme.dp(c, 60) || dy > Theme.dp(c, 40)) {
                            float txOut = Math.abs(dx) > Theme.dp(c, 60) ? (dx > 0 ? Theme.dp(c, 280) : -Theme.dp(c, 280)) : dx;
                            float tyOut = dy > Theme.dp(c, 40) ? Theme.dp(c, 90) : dy;
                            v.setTag("gone");
                            v.animate().translationX(txOut).translationY(tyOut).alpha(0f)
                                    .setDuration(220).setInterpolator(Theme.OUT2)
                                    .setListener(new AnimatorListenerAdapter() {
                                        @Override public void onAnimationEnd(Animator animation) {
                                            if (v.getParent() == ToastOverlay.this) removeView(v);
                                        }
                                    }).start();
                        } else {
                            v.animate().translationX(0f).translationY(0f).alpha(1f)
                                    .setDuration(280).setInterpolator(Theme.OUT).start();
                            v.postDelayed(autoDismiss, 1600);
                        }
                        return true;
                    }
                    return false;
                }
            });
        }

        private void dismissChild(final View v) {
            if (v == null || "gone".equals(v.getTag()) || v.getParent() != this) return;
            v.setTag("gone");
            v.animate().alpha(0f).translationY(Theme.dp(getContext(), 14)).scaleX(0.96f).scaleY(0.96f)
                    .setDuration(230).setInterpolator(Theme.OUT2)
                    .setListener(new AnimatorListenerAdapter() {
                        @Override public void onAnimationEnd(Animator animation) {
                            if (v.getParent() == ToastOverlay.this) removeView(v);
                        }
                    }).start();
        }
    }
}
