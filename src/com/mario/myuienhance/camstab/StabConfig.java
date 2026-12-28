package com.mario.myuienhance.camstab;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.util.Log;

import org.json.JSONObject;

import de.robv.android.xposed.XSharedPreferences;

/**
 * myui系统增强 - 相机防抖配置模型与跨进程同步 (LSPosed XSharedPreferences + Broadcast 热更新)
 * 作者: Mario
 */
public final class StabConfig {
    private static final String TAG = "MYUI-CamStab-Cfg";

    public static final String MODULE_PKG = "com.mario.myuienhance";
    public static final String PREFS_NAME = "myui_cam_stab_prefs";
    public static final String KEY_JSON = "config_json";

    public static final String ACTION_CONFIG = "com.mario.myuienhance.camstab.ACTION_CONFIG";
    public static final String ACTION_PING = "com.mario.myuienhance.camstab.ACTION_PING";
    public static final String ACTION_PONG = "com.mario.myuienhance.camstab.ACTION_PONG";

    public static final int FAST_SHUTTER_OFF = 0;
    public static final int FAST_SHUTTER_BALANCED = 1; // 锁 24-30fps 防止室内慢快门糊片
    public static final int FAST_SHUTTER_STRONG = 2;   // 叠加 ACTION/SPORTS 运动防糊场景模式

    public boolean enabled = true;
    public boolean hwEisEnabled = true;          // 硬件 EIS / Vidhance 强启 (Camera1 + Camera2 SessionParams)
    public boolean hwMfnrZslEnabled = true;      // 开启高通 MFNR 多帧对齐 + ZSL + 连续对焦 + 高画质降噪锐化
    public int fastShutterMode = FAST_SHUTTER_BALANCED;
    public boolean steadyShutterEnabled = true;  // 陀螺仪「稳手快门」避开按快门瞬间的手指震动
    public int steadyThresholdDps = 12;          // 稳态角速度阈值 (°/s), 范围 4..35
    public int steadyMaxWaitMs = 260;            // 最大稳态等待上限 (ms), 范围 100..600
    public boolean previewGyroEnabled = true;    // 实时 120Hz 陀螺仪取景防抖
    public int previewStrengthPct = 85;          // 取景防抖补偿强度 (%), 范围 0..120
    public int previewOverscanPct = 10;          // 预览边缘裁切余量 (%), 范围 4..18
    public boolean showHudIndicator = true;      // 取景顶部迷你稳手状态胶囊

    public void clamp() {
        if (fastShutterMode < FAST_SHUTTER_OFF || fastShutterMode > FAST_SHUTTER_STRONG) {
            fastShutterMode = FAST_SHUTTER_BALANCED;
        }
        if (steadyThresholdDps < 4) steadyThresholdDps = 4;
        if (steadyThresholdDps > 35) steadyThresholdDps = 35;
        if (steadyMaxWaitMs < 100) steadyMaxWaitMs = 100;
        if (steadyMaxWaitMs > 600) steadyMaxWaitMs = 600;
        if (previewStrengthPct < 0) previewStrengthPct = 0;
        if (previewStrengthPct > 120) previewStrengthPct = 120;
        if (previewOverscanPct < 4) previewOverscanPct = 4;
        if (previewOverscanPct > 18) previewOverscanPct = 18;
    }

    public float steadyThresholdRadPerSec() {
        return (float) (steadyThresholdDps * Math.PI / 180.0);
    }

    public String toJson() {
        clamp();
        try {
            JSONObject o = new JSONObject();
            o.put("enabled", enabled);
            o.put("hwEisEnabled", hwEisEnabled);
            o.put("hwMfnrZslEnabled", hwMfnrZslEnabled);
            o.put("fastShutterMode", fastShutterMode);
            o.put("steadyShutterEnabled", steadyShutterEnabled);
            o.put("steadyThresholdDps", steadyThresholdDps);
            o.put("steadyMaxWaitMs", steadyMaxWaitMs);
            o.put("previewGyroEnabled", previewGyroEnabled);
            o.put("previewStrengthPct", previewStrengthPct);
            o.put("previewOverscanPct", previewOverscanPct);
            o.put("showHudIndicator", showHudIndicator);
            return o.toString();
        } catch (Throwable t) {
            return "{}";
        }
    }

    public static StabConfig fromJson(String json) {
        StabConfig c = new StabConfig();
        if (json == null || json.isEmpty()) return c;
        try {
            JSONObject o = new JSONObject(json);
            c.enabled = o.optBoolean("enabled", true);
            c.hwEisEnabled = o.optBoolean("hwEisEnabled", true);
            c.hwMfnrZslEnabled = o.optBoolean("hwMfnrZslEnabled", true);
            c.fastShutterMode = o.optInt("fastShutterMode", FAST_SHUTTER_BALANCED);
            c.steadyShutterEnabled = o.optBoolean("steadyShutterEnabled", true);
            c.steadyThresholdDps = o.optInt("steadyThresholdDps", 12);
            c.steadyMaxWaitMs = o.optInt("steadyMaxWaitMs", 260);
            c.previewGyroEnabled = o.optBoolean("previewGyroEnabled", true);
            c.previewStrengthPct = o.optInt("previewStrengthPct", 85);
            c.previewOverscanPct = o.optInt("previewOverscanPct", 10);
            c.showHudIndicator = o.optBoolean("showHudIndicator", true);
        } catch (Throwable ignored) {}
        c.clamp();
        return c;
    }

    @SuppressWarnings("deprecation")
    public static SharedPreferences openWritablePrefs(Context ctx) {
        try {
            return ctx.getSharedPreferences(PREFS_NAME, Context.MODE_WORLD_READABLE);
        } catch (SecurityException e) {
            return ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        }
    }

    @SuppressWarnings("deprecation")
    public static boolean isLSPosedXPrefsActive(Context ctx) {
        try {
            ctx.getSharedPreferences(PREFS_NAME, Context.MODE_WORLD_READABLE);
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    public static StabConfig loadFromApp(Context ctx) {
        SharedPreferences sp = openWritablePrefs(ctx);
        String json = sp.getString(KEY_JSON, null);
        if (json != null && !json.isEmpty()) {
            return fromJson(json);
        }
        return new StabConfig();
    }

    public void saveToApp(Context ctx) {
        clamp();
        SharedPreferences sp = openWritablePrefs(ctx);
        sp.edit().putString(KEY_JSON, toJson()).commit();
    }

    public static StabConfig loadFromXPrefs() {
        try {
            XSharedPreferences xsp = new XSharedPreferences(MODULE_PKG, PREFS_NAME);
            xsp.reload();
            String json = xsp.getString(KEY_JSON, null);
            if (json != null && !json.isEmpty()) {
                return fromJson(json);
            }
        } catch (Throwable t) {
            Log.d(TAG, "loadFromXPrefs fallback: " + t.getMessage());
        }
        return new StabConfig();
    }

    public Intent toConfigIntent(String targetPkg) {
        Intent i = new Intent(ACTION_CONFIG);
        if (targetPkg != null && !targetPkg.isEmpty()) {
            i.setPackage(targetPkg);
        }
        i.putExtra(KEY_JSON, toJson());
        return i;
    }

    public static String fastShutterLabel(int mode) {
        if (mode == FAST_SHUTTER_OFF) return "关闭";
        if (mode == FAST_SHUTTER_STRONG) return "强力（锁高帧 + 运动防糊场景）";
        return "稳健（锁 24–30fps 防室内慢快门）";
    }
}
