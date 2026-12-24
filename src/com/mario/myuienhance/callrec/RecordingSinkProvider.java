package com.mario.myuienhance.callrec;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.database.Cursor;
import android.net.Uri;
import android.os.Binder;
import android.os.Bundle;
import android.os.Process;
import android.util.Log;

import com.mario.myuienhance.MainActivity;

import java.io.File;
import java.io.FileOutputStream;
import java.util.Locale;

public final class RecordingSinkProvider extends ContentProvider {

    private static final String TAG = CallRecConfig.TAG;
    private static final String CHANNEL_ID = "myui_wechat_callrec_status";
    private static final int NOTIF_ID_LIVE = 5101;
    private static final int NOTIF_ID_DONE = 5102;

    @Override public boolean onCreate() { return true; }

    private void enforceCaller() {
        int uid = Binder.getCallingUid();
        if (uid != Process.SYSTEM_UID && uid != 0 && uid != Process.myUid()) {
            throw new SecurityException("Unauthorized caller UID: " + uid);
        }
    }

    @Override
    public Bundle call(String method, String arg, Bundle extras) {
        enforceCaller();
        Context ctx = getContext();
        if (ctx == null) return null;

        if ("getConfig".equals(method)) {
            Bundle out = new Bundle();
            out.putString("config_json", CallRecConfig.fromPrefs(ctx).toJson());
            return out;
        }

        if ("onStatusReply".equals(method) && extras != null) {
            String statusJson = extras.getString(CallRecConfig.EXTRA_STATUS_JSON, "");
            Intent reply = new Intent(CallRecConfig.ACTION_STATUS_REPLY);
            reply.setPackage(CallRecConfig.PKG);
            reply.putExtra(CallRecConfig.EXTRA_STATUS_JSON, statusJson);
            ctx.sendBroadcast(reply);
            return new Bundle();
        }

        if ("writeChunk".equals(method) && extras != null) {
            Bundle out = new Bundle();
            String name = extras.getString("name");
            boolean reset = extras.getBoolean("reset", false);
            byte[] data = extras.getByteArray("data");
            if (name == null || name.trim().isEmpty() || data == null) {
                out.putBoolean("ok", false);
                return out;
            }
            File f = RecordingStore.getFile(ctx, name);
            if (f == null) {
                out.putBoolean("ok", false);
                return out;
            }
            try {
                File parent = f.getParentFile();
                if (parent != null && !parent.exists()) parent.mkdirs();
                try (FileOutputStream fos = new FileOutputStream(f, !reset)) {
                    fos.write(data);
                }
                out.putBoolean("ok", true);
            } catch (Throwable t) {
                Log.e(TAG, "writeChunk failed for " + name, t);
                out.putBoolean("ok", false);
            }
            return out;
        }

        if ("onCallStarted".equals(method) && extras != null) {
            CallRecConfig cfg = CallRecConfig.fromPrefs(ctx);
            if (cfg.showNotification) {
                String label = extras.getString("label", "微信通话");
                postNotification(ctx, NOTIF_ID_LIVE, true,
                        "正在录音 · " + label,
                        "myui系统增强双向录音通道运行中，挂断后自动保存");
            }
            return new Bundle();
        }

        if ("onCallCancelled".equals(method) && extras != null) {
            String name = extras.getString("name");
            if (name != null) {
                File f = RecordingStore.getFile(ctx, name);
                if (f != null && f.exists()) f.delete();
            }
            cancelNotification(ctx, NOTIF_ID_LIVE);
            return new Bundle();
        }

        if ("onCallFinished".equals(method) && extras != null) {
            cancelNotification(ctx, NOTIF_ID_LIVE);
            CallRecConfig cfg = CallRecConfig.fromPrefs(ctx);

            String fileName = extras.getString("name", "");
            File file = RecordingStore.getFile(ctx, fileName);
            if (file == null || !file.exists() || file.length() <= 44) {
                if (file != null && file.exists()) file.delete();
                return new Bundle();
            }

            RecordingStore.RecordItem item = new RecordingStore.RecordItem();
            item.id = extras.getString("id", fileName);
            item.fileName = fileName;
            item.label = extras.getString("label", "微信通话");
            item.pkg = extras.getString("pkg", "com.tencent.mm");
            item.uid = extras.getInt("uid", 0);
            item.startWallMs = extras.getLong("startWallMs", System.currentTimeMillis());
            item.durationMs = extras.getLong("durationMs", 0L);
            item.fileSize = file.length();
            item.format = extras.getString("format", CallRecConfig.FMT_M4A);
            item.channelMode = extras.getString("channelMode", CallRecConfig.CH_MONO);
            item.rxHasAudio = extras.getBoolean("rxHasAudio", false);
            item.txHasAudio = extras.getBoolean("txHasAudio", false);
            item.txSilenced = extras.getBoolean("txSilenced", false);
            item.rxPeakDb = extras.getFloat("rxPeakDb", -96.0f);
            item.txPeakDb = extras.getFloat("txPeakDb", -96.0f);
            item.rxStatus = extras.getString("rxStatus", "");
            item.txStatus = extras.getString("txStatus", "");
            item.encoderStatus = extras.getString("encoderStatus", "");

            if (cfg.exportToMediaStore) {
                item.exported = RecordingStore.exportToPublicMediaStore(ctx, file, fileName, item.format);
            }

            RecordingStore.addOrUpdate(ctx, item);

            Intent upd = new Intent(CallRecConfig.ACTION_RECORDINGS_UPDATED);
            upd.setPackage(CallRecConfig.PKG);
            ctx.sendBroadcast(upd);

            if (cfg.showNotification) {
                String durText = formatDur(item.durationMs);
                String chSummary = (item.rxHasAudio && item.txHasAudio) ? "双向有声"
                        : (item.rxHasAudio ? "仅对方有声" : (item.txHasAudio ? "仅己方有声" : "低音量"));
                postNotification(ctx, NOTIF_ID_DONE, false,
                        "通话录音已保存 · " + item.label,
                        durText + " · " + chSummary + (item.exported ? " · 已导出至 Recordings/WeChatCalls" : ""));
            }
            return new Bundle();
        }

        return null;
    }

    private static void ensureChannel(Context ctx) {
        try {
            NotificationManager nm = (NotificationManager) ctx.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm == null) return;
            NotificationChannel ch = new NotificationChannel(
                    CHANNEL_ID, "微信通话录音提醒", NotificationManager.IMPORTANCE_LOW);
            ch.setDescription("显示通话录音状态与保存完成通知");
            nm.createNotificationChannel(ch);
        } catch (Throwable ignored) {}
    }

    private static void postNotification(Context ctx, int id, boolean ongoing, String title, String text) {
        try {
            ensureChannel(ctx);
            NotificationManager nm = (NotificationManager) ctx.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm == null) return;
            Intent openIntent = new Intent(ctx, MainActivity.class);
            openIntent.putExtra("open_tab", 7);
            openIntent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
            PendingIntent pi = PendingIntent.getActivity(ctx, id, openIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

            Notification n = new Notification.Builder(ctx, CHANNEL_ID)
                    .setSmallIcon(android.R.drawable.ic_btn_speak_now)
                    .setContentTitle(title)
                    .setContentText(text)
                    .setOngoing(ongoing)
                    .setAutoCancel(!ongoing)
                    .setContentIntent(pi)
                    .build();
            nm.notify(id, n);
        } catch (Throwable ignored) {}
    }

    private static void cancelNotification(Context ctx, int id) {
        try {
            NotificationManager nm = (NotificationManager) ctx.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm != null) nm.cancel(id);
        } catch (Throwable ignored) {}
    }

    private static String formatDur(long ms) {
        long sec = Math.max(0, ms / 1000L);
        return String.format(Locale.US, "%02d:%02d", sec / 60, sec % 60);
    }

    @Override public Cursor query(Uri u, String[] p, String s, String[] sa, String so) { return null; }
    @Override public String getType(Uri u) { return null; }
    @Override public Uri insert(Uri u, ContentValues v) { return null; }
    @Override public int delete(Uri u, String s, String[] sa) { return 0; }
    @Override public int update(Uri u, ContentValues v, String s, String[] sa) { return 0; }
}
