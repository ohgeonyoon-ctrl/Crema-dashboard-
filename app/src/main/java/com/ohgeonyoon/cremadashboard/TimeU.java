package com.ohgeonyoon.cremadashboard;

import java.util.Calendar;
import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;

/** Small date/time helpers. Everything is computed in Korea Standard Time (Asia/Seoul). */
public final class TimeU {

    public static final TimeZone KST = TimeZone.getTimeZone("Asia/Seoul");
    public static final Locale KO = new Locale("ko", "KR");
    public static final String[] WEEKDAYS = {"일", "월", "화", "수", "목", "금", "토"};

    private TimeU() {
    }

    public static Calendar cal(long ms) {
        Calendar c = Calendar.getInstance(KST, KO);
        c.setTimeInMillis(ms);
        return c;
    }

    public static String format(String pattern, long ms) {
        java.text.SimpleDateFormat f = new java.text.SimpleDateFormat(pattern, KO);
        f.setTimeZone(KST);
        return f.format(new Date(ms));
    }

    public static String hhmm(long ms) {
        return format("HH:mm", ms);
    }

    /** "2026년 12월 27일 (일)" */
    public static String koreanDate(long ms) {
        Calendar c = cal(ms);
        return c.get(Calendar.YEAR) + "년 " + (c.get(Calendar.MONTH) + 1) + "월 " + c.get(Calendar.DAY_OF_MONTH)
                + "일 (" + WEEKDAYS[c.get(Calendar.DAY_OF_WEEK) - 1] + ")";
    }

    /** "12.30 (수)" */
    public static String shortDate(long ms) {
        Calendar c = cal(ms);
        return pad2(c.get(Calendar.MONTH) + 1) + "." + pad2(c.get(Calendar.DAY_OF_MONTH))
                + " (" + WEEKDAYS[c.get(Calendar.DAY_OF_WEEK) - 1] + ")";
    }

    /** "12월 30일 (수)" */
    public static String mediumDate(long ms) {
        Calendar c = cal(ms);
        return (c.get(Calendar.MONTH) + 1) + "월 " + c.get(Calendar.DAY_OF_MONTH) + "일 ("
                + WEEKDAYS[c.get(Calendar.DAY_OF_WEEK) - 1] + ")";
    }

    public static String pad2(int v) {
        return v < 10 ? "0" + v : String.valueOf(v);
    }

    public static boolean sameDay(long a, long b) {
        Calendar ca = cal(a);
        Calendar cb = cal(b);
        return ca.get(Calendar.YEAR) == cb.get(Calendar.YEAR)
                && ca.get(Calendar.DAY_OF_YEAR) == cb.get(Calendar.DAY_OF_YEAR);
    }

    public static long startOfDay(long ms) {
        Calendar c = cal(ms);
        c.set(Calendar.HOUR_OF_DAY, 0);
        c.set(Calendar.MINUTE, 0);
        c.set(Calendar.SECOND, 0);
        c.set(Calendar.MILLISECOND, 0);
        return c.getTimeInMillis();
    }

    /** Midnight KST on the 1st of the month that contains ms (used for the v2.1 monthly calendar window). */
    public static long startOfMonth(long ms) {
        Calendar c = cal(ms);
        c.set(Calendar.DAY_OF_MONTH, 1);
        c.set(Calendar.HOUR_OF_DAY, 0);
        c.set(Calendar.MINUTE, 0);
        c.set(Calendar.SECOND, 0);
        c.set(Calendar.MILLISECOND, 0);
        return c.getTimeInMillis();
    }

    /** Days from the start of day(now) to start of day(target): 0 = today, 1 = tomorrow. */
    public static int dayDiff(long nowMs, long targetMs) {
        long a = startOfDay(nowMs);
        long b = startOfDay(targetMs);
        return (int) Math.round((b - a) / 86400000.0);
    }

    /** "2026-12-27" -> midnight KST in ms (0 if unparseable). */
    public static long parseDateOnly(String d) {
        if (d == null || d.length() < 10) {
            return 0L;
        }
        return parseApiTime(d.substring(0, 10) + "T00:00");
    }

    /** "12.27" */
    public static String md(long ms) {
        Calendar c = cal(ms);
        return pad2(c.get(Calendar.MONTH) + 1) + "." + pad2(c.get(Calendar.DAY_OF_MONTH));
    }

    /** "일" */
    public static String weekday(long ms) {
        Calendar c = cal(ms);
        return WEEKDAYS[c.get(Calendar.DAY_OF_WEEK) - 1];
    }

    /** Parses "2026-12-27T07:30" (Open-Meteo local time) to epoch ms. */
    public static long parseApiTime(String s) {
        if (s == null || s.length() < 16) {
            return 0L;
        }
        try {
            int y = Integer.parseInt(s.substring(0, 4));
            int mo = Integer.parseInt(s.substring(5, 7));
            int d = Integer.parseInt(s.substring(8, 10));
            int h = Integer.parseInt(s.substring(11, 13));
            int mi = Integer.parseInt(s.substring(14, 16));
            Calendar c = Calendar.getInstance(KST, KO);
            c.clear();
            c.set(y, mo - 1, d, h, mi, 0);
            return c.getTimeInMillis();
        } catch (Exception e) {
            return 0L;
        }
    }
}
