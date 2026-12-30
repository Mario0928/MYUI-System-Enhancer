package com.mario.myuienhance.island;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.app.Notification;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Region;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.media.AudioManager;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.TextUtils;
import android.util.Log;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.view.ViewTreeObserver;
import android.view.WindowManager;
import android.view.animation.PathInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

import java.lang.reflect.Field;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;

public class IslandOverlayView {
    private static final String TAG = "MYUIEnhance-Island";

    public interface Callbacks {
        void onSwitchNext();
        void onSwitchPrev();
        void onDismissCurrent();
        void onExpandedChanged(boolean expanded);
    }

    private final Context ctx;
    private final WindowManager wm;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final Callbacks callbacks;
    private final float density;

    private IslandConfig config;
    private IslandItem currentItem;
    private boolean attached = false;
    private boolean visible = false;
    private boolean expanded = false;
    private boolean suppressed = false;

    private WindowManager.LayoutParams wmParams;
    private FrameLayout rootWrapper;
    private FrameLayout pillContainer;
    private GradientDrawable pillBg;

    private FrameLayout compactLayout;
    private LinearLayout expandedLayout;

    // Compact widgets
    private FrameLayout compactLeftHolder;
    private ImageView compactIconView;
    private RecDotView compactRecDot;
    private FrameLayout compactRightHolder;
    private EqualizerView compactEq;
    private TextView compactRightText;

    // Expanded live-updating widgets
    private ProgressBar expandedMusicBar;
    private TextView expandedMusicTimeLeft;
    private TextView expandedMusicTimeRight;
    private EqualizerView expandedEq;
    private TextView expandedLiveClock;
    private ProgressBar expandedTimerBar;

    private ValueAnimator sizeAnimator;
    private float currentWidthPx = 0f;
    private float currentHeightPx = 0f;
    private float currentRadiusPx = 0f;

    // Fixed-surface + TOUCHABLE_INSETS_REGION support (zero relayoutWindow jitter)
    private static final int TOUCHABLE_INSETS_REGION = 3;
    private boolean supportsInternalInsets = false;
    private Method mAddInternalInsetsListener;
    private Method mRemoveInternalInsetsListener;
    private Method mSetTouchableInsets;
    private Field fTouchableRegion;
    private Object internalInsetsProxy;
    private boolean internalInsetsRegistered = false;

    // Gesture tracking
    private float downX, downY;
    private boolean handledGesture = false;

    private final Runnable autoCollapseRunnable = new Runnable() {
        @Override
        public void run() {
            if (expanded) {
                setExpanded(false, true);
            }
        }
    };

    private final Runnable liveTickRunnable = new Runnable() {
        @Override
        public void run() {
            if (!visible || currentItem == null) return;
            boolean needNextTick = false;

            if (currentItem.type == IslandItem.TYPE_MUSIC) {
                if (expanded) {
                    updateMusicProgressViews();
                    needNextTick = currentItem.isPlaying;
                }
            } else if (currentItem.type == IslandItem.TYPE_TIMER) {
                updateTimerViews(currentItem);
                needNextTick = currentItem.timerRunning;
            } else if (currentItem.type == IslandItem.TYPE_RECORDING) {
                updateRecordingViews(currentItem);
                needNextTick = currentItem.recordingActive;
            }

            if (needNextTick) {
                mainHandler.postDelayed(this, currentItem.type == IslandItem.TYPE_MUSIC ? 1000L : 500L);
            }
        }
    };

    public IslandOverlayView(Context context, IslandConfig initialConfig, Callbacks callbacks) {
        this.ctx = context;
        this.wm = (WindowManager) context.getSystemService(Context.WINDOW_SERVICE);
        this.config = initialConfig;
        this.callbacks = callbacks;
        this.density = context.getResources().getDisplayMetrics().density;
        buildViews();
    }

    private int dp(float v) {
        return Math.round(v * density);
    }

    private void buildViews() {
        rootWrapper = new FrameLayout(ctx) {
            @Override
            public boolean dispatchTouchEvent(MotionEvent ev) {
                if (ev.getActionMasked() == MotionEvent.ACTION_OUTSIDE) {
                    if (expanded) {
                        setExpanded(false, true);
                    }
                    return false;
                }
                return super.dispatchTouchEvent(ev);
            }
        };
        rootWrapper.setClipChildren(false);
        rootWrapper.setClipToPadding(false);

        pillBg = new GradientDrawable();
        pillBg.setColor(0xFF07080B);
        pillBg.setCornerRadius(dp(20));
        pillBg.setStroke(Math.max(1, dp(0.75f)), 0x29FFFFFF);

        pillContainer = new FrameLayout(ctx) {
            @Override
            public boolean onInterceptTouchEvent(MotionEvent ev) {
                switch (ev.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        downX = ev.getRawX();
                        downY = ev.getRawY();
                        handledGesture = false;
                        break;
                    case MotionEvent.ACTION_MOVE:
                        float dx = ev.getRawX() - downX;
                        float dy = ev.getRawY() - downY;
                        if (!handledGesture && Math.abs(dy) > dp(24) && dy < 0 && Math.abs(dy) > Math.abs(dx)) {
                            handledGesture = true;
                            if (expanded) setExpanded(false, true);
                            else callbacks.onDismissCurrent();
                            return true;
                        }
                        if (!handledGesture && !expanded && Math.abs(dx) > dp(32) && Math.abs(dx) > Math.abs(dy)) {
                            handledGesture = true;
                            if (dx < 0) callbacks.onSwitchNext();
                            else callbacks.onSwitchPrev();
                            return true;
                        }
                        break;
                }
                return super.onInterceptTouchEvent(ev);
            }
        };
        pillContainer.setBackground(pillBg);
        pillContainer.setClipToOutline(true);
        pillContainer.setElevation(dp(10));
        pillContainer.setOutlineProvider(new ViewOutlineProvider() {
            @Override
            public void getOutline(View view, Outline outline) {
                outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), currentRadiusPx > 0 ? currentRadiusPx : dp(18));
            }
        });

        // Build Compact Layout: pinned START & END so centered punch-hole is never overlapped
        compactLayout = new FrameLayout(ctx);

        compactLeftHolder = new FrameLayout(ctx);
        compactIconView = new ImageView(ctx);
        compactIconView.setScaleType(ImageView.ScaleType.CENTER_CROP);
        compactIconView.setClipToOutline(true);
        compactIconView.setOutlineProvider(new ViewOutlineProvider() {
            @Override
            public void getOutline(View view, Outline outline) {
                outline.setOval(0, 0, view.getWidth(), view.getHeight());
            }
        });
        compactLeftHolder.addView(compactIconView, new FrameLayout.LayoutParams(dp(18), dp(18), Gravity.CENTER));

        compactRecDot = new RecDotView(ctx);
        compactRecDot.setVisibility(View.GONE);
        compactLeftHolder.addView(compactRecDot, new FrameLayout.LayoutParams(dp(16), dp(16), Gravity.CENTER));

        FrameLayout.LayoutParams lhLp = new FrameLayout.LayoutParams(dp(18), dp(18), Gravity.START | Gravity.CENTER_VERTICAL);
        lhLp.leftMargin = dp(6);
        compactLayout.addView(compactLeftHolder, lhLp);

        compactRightHolder = new FrameLayout(ctx);
        compactEq = new EqualizerView(ctx);
        FrameLayout.LayoutParams eqLp = new FrameLayout.LayoutParams(dp(15), dp(12));
        eqLp.gravity = Gravity.CENTER_VERTICAL | Gravity.END;
        compactRightHolder.addView(compactEq, eqLp);

        compactRightText = new TextView(ctx);
        compactRightText.setTextSize(10.5f);
        compactRightText.setTextColor(0xFFE5E7EB);
        compactRightText.setTypeface(Typeface.DEFAULT_BOLD);
        compactRightText.setSingleLine(true);
        compactRightText.setEllipsize(TextUtils.TruncateAt.END);
        compactRightText.setMaxWidth(dp(48));
        FrameLayout.LayoutParams rtLp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rtLp.gravity = Gravity.CENTER_VERTICAL | Gravity.END;
        compactRightHolder.addView(compactRightText, rtLp);

        FrameLayout.LayoutParams rhLp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.END | Gravity.CENTER_VERTICAL);
        rhLp.rightMargin = dp(7);
        compactLayout.addView(compactRightHolder, rhLp);
        pillContainer.addView(compactLayout, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // Build Expanded Layout container
        expandedLayout = new LinearLayout(ctx);
        expandedLayout.setOrientation(LinearLayout.VERTICAL);
        expandedLayout.setVisibility(View.GONE);
        expandedLayout.setAlpha(0f);
        pillContainer.addView(expandedLayout, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        pillContainer.setOnTouchListener(new View.OnTouchListener() {
            @Override
            public boolean onTouch(View v, MotionEvent event) {
                switch (event.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        downX = event.getRawX();
                        downY = event.getRawY();
                        handledGesture = false;
                        return true;
                    case MotionEvent.ACTION_MOVE: {
                        float dx = event.getRawX() - downX;
                        float dy = event.getRawY() - downY;
                        if (!handledGesture && Math.abs(dy) > dp(24) && dy < 0 && Math.abs(dy) > Math.abs(dx)) {
                            handledGesture = true;
                            if (expanded) setExpanded(false, true);
                            else callbacks.onDismissCurrent();
                            return true;
                        }
                        if (!handledGesture && !expanded && Math.abs(dx) > dp(32) && Math.abs(dx) > Math.abs(dy)) {
                            handledGesture = true;
                            if (dx < 0) callbacks.onSwitchNext();
                            else callbacks.onSwitchPrev();
                            return true;
                        }
                        return handledGesture;
                    }
                    case MotionEvent.ACTION_UP:
                        if (!handledGesture) {
                            float dx = Math.abs(event.getRawX() - downX);
                            float dy = Math.abs(event.getRawY() - downY);
                            if (dx < dp(12) && dy < dp(12)) {
                                if (!expanded) {
                                    setExpanded(true, true);
                                }
                                return true;
                            }
                        }
                        return handledGesture;
                }
                return false;
            }
        });

        FrameLayout.LayoutParams pillLp = new FrameLayout.LayoutParams(dp(112), dp(config.compactHeightDp));
        pillLp.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL;
        pillLp.topMargin = dp(config.topMarginDp);
        pillLp.bottomMargin = dp(10);
        pillLp.leftMargin = dp(8);
        pillLp.rightMargin = dp(8);
        rootWrapper.addView(pillContainer, pillLp);
        rootWrapper.setVisibility(View.GONE);

        initInternalInsetsSupport();
        rootWrapper.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            @Override
            public void onViewAttachedToWindow(View v) {
                registerInternalInsetsListener(v);
            }

            @Override
            public void onViewDetachedFromWindow(View v) {
                unregisterInternalInsetsListener(v);
            }
        });

        wmParams = createWindowParams();
    }

    private void initInternalInsetsSupport() {
        try {
            Class<?> listenerCls = Class.forName("android.view.ViewTreeObserver$OnComputeInternalInsetsListener");
            Class<?> infoCls = Class.forName("android.view.ViewTreeObserver$InternalInsetsInfo");
            mAddInternalInsetsListener = ViewTreeObserver.class.getMethod("addOnComputeInternalInsetsListener", listenerCls);
            mRemoveInternalInsetsListener = ViewTreeObserver.class.getMethod("removeOnComputeInternalInsetsListener", listenerCls);
            mSetTouchableInsets = infoCls.getMethod("setTouchableInsets", int.class);
            fTouchableRegion = infoCls.getField("touchableRegion");
            internalInsetsProxy = Proxy.newProxyInstance(
                    listenerCls.getClassLoader(),
                    new Class<?>[] { listenerCls },
                    new InvocationHandler() {
                        @Override
                        public Object invoke(Object proxy, Method method, Object[] args) {
                            String name = method.getName();
                            if ("onComputeInternalInsets".equals(name) && args != null && args.length == 1 && args[0] != null) {
                                applyTouchableRegion(args[0]);
                                return null;
                            }
                            if ("equals".equals(name)) return args != null && args.length == 1 && proxy == args[0];
                            if ("hashCode".equals(name)) return System.identityHashCode(proxy);
                            if ("toString".equals(name)) return "MotoIslandInternalInsetsListener";
                            return null;
                        }
                    }
            );
            supportsInternalInsets = true;
        } catch (Throwable t) {
            supportsInternalInsets = false;
            Log.w(TAG, "InternalInsets unavailable, falling back to WRAP_CONTENT window", t);
        }
    }

    private void applyTouchableRegion(Object insetsInfo) {
        try {
            mSetTouchableInsets.invoke(insetsInfo, TOUCHABLE_INSETS_REGION);
            Region region = (Region) fTouchableRegion.get(insetsInfo);
            if (region == null) return;
            if (!visible || suppressed
                    || rootWrapper.getVisibility() != View.VISIBLE
                    || pillContainer.getVisibility() != View.VISIBLE
                    || pillContainer.getWidth() <= 0
                    || pillContainer.getHeight() <= 0) {
                region.setEmpty();
                return;
            }
            int pad = expanded ? 0 : dp(4);
            int left = Math.max(0, pillContainer.getLeft() - pad);
            int top = Math.max(0, pillContainer.getTop() - pad);
            int right = Math.min(rootWrapper.getWidth(), pillContainer.getRight() + pad);
            int bottom = Math.min(rootWrapper.getHeight(), pillContainer.getBottom() + pad);
            region.set(left, top, right, bottom);
        } catch (Throwable t) {
            Log.w(TAG, "applyTouchableRegion error", t);
        }
    }

    private void registerInternalInsetsListener(View v) {
        if (!supportsInternalInsets || internalInsetsRegistered || internalInsetsProxy == null) return;
        try {
            ViewTreeObserver vto = v.getViewTreeObserver();
            if (vto != null && vto.isAlive()) {
                mAddInternalInsetsListener.invoke(vto, internalInsetsProxy);
                internalInsetsRegistered = true;
                Log.i(TAG, "Registered fixed-surface TOUCHABLE_INSETS_REGION listener");
            }
        } catch (Throwable t) {
            Log.w(TAG, "Failed to register InternalInsets listener, reverting to WRAP_CONTENT", t);
            supportsInternalInsets = false;
            internalInsetsRegistered = false;
            if (attached && wmParams != null) {
                wmParams.width = WindowManager.LayoutParams.WRAP_CONTENT;
                wmParams.height = WindowManager.LayoutParams.WRAP_CONTENT;
                try {
                    wm.updateViewLayout(rootWrapper, wmParams);
                } catch (Throwable ignored) {}
            }
        }
    }

    private void unregisterInternalInsetsListener(View v) {
        if (!internalInsetsRegistered || internalInsetsProxy == null || mRemoveInternalInsetsListener == null) return;
        try {
            ViewTreeObserver vto = v.getViewTreeObserver();
            if (vto != null && vto.isAlive()) {
                mRemoveInternalInsetsListener.invoke(vto, internalInsetsProxy);
            }
        } catch (Throwable ignored) {}
        internalInsetsRegistered = false;
    }

    private int computeFixedWindowHeight() {
        return Math.max(dp(380), dp(config.topMarginDp) + dp(356));
    }

    private WindowManager.LayoutParams createWindowParams() {
        WindowManager.LayoutParams lp = new WindowManager.LayoutParams();
        if (supportsInternalInsets) {
            lp.width = WindowManager.LayoutParams.MATCH_PARENT;
            lp.height = computeFixedWindowHeight();
        } else {
            lp.width = WindowManager.LayoutParams.WRAP_CONTENT;
            lp.height = WindowManager.LayoutParams.WRAP_CONTENT;
        }
        lp.type = 2010; // TYPE_SYSTEM_ERROR
        lp.flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
                | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
                | WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH
                | WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED;
        lp.format = PixelFormat.TRANSLUCENT;
        lp.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL;
        lp.x = 0;
        lp.y = 0;
        lp.layoutInDisplayCutoutMode = 3; // LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
        lp.setTitle("MotoDynamicIsland");
        try {
            Method setFit = WindowManager.LayoutParams.class.getMethod("setFitInsetsTypes", int.class);
            setFit.invoke(lp, 0);
        } catch (Throwable ignored) {}
        try {
            Method setTrusted = WindowManager.LayoutParams.class.getMethod("setTrustedOverlay");
            setTrusted.invoke(lp);
        } catch (Throwable ignored) {}
        return lp;
    }

    private void ensureAttached() {
        if (attached) return;
        try {
            wm.addView(rootWrapper, wmParams);
            attached = true;
            Log.i(TAG, "Island overlay window attached (type=" + wmParams.type + ")");
        } catch (Throwable t) {
            Log.e(TAG, "Failed attach with type=" + wmParams.type + ", trying TYPE_APPLICATION_OVERLAY", t);
            try {
                wmParams.type = WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY;
                wm.addView(rootWrapper, wmParams);
                attached = true;
            } catch (Throwable t2) {
                Log.e(TAG, "Fallback window attach failed", t2);
            }
        }
    }

    public void updateConfig(IslandConfig newCfg) {
        this.config = newCfg;
        mainHandler.post(new Runnable() {
            @Override
            public void run() {
                FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) pillContainer.getLayoutParams();
                lp.topMargin = dp(config.topMarginDp);
                pillContainer.setLayoutParams(lp);

                if (supportsInternalInsets && attached && wmParams != null) {
                    int desiredH = computeFixedWindowHeight();
                    if (wmParams.height != desiredH) {
                        wmParams.height = desiredH;
                        try {
                            wm.updateViewLayout(rootWrapper, wmParams);
                        } catch (Throwable ignored) {}
                    }
                }

                if (!config.enabled) {
                    hide(true);
                } else if (visible && currentItem != null) {
                    bindCompactContent(currentItem);
                    animateToCurrentState(false);
                }
            }
        });
    }

    public void setSuppressed(final boolean suppress) {
        mainHandler.post(new Runnable() {
            @Override
            public void run() {
                if (suppressed == suppress) return;
                suppressed = suppress;
                if (suppressed) {
                    if (attached) rootWrapper.setVisibility(View.GONE);
                } else if (visible && currentItem != null && config.enabled) {
                    ensureAttached();
                    rootWrapper.setVisibility(View.VISIBLE);
                }
            }
        });
    }

    public void showItem(final IslandItem item, final int totalActiveCount, final boolean autoExpand) {
        mainHandler.post(new Runnable() {
            @Override
            public void run() {
                if (!config.enabled || item == null) {
                    hide(true);
                    return;
                }
                ensureAttached();
                if (!attached) return;

                boolean wasVisible = visible;
                boolean sameItem = currentItem != null && TextUtils.equals(currentItem.id, item.id);
                currentItem = item;
                visible = true;

                bindCompactContent(item);
                if (expanded || autoExpand) {
                    bindExpandedContent(item);
                }

                if (!suppressed) {
                    rootWrapper.setVisibility(View.VISIBLE);
                }

                if (!wasVisible) {
                    currentWidthPx = dp(44);
                    currentHeightPx = dp(config.compactHeightDp);
                    currentRadiusPx = currentHeightPx * 0.5f;
                    applySize(currentWidthPx, currentHeightPx, currentRadiusPx);
                    pillContainer.animate().cancel();
                    pillContainer.setAlpha(0.2f);
                    pillContainer.animate().alpha(1f).setDuration(180).start();
                } else {
                    pillContainer.animate().cancel();
                    if (pillContainer.getAlpha() < 1f) {
                        pillContainer.animate().alpha(1f).setDuration(120).start();
                    }
                }

                if (autoExpand && !sameItem) {
                    expanded = true;
                    callbacks.onExpandedChanged(true);
                    compactLayout.setVisibility(View.GONE);
                    expandedLayout.setVisibility(View.VISIBLE);
                    expandedLayout.setAlpha(0f);
                    animateToCurrentState(true);
                    scheduleAutoCollapse(Math.max(2500L, config.popupDurationSec * 1000L));
                } else if (expanded) {
                    bindExpandedContent(item);
                    animateToCurrentState(true);
                } else {
                    compactLayout.setVisibility(View.VISIBLE);
                    expandedLayout.setVisibility(View.GONE);
                    animateToCurrentState(true);
                }

                restartLiveTickerIfNeeded();
            }
        });
    }

    public void hide(final boolean animate) {
        mainHandler.post(new Runnable() {
            @Override
            public void run() {
                mainHandler.removeCallbacks(autoCollapseRunnable);
                mainHandler.removeCallbacks(liveTickRunnable);
                if (!visible && rootWrapper.getVisibility() == View.GONE) return;
                visible = false;
                expanded = false;
                currentItem = null;
                compactEq.setPlaying(false);
                compactRecDot.setActive(false);
                callbacks.onExpandedChanged(false);

                if (!animate || !attached) {
                    rootWrapper.setVisibility(View.GONE);
                    return;
                }

                float endW = dp(38);
                float endH = dp(config.compactHeightDp);
                animateSize(endW, endH, endH * 0.5f, false, new Runnable() {
                    @Override
                    public void run() {
                        if (!visible) {
                            rootWrapper.setVisibility(View.GONE);
                        }
                    }
                });
                pillContainer.animate().alpha(0f).setDuration(180).start();
            }
        });
    }

    public void setExpanded(final boolean expand, final boolean animate) {
        mainHandler.post(new Runnable() {
            @Override
            public void run() {
                if (!visible || currentItem == null) return;
                if (expanded == expand) return;
                expanded = expand;
                callbacks.onExpandedChanged(expanded);
                mainHandler.removeCallbacks(autoCollapseRunnable);

                if (expanded) {
                    bindExpandedContent(currentItem);
                    compactLayout.setVisibility(View.GONE);
                    expandedLayout.setVisibility(View.VISIBLE);
                    expandedLayout.setAlpha(0f);
                    animateToCurrentState(animate);
                    long stay = (currentItem.type == IslandItem.TYPE_MUSIC
                            || currentItem.type == IslandItem.TYPE_TIMER
                            || currentItem.type == IslandItem.TYPE_RECORDING) ? 10000L : 7000L;
                    scheduleAutoCollapse(stay);
                } else {
                    bindCompactContent(currentItem);
                    expandedLayout.setVisibility(View.GONE);
                    compactLayout.setVisibility(View.VISIBLE);
                    compactLayout.setAlpha(0f);
                    animateToCurrentState(animate);
                }
                restartLiveTickerIfNeeded();
            }
        });
    }

    private void restartLiveTickerIfNeeded() {
        mainHandler.removeCallbacks(liveTickRunnable);
        if (!visible || currentItem == null) return;
        if (currentItem.type == IslandItem.TYPE_TIMER && currentItem.timerRunning) {
            mainHandler.postDelayed(liveTickRunnable, 500L);
        } else if (currentItem.type == IslandItem.TYPE_RECORDING && currentItem.recordingActive) {
            mainHandler.postDelayed(liveTickRunnable, 500L);
        } else if (currentItem.type == IslandItem.TYPE_MUSIC && expanded && currentItem.isPlaying) {
            mainHandler.postDelayed(liveTickRunnable, 1000L);
        }
    }

    private void scheduleAutoCollapse(long delayMs) {
        mainHandler.removeCallbacks(autoCollapseRunnable);
        mainHandler.postDelayed(autoCollapseRunnable, delayMs);
    }

    private void bindCompactContent(IslandItem item) {
        int iconSize = Math.max(dp(16), dp(config.compactHeightDp - 11));
        ViewGroup.LayoutParams hlLp = compactLeftHolder.getLayoutParams();
        hlLp.width = iconSize;
        hlLp.height = iconSize;
        compactLeftHolder.setLayoutParams(hlLp);

        if (item.type == IslandItem.TYPE_RECORDING) {
            compactIconView.setVisibility(View.GONE);
            compactRecDot.setVisibility(View.VISIBLE);
            compactRecDot.setActive(item.recordingActive);
        } else {
            compactRecDot.setActive(false);
            compactRecDot.setVisibility(View.GONE);
            compactIconView.setVisibility(View.VISIBLE);
            ViewGroup.LayoutParams ilp = compactIconView.getLayoutParams();
            ilp.width = iconSize;
            ilp.height = iconSize;
            compactIconView.setLayoutParams(ilp);

            if (item.artwork != null) {
                compactIconView.setImageBitmap(item.artwork);
            } else if (item.iconDrawable != null && item.type != IslandItem.TYPE_TIMER) {
                compactIconView.setImageDrawable(item.iconDrawable);
            } else {
                compactIconView.setImageBitmap(createBadgeBitmap(item));
            }
        }

        if (item.type == IslandItem.TYPE_MUSIC) {
            compactEq.setVisibility(View.VISIBLE);
            compactRightText.setVisibility(View.GONE);
            compactEq.setBarColor(item.accentColor);
            compactEq.setPlaying(item.isPlaying);
        } else if (item.type == IslandItem.TYPE_TIMER) {
            compactEq.setPlaying(false);
            compactEq.setVisibility(View.GONE);
            compactRightText.setVisibility(View.VISIBLE);
            compactRightText.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
            compactRightText.setTextColor(item.timerRunning ? item.accentColor : 0xFFA1A1AA);
            updateTimerViews(item);
        } else if (item.type == IslandItem.TYPE_RECORDING) {
            compactEq.setPlaying(false);
            compactEq.setVisibility(View.GONE);
            compactRightText.setVisibility(View.VISIBLE);
            compactRightText.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
            compactRightText.setTextColor(item.recordingActive ? 0xFFF87171 : 0xFFFBBF24);
            updateRecordingViews(item);
        } else {
            compactEq.setPlaying(false);
            compactEq.setVisibility(View.GONE);
            compactRightText.setVisibility(View.VISIBLE);
            compactRightText.setTypeface(Typeface.DEFAULT_BOLD);
            String rt = !TextUtils.isEmpty(item.compactRightText) ? item.compactRightText : "";
            compactRightText.setText(rt);
            compactRightText.setTextColor(item.accentColor);
        }
    }

    private void bindExpandedContent(final IslandItem item) {
        expandedLayout.removeAllViews();
        expandedMusicBar = null;
        expandedMusicTimeLeft = null;
        expandedMusicTimeRight = null;
        expandedEq = null;
        expandedLiveClock = null;
        expandedTimerBar = null;

        int topSafePad = dp(Math.max(26, config.compactHeightDp - 2));
        expandedLayout.setPadding(dp(16), topSafePad, dp(16), dp(14));

        if (item.type == IslandItem.TYPE_MUSIC) {
            buildExpandedMusic(item);
        } else if (item.type == IslandItem.TYPE_TIMER) {
            buildExpandedTimer(item);
        } else if (item.type == IslandItem.TYPE_RECORDING) {
            buildExpandedRecording(item);
        } else if (item.type == IslandItem.TYPE_CHARGING) {
            buildExpandedCharging(item);
        } else if (item.type == IslandItem.TYPE_BLUETOOTH) {
            buildExpandedBluetooth(item);
        } else if (item.type == IslandItem.TYPE_RINGER) {
            buildExpandedRinger(item);
        } else {
            buildExpandedNotification(item);
        }
    }

    private void buildExpandedTimer(final IslandItem item) {
        LinearLayout topRow = new LinearLayout(ctx);
        topRow.setOrientation(LinearLayout.HORIZONTAL);
        topRow.setGravity(Gravity.CENTER_VERTICAL);
        topRow.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { launchItemApp(item); }
        });

        ImageView badge = new ImageView(ctx);
        badge.setImageBitmap(createBadgeBitmap(item));
        topRow.addView(badge, new LinearLayout.LayoutParams(dp(36), dp(36)));

        LinearLayout info = new LinearLayout(ctx);
        info.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        ilp.leftMargin = dp(10);

        String defaultTitle = item.isCountDown
                ? (item.timerRunning ? "倒计时进行中" : "倒计时已暂停")
                : (item.timerRunning ? "秒表计时中" : "秒表已暂停");
        TextView titleTv = new TextView(ctx);
        titleTv.setText(TextUtils.isEmpty(item.title) ? defaultTitle : item.title);
        titleTv.setTextColor(0xFFFFFFFF);
        titleTv.setTextSize(14f);
        titleTv.setTypeface(Typeface.DEFAULT_BOLD);
        titleTv.setSingleLine(true);
        info.addView(titleTv);

        if (!TextUtils.isEmpty(item.subtitle)) {
            TextView subTv = new TextView(ctx);
            subTv.setText(item.subtitle);
            subTv.setTextColor(0x99FFFFFF);
            subTv.setTextSize(12f);
            subTv.setSingleLine(true);
            info.addView(subTv);
        }
        topRow.addView(info, ilp);

        expandedLiveClock = new TextView(ctx);
        expandedLiveClock.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        expandedLiveClock.setTextSize(23f);
        expandedLiveClock.setTextColor(item.timerRunning ? item.accentColor : 0xFFD4D4D8);
        topRow.addView(expandedLiveClock);

        expandedLayout.addView(topRow, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        if (item.isCountDown && item.timerTotalMs > 0) {
            expandedTimerBar = new ProgressBar(ctx, null, android.R.attr.progressBarStyleHorizontal);
            expandedTimerBar.setMax(1000);
            expandedTimerBar.setProgressTintList(android.content.res.ColorStateList.valueOf(item.accentColor));
            expandedTimerBar.setProgressBackgroundTintList(android.content.res.ColorStateList.valueOf(0x33FFFFFF));
            LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(5));
            plp.topMargin = dp(10);
            expandedLayout.addView(expandedTimerBar, plp);
        }

        updateTimerViews(item);
        addUnifiedActionsRow(item);
    }

    private void buildExpandedRecording(final IslandItem item) {
        LinearLayout topRow = new LinearLayout(ctx);
        topRow.setOrientation(LinearLayout.HORIZONTAL);
        topRow.setGravity(Gravity.CENTER_VERTICAL);
        topRow.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { launchItemApp(item); }
        });

        RecDotView dot = new RecDotView(ctx);
        dot.setActive(item.recordingActive);
        topRow.addView(dot, new LinearLayout.LayoutParams(dp(26), dp(26)));

        LinearLayout info = new LinearLayout(ctx);
        info.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        ilp.leftMargin = dp(10);

        TextView titleTv = new TextView(ctx);
        titleTv.setText(item.recordingActive ? "正在录音" : "录音已暂停");
        titleTv.setTextColor(item.recordingActive ? 0xFFFCA5A5 : 0xFFFCD34D);
        titleTv.setTextSize(14f);
        titleTv.setTypeface(Typeface.DEFAULT_BOLD);
        info.addView(titleTv);

        TextView subTv = new TextView(ctx);
        subTv.setText(!TextUtils.isEmpty(item.subtitle) ? item.subtitle : (TextUtils.isEmpty(item.appLabel) ? "录音机" : item.appLabel));
        subTv.setTextColor(0x99FFFFFF);
        subTv.setTextSize(12f);
        subTv.setSingleLine(true);
        info.addView(subTv);
        topRow.addView(info, ilp);

        expandedEq = new EqualizerView(ctx);
        expandedEq.setBarColor(item.recordingActive ? 0xFFEF4444 : 0xFFF59E0B);
        expandedEq.setPlaying(item.recordingActive);
        topRow.addView(expandedEq, new LinearLayout.LayoutParams(dp(24), dp(18)));

        expandedLayout.addView(topRow, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        expandedLiveClock = new TextView(ctx);
        expandedLiveClock.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        expandedLiveClock.setTextSize(26f);
        expandedLiveClock.setTextColor(0xFFFFFFFF);
        expandedLiveClock.setGravity(Gravity.CENTER_HORIZONTAL);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        clp.topMargin = dp(8);
        expandedLayout.addView(expandedLiveClock, clp);

        updateRecordingViews(item);
        addUnifiedActionsRow(item);
    }

    private void updateTimerViews(IslandItem item) {
        long ms;
        if (item.timerRunning && item.timerBaseElapsedMs > 0) {
            long now = SystemClock.elapsedRealtime();
            ms = item.isCountDown ? Math.max(0L, item.timerBaseElapsedMs - now) : Math.max(0L, now - item.timerBaseElapsedMs);
        } else {
            ms = Math.max(0L, item.timerPausedMs);
        }
        String text = (!item.timerRunning && !TextUtils.isEmpty(item.frozenTimeText) && ms == 0)
                ? item.frozenTimeText
                : RemoteViewsExtractor.formatDurationMs(ms);

        compactRightText.setText(text);
        if (expandedLiveClock != null) {
            expandedLiveClock.setText(text);
        }
        if (expandedTimerBar != null && item.isCountDown && item.timerTotalMs > 0) {
            int permille = (int) Math.max(0L, Math.min(1000L, (ms * 1000L) / item.timerTotalMs));
            expandedTimerBar.setProgress(permille);
        }
    }

    private void updateRecordingViews(IslandItem item) {
        long ms;
        if (item.recordingActive && item.recBaseElapsedMs > 0) {
            ms = Math.max(0L, SystemClock.elapsedRealtime() - item.recBaseElapsedMs);
        } else {
            ms = Math.max(0L, item.recPausedMs);
        }
        String text = RemoteViewsExtractor.formatDurationMs(ms);
        compactRightText.setText(item.recordingActive ? text : "暂停");
        if (expandedLiveClock != null) {
            expandedLiveClock.setText(text);
        }
    }

    private void addUnifiedActionsRow(final IslandItem item) {
        LinearLayout actionsRow = new LinearLayout(ctx);
        actionsRow.setOrientation(LinearLayout.HORIZONTAL);
        actionsRow.setGravity(Gravity.END);
        LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        alp.topMargin = dp(10);

        int added = 0;
        if (item.actions != null) {
            for (final Notification.Action act : item.actions) {
                if (act == null || TextUtils.isEmpty(act.title) || act.actionIntent == null) continue;
                if (added >= 3) break;
                actionsRow.addView(makeActionChip(act.title.toString(), added == 0 ? item.accentColor : 0xFFE5E7EB, new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        scheduleAutoCollapse(8000L);
                        try { act.actionIntent.send(); } catch (Throwable ignored) {}
                    }
                }));
                added++;
            }
        }
        if (added == 0 && !item.customActions.isEmpty()) {
            for (final IslandItem.ActionItem act : item.customActions) {
                if (act == null || TextUtils.isEmpty(act.label)) continue;
                if (added >= 3) break;
                int tint = act.label.contains("停止") ? 0xFFF87171 : (added == 0 ? item.accentColor : 0xFFE5E7EB);
                actionsRow.addView(makeActionChip(act.label, tint, new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        scheduleAutoCollapse(8000L);
                        act.trigger();
                    }
                }));
                added++;
            }
        }
        if (added == 0) {
            actionsRow.addView(makeActionChip("收起", 0xFFD1D5DB, new View.OnClickListener() {
                @Override public void onClick(View v) { setExpanded(false, true); }
            }));
            if (item.contentIntent != null || !TextUtils.isEmpty(item.packageName)) {
                actionsRow.addView(makeActionChip("打开应用", item.accentColor, new View.OnClickListener() {
                    @Override public void onClick(View v) { launchItemApp(item); }
                }));
            }
        }
        expandedLayout.addView(actionsRow, alp);
    }

    private void buildExpandedMusic(final IslandItem item) {
        LinearLayout topRow = new LinearLayout(ctx);
        topRow.setOrientation(LinearLayout.HORIZONTAL);
        topRow.setGravity(Gravity.CENTER_VERTICAL);
        topRow.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { launchItemApp(item); }
        });

        ImageView art = new ImageView(ctx);
        art.setScaleType(ImageView.ScaleType.CENTER_CROP);
        art.setClipToOutline(true);
        art.setOutlineProvider(new ViewOutlineProvider() {
            @Override
            public void getOutline(View view, Outline outline) {
                outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), dp(12));
            }
        });
        if (item.artwork != null) art.setImageBitmap(item.artwork);
        else if (item.iconDrawable != null) art.setImageDrawable(item.iconDrawable);
        else art.setImageBitmap(createBadgeBitmap(item));
        topRow.addView(art, new LinearLayout.LayoutParams(dp(46), dp(46)));

        LinearLayout texts = new LinearLayout(ctx);
        texts.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        tlp.leftMargin = dp(12);
        tlp.rightMargin = dp(10);

        TextView titleTv = new TextView(ctx);
        titleTv.setText(TextUtils.isEmpty(item.title) ? "正在播放" : item.title);
        titleTv.setTextColor(0xFFFFFFFF);
        titleTv.setTextSize(14.5f);
        titleTv.setTypeface(Typeface.DEFAULT_BOLD);
        titleTv.setSingleLine(true);
        titleTv.setEllipsize(TextUtils.TruncateAt.END);
        texts.addView(titleTv);

        TextView subTv = new TextView(ctx);
        String sub = !TextUtils.isEmpty(item.subtitle) ? item.subtitle : (item.appLabel != null ? item.appLabel : "媒体播放");
        subTv.setText(sub);
        subTv.setTextColor(0xA6FFFFFF);
        subTv.setTextSize(12.5f);
        subTv.setSingleLine(true);
        subTv.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        slp.topMargin = dp(2);
        texts.addView(subTv, slp);

        topRow.addView(texts, tlp);

        expandedEq = new EqualizerView(ctx);
        expandedEq.setBarColor(item.accentColor);
        expandedEq.setPlaying(item.isPlaying);
        topRow.addView(expandedEq, new LinearLayout.LayoutParams(dp(24), dp(18)));

        expandedLayout.addView(topRow, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        if (item.durationMs > 0) {
            LinearLayout progRow = new LinearLayout(ctx);
            progRow.setOrientation(LinearLayout.HORIZONTAL);
            progRow.setGravity(Gravity.CENTER_VERTICAL);
            LinearLayout.LayoutParams prLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            prLp.topMargin = dp(12);

            expandedMusicTimeLeft = new TextView(ctx);
            expandedMusicTimeLeft.setTextColor(0x88FFFFFF);
            expandedMusicTimeLeft.setTextSize(10.5f);
            progRow.addView(expandedMusicTimeLeft);

            expandedMusicBar = new ProgressBar(ctx, null, android.R.attr.progressBarStyleHorizontal);
            expandedMusicBar.setMax(1000);
            expandedMusicBar.setProgressTintList(android.content.res.ColorStateList.valueOf(item.accentColor));
            expandedMusicBar.setProgressBackgroundTintList(android.content.res.ColorStateList.valueOf(0x33FFFFFF));
            LinearLayout.LayoutParams barLp = new LinearLayout.LayoutParams(0, dp(4), 1f);
            barLp.leftMargin = dp(8);
            barLp.rightMargin = dp(8);
            progRow.addView(expandedMusicBar, barLp);

            expandedMusicTimeRight = new TextView(ctx);
            expandedMusicTimeRight.setTextColor(0x88FFFFFF);
            expandedMusicTimeRight.setTextSize(10.5f);
            progRow.addView(expandedMusicTimeRight);

            expandedLayout.addView(progRow, prLp);
            updateMusicProgressViews();
        }

        LinearLayout controls = new LinearLayout(ctx);
        controls.setOrientation(LinearLayout.HORIZONTAL);
        controls.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams ctrlLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        ctrlLp.topMargin = dp(10);

        controls.addView(makeMediaButton("prev", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                scheduleAutoCollapse(8000L);
                if (item.mediaController != null) {
                    try { item.mediaController.getTransportControls().skipToPrevious(); } catch (Throwable ignored) {}
                }
            }
        }));
        controls.addView(makeMediaButton(item.isPlaying ? "pause" : "play", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                scheduleAutoCollapse(8000L);
                if (item.mediaController != null) {
                    try {
                        if (item.isPlaying) item.mediaController.getTransportControls().pause();
                        else item.mediaController.getTransportControls().play();
                    } catch (Throwable ignored) {}
                } else {
                    item.isPlaying = !item.isPlaying;
                    bindExpandedContent(item);
                    bindCompactContent(item);
                }
            }
        }));
        controls.addView(makeMediaButton("next", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                scheduleAutoCollapse(8000L);
                if (item.mediaController != null) {
                    try { item.mediaController.getTransportControls().skipToNext(); } catch (Throwable ignored) {}
                }
            }
        }));

        expandedLayout.addView(controls, ctrlLp);
    }

    private View makeMediaButton(final String kind, View.OnClickListener listener) {
        FrameLayout btn = new FrameLayout(ctx);
        int sz = kind.equals("play") || kind.equals("pause") ? dp(44) : dp(38);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(sz, sz);
        lp.leftMargin = dp(16);
        lp.rightMargin = dp(16);
        btn.setLayoutParams(lp);

        GradientDrawable bg = new GradientDrawable();
        bg.setShape(GradientDrawable.OVAL);
        bg.setColor(kind.equals("play") || kind.equals("pause") ? 0x26FFFFFF : 0x12FFFFFF);
        btn.setBackground(bg);

        View icon = new View(ctx) {
            private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
            private final Path path = new Path();
            @Override
            protected void onDraw(Canvas c) {
                p.setColor(0xFFFFFFFF);
                p.setStyle(Paint.Style.FILL);
                float w = getWidth(), h = getHeight();
                if ("pause".equals(kind)) {
                    float bw = w * 0.19f;
                    c.drawRoundRect(w * 0.25f, h * 0.22f, w * 0.25f + bw, h * 0.78f, bw * 0.4f, bw * 0.4f, p);
                    c.drawRoundRect(w * 0.75f - bw, h * 0.22f, w * 0.75f, h * 0.78f, bw * 0.4f, bw * 0.4f, p);
                } else if ("play".equals(kind)) {
                    path.reset();
                    path.moveTo(w * 0.34f, h * 0.22f);
                    path.lineTo(w * 0.78f, h * 0.50f);
                    path.lineTo(w * 0.34f, h * 0.78f);
                    path.close();
                    c.drawPath(path, p);
                } else if ("prev".equals(kind)) {
                    c.drawRect(w * 0.24f, h * 0.26f, w * 0.33f, h * 0.74f, p);
                    path.reset();
                    path.moveTo(w * 0.74f, h * 0.26f);
                    path.lineTo(w * 0.37f, h * 0.50f);
                    path.lineTo(w * 0.74f, h * 0.74f);
                    path.close();
                    c.drawPath(path, p);
                } else {
                    c.drawRect(w * 0.67f, h * 0.26f, w * 0.76f, h * 0.74f, p);
                    path.reset();
                    path.moveTo(w * 0.26f, h * 0.26f);
                    path.lineTo(w * 0.63f, h * 0.50f);
                    path.lineTo(w * 0.26f, h * 0.74f);
                    path.close();
                    c.drawPath(path, p);
                }
            }
        };
        FrameLayout.LayoutParams ilp = new FrameLayout.LayoutParams(dp(22), dp(22));
        ilp.gravity = Gravity.CENTER;
        btn.addView(icon, ilp);
        btn.setOnClickListener(listener);
        return btn;
    }

    private void buildExpandedNotification(final IslandItem item) {
        LinearLayout row = new LinearLayout(ctx);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { launchItemApp(item); }
        });

        ImageView icon = new ImageView(ctx);
        icon.setScaleType(ImageView.ScaleType.CENTER_CROP);
        icon.setClipToOutline(true);
        icon.setOutlineProvider(new ViewOutlineProvider() {
            @Override
            public void getOutline(View view, Outline outline) {
                outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), dp(12));
            }
        });
        if (item.artwork != null) icon.setImageBitmap(item.artwork);
        else if (item.iconDrawable != null) icon.setImageDrawable(item.iconDrawable);
        else icon.setImageBitmap(createBadgeBitmap(item));
        row.addView(icon, new LinearLayout.LayoutParams(dp(40), dp(40)));

        LinearLayout texts = new LinearLayout(ctx);
        texts.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        tlp.leftMargin = dp(12);

        LinearLayout headerLine = new LinearLayout(ctx);
        headerLine.setOrientation(LinearLayout.HORIZONTAL);
        headerLine.setGravity(Gravity.CENTER_VERTICAL);

        TextView titleTv = new TextView(ctx);
        titleTv.setText(TextUtils.isEmpty(item.title) ? (item.appLabel != null ? item.appLabel : "新通知") : item.title);
        titleTv.setTextColor(0xFFFFFFFF);
        titleTv.setTextSize(14f);
        titleTv.setTypeface(Typeface.DEFAULT_BOLD);
        titleTv.setSingleLine(true);
        titleTv.setEllipsize(TextUtils.TruncateAt.END);
        headerLine.addView(titleTv, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        if (!TextUtils.isEmpty(item.appLabel)) {
            TextView badge = new TextView(ctx);
            badge.setText(item.appLabel);
            badge.setTextColor(item.accentColor);
            badge.setTextSize(11f);
            badge.setPadding(dp(7), dp(2), dp(7), dp(2));
            GradientDrawable bbg = new GradientDrawable();
            bbg.setCornerRadius(dp(10));
            bbg.setColor((item.accentColor & 0x00FFFFFF) | 0x26000000);
            badge.setBackground(bbg);
            LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            blp.leftMargin = dp(6);
            headerLine.addView(badge, blp);
        }
        texts.addView(headerLine);

        if (!TextUtils.isEmpty(item.subtitle)) {
            TextView bodyTv = new TextView(ctx);
            bodyTv.setText(item.subtitle);
            bodyTv.setTextColor(0xCCFFFFFF);
            bodyTv.setTextSize(12.5f);
            bodyTv.setMaxLines(3);
            bodyTv.setEllipsize(TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            blp.topMargin = dp(3);
            texts.addView(bodyTv, blp);
        }

        row.addView(texts, tlp);
        expandedLayout.addView(row, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        if (item.progress >= 0 || item.indeterminate) {
            ProgressBar pb = new ProgressBar(ctx, null, android.R.attr.progressBarStyleHorizontal);
            pb.setIndeterminate(item.indeterminate);
            if (!item.indeterminate) {
                pb.setMax(100);
                pb.setProgress(Math.max(0, Math.min(100, item.progress)));
            }
            pb.setProgressTintList(android.content.res.ColorStateList.valueOf(item.accentColor));
            pb.setProgressBackgroundTintList(android.content.res.ColorStateList.valueOf(0x33FFFFFF));
            LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(6));
            plp.topMargin = dp(10);
            expandedLayout.addView(pb, plp);
        }

        addUnifiedActionsRow(item);
    }

    private void buildExpandedCharging(IslandItem item) {
        LinearLayout top = new LinearLayout(ctx);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);

        TextView left = new TextView(ctx);
        left.setText(item.isFastCharge ? "⚡ TurboPower 闪充中" : "⚡ 正在充电");
        left.setTextColor(item.accentColor);
        left.setTextSize(14f);
        left.setTypeface(Typeface.DEFAULT_BOLD);
        top.addView(left, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView pct = new TextView(ctx);
        pct.setText(item.batteryPercent + "%");
        pct.setTextColor(0xFFFFFFFF);
        pct.setTextSize(18f);
        pct.setTypeface(Typeface.DEFAULT_BOLD);
        top.addView(pct);
        expandedLayout.addView(top);

        ProgressBar pb = new ProgressBar(ctx, null, android.R.attr.progressBarStyleHorizontal);
        pb.setMax(100);
        pb.setProgress(Math.max(0, Math.min(100, item.batteryPercent)));
        pb.setProgressTintList(android.content.res.ColorStateList.valueOf(item.accentColor));
        pb.setProgressBackgroundTintList(android.content.res.ColorStateList.valueOf(0x33FFFFFF));
        LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(7));
        plp.topMargin = dp(10);
        expandedLayout.addView(pb, plp);

        if (!TextUtils.isEmpty(item.subtitle)) {
            TextView sub = new TextView(ctx);
            sub.setText(item.subtitle);
            sub.setTextColor(0x99FFFFFF);
            sub.setTextSize(12f);
            LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            slp.topMargin = dp(6);
            expandedLayout.addView(sub, slp);
        }
    }

    private void buildExpandedBluetooth(IslandItem item) {
        LinearLayout row = new LinearLayout(ctx);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);

        ImageView icon = new ImageView(ctx);
        icon.setImageBitmap(createBadgeBitmap(item));
        row.addView(icon, new LinearLayout.LayoutParams(dp(40), dp(40)));

        LinearLayout texts = new LinearLayout(ctx);
        texts.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        tlp.leftMargin = dp(12);

        TextView title = new TextView(ctx);
        title.setText(TextUtils.isEmpty(item.title) ? "蓝牙音频已连接" : item.title);
        title.setTextColor(0xFFFFFFFF);
        title.setTextSize(14f);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setSingleLine(true);
        title.setEllipsize(TextUtils.TruncateAt.END);
        texts.addView(title);

        TextView sub = new TextView(ctx);
        sub.setText(TextUtils.isEmpty(item.subtitle) ? "已连接" : item.subtitle);
        sub.setTextColor(0x99FFFFFF);
        sub.setTextSize(12f);
        texts.addView(sub);
        row.addView(texts, tlp);

        if (item.batteryPercent >= 0) {
            RingProgressView ring = new RingProgressView(ctx);
            ring.setProgress(item.batteryPercent, item.batteryPercent <= 20 ? 0xFFF87171 : 0xFF34D399);
            row.addView(ring, new LinearLayout.LayoutParams(dp(40), dp(40)));
        }
        expandedLayout.addView(row);
    }

    private void buildExpandedRinger(IslandItem item) {
        LinearLayout row = new LinearLayout(ctx);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);

        ImageView icon = new ImageView(ctx);
        icon.setImageBitmap(createBadgeBitmap(item));
        row.addView(icon, new LinearLayout.LayoutParams(dp(34), dp(34)));

        TextView tv = new TextView(ctx);
        tv.setText(TextUtils.isEmpty(item.title) ? "响铃模式已切换" : item.title);
        tv.setTextColor(0xFFFFFFFF);
        tv.setTextSize(14f);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        lp.leftMargin = dp(12);
        row.addView(tv, lp);
        expandedLayout.addView(row);
    }

    private TextView makeActionChip(String label, int textColor, View.OnClickListener listener) {
        TextView tv = new TextView(ctx);
        tv.setText(label);
        tv.setTextColor(textColor);
        tv.setTextSize(12f);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        tv.setPadding(dp(12), dp(6), dp(12), dp(6));
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(14));
        bg.setColor(0x1EFFFFFF);
        tv.setBackground(bg);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.leftMargin = dp(8);
        tv.setLayoutParams(lp);
        tv.setOnClickListener(listener);
        return tv;
    }

    private void updateMusicProgressViews() {
        if (currentItem == null || expandedMusicBar == null || currentItem.durationMs <= 0) return;
        long pos = currentItem.positionMs;
        if (currentItem.mediaController != null) {
            try {
                android.media.session.PlaybackState st = currentItem.mediaController.getPlaybackState();
                if (st != null) {
                    pos = st.getPosition();
                    if (st.getState() == android.media.session.PlaybackState.STATE_PLAYING) {
                        long delta = SystemClock.elapsedRealtime() - st.getLastPositionUpdateTime();
                        pos += (long) (delta * st.getPlaybackSpeed());
                    }
                }
            } catch (Throwable ignored) {}
        }
        pos = Math.max(0L, Math.min(currentItem.durationMs, pos));
        int permille = (int) ((pos * 1000L) / currentItem.durationMs);
        expandedMusicBar.setProgress(permille);
        if (expandedMusicTimeLeft != null) expandedMusicTimeLeft.setText(RemoteViewsExtractor.formatDurationMs(pos));
        if (expandedMusicTimeRight != null) expandedMusicTimeRight.setText(RemoteViewsExtractor.formatDurationMs(currentItem.durationMs));
    }

    private void launchItemApp(IslandItem item) {
        try {
            if (item.contentIntent != null) {
                item.contentIntent.send();
            } else if (item.mediaController != null) {
                PendingIntent pi = item.mediaController.getSessionActivity();
                if (pi != null) {
                    pi.send();
                } else if (!TextUtils.isEmpty(item.packageName)) {
                    Intent li = ctx.getPackageManager().getLaunchIntentForPackage(item.packageName);
                    if (li != null) {
                        li.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                        ctx.startActivity(li);
                    }
                }
            } else if (!TextUtils.isEmpty(item.packageName)) {
                Intent li = ctx.getPackageManager().getLaunchIntentForPackage(item.packageName);
                if (li != null) {
                    li.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    ctx.startActivity(li);
                }
            }
        } catch (Throwable t) {
            Log.w(TAG, "launchItemApp failed", t);
        }
        setExpanded(false, true);
    }

    private void animateToCurrentState(boolean animate) {
        if (!visible || currentItem == null) return;
        int screenW = ctx.getResources().getDisplayMetrics().widthPixels;
        float targetW;
        float targetH;
        float targetR;

        if (expanded) {
            targetW = Math.min(dp(360), screenW - dp(24));
            int wSpec = View.MeasureSpec.makeMeasureSpec((int) targetW, View.MeasureSpec.EXACTLY);
            int hSpec = View.MeasureSpec.makeMeasureSpec(dp(320), View.MeasureSpec.AT_MOST);
            expandedLayout.measure(wSpec, hSpec);
            targetH = Math.max(dp(96), expandedLayout.getMeasuredHeight());
            targetR = dp(28);
        } else {
            float scale = Math.max(0.55f, Math.min(1.0f, config.widthScalePct / 100f));
            int iconDp = Math.max(16, config.compactHeightDp - 11);
            int leftSlotDp = 6 + iconDp + 4;
            int rightSlotDp = 24;
            int oldBaseW = 158;
            if (currentItem.type == IslandItem.TYPE_TIMER || currentItem.type == IslandItem.TYPE_RECORDING) {
                rightSlotDp = 42;
                oldBaseW = 184;
            } else if (currentItem.type != IslandItem.TYPE_MUSIC && !TextUtils.isEmpty(currentItem.compactRightText)) {
                int len = Math.min(5, currentItem.compactRightText.length());
                rightSlotDp = 12 + len * 7;
                oldBaseW = 158 + len * 9;
            }
            int minSafeW = config.cutoutGapDp + 2 * Math.max(leftSlotDp, rightSlotDp);
            int scaledOldW = Math.round(oldBaseW * scale);
            int finalDp = Math.max(98, Math.min(210, Math.max(minSafeW, scaledOldW)));
            targetW = dp(finalDp);
            targetH = dp(config.compactHeightDp);
            targetR = targetH * 0.5f;
        }

        if (!animate) {
            if (sizeAnimator != null) {
                sizeAnimator.cancel();
                sizeAnimator = null;
            }
            expandedLayout.animate().cancel();
            compactLayout.animate().cancel();
            applySize(targetW, targetH, targetR);
            if (expanded) expandedLayout.setAlpha(1f);
            else compactLayout.setAlpha(1f);
            return;
        }

        animateSize(targetW, targetH, targetR, expanded, null);
        expandedLayout.animate().cancel();
        compactLayout.animate().cancel();
        if (expanded) {
            expandedLayout.animate().alpha(1f).setStartDelay(90).setDuration(190).start();
        } else {
            compactLayout.animate().alpha(1f).setStartDelay(60).setDuration(160).start();
        }
    }

    private void animateSize(final float targetW, final float targetH, final float targetR, final boolean springOut, final Runnable onEnd) {
        if (sizeAnimator != null) {
            sizeAnimator.cancel();
            sizeAnimator = null;
        }
        final float startW = currentWidthPx > 0 ? currentWidthPx : dp(108);
        final float startH = currentHeightPx > 0 ? currentHeightPx : dp(config.compactHeightDp);
        final float startR = currentRadiusPx > 0 ? currentRadiusPx : startH * 0.5f;
        final int screenW = ctx.getResources().getDisplayMetrics().widthPixels;
        final float maxAllowedW = Math.max(targetW, screenW - dp(16));

        // Only needed in WRAP_CONTENT fallback mode; fixed-surface mode performs 0 relayoutWindow calls.
        final boolean useFallbackMinSize = !supportsInternalInsets;
        if (useFallbackMinSize) {
            int maxW = Math.round(Math.max(startW, targetW)) + dp(16);
            int maxH = Math.round(Math.max(startH, targetH)) + dp(config.topMarginDp + 10);
            rootWrapper.setMinimumWidth(maxW);
            rootWrapper.setMinimumHeight(maxH);
        }

        final ValueAnimator anim = ValueAnimator.ofFloat(0f, 1f);
        sizeAnimator = anim;
        anim.setDuration(springOut ? 340L : 250L);
        anim.setInterpolator(springOut
                ? new PathInterpolator(0.22f, 1.08f, 0.36f, 1f)
                : new PathInterpolator(0.4f, 0f, 0.2f, 1f));
        anim.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override
            public void onAnimationUpdate(ValueAnimator animation) {
                float f = (Float) animation.getAnimatedValue();
                float w = startW + (targetW - startW) * f;
                float h = startH + (targetH - startH) * f;
                float r = startR + (targetR - startR) * f;
                if (w > maxAllowedW) w = maxAllowedW;
                applySize(w, h, r);
            }
        });
        anim.addListener(new AnimatorListenerAdapter() {
            private boolean canceled = false;

            @Override
            public void onAnimationCancel(Animator animation) {
                canceled = true;
            }

            @Override
            public void onAnimationEnd(Animator animation) {
                if (sizeAnimator == anim) {
                    sizeAnimator = null;
                }
                if (canceled) {
                    return;
                }
                applySize(targetW, targetH, targetR);
                if (useFallbackMinSize) {
                    rootWrapper.setMinimumWidth(0);
                    rootWrapper.setMinimumHeight(0);
                    rootWrapper.requestLayout();
                }
                if (onEnd != null) onEnd.run();
            }
        });
        anim.start();
    }

    private void applySize(float w, float h, float r) {
        currentWidthPx = Math.max(dp(36), w);
        currentHeightPx = Math.max(dp(24), h);
        currentRadiusPx = Math.max(dp(12), r);

        int screenW = ctx.getResources().getDisplayMetrics().widthPixels;
        int roundedW = Math.round(currentWidthPx);
        // Align width parity with screenW so centered left/right edges move symmetrically (zero 1px wobble).
        if ((roundedW & 1) != (screenW & 1)) {
            roundedW += 1;
        }
        int roundedH = Math.round(currentHeightPx);

        ViewGroup.LayoutParams lp = pillContainer.getLayoutParams();
        if (lp.width != roundedW || lp.height != roundedH) {
            lp.width = roundedW;
            lp.height = roundedH;
            pillContainer.setLayoutParams(lp);
        }
        pillBg.setCornerRadius(currentRadiusPx);
        pillContainer.invalidateOutline();
    }

    private Bitmap createBadgeBitmap(IslandItem item) {
        int sz = dp(32);
        Bitmap bmp = Bitmap.createBitmap(sz, sz, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(bmp);
        Paint bg = new Paint(Paint.ANTI_ALIAS_FLAG);
        bg.setColor((item.accentColor & 0x00FFFFFF) | 0xFF000000);
        c.drawCircle(sz * 0.5f, sz * 0.5f, sz * 0.5f, bg);

        Paint fg = new Paint(Paint.ANTI_ALIAS_FLAG);
        fg.setColor(0xFFFFFFFF);
        fg.setTextAlign(Paint.Align.CENTER);
        fg.setFakeBoldText(true);
        fg.setTextSize(sz * 0.46f);

        String glyph = "•";
        if (item.type == IslandItem.TYPE_MUSIC) glyph = "♪";
        else if (item.type == IslandItem.TYPE_TIMER) glyph = item.isCountDown ? "⏳" : "⏱";
        else if (item.type == IslandItem.TYPE_RECORDING) glyph = "●";
        else if (item.type == IslandItem.TYPE_CHARGING) glyph = "⚡";
        else if (item.type == IslandItem.TYPE_BLUETOOTH) glyph = "B";
        else if (item.type == IslandItem.TYPE_RINGER) {
            glyph = item.ringerMode == AudioManager.RINGER_MODE_SILENT ? "×"
                    : (item.ringerMode == AudioManager.RINGER_MODE_VIBRATE ? "~" : "♪");
        } else if (!TextUtils.isEmpty(item.badgeText)) {
            glyph = item.badgeText.substring(0, 1);
        } else if (!TextUtils.isEmpty(item.appLabel)) {
            glyph = item.appLabel.substring(0, 1);
        }

        Paint.FontMetrics fm = fg.getFontMetrics();
        float cy = sz * 0.5f - (fm.ascent + fm.descent) * 0.5f;
        c.drawText(glyph, sz * 0.5f, cy, fg);
        return bmp;
    }

    public static int extractAccentColor(Bitmap bmp, int fallback) {
        if (bmp == null || bmp.isRecycled()) return fallback;
        try {
            int w = bmp.getWidth();
            int h = bmp.getHeight();
            int stepX = Math.max(1, w / 8);
            int stepY = Math.max(1, h / 8);
            float[] hsv = new float[3];
            int bestColor = fallback;
            float bestScore = -1f;
            for (int y = stepY; y < h; y += stepY) {
                for (int x = stepX; x < w; x += stepX) {
                    int px = bmp.getPixel(x, y);
                    if (Color.alpha(px) < 128) continue;
                    Color.colorToHSV(px, hsv);
                    float score = hsv[1] * hsv[2];
                    if (hsv[2] > 0.35f && score > bestScore) {
                        bestScore = score;
                        hsv[1] = Math.max(0.45f, Math.min(0.85f, hsv[1]));
                        hsv[2] = Math.max(0.68f, Math.min(0.95f, hsv[2]));
                        bestColor = Color.HSVToColor(hsv);
                    }
                }
            }
            return bestColor;
        } catch (Throwable ignored) {
            return fallback;
        }
    }
}
