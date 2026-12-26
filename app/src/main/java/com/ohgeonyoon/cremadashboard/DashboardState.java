package com.ohgeonyoon.cremadashboard;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/**
 * Everything the dashboard shows. Serialised to JSON for the SharedPreferences cache
 * so the screen renders instantly on boot or when offline.
 */
public class DashboardState {

    public static class HourPoint {
        public String time;   // "2026-12-27T03:00"
        public double temp;
        public int precip;    // %
    }

    public static class CalEvent {
        public String title = "";
        public long start;
        public long end;
        public boolean allDay;
    }

    public String regionName = "부산진구";

    public long lastOkMs = 0L;       // last time at least the weather refreshed fine
    public String lastError = "";
    public boolean httpFallback = false;

    // ---- weather (Open-Meteo forecast) ----
    public boolean hasWeather = false;
    public long weatherAt = 0L;
    public double temp = Double.NaN;
    public double feels = Double.NaN;
    public double tmin = Double.NaN;
    public double tmax = Double.NaN;
    public int code = -1;
    public int humidity = -1;
    public int windKmh = -1;
    public int windDir = -1;
    public int isDay = 1;
    public String sunrise = "--:--";
    public String sunset = "--:--";

    // ---- air quality (Open-Meteo air-quality) ----
    public boolean hasAir = false;
    public long airAt = 0L;
    public double pm10 = Double.NaN;
    public double pm25 = Double.NaN;
    public double uvNow = Double.NaN;
    public double uvMax = Double.NaN;

    // ---- hourly sample (every 3 hours) ----
    public List<HourPoint> hours = new ArrayList<HourPoint>();

    // ---- exchange rates (Frankfurter) ----
    public boolean hasFx = false;
    public long fxAt = 0L;
    public String fxDate = "";
    public double eurKrw = Double.NaN;
    public double usdKrw = Double.NaN;
    public double jpy100Krw = Double.NaN;

    // ---- calendar events (user supplied .ics) ----
    public boolean eventsConfigured = false;
    public long eventsAt = 0L;
    public String eventsError = "";
    public List<CalEvent> events = new ArrayList<CalEvent>();

    public JSONObject toJson() {
        JSONObject o = new JSONObject();
        try {
            o.put("regionName", regionName);
            o.put("lastOkMs", lastOkMs);
            o.put("lastError", lastError == null ? "" : lastError);
            o.put("httpFallback", httpFallback);

            o.put("hasWeather", hasWeather);
            o.put("weatherAt", weatherAt);
            o.put("temp", d(temp));
            o.put("feels", d(feels));
            o.put("tmin", d(tmin));
            o.put("tmax", d(tmax));
            o.put("code", code);
            o.put("humidity", humidity);
            o.put("windKmh", windKmh);
            o.put("windDir", windDir);
            o.put("isDay", isDay);
            o.put("sunrise", sunrise);
            o.put("sunset", sunset);

            o.put("hasAir", hasAir);
            o.put("airAt", airAt);
            o.put("pm10", d(pm10));
            o.put("pm25", d(pm25));
            o.put("uvNow", d(uvNow));
            o.put("uvMax", d(uvMax));

            JSONArray ha = new JSONArray();
            for (HourPoint p : hours) {
                JSONObject po = new JSONObject();
                po.put("time", p.time);
                po.put("temp", d(p.temp));
                po.put("precip", p.precip);
                ha.put(po);
            }
            o.put("hours", ha);

            o.put("hasFx", hasFx);
            o.put("fxAt", fxAt);
            o.put("fxDate", fxDate == null ? "" : fxDate);
            o.put("eurKrw", d(eurKrw));
            o.put("usdKrw", d(usdKrw));
            o.put("jpy100Krw", d(jpy100Krw));

            o.put("eventsConfigured", eventsConfigured);
            o.put("eventsAt", eventsAt);
            o.put("eventsError", eventsError == null ? "" : eventsError);
            JSONArray ev = new JSONArray();
            int count = 0;
            for (CalEvent e : events) {
                if (count++ >= 60) {
                    break;
                }
                JSONObject eo = new JSONObject();
                eo.put("title", e.title == null ? "" : e.title);
                eo.put("start", e.start);
                eo.put("end", e.end);
                eo.put("allDay", e.allDay);
                ev.put(eo);
            }
            o.put("events", ev);
        } catch (Exception ignored) {
        }
        return o;
    }

    public static DashboardState fromJson(String s) {
        DashboardState st = new DashboardState();
        if (s == null || s.length() == 0) {
            return st;
        }
        try {
            JSONObject o = new JSONObject(s);
            st.regionName = o.optString("regionName", "부산진구");
            st.lastOkMs = o.optLong("lastOkMs", 0L);
            st.lastError = o.optString("lastError", "");
            st.httpFallback = o.optBoolean("httpFallback", false);

            st.hasWeather = o.optBoolean("hasWeather", false);
            st.weatherAt = o.optLong("weatherAt", 0L);
            st.temp = num(o, "temp");
            st.feels = num(o, "feels");
            st.tmin = num(o, "tmin");
            st.tmax = num(o, "tmax");
            st.code = o.optInt("code", -1);
            st.humidity = o.optInt("humidity", -1);
            st.windKmh = o.optInt("windKmh", -1);
            st.windDir = o.optInt("windDir", -1);
            st.isDay = o.optInt("isDay", 1);
            st.sunrise = o.optString("sunrise", "--:--");
            st.sunset = o.optString("sunset", "--:--");

            st.hasAir = o.optBoolean("hasAir", false);
            st.airAt = o.optLong("airAt", 0L);
            st.pm10 = num(o, "pm10");
            st.pm25 = num(o, "pm25");
            st.uvNow = num(o, "uvNow");
            st.uvMax = num(o, "uvMax");

            JSONArray ha = o.optJSONArray("hours");
            if (ha != null) {
                for (int i = 0; i < ha.length(); i++) {
                    JSONObject po = ha.optJSONObject(i);
                    if (po == null) {
                        continue;
                    }
                    HourPoint p = new HourPoint();
                    p.time = po.optString("time", "");
                    p.temp = num(po, "temp");
                    p.precip = po.optInt("precip", 0);
                    st.hours.add(p);
                }
            }

            st.hasFx = o.optBoolean("hasFx", false);
            st.fxAt = o.optLong("fxAt", 0L);
            st.fxDate = o.optString("fxDate", "");
            st.eurKrw = num(o, "eurKrw");
            st.usdKrw = num(o, "usdKrw");
            st.jpy100Krw = num(o, "jpy100Krw");

            st.eventsConfigured = o.optBoolean("eventsConfigured", false);
            st.eventsAt = o.optLong("eventsAt", 0L);
            st.eventsError = o.optString("eventsError", "");
            JSONArray ev = o.optJSONArray("events");
            if (ev != null) {
                for (int i = 0; i < ev.length(); i++) {
                    JSONObject eo = ev.optJSONObject(i);
                    if (eo == null) {
                        continue;
                    }
                    CalEvent e = new CalEvent();
                    e.title = eo.optString("title", "");
                    e.start = eo.optLong("start", 0L);
                    e.end = eo.optLong("end", 0L);
                    e.allDay = eo.optBoolean("allDay", false);
                    st.events.add(e);
                }
            }
        } catch (Exception ignored) {
        }
        return st;
    }

    private static Object d(double v) {
        if (Double.isNaN(v) || Double.isInfinite(v)) {
            return JSONObject.NULL;
        }
        return v;
    }

    private static double num(JSONObject o, String key) {
        if (o.isNull(key)) {
            return Double.NaN;
        }
        return o.optDouble(key, Double.NaN);
    }
}
