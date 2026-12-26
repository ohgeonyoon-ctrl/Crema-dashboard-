package com.ohgeonyoon.cremadashboard;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TimeZone;

/**
 * Minimal iCalendar (.ics) reader for Google Calendar "secret address in iCal format" feeds.
 * Supports VEVENT, timed and all-day dates, UTC ("Z") / TZID / local times, line folding,
 * EXDATE and simple RRULE (DAILY / WEEKLY with BYDAY / MONTHLY / YEARLY, INTERVAL, COUNT, UNTIL).
 */
public final class Ics {

    private static class Raw {
        String uid = "";
        String summary = "";
        long start = 0L;
        long end = 0L;
        boolean allDay = false;
        boolean hasStart = false;
        String rrule = "";
        Set<Long> exdates = new HashSet<Long>();
        boolean hasRecurrenceId = false;
        long recurrenceId = 0L;
    }

    private Ics() {
    }

    public static List<DashboardState.CalEvent> parse(String icsText, long nowMs, long horizonMs) {
        List<DashboardState.CalEvent> out = new ArrayList<DashboardState.CalEvent>();
        if (icsText == null || icsText.length() == 0) {
            return out;
        }

        String norm = icsText.replace("\r\n", "\n").replace('\r', '\n');
        String[] rawLines = norm.split("\n", -1);
        List<String> lines = new ArrayList<String>();
        for (String l : rawLines) {
            if ((l.startsWith(" ") || l.startsWith("\t")) && !lines.isEmpty()) {
                int last = lines.size() - 1;
                lines.set(last, lines.get(last) + l.substring(1));
            } else {
                lines.add(l);
            }
        }

        List<Raw> raws = new ArrayList<Raw>();
        Raw cur = null;
        for (String line : lines) {
            if (line.equals("BEGIN:VEVENT")) {
                cur = new Raw();
                continue;
            }
            if (line.equals("END:VEVENT")) {
                if (cur != null && cur.hasStart) {
                    raws.add(cur);
                }
                cur = null;
                continue;
            }
            if (cur == null) {
                continue;
            }
            int colon = line.indexOf(':');
            if (colon <= 0) {
                continue;
            }
            String head = line.substring(0, colon);
            String value = line.substring(colon + 1);
            int semi = head.indexOf(';');
            String name = (semi >= 0 ? head.substring(0, semi) : head).toUpperCase(Locale.US);
            String params = semi >= 0 ? head.substring(semi + 1) : "";

            try {
                if (name.equals("DTSTART")) {
                    cur.start = parseIcsDate(value, params);
                    cur.allDay = isDateOnly(value, params);
                    cur.hasStart = true;
                } else if (name.equals("DTEND")) {
                    cur.end = parseIcsDate(value, params);
                } else if (name.equals("SUMMARY")) {
                    cur.summary = unescape(value);
                } else if (name.equals("UID")) {
                    cur.uid = value.trim();
                } else if (name.equals("RRULE")) {
                    cur.rrule = value.trim();
                } else if (name.equals("EXDATE")) {
                    String[] parts = value.split(",");
                    for (String p : parts) {
                        if (p.trim().length() > 0) {
                            long ex = parseIcsDate(p.trim(), params);
                            if (ex > 0) {
                                cur.exdates.add(Long.valueOf(ex));
                            }
                        }
                    }
                } else if (name.equals("RECURRENCE-ID")) {
                    cur.recurrenceId = parseIcsDate(value, params);
                    cur.hasRecurrenceId = true;
                }
            } catch (Exception ignored) {
            }
        }

        // Collect overridden start times per UID so the master's RRULE doesn't duplicate them.
        Map<String, Set<Long>> overrides = new HashMap<String, Set<Long>>();
        for (Raw r : raws) {
            if (r.hasRecurrenceId) {
                Set<Long> set = overrides.get(r.uid);
                if (set == null) {
                    set = new HashSet<Long>();
                    overrides.put(r.uid, set);
                }
                set.add(Long.valueOf(r.recurrenceId));
            }
        }

        for (Raw r : raws) {
            if (r.summary == null) {
                r.summary = "";
            }
            Set<Long> skip = overrides.get(r.uid);
            if (skip == null) {
                skip = Collections.emptySet();
            }
            if (r.rrule.length() == 0) {
                long dur = r.end > r.start ? (r.end - r.start) : (r.allDay ? 86400000L : 3600000L);
                addIfWanted(r, r.start, dur, r.exdates, nowMs, horizonMs, out);
            } else {
                expand(r, skip, nowMs, horizonMs, out);
            }
        }

        Collections.sort(out, new Comparator<DashboardState.CalEvent>() {
            @Override
            public int compare(DashboardState.CalEvent a, DashboardState.CalEvent b) {
                if (a.start < b.start) return -1;
                if (a.start > b.start) return 1;
                return 0;
            }
        });

        // De-duplicate and cap.
        List<DashboardState.CalEvent> dedup = new ArrayList<DashboardState.CalEvent>();
        Set<String> seen = new HashSet<String>();
        for (DashboardState.CalEvent e : out) {
            String key = e.start + "|" + e.title;
            if (seen.contains(key)) {
                continue;
            }
            seen.add(key);
            dedup.add(e);
            if (dedup.size() >= 150) {
                break;
            }
        }
        return dedup;
    }

    private static void expand(Raw r, Set<Long> skipStarts, long nowMs, long horizonMs,
                               List<DashboardState.CalEvent> out) {
        Map<String, String> f = new HashMap<String, String>();
        String[] parts = r.rrule.split(";");
        for (String p : parts) {
            int eq = p.indexOf('=');
            if (eq > 0) {
                f.put(p.substring(0, eq).toUpperCase(Locale.US), p.substring(eq + 1));
            }
        }
        String freq = f.get("FREQ");
        if (freq == null) {
            return;
        }
        freq = freq.toUpperCase(Locale.US);
        int interval = parseInt(f.get("INTERVAL"), 1);
        if (interval < 1) {
            interval = 1;
        }
        int count = parseInt(f.get("COUNT"), -1);
        long until = Long.MAX_VALUE;
        if (f.containsKey("UNTIL")) {
            try {
                until = parseIcsDate(f.get("UNTIL"), "");
            } catch (Exception ignored) {
            }
        }
        List<Integer> byDay = parseByDay(f.get("BYDAY"));

        long dur = r.end > r.start ? (r.end - r.start) : (r.allDay ? 86400000L : 3600000L);
        Calendar base = TimeU.cal(r.start);
        long windowStart = nowMs - 12L * 3600L * 1000L;

        int guard = 0;
        int emitted = 0;

        if ("DAILY".equals(freq)) {
            Calendar c = (Calendar) base.clone();
            while (guard++ < 4000) {
                long s = c.getTimeInMillis();
                if (s > until || s > horizonMs) {
                    break;
                }
                if (count > 0 && emitted >= count) {
                    break;
                }
                emitted++;
                if (s >= windowStart && !skipStarts.contains(Long.valueOf(s))) {
                    addIfWanted(r, s, dur, r.exdates, nowMs, horizonMs, out);
                }
                c.add(Calendar.DAY_OF_MONTH, interval);
            }
        } else if ("WEEKLY".equals(freq)) {
            int startDow = base.get(Calendar.DAY_OF_WEEK);
            Calendar week = (Calendar) base.clone();
            week.add(Calendar.DAY_OF_MONTH, -(startDow - Calendar.SUNDAY));
            while (guard++ < 1500) {
                long weekStart = week.getTimeInMillis();
                if (weekStart > until || weekStart > horizonMs) {
                    break;
                }
                boolean stop = false;
                for (int d = 0; d < 7; d++) {
                    Calendar c = (Calendar) week.clone();
                    c.add(Calendar.DAY_OF_MONTH, d);
                    long s = c.getTimeInMillis();
                    if (s < r.start) {
                        continue;
                    }
                    if (s > until) {
                        stop = true;
                        break;
                    }
                    if (s > horizonMs) {
                        stop = true;
                        break;
                    }
                    int dow = c.get(Calendar.DAY_OF_WEEK);
                    boolean match;
                    if (byDay.isEmpty()) {
                        match = (dow == startDow);
                    } else {
                        match = byDay.contains(Integer.valueOf(dow));
                    }
                    if (!match) {
                        continue;
                    }
                    if (count > 0 && emitted >= count) {
                        stop = true;
                        break;
                    }
                    emitted++;
                    if (s >= windowStart && !skipStarts.contains(Long.valueOf(s))) {
                        addIfWanted(r, s, dur, r.exdates, nowMs, horizonMs, out);
                    }
                }
                if (stop) {
                    break;
                }
                week.add(Calendar.DAY_OF_MONTH, 7 * interval);
            }
        } else if ("MONTHLY".equals(freq)) {
            int dom = base.get(Calendar.DAY_OF_MONTH);
            int k = 0;
            while (guard++ < 400) {
                Calendar c = (Calendar) base.clone();
                c.set(Calendar.DAY_OF_MONTH, 1);
                c.add(Calendar.MONTH, interval * k);
                k++;
                int max = c.getActualMaximum(Calendar.DAY_OF_MONTH);
                if (dom > max) {
                    continue;
                }
                c.set(Calendar.DAY_OF_MONTH, dom);
                long s = c.getTimeInMillis();
                if (s > until || s > horizonMs) {
                    break;
                }
                if (count > 0 && emitted >= count) {
                    break;
                }
                emitted++;
                if (s >= windowStart && !skipStarts.contains(Long.valueOf(s))) {
                    addIfWanted(r, s, dur, r.exdates, nowMs, horizonMs, out);
                }
            }
        } else if ("YEARLY".equals(freq)) {
            int dom = base.get(Calendar.DAY_OF_MONTH);
            int k = 0;
            while (guard++ < 100) {
                Calendar c = (Calendar) base.clone();
                c.set(Calendar.DAY_OF_MONTH, 1);
                c.add(Calendar.YEAR, interval * k);
                k++;
                int max = c.getActualMaximum(Calendar.DAY_OF_MONTH);
                if (dom > max) {
                    continue;
                }
                c.set(Calendar.DAY_OF_MONTH, dom);
                long s = c.getTimeInMillis();
                if (s > until || s > horizonMs) {
                    break;
                }
                if (count > 0 && emitted >= count) {
                    break;
                }
                emitted++;
                if (s >= windowStart && !skipStarts.contains(Long.valueOf(s))) {
                    addIfWanted(r, s, dur, r.exdates, nowMs, horizonMs, out);
                }
            }
        }
    }

    private static void addIfWanted(Raw r, long s, long dur, Set<Long> exdates,
                                    long nowMs, long horizonMs, List<DashboardState.CalEvent> out) {
        if (exdates != null && exdates.contains(Long.valueOf(s))) {
            return;
        }
        long end = s + dur;
        if (end < nowMs - 12L * 3600L * 1000L) {
            return;
        }
        if (s > horizonMs) {
            return;
        }
        DashboardState.CalEvent ce = new DashboardState.CalEvent();
        ce.title = r.summary;
        ce.start = s;
        ce.end = end;
        ce.allDay = r.allDay;
        out.add(ce);
    }

    private static List<Integer> parseByDay(String s) {
        List<Integer> list = new ArrayList<Integer>();
        if (s == null) {
            return list;
        }
        String[] parts = s.toUpperCase(Locale.US).split(",");
        for (String p : parts) {
            String d = p.trim();
            if (d.length() > 2) {
                d = d.substring(d.length() - 2);
            }
            if (d.equals("SU")) list.add(Integer.valueOf(Calendar.SUNDAY));
            else if (d.equals("MO")) list.add(Integer.valueOf(Calendar.MONDAY));
            else if (d.equals("TU")) list.add(Integer.valueOf(Calendar.TUESDAY));
            else if (d.equals("WE")) list.add(Integer.valueOf(Calendar.WEDNESDAY));
            else if (d.equals("TH")) list.add(Integer.valueOf(Calendar.THURSDAY));
            else if (d.equals("FR")) list.add(Integer.valueOf(Calendar.FRIDAY));
            else if (d.equals("SA")) list.add(Integer.valueOf(Calendar.SATURDAY));
        }
        return list;
    }

    private static int parseInt(String s, int def) {
        if (s == null) {
            return def;
        }
        try {
            return Integer.parseInt(s.trim());
        } catch (Exception e) {
            return def;
        }
    }

    private static boolean isDateOnly(String value, String params) {
        String v = value == null ? "" : value.trim();
        if (v.length() == 8) {
            return true;
        }
        return params != null && params.toUpperCase(Locale.US).contains("VALUE=DATE");
    }

    /**
     * Accepts: 20261227 (date), 20261227T173000, 20261227T173000Z, 20261227T1730,
     * optionally with TZID=... in params.
     */
    static long parseIcsDate(String value, String params) {
        if (value == null) {
            return 0L;
        }
        String v = value.trim();
        if (v.length() == 0) {
            return 0L;
        }
        try {
            boolean utc = v.endsWith("Z");
            if (utc) {
                v = v.substring(0, v.length() - 1);
            }
            TimeZone tz = TimeU.KST;
            if (params != null && params.length() > 0) {
                String[] pp = params.split(";");
                for (String one : pp) {
                    int eq = one.indexOf('=');
                    if (eq > 0 && one.substring(0, eq).trim().equalsIgnoreCase("TZID")) {
                        String tzid = one.substring(eq + 1).trim();
                        if (tzid.length() > 0) {
                            tz = TimeZone.getTimeZone(tzid);
                        }
                    }
                }
            }
            if (utc) {
                tz = TimeZone.getTimeZone("UTC");
            }

            int y = Integer.parseInt(v.substring(0, 4));
            int mo = Integer.parseInt(v.substring(4, 6));
            int d = Integer.parseInt(v.substring(6, 8));
            int hh = 0, mm = 0, ss = 0;
            int t = v.indexOf('T');
            if (t > 0 && v.length() >= t + 5) {
                String tp = v.substring(t + 1);
                hh = Integer.parseInt(tp.substring(0, 2));
                mm = Integer.parseInt(tp.substring(2, 4));
                if (tp.length() >= 6) {
                    ss = Integer.parseInt(tp.substring(4, 6));
                }
            }
            Calendar c = Calendar.getInstance(tz, TimeU.KO);
            c.clear();
            c.set(y, mo - 1, d, hh, mm, ss);
            return c.getTimeInMillis();
        } catch (Exception e) {
            return 0L;
        }
    }

    private static String unescape(String s) {
        if (s == null) {
            return "";
        }
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            char ch = s.charAt(i);
            if (ch == '\\' && i + 1 < s.length()) {
                char n = s.charAt(i + 1);
                if (n == 'n' || n == 'N') {
                    sb.append(' ');
                    i++;
                    continue;
                }
                if (n == ',' || n == ';' || n == '\\') {
                    sb.append(n);
                    i++;
                    continue;
                }
            }
            sb.append(ch);
        }
        return sb.toString();
    }
}
