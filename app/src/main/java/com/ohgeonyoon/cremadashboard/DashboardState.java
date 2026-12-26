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
        public int code = -1; // WMO weather code for the icon
        public int isDay = 1;
    }

    /** One day of the 7-day forecast (Open-Meteo daily). */
    public static class DayPoint {
        public String date = "";   // "2026-12-27"
        public int code = -1;
        public double tmin = Double.NaN;
        public double tmax = Double.NaN;
        public int precip = 0;     // precipitation_probability_max %
    }

    /** One market quote (KOSPI / KOSDAQ / NASDAQ / S&P500 / Gold / Bitcoin). */
    public static class Quote {
        public String key = "";
        public double value = Double.NaN;
        public double changePct = Double.NaN;
    }

    public static class CalEvent {
        public String title = "";
        public long start;
        public long end;
        public boolean allDay;
    }

    /** A checklist item on Page 1 (persisted separately in SharedPreferences as JSON). */
    public static class TodoItem {
        public long id;
        public String text = "";
        public boolean done;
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

    // ---- hourly sample (every 3 hours) + 7-day forecast ----
    public List<HourPoint> hours = new ArrayList<HourPoint>();
    public List<DayPoint> days = new ArrayList<DayPoint>();

    // ---- exchange rates (Frankfurter) ----
    public boolean hasFx = false;
    public long fxAt = 0L;
    public String fxDate = "";
    public double eurKrw = Double.NaN;
    public double usdKrw = Double.NaN;
    public double jpy100Krw = Double.NaN;

    // ---- market quotes (Yahoo Finance, with Naver/Coinbase fallback) ----
    public long marketsAt = 0L;
    public boolean marketsFallback = false; // true when last fetch came from the API-17 friendly fallback
    public List<Quote> quotes = new ArrayList<Quote>();

    // ---- calendar events (user supplied .ics) ----
    public boolean eventsConfigured = false;
    public long eventsAt = 0L;
    public String eventsError = "";
    public List<CalEvent> events = new ArrayList<CalEvent>();

    public Quote quote(String key) {
        if (key == null) {
            return null;
        }
        for (Quote q : quotes) {
            if (key.equals(q.key)) {
                return q;
            }
        }
        return null;
    }

    public double quoteValue(String key) {
        Quote q = quote(key);
        return q == null ? Double.NaN : q.value;
    }

    public double quoteChange(String key) {
        Quote q = quote(key);
        return q == null ? Double.NaN : q.changePct;
    }

    /** Merge one new quote into the list (keeps the old value when the new one is missing). */
    public void putQuote(Quote q) {
        if (q == null || q.key == null) {
            return;
        }
        for (int i = 0; i < quotes.size(); i++) {
            if (q.key.equals(quotes.get(i).key)) {
                Quote old = quotes.get(i);
                if (!Double.isNaN(q.value)) {
                    old.value = q.value;
                    old.changePct = q.changePct;
                }
                return;
            }
        }
        quotes.add(q);
    }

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
                po.put("code", p.code);
                po.put("isDay", p.isDay);
                ha.put(po);
            }
            o.put("hours", ha);

            JSONArray da = new JSONArray();
            for (DayPoint p : days) {
                JSONObject po = new JSONObject();
                po.put("date", p.date == null ? "" : p.date);
                po.put("code", p.code);
                po.put("tmin", d(p.tmin));
                po.put("tmax", d(p.tmax));
                po.put("precip", p.precip);
                da.put(po);
            }
            o.put("days", da);

            o.put("hasFx", hasFx);
            o.put("fxAt", fxAt);
            o.put("fxDate", fxDate == null ? "" : fxDate);
            o.put("eurKrw", d(eurKrw));
            o.put("usdKrw", d(usdKrw));
            o.put("jpy100Krw", d(jpy100Krw));

            o.put("marketsAt", marketsAt);
            o.put("marketsFallback", marketsFallback);
            JSONArray qa = new JSONArray();
            for (Quote q : quotes) {
                JSONObject qo = new JSONObject();
                qo.put("key", q.key == null ? "" : q.key);
                qo.put("value", d(q.value));
                qo.put("changePct", d(q.changePct));
                qa.put(qo);
            }
            o.put("quotes", qa);

            o.put("eventsConfigured", eventsConfigured);
            o.put("eventsAt", eventsAt);
            o.put("eventsError", eventsError == null ? "" : eventsError);
            JSONArray ev = new JSONArray();
            int count = 0;
            for (CalEvent e : events) {
                if (count++ >= 160) {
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
                    p.code = po.optInt("code", -1);
                    p.isDay = po.optInt("isDay", 1);
                    st.hours.add(p);
                }
            }

            JSONArray da = o.optJSONArray("days");
            if (da != null) {
                for (int i = 0; i < da.length(); i++) {
                    JSONObject po = da.optJSONObject(i);
                    if (po == null) {
                        continue;
                    }
                    DayPoint p = new DayPoint();
                    p.date = po.optString("date", "");
                    p.code = po.optInt("code", -1);
                    p.tmin = num(po, "tmin");
                    p.tmax = num(po, "tmax");
                    p.precip = po.optInt("precip", 0);
                    st.days.add(p);
                }
            }

            st.hasFx = o.optBoolean("hasFx", false);
            st.fxAt = o.optLong("fxAt", 0L);
            st.fxDate = o.optString("fxDate", "");
            st.eurKrw = num(o, "eurKrw");
            st.usdKrw = num(o, "usdKrw");
            st.jpy100Krw = num(o, "jpy100Krw");

            st.marketsAt = o.optLong("marketsAt", 0L);
            st.marketsFallback = o.optBoolean("marketsFallback", false);
            JSONArray qa = o.optJSONArray("quotes");
            if (qa != null) {
                for (int i = 0; i < qa.length(); i++) {
                    JSONObject qo = qa.optJSONObject(i);
                    if (qo == null) {
                        continue;
                    }
                    Quote q = new Quote();
                    q.key = qo.optString("key", "");
                    q.value = num(qo, "value");
                    q.changePct = num(qo, "changePct");
                    st.quotes.add(q);
                }
            }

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

    // ------------------------------------------------------------------
    // To-do checklist (stored in its own SharedPreferences key)
    // ------------------------------------------------------------------

    public static List<TodoItem> todosFromJson(String s) {
        List<TodoItem> out = new ArrayList<TodoItem>();
        if (s == null || s.length() == 0) {
            return out;
        }
        try {
            JSONArray a = new JSONArray(s);
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.optJSONObject(i);
                if (o == null) {
                    continue;
                }
                TodoItem t = new TodoItem();
                t.id = o.optLong("id", 0L);
                t.text = o.optString("text", "");
                t.done = o.optBoolean("done", false);
                if (t.id == 0L) {
                    t.id = System.currentTimeMillis() + i;
                }
                out.add(t);
            }
        } catch (Exception ignored) {
        }
        return out;
    }

    public static String todosToJson(List<TodoItem> todos) {
        JSONArray a = new JSONArray();
        if (todos != null) {
            for (TodoItem t : todos) {
                try {
                    JSONObject o = new JSONObject();
                    o.put("id", t.id);
                    o.put("text", t.text == null ? "" : t.text);
                    o.put("done", t.done);
                    a.put(o);
                } catch (Exception ignored) {
                }
            }
        }
        return a.toString();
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
