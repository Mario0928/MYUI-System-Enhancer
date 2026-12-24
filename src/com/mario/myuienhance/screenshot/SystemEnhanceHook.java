package com.mario.myuienhance.screenshot;

import android.content.BroadcastReceiver;
import android.content.ContentProviderClient;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Binder;
import android.os.Build;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.UserHandle;
import android.util.Log;

import com.mario.myuienhance.notes.NotesConfig;

import java.text.SimpleDateFormat;
import java.util.Collections;
import java.util.Date;
import java.util.Locale;

import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import de.robv.android.xposed.callbacks.XC_LoadPackage;

/**
 * myui系统增强 - 系统框架增强 Hook (作用域: android)
 * 作者: Mario
 *
 * 1. 去除截屏/录屏限制 (FLAG_SECURE + Android 15/16 SensitiveContent + ScreenCapture + 屏蔽截屏监听回调)
 *    —— 支持在控制中心实时开启或关闭，无需重启
 * 2. 开机解锁后自动静默唤醒 Moto 笔记 (com.motorola.stylus 主进程与 :UI 进程)
 *    —— 通过 ContentProvider 后台拉起，不弹前台界面，自动触发 LSPosed Hook 注入并同步 2×2 待办小组件
 */
public final class SystemEnhanceHook implements IXposedHookLoadPackage {
    private static final String TAG = "MYUI-SysEnhance";

    private static volatile SystemEnhanceConfig sConfig = new SystemEnhanceConfig();
    private static volatile Context sSystemContext;
    private static volatile Object sWmsInstance;
    private static volatile boolean sHooksReady = false;
    private static volatile boolean sReceiverReady = false;
    private static volatile boolean sBootWakeDone = false;

    private static HandlerThread sWorkerThread;
    private static Handler sWorkerHandler;

    private static volatile int sSecureBypassCount = 0;
    private static volatile int sNotesWakeCount = 0;
    private static volatile String sLastNotesWakeInfo = "等待解锁";

    @Override
    public void handleLoadPackage(XC_LoadPackage.LoadPackageParam lpparam) {
        if (lpparam == null || !"android".equals(lpparam.packageName)) return;

        sConfig = SystemEnhanceConfig.loadSystemFile();
        ensureWorker();

        ClassLoader cl = lpparam.classLoader;
        hookWindowManagerSecure(cl);
        hookSensitiveContent(cl);
        hookScreenCaptureArgs(cl);
        hookSystemReadyAndContext(cl);

        sHooksReady = true;
        XposedBridge.log(TAG + ": FLAG_SECURE bypass & Moto Notes boot-wake hooks ready (disableSecure="
                + sConfig.disableSecureFlag + ", autoWakeNotes=" + sConfig.autoWakeNotesOnBoot + ")");
    }

    private static synchronized void ensureWorker() {
        if (sWorkerThread == null) {
            sWorkerThread = new HandlerThread("MYUI-SysEnhance-Worker");
            sWorkerThread.start();
            sWorkerHandler = new Handler(sWorkerThread.getLooper());
        }
    }

    // ==================== 1. FLAG_SECURE / 截屏限制解除 ====================
    private void hookWindowManagerSecure(ClassLoader cl) {
        try {
            Class<?> wsCls = XposedHelpers.findClass("com.android.server.wm.WindowState", cl);
            XposedHelpers.findAndHookMethod(wsCls, "isSecureLocked", new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    if (sConfig.disableSecureFlag) {
                        sSecureBypassCount++;
                        param.setResult(Boolean.FALSE);
                    }
                }
            });
            Log.i(TAG, "Hooked WindowState.isSecureLocked");
        } catch (Throwable t) {
            Log.e(TAG, "Failed hooking WindowState.isSecureLocked", t);
        }

        try {
            Class<?> wmsCls = XposedHelpers.findClass("com.android.server.wm.WindowManagerService", cl);

            XposedBridge.hookAllConstructors(wmsCls, new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    sWmsInstance = param.thisObject;
                    captureContextFromObj(param.thisObject);
                }
            });

            XposedBridge.hookAllMethods(wmsCls, "getDisableSecureWindows", new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    sWmsInstance = param.thisObject;
                    if (sConfig.disableSecureFlag) {
                        param.setResult(Boolean.TRUE);
                    }
                }
            });

            XposedBridge.hookAllMethods(wmsCls, "showToastIfBlockingScreenCapture", new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    if (sConfig.disableSecureFlag) {
                        param.setResult(null);
                    }
                }
            });

            XposedBridge.hookAllMethods(wmsCls, "notifyScreenshotListeners", new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    if (sConfig.disableSecureFlag && sConfig.blockCaptureNotify) {
                        param.setResult(Collections.emptyList());
                    }
                }
            });

            Log.i(TAG, "Hooked WindowManagerService secure methods");
        } catch (Throwable t) {
            Log.w(TAG, "WindowManagerService hook warning: " + t.getMessage());
        }
    }

    private void hookSensitiveContent(ClassLoader cl) {
        try {
            Class<?> scpCls = XposedHelpers.findClassIfExists(
                    "com.android.server.wm.SensitiveContentPackages", cl);
            if (scpCls != null) {
                XposedBridge.hookAllMethods(scpCls, "shouldBlockScreenCaptureForApp", new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) {
                        if (sConfig.disableSecureFlag) {
                            param.setResult(Boolean.FALSE);
                        }
                    }
                });
                Log.i(TAG, "Hooked SensitiveContentPackages.shouldBlockScreenCaptureForApp");
            }
        } catch (Throwable t) {
            Log.w(TAG, "SensitiveContentPackages hook warning: " + t.getMessage());
        }
    }

    private void hookScreenCaptureArgs(ClassLoader cl) {
        try {
            Class<?> builderCls = XposedHelpers.findClassIfExists(
                    "android.window.ScreenCapture$CaptureArgs$Builder", cl);
            if (builderCls != null) {
                XposedBridge.hookAllMethods(builderCls, "setCaptureSecureLayers", new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) {
                        if (sConfig.disableSecureFlag && param.args != null && param.args.length > 0) {
                            param.args[0] = Boolean.TRUE;
                        }
                    }
                });
                XposedBridge.hookAllMethods(builderCls, "build", new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) {
                        if (sConfig.disableSecureFlag && param.thisObject != null) {
                            try {
                                XposedHelpers.setBooleanField(param.thisObject, "mCaptureSecureLayers", true);
                            } catch (Throwable ignored) {}
                        }
                    }
                });
                Log.i(TAG, "Hooked ScreenCapture.CaptureArgs.Builder");
            }
        } catch (Throwable t) {
            Log.w(TAG, "ScreenCapture hook warning: " + t.getMessage());
        }
    }

    // ==================== 2. 系统就绪 + IPC + 开机静默唤醒 Moto 笔记 ====================
    private void hookSystemReadyAndContext(ClassLoader cl) {
        try {
            Class<?> amsCls = XposedHelpers.findClass("com.android.server.am.ActivityManagerService", cl);
            XposedBridge.hookAllMethods(amsCls, "systemReady", new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    captureContextFromObj(param.thisObject);
                    scheduleDelayedBootWake("systemReady", 18_000L);
                }
            });
        } catch (Throwable t) {
            Log.w(TAG, "AMS systemReady hook warning: " + t.getMessage());
        }
    }

    private static void captureContextFromObj(Object obj) {
        if (obj == null) return;
        if (sSystemContext == null) {
            try {
                Object ctx = XposedHelpers.getObjectField(obj, "mContext");
                if (ctx instanceof Context) {
                    sSystemContext = (Context) ctx;
                }
            } catch (Throwable ignored) {}
        }
        if (sSystemContext != null && !sReceiverReady) {
            synchronized (SystemEnhanceHook.class) {
                if (!sReceiverReady) {
                    sReceiverReady = true;
                    sWorkerHandler.post(new Runnable() {
                        @Override public void run() { registerReceivers(); }
                    });
                }
            }
        }
    }

    private static void registerReceivers() {
        final Context ctx = sSystemContext;
        if (ctx == null) return;
        long ident = Binder.clearCallingIdentity();
        try {
            IntentFilter f = new IntentFilter();
            f.addAction(SystemEnhanceConfig.ACTION_PING);
            f.addAction(SystemEnhanceConfig.ACTION_CONFIG);
            f.addAction(SystemEnhanceConfig.ACTION_WAKE_NOTES);
            f.addAction(Intent.ACTION_USER_UNLOCKED);
            f.addAction(Intent.ACTION_BOOT_COMPLETED);

            BroadcastReceiver rx = new BroadcastReceiver() {
                @Override
                public void onReceive(Context context, Intent intent) {
                    if (intent == null || intent.getAction() == null) return;
                    final String act = intent.getAction();
                    if (Intent.ACTION_USER_UNLOCKED.equals(act) || Intent.ACTION_BOOT_COMPLETED.equals(act)) {
                        scheduleDelayedBootWake(act, 7_000L);
                    } else if (SystemEnhanceConfig.ACTION_PING.equals(act)) {
                        sWorkerHandler.post(new Runnable() {
                            @Override public void run() { sendPong(); }
                        });
                    } else if (SystemEnhanceConfig.ACTION_CONFIG.equals(act)) {
                        final String json = intent.getStringExtra(SystemEnhanceConfig.KEY_JSON);
                        sWorkerHandler.post(new Runnable() {
                            @Override
                            public void run() {
                                if (json != null && !json.isEmpty()) {
                                    sConfig = SystemEnhanceConfig.fromJson(json);
                                    sConfig.saveSystemFile();
                                    refreshWmsSecureState();
                                }
                                sendPong();
                            }
                        });
                    } else if (SystemEnhanceConfig.ACTION_WAKE_NOTES.equals(act)) {
                        sWorkerHandler.post(new Runnable() {
                            @Override
                            public void run() {
                                wakeMotoNotesSilently("手动/自动重连");
                                sendPong();
                            }
                        });
                    }
                }
            };
            if (Build.VERSION.SDK_INT >= 33) {
                ctx.registerReceiver(rx, f, Context.RECEIVER_EXPORTED);
            } else {
                ctx.registerReceiver(rx, f);
            }
            Log.i(TAG, "SystemEnhanceHook receivers registered in system_server");
        } catch (Throwable t) {
            Log.e(TAG, "registerReceivers failed", t);
            sReceiverReady = false;
        } finally {
            Binder.restoreCallingIdentity(ident);
        }
    }

    private static void refreshWmsSecureState() {
        Object wms = sWmsInstance;
        if (wms == null) return;
        try {
            XposedHelpers.callMethod(wms, "refreshScreenCaptureDisabled");
        } catch (Throwable ignored) {}
    }

    private static void scheduleDelayedBootWake(final String trigger, long delayMs) {
        if (sWorkerHandler == null) return;
        sWorkerHandler.postDelayed(new Runnable() {
            @Override
            public void run() {
                if (!sConfig.autoWakeNotesOnBoot) return;
                if (sBootWakeDone && "systemReady".equals(trigger)) return;
                sBootWakeDone = true;
                wakeMotoNotesSilently(trigger);
            }
        }, delayMs);
    }

    /**
     * Silently wakes both com.motorola.stylus (main) and com.motorola.stylus:UI processes
     * via ContentProviderClient without launching any foreground UI, so LSPosed injects
     * MotoNotesHook and pushes a fresh todo snapshot to the 2x2 widget right after boot.
     */
    private static void wakeMotoNotesSilently(String reason) {
        Context ctx = sSystemContext;
        if (ctx == null) return;
        long ident = Binder.clearCallingIdentity();
        try {
            boolean wokeMain = touchProvider(ctx, "com.motorola.stylus.noteprovider");
            boolean wokeUi = touchProvider(ctx, "com.motorola.stylus:ui.androidx-startup");
            if (!wokeMain) {
                wokeMain = touchProvider(ctx, "com.motorola.stylus.SpProvider");
            }
            sNotesWakeCount++;
            sLastNotesWakeInfo = nowTimeStr() + " " + reason
                    + " (主:" + (wokeMain ? "✓" : "-") + " UI:" + (wokeUi ? "✓" : "-") + ")";
            Log.i(TAG, "Silent wake Moto Notes: " + sLastNotesWakeInfo);

            // After processes initialize (~1.5s), nudge MotoNotesHook to broadcast pong & fresh todos to widget
            if (wokeMain || wokeUi) {
                sWorkerHandler.postDelayed(new Runnable() {
                    @Override
                    public void run() {
                        nudgeNotesTodoSync();
                    }
                }, 1600L);
            }
        } catch (Throwable t) {
            sLastNotesWakeInfo = nowTimeStr() + " 唤醒异常:" + t.getMessage();
            Log.w(TAG, "wakeMotoNotesSilently failed", t);
        } finally {
            Binder.restoreCallingIdentity(ident);
        }
    }

    private static boolean touchProvider(Context ctx, String authority) {
        ContentProviderClient client = null;
        try {
            client = ctx.getContentResolver().acquireUnstableContentProviderClient(authority);
            return client != null;
        } catch (Throwable t) {
            Log.d(TAG, "touchProvider(" + authority + ") note: " + t.getMessage());
            return false;
        } finally {
            if (client != null) {
                try { client.close(); } catch (Throwable ignored) {}
            }
        }
    }

    private static void nudgeNotesTodoSync() {
        Context ctx = sSystemContext;
        if (ctx == null) return;
        long ident = Binder.clearCallingIdentity();
        try {
            UserHandle user0 = UserHandle.getUserHandleForUid(0);
            Intent req = new Intent(NotesConfig.ACTION_REQUEST_TODOS);
            req.setPackage(NotesConfig.TARGET_PKG);
            try {
                XposedHelpers.callMethod(ctx, "sendBroadcastAsUser", req, user0);
            } catch (Throwable t) {
                ctx.sendBroadcast(req);
            }
        } catch (Throwable ignored) {} finally {
            Binder.restoreCallingIdentity(ident);
        }
    }

    private static void sendPong() {
        Context ctx = sSystemContext;
        if (ctx == null) return;
        long ident = Binder.clearCallingIdentity();
        try {
            Intent pong = new Intent(SystemEnhanceConfig.ACTION_PONG);
            pong.setPackage(SystemEnhanceConfig.MODULE_PKG);
            pong.putExtra(SystemEnhanceConfig.KEY_JSON, sConfig.toJson());
            pong.putExtra("hooksReady", sHooksReady);
            pong.putExtra("secureBypassCount", sSecureBypassCount);
            pong.putExtra("notesWakeCount", sNotesWakeCount);
            pong.putExtra("lastNotesWakeInfo", sLastNotesWakeInfo);
            try {
                XposedHelpers.callMethod(ctx, "sendBroadcastAsUser", pong, UserHandle.getUserHandleForUid(0));
            } catch (Throwable t) {
                ctx.sendBroadcast(pong);
            }
        } catch (Throwable ignored) {} finally {
            Binder.restoreCallingIdentity(ident);
        }
    }

    private static String nowTimeStr() {
        return new SimpleDateFormat("HH:mm:ss", Locale.US).format(new Date());
    }
}
