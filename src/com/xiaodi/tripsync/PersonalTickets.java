package com.xiaodi.tripsync;

import java.io.File;
import java.util.*;
import java.util.regex.*;
import org.json.*;
import org.xmlpull.v1.XmlPullParser;
import android.util.Xml;

/** Extract only paid tickets displayed on the authenticated personal-tickets page. */
public final class PersonalTickets {
    private static final Pattern DATE=Pattern.compile("乘车日期[：:]\\s*(\\d{4})年(\\d{1,2})月(\\d{1,2})日");
    private static final Pattern CODE=Pattern.compile("(?<![A-Za-z0-9])([A-Z]{0,2}\\d{1,5})\\s*车次");
    private static final Pattern ROUTE=Pattern.compile("起止站[：:]\\s*([^,，]+?)至([^,，]+)");
    private static final Pattern TIME=Pattern.compile("乘车时间[：:]\\s*(\\d{2}:\\d{2})至(\\d{2}:\\d{2})");
    private static final Pattern SEAT = Pattern.compile("(?<![0-9])([0-9]{1,2})\\s*车(?:厢)?\\s*([0-9]{1,3}[A-Fa-f]?)\\s*号");
    private static final Pattern SEAT_TYPE = Pattern.compile("商务座|特等座|一等座|二等座|软卧|硬卧|软座|硬座|无座");

    public static JSONArray read(String path) throws Exception {
        File f=new File(path);
        if(!f.isFile() || f.length()>2_000_000) return null;
        XmlPullParser p=Xml.newPullParser();
        boolean page=false,source=false;
        String date=null;
        Map<String,JSONObject> items=new LinkedHashMap<>();
        try(java.io.FileInputStream in=new java.io.FileInputStream(f)){
            p.setInput(in,"UTF-8");
            for(int event=p.getEventType();event!=XmlPullParser.END_DOCUMENT;event=p.next()){
                if(event!=XmlPullParser.START_TAG || !"node".equals(p.getName()))continue;
                String pkg=p.getAttributeValue(null,"package");
                if(!"com.MobileTicket".equals(pkg))continue;
                source=true;
                String text=p.getAttributeValue(null,"text");
                if(text==null||text.isEmpty())continue;
                if("本人车票".equals(text.trim()))page=true;
                Matcher d=DATE.matcher(text);
                if(d.find()){
                    date=String.format(Locale.US,"%04d-%02d-%02d",Integer.parseInt(d.group(1)),Integer.parseInt(d.group(2)),Integer.parseInt(d.group(3)));
                }
                boolean paid = text.contains("车票状态：已支付");
                boolean retired = text.contains("车票状态：已改签") || text.contains("车票状态：已退票") || text.contains("车票状态：已出站");
                if(date==null || !(paid || retired))continue;
                Matcher code=CODE.matcher(text),route=ROUTE.matcher(text),time=TIME.matcher(text);
                if(!code.find()||!route.find()||!time.find())continue;
                String dep=date+" "+time.group(1)+":00",arr=date+" "+time.group(2)+":00";
                long a=TripModel.chinaTime(dep),b=TripModel.chinaTime(arr);
                if(a<=0||b<=0)continue;
                if(b<a)arr=TripModel.chinaText(b+86400000L);
                JSONObject t=new JSONObject();
                t.put("no",code.group(1));t.put("dep",dep);t.put("arr",arr);
                t.put("from",route.group(1).trim());t.put("to",route.group(2).trim());
                Matcher seat = SEAT.matcher(text);
                if (seat.find()) {
                    t.put("compartment", seat.group(1));
                    t.put("seatNumber", seat.group(2).toUpperCase(Locale.US));
                    t.put("seat", seat.group(1) + "车" + t.getString("seatNumber") + "号");
                }
                Matcher seatType = SEAT_TYPE.matcher(text);
                if (seatType.find()) t.put("seatType", seatType.group());
                t.put("origin","12306");
                String key = code.group(1)+"|"+dep;
                if (retired && !paid) {
                    if (items.containsKey(key)) continue;
                    t.put("retired", true);
                }
                items.put(key,t);
            }
        }
        if(!source||!page)return null;
        JSONArray out=new JSONArray();for(JSONObject t:items.values())out.put(t);
        return out;
    }
}
