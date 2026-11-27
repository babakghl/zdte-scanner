package com.hana.zdte;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;

/**
 * Runs the scan:
 *  1. top N largest stocks (Nasdaq screener, by market cap)
 *  2. top N most active stocks (Yahoo screener, Nasdaq volume as fallback)
 *  3. favourite stocks (always included)
 *  4. for each symbol: 0DTE options (Nasdaq chain) priced at or under the
 *     chosen max price, and the pre-market direction from Yahoo chart
 *     (pre-market price vs previous close when the market is still in
 *     pre-market, else the day's change)
 */
public class Scanner {

    public interface Progress {
        void onStatus(String text);
    }

    /** Scan settings, from the sliders / favourites in the app. */
    public static class Params {
        public double maxPrice = 0.05;   // dollars
        public int topLargestN = 10;
        public int topActiveN = 10;
        public List<String> favourites = new ArrayList<String>();
        public int minExpiryDays = 0;    // earliest expiry in the window
        public int maxExpiryDays = 0;    // latest expiry in the window (0 = today only)
        public boolean useQuestrade = false; // Questrade data when connected
    }

    /** One stock's part of a scan: its direction and its cheap 0DTE options. */
    public static class StockResult {
        public String symbol;
        public String name;   // company name when known, else null
        public double underlyingPrice;
        public double directionPct;
        public String directionLabel = "today";
        public boolean favourite;
        public List<Suggestion> options = new ArrayList<Suggestion>();
        public String note; // e.g. "no 0DTE options at $0.05 or less" / "no option data"
    }

    public static class Result {
        public long timeMillis;
        public double maxPrice;
        public List<String> largest = new ArrayList<String>();
        public List<String> mostActive = new ArrayList<String>();
        public List<String> favourites = new ArrayList<String>();
        public List<StockResult> stocks = new ArrayList<StockResult>();
        public String error; // set when the whole scan failed
        /** "Questrade" when the scan used it, else "Nasdaq / Yahoo". */
        public String dataSource = "Nasdaq / Yahoo";

        public int suggestionCount() {
            int n = 0;
            for (StockResult s : stocks) n += s.options.size();
            return n;
        }

        public List<Suggestion> allSuggestions() {
            List<Suggestion> out = new ArrayList<Suggestion>();
            for (StockResult s : stocks) out.addAll(s.options);
            return out;
        }
    }

    public static Result scan(Progress progress, Params params) {
        return scan(progress, params, null);
    }

    /** Context is needed for the Questrade path; null means Nasdaq/Yahoo only. */
    public static Result scan(Progress progress, Params params,
                              android.content.Context ctx) {
        Result res = new Result();
        res.timeMillis = System.currentTimeMillis();
        res.maxPrice = params.maxPrice;
        res.favourites = new ArrayList<String>(params.favourites);
        res.dataSource = (params.useQuestrade && ctx != null
                && QuestradeClient.useQuestrade(ctx)) ? "Questrade" : "Nasdaq / Yahoo";

        if (progress != null) progress.onStatus("Finding the largest stocks…");
        res.largest = NasdaqClient.topLargest(params.topLargestN);
        if (res.largest.isEmpty()) {
            res.error = "Could not load the largest-stocks list (network or Nasdaq down).";
            return res;
        }

        if (progress != null) progress.onStatus("Finding the most active stocks…");
        res.mostActive = YahooClient.mostActives(params.topActiveN);
        if (res.mostActive.isEmpty()) {
            res.mostActive = NasdaqClient.mostActiveNasdaq(params.topActiveN);
        }

        // Union: largest first, then most active, then favourites, de-duplicated.
        LinkedHashSet<String> symbols = new LinkedHashSet<String>();
        symbols.addAll(res.largest);
        symbols.addAll(res.mostActive);
        symbols.addAll(params.favourites);

        scanSymbols(symbols, params, progress, res, ctx);
        return res;
    }

    /** Scans just one symbol (the "check a stock" box), today only. */
    public static StockResult scanOne(String symbol, double maxPrice, Progress progress) {
        return scanOne(symbol, maxPrice, 0, 0, progress, null);
    }

    /** Scans just one symbol with the chosen expiry window. */
    public static StockResult scanOne(String symbol, double maxPrice, int maxExpiryDays,
                                      Progress progress) {
        return scanOne(symbol, maxPrice, 0, maxExpiryDays, progress, null);
    }

    public static StockResult scanOne(String symbol, double maxPrice,
                                      int minExpDays, int maxExpDays,
                                      Progress progress, android.content.Context ctx) {
        LinkedHashSet<String> one = new LinkedHashSet<String>();
        one.add(symbol);
        Result tmp = new Result();
        tmp.timeMillis = System.currentTimeMillis();
        tmp.maxPrice = maxPrice;
        Params p = new Params();
        p.maxPrice = maxPrice;
        p.minExpiryDays = minExpDays;
        p.maxExpiryDays = maxExpDays;
        p.useQuestrade = ctx != null && QuestradeClient.useQuestrade(ctx);
        scanSymbols(one, p, progress, tmp, ctx);
        if (tmp.stocks.isEmpty()) {
            StockResult empty = new StockResult();
            empty.symbol = symbol;
            empty.note = "No data for " + symbol + " (check the ticker).";
            return empty;
        }
        return tmp.stocks.get(0);
    }

    private static void scanSymbols(LinkedHashSet<String> symbols, Params params,
                                    Progress progress, Result res,
                                    android.content.Context ctx) {
        double maxPrice = params.maxPrice;
        int minExpDays = params.minExpiryDays;
        int maxExpDays = params.maxExpiryDays;
        int i = 0;
        for (String sym : symbols) {
            i++;
            if (progress != null) {
                progress.onStatus("Checking " + sym + " (" + i + "/" + symbols.size() + ")…");
            }
            StockResult sr = new StockResult();
            sr.symbol = sym;
            sr.name = cleanName(NasdaqClient.nameFor(sym));
            sr.favourite = res.favourites.contains(sym);

            // Option chain: Questrade when connected and enabled, else Nasdaq.
            // A Questrade failure for one symbol falls back to Nasdaq.
            NasdaqClient.Chain chain = null;
            if (params.useQuestrade && ctx != null
                    && QuestradeClient.useQuestrade(ctx)) {
                chain = QuestradeClient.optionChain(ctx, sym, maxPrice,
                        minExpDays, maxExpDays);
            }
            if (chain == null) {
                chain = NasdaqClient.optionChain(sym, maxPrice, minExpDays, maxExpDays);
            }
            if (chain.options.isEmpty() && chain.underlyingPrice == 0) {
                sr.note = sym + ": no option data";
                res.stocks.add(sr);
                continue;
            }

            // Direction: Yahoo chart first, Nasdaq quote as fallback.
            double pct = 0;
            String label = "today";
            YahooClient.Quote yq = YahooClient.chartQuote(sym);
            if (yq.preMarketPrice != null && yq.prevClose != null && yq.prevClose != 0) {
                pct = (yq.preMarketPrice - yq.prevClose) / yq.prevClose * 100;
                label = "pre-market";
            } else if (yq.changePct != null) {
                pct = yq.changePct;
            } else {
                NasdaqClient.Quote nq = NasdaqClient.quote(sym);
                if (nq.changePct != null) pct = nq.changePct;
                if (nq.preMarketPrice != null) label = "pre-market";
            }

            double under = chain.underlyingPrice;
            if (under == 0 && yq.price != null) under = yq.price;
            sr.underlyingPrice = under;
            sr.directionPct = pct;
            sr.directionLabel = label;

            if (chain.options.isEmpty()) {
                String window = minExpDays == 0 && maxExpDays == 0 ? "today"
                        : "between " + minExpDays + " and " + maxExpDays + " days out";
                sr.note = sym + ": no options expiring " + window
                        + " at " + priceLabel(maxPrice) + " or less";
            } else {
                for (Suggestion s : chain.options) {
                    s.directionPct = pct;
                    s.directionLabel = label;
                    if (s.underlyingPrice == 0) s.underlyingPrice = under;
                    sr.options.add(s);
                }
                // Closest to the money first.
                Collections.sort(sr.options, new Comparator<Suggestion>() {
                    @Override public int compare(Suggestion a, Suggestion b) {
                        double da = Math.abs(a.strike - a.underlyingPrice);
                        double db = Math.abs(b.strike - b.underlyingPrice);
                        return Double.compare(da, db);
                    }
                });
            }
            res.stocks.add(sr);
        }
    }

    /** Sort keys for the results table. */
    public static final int SORT_STRIKE = 0;
    public static final int SORT_ASK = 1;
    public static final int SORT_VOLUME = 2;
    public static final int SORT_OI = 3;

    /** Sorts a stock's options in place (desktop-testable; MainActivity calls it). */
    public static void sortOptions(List<Suggestion> options, final int key, final int dir) {
        Collections.sort(options, new Comparator<Suggestion>() {
            @Override public int compare(Suggestion a, Suggestion b) {
                int c;
                if (key == SORT_ASK) {
                    double av = a.ask == null ? -1 : a.ask;
                    double bv = b.ask == null ? -1 : b.ask;
                    c = Double.compare(av, bv);
                } else if (key == SORT_VOLUME) {
                    c = Long.compare(a.volumeNum(), b.volumeNum());
                } else if (key == SORT_OI) {
                    c = Long.compare(a.openInterestNum(), b.openInterestNum());
                } else {
                    c = Double.compare(a.strike, b.strike);
                }
                return dir * c;
            }
        });
    }

    /** "NVIDIA Corporation Common Stock" -> "NVIDIA Corporation". */
    private static String cleanName(String raw) {
        if (raw == null || raw.isEmpty()) return null;
        String[] suffixes = {" Common Stock", " Class A Common Stock",
                " Class C Common Stock", " Ordinary Shares", " Common Shares"};
        for (String s : suffixes) {
            if (raw.endsWith(s)) return raw.substring(0, raw.length() - s.length());
        }
        return raw;
    }

    public static String priceLabel(double price) {
        if (price < 1) return String.format(Locale.US, "$%.2f", price);
        return String.format(Locale.US, "$%.2f", price);
    }

    /** Human-readable rendering for the notification and the saved last scan. */
    public static String format(Result res) {
        StringBuilder sb = new StringBuilder();
        SimpleDateFormat f = new SimpleDateFormat("EEE MMM d, h:mm a", Locale.US);
        f.setTimeZone(TimeZone.getTimeZone("America/New_York"));
        sb.append("Scanned ").append(f.format(new Date(res.timeMillis))).append(" ET\n");
        sb.append("Largest: ").append(join(res.largest)).append("\n");
        sb.append("Most active: ").append(join(res.mostActive)).append("\n");
        if (!res.favourites.isEmpty()) {
            sb.append("Favourites: ").append(join(res.favourites)).append("\n");
        }
        sb.append("Max price: ").append(priceLabel(res.maxPrice)).append("\n");
        sb.append("Data: ").append(res.dataSource).append("\n\n");
        if (res.error != null) {
            sb.append(res.error).append("\n");
            return sb.toString();
        }
        int n = res.suggestionCount();
        if (n == 0) {
            sb.append("No 0DTE options at ").append(priceLabel(res.maxPrice))
                    .append(" or less today.\n");
            sb.append("(On weekends and holidays there is no expiry.)\n");
        } else {
            sb.append(n).append(" cheap 0DTE option").append(n == 1 ? "" : "s").append(":\n\n");
            for (StockResult sr : res.stocks) {
                if (sr.options.isEmpty()) continue;
                sb.append(sr.symbol);
                if (sr.underlyingPrice > 0) {
                    sb.append(" $").append(String.format(Locale.US, "%.2f", sr.underlyingPrice));
                }
                sb.append(" ").append(arrow(sr.directionPct)).append(" ")
                        .append(String.format(Locale.US, "%+.2f%%", sr.directionPct))
                        .append(" (").append(sr.directionLabel).append(")\n");
                for (Suggestion s : sr.options) {
                    sb.append("  ").append(s.type).append(" ").append(s.money(s.strike))
                            .append(" exp ").append(s.expiryShort())
                            .append("  ask ").append(fmt(s.ask))
                            .append("  last ").append(fmt(s.last))
                            .append("  vol ").append(s.volume)
                            .append("  OI ").append(s.openInterest).append("\n");
                }
            }
        }
        for (StockResult sr : res.stocks) {
            if (sr.note != null) sb.append("\n· ").append(sr.note);
        }
        sb.append("\n");
        return sb.toString();
    }

    public static String arrow(double pct) {
        if (pct > 0.05) return "\u25B2";   // ▲
        if (pct < -0.05) return "\u25BC";  // ▼
        return "\u25AC";                    // ▬
    }

    private static String fmt(Double v) {
        if (v == null) return "--";
        return String.format(Locale.US, "$%.2f", v);
    }

    private static String join(List<String> list) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < list.size(); i++) {
            if (i > 0) sb.append(", ");
            sb.append(list.get(i));
        }
        return sb.toString();
    }

    // ---- JSON persistence (last scan restored on launch) ----

    public static String toJson(Result res) {
        try {
            JSONObject j = new JSONObject();
            j.put("time", res.timeMillis);
            j.put("maxPrice", res.maxPrice);
            j.put("dataSource", res.dataSource);
            j.put("largest", new JSONArray(res.largest));
            j.put("mostActive", new JSONArray(res.mostActive));
            j.put("favourites", new JSONArray(res.favourites));
            if (res.error != null) j.put("error", res.error);
            JSONArray stocks = new JSONArray();
            for (StockResult sr : res.stocks) {
                JSONObject s = new JSONObject();
                s.put("symbol", sr.symbol);
                if (sr.name != null) s.put("name", sr.name);
                s.put("under", sr.underlyingPrice);
                s.put("pct", sr.directionPct);
                s.put("label", sr.directionLabel);
                s.put("fav", sr.favourite);
                if (sr.note != null) s.put("note", sr.note);
                JSONArray opts = new JSONArray();
                for (Suggestion o : sr.options) {
                    JSONObject oo = new JSONObject();
                    oo.put("type", o.type);
                    oo.put("strike", o.strike);
                    if (o.bid != null) oo.put("bid", o.bid);
                    if (o.ask != null) oo.put("ask", o.ask);
                    if (o.last != null) oo.put("last", o.last);
                    oo.put("vol", o.volume);
                    oo.put("oi", o.openInterest);
                    oo.put("expDays", o.daysToExpiry);
                    if (o.expiryLabel != null) oo.put("exp", o.expiryLabel);
                    opts.put(oo);
                }
                s.put("options", opts);
                stocks.put(s);
            }
            j.put("stocks", stocks);
            return j.toString();
        } catch (Exception e) {
            return null;
        }
    }

    public static Result fromJson(String json) {
        if (json == null) return null;
        try {
            JSONObject j = new JSONObject(json);
            Result res = new Result();
            res.timeMillis = j.optLong("time", 0);
            res.maxPrice = j.optDouble("maxPrice", 0.05);
            res.dataSource = j.optString("dataSource", "Nasdaq / Yahoo");
            res.largest = strList(j.optJSONArray("largest"));
            res.mostActive = strList(j.optJSONArray("mostActive"));
            res.favourites = strList(j.optJSONArray("favourites"));
            res.error = j.optString("error", null);
            JSONArray stocks = j.optJSONArray("stocks");
            if (stocks != null) {
                for (int i = 0; i < stocks.length(); i++) {
                    JSONObject s = stocks.optJSONObject(i);
                    if (s == null) continue;
                    StockResult sr = new StockResult();
                    sr.symbol = s.optString("symbol", "");
                    sr.name = s.optString("name", null);
                    sr.underlyingPrice = s.optDouble("under", 0);
                    sr.directionPct = s.optDouble("pct", 0);
                    sr.directionLabel = s.optString("label", "today");
                    sr.favourite = s.optBoolean("fav", false);
                    sr.note = s.optString("note", null);
                    JSONArray opts = s.optJSONArray("options");
                    if (opts != null) {
                        for (int k = 0; k < opts.length(); k++) {
                            JSONObject oo = opts.optJSONObject(k);
                            if (oo == null) continue;
                            Suggestion o = new Suggestion();
                            o.symbol = sr.symbol;
                            o.type = oo.optString("type", "");
                            o.strike = oo.optDouble("strike", 0);
                            o.bid = oo.isNull("bid") ? null : oo.optDouble("bid");
                            o.ask = oo.isNull("ask") ? null : oo.optDouble("ask");
                            o.last = oo.isNull("last") ? null : oo.optDouble("last");
                            o.volume = oo.optString("vol", "--");
                            o.openInterest = oo.optString("oi", "--");
                            o.daysToExpiry = oo.optInt("expDays", 0);
                            o.expiryLabel = oo.optString("exp", null);
                            o.underlyingPrice = sr.underlyingPrice;
                            o.directionPct = sr.directionPct;
                            o.directionLabel = sr.directionLabel;
                            sr.options.add(o);
                        }
                    }
                    res.stocks.add(sr);
                }
            }
            return res;
        } catch (Exception e) {
            return null;
        }
    }

    private static List<String> strList(JSONArray a) {
        List<String> out = new ArrayList<String>();
        if (a == null) return out;
        for (int i = 0; i < a.length(); i++) out.add(a.optString(i, ""));
        return out;
    }
}
