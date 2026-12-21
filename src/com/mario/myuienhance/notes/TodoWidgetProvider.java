package com.mario.myuienhance.notes;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.TextUtils;
import android.text.style.StrikethroughSpan;
import android.util.Log;
import android.view.View;
import android.widget.RemoteViews;
import android.widget.Toast;

import com.mario.myuienhance.R;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * 2×2 Moto 待办事项桌面小组件（基于 Android 12+ 原生 RemoteCollectionItems，
 * 无需后台 RemoteViewsService 保活，支持直接勾选同步、滚动浏览与点击直达）。
 */
public final class TodoWidgetProvider extends AppWidgetProvider {
    private static final String TAG = "MYUI-NotesWidget";

    @Override
    public void onUpdate(Context context, AppWidgetManager appWidgetManager, int[] appWidgetIds) {
        if (appWidgetIds != null) {
            for (int id : appWidgetIds) {
                updateSingleWidget(context, appWidgetManager, id);
            }
        }
        requestSyncFromMotoNotes(context);
    }

    @Override
    public void onAppWidgetOptionsChanged(Context context, AppWidgetManager appWidgetManager, int appWidgetId, Bundle newOptions) {
        super.onAppWidgetOptionsChanged(context, appWidgetManager, appWidgetId, newOptions);
        updateSingleWidget(context, appWidgetManager, appWidgetId);
    }

    @Override
    public void onReceive(Context context, Intent intent) {
        super.onReceive(context, intent);
        if (intent == null || intent.getAction() == null) return;
        String act = intent.getAction();

        if (NotesConfig.ACTION_TODOS_SNAPSHOT.equals(act)) {
            String json = intent.getStringExtra("snapshot_json");
            if (!TextUtils.isEmpty(json)) {
                TodoCache.saveSnapshot(context, json);
                refreshAllWidgets(context);
            }
        } else if (NotesConfig.ACTION_WIDGET_PINNED.equals(act)) {
            refreshAllWidgets(context);
            requestSyncFromMotoNotes(context);
            Toast.makeText(context, "2×2 待办小组件已添加到桌面", Toast.LENGTH_SHORT).show();
        } else if (NotesConfig.ACTION_WIDGET_REFRESH.equals(act)) {
            requestSyncFromMotoNotes(context);
            refreshAllWidgets(context);
        } else if (NotesConfig.ACTION_WIDGET_ADD.equals(act)) {
            openChecklistInMotoNotes(context, null);
        } else if (NotesConfig.ACTION_WIDGET_OPEN.equals(act)) {
            String itemAct = intent.getStringExtra("item_action");
            if (NotesConfig.ACTION_WIDGET_TOGGLE.equals(itemAct)) {
                handleToggle(context, intent);
            } else {
                String fileName = intent.getStringExtra("fileName");
                openChecklistInMotoNotes(context, fileName);
            }
        } else if (NotesConfig.ACTION_WIDGET_TOGGLE.equals(act)) {
            handleToggle(context, intent);
        }
    }

    private static void handleToggle(Context context, Intent intent) {
        String fileName = intent.getStringExtra("fileName");
        long todoId = intent.getLongExtra("todoId", -1L);
        boolean newChecked = intent.getBooleanExtra("checked", false);
        if (TextUtils.isEmpty(fileName) || todoId < 0L) return;

        TodoCache.optimisticToggle(context, fileName, todoId, newChecked);
        refreshAllWidgets(context);

        Intent i = new Intent(NotesConfig.ACTION_TOGGLE_TODO);
        i.setPackage(NotesConfig.TARGET_PKG);
        i.putExtra("fileName", fileName);
        i.putExtra("todoId", todoId);
        i.putExtra("checked", newChecked);
        context.sendBroadcast(i);
    }

    public static void requestSyncFromMotoNotes(Context context) {
        try {
            Intent req = new Intent(NotesConfig.ACTION_REQUEST_TODOS);
            req.setPackage(NotesConfig.TARGET_PKG);
            context.sendBroadcast(req);
        } catch (Throwable t) {
            Log.w(TAG, "requestSyncFromMotoNotes failed", t);
        }
    }

    public static void refreshAllWidgets(Context context) {
        try {
            AppWidgetManager mgr = AppWidgetManager.getInstance(context);
            ComponentName cn = new ComponentName(context, TodoWidgetProvider.class);
            int[] ids = mgr.getAppWidgetIds(cn);
            if (ids != null && ids.length > 0) {
                for (int id : ids) {
                    updateSingleWidget(context, mgr, id);
                }
            }
        } catch (Throwable t) {
            Log.e(TAG, "refreshAllWidgets failed", t);
        }
    }

    private static void updateSingleWidget(Context ctx, AppWidgetManager mgr, int widgetId) {
        try {
            RemoteViews rv = buildWidgetRemoteViews(ctx);
            mgr.updateAppWidget(widgetId, rv);
            Log.i(TAG, "Updated widget id=" + widgetId + " items=" + TodoCache.loadDisplayItems(ctx).size());
        } catch (Throwable t) {
            Log.e(TAG, "updateSingleWidget failed for id=" + widgetId, t);
        }
    }

    public static RemoteViews buildWidgetRemoteViews(Context ctx) {
        RemoteViews rv = new RemoteViews(ctx.getPackageName(), R.layout.widget_todo_layout);

        int pending = TodoCache.getPendingCount(ctx);
        rv.setTextViewText(R.id.widget_count_badge, String.valueOf(pending));

        Intent openApp = new Intent(ctx, TodoWidgetProvider.class);
        openApp.setAction(NotesConfig.ACTION_WIDGET_OPEN);
        openApp.putExtra("fileName", "");
        rv.setOnClickPendingIntent(R.id.widget_header_click,
                PendingIntent.getBroadcast(ctx, 1001, openApp, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE));

        Intent refresh = new Intent(ctx, TodoWidgetProvider.class);
        refresh.setAction(NotesConfig.ACTION_WIDGET_REFRESH);
        rv.setOnClickPendingIntent(R.id.widget_btn_refresh,
                PendingIntent.getBroadcast(ctx, 1002, refresh, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE));

        Intent add = new Intent(ctx, TodoWidgetProvider.class);
        add.setAction(NotesConfig.ACTION_WIDGET_ADD);
        rv.setOnClickPendingIntent(R.id.widget_btn_add,
                PendingIntent.getBroadcast(ctx, 1003, add, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE));
        rv.setOnClickPendingIntent(R.id.widget_empty_view,
                PendingIntent.getBroadcast(ctx, 1004, add, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE));

        List<MntcCodec.TodoEntry> items = TodoCache.loadDisplayItems(ctx);
        RemoteViews.RemoteCollectionItems.Builder colBuilder = new RemoteViews.RemoteCollectionItems.Builder();
        if (items.isEmpty()) {
            rv.setViewVisibility(R.id.widget_todo_list, View.GONE);
            rv.setViewVisibility(R.id.widget_empty_view, View.VISIBLE);
        } else {
            rv.setViewVisibility(R.id.widget_empty_view, View.GONE);
            rv.setViewVisibility(R.id.widget_todo_list, View.VISIBLE);

            Set<String> files = new HashSet<>();
            for (MntcCodec.TodoEntry e : items) {
                if (!TextUtils.isEmpty(e.fileName)) files.add(e.fileName);
            }
            boolean multiChecklist = files.size() > 1;
            SimpleDateFormat fmt = new SimpleDateFormat("MM/dd HH:mm", Locale.CHINA);

            int limit = Math.min(items.size(), 50);
            for (int i = 0; i < limit; i++) {
                MntcCodec.TodoEntry e = items.get(i);
                long stableId = (((long) (e.fileName != null ? e.fileName.hashCode() : 0)) << 32) ^ (e.todoId + i);
                colBuilder.addItem(stableId, buildItemRemoteView(ctx, e, multiChecklist, fmt));
            }
        }
        colBuilder.setHasStableIds(true);
        colBuilder.setViewTypeCount(1);
        rv.setRemoteAdapter(R.id.widget_todo_list, colBuilder.build());

        Intent template = new Intent(ctx, TodoWidgetProvider.class);
        template.setAction(NotesConfig.ACTION_WIDGET_OPEN);
        PendingIntent templatePi = PendingIntent.getBroadcast(
                ctx, 1005, template, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_MUTABLE);
        rv.setPendingIntentTemplate(R.id.widget_todo_list, templatePi);

        return rv;
    }

    private static RemoteViews buildItemRemoteView(Context ctx, MntcCodec.TodoEntry e, boolean multiChecklist, SimpleDateFormat fmt) {
        RemoteViews row = new RemoteViews(ctx.getPackageName(), R.layout.widget_todo_item);

        row.setTextViewText(R.id.item_checkbox, e.checked ? "✓" : "○");
        row.setTextColor(R.id.item_checkbox, ctx.getColor(e.checked ? R.color.widget_item_done : R.color.widget_accent));

        CharSequence displayTitle = e.content;
        if (e.checked && !TextUtils.isEmpty(e.content)) {
            SpannableString ss = new SpannableString(e.content);
            ss.setSpan(new StrikethroughSpan(), 0, ss.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            displayTitle = ss;
        }
        row.setTextViewText(R.id.item_title, displayTitle);
        row.setTextColor(R.id.item_title, ctx.getColor(e.checked ? R.color.widget_item_done : R.color.widget_item_text));

        StringBuilder meta = new StringBuilder();
        if (multiChecklist && !TextUtils.isEmpty(e.noteTitle)) {
            meta.append(e.noteTitle);
        }
        if (e.reminderTime > 0L) {
            if (meta.length() > 0) meta.append(" · ");
            meta.append("⏰ ").append(fmt.format(new Date(e.reminderTime)));
        }
        if (meta.length() > 0) {
            row.setViewVisibility(R.id.item_meta, View.VISIBLE);
            row.setTextViewText(R.id.item_meta, meta.toString());
        } else {
            row.setViewVisibility(R.id.item_meta, View.GONE);
        }

        Intent toggleFill = new Intent();
        toggleFill.putExtra("item_action", NotesConfig.ACTION_WIDGET_TOGGLE);
        toggleFill.putExtra("fileName", e.fileName);
        toggleFill.putExtra("todoId", e.todoId);
        toggleFill.putExtra("checked", !e.checked);
        row.setOnClickFillInIntent(R.id.item_checkbox, toggleFill);

        Intent openFill = new Intent();
        openFill.putExtra("item_action", NotesConfig.ACTION_WIDGET_OPEN);
        openFill.putExtra("fileName", e.fileName);
        row.setOnClickFillInIntent(R.id.item_text_wrap, openFill);

        return row;
    }

    public static RemoteViews buildPinPreviewRemoteViews(Context ctx) {
        RemoteViews rv = new RemoteViews(ctx.getPackageName(), R.layout.widget_todo_preview);
        List<MntcCodec.TodoEntry> items = TodoCache.loadDisplayItems(ctx);
        int pending = TodoCache.getPendingCount(ctx);
        rv.setTextViewText(R.id.preview_badge, String.valueOf(pending));

        int[] rowIds = new int[]{R.id.preview_row_1, R.id.preview_row_2, R.id.preview_row_3};
        if (!items.isEmpty()) {
            for (int i = 0; i < rowIds.length; i++) {
                if (i < items.size()) {
                    MntcCodec.TodoEntry e = items.get(i);
                    rv.setViewVisibility(rowIds[i], View.VISIBLE);
                    rv.setTextViewText(rowIds[i], (e.checked ? "✓  " : "○  ") + e.content);
                    rv.setTextColor(rowIds[i], ctx.getColor(e.checked ? R.color.widget_item_done : R.color.widget_item_text));
                } else {
                    rv.setViewVisibility(rowIds[i], View.GONE);
                }
            }
        }
        return rv;
    }

    public static void openChecklistInMotoNotes(Context ctx, String fileName) {
        try {
            Intent i = new Intent();
            i.setClassName(NotesConfig.TARGET_PKG, "com.motorola.stylus.manager.NoteManagerActivity");
            if (!TextUtils.isEmpty(fileName)) {
                i.putExtra("moto_enhance_open_checklist_file", fileName);
            } else if (fileName == null) {
                i.putExtra("moto_enhance_new_checklist", true);
            } else {
                i.putExtra("moto_enhance_switch_todo_tab", true);
            }
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
            ctx.startActivity(i);
        } catch (Throwable t) {
            try {
                Intent fallback = ctx.getPackageManager().getLaunchIntentForPackage(NotesConfig.TARGET_PKG);
                if (fallback != null) {
                    fallback.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    ctx.startActivity(fallback);
                    return;
                }
            } catch (Throwable ignored) {}
            Toast.makeText(ctx, "无法打开 Moto 笔记：" + t.getMessage(), Toast.LENGTH_SHORT).show();
        }
    }
}
