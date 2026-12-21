package com.xiaodi.tripsync;

import android.content.Context;
import android.content.SharedPreferences;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.URL;
import javax.net.ssl.HttpsURLConnection;
import org.json.JSONArray;
import org.json.JSONObject;

/** Query by public train number. Compare station and absolute departure time locally. */
final class GateLookup {
    private static final long WINDOW = 6L * 3600000L;
    private static final long INTERVAL = 15L * 60000L;

    static synchronized void refresh(Context ctx, TripModel.Trip trip) {
        long now = System.currentTimeMillis();
        if (trip.start <= now || trip.start - now > WINDOW || !trip.no.matches("[A-Z0-9]{1,8}")) return;
        SharedPreferences cache = ctx.getSharedPreferences("moto_trip_gate", Context.MODE_PRIVATE);
        String key = trip.start + "|" + trip.no + "|" + trip.from;
        try {
            JSONObject saved = new JSONObject(cache.getString(key, "{}"));
            long age = now - saved.optLong("attempt");
            if (age < 0 || age >= INTERVAL) {
                saved.put("attempt", now);
                try {
                    String result = query(trip.no, trip.from, trip.start);
                    if (!result.isEmpty()) saved.put("gate", result);
                } catch (Exception e) { TripModel.log("gate lookup: " + e.getClass().getSimpleName()); }
                SharedPreferences.Editor edit = cache.edit();
                for (String old : cache.getAll().keySet()) {
                    int sep = old.indexOf('|');
                    if (sep > 0 && Long.parseLong(old.substring(0, sep)) <= now) edit.remove(old);
                }
                edit.putString(key, saved.toString()).apply();
            }
            String gate = saved.optString("gate");
            if (!gate.isEmpty()) {
                JSONObject detail = new JSONObject(trip.detail);
                detail.put("ticketGate", gate);
                trip.detail = detail.toString();
            }
        } catch (Exception e) { TripModel.log("gate cache: " + e.getClass().getSimpleName()); }
    }

    static String query(String train, String station, long departure) throws Exception {
        URL url = new URL("https://crh.lihugang.top/api/v2/timetable/train/" + train + "/current");
        HttpsURLConnection c = (HttpsURLConnection) url.openConnection();
        c.setInstanceFollowRedirects(false);
        c.setUseCaches(false);
        c.setConnectTimeout(4500);
        c.setReadTimeout(4500);
        c.setRequestProperty("Accept", "application/json");
        try {
            if (c.getResponseCode() != 200) return "";
            try (InputStream in = c.getInputStream()) {
                ByteArrayOutputStream bytes = new ByteArrayOutputStream();
                byte[] buf = new byte[4096];
                for (int n; (n = in.read(buf)) != -1;) {
                    if (bytes.size() + n > 262144) return "";
                    bytes.write(buf, 0, n);
                }
                return match(new JSONObject(bytes.toString("UTF-8")), train, station, departure);
            }
        } finally { c.disconnect(); }
    }

    static String match(JSONObject response, String train, String station, long departure) throws Exception {
        if (!response.optBoolean("ok")) return "";
        JSONArray stops = response.getJSONObject("data").getJSONArray("stops");
        for (int i = 0; i < stops.length(); i++) {
            JSONObject stop = stops.getJSONObject(i);
            JSONObject code = stop.optJSONObject("stationTrainCode");
            if (code == null || !train.equals(code.optString("prefix") + code.optString("number"))) continue;
            if (!station.equals(stop.optString("stationName")) || departure / 1000L != stop.optLong("departAt")) continue;
            String gate = stop.isNull("wicket") ? "" : stop.optString("wicket").trim();
            if (gate.length() <= 64 && gate.matches(".*[0-9A-Z一二三四五六七八九十东西南北].*")
                    && !gate.contains("待定") && !gate.contains("暂无") && !gate.equalsIgnoreCase("N/A")) return gate;
        }
        return "";
    }
}
