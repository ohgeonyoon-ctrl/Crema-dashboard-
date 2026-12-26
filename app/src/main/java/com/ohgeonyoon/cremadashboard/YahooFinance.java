package com.ohgeonyoon.cremadashboard;

import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Yahoo Finance v8 chart API (free, no key):
 *   https://query1.finance.yahoo.com/v8/finance/chart/{symbol}?interval=1d&range=5d
 * Reads meta.regularMarketPrice and meta.chartPreviousClose to compute the daily % change.
 *
 * Compatibility note (tested): Yahoo only offers ECDHE-ECDSA AES-GCM suites on TLS 1.2
 * and redirects plain HTTP to HTTPS, so Android 4.2 (API 17) cannot negotiate it.
 * When this fails the app transparently falls back to Markets (Naver Finance + Coinbase),
 * which do accept TLS 1.2 RSA-CBC cipher suites that API 17 supports.
 */
public final class YahooFinance {

    public static final String BASE = "https://query1.finance.yahoo.com/v8/finance/chart/";

    private YahooFinance() {
    }

    public static String url(String encodedSymbol) {
        return BASE + encodedSymbol + "?interval=1d&range=5d";
    }

    public static DashboardState.Quote parse(String key, String json) throws Exception {
        JSONObject root = new JSONObject(json);
        JSONObject chart = root.getJSONObject("chart");
        if (chart.has("error") && !chart.isNull("error")) {
            throw new Exception("yahoo error");
        }
        JSONArray result = chart.getJSONArray("result");
        JSONObject r0 = result.getJSONObject(0);
        JSONObject meta = r0.getJSONObject("meta");

        double price = optNum(meta, "regularMarketPrice");
        if (Double.isNaN(price)) {
            price = lastClose(r0);
        }
        if (Double.isNaN(price) || price <= 0) {
            throw new Exception("yahoo no price");
        }
        double prev = optNum(meta, "chartPreviousClose");
        if (Double.isNaN(prev) || prev <= 0) {
            prev = optNum(meta, "previousClose");
        }

        DashboardState.Quote q = new DashboardState.Quote();
        q.key = key;
        q.value = price;
        q.changePct = (prev > 0) ? (price - prev) / prev * 100.0 : Double.NaN;
        return q;
    }

    private static double lastClose(JSONObject r0) {
        try {
            JSONArray quote = r0.getJSONObject("indicators").getJSONArray("quote");
            JSONArray closes = quote.getJSONObject(0).optJSONArray("close");
            if (closes == null) {
                return Double.NaN;
            }
            for (int i = closes.length() - 1; i >= 0; i--) {
                if (!closes.isNull(i)) {
                    return closes.optDouble(i, Double.NaN);
                }
            }
        } catch (Throwable ignored) {
        }
        return Double.NaN;
    }

    private static double optNum(JSONObject o, String key) {
        if (o == null || o.isNull(key)) {
            return Double.NaN;
        }
        return o.optDouble(key, Double.NaN);
    }
}
