package com.mario.myuienhance.island;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.os.SystemClock;
import android.view.View;

public class EqualizerView extends View {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF barRect = new RectF();
    private boolean playing = false;
    private int barColor = 0xFF34D399;
    private float amplitude = 0f;
    private long lastFrameMs = 0L;
    private final float[] phases = new float[] { 0.0f, 1.3f, 2.6f, 0.7f };
    private final float[] speeds = new float[] { 6.2f, 8.1f, 7.0f, 5.4f };

    public EqualizerView(Context context) {
        super(context);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(barColor);
    }

    public void setPlaying(boolean isPlaying) {
        if (this.playing != isPlaying) {
            this.playing = isPlaying;
            lastFrameMs = SystemClock.uptimeMillis();
            postInvalidateOnAnimation();
        }
    }

    public void setBarColor(int color) {
        this.barColor = color;
        paint.setColor(color);
        invalidate();
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        if (playing) {
            lastFrameMs = SystemClock.uptimeMillis();
            postInvalidateOnAnimation();
        }
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        int w = getWidth();
        int h = getHeight();
        if (w <= 0 || h <= 0) return;

        long now = SystemClock.uptimeMillis();
        float dt = lastFrameMs == 0 ? 0.016f : Math.min(0.05f, (now - lastFrameMs) / 1000f);
        lastFrameMs = now;

        float targetAmp = playing ? 1f : 0f;
        amplitude += (targetAmp - amplitude) * Math.min(1f, dt * 10f);

        int count = 4;
        float gap = w * 0.11f;
        float barW = (w - gap * (count - 1)) / count;
        float minH = Math.max(barW, h * 0.20f);
        float maxH = h * 0.94f;
        float t = now / 1000f;

        for (int i = 0; i < count; i++) {
            float wave = (float) (0.5 + 0.5 * Math.sin(t * speeds[i] + phases[i]));
            float wave2 = (float) (0.5 + 0.5 * Math.cos(t * (speeds[i] * 0.65f) - phases[i]));
            float combined = (wave * 0.65f + wave2 * 0.35f);
            float bh = minH + (maxH - minH) * combined * amplitude;
            float left = i * (barW + gap);
            float top = (h - bh) * 0.5f;
            float r = barW * 0.5f;
            barRect.set(left, top, left + barW, top + bh);
            paint.setColor(barColor);
            paint.setAlpha(playing ? 255 : 140);
            canvas.drawRoundRect(barRect, r, r, paint);
        }

        if (playing || amplitude > 0.02f) {
            postInvalidateOnAnimation();
        }
    }
}
