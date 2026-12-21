package com.mario.myuienhance.systemui;

import android.app.Application;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import java.lang.ref.WeakReference;

import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import de.robv.android.xposed.callbacks.XC_LoadPackage;

/**
 * 锁屏 PIN 输完自动确认解锁（支持 4 位 / 6 位 / 自定义位数）
 *
 * 复用 AOSP Android 14-16 KeyguardPinViewController 内置的自动确认状态机：
 *  - 完全沿用系统底层 LockPatternUtils / Gatekeeper 原生密码校验；
 *  - 保留系统自带的「连续输错 5 次自动恢复确认键」安全防护；
 *  - 配置存储于 Device Protected Storage，冷重启首次解锁（BFU）同样生效。
 */
public final class PinUnlockHook implements IXposedHookLoadPackage {
    private static final String TAG = "MYUIEnhance-Pin";
    private static final String SYSTEMUI_PKG = "com.android.systemui";
    private static final String CONTROLLER_CLASS = "com.android.keyguard.KeyguardPinViewController";

    public static final String PREFS_NAME = "myui_pin_prefs";
    public static final String KEY_ENABLED = "auto_pin_enabled";
    public static final String KEY_LENGTH_MODE = "pin_length_mode"; // 0=自动(未记录时回退4), 4/6/8=指定位数
    public static final String ACTION_PIN_CONFIG = "com.mario.myuienhance.pin.ACTION_CONFIG";
    public static final String ACTION_PIN_PING = "com.mario.myuienhance.pin.ACTION_PING";
    public static final String ACTION_PIN_PONG = "com.mario.myuienhance.pin.ACTION_PONG";

    private static volatile boolean sEnabled = true;
    private static volatile int sLengthMode = 0; // 0 = auto (fallback 4)
    private static volatile long sLastSysPinLen = -1L;
    private static volatile long sLastEffectiveLen = 4L;
    private static volatile Context sDeCtx;
    private static volatile WeakReference<Object> sControllerRef = new WeakReference<>(null);
    private static final Handler sMainHandler = new Handler(Looper.getMainLooper());

    @Override
    public void handleLoadPackage(XC_LoadPackage.LoadPackageParam lpparam) {
        if (!SYSTEMUI_PKG.equals(lpparam.packageName)) return;
        if (!SYSTEMUI_PKG.equals(lpparam.processName)) return;

        // 1. Hook SystemUIApplication.onCreate to load Device-Protected prefs & register IPC receiver
        try {
            XposedHelpers.findAndHookMethod(
                    "com.android.systemui.SystemUIApplication",
                    lpparam.classLoader,
                    "onCreate",
                    new XC_MethodHook() {
                        @Override
                        protected void afterHookedMethod(MethodHookParam param) {
                            try {
                                Application app = (Application) param.thisObject;
                                initConfigAndReceiver(app);
                            } catch (Throwable t) {
                                Log.e(TAG, "PinUnlockHook init failed", t);
                            }
                        }
                    }
            );
        } catch (Throwable t) {
            Log.e(TAG, "Failed to hook SystemUIApplication.onCreate for PIN", t);
        }

        // 2. Hook KeyguardPinViewController
        try {
            Class<?> ctrlClass = XposedHelpers.findClass(CONTROLLER_CLASS, lpparam.classLoader);

            XposedHelpers.findAndHookMethod(ctrlClass, "isAutoPinConfirmEnabledInSettings", new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    if (!sEnabled) return;
                    try {
                        long curLen = XposedHelpers.getLongField(param.thisObject, "mPinLength");
                        if (curLen < 4L) {
                            syncControllerPinLength(param.thisObject);
                            curLen = XposedHelpers.getLongField(param.thisObject, "mPinLength");
                        }
                        if (curLen >= 4L) {
                            param.setResult(Boolean.TRUE);
                        }
                    } catch (Throwable t) {
                        Log.w(TAG, "isAutoPinConfirmEnabledInSettings hook error", t);
                    }
                }
            });

            XposedHelpers.findAndHookMethod(ctrlClass, "onViewAttached", new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    try {
                        sControllerRef = new WeakReference<>(param.thisObject);
                        syncControllerPinLength(param.thisObject);
                    } catch (Throwable t) {
                        Log.w(TAG, "onViewAttached before hook error", t);
                    }
                }

                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    try {
                        Log.i(TAG, "KeyguardPin attached: enabled=" + sEnabled
                                + " mode=" + sLengthMode
                                + " sysLen=" + sLastSysPinLen
                                + " effectiveLen=" + sLastEffectiveLen);
                    } catch (Throwable ignored) {}
                }
            });

            XposedHelpers.findAndHookMethod(ctrlClass, "onResume", int.class, new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    try {
                        sControllerRef = new WeakReference<>(param.thisObject);
                        syncControllerPinLength(param.thisObject);
                        XposedHelpers.callMethod(param.thisObject, "updateAutoConfirmationState");
                    } catch (Throwable t) {
                        Log.w(TAG, "onResume hook error", t);
                    }
                }
            });

            Log.i(TAG, "Hooked KeyguardPinViewController for auto PIN confirm");
            XposedBridge.log(TAG + ": hooked KeyguardPinViewController");
        } catch (Throwable t) {
            Log.e(TAG, "Failed to hook KeyguardPinViewController", t);
            XposedBridge.log(t);
        }
    }

    private static void initConfigAndReceiver(final Application app) {
        Context de = app;
        try {
            if (Build.VERSION.SDK_INT >= 24 && !app.isDeviceProtectedStorage()) {
                de = app.createDeviceProtectedStorageContext();
            }
        } catch (Throwable ignored) {}
        sDeCtx = de;
        loadPrefs(de);

        BroadcastReceiver receiver = new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                if (intent == null || intent.getAction() == null) return;
                String act = intent.getAction();
                if (ACTION_PIN_CONFIG.equals(act)) {
                    sEnabled = intent.getBooleanExtra(KEY_ENABLED, sEnabled);
                    sLengthMode = intent.getIntExtra(KEY_LENGTH_MODE, sLengthMode);
                    savePrefs(sDeCtx);
                    Log.i(TAG, "Updated PIN config: enabled=" + sEnabled + " mode=" + sLengthMode);
                    refreshLiveController();
                    sendPong(app);
                } else if (ACTION_PIN_PING.equals(act)) {
                    sendPong(app);
                }
            }
        };

        IntentFilter filter = new IntentFilter();
        filter.addAction(ACTION_PIN_CONFIG);
        filter.addAction(ACTION_PIN_PING);
        if (Build.VERSION.SDK_INT >= 33) {
            app.registerReceiver(receiver, filter, Context.RECEIVER_EXPORTED);
        } else {
            app.registerReceiver(receiver, filter);
        }
        Log.i(TAG, "PinUnlockHook ready (enabled=" + sEnabled + ", mode=" + sLengthMode + ")");
    }

    private static void sendPong(Context ctx) {
        try {
            Intent pong = new Intent(ACTION_PIN_PONG);
            pong.setPackage("com.mario.myuienhance");
            pong.putExtra(KEY_ENABLED, sEnabled);
            pong.putExtra(KEY_LENGTH_MODE, sLengthMode);
            pong.putExtra("sys_pin_len", sLastSysPinLen);
            pong.putExtra("effective_pin_len", sLastEffectiveLen);
            ctx.sendBroadcast(pong);
        } catch (Throwable ignored) {}
    }

    private static void refreshLiveController() {
        sMainHandler.post(new Runnable() {
            @Override
            public void run() {
                Object ctrl = sControllerRef.get();
                if (ctrl == null) return;
                try {
                    syncControllerPinLength(ctrl);
                    XposedHelpers.callMethod(ctrl, "updateAutoConfirmationState");
                } catch (Throwable t) {
                    Log.w(TAG, "refreshLiveController failed", t);
                }
            }
        });
    }

    private static void syncControllerPinLength(Object controller) {
        long sysLen = readSystemPinLength(controller);
        sLastSysPinLen = sysLen;
        if (!sEnabled) {
            sLastEffectiveLen = sysLen;
            XposedHelpers.setLongField(controller, "mPinLength", sysLen);
            return;
        }
        long targetLen;
        if (sLengthMode >= 4) {
            targetLen = sLengthMode;
        } else {
            targetLen = (sysLen >= 4L) ? sysLen : 4L;
        }
        sLastEffectiveLen = targetLen;
        XposedHelpers.setLongField(controller, "mPinLength", targetLen);
    }

    private static long readSystemPinLength(Object controller) {
        try {
            Object lpu = XposedHelpers.getObjectField(controller, "mLockPatternUtils");
            Object userInteractor = XposedHelpers.getObjectField(controller, "mSelectedUserInteractor");
            int userId = 0;
            if (userInteractor != null) {
                Object uidObj = XposedHelpers.callMethod(userInteractor, "getSelectedUserId");
                if (uidObj instanceof Integer) {
                    userId = (Integer) uidObj;
                }
            }
            if (lpu != null) {
                Object lenObj = XposedHelpers.callMethod(lpu, "getPinLength", userId);
                if (lenObj instanceof Integer) {
                    return ((Integer) lenObj).longValue();
                }
            }
        } catch (Throwable t) {
            Log.w(TAG, "readSystemPinLength failed: " + t.getMessage());
        }
        return -1L;
    }

    private static void loadPrefs(Context ctx) {
        if (ctx == null) return;
        try {
            SharedPreferences sp = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
            sEnabled = sp.getBoolean(KEY_ENABLED, true);
            sLengthMode = sp.getInt(KEY_LENGTH_MODE, 0);
        } catch (Throwable ignored) {}
    }

    private static void savePrefs(Context ctx) {
        if (ctx == null) return;
        try {
            SharedPreferences sp = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
            sp.edit()
                    .putBoolean(KEY_ENABLED, sEnabled)
                    .putInt(KEY_LENGTH_MODE, sLengthMode)
                    .apply();
        } catch (Throwable ignored) {}
    }
}
