package com.mario.myuienhance.callrec;

import android.app.Notification;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.media.AudioAttributes;
import android.media.AudioManager;
import android.media.AudioPlaybackConfiguration;
import android.media.AudioRecordingConfiguration;
import android.media.MediaRecorder;
import android.net.Uri;
import android.os.Binder;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;
import android.os.Process;
import android.service.notification.StatusBarNotification;
import android.util.Log;

import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;

import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import de.robv.android.xposed.callbacks.XC_LoadPackage;

/**
 * myui系统增强 - 系统级微信通话录音 Hook (作用域: android)
 * 作者: Mario
 */
public final class WeChatCallRecHook implements IXposedHookLoadPackage {

    private static final String TAG = CallRecConfig.TAG;
    private static final String TMP_DIR_PATH = "/data/system/myui_callrec_tmp";

    private static volatile Context systemContext;
    private static volatile boolean ipcRegistered = false;
    private static volatile boolean hooksInstalled = false;

    private static HandlerThread ctrlThread;
    private static Handler ctrlHandler;

    private static volatile CallRecConfig config = new CallRecConfig();

    private static volatile int currentAudioMode = AudioManager.MODE_NORMAL;
    private static volatile String modeOwnerPkg = "";
    private static volatile int activeRecVoipUid = -1;
    private static volatile String activeRecVoipPkg = "";
    private static volatile int activePlayVoipUid = -1;
    private static volatile String activePlayVoipPkg = "";

    private static CallAudioEngine activeEngine;
    private static File activeTmpFile;
    private static String activeSessionId;
    private static String activeFileName;
    private static String activeCallLabel;
    private static String activeCallPkg;
    private static int activeCallUid = -1;
    private static boolean activeIsManual = false;
    private static Runnable pendingStopRunnable;
    private static Runnable pendingSelfTestStopRunnable;

    private static volatile String lastSummary = "尚未录制";
    private static volatile String lastError = "";
    private static volatile int totalRecordedCount = 0;

    @Override
    public void handleLoadPackage(XC_LoadPackage.LoadPackageParam lpparam) {
        if (!"android".equals(lpparam.packageName)) return;

        config = CallRecConfig.loadSystemFile();
        XposedBridge.log(TAG + ": hooking system_server AudioService (enabled=" + config.enabled + ")");

        Class<?> audioServiceCls = XposedHelpers.findClassIfExists(
                "com.android.server.audio.AudioService", lpparam.classLoader);
        if (audioServiceCls == null) return;

        ensureCtrlThread();

        XposedBridge.hookAllMethods(audioServiceCls, "onSystemReady", new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam param) { captureAudioService(param.thisObject); }
        });
        XposedBridge.hookAllConstructors(audioServiceCls, new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam param) { captureAudioService(param.thisObject); }
        });

        XposedBridge.hookAllMethods(audioServiceCls, "onUpdateAudioMode", new XC_MethodHook() {
            @Override
            protected void afterHookedMethod(MethodHookParam param) {
                captureAudioService(param.thisObject);
                try {
                    if (param.args.length >= 3 && param.args[0] instanceof Integer) {
                        currentAudioMode = (Integer) param.args[0];
                        modeOwnerPkg = param.args[2] instanceof String ? (String) param.args[2] : "";
                        scheduleEvaluateCallState();
                    }
                } catch (Throwable ignored) {}
            }
        });

        XposedBridge.hookAllMethods(audioServiceCls, "onRecordingConfigChange", new XC_MethodHook() {
            @Override
            protected void afterHookedMethod(MethodHookParam param) {
                captureAudioService(param.thisObject);
                try {
                    if (param.args.length >= 1 && param.args[0] instanceof List) {
                        inspectRecordingConfigs((List<?>) param.args[0]);
                    }
                } catch (Throwable ignored) {}
            }
        });

        XposedBridge.hookAllMethods(audioServiceCls, "onPlaybackConfigChange", new XC_MethodHook() {
            @Override
            protected void afterHookedMethod(MethodHookParam param) {
                captureAudioService(param.thisObject);
                try {
                    if (param.args.length >= 1 && param.args[0] instanceof List) {
                        inspectPlaybackConfigs((List<?>) param.args[0]);
                    }
                } catch (Throwable ignored) {}
            }
        });

        hooksInstalled = true;
    }

    private static synchronized void ensureCtrlThread() {
        if (ctrlThread == null) {
            ctrlThread = new HandlerThread("MYUI-CallRec-Ctrl");
            ctrlThread.start();
            ctrlHandler = new Handler(ctrlThread.getLooper());
        }
    }

    private static void captureAudioService(Object service) {
        if (service == null) return;
        if (systemContext == null) {
            try {
                Object ctx = XposedHelpers.getObjectField(service, "mContext");
                if (ctx instanceof Context) systemContext = (Context) ctx;
            } catch (Throwable ignored) {}
        }
        if (systemContext != null && !ipcRegistered) {
            synchronized (WeChatCallRecHook.class) {
                if (!ipcRegistered) {
                    ipcRegistered = true;
                    ctrlHandler.post(new Runnable() {
                        @Override public void run() { registerIpcReceiver(); }
                    });
                }
            }
        }
    }

    private static void registerIpcReceiver() {
        if (systemContext == null) return;
        long ident = Binder.clearCallingIdentity();
        try {
            IntentFilter filter = new IntentFilter(CallRecConfig.ACTION_CMD);
            BroadcastReceiver receiver = new BroadcastReceiver() {
                @Override
                public void onReceive(Context ctx, Intent intent) {
                    if (intent == null) return;
                    final String cmd = intent.getStringExtra(CallRecConfig.EXTRA_CMD);
                    final String cfgJson = intent.getStringExtra(CallRecConfig.EXTRA_CONFIG_JSON);
                    ctrlHandler.post(new Runnable() {
                        @Override public void run() { handleCommand(cmd, cfgJson); }
                    });
                }
            };
            if (Build.VERSION.SDK_INT >= 33) {
                systemContext.registerReceiver(receiver, filter, Context.RECEIVER_EXPORTED);
            } else {
                systemContext.registerReceiver(receiver, filter);
            }
            cleanupStaleTempFiles();
            pullConfigFromApp();
        } catch (Throwable t) {
            Log.e(TAG, "Failed to register IPC receiver", t);
            ipcRegistered = false;
        } finally {
            Binder.restoreCallingIdentity(ident);
        }
    }

    private static void cleanupStaleTempFiles() {
        try {
            File dir = new File(TMP_DIR_PATH);
            if (!dir.exists()) return;
            File[] list = dir.listFiles();
            if (list == null) return;
            long cutoff = System.currentTimeMillis() - 600_000L;
            for (File f : list) {
                if (f.isFile() && f.lastModified() < cutoff) f.delete();
            }
        } catch (Throwable ignored) {}
    }

    private static void inspectRecordingConfigs(List<?> configs) {
        int foundUid = -1;
        String foundPkg = "";
        for (Object obj : configs) {
            if (!(obj instanceof AudioRecordingConfiguration)) continue;
            AudioRecordingConfiguration arc = (AudioRecordingConfiguration) obj;
            try {
                int uid = (Integer) XposedHelpers.callMethod(arc, "getClientUid");
                if (uid == Process.SYSTEM_UID || uid == 0) continue;
                if (arc.getClientAudioSource() != MediaRecorder.AudioSource.VOICE_COMMUNICATION) continue;

                String pkg = null;
                try { pkg = (String) XposedHelpers.callMethod(arc, "getClientPackageName"); } catch (Throwable ignored) {}
                if (pkg == null || pkg.isEmpty()) pkg = resolvePackageForUid(uid);
                if (config.isTargetPackage(pkg, uid)) {
                    foundUid = uid;
                    foundPkg = pkg;
                    break;
                }
            } catch (Throwable ignored) {}
        }

        if (foundUid != activeRecVoipUid || !foundPkg.equals(activeRecVoipPkg)) {
            activeRecVoipUid = foundUid;
            activeRecVoipPkg = foundPkg;
            scheduleEvaluateCallState();
        }
    }

    private static void inspectPlaybackConfigs(List<?> configs) {
        int foundUid = -1;
        String foundPkg = "";
        for (Object obj : configs) {
            if (!(obj instanceof AudioPlaybackConfiguration)) continue;
            AudioPlaybackConfiguration apc = (AudioPlaybackConfiguration) obj;
            try {
                boolean active = (Boolean) XposedHelpers.callMethod(apc, "isActive");
                if (!active) continue;
                AudioAttributes aa = apc.getAudioAttributes();
                if (aa == null || aa.getUsage() != AudioAttributes.USAGE_VOICE_COMMUNICATION) continue;

                int uid = (Integer) XposedHelpers.callMethod(apc, "getClientUid");
                if (uid == Process.SYSTEM_UID || uid == 0) continue;
                String pkg = resolvePackageForUid(uid);
                if (config.isTargetPackage(pkg, uid)) {
                    foundUid = uid;
                    foundPkg = pkg;
                    break;
                }
            } catch (Throwable ignored) {}
        }

        if (foundUid != activePlayVoipUid || !foundPkg.equals(activePlayVoipPkg)) {
            activePlayVoipUid = foundUid;
            activePlayVoipPkg = foundPkg;
            scheduleEvaluateCallState();
        }
    }

    private static void scheduleEvaluateCallState() {
        if (ctrlHandler != null) {
            ctrlHandler.post(new Runnable() {
                @Override public void run() { evaluateCallStateOnCtrl(); }
            });
        }
    }

    private static void evaluateCallStateOnCtrl() {
        boolean recActive = activeRecVoipUid > 0 && !activeRecVoipPkg.isEmpty();
        boolean playAndComm = activePlayVoipUid > 0 && !activePlayVoipPkg.isEmpty()
                && currentAudioMode == AudioManager.MODE_IN_COMMUNICATION;
        boolean callActive = recActive || playAndComm;

        if (callActive) {
            cancelPendingStop();
            if (activeEngine != null) return;

            pullConfigFromApp();
            if (!config.enabled) return;

            int uid = recActive ? activeRecVoipUid : activePlayVoipUid;
            String pkg = recActive ? activeRecVoipPkg : activePlayVoipPkg;
            if (!config.isTargetPackage(pkg, uid)) return;

            String label = buildCallLabel(pkg, uid);
            startSessionOnCtrl(pkg, uid, label, false);
        } else {
            if (activeEngine != null && !activeIsManual) {
                if (pendingStopRunnable == null) {
                    int delayMs = config.hangupDebounceMs;
                    pendingStopRunnable = new Runnable() {
                        @Override
                        public void run() {
                            pendingStopRunnable = null;
                            boolean stillRec = activeRecVoipUid > 0;
                            boolean stillPlay = activePlayVoipUid > 0 && currentAudioMode == AudioManager.MODE_IN_COMMUNICATION;
                            if (!stillRec && !stillPlay && activeEngine != null && !activeIsManual) {
                                stopSessionOnCtrl("call_ended");
                            }
                        }
                    };
                    ctrlHandler.postDelayed(pendingStopRunnable, delayMs);
                }
            }
        }
    }

    private static void cancelPendingStop() {
        if (pendingStopRunnable != null) {
            ctrlHandler.removeCallbacks(pendingStopRunnable);
            pendingStopRunnable = null;
        }
    }

    private static void handleCommand(String cmd, String cfgJson) {
        if (cmd == null) return;
        if (cfgJson != null && !cfgJson.isEmpty()) {
            config = CallRecConfig.fromJson(cfgJson);
            config.saveSystemFile();
        }
        switch (cmd) {
            case CallRecConfig.CMD_PING:
                sendStatusReply();
                break;
            case CallRecConfig.CMD_RELOAD_CONFIG:
                if (cfgJson == null || cfgJson.isEmpty()) pullConfigFromApp();
                sendStatusReply();
                break;
            case CallRecConfig.CMD_MANUAL_START:
                pullConfigFromApp();
                if (activeEngine == null) {
                    int uid = activeRecVoipUid > 0 ? activeRecVoipUid : activePlayVoipUid;
                    String pkg = uid > 0 ? (activeRecVoipUid > 0 ? activeRecVoipPkg : activePlayVoipPkg) : "manual";
                    String label = uid > 0 ? buildCallLabel(pkg, uid) : "手动录音";
                    startSessionOnCtrl(pkg, uid, label, true);
                }
                sendStatusReply();
                break;
            case CallRecConfig.CMD_MANUAL_STOP:
                cancelPendingStop();
                if (pendingSelfTestStopRunnable != null) {
                    ctrlHandler.removeCallbacks(pendingSelfTestStopRunnable);
                    pendingSelfTestStopRunnable = null;
                }
                if (activeEngine != null) stopSessionOnCtrl("manual_stop");
                sendStatusReply();
                break;
            case CallRecConfig.CMD_SELF_TEST:
                pullConfigFromApp();
                if (activeEngine == null) {
                    if (startSessionOnCtrl("selftest", -1, "系统音频自检", true)) {
                        pendingSelfTestStopRunnable = new Runnable() {
                            @Override
                            public void run() {
                                pendingSelfTestStopRunnable = null;
                                if (activeEngine != null) {
                                    stopSessionOnCtrl("self_test_done");
                                    sendStatusReply();
                                }
                            }
                        };
                        ctrlHandler.postDelayed(pendingSelfTestStopRunnable, 5000);
                    }
                }
                sendStatusReply();
                break;
            default:
                sendStatusReply();
                break;
        }
    }

    private static boolean startSessionOnCtrl(String pkg, int uid, String label, boolean isManual) {
        if (systemContext == null) {
            lastError = "systemContext unavailable";
            return false;
        }
        long ident = Binder.clearCallingIdentity();
        try {
            String ext = CallRecConfig.FMT_WAV.equals(config.format) ? "wav" : "m4a";
            String ts = new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(new Date());
            String safeLabel = CallRecConfig.sanitizeFilenamePart(label);
            if (safeLabel.isEmpty()) safeLabel = "微信通话";
            String sessionId = ts + "_" + (System.currentTimeMillis() % 1000);
            String fileName = ts + "_" + safeLabel + "." + ext;

            File tmpDir = new File(TMP_DIR_PATH);
            if (!tmpDir.exists()) tmpDir.mkdirs();
            File tmpFile = new File(tmpDir, sessionId + "." + ext);
            if (tmpFile.exists()) tmpFile.delete();

            CallAudioEngine engine = new CallAudioEngine(systemContext, ctrlThread.getLooper(), config, uid);
            if (!engine.start(tmpFile)) {
                lastError = "音频采集启动失败: rx=" + engine.snapshotStats().rxStatus
                        + " tx=" + engine.snapshotStats().txStatus;
                try { tmpFile.delete(); } catch (Throwable ignored) {}
                return false;
            }

            activeEngine = engine;
            activeTmpFile = tmpFile;
            activeSessionId = sessionId;
            activeFileName = fileName;
            activeCallLabel = label;
            activeCallPkg = pkg;
            activeCallUid = uid;
            activeIsManual = isManual;
            lastError = "";

            notifyAppStarted(sessionId, fileName, label, pkg, uid);
            sendStatusReply();
            return true;
        } catch (Throwable t) {
            lastError = "启动录音异常: " + t.getClass().getSimpleName() + ": " + t.getMessage();
            Log.e(TAG, lastError, t);
            return false;
        } finally {
            Binder.restoreCallingIdentity(ident);
        }
    }

    private static void stopSessionOnCtrl(String reason) {
        CallAudioEngine engine = activeEngine;
        File tmpFile = activeTmpFile;
        String sessionId = activeSessionId;
        String fileName = activeFileName;
        String label = activeCallLabel;
        String pkg = activeCallPkg;
        int uid = activeCallUid;
        boolean wasManual = activeIsManual;

        activeEngine = null;
        activeTmpFile = null;
        activeSessionId = null;
        activeFileName = null;
        activeCallLabel = null;
        activeCallPkg = null;
        activeCallUid = -1;
        activeIsManual = false;

        if (engine == null) return;

        CallAudioEngine.SessionStats st = engine.stop();
        long durSec = st.durationMs / 1000L;

        if (CallRecConfig.FMT_WAV.equals(st.actualFormat) && fileName != null && fileName.endsWith(".m4a")) {
            fileName = fileName.substring(0, fileName.length() - 4) + ".wav";
        }

        lastSummary = String.format(Locale.US,
                "%s (%ds) | 对方:%s(%.0fdB) | 己方:%s(%.0fdB%s) | %s",
                label != null ? label : "通话",
                durSec,
                st.rxActive ? (st.rxNonZeroSamples > 0 ? "有声" : "静音") : "未启用",
                st.rxPeakDb,
                st.txActive ? (st.txNonZeroSamples > 0 ? "有声" : "静音") : "未启用",
                st.txPeakDb,
                st.txSilenced ? ",被系统静音" : "",
                st.encoderStatus);

        boolean tooShort = (!wasManual && config.minDurationSec > 0 && st.durationMs < config.minDurationSec * 1000L);
        if (tooShort || tmpFile == null || !tmpFile.exists() || tmpFile.length() <= 44) {
            if (tmpFile != null && tmpFile.exists()) tmpFile.delete();
            notifyAppCancelled(sessionId, fileName);
        } else {
            boolean transferred = transferTempFileToApp(tmpFile, fileName);
            try { tmpFile.delete(); } catch (Throwable ignored) {}
            if (transferred) {
                totalRecordedCount++;
                notifyAppFinished(sessionId, fileName, label, pkg, uid, st, reason);
            } else {
                lastError = "录音写入应用存储失败（请确认已打开过一次 myui系统增强）";
                notifyAppCancelled(sessionId, fileName);
            }
        }
        sendStatusReply();
    }

    private static boolean transferTempFileToApp(File src, String destFileName) {
        if (systemContext == null || src == null || !src.exists()) return false;
        long ident = Binder.clearCallingIdentity();
        Uri providerUri = Uri.parse("content://" + CallRecConfig.PROVIDER_AUTHORITY);
        try (FileInputStream fis = new FileInputStream(src)) {
            byte[] buf = new byte[256 * 1024];
            boolean first = true;
            int n;
            while ((n = fis.read(buf)) > 0) {
                byte[] slice;
                if (n == buf.length) {
                    slice = buf;
                } else {
                    slice = new byte[n];
                    System.arraycopy(buf, 0, slice, 0, n);
                }
                Bundle args = new Bundle();
                args.putString("name", destFileName);
                args.putBoolean("reset", first);
                args.putByteArray("data", slice);
                Bundle res = systemContext.getContentResolver().call(providerUri, "writeChunk", null, args);
                if (res == null || !res.getBoolean("ok", false)) return false;
                first = false;
            }
            return !first;
        } catch (Throwable t) {
            Log.e(TAG, "transferTempFileToApp failed", t);
            return false;
        } finally {
            Binder.restoreCallingIdentity(ident);
        }
    }

    private static void pullConfigFromApp() {
        if (systemContext == null) return;
        long ident = Binder.clearCallingIdentity();
        try {
            Uri uri = Uri.parse("content://" + CallRecConfig.PROVIDER_AUTHORITY);
            Bundle res = systemContext.getContentResolver().call(uri, "getConfig", null, null);
            if (res != null) {
                String json = res.getString("config_json");
                if (json != null && !json.isEmpty()) {
                    config = CallRecConfig.fromJson(json);
                    config.saveSystemFile();
                }
            }
        } catch (Throwable ignored) {} finally {
            Binder.restoreCallingIdentity(ident);
        }
    }

    private static void notifyAppStarted(String id, String fileName, String label, String pkg, int uid) {
        if (systemContext == null) return;
        long ident = Binder.clearCallingIdentity();
        try {
            Bundle args = new Bundle();
            args.putString("id", id);
            args.putString("name", fileName);
            args.putString("label", label);
            args.putString("pkg", pkg);
            args.putInt("uid", uid);
            systemContext.getContentResolver().call(
                    Uri.parse("content://" + CallRecConfig.PROVIDER_AUTHORITY), "onCallStarted", null, args);
        } catch (Throwable ignored) {} finally {
            Binder.restoreCallingIdentity(ident);
        }
    }

    private static void notifyAppFinished(String id, String fileName, String label, String pkg, int uid,
                                          CallAudioEngine.SessionStats st, String reason) {
        if (systemContext == null) return;
        long ident = Binder.clearCallingIdentity();
        try {
            Bundle args = new Bundle();
            args.putString("id", id);
            args.putString("name", fileName);
            args.putString("label", label);
            args.putString("pkg", pkg);
            args.putInt("uid", uid);
            args.putLong("startWallMs", st.startWallMs);
            args.putLong("durationMs", st.durationMs);
            args.putString("format", st.actualFormat);
            args.putString("channelMode", st.channelMode);
            args.putBoolean("rxHasAudio", st.rxNonZeroSamples > 800);
            args.putBoolean("txHasAudio", st.txNonZeroSamples > 800);
            args.putBoolean("txSilenced", st.txSilenced);
            args.putFloat("rxPeakDb", st.rxPeakDb);
            args.putFloat("txPeakDb", st.txPeakDb);
            args.putString("rxStatus", st.rxStatus);
            args.putString("txStatus", st.txStatus);
            args.putString("encoderStatus", st.encoderStatus);
            args.putString("reason", reason);
            systemContext.getContentResolver().call(
                    Uri.parse("content://" + CallRecConfig.PROVIDER_AUTHORITY), "onCallFinished", null, args);
        } catch (Throwable ignored) {} finally {
            Binder.restoreCallingIdentity(ident);
        }
    }

    private static void notifyAppCancelled(String id, String fileName) {
        if (systemContext == null) return;
        long ident = Binder.clearCallingIdentity();
        try {
            Bundle args = new Bundle();
            args.putString("id", id);
            args.putString("name", fileName);
            systemContext.getContentResolver().call(
                    Uri.parse("content://" + CallRecConfig.PROVIDER_AUTHORITY), "onCallCancelled", null, args);
        } catch (Throwable ignored) {} finally {
            Binder.restoreCallingIdentity(ident);
        }
    }

    private static void sendStatusReply() {
        if (systemContext == null) return;
        long ident = Binder.clearCallingIdentity();
        try {
            JSONObject j = new JSONObject();
            j.put("hookActive", hooksInstalled);
            j.put("recording", activeEngine != null);
            j.put("activeLabel", activeCallLabel != null ? activeCallLabel : "");
            j.put("activePkg", activeCallPkg != null ? activeCallPkg : "");
            j.put("activeManual", activeIsManual);
            j.put("audioMode", currentAudioMode);
            j.put("modeOwnerPkg", modeOwnerPkg);
            j.put("totalRecordedCount", totalRecordedCount);
            j.put("lastSummary", lastSummary);
            j.put("lastError", lastError);
            if (activeEngine != null) {
                CallAudioEngine.SessionStats st = activeEngine.snapshotStats();
                j.put("liveDurationMs", st.durationMs);
                j.put("liveRxStatus", st.rxStatus);
                j.put("liveTxStatus", st.txStatus);
                j.put("liveRxPeakDb", (double) st.rxPeakDb);
                j.put("liveTxPeakDb", (double) st.txPeakDb);
                j.put("liveRxHasAudio", st.rxNonZeroSamples > 400);
                j.put("liveTxHasAudio", st.txNonZeroSamples > 400);
                j.put("liveTxSilenced", st.txSilenced);
            }

            Bundle args = new Bundle();
            args.putString(CallRecConfig.EXTRA_STATUS_JSON, j.toString());
            systemContext.getContentResolver().call(
                    Uri.parse("content://" + CallRecConfig.PROVIDER_AUTHORITY), "onStatusReply", null, args);
        } catch (Throwable ignored) {} finally {
            Binder.restoreCallingIdentity(ident);
        }
    }

    private static String buildCallLabel(String pkg, int uid) {
        String base = CallRecConfig.getAppDisplayName(pkg, uid);
        if (!"com.tencent.mm".equals(pkg)) return base;

        long ident = Binder.clearCallingIdentity();
        try {
            Class<?> smCls = Class.forName("android.os.ServiceManager");
            IBinder binder = (IBinder) smCls.getMethod("getService", String.class).invoke(null, "notification");
            if (binder == null) return base;
            Class<?> stubCls = Class.forName("android.app.INotificationManager$Stub");
            Object inm = stubCls.getMethod("asInterface", IBinder.class).invoke(null, binder);
            if (inm == null) return base;

            StatusBarNotification[] sbns = null;
            try {
                sbns = (StatusBarNotification[]) inm.getClass()
                        .getMethod("getActiveNotifications", String.class).invoke(inm, "android");
            } catch (Throwable ignored) {
                try {
                    sbns = (StatusBarNotification[]) inm.getClass()
                            .getMethod("getActiveNotificationsWithAttribution", String.class, String.class)
                            .invoke(inm, "android", null);
                } catch (Throwable ignored2) {}
            }
            if (sbns == null) return base;

            int targetUserId = uid / 100000;
            for (StatusBarNotification sbn : sbns) {
                if (sbn == null || !"com.tencent.mm".equals(sbn.getPackageName())) continue;
                int sbnUserId = sbn.getUser() != null ? sbn.getUser().hashCode() : 0;
                if (targetUserId != 0 && sbnUserId == 0) continue;
                Notification n = sbn.getNotification();
                if (n == null || n.extras == null) continue;
                CharSequence titleCs = n.extras.getCharSequence(Notification.EXTRA_TITLE);
                CharSequence textCs = n.extras.getCharSequence(Notification.EXTRA_TEXT);
                String title = titleCs != null ? titleCs.toString().trim() : "";
                String text = textCs != null ? textCs.toString().trim() : "";
                String combined = title + " " + text;
                if (combined.contains("视频通话")) {
                    return extractPeerPrefix(title) + (targetUserId == 0 ? "微信视频通话" : "微信分身视频");
                }
                if (combined.contains("语音通话") || combined.contains("通话中") || combined.contains("多人通话")) {
                    return extractPeerPrefix(title) + (targetUserId == 0 ? "微信语音通话" : "微信分身语音");
                }
            }
        } catch (Throwable ignored) {} finally {
            Binder.restoreCallingIdentity(ident);
        }
        return base;
    }

    private static String extractPeerPrefix(String title) {
        if (title != null && !title.isEmpty()
                && !"微信".equals(title) && !"WeChat".equals(title)
                && !title.contains("通话中") && !title.contains("正在语音") && !title.contains("正在视频")) {
            String safe = CallRecConfig.sanitizeFilenamePart(title);
            if (!safe.isEmpty()) return safe + "_";
        }
        return "";
    }

    private static String resolvePackageForUid(int uid) {
        if (systemContext == null || uid <= 0) return "";
        long ident = Binder.clearCallingIdentity();
        try {
            PackageManager pm = systemContext.getPackageManager();
            if (pm == null) return "";
            String[] pkgs = pm.getPackagesForUid(uid);
            if (pkgs != null && pkgs.length > 0) {
                for (String p : pkgs) {
                    if ("com.tencent.mm".equals(p)) return p;
                }
                return pkgs[0];
            }
        } catch (Throwable ignored) {} finally {
            Binder.restoreCallingIdentity(ident);
        }
        return "";
    }
}
