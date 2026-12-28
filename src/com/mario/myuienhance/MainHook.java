package com.mario.myuienhance;

import com.mario.myuienhance.callrec.WeChatCallRecHook;
import com.mario.myuienhance.camera.MotoLivePhotoHook;
import com.mario.myuienhance.camstab.CameraStabHook;
import com.mario.myuienhance.fcm.FcmSystemHook;
import com.mario.myuienhance.hooks.HookBridge;
import com.mario.myuienhance.hooks.PackageContext;
import com.mario.myuienhance.hooks.PackageHook;
import com.mario.myuienhance.island.MotoIslandHook;
import com.mario.myuienhance.notes.MotoNotesHook;
import com.mario.myuienhance.screenshot.SystemEnhanceHook;
import com.mario.myuienhance.screenshot.ThreeFingerSwipeHook;
import com.mario.myuienhance.systemui.PinUnlockHook;
import com.xiaodi.tripsync.TripSyncModule;

import io.github.libxposed.api.XposedModule;

public final class MainHook extends XposedModule {
    private String processName;

    @Override
    public void onModuleLoaded(ModuleLoadedParam param) {
        processName = param.getProcessName();
        HookBridge.initialize(this);
    }

    @Override
    public void onSystemServerStarting(SystemServerStartingParam param) {
        // Existing system-server features use the legacy logical process name "android".
        PackageContext context = new PackageContext("android", "android", param.getClassLoader());
        install(context, new FcmSystemHook(), new SystemEnhanceHook(), new WeChatCallRecHook());
    }

    @Override
    public void onPackageReady(PackageReadyParam param) {
        if (!param.isFirstPackage()) return;
        String name = param.getPackageName();
        PackageContext context = new PackageContext(name, processName, param.getClassLoader());
        switch (name) {
            case "android", "com.mario.myuienhance" -> { }
            case "com.android.systemui" -> install(context, new MotoIslandHook(), new PinUnlockHook());
            case "com.motorola.actions" -> install(context, new ThreeFingerSwipeHook());
            case "com.motorola.camera5" -> install(context, new MotoLivePhotoHook(), new CameraStabHook());
            case "com.motorola.cn.smartservice" -> install(context, new TripSyncModule());
            case "com.motorola.stylus" -> install(context, new MotoNotesHook());
            default -> install(context, new CameraStabHook());
        }
    }

    private void install(PackageContext context, PackageHook... features) {
        for (PackageHook feature : features) {
            try {
                feature.install(context);
            } catch (Throwable failure) {
                log(android.util.Log.ERROR, "MYUIEnhance",
                        "Could not initialize " + feature.getClass().getSimpleName(), failure);
            }
        }
    }
}
