package com.ohgeonyoon.cremadashboard;

import org.json.JSONObject;

/**
 * Frankfurter (ECB reference rates, free, no key).
 * One call gives EUR-based rates: KRW, USD and JPY → we derive
 *   1 EUR → KRW, 1 USD → KRW, 100 JPY → KRW
 * Note: api.frankfurter.app now 301-redirects to api.frankfurter.dev, so we call the latter directly.
 */
public final class Frankfurter {

    public static final String URL = "https://api.frankfurter.dev/v1/latest?base=EUR&symbols=KRW,USD,JPY";

    private Frankfurter() {
    }

    public static void parse(DashboardState st, String json, long nowMs) throws Exception {
        JSONObject root = new JSONObject(json);
        JSONObject rates = root.getJSONObject("rates");
        double krw = rates.getDouble("KRW");
        double usd = rates.getDouble("USD");
        double jpy = rates.getDouble("JPY");
        if (krw <= 0 || usd <= 0 || jpy <= 0) {
            throw new Exception("환율 값 이상");
        }
        st.eurKrw = krw;
        st.usdKrw = krw / usd;
        st.jpy100Krw = krw / jpy * 100.0;
        st.fxDate = root.optString("date", "");
        st.hasFx = true;
        st.fxAt = nowMs;
    }
}
