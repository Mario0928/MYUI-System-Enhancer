package com.mario.myuienhance.island;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;

public class IslandConfig {
    public static final String PREFS_NAME = "myui_island_prefs";
    public static final String ACTION_CONFIG = "com.mario.myuienhance.island.ACTION_CONFIG";
    public static final String ACTION_TEST = "com.mario.myuienhance.island.ACTION_TEST";
    public static final String ACTION_PING = "com.mario.myuienhance.island.ACTION_PING";
    public static final String ACTION_PONG = "com.mario.myuienhance.island.ACTION_PONG";

    public boolean enabled = true;
    public boolean enableMusic = true;
    public boolean enableNotifications = true;
    public boolean enableOngoing = true;
    public boolean enableTimer = true;
    public boolean enableRecording = true;
    public boolean enableCharging = true;
    public boolean enableBluetooth = true;
    public boolean enableRinger = true;
    public boolean hideInLandscape = true;
    public boolean showOnLockscreen = true;

    // Geometry tuned for Motorola centered punch-hole (1080x2400)
    public int topMarginDp = 10;
    public int compactHeightDp = 27;
    public int cutoutGapDp = 34;
    public int widthScalePct = 63;
    public int popupDurationSec = 4;

    public static IslandConfig load(Context ctx) {
        IslandConfig c = new IslandConfig();
        try {
            SharedPreferences sp = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
            c.enabled = sp.getBoolean("enabled", true);
            c.enableMusic = sp.getBoolean("enableMusic", true);
            c.enableNotifications = sp.getBoolean("enableNotifications", true);
            c.enableOngoing = sp.getBoolean("enableOngoing", true);
            c.enableTimer = sp.getBoolean("enableTimer", true);
            c.enableRecording = sp.getBoolean("enableRecording", true);
            c.enableCharging = sp.getBoolean("enableCharging", true);
            c.enableBluetooth = sp.getBoolean("enableBluetooth", true);
            c.enableRinger = sp.getBoolean("enableRinger", true);
            c.hideInLandscape = sp.getBoolean("hideInLandscape", true);
            c.showOnLockscreen = sp.getBoolean("showOnLockscreen", true);
            c.topMarginDp = sp.getInt("topMarginDp", 10);
            c.compactHeightDp = sp.getInt("compactHeightDp", 27);
            c.cutoutGapDp = sp.getInt("cutoutGapDp", 34);
            c.widthScalePct = sp.getInt("widthScalePct", 63);
            c.popupDurationSec = sp.getInt("popupDurationSec", 4);
        } catch (Throwable ignored) {
        }
        return c;
    }

    public void save(Context ctx) {
        try {
            SharedPreferences sp = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
            sp.edit()
                    .putBoolean("enabled", enabled)
                    .putBoolean("enableMusic", enableMusic)
                    .putBoolean("enableNotifications", enableNotifications)
                    .putBoolean("enableOngoing", enableOngoing)
                    .putBoolean("enableTimer", enableTimer)
                    .putBoolean("enableRecording", enableRecording)
                    .putBoolean("enableCharging", enableCharging)
                    .putBoolean("enableBluetooth", enableBluetooth)
                    .putBoolean("enableRinger", enableRinger)
                    .putBoolean("hideInLandscape", hideInLandscape)
                    .putBoolean("showOnLockscreen", showOnLockscreen)
                    .putInt("topMarginDp", topMarginDp)
                    .putInt("compactHeightDp", compactHeightDp)
                    .putInt("cutoutGapDp", cutoutGapDp)
                    .putInt("widthScalePct", widthScalePct)
                    .putInt("popupDurationSec", popupDurationSec)
                    .apply();
        } catch (Throwable ignored) {
        }
    }

    public Intent toBroadcastIntent() {
        Intent i = new Intent(ACTION_CONFIG);
        i.setPackage("com.android.systemui");
        i.putExtra("enabled", enabled);
        i.putExtra("enableMusic", enableMusic);
        i.putExtra("enableNotifications", enableNotifications);
        i.putExtra("enableOngoing", enableOngoing);
        i.putExtra("enableTimer", enableTimer);
        i.putExtra("enableRecording", enableRecording);
        i.putExtra("enableCharging", enableCharging);
        i.putExtra("enableBluetooth", enableBluetooth);
        i.putExtra("enableRinger", enableRinger);
        i.putExtra("hideInLandscape", hideInLandscape);
        i.putExtra("showOnLockscreen", showOnLockscreen);
        i.putExtra("topMarginDp", topMarginDp);
        i.putExtra("compactHeightDp", compactHeightDp);
        i.putExtra("cutoutGapDp", cutoutGapDp);
        i.putExtra("widthScalePct", widthScalePct);
        i.putExtra("popupDurationSec", popupDurationSec);
        return i;
    }

    public static IslandConfig fromIntent(Intent i, IslandConfig fallback) {
        IslandConfig c = new IslandConfig();
        if (fallback != null) {
            c.enabled = fallback.enabled;
            c.enableMusic = fallback.enableMusic;
            c.enableNotifications = fallback.enableNotifications;
            c.enableOngoing = fallback.enableOngoing;
            c.enableTimer = fallback.enableTimer;
            c.enableRecording = fallback.enableRecording;
            c.enableCharging = fallback.enableCharging;
            c.enableBluetooth = fallback.enableBluetooth;
            c.enableRinger = fallback.enableRinger;
            c.hideInLandscape = fallback.hideInLandscape;
            c.showOnLockscreen = fallback.showOnLockscreen;
            c.topMarginDp = fallback.topMarginDp;
            c.compactHeightDp = fallback.compactHeightDp;
            c.cutoutGapDp = fallback.cutoutGapDp;
            c.widthScalePct = fallback.widthScalePct;
            c.popupDurationSec = fallback.popupDurationSec;
        }
        if (i == null) return c;
        c.enabled = i.getBooleanExtra("enabled", c.enabled);
        c.enableMusic = i.getBooleanExtra("enableMusic", c.enableMusic);
        c.enableNotifications = i.getBooleanExtra("enableNotifications", c.enableNotifications);
        c.enableOngoing = i.getBooleanExtra("enableOngoing", c.enableOngoing);
        c.enableTimer = i.getBooleanExtra("enableTimer", c.enableTimer);
        c.enableRecording = i.getBooleanExtra("enableRecording", c.enableRecording);
        c.enableCharging = i.getBooleanExtra("enableCharging", c.enableCharging);
        c.enableBluetooth = i.getBooleanExtra("enableBluetooth", c.enableBluetooth);
        c.enableRinger = i.getBooleanExtra("enableRinger", c.enableRinger);
        c.hideInLandscape = i.getBooleanExtra("hideInLandscape", c.hideInLandscape);
        c.showOnLockscreen = i.getBooleanExtra("showOnLockscreen", c.showOnLockscreen);
        c.topMarginDp = i.getIntExtra("topMarginDp", c.topMarginDp);
        c.compactHeightDp = i.getIntExtra("compactHeightDp", c.compactHeightDp);
        c.cutoutGapDp = i.getIntExtra("cutoutGapDp", c.cutoutGapDp);
        c.widthScalePct = i.getIntExtra("widthScalePct", c.widthScalePct);
        c.popupDurationSec = i.getIntExtra("popupDurationSec", c.popupDurationSec);
        return c;
    }
}
