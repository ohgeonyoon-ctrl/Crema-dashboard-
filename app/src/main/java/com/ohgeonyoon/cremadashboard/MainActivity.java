package com.ohgeonyoon.cremadashboard;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.Typeface;
import android.net.ConnectivityManager;
import android.net.NetworkInfo;
import android.net.wifi.WifiManager;
import android.os.BatteryManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.InputType;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.WindowManager;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * E-Ink dashboard v2.1 for Crema Carta Plus (CREMA0650L, Android 4.2.2 / API 17, 1448x1072 landscape).
 * Two pages: 0 = 날씨·지표, 1 = 일정·할 일 (v2.1: monthly calendar + compact today/to-do).
 * Both side page keys toggle the page.
 * Talks to Open-Meteo (weather + air quality), Frankfurter (exchange rates),
 * Yahoo Finance (market quotes, with Naver/Coinbase fallback for API 17 TLS)
 * and an optional Google Calendar iCal (.ics) secret URL. No third-party libraries.
 * v2.1 adds: event-driven Wi-Fi status monitor ([Wi-Fi 꺼짐] badge + quiet refresh on reconnect)
 * and an optional gentle Wi-Fi wake when a refresh runs while Wi-Fi is off (never turns it off).
 */
public class MainActivity extends Activity implements DashboardView.Listener {

    private static final String PREFS = "crema_dash";
    private static final String K_REFRESH = "refreshMin";
    private static final String K_ICS = "icsUrl";
    private static final String K_SCREEN = "screenOn";
    private static final String K_CLEAN = "flashClean";
    private static final String K_STATE = "stateJson";
    private static final String K_EVENTS_URL = "eventsUrl";
    private static final String K_EVENTS_AT = "eventsAt";
    private static final String K_TODOS = "todosJson";
    private static final String K_PAGE = "page";
    private static final String K_AUTO_WAKE_WIFI = "autoWakeWifi";

    /** FX and market quotes are reused for 30 minutes unless the user taps 새로고침. */
    private static final long QUOTE_CACHE_MS = 30L * 60000L;
    /** Calendar .ics is re-read at most every 10 minutes. */
    private static final long ICS_CACHE_MS = 10L * 60000L;
    /** Hardware page-key bounce guard. */
    private static final long KEY_DEBOUNCE_MS = 250L;
    private static final long FLASH_INTERVAL_MS = 30L * 60000L;
    /** v2.1: wait for the reconnected network to settle before the quiet refresh. */
    private static final long RECONNECT_SETTLE_MS = 3000L;
    /** v2.1: data older than this counts as stale for the reconnect refresh. */
    private static final long RECONNECT_STALE_MS = 10L * 60000L;
    /** v2.1: max time a refresh waits for a woken Wi-Fi to connect. */
    private static final long WIFI_WAKE_TIMEOUT_MS = 12000L;

    private DashboardView view;
    private SharedPreferences prefs;
    private DashboardState state = new DashboardState();
    private final Handler handler = new Handler(Looper.getMainLooper());
    private ExecutorService executor;

    private boolean refreshing = false;
    private boolean resumed = false;

    private int refreshMin = 30;
    private String icsUrl = "";
    private boolean screenOn = true;
    private boolean flashClean = false;

    private long lastAttemptMs = 0L;
    private long lastCleanMs = 0L;
    private long lastDrawnMinute = -1L;
    private long lastKeyDownMs = 0L;
    private int batteryPct = -1;
    private boolean charging = false;
    private String netName = "";
    private boolean netOnline = true;
    private boolean netKnown = false;
    private boolean autoWakeWifi = true;
    private String wakeStatus = "";

    private int page = DashboardView.PAGE_WEATHER;
    private List<DashboardState.TodoItem> todos = new ArrayList<DashboardState.TodoItem>();

    /** v2.1: event-driven Wi-Fi status monitor (no polling timer, no battery cost). */
    private final BroadcastReceiver networkReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            refreshConnectivity(true);
        }
    };

    /** v2.1: one quiet refresh ~3s after offline -> online, only if data is stale or missing. */
    private final Runnable reconnectRefreshRunnable = new Runnable() {
        @Override
        public void run() {
            if (!resumed || refreshing || executor == null) {
                return;
            }
            if (!isNetworkOnline()) {
                return;
            }
            long now = System.currentTimeMillis();
            boolean stale = state.lastOkMs <= 0L || now - state.lastOkMs > RECONNECT_STALE_MS;
            boolean missing = !state.hasWeather
                    || state.days == null || state.days.isEmpty()
                    || state.quotes == null || state.quotes.isEmpty()
                    || (state.eventsConfigured && state.eventsAt <= 0L);
            if (stale || missing) {
                requestRefresh(false);
            }
        }
    };

    private final Runnable minuteTick = new Runnable() {
        @Override
        public void run() {
            long now = System.currentTimeMillis();
            // v2.1: re-check connectivity each minute; redraws only if it actually changed.
            refreshConnectivity(true);
            // Power saving: only redraw when the displayed minute actually changes.
            long minute = now / 60000L;
            if (minute != lastDrawnMinute) {
                lastDrawnMinute = minute;
                view.setNow(now, nextRefreshMs());
                view.invalidate();
            }
            if (resumed) {
                scheduleMinute();
            }
            long interval = refreshMin * 60000L;
            if (!refreshing && now - lastAttemptMs >= interval) {
                requestRefresh(false);
            }
            if (flashClean && now - lastCleanMs >= FLASH_INTERVAL_MS) {
                lastCleanMs = now;
                view.flashClean();
            }
        }
    };

    private final BroadcastReceiver batteryReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (intent == null) {
                return;
            }
            int level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
            int scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, -1);
            int status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1);
            boolean nowCharging = status == BatteryManager.BATTERY_STATUS_CHARGING
                    || status == BatteryManager.BATTERY_STATUS_FULL;
            int newPct = batteryPct;
            if (level >= 0 && scale > 0) {
                newPct = Math.round(level * 100f / scale);
            }
            boolean changed = (newPct != batteryPct) || (nowCharging != charging);
            batteryPct = newPct;
            charging = nowCharging;
            if (changed && view != null) {
                view.setBattery(batteryPct, charging);
                view.invalidate();
            }
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        prefs = getSharedPreferences(PREFS, MODE_PRIVATE);
        refreshMin = prefs.getInt(K_REFRESH, 30);
        icsUrl = prefs.getString(K_ICS, "");
        screenOn = prefs.getBoolean(K_SCREEN, true);
        flashClean = prefs.getBoolean(K_CLEAN, false);
        autoWakeWifi = prefs.getBoolean(K_AUTO_WAKE_WIFI, true);
        page = prefs.getInt(K_PAGE, DashboardView.PAGE_WEATHER);
        if (page != DashboardView.PAGE_WEATHER && page != DashboardView.PAGE_PLANNER) {
            page = DashboardView.PAGE_WEATHER;
        }
        todos = DashboardState.todosFromJson(prefs.getString(K_TODOS, ""));
        lastCleanMs = System.currentTimeMillis();

        state = DashboardState.fromJson(prefs.getString(K_STATE, ""));
        state.eventsConfigured = icsUrl.trim().length() > 0;

        Net.init(this);
        executor = Executors.newSingleThreadExecutor();

        view = new DashboardView(this);
        view.setListener(this);
        view.setState(state);
        view.setTodos(todos);
        view.setPage(page);
        view.setScreenOn(screenOn);
        view.setRefreshing(false);
        view.setNow(System.currentTimeMillis(), 0L);
        setContentView(view);

        applyScreenOn();
        refreshConnectivity(false);
        scheduleMinute();
        // Draw the cached dashboard immediately, then refresh from the network.
        requestRefresh(false);
    }

    @Override
    protected void onResume() {
        super.onResume();
        resumed = true;
        lastDrawnMinute = -1L;
        try {
            Intent sticky = registerReceiver(batteryReceiver, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
            if (sticky != null) {
                batteryReceiver.onReceive(this, sticky);
            }
        } catch (Throwable ignored) {
        }
        // v2.1: event-driven Wi-Fi/network monitor (registered only while the screen is on)
        try {
            registerReceiver(networkReceiver, new IntentFilter(ConnectivityManager.CONNECTIVITY_ACTION));
        } catch (Throwable ignored) {
        }
        refreshConnectivity(true);
        long now = System.currentTimeMillis();
        view.setNow(now, nextRefreshMs());
        view.invalidate();
        scheduleMinute();
        // If the screen was off long enough that the interval has passed, refresh right away.
        if (!refreshing && lastAttemptMs > 0L && now - lastAttemptMs >= refreshMin * 60000L) {
            requestRefresh(false);
        }
    }

    @Override
    protected void onPause() {
        resumed = false;
        // Power saving: no timer callbacks keep firing while the screen is not shown.
        handler.removeCallbacks(minuteTick);
        handler.removeCallbacks(reconnectRefreshRunnable);
        try {
            unregisterReceiver(batteryReceiver);
        } catch (Throwable ignored) {
        }
        try {
            unregisterReceiver(networkReceiver);
        } catch (Throwable ignored) {
        }
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        handler.removeCallbacksAndMessages(null);
        if (executor != null) {
            executor.shutdownNow();
            executor = null;
        }
        super.onDestroy();
    }

    // ------------------------------------------------------------------
    // Physical keys: BOTH side page keys (whichever keycode the firmware sends) toggle the page.
    // ------------------------------------------------------------------

    private static boolean isPageKey(int keyCode) {
        return keyCode == KeyEvent.KEYCODE_PAGE_UP
                || keyCode == KeyEvent.KEYCODE_PAGE_DOWN
                || keyCode == KeyEvent.KEYCODE_VOLUME_UP
                || keyCode == KeyEvent.KEYCODE_VOLUME_DOWN
                || keyCode == KeyEvent.KEYCODE_DPAD_LEFT
                || keyCode == KeyEvent.KEYCODE_DPAD_RIGHT
                || keyCode == KeyEvent.KEYCODE_DPAD_UP
                || keyCode == KeyEvent.KEYCODE_DPAD_DOWN
                || keyCode == KeyEvent.KEYCODE_DPAD_CENTER
                || keyCode == KeyEvent.KEYCODE_MEDIA_PREVIOUS
                || keyCode == KeyEvent.KEYCODE_MEDIA_NEXT
                || keyCode == KeyEvent.KEYCODE_F11
                || keyCode == KeyEvent.KEYCODE_F12;
    }

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (isPageKey(keyCode)) {
            if (event != null && event.getRepeatCount() > 0) {
                return true; // swallow auto-repeat
            }
            long now = SystemClock.uptimeMillis();
            if (now - lastKeyDownMs < KEY_DEBOUNCE_MS) {
                return true; // bounce guard
            }
            lastKeyDownMs = now;
            togglePage();
            return true;
        }
        return super.onKeyDown(keyCode, event);
    }

    @Override
    public boolean onKeyUp(int keyCode, KeyEvent event) {
        if (isPageKey(keyCode)) {
            return true;
        }
        return super.onKeyUp(keyCode, event);
    }

    /** Switches between Page 0 and Page 1 from cache only — no network access. */
    private void togglePage() {
        page = (page == DashboardView.PAGE_WEATHER) ? DashboardView.PAGE_PLANNER : DashboardView.PAGE_WEATHER;
        prefs.edit().putInt(K_PAGE, page).apply();
        view.setPage(page);
        view.setNow(System.currentTimeMillis(), nextRefreshMs());
        view.invalidate();
    }

    private void scheduleMinute() {
        long now = System.currentTimeMillis();
        long delay = 60000L - (now % 60000L) + 80L;
        handler.removeCallbacks(minuteTick);
        handler.postDelayed(minuteTick, delay);
    }

    private long nextRefreshMs() {
        if (lastAttemptMs <= 0L) {
            return 0L;
        }
        return lastAttemptMs + refreshMin * 60000L;
    }

    private void applyScreenOn() {
        if (screenOn) {
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        } else {
            getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        }
    }

    private String computeNetName() {
        String n = "오프라인";
        try {
            ConnectivityManager cm = (ConnectivityManager) getSystemService(Context.CONNECTIVITY_SERVICE);
            if (cm != null) {
                NetworkInfo wifi = cm.getNetworkInfo(ConnectivityManager.TYPE_WIFI);
                NetworkInfo mobile = cm.getNetworkInfo(ConnectivityManager.TYPE_MOBILE);
                NetworkInfo active = cm.getActiveNetworkInfo();
                if (wifi != null && wifi.isConnected()) {
                    n = "Wi-Fi";
                } else if (active != null && active.isConnected()) {
                    if (mobile != null && mobile.isConnected()) {
                        n = "모바일";
                    } else {
                        n = "연결됨";
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        return n;
    }

    private boolean isNetworkOnline() {
        return !"오프라인".equals(computeNetName());
    }

    /**
     * v2.1: re-reads connectivity and updates the [Wi-Fi 꺼짐] badge / subtitle.
     * Redraws only when the name or online state actually changed.
     * On offline -> online (when allowTransition) it schedules ONE quiet refresh after a 3s settle.
     */
    private void refreshConnectivity(boolean allowTransition) {
        String n = computeNetName();
        boolean nowOnline = !"오프라인".equals(n);
        boolean changed = !n.equals(netName) || (netKnown && nowOnline != netOnline);
        boolean cameOnline = netKnown && !netOnline && nowOnline;
        netName = n;
        netOnline = nowOnline;
        netKnown = true;
        if (view != null) {
            view.setNetName(n);
            view.setOffline(!nowOnline);
        }
        if (allowTransition) {
            if (cameOnline) {
                setWakeStatus("");
                handler.removeCallbacks(reconnectRefreshRunnable);
                handler.postDelayed(reconnectRefreshRunnable, RECONNECT_SETTLE_MS);
            } else if (!nowOnline) {
                handler.removeCallbacks(reconnectRefreshRunnable);
            }
        }
        if (changed && view != null) {
            view.invalidate();
        }
    }

    /** v2.1: shows a short Wi-Fi wake status line in the footer (safe from any thread). */
    private void setWakeStatus(final String s) {
        final String status = s == null ? "" : s;
        runOnUiThread(new Runnable() {
            @Override
            public void run() {
                wakeStatus = status;
                if (view != null) {
                    view.setWakeStatus(wakeStatus);
                    view.invalidate();
                }
            }
        });
    }

    /**
     * v2.1: gently wakes Wi-Fi when a refresh runs while offline. NEVER turns Wi-Fi off.
     * Runs on the background executor thread only; polls connectivity once per second up to maxMs.
     * Returns true when the network is online before the deadline.
     */
    private boolean wakeWifiAndWait(long maxMs) {
        WifiManager wm = null;
        try {
            wm = (WifiManager) getApplicationContext().getSystemService(Context.WIFI_SERVICE);
        } catch (Throwable ignored) {
        }
        boolean reconnected = false;
        if (wm != null) {
            try {
                if (!wm.isWifiEnabled()) {
                    wm.setWifiEnabled(true);
                } else {
                    wm.reconnect();
                    reconnected = true;
                }
            } catch (Throwable ignored) {
            }
        }
        long start = SystemClock.elapsedRealtime();
        while (true) {
            if (isNetworkOnline()) {
                return true;
            }
            long elapsed = SystemClock.elapsedRealtime() - start;
            if (elapsed >= maxMs) {
                break;
            }
            // Wi-Fi was just switched on but has not connected yet -> one gentle nudge after 3s
            if (wm != null && !reconnected && elapsed >= 3000L) {
                try {
                    if (wm.isWifiEnabled()) {
                        wm.reconnect();
                        reconnected = true;
                    }
                } catch (Throwable ignored) {
                }
            }
            try {
                Thread.sleep(1000L);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            }
        }
        return isNetworkOnline();
    }

    // ------------------------------------------------------------------
    // DashboardView.Listener
    // ------------------------------------------------------------------

    @Override
    public void onRefreshRequested() {
        requestRefresh(true);
    }

    @Override
    public void onSettingsRequested() {
        showSettings();
    }

    @Override
    public void onKeepScreenToggled() {
        screenOn = !screenOn;
        prefs.edit().putBoolean(K_SCREEN, screenOn).apply();
        applyScreenOn();
        view.setScreenOn(screenOn);
        view.invalidate();
    }

    @Override
    public void onPageToggleRequested() {
        togglePage();
    }

    @Override
    public void onExitRequested() {
        exitToHome();
    }

    @Override
    public void onTodoAddRequested() {
        showAddTodoDialog();
    }

    @Override
    public void onTodoToggleRequested(long id) {
        for (DashboardState.TodoItem t : todos) {
            if (t.id == id) {
                t.done = !t.done;
                break;
            }
        }
        saveTodos();
        view.setTodos(todos);
        view.invalidate();
    }

    @Override
    public void onTodoDeleteRequested(long id) {
        showDeleteTodoDialog(id);
    }

    /** Stops pending work and leaves cleanly to Crema's home screen. */
    private void exitToHome() {
        handler.removeCallbacksAndMessages(null);
        if (executor != null) {
            executor.shutdownNow();
            executor = null;
        }
        try {
            Intent home = new Intent(Intent.ACTION_MAIN);
            home.addCategory(Intent.CATEGORY_HOME);
            home.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(home);
        } catch (Throwable ignored) {
        }
        finish();
    }

    // ------------------------------------------------------------------
    // To-do list (persisted as JSON in SharedPreferences)
    // ------------------------------------------------------------------

    private void saveTodos() {
        prefs.edit().putString(K_TODOS, DashboardState.todosToJson(todos)).apply();
    }

    private void showAddTodoDialog() {
        final float d = getResources().getDisplayMetrics().density;
        int pad = (int) (16 * d);

        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(pad, pad, pad, pad);
        box.setBackgroundColor(Color.WHITE);

        final EditText et = new EditText(this);
        et.setHint("할 일 내용");
        et.setTextColor(Color.BLACK);
        et.setHintTextColor(Color.GRAY);
        et.setTextSize(18);
        et.setSingleLine(true);
        et.setInputType(InputType.TYPE_CLASS_TEXT);
        box.addView(et);

        new AlertDialog.Builder(this)
                .setTitle("할 일 추가")
                .setView(box)
                .setPositiveButton("추가", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        String text = et.getText() == null ? "" : et.getText().toString().trim();
                        if (text.length() == 0) {
                            return;
                        }
                        DashboardState.TodoItem t = new DashboardState.TodoItem();
                        t.id = System.currentTimeMillis();
                        t.text = text;
                        t.done = false;
                        todos.add(t);
                        saveTodos();
                        view.setTodos(todos);
                        view.invalidate();
                    }
                })
                .setNegativeButton("취소", null)
                .show();
    }

    private void showDeleteTodoDialog(final long id) {
        String text = "";
        for (DashboardState.TodoItem t : todos) {
            if (t.id == id) {
                text = t.text;
                break;
            }
        }
        new AlertDialog.Builder(this)
                .setTitle("할 일 삭제")
                .setMessage("\"" + text + "\"을(를) 삭제할까요?")
                .setPositiveButton("삭제", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        for (int i = 0; i < todos.size(); i++) {
                            if (todos.get(i).id == id) {
                                todos.remove(i);
                                break;
                            }
                        }
                        saveTodos();
                        view.setTodos(todos);
                        view.invalidate();
                    }
                })
                .setNegativeButton("취소", null)
                .show();
    }

    // ------------------------------------------------------------------
    // Refresh pipeline — ONE batched network burst per refresh (single executor task)
    // ------------------------------------------------------------------

    private void requestRefresh(boolean manual) {
        if (refreshing || executor == null) {
            return;
        }
        refreshing = true;
        lastAttemptMs = System.currentTimeMillis();
        view.setRefreshing(true);
        view.setNow(System.currentTimeMillis(), nextRefreshMs());
        view.invalidate();
        final boolean manualFlag = manual;
        try {
            executor.submit(new Runnable() {
                @Override
                public void run() {
                    doRefreshWork(manualFlag);
                }
            });
        } catch (Throwable t) {
            refreshing = false;
            view.setRefreshing(false);
        }
    }

    private void doRefreshWork(boolean manual) {
        final long now = System.currentTimeMillis();

        // v2.1: if offline / Wi-Fi off and the user allows it, wake Wi-Fi and wait up to 12s
        // (background thread only — the UI thread is never blocked).
        if (!isNetworkOnline()) {
            if (autoWakeWifi) {
                setWakeStatus("Wi-Fi 깨우는 중…");
                boolean woke = wakeWifiAndWait(WIFI_WAKE_TIMEOUT_MS);
                if (!woke) {
                    setWakeStatus("Wi-Fi 연결 실패 — 설정 확인");
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            if (isFinishing()) {
                                return;
                            }
                            refreshing = false;
                            view.setRefreshing(false);
                            view.setNow(System.currentTimeMillis(), nextRefreshMs());
                            view.invalidate();
                        }
                    });
                    return;
                }
                setWakeStatus("");
            }
        }

        final DashboardState next = DashboardState.fromJson(state.toJson().toString());
        final StringBuilder err = new StringBuilder();
        boolean fallback = false;
        boolean anyOk = false;

        // 1) Weather forecast (current + hourly + 7-day daily)
        try {
            Net.HttpResult r = Net.get(OpenMeteo.FORECAST_URL, true);
            OpenMeteo.parseForecast(next, r.body, now);
            if (r.insecureHttp) {
                fallback = true;
            }
            anyOk = true;
        } catch (Throwable e) {
            appendErr(err, "날씨 " + Net.shortError(e));
        }

        // 2) Air quality (PM10, PM2.5, UV)
        try {
            Net.HttpResult r = Net.get(OpenMeteo.AIR_URL, true);
            OpenMeteo.parseAir(next, r.body, now);
            if (r.insecureHttp) {
                fallback = true;
            }
            anyOk = true;
        } catch (Throwable e) {
            appendErr(err, "미세먼지 " + Net.shortError(e));
        }

        // 3) Exchange rates — reused for 30 minutes unless the user taps 새로고침
        boolean fxFresh = next.hasFx && next.fxAt > 0 && (now - next.fxAt) < QUOTE_CACHE_MS;
        if (!manual && fxFresh) {
            // keep cached EUR/USD/JPY
        } else {
            try {
                Net.HttpResult r = Net.get(Frankfurter.URL, false);
                Frankfurter.parse(next, r.body, now);
                anyOk = true;
            } catch (Throwable e) {
                appendErr(err, "환율 " + Net.shortError(e));
            }
        }

        // 4) Markets (KOSPI, KOSDAQ, NASDAQ, S&P500, Gold, Bitcoin) — same 30-minute cache rule
        boolean mkFresh = next.marketsAt > 0 && (now - next.marketsAt) < QUOTE_CACHE_MS;
        if (!manual && mkFresh) {
            // keep cached quotes
        } else {
            int got = Markets.fetch(next, now);
            if (got > 0) {
                anyOk = true;
            } else {
                appendErr(err, "시세 수신 실패");
            }
        }

        // 5) Optional Google Calendar iCal feed (re-read at most every 10 minutes)
        String ics = icsUrl == null ? "" : icsUrl.trim();
        next.eventsConfigured = ics.length() > 0;
        if (ics.length() > 0) {
            long lastEv = prefs.getLong(K_EVENTS_AT, 0L);
            String lastEvUrl = prefs.getString(K_EVENTS_URL, "");
            boolean needEv = manual || !ics.equals(lastEvUrl) || now - lastEv > ICS_CACHE_MS;
            if (needEv) {
                try {
                    Net.HttpResult r = Net.get(ics, false);
                    // v2.1: parse from the 1st of this month so past days of the monthly calendar
                    // also show their event underline; the D-Day board still filters to today..+30d.
                    List<DashboardState.CalEvent> ev = Ics.parse(r.body, TimeU.startOfMonth(now), now + 31L * 86400000L);
                    next.events = ev;
                    next.eventsAt = now;
                    next.eventsError = "";
                    prefs.edit().putLong(K_EVENTS_AT, now).putString(K_EVENTS_URL, ics).apply();
                    anyOk = true;
                } catch (Throwable e) {
                    next.eventsError = Net.shortError(e);
                    appendErr(err, "일정 " + Net.shortError(e));
                }
            } else {
                next.eventsAt = lastEv;
            }
        } else {
            next.events.clear();
            next.eventsError = "";
            next.eventsAt = 0L;
        }

        next.httpFallback = fallback;
        next.lastError = err.length() > 0 ? err.toString() : "";
        if (anyOk) {
            next.lastOkMs = now;
        }

        final DashboardState result = next;
        runOnUiThread(new Runnable() {
            @Override
            public void run() {
                if (isFinishing()) {
                    return;
                }
                state = result;
                prefs.edit().putString(K_STATE, result.toJson().toString()).apply();
                view.setState(state);
                refreshing = false;
                view.setRefreshing(false);
                view.setNow(System.currentTimeMillis(), nextRefreshMs());
                view.invalidate();
            }
        });
    }

    private static void appendErr(StringBuilder sb, String s) {
        if (sb.length() > 0) {
            sb.append(" · ");
        }
        sb.append(s);
    }

    // ------------------------------------------------------------------
    // Settings dialog
    // ------------------------------------------------------------------

    private void showSettings() {
        final float d = getResources().getDisplayMetrics().density;
        int pad = (int) (16 * d);

        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(pad, pad, pad, pad);
        box.setBackgroundColor(Color.WHITE);

        TextView t1 = new TextView(this);
        t1.setText("자동 새로고침 주기 (전력 절약: 길수록 오래 갑니다)");
        t1.setTextColor(Color.BLACK);
        t1.setTextSize(16);
        t1.setTypeface(Typeface.DEFAULT_BOLD);
        box.addView(t1);

        final RadioGroup rg = new RadioGroup(this);
        rg.setOrientation(RadioGroup.HORIZONTAL);
        final int[] mins = {15, 30, 60, 120, 180};
        final String[] labels = {"15분", "30분", "60분", "120분", "180분"};
        for (int i = 0; i < mins.length; i++) {
            RadioButton rb = new RadioButton(this);
            rb.setId(100 + i);
            rb.setText(labels[i]);
            rb.setTextColor(Color.BLACK);
            rb.setTextSize(15);
            rb.setChecked(refreshMin == mins[i]);
            rg.addView(rb);
        }
        box.addView(rg);

        TextView t2 = new TextView(this);
        t2.setText("\nGoogle Calendar 비공개 iCal 주소 (.ics)\n비워 두면 일정 영역에는 안내 문구만 표시됩니다.");
        t2.setTextColor(Color.BLACK);
        t2.setTextSize(15);
        t2.setTypeface(Typeface.DEFAULT_BOLD);
        box.addView(t2);

        final EditText et = new EditText(this);
        et.setText(icsUrl);
        et.setHint("https://calendar.google.com/calendar/ical/…/private-…/basic.ics");
        et.setTextColor(Color.BLACK);
        et.setHintTextColor(Color.GRAY);
        et.setTextSize(13);
        et.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        et.setSingleLine(false);
        et.setMinLines(2);
        et.setGravity(Gravity.TOP | Gravity.LEFT);
        box.addView(et);

        final CheckBox cb = new CheckBox(this);
        cb.setText("30분마다 화면 전체 깜빡임(잔상 제거)");
        cb.setTextColor(Color.BLACK);
        cb.setTextSize(15);
        cb.setChecked(flashClean);
        box.addView(cb);

        // v2.1: optional Wi-Fi wake when a refresh runs while Wi-Fi is off (default ON)
        final CheckBox cbWake = new CheckBox(this);
        cbWake.setText("갱신 시 Wi-Fi 자동 켜기 (꺼져 있으면 켜고 최대 12초 기다림)");
        cbWake.setTextColor(Color.BLACK);
        cbWake.setTextSize(15);
        cbWake.setChecked(autoWakeWifi);
        box.addView(cbWake);

        TextView note = new TextView(this);
        note.setText("\n· 화면유지(항상 켜짐)는 화면 상단 버튼에서 켜고 끕니다.\n"
                + "· 위치: 부산진구 (35.16, 129.05) 고정\n"
                + "· 환율·증시·비트코인은 30분간 캐시를 재사용합니다 (새로고침을 누르면 즉시 갱신).\n"
                + "· 양쪽 물리 페이지 버튼으로 날씨·지표 ↔ 일정·할 일 화면을 전환합니다.\n"
                + "· 날씨 HTTPS 연결이 구형 안드로이드에서 거부되면 자동으로 HTTP로 받아옵니다.\n"
                + "· Wi-Fi가 꺼지면 상단에 [Wi-Fi 꺼짐] 배지가 표시되고, 다시 연결되면 오래된 데이터를 자동 갱신합니다.\n"
                + "· '갱신 시 Wi-Fi 자동 켜기'는 갱신할 때 Wi-Fi가 꺼져 있으면 다시 켜서 최대 12초 기다립니다. Wi-Fi를 자동으로 끄지는 않습니다.\n"
                + "· Google Calendar → 설정 → 내 캘린더 → '비공개 주소의 iCal 형식' 복사");
        note.setTextColor(Color.DKGRAY);
        note.setTextSize(12);
        box.addView(note);

        ScrollView sv = new ScrollView(this);
        sv.setBackgroundColor(Color.WHITE);
        sv.addView(box);

        new AlertDialog.Builder(this)
                .setTitle("대시보드 설정")
                .setView(sv)
                .setPositiveButton("저장", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        int checked = rg.getCheckedRadioButtonId();
                        int newMin = refreshMin;
                        for (int i = 0; i < mins.length; i++) {
                            if (checked == 100 + i) {
                                newMin = mins[i];
                            }
                        }
                        String newIcs = et.getText() == null ? "" : et.getText().toString().trim();
                        boolean newClean = cb.isChecked();
                        boolean newWake = cbWake.isChecked();
                        boolean icsChanged = !newIcs.equals(icsUrl);

                        refreshMin = newMin;
                        icsUrl = newIcs;
                        flashClean = newClean;
                        autoWakeWifi = newWake;
                        prefs.edit()
                                .putInt(K_REFRESH, refreshMin)
                                .putString(K_ICS, icsUrl)
                                .putBoolean(K_CLEAN, flashClean)
                                .putBoolean(K_AUTO_WAKE_WIFI, autoWakeWifi)
                                .apply();

                        state.eventsConfigured = icsUrl.length() > 0;
                        if (icsChanged) {
                            prefs.edit().remove(K_EVENTS_AT).remove(K_EVENTS_URL).apply();
                            state.events.clear();
                            state.eventsError = "";
                        }
                        lastAttemptMs = 0L;
                        view.setNow(System.currentTimeMillis(), nextRefreshMs());
                        view.invalidate();
                        requestRefresh(true);
                    }
                })
                .setNegativeButton("취소", null)
                .show();
    }
}
