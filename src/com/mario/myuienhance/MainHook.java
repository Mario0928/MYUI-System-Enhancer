package com.mario.myuienhance;

import com.mario.myuienhance.camera.MotoLivePhotoHook;
import com.mario.myuienhance.fcm.FcmSystemHook;
import com.mario.myuienhance.island.MotoIslandHook;
import com.mario.myuienhance.notes.MotoNotesHook;
import com.mario.myuienhance.systemui.PinUnlockHook;
import com.xiaodi.tripsync.TripSyncModule;

import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.callbacks.XC_LoadPackage;

/**
 * myui系统增强 - 统一 Xposed 入口
 * 作者: Mario
 *
 * 作用域:
 *  - android                      -> FCM 推送增强 + 方案B去国行 GMS 限制 + 防安全中心强杀保护
 *  - com.android.systemui         -> MOTO 灵动岛 + 锁屏 PIN 自动确认解锁
 *  - com.motorola.camera5         -> Moto 实况相机（动态照片）
 *  - com.motorola.cn.smartservice -> 摩托行程同步（AI 出行）
 *  - com.motorola.stylus          -> Moto 笔记增强（防复制空白 + 去绘图选项 + 2×2 待办桌面小组件）
 */
public final class MainHook implements IXposedHookLoadPackage {

    @Override
    public void handleLoadPackage(XC_LoadPackage.LoadPackageParam lpparam) throws Throwable {
        if (lpparam == null || lpparam.packageName == null) {
            return;
        }
        String pkg = lpparam.packageName;
        if ("android".equals(pkg)) {
            new FcmSystemHook().handleLoadPackage(lpparam);
        } else if ("com.android.systemui".equals(pkg)) {
            new MotoIslandHook().handleLoadPackage(lpparam);
            new PinUnlockHook().handleLoadPackage(lpparam);
        } else if ("com.motorola.camera5".equals(pkg)) {
            new MotoLivePhotoHook().handleLoadPackage(lpparam);
        } else if ("com.motorola.cn.smartservice".equals(pkg)) {
            new TripSyncModule().handleLoadPackage(lpparam);
        } else if ("com.motorola.stylus".equals(pkg)) {
            new MotoNotesHook().handleLoadPackage(lpparam);
        }
    }
}
