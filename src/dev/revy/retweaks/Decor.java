package dev.revy.retweaks;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.view.Gravity;
import android.view.View;
import android.view.animation.LinearInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;

import java.io.InputStream;
import java.util.HashMap;
import java.util.Map;

/**
 * Classical ornaments from Projects/me/mrevi-main with:
 * - Animated glowing StippleSpark (twinkling energy field where fingertips meet, auto-paused offscreen)
 * - Backdrop watermark mode for Popup (zero vertical space consumed, pure atmospheric depth)
 * - Pulsing status indicator dot
 */
final class Decor {
    private static final Map<String, Bitmap> CACHE = new HashMap<>();

    private static final ColorMatrixColorFilter INVERT_INK = new ColorMatrixColorFilter(new float[]{
            -1.06f,  0f,     0f,    0f, 255f,
             0f,    -1.06f,  0f,    0f, 255f,
             0f,     0f,    -1.06f, 0f, 255f,
             0f,     0f,     0f,    1f,   0f
    });

    static Bitmap load(Context c, String file) {
        Bitmap b = CACHE.get(file);
        if (b != null && !b.isRecycled()) return b;
        try (InputStream is = c.getAssets().open("art/" + file)) {
            b = BitmapFactory.decodeStream(is);
            if (b != null) CACHE.put(file, b);
            return b;
        } catch (Exception e) {
            return null;
        }
    }

    static void styleArt(ImageView iv, Theme th, float lightAlpha, float darkAlpha) {
        if (iv == null) return;
        if (th.dark) {
            iv.setColorFilter(null);
            iv.setAlpha(darkAlpha);
        } else {
            iv.setColorFilter(INVERT_INK);
            iv.setAlpha(lightAlpha);
        }
    }

    /** GPU RenderThread-animated glowing status dot (~0% CPU: pre-drawn static bitmap/view + hardware alpha/scale). */
    static final class PulseDot extends FrameLayout {
        private final View halo, core;

        PulseDot(Context c, int initialColor) {
            super(c);
            setClipChildren(false);
            halo = new View(c);
            core = new View(c);
            addView(halo, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT, Gravity.CENTER));
            int coreSize = Theme.dp(c, 6.5f);
            addView(core, new LayoutParams(coreSize, coreSize, Gravity.CENTER));
            setColor(initialColor);
        }

        void setColor(int c) {
            int rgb = c & 0x00FFFFFF;
            halo.setBackground(Widgets.pill(0x55000000 | rgb, 0, 0, Theme.dp(getContext(), 99)));
            core.setBackground(Widgets.pill(0xFF000000 | rgb, 0, 0, Theme.dp(getContext(), 99)));
        }

        @Override
        protected void onAttachedToWindow() {
            super.onAttachedToWindow();
            pulseUp();
        }

        @Override
        protected void onDetachedFromWindow() {
            halo.animate().cancel();
            super.onDetachedFromWindow();
        }

        private void pulseUp() {
            if (!isAttachedToWindow()) return;
            halo.animate().scaleX(1.35f).scaleY(1.35f).alpha(0.95f).setDuration(1100)
                    .withEndAction(this::pulseDown).start();
        }

        private void pulseDown() {
            if (!isAttachedToWindow()) return;
            halo.animate().scaleX(0.65f).scaleY(0.65f).alpha(0.22f).setDuration(1100)
                    .withEndAction(this::pulseUp).start();
        }
    }

    /**
     * Creation of Adam hands meeting in center + cloud + animated glowing StippleSpark!
     * When backdropMode = true (used in Popup!), renders softly as a background watermark layer.
     */
    static final class CreationBanner extends FrameLayout {
        private final ImageView cloud, leftHand, rightHand;
        private final StippleSpark spark;
        private final boolean backdropMode;

        CreationBanner(Context c, Theme th, boolean backdropMode) {
            super(c);
            this.backdropMode = backdropMode;
            setClipChildren(false);
            setClipToPadding(false);
            setClickable(false);
            setFocusable(false);

            spark = new StippleSpark(c, th, backdropMode);
            addView(spark, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

            cloud = new ImageView(c);
            cloud.setImageBitmap(load(c, "cloud.webp"));
            cloud.setScaleType(ImageView.ScaleType.FIT_END);
            addView(cloud);

            leftHand = new ImageView(c);
            leftHand.setImageBitmap(load(c, "pointing_hand.webp"));
            leftHand.setScaleType(ImageView.ScaleType.FIT_START);
            addView(leftHand);

            rightHand = new ImageView(c);
            rightHand.setImageBitmap(load(c, "reaching_hand.webp"));
            rightHand.setScaleType(ImageView.ScaleType.FIT_END);
            addView(rightHand);

            setTheme(th);
        }

        void setTheme(Theme th) {
            spark.setTheme(th);
            if (backdropMode) {
                styleArt(cloud, th, 0.13f, 0.17f);
                styleArt(leftHand, th, 0.22f, 0.28f);
                styleArt(rightHand, th, 0.22f, 0.28f);
            } else {
                styleArt(cloud, th, 0.26f, 0.34f);
                styleArt(leftHand, th, 0.72f, 0.84f);
                styleArt(rightHand, th, 0.72f, 0.84f);
            }
        }

        @Override
        protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
            int w = MeasureSpec.getSize(widthMeasureSpec);
            int h = Math.round(w * (backdropMode ? 0.42f : 0.44f));
            int exactW = MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY);
            int exactH = MeasureSpec.makeMeasureSpec(h, MeasureSpec.EXACTLY);
            spark.measure(exactW, exactH);

            int handW = Math.round(w * 0.49f);
            int leftH = Math.round(handW * (367f / 520f));
            int rightH = Math.round(handW * (348f / 520f));
            int cloudW = Math.round(w * 0.44f);
            int cloudH = Math.round(cloudW * (157f / 420f));

            cloud.measure(MeasureSpec.makeMeasureSpec(cloudW, MeasureSpec.EXACTLY),
                    MeasureSpec.makeMeasureSpec(cloudH, MeasureSpec.EXACTLY));
            leftHand.measure(MeasureSpec.makeMeasureSpec(handW, MeasureSpec.EXACTLY),
                    MeasureSpec.makeMeasureSpec(leftH, MeasureSpec.EXACTLY));
            rightHand.measure(MeasureSpec.makeMeasureSpec(handW, MeasureSpec.EXACTLY),
                    MeasureSpec.makeMeasureSpec(rightH, MeasureSpec.EXACTLY));

            setMeasuredDimension(w, h);
        }

        @Override
        protected void onLayout(boolean changed, int l, int t, int r, int b) {
            int w = r - l, h = b - t;
            spark.layout(0, 0, w, h);

            int cw = cloud.getMeasuredWidth(), ch = cloud.getMeasuredHeight();
            cloud.layout(w - cw, 0, w, ch);

            int lw = leftHand.getMeasuredWidth(), lh = leftHand.getMeasuredHeight();
            leftHand.layout(0, 0, lw, lh);

            int rw = rightHand.getMeasuredWidth(), rh = rightHand.getMeasuredHeight();
            rightHand.layout(w - rw, Math.max(0, h - rh), w, Math.max(0, h - rh) + rh);
        }
    }

    /**
     * Animated Pointillist Stipple Spark:
     * Dots twinkle & ripple outward from the central fingertip spark at 60fps with zero GC allocations!
     */
    /**
     * Ultra-lightweight GPU RenderThread Stipple Spark (~0% CPU!):
     * Pre-renders 3 complementary pointillist star/spark layers into Bitmaps ONCE,
     * then animates their alpha & micro-scale purely on the hardware RenderThread via ViewPropertyAnimator!
     */
    static final class StippleSpark extends FrameLayout {
        private final ImageView layerA, layerB, coreGlow;
        private final boolean subtle;
        private Theme th;
        private boolean running = false;

        StippleSpark(Context c, Theme th, boolean subtle) {
            super(c);
            this.th = th;
            this.subtle = subtle;
            layerA = new ImageView(c);
            layerB = new ImageView(c);
            coreGlow = new ImageView(c);
            layerA.setScaleType(ImageView.ScaleType.FIT_XY);
            layerB.setScaleType(ImageView.ScaleType.FIT_XY);
            coreGlow.setScaleType(ImageView.ScaleType.FIT_XY);
            addView(layerA, new LayoutParams(-1, -1));
            addView(layerB, new LayoutParams(-1, -1));
            addView(coreGlow, new LayoutParams(-1, -1));
        }

        void setTheme(Theme th) {
            this.th = th;
            if (getWidth() > 0 && getHeight() > 0) rebuildBitmaps(getWidth(), getHeight());
        }

        @Override
        protected void onSizeChanged(int w, int h, int oldw, int oldh) {
            super.onSizeChanged(w, h, oldw, oldh);
            if (w > 0 && h > 0) rebuildBitmaps(w, h);
        }

        private void rebuildBitmaps(int w, int h) {
            // Render at half resolution for crisp soft dots & tiny memory (~150KB)
            int bw = Math.max(64, w / 2), bh = Math.max(32, h / 2);
            Bitmap bA = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888);
            Bitmap bB = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888);
            Bitmap bC = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888);
            Canvas cA = new Canvas(bA), cB = new Canvas(bB), cC = new Canvas(bC);
            Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);

            float step = Math.max(3f, Theme.dp(getContext(), 3.6f));
            float cx = bw * 0.50f, cy = bh * 0.54f;
            float maxR = Math.min(bw, bh) * 0.55f;
            int rgb = th.fg & 0x00FFFFFF;
            float maxA = subtle ? 140f : 225f;
            float dotR = Math.max(0.8f, Theme.dp(getContext(), 0.55f));

            int row = 0;
            for (float y = cy - maxR; y <= cy + maxR; y += step, row++) {
                int col = 0;
                for (float x = cx - maxR * 1.45f; x <= cx + maxR * 1.45f; x += step, col++) {
                    float dx = (x - cx) / 1.35f, dy = y - cy;
                    float dist = (float) Math.sqrt(dx * dx + dy * dy);
                    if (dist < maxR) {
                        float fall = 1f - (dist / maxR);
                        int alpha = Math.round(maxA * fall * fall);
                        if (alpha > 5) {
                            p.setColor((alpha << 24) | rgb);
                            float r = dotR * (0.85f + 0.55f * fall);
                            int bucket = (row * 13 + col * 29) % 3;
                            if (dist < maxR * 0.34f && bucket == 0) {
                                cC.drawCircle(x, y, r * 1.15f, p);
                            } else if ((bucket & 1) == 0) {
                                cA.drawCircle(x, y, r, p);
                            } else {
                                cB.drawCircle(x, y, r, p);
                            }
                        }
                    }
                }
            }
            layerA.setImageBitmap(bA);
            layerB.setImageBitmap(bB);
            coreGlow.setImageBitmap(bC);
        }

        @Override
        protected void onAttachedToWindow() {
            super.onAttachedToWindow();
            startRenderThreadTwinkle();
        }

        @Override
        protected void onDetachedFromWindow() {
            stopTwinkle();
            super.onDetachedFromWindow();
        }

        @Override
        protected void onWindowVisibilityChanged(int visibility) {
            super.onWindowVisibilityChanged(visibility);
            if (visibility == VISIBLE) startRenderThreadTwinkle(); else stopTwinkle();
        }

        private void startRenderThreadTwinkle() {
            if (running) return;
            running = true;
            layerB.setAlpha(0.2f);
            coreGlow.setAlpha(0.35f);
            cycleA(true);
            cycleB(false);
            cycleCore(true);
        }

        private void stopTwinkle() {
            running = false;
            layerA.animate().cancel();
            layerB.animate().cancel();
            coreGlow.animate().cancel();
        }

        private void cycleA(final boolean dim) {
            if (!running) return;
            layerA.animate().alpha(dim ? 0.22f : 1f).setDuration(1450)
                    .withEndAction(() -> cycleA(!dim)).start();
        }

        private void cycleB(final boolean dim) {
            if (!running) return;
            layerB.animate().alpha(dim ? 0.20f : 1f).setDuration(1750)
                    .withEndAction(() -> cycleB(!dim)).start();
        }

        private void cycleCore(final boolean up) {
            if (!running) return;
            coreGlow.animate().alpha(up ? 1f : 0.28f).scaleX(up ? 1.05f : 0.96f).scaleY(up ? 1.05f : 0.96f)
                    .setDuration(1150).withEndAction(() -> cycleCore(!up)).start();
        }
    }

    static final class RomanNiche extends FrameLayout {
        private final Paint bgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint strokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint dotPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path clipPath = new Path();
        private final RectF rect = new RectF();
        private final ImageView bust;
        private Theme th;

        RomanNiche(Context c, Theme th) {
            super(c);
            this.th = th;
            setWillNotDraw(false);
            strokePaint.setStyle(Paint.Style.STROKE);
            strokePaint.setStrokeWidth(Math.max(1f, c.getResources().getDisplayMetrics().density));

            bust = new ImageView(c);
            bust.setImageBitmap(load(c, "laurel_bust.webp"));
            bust.setScaleType(ImageView.ScaleType.FIT_CENTER);
            LayoutParams lp = new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
            int pad = Theme.dp(c, 8);
            lp.setMargins(pad, Theme.dp(c, 12), pad, Theme.dp(c, 3));
            addView(bust, lp);
            setTheme(th);
        }

        void setTheme(Theme th) {
            this.th = th;
            styleArt(bust, th, 0.78f, 0.88f);
            invalidate();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            float w = getWidth(), h = getHeight();
            if (w <= 0 || h <= 0) return;
            float ins = Theme.dp(getContext(), 4f);
            rect.set(ins, ins, w - ins, h - ins);
            float archR = rect.width() * 0.5f;
            float[] radii = {archR, archR, archR, archR, Theme.dp(getContext(), 4), Theme.dp(getContext(), 4), Theme.dp(getContext(), 4), Theme.dp(getContext(), 4)};

            clipPath.reset();
            clipPath.addRoundRect(rect, radii, Path.Direction.CW);

            bgPaint.setShader(new LinearGradient(0, rect.top + rect.height() * 0.4f, 0, rect.bottom,
                    0x00000000, th.soft, Shader.TileMode.CLAMP));
            canvas.drawPath(clipPath, bgPaint);

            int save = canvas.save();
            canvas.clipPath(clipPath);
            float step = Theme.dp(getContext(), 7f);
            float dotR = Math.max(0.9f, Theme.dp(getContext(), 0.75f));
            dotPaint.setColor((th.muted & 0x00FFFFFF) | 0x44000000);
            for (float y = rect.top + step; y < rect.bottom; y += step) {
                for (float x = rect.left + step; x < rect.right; x += step) {
                    canvas.drawCircle(x, y, dotR, dotPaint);
                }
            }
            canvas.restoreToCount(save);

            strokePaint.setColor(th.line2);
            canvas.drawPath(clipPath, strokePaint);

            RectF outer = new RectF(1f, 1f, w - 1f, h - 1f);
            float oR = outer.width() * 0.5f;
            Path outerPath = new Path();
            outerPath.addRoundRect(outer, new float[]{oR, oR, oR, oR, Theme.dp(getContext(), 6), Theme.dp(getContext(), 6), Theme.dp(getContext(), 6), Theme.dp(getContext(), 6)}, Path.Direction.CW);
            strokePaint.setColor(th.line);
            canvas.drawPath(outerPath, strokePaint);
        }
    }

    static final class LaurelDivider extends FrameLayout {
        private final View leftLine, rightLine;
        private final View centerDot;
        private final ImageView leftLaurel, rightLaurel;

        LaurelDivider(Context c, Theme th) {
            super(c);
            LinearLayout row = new LinearLayout(c);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);

            leftLine = new View(c);
            row.addView(leftLine, new LinearLayout.LayoutParams(0, Math.max(1, Theme.dp(c, 1)), 1f));

            LinearLayout center = new LinearLayout(c);
            center.setOrientation(LinearLayout.HORIZONTAL);
            center.setGravity(Gravity.CENTER_VERTICAL);
            center.setPadding(Theme.dp(c, 12), 0, Theme.dp(c, 12), 0);

            Bitmap lb = load(c, "laurel_branch.webp");
            int lw = Theme.dp(c, 46), lh = Theme.dp(c, 31);

            leftLaurel = new ImageView(c);
            leftLaurel.setImageBitmap(lb);
            leftLaurel.setScaleType(ImageView.ScaleType.FIT_CENTER);
            leftLaurel.setScaleX(-1f);
            center.addView(leftLaurel, new LinearLayout.LayoutParams(lw, lh));

            centerDot = new View(c);
            LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(Theme.dp(c, 4.5f), Theme.dp(c, 4.5f));
            dlp.leftMargin = Theme.dp(c, 8);
            dlp.rightMargin = Theme.dp(c, 8);
            center.addView(centerDot, dlp);

            rightLaurel = new ImageView(c);
            rightLaurel.setImageBitmap(lb);
            rightLaurel.setScaleType(ImageView.ScaleType.FIT_CENTER);
            center.addView(rightLaurel, new LinearLayout.LayoutParams(lw, lh));

            row.addView(center, new LinearLayout.LayoutParams(-2, -2));

            rightLine = new View(c);
            row.addView(rightLine, new LinearLayout.LayoutParams(0, Math.max(1, Theme.dp(c, 1)), 1f));

            addView(row, new LayoutParams(-1, -2));
            setTheme(th);
        }

        void setTheme(Theme th) {
            leftLine.setBackgroundColor(th.line);
            rightLine.setBackgroundColor(th.line);
            centerDot.setBackground(Widgets.pill(th.muted, 0, 0, Theme.dp(getContext(), 99)));
            styleArt(leftLaurel, th, 0.72f, 0.84f);
            styleArt(rightLaurel, th, 0.72f, 0.84f);
        }
    }

    static final class MeanderView extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private Theme th;

        MeanderView(Context c, Theme th) {
            super(c);
            this.th = th;
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeCap(Paint.Cap.SQUARE);
            paint.setStrokeWidth(Math.max(1f, c.getResources().getDisplayMetrics().density));
        }

        void setTheme(Theme th) {
            this.th = th;
            invalidate();
        }

        @Override
        protected void onMeasure(int wSpec, int hSpec) {
            int w = MeasureSpec.getMode(wSpec) == MeasureSpec.EXACTLY ? MeasureSpec.getSize(wSpec) : Theme.dp(getContext(), 44);
            setMeasuredDimension(w, Theme.dp(getContext(), 9));
        }

        @Override
        protected void onDraw(Canvas canvas) {
            float unit = Theme.dp(getContext(), 12f);
            float h = getHeight() - paint.getStrokeWidth();
            float y0 = paint.getStrokeWidth() * 0.5f;
            paint.setColor((th.muted & 0x00FFFFFF) | 0x99000000);
            canvas.drawLine(0, y0 + h, getWidth(), y0 + h, paint);
            for (float x = 0; x + unit <= getWidth(); x += unit) {
                Path p = new Path();
                p.moveTo(x, y0 + h);
                p.lineTo(x, y0);
                p.lineTo(x + unit * 0.78f, y0);
                p.lineTo(x + unit * 0.78f, y0 + h * 0.62f);
                p.lineTo(x + unit * 0.28f, y0 + h * 0.62f);
                p.lineTo(x + unit * 0.28f, y0 + h * 0.32f);
                p.lineTo(x + unit * 0.54f, y0 + h * 0.32f);
                canvas.drawPath(p, paint);
            }
        }
    }
}
