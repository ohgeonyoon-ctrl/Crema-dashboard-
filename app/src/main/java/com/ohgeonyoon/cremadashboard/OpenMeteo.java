package com.ohgeonyoon.cremadashboard;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/** Open-Meteo forecast (hourly + 7-day daily) + air quality parsers (free, no API key). Location: 부산진구. */
public final class OpenMeteo {

    public static final double LAT = 35.1629;
    public static final double LON = 129.0531;

    public static final String FORECAST_URL =
            "https://api.open-meteo.com/v1/forecast?latitude=" + LAT + "&longitude=" + LON
                    + "&current=temperature_2m,apparent_temperature,relative_humidity_2m,weather_code,"
                    + "wind_speed_10m,wind_direction_10m,is_day"
                    + "&hourly=temperature_2m,precipitation_probability,weather_code,is_day"
                    + "&daily=weather_code,temperature_2m_max,temperature_2m_min,precipitation_probability_max,"
                    + "sunrise,sunset"
                    + "&timezone=Asia%2FSeoul&forecast_days=8&wind_speed_unit=kmh";

    public static final String AIR_URL =
            "https://air-quality-api.open-meteo.com/v1/air-quality?latitude=" + LAT + "&longitude=" + LON
                    + "&current=pm10,pm2_5,uv_index&daily=uv_index_max"
                    + "&timezone=Asia%2FSeoul&forecast_days=2";

    private OpenMeteo() {
    }

    public static void parseForecast(DashboardState st, String json, long nowMs) throws Exception {
        JSONObject root = new JSONObject(json);
        JSONObject cur = root.getJSONObject("current");

        st.temp = cur.getDouble("temperature_2m");
        st.feels = cur.optDouble("apparent_temperature", Double.NaN);
        st.humidity = cur.optInt("relative_humidity_2m", -1);
        st.code = cur.optInt("weather_code", -1);
        st.windKmh = (int) Math.round(cur.optDouble("wind_speed_10m", 0.0));
        st.windDir = (int) Math.round(cur.optDouble("wind_direction_10m", -1.0));
        st.isDay = cur.optInt("is_day", 1);

        JSONObject daily = root.optJSONObject("daily");
        if (daily != null) {
            JSONArray mx = daily.optJSONArray("temperature_2m_max");
            JSONArray mn = daily.optJSONArray("temperature_2m_min");
            if (mx != null && mx.length() > 0) {
                st.tmax = mx.optDouble(0, Double.NaN);
            }
            if (mn != null && mn.length() > 0) {
                st.tmin = mn.optDouble(0, Double.NaN);
            }
            JSONArray sr = daily.optJSONArray("sunrise");
            JSONArray ss = daily.optJSONArray("sunset");
            if (sr != null && sr.length() > 0) {
                st.sunrise = clockPart(sr.optString(0, ""));
            }
            if (ss != null && ss.length() > 0) {
                st.sunset = clockPart(ss.optString(0, ""));
            }

            // 7-day forecast: today + next 6 days
            List<DashboardState.DayPoint> days = new ArrayList<DashboardState.DayPoint>();
            JSONArray dtime = daily.optJSONArray("time");
            JSONArray dcode = daily.optJSONArray("weather_code");
            JSONArray dpr = daily.optJSONArray("precipitation_probability_max");
            if (dtime != null) {
                for (int i = 0; i < dtime.length() && days.size() < 7; i++) {
                    DashboardState.DayPoint p = new DashboardState.DayPoint();
                    p.date = dtime.optString(i, "");
                    p.code = dcode != null ? dcode.optInt(i, -1) : -1;
                    p.tmin = mn != null ? mn.optDouble(i, Double.NaN) : Double.NaN;
                    p.tmax = mx != null ? mx.optDouble(i, Double.NaN) : Double.NaN;
                    p.precip = dpr != null ? dpr.optInt(i, 0) : 0;
                    days.add(p);
                }
            }
            st.days = days;
        }

        // Hourly: sample every 3 hours (03:00, 06:00, ...) starting at the next slot.
        List<DashboardState.HourPoint> pts = new ArrayList<DashboardState.HourPoint>();
        JSONObject hourly = root.optJSONObject("hourly");
        if (hourly != null) {
            JSONArray times = hourly.optJSONArray("time");
            JSONArray temps = hourly.optJSONArray("temperature_2m");
            JSONArray precs = hourly.optJSONArray("precipitation_probability");
            JSONArray codes = hourly.optJSONArray("weather_code");
            JSONArray isDays = hourly.optJSONArray("is_day");
            if (times != null && temps != null) {
                String curTime = cur.optString("time", "");
                String curHour = curTime.length() >= 13 ? curTime.substring(0, 13) + ":00" : curTime;

                int start = -1;
                for (int i = 0; i < times.length(); i++) {
                    String t = times.optString(i, "");
                    if (t.length() < 13) {
                        continue;
                    }
                    int hh;
                    try {
                        hh = Integer.parseInt(t.substring(11, 13));
                    } catch (Exception e) {
                        continue;
                    }
                    if (hh % 3 == 0 && t.compareTo(curHour) >= 0) {
                        start = i;
                        break;
                    }
                }
                if (start < 0) {
                    start = 0;
                }
                for (int i = start; i < times.length() && pts.size() < 12; i += 3) {
                    DashboardState.HourPoint p = new DashboardState.HourPoint();
                    p.time = times.optString(i, "");
                    p.temp = temps.optDouble(i, Double.NaN);
                    p.precip = precs != null ? precs.optInt(i, 0) : 0;
                    p.code = codes != null ? codes.optInt(i, st.code) : st.code;
                    p.isDay = isDays != null ? isDays.optInt(i, st.isDay) : st.isDay;
                    if (!Double.isNaN(p.temp)) {
                        pts.add(p);
                    }
                }
            }
        }
        st.hours = pts;

        st.hasWeather = true;
        st.weatherAt = nowMs;
    }

    public static void parseAir(DashboardState st, String json, long nowMs) throws Exception {
        JSONObject root = new JSONObject(json);
        JSONObject cur = root.optJSONObject("current");
        if (cur == null) {
            throw new Exception("air-quality: current 없음");
        }
        st.pm10 = cur.optDouble("pm10", Double.NaN);
        st.pm25 = cur.optDouble("pm2_5", Double.NaN);
        st.uvNow = cur.optDouble("uv_index", Double.NaN);
        JSONObject daily = root.optJSONObject("daily");
        if (daily != null) {
            JSONArray uv = daily.optJSONArray("uv_index_max");
            if (uv != null && uv.length() > 0) {
                st.uvMax = uv.optDouble(0, Double.NaN);
            }
        }
        st.hasAir = true;
        st.airAt = nowMs;
    }

    private static String clockPart(String iso) {
        if (iso != null && iso.length() >= 16) {
            return iso.substring(11, 16);
        }
        return "--:--";
    }
}
