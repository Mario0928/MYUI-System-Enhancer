package com.xiaodi.tripsync;

import android.util.Log;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TimeZone;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Shared model of MotoTripSync v2.
 *
 * Data flow:
 *   12306 / 航旅纵横 local caches  --(root exporter, Exporter.java)-->  payload JSON
 *   payload JSON  --(broadcast)-->  LSPosed module inside "AI出行" (AiTravelBridge.java)
 *   --> AI出行's own TripDataRepo, so trips become native AI出行 trips.
 *
 * This class holds everything that does not depend on where it runs: MMKV reading, the payload
 * format, and the JSON shapes AI出行 stores for a train / flight trip.
 */
public final class TripModel {

    public static final String TAG = "MotoTripSync";
    public static final String VERSION = "2.4";
    public static final String AI_TRAVEL_PKG = "com.motorola.cn.smartservice";
    public static final String ACTION_PUSH = "com.xiaodi.tripsync.PUSH";
    public static final String EXTRA_PAYLOAD = "payload";

    /** A trip old enough that AI出行 no longer shows it is never pushed. */
    private static final long PAST_TOLERANCE_MS = 12L * 3600000L;

    /** Trips whose departure is further away than this are ignored (guards against garbage dates). */
    private static final long MAX_FUTURE_MS = 400L * 24 * 3600000L;

    private TripModel() {
    }

    public static void log(String msg) {
        try {
            Log.i(TAG, msg);
        } catch (Throwable ignored) {
            // No logging outside a real process; fine.
        }
    }

    // ------------------------------------------------------------------ time

    /** "yyyy-MM-dd HH:mm:ss" in China time -> epoch millis, or -1 when unparseable. */
    public static long chinaTime(String text) {
        if (text == null) {
            return -1;
        }
        try {
            SimpleDateFormat f = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US);
            f.setTimeZone(TimeZone.getTimeZone("Asia/Shanghai"));
            f.setLenient(false);
            return f.parse(text).getTime();
        } catch (Exception e) {
            return -1;
        }
    }

    /** epoch millis -> "yyyy-MM-dd HH:mm:ss" in China time. */
    public static String chinaText(long ms) {
        SimpleDateFormat f = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US);
        f.setTimeZone(TimeZone.getTimeZone("Asia/Shanghai"));
        return f.format(new java.util.Date(ms));
    }

    /** "yyyyMMdd" + "HHmm" -> "yyyy-MM-dd HH:mm:ss"; null when malformed. */
    public static String compactToFull(String ymd, String hm) {
        if (ymd == null || hm == null || ymd.length() != 8 || hm.length() < 4) {
            return null;
        }
        try {
            String s = ymd.substring(0, 4) + "-" + ymd.substring(4, 6) + "-" + ymd.substring(6, 8)
                    + " " + hm.substring(0, 2) + ":" + hm.substring(hm.length() - 2) + ":00";
            return chinaTime(s) > 0 ? s : null;
        } catch (Exception e) {
            return null;
        }
    }

    // ------------------------------------------------------------------ MMKV

    /**
     * Tolerant MMKV reader. Observed layout:
     *   [uint32 LE data size][optional varint sequence][records...]
     *   record = [varint keyLen][key][varint outerSize][varint valueLen][value]
     * A file may be rewritten while it is read, so parsing simply stops at the first damaged record.
     */
    public static Map<String, byte[]> parseMmkv(byte[] d) {
        Map<String, byte[]> withSeq = parseMmkv(d, true);
        Map<String, byte[]> plain = parseMmkv(d, false);
        return withSeq.size() >= plain.size() ? withSeq : plain;
    }

    public static Map<String, byte[]> parseMmkv(byte[] d, boolean seqVarint) {
        // LinkedHashMap is only used to keep the last write of a key; iteration order is not relied on.
        Map<String, byte[]> kv = new LinkedHashMap<String, byte[]>();
        int[] p = new int[1];
        try {
            if (d == null || d.length < 8) {
                return kv;
            }
            long size = u32(d, 0);
            p[0] = 4;
            if (seqVarint) {
                varint(d, p);
            }
            int end = size > 0 ? (int) Math.min(d.length, p[0] + size) : d.length;
            while (p[0] < end) {
                int kl = (int) varint(d, p);
                if (kl <= 0 || kl > 8192 || p[0] + kl > end) {
                    break;
                }
                String k = new String(d, p[0], kl, "UTF-8");
                p[0] += kl;
                long outer = varint(d, p);
                if (outer < 0 || p[0] + outer > end) {
                    break;
                }
                int vs = p[0];
                byte[] v = copy(d, vs, vs + (int) outer);
                try {
                    p[0] = vs;
                    long vl = varint(d, p);
                    if (vl >= 0 && vl + (p[0] - vs) == outer) {
                        v = copy(d, p[0], p[0] + (int) vl);
                    }
                } catch (Throwable ignored) {
                    // Scalar value: keep the single framed bytes.
                }
                p[0] = vs + (int) outer;
                if (v.length == 0) {
                    kv.remove(k);
                } else {
                    kv.put(k, v);
                }
            }
        } catch (Throwable ignored) {
            // Partial read of a file being rewritten: return what was decoded so far.
        }
        return kv;
    }

    private static long u32(byte[] d, int i) {
        return (d[i] & 0xFFL) | (d[i + 1] & 0xFFL) << 8 | (d[i + 2] & 0xFFL) << 16
                | (d[i + 3] & 0xFFL) << 24;
    }

    private static long varint(byte[] d, int[] p) throws IOException {
        long r = 0;
        int s = 0;
        while (true) {
            if (p[0] >= d.length || s > 63) {
                throw new IOException("varint out of range");
            }
            int b = d[p[0]++] & 0xFF;
            r |= (long) (b & 0x7F) << s;
            s += 7;
            if ((b & 0x80) == 0) {
                return r;
            }
        }
    }

    private static byte[] copy(byte[] d, int a, int b) {
        byte[] out = new byte[Math.max(0, b - a)];
        System.arraycopy(d, a, out, 0, out.length);
        return out;
    }

    public static byte[] readFile(String path) {
        File f = new File(path);
        if (!f.isFile() || f.length() > 64L * 1024 * 1024) {
            return null;
        }
        FileInputStream in = null;
        try {
            in = new FileInputStream(f);
            byte[] all = new byte[(int) f.length()];
            int off = 0;
            while (off < all.length) {
                int n = in.read(all, off, all.length - off);
                if (n < 0) {
                    break;
                }
                off += n;
            }
            return off == all.length ? all : copy(all, 0, off);
        } catch (IOException e) {
            return null;
        } finally {
            if (in != null) {
                try {
                    in.close();
                } catch (IOException ignored) {
                    // Nothing useful to do.
                }
            }
        }
    }

    /** Value of one key in an MMKV file as text, or null. */
    public static String mmkvText(String path, String key) {
        byte[] v = parseMmkv(readFile(path)).get(key);
        try {
            return v == null ? null : new String(v, "UTF-8");
        } catch (Exception e) {
            return null;
        }
    }

    // ------------------------------------------------------------------ payload

    /** One trip as exchanged between exporter and the in-process bridge. */
    public static final class Trip {
        /** 0 = flight, 1 = train (TripDataType in AI出行). */
        public int type;
        public String no = "";
        public long start = -1;
        public long end = -1;
        public String from = "";
        public String to = "";
        /** Key of the flight / train table AI出行 keeps inside the trip row. */
        public String detail = "{}";
        public String origin = "";

        public String key() {
            return type + "|" + no + "|" + start;
        }
    }

    /**
     * Payload format:
     * {"v":2,"gen":<millis>,
     *  "trains":[{"no":"D1027","dep":"yyyy-MM-dd HH:mm:ss","arr":"...","from":"..","to":"..",
     *             "seat":"01车09F号","seatType":"二等座","order":"E..","passenger":".."}],
     *  "flights":[{"no":"HU7196","dep":"...","arr":"...","depCode":"FOC","arrCode":"PEK",
     *              "depTerminal":"T1","arrTerminal":"T2"}]}
     */
    public static List<Trip> parsePayload(String json) throws Exception {
        JSONObject root = new JSONObject(json);
        List<Trip> trips = new ArrayList<Trip>();
        long now = System.currentTimeMillis();
        JSONArray trains = root.optJSONArray("trains");
        if (trains != null) {
            for (int i = 0; i < trains.length(); i++) {
                Trip t = trainFromJson(trains.optJSONObject(i), now);
                if (t != null) {
                    trips.add(t);
                }
            }
        }
        JSONArray flights = root.optJSONArray("flights");
        if (flights != null) {
            for (int i = 0; i < flights.length(); i++) {
                Trip t = flightFromJson(flights.optJSONObject(i), now);
                if (t != null) {
                    trips.add(t);
                }
            }
        }
        return trips;
    }

    private static boolean plausible(long start, long now) {
        return start > 0 && start >= now - PAST_TOLERANCE_MS && start <= now + MAX_FUTURE_MS;
    }

    private static Trip trainFromJson(JSONObject o, long now) throws Exception {
        if (o == null) {
            return null;
        }
        Trip t = new Trip();
        t.type = 1;
        t.no = o.optString("no", "").toUpperCase(Locale.US);
        t.start = chinaTime(o.optString("dep"));
        t.end = chinaTime(o.optString("arr"));
        if (!plausible(t.start, now)) {
            return null;
        }
        if (t.end < t.start) {
            // Arrival on the next day is possible; anything earlier means the arrival is unknown.
            t.end = t.start + 6 * 3600000L;
        }
        t.from = o.optString("from");
        t.to = o.optString("to");
        t.origin = o.optString("origin");
        JSONObject d = new JSONObject();
        d.put("trainNo", t.no);
        d.put("departTime", chinaText(t.start));
        d.put("arrivalTime", chinaText(t.end));
        d.put("departCity", "");
        d.put("arrivalCity", "");
        d.put("departStation", t.from);
        d.put("arriveStation", t.to);
        d.put("passenger", o.optString("passenger"));
        d.put("passengerPhone", "");
        d.put("passengerIdentity", "");
        d.put("compartment", o.optString("compartment"));
        d.put("seatType", o.optString("seatType"));
        d.put("seatNumber", o.optString("seat"));
        d.put("ticketGate", "");
        d.put("orderNo", "");
        d.put("orderNumber", o.optString("order"));
        d.put("orderPrice", o.optString("price"));
        d.put("source", "12306");
        t.detail = d.toString();
        return t;
    }

    private static Trip flightFromJson(JSONObject o, long now) throws Exception {
        if (o == null) {
            return null;
        }
        Trip t = new Trip();
        t.type = 0;
        t.no = o.optString("no", "").toUpperCase(Locale.US);
        t.start = chinaTime(o.optString("dep"));
        t.end = chinaTime(o.optString("arr"));
        if (!plausible(t.start, now)) {
            return null;
        }
        if (t.end < t.start) {
            t.end = t.start + 2 * 3600000L;
        }
        String depCode = o.optString("depCode");
        String arrCode = o.optString("arrCode");
        String[] dep = airport(depCode);
        String[] arr = airport(arrCode);
        t.from = dep[1];
        t.to = arr[1];
        t.origin = o.optString("origin");
        JSONObject d = new JSONObject();
        d.put("flightNo", t.no);
        d.put("airlinesName", airlineName(t.no));
        d.put("depCountry", "中国");
        d.put("depCityName", dep[1]);
        d.put("depAirport", dep[2]);
        d.put("depTerminal", o.optString("depTerminal"));
        d.put("arrCountry", "中国");
        d.put("arrCityName", arr[1]);
        d.put("arrAirport", arr[2]);
        d.put("arrTerminal", o.optString("arrTerminal"));
        d.put("flightStatusCode", 0);
        d.put("flightStatusDesc", "计划");
        d.put("depTime", chinaText(t.start));
        d.put("arrTime", chinaText(t.end));
        d.put("departTimezone", "GMT+8:00");
        d.put("arriveTimezone", "GMT+8:00");
        d.put("boardingGate", "");
        d.put("checkinTableList", new JSONArray());
        d.put("depPoint", point(dep));
        d.put("arrPoint", point(arr));
        d.put("arrAirportWeather", new JSONObject().put("desc", "").put("icon", "").put("temper", ""));
        d.put("baggageTurntable", "");
        d.put("tickerNum", "");
        d.put("passenger", o.optString("passenger"));
        d.put("seatNumber", o.optString("seat"));
        d.put("passengerPhone", "");
        d.put("passengerIdentity", "");
        d.put("orderNumber", o.optString("order"));
        d.put("orderPrice", "");
        d.put("source", "航旅纵横");
        t.detail = d.toString();
        return t;
    }

    private static JSONObject point(String[] a) throws Exception {
        return new JSONObject().put("latitude", Double.parseDouble(a[3])).put("longitude", Double.parseDouble(a[4]));
    }

    // ------------------------------------------------------------------ static tables

    private static final Map<String, String[]> AIRPORTS = new HashMap<String, String[]>();

    static {
        // IATA, city, airport, latitude, longitude (coordinates are approximate, used for the map only).
        Object[][] rows = {
                {"PEK", "北京", "首都机场", "40.0799", "116.6031"}, {"PKX", "北京", "大兴机场", "39.5098", "116.4105"},
                {"SHA", "上海", "虹桥机场", "31.1979", "121.3363"}, {"PVG", "上海", "浦东机场", "31.1443", "121.8083"},
                {"CAN", "广州", "白云机场", "23.3924", "113.2988"}, {"SZX", "深圳", "宝安机场", "22.6393", "113.8107"},
                {"CTU", "成都", "双流机场", "30.5785", "103.9471"}, {"TFU", "成都", "天府机场", "30.3125", "104.4414"},
                {"CKG", "重庆", "江北机场", "29.7192", "106.6417"}, {"HGH", "杭州", "萧山机场", "30.2295", "120.4344"},
                {"NKG", "南京", "禄口机场", "31.7420", "118.8620"}, {"XMN", "厦门", "高崎机场", "24.5440", "118.1277"},
                {"FOC", "福州", "长乐机场", "25.9351", "119.6632"}, {"WUH", "武汉", "天河机场", "30.7838", "114.2081"},
                {"CSX", "长沙", "黄花机场", "28.1892", "113.2196"}, {"SYX", "三亚", "凤凰机场", "18.3029", "109.4122"},
                {"HAK", "海口", "美兰机场", "19.9349", "110.4590"}, {"KMG", "昆明", "长水机场", "25.1019", "102.9292"},
                {"XIY", "西安", "咸阳机场", "34.4471", "108.7516"}, {"TSN", "天津", "滨海机场", "39.1244", "117.3462"},
                {"TAO", "青岛", "胶东机场", "36.3612", "120.0877"}, {"DLC", "大连", "周水子机场", "38.9657", "121.5386"},
                {"URC", "乌鲁木齐", "地窝堡机场", "43.9071", "87.4742"}, {"HRB", "哈尔滨", "太平机场", "45.6234", "126.2503"},
                {"SHE", "沈阳", "桃仙机场", "41.6398", "123.4834"}, {"CGQ", "长春", "龙嘉机场", "43.9962", "125.6846"},
                {"TYN", "太原", "武宿机场", "37.7469", "112.6286"}, {"SJW", "石家庄", "正定机场", "38.2807", "114.6973"},
                {"ZUH", "珠海", "金湾机场", "22.0064", "113.3759"}, {"SWA", "揭阳", "潮汕机场", "23.5462", "116.5113"},
                {"NNG", "南宁", "吴圩机场", "22.6083", "108.1722"}, {"KWE", "贵阳", "龙洞堡机场", "26.5385", "106.8007"},
                {"KWL", "桂林", "两江机场", "25.2181", "110.0390"}, {"HFE", "合肥", "新桥机场", "31.9725", "116.9780"},
                {"CGO", "郑州", "新郑机场", "34.5197", "113.8409"}, {"LHW", "兰州", "中川机场", "36.5215", "103.6203"},
                {"XNN", "西宁", "曹家堡机场", "36.1987", "102.0476"}, {"INC", "银川", "河东机场", "38.3215", "106.3893"},
                {"HET", "呼和浩特", "白塔机场", "40.8540", "111.8239"}, {"HHH", "呼和浩特", "盛乐机场", "40.2411", "111.5798"},
                {"DSN", "鄂尔多斯", "伊金霍洛机场", "39.4944", "109.5310"}, {"BAV", "包头", "东河机场", "40.5608", "109.9974"},
                {"HLD", "呼伦贝尔", "东山机场", "49.2052", "119.8253"}, {"NGB", "宁波", "栎社机场", "29.8267", "121.4614"},
                {"WNZ", "温州", "龙湾机场", "27.9122", "120.8520"}, {"YIW", "义乌", "机场", "29.3443", "120.0318"},
                {"WUX", "无锡", "硕放机场", "31.4946", "120.4321"}, {"CZX", "常州", "奔牛机场", "31.9204", "119.7710"},
                {"NTG", "南通", "兴东机场", "32.0710", "120.9756"}, {"HYN", "台州", "路桥机场", "28.5622", "121.4358"},
                {"JJN", "泉州", "晋江机场", "24.8035", "118.5893"}, {"LYG", "连云港", "花果山机场", "34.5630", "119.2650"},
                {"TNA", "济南", "遥墙机场", "36.8572", "117.2160"}, {"YNT", "烟台", "蓬莱机场", "37.6455", "120.9860"},
                {"WEH", "威海", "大水泊机场", "37.1872", "122.2292"}, {"LYI", "临沂", "启阳机场", "35.0461", "118.4078"},
                {"JNG", "济宁", "曲阜机场", "35.3602", "116.8754"}, {"KHN", "南昌", "昌北机场", "28.8651", "115.9016"},
                {"TXN", "黄山", "屯溪机场", "29.7833", "118.2607"}, {"SZV", "苏州", "梅友机场", "31.46", "120.52"},
                {"LXA", "拉萨", "贡嘎机场", "29.2972", "90.9117"}, {"LJG", "丽江", "三义机场", "26.6788", "100.2483"},
                {"JHG", "西双版纳", "嘎洒机场", "21.9724", "100.7629"}, {"DIG", "铜仁", "凤凰机场", "27.8823", "109.3153"},
                {"ENH", "恩施", "许家坪机场", "30.3222", "109.4464"}, {"YIH", "宜昌", "三峡机场", "30.5605", "111.4927"},
                {"XFN", "襄阳", "刘集机场", "32.1531", "112.2964"}, {"HKG", "中国香港", "国际机场", "22.3080", "113.9185"},
                {"MFM", "中国澳门", "国际机场", "22.1496", "113.5915"}, {"TPE", "中国台湾", "桃园机场", "25.0777", "121.2328"},
        };
        for (Object[] r : rows) {
            AIRPORTS.put((String) r[0], new String[]{(String) r[0], (String) r[1], (String) r[2], (String) r[3], (String) r[4]});
        }
    }

    /** {code, city, airport, lat, lon}; unknown codes fall back to the code itself. */
    public static String[] airport(String code) {
        String[] a = AIRPORTS.get(code == null ? "" : code.toUpperCase(Locale.US));
        return a != null ? a : new String[]{code, code, code, "0", "0"};
    }

    private static final Map<String, String> AIRLINES = new HashMap<String, String>();

    static {
        String[][] rows = {
                {"CA", "中国国航"}, {"MU", "东方航空"}, {"CZ", "南方航空"}, {"HU", "海南航空"}, {"3U", "四川航空"},
                {"MF", "厦门航空"}, {"ZH", "深圳航空"}, {"SC", "山东航空"}, {"FM", "上海航空"}, {"HO", "吉祥航空"},
                {"9C", "春秋航空"}, {"KN", "中国联航"}, {"GS", "天津航空"}, {"BK", "奥凯航空"}, {"JD", "首都航空"},
                {"PN", "西部航空"}, {"EU", "成都航空"}, {"DZ", "东海航空"}, {"G5", "华夏航空"}, {"JR", "幸福航空"},
                {"NS", "河北航空"}, {"8L", "祥鹏航空"}, {"KY", "昆明航空"}, {"TV", "西藏航空"}, {"AQ", "九元航空"},
                {"Y8", "金鹏航空"}, {"FU", "福州航空"}, {"UQ", "乌鲁木齐航空"}, {"GJ", "长龙航空"}, {"9H", "长安航空"},
                {"CX", "国泰航空"}, {"HX", "香港航空"}, {"CI", "中华航空"}, {"BR", "长荣航空"}, {"MU", "东方航空"},
                {"KA", "国泰港龙航空"}, {"NX", "澳门航空"}, {"ZH", "深圳航空"},
        };
        for (String[] r : rows) {
            AIRLINES.put(r[0], r[1]);
        }
    }

    public static String airlineName(String flightNo) {
        String code = flightNo == null || flightNo.length() < 2 ? "" : flightNo.substring(0, 2);
        String n = AIRLINES.get(code);
        return n != null ? n : code;
    }

    /** True when the two leading letters are a known Chinese airline code. */
    public static boolean isKnownAirline(String code) {
        return code != null && AIRLINES.containsKey(code);
    }

    // ------------------------------------------------------------------ 航旅纵横 flight extraction

    private static final Pattern P_FLIGHT_OBJ = Pattern.compile(
            "\\{[^{}]*?\"hostFlightNo\"\\s*:\\s*\"([A-Z]{2})(\\d{2,4})\"[^{}]*?\\}");
    private static final Pattern P_FIELD = Pattern.compile("\"([A-Za-z_]+)\"\\s*:\\s*\"([^\"]*)\"");

    /**
     * 航旅纵横 caches its trip page as nested escaped JSON. Flatten the escaping and collect every
     * flat parameter object that names a flight, then merge the objects that describe the same
     * flight on the same day. Returns one JSONObject per flight.
     */
    public static List<JSONObject> extractFlights(String... texts) throws Exception {
        // key: flightNo + "|" + date -> field -> value
        Map<String, Map<String, List<String>>> byFlight =
                new LinkedHashMap<String, Map<String, List<String>>>();
        List<Map<String, String>> noDate = new ArrayList<Map<String, String>>();
        for (String raw : texts) {
            if (raw == null) {
                continue;
            }
            String t = raw;
            for (int i = 0; i < 6; i++) {
                String n = t.replace("\\\"", "\"").replace("\\\\", "\\");
                if (n.equals(t)) {
                    break;
                }
                t = n;
            }
            Matcher m = P_FLIGHT_OBJ.matcher(t);
            while (m.find()) {
                if (!isKnownAirline(m.group(1))) {
                    continue;
                }
                String body = m.group();
                if (!body.contains("ptd") && !body.contains("eta")) {
                    continue;
                }
                Map<String, String> f = new HashMap<String, String>();
                Matcher fm = P_FIELD.matcher(body);
                while (fm.find()) {
                    f.put(fm.group(1), fm.group(2));
                }
                String no = m.group(1) + m.group(2);
                String date = f.get("schDate");
                if (date == null) {
                    noDate.add(f);
                    continue;
                }
                String key = no + "|" + date;
                Map<String, List<String>> agg = byFlight.get(key);
                if (agg == null) {
                    agg = new LinkedHashMap<String, List<String>>();
                    byFlight.put(key, agg);
                }
                f.put("flightNo", no);
                f.put("schDate", date);
                for (Map.Entry<String, String> e : f.entrySet()) {
                    List<String> vals = agg.get(e.getKey());
                    if (vals == null) {
                        vals = new ArrayList<String>();
                        agg.put(e.getKey(), vals);
                    }
                    vals.add(e.getValue());
                }
            }
        }
        // Objects without a date: attach them to the single flight with the same number, if unique.
        for (Map<String, String> f : noDate) {
            String no = f.get("hostFlightNo");
            List<String> cands = new ArrayList<String>();
            for (String k : byFlight.keySet()) {
                if (k.startsWith(no + "|")) {
                    cands.add(k);
                }
            }
            if (cands.size() == 1) {
                Map<String, List<String>> agg = byFlight.get(cands.get(0));
                for (Map.Entry<String, String> e : f.entrySet()) {
                    List<String> vals = agg.get(e.getKey());
                    if (vals == null) {
                        vals = new ArrayList<String>();
                        agg.put(e.getKey(), vals);
                    }
                    vals.add(e.getValue());
                }
            }
        }
        List<JSONObject> out = new ArrayList<JSONObject>();
        for (Map.Entry<String, Map<String, List<String>>> e : byFlight.entrySet()) {
            Map<String, List<String>> agg = e.getValue();
            String dep = pick(agg.get("ptd"));
            String arr = pick(agg.get("eta"));
            String depCode = pick(agg.get("deptAirportCode"));
            String arrCode = pick(agg.get("destAirportCode"));
            if (dep == null || dep.length() < 4 || depCode == null || arrCode == null
                    || depCode.length() != 3 || arrCode.length() != 3) {
                continue;
            }
            String date = e.getKey().substring(e.getKey().indexOf('|') + 1);
            JSONObject o = new JSONObject();
            o.put("no", e.getKey().substring(0, e.getKey().indexOf('|')));
            o.put("dep", date + " " + dep + ":00");
            // Arrival may be on the day after departure; use the arrival date when it is known.
            String arrDate = pick(agg.get("estArrDate"));
            if (arrDate == null || arrDate.length() != 10) {
                arrDate = pick(agg.get("arrDate"));
            }
            o.put("arr", (arrDate != null && arrDate.length() == 10 ? arrDate : date) + " "
                    + (arr != null && arr.length() >= 4 ? arr : "23:59") + ":00");
            o.put("depCode", depCode);
            o.put("arrCode", arrCode);
            o.put("depTerminal", nvl(pick(agg.get("deptTerminal"))));
            o.put("arrTerminal", nvl(pick(agg.get("destTerminal"))));
            o.put("status", nvl(pick(agg.get("tktStatus"))));
            o.put("seat", nvl(pick(agg.get("seatNo"))));
            o.put("origin", "航旅纵横");
            out.add(o);
        }
        return out;
    }

    /** Most frequent value; ties go to the larger one (scheduled time is usually the later one). */
    private static String pick(List<String> vals) {
        if (vals == null || vals.isEmpty()) {
            return null;
        }
        Map<String, Integer> cnt = new HashMap<String, Integer>();
        for (String v : vals) {
            if (v != null && v.length() > 0) {
                Integer c = cnt.get(v);
                cnt.put(v, c == null ? 1 : c + 1);
            }
        }
        String best = null;
        int bestCnt = 0;
        for (Map.Entry<String, Integer> e : cnt.entrySet()) {
            if (e.getValue() > bestCnt || (e.getValue() == bestCnt && best != null && e.getKey().compareTo(best) > 0)) {
                best = e.getKey();
                bestCnt = e.getValue();
            }
        }
        return best;
    }

    private static String nvl(String s) {
        return s == null ? "" : s;
    }

    // ------------------------------------------------------------------ 12306 train extraction

    /** Reads upcoming trains out of the 12306 app's home cache (MMKV file "homeData", key "homeData"). */
    public static List<JSONObject> extractTrains(byte[] homeDataMmkv) throws Exception {
        List<JSONObject> out = new ArrayList<JSONObject>();
        byte[] v = parseMmkv(homeDataMmkv).get("homeData");
        if (v == null) {
            return out;
        }
        JSONObject home = new JSONObject(new String(v, "UTF-8"));
        String trainsText = home.optString("trains");
        if (trainsText.length() < 2) {
            return out;
        }
        JSONArray trains = new JSONArray(trainsText);
        Map<String, JSONObject> byTrip = new LinkedHashMap<String, JSONObject>();
        for (int i = 0; i < trains.length(); i++) {
            JSONObject x = trains.optJSONObject(i);
            if (x == null) {
                continue;
            }
            String no = x.optString("station_train_code").trim().toUpperCase(Locale.US);
            String day = x.optString("train_date");
            if (day.length() != 8) {
                day = x.optString("train_start_date");
            }
            String dep = compactToFull(day, x.optString("start_time"));
            if (no.length() < 3 || dep == null || "1".equals(x.optString("isInvalidTrain"))) {
                continue;
            }
            JSONObject o = new JSONObject();
            o.put("no", no);
            o.put("dep", dep);
            String arrDay = x.optString("arrive_date");
            String arr = compactToFull(arrDay.length() == 8 ? arrDay : day, x.optString("arrive_time"));
            o.put("arr", arr != null ? arr : dep);
            o.put("from", x.optString("from_station_name"));
            o.put("to", x.optString("to_station_name"));
            String coach = x.optString("coach_no");
            String seat = x.optString("seat_name");
            o.put("seat", (coach.length() > 0 ? coach + "车" : "") + seat);
            o.put("seatType", x.optString("seat_type_name"));
            o.put("order", x.optString("sequence_no"));
            o.put("passenger", x.optString("passenger_name"));
            o.put("origin", "12306");
            byTrip.put(no + "|" + dep, o);
        }
        out.addAll(byTrip.values());
        return out;
    }

    /** String used by the daemon to decide whether anything changed between two exports. */
    public static String stableOrder(String payloadJson) {
        try {
            JSONObject root = new JSONObject(payloadJson);
            root.remove("gen");
            root.put("trains", sorted(root.optJSONArray("trains"), "no", "dep"));
            root.put("flights", sorted(root.optJSONArray("flights"), "no", "dep"));
            return root.toString();
        } catch (Exception e) {
            return payloadJson;
        }
    }

    private static JSONArray sorted(JSONArray a, String k1, String k2) throws Exception {
        List<String> items = new ArrayList<String>();
        if (a != null) {
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.optJSONObject(i);
                if (o != null) {
                    items.add(o.optString(k1) + "|" + o.optString(k2) + "\u0001" + o.toString());
                }
            }
        }
        java.util.Collections.sort(items);
        JSONArray out = new JSONArray();
        for (String s : items) {
            out.put(new JSONObject(s.substring(s.indexOf('\u0001') + 1)));
        }
        return out;
    }

    /** Human readable one-liner for logs. */
    public static String describe(Trip t) {
        return (t.type == 0 ? "flight " : "train ") + t.no + " " + chinaText(t.start) + " " + t.from + "->" + t.to;
    }

    /** Start of the current day in the device zone, used by the UI only. */
    public static long todayStart() {
        Calendar c = Calendar.getInstance();
        c.set(Calendar.HOUR_OF_DAY, 0);
        c.set(Calendar.MINUTE, 0);
        c.set(Calendar.SECOND, 0);
        c.set(Calendar.MILLISECOND, 0);
        return c.getTimeInMillis();
    }
}
