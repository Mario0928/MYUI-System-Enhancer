package com.mario.myuienhance.fcm;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ApplicationInfo;
import android.os.Binder;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.os.UserHandle;
import android.util.Log;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.Map;

import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import de.robv.android.xposed.callbacks.XC_LoadPackage;

/**
 * myui系统增强 - 系统框架 (android) FCM/HMS 推送增强 + 方案B去国行GMS + 防安全中心强杀
 * 作者: Mario
 *
 * 1. 方案 B 去除国行 GMS 限制：在 SystemConfig 与 PackageManagerService 阶段移除 cn.google.services 与 services_updater
 * 2. FCM / HMS 推送强行唤醒停止应用 + 解除 Doze 延迟：Hook BroadcastController.broadcastIntentLockedTraced
 * 3. 定时 MCS 心跳保活：通过 AlarmManager.setAndAllowWhileIdle 定期向 GMS 发送 MCS_HEARTBEAT
 * 4. 防摩托罗拉安全中心 (com.motorola.deviceguard) 误杀：Hook AMS.forceStopPackageInternalLocked 放行白名单应用
 * 5. 放行华为 HMS 推送免受 Moto 自启动拦截：Hook MotoBatteryCareServiceInternalImpl.isSelfStartAllowed
 */
public final class FcmSystemHook implements IXposedHookLoadPackage {
    private static final String TAG = "MYUIEnhance-FCM";
    private static final String GMS_PKG = "com.google.android.gms";
    private static final String HMS_CORE_PKG = "com.huawei.hwid";
    private static final String HMS_PUSH_PKG = "one.yufz.hmspush";
    private static final String DEVICE_GUARD_PKG = "com.motorola.deviceguard";
    private static final String FEATURE_CN_GMS = "cn.google.services";
    private static final String FEATURE_CN_UPDATER = "com.google.android.feature.services_updater";
    private static final String ACTION_C2DM_RECEIVE = "com.google.android.c2dm.intent.RECEIVE";
    private static final String ACTION_FIREBASE_MSG = "com.google.firebase.MESSAGING_EVENT";
    private static final String ACTION_HMS_RECEIVE = "com.huawei.android.push.intent.RECEIVE";
    private static final String ACTION_HMS_PUSH = "com.huawei.intent.action.PUSH";
    private static final String ACTION_HMS_PUSH_DELAY = "com.huawei.intent.action.PUSH_DELAY_NOTIFY";
    private static final String ACTION_HMS_REGISTRATION = "com.huawei.android.push.intent.REGISTRATION";
    private static final String ACTION_INTERNAL_HB = "com.mario.myuienhance.fcm.INTERNAL_HEARTBEAT";

    private static final int FLAG_EXCLUDE_STOPPED = 0x00000010;
    private static final int FLAG_INCLUDE_STOPPED = 0x00000020;
    private static final int FLAG_RECEIVER_FOREGROUND = 0x10000000;
    private static final int DEFERRAL_POLICY_NONE = 1;
    private static final int TEMP_ALLOWLIST_FGS_ALLOWED = 0;
    private static final int REASON_PUSH_MESSAGING = 101;

    private static volatile FcmConfig sConfig = new FcmConfig();
    private static volatile Context sSystemContext;
    private static volatile Handler sMainHandler;
    private static volatile boolean sReady = false;
    private static volatile boolean sCnGmsStripped = false;
    private static volatile int sGmsUid = -1;
    private static volatile int sHmsCoreUid = -1;
    private static volatile int sHmsPushUid = -1;
    private static volatile int sDeviceGuardUid = -1;

    private static volatile int sWakeCount = 0;
    private static volatile int sDgBlockCount = 0;
    private static volatile int sHmsBypassCount = 0;
    private static volatile int sHeartbeatCount = 0;
    private static volatile String sLastWakeInfo = "尚无记录";
    private static volatile String sLastDgBlockInfo = "尚无记录";
    private static volatile String sLastHmsBypassInfo = "尚无记录";

    @Override
    public void handleLoadPackage(XC_LoadPackage.LoadPackageParam lpparam) {
        if (lpparam == null || !"android".equals(lpparam.packageName)) return;
        if (lpparam.processName != null && !"android".equals(lpparam.processName)) return;

        sConfig = FcmConfig.loadSystemFile();
        Log.i(TAG, "Loading into system_server: fcm=" + sConfig.fcmEnabled
                + " removeCnGms=" + sConfig.removeCnGms
                + " blockDG=" + sConfig.blockDeviceGuardKill
                + " hmsBypass=" + sConfig.hmsSelfStartBypass
                + " hb=" + sConfig.heartbeatEnabled + "(" + sConfig.heartbeatIntervalSec + "s)"
                + " allow=" + sConfig.fcmAllowList.size());
        XposedBridge.log(TAG + ": hooking android (system_server) — PlanB CN-GMS + FCM + HMS + Anti-DeviceGuard");

        hookRemoveCnGms(lpparam.classLoader);
        hookFcmBroadcastDelivery(lpparam.classLoader);
        hookDeviceGuardForceStop(lpparam.classLoader);
        hookMotoHmsSelfStart(lpparam.classLoader);
        hookAmsSystemReady(lpparam.classLoader);
    }

    // ==================== 1. 方案 B：纯 LSPosed 去除国行 cn.google.services ====================
    private void hookRemoveCnGms(ClassLoader cl) {
        try {
            Class<?> scClass = XposedHelpers.findClass("com.android.server.SystemConfig", cl);

            // If SystemConfig singleton already exists, strip immediately
            try {
                Object existing = XposedHelpers.getStaticObjectField(scClass, "sInstance");
                if (existing != null && sConfig.removeCnGms) {
                    stripFromSystemConfig(existing);
                }
            } catch (Throwable ignored) {}

            // Intercept SystemConfig.addFeature(String, int) before feature is added
            XposedHelpers.findAndHookMethod(scClass, "addFeature", String.class, int.class, new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    if (!sConfig.removeCnGms) return;
                    String name = (String) param.args[0];
                    if (isCnGmsFeature(name)) {
                        sCnGmsStripped = true;
                        param.setResult(null);
                        Log.i(TAG, "Blocked SystemConfig.addFeature: " + name);
                    }
                }
            });

            // Double-guard SystemConfig.getAvailableFeatures()
            XposedHelpers.findAndHookMethod(scClass, "getAvailableFeatures", new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    if (!sConfig.removeCnGms) return;
                    Object res = param.getResult();
                    if (res instanceof Map) {
                        stripFeatureMap((Map<?, ?>) res);
                    }
                }
            });
            Log.i(TAG, "Hooked SystemConfig for Plan-B CN-GMS removal");
        } catch (Throwable t) {
            Log.e(TAG, "hookRemoveCnGms SystemConfig failed", t);
        }

        // Also guard PackageManagerService.hasSystemFeature & mAvailableFeatures
        try {
            Class<?> pmsClass = XposedHelpers.findClass("com.android.server.pm.PackageManagerService", cl);
            XposedBridge.hookAllMethods(pmsClass, "hasSystemFeature", new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    if (!sConfig.removeCnGms) return;
                    if (param.args != null && param.args.length > 0 && param.args[0] instanceof String) {
                        String name = (String) param.args[0];
                        if (isCnGmsFeature(name)) {
                            sCnGmsStripped = true;
                            param.setResult(Boolean.FALSE);
                        }
                    }
                }
            });

            XposedBridge.hookAllMethods(pmsClass, "systemReady", new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    if (!sConfig.removeCnGms) return;
                    try {
                        Object feats = XposedHelpers.getObjectField(param.thisObject, "mAvailableFeatures");
                        if (feats instanceof Map) {
                            stripFeatureMap((Map<?, ?>) feats);
                        }
                    } catch (Throwable ignored) {}
                }
            });
            Log.i(TAG, "Hooked PackageManagerService for Plan-B CN-GMS removal");
        } catch (Throwable t) {
            Log.e(TAG, "hookRemoveCnGms PMS failed", t);
        }
    }

    private static boolean isCnGmsFeature(String name) {
        return FEATURE_CN_GMS.equals(name) || FEATURE_CN_UPDATER.equals(name);
    }

    private static void stripFromSystemConfig(Object scObj) {
        try {
            Object feats = XposedHelpers.getObjectField(scObj, "mAvailableFeatures");
            if (feats instanceof Map) {
                stripFeatureMap((Map<?, ?>) feats);
            }
        } catch (Throwable ignored) {}
    }

    private static void stripFeatureMap(Map<?, ?> map) {
        if (map == null) return;
        try {
            boolean removed = false;
            if (map.remove(FEATURE_CN_GMS) != null) removed = true;
            if (map.remove(FEATURE_CN_UPDATER) != null) removed = true;
            if (removed) {
                sCnGmsStripped = true;
                Log.i(TAG, "Stripped cn.google.services from available features map");
            }
        } catch (Throwable ignored) {}
    }

    // ==================== 2. FCM 强行唤醒停止应用 & 解除 Doze 延迟 ====================
    private void hookFcmBroadcastDelivery(ClassLoader cl) {
        boolean hooked = false;
        try {
            Class<?> bcClass = XposedHelpers.findClass("com.android.server.am.BroadcastController", cl);
            XposedBridge.hookAllMethods(bcClass, "broadcastIntentLockedTraced", new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    handleBroadcastIntercept(param.args);
                }
            });
            hooked = true;
            Log.i(TAG, "Hooked BroadcastController.broadcastIntentLockedTraced (Android 15/16)");
        } catch (Throwable t) {
            Log.w(TAG, "BroadcastController hook unavailable, trying AMS fallback: " + t.getMessage());
        }

        if (!hooked) {
            try {
                Class<?> amsClass = XposedHelpers.findClass("com.android.server.am.ActivityManagerService", cl);
                XposedBridge.hookAllMethods(amsClass, "broadcastIntentLocked", new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) {
                        handleBroadcastIntercept(param.args);
                    }
                });
                Log.i(TAG, "Hooked ActivityManagerService.broadcastIntentLocked fallback");
            } catch (Throwable t) {
                Log.e(TAG, "Failed to hook broadcast delivery", t);
            }
        }
    }

    private static void handleBroadcastIntercept(Object[] args) {
        if ((!sConfig.fcmEnabled && !sConfig.hmsSelfStartBypass) || args == null || args.length < 15) return;
        try {
            Intent intent = null;
            if (args[3] instanceof Intent) {
                intent = (Intent) args[3];
            } else {
                for (int i = 0; i < Math.min(args.length, 6); i++) {
                    if (args[i] instanceof Intent) {
                        intent = (Intent) args[i];
                        break;
                    }
                }
            }
            if (intent == null) return;

            String action = intent.getAction();
            boolean isFcmAction = ACTION_C2DM_RECEIVE.equals(action) || ACTION_FIREBASE_MSG.equals(action);
            boolean isHmsAction = ACTION_HMS_RECEIVE.equals(action)
                    || ACTION_HMS_PUSH.equals(action)
                    || ACTION_HMS_PUSH_DELAY.equals(action)
                    || ACTION_HMS_REGISTRATION.equals(action);
            if (!isFcmAction && !isHmsAction) {
                return;
            }

            String callerPkg = (args[1] instanceof String) ? (String) args[1] : null;
            int callingUid = (args.length > 18 && args[18] instanceof Integer) ? (Integer) args[18] : -1;

            String targetPkg = intent.getPackage();
            if (targetPkg == null || targetPkg.isEmpty()) {
                ComponentName cn = intent.getComponent();
                if (cn != null) targetPkg = cn.getPackageName();
            }
            if (targetPkg == null || targetPkg.isEmpty()) return;

            if (isFcmAction) {
                if (!sConfig.fcmEnabled) return;
                boolean fromGms = GMS_PKG.equals(callerPkg);
                if (!fromGms && callingUid > 0) {
                    int gmsUid = getGmsUid();
                    if (gmsUid > 0 && (callingUid == gmsUid || (callingUid % 100000) == (gmsUid % 100000))) {
                        fromGms = true;
                    }
                }
                if (!fromGms || !sConfig.isFcmAllowed(targetPkg)) return;

                boostPushBroadcast(intent, args, "myui-fcm");
                sWakeCount++;
                sLastWakeInfo = nowTimeStr() + " 唤醒 " + targetPkg;
                Log.i(TAG, "FCM wake boosted -> " + targetPkg + " (action=" + action + ", total=" + sWakeCount + ")");
            } else {
                if (!sConfig.hmsSelfStartBypass) return;
                boolean fromHms = HMS_CORE_PKG.equals(callerPkg);
                if (!fromHms && callingUid > 0) {
                    int hmsUid = sHmsCoreUid;
                    if (hmsUid > 0 && (callingUid == hmsUid || (callingUid % 100000) == (hmsUid % 100000))) {
                        fromHms = true;
                    }
                }
                if (!fromHms) return;

                boostPushBroadcast(intent, args, "myui-hms");
                sHmsBypassCount++;
                sLastHmsBypassInfo = nowTimeStr() + " 唤醒 " + targetPkg;
                Log.i(TAG, "HMS push wake boosted -> " + targetPkg + " (action=" + action + ", total=" + sHmsBypassCount + ")");
            }
        } catch (Throwable t) {
            Log.w(TAG, "handleBroadcastIntercept error: " + t.getMessage());
        }
    }

    private static void boostPushBroadcast(Intent intent, Object[] args, String reasonTag) {
        // 1. Force include stopped packages & foreground priority
        int flags = intent.getFlags();
        flags &= ~FLAG_EXCLUDE_STOPPED;
        flags |= FLAG_INCLUDE_STOPPED;
        flags |= FLAG_RECEIVER_FOREGROUND;
        intent.setFlags(flags);

        // 2. Lift Doze deferral & grant 15s temporary Doze/FGS allowlist via BroadcastOptions (arg 14)
        try {
            Object bOpts = args[14];
            Class<?> boClass = Class.forName("android.app.BroadcastOptions");
            if (bOpts == null) {
                bOpts = XposedHelpers.callStaticMethod(boClass, "makeBasic");
                args[14] = bOpts;
            }
            if (bOpts != null && boClass.isInstance(bOpts)) {
                try {
                    XposedHelpers.callMethod(bOpts, "setDeferralPolicy", DEFERRAL_POLICY_NONE);
                } catch (Throwable ignored) {}
                try {
                    long curDur = (Long) XposedHelpers.callMethod(bOpts, "getTemporaryAppAllowlistDuration");
                    if (curDur < 15000L) {
                        XposedHelpers.callMethod(bOpts, "setTemporaryAppAllowlist",
                                15000L, TEMP_ALLOWLIST_FGS_ALLOWED, REASON_PUSH_MESSAGING, reasonTag);
                    }
                } catch (Throwable ignored) {}
            }
        } catch (Throwable ignored) {}
    }

    // ==================== 3. 防摩托安全中心 (DeviceGuard) 强杀保护 ====================
    private void hookDeviceGuardForceStop(ClassLoader cl) {
        try {
            Class<?> amsClass = XposedHelpers.findClass("com.android.server.am.ActivityManagerService", cl);
            XposedBridge.hookAllMethods(amsClass, "forceStopPackageInternalLocked", new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    if (!sConfig.blockDeviceGuardKill) return;
                    Object[] args = param.args;
                    if (args == null || args.length < 12) return;
                    if (!(args[0] instanceof String)) return;

                    String targetPkg = (String) args[0];
                    if (!sConfig.isGuardProtected(targetPkg)) return;

                    // Never block genuine package uninstallation (arg[6] = uninstalling)
                    if (args[6] instanceof Boolean && (Boolean) args[6]) return;

                    String reason = (args[9] instanceof String) ? (String) args[9] : "";
                    int callingUid = (args[11] instanceof Integer) ? (Integer) args[11] : -1;

                    boolean isDeviceGuard = reason.contains(DEVICE_GUARD_PKG);
                    if (!isDeviceGuard && callingUid > 0) {
                        int dgUid = getDeviceGuardUid();
                        if (dgUid > 0 && (callingUid == dgUid || (callingUid % 100000) == (dgUid % 100000))) {
                            isDeviceGuard = true;
                        }
                    }
                    if (!isDeviceGuard) return;

                    sDgBlockCount++;
                    sLastDgBlockInfo = nowTimeStr() + " 拦截强杀 " + targetPkg;
                    Log.i(TAG, "Blocked DeviceGuard forceStop on protected pkg: " + targetPkg + " (reason=" + reason + ")");
                    param.setResult(Boolean.FALSE);
                }
            });
            Log.i(TAG, "Hooked AMS.forceStopPackageInternalLocked for DeviceGuard protection");
        } catch (Throwable t) {
            Log.e(TAG, "hookDeviceGuardForceStop failed", t);
        }
    }

    // ==================== 3.5 放行华为 HMS 推送免受 Moto 自启动拦截 ====================
    private void hookMotoHmsSelfStart(ClassLoader cl) {
        try {
            Class<?> mbcsImpl = XposedHelpers.findClass(
                    "com.motorola.server.batterycare.MotoBatteryCareService$MotoBatteryCareServiceInternalImpl", cl);
            XposedBridge.hookAllMethods(mbcsImpl, "isSelfStartAllowed", new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    if (!sConfig.hmsSelfStartBypass) return;
                    Object[] args = param.args;
                    if (args == null || args.length < 4) return;

                    String[] callingPkgs = (args[1] instanceof String[]) ? (String[]) args[1] : null;
                    String targetPkg = (args[3] instanceof String) ? (String) args[3] : null;

                    boolean hmsCaller = isHmsPackageArray(callingPkgs);
                    if (!hmsCaller && (callingPkgs == null || callingPkgs.length == 0) && args[0] instanceof Integer) {
                        hmsCaller = isHmsCachedUid((Integer) args[0]);
                    }
                    boolean hmsTarget = isHmsPackage(targetPkg);
                    if (!hmsCaller && !hmsTarget) return;

                    sHmsBypassCount++;
                    String descTarget = (targetPkg != null && !targetPkg.isEmpty()) ? targetPkg : "HMS";
                    sLastHmsBypassInfo = nowTimeStr() + " 放行 " + descTarget;
                    if (sHmsBypassCount <= 8 || (sHmsBypassCount % 50) == 0) {
                        Log.i(TAG, "Moto filterSelfStart bypassed for HMS (caller=" + hmsCaller
                                + ", target=" + descTarget + ", total=" + sHmsBypassCount + ")");
                    }
                    param.setResult(Boolean.TRUE);
                }
            });
            Log.i(TAG, "Hooked MotoBatteryCareServiceInternalImpl.isSelfStartAllowed for HMS Push bypass");
        } catch (Throwable t) {
            Log.w(TAG, "hookMotoHmsSelfStart unavailable (non-MYUI ROM?): " + t.getMessage());
        }
    }

    private static boolean isHmsPackage(String pkg) {
        return HMS_CORE_PKG.equals(pkg) || HMS_PUSH_PKG.equals(pkg);
    }

    private static boolean isHmsPackageArray(String[] pkgs) {
        if (pkgs == null) return false;
        for (String p : pkgs) {
            if (isHmsPackage(p)) return true;
        }
        return false;
    }

    private static boolean isHmsCachedUid(int uid) {
        if (uid <= 0) return false;
        int appId = uid % 100000;
        int coreUid = sHmsCoreUid;
        if (coreUid > 0 && (uid == coreUid || appId == (coreUid % 100000))) return true;
        int pushUid = sHmsPushUid;
        return pushUid > 0 && (uid == pushUid || appId == (pushUid % 100000));
    }

    // ==================== 4. AMS systemReady -> IPC 接收器 & 心跳定时保活 ====================
    private void hookAmsSystemReady(ClassLoader cl) {
        try {
            Class<?> amsClass = XposedHelpers.findClass("com.android.server.am.ActivityManagerService", cl);
            XposedBridge.hookAllMethods(amsClass, "systemReady", new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    if (sReady) return;
                    try {
                        Object ctxObj = XposedHelpers.getObjectField(param.thisObject, "mContext");
                        if (ctxObj instanceof Context) {
                            initSystemRuntime((Context) ctxObj);
                        }
                    } catch (Throwable t) {
                        Log.e(TAG, "initSystemRuntime failed", t);
                    }
                }
            });
        } catch (Throwable t) {
            Log.e(TAG, "hookAmsSystemReady failed", t);
        }
    }

    private static void initSystemRuntime(final Context ctx) {
        if (sReady || ctx == null) return;
        sReady = true;
        sSystemContext = ctx;
        sMainHandler = new Handler(Looper.getMainLooper());

        // Persist default file if missing so next cold boot has clean config
        sConfig.saveSystemFile();
        refreshCachedUids();

        BroadcastReceiver rx = new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                if (intent == null || intent.getAction() == null) return;
                String act = intent.getAction();
                if (FcmConfig.ACTION_PING.equals(act)) {
                    refreshCachedUids();
                    sendPong(ctx);
                } else if (FcmConfig.ACTION_CONFIG.equals(act)) {
                    refreshCachedUids();
                    String json = intent.getStringExtra(FcmConfig.KEY_JSON);
                    if (json != null && !json.isEmpty()) {
                        sConfig = FcmConfig.fromJson(json);
                        sConfig.saveSystemFile();
                        scheduleNextHeartbeat(ctx);
                        Log.i(TAG, "Updated FCM config: fcm=" + sConfig.fcmEnabled
                                + " cnGms=" + sConfig.removeCnGms
                                + " dg=" + sConfig.blockDeviceGuardKill
                                + " hmsBypass=" + sConfig.hmsSelfStartBypass
                                + " hb=" + sConfig.heartbeatEnabled + "(" + sConfig.heartbeatIntervalSec + "s)"
                                + " allow=" + sConfig.fcmAllowList.size());
                    }
                    sendPong(ctx);
                } else if (FcmConfig.ACTION_HEARTBEAT_NOW.equals(act)) {
                    sendGmsHeartbeat(ctx);
                    scheduleNextHeartbeat(ctx);
                    sendPong(ctx);
                } else if (ACTION_INTERNAL_HB.equals(act)) {
                    if (sConfig.heartbeatEnabled) {
                        sendGmsHeartbeat(ctx);
                        scheduleNextHeartbeat(ctx);
                    }
                }
            }
        };

        IntentFilter f = new IntentFilter();
        f.addAction(FcmConfig.ACTION_PING);
        f.addAction(FcmConfig.ACTION_CONFIG);
        f.addAction(FcmConfig.ACTION_HEARTBEAT_NOW);
        f.addAction(ACTION_INTERNAL_HB);
        try {
            if (Build.VERSION.SDK_INT >= 33) {
                ctx.registerReceiver(rx, f, Context.RECEIVER_EXPORTED);
            } else {
                ctx.registerReceiver(rx, f);
            }
        } catch (Throwable t) {
            Log.e(TAG, "registerReceiver failed", t);
        }

        // Start periodic heartbeat after short boot settle
        sMainHandler.postDelayed(new Runnable() {
            @Override
            public void run() {
                if (sConfig.heartbeatEnabled) {
                    sendGmsHeartbeat(ctx);
                    scheduleNextHeartbeat(ctx);
                }
            }
        }, 25000L);

        Log.i(TAG, "MYUIEnhance-FCM runtime ready inside system_server");
    }

    private static void sendGmsHeartbeat(Context ctx) {
        if (ctx == null) return;
        try {
            Intent hb1 = new Intent("com.google.android.intent.action.MCS_HEARTBEAT");
            hb1.setPackage(GMS_PKG);
            sendBroadcastUser0(ctx, hb1);

            Intent hb2 = new Intent("com.google.android.gcm.intent.SEND");
            hb2.setPackage(GMS_PKG);
            sendBroadcastUser0(ctx, hb2);

            sHeartbeatCount++;
            Log.i(TAG, "Sent GMS MCS_HEARTBEAT (#" + sHeartbeatCount + ")");
        } catch (Throwable t) {
            Log.w(TAG, "sendGmsHeartbeat error: " + t.getMessage());
        }
    }

    private static void scheduleNextHeartbeat(Context ctx) {
        if (ctx == null) return;
        try {
            AlarmManager am = (AlarmManager) ctx.getSystemService(Context.ALARM_SERVICE);
            if (am == null) return;
            Intent i = new Intent(ACTION_INTERNAL_HB);
            i.setPackage("android");
            PendingIntent pi = PendingIntent.getBroadcast(
                    ctx, 1301, i, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
            am.cancel(pi);
            if (!sConfig.heartbeatEnabled) return;

            long delayMs = FcmConfig.clampHeartbeat(sConfig.heartbeatIntervalSec) * 1000L;
            long triggerAt = SystemClock.elapsedRealtime() + delayMs;
            am.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, triggerAt, pi);
        } catch (Throwable t) {
            Log.w(TAG, "scheduleNextHeartbeat error: " + t.getMessage());
        }
    }

    private static void sendPong(Context ctx) {
        try {
            Intent pong = new Intent(FcmConfig.ACTION_PONG);
            pong.setPackage(FcmConfig.MODULE_PKG);
            pong.putExtra(FcmConfig.KEY_JSON, sConfig.toJson());
            pong.putExtra("cnGmsStripped", sCnGmsStripped);
            pong.putExtra("wakeCount", sWakeCount);
            pong.putExtra("dgBlockCount", sDgBlockCount);
            pong.putExtra("hmsBypassCount", sHmsBypassCount);
            pong.putExtra("heartbeatCount", sHeartbeatCount);
            pong.putExtra("lastWakeInfo", sLastWakeInfo);
            pong.putExtra("lastDgBlockInfo", sLastDgBlockInfo);
            pong.putExtra("lastHmsBypassInfo", sLastHmsBypassInfo);
            sendBroadcastUser0(ctx, pong);
        } catch (Throwable ignored) {}
    }

    private static void sendBroadcastUser0(Context ctx, Intent intent) {
        if (ctx == null || intent == null) return;
        long ident = Binder.clearCallingIdentity();
        try {
            UserHandle user0 = UserHandle.getUserHandleForUid(0);
            try {
                XposedHelpers.callMethod(ctx, "sendBroadcastAsUser", intent, user0);
            } catch (Throwable t) {
                ctx.sendBroadcast(intent);
            }
        } finally {
            Binder.restoreCallingIdentity(ident);
        }
    }

    private static void refreshCachedUids() {
        int u;
        u = resolvePackageUid(GMS_PKG);
        if (u > 0) sGmsUid = u;
        u = resolvePackageUid(HMS_CORE_PKG);
        if (u > 0) sHmsCoreUid = u;
        u = resolvePackageUid(HMS_PUSH_PKG);
        if (u > 0) sHmsPushUid = u;
        u = resolvePackageUid(DEVICE_GUARD_PKG);
        if (u > 0) sDeviceGuardUid = u;
    }

    private static int getGmsUid() {
        if (sGmsUid > 0) return sGmsUid;
        sGmsUid = resolvePackageUid(GMS_PKG);
        return sGmsUid;
    }

    private static int getDeviceGuardUid() {
        if (sDeviceGuardUid > 0) return sDeviceGuardUid;
        sDeviceGuardUid = resolvePackageUid(DEVICE_GUARD_PKG);
        return sDeviceGuardUid;
    }

    private static int resolvePackageUid(String pkg) {
        Context ctx = sSystemContext;
        if (ctx == null) return -1;
        try {
            ApplicationInfo ai = ctx.getPackageManager().getApplicationInfo(pkg, 0);
            if (ai != null) return ai.uid;
        } catch (Throwable ignored) {}
        return -1;
    }

    private static String nowTimeStr() {
        return new SimpleDateFormat("HH:mm:ss", Locale.US).format(new Date());
    }
}
