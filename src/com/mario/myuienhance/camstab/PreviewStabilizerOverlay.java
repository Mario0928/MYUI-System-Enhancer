package com.mario.myuienhance.camstab;

import android.app.Activity;
import android.content.Context;
import android.graphics.SurfaceTexture;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.media.AudioManager;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.Choreographer;
import android.view.Gravity;
import android.view.Surface;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.view.TextureView;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.widget.FrameLayout;
import android.widget.TextView;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * 120Hz 实时陀螺仪取景防抖视图驱动 + 轻量稳手 HUD 胶囊
 * 兼容 TextureView（平移 + 微横滚）与 SurfaceView/GLSurfaceView（平移 + 裁切余量）
 * 严格排除 Flutter/WebView/地图/VoIP 视频通话界面，绝不晃动通话 UI 或按钮。
 */
public final class PreviewStabilizerOverlay implements Choreographer.FrameCallback {
    private static final String HUD_TAG = "myui_camstab_hud_pill_v1";

    private static final String[] DISALLOWED_ACTIVITY_KEYWORDS = new String[] {
            "voip", "multitalk", "talkroom", "videocall", "avactivity", "avchat",
            "callactivity", "incall", "meeting", "wemeet", "conference",
            "flutter", "finderlive", "liveui", "liveanchor", "livevisitor",
            "scan", "qrcode", "barcode", "face", "liveness", "biometric"
    };

    private static final String[] DISALLOWED_VIEW_KEYWORDS = new String[] {
            "flutter", "webview", "xweb", "tbs", "chromium",
            "mapview", "amap", "baidumap", "tencentmap",
            "unity", "unreal", "godot",
            "voip", "multitalk", "talkroom", "webrtc", "trtc", "agora"
    };

    private static volatile PreviewStabilizerOverlay sInstance;

    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final float[] compBuf = new float[3];

    private WeakReference<View> targetViewRef = new WeakReference<View>(null);
    private WeakReference<Activity> activityRef = new WeakReference<Activity>(null);
    private WeakReference<TextView> hudPillRef = new WeakReference<TextView>(null);

    // Camera-owned preview surface tracking so we only transform the actual camera preview view
    private volatile WeakReference<SurfaceTexture> cameraSurfaceTextureRef = new WeakReference<SurfaceTexture>(null);
    private volatile WeakReference<SurfaceHolder> cameraSurfaceHolderRef = new WeakReference<SurfaceHolder>(null);
    private final List<WeakReference<Surface>> camera2OutputSurfaces = new ArrayList<WeakReference<Surface>>();

    private volatile boolean active = false;
    private volatile StabConfig config = new StabConfig();
    private long lastHudUpdateMs = 0L;
    private long lastCallCheckMs = 0L;
    private volatile boolean cachedInCallOrBlocked = false;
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
            if (isDisallowedActivity(act) || isAudioInCall(act)) {
                cachedInCallOrBlocked = true;
                mainHandler.post(new Runnable() {
                    @Override public void run() {
                        resetTargetTransform();
                        targetViewRef = new WeakReference<View>(null);
                        removeHudPill();
                    }
                });
            } else {
                cachedInCallOrBlocked = false;
            }
        }
    }

    public void recordCamera1PreviewTexture(SurfaceTexture st) {
        cameraSurfaceTextureRef = new WeakReference<SurfaceTexture>(st);
    }

    public void recordCamera1PreviewHolder(SurfaceHolder holder) {
        cameraSurfaceHolderRef = new WeakReference<SurfaceHolder>(holder);
    }

    public void recordCamera2OutputSurfaces(List<Surface> surfaces) {
        synchronized (camera2OutputSurfaces) {
            camera2OutputSurfaces.clear();
            if (surfaces != null) {
                for (Surface s : surfaces) {
                    if (s != null) {
                        camera2OutputSurfaces.add(new WeakReference<Surface>(s));
                    }
                }
            }
        }
    }

    public void clearCameraSurfaces() {
        cameraSurfaceTextureRef = new WeakReference<SurfaceTexture>(null);
        cameraSurfaceHolderRef = new WeakReference<SurfaceHolder>(null);
        synchronized (camera2OutputSurfaces) {
            camera2OutputSurfaces.clear();
        }
    }

    public boolean isOverlayBlockedContext(Context ctx) {
        Activity act = activityRef.get();
        if (act != null && isDisallowedActivity(act)) return true;
        Context checkCtx = act != null ? act : ctx;
        return checkCtx != null && isAudioInCall(checkCtx);
    }

    public static boolean isDisallowedActivity(Activity act) {
        if (act == null) return false;
        String name = act.getClass().getName().toLowerCase(Locale.US);
        for (String kw : DISALLOWED_ACTIVITY_KEYWORDS) {
            if (name.contains(kw)) return true;
        }
        return false;
    }

    public static boolean isAudioInCall(Context ctx) {
        if (ctx == null) return false;
        try {
            AudioManager am = (AudioManager) ctx.getApplicationContext().getSystemService(Context.AUDIO_SERVICE);
            if (am == null) return false;
            int mode = am.getMode();
            return mode == AudioManager.MODE_IN_CALL
                    || mode == AudioManager.MODE_IN_COMMUNICATION
                    || mode == AudioManager.MODE_RINGTONE;
        } catch (Throwable ignored) {
            return false;
        }
    }

    public static boolean isDisallowedPreviewView(View v) {
        if (v == null) return true;
        if (!(v instanceof TextureView || v instanceof SurfaceView)) return true;
        // Walk the view's class hierarchy AND ancestor ViewGroup class names (catches FlutterView / VoIP containers)
        for (Class<?> c = v.getClass(); c != null && c != View.class && c != Object.class; c = c.getSuperclass()) {
            String cn = c.getName().toLowerCase(Locale.US);
            for (String kw : DISALLOWED_VIEW_KEYWORDS) {
                if (cn.contains(kw)) return true;
            }
        }
        ViewParent p = v.getParent();
        int depth = 0;
        while (p != null && depth < 5) {
            String pn = p.getClass().getName().toLowerCase(Locale.US);
            for (String kw : DISALLOWED_VIEW_KEYWORDS) {
                if (pn.contains(kw)) return true;
            }
            p = p.getParent();
            depth++;
        }
        return false;
    }

    private boolean matchesRecordedCameraSurface(View v) {
        if (v instanceof TextureView) {
            SurfaceTexture expected = cameraSurfaceTextureRef.get();
            if (expected != null) {
                return ((TextureView) v).getSurfaceTexture() == expected;
            }
        } else if (v instanceof SurfaceView) {
            SurfaceHolder expectedHolder = cameraSurfaceHolderRef.get();
            if (expectedHolder != null && ((SurfaceView) v).getHolder() == expectedHolder) {
                return true;
            }
            Surface viewSurface = null;
            try {
                SurfaceHolder h = ((SurfaceView) v).getHolder();
                if (h != null) viewSurface = h.getSurface();
            } catch (Throwable ignored) {}
            if (viewSurface != null) {
                synchronized (camera2OutputSurfaces) {
                    for (WeakReference<Surface> ref : camera2OutputSurfaces) {
                        if (ref.get() == viewSurface) return true;
                    }
                }
            }
        }
        return false;
    }

    private boolean hasRecordedCameraSurfaces() {
        if (cameraSurfaceTextureRef.get() != null || cameraSurfaceHolderRef.get() != null) return true;
        synchronized (camera2OutputSurfaces) {
            for (WeakReference<Surface> ref : camera2OutputSurfaces) {
                if (ref.get() != null) return true;
            }
        }
        return false;
    }

    public void attachPreviewView(final View v) {
        if (v == null || isDisallowedPreviewView(v)) return;
        mainHandler.post(new Runnable() {
            @Override
            public void run() {
                if (isOverlayBlockedContext(v.getContext())) {
                    resetTargetTransform();
                    return;
                }
                if (isDisallowedPreviewView(v)) return;
                // If we already know the exact camera preview surface, ignore unrelated surfaces (e.g. UI/Flutter layers)
                if (hasRecordedCameraSurfaces() && !matchesRecordedCameraSurface(v)) {
                    if (v instanceof SurfaceView) return;
                    if (v instanceof TextureView && cameraSurfaceTextureRef.get() != null) return;
                }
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
                if (isOverlayBlockedContext(null)) {
                    cachedInCallOrBlocked = true;
                    resetTargetTransform();
                    removeHudPill();
                    return;
                }
                cachedInCallOrBlocked = false;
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
        clearCameraSurfaces();
        mainHandler.post(new Runnable() {
            @Override
            public void run() {
                try {
                    Choreographer.getInstance().removeFrameCallback(PreviewStabilizerOverlay.this);
                } catch (Throwable ignored) {}
                resetTargetTransform();
                targetViewRef = new WeakReference<View>(null);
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

        long now = SystemClock.uptimeMillis();
        if (now - lastCallCheckMs >= 350L) {
            lastCallCheckMs = now;
            cachedInCallOrBlocked = isOverlayBlockedContext(null);
        }

        StabConfig c = this.config;
        GyroStabilizerEngine gyro = GyroStabilizerEngine.get();
        View target = targetViewRef.get();

        if (cachedInCallOrBlocked) {
            if (target != null) {
                resetViewTransform(target);
                targetViewRef = new WeakReference<View>(null);
            }
            removeHudPill();
            scheduleFrame();
            return;
        }

        if (target == null || !target.isAttachedToWindow() || target.getVisibility() != View.VISIBLE
                || isDisallowedPreviewView(target)) {
            if (target != null) resetViewTransform(target);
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

        if (c.enabled && c.showHudIndicator && (now - lastHudUpdateMs >= 80L)) {
            lastHudUpdateMs = now;
            updateHudPill(c, gyro, now);
        }

        scheduleFrame();
    }

    private View findPreviewViewInActivity() {
        Activity act = activityRef.get();
        if (act == null || act.isFinishing() || act.isDestroyed()) return null;
        if (isDisallowedActivity(act) || isAudioInCall(act)) return null;
        try {
            View decor = act.getWindow() != null ? act.getWindow().getDecorView() : null;
            if (decor == null) return null;
            // First pass: prefer exact surface owned by Camera1/Camera2
            View exact = hasRecordedCameraSurfaces() ? findMatchingCameraView(decor) : null;
            View best = exact != null ? exact : findLargestCameraView(decor, null);
            if (best != null) {
                targetViewRef = new WeakReference<View>(best);
                ensureParentClips(best);
            }
            return best;
        } catch (Throwable ignored) {
            return null;
        }
    }

    private View findMatchingCameraView(View v) {
        if (v == null || v.getVisibility() != View.VISIBLE) return null;
        if (!isDisallowedPreviewView(v) && v.getWidth() >= 240 && v.getHeight() >= 240 && matchesRecordedCameraSurface(v)) {
            return v;
        }
        if (v instanceof ViewGroup) {
            ViewGroup vg = (ViewGroup) v;
            int n = vg.getChildCount();
            for (int i = 0; i < n; i++) {
                View found = findMatchingCameraView(vg.getChildAt(i));
                if (found != null) return found;
            }
        }
        return null;
    }

    private View findLargestCameraView(View v, View currentBest) {
        if (v == null || v.getVisibility() != View.VISIBLE) return currentBest;
        if (!isDisallowedPreviewView(v)) {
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
