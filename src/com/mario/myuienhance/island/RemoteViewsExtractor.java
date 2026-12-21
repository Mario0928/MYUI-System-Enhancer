package com.mario.myuienhance.island;

import android.app.Notification;
import android.content.Context;
import android.content.res.Resources;
import android.text.TextUtils;
import android.util.Log;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Chronometer;
import android.widget.FrameLayout;
import android.widget.RemoteViews;
import android.widget.TextView;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Safely inflates custom RemoteViews (e.g. Motorola PrcAlarm Stopwatch/Timer and AudioRecorder)
 * inside SystemUI to extract live Chronometer base/countdown state, text labels, and real action clicks.
 */
public final class RemoteViewsExtractor {
    private static final String TAG = "MYUIEnhance";
    private static final Pattern TIME_PATTERN = Pattern.compile("(\\d{1,2}:\\d{2}(?::\\d{2})?)");

    public static final class Extracted {
        public boolean hasChronometer = false;
        public long chronoBaseElapsedMs = 0L;
        public boolean chronoCountDown = false;
        public boolean chronoRunning = false;
        public String chronoText = "";

        public final List<String> texts = new ArrayList<>();
        public final List<IslandItem.ActionItem> actions = new ArrayList<>();
    }

    public static Extracted extract(Context sysUiCtx, String pkg, Notification n) {
        Extracted out = new Extracted();
        if (n == null) return out;
        RemoteViews rv = n.bigContentView != null ? n.bigContentView : n.contentView;
        if (rv == null) return out;

        Resources pkgRes = null;
        try {
            pkgRes = sysUiCtx.getPackageManager().getResourcesForApplication(pkg);
        } catch (Throwable ignored) {}

        try {
            FrameLayout dummyParent = new FrameLayout(sysUiCtx);
            View root = rv.apply(sysUiCtx, dummyParent);
            if (root != null) {
                walkView(root, pkgRes, out);
            }
            // If bigContentView had no chronometer but contentView exists and is different, inspect contentView too
            if (!out.hasChronometer && n.contentView != null && n.contentView != rv) {
                View root2 = n.contentView.apply(sysUiCtx, new FrameLayout(sysUiCtx));
                if (root2 != null) {
                    walkView(root2, pkgRes, out);
                }
            }
        } catch (Throwable t) {
            Log.w(TAG, "RemoteViews extract failed for " + pkg + ": " + t.getMessage());
        }
        return out;
    }

    private static void walkView(View v, Resources pkgRes, Extracted out) {
        if (v == null || v.getVisibility() != View.VISIBLE) return;

        if (v instanceof Chronometer) {
            Chronometer c = (Chronometer) v;
            out.hasChronometer = true;
            out.chronoBaseElapsedMs = c.getBase();
            out.chronoCountDown = c.isCountDown();
            out.chronoRunning = isChronometerRunning(c);
            CharSequence ct = c.getText();
            if (ct != null) {
                out.chronoText = ct.toString().trim();
            }
        } else if (v instanceof TextView) {
            CharSequence cs = ((TextView) v).getText();
            if (cs != null) {
                String s = cs.toString().trim();
                if (!s.isEmpty() && !out.texts.contains(s)) {
                    out.texts.add(s);
                }
            }
        }

        // Capture real clickable action buttons inside RemoteViews (e.g. AudioRecorder pause/stop, Timer buttons)
        if (v.hasOnClickListeners() && v.getId() != View.NO_ID) {
            String entryName = "";
            if (pkgRes != null) {
                try {
                    entryName = pkgRes.getResourceEntryName(v.getId());
                } catch (Throwable ignored) {}
            }
            String label = mapButtonLabel(v, entryName);
            if (!TextUtils.isEmpty(label) && !hasActionLabel(out.actions, label)) {
                final View targetBtn = v;
                out.actions.add(new IslandItem.ActionItem(label, null, new Runnable() {
                    @Override
                    public void run() {
                        try {
                            targetBtn.performClick();
                        } catch (Throwable t) {
                            Log.w(TAG, "RemoteViews button performClick failed", t);
                        }
                    }
                }));
            }
        }

        if (v instanceof ViewGroup) {
            ViewGroup vg = (ViewGroup) v;
            for (int i = 0; i < vg.getChildCount(); i++) {
                walkView(vg.getChildAt(i), pkgRes, out);
            }
        }
    }

    private static boolean hasActionLabel(List<IslandItem.ActionItem> list, String label) {
        for (IslandItem.ActionItem a : list) {
            if (label.equals(a.label)) return true;
        }
        return false;
    }

    private static String mapButtonLabel(View v, String entryName) {
        String low = entryName == null ? "" : entryName.toLowerCase();
        // Skip outer container click (handled by notification contentIntent)
        if (low.contains("container") || low.contains("root") || low.equals("content")) {
            return null;
        }
        if (v instanceof TextView && !(v instanceof Chronometer)) {
            CharSequence t = ((TextView) v).getText();
            if (t != null && t.toString().trim().length() > 0 && t.toString().trim().length() <= 8) {
                String s = t.toString().trim();
                if (!TIME_PATTERN.matcher(s).matches()) {
                    return s;
                }
            }
        }
        if (low.contains("btn_recording_pause") || low.contains("record_pause")) return "暂停/继续";
        if (low.contains("btn_recording_stop") || low.contains("record_stop")) return "停止保存";
        if (low.contains("pause")) return "暂停";
        if (low.contains("resume") || low.contains("start")) return "继续";
        if (low.contains("lap")) return "计次";
        if (low.contains("reset")) return "复位";
        if (low.contains("add") || low.contains("plus")) return "+1分钟";
        if (low.contains("stop") || low.contains("dismiss") || low.contains("delete") || low.contains("cancel")) return "停止";
        return null;
    }

    private static boolean isChronometerRunning(Chronometer c) {
        for (String fieldName : new String[] { "mStarted", "mRunning" }) {
            try {
                Field f = Chronometer.class.getDeclaredField(fieldName);
                f.setAccessible(true);
                Object val = f.get(c);
                if (val instanceof Boolean) {
                    return (Boolean) val;
                }
            } catch (Throwable ignored) {}
        }
        return true;
    }

    public static long parseTimeStringToMs(String text) {
        if (TextUtils.isEmpty(text)) return -1L;
        Matcher m = TIME_PATTERN.matcher(text);
        if (!m.find()) return -1L;
        String[] parts = m.group(1).split(":");
        try {
            if (parts.length == 2) {
                long mins = Long.parseLong(parts[0]);
                long secs = Long.parseLong(parts[1]);
                return (mins * 60L + secs) * 1000L;
            } else if (parts.length == 3) {
                long hrs = Long.parseLong(parts[0]);
                long mins = Long.parseLong(parts[1]);
                long secs = Long.parseLong(parts[2]);
                return (hrs * 3600L + mins * 60L + secs) * 1000L;
            }
        } catch (Throwable ignored) {}
        return -1L;
    }

    public static String formatDurationMs(long ms) {
        long totalSec = Math.max(0L, ms / 1000L);
        long hrs = totalSec / 3600L;
        long mins = (totalSec % 3600L) / 60L;
        long secs = totalSec % 60L;
        if (hrs > 0) {
            return String.format(java.util.Locale.US, "%d:%02d:%02d", hrs, mins, secs);
        }
        return String.format(java.util.Locale.US, "%02d:%02d", mins, secs);
    }
}
