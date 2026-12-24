package com.mario.myuienhance.callrec;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;

/**
 * myui系统增强 - 系统级微信通话录音配置与 IPC 常量
 * 作者: Mario
 */
public final class CallRecConfig {

    public static final String PKG = "com.mario.myuienhance";
    public static final String TAG = "MYUI-CallRec";

    public static final String SYS_CFG_PATH = "/data/system/myui_callrec_cfg.json";
    public static final String PROVIDER_AUTHORITY = "com.mario.myuienhance.callrec.sink";
    public static final String SHARE_AUTHORITY = "com.mario.myuienhance.callrec.files";

    public static final String ACTION_CMD = "com.mario.myuienhance.callrec.ACTION_CMD";
    public static final String ACTION_STATUS_REPLY = "com.mario.myuienhance.callrec.ACTION_STATUS_REPLY";
    public static final String ACTION_RECORDINGS_UPDATED = "com.mario.myuienhance.callrec.ACTION_RECORDINGS_UPDATED";

    public static final String EXTRA_CMD = "cmd";
    public static final String EXTRA_CONFIG_JSON = "config_json";
    public static final String EXTRA_STATUS_JSON = "status_json";

    public static final String CMD_PING = "PING";
    public static final String CMD_RELOAD_CONFIG = "RELOAD_CONFIG";
    public static final String CMD_MANUAL_START = "MANUAL_START";
    public static final String CMD_MANUAL_STOP = "MANUAL_STOP";
    public static final String CMD_SELF_TEST = "SELF_TEST";

    public static final String PREF_NAME = "myui_wechat_callrec_prefs";

    public static final String FMT_M4A = "m4a";
    public static final String FMT_WAV = "wav";

    public static final String CH_MONO = "mono";
    public static final String CH_STEREO = "stereo";

    public static final int TX_SRC_AUTO = 0;
    public static final int TX_SRC_VOICE_RECOGNITION = 6;
    public static final int TX_SRC_MIC = 1;
    public static final int TX_SRC_UNPROCESSED = 9;

    public boolean enabled = true;
    public boolean includeDualWeChat = true;
    public boolean includeOtherVoip = false;
    public String format = FMT_M4A;
    public String channelMode = CH_MONO;
    public int txSourceMode = TX_SRC_AUTO;
    public float rxGain = 1.2f;
    public float txGain = 1.2f;
    public int hangupDebounceMs = 3000;
    public int minDurationSec = 1;
    public boolean exportToMediaStore = true;
    public boolean showNotification = true;

    public static CallRecConfig fromPrefs(Context ctx) {
        CallRecConfig c = new CallRecConfig();
        if (ctx == null) return c;
        SharedPreferences sp = ctx.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE);
        c.enabled = sp.getBoolean("enabled", true);
        c.includeDualWeChat = sp.getBoolean("includeDualWeChat", true);
        c.includeOtherVoip = sp.getBoolean("includeOtherVoip", false);
        c.format = sp.getString("format", FMT_M4A);
        c.channelMode = sp.getString("channelMode", CH_MONO);
        c.txSourceMode = sp.getInt("txSourceMode", TX_SRC_AUTO);
        c.rxGain = clampFloat(sp.getFloat("rxGain", 1.2f), 0.5f, 3.0f);
        c.txGain = clampFloat(sp.getFloat("txGain", 1.2f), 0.5f, 3.0f);
        c.hangupDebounceMs = clampInt(sp.getInt("hangupDebounceMs", 3000), 1000, 6000);
        c.minDurationSec = clampInt(sp.getInt("minDurationSec", 1), 0, 10);
        c.exportToMediaStore = sp.getBoolean("exportToMediaStore", true);
        c.showNotification = sp.getBoolean("showNotification", true);
        return c;
    }

    public void saveToPrefs(Context ctx) {
        if (ctx == null) return;
        SharedPreferences sp = ctx.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE);
        sp.edit()
                .putBoolean("enabled", enabled)
                .putBoolean("includeDualWeChat", includeDualWeChat)
                .putBoolean("includeOtherVoip", includeOtherVoip)
                .putString("format", format)
                .putString("channelMode", channelMode)
                .putInt("txSourceMode", txSourceMode)
                .putFloat("rxGain", clampFloat(rxGain, 0.5f, 3.0f))
                .putFloat("txGain", clampFloat(txGain, 0.5f, 3.0f))
                .putInt("hangupDebounceMs", clampInt(hangupDebounceMs, 1000, 6000))
                .putInt("minDurationSec", clampInt(minDurationSec, 0, 10))
                .putBoolean("exportToMediaStore", exportToMediaStore)
                .putBoolean("showNotification", showNotification)
                .apply();
    }

    public static CallRecConfig loadSystemFile() {
        try {
            File f = new File(SYS_CFG_PATH);
            if (!f.exists()) return new CallRecConfig();
            ByteArrayOutputStream baos = new ByteArrayOutputStream();
            try (FileInputStream fis = new FileInputStream(f)) {
                byte[] buf = new byte[1024];
                int n;
                while ((n = fis.read(buf)) > 0) baos.write(buf, 0, n);
            }
            return fromJson(new String(baos.toByteArray(), StandardCharsets.UTF_8));
        } catch (Throwable t) {
            return new CallRecConfig();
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

    public String toJson() {
        JSONObject j = new JSONObject();
        try {
            j.put("enabled", enabled);
            j.put("includeDualWeChat", includeDualWeChat);
            j.put("includeOtherVoip", includeOtherVoip);
            j.put("format", format);
            j.put("channelMode", channelMode);
            j.put("txSourceMode", txSourceMode);
            j.put("rxGain", (double) rxGain);
            j.put("txGain", (double) txGain);
            j.put("hangupDebounceMs", hangupDebounceMs);
            j.put("minDurationSec", minDurationSec);
            j.put("exportToMediaStore", exportToMediaStore);
            j.put("showNotification", showNotification);
        } catch (Throwable ignored) {}
        return j.toString();
    }

    public static CallRecConfig fromJson(String json) {
        CallRecConfig c = new CallRecConfig();
        if (json == null || json.isEmpty()) return c;
        try {
            JSONObject j = new JSONObject(json);
            c.enabled = j.optBoolean("enabled", true);
            c.includeDualWeChat = j.optBoolean("includeDualWeChat", true);
            c.includeOtherVoip = j.optBoolean("includeOtherVoip", false);
            String fmt = j.optString("format", FMT_M4A);
            c.format = FMT_WAV.equalsIgnoreCase(fmt) ? FMT_WAV : FMT_M4A;
            String ch = j.optString("channelMode", CH_MONO);
            c.channelMode = CH_STEREO.equalsIgnoreCase(ch) ? CH_STEREO : CH_MONO;
            c.txSourceMode = j.optInt("txSourceMode", TX_SRC_AUTO);
            c.rxGain = clampFloat((float) j.optDouble("rxGain", 1.2), 0.5f, 3.0f);
            c.txGain = clampFloat((float) j.optDouble("txGain", 1.2), 0.5f, 3.0f);
            c.hangupDebounceMs = clampInt(j.optInt("hangupDebounceMs", 3000), 1000, 6000);
            c.minDurationSec = clampInt(j.optInt("minDurationSec", 1), 0, 10);
            c.exportToMediaStore = j.optBoolean("exportToMediaStore", true);
            c.showNotification = j.optBoolean("showNotification", true);
        } catch (Throwable ignored) {}
        return c;
    }

    public boolean isTargetPackage(String pkg, int uid) {
        if (pkg == null) return false;
        int userId = uid >= 0 ? (uid / 100000) : 0;
        if ("com.tencent.mm".equals(pkg)) {
            return userId == 0 || includeDualWeChat;
        }
        if (includeOtherVoip) {
            return "com.tencent.mobileqq".equals(pkg)
                    || "com.tencent.wework".equals(pkg)
                    || "com.alibaba.android.rimet".equals(pkg)
                    || "com.ss.android.lark".equals(pkg)
                    || "org.telegram.messenger".equals(pkg)
                    || "org.telegram.messenger.web".equals(pkg)
                    || "com.whatsapp".equals(pkg);
        }
        return false;
    }

    public static String getAppDisplayName(String pkg, int uid) {
        int userId = uid >= 0 ? (uid / 100000) : 0;
        if ("com.tencent.mm".equals(pkg)) return userId == 0 ? "微信通话" : "微信分身通话";
        if ("com.tencent.mobileqq".equals(pkg)) return "QQ通话";
        if ("com.tencent.wework".equals(pkg)) return "企业微信通话";
        if ("com.alibaba.android.rimet".equals(pkg)) return "钉钉通话";
        if ("com.ss.android.lark".equals(pkg)) return "飞书通话";
        if ("org.telegram.messenger".equals(pkg) || "org.telegram.messenger.web".equals(pkg)) return "Telegram通话";
        if ("com.whatsapp".equals(pkg)) return "WhatsApp通话";
        if ("manual".equals(pkg)) return "手动录音";
        if ("selftest".equals(pkg)) return "系统音频自检";
        return "语音通话";
    }

    public static String sanitizeFilenamePart(String s) {
        if (s == null) return "";
        String cleaned = s.replaceAll("[\\\\/:*?\"<>|\\r\\n\\t]", " ").trim();
        cleaned = cleaned.replaceAll("\\s+", "_");
        if (cleaned.length() > 28) cleaned = cleaned.substring(0, 28);
        return cleaned;
    }

    private static float clampFloat(float v, float lo, float hi) {
        return v < lo ? lo : (v > hi ? hi : v);
    }

    private static int clampInt(int v, int lo, int hi) {
        return v < lo ? lo : (v > hi ? hi : v);
    }
}
