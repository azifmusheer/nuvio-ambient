package com.nuvio.trailersaver;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.os.SystemClock;
import android.util.AttributeSet;
import android.view.View;

/**
 * Lightweight, crisp Canvas-drawn animated mini weather icon for the TV HUD.
 * Runs at ~30fps while visible and attached, with zero bitmap allocations per frame.
 */
public class WeatherIconView extends View {
    public static final int TYPE_CLEAR_DAY = 0;
    public static final int TYPE_CLEAR_NIGHT = 1;
    public static final int TYPE_PARTLY_CLOUDY = 2;
    public static final int TYPE_CLOUDY = 3;
    public static final int TYPE_RAIN = 4;
    public static final int TYPE_STORM = 5;
    public static final int TYPE_FOG = 6;
    public static final int TYPE_SNOW = 7;

    private static final long FRAME_INTERVAL_MS = 33L; // ~30fps smooth & light on Mi Box 4

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path boltPath = new Path();
    private final Path moonPath = new Path();
    private final RectF ovalRect = new RectF();

    private int weatherType = TYPE_PARTLY_CLOUDY;
    private boolean animating = false;
    private long startMs = SystemClock.uptimeMillis();

    private final Runnable tickRunnable = new Runnable() {
        @Override
        public void run() {
            if (!animating || getVisibility() != VISIBLE) return;
            invalidate();
            postDelayed(this, FRAME_INTERVAL_MS);
        }
    };

    public WeatherIconView(Context context) {
        super(context);
    }

    public WeatherIconView(Context context, AttributeSet attrs) {
        super(context, attrs);
    }

    public WeatherIconView(Context context, AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
    }

    public void setWmoWeather(int wmoCode, boolean isDay) {
        int nextType;
        if (wmoCode == 0) {
            nextType = isDay ? TYPE_CLEAR_DAY : TYPE_CLEAR_NIGHT;
        } else if (wmoCode == 1 || wmoCode == 2) {
            nextType = TYPE_PARTLY_CLOUDY;
        } else if (wmoCode == 3) {
            nextType = TYPE_CLOUDY;
        } else if (wmoCode == 45 || wmoCode == 48) {
            nextType = TYPE_FOG;
        } else if ((wmoCode >= 51 && wmoCode <= 67) || (wmoCode >= 80 && wmoCode <= 82)) {
            nextType = TYPE_RAIN;
        } else if ((wmoCode >= 71 && wmoCode <= 77) || wmoCode == 85 || wmoCode == 86) {
            nextType = TYPE_SNOW;
        } else if (wmoCode >= 95 && wmoCode <= 99) {
            nextType = TYPE_STORM;
        } else {
            nextType = isDay ? TYPE_CLEAR_DAY : TYPE_CLEAR_NIGHT;
        }
        if (this.weatherType != nextType) {
            this.weatherType = nextType;
            invalidate();
        }
        startAnimationIfReady();
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        startAnimationIfReady();
    }

    @Override
    protected void onDetachedFromWindow() {
        stopAnimation();
        super.onDetachedFromWindow();
    }

    @Override
    protected void onVisibilityChanged(View changedView, int visibility) {
        super.onVisibilityChanged(changedView, visibility);
        if (visibility == VISIBLE) {
            startAnimationIfReady();
        } else {
            stopAnimation();
        }
    }

    private void startAnimationIfReady() {
        if (!animating && isAttachedToWindow() && getVisibility() == VISIBLE) {
            animating = true;
            removeCallbacks(tickRunnable);
            postDelayed(tickRunnable, FRAME_INTERVAL_MS);
        }
    }

    private void stopAnimation() {
        animating = false;
        removeCallbacks(tickRunnable);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        int w = getWidth();
        int h = getHeight();
        if (w <= 0 || h <= 0) return;

        float scale = Math.min(w, h) / 36f;
        float t = (SystemClock.uptimeMillis() - startMs) / 1000f;

        canvas.save();
        canvas.translate((w - 36f * scale) * 0.5f, (h - 36f * scale) * 0.5f);
        canvas.scale(scale, scale);

        switch (weatherType) {
            case TYPE_CLEAR_DAY:
                drawClearDay(canvas, t);
                break;
            case TYPE_CLEAR_NIGHT:
                drawClearNight(canvas, t);
                break;
            case TYPE_PARTLY_CLOUDY:
                drawPartlyCloudy(canvas, t);
                break;
            case TYPE_CLOUDY:
                drawCloudy(canvas, t);
                break;
            case TYPE_RAIN:
                drawRain(canvas, t);
                break;
            case TYPE_STORM:
                drawStorm(canvas, t);
                break;
            case TYPE_FOG:
                drawFog(canvas, t);
                break;
            case TYPE_SNOW:
                drawSnow(canvas, t);
                break;
            default:
                drawPartlyCloudy(canvas, t);
                break;
        }
        canvas.restore();
    }

    private void drawSun(Canvas canvas, float cx, float cy, float coreR, float rayInner, float rayOuter, float angleDeg, float pulseScale) {
        canvas.save();
        canvas.rotate(angleDeg, cx, cy);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeWidth(2.1f);
        paint.setColor(0xFFFBBF24);
        for (int i = 0; i < 8; i++) {
            double rad = Math.toRadians(i * 45.0);
            float x1 = cx + (float) Math.cos(rad) * rayInner;
            float y1 = cy + (float) Math.sin(rad) * rayInner;
            float x2 = cx + (float) Math.cos(rad) * rayOuter;
            float y2 = cy + (float) Math.sin(rad) * rayOuter;
            canvas.drawLine(x1, y1, x2, y2, paint);
        }
        canvas.restore();

        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0xFFFDE047);
        canvas.drawCircle(cx, cy, coreR * pulseScale, paint);
    }

    private void drawClearDay(Canvas canvas, float t) {
        float angle = (t * 24f) % 360f;
        float pulse = 1f + 0.06f * (float) Math.sin(t * 1.9f);
        drawSun(canvas, 18f, 18f, 6.8f, 10.6f, 14.2f, angle, pulse);
    }

    private void drawClearNight(Canvas canvas, float t) {
        // Soft crescent moon drawn via two overlapping circles in path
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0xFFE0E7FF);
        canvas.save();
        float tilt = 3f * (float) Math.sin(t * 0.9f);
        canvas.rotate(tilt, 17f, 18f);

        moonPath.reset();
        moonPath.addCircle(17f, 18.5f, 8.6f, Path.Direction.CW);
        Path cut = new Path();
        cut.addCircle(21.2f, 14.8f, 7.6f, Path.Direction.CW);
        moonPath.op(cut, Path.Op.DIFFERENCE);
        canvas.drawPath(moonPath, paint);
        canvas.restore();

        // Twinkling stars
        float s1 = 0.45f + 0.55f * (0.5f + 0.5f * (float) Math.sin(t * 2.6f));
        paint.setColor(((int) (s1 * 255) << 24) | 0x00FDE68A);
        canvas.drawCircle(26f, 10.5f, 1.3f + 0.5f * s1, paint);

        float s2 = 0.45f + 0.55f * (0.5f + 0.5f * (float) Math.sin(t * 2.6f + 2.1f));
        paint.setColor(((int) (s2 * 255) << 24) | 0x00FDE68A);
        canvas.drawCircle(29.2f, 17f, 1.0f + 0.4f * s2, paint);
    }

    private void drawCloudShape(Canvas canvas, float cx, float bottomY, float scale, int color) {
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(color);
        canvas.save();
        canvas.translate(cx, bottomY);
        canvas.scale(scale, scale);

        // Clean pill base + three fluffy puffs
        ovalRect.set(-10.5f, -7.2f, 10.5f, 0f);
        canvas.drawRoundRect(ovalRect, 3.6f, 3.6f, paint);
        canvas.drawCircle(-5.5f, -5.2f, 4.6f, paint);
        canvas.drawCircle(0.8f, -7.8f, 5.8f, paint);
        canvas.drawCircle(6.8f, -4.6f, 4.2f, paint);
        canvas.restore();
    }

    private void drawPartlyCloudy(Canvas canvas, float t) {
        float angle = (t * 20f) % 360f;
        drawSun(canvas, 13f, 13.5f, 5.0f, 7.6f, 10.2f, angle, 1f);
        float drift = 1.6f * (float) Math.sin(t * 1.4f);
        drawCloudShape(canvas, 20.5f + drift, 27.5f, 0.96f, 0xFFE2E8F0);
    }

    private void drawCloudy(Canvas canvas, float t) {
        float driftBack = -1.6f * (float) Math.sin(t * 1.15f);
        float driftFront = 1.8f * (float) Math.sin(t * 1.45f);
        drawCloudShape(canvas, 19.5f + driftBack, 21.5f, 0.82f, 0xB894A3B8);
        drawCloudShape(canvas, 17f + driftFront, 28f, 1.04f, 0xFFE2E8F0);
    }

    private void drawRain(Canvas canvas, float t) {
        float drift = 1.2f * (float) Math.sin(t * 1.3f);
        drawCloudShape(canvas, 18f + drift, 22.5f, 0.98f, 0xFFE2E8F0);

        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeWidth(2.0f);

        float[] xs = { 12.5f, 18.5f, 24.5f };
        float[] phases = { 0f, 0.34f, 0.68f };
        for (int i = 0; i < 3; i++) {
            float p = (t * 0.95f + phases[i]) % 1f;
            float alpha = p < 0.2f ? (p / 0.2f) : (p > 0.8f ? (1f - p) / 0.2f : 1f);
            paint.setColor(((int) (alpha * 240) << 24) | 0x0038BDF8);
            float y = 23.2f + p * 7.8f;
            float x = xs[i] - p * 2.2f;
            canvas.drawLine(x, y, x - 1.3f, y + 3.6f, paint);
        }
    }

    private void drawStorm(Canvas canvas, float t) {
        float drift = 1.1f * (float) Math.sin(t * 1.4f);
        drawCloudShape(canvas, 18f + drift, 21.5f, 0.98f, 0xFF94A3B8);

        // Flanking rain drops
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeWidth(1.8f);
        float[] xs = { 11.5f, 25f };
        float[] phases = { 0.1f, 0.6f };
        for (int i = 0; i < 2; i++) {
            float p = (t * 1.05f + phases[i]) % 1f;
            float alpha = p < 0.2f ? (p / 0.2f) : (p > 0.8f ? (1f - p) / 0.2f : 1f);
            paint.setColor(((int) (alpha * 220) << 24) | 0x0038BDF8);
            float y = 22.8f + p * 7.2f;
            float x = xs[i] - p * 1.8f;
            canvas.drawLine(x, y, x - 1.1f, y + 3.2f, paint);
        }

        // Periodic double-flash lightning bolt
        float cycle = t % 2.8f;
        float boltAlpha = 0.18f;
        if ((cycle > 1.75f && cycle < 1.92f) || (cycle > 2.02f && cycle < 2.22f)) {
            boltAlpha = 1.0f;
        }
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(((int) (boltAlpha * 255) << 24) | 0x00FDE047);
        boltPath.reset();
        boltPath.moveTo(19.6f, 19.5f);
        boltPath.lineTo(15.2f, 26.5f);
        boltPath.lineTo(18.4f, 26.5f);
        boltPath.lineTo(16.4f, 33.2f);
        boltPath.lineTo(22.4f, 24.8f);
        boltPath.lineTo(19.0f, 24.8f);
        boltPath.close();
        canvas.drawPath(boltPath, paint);
    }

    private void drawFog(Canvas canvas, float t) {
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeWidth(2.6f);

        float[] ys = { 12f, 18f, 24f };
        float[] xStarts = { 6f, 9f, 6.5f };
        float[] xEnds = { 27f, 30f, 25.5f };
        for (int i = 0; i < 3; i++) {
            float wave = (float) Math.sin(t * 1.7f + i * 1.4f);
            float dx = wave * 2.2f;
            int alpha = (int) ((0.6f + 0.35f * (0.5f + 0.5f * wave)) * 255);
            paint.setColor((alpha << 24) | 0x00CBD5E1);
            canvas.drawLine(xStarts[i] + dx, ys[i], xEnds[i] + dx, ys[i], paint);
        }
    }

    private void drawSnow(Canvas canvas, float t) {
        float drift = 1.1f * (float) Math.sin(t * 1.2f);
        drawCloudShape(canvas, 18f + drift, 22f, 0.98f, 0xFFE2E8F0);

        paint.setStyle(Paint.Style.FILL);
        float[] xs = { 12.5f, 18.5f, 24.5f };
        float[] phases = { 0f, 0.36f, 0.71f };
        for (int i = 0; i < 3; i++) {
            float p = (t * 0.48f + phases[i]) % 1f;
            float alpha = p < 0.2f ? (p / 0.2f) : (p > 0.8f ? (1f - p) / 0.2f : 1f);
            paint.setColor(((int) (alpha * 250) << 24) | 0x00BAE6FD);
            float y = 23.5f + p * 8.5f;
            float x = xs[i] + 1.6f * (float) Math.sin(p * 6.28f);
            canvas.drawCircle(x, y, 1.6f, paint);
        }
    }
}
