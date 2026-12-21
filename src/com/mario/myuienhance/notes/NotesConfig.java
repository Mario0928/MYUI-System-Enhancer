package com.mario.myuienhance.notes;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;

public final class NotesConfig {
    public static final String MODULE_PKG = "com.mario.myuienhance";
    public static final String TARGET_PKG = "com.motorola.stylus";
    public static final String PREFS_NAME = "myui_notes_enhance_prefs";

    // Module -> Moto Notes
    public static final String ACTION_PING = "com.mario.myuienhance.notes.ACTION_PING";
    public static final String ACTION_CONFIG = "com.mario.myuienhance.notes.ACTION_CONFIG";
    public static final String ACTION_REQUEST_TODOS = "com.mario.myuienhance.notes.ACTION_REQUEST_TODOS";
    public static final String ACTION_TOGGLE_TODO = "com.mario.myuienhance.notes.ACTION_TOGGLE_TODO";

    // Moto Notes -> Module / Widget
    public static final String ACTION_PONG = "com.mario.myuienhance.notes.ACTION_PONG";
    public static final String ACTION_TODOS_SNAPSHOT = "com.mario.myuienhance.notes.ACTION_TODOS_SNAPSHOT";

    // Widget internal actions
    public static final String ACTION_WIDGET_TOGGLE = "com.mario.myuienhance.notes.ACTION_WIDGET_TOGGLE";
    public static final String ACTION_WIDGET_REFRESH = "com.mario.myuienhance.notes.ACTION_WIDGET_REFRESH";
    public static final String ACTION_WIDGET_OPEN = "com.mario.myuienhance.notes.ACTION_WIDGET_OPEN";
    public static final String ACTION_WIDGET_ADD = "com.mario.myuienhance.notes.ACTION_WIDGET_ADD";
    public static final String ACTION_WIDGET_PINNED = "com.mario.myuienhance.notes.ACTION_WIDGET_PINNED";

    public boolean fixBlankSelectCopy = true;
    public boolean hideDrawTab = true;
    public boolean hideDrawTool = true;
    public boolean widgetHideCompleted = false;

    public static NotesConfig load(Context ctx) {
        NotesConfig c = new NotesConfig();
        if (ctx == null) return c;
        try {
            SharedPreferences sp = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
            c.fixBlankSelectCopy = sp.getBoolean("fixBlankSelectCopy", true);
            c.hideDrawTab = sp.getBoolean("hideDrawTab", true);
            c.hideDrawTool = sp.getBoolean("hideDrawTool", true);
            c.widgetHideCompleted = sp.getBoolean("widgetHideCompleted", false);
        } catch (Throwable ignored) {}
        return c;
    }

    public void save(Context ctx) {
        if (ctx == null) return;
        try {
            SharedPreferences sp = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
            sp.edit()
                    .putBoolean("fixBlankSelectCopy", fixBlankSelectCopy)
                    .putBoolean("hideDrawTab", hideDrawTab)
                    .putBoolean("hideDrawTool", hideDrawTool)
                    .putBoolean("widgetHideCompleted", widgetHideCompleted)
                    .apply();
        } catch (Throwable ignored) {}
    }

    public Intent toBroadcastIntent() {
        Intent i = new Intent(ACTION_CONFIG);
        i.setPackage(TARGET_PKG);
        i.putExtra("fixBlankSelectCopy", fixBlankSelectCopy);
        i.putExtra("hideDrawTab", hideDrawTab);
        i.putExtra("hideDrawTool", hideDrawTool);
        return i;
    }

    public static NotesConfig fromIntent(Intent i, NotesConfig fallback) {
        NotesConfig c = new NotesConfig();
        if (fallback != null) {
            c.fixBlankSelectCopy = fallback.fixBlankSelectCopy;
            c.hideDrawTab = fallback.hideDrawTab;
            c.hideDrawTool = fallback.hideDrawTool;
            c.widgetHideCompleted = fallback.widgetHideCompleted;
        }
        if (i == null) return c;
        c.fixBlankSelectCopy = i.getBooleanExtra("fixBlankSelectCopy", c.fixBlankSelectCopy);
        c.hideDrawTab = i.getBooleanExtra("hideDrawTab", c.hideDrawTab);
        c.hideDrawTool = i.getBooleanExtra("hideDrawTool", c.hideDrawTool);
        return c;
    }
}
