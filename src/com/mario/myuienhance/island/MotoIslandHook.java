package com.mario.myuienhance.island;

import android.app.Application;
import android.service.notification.StatusBarNotification;
import android.util.Log;

import com.mario.myuienhance.hooks.PackageHook;
import com.mario.myuienhance.hooks.HookCallback;
import com.mario.myuienhance.hooks.HookBridge;
import com.mario.myuienhance.hooks.HookReflection;
import com.mario.myuienhance.hooks.PackageContext;

public class MotoIslandHook implements PackageHook {
    private static final String TAG = "MYUIEnhance-Island";
    private static final String SYSTEMUI_PKG = "com.android.systemui";

    @Override
    public void install(PackageContext lpparam) {
        if (!SYSTEMUI_PKG.equals(lpparam.packageName)) return;
        if (!SYSTEMUI_PKG.equals(lpparam.processName)) return;

        Log.i(TAG, "Loaded into " + lpparam.processName);
        HookBridge.log(TAG + ": hooking " + lpparam.processName);

        try {
            HookReflection.findAndHookMethod(
                    "com.android.systemui.SystemUIApplication",
                    lpparam.classLoader,
                    "onCreate",
                    new HookCallback() {
                        @Override
                        protected void afterHookedMethod(MethodHookParam param) {
                            try {
                                Application app = (Application) param.thisObject;
                                IslandManager.init(app);
                                HookBridge.log(TAG + ": IslandManager started in SystemUIApplication");
                            } catch (Throwable t) {
                                Log.e(TAG, "SystemUIApplication.onCreate hook error", t);
                                HookBridge.log(t);
                            }
                        }
                    }
            );
        } catch (Throwable t) {
            Log.e(TAG, "Failed to hook SystemUIApplication.onCreate", t);
            HookBridge.log(t);
        }

        try {
            Class<?> nlClass = HookReflection.findClass(
                    "com.android.systemui.statusbar.NotificationListener",
                    lpparam.classLoader
            );

            HookBridge.hookAllMethods(nlClass, "onNotificationPosted", new HookCallback() {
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

            HookBridge.hookAllMethods(nlClass, "onNotificationRemoved", new HookCallback() {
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
            HookBridge.log(t);
        }
    }
}
