package com.mario.myuienhance.callrec;

import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.net.Uri;
import android.os.Environment;
import android.provider.MediaStore;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

public final class RecordingStore {

    private static final String TAG = CallRecConfig.TAG;
    private static final String INDEX_FILE = "recordings_index.json";

    public static final class RecordItem {
        public String id;
        public String fileName;
        public String label;
        public String pkg;
        public int uid;
        public long startWallMs;
        public long durationMs;
        public long fileSize;
        public String format;
        public String channelMode;
        public boolean rxHasAudio;
        public boolean txHasAudio;
        public boolean txSilenced;
        public float rxPeakDb;
        public float txPeakDb;
        public String rxStatus;
        public String txStatus;
        public String encoderStatus;
        public boolean exported;

        public JSONObject toJson() {
            JSONObject j = new JSONObject();
            try {
                j.put("id", id);
                j.put("fileName", fileName);
                j.put("label", label);
                j.put("pkg", pkg);
                j.put("uid", uid);
                j.put("startWallMs", startWallMs);
                j.put("durationMs", durationMs);
                j.put("fileSize", fileSize);
                j.put("format", format);
                j.put("channelMode", channelMode);
                j.put("rxHasAudio", rxHasAudio);
                j.put("txHasAudio", txHasAudio);
                j.put("txSilenced", txSilenced);
                j.put("rxPeakDb", (double) rxPeakDb);
                j.put("txPeakDb", (double) txPeakDb);
                j.put("rxStatus", rxStatus);
                j.put("txStatus", txStatus);
                j.put("encoderStatus", encoderStatus);
                j.put("exported", exported);
            } catch (Throwable ignored) {}
            return j;
        }

        public static RecordItem fromJson(JSONObject j) {
            RecordItem r = new RecordItem();
            r.id = j.optString("id", "");
            r.fileName = j.optString("fileName", "");
            r.label = j.optString("label", "微信通话");
            r.pkg = j.optString("pkg", "com.tencent.mm");
            r.uid = j.optInt("uid", 0);
            r.startWallMs = j.optLong("startWallMs", 0L);
            r.durationMs = j.optLong("durationMs", 0L);
            r.fileSize = j.optLong("fileSize", 0L);
            r.format = j.optString("format", CallRecConfig.FMT_M4A);
            r.channelMode = j.optString("channelMode", CallRecConfig.CH_MONO);
            r.rxHasAudio = j.optBoolean("rxHasAudio", false);
            r.txHasAudio = j.optBoolean("txHasAudio", false);
            r.txSilenced = j.optBoolean("txSilenced", false);
            r.rxPeakDb = (float) j.optDouble("rxPeakDb", -96.0);
            r.txPeakDb = (float) j.optDouble("txPeakDb", -96.0);
            r.rxStatus = j.optString("rxStatus", "");
            r.txStatus = j.optString("txStatus", "");
            r.encoderStatus = j.optString("encoderStatus", "");
            r.exported = j.optBoolean("exported", false);
            return r;
        }
    }

    public static File getRecordingsDir(Context ctx) {
        File ext = ctx.getExternalFilesDir("WeChatCallRecordings");
        if (ext == null) ext = new File(ctx.getFilesDir(), "WeChatCallRecordings");
        if (!ext.exists()) ext.mkdirs();
        return ext;
    }

    public static File getFile(Context ctx, String fileName) {
        if (fileName == null) return null;
        return new File(getRecordingsDir(ctx), new File(fileName).getName());
    }

    public static synchronized List<RecordItem> listAll(Context ctx) {
        List<RecordItem> result = new ArrayList<>();
        File dir = getRecordingsDir(ctx);
        File idxFile = new File(dir, INDEX_FILE);

        if (idxFile.exists()) {
            try {
                JSONArray arr = new JSONArray(readText(idxFile));
                for (int i = 0; i < arr.length(); i++) {
                    RecordItem item = RecordItem.fromJson(arr.getJSONObject(i));
                    File f = getFile(ctx, item.fileName);
                    if (f != null && f.exists() && f.length() > 0) {
                        item.fileSize = f.length();
                        result.add(item);
                    }
                }
            } catch (Throwable ignored) {}
        }

        File[] files = dir.listFiles();
        if (files != null) {
            for (File f : files) {
                if (!f.isFile() || f.length() <= 0) continue;
                String name = f.getName();
                if (!name.endsWith(".m4a") && !name.endsWith(".wav")) continue;
                boolean known = false;
                for (RecordItem r : result) {
                    if (name.equals(r.fileName)) { known = true; break; }
                }
                if (!known) {
                    RecordItem r = new RecordItem();
                    r.id = name;
                    r.fileName = name;
                    r.label = name.replaceFirst("\\.(m4a|wav)$", "");
                    r.startWallMs = f.lastModified();
                    r.fileSize = f.length();
                    r.format = name.endsWith(".wav") ? CallRecConfig.FMT_WAV : CallRecConfig.FMT_M4A;
                    r.channelMode = CallRecConfig.CH_MONO;
                    result.add(r);
                }
            }
        }

        Collections.sort(result, new Comparator<RecordItem>() {
            @Override
            public int compare(RecordItem a, RecordItem b) {
                return Long.compare(b.startWallMs, a.startWallMs);
            }
        });
        return result;
    }

    public static synchronized void addOrUpdate(Context ctx, RecordItem item) {
        List<RecordItem> list = listAll(ctx);
        boolean replaced = false;
        for (int i = 0; i < list.size(); i++) {
            if (item.fileName.equals(list.get(i).fileName) || (item.id != null && item.id.equals(list.get(i).id))) {
                list.set(i, item);
                replaced = true;
                break;
            }
        }
        if (!replaced) list.add(0, item);
        saveIndex(ctx, list);
    }

    public static synchronized boolean rename(Context ctx, String oldFileName, String newLabel) {
        String cleanLabel = CallRecConfig.sanitizeFilenamePart(newLabel);
        if (cleanLabel.isEmpty()) return false;
        List<RecordItem> list = listAll(ctx);
        for (RecordItem r : list) {
            if (oldFileName.equals(r.fileName)) {
                r.label = newLabel.trim();
                saveIndex(ctx, list);
                return true;
            }
        }
        return false;
    }

    public static synchronized boolean delete(Context ctx, String fileName) {
        File f = getFile(ctx, fileName);
        if (f != null && f.exists()) f.delete();
        List<RecordItem> list = listAll(ctx);
        for (int i = list.size() - 1; i >= 0; i--) {
            if (fileName.equals(list.get(i).fileName)) list.remove(i);
        }
        saveIndex(ctx, list);
        return true;
    }

    public static boolean exportToPublicMediaStore(Context ctx, File srcFile, String displayName, String format) {
        if (srcFile == null || !srcFile.exists() || srcFile.length() <= 0) return false;
        try {
            ContentResolver cr = ctx.getContentResolver();
            ContentValues cv = new ContentValues();
            cv.put(MediaStore.MediaColumns.DISPLAY_NAME, displayName);
            cv.put(MediaStore.MediaColumns.MIME_TYPE,
                    CallRecConfig.FMT_WAV.equals(format) ? "audio/wav" : "audio/mp4");
            cv.put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_RECORDINGS + "/WeChatCalls");
            cv.put(MediaStore.MediaColumns.IS_PENDING, 1);

            Uri uri = cr.insert(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, cv);
            if (uri == null) return false;

            try (InputStream in = new BufferedInputStream(new FileInputStream(srcFile));
                 OutputStream out = new BufferedOutputStream(cr.openOutputStream(uri))) {
                byte[] buf = new byte[16384];
                int n;
                while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                out.flush();
            }

            ContentValues done = new ContentValues();
            done.put(MediaStore.MediaColumns.IS_PENDING, 0);
            cr.update(uri, done, null, null);
            return true;
        } catch (Throwable t) {
            Log.w(TAG, "MediaStore export failed: " + t.getMessage());
            return false;
        }
    }

    private static void saveIndex(Context ctx, List<RecordItem> list) {
        try {
            JSONArray arr = new JSONArray();
            for (RecordItem r : list) arr.put(r.toJson());
            File idxFile = new File(getRecordingsDir(ctx), INDEX_FILE);
            try (FileOutputStream fos = new FileOutputStream(idxFile)) {
                fos.write(arr.toString(2).getBytes(StandardCharsets.UTF_8));
            }
        } catch (Throwable ignored) {}
    }

    private static String readText(File f) throws Exception {
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        try (FileInputStream fis = new FileInputStream(f)) {
            byte[] buf = new byte[4096];
            int n;
            while ((n = fis.read(buf)) > 0) baos.write(buf, 0, n);
        }
        return new String(baos.toByteArray(), StandardCharsets.UTF_8);
    }
}
