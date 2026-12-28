package com.mario.myuienhance;

import com.mario.myuienhance.callrec.WeChatCallRecHook;
import com.mario.myuienhance.camera.MotoLivePhotoHook;
import com.mario.myuienhance.camstab.CameraStabHook;
import com.mario.myuienhance.fcm.FcmSystemHook;
import com.mario.myuienhance.island.MotoIslandHook;
import com.mario.myuienhance.notes.MotoNotesHook;
import com.mario.myuienhance.screenshot.SystemEnhanceHook;
import com.mario.myuienhance.screenshot.ThreeFingerSwipeHook;
import com.mario.myuienhance.systemui.PinUnlockHook;
import com.xiaodi.tripsync.TripSyncModule;

import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.callbacks.XC_LoadPackage;

/**
 * myui系统增强 - 统一 Xposed 入口 (v1.6.0 九合一)
 * 作者: Mario
 *
 * 作用域:
 *  - android                      -> FCM/HMS 推送增强 + 方案B去国行 GMS + 防安全中心强杀
 *                                    + 去除截屏/录屏限制 (FLAG_SECURE)
 *                                    + 系统级微信通话双向自动录音
 *                                    + 开机解锁后自动静默唤醒 Moto 笔记
 *  - com.android.systemui         -> MOTO 灵动岛 + 锁屏 PIN 自动确认解锁
 *  - com.motorola.actions         -> Moto 三指下拉截屏
 *  - com.motorola.camera5         -> Moto 实况相机（动态照片）+ 通用相机防抖增强
 *  - com.motorola.cn.smartservice -> 摩托行程同步（AI 出行）
 *  - com.motorola.stylus          -> Moto 笔记增强（防复制空白 + 去绘图选项 + 2×2 待办桌面小组件）
 *  - 任意勾选的第三方应用（如微信/QQ/支付宝等）-> 通用相机防抖增强（纯标准框架 API，不限微信版本）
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
            new SystemEnhanceHook().handleLoadPackage(lpparam);
            new WeChatCallRecHook().handleLoadPackage(lpparam);
        } else if ("com.android.systemui".equals(pkg)) {
            new MotoIslandHook().handleLoadPackage(lpparam);
            new PinUnlockHook().handleLoadPackage(lpparam);
        } else if ("com.motorola.actions".equals(pkg)) {
            new ThreeFingerSwipeHook().handleLoadPackage(lpparam);
        } else if ("com.motorola.camera5".equals(pkg)) {
            new MotoLivePhotoHook().handleLoadPackage(lpparam);
            new CameraStabHook().handleLoadPackage(lpparam);
        } else if ("com.motorola.cn.smartservice".equals(pkg)) {
            new TripSyncModule().handleLoadPackage(lpparam);
        } else if ("com.motorola.stylus".equals(pkg)) {
            new MotoNotesHook().handleLoadPackage(lpparam);
        } else if (!"com.mario.myuienhance".equals(pkg)) {
            // 任意用户在 LSPosed 中勾选的相机/社交应用（微信、QQ、支付宝等）均自动获得五层防抖增强
            new CameraStabHook().handleLoadPackage(lpparam);
        }
    }
}
