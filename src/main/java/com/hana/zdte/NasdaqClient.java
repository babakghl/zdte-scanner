package com.hana.zdte;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TimeZone;

/**
 * Nasdaq public API (no key needed). Verified live Nov 25, 2026:
 *  - screener returns market cap + volume for all listed stocks
 *  - option-chain returns bid/ask/last/volume/OI grouped by expiry date
 *  - quote info returns last price, % change and pre-market price
 */
public class NasdaqClient {

    private static final String BASE = "https://api.nasdaq.com/api";
    private static final Map<String, String> HEADERS = new HashMap<String, String>();
    static {
        HEADERS.put("Accept", "application/json");
        HEADERS.put("Accept-Language", "en-US");
        HEADERS.put("Origin", "https://www.nasdaq.com");
    }

    private static Map<String, String> headersFor(String symbol) {
        Map<String, String> h = new HashMap<String, String>(HEADERS);
        h.put("Referer", "https://www.nasdaq.com/market-activity/stocks/"
                + symbol.toLowerCase(Locale.US) + "/option-chain");
        return h;
    }

    /** Today in New York, e.g. "November 25, 2026" — the format Nasdaq uses. */
    public static String todayNy() {
        SimpleDateFormat f = new SimpleDateFormat("MMMM d, yyyy", Locale.US);
        f.setTimeZone(TimeZone.getTimeZone("America/New_York"));
        return f.format(new Date());
    }

    /** Result of one screener row. */
    public static class Row {
        public String symbol;
        public String name;   // e.g. "NVIDIA Corporation Common Stock"
        public double marketCap;
        public double volume;
    }

    /** Company names from the most recent screener() call, by symbol. */
    private static final java.util.Map<String, String> lastNames =
            new java.util.HashMap<String, String>();

    public static String nameFor(String symbol) {
        return lastNames.get(symbol);
    }

    /** All listed stocks with market cap + volume (one ~few-MB download). */
    public static List<Row> screener() {
        String body = HttpUtil.get(BASE + "/screener/stocks?tableonly=true&limit=25&offset=0&download=true",
                HEADERS);
        List<Row> out = new ArrayList<Row>();
        if (body == null) return out;
        try {
            JSONObject data = new JSONObject(body).optJSONObject("data");
            if (data == null) return out;
            JSONArray rows = data.optJSONArray("rows");
            if (rows == null) return out;
            for (int i = 0; i < rows.length(); i++) {
                JSONObject r = rows.optJSONObject(i);
                if (r == null) continue;
                String sym = r.optString("symbol", "");
                // Skip preferreds / units / foreign oddities and BRK/B-style slashes
                // (the option-chain endpoint does not take them).
                if (sym.isEmpty() || sym.contains("/") || sym.contains("^")) continue;
                Row row = new Row();
                row.symbol = sym;
                row.name = r.optString("name", "");
                Double mc = HttpUtil.money(r.optString("marketCap"));
                row.marketCap = mc == null ? 0 : mc;
                Double v = HttpUtil.money(r.optString("volume"));
                row.volume = v == null ? 0 : v;
                out.add(row);
                if (!row.name.isEmpty()) lastNames.put(sym, row.name);
            }
        } catch (Exception e) {
            // fall through with whatever we have
        }
        return out;
    }

    /** Top N stocks by market cap (drops the GOOG duplicate when GOOGL is present). */
    public static List<String> topLargest(int n) {
        List<Row> rows = screener();
        Collections.sort(rows, new Comparator<Row>() {
            @Override public int compare(Row a, Row b) {
                return Double.compare(b.marketCap, a.marketCap);
            }
        });
        List<String> out = new ArrayList<String>();
        for (Row r : rows) {
            if (out.size() >= n) break;
            if (r.symbol.equals("GOOG") && out.contains("GOOGL")) continue;
            out.add(r.symbol);
        }
        return out;
    }

    /** Top N stocks by volume, from the same screener (fallback for Yahoo most-actives). */
    public static List<String> mostActiveNasdaq(int n) {
        List<Row> rows = screener();
        Collections.sort(rows, new Comparator<Row>() {
            @Override public int compare(Row a, Row b) {
                return Double.compare(b.volume, a.volume);
            }
        });
        List<String> out = new ArrayList<String>();
        for (Row r : rows) {
            if (out.size() >= n) break;
            out.add(r.symbol);
        }
        return out;
    }

    /** Underlying price + % change + pre-market price for one symbol. */
    public static class Quote {
        public Double price;
        public Double changePct;      // regular-session % change vs previous close
        public Double preMarketPrice; // null outside pre-market hours
    }

    public static Quote quote(String symbol) {
        String body = HttpUtil.get(BASE + "/quote/" + symbol + "/info?assetclass=stocks",
                headersFor(symbol));
        Quote q = new Quote();
        if (body == null) return q;
        try {
            JSONObject data = new JSONObject(body).optJSONObject("data");
            if (data == null) return q;
            JSONObject p = data.optJSONObject("primaryData");
            if (p == null) return q;
            q.price = HttpUtil.money(p.optString("lastSalePrice"));
            q.changePct = HttpUtil.money(p.optString("percentageChange"));
            q.preMarketPrice = HttpUtil.money(p.optString("preMarketPrice"));
        } catch (Exception e) {
            // leave fields null
        }
        return q;
    }

    /** Options expiring within maxExpiryDays (0 = today only / 0DTE),
     * plus the underlying price. */
    public static class Chain {
        public double underlyingPrice; // 0 when unknown
        public List<Suggestion> options = new ArrayList<Suggestion>();
    }

    /** Today-only chain (0DTE), kept for callers that don't pass an expiry. */
    public static Chain optionChain(String symbol, double maxPrice) {
        return optionChain(symbol, maxPrice, 0, 0);
    }

    /** Chain within [minExpDays, maxExpDays] (0 = today only / 0DTE). */
    public static Chain optionChain(String symbol, double maxPrice, int maxExpiryDays) {
        return optionChain(symbol, maxPrice, 0, maxExpiryDays);
    }

    public static Chain optionChain(String symbol, double maxPrice,
                                    int minExpDays, int maxExpDays) {
        Chain chain = new Chain();
        String body = HttpUtil.get(BASE + "/quote/" + symbol
                        + "/option-chain?assetclass=stocks&limit=500",
                headersFor(symbol));
        if (body == null) return chain;
        try {
            JSONObject root = new JSONObject(body);
            JSONObject data = root.optJSONObject("data");
            if (data == null) return chain;
            // "LAST TRADE: $350.575 (AS OF NOV 25, 2026 9:58 AM ET)"
            String lt = data.optString("lastTrade", "");
            int dollar = lt.indexOf('$');
            if (dollar >= 0) {
                int end = dollar + 1;
                while (end < lt.length()
                        && (Character.isDigit(lt.charAt(end)) || lt.charAt(end) == '.'
                            || lt.charAt(end) == ',')) end++;
                Double p = HttpUtil.money(lt.substring(dollar, end));
                if (p != null) chain.underlyingPrice = p;
            }
            JSONObject table = data.optJSONObject("table");
            if (table == null) return chain;
            JSONArray rows = table.optJSONArray("rows");
            if (rows == null) return chain;
            long todayMs = startOfDayNy();
            String group = null;
            int groupDays = -1;   // days from today to the current expiry group
            for (int i = 0; i < rows.length(); i++) {
                JSONObject r = rows.optJSONObject(i);
                if (r == null) continue;
                String g = r.optString("expirygroup", "");
                if (!g.isEmpty()) {
                    group = g;
                    groupDays = daysToExpiry(g, todayMs);
                }
                // Keep only expiries inside the chosen window.
                if (groupDays < minExpDays || groupDays > maxExpDays) continue;
                String strikeS = r.optString("strike", "");
                if (strikeS.isEmpty()) continue;
                Double strike = HttpUtil.money(strikeS);
                if (strike == null) continue;
                addSide(chain, symbol, "CALL", strike, r, "c", maxPrice, groupDays, group);
                addSide(chain, symbol, "PUT", strike, r, "p", maxPrice, groupDays, group);
            }
        } catch (Exception e) {
            // leave whatever we collected
        }
        return chain;
    }

    /** Midnight today in New York, as epoch millis. */
    private static long startOfDayNy() {
        try {
            SimpleDateFormat f = new SimpleDateFormat("yyyy-MM-dd", Locale.US);
            f.setTimeZone(TimeZone.getTimeZone("America/New_York"));
            String today = f.format(new Date());
            return f.parse(today).getTime();
        } catch (Exception e) {
            return 0;
        }
    }

    /** Days from today (NY) to an expiry header like "November 25, 2026";
     * -1 when the header can't be parsed. */
    private static int daysToExpiry(String group, long todayMs) {
        try {
            SimpleDateFormat f = new SimpleDateFormat("MMMM d, yyyy", Locale.US);
            f.setTimeZone(TimeZone.getTimeZone("America/New_York"));
            long ms = f.parse(group).getTime();
            return (int) ((ms - todayMs) / 86400000L);
        } catch (Exception e) {
            return -1;
        }
    }

    /** "November 25, 2026" -> "Nov 25" for the results table. */
    public static String shortExpiry(String group) {
        try {
            SimpleDateFormat in = new SimpleDateFormat("MMMM d, yyyy", Locale.US);
            in.setTimeZone(TimeZone.getTimeZone("America/New_York"));
            SimpleDateFormat out = new SimpleDateFormat("MMM d", Locale.US);
            out.setTimeZone(TimeZone.getTimeZone("America/New_York"));
            return out.format(in.parse(group));
        } catch (Exception e) {
            return group;
        }
    }

    private static void addSide(Chain chain, String symbol, String type, double strike,
                                JSONObject r, String prefix, double maxPrice,
                                int daysToExpiry, String group) {
        Double ask = HttpUtil.money(r.optString(prefix + "_Ask"));
        Double last = HttpUtil.money(r.optString(prefix + "_Last"));
        Double price = (ask != null && ask > 0) ? ask : last;
        if (price == null || price > maxPrice) return;   // the price-slider rule
        Suggestion s = new Suggestion();
        s.symbol = symbol;
        s.type = type;
        s.strike = strike;
        s.bid = HttpUtil.money(r.optString(prefix + "_Bid"));
        s.ask = ask;
        s.last = last;
        s.volume = r.optString(prefix + "_Volume", "--");
        s.openInterest = r.optString(prefix + "_Openinterest", "--");
        s.underlyingPrice = chain.underlyingPrice;
        s.daysToExpiry = daysToExpiry;
        s.expiryLabel = shortExpiry(group);
        chain.options.add(s);
    }
}
