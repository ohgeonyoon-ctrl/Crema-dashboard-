package com.ohgeonyoon.cremadashboard;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.text.TextPaint;
import android.text.TextUtils;
import android.view.MotionEvent;
import android.view.View;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * The whole dashboard is one custom View, drawn in a 1448x1072 design space
 * (Crema Carta Plus landscape, 300 ppi Carta HD panel) and scaled to fit.
 * Black & white only — crisp gray strokes only where safe — no animations — so it stays crisp on E-Ink.
 *
 * v2.0: two pages (0 = 날씨·지표, 1 = 일정·할 일), 7-day forecast, market quotes,
 * interactive to-do checklist, D-Day board, top-bar 나가기 button.
 *
 * v2.1: Page 1 adds a monthly calendar (month grid, today inverted, event days underlined)
 * side by side with a compact 오늘 일정 card and a compact 할 일 card; top bar shows an
 * inverted [Wi-Fi 꺼짐] badge + warm footer status when offline / waking Wi-Fi.
 */
public class DashboardView extends View {

    public interface Listener {
        void onRefreshRequested();
        void onSettingsRequested();
        void onKeepScreenToggled();
        void onPageToggleRequested();
        void onExitRequested();
        void onTodoAddRequested();
        void onTodoToggleRequested(long id);
        void onTodoDeleteRequested(long id);
    }

    public static final int PAGE_WEATHER = 0;
    public static final int PAGE_PLANNER = 1;

    private static final float DW = 1448f;
    private static final float DH = 1072f;

    private static final int BLACK = 0xFF000000;
    private static final int WHITE = 0xFFFFFFFF;
    private static final int GRAY = 0xFF9A9A9A;

    private static final Typeface TF_SANS = Typeface.create("sans-serif", Typeface.NORMAL);
    private static final Typeface TF_SANS_B = Typeface.create("sans-serif", Typeface.BOLD);
    private static final Typeface TF_MONO = Typeface.create("monospace", Typeface.NORMAL);
    private static final Typeface TF_MONO_B = Typeface.create("monospace", Typeface.BOLD);
    private static final Typeface TF_SERIF_B = Typeface.create("serif", Typeface.BOLD);
    private static final String[] MONTH_EN = {"JAN", "FEB", "MAR", "APR", "MAY", "JUN",
            "JUL", "AUG", "SEP", "OCT", "NOV", "DEC"};

    private final Paint pFill = new Paint();
    private final Paint pStroke = new Paint();
    private final Paint pText = new Paint(Paint.ANTI_ALIAS_FLAG);

    private Listener listener;
    private DashboardState state = new DashboardState();
    private List<DashboardState.TodoItem> todos = new ArrayList<DashboardState.TodoItem>();

    private int page = PAGE_WEATHER;
    private long nowMs = System.currentTimeMillis();
    private long nextRefreshMs = 0L;
    private boolean screenOn = true;
    private boolean refreshing = false;
    private int batteryPct = -1;
    private boolean charging = false;
    private String netName = "—";
    private boolean offline = false;
    private String wakeStatus = "";
    private boolean flashing = false;

    // top-bar hit areas (shared by both pages)
    private RectF rectExit;
    private RectF rectSettings;
    private RectF rectRefresh;
    private RectF rectPageToggle;
    private RectF rectScreen;
    // page-1 hit areas
    private RectF rectAddTodo;
    private RectF rectEmptyAdd;
    private final List<TodoHit> todoHits = new ArrayList<TodoHit>();

    private static final class TodoHit {
        long id;
        RectF row;
        RectF del;
    }

    // long-press (hold a to-do row to delete)
    private long downTodoId = -1L;
    private boolean longPressFired = false;
    private final Runnable longPressRunnable = new Runnable() {
        @Override
        public void run() {
            if (downTodoId > 0 && listener != null) {
                longPressFired = true;
                long id = downTodoId;
                downTodoId = -1L;
                listener.onTodoDeleteRequested(id);
            }
        }
    };

    public DashboardView(Context context) {
        super(context);
        setFocusable(true);
        setBackgroundColor(Color.WHITE);
        pFill.setStyle(Paint.Style.FILL);
        pFill.setAntiAlias(true);
        pFill.setColor(BLACK);
        pStroke.setStyle(Paint.Style.STROKE);
        pStroke.setColor(BLACK);
        pStroke.setStrokeWidth(2f);
        pStroke.setAntiAlias(false);
        pText.setColor(BLACK);
    }

    public void setListener(Listener l) {
        this.listener = l;
    }

    public void setState(DashboardState s) {
        if (s != null) {
            this.state = s;
        }
    }

    public void setTodos(List<DashboardState.TodoItem> list) {
        this.todos = list == null ? new ArrayList<DashboardState.TodoItem>() : list;
    }

    public void setPage(int page) {
        this.page = (page == PAGE_PLANNER) ? PAGE_PLANNER : PAGE_WEATHER;
    }

    public void setNow(long now, long nextRefreshAt) {
        this.nowMs = now;
        this.nextRefreshMs = nextRefreshAt;
    }

    public void setScreenOn(boolean on) {
        this.screenOn = on;
    }

    public void setRefreshing(boolean r) {
        this.refreshing = r;
    }

    public void setBattery(int pct, boolean isCharging) {
        this.batteryPct = pct;
        this.charging = isCharging;
    }

    public void setNetName(String name) {
        this.netName = name == null ? "—" : name;
    }

    /** v2.1: true when there is no network — draws the inverted [Wi-Fi 꺼짐] badge and offline footer. */
    public void setOffline(boolean off) {
        this.offline = off;
    }

    /** v2.1: short Wi-Fi wake status shown in the footer ("Wi-Fi 깨우는 중…" / failure text / ""). */
    public void setWakeStatus(String status) {
        this.wakeStatus = status == null ? "" : status;
    }

    /** Brief full-screen black→white blink to clear E-Ink ghosting, then redraw. */
    public void flashClean() {
        flashing = true;
        invalidate();
        postDelayed(new Runnable() {
            @Override
            public void run() {
                flashing = false;
                invalidate();
            }
        }, 260L);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        int w = getWidth();
        int h = getHeight();
        canvas.drawColor(WHITE);
        if (w <= 0 || h <= 0) {
            return;
        }
        float scale = Math.min(w / DW, h / DH);
        float ox = (w - DW * scale) / 2f;
        float oy = (h - DH * scale) / 2f;
        canvas.save();
        canvas.translate(ox, oy);
        canvas.scale(scale, scale);
        if (flashing) {
            canvas.drawRect(0, 0, DW, DH, pFill);
            canvas.restore();
            return;
        }
        drawAll(canvas);
        canvas.restore();
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        int action = event.getActionMasked();
        float scale = Math.min(getWidth() / DW, getHeight() / DH);
        float ox = (getWidth() - DW * scale) / 2f;
        float oy = (getHeight() - DH * scale) / 2f;
        float x = (event.getX() - ox) / scale;
        float y = (event.getY() - oy) / scale;

        if (action == MotionEvent.ACTION_DOWN) {
            // Start long-press timer only on a to-do row (page 1).
            downTodoId = -1L;
            longPressFired = false;
            if (page == PAGE_PLANNER) {
                for (TodoHit hit : todoHits) {
                    if (hit.row != null && hit.row.contains(x, y)) {
                        downTodoId = hit.id;
                        postDelayed(longPressRunnable, 550L);
                        break;
                    }
                }
            }
            return true;
        }
        if (action == MotionEvent.ACTION_CANCEL) {
            removeCallbacks(longPressRunnable);
            downTodoId = -1L;
            return true;
        }
        if (action == MotionEvent.ACTION_UP) {
            removeCallbacks(longPressRunnable);
            if (longPressFired) {
                longPressFired = false;
                downTodoId = -1L;
                return true;
            }
            downTodoId = -1L;
            if (listener == null) {
                return true;
            }
            if (hit(rectPageToggle, x, y)) {
                listener.onPageToggleRequested();
                return true;
            }
            if (hit(rectScreen, x, y)) {
                listener.onKeepScreenToggled();
                return true;
            }
            if (hit(rectRefresh, x, y)) {
                listener.onRefreshRequested();
                return true;
            }
            if (hit(rectSettings, x, y)) {
                listener.onSettingsRequested();
                return true;
            }
            if (hit(rectExit, x, y)) {
                listener.onExitRequested();
                return true;
            }
            if (page == PAGE_PLANNER) {
                if (hit(rectAddTodo, x, y)) {
                    listener.onTodoAddRequested();
                    return true;
                }
                for (TodoHit t : todoHits) {
                    if (t.del != null && t.del.contains(x, y)) {
                        listener.onTodoDeleteRequested(t.id);
                        return true;
                    }
                }
                for (TodoHit t : todoHits) {
                    if (t.row != null && t.row.contains(x, y)) {
                        listener.onTodoToggleRequested(t.id);
                        return true;
                    }
                }
                if (todos.isEmpty() && rectEmptyAdd != null && rectEmptyAdd.contains(x, y)) {
                    listener.onTodoAddRequested();
                    return true;
                }
            }
        }
        return true;
    }

    /** Slightly generous hit test for E-Ink touch screens. */
    private static boolean hit(RectF r, float x, float y) {
        if (r == null) {
            return false;
        }
        return x >= r.left - 5f && x <= r.right + 5f && y >= r.top - 5f && y <= r.bottom + 5f;
    }

    // ------------------------------------------------------------------
    // Primitive helpers
    // ------------------------------------------------------------------

    private void fillRect(Canvas c, float l, float t, float r, float b, int color) {
        pFill.setColor(color);
        pFill.setStyle(Paint.Style.FILL);
        pFill.setAntiAlias(false);
        c.drawRect(l, t, r, b, pFill);
        pFill.setAntiAlias(true);
    }

    private void strokeRect(Canvas c, float l, float t, float r, float b, float w, int color) {
        pStroke.setColor(color);
        pStroke.setStyle(Paint.Style.STROKE);
        pStroke.setStrokeWidth(w);
        pStroke.setAntiAlias(false);
        pStroke.setStrokeCap(Paint.Cap.BUTT);
        c.drawRect(l, t, r, b, pStroke);
    }

    private void hline(Canvas c, float x1, float x2, float y, float w, int color) {
        pStroke.setColor(color);
        pStroke.setStyle(Paint.Style.STROKE);
        pStroke.setStrokeWidth(w);
        pStroke.setAntiAlias(false);
        pStroke.setStrokeCap(Paint.Cap.BUTT);
        c.drawLine(x1, y, x2, y, pStroke);
    }

    private void vline(Canvas c, float x, float y1, float y2, float w, int color) {
        pStroke.setColor(color);
        pStroke.setStyle(Paint.Style.STROKE);
        pStroke.setStrokeWidth(w);
        pStroke.setAntiAlias(false);
        pStroke.setStrokeCap(Paint.Cap.BUTT);
        c.drawLine(x, y1, x, y2, pStroke);
    }

    private void dashV(Canvas c, float x, float y1, float y2) {
        pStroke.setColor(BLACK);
        pStroke.setStyle(Paint.Style.STROKE);
        pStroke.setStrokeWidth(2f);
        pStroke.setAntiAlias(false);
        pStroke.setStrokeCap(Paint.Cap.BUTT);
        float y = y1;
        while (y < y2) {
            c.drawLine(x, y, x, Math.min(y + 8f, y2), pStroke);
            y += 15f;
        }
    }

    private void text(Canvas c, String s, float x, float baseline, float size, Typeface tf, int color, Paint.Align align) {
        if (s == null) {
            return;
        }
        pText.setColor(color);
        pText.setTextSize(size);
        pText.setTypeface(tf);
        pText.setTextAlign(align);
        pText.setStyle(Paint.Style.FILL);
        pText.setStrikeThruText(false);
        c.drawText(s, x, baseline, pText);
    }

    private void textStrike(Canvas c, String s, float x, float baseline, float size, Typeface tf, int color, Paint.Align align) {
        if (s == null) {
            return;
        }
        pText.setColor(color);
        pText.setTextSize(size);
        pText.setTypeface(tf);
        pText.setTextAlign(align);
        pText.setStyle(Paint.Style.FILL);
        pText.setStrikeThruText(true);
        c.drawText(s, x, baseline, pText);
        pText.setStrikeThruText(false);
    }

    private float textWidth(String s, float size, Typeface tf) {
        if (s == null) {
            return 0f;
        }
        pText.setTextSize(size);
        pText.setTypeface(tf);
        return pText.measureText(s);
    }

    private String ellipsize(String s, float size, Typeface tf, float maxW) {
        if (s == null) {
            return "";
        }
        if (maxW <= 0) {
            return "";
        }
        if (textWidth(s, size, tf) <= maxW) {
            return s;
        }
        return TextUtils.ellipsize(s, buildTextPaint(size, tf), maxW, TextUtils.TruncateAt.END).toString();
    }

    private TextPaint buildTextPaint(float size, Typeface tf) {
        TextPaint p = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        p.setTextSize(size);
        p.setTypeface(tf);
        p.setColor(BLACK);
        return p;
    }

    private String fmtTemp(double v) {
        if (Double.isNaN(v)) {
            return "--°";
        }
        return Math.round(v) + "°";
    }

    private String fmtWon(double v) {
        if (Double.isNaN(v)) {
            return "—";
        }
        return String.format(Locale.US, "%,.2f원", v);
    }

    private String fmtNum(double v, int decimals) {
        if (Double.isNaN(v)) {
            return "—";
        }
        return String.format(Locale.US, "%,." + decimals + "f", v);
    }

    private String fmtPct(double pct) {
        if (Double.isNaN(pct)) {
            return "";
        }
        return String.format(Locale.US, "(%+.2f%%)", pct);
    }

    private void pill(Canvas c, float l, float t, float r, float b, String label, float size, float strokeW) {
        fillRect(c, l, t, r, b, WHITE);
        pStroke.setColor(BLACK);
        pStroke.setStyle(Paint.Style.STROKE);
        pStroke.setStrokeWidth(strokeW);
        pStroke.setAntiAlias(true);
        c.drawRoundRect(new RectF(l, t, r, b), (b - t) / 2f, (b - t) / 2f, pStroke);
        text(c, label, (l + r) / 2f, (t + b) / 2f + size * 0.36f, size, TF_SANS_B, BLACK, Paint.Align.CENTER);
    }

    // ------------------------------------------------------------------
    // Root
    // ------------------------------------------------------------------

    private void drawAll(Canvas c) {
        strokeRect(c, 10, 10, DW - 10, DH - 10, 4, BLACK);
        if (page == PAGE_PLANNER) {
            drawTopBar(c, "일정 · 할 일", plannerSubtitle(), "날씨·지표");
            drawPage1(c);
        } else {
            drawTopBar(c, "부산진구", weatherSubtitle(), "일정·할일");
            drawPage0(c);
        }
        drawFooter(c);
    }

    private String weatherSubtitle() {
        String w = state.weatherAt > 0 ? TimeU.hhmm(state.weatherAt) : "--:--";
        String m = state.marketsAt > 0 ? TimeU.hhmm(state.marketsAt) : "--:--";
        return "날씨 " + w + " · 증시 " + m + (offline ? "" : " · " + netName);
    }

    private String plannerSubtitle() {
        String s;
        if (!state.eventsConfigured) {
            s = "Google Calendar .ics 미연결";
        } else if (state.eventsAt > 0) {
            s = "일정 " + TimeU.hhmm(state.eventsAt) + " 동기화";
        } else {
            s = "일정 불러오는 중";
        }
        return s + (offline ? "" : " · " + netName);
    }

    private void drawTopBar(Canvas c, String title, String subtitle, String toggleLabel) {
        text(c, title, 32, 50, 28, TF_SANS_B, BLACK, Paint.Align.LEFT);
        text(c, ellipsize(subtitle, 18, TF_SANS, 620), 32, 80, 18, TF_SANS, BLACK, Paint.Align.LEFT);

        // v2.1: unmistakable inverted black badge next to the page title while offline / Wi-Fi off
        if (offline) {
            String badge = "Wi-Fi 꺼짐";
            float bw = textWidth(badge, 18, TF_SANS_B) + 30f;
            float bl = 32f + textWidth(title, 28, TF_SANS_B) + 16f;
            float bt = 23f;
            float bb = 59f;
            pFill.setColor(BLACK);
            pFill.setStyle(Paint.Style.FILL);
            pFill.setAntiAlias(true);
            c.drawRoundRect(new RectF(bl, bt, bl + bw, bb), 10f, 10f, pFill);
            text(c, badge, bl + bw / 2f, (bt + bb) / 2f + 18f * 0.36f, 18, TF_SANS_B, WHITE, Paint.Align.CENTER);
        }

        float y1 = 22f, y2 = 78f;
        float right = 1424f;

        rectExit = new RectF(right - 88, y1, right, y2);
        drawButton(c, rectExit, "나가기", false, 20);
        right -= 88 + 6;

        rectSettings = new RectF(right - 74, y1, right, y2);
        drawButton(c, rectSettings, "설정", false, 20);
        right -= 74 + 6;

        rectRefresh = new RectF(right - 108, y1, right, y2);
        drawButton(c, rectRefresh, refreshing ? "받는 중…" : "새로고침", false, 19);
        right -= 108 + 6;

        rectPageToggle = new RectF(right - 122, y1, right, y2);
        drawButton(c, rectPageToggle, toggleLabel, false, 20);
        right -= 122 + 6;

        rectScreen = new RectF(right - 150, y1, right, y2);
        drawButton(c, rectScreen, screenOn ? "화면유지 ON" : "화면유지 OFF", screenOn, 18);
        right -= 150 + 6;

        // Battery icon + "배터리 100%"
        float batLeft = right - 176;
        drawBattery(c, batLeft + 10, (y1 + y2) / 2f);
        String bat = batteryPct >= 0 ? ("배터리 " + batteryPct + "%" + (charging ? "+" : "")) : "배터리 --%";
        text(c, bat, batLeft + 48, y1 + 35, 18, TF_SANS_B, BLACK, Paint.Align.LEFT);

        hline(c, 24, 1424, 94, 3, BLACK);
    }

    private void drawBattery(Canvas c, float x, float cy) {
        strokeRect(c, x, cy - 8, x + 28, cy + 8, 2, BLACK);
        fillRect(c, x + 28, cy - 4, x + 32, cy + 4, BLACK);
        if (batteryPct > 0) {
            int p = Math.min(100, batteryPct);
            float w = Math.max(1f, 22f * p / 100f);
            fillRect(c, x + 3, cy - 5, x + 3 + w, cy + 5, BLACK);
        }
    }

    private void drawButton(Canvas c, RectF r, String label, boolean inverted, float fontSize) {
        if (inverted) {
            fillRect(c, r.left, r.top, r.right, r.bottom, BLACK);
            text(c, label, (r.left + r.right) / 2f, r.top + r.height() / 2f + fontSize * 0.36f,
                    fontSize, TF_SANS_B, WHITE, Paint.Align.CENTER);
        } else {
            fillRect(c, r.left, r.top, r.right, r.bottom, WHITE);
            strokeRect(c, r.left, r.top, r.right, r.bottom, 3, BLACK);
            text(c, label, (r.left + r.right) / 2f, r.top + r.height() / 2f + fontSize * 0.36f,
                    fontSize, TF_SANS_B, BLACK, Paint.Align.CENTER);
        }
    }

    // ------------------------------------------------------------------
    // PAGE 0 — 날씨 · 지표
    // ------------------------------------------------------------------

    private void drawPage0(Canvas c) {
        // ---- Left column ----
        text(c, TimeU.koreanDate(nowMs), 30, 132, 28, TF_SERIF_B, BLACK, Paint.Align.LEFT);
        text(c, TimeU.hhmm(nowMs), 26, 236, 108, TF_MONO_B, BLACK, Paint.Align.LEFT);
        text(c, "일출 " + state.sunrise + "  ·  일몰 " + state.sunset, 30, 270, 21, TF_SANS, BLACK, Paint.Align.LEFT);

        drawWeatherBox0(c);
        drawMarkets(c);

        // ---- Right column ----
        drawMiniCards(c);
        drawHourly(c);
        drawWeekly(c);
    }

    private void drawWeatherBox0(Canvas c) {
        float l = 24, t = 286, r = 540, b = 468;
        strokeRect(c, l, t, r, b, 3, BLACK);
        if (!state.hasWeather) {
            text(c, "날씨를 불러오는 중…", (l + r) / 2f, (t + b) / 2f + 8, 24, TF_SANS, BLACK, Paint.Align.CENTER);
            return;
        }
        drawWeatherIcon(c, 88, 378, 50, Wmo.icon(state.code, state.isDay));

        String tempStr = fmtTemp(state.temp);
        text(c, tempStr, 152, 404, 86, TF_SERIF_B, BLACK, Paint.Align.LEFT);
        float tw = textWidth(tempStr, 86, TF_SERIF_B);
        float tx = 152 + tw + 16;
        if (tx > 340) {
            tx = 340;
        }

        String cond = Wmo.text(state.code);
        text(c, ellipsize(cond, 25, TF_SANS_B, r - 12 - tx), tx, 338, 25, TF_SANS_B, BLACK, Paint.Align.LEFT);
        text(c, "최고 " + fmtTemp(state.tmax) + " · 최저 " + fmtTemp(state.tmin), tx, 372, 18, TF_SANS, BLACK, Paint.Align.LEFT);

        int precip = todayPrecip();
        String feel = "체감 " + fmtTemp(state.feels);
        String pr = precip >= 0 ? ("강수 " + precip + "%") : "강수 --%";
        text(c, feel + " · " + pr, tx, 398, 18, TF_SANS, BLACK, Paint.Align.LEFT);
    }

    private int todayPrecip() {
        if (state.days != null && state.days.size() > 0) {
            return state.days.get(0).precip;
        }
        return -1;
    }

    private void drawMarkets(Canvas c) {
        text(c, "환율 · 주요 지표", 28, 500, 23, TF_SANS_B, BLACK, Paint.Align.LEFT);
        String note = state.hasFx && state.fxDate != null && state.fxDate.length() > 0
                ? "ECB " + state.fxDate.replace("-", ".") + " 기준 · Yahoo" : "ECB · Yahoo";
        text(c, note, 540, 498, 14, TF_SANS, BLACK, Paint.Align.RIGHT);

        float l = 24, t = 512, r = 540, b = 1000;
        strokeRect(c, l, t, r, b, 3, BLACK);

        String[] labels = {"EUR · 유로 1€", "USD · 달러 1$", "JPY · 엔화 100¥", "코스피", "코스닥", "나스닥", "S&P500", "금(oz)", "비트코인"};
        float rowH = (b - t) / 9f;

        for (int i = 0; i < 9; i++) {
            float y = t + i * rowH;
            if (i > 0) {
                hline(c, l + 1, r - 1, y, 1, BLACK);
            }
            float base = y + rowH / 2f + 7f;
            text(c, labels[i], l + 16, base, 19, TF_SANS_B, BLACK, Paint.Align.LEFT);

            if (i == 0) {
                text(c, state.hasFx ? fmtWon(state.eurKrw) : "—", r - 16, base + 1, 22, TF_MONO_B, BLACK, Paint.Align.RIGHT);
            } else if (i == 1) {
                text(c, state.hasFx ? fmtWon(state.usdKrw) : "—", r - 16, base + 1, 22, TF_MONO_B, BLACK, Paint.Align.RIGHT);
            } else if (i == 2) {
                text(c, state.hasFx ? fmtWon(state.jpy100Krw) : "—", r - 16, base + 1, 22, TF_MONO_B, BLACK, Paint.Align.RIGHT);
            } else {
                String key = Markets.KEYS[i - 3];
                String val;
                double v = state.quoteValue(key);
                if (Double.isNaN(v)) {
                    val = "—";
                } else if ("gold".equals(key)) {
                    val = "$" + fmtNum(v, 2);
                } else if ("btc".equals(key)) {
                    val = "$" + fmtNum(v, 0);
                } else {
                    val = fmtNum(v, 2);
                }
                String pct = fmtPct(state.quoteChange(key));
                float pctW = pct.length() > 0 ? textWidth(pct, 17, TF_MONO) : 0f;
                if (pct.length() > 0) {
                    text(c, pct, r - 16, base + 1, 17, TF_MONO, BLACK, Paint.Align.RIGHT);
                }
                text(c, val, r - 16 - (pctW > 0 ? pctW + 8 : 0), base, 21, TF_MONO_B, BLACK, Paint.Align.RIGHT);
            }
        }
    }

    // ------------------------------------------------------------------
    // Page 0 right column: mini cards, hourly, weekly
    // ------------------------------------------------------------------

    private void drawMiniCards(Canvas c) {
        float x0 = 558;
        float totalW = 866;
        float gap = 8;
        float w = (totalW - gap * 4) / 5f;
        float y = 104;
        float h = 104;

        String[] labels = {"미세먼지 PM10", "초미세 PM2.5", "자외선 (최대)", "습도", "풍속"};
        String[] values = new String[5];
        String[] subs = new String[5];
        boolean a = state.hasAir;
        boolean wth = state.hasWeather;

        values[0] = (a && !Double.isNaN(state.pm10)) ? String.valueOf(Math.round(state.pm10)) : "--";
        subs[0] = a ? ("µg/m³ · " + Wmo.pm10Grade(state.pm10)) : "—";
        values[1] = (a && !Double.isNaN(state.pm25)) ? String.valueOf(Math.round(state.pm25)) : "--";
        subs[1] = a ? ("µg/m³ · " + Wmo.pm25Grade(state.pm25)) : "—";

        double uv = !Double.isNaN(state.uvMax) ? state.uvMax : state.uvNow;
        values[2] = Double.isNaN(uv) ? "--" : String.format(Locale.US, "%.1f", uv);
        subs[2] = Double.isNaN(uv) ? "—" : Wmo.uvGrade(uv);

        values[3] = (wth && state.humidity >= 0) ? (state.humidity + "%") : "--";
        subs[3] = "상대습도";

        values[4] = (wth && state.windKmh >= 0) ? String.valueOf(state.windKmh) : "--";
        subs[4] = wth ? ("km/h · " + Wmo.windName(state.windDir)) : "—";

        for (int i = 0; i < 5; i++) {
            float x = x0 + i * (w + gap);
            fillRect(c, x, y, x + w, y + 30, BLACK);
            text(c, labels[i], x + w / 2f, y + 21, 18, TF_SANS_B, WHITE, Paint.Align.CENTER);
            text(c, values[i], x + w / 2f, y + 76, 38, TF_MONO_B, BLACK, Paint.Align.CENTER);
            text(c, ellipsize(subs[i], 17, TF_SANS, w - 8), x + w / 2f, y + 98, 17, TF_SANS, BLACK, Paint.Align.CENTER);
            strokeRect(c, x, y, x + w, y + h, 3, BLACK);
        }
    }

    private void drawHourly(Canvas c) {
        float x0 = 558;
        float x1 = 1424;
        text(c, "시간별 날씨 (3시간 간격)", x0 + 2, 244, 23, TF_SANS_B, BLACK, Paint.Align.LEFT);
        text(c, "아이콘 · 기온 · 강수확률 %", x1, 242, 15, TF_SANS, BLACK, Paint.Align.RIGHT);
        hline(c, x0, x1, 254, 2, BLACK);

        strokeRect(c, x0, 262, x1, 516, 2, BLACK);

        List<DashboardState.HourPoint> pts = state.hours;
        if (pts == null || pts.size() < 2) {
            text(c, "시간별 데이터를 불러오는 중…", (x0 + x1) / 2f, 400, 24, TF_SANS, BLACK, Paint.Align.CENTER);
            return;
        }
        int n = pts.size();
        float chartL = 602f;
        float chartR = 1400f;
        float chartT = 346f;
        float chartB = 446f;
        float iconY = 294f;

        double mn = Double.MAX_VALUE;
        double mx = -Double.MAX_VALUE;
        for (int i = 0; i < n; i++) {
            double t = pts.get(i).temp;
            if (t < mn) mn = t;
            if (t > mx) mx = t;
        }
        double yMin = Math.floor(mn - 0.6);
        double yMax = Math.ceil(mx + 0.6);
        if (yMax - yMin < 2.0) {
            yMax += 1.0;
            yMin -= 1.0;
        }

        // horizontal guide lines (top / mid / bottom) — light gray so the data line stays dominant
        for (int g = 0; g < 3; g++) {
            float yy = chartT + (chartB - chartT) * g / 2f;
            hline(c, chartL - 12, chartR + 12, yy, 1, GRAY);
        }

        float[] xs = new float[n];
        float[] ys = new float[n];
        for (int i = 0; i < n; i++) {
            xs[i] = chartL + (chartR - chartL) * i / (float) (n - 1);
            double t = pts.get(i).temp;
            ys[i] = chartB - (float) ((t - yMin) / (yMax - yMin)) * (chartB - chartT);
        }

        Path path = new Path();
        for (int i = 0; i < n; i++) {
            if (i == 0) {
                path.moveTo(xs[i], ys[i]);
            } else {
                path.lineTo(xs[i], ys[i]);
            }
        }
        pStroke.setColor(BLACK);
        pStroke.setStyle(Paint.Style.STROKE);
        pStroke.setStrokeWidth(4.5f);
        pStroke.setStrokeJoin(Paint.Join.ROUND);
        pStroke.setStrokeCap(Paint.Cap.ROUND);
        pStroke.setAntiAlias(true);
        c.drawPath(path, pStroke);
        pStroke.setStrokeJoin(Paint.Join.MITER);
        pStroke.setStrokeCap(Paint.Cap.BUTT);

        // midnight / day boundary dashed line
        for (int i = 1; i < n; i++) {
            String prev = pts.get(i - 1).time;
            String cur = pts.get(i).time;
            if (prev.length() >= 10 && cur.length() >= 10 && !prev.substring(0, 10).equals(cur.substring(0, 10))) {
                float mid = (xs[i - 1] + xs[i]) / 2f;
                dashV(c, mid, 270f, 508f);
            }
        }

        String curHour = TimeU.format("yyyy-MM-dd'T'HH", nowMs);

        // icons + dots + labels
        for (int i = 0; i < n; i++) {
            DashboardState.HourPoint p = pts.get(i);

            int code = p.code >= 0 ? p.code : state.code;
            drawWeatherIcon(c, xs[i], iconY, 15f, Wmo.icon(code, p.isDay));

            pFill.setColor(WHITE);
            pFill.setStyle(Paint.Style.FILL);
            pFill.setAntiAlias(true);
            c.drawCircle(xs[i], ys[i], 7f, pFill);
            pFill.setColor(BLACK);
            c.drawCircle(xs[i], ys[i], 4.5f, pFill);
            strokeCircle(c, xs[i], ys[i], 7f, 2.2f);

            String tempLbl = Math.round(p.temp) + "°";
            float ty = ys[i] - 14f;
            if (ty < 331f) {
                ty = 331f;
            }
            text(c, tempLbl, xs[i], ty, 20, TF_MONO_B, BLACK, Paint.Align.CENTER);

            String hourLbl;
            if (p.time.length() >= 13 && p.time.substring(0, 13).equals(curHour)) {
                hourLbl = "지금";
            } else if (p.time.length() >= 13) {
                hourLbl = p.time.substring(11, 13) + "시";
            } else {
                hourLbl = "";
            }
            text(c, hourLbl, xs[i], chartB + 28f, 18, TF_MONO_B, BLACK, Paint.Align.CENTER);

            String pr = p.precip + "%";
            text(c, pr, xs[i], chartB + 52f, 15, p.precip >= 50 ? TF_MONO_B : TF_MONO, BLACK, Paint.Align.CENTER);
        }
    }

    private void strokeCircle(Canvas c, float cx, float cy, float r, float w) {
        pStroke.setColor(BLACK);
        pStroke.setStyle(Paint.Style.STROKE);
        pStroke.setStrokeWidth(w);
        pStroke.setAntiAlias(true);
        c.drawCircle(cx, cy, r, pStroke);
    }

    private void drawWeekly(Canvas c) {
        float l = 558, t = 524, r = 1424, b = 1000;
        text(c, "주간 날씨 (7일 예보)", l + 14, 552, 22, TF_SANS_B, BLACK, Paint.Align.LEFT);
        text(c, "막대 = 주간 최저~최고 범위", r - 16, 550, 14, TF_SANS, BLACK, Paint.Align.RIGHT);
        strokeRect(c, l, t, r, b, 3, BLACK);
        hline(c, l + 14, r - 16, 562, 1, GRAY);

        List<DashboardState.DayPoint> days = state.days;
        if (days == null || days.isEmpty()) {
            text(c, "주간 예보를 불러오는 중…", (l + r) / 2f, 760, 24, TF_SANS, BLACK, Paint.Align.CENTER);
            return;
        }

        int n = Math.min(7, days.size());
        double weekMin = Double.MAX_VALUE;
        double weekMax = -Double.MAX_VALUE;
        for (int i = 0; i < n; i++) {
            DashboardState.DayPoint d = days.get(i);
            if (!Double.isNaN(d.tmin) && d.tmin < weekMin) weekMin = d.tmin;
            if (!Double.isNaN(d.tmax) && d.tmax > weekMax) weekMax = d.tmax;
        }
        if (weekMin > weekMax) {
            weekMin = 0;
            weekMax = 1;
        }
        if (weekMax - weekMin < 2.0) {
            weekMax += 1.0;
            weekMin -= 1.0;
        }

        float rowsTop = 566f;
        float rowH = (b - rowsTop) / 7f;
        float labelX = 570f;
        float iconX = 724f;
        float condX = 744f;
        float precipRight = 932f;
        float tminRight = 998f;
        float barL = 1010f;
        float barR = 1352f;
        float tmaxRight = 1408f;

        for (int i = 0; i < n; i++) {
            DashboardState.DayPoint d = days.get(i);
            float top = rowsTop + i * rowH;
            float mid = top + rowH / 2f;
            if (i > 0) {
                hline(c, l + 14, r - 16, top, 1, GRAY);
            }

            long dayMs = TimeU.parseDateOnly(d.date);
            String label;
            if (dayMs <= 0) {
                label = "--";
            } else if (i == 0) {
                label = "오늘 (" + TimeU.md(dayMs) + ")";
            } else {
                label = TimeU.weekday(dayMs) + " (" + TimeU.md(dayMs) + ")";
            }
            text(c, label, labelX, mid + 6, 17, TF_SANS_B, BLACK, Paint.Align.LEFT);

            drawWeatherIcon(c, iconX, mid, 13f, Wmo.icon(d.code, 1));

            String cond = Wmo.shortText(d.code);
            text(c, ellipsize(cond, 17, TF_SANS, precipRight - 70f - condX), condX, mid + 6, 17, TF_SANS, BLACK, Paint.Align.LEFT);

            text(c, "강수 " + d.precip + "%", precipRight, mid + 6, 15, d.precip >= 50 ? TF_MONO_B : TF_MONO, BLACK, Paint.Align.RIGHT);

            text(c, fmtTemp(d.tmin), tminRight, mid + 7, 20, TF_MONO_B, BLACK, Paint.Align.RIGHT);

            // temperature range bar: light gray track + thick solid black bar scaled to the week's min–max
            float trackTop = mid - 4f;
            float trackBot = mid + 4f;
            fillRect(c, barL, trackTop, barR, trackBot, GRAY);
            if (!Double.isNaN(d.tmin) && !Double.isNaN(d.tmax)) {
                float x1 = barL + (float) ((d.tmin - weekMin) / (weekMax - weekMin)) * (barR - barL);
                float x2 = barL + (float) ((d.tmax - weekMin) / (weekMax - weekMin)) * (barR - barL);
                if (x2 < x1) {
                    float tmp = x1;
                    x1 = x2;
                    x2 = tmp;
                }
                if (x2 - x1 < 6f) {
                    float c0 = (x1 + x2) / 2f;
                    x1 = c0 - 3f;
                    x2 = c0 + 3f;
                }
                x1 = Math.max(barL, x1);
                x2 = Math.min(barR, x2);
                fillRect(c, x1, trackTop - 2f, x2, trackBot + 2f, BLACK);
            }

            text(c, fmtTemp(d.tmax), tmaxRight, mid + 7, 20, TF_MONO_B, BLACK, Paint.Align.RIGHT);
        }
    }

    // ------------------------------------------------------------------
    // Weather icons (solid black silhouettes — crisp on E-Ink)
    // ------------------------------------------------------------------

    private void drawWeatherIcon(Canvas c, float cx, float cy, float r, int icon) {
        switch (icon) {
            case Wmo.ICON_SUN:
                drawSun(c, cx, cy, r * 0.95f);
                break;
            case Wmo.ICON_MOON:
                drawMoon(c, cx, cy, r);
                break;
            case Wmo.ICON_PARTLY:
                drawSun(c, cx - r * 0.32f, cy - r * 0.32f, r * 0.62f);
                drawCloud(c, cx + r * 0.08f, cy + r * 0.2f, r * 0.85f);
                break;
            case Wmo.ICON_CLOUD:
                drawCloud(c, cx, cy, r);
                break;
            case Wmo.ICON_FOG:
                drawCloud(c, cx, cy - r * 0.2f, r * 0.85f);
                fogLines(c, cx, cy + r * 0.22f, r);
                break;
            case Wmo.ICON_RAIN:
                drawCloud(c, cx, cy - r * 0.2f, r * 0.85f);
                rainLines(c, cx, cy + r * 0.22f, r);
                break;
            case Wmo.ICON_SNOW:
                drawCloud(c, cx, cy - r * 0.2f, r * 0.85f);
                snowMarks(c, cx, cy + r * 0.3f, r);
                break;
            case Wmo.ICON_THUNDER:
                drawCloud(c, cx, cy - r * 0.22f, r * 0.85f);
                bolt(c, cx, cy + r * 0.18f, r);
                break;
            default:
                drawCloud(c, cx, cy, r);
                break;
        }
    }

    private void drawSun(Canvas c, float cx, float cy, float r) {
        pFill.setColor(BLACK);
        pFill.setStyle(Paint.Style.FILL);
        pFill.setAntiAlias(true);
        c.drawCircle(cx, cy, r * 0.42f, pFill);
        pStroke.setColor(BLACK);
        pStroke.setStyle(Paint.Style.STROKE);
        pStroke.setStrokeWidth(Math.max(3f, r * 0.11f));
        pStroke.setStrokeCap(Paint.Cap.ROUND);
        pStroke.setAntiAlias(true);
        for (int i = 0; i < 8; i++) {
            double a = i * Math.PI / 4.0;
            float cs = (float) Math.cos(a);
            float sn = (float) Math.sin(a);
            c.drawLine(cx + cs * r * 0.58f, cy + sn * r * 0.58f,
                    cx + cs * r * 0.88f, cy + sn * r * 0.88f, pStroke);
        }
        pStroke.setStrokeCap(Paint.Cap.BUTT);
    }

    private void drawMoon(Canvas c, float cx, float cy, float r) {
        pFill.setColor(BLACK);
        pFill.setStyle(Paint.Style.FILL);
        pFill.setAntiAlias(true);
        c.drawCircle(cx - r * 0.05f, cy, r * 0.62f, pFill);
        pFill.setColor(WHITE);
        c.drawCircle(cx + r * 0.22f, cy - r * 0.18f, r * 0.54f, pFill);
        pFill.setColor(BLACK);
        c.drawCircle(cx + r * 0.5f, cy - r * 0.5f, r * 0.06f, pFill);
        c.drawCircle(cx + r * 0.72f, cy - r * 0.15f, r * 0.045f, pFill);
        c.drawCircle(cx + r * 0.42f, cy + r * 0.52f, r * 0.04f, pFill);
    }

    private void drawCloud(Canvas c, float cx, float cy, float r) {
        pFill.setColor(BLACK);
        pFill.setStyle(Paint.Style.FILL);
        pFill.setAntiAlias(true);
        c.drawCircle(cx - r * 0.38f, cy + r * 0.06f, r * 0.3f, pFill);
        c.drawCircle(cx - r * 0.04f, cy - r * 0.12f, r * 0.36f, pFill);
        c.drawCircle(cx + r * 0.3f, cy + r * 0.04f, r * 0.28f, pFill);
        float l = cx - r * 0.62f, t = cy + r * 0.02f, rr = cx + r * 0.58f, b = cy + r * 0.34f;
        c.drawRoundRect(new RectF(l, t, rr, b), r * 0.14f, r * 0.14f, pFill);
    }

    private void fogLines(Canvas c, float cx, float cy, float r) {
        pStroke.setColor(BLACK);
        pStroke.setStyle(Paint.Style.STROKE);
        pStroke.setStrokeWidth(Math.max(3f, r * 0.1f));
        pStroke.setStrokeCap(Paint.Cap.ROUND);
        pStroke.setAntiAlias(true);
        c.drawLine(cx - r * 0.5f, cy + r * 0.1f, cx + r * 0.5f, cy + r * 0.1f, pStroke);
        c.drawLine(cx - r * 0.34f, cy + r * 0.34f, cx + r * 0.38f, cy + r * 0.34f, pStroke);
        c.drawLine(cx - r * 0.48f, cy + r * 0.58f, cx + r * 0.26f, cy + r * 0.58f, pStroke);
        pStroke.setStrokeCap(Paint.Cap.BUTT);
    }

    private void rainLines(Canvas c, float cx, float cy, float r) {
        pStroke.setColor(BLACK);
        pStroke.setStyle(Paint.Style.STROKE);
        pStroke.setStrokeWidth(Math.max(3f, r * 0.1f));
        pStroke.setStrokeCap(Paint.Cap.ROUND);
        pStroke.setAntiAlias(true);
        for (int i = 0; i < 3; i++) {
            float x = cx - r * 0.3f + i * r * 0.3f;
            c.drawLine(x, cy + r * 0.22f, x - r * 0.12f, cy + r * 0.58f, pStroke);
        }
        pStroke.setStrokeCap(Paint.Cap.BUTT);
    }

    private void snowMarks(Canvas c, float cx, float cy, float r) {
        pStroke.setColor(BLACK);
        pStroke.setStyle(Paint.Style.STROKE);
        pStroke.setStrokeWidth(Math.max(2.5f, r * 0.075f));
        pStroke.setStrokeCap(Paint.Cap.ROUND);
        pStroke.setAntiAlias(true);
        float[] xs = {-0.34f, 0f, 0.34f};
        float[] ys = {0.42f, 0.26f, 0.42f};
        for (int i = 0; i < 3; i++) {
            float x = cx + r * xs[i];
            float y = cy + r * ys[i];
            float len = r * 0.12f;
            for (int k = 0; k < 3; k++) {
                double a = k * Math.PI / 3.0;
                float cs = (float) Math.cos(a) * len;
                float sn = (float) Math.sin(a) * len;
                c.drawLine(x - cs, y - sn, x + cs, y + sn, pStroke);
            }
        }
        pStroke.setStrokeCap(Paint.Cap.BUTT);
    }

    private void bolt(Canvas c, float cx, float cy, float r) {
        Path p = new Path();
        p.moveTo(cx + r * 0.06f, cy + r * 0.12f);
        p.lineTo(cx - r * 0.2f, cy + r * 0.44f);
        p.lineTo(cx - r * 0.02f, cy + r * 0.44f);
        p.lineTo(cx - r * 0.12f, cy + r * 0.76f);
        p.lineTo(cx + r * 0.2f, cy + r * 0.36f);
        p.lineTo(cx + r * 0.02f, cy + r * 0.36f);
        p.close();
        pFill.setColor(BLACK);
        pFill.setStyle(Paint.Style.FILL);
        pFill.setAntiAlias(true);
        c.drawPath(p, pFill);
    }

    // ------------------------------------------------------------------
    // PAGE 1 — 일정 · 할 일
    // ------------------------------------------------------------------

    private void drawPage1(Canvas c) {
        // ---- Left column ----
        text(c, TimeU.koreanDate(nowMs), 30, 132, 28, TF_SERIF_B, BLACK, Paint.Align.LEFT);
        text(c, TimeU.hhmm(nowMs), 26, 236, 108, TF_MONO_B, BLACK, Paint.Align.LEFT);
        text(c, "일출 " + state.sunrise + "  ·  일몰 " + state.sunset, 30, 270, 21, TF_SANS, BLACK, Paint.Align.LEFT);

        drawWeatherSummary1(c);
        drawDDay(c);

        // ---- Right column (v2.1): compact 오늘 일정 on top; monthly calendar + 할 일 side by side below ----
        drawTodayCard(c);
        drawMonthCalendar(c);
        drawTodoCard(c);
    }

    private void drawWeatherSummary1(Canvas c) {
        float l = 24, t = 286, r = 540, b = 412;
        strokeRect(c, l, t, r, b, 3, BLACK);

        if (state.hasWeather) {
            drawWeatherIcon(c, 78, 338, 34, Wmo.icon(state.code, state.isDay));
            String tempStr = fmtTemp(state.temp);
            text(c, tempStr, 126, 352, 54, TF_SERIF_B, BLACK, Paint.Align.LEFT);
            float tw = textWidth(tempStr, 54, TF_SERIF_B);
            float tx = 126 + tw + 14;
            if (tx > 320) {
                tx = 320;
            }
            text(c, ellipsize(Wmo.text(state.code), 22, TF_SANS_B, r - 12 - tx), tx, 326, 22, TF_SANS_B, BLACK, Paint.Align.LEFT);
            text(c, "최고 " + fmtTemp(state.tmax) + " / 최저 " + fmtTemp(state.tmin), tx, 354, 17, TF_SANS, BLACK, Paint.Align.LEFT);
        } else {
            text(c, "날씨를 불러오는 중…", 40, 340, 20, TF_SANS, BLACK, Paint.Align.LEFT);
        }

        // pill badges: 미세 / 초미세 / 강수 %
        String b1 = "미세 " + (state.hasAir && !Double.isNaN(state.pm10) ? Wmo.pm10Grade(state.pm10) : "—");
        String b2 = "초미세 " + (state.hasAir && !Double.isNaN(state.pm25) ? Wmo.pm25Grade(state.pm25) : "—");
        int precip = todayPrecip();
        String b3 = "강수 " + (precip >= 0 ? precip + "%" : "—");
        String[] badges = {b1, b2, b3};
        float x = 40;
        float py1 = 370, py2 = 400;
        for (int i = 0; i < badges.length; i++) {
            float w = textWidth(badges[i], 15, TF_SANS_B) + 24;
            if (x + w > r - 8) {
                break;
            }
            pill(c, x, py1, x + w, py2, badges[i], 15, 2f);
            x += w + 8;
        }
    }

    private void drawDDay(Canvas c) {
        float l = 24, t = 424, r = 540, b = 1000;
        strokeRect(c, l, t, r, b, 3, BLACK);
        text(c, "다가오는 D-Day", l + 16, 456, 22, TF_SANS_B, BLACK, Paint.Align.LEFT);
        text(c, "30일 이내", r - 16, 454, 14, TF_SANS, BLACK, Paint.Align.RIGHT);
        hline(c, l + 16, r - 16, 466, 1, GRAY);

        if (!state.eventsConfigured) {
            text(c, "Google Calendar 일정 미연결", l + 16, 512, 19, TF_SANS_B, BLACK, Paint.Align.LEFT);
            text(c, "상단 [설정] → 비공개 iCal 주소(.ics)를", l + 16, 548, 17, TF_SANS, BLACK, Paint.Align.LEFT);
            text(c, "붙여넣고 저장하면 오늘 일정과 다가오는", l + 16, 576, 17, TF_SANS, BLACK, Paint.Align.LEFT);
            text(c, "D-Day가 여기에 자동으로 표시됩니다.", l + 16, 604, 17, TF_SANS, BLACK, Paint.Align.LEFT);
            return;
        }

        List<DashboardState.CalEvent> upcoming = new ArrayList<DashboardState.CalEvent>();
        Set<String> seen = new HashSet<String>();
        for (DashboardState.CalEvent e : state.events) {
            int diff = TimeU.dayDiff(nowMs, e.start);
            if (diff < 0 || diff > 30) {
                continue;
            }
            if (e.end <= nowMs) {
                continue;
            }
            String key = TimeU.format("yyyyMMdd", e.start) + "|" + e.title;
            if (seen.contains(key)) {
                continue;
            }
            seen.add(key);
            upcoming.add(e);
        }

        if (upcoming.isEmpty()) {
            text(c, "앞으로 30일간 등록된 일정이 없습니다.", l + 16, 512, 18, TF_SANS, BLACK, Paint.Align.LEFT);
            return;
        }

        // v2.1: compact 6-row board that fills the card cleanly
        float rowsTop = 472f;
        float rowH = 82f;
        float pillR = r - 14f;
        float pillL = pillR - 76f;
        int max = Math.min(6, upcoming.size());
        for (int i = 0; i < max; i++) {
            DashboardState.CalEvent e = upcoming.get(i);
            float top = rowsTop + i * rowH;
            float cy = top + rowH / 2f;
            if (i > 0) {
                hline(c, l + 16, r - 16, top, 1, GRAY);
            }
            text(c, TimeU.shortDate(e.start), l + 16, cy + 6, 17, TF_SANS, BLACK, Paint.Align.LEFT);
            float titleX = l + 132;
            float titleMax = pillL - 10 - titleX;
            text(c, ellipsize(e.title, 20, TF_SANS_B, titleMax), titleX, cy + 7, 20, TF_SANS_B, BLACK, Paint.Align.LEFT);

            int diff = TimeU.dayDiff(nowMs, e.start);
            String dd = diff <= 0 ? "D-DAY" : ("D-" + diff);
            pill(c, pillL, cy - 18, pillR, cy + 18, dd, 16, 2.5f);
        }
        if (upcoming.size() > max) {
            text(c, "+" + (upcoming.size() - max) + "건 더", r - 16, 990, 13, TF_SANS, BLACK, Paint.Align.RIGHT);
        }
    }

    private void drawTodayCard(Canvas c) {
        // v2.1: compressed height (104..372) so the monthly calendar + 할 일 fit side by side below
        float l = 558, t = 104, r = 1424, b = 372;
        strokeRect(c, l, t, r, b, 3, BLACK);

        List<DashboardState.CalEvent> today = new ArrayList<DashboardState.CalEvent>();
        long todayStart = TimeU.startOfDay(nowMs);
        long tomorrowStart = todayStart + 86400000L;
        for (DashboardState.CalEvent e : state.events) {
            if (e.start < tomorrowStart && e.end > todayStart) {
                today.add(e);
            }
        }

        text(c, "오늘 일정", l + 14, 138, 23, TF_SANS_B, BLACK, Paint.Align.LEFT);
        float tw = textWidth("오늘 일정", 23, TF_SANS_B);
        if (state.eventsConfigured) {
            pill(c, l + 14 + tw + 10, 117, l + 14 + tw + 10 + 54, 145, today.size() + "건", 15, 2f);
        }
        text(c, TimeU.mediumDate(nowMs), r - 14, 138, 16, TF_SANS, BLACK, Paint.Align.RIGHT);
        hline(c, l + 14, r - 14, 152, 2, BLACK);

        if (!state.eventsConfigured) {
            text(c, "Google Calendar 일정 미연결", l + 16, 202, 21, TF_SANS_B, BLACK, Paint.Align.LEFT);
            text(c, "상단 [설정] → Google Calendar 비공개 iCal 주소(.ics)를", l + 16, 238, 17, TF_SANS, BLACK, Paint.Align.LEFT);
            text(c, "붙여넣고 저장하면 오늘 일정이 시간순으로 표시됩니다.", l + 16, 266, 17, TF_SANS, BLACK, Paint.Align.LEFT);
            text(c, "설정 → 내 캘린더 → iCal 비공개 주소 복사", l + 16, 300, 15, TF_SANS, BLACK, Paint.Align.LEFT);
            return;
        }

        if (today.isEmpty()) {
            text(c, "오늘은 등록된 일정이 없습니다.", l + 16, 204, 20, TF_SANS, BLACK, Paint.Align.LEFT);
            if (state.eventsError != null && state.eventsError.length() > 0) {
                text(c, ellipsize("일정 오류: " + state.eventsError, 14, TF_SANS, r - l - 30),
                        l + 14, b - 12, 14, TF_SANS, BLACK, Paint.Align.LEFT);
            }
            return;
        }

        // "다음 일정" = first event today that has not ended yet
        int nextIdx = -1;
        for (int i = 0; i < today.size(); i++) {
            if (today.get(i).end > nowMs) {
                nextIdx = i;
                break;
            }
        }

        float rowsTop = 158f;
        float rowH = 46f;
        int max = Math.min(4, today.size());
        for (int i = 0; i < max; i++) {
            DashboardState.CalEvent e = today.get(i);
            float top = rowsTop + i * rowH;
            if (i > 0) {
                hline(c, l + 14, r - 14, top, 1, GRAY);
            }
            String timeStr;
            if (e.allDay) {
                timeStr = "종일";
            } else if (e.end > e.start) {
                timeStr = TimeU.hhmm(e.start) + " ~ " + TimeU.hhmm(e.end);
            } else {
                timeStr = TimeU.hhmm(e.start);
            }
            text(c, timeStr, l + 16, top + 31, 18, TF_MONO_B, BLACK, Paint.Align.LEFT);

            boolean isNext = (i == nextIdx);
            float pillL = r - 112, pillR = r - 14;
            float titleX = l + 190;
            float titleMax = (isNext ? pillL : r - 14) - 10 - titleX;
            text(c, ellipsize(e.title, 21, TF_SANS_B, titleMax), titleX, top + 32, 21, TF_SANS_B, BLACK, Paint.Align.LEFT);

            if (isNext) {
                pill(c, pillL, top + 7, pillR, top + 39, "다음 일정", 15, 2.5f);
            }
        }
        if (today.size() > max) {
            text(c, "+" + (today.size() - max) + "건 더 있음", r - 16, 366, 13, TF_SANS, BLACK, Paint.Align.RIGHT);
        }
        if (state.eventsError != null && state.eventsError.length() > 0) {
            text(c, ellipsize("일정 오류: " + state.eventsError, 12, TF_SANS, 520),
                    l + 14, 366, 12, TF_SANS, BLACK, Paint.Align.LEFT);
        }
    }

    /** Days (1-based) of the given month that have at least one calendar event. */
    private Set<Integer> monthEventDays(int year, int month0) {
        Set<Integer> days = new HashSet<Integer>();
        for (DashboardState.CalEvent e : state.events) {
            long s = TimeU.startOfDay(e.start);
            long lastMs = e.end > e.start ? e.end - 1 : e.start;
            long last = TimeU.startOfDay(lastMs);
            int guard = 0;
            while (s <= last && guard++ < 62) {
                Calendar d = TimeU.cal(s);
                if (d.get(Calendar.YEAR) == year && d.get(Calendar.MONTH) == month0) {
                    days.add(Integer.valueOf(d.get(Calendar.DAY_OF_MONTH)));
                }
                s += 86400000L; // KST has no DST
            }
        }
        return days;
    }

    /** v2.1: monthly mini calendar — Sun..Sat, today inverted black badge, .ics event days underlined. */
    private void drawMonthCalendar(Canvas c) {
        float l = 558, t = 384, r = 970, b = 1000;
        strokeRect(c, l, t, r, b, 3, BLACK);

        Calendar now = TimeU.cal(nowMs);
        int year = now.get(Calendar.YEAR);
        int month = now.get(Calendar.MONTH);
        int daysInMonth = now.getActualMaximum(Calendar.DAY_OF_MONTH);
        int today = now.get(Calendar.DAY_OF_MONTH);

        // crisp black header bar (the v1 signature)
        fillRect(c, l + 2, t + 2, r - 2, t + 46, BLACK);
        text(c, year + "년 " + (month + 1) + "월", l + 14, t + 33, 23, TF_SANS_B, WHITE, Paint.Align.LEFT);
        String monEn = MONTH_EN[month] + " " + year;
        text(c, monEn, r - 12, t + 31, 15, TF_MONO_B, WHITE, Paint.Align.RIGHT);

        float colW = (r - l) / 7f;
        float headBase = t + 46 + 24;
        for (int i = 0; i < 7; i++) {
            text(c, TimeU.WEEKDAYS[i], l + colW * (i + 0.5f), headBase, 18, TF_SANS_B, BLACK, Paint.Align.CENTER);
        }
        hline(c, l + 1, r - 1, t + 46 + 31, 2, BLACK);

        Set<Integer> eventDays = monthEventDays(year, month);

        Calendar first = (Calendar) now.clone();
        first.set(Calendar.DAY_OF_MONTH, 1);
        int firstDow = first.get(Calendar.DAY_OF_WEEK) - Calendar.SUNDAY;
        int rows = (firstDow + daysInMonth + 6) / 7;

        float gridTop = t + 46 + 33;
        float gridBottom = b - 30;
        float rowH = (gridBottom - gridTop) / rows;

        // subtle light-gray week separators (safe on E-Ink)
        for (int row = 1; row < rows; row++) {
            hline(c, l + 10, r - 10, gridTop + row * rowH, 1, GRAY);
        }

        for (int d = 1; d <= daysInMonth; d++) {
            int idx = firstDow + d - 1;
            int col = idx % 7;
            int row = idx / 7;
            float cx = l + colW * (col + 0.5f);
            float cyMid = gridTop + row * rowH + rowH / 2f;
            boolean hasEv = eventDays.contains(Integer.valueOf(d));
            if (d == today) {
                float hw = 22f, hh = 19f;
                pFill.setColor(BLACK);
                pFill.setStyle(Paint.Style.FILL);
                pFill.setAntiAlias(true);
                c.drawRoundRect(new RectF(cx - hw, cyMid - hh, cx + hw, cyMid + hh), 11f, 11f, pFill);
                text(c, String.valueOf(d), cx, cyMid + 8f, 24, TF_MONO_B, WHITE, Paint.Align.CENTER);
                if (hasEv) {
                    hline(c, cx - 11f, cx + 11f, cyMid + 15f, 2.5f, WHITE);
                }
            } else {
                text(c, String.valueOf(d), cx, cyMid + 8f, 24, TF_MONO_B, BLACK, Paint.Align.CENTER);
                if (hasEv) {
                    hline(c, cx - 12f, cx + 12f, cyMid + 18f, 2.5f, BLACK);
                }
            }
        }

        String legend = state.eventsConfigured
                ? "밑줄 = 일정 있는 날 · 검정 = 오늘"
                : "Google Calendar 일정 미연결";
        text(c, legend, (l + r) / 2f, b - 12, 13, TF_SANS, BLACK, Paint.Align.CENTER);
    }

    private void drawTodoCard(Canvas c) {
        todoHits.clear();
        // v2.1: right sub-card (980..1424) side by side with the monthly calendar
        float l = 980, t = 384, r = 1424, b = 1000;
        strokeRect(c, l, t, r, b, 3, BLACK);

        int done = 0;
        for (DashboardState.TodoItem td : todos) {
            if (td.done) {
                done++;
            }
        }

        text(c, "할 일", l + 14, t + 34, 23, TF_SANS_B, BLACK, Paint.Align.LEFT);
        float tw = textWidth("할 일", 23, TF_SANS_B);
        text(c, "(" + done + "/" + todos.size() + ")", l + 14 + tw + 10, t + 34, 18, TF_MONO_B, BLACK, Paint.Align.LEFT);

        rectAddTodo = new RectF(r - 108, t + 10, r - 14, t + 50);
        drawButton(c, rectAddTodo, "+ 추가", false, 17);
        hline(c, l + 14, r - 14, t + 60, 2, BLACK);

        if (todos.isEmpty()) {
            rectEmptyAdd = new RectF(l + 4, t + 64, r - 4, b - 4);
            text(c, "오른쪽 위 [+ 추가]를 눌러", l + 20, t + 130, 19, TF_SANS, BLACK, Paint.Align.LEFT);
            text(c, "할 일을 적어 보세요.", l + 20, t + 160, 19, TF_SANS, BLACK, Paint.Align.LEFT);
            return;
        }
        rectEmptyAdd = null;

        float rowsTop = t + 64;
        float rowH = 62f;
        int max = Math.min(8, todos.size());
        for (int i = 0; i < max; i++) {
            DashboardState.TodoItem td = todos.get(i);
            float top = rowsTop + i * rowH;
            if (i > 0) {
                hline(c, l + 14, r - 14, top, 1, GRAY);
            }

            // checkbox (28x28)
            float bx1 = l + 16, by1 = top + 17, bx2 = bx1 + 28, by2 = by1 + 28;
            if (td.done) {
                fillRect(c, bx1, by1, bx2, by2, BLACK);
                Path chk = new Path();
                chk.moveTo(bx1 + 6, by1 + 14);
                chk.lineTo(bx1 + 12, by1 + 20);
                chk.lineTo(bx1 + 22, by1 + 8);
                pStroke.setColor(WHITE);
                pStroke.setStyle(Paint.Style.STROKE);
                pStroke.setStrokeWidth(3.2f);
                pStroke.setStrokeCap(Paint.Cap.ROUND);
                pStroke.setStrokeJoin(Paint.Join.ROUND);
                pStroke.setAntiAlias(true);
                c.drawPath(chk, pStroke);
                pStroke.setStrokeCap(Paint.Cap.BUTT);
                pStroke.setStrokeJoin(Paint.Join.MITER);
            } else {
                strokeRect(c, bx1, by1, bx2, by2, 2.5f, BLACK);
            }

            // text
            float textX = l + 56;
            float delLeft = r - 56;
            String shown = ellipsize(td.text, 20, TF_SANS_B, delLeft - 8 - textX);
            if (td.done) {
                textStrike(c, shown, textX, top + 38, 20, TF_SANS_B, BLACK, Paint.Align.LEFT);
            } else {
                text(c, shown, textX, top + 38, 20, TF_SANS_B, BLACK, Paint.Align.LEFT);
            }

            // small × delete button on the right
            float cx = r - 30, cy = top + 31;
            pStroke.setColor(BLACK);
            pStroke.setStyle(Paint.Style.STROKE);
            pStroke.setStrokeWidth(2.5f);
            pStroke.setAntiAlias(true);
            pStroke.setStrokeCap(Paint.Cap.BUTT);
            c.drawLine(cx - 8, cy - 8, cx + 8, cy + 8, pStroke);
            c.drawLine(cx - 8, cy + 8, cx + 8, cy - 8, pStroke);

            TodoHit h = new TodoHit();
            h.id = td.id;
            h.row = new RectF(l + 6, top, delLeft - 2, top + rowH);
            h.del = new RectF(delLeft - 2, top + 3, r - 8, top + rowH - 3);
            todoHits.add(h);
        }
        text(c, "탭=완료 · ×=삭제 · 기기에 자동 저장", l + 14, 988, 12, TF_SANS, BLACK, Paint.Align.LEFT);
        if (todos.size() > max) {
            text(c, "… 앞으로 " + (todos.size() - max) + "개 더 있음", r - 14, 988, 12, TF_SANS, BLACK, Paint.Align.RIGHT);
        }
    }

    // ------------------------------------------------------------------
    // Footer
    // ------------------------------------------------------------------

    private void drawFooter(Canvas c) {
        hline(c, 24, 1424, 1014, 2, BLACK);

        String status;
        if (offline) {
            // v2.1: unmistakable Korean offline / Wi-Fi wake status
            status = (wakeStatus != null && wakeStatus.length() > 0) ? wakeStatus : "Wi-Fi 꺼짐 — 연결하면 자동 갱신";
        } else if (state.lastError != null && state.lastError.length() > 0) {
            status = "! " + state.lastError;
        } else if (state.httpFallback) {
            status = "날씨: HTTP 대체 연결 사용 중";
        } else {
            status = "정상 수신";
        }
        text(c, ellipsize(status, 15, TF_SANS, 430), 28, 1040, 15, offline ? TF_SANS_B : TF_SANS, BLACK, Paint.Align.LEFT);

        String center;
        if (page == PAGE_PLANNER) {
            center = "자동 갱신 " + refreshLabel() + " · Google Calendar iCal";
        } else {
            center = "자동 갱신 " + refreshLabel() + " · Open-Meteo · Frankfurter · Yahoo Finance";
        }
        text(c, center, 724, 1040, 15, TF_SANS, BLACK, Paint.Align.CENTER);
        text(c, "물리키: 양쪽 버튼 = 화면 전환", 1424, 1040, 15, TF_SANS_B, BLACK, Paint.Align.RIGHT);
    }

    private String refreshLabel() {
        if (nextRefreshMs <= 0) {
            return "대기";
        }
        return "다음 " + TimeU.hhmm(nextRefreshMs);
    }
}
