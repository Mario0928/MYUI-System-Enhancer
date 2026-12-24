package com.mario.myuienhance.screenshot;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;

/**
 * myui系统增强 - 系统框架附加增强配置
 * 包含：
 * 1. 去除截屏/录屏限制 (FLAG_SECURE + SensitiveContent + 截屏回调屏蔽)
 * 2. 开机解锁后自动静默唤醒 Moto 笔记（自动注入 Hook 并刷新待办小组件）
 */
public final class SystemEnhanceConfig {
    public static final String MODULE_PKG = "com.mario.myuienhance";
    public static final String PREFS_NAME = "myui_system_enhance_cfg";
    public static final String SYS_CFG_PATH = "/data/system/myui_enhance_sys_cfg.json";
    public static final String KEY_JSON = "sys_cfg_json";

    public static final String ACTION_PING = "com.mario.myuienhance.sys.ACTION_PING";
    public static final String ACTION_PONG = "com.mario.myuienhance.sys.ACTION_PONG";
    public static final String ACTION_CONFIG = "com.mario.myuienhance.sys.ACTION_CONFIG";
    public static final String ACTION_WAKE_NOTES = "com.mario.myuienhance.sys.ACTION_WAKE_NOTES";

    public boolean disableSecureFlag = true;
    public boolean blockCaptureNotify = true;
    public boolean autoWakeNotesOnBoot = true;

    public String toJson() {
        try {
            JSONObject o = new JSONObject();
            o.put("disableSecureFlag", disableSecureFlag);
            o.put("blockCaptureNotify", blockCaptureNotify);
            o.put("autoWakeNotesOnBoot", autoWakeNotesOnBoot);
            return o.toString();
        } catch (Throwable t) {
            return "{}";
        }
    }

    public static SystemEnhanceConfig fromJson(String json) {
        SystemEnhanceConfig c = new SystemEnhanceConfig();
        if (json == null || json.trim().isEmpty()) return c;
        try {
            JSONObject o = new JSONObject(json);
            c.disableSecureFlag = o.optBoolean("disableSecureFlag", true);
            c.blockCaptureNotify = o.optBoolean("blockCaptureNotify", true);
            c.autoWakeNotesOnBoot = o.optBoolean("autoWakeNotesOnBoot", true);
        } catch (Throwable ignored) {}
        return c;
    }

    public static SystemEnhanceConfig loadApp(Context ctx) {
        if (ctx == null) return new SystemEnhanceConfig();
        try {
            SharedPreferences sp = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
            return fromJson(sp.getString(KEY_JSON, null));
        } catch (Throwable t) {
            return new SystemEnhanceConfig();
        }
    }

    public void saveApp(Context ctx) {
        if (ctx == null) return;
        try {
            SharedPreferences sp = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
            sp.edit().putString(KEY_JSON, toJson()).apply();
        } catch (Throwable ignored) {}
    }

    public static SystemEnhanceConfig loadSystemFile() {
        try {
            File f = new File(SYS_CFG_PATH);
            if (!f.exists()) return new SystemEnhanceConfig();
            ByteArrayOutputStream baos = new ByteArrayOutputStream();
            try (FileInputStream fis = new FileInputStream(f)) {
                byte[] buf = new byte[1024];
                int n;
                while ((n = fis.read(buf)) > 0) baos.write(buf, 0, n);
            }
            return fromJson(new String(baos.toByteArray(), StandardCharsets.UTF_8));
        } catch (Throwable t) {
            return new SystemEnhanceConfig();
        }
    }

    public void saveSystemFile() {
        try {
            File f = new File(SYS_CFG_PATH);
            try (FileOutputStream fos = new FileOutputStream(f)) {
                fos.write(toJson().getBytes(StandardCharsets.UTF_8));
            }
        } catch (Throwable ignored) {}
    }

    public Intent toConfigIntent() {
        Intent i = new Intent(ACTION_CONFIG);
        i.setPackage("android");
        i.putExtra(KEY_JSON, toJson());
        return i;
    }
}
