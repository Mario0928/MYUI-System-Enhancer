package com.mario.myuienhance.notes;

import android.content.Context;
import android.content.SharedPreferences;
import android.text.TextUtils;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

public final class TodoCache {
    private static final String PREFS = "myui_notes_todo_cache";
    private static final String KEY_JSON = "snapshot_json";

    private TodoCache() {}

    public static void saveSnapshot(Context ctx, String json) {
        if (ctx == null || TextUtils.isEmpty(json)) return;
        SharedPreferences sp = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        sp.edit().putString(KEY_JSON, json).apply();
    }

    public static String getSnapshot(Context ctx) {
        if (ctx == null) return "";
        SharedPreferences sp = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        return sp.getString(KEY_JSON, "");
    }

    public static int getPendingCount(Context ctx) {
        String json = getSnapshot(ctx);
        if (TextUtils.isEmpty(json)) return 0;
        try {
            return new JSONObject(json).optInt("pendingCount", 0);
        } catch (Throwable ignored) {
            return 0;
        }
    }

    public static int getChecklistCount(Context ctx) {
        String json = getSnapshot(ctx);
        if (TextUtils.isEmpty(json)) return 0;
        try {
            return new JSONObject(json).optInt("checklistCount", 0);
        } catch (Throwable ignored) {
            return 0;
        }
    }

    public static List<MntcCodec.TodoEntry> loadDisplayItems(Context ctx) {
        List<MntcCodec.TodoEntry> all = MntcCodec.parseSnapshotItems(getSnapshot(ctx));
        NotesConfig cfg = NotesConfig.load(ctx);
        if (!cfg.widgetHideCompleted) return all;
        List<MntcCodec.TodoEntry> filtered = new ArrayList<>();
        for (MntcCodec.TodoEntry e : all) {
            if (!e.checked) filtered.add(e);
        }
        return filtered;
    }

    public static void optimisticToggle(Context ctx, String fileName, long todoId, boolean newChecked) {
        String raw = getSnapshot(ctx);
        if (TextUtils.isEmpty(raw)) return;
        try {
            JSONObject root = new JSONObject(raw);
            JSONArray arr = root.optJSONArray("items");
            if (arr == null) return;
            List<JSONObject> unchecked = new ArrayList<>();
            List<JSONObject> checked = new ArrayList<>();
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o == null) continue;
                if (fileName.equals(o.optString("fileName")) && o.optLong("todoId", -1L) == todoId) {
                    o.put("checked", newChecked);
                }
                if (o.optBoolean("checked", false)) checked.add(o);
                else unchecked.add(o);
            }
            JSONArray sorted = new JSONArray();
            for (JSONObject o : unchecked) sorted.put(o);
            for (JSONObject o : checked) sorted.put(o);
            root.put("items", sorted);
            root.put("pendingCount", unchecked.size());
            root.put("totalCount", sorted.length());
            root.put("updatedAt", System.currentTimeMillis());
            saveSnapshot(ctx, root.toString());
        } catch (Throwable ignored) {}
    }
}
