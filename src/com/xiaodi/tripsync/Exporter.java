package com.xiaodi.tripsync;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.io.PrintStream;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Root side of MotoTripSync. Runs through app_process as root, reads the local caches of the
 * 12306 and 航旅纵横 apps and prints the payload JSON that the in-process bridge consumes.
 *
 *   CLASSPATH=/data/adb/tripsync/tripsync-engine.jar \
 *     app_process /system/bin com.xiaodi.tripsync.Exporter export [outfile] | sources | version
 *
 * Nothing is written to the phone except the optional output file.
 */
public final class Exporter {

    static final String DIR_12306 = "/data/user/0/com.MobileTicket/files/mmkv/";
    static final String DIR_UMETRIP = "/data/user/0/com.umetrip.android.msky.app/files/mmkv/";
    static final String F_12306_HOME = DIR_12306 + "homeData";
    static final String F_UME_MULTI = DIR_UMETRIP + "com.umetrip.android.msky.app_multi";
    static final String F_UME_WEEX = DIR_UMETRIP + "com.umetrip.android.msky.app_weex";

    private Exporter() {
    }

    public static void main(String[] args) {
        PrintStream out = System.out;
        PrintStream err = System.err;
        try {
            if (args.length > 0 && "version".equals(args[0])) {
                out.println(TripModel.VERSION);
                return;
            }
            if (args.length > 0 && "sources".equals(args[0])) {
                // Lists the source files and their modification times; used by the installer check.
                for (String p : new String[]{F_12306_HOME, F_UME_MULTI, F_UME_WEEX}) {
                    File f = new File(p);
                    out.println(p + " " + (f.isFile() ? f.length() + " " + f.lastModified() : "missing"));
                }
                return;
            }
            JSONObject payload = build(System.currentTimeMillis());
            String text = payload.toString();
            if (args.length > 1) {
                write(args[1], text);
            }
            out.println(text);
            err.println(TripModel.TAG + ": export " + payload.optJSONArray("trains").length() + " train(s), "
                    + payload.optJSONArray("flights").length() + " flight(s)");
        } catch (Throwable t) {
            err.println(TripModel.TAG + ": export failed: " + t);
            t.printStackTrace(err);
            System.exit(1);
        }
        System.exit(0);
    }

    public static JSONObject build(long now) throws Exception {
        JSONObject payload = new JSONObject();
        // No timestamp here: the daemon compares the text to tell whether anything changed.
        payload.put("v", 2);

        List<JSONObject> trains = new java.util.ArrayList<>();
        String listPath="/data/adb/tripsync/personal-tickets.json";
        JSONArray cards=PersonalTickets.read("/data/adb/tripsync/tickets-ui.xml");
        try (java.io.RandomAccessFile lockFile = new java.io.RandomAccessFile(listPath+".lock","rw");
             java.nio.channels.FileLock lock = lockFile.getChannel().lock()) {
            java.util.Map<String,JSONObject> merged = new java.util.LinkedHashMap<>();
            byte[] saved = TripModel.readFile(listPath);
            JSONArray previous = saved == null ? new JSONArray() : new JSONArray(new String(saved,"UTF-8"));
            for (JSONArray batch : new JSONArray[]{previous, cards}) {
                if (batch == null) continue;
                for (int i=0; i<batch.length(); i++) {
                    JSONObject ticket = batch.getJSONObject(i);
                    String key = ticket.getString("no")+"|"+ticket.getString("dep");
                    if (ticket.optBoolean("retired") || TripModel.chinaTime(ticket.optString("dep")) < now-12L*3600000)
                        merged.remove(key);
                    else merged.put(key,ticket);
                }
            }
            trains.addAll(merged.values());
            if (cards != null) write(listPath,new JSONArray(trains).toString());
        }
        JSONArray trainsOut = new JSONArray();
        for (JSONObject t : trains) {
            long start = TripModel.chinaTime(t.optString("dep"));
            // Only trips that have not finished yet are worth showing.
            if (start > 0 && start >= now - 12L * 3600000L) {
                trainsOut.put(t);
            }
        }
        payload.put("trains", trainsOut);

        String multi = TripModel.mmkvText(F_UME_MULTI, "key_history_right_tab_data");
        List<JSONObject> flights = TripModel.extractFlights(
                allText(F_UME_MULTI), allText(F_UME_WEEX), multi);
        JSONArray flightsOut = new JSONArray();
        java.util.Map<String, JSONObject> seen = new java.util.LinkedHashMap<String, JSONObject>();
        for (JSONObject f : flights) {
            long start = TripModel.chinaTime(f.optString("dep"));
            if (start > 0 && start >= now - 12L * 3600000L) {
                seen.put(f.optString("no") + "|" + f.optString("dep"), f);
            }
        }
        for (JSONObject f : seen.values()) {
            flightsOut.put(f);
        }
        payload.put("flights", flightsOut);
        return payload;
    }

    /** Whole MMKV file decoded as one text block; the flight extractor only needs flattened text. */
    private static String allText(String path) {
        try {
            byte[] d = TripModel.readFile(path);
            return d == null ? "" : new String(d, "UTF-8");
        } catch (Exception e) {
            return "";
        }
    }

    private static void write(String path, String text) throws IOException {
        File f = new File(path);
        File tmp = new File(path + ".tmp");
        OutputStream os = new FileOutputStream(tmp);
        try {
            os.write(text.getBytes("UTF-8"));
        } finally {
            os.close();
        }
        if (!tmp.renameTo(f)) {
            f.delete();
            tmp.renameTo(f);
        }
    }
}
