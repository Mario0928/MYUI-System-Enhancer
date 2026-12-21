package com.mario.myuienhance.island;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.View;

public class RingProgressView extends View {
    private final Paint trackPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint arcPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF oval = new RectF();
    private int percent = 100;
    private int accentColor = 0xFF34D399;

    public RingProgressView(Context context) {
        super(context);
        float d = context.getResources().getDisplayMetrics().density;
        trackPaint.setStyle(Paint.Style.STROKE);
        trackPaint.setStrokeWidth(3.2f * d);
        trackPaint.setColor(0x33FFFFFF);

        arcPaint.setStyle(Paint.Style.STROKE);
        arcPaint.setStrokeWidth(3.2f * d);
        arcPaint.setStrokeCap(Paint.Cap.ROUND);
        arcPaint.setColor(accentColor);

        textPaint.setColor(0xFFFFFFFF);
        textPaint.setTextAlign(Paint.Align.CENTER);
        textPaint.setFakeBoldText(true);
        textPaint.setTextSize(11f * d);
    }

    public void setProgress(int pct, int color) {
        this.percent = Math.max(0, Math.min(100, pct));
        this.accentColor = color;
        arcPaint.setColor(color);
        invalidate();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float pad = arcPaint.getStrokeWidth() * 0.6f + 1f;
        oval.set(pad, pad, getWidth() - pad, getHeight() - pad);
        canvas.drawOval(oval, trackPaint);
        canvas.drawArc(oval, -90f, 360f * (percent / 100f), false, arcPaint);
        Paint.FontMetrics fm = textPaint.getFontMetrics();
        float cy = getHeight() * 0.5f - (fm.ascent + fm.descent) * 0.5f;
        canvas.drawText(String.valueOf(percent), getWidth() * 0.5f, cy, textPaint);
    }
}
