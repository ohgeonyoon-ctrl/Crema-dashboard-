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

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * The whole dashboard is one custom View, drawn in a 1448x1072 design space
 * (Crema Carta Plus landscape, 300 ppi Carta HD panel) and scaled to fit.
 * Black & white only — no gray fills, no animations — so it stays crisp on E-Ink.
 */
public class DashboardView extends View {

    public interface Listener {
        void onRefreshRequested();
        void onSettingsRequested();
        void onKeepScreenToggled();
    }

    private static final float DW = 1448f;
    private static final float DH = 1072f;

    private static final int BLACK = 0xFF000000;
    private static final int WHITE = 0xFFFFFFFF;

    private static final Typeface TF_SANS = Typeface.create("sans-serif", Typeface.NORMAL);
    private static final Typeface TF_SANS_B = Typeface.create("sans-serif", Typeface.BOLD);
    private static final Typeface TF_MONO = Typeface.create("monospace", Typeface.NORMAL);
    private static final Typeface TF_MONO_B = Typeface.create("monospace", Typeface.BOLD);
    private static final Typeface TF_SERIF_B = Typeface.create("serif", Typeface.BOLD);
    private static final Typeface TF_SERIF = Typeface.create("serif", Typeface.NORMAL);

    private final Paint pFill = new Paint();
    private final Paint pStroke = new Paint();
    private final Paint pText = new Paint(Paint.ANTI_ALIAS_FLAG);

    private Listener listener;
    private DashboardState state = new DashboardState();

    private long nowMs = System.currentTimeMillis();
    private long nextRefreshMs = 0L;
    private boolean screenOn = true;
    private boolean refreshing = false;
    private int batteryPct = -1;
    private boolean charging = false;
    private String netName = "—";
    private boolean flashing = false;

    private RectF rectRefresh;
    private RectF rectSettings;
    private RectF rectScreen;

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
        if (action == MotionEvent.ACTION_UP && listener != null) {
            float scale = Math.min(getWidth() / DW, getHeight() / DH);
            float ox = (getWidth() - DW * scale) / 2f;
            float oy = (getHeight() - DH * scale) / 2f;
            float x = (event.getX() - ox) / scale;
            float y = (event.getY() - oy) / scale;
            if (rectScreen != null && rectScreen.contains(x, y)) {
                listener.onKeepScreenToggled();
                return true;
            }
            if (rectRefresh != null && rectRefresh.contains(x, y)) {
                listener.onRefreshRequested();
                return true;
            }
            if (rectSettings != null && rectSettings.contains(x, y)) {
                listener.onSettingsRequested();
                return true;
            }
        }
        return true;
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

    private void hline(Canvas c, float x1, float x2, float y, float w) {
        pStroke.setColor(BLACK);
        pStroke.setStyle(Paint.Style.STROKE);
        pStroke.setStrokeWidth(w);
        pStroke.setAntiAlias(false);
        pStroke.setStrokeCap(Paint.Cap.BUTT);
        c.drawLine(x1, y, x2, y, pStroke);
    }

    private void vline(Canvas c, float x, float y1, float y2, float w) {
        pStroke.setColor(BLACK);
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
        c.drawText(s, x, baseline, pText);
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

    // ------------------------------------------------------------------
    // Layout
    // ------------------------------------------------------------------

    private void drawAll(Canvas c) {
        strokeRect(c, 10, 10, DW - 10, DH - 10, 4, BLACK);
        drawTopBar(c);
        drawLeft(c);
        vline(c, 546, 104, 1008, 2);
        drawRight(c);
        drawFooter(c);
    }

    private void drawTopBar(Canvas c) {
        text(c, state.regionName, 32, 60, 30, TF_SANS_B, BLACK, Paint.Align.LEFT);
        float rw = textWidth(state.regionName, 30, TF_SANS_B);
        String upd = "최근 갱신: " + (state.lastOkMs > 0 ? TimeU.hhmm(state.lastOkMs) : "--:--") + " · " + netName;
        text(c, upd, 32 + rw + 18, 58, 21, TF_SANS, BLACK, Paint.Align.LEFT);

        float right = 1424;
        float y1 = 28, y2 = 78;

        rectSettings = new RectF(right - 84, y1, right, y2);
        drawButton(c, rectSettings, "설정", false);
        right -= 84 + 8;

        rectRefresh = new RectF(right - 124, y1, right, y2);
        drawButton(c, rectRefresh, refreshing ? "받는 중…" : "새로고침", false);
        right -= 124 + 8;

        rectScreen = new RectF(right - 166, y1, right, y2);
        drawButton(c, rectScreen, screenOn ? "화면유지 ON" : "화면유지 OFF", screenOn);
        right -= 166 + 8;

        RectF br = new RectF(right - 158, y1, right, y2);
        strokeRect(c, br.left, br.top, br.right, br.bottom, 3, BLACK);
        String bat = batteryPct >= 0 ? ("배터리 " + batteryPct + "%" + (charging ? "+" : "")) : "배터리 --%";
        text(c, bat, (br.left + br.right) / 2f, y1 + 32, 22, TF_SANS_B, BLACK, Paint.Align.CENTER);

        hline(c, 24, 1424, 94, 3);
    }

    private void drawButton(Canvas c, RectF r, String label, boolean inverted) {
        if (inverted) {
            fillRect(c, r.left, r.top, r.right, r.bottom, BLACK);
            text(c, label, (r.left + r.right) / 2f, r.top + 33, 22, TF_SANS_B, WHITE, Paint.Align.CENTER);
        } else {
            fillRect(c, r.left, r.top, r.right, r.bottom, WHITE);
            strokeRect(c, r.left, r.top, r.right, r.bottom, 3, BLACK);
            text(c, label, (r.left + r.right) / 2f, r.top + 33, 22, TF_SANS_B, BLACK, Paint.Align.CENTER);
        }
    }

    // ------------------------------------------------------------------
    // Left column: date, clock, weather, exchange rates
    // ------------------------------------------------------------------

    private void drawLeft(Canvas c) {
        text(c, TimeU.koreanDate(nowMs), 30, 136, 30, TF_SERIF_B, BLACK, Paint.Align.LEFT);
        text(c, TimeU.hhmm(nowMs), 26, 254, 122, TF_MONO_B, BLACK, Paint.Align.LEFT);
        text(c, "일출 " + state.sunrise + "   ·   일몰 " + state.sunset, 30, 294, 23, TF_SANS, BLACK, Paint.Align.LEFT);

        drawWeatherBlock(c);

        hline(c, 28, 538, 486, 2);

        drawFx(c);
    }

    private void drawWeatherBlock(Canvas c) {
        if (!state.hasWeather) {
            text(c, "날씨를 불러오는 중…", 30, 400, 28, TF_SANS, BLACK, Paint.Align.LEFT);
            return;
        }
        drawWeatherIcon(c, 100, 390, 62, Wmo.icon(state.code, state.isDay));

        String t = fmtTemp(state.temp);
        text(c, t, 184, 414, 98, TF_SERIF_B, BLACK, Paint.Align.LEFT);
        float tw = textWidth(t, 98, TF_SERIF_B);
        float tx = 184 + tw + 16;
        if (tx > 370) {
            tx = 370;
        }

        String cond = Wmo.text(state.code);
        text(c, ellipsize(cond, 30, TF_SANS_B, 538 - tx), tx, 350, 30, TF_SANS_B, BLACK, Paint.Align.LEFT);
        text(c, "체감 " + fmtTemp(state.feels), tx, 390, 22, TF_SANS, BLACK, Paint.Align.LEFT);
        text(c, "최저 " + fmtTemp(state.tmin) + " 최고 " + fmtTemp(state.tmax), tx, 422, 20, TF_SANS, BLACK, Paint.Align.LEFT);
    }

    private void drawFx(Canvas c) {
        text(c, "오늘의 환율 (매매기준)", 28, 524, 24, TF_SANS_B, BLACK, Paint.Align.LEFT);
        String dateStr = (state.hasFx && state.fxDate.length() > 0)
                ? state.fxDate.replace("-", ".") + " 기준" : "";
        text(c, dateStr, 538, 522, 18, TF_SANS, BLACK, Paint.Align.RIGHT);

        float top = 540;
        float rowH = 134;
        float gap = 10;
        drawFxRow(c, top, "EUR · 유로 1€", "1유로", state.hasFx ? fmtWon(state.eurKrw) : "—");
        drawFxRow(c, top + (rowH + gap), "USD · 달러 1$", "1달러", state.hasFx ? fmtWon(state.usdKrw) : "—");
        drawFxRow(c, top + 2 * (rowH + gap), "JPY · 엔화 100¥", "100엔", state.hasFx ? fmtWon(state.jpy100Krw) : "—");

        float by = top + 3 * rowH + 2 * gap + 28; // 990
        text(c, "출처: Frankfurter (ECB 기준환율)", 28, by, 17, TF_SANS, BLACK, Paint.Align.LEFT);
        String nxt = nextRefreshMs > 0 ? TimeU.hhmm(nextRefreshMs) : "--:--";
        text(c, "다음 자동 갱신 " + nxt, 538, by, 17, TF_SANS, BLACK, Paint.Align.RIGHT);
    }

    private void drawFxRow(Canvas c, float top, String label, String sub, String value) {
        float l = 28, r = 538, t = top, b = top + 134;
        fillRect(c, l, t, r, b, WHITE);
        strokeRect(c, l, t, r, b, 3, BLACK);
        text(c, label, l + 16, t + 46, 27, TF_SANS_B, BLACK, Paint.Align.LEFT);
        text(c, sub, l + 16, t + 76, 18, TF_SANS, BLACK, Paint.Align.LEFT);
        text(c, value, r - 16, t + 116, 40, TF_MONO_B, BLACK, Paint.Align.RIGHT);
    }

    // ------------------------------------------------------------------
    // Weather icon (solid black silhouettes — crisp on E-Ink)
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
        pStroke.setStrokeWidth(Math.max(4f, r * 0.11f));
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
        pStroke.setStrokeWidth(Math.max(4f, r * 0.1f));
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
        pStroke.setStrokeWidth(Math.max(4f, r * 0.1f));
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
        pStroke.setStrokeWidth(Math.max(3f, r * 0.075f));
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
    // Right column
    // ------------------------------------------------------------------

    private void drawRight(Canvas c) {
        drawMiniCards(c);
        drawHourly(c);
        drawBottom(c);
    }

    private void drawMiniCards(Canvas c) {
        float x0 = 558;
        float totalW = 864;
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
        text(c, "시간별 날씨 (3시간 간격)", x0 + 2, 244, 24, TF_SANS_B, BLACK, Paint.Align.LEFT);
        text(c, "숫자 = 기온 · 아래 % = 강수확률", x1, 242, 17, TF_SANS, BLACK, Paint.Align.RIGHT);
        hline(c, x0, x1, 254, 2);

        List<DashboardState.HourPoint> pts = state.hours;
        if (pts == null || pts.size() < 2) {
            text(c, "시간별 데이터를 불러오는 중…", (x0 + x1) / 2f, 420, 24, TF_SANS, BLACK, Paint.Align.CENTER);
            return;
        }
        int n = pts.size();
        float chartL = 600f;
        float chartR = 1402f;
        float chartT = 312f;
        float chartB = 510f;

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

        // horizontal guide lines (top / mid / bottom)
        for (int g = 0; g < 3; g++) {
            float yy = chartT + (chartB - chartT) * g / 2f;
            hline(c, chartL, chartR, yy, 1);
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

        // day boundary markers
        for (int i = 1; i < n; i++) {
            String prev = pts.get(i - 1).time;
            String cur = pts.get(i).time;
            if (prev.length() >= 10 && cur.length() >= 10 && !prev.substring(0, 10).equals(cur.substring(0, 10))) {
                float mid = (xs[i - 1] + xs[i]) / 2f;
                dashV(c, mid, chartT - 8f, chartB + 58f);
                long dayMs = TimeU.parseApiTime(cur);
                String lbl = dayMs > 0 ? TimeU.shortDate(dayMs) : cur.substring(5, 10);
                text(c, lbl, mid, chartB + 78f, 16, TF_SANS_B, BLACK, Paint.Align.CENTER);
            }
        }

        // dots + labels
        for (int i = 0; i < n; i++) {
            DashboardState.HourPoint p = pts.get(i);
            pFill.setColor(WHITE);
            pFill.setStyle(Paint.Style.FILL);
            pFill.setAntiAlias(true);
            c.drawCircle(xs[i], ys[i], 8f, pFill);
            pFill.setColor(BLACK);
            c.drawCircle(xs[i], ys[i], 5.5f, pFill);
            strokeCircle(c, xs[i], ys[i], 8f, 2.5f);

            String tempLbl = Math.round(p.temp) + "°";
            float ty = ys[i] - 16f;
            if (ty < chartT - 2f) {
                ty = chartT - 2f;
            }
            text(c, tempLbl, xs[i], ty, 21, TF_MONO_B, BLACK, Paint.Align.CENTER);

            String hourLbl = p.time.length() >= 13 ? (p.time.substring(11, 13) + "시") : "";
            text(c, hourLbl, xs[i], chartB + 30f, 19, TF_MONO_B, BLACK, Paint.Align.CENTER);

            String pr = p.precip + "%";
            text(c, pr, xs[i], chartB + 54f, 16, p.precip >= 50 ? TF_MONO_B : TF_MONO, BLACK, Paint.Align.CENTER);
        }
    }

    private void strokeCircle(Canvas c, float cx, float cy, float r, float w) {
        pStroke.setColor(BLACK);
        pStroke.setStyle(Paint.Style.STROKE);
        pStroke.setStrokeWidth(w);
        pStroke.setAntiAlias(true);
        c.drawCircle(cx, cy, r, pStroke);
    }

    // ------------------------------------------------------------------
    // Bottom panel: mini calendar + events
    // ------------------------------------------------------------------

    private void drawBottom(Canvas c) {
        drawCalendar(c);
        vline(c, 970, 610, 1004, 2);
        drawEvents(c, 982, 1424);
    }

    private void drawCalendar(Canvas c) {
        float x0 = 558f;
        float x1 = 954f;
        float y = 610f;
        fillRect(c, x0, y, x1, y + 46, BLACK);

        Calendar now = TimeU.cal(nowMs);
        int year = now.get(Calendar.YEAR);
        int month = now.get(Calendar.MONTH);
        text(c, year + "년 " + (month + 1) + "월", x0 + 14, y + 32, 24, TF_SANS_B, WHITE, Paint.Align.LEFT);
        String monthEn = new SimpleDateFormat("MMMM", Locale.US).format(new Date(nowMs)).toUpperCase(Locale.US);
        text(c, monthEn, x1 - 12, y + 31, 18, TF_MONO_B, WHITE, Paint.Align.RIGHT);

        float colW = (x1 - x0) / 7f;
        float headY = y + 46 + 28;
        String[] wd = {"일", "월", "화", "수", "목", "금", "토"};
        for (int i = 0; i < 7; i++) {
            text(c, wd[i], x0 + colW * (i + 0.5f), headY, 18, TF_SANS_B, BLACK, Paint.Align.CENTER);
        }
        float lineY = headY + 8;
        hline(c, x0, x1, lineY, 2);

        Calendar first = (Calendar) now.clone();
        first.set(Calendar.DAY_OF_MONTH, 1);
        int firstDow = first.get(Calendar.DAY_OF_WEEK) - Calendar.SUNDAY;
        int daysInMonth = now.getActualMaximum(Calendar.DAY_OF_MONTH);
        int rows = (firstDow + daysInMonth + 6) / 7;

        float gridTop = lineY + 4;
        float rowH = 46f;
        float avail = 1004f - gridTop;
        if (rows * rowH > avail) {
            rowH = avail / rows;
        }

        Set<Integer> eventDays = new HashSet<Integer>();
        for (DashboardState.CalEvent e : state.events) {
            Calendar ec = TimeU.cal(e.start);
            if (ec.get(Calendar.YEAR) == year && ec.get(Calendar.MONTH) == month) {
                eventDays.add(Integer.valueOf(ec.get(Calendar.DAY_OF_MONTH)));
            }
        }

        int today = now.get(Calendar.DAY_OF_MONTH);
        for (int d = 1; d <= daysInMonth; d++) {
            int idx = firstDow + d - 1;
            int row = idx / 7;
            int col = idx % 7;
            float cx = x0 + colW * (col + 0.5f);
            float top = gridTop + row * rowH;
            float cyMid = top + rowH * 0.5f;
            if (d == today) {
                float half = rowH * 0.42f;
                pFill.setColor(BLACK);
                pFill.setStyle(Paint.Style.FILL);
                pFill.setAntiAlias(true);
                c.drawRoundRect(new RectF(cx - 21f, cyMid - half, cx + 21f, cyMid + half), 10f, 10f, pFill);
                text(c, String.valueOf(d), cx, cyMid + 9f, 24, TF_MONO_B, WHITE, Paint.Align.CENTER);
            } else {
                text(c, String.valueOf(d), cx, cyMid + 9f, 24, TF_MONO_B, BLACK, Paint.Align.CENTER);
                if (eventDays.contains(Integer.valueOf(d))) {
                    hline(c, cx - 12f, cx + 12f, top + rowH - 4f, 2.5f);
                }
            }
        }
    }

    private void drawEvents(Canvas c, float x0, float x1) {
        text(c, "오늘 · 다가오는 일정", x0, 642, 24, TF_SANS_B, BLACK, Paint.Align.LEFT);
        float y0 = 660f;

        if (!state.eventsConfigured) {
            strokeRect(c, x0, y0, x1, y0 + 196, 3, BLACK);
            text(c, "Google Calendar 일정 미연결", x0 + 14, y0 + 40, 20, TF_SANS_B, BLACK, Paint.Align.LEFT);
            text(c, "오른쪽 위 [설정] → 비공개 iCal 주소(.ics)를", x0 + 14, y0 + 80, 18, TF_SANS, BLACK, Paint.Align.LEFT);
            text(c, "붙여넣고 저장하면 오늘 일정과 다가오는 일정이", x0 + 14, y0 + 110, 18, TF_SANS, BLACK, Paint.Align.LEFT);
            text(c, "여기에 자동으로 표시됩니다.", x0 + 14, y0 + 140, 18, TF_SANS, BLACK, Paint.Align.LEFT);
            text(c, "설정 → 내 캘린더 → iCal 비공개 주소 복사", x0 + 14, y0 + 174, 15, TF_SANS, BLACK, Paint.Align.LEFT);
            return;
        }

        long todayStart = TimeU.startOfDay(nowMs);
        long tomorrowStart = todayStart + 86400000L;
        List<DashboardState.CalEvent> today = new ArrayList<DashboardState.CalEvent>();
        List<DashboardState.CalEvent> upcoming = new ArrayList<DashboardState.CalEvent>();
        for (DashboardState.CalEvent e : state.events) {
            if (e.start < tomorrowStart && e.end > todayStart) {
                today.add(e);
            } else if (e.start >= tomorrowStart) {
                upcoming.add(e);
            }
        }

        float cur = y0;
        int shown = 0;
        for (DashboardState.CalEvent e : today) {
            if (shown >= 2) {
                break;
            }
            drawTodayRow(c, x0, x1, cur, e);
            cur += 56f;
            shown++;
        }
        for (DashboardState.CalEvent e : upcoming) {
            if (cur + 46f > 1002f || shown >= 5) {
                break;
            }
            drawUpcomingRow(c, x0, x1, cur, e);
            cur += 52f;
            shown++;
        }

        if (shown == 0) {
            strokeRect(c, x0, y0, x1, y0 + 96, 3, BLACK);
            text(c, "다가오는 3주간 등록된 일정이 없습니다.", x0 + 14, y0 + 54, 19, TF_SANS, BLACK, Paint.Align.LEFT);
        }
        if (state.eventsError != null && state.eventsError.length() > 0) {
            text(c, ellipsize("일정 오류: " + state.eventsError, 15, TF_SANS, x1 - x0),
                    x0, 1000, 15, TF_SANS, BLACK, Paint.Align.LEFT);
        }
    }

    private void drawTodayRow(Canvas c, float x0, float x1, float y, DashboardState.CalEvent e) {
        fillRect(c, x0, y, x1, y + 50, BLACK);
        String time = e.allDay ? "오늘 종일" : ("오늘 " + TimeU.hhmm(e.start));
        text(c, time, x0 + 10, y + 32, 21, TF_MONO_B, WHITE, Paint.Align.LEFT);
        float titleX = x0 + 150;
        String title = ellipsize(e.title, 23, TF_SANS_B, x1 - titleX - 10);
        text(c, title, titleX, y + 33, 23, TF_SANS_B, WHITE, Paint.Align.LEFT);
    }

    private void drawUpcomingRow(Canvas c, float x0, float x1, float y, DashboardState.CalEvent e) {
        strokeRect(c, x0, y, x1, y + 46, 3, BLACK);
        text(c, TimeU.shortDate(e.start), x0 + 10, y + 31, 19, TF_SANS_B, BLACK, Paint.Align.LEFT);
        int diff = TimeU.dayDiff(nowMs, e.start);
        String dd = diff > 0 ? ("D-" + diff) : "D-DAY";
        text(c, dd, x1 - 10, y + 31, 19, TF_MONO_B, BLACK, Paint.Align.RIGHT);
        float titleX = x0 + 136;
        float titleMax = (x1 - 62) - titleX;
        String title = ellipsize(e.title, 21, TF_SANS_B, titleMax);
        text(c, title, titleX, y + 31, 21, TF_SANS_B, BLACK, Paint.Align.LEFT);
    }

    // ------------------------------------------------------------------
    // Footer
    // ------------------------------------------------------------------

    private void drawFooter(Canvas c) {
        hline(c, 24, 1424, 1014, 2);

        String status;
        if (state.lastError != null && state.lastError.length() > 0) {
            status = "! " + state.lastError;
        } else if (state.httpFallback) {
            status = "날씨: HTTP 대체 연결 사용 중";
        } else {
            status = "정상 수신";
        }
        text(c, ellipsize(status, 16, TF_SANS, 420), 28, 1040, 16, TF_SANS, BLACK, Paint.Align.LEFT);
        text(c, "Open-Meteo · Frankfurter · Google Calendar iCal", 724, 1040, 17, TF_SANS, BLACK, Paint.Align.CENTER);
        text(c, "크레마 카르타 플러스 1448×1072", 1424, 1040, 15, TF_SANS, BLACK, Paint.Align.RIGHT);
    }
}
