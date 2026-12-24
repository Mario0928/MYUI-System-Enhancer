package com.mario.myuienhance.screenshot;

import android.app.ActivityManager;
import android.app.Application;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.Process;
import android.os.SystemClock;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.provider.Settings;
import android.telephony.TelephonyManager;
import android.util.Log;
import android.view.InputEvent;
import android.view.MotionEvent;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;

import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import de.robv.android.xposed.callbacks.XC_LoadPackage;

/**
 * myui系统增强 - Moto 三指下拉截屏 Hook (作用域: com.motorola.actions)
 * 作者: Mario
 */
public final class ThreeFingerSwipeHook implements IXposedHookLoadPackage {
    private static final String TAG = "MYUI-3FSwipe";
    private static final String CHANNEL_NAME = "moto_actions_input_channel";
    private static final String TAKE_SCREENSHOT_SVC =
            "com.motorola.actions.features.quickscreenshot.service.TakeScreenshotService";
    private static final String QUICK_SCREENSHOT_SVC =
            "com.motorola.actions.features.quickscreenshot.service.QuickScreenshotService";
    private static final String ACTION_TAKE_SCREENSHOT = "TAKE_SCREENSHOT_ACTION";
    private static final String EXTRA_FROM_SWIPE = "com.mario.myuienhance.FROM_SWIPE";
    private static final String SETTING_ENABLED = "actions_quick_screenshot_enabled";
    private static final String SETTING_BLOCKED_APPS = "actions_quick_screenshot_blocked_apps";

    private static final int STATE_IDLE = 0;
    private static final int STATE_WAIT_3 = 1;
    private static final int STATE_TRACK_3 = 2;
    private static final int STATE_DONE = 3;

    private static final long MAX_SWIPE_DURATION_MS = 1200L;
    private static final long COOLDOWN_MS = 900L;
    private static final long HOLD_SUPPRESS_WINDOW_MS = 3200L;

    private static final Object LOCK = new Object();
    private static volatile SwipeConfig sConfig = new SwipeConfig();
    private static volatile Context sAppContext;
    private static volatile Object sInputMonitorWrap;
    private static volatile boolean sIpcRegistered = false;
    private static volatile Handler sMainHandler;

    private static int sState = STATE_IDLE;
    private static int sMaxPointers = 0;
    private static long sFirstDownMs = 0L;
    private static long sThreeFingerStartMs = 0L;
    private static final int[] sIds = new int[3];
    private static final float[] sBaseX = new float[3];
    private static final float[] sBaseY = new float[3];
    private static long sLastTriggerMs = 0L;
    private static volatile long sLastThreeFingerEventMs = 0L;

    private static volatile int sSwipeCount = 0;
    private static volatile int sBlockedHoldCount = 0;
    private static volatile String sLastTriggerInfo = "尚无记录";

    @Override
    public void handleLoadPackage(XC_LoadPackage.LoadPackageParam lpparam) {
        if (lpparam == null || !SwipeConfig.TARGET_PKG.equals(lpparam.packageName)) return;

        int userId = Process.myUid() / 100000;
        if (userId != 0) {
            Log.i(TAG, "Skipping non-primary userId=" + userId);
            return;
        }

        XposedBridge.log(TAG + ": hooking com.motorola.actions (uid=" + Process.myUid() + ")");
        ClassLoader cl = lpparam.classLoader;

        hookAppLifecycle(cl);
        hookInputMonitorCapture(cl);
        hookInputEventReceiver(cl);
        hookTakeScreenshotService(cl);
        hookConflictDialogBlock(cl);
    }

    private void hookAppLifecycle(ClassLoader cl) {
        try {
            XposedHelpers.findAndHookMethod(Application.class, "onCreate", new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    if (param.thisObject instanceof Context) {
                        ensureRuntimeInitialized((Context) param.thisObject);
                    }
                }
            });
        } catch (Throwable t) {
            Log.w(TAG, "hook Application.onCreate failed: " + t.getMessage());
        }

        try {
            Class<?> qsSvc = XposedHelpers.findClass(QUICK_SCREENSHOT_SVC, cl);
            XposedHelpers.findAndHookMethod(qsSvc, "onCreate", new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    if (param.thisObject instanceof Context) {
                        ensureRuntimeInitialized((Context) param.thisObject);
                    }
                }
            });
            Log.i(TAG, "Hooked QuickScreenshotService.onCreate");
        } catch (Throwable t) {
            Log.w(TAG, "hook QuickScreenshotService failed: " + t.getMessage());
        }
    }

    private static void ensureRuntimeInitialized(Context ctx) {
        if (ctx == null) return;
        Context app = ctx.getApplicationContext();
        if (app == null) app = ctx;
        sAppContext = app;
        if (sMainHandler == null) {
            sMainHandler = new Handler(Looper.getMainLooper());
        }
        if (sIpcRegistered) return;
        sIpcRegistered = true;

        sConfig = SwipeConfig.load(app);
        final Context fApp = app;

        BroadcastReceiver rx = new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                if (intent == null || intent.getAction() == null) return;
                String act = intent.getAction();
                if (SwipeConfig.ACTION_PING.equals(act)) {
                    sendPong(fApp);
                } else if (SwipeConfig.ACTION_CONFIG.equals(act)) {
                    String json = intent.getStringExtra(SwipeConfig.KEY_JSON);
                    if (json != null && !json.isEmpty()) {
                        sConfig = SwipeConfig.fromJson(json);
                        sConfig.save(fApp);
                    }
                    sendPong(fApp);
                } else if (SwipeConfig.ACTION_TEST_SCREENSHOT.equals(act)) {
                    triggerNativeScreenshot(fApp, "手动测试");
                    sendPong(fApp);
                }
            }
        };

        IntentFilter filter = new IntentFilter();
        filter.addAction(SwipeConfig.ACTION_PING);
        filter.addAction(SwipeConfig.ACTION_CONFIG);
        filter.addAction(SwipeConfig.ACTION_TEST_SCREENSHOT);
        try {
            if (Build.VERSION.SDK_INT >= 33) {
                app.registerReceiver(rx, filter, Context.RECEIVER_EXPORTED);
            } else {
                app.registerReceiver(rx, filter);
            }
            Log.i(TAG, "IPC receiver ready inside com.motorola.actions");
        } catch (Throwable t) {
            Log.e(TAG, "registerReceiver failed", t);
        }
    }

    private static void sendPong(Context ctx) {
        if (ctx == null) return;
        try {
            Intent pong = new Intent(SwipeConfig.ACTION_PONG);
            pong.setPackage(SwipeConfig.MODULE_PKG);
            pong.putExtra(SwipeConfig.KEY_JSON, sConfig.toJson());
            pong.putExtra("monitorReady", sInputMonitorWrap != null);
            pong.putExtra("nativeEnabled", isMotoQuickScreenshotEnabled(ctx));
            pong.putExtra("swipeCount", sSwipeCount);
            pong.putExtra("blockedHoldCount", sBlockedHoldCount);
            pong.putExtra("lastTriggerInfo", sLastTriggerInfo);
            ctx.sendBroadcast(pong);
        } catch (Throwable ignored) {}
    }

    private void hookInputMonitorCapture(ClassLoader cl) {
        try {
            Class<?> proxyCls = XposedHelpers.findClass("motorola.proxy.input.InputManager_proxy", cl);
            XposedBridge.hookAllMethods(proxyCls, "monitorGestureInput", new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    try {
                        Object res = param.getResult();
                        if (res == null) return;
                        if (param.args != null && param.args.length >= 2) {
                            if (param.args[0] instanceof Context) {
                                ensureRuntimeInitialized((Context) param.args[0]);
                            }
                            if (CHANNEL_NAME.equals(param.args[1])) {
                                sInputMonitorWrap = res;
                                Log.i(TAG, "Captured InputMonitor_wrap for " + CHANNEL_NAME);
                            }
                        }
                    } catch (Throwable ignored) {}
                }
            });
            Log.i(TAG, "Hooked InputManager_proxy.monitorGestureInput");
        } catch (Throwable t) {
            try {
                Class<?> wrapCls = XposedHelpers.findClass("motorola.wrap.android.view.InputMonitor_wrap", cl);
                XposedBridge.hookAllConstructors(wrapCls, new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        if (param.thisObject != null) {
                            sInputMonitorWrap = param.thisObject;
                        }
                    }
                });
            } catch (Throwable ignored) {}
        }
    }

    private void hookInputEventReceiver(ClassLoader cl) {
        boolean hooked = false;
        try {
            Class<?> rxInner = XposedHelpers.findClass("motorola.wrap.android.view.InputEventReceiver_wrap$1", cl);
            XposedHelpers.findAndHookMethod(rxInner, "onInputEvent", InputEvent.class, new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    if (param.args != null && param.args.length > 0 && param.args[0] instanceof MotionEvent) {
                        onMotionEvent((MotionEvent) param.args[0]);
                    }
                }
            });
            hooked = true;
            Log.i(TAG, "Hooked InputEventReceiver_wrap$1.onInputEvent");
        } catch (Throwable t) {
            Log.w(TAG, "InputEventReceiver_wrap$1 hook failed: " + t.getMessage());
        }

        if (!hooked) {
            try {
                Class<?> rxBase = XposedHelpers.findClass("motorola.wrap.android.view.InputEventReceiver_wrap", cl);
                XposedHelpers.findAndHookMethod(rxBase, "onInputEvent", InputEvent.class, new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) {
                        if (param.args != null && param.args.length > 0 && param.args[0] instanceof MotionEvent) {
                            onMotionEvent((MotionEvent) param.args[0]);
                        }
                    }
                });
            } catch (Throwable t) {
                Log.e(TAG, "Failed to hook InputEventReceiver_wrap", t);
            }
        }
    }

    private void hookTakeScreenshotService(ClassLoader cl) {
        try {
            Class<?> svcCls = XposedHelpers.findClass(TAKE_SCREENSHOT_SVC, cl);
            XposedHelpers.findAndHookMethod(svcCls, "onHandleIntent", Intent.class, new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    if (param.thisObject instanceof Context) {
                        ensureRuntimeInitialized((Context) param.thisObject);
                    }
                    SwipeConfig cfg = sConfig;
                    if (!cfg.enabled || !cfg.disableOriginalHold) return;
                    Intent intent = (param.args != null && param.args.length > 0 && param.args[0] instanceof Intent)
                            ? (Intent) param.args[0] : null;
                    if (intent == null || !ACTION_TAKE_SCREENSHOT.equals(intent.getAction())) return;
                    if (intent.getBooleanExtra(EXTRA_FROM_SWIPE, false)) return;
                    long dt = SystemClock.uptimeMillis() - sLastThreeFingerEventMs;
                    if (dt >= 0L && dt <= HOLD_SUPPRESS_WINDOW_MS) {
                        sBlockedHoldCount++;
                        param.setResult(null);
                    }
                }
            });
            Log.i(TAG, "Hooked TakeScreenshotService.onHandleIntent");
        } catch (Throwable t) {
            Log.e(TAG, "Failed to hook TakeScreenshotService", t);
        }
    }

    private void hookConflictDialogBlock(ClassLoader cl) {
        try {
            XposedBridge.hookAllMethods(android.content.ContextWrapper.class, "startActivity", new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    SwipeConfig cfg = sConfig;
                    if (!cfg.enabled || !cfg.disableOriginalHold) return;
                    if (param.args != null && param.args.length > 0 && param.args[0] instanceof Intent) {
                        Intent i = (Intent) param.args[0];
                        ComponentName cn = i.getComponent();
                        if (cn != null && cn.getClassName().contains("QuickScreenshotConflictActivity")) {
                            param.setResult(null);
                        }
                    }
                }
            });
        } catch (Throwable ignored) {}
    }

    private static void onMotionEvent(MotionEvent ev) {
        SwipeConfig cfg = sConfig;
        if (!cfg.enabled || ev == null) return;

        int action = ev.getActionMasked();
        int count = ev.getPointerCount();
        long now = ev.getEventTime();
        if (now <= 0L) now = SystemClock.uptimeMillis();

        if (count >= 3) {
            sLastThreeFingerEventMs = SystemClock.uptimeMillis();
        }

        synchronized (LOCK) {
            switch (action) {
                case MotionEvent.ACTION_DOWN:
                    sState = STATE_WAIT_3;
                    sMaxPointers = 1;
                    sFirstDownMs = now;
                    sThreeFingerStartMs = 0L;
                    break;
                case MotionEvent.ACTION_POINTER_DOWN:
                    if (count > sMaxPointers) sMaxPointers = count;
                    if (sState == STATE_DONE) break;
                    if (count > 3) {
                        sState = STATE_DONE;
                        break;
                    }
                    if (count == 3 && sState == STATE_WAIT_3) {
                        if (now - sFirstDownMs > SwipeConfig.clampJoinMs(cfg.maxJoinMs)) {
                            sState = STATE_DONE;
                            break;
                        }
                        if (hasStylusPointer(ev)) {
                            sState = STATE_DONE;
                            break;
                        }
                        for (int i = 0; i < 3; i++) {
                            sIds[i] = ev.getPointerId(i);
                            sBaseX[i] = ev.getX(i);
                            sBaseY[i] = ev.getY(i);
                        }
                        sThreeFingerStartMs = now;
                        sState = STATE_TRACK_3;
                    }
                    break;
                case MotionEvent.ACTION_MOVE:
                    if (sState == STATE_TRACK_3) {
                        if (count != 3) {
                            sState = STATE_DONE;
                            break;
                        }
                        evaluateSwipeLocked(ev, now, cfg);
                    }
                    break;
                case MotionEvent.ACTION_POINTER_UP:
                    if (sState == STATE_TRACK_3 && count == 3) {
                        evaluateSwipeLocked(ev, now, cfg);
                    }
                    if (count - 1 < 3) {
                        sState = STATE_DONE;
                    }
                    break;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    sState = STATE_IDLE;
                    sMaxPointers = 0;
                    break;
            }
        }
    }

    private static void evaluateSwipeLocked(MotionEvent ev, long now, SwipeConfig cfg) {
        if (now - sThreeFingerStartMs > MAX_SWIPE_DURATION_MS) {
            sState = STATE_DONE;
            return;
        }
        Context ctx = sAppContext;
        if (ctx == null) return;

        float density = 2.625f;
        try {
            density = ctx.getResources().getDisplayMetrics().density;
        } catch (Throwable ignored) {}

        float thresholdPx = SwipeConfig.clampDistanceDp(cfg.swipeDistanceDp) * density;
        float minEachPx = thresholdPx * 0.60f;

        float sumDy = 0f;
        float sumAbsDx = 0f;
        float minDy = Float.MAX_VALUE;

        for (int i = 0; i < 3; i++) {
            int idx = ev.findPointerIndex(sIds[i]);
            if (idx < 0) {
                sState = STATE_DONE;
                return;
            }
            float dx = ev.getX(idx) - sBaseX[i];
            float dy = ev.getY(idx) - sBaseY[i];
            sumDy += dy;
            sumAbsDx += Math.abs(dx);
            if (dy < minDy) minDy = dy;
        }

        float avgDy = sumDy / 3f;
        float avgAbsDx = sumAbsDx / 3f;

        if (avgDy < -thresholdPx * 0.5f) {
            sState = STATE_DONE;
            return;
        }

        if (avgDy >= thresholdPx && minDy >= minEachPx && avgDy > avgAbsDx * 1.4f) {
            long uptimeNow = SystemClock.uptimeMillis();
            if (uptimeNow - sLastTriggerMs < COOLDOWN_MS) {
                sState = STATE_DONE;
                return;
            }
            sState = STATE_DONE;
            if (!isConditionAllowed(ctx, cfg)) return;
            sLastTriggerMs = uptimeNow;

            if (cfg.pilferPointers) pilferUnderlyingTouch();
            if (cfg.vibrateOnTrigger) vibrateLight(ctx);
            triggerNativeScreenshot(ctx, String.format(Locale.US, "下拉 %.0fdp", avgDy / density));
        }
    }

    private static boolean hasStylusPointer(MotionEvent ev) {
        int n = ev.getPointerCount();
        for (int i = 0; i < n; i++) {
            int tt = ev.getToolType(i);
            if (tt == MotionEvent.TOOL_TYPE_STYLUS || tt == MotionEvent.TOOL_TYPE_ERASER) return true;
        }
        return false;
    }

    private static boolean isConditionAllowed(Context ctx, SwipeConfig cfg) {
        try {
            if (cfg.skipDuringCall) {
                TelephonyManager tm = (TelephonyManager) ctx.getSystemService(Context.TELEPHONY_SERVICE);
                if (tm != null && tm.getCallState() != TelephonyManager.CALL_STATE_IDLE) return false;
            }
        } catch (Throwable ignored) {}

        try {
            if (cfg.respectBlockedApps) {
                String blocked = Settings.Secure.getString(ctx.getContentResolver(), SETTING_BLOCKED_APPS);
                if (blocked != null && !blocked.isEmpty()) {
                    String fgPkg = getForegroundPackage(ctx);
                    if (fgPkg != null && !fgPkg.isEmpty()) {
                        for (String p : blocked.split(",")) {
                            if (fgPkg.equals(p.trim())) return false;
                        }
                    }
                }
            }
        } catch (Throwable ignored) {}

        return true;
    }

    @SuppressWarnings("deprecation")
    private static String getForegroundPackage(Context ctx) {
        try {
            ActivityManager am = (ActivityManager) ctx.getSystemService(Context.ACTIVITY_SERVICE);
            if (am != null) {
                List<ActivityManager.RunningTaskInfo> tasks = am.getRunningTasks(1);
                if (tasks != null && !tasks.isEmpty() && tasks.get(0).topActivity != null) {
                    return tasks.get(0).topActivity.getPackageName();
                }
            }
        } catch (Throwable ignored) {}
        return null;
    }

    private static boolean isMotoQuickScreenshotEnabled(Context ctx) {
        try {
            return Settings.Secure.getInt(ctx.getContentResolver(), SETTING_ENABLED, 1) != 0;
        } catch (Throwable t) {
            return true;
        }
    }

    private static void pilferUnderlyingTouch() {
        Object monitor = sInputMonitorWrap;
        if (monitor == null) return;
        try {
            XposedHelpers.callMethod(monitor, "pilferPointers");
        } catch (Throwable ignored) {}
    }

    @SuppressWarnings("deprecation")
    private static void vibrateLight(Context ctx) {
        try {
            Vibrator v = (Vibrator) ctx.getSystemService(Context.VIBRATOR_SERVICE);
            if (v == null || !v.hasVibrator()) return;
            if (Build.VERSION.SDK_INT >= 29) {
                v.vibrate(VibrationEffect.createPredefined(VibrationEffect.EFFECT_CLICK));
            } else {
                v.vibrate(VibrationEffect.createOneShot(18L, VibrationEffect.DEFAULT_AMPLITUDE));
            }
        } catch (Throwable ignored) {}
    }

    private static void triggerNativeScreenshot(final Context ctx, final String detail) {
        if (ctx == null) return;
        sSwipeCount++;
        sLastTriggerInfo = nowTimeStr() + " " + detail;

        Runnable launch = new Runnable() {
            @Override
            public void run() {
                try {
                    Intent i = new Intent();
                    i.setClassName(SwipeConfig.TARGET_PKG, TAKE_SCREENSHOT_SVC);
                    i.setAction(ACTION_TAKE_SCREENSHOT);
                    i.putExtra(EXTRA_FROM_SWIPE, true);
                    ctx.startService(i);
                } catch (Throwable t) {
                    Log.e(TAG, "Failed starting TakeScreenshotService", t);
                }
            }
        };
        if (sMainHandler != null) sMainHandler.post(launch);
        else launch.run();
    }

    private static String nowTimeStr() {
        return new SimpleDateFormat("HH:mm:ss", Locale.US).format(new Date());
    }
}
