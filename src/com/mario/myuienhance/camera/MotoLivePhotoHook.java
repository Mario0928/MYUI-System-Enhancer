package com.mario.myuienhance.camera;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.os.Build;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.nio.charset.StandardCharsets;
import java.util.Iterator;

import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import de.robv.android.xposed.callbacks.XC_LoadPackage;

/**
 * Moto 实况相机（动态照片 Active Photo）模块
 * 通过 Hook MotCamera5 的 McfUtil.readMcfConfig 动态启用 best-shot-video 能力。
 */
public class MotoLivePhotoHook implements IXposedHookLoadPackage {
    private static final String TAG = "MYUIEnhance-Camera";
    private static final String TARGET_PKG = "com.motorola.camera5";
    public static final String PREFS_NAME = "myui_camera_prefs";
    public static final String ACTION_CAMERA_CONFIG = "com.mario.myuienhance.camera.ACTION_CONFIG";

    private static volatile boolean receiverRegistered = false;

    private static final String[] ALLOW_SCENES = new String[] {
            "DEFAULT",
            "NORMAL",
            "FAST_NORMAL",
            "HDR",
            "HDR_ADVANCED",
            "RAW_HDR",
            "RAW_HDR_NIGHT",
            "RAW_NR",
            "LOW_LIGHT",
            "SUPER_NIGHT",
            "RAW_SUPER_NIGHT",
            "RAW_SN_AUTO",
            "JG_SUPER_NIGHT_AUTO",
            "AS_SUPER_NIGHT_AUTO",
            "SUPER_RESOLUTION",
            "SUPER_RESOLUTION_HDR",
            "RAW_SUPER_RESOLUTION",
            "DISPLAY_FLASH",
            "FLASH"
    };

    @Override
    public void handleLoadPackage(XC_LoadPackage.LoadPackageParam lpparam) {
        if (!TARGET_PKG.equals(lpparam.packageName)) {
            return;
        }
        Log.i(TAG, "Loaded into " + lpparam.packageName + " (" + lpparam.processName + ")");
        XposedBridge.log(TAG + ": hooking " + lpparam.processName);

        try {
            XposedHelpers.findAndHookMethod(
                    "com.motorola.camera.shared.McfUtil",
                    lpparam.classLoader,
                    "readMcfConfig",
                    Context.class,
                    String.class,
                    boolean.class,
                    new XC_MethodHook() {
                        @Override
                        protected void afterHookedMethod(MethodHookParam param) {
                            Object res = param.getResult();
                            if (!(res instanceof byte[])) {
                                return;
                            }
                            Context ctx = param.args != null && param.args.length > 0 && param.args[0] instanceof Context
                                    ? (Context) param.args[0] : null;
                            if (ctx != null) {
                                ensureConfigReceiver(ctx.getApplicationContext());
                            }
                            boolean enabled = true;
                            double preSec = 1.5;
                            double postSec = 1.5;
                            if (ctx != null) {
                                try {
                                    SharedPreferences sp = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
                                    enabled = sp.getBoolean("live_photo_enabled", true);
                                    preSec = sp.getInt("pre_capture_ds", 15) / 10.0;
                                    postSec = sp.getInt("post_capture_ds", 15) / 10.0;
                                } catch (Throwable ignored) {}
                            }
                            if (!enabled) {
                                Log.i(TAG, "Live Photo disabled by user config");
                                return;
                            }
                            try {
                                byte[] patched = patchMcfConfig((byte[]) res, preSec, postSec);
                                if (patched != null) {
                                    param.setResult(patched);
                                }
                            } catch (Throwable t) {
                                Log.e(TAG, "Failed to patch MCF config", t);
                                XposedBridge.log(t);
                            }
                        }
                    }
            );
            Log.i(TAG, "Hooked McfUtil.readMcfConfig successfully");
        } catch (Throwable t) {
            Log.e(TAG, "Failed to hook McfUtil.readMcfConfig", t);
            XposedBridge.log(t);
        }
    }

    private static void ensureConfigReceiver(final Context appCtx) {
        if (appCtx == null || receiverRegistered) return;
        receiverRegistered = true;
        try {
            IntentFilter f = new IntentFilter(ACTION_CAMERA_CONFIG);
            BroadcastReceiver r = new BroadcastReceiver() {
                @Override
                public void onReceive(Context context, Intent intent) {
                    if (intent == null) return;
                    SharedPreferences sp = appCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
                    sp.edit()
                            .putBoolean("live_photo_enabled", intent.getBooleanExtra("live_photo_enabled", true))
                            .putInt("pre_capture_ds", intent.getIntExtra("pre_capture_ds", 15))
                            .putInt("post_capture_ds", intent.getIntExtra("post_capture_ds", 15))
                            .apply();
                    Log.i(TAG, "Updated camera live photo prefs");
                }
            };
            if (Build.VERSION.SDK_INT >= 33) {
                appCtx.registerReceiver(r, f, Context.RECEIVER_EXPORTED);
            } else {
                appCtx.registerReceiver(r, f);
            }
        } catch (Throwable ignored) {}
    }

    private static byte[] patchMcfConfig(byte[] raw, double preSec, double postSec) throws Exception {
        String text = new String(raw, StandardCharsets.UTF_8);
        JSONObject root = new JSONObject(text);
        boolean modified = false;

        Iterator<String> keys = root.keys();
        while (keys.hasNext()) {
            String key = keys.next();
            JSONObject dev = root.optJSONObject(key);
            if (dev == null) continue;
            if (!dev.has("best-shot-video") && !dev.has("imagers")) continue;

            int sensorCount = 4;
            JSONArray imagers = dev.optJSONArray("imagers");
            if (imagers != null && imagers.length() > 0) {
                sensorCount = imagers.length();
            } else {
                JSONObject oldBsv = dev.optJSONObject("best-shot-video");
                if (oldBsv != null) {
                    JSONArray oldEn = oldBsv.optJSONArray("enable");
                    if (oldEn != null && oldEn.length() > 0) {
                        sensorCount = oldEn.length();
                    }
                }
            }

            JSONObject bsv = new JSONObject();
            bsv.put("enable", boolArray(sensorCount, true));
            bsv.put("time-before-capture-s", doubleArray(sensorCount, preSec));
            bsv.put("time-after-capture-s", doubleArray(sensorCount, postSec));
            bsv.put("minNumberOfAnalysisFrames", intArray(sensorCount, 10));
            bsv.put("subjectMotionThreshold", doubleArray(sensorCount, 0.5));
            bsv.put("percentageOfFrames", doubleArray(sensorCount, 0.5));

            JSONArray scenes = new JSONArray();
            for (String s : ALLOW_SCENES) {
                scenes.put(s);
            }
            bsv.put("allow-scenes", scenes);

            dev.put("best-shot-video", bsv);
            modified = true;
            Log.i(TAG, "Enabled best-shot-video for device=" + key + " sensors=" + sensorCount + " pre=" + preSec + "s post=" + postSec + "s");
            XposedBridge.log(TAG + ": enabled best-shot-video for device=" + key + " sensors=" + sensorCount);
        }

        return modified ? root.toString().getBytes(StandardCharsets.UTF_8) : null;
    }

    private static JSONArray boolArray(int n, boolean val) {
        JSONArray arr = new JSONArray();
        for (int i = 0; i < n; i++) arr.put(val);
        return arr;
    }

    private static JSONArray intArray(int n, int val) {
        JSONArray arr = new JSONArray();
        for (int i = 0; i < n; i++) arr.put(val);
        return arr;
    }

    private static JSONArray doubleArray(int n, double val) throws Exception {
        JSONArray arr = new JSONArray();
        for (int i = 0; i < n; i++) arr.put(val);
        return arr;
    }
}
