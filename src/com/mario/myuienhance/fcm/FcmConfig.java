package com.mario.myuienhance.fcm;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.Set;

/**
 * myui系统增强 - FCM 推送增强 / 方案B去国行GMS / 防安全中心强杀 配置中心
 * 作者: Mario
 */
public final class FcmConfig {
    private static final String TAG = "MYUIEnhance-FCM";

    public static final String MODULE_PKG = "com.mario.myuienhance";
    public static final String PREFS_NAME = "myui_fcm_config";
    public static final String KEY_JSON = "config_json";
    public static final String SYSTEM_CONFIG_PATH = "/data/system/myui_enhance_fcm.json";

    public static final String ACTION_PING = "com.mario.myuienhance.fcm.ACTION_PING";
    public static final String ACTION_PONG = "com.mario.myuienhance.fcm.ACTION_PONG";
    public static final String ACTION_CONFIG = "com.mario.myuienhance.fcm.ACTION_CONFIG";
    public static final String ACTION_HEARTBEAT_NOW = "com.mario.myuienhance.fcm.ACTION_HEARTBEAT_NOW";

    public static final String[] DEFAULT_FCM_PKGS = new String[] {
            "com.tencent.mm",
            "com.microsoft.office.outlook",
            "org.telegram.messenger",
            "org.telegram.messenger.web",
            "com.google.android.gm",
            "com.openai.chatgpt",
            "com.github.android",
            "com.taobao.idlefish",
            "com.ss.android.lark",
            "com.xingin.xhs"
    };

    public static final String[] DEFAULT_GUARD_PKGS = new String[] {
            "com.follow.clash",
            "com.huawei.hwid",
            "one.yufz.hmspush",
            "com.tencent.mm",
            "com.microsoft.office.outlook",
            "org.telegram.messenger",
            "org.telegram.messenger.web",
            "com.google.android.gm",
            "com.openai.chatgpt",
            "com.github.android",
            "com.taobao.idlefish",
            "li.songe.gkd"
    };

    public boolean fcmEnabled = true;
    public boolean removeCnGms = true;
    public boolean blockDeviceGuardKill = true;
    public boolean hmsSelfStartBypass = true;
    public boolean heartbeatEnabled = true;
    public int heartbeatIntervalSec = 240;

    public final Set<String> fcmAllowList = new LinkedHashSet<>();
    public final Set<String> guardProtectList = new LinkedHashSet<>();

    public FcmConfig() {
        fcmAllowList.addAll(Arrays.asList(DEFAULT_FCM_PKGS));
        guardProtectList.addAll(Arrays.asList(DEFAULT_GUARD_PKGS));
    }

    public boolean isFcmAllowed(String pkg) {
        return pkg != null && fcmAllowList.contains(pkg);
    }

    public boolean isGuardProtected(String pkg) {
        if (pkg == null) return false;
        return guardProtectList.contains(pkg) || fcmAllowList.contains(pkg);
    }

    public String toJson() {
        try {
            JSONObject o = new JSONObject();
            o.put("fcmEnabled", fcmEnabled);
            o.put("removeCnGms", removeCnGms);
            o.put("blockDeviceGuardKill", blockDeviceGuardKill);
            o.put("hmsSelfStartBypass", hmsSelfStartBypass);
            o.put("heartbeatEnabled", heartbeatEnabled);
            o.put("heartbeatIntervalSec", clampHeartbeat(heartbeatIntervalSec));

            JSONArray fcmArr = new JSONArray();
            for (String p : fcmAllowList) fcmArr.put(p);
            o.put("fcmAllowList", fcmArr);

            JSONArray gdArr = new JSONArray();
            for (String p : guardProtectList) gdArr.put(p);
            o.put("guardProtectList", gdArr);
            return o.toString();
        } catch (Throwable t) {
            return "{}";
        }
    }

    public static FcmConfig fromJson(String json) {
        FcmConfig c = new FcmConfig();
        if (json == null || json.trim().isEmpty()) return c;
        try {
            JSONObject o = new JSONObject(json);
            c.fcmEnabled = o.optBoolean("fcmEnabled", true);
            c.removeCnGms = o.optBoolean("removeCnGms", true);
            c.blockDeviceGuardKill = o.optBoolean("blockDeviceGuardKill", true);
            c.hmsSelfStartBypass = o.optBoolean("hmsSelfStartBypass", true);
            c.heartbeatEnabled = o.optBoolean("heartbeatEnabled", true);
            c.heartbeatIntervalSec = clampHeartbeat(o.optInt("heartbeatIntervalSec", 240));

            if (o.has("fcmAllowList")) {
                c.fcmAllowList.clear();
                JSONArray arr = o.optJSONArray("fcmAllowList");
                if (arr != null) {
                    for (int i = 0; i < arr.length(); i++) {
                        String p = arr.optString(i, "").trim();
                        if (!p.isEmpty()) c.fcmAllowList.add(p);
                    }
                }
            }
            if (o.has("guardProtectList")) {
                c.guardProtectList.clear();
                JSONArray arr = o.optJSONArray("guardProtectList");
                if (arr != null) {
                    for (int i = 0; i < arr.length(); i++) {
                        String p = arr.optString(i, "").trim();
                        if (!p.isEmpty()) c.guardProtectList.add(p);
                    }
                }
            }
        } catch (Throwable t) {
            Log.w(TAG, "fromJson parse error: " + t.getMessage());
        }
        return c;
    }

    public static int clampHeartbeat(int sec) {
        return Math.max(90, Math.min(600, sec));
    }

    public static FcmConfig loadApp(Context ctx) {
        try {
            SharedPreferences sp = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
            String json = sp.getString(KEY_JSON, null);
            return fromJson(json);
        } catch (Throwable t) {
            return new FcmConfig();
        }
    }

    public void saveApp(Context ctx) {
        try {
            SharedPreferences sp = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
            sp.edit().putString(KEY_JSON, toJson()).apply();
        } catch (Throwable ignored) {}
    }

    public Intent toConfigBroadcastIntent() {
        Intent i = new Intent(ACTION_CONFIG);
        i.setPackage("android");
        i.putExtra(KEY_JSON, toJson());
        return i;
    }

    /**
     * Reads config from /data/system/myui_enhance_fcm.json inside system_server (available at earliest boot).
     */
    public static FcmConfig loadSystemFile() {
        File f = new File(SYSTEM_CONFIG_PATH);
        if (!f.exists() || !f.canRead()) {
            return new FcmConfig();
        }
        FileInputStream fis = null;
        try {
            fis = new FileInputStream(f);
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            byte[] buf = new byte[2048];
            int n;
            while ((n = fis.read(buf)) > 0) {
                bos.write(buf, 0, n);
            }
            return fromJson(bos.toString("UTF-8"));
        } catch (Throwable t) {
            Log.w(TAG, "loadSystemFile error: " + t.getMessage());
            return new FcmConfig();
        } finally {
            if (fis != null) try { fis.close(); } catch (Throwable ignored) {}
        }
    }

    /**
     * Atomically writes config to /data/system/myui_enhance_fcm.json inside system_server.
     */
    public void saveSystemFile() {
        File dst = new File(SYSTEM_CONFIG_PATH);
        File tmp = new File(SYSTEM_CONFIG_PATH + ".tmp");
        FileOutputStream fos = null;
        try {
            fos = new FileOutputStream(tmp);
            fos.write(toJson().getBytes("UTF-8"));
            fos.getFD().sync();
            fos.close();
            fos = null;
            tmp.setReadable(true, true);
            tmp.setWritable(true, true);
            if (!tmp.renameTo(dst)) {
                // Fallback direct write
                fos = new FileOutputStream(dst);
                fos.write(toJson().getBytes("UTF-8"));
                fos.flush();
                fos.close();
                fos = null;
                tmp.delete();
            }
        } catch (Throwable t) {
            Log.w(TAG, "saveSystemFile error: " + t.getMessage());
        } finally {
            if (fos != null) try { fos.close(); } catch (Throwable ignored) {}
        }
    }
}
