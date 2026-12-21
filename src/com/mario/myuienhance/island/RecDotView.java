package com.mario.myuienhance.island;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.os.SystemClock;
import android.view.View;

/**
 * Pulsing red recording dot indicator for Audio Recorder island.
 */
public class RecDotView extends View {
    private final Paint haloPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint corePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private boolean active = true;

    public RecDotView(Context context) {
        super(context);
        haloPaint.setStyle(Paint.Style.FILL);
        corePaint.setStyle(Paint.Style.FILL);
    }

    public void setActive(boolean isActive) {
        if (this.active != isActive) {
            this.active = isActive;
            postInvalidateOnAnimation();
        }
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        if (active) postInvalidateOnAnimation();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float cx = getWidth() * 0.5f;
        float cy = getHeight() * 0.5f;
        float r = Math.min(cx, cy);
        if (r <= 0) return;

        if (active) {
            float t = (SystemClock.uptimeMillis() % 1400L) / 1400f;
            float pulse = (float) (0.5 + 0.5 * Math.sin(t * Math.PI * 2.0));
            haloPaint.setColor(0xFFEF4444);
            haloPaint.setAlpha((int) (40 + 85 * (1f - pulse)));
            canvas.drawCircle(cx, cy, r * (0.58f + 0.36f * pulse), haloPaint);

            corePaint.setColor(0xFFEF4444);
            canvas.drawCircle(cx, cy, r * 0.44f, corePaint);
            postInvalidateOnAnimation();
        } else {
            haloPaint.setColor(0xFFF59E0B);
            haloPaint.setAlpha(55);
            canvas.drawCircle(cx, cy, r * 0.72f, haloPaint);

            corePaint.setColor(0xFFF59E0B);
            canvas.drawCircle(cx, cy, r * 0.42f, corePaint);
        }
    }
}
