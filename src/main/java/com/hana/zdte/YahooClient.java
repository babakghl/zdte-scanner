package com.hana.zdte;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Yahoo Finance public endpoints (no key). Verified live Nov 25, 2026:
 *  - most-actives screener works with just a browser User-Agent
 *  - chart API works the same way and carries pre-market + regular prices
 * The quote/options endpoints need a cookie+crumb handshake that datacenter
 * IPs are blocked from, so this app uses Nasdaq for option chains instead.
 */
public class YahooClient {

    private static final Map<String, String> HEADERS = new HashMap<String, String>();
    static {
        HEADERS.put("Accept", "application/json");
    }

    /** Top N most-active stocks by volume, from Yahoo's predefined screener. */
    public static List<String> mostActives(int n) {
        List<String> out = new ArrayList<String>();
        String body = HttpUtil.get(
                "https://query1.finance.yahoo.com/v1/finance/screener/predefined/saved"
                        + "?scrIds=most_actives&count=15", HEADERS);
        if (body == null) return out;
        try {
            JSONArray results = new JSONObject(body).optJSONObject("finance")
                    .optJSONArray("result");
            if (results == null || results.length() == 0) return out;
            JSONArray quotes = results.optJSONObject(0).optJSONArray("quotes");
            if (quotes == null) return out;
            for (int i = 0; i < quotes.length() && out.size() < n; i++) {
                String sym = quotes.optJSONObject(i).optString("symbol", "");
                if (!sym.isEmpty() && !sym.contains("/")) out.add(sym);
            }
        } catch (Exception e) {
            // caller falls back to Nasdaq volume
        }
        return out;
    }

    /** Price history for one ticker and one range (1D/5D/30D/6M/1Y). */
    public static ChartData getChart(String symbol, String range) {
        String rangeParam;
        String interval;
        if ("5D".equals(range)) {
            rangeParam = "5d";
            interval = "15m";
        } else if ("30D".equals(range)) {
            rangeParam = "1mo";
            interval = "1d";
        } else if ("6M".equals(range)) {
            rangeParam = "6mo";
            interval = "1d";
        } else if ("1Y".equals(range)) {
            rangeParam = "1y";
            interval = "1d";
        } else {
            range = "1D";
            rangeParam = "1d";
            interval = "5m";
        }
        String body = HttpUtil.get(
                "https://query1.finance.yahoo.com/v8/finance/chart/" + symbol
                        + "?range=" + rangeParam + "&interval=" + interval
                        + "&includePrePost=true", HEADERS);
        if (body == null) return null;
        try {
            JSONArray results = new JSONObject(body).optJSONObject("chart")
                    .optJSONArray("result");
            if (results == null || results.length() == 0) return null;
            JSONObject res = results.optJSONObject(0);
            JSONObject meta = res.optJSONObject("meta");
            if (meta == null) return null;
            ChartData d = new ChartData();
            d.symbol = symbol;
            d.range = range;
            d.exchange = meta.optString("fullExchangeName", meta.optString("exchangeName", ""));
            if (!meta.isNull("regularMarketPrice")) d.price = meta.optDouble("regularMarketPrice");
            if (!meta.isNull("chartPreviousClose")) d.prevClose = meta.optDouble("chartPreviousClose");
            d.change = d.price - d.prevClose;
            d.changePct = d.prevClose != 0 ? d.change / d.prevClose * 100 : 0;
            d.volume = meta.optLong("regularMarketVolume", 0);
            if (!meta.isNull("postMarketPrice")) d.postMarketPrice = meta.optDouble("postMarketPrice");
            if (!meta.isNull("preMarketPrice")) d.preMarketPrice = meta.optDouble("preMarketPrice");
            JSONObject indicators = res.optJSONObject("indicators");
            JSONArray quotes = indicators == null ? null : indicators.optJSONArray("quote");
            JSONObject q = (quotes == null || quotes.length() == 0)
                    ? null : quotes.optJSONObject(0);
            JSONArray ts = res.optJSONArray("timestamp");
            if (q == null || ts == null) return null;
            JSONArray closes = q.optJSONArray("close");
            JSONArray vols = q.optJSONArray("volume");
            if (closes == null) return null;
            java.util.ArrayList<Double> cs = new java.util.ArrayList<Double>();
            java.util.ArrayList<Long> vs = new java.util.ArrayList<Long>();
            java.util.ArrayList<Long> tt = new java.util.ArrayList<Long>();
            for (int i = 0; i < closes.length() && i < ts.length(); i++) {
                if (closes.isNull(i)) continue;
                cs.add(closes.optDouble(i));
                vs.add(vols == null || vols.isNull(i) ? 0 : vols.optLong(i));
                tt.add(ts.optLong(i));
            }
            if (cs.isEmpty()) return null;
            d.closes = new double[cs.size()];
            d.volumes = new long[vs.size()];
            d.timestamps = new long[tt.size()];
            for (int i = 0; i < cs.size(); i++) {
                d.closes[i] = cs.get(i);
                d.volumes[i] = vs.get(i);
                d.timestamps[i] = tt.get(i);
            }
            return d;
        } catch (Exception e) {
            return null;
        }
    }

    /** Price + direction for one symbol from Yahoo's chart API. */
    public static class Quote {
        public Double price;
        public Double prevClose;
        public Double changePct;      // regular-session % change
        public Double preMarketPrice; // set during pre-market hours
    }

    public static Quote chartQuote(String symbol) {
        Quote q = new Quote();
        String body = HttpUtil.get(
                "https://query1.finance.yahoo.com/v8/finance/chart/" + symbol
                        + "?range=1d&interval=1m&includePrePost=true", HEADERS);
        if (body == null) return q;
        try {
            JSONArray results = new JSONObject(body).optJSONObject("chart")
                    .optJSONArray("result");
            if (results == null || results.length() == 0) return q;
            JSONObject meta = results.optJSONObject(0).optJSONObject("meta");
            if (meta == null) return q;
            if (!meta.isNull("regularMarketPrice")) q.price = meta.optDouble("regularMarketPrice");
            if (!meta.isNull("chartPreviousClose")) q.prevClose = meta.optDouble("chartPreviousClose");
            if (!meta.isNull("regularMarketChangePercent")) {
                q.changePct = meta.optDouble("regularMarketChangePercent");
            }
            if (!meta.isNull("preMarketPrice")) q.preMarketPrice = meta.optDouble("preMarketPrice");
        } catch (Exception e) {
            // leave fields null
        }
        return q;
    }
}
