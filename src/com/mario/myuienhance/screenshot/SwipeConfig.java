package com.mario.myuienhance.screenshot;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.util.Log;

import org.json.JSONObject;

/**
 * myui系统增强 - Moto 三指下拉截屏配置与 IPC 协议
 * 作者: Mario
 */
public final class SwipeConfig {
    private static final String TAG = "MYUI-3FSwipe";

    public static final String MODULE_PKG = "com.mario.myuienhance";
    public static final String TARGET_PKG = "com.motorola.actions";
    public static final String PREFS_NAME = "myui_three_finger_swipe_cfg";
    public static final String KEY_JSON = "config_json";

    public static final String ACTION_PING = "com.mario.myuienhance.screenshot.ACTION_PING";
    public static final String ACTION_PONG = "com.mario.myuienhance.screenshot.ACTION_PONG";
    public static final String ACTION_CONFIG = "com.mario.myuienhance.screenshot.ACTION_CONFIG";
    public static final String ACTION_TEST_SCREENSHOT = "com.mario.myuienhance.screenshot.ACTION_TEST_SCREENSHOT";

    public boolean enabled = true;
    public boolean disableOriginalHold = true;
    public boolean pilferPointers = true;
    public boolean vibrateOnTrigger = true;
    public boolean respectBlockedApps = true;
    public boolean skipDuringCall = true;
    public int swipeDistanceDp = 65;
    public int maxJoinMs = 450;

    public static int clampDistanceDp(int dp) {
        return Math.max(35, Math.min(140, dp));
    }

    public static int clampJoinMs(int ms) {
        return Math.max(200, Math.min(800, ms));
    }

    public String toJson() {
        try {
            JSONObject o = new JSONObject();
            o.put("enabled", enabled);
            o.put("disableOriginalHold", disableOriginalHold);
            o.put("pilferPointers", pilferPointers);
            o.put("vibrateOnTrigger", vibrateOnTrigger);
            o.put("respectBlockedApps", respectBlockedApps);
            o.put("skipDuringCall", skipDuringCall);
            o.put("swipeDistanceDp", clampDistanceDp(swipeDistanceDp));
            o.put("maxJoinMs", clampJoinMs(maxJoinMs));
            return o.toString();
        } catch (Throwable t) {
            return "{}";
        }
    }

    public static SwipeConfig fromJson(String json) {
        SwipeConfig c = new SwipeConfig();
        if (json == null || json.trim().isEmpty()) return c;
        try {
            JSONObject o = new JSONObject(json);
            c.enabled = o.optBoolean("enabled", true);
            c.disableOriginalHold = o.optBoolean("disableOriginalHold", true);
            c.pilferPointers = o.optBoolean("pilferPointers", true);
            c.vibrateOnTrigger = o.optBoolean("vibrateOnTrigger", true);
            c.respectBlockedApps = o.optBoolean("respectBlockedApps", true);
            c.skipDuringCall = o.optBoolean("skipDuringCall", true);
            c.swipeDistanceDp = clampDistanceDp(o.optInt("swipeDistanceDp", 65));
            c.maxJoinMs = clampJoinMs(o.optInt("maxJoinMs", 450));
        } catch (Throwable t) {
            Log.w(TAG, "fromJson error: " + t.getMessage());
        }
        return c;
    }

    public static SwipeConfig load(Context ctx) {
        if (ctx == null) return new SwipeConfig();
        try {
            SharedPreferences sp = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
            return fromJson(sp.getString(KEY_JSON, null));
        } catch (Throwable t) {
            return new SwipeConfig();
        }
    }

    public void save(Context ctx) {
        if (ctx == null) return;
        try {
            SharedPreferences sp = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
            sp.edit().putString(KEY_JSON, toJson()).apply();
        } catch (Throwable ignored) {}
    }

    public Intent toConfigIntent() {
        Intent i = new Intent(ACTION_CONFIG);
        i.setPackage(TARGET_PKG);
        i.putExtra(KEY_JSON, toJson());
        return i;
    }
}
