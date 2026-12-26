package com.ohgeonyoon.cremadashboard;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.Locale;

/**
 * Market quotes for Page 0 ("환율 · 주요 지표"):
 *   코스피 / 코스닥 / 나스닥 / S&P500 / 금(oz) / 비트코인
 *
 * 1) Primary: Yahoo Finance v8 chart API (exactly as requested).
 * 2) Fallback (Android 4.2 / API 17 compatible TLS 1.2 RSA-CBC endpoints, tested live):
 *      - Naver Finance integration indicators (KOSPI, KOSDAQ, .INX, .IXIC, GCcv1 국제 금)
 *      - Coinbase spot/historic BTC-USD (24h change)
 *    Naver only returns price for gold (no daily change), so gold's % stays "—" on fallback.
 */
public final class Markets {

    public static final String[] KEYS = {"kospi", "kosdaq", "nasdaq", "sp500", "gold", "btc"};

    /** Symbols encoded for URL use (^ -> %5E, = -> %3D). */
    private static final String[] YAHOO_SYMBOLS = {
            "%5EKS11", "%5EKQ11", "%5EIXIC", "%5EGSPC", "GC%3DF", "BTC-USD"
    };

    public static final String NAVER_URL =
            "https://stock.naver.com/api/securityService/integration/indicators"
                    + "?indicatorCodes=KOSPI,KOSDAQ,.INX,.IXIC,GCcv1";

    public static final String COINBASE_URL =
            "https://api.coinbase.com/v2/prices/BTC-USD/historic?period=day";

    /** Naver returns JSON only for a browser-like User-Agent (otherwise it 307-redirects). */
    private static final String BROWSER_UA =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0 Safari/537.36";

    private Markets() {
    }

    /**
     * Fetches all six quotes in one sequential burst and merges them into {@code st}.
     * Never throws; returns the number of quotes that were refreshed.
     */
    public static int fetch(DashboardState st, long nowMs) {
        DashboardState.Quote[] q = new DashboardState.Quote[KEYS.length];

        // 1) Yahoo Finance. If the very first symbol fails (e.g. TLS on API 17), stop
        //    immediately and use the compatible fallback for everything.
        boolean yahooOk = false;
        try {
            q[0] = YahooFinance.parse(KEYS[0], Net.get(YahooFinance.url(YAHOO_SYMBOLS[0]), false).body);
            yahooOk = true;
            for (int i = 1; i < KEYS.length; i++) {
                try {
                    q[i] = YahooFinance.parse(KEYS[i], Net.get(YahooFinance.url(YAHOO_SYMBOLS[i]), false).body);
                } catch (Throwable ignored) {
                    // keep q[i] null; fallback fills it below
                }
            }
        } catch (Throwable ignored) {
            yahooOk = false;
        }

        // 2) Fallback for any missing quote
        boolean needNaver = q[0] == null || q[1] == null || q[2] == null || q[3] == null || q[4] == null;
        if (needNaver) {
            try {
                Net.HttpResult r = Net.get(NAVER_URL, false, BROWSER_UA, "https://stock.naver.com/");
                parseNaver(r.body, q);
            } catch (Throwable ignored) {
            }
        }
        if (q[5] == null) {
            try {
                q[5] = parseCoinbase(Net.get(COINBASE_URL, false).body);
            } catch (Throwable ignored) {
            }
        }

        int got = 0;
        for (int i = 0; i < KEYS.length; i++) {
            if (q[i] != null && !Double.isNaN(q[i].value)) {
                st.putQuote(q[i]);
                got++;
            }
        }
        if (got > 0) {
            st.marketsAt = nowMs;
            st.marketsFallback = !yahooOk;
        }
        return got;
    }

    /** Naver Finance: [{itemCode:"KOSPI", currentPrice:"5,246.43", fluctuationsRatio:"0.44", ...}, ...] */
    public static void parseNaver(String json, DashboardState.Quote[] q) {
        try {
            JSONArray a = new JSONArray(json);
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.optJSONObject(i);
                if (o == null) {
                    continue;
                }
                String code = o.optString("itemCode", "");
                int idx = naverIndex(code);
                if (idx < 0) {
                    continue;
                }
                double price = parseNum(o.optString("currentPrice", ""));
                if (Double.isNaN(price)) {
                    continue;
                }
                double ratio = parseNum(o.optString("fluctuationsRatio", ""));
                DashboardState.Quote quote = new DashboardState.Quote();
                quote.key = KEYS[idx];
                quote.value = price;
                quote.changePct = ratio;
                q[idx] = quote;
            }
        } catch (Throwable ignored) {
        }
    }

    private static int naverIndex(String code) {
        if ("KOSPI".equals(code)) return 0;
        if ("KOSDAQ".equals(code)) return 1;
        if (".IXIC".equals(code)) return 2;
        if (".INX".equals(code)) return 3;
        if ("GCcv1".equals(code)) return 4;
        return -1;
    }

    /**
     * Coinbase: {"data":{"prices":[{"price":"49578.2","time":"..."}, ... 300 hourly points ...]}}
     * Newest first, oldest (~24h ago) last -> 24h % change.
     */
    public static DashboardState.Quote parseCoinbase(String json) throws Exception {
        JSONObject root = new JSONObject(json);
        JSONArray prices = root.getJSONObject("data").getJSONArray("prices");
        if (prices.length() < 2) {
            throw new Exception("coinbase: prices 없음");
        }
        double newest = parseNum(prices.getJSONObject(0).optString("price", ""));
        double oldest = parseNum(prices.getJSONObject(prices.length() - 1).optString("price", ""));
        if (Double.isNaN(newest) || newest <= 0) {
            throw new Exception("coinbase: 가격 없음");
        }
        DashboardState.Quote q = new DashboardState.Quote();
        q.key = "btc";
        q.value = newest;
        q.changePct = (oldest > 0) ? (newest - oldest) / oldest * 100.0 : Double.NaN;
        return q;
    }

    static double parseNum(String s) {
        if (s == null) {
            return Double.NaN;
        }
        String t = s.trim().replace(",", "").replace("$", "").replace("%", "");
        if (t.length() == 0 || "-".equals(t)) {
            return Double.NaN;
        }
        try {
            return Double.parseDouble(t);
        } catch (Exception e) {
            return Double.NaN;
        }
    }

    static String debugLine(DashboardState.Quote q) {
        return String.format(Locale.US, "%s=%.2f (%+.2f%%)", q.key, q.value, q.changePct);
    }
}
