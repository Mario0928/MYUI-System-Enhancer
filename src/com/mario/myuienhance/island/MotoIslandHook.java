package com.mario.myuienhance.island;

import android.app.Application;
import android.service.notification.StatusBarNotification;
import android.util.Log;

import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import de.robv.android.xposed.callbacks.XC_LoadPackage;

public class MotoIslandHook implements IXposedHookLoadPackage {
    private static final String TAG = "MYUIEnhance-Island";
    private static final String SYSTEMUI_PKG = "com.android.systemui";

    @Override
    public void handleLoadPackage(XC_LoadPackage.LoadPackageParam lpparam) {
        if (!SYSTEMUI_PKG.equals(lpparam.packageName)) return;
        if (!SYSTEMUI_PKG.equals(lpparam.processName)) return;

        Log.i(TAG, "Loaded into " + lpparam.processName);
        XposedBridge.log(TAG + ": hooking " + lpparam.processName);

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
                                IslandManager.init(app);
                                XposedBridge.log(TAG + ": IslandManager started in SystemUIApplication");
                            } catch (Throwable t) {
                                Log.e(TAG, "SystemUIApplication.onCreate hook error", t);
                                XposedBridge.log(t);
                            }
                        }
                    }
            );
        } catch (Throwable t) {
            Log.e(TAG, "Failed to hook SystemUIApplication.onCreate", t);
            XposedBridge.log(t);
        }

        try {
            Class<?> nlClass = XposedHelpers.findClass(
                    "com.android.systemui.statusbar.NotificationListener",
                    lpparam.classLoader
            );

            XposedBridge.hookAllMethods(nlClass, "onNotificationPosted", new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    try {
                        if (param.args != null && param.args.length > 0 && param.args[0] instanceof StatusBarNotification) {
                            IslandManager mgr = IslandManager.get();
                            if (mgr != null) mgr.onNotificationPosted((StatusBarNotification) param.args[0]);
                        }
                    } catch (Throwable t) {
                        Log.w(TAG, "onNotificationPosted hook error", t);
                    }
                }
            });

            XposedBridge.hookAllMethods(nlClass, "onNotificationRemoved", new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    try {
                        if (param.args != null && param.args.length > 0 && param.args[0] instanceof StatusBarNotification) {
                            IslandManager mgr = IslandManager.get();
                            if (mgr != null) mgr.onNotificationRemoved((StatusBarNotification) param.args[0]);
                        }
                    } catch (Throwable t) {
                        Log.w(TAG, "onNotificationRemoved hook error", t);
                    }
                }
            });

            Log.i(TAG, "Hooked NotificationListener posted/removed");
        } catch (Throwable t) {
            Log.e(TAG, "Failed to hook NotificationListener", t);
            XposedBridge.log(t);
        }
    }
}
