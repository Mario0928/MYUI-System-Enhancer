package com.mario.myuienhance.notes;

import android.text.TextUtils;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Enumeration;
import java.util.Iterator;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;

/**
 * Pure Java reader/writer for Moto Notes Checklist archives (MotoChecklistNote_*.mntc).
 * Works inside com.motorola.stylus (zero Root) or as a standalone file codec.
 */
public final class MntcCodec {

    public static final class TodoEntry {
        public String fileName;
        public String noteTitle;
        public long modifyTime;
        public long todoId;
        public long parentId;
        public String content;
        public boolean checked;
        public long reminderTime;
    }

    private MntcCodec() {}

    public static String scanToSnapshotJson(File notesDir) {
        JSONObject root = new JSONObject();
        JSONArray itemsArr = new JSONArray();
        int checklistCount = 0;
        int pendingCount = 0;
        int totalCount = 0;

        try {
            List<File> files = new ArrayList<>();
            if (notesDir != null && notesDir.isDirectory()) {
                File[] list = notesDir.listFiles();
                if (list != null) {
                    for (File f : list) {
                        if (f.isFile() && f.getName().endsWith(".mntc")) {
                            files.add(f);
                        }
                    }
                }
            }

            List<NoteBucket> buckets = new ArrayList<>();
            for (File f : files) {
                NoteBucket b = readChecklistFile(f);
                if (b != null) {
                    buckets.add(b);
                }
            }

            Collections.sort(buckets, new Comparator<NoteBucket>() {
                @Override
                public int compare(NoteBucket a, NoteBucket b) {
                    return Long.compare(b.modifyTime, a.modifyTime);
                }
            });

            checklistCount = buckets.size();
            List<TodoEntry> unchecked = new ArrayList<>();
            List<TodoEntry> checked = new ArrayList<>();

            for (NoteBucket b : buckets) {
                for (TodoEntry t : b.todos) {
                    if (TextUtils.isEmpty(t.content)) continue;
                    totalCount++;
                    if (t.checked) {
                        checked.add(t);
                    } else {
                        pendingCount++;
                        unchecked.add(t);
                    }
                }
            }

            for (TodoEntry t : unchecked) itemsArr.put(toJson(t));
            for (TodoEntry t : checked) itemsArr.put(toJson(t));

            root.put("version", 1);
            root.put("updatedAt", System.currentTimeMillis());
            root.put("checklistCount", checklistCount);
            root.put("pendingCount", pendingCount);
            root.put("totalCount", totalCount);
            root.put("items", itemsArr);
        } catch (Throwable ignored) {}

        return root.toString();
    }

    private static JSONObject toJson(TodoEntry t) {
        JSONObject o = new JSONObject();
        try {
            o.put("fileName", t.fileName == null ? "" : t.fileName);
            o.put("noteTitle", t.noteTitle == null ? "" : t.noteTitle);
            o.put("modifyTime", t.modifyTime);
            o.put("todoId", t.todoId);
            o.put("parentId", t.parentId);
            o.put("content", t.content == null ? "" : t.content);
            o.put("checked", t.checked);
            o.put("reminderTime", t.reminderTime);
        } catch (Throwable ignored) {}
        return o;
    }

    public static List<TodoEntry> parseSnapshotItems(String jsonStr) {
        List<TodoEntry> list = new ArrayList<>();
        if (TextUtils.isEmpty(jsonStr)) return list;
        try {
            JSONObject root = new JSONObject(jsonStr);
            JSONArray arr = root.optJSONArray("items");
            if (arr == null) return list;
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o == null) continue;
                TodoEntry t = new TodoEntry();
                t.fileName = o.optString("fileName", "");
                t.noteTitle = o.optString("noteTitle", "");
                t.modifyTime = o.optLong("modifyTime", 0L);
                t.todoId = o.optLong("todoId", 0L);
                t.parentId = o.optLong("parentId", -1L);
                t.content = o.optString("content", "");
                t.checked = o.optBoolean("checked", false);
                t.reminderTime = o.optLong("reminderTime", 0L);
                list.add(t);
            }
        } catch (Throwable ignored) {}
        return list;
    }

    private static final class NoteBucket {
        String fileName;
        String title;
        long modifyTime;
        final List<TodoEntry> todos = new ArrayList<>();
    }

    private static NoteBucket readChecklistFile(File file) {
        ZipFile zf = null;
        try {
            zf = new ZipFile(file);
            NoteBucket bucket = new NoteBucket();
            bucket.fileName = file.getName();
            bucket.modifyTime = file.lastModified();
            bucket.title = "";

            ZipEntry headerEntry = zf.getEntry("header.data");
            if (headerEntry != null) {
                String hdrText = readStreamUtf8(zf.getInputStream(headerEntry));
                if (!TextUtils.isEmpty(hdrText)) {
                    JSONObject hdr = new JSONObject(hdrText);
                    bucket.title = hdr.optString("title", "").trim();
                    long mt = hdr.optLong("mod_time", 0L);
                    if (mt == 0L) mt = hdr.optLong("modifyTime", 0L);
                    if (mt == 0L) mt = hdr.optLong("mtime", 0L);
                    if (mt == 0L) mt = hdr.optLong("create_time", 0L);
                    if (mt > 0L) bucket.modifyTime = mt;
                }
            }

            ZipEntry dataEntry = zf.getEntry("data.data");
            if (dataEntry != null) {
                String dataText = readStreamUtf8(zf.getInputStream(dataEntry));
                if (!TextUtils.isEmpty(dataText)) {
                    JSONObject dataObj = new JSONObject(dataText);
                    if (TextUtils.isEmpty(bucket.title)) {
                        JSONObject basic = dataObj.optJSONObject("basic");
                        if (basic != null) {
                            bucket.title = basic.optString("title", "").trim();
                        }
                    }
                    JSONArray todoList = findTodoList(dataObj);
                    if (todoList != null) {
                        for (int i = 0; i < todoList.length(); i++) {
                            JSONObject to = todoList.optJSONObject(i);
                            if (to == null) continue;
                            String content = to.optString("todo_content", "").trim();
                            if (content.isEmpty()) continue;
                            TodoEntry e = new TodoEntry();
                            e.fileName = bucket.fileName;
                            e.noteTitle = bucket.title;
                            e.modifyTime = bucket.modifyTime;
                            e.todoId = to.optLong("todo_id", i + 1L);
                            e.parentId = to.optLong("todo_parent_id", -1L);
                            e.content = content;
                            e.checked = to.has("is_todo_checked")
                                    ? to.optBoolean("is_todo_checked", false)
                                    : to.optBoolean("todo_is_checked", false);
                            long rem = to.optLong("todo_time", 0L);
                            if (rem == 0L) rem = to.optLong("todo_todo_time_millis", 0L);
                            e.reminderTime = rem;
                            bucket.todos.add(e);
                        }
                    }
                }
            }
            return bucket;
        } catch (Throwable ignored) {
            return null;
        } finally {
            if (zf != null) {
                try { zf.close(); } catch (Throwable ignored) {}
            }
        }
    }

    public static boolean toggleTodoInMntc(File mntcFile, long todoId, boolean newChecked) {
        if (mntcFile == null || !mntcFile.isFile()) return false;
        File tmpFile = new File(mntcFile.getParentFile(), mntcFile.getName() + ".tmp");
        ZipFile zf = null;
        ZipOutputStream zos = null;
        boolean updated = false;
        long now = System.currentTimeMillis();

        try {
            zf = new ZipFile(mntcFile);
            zos = new ZipOutputStream(new FileOutputStream(tmpFile));

            Enumeration<? extends ZipEntry> entries = zf.entries();
            while (entries.hasMoreElements()) {
                ZipEntry entry = entries.nextElement();
                String name = entry.getName();
                byte[] raw = readStreamBytes(zf.getInputStream(entry));

                if ("data.data".equals(name)) {
                    String dataText = new String(raw, "UTF-8");
                    JSONObject dataObj = new JSONObject(dataText);
                    JSONArray todoList = findTodoList(dataObj);
                    if (todoList != null) {
                        for (int i = 0; i < todoList.length(); i++) {
                            JSONObject to = todoList.optJSONObject(i);
                            if (to != null && to.optLong("todo_id", -999L) == todoId) {
                                boolean cur = to.has("is_todo_checked")
                                        ? to.optBoolean("is_todo_checked", false)
                                        : to.optBoolean("todo_is_checked", false);
                                if (cur != newChecked) {
                                    if (to.has("is_todo_checked") || !to.has("todo_is_checked")) {
                                        to.put("is_todo_checked", newChecked);
                                    }
                                    if (to.has("todo_is_checked")) {
                                        to.put("todo_is_checked", newChecked);
                                    }
                                    updated = true;
                                }
                            }
                        }
                    }
                    if (updated) {
                        JSONObject basic = dataObj.optJSONObject("basic");
                        if (basic != null && basic.has("mtime")) {
                            basic.put("mtime", now);
                        }
                        raw = dataObj.toString().getBytes("UTF-8");
                    }
                } else if ("header.data".equals(name)) {
                    try {
                        JSONObject hdr = new JSONObject(new String(raw, "UTF-8"));
                        if (hdr.has("mod_time")) hdr.put("mod_time", now);
                        if (hdr.has("modifyTime")) hdr.put("modifyTime", now);
                        if (hdr.has("mtime")) hdr.put("mtime", now);
                        raw = hdr.toString().getBytes("UTF-8");
                    } catch (Throwable ignored) {}
                }

                ZipEntry outEntry = new ZipEntry(name);
                zos.putNextEntry(outEntry);
                zos.write(raw);
                zos.closeEntry();
            }

            zos.finish();
            zos.close();
            zos = null;
            zf.close();
            zf = null;

            if (!updated) {
                tmpFile.delete();
                return false;
            }
            if (!tmpFile.renameTo(mntcFile)) {
                byte[] bytes = readFileBytes(tmpFile);
                FileOutputStream fos = new FileOutputStream(mntcFile);
                try {
                    fos.write(bytes);
                    fos.flush();
                } finally {
                    fos.close();
                }
                tmpFile.delete();
            }
            return true;
        } catch (Throwable t) {
            tmpFile.delete();
            return false;
        } finally {
            if (zos != null) try { zos.close(); } catch (Throwable ignored) {}
            if (zf != null) try { zf.close(); } catch (Throwable ignored) {}
        }
    }

    public static JSONArray findTodoList(Object node) {
        if (node instanceof JSONObject) {
            JSONObject obj = (JSONObject) node;
            JSONArray checklist = obj.optJSONArray("checklist");
            if (checklist != null) return checklist;
            JSONArray direct = obj.optJSONArray("todo_list");
            if (direct != null) return direct;
            Iterator<String> keys = obj.keys();
            while (keys.hasNext()) {
                String k = keys.next();
                Object child = obj.opt(k);
                JSONArray found = findTodoList(child);
                if (found != null) return found;
            }
        } else if (node instanceof JSONArray) {
            JSONArray arr = (JSONArray) node;
            for (int i = 0; i < arr.length(); i++) {
                JSONArray found = findTodoList(arr.opt(i));
                if (found != null) return found;
            }
        }
        return null;
    }

    private static String readStreamUtf8(InputStream is) throws Exception {
        return new String(readStreamBytes(is), "UTF-8");
    }

    private static byte[] readStreamBytes(InputStream is) throws Exception {
        try {
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int n;
            while ((n = is.read(buf)) != -1) {
                bos.write(buf, 0, n);
            }
            return bos.toByteArray();
        } finally {
            try { is.close(); } catch (Throwable ignored) {}
        }
    }

    private static byte[] readFileBytes(File f) throws Exception {
        return readStreamBytes(new FileInputStream(f));
    }
}
