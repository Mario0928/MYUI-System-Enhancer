package com.mario.myuienhance.island;

import android.app.KeyguardManager;
import android.app.Notification;
import android.bluetooth.BluetoothA2dp;
import android.bluetooth.BluetoothClass;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothProfile;
import android.content.BroadcastReceiver;
import android.content.ComponentCallbacks;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.Icon;
import android.media.AudioManager;
import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.media.session.MediaSessionManager;
import android.media.session.PlaybackState;
import android.os.BatteryManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.service.notification.StatusBarNotification;
import android.text.TextUtils;
import android.util.Log;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class IslandManager {
    private static final String TAG = "MYUIEnhance-Island";
    private static volatile IslandManager instance;

    private final Context ctx;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final PackageManager pm;
    private final KeyguardManager km;
    private IslandConfig config;
    private IslandOverlayView overlay;

    // Persistent activities keyed by id (e.g. "music", "timer:<key>", "rec:<key>", "ongoing:<key>")
    private final LinkedHashMap<String, IslandItem> persistentItems = new LinkedHashMap<>();
    private String selectedPersistentId = null;

    // Transient popup (message / charging / earbuds / ringer / test previews)
    private IslandItem transientItem = null;
    private final Runnable clearTransientRunnable = new Runnable() {
        @Override
        public void run() {
            transientItem = null;
            refreshDisplay(false);
        }
    };

    // Track countdown initial totals and recording accumulated durations by notification key
    private final HashMap<String, Long> countdownInitialTotals = new HashMap<>();
    private final HashMap<String, RecState> recordingStates = new HashMap<>();

    private static final class RecState {
        boolean active;
        long baseElapsedMs;
        long accumulatedMs;
    }

    // Media session tracking
    private MediaSessionManager mediaSessionManager;
    private MediaController activeController;
    private final MediaController.Callback mediaCallback = new MediaController.Callback() {
        @Override
        public void onPlaybackStateChanged(PlaybackState state) {
            updateMusicFromController(activeController);
        }
        @Override
        public void onMetadataChanged(MediaMetadata metadata) {
            updateMusicFromController(activeController);
        }
        @Override
        public void onSessionDestroyed() {
            detachMediaController();
            scanMediaSessions();
        }
    };

    private final MediaSessionManager.OnActiveSessionsChangedListener sessionsListener =
            new MediaSessionManager.OnActiveSessionsChangedListener() {
                @Override
                public void onActiveSessionsChanged(List<MediaController> controllers) {
                    pickBestMediaController(controllers);
                }
            };

    private final HashMap<String, Long> recentNotifHashes = new HashMap<>();
    private final HashMap<String, String> dismissedPersistentIds = new HashMap<>();

    private boolean isLandscape = false;
    private boolean isKeyguardLocked = false;
    private int lastBatteryLevel = -1;
    private int lastPlugged = -1;
    private int lastRingerMode = -1;
    private boolean ringerInitialized = false;

    private static final Pattern SHORT_ETA_PATTERN = Pattern.compile("(\\d+\\s*(?:分钟|分|小时|秒|米|km|m|%|站))");

    public static void init(Context context) {
        if (instance != null) return;
        synchronized (IslandManager.class) {
            if (instance != null) return;
            try {
                instance = new IslandManager(context.getApplicationContext());
                Log.i(TAG, "IslandManager initialized inside " + context.getPackageName());
            } catch (Throwable t) {
                Log.e(TAG, "IslandManager init failed", t);
            }
        }
    }

    public static IslandManager get() {
        return instance;
    }

    private IslandManager(Context context) {
        this.ctx = context;
        this.pm = context.getPackageManager();
        this.km = (KeyguardManager) context.getSystemService(Context.KEYGUARD_SERVICE);
        this.config = IslandConfig.load(ctx);
        this.isLandscape = ctx.getResources().getConfiguration().orientation == Configuration.ORIENTATION_LANDSCAPE;
        this.isKeyguardLocked = km != null && km.isKeyguardLocked();

        this.overlay = new IslandOverlayView(ctx, config, new IslandOverlayView.Callbacks() {
            @Override public void onSwitchNext() { cyclePersistent(+1); }
            @Override public void onSwitchPrev() { cyclePersistent(-1); }
            @Override public void onDismissCurrent() { dismissCurrent(); }
            @Override
            public void onExpandedChanged(boolean expanded) {
                if (!expanded && transientItem != null && !transientItem.persistent) {
                    mainHandler.removeCallbacks(clearTransientRunnable);
                    transientItem = null;
                    refreshDisplay(false);
                }
            }
        });

        registerReceivers();
        registerOrientationCallback();
        initMediaObserver();
        updateSuppression();
    }

    private void registerOrientationCallback() {
        try {
            ctx.registerComponentCallbacks(new ComponentCallbacks() {
                @Override
                public void onConfigurationChanged(Configuration newConfig) {
                    isLandscape = newConfig.orientation == Configuration.ORIENTATION_LANDSCAPE;
                    updateSuppression();
                }
                @Override public void onLowMemory() {}
            });
        } catch (Throwable t) {
            Log.w(TAG, "registerComponentCallbacks failed", t);
        }
    }

    private void registerReceivers() {
        try {
            IntentFilter ctrlFilter = new IntentFilter();
            ctrlFilter.addAction(IslandConfig.ACTION_CONFIG);
            ctrlFilter.addAction(IslandConfig.ACTION_TEST);
            ctrlFilter.addAction(IslandConfig.ACTION_PING);
            BroadcastReceiver ctrlReceiver = new BroadcastReceiver() {
                @Override
                public void onReceive(Context context, Intent intent) {
                    if (intent == null || intent.getAction() == null) return;
                    String act = intent.getAction();
                    if (IslandConfig.ACTION_PING.equals(act)) {
                        Intent pong = new Intent(IslandConfig.ACTION_PONG);
                        pong.setPackage("com.mario.myuienhance");
                        pong.putExtra("active", true);
                        pong.putExtra("version", "1.0.0");
                        ctx.sendBroadcast(pong);
                    } else if (IslandConfig.ACTION_CONFIG.equals(act)) {
                        config = IslandConfig.fromIntent(intent, config);
                        config.save(ctx);
                        overlay.updateConfig(config);
                        updateSuppression();
                        if (!config.enableMusic) persistentItems.remove("music");
                        else scanMediaSessions();
                        if (!config.enableTimer) removeByPrefix("timer:");
                        if (!config.enableRecording) removeByPrefix("rec:");
                        refreshDisplay(false);
                    } else if (IslandConfig.ACTION_TEST.equals(act)) {
                        handleTestScene(intent.getStringExtra("scene"));
                    }
                }
            };
            if (Build.VERSION.SDK_INT >= 33) {
                ctx.registerReceiver(ctrlReceiver, ctrlFilter, Context.RECEIVER_EXPORTED);
            } else {
                ctx.registerReceiver(ctrlReceiver, ctrlFilter);
            }
        } catch (Throwable t) {
            Log.e(TAG, "register ctrlReceiver failed", t);
        }

        try {
            IntentFilter sysFilter = new IntentFilter();
            sysFilter.addAction(Intent.ACTION_BATTERY_CHANGED);
            sysFilter.addAction(Intent.ACTION_POWER_CONNECTED);
            sysFilter.addAction(Intent.ACTION_POWER_DISCONNECTED);
            sysFilter.addAction(BluetoothDevice.ACTION_ACL_CONNECTED);
            sysFilter.addAction(BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED);
            sysFilter.addAction("android.bluetooth.device.action.BATTERY_LEVEL_CHANGED");
            sysFilter.addAction(AudioManager.RINGER_MODE_CHANGED_ACTION);
            sysFilter.addAction(Intent.ACTION_SCREEN_OFF);
            sysFilter.addAction(Intent.ACTION_SCREEN_ON);
            sysFilter.addAction(Intent.ACTION_USER_PRESENT);

            BroadcastReceiver sysReceiver = new BroadcastReceiver() {
                @Override
                public void onReceive(Context context, Intent intent) {
                    if (intent == null || intent.getAction() == null) return;
                    try {
                        handleSystemBroadcast(intent);
                    } catch (Throwable t) {
                        Log.w(TAG, "handleSystemBroadcast error", t);
                    }
                }
            };
            if (Build.VERSION.SDK_INT >= 33) {
                ctx.registerReceiver(sysReceiver, sysFilter, Context.RECEIVER_EXPORTED);
            } else {
                ctx.registerReceiver(sysReceiver, sysFilter);
            }
        } catch (Throwable t) {
            Log.e(TAG, "register sysReceiver failed", t);
        }
    }

    private void removeByPrefix(String prefix) {
        Iterator<String> it = persistentItems.keySet().iterator();
        while (it.hasNext()) {
            String k = it.next();
            if (k.startsWith(prefix)) {
                it.remove();
                if (k.equals(selectedPersistentId)) selectedPersistentId = null;
            }
        }
    }

    @SuppressWarnings("deprecation")
    private void handleSystemBroadcast(Intent intent) {
        String act = intent.getAction();
        if (Intent.ACTION_BATTERY_CHANGED.equals(act)) {
            int level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
            int scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100);
            int plugged = intent.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0);
            int pct = (level >= 0 && scale > 0) ? Math.round(level * 100f / scale) : -1;
            boolean newlyPlugged = (lastPlugged == 0 && plugged > 0);
            lastBatteryLevel = pct;
            lastPlugged = plugged;
            if (newlyPlugged && config.enableCharging && pct >= 0) {
                showChargingPopup(pct, plugged == BatteryManager.BATTERY_PLUGGED_AC);
            }
        } else if (Intent.ACTION_POWER_CONNECTED.equals(act)) {
            if (config.enableCharging && lastBatteryLevel >= 0) {
                showChargingPopup(lastBatteryLevel, true);
            }
        } else if (BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED.equals(act)) {
            if (!config.enableBluetooth) return;
            int state = intent.getIntExtra(BluetoothProfile.EXTRA_STATE, -1);
            if (state == BluetoothProfile.STATE_CONNECTED) {
                BluetoothDevice dev = intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE);
                if (dev != null) showBluetoothPopup(dev, getBluetoothBattery(dev));
            }
        } else if (BluetoothDevice.ACTION_ACL_CONNECTED.equals(act)) {
            if (!config.enableBluetooth) return;
            BluetoothDevice dev = intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE);
            if (dev != null && isAudioBluetoothDevice(dev)) {
                showBluetoothPopup(dev, getBluetoothBattery(dev));
            }
        } else if ("android.bluetooth.device.action.BATTERY_LEVEL_CHANGED".equals(act)) {
            if (!config.enableBluetooth) return;
            BluetoothDevice dev = intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE);
            int lvl = intent.getIntExtra("android.bluetooth.device.extra.BATTERY_LEVEL", -1);
            if (dev != null && lvl >= 0 && transientItem != null
                    && transientItem.type == IslandItem.TYPE_BLUETOOTH) {
                showBluetoothPopup(dev, lvl);
            }
        } else if (AudioManager.RINGER_MODE_CHANGED_ACTION.equals(act)) {
            int mode = intent.getIntExtra(AudioManager.EXTRA_RINGER_MODE, -1);
            if (!ringerInitialized) {
                ringerInitialized = true;
                lastRingerMode = mode;
                return;
            }
            if (mode != lastRingerMode && mode >= 0) {
                lastRingerMode = mode;
                if (config.enableRinger) {
                    showRingerPopup(mode);
                }
            }
        } else if (Intent.ACTION_SCREEN_OFF.equals(act)) {
            isKeyguardLocked = true;
            overlay.setExpanded(false, false);
            updateSuppression();
        } else if (Intent.ACTION_SCREEN_ON.equals(act)) {
            isKeyguardLocked = km != null && km.isKeyguardLocked();
            updateSuppression();
        } else if (Intent.ACTION_USER_PRESENT.equals(act)) {
            isKeyguardLocked = false;
            updateSuppression();
        }
    }

    private void updateSuppression() {
        boolean suppress = !config.enabled
                || (config.hideInLandscape && isLandscape)
                || (!config.showOnLockscreen && isKeyguardLocked);
        overlay.setSuppressed(suppress);
    }

    private void initMediaObserver() {
        mainHandler.post(new Runnable() {
            @Override
            public void run() {
                try {
                    mediaSessionManager = (MediaSessionManager) ctx.getSystemService(Context.MEDIA_SESSION_SERVICE);
                    if (mediaSessionManager != null) {
                        mediaSessionManager.addOnActiveSessionsChangedListener(sessionsListener, null, mainHandler);
                        scanMediaSessions();
                    }
                } catch (Throwable t) {
                    Log.w(TAG, "initMediaObserver failed", t);
                }
            }
        });
    }

    private void scanMediaSessions() {
        if (mediaSessionManager == null || !config.enableMusic) return;
        try {
            pickBestMediaController(mediaSessionManager.getActiveSessions(null));
        } catch (Throwable t) {
            Log.w(TAG, "scanMediaSessions failed", t);
        }
    }

    private void pickBestMediaController(List<MediaController> controllers) {
        if (!config.enableMusic || controllers == null || controllers.isEmpty()) {
            detachMediaController();
            persistentItems.remove("music");
            refreshDisplay(false);
            return;
        }
        MediaController chosen = null;
        for (MediaController mc : controllers) {
            PlaybackState st = mc.getPlaybackState();
            if (st != null && st.getState() == PlaybackState.STATE_PLAYING) {
                chosen = mc;
                break;
            }
        }
        if (chosen == null) {
            for (MediaController mc : controllers) {
                PlaybackState st = mc.getPlaybackState();
                if (st != null && (st.getState() == PlaybackState.STATE_PAUSED || st.getState() == PlaybackState.STATE_BUFFERING)) {
                    chosen = mc;
                    break;
                }
            }
        }
        if (chosen == null) {
            detachMediaController();
            persistentItems.remove("music");
            refreshDisplay(false);
            return;
        }

        if (activeController != chosen) {
            detachMediaController();
            activeController = chosen;
            try { activeController.registerCallback(mediaCallback, mainHandler); } catch (Throwable ignored) {}
        }
        updateMusicFromController(activeController);
    }

    private void detachMediaController() {
        if (activeController != null) {
            try { activeController.unregisterCallback(mediaCallback); } catch (Throwable ignored) {}
            activeController = null;
        }
    }

    private void updateMusicFromController(MediaController mc) {
        if (mc == null || !config.enableMusic) {
            persistentItems.remove("music");
            refreshDisplay(false);
            return;
        }
        PlaybackState st = mc.getPlaybackState();
        int state = st != null ? st.getState() : PlaybackState.STATE_NONE;
        if (state == PlaybackState.STATE_NONE || state == PlaybackState.STATE_STOPPED || state == PlaybackState.STATE_ERROR) {
            persistentItems.remove("music");
            refreshDisplay(false);
            return;
        }

        boolean playing = (state == PlaybackState.STATE_PLAYING || state == PlaybackState.STATE_BUFFERING);
        if (!playing && dismissedPersistentIds.containsKey("music")) return;
        if (playing) dismissedPersistentIds.remove("music");

        MediaMetadata md = mc.getMetadata();
        IslandItem item = new IslandItem();
        item.id = "music";
        item.type = IslandItem.TYPE_MUSIC;
        item.persistent = true;
        item.packageName = mc.getPackageName();
        item.appLabel = getAppLabel(item.packageName);
        item.mediaController = mc;
        item.isPlaying = playing;

        if (md != null) {
            item.title = md.getString(MediaMetadata.METADATA_KEY_TITLE);
            item.subtitle = md.getString(MediaMetadata.METADATA_KEY_ARTIST);
            if (TextUtils.isEmpty(item.subtitle)) item.subtitle = md.getString(MediaMetadata.METADATA_KEY_ALBUM);
            item.durationMs = md.getLong(MediaMetadata.METADATA_KEY_DURATION);
            Bitmap bmp = md.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART);
            if (bmp == null) bmp = md.getBitmap(MediaMetadata.METADATA_KEY_ART);
            if (bmp == null) bmp = md.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON);
            item.artwork = bmp;
        }
        if (st != null) item.positionMs = st.getPosition();
        if (item.artwork == null) item.iconDrawable = getAppIcon(item.packageName);
        item.accentColor = item.artwork != null
                ? IslandOverlayView.extractAccentColor(item.artwork, 0xFF34D399)
                : 0xFF34D399;

        persistentItems.put("music", item);
        if (selectedPersistentId == null) selectedPersistentId = "music";
        refreshDisplay(false);
    }

    public void onNotificationPosted(final StatusBarNotification sbn) {
        if (sbn == null || !config.enabled) return;
        mainHandler.post(new Runnable() {
            @Override
            public void run() {
                try {
                    processNotificationPosted(sbn);
                } catch (Throwable t) {
                    Log.w(TAG, "processNotificationPosted error", t);
                }
            }
        });
    }

    public void onNotificationRemoved(final StatusBarNotification sbn) {
        if (sbn == null) return;
        final String sbnKey = sbn.getKey();
        mainHandler.post(new Runnable() {
            @Override
            public void run() {
                boolean removed = false;
                for (String prefix : new String[] { "ongoing:", "timer:", "rec:" }) {
                    String k = prefix + sbnKey;
                    if (persistentItems.remove(k) != null) removed = true;
                    dismissedPersistentIds.remove(k);
                    if (k.equals(selectedPersistentId)) selectedPersistentId = null;
                }
                countdownInitialTotals.remove(sbnKey);
                recordingStates.remove(sbnKey);
                if (transientItem != null && ("notif:" + sbnKey).equals(transientItem.id)) {
                    mainHandler.removeCallbacks(clearTransientRunnable);
                    transientItem = null;
                    removed = true;
                }
                if (removed) refreshDisplay(false);
            }
        });
    }

    private void processNotificationPosted(StatusBarNotification sbn) {
        String pkg = sbn.getPackageName();
        if (TextUtils.isEmpty(pkg)) return;
        if ("com.mario.myuienhance".equals(pkg) || "com.gemini.motoisland".equals(pkg) || "com.pryshedko.mtisland".equals(pkg)) return;

        Notification n = sbn.getNotification();
        if (n == null) return;
        if ((n.flags & Notification.FLAG_GROUP_SUMMARY) != 0) return;

        Bundle extras = n.extras != null ? n.extras : new Bundle();
        if (extras.containsKey(Notification.EXTRA_MEDIA_SESSION)) return;

        String title = charSeqToStr(extras.getCharSequence(Notification.EXTRA_TITLE));
        String text = charSeqToStr(extras.getCharSequence(Notification.EXTRA_BIG_TEXT));
        if (TextUtils.isEmpty(text)) text = charSeqToStr(extras.getCharSequence(Notification.EXTRA_TEXT));

        boolean ongoing = (n.flags & Notification.FLAG_ONGOING_EVENT) != 0
                || (n.flags & Notification.FLAG_FOREGROUND_SERVICE) != 0;

        // 1. Check Audio Recorder FIRST (Motorola AudioRecorder uses RemoteViews with empty EXTRA_TITLE/TEXT)
        if (tryHandleRecordingNotification(sbn, n, extras, pkg, title, text, ongoing)) {
            return;
        }

        // 2. Check Stopwatch / Countdown Timer FIRST (Motorola PrcAlarm uses RemoteViews Chronometer with empty EXTRA_TITLE/TEXT)
        if (tryHandleTimerNotification(sbn, n, extras, pkg, title, text, ongoing)) {
            return;
        }

        if (TextUtils.isEmpty(title) && TextUtils.isEmpty(text)) return;

        int max = extras.getInt(Notification.EXTRA_PROGRESS_MAX, 0);
        int prog = extras.getInt(Notification.EXTRA_PROGRESS, 0);
        boolean indet = extras.getBoolean(Notification.EXTRA_PROGRESS_INDETERMINATE, false);
        boolean hasProgress = max > 0 || indet;
        String cat = n.category;

        boolean isLiveTask = isLiveTaskNotification(pkg, cat, title, text, ongoing, hasProgress);
        if (ongoing && !isLiveTask) return;
        if (("android".equals(pkg) || "com.android.systemui".equals(pkg)) && !isLiveTask) return;

        if (isLiveTask) {
            if (!config.enableOngoing) return;
            String id = "ongoing:" + sbn.getKey();
            if (dismissedPersistentIds.containsKey(id)) return;

            IslandItem item = buildNotifItem(sbn, n, title, text);
            item.id = id;
            item.type = IslandItem.TYPE_ONGOING;
            item.persistent = true;
            if (max > 0) {
                item.progress = Math.max(0, Math.min(100, Math.round(prog * 100f / max)));
                item.indeterminate = false;
            } else if (indet) {
                item.indeterminate = true;
            }
            item.compactRightText = extractCompactTag(cat, title, text, item.progress);
            item.accentColor = pickCategoryColor(pkg, cat, n.color);

            boolean isNew = !persistentItems.containsKey(id);
            persistentItems.put(id, item);
            if (isNew || selectedPersistentId == null) selectedPersistentId = id;
            refreshDisplay(false);
            return;
        }

        // Regular message / alert notification -> transient popup
        if (!config.enableNotifications) return;

        String hash = pkg + "|" + title + "|" + text;
        long now = System.currentTimeMillis();
        Long last = recentNotifHashes.get(hash);
        if (last != null && now - last < 5000L) return;
        recentNotifHashes.put(hash, now);
        if (recentNotifHashes.size() > 60) {
            Iterator<Map.Entry<String, Long>> it = recentNotifHashes.entrySet().iterator();
            while (it.hasNext()) {
                if (now - it.next().getValue() > 15000L) it.remove();
            }
        }

        IslandItem item = buildNotifItem(sbn, n, title, text);
        item.id = "notif:" + sbn.getKey();
        item.type = IslandItem.TYPE_NOTIFICATION;
        item.persistent = false;
        item.compactRightText = "新消息";
        item.accentColor = pickCategoryColor(pkg, cat, n.color);
        item.autoExpandOnShow = true;
        item.autoDismissMs = Math.max(2500L, config.popupDurationSec * 1000L);
        showTransient(item, true);
    }

    private boolean tryHandleRecordingNotification(StatusBarNotification sbn, Notification n, Bundle extras,
                                                   String pkg, String title, String text, boolean ongoing) {
        String lowPkg = pkg.toLowerCase();
        boolean isRecorderPkg = lowPkg.contains("audiorecorder") || lowPkg.contains("soundrecorder")
                || lowPkg.contains("voicerecorder") || lowPkg.contains("recorder");
        String combined = (title + " " + text);
        boolean textSaysRec = combined.contains("正在录音") || combined.contains("录音中") || combined.contains("录音已暂停");

        if (!isRecorderPkg && !(ongoing && textSaysRec)) {
            return false;
        }
        // Ignore Moto AudioRecorder non-recording background notifications (e.g. playback/transcription/saved)
        if ("com.motorola.audiorecorder".equals(pkg)) {
            if (!ongoing && sbn.getId() != 101) return false;
            if (combined.contains("转写") || combined.contains("播放") || combined.contains("已保存")) return false;
        }

        RemoteViewsExtractor.Extracted ext = RemoteViewsExtractor.extract(ctx, pkg, n);
        String rvJoined = TextUtils.join(" ", ext.texts);
        String allText = (combined + " " + rvJoined).trim();

        // Distinguish PlaybackService from RecordingService inside com.motorola.audiorecorder
        if ("com.motorola.audiorecorder".equals(pkg)) {
            boolean hasRecButtons = false;
            for (IslandItem.ActionItem a : ext.actions) {
                if ("暂停/继续".equals(a.label) || "停止保存".equals(a.label)) {
                    hasRecButtons = true;
                    break;
                }
            }
            if (!hasRecButtons && sbn.getId() != 101
                    && !allText.contains("录音") && !allText.toLowerCase().contains("record")) {
                return false;
            }
        }

        if (!config.enableRecording) return true;

        String sbnKey = sbn.getKey();
        String id = "rec:" + sbnKey;
        if (dismissedPersistentIds.containsKey(id)) return true;

        boolean paused = allText.contains("暂停") || allText.toLowerCase().contains("paused");
        boolean active = !paused;

        long nowElapsed = SystemClock.elapsedRealtime();
        RecState st = recordingStates.get(sbnKey);
        if (st == null) {
            st = new RecState();
            st.active = active;
            long parsedMs = RemoteViewsExtractor.parseTimeStringToMs(allText);
            if (ext.hasChronometer && ext.chronoBaseElapsedMs > 0) {
                st.baseElapsedMs = ext.chronoBaseElapsedMs;
                st.accumulatedMs = Math.max(0L, nowElapsed - ext.chronoBaseElapsedMs);
            } else if (parsedMs >= 0) {
                st.accumulatedMs = parsedMs;
                st.baseElapsedMs = nowElapsed - parsedMs;
            } else if (n.when > 0 && Math.abs(System.currentTimeMillis() - n.when) < 6L * 3600000L) {
                long elapsed = Math.max(0L, System.currentTimeMillis() - n.when);
                st.accumulatedMs = elapsed;
                st.baseElapsedMs = nowElapsed - elapsed;
            } else {
                st.accumulatedMs = 0L;
                st.baseElapsedMs = nowElapsed;
            }
            recordingStates.put(sbnKey, st);
        } else {
            if (st.active && !active) {
                st.accumulatedMs = Math.max(0L, nowElapsed - st.baseElapsedMs);
                st.active = false;
            } else if (!st.active && active) {
                st.baseElapsedMs = nowElapsed - st.accumulatedMs;
                st.active = true;
            } else if (ext.hasChronometer && ext.chronoBaseElapsedMs > 0) {
                st.baseElapsedMs = ext.chronoBaseElapsedMs;
            }
        }

        IslandItem item = buildNotifItem(sbn, n, active ? "正在录音" : "录音已暂停",
                !TextUtils.isEmpty(rvJoined) ? rvJoined : (TextUtils.isEmpty(text) ? getAppLabel(pkg) : text));
        item.id = id;
        item.type = IslandItem.TYPE_RECORDING;
        item.persistent = true;
        item.recordingActive = active;
        item.recBaseElapsedMs = st.baseElapsedMs;
        item.recPausedMs = st.accumulatedMs;
        item.accentColor = active ? 0xFFEF4444 : 0xFFF59E0B;

        // Wire real RemoteViews pause/resume & stop buttons with clean labels
        for (IslandItem.ActionItem a : ext.actions) {
            String lbl = a.label;
            if ("暂停/继续".equals(lbl)) lbl = active ? "暂停" : "继续";
            item.customActions.add(new IslandItem.ActionItem(lbl, a.pendingIntent, a.customClick));
        }

        boolean isNew = !persistentItems.containsKey(id);
        persistentItems.put(id, item);
        if (isNew || selectedPersistentId == null) selectedPersistentId = id;
        refreshDisplay(false);
        return true;
    }

    private boolean tryHandleTimerNotification(StatusBarNotification sbn, Notification n, Bundle extras,
                                               String pkg, String title, String text, boolean ongoing) {
        String lowPkg = pkg.toLowerCase();
        boolean isClockPkg = lowPkg.contains("deskclock") || lowPkg.contains("clock")
                || lowPkg.contains("stopwatch") || lowPkg.contains("timer");
        boolean showChronoExtra = extras.getBoolean(Notification.EXTRA_SHOW_CHRONOMETER, false);
        boolean isStopwatchCat = Notification.CATEGORY_STOPWATCH.equals(n.category);

        if (!isClockPkg && !isStopwatchCat && !(ongoing && showChronoExtra)) {
            return false;
        }

        RemoteViewsExtractor.Extracted ext = RemoteViewsExtractor.extract(ctx, pkg, n);
        String rvJoined = TextUtils.join(" ", ext.texts);
        String allText = (title + " " + text + " " + rvJoined).trim();

        // Skip upcoming/missed regular alarm clock notifications in deskclock (only handle Stopwatch & Timer!)
        if (isClockPkg && !ext.hasChronometer && !showChronoExtra && !isStopwatchCat) {
            boolean looksLikeTimerOrStopwatch = allText.contains("秒表") || allText.contains("计时")
                    || allText.contains("倒计时") || allText.contains("圈")
                    || allText.toLowerCase().contains("stopwatch") || allText.toLowerCase().contains("timer")
                    || RemoteViewsExtractor.parseTimeStringToMs(allText) >= 0;
            if (!looksLikeTimerOrStopwatch) {
                return false;
            }
            // Skip plain alarm ring/upcoming reminders like "即将响铃"
            if (allText.contains("闹钟") && !allText.contains("计时") && !allText.contains("秒表")) {
                return false;
            }
        }

        if (!config.enableTimer) return true;

        String sbnKey = sbn.getKey();
        String id = "timer:" + sbnKey;
        if (dismissedPersistentIds.containsKey(id)) return true;

        boolean isCountDown;
        boolean running;
        long baseElapsedMs = 0L;
        long pausedMs = 0L;
        String frozenText = "";

        if (ext.hasChronometer) {
            isCountDown = ext.chronoCountDown;
            running = ext.chronoRunning;
            baseElapsedMs = ext.chronoBaseElapsedMs;
            frozenText = ext.chronoText;
            if (!running) {
                long parsed = RemoteViewsExtractor.parseTimeStringToMs(frozenText);
                if (parsed < 0) parsed = RemoteViewsExtractor.parseTimeStringToMs(allText);
                if (parsed >= 0) pausedMs = parsed;
            }
        } else {
            isCountDown = extras.getBoolean(Notification.EXTRA_CHRONOMETER_COUNT_DOWN, false)
                    || allText.contains("倒计时") || allText.contains("计时器") || allText.toLowerCase().contains("timer");
            running = showChronoExtra && !allText.contains("暂停") && !allText.toLowerCase().contains("paused");
            if (running && n.when > 0) {
                long diffWall = n.when - System.currentTimeMillis();
                baseElapsedMs = SystemClock.elapsedRealtime() + diffWall;
            } else {
                long parsed = RemoteViewsExtractor.parseTimeStringToMs(allText);
                if (parsed >= 0) pausedMs = parsed;
                frozenText = allText;
            }
        }

        // Also infer running state from action button labels (e.g. if buttons contain "继续" / "开始" -> paused)
        if (n.actions != null) {
            for (Notification.Action a : n.actions) {
                if (a != null && a.title != null) {
                    String t = a.title.toString();
                    if (t.contains("继续") || t.contains("恢复") || t.equalsIgnoreCase("Resume") || t.equalsIgnoreCase("Start")) {
                        running = false;
                    } else if (t.contains("暂停") || t.equalsIgnoreCase("Pause")) {
                        running = true;
                    }
                }
            }
        }

        long totalMs = 0L;
        if (isCountDown) {
            long rem = running && baseElapsedMs > 0
                    ? Math.max(0L, baseElapsedMs - SystemClock.elapsedRealtime())
                    : pausedMs;
            Long prevTotal = countdownInitialTotals.get(sbnKey);
            if (prevTotal == null || rem > prevTotal) {
                countdownInitialTotals.put(sbnKey, rem);
                totalMs = rem;
            } else {
                totalMs = prevTotal;
            }
        }

        String displayTitle = isCountDown
                ? (running ? "倒计时进行中" : "倒计时已暂停")
                : (running ? "秒表计时中" : "秒表已暂停");
        String displaySub = "";
        for (String s : ext.texts) {
            if (!s.equals(ext.chronoText) && s.length() > 0 && s.length() <= 24) {
                displaySub = s;
                break;
            }
        }
        if (TextUtils.isEmpty(displaySub)) {
            displaySub = !TextUtils.isEmpty(title) ? title : getAppLabel(pkg);
        }

        IslandItem item = buildNotifItem(sbn, n, displayTitle, displaySub);
        item.id = id;
        item.type = IslandItem.TYPE_TIMER;
        item.persistent = true;
        item.isCountDown = isCountDown;
        item.timerRunning = running;
        item.timerBaseElapsedMs = baseElapsedMs;
        item.timerPausedMs = pausedMs;
        item.timerTotalMs = totalMs;
        item.frozenTimeText = frozenText;
        item.accentColor = isCountDown ? 0xFFF59E0B : 0xFF38BDF8;
        item.customActions.addAll(ext.actions);

        boolean isNew = !persistentItems.containsKey(id);
        persistentItems.put(id, item);
        if (isNew || selectedPersistentId == null) selectedPersistentId = id;
        refreshDisplay(false);
        return true;
    }

    private IslandItem buildNotifItem(StatusBarNotification sbn, Notification n, String title, String text) {
        IslandItem item = new IslandItem();
        item.packageName = sbn.getPackageName();
        item.appLabel = getAppLabel(item.packageName);
        item.title = title;
        item.subtitle = text;
        item.contentIntent = n.contentIntent;
        item.actions = n.actions;
        item.iconDrawable = getAppIcon(item.packageName);
        try {
            Icon largeIcon = n.getLargeIcon();
            if (largeIcon != null) {
                Drawable d = largeIcon.loadDrawable(ctx);
                if (d instanceof android.graphics.drawable.BitmapDrawable) {
                    item.artwork = ((android.graphics.drawable.BitmapDrawable) d).getBitmap();
                }
            }
        } catch (Throwable ignored) {}
        return item;
    }

    private boolean isLiveTaskNotification(String pkg, String cat, String title, String text, boolean ongoing, boolean hasProgress) {
        if (Notification.CATEGORY_CALL.equals(cat) || Notification.CATEGORY_NAVIGATION.equals(cat)) {
            return true;
        }
        if (ongoing && hasProgress) return true;
        if (!ongoing) return false;

        if (pkg.contains("meituan") || pkg.contains("ele") || pkg.contains("didi")
                || pkg.contains("autonavi") || pkg.contains("BaiduMap") || pkg.contains("tencent.map")
                || pkg.contains("umetrip") || pkg.contains("tripsync") || pkg.contains("12306")
                || pkg.contains("dialer") || pkg.contains("incallui")) {
            return true;
        }
        String combined = (title + " " + text);
        return combined.contains("骑手") || combined.contains("送达") || combined.contains("正在配送")
                || combined.contains("网约车") || combined.contains("距您") || combined.contains("导航")
                || combined.contains("通话中");
    }

    private String extractCompactTag(String cat, String title, String text, int progress) {
        if (Notification.CATEGORY_CALL.equals(cat)) return "通话中";
        String combined = title + " " + text;
        Matcher m = SHORT_ETA_PATTERN.matcher(combined);
        if (m.find()) return m.group(1).replace(" ", "");
        if (progress >= 0) return progress + "%";
        if (combined.contains("导航")) return "导航中";
        if (combined.contains("配送") || combined.contains("骑手")) return "配送中";
        return "进行中";
    }

    private int pickCategoryColor(String pkg, String cat, int notifColor) {
        if (pkg != null) {
            if (pkg.contains("tencent.mm")) return 0xFF22C55E;
            if (pkg.contains("tencent.mobileqq")) return 0xFF38BDF8;
            if (pkg.contains("meituan")) return 0xFFFBBF24;
            if (pkg.contains("ele")) return 0xFF38BDF8;
            if (pkg.contains("didi")) return 0xFFFB923C;
            if (pkg.contains("autonavi") || pkg.contains("BaiduMap")) return 0xFF60A5FA;
            if (pkg.contains("netease.cloudmusic")) return 0xFFFB7185;
            if (pkg.contains("qqmusic")) return 0xFF34D399;
        }
        if (Notification.CATEGORY_CALL.equals(cat)) return 0xFF22C55E;
        if (notifColor != 0 && notifColor != Notification.COLOR_DEFAULT) {
            return (notifColor & 0x00FFFFFF) | 0xFF000000;
        }
        return 0xFF60A5FA;
    }

    private void showChargingPopup(int pct, boolean fast) {
        IslandItem item = new IslandItem();
        item.id = "charge";
        item.type = IslandItem.TYPE_CHARGING;
        item.persistent = false;
        item.batteryPercent = pct;
        item.isFastCharge = fast;
        item.compactRightText = pct + "%";
        item.accentColor = pct <= 20 ? 0xFFF87171 : 0xFF34D399;
        try {
            BatteryManager bm = (BatteryManager) ctx.getSystemService(Context.BATTERY_SERVICE);
            if (bm != null) {
                long remMs = bm.computeChargeTimeRemaining();
                if (remMs > 60000L) {
                    long mins = Math.max(1L, remMs / 60000L);
                    item.subtitle = "预计约 " + mins + " 分钟充满";
                }
            }
        } catch (Throwable ignored) {}
        item.autoExpandOnShow = true;
        item.autoDismissMs = 4200L;
        showTransient(item, true);
    }

    private void showBluetoothPopup(BluetoothDevice dev, int battery) {
        IslandItem item = new IslandItem();
        item.id = "bt:" + dev.getAddress();
        item.type = IslandItem.TYPE_BLUETOOTH;
        item.persistent = false;
        String name = null;
        try { name = dev.getName(); } catch (Throwable ignored) {}
        item.title = TextUtils.isEmpty(name) ? "蓝牙音频设备" : name;
        item.subtitle = battery >= 0 ? ("已连接 · 电量 " + battery + "%") : "蓝牙音频已连接";
        item.batteryPercent = battery;
        item.compactRightText = battery >= 0 ? (battery + "%") : "已连";
        item.accentColor = 0xFF38BDF8;
        item.autoExpandOnShow = true;
        item.autoDismissMs = 4000L;
        showTransient(item, true);
    }

    private void showRingerPopup(int mode) {
        IslandItem item = new IslandItem();
        item.id = "ringer";
        item.type = IslandItem.TYPE_RINGER;
        item.persistent = false;
        item.ringerMode = mode;
        if (mode == AudioManager.RINGER_MODE_SILENT) {
            item.title = "已切换为静音";
            item.compactRightText = "静音";
            item.accentColor = 0xFFF87171;
        } else if (mode == AudioManager.RINGER_MODE_VIBRATE) {
            item.title = "已切换为震动";
            item.compactRightText = "震动";
            item.accentColor = 0xFFFBBF24;
        } else {
            item.title = "已切换为响铃";
            item.compactRightText = "响铃";
            item.accentColor = 0xFF34D399;
        }
        item.autoExpandOnShow = false;
        item.autoDismissMs = 2200L;
        showTransient(item, false);
    }

    private void showTransient(IslandItem item, boolean autoExpand) {
        transientItem = item;
        mainHandler.removeCallbacks(clearTransientRunnable);
        long dur = item.autoDismissMs > 0 ? item.autoDismissMs : 4000L;
        mainHandler.postDelayed(clearTransientRunnable, dur);
        refreshDisplay(autoExpand);
    }

    private void refreshDisplay(boolean autoExpand) {
        if (!config.enabled) {
            overlay.hide(true);
            return;
        }
        if (transientItem != null) {
            overlay.showItem(transientItem, persistentItems.size() + 1, autoExpand);
            return;
        }
        if (persistentItems.isEmpty()) {
            overlay.hide(true);
            return;
        }
        IslandItem active = selectedPersistentId != null ? persistentItems.get(selectedPersistentId) : null;
        if (active == null) {
            active = persistentItems.values().iterator().next();
            selectedPersistentId = active.id;
        }
        overlay.showItem(active, persistentItems.size(), false);
    }

    private void cyclePersistent(int dir) {
        if (transientItem != null) {
            mainHandler.removeCallbacks(clearTransientRunnable);
            transientItem = null;
            refreshDisplay(false);
            return;
        }
        if (persistentItems.size() <= 1) return;
        List<String> keys = new ArrayList<>(persistentItems.keySet());
        int idx = keys.indexOf(selectedPersistentId);
        if (idx < 0) idx = 0;
        idx = (idx + dir + keys.size()) % keys.size();
        selectedPersistentId = keys.get(idx);
        refreshDisplay(false);
    }

    private void dismissCurrent() {
        if (transientItem != null) {
            mainHandler.removeCallbacks(clearTransientRunnable);
            transientItem = null;
            refreshDisplay(false);
            return;
        }
        if (selectedPersistentId != null) {
            dismissedPersistentIds.put(selectedPersistentId, "1");
            persistentItems.remove(selectedPersistentId);
            selectedPersistentId = null;
            refreshDisplay(false);
        } else {
            overlay.hide(true);
        }
    }

    private void handleTestScene(String scene) {
        if ("hide".equals(scene)) {
            mainHandler.removeCallbacks(clearTransientRunnable);
            transientItem = null;
            refreshDisplay(false);
            return;
        }
        if ("music".equals(scene)) {
            IslandItem item = new IslandItem();
            item.id = "test_music";
            item.type = IslandItem.TYPE_MUSIC;
            item.persistent = false;
            item.title = "晴天 · 周杰伦";
            item.subtitle = "网易云音乐 · 演示预览";
            item.appLabel = "音乐";
            item.isPlaying = true;
            item.durationMs = 269000L;
            item.positionMs = 138000L;
            item.accentColor = 0xFF34D399;
            item.autoDismissMs = 10000L;
            showTransient(item, false);
        } else if ("stopwatch".equals(scene)) {
            final IslandItem item = new IslandItem();
            item.id = "test_stopwatch";
            item.type = IslandItem.TYPE_TIMER;
            item.persistent = false;
            item.packageName = "com.motorola.cn.deskclock";
            item.appLabel = "时钟";
            item.title = "秒表计时中";
            item.subtitle = "第 2 圈 · 演示预览";
            item.isCountDown = false;
            item.timerRunning = true;
            item.timerBaseElapsedMs = SystemClock.elapsedRealtime() - 74000L;
            item.accentColor = 0xFF38BDF8;
            item.autoDismissMs = 12000L;
            item.customActions.add(new IslandItem.ActionItem("暂停/继续", null, new Runnable() {
                @Override public void run() {
                    if (item.timerRunning) {
                        item.timerPausedMs = Math.max(0L, SystemClock.elapsedRealtime() - item.timerBaseElapsedMs);
                        item.timerRunning = false;
                        item.title = "秒表已暂停";
                    } else {
                        item.timerBaseElapsedMs = SystemClock.elapsedRealtime() - item.timerPausedMs;
                        item.timerRunning = true;
                        item.title = "秒表计时中";
                    }
                    refreshDisplay(false);
                }
            }));
            item.customActions.add(new IslandItem.ActionItem("停止", null, new Runnable() {
                @Override public void run() { handleTestScene("hide"); }
            }));
            showTransient(item, true);
        } else if ("timer".equals(scene)) {
            final IslandItem item = new IslandItem();
            item.id = "test_timer";
            item.type = IslandItem.TYPE_TIMER;
            item.persistent = false;
            item.packageName = "com.motorola.cn.deskclock";
            item.appLabel = "时钟";
            item.title = "倒计时进行中";
            item.subtitle = "专注 5 分钟 · 演示预览";
            item.isCountDown = true;
            item.timerRunning = true;
            item.timerTotalMs = 300000L;
            item.timerBaseElapsedMs = SystemClock.elapsedRealtime() + 215000L;
            item.accentColor = 0xFFF59E0B;
            item.autoDismissMs = 12000L;
            item.customActions.add(new IslandItem.ActionItem("暂停/继续", null, new Runnable() {
                @Override public void run() {
                    if (item.timerRunning) {
                        item.timerPausedMs = Math.max(0L, item.timerBaseElapsedMs - SystemClock.elapsedRealtime());
                        item.timerRunning = false;
                        item.title = "倒计时已暂停";
                    } else {
                        item.timerBaseElapsedMs = SystemClock.elapsedRealtime() + item.timerPausedMs;
                        item.timerRunning = true;
                        item.title = "倒计时进行中";
                    }
                    refreshDisplay(false);
                }
            }));
            item.customActions.add(new IslandItem.ActionItem("停止", null, new Runnable() {
                @Override public void run() { handleTestScene("hide"); }
            }));
            showTransient(item, true);
        } else if ("record".equals(scene)) {
            final IslandItem item = new IslandItem();
            item.id = "test_record";
            item.type = IslandItem.TYPE_RECORDING;
            item.persistent = false;
            item.packageName = "com.motorola.audiorecorder";
            item.appLabel = "录音机";
            item.subtitle = "会议记录_01 · 演示预览";
            item.recordingActive = true;
            item.recBaseElapsedMs = SystemClock.elapsedRealtime() - 18000L;
            item.accentColor = 0xFFEF4444;
            item.autoDismissMs = 12000L;
            item.customActions.add(new IslandItem.ActionItem("暂停/继续", null, new Runnable() {
                @Override public void run() {
                    if (item.recordingActive) {
                        item.recPausedMs = Math.max(0L, SystemClock.elapsedRealtime() - item.recBaseElapsedMs);
                        item.recordingActive = false;
                    } else {
                        item.recBaseElapsedMs = SystemClock.elapsedRealtime() - item.recPausedMs;
                        item.recordingActive = true;
                    }
                    refreshDisplay(false);
                }
            }));
            item.customActions.add(new IslandItem.ActionItem("停止保存", null, new Runnable() {
                @Override public void run() { handleTestScene("hide"); }
            }));
            showTransient(item, true);
        } else if ("delivery".equals(scene)) {
            IslandItem item = new IslandItem();
            item.id = "test_delivery";
            item.type = IslandItem.TYPE_ONGOING;
            item.persistent = false;
            item.appLabel = "美团外卖";
            item.badgeText = "外";
            item.title = "骑手距你 320 米";
            item.subtitle = "预计 3 分钟后送达，请保持电话畅通";
            item.compactRightText = "3分钟";
            item.progress = 76;
            item.accentColor = 0xFFFBBF24;
            item.autoDismissMs = 7000L;
            showTransient(item, true);
        } else if ("wechat".equals(scene)) {
            IslandItem item = new IslandItem();
            item.id = "test_wechat";
            item.type = IslandItem.TYPE_NOTIFICATION;
            item.persistent = false;
            item.appLabel = "微信";
            item.badgeText = "微";
            item.title = "测试联系人";
            item.subtitle = "myui系统增强灵动岛测试：点击胶囊可展开或跳转应用";
            item.compactRightText = "1条";
            item.accentColor = 0xFF22C55E;
            item.autoDismissMs = 6000L;
            showTransient(item, true);
        } else if ("charge".equals(scene)) {
            showChargingPopup(lastBatteryLevel >= 0 ? lastBatteryLevel : 82, true);
        } else if ("buds".equals(scene)) {
            IslandItem item = new IslandItem();
            item.id = "test_buds";
            item.type = IslandItem.TYPE_BLUETOOTH;
            item.persistent = false;
            item.title = "Moto Buds+";
            item.subtitle = "已连接 · 降噪已开启";
            item.batteryPercent = 95;
            item.compactRightText = "95%";
            item.accentColor = 0xFF38BDF8;
            item.autoDismissMs = 6000L;
            showTransient(item, true);
        }
    }

    private boolean isAudioBluetoothDevice(BluetoothDevice dev) {
        try {
            BluetoothClass bc = dev.getBluetoothClass();
            return bc != null && bc.getMajorDeviceClass() == BluetoothClass.Device.Major.AUDIO_VIDEO;
        } catch (Throwable ignored) {
            return false;
        }
    }

    private int getBluetoothBattery(BluetoothDevice dev) {
        try {
            Method m = BluetoothDevice.class.getMethod("getBatteryLevel");
            Object res = m.invoke(dev);
            if (res instanceof Integer) {
                int v = (Integer) res;
                if (v >= 0 && v <= 100) return v;
            }
        } catch (Throwable ignored) {}
        return -1;
    }

    private String getAppLabel(String pkg) {
        if (TextUtils.isEmpty(pkg)) return "";
        try {
            ApplicationInfo ai = pm.getApplicationInfo(pkg, 0);
            CharSequence cs = pm.getApplicationLabel(ai);
            return cs != null ? cs.toString() : pkg;
        } catch (Throwable ignored) {
            return pkg;
        }
    }

    private Drawable getAppIcon(String pkg) {
        if (TextUtils.isEmpty(pkg)) return null;
        try { return pm.getApplicationIcon(pkg); } catch (Throwable ignored) { return null; }
    }

    private static String charSeqToStr(CharSequence cs) {
        return cs == null ? "" : cs.toString().trim();
    }
}
