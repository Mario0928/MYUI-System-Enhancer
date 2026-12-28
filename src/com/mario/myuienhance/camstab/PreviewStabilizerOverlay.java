package com.mario.myuienhance.camstab;

import android.app.Activity;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.Choreographer;
import android.view.Gravity;
import android.view.SurfaceView;
import android.view.TextureView;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.widget.FrameLayout;
import android.widget.TextView;

import java.lang.ref.WeakReference;
import java.util.Locale;

/**
 * 120Hz 实时陀螺仪取景防抖视图驱动 + 轻量稳手 HUD 胶囊
 * 兼容 TextureView（平移 + 微横滚）与 SurfaceView/GLSurfaceView（平移 + 裁切余量）
 */
public final class PreviewStabilizerOverlay implements Choreographer.FrameCallback {
    private static final String HUD_TAG = "myui_camstab_hud_pill_v1";

    private static volatile PreviewStabilizerOverlay sInstance;

    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final float[] compBuf = new float[3];

    private WeakReference<View> targetViewRef = new WeakReference<View>(null);
    private WeakReference<Activity> activityRef = new WeakReference<Activity>(null);
    private WeakReference<TextView> hudPillRef = new WeakReference<TextView>(null);

    private volatile boolean active = false;
    private volatile StabConfig config = new StabConfig();
    private long lastHudUpdateMs = 0L;
    private long flashShutterUntilMs = 0L;
    private String flashShutterText = "";

    private PreviewStabilizerOverlay() {}

    public static PreviewStabilizerOverlay get() {
        if (sInstance == null) {
            synchronized (PreviewStabilizerOverlay.class) {
                if (sInstance == null) {
                    sInstance = new PreviewStabilizerOverlay();
                }
            }
        }
        return sInstance;
    }

    public void updateConfig(StabConfig cfg) {
        if (cfg != null) this.config = cfg;
        if (!this.config.enabled || !this.config.previewGyroEnabled) {
            mainHandler.post(new Runnable() {
                @Override public void run() { resetTargetTransform(); }
            });
        }
        if (!this.config.enabled || !this.config.showHudIndicator) {
            mainHandler.post(new Runnable() {
                @Override public void run() { removeHudPill(); }
            });
        }
    }

    public void setCurrentActivity(Activity act) {
        if (act != null) {
            activityRef = new WeakReference<Activity>(act);
        }
    }

    public void attachPreviewView(final View v) {
        if (v == null) return;
        mainHandler.post(new Runnable() {
            @Override
            public void run() {
                View prev = targetViewRef.get();
                if (prev != null && prev != v) {
                    resetViewTransform(prev);
                }
                targetViewRef = new WeakReference<View>(v);
                ensureParentClips(v);
                if (active) {
                    scheduleFrame();
                    if (config.enabled && config.showHudIndicator) {
                        ensureHudPill();
                    }
                }
            }
        });
    }

    public void start(final StabConfig cfg) {
        if (cfg != null) this.config = cfg;
        active = true;
        mainHandler.post(new Runnable() {
            @Override
            public void run() {
                if (targetViewRef.get() == null) {
                    findPreviewViewInActivity();
                }
                if (config.enabled && config.showHudIndicator) {
                    ensureHudPill();
                }
                scheduleFrame();
            }
        });
    }

    public void stop() {
        active = false;
        mainHandler.post(new Runnable() {
            @Override
            public void run() {
                try {
                    Choreographer.getInstance().removeFrameCallback(PreviewStabilizerOverlay.this);
                } catch (Throwable ignored) {}
                resetTargetTransform();
                removeHudPill();
            }
        });
    }

    public boolean isViewAttached() {
        View v = targetViewRef.get();
        return active && v != null && v.isAttachedToWindow() && v.getWidth() > 0;
    }

    public void flashShutterCapture(final long waitedMs, final float peakDps, final float releaseDps) {
        flashShutterUntilMs = SystemClock.uptimeMillis() + 1400L;
        if (waitedMs > 0) {
            flashShutterText = String.format(Locale.US, "✓ 稳手抓拍 · 避抖 %dms (%.0f→%.0f°/s)", waitedMs, peakDps, releaseDps);
        } else {
            flashShutterText = String.format(Locale.US, "✓ 稳态直拍 (%.0f°/s)", releaseDps);
        }
    }

    private void scheduleFrame() {
        if (!active) return;
        try {
            Choreographer.getInstance().removeFrameCallback(this);
            Choreographer.getInstance().postFrameCallback(this);
        } catch (Throwable ignored) {}
    }

    @Override
    public void doFrame(long frameTimeNanos) {
        if (!active) return;

        StabConfig c = this.config;
        GyroStabilizerEngine gyro = GyroStabilizerEngine.get();
        View target = targetViewRef.get();

        if (target == null || !target.isAttachedToWindow() || target.getVisibility() != View.VISIBLE) {
            target = findPreviewViewInActivity();
        }

        if (target != null && target.getWidth() > 0 && target.getHeight() > 0) {
            if (c.enabled && c.previewGyroEnabled && gyro.isRunning()) {
                ensureParentClips(target);
                float scale = 1.0f + (c.previewOverscanPct / 100f);
                gyro.computePreviewCompensation(
                        target.getWidth(), target.getHeight(),
                        c.previewStrengthPct, c.previewOverscanPct, compBuf);
                target.setScaleX(scale);
                target.setScaleY(scale);
                target.setTranslationX(compBuf[0]);
                target.setTranslationY(compBuf[1]);
                if (target instanceof TextureView) {
                    target.setRotation(compBuf[2]);
                } else {
                    target.setRotation(0f);
                }
            } else {
                resetViewTransform(target);
            }
        }

        long now = SystemClock.uptimeMillis();
        if (c.enabled && c.showHudIndicator && (now - lastHudUpdateMs >= 80L)) {
            lastHudUpdateMs = now;
            updateHudPill(c, gyro, now);
        }

        scheduleFrame();
    }

    private View findPreviewViewInActivity() {
        Activity act = activityRef.get();
        if (act == null || act.isFinishing() || act.isDestroyed()) return null;
        try {
            View decor = act.getWindow() != null ? act.getWindow().getDecorView() : null;
            if (decor == null) return null;
            View best = findLargestCameraView(decor, null);
            if (best != null) {
                targetViewRef = new WeakReference<View>(best);
                ensureParentClips(best);
            }
            return best;
        } catch (Throwable ignored) {
            return null;
        }
    }

    private View findLargestCameraView(View v, View currentBest) {
        if (v == null || v.getVisibility() != View.VISIBLE) return currentBest;
        if (v instanceof TextureView || v instanceof SurfaceView) {
            int area = v.getWidth() * v.getHeight();
            int bestArea = currentBest == null ? 0 : (currentBest.getWidth() * currentBest.getHeight());
            if (v.getWidth() >= 240 && v.getHeight() >= 240 && area > bestArea) {
                currentBest = v;
            }
        }
        if (v instanceof ViewGroup) {
            ViewGroup vg = (ViewGroup) v;
            int n = vg.getChildCount();
            for (int i = 0; i < n; i++) {
                currentBest = findLargestCameraView(vg.getChildAt(i), currentBest);
            }
        }
        return currentBest;
    }

    private void ensureParentClips(View v) {
        try {
            ViewParent p = v.getParent();
            if (p instanceof ViewGroup) {
                ((ViewGroup) p).setClipChildren(true);
                ((ViewGroup) p).setClipToPadding(false);
            }
        } catch (Throwable ignored) {}
    }

    private void resetTargetTransform() {
        resetViewTransform(targetViewRef.get());
    }

    private void resetViewTransform(View v) {
        if (v == null) return;
        try {
            v.setScaleX(1f);
            v.setScaleY(1f);
            v.setTranslationX(0f);
            v.setTranslationY(0f);
            v.setRotation(0f);
        } catch (Throwable ignored) {}
    }

    private void ensureHudPill() {
        Activity act = activityRef.get();
        if (act == null || act.isFinishing() || act.isDestroyed()) return;
        try {
            View decor = act.getWindow() != null ? act.getWindow().getDecorView() : null;
            if (!(decor instanceof ViewGroup)) return;
            ViewGroup root = (ViewGroup) decor;
            View existing = root.findViewWithTag(HUD_TAG);
            if (existing instanceof TextView) {
                hudPillRef = new WeakReference<TextView>((TextView) existing);
                return;
            }
            float d = act.getResources().getDisplayMetrics().density;
            TextView tv = new TextView(act);
            tv.setTag(HUD_TAG);
            tv.setText("● 防抖就绪");
            tv.setTextSize(11f);
            tv.setTextColor(0xFFFFFFFF);
            tv.setTypeface(Typeface.DEFAULT_BOLD);
            tv.setPadding((int) (10 * d), (int) (4 * d), (int) (10 * d), (int) (4 * d));
            tv.setClickable(false);
            tv.setFocusable(false);
            GradientDrawable bg = new GradientDrawable();
            bg.setCornerRadius(14 * d);
            bg.setColor(0xAA0F172A);
            bg.setStroke((int) Math.max(1, d), 0x6638BDF8);
            tv.setBackground(bg);

            FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL;
            lp.topMargin = (int) (46 * d);
            root.addView(tv, lp);
            hudPillRef = new WeakReference<TextView>(tv);
        } catch (Throwable ignored) {}
    }

    private void updateHudPill(StabConfig c, GyroStabilizerEngine gyro, long now) {
        TextView tv = hudPillRef.get();
        if (tv == null || !tv.isAttachedToWindow()) {
            ensureHudPill();
            tv = hudPillRef.get();
            if (tv == null) return;
        }
        GradientDrawable bg = (tv.getBackground() instanceof GradientDrawable)
                ? (GradientDrawable) tv.getBackground() : null;

        if (now < flashShutterUntilMs && flashShutterText.length() > 0) {
            tv.setText(flashShutterText);
            tv.setTextColor(0xFF6EE7B7);
            if (bg != null) bg.setColor(0xCC064E3B);
            return;
        }
        float dps = gyro.getAngularSpeedDps();
        boolean steady = dps <= c.steadyThresholdDps;
        if (steady) {
            tv.setText(String.format(Locale.US, "● 防抖稳态  %.1f°/s", dps));
            tv.setTextColor(0xFF6EE7B7);
            if (bg != null) bg.setColor(0x990F172A);
        } else {
            tv.setText(String.format(Locale.US, "● 抖动缓冲  %.0f°/s", dps));
            tv.setTextColor(0xFFFBBF24);
            if (bg != null) bg.setColor(0xBB451A03);
        }
    }

    private void removeHudPill() {
        TextView tv = hudPillRef.get();
        if (tv != null) {
            try {
                ViewParent p = tv.getParent();
                if (p instanceof ViewGroup) ((ViewGroup) p).removeView(tv);
            } catch (Throwable ignored) {}
            hudPillRef = new WeakReference<TextView>(null);
        }
    }
}
