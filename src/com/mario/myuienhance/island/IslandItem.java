package com.mario.myuienhance.island;

import android.app.Notification;
import android.app.PendingIntent;
import android.graphics.Bitmap;
import android.graphics.drawable.Drawable;
import android.media.session.MediaController;

import java.util.ArrayList;
import java.util.List;

public class IslandItem {
    public static final int TYPE_MUSIC = 1;
    public static final int TYPE_ONGOING = 2;
    public static final int TYPE_NOTIFICATION = 3;
    public static final int TYPE_CHARGING = 4;
    public static final int TYPE_BLUETOOTH = 5;
    public static final int TYPE_RINGER = 6;
    public static final int TYPE_TIMER = 7;
    public static final int TYPE_RECORDING = 8;

    public static final class ActionItem {
        public final String label;
        public final PendingIntent pendingIntent;
        public final Runnable customClick;

        public ActionItem(String label, PendingIntent pi, Runnable customClick) {
            this.label = label;
            this.pendingIntent = pi;
            this.customClick = customClick;
        }

        public void trigger() {
            if (customClick != null) {
                customClick.run();
            } else if (pendingIntent != null) {
                try {
                    pendingIntent.send();
                } catch (Throwable ignored) {
                }
            }
        }
    }

    public String id;
    public int type;
    public boolean persistent;
    public int accentColor = 0xFF34D399;

    public String packageName;
    public String appLabel;
    public String title;
    public String subtitle;
    public String compactRightText;
    public String badgeText;

    public Bitmap artwork;
    public Drawable iconDrawable;

    // Progress (0..100, -1 means none)
    public int progress = -1;
    public boolean indeterminate = false;

    // Music specific
    public boolean isPlaying = false;
    public long durationMs = 0;
    public long positionMs = 0;
    public MediaController mediaController;

    // Timer / Stopwatch specific
    public boolean isCountDown = false;
    public boolean timerRunning = false;
    public long timerBaseElapsedMs = 0;
    public long timerPausedMs = 0;
    public long timerTotalMs = 0;
    public String frozenTimeText = "";

    // Recording specific
    public boolean recordingActive = false;
    public long recBaseElapsedMs = 0;
    public long recPausedMs = 0;

    // Notification & actions
    public PendingIntent contentIntent;
    public Notification.Action[] actions;
    public final List<ActionItem> customActions = new ArrayList<>();
    public long timestampMs = System.currentTimeMillis();

    // Battery / Bluetooth / Ringer
    public int batteryPercent = -1;
    public boolean isFastCharge = false;
    public int ringerMode = -1;

    public boolean autoExpandOnShow = false;
    public long autoDismissMs = 0;
}
