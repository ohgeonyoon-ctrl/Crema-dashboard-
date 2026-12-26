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
import android.os.BatteryManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.view.Gravity;
import android.view.WindowManager;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * E-Ink dashboard for Crema Carta Plus (CREMA0650L, Android 4.2 / API 17, 1448x1072 landscape).
 * Talks to Open-Meteo (weather + air quality), Frankfurter (exchange rates) and an optional
 * Google Calendar iCal (.ics) secret URL. No AndroidX, no third-party libraries.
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
    private int batteryPct = -1;
    private boolean charging = false;
    private String netName = "";

    private final Runnable minuteTick = new Runnable() {
        @Override
        public void run() {
            long now = System.currentTimeMillis();
            updateNetworkName();
            view.setNow(now, nextRefreshMs());
            view.invalidate();
            scheduleMinute();
            long interval = refreshMin * 60000L;
            if (!refreshing && now - lastAttemptMs >= interval) {
                requestRefresh(false);
            }
            if (flashClean && now - lastCleanMs >= 30L * 60000L) {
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
            charging = status == BatteryManager.BATTERY_STATUS_CHARGING
                    || status == BatteryManager.BATTERY_STATUS_FULL;
            if (level >= 0 && scale > 0) {
                batteryPct = Math.round(level * 100f / scale);
            }
            if (view != null) {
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
        lastCleanMs = System.currentTimeMillis();

        state = DashboardState.fromJson(prefs.getString(K_STATE, ""));
        state.eventsConfigured = icsUrl.trim().length() > 0;

        Net.init(this);
        executor = Executors.newSingleThreadExecutor();

        view = new DashboardView(this);
        view.setListener(this);
        view.setState(state);
        view.setScreenOn(screenOn);
        view.setRefreshing(false);
        view.setNow(System.currentTimeMillis(), 0L);
        setContentView(view);

        applyScreenOn();
        updateNetworkName();
        scheduleMinute();
        // Draw the cached dashboard immediately, then refresh from the network.
        requestRefresh(false);
    }

    @Override
    protected void onResume() {
        super.onResume();
        resumed = true;
        try {
            Intent sticky = registerReceiver(batteryReceiver, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
            if (sticky != null) {
                batteryReceiver.onReceive(this, sticky);
            }
        } catch (Throwable ignored) {
        }
        updateNetworkName();
        view.setNow(System.currentTimeMillis(), nextRefreshMs());
        view.invalidate();
    }

    @Override
    protected void onPause() {
        resumed = false;
        try {
            unregisterReceiver(batteryReceiver);
        } catch (Throwable ignored) {
        }
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        handler.removeCallbacksAndMessages(null);
        if (executor != null) {
            executor.shutdownNow();
        }
        super.onDestroy();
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

    private void updateNetworkName() {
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
        if (!n.equals(netName)) {
            netName = n;
            if (view != null) {
                view.setNetName(n);
            }
        }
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

    // ------------------------------------------------------------------
    // Refresh pipeline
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
        final DashboardState next = DashboardState.fromJson(state.toJson().toString());
        final StringBuilder err = new StringBuilder();
        boolean fallback = false;
        boolean anyOk = false;

        // 1) Weather forecast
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

        // 3) Exchange rates
        try {
            Net.HttpResult r = Net.get(Frankfurter.URL, false);
            Frankfurter.parse(next, r.body, now);
            anyOk = true;
        } catch (Throwable e) {
            appendErr(err, "환율 " + Net.shortError(e));
        }

        // 4) Optional Google Calendar iCal feed
        String ics = icsUrl == null ? "" : icsUrl.trim();
        next.eventsConfigured = ics.length() > 0;
        if (ics.length() > 0) {
            long lastEv = prefs.getLong(K_EVENTS_AT, 0L);
            String lastEvUrl = prefs.getString(K_EVENTS_URL, "");
            boolean needEv = manual || !ics.equals(lastEvUrl) || now - lastEv > 10L * 60L * 1000L;
            if (needEv) {
                try {
                    Net.HttpResult r = Net.get(ics, false);
                    List<DashboardState.CalEvent> ev = Ics.parse(r.body, now, now + 21L * 86400000L);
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
        t1.setText("자동 새로고침 주기");
        t1.setTextColor(Color.BLACK);
        t1.setTextSize(16);
        t1.setTypeface(Typeface.DEFAULT_BOLD);
        box.addView(t1);

        final RadioGroup rg = new RadioGroup(this);
        rg.setOrientation(RadioGroup.HORIZONTAL);
        final int[] mins = {15, 30, 60};
        final String[] labels = {"15분", "30분", "60분"};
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

        TextView note = new TextView(this);
        note.setText("\n· 화면유지(항상 켜짐)는 화면 상단 버튼에서 켜고 끕니다.\n"
                + "· 위치: 부산진구 (35.16, 129.05) 고정\n"
                + "· 날씨 HTTPS 연결이 구형 안드로이드에서 거부되면 자동으로 HTTP로 받아옵니다.\n"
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
                        boolean icsChanged = !newIcs.equals(icsUrl);

                        refreshMin = newMin;
                        icsUrl = newIcs;
                        flashClean = newClean;
                        prefs.edit()
                                .putInt(K_REFRESH, refreshMin)
                                .putString(K_ICS, icsUrl)
                                .putBoolean(K_CLEAN, flashClean)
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
