package com.hana.zdte;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;

public class Prefs {
    private static final String FILE = "zdte";
    private static final String KEY_DAILY = "daily_scan";
    private static final String KEY_LAST_TEXT = "last_text";
    private static final String KEY_LAST_TIME = "last_time";
    private static final String KEY_LAST_JSON = "last_json";
    private static final String KEY_MAX_CENTS = "max_price_cents";
    private static final String KEY_TOP_LARGEST = "top_largest_n";
    private static final String KEY_TOP_ACTIVE = "top_active_n";
    private static final String KEY_FAVOURITES = "favourites"; // comma-separated tickers
    private static final String KEY_STRIKE_RANGE = "strike_range_pct";
    private static final String KEY_CHART_RANGE = "chart_range";
    private static final String KEY_EXPIRY_DAYS = "expiry_days"; // v1.3 single slider
    private static final String KEY_EXPIRY_MIN = "expiry_min_days";
    private static final String KEY_EXPIRY_MAX = "expiry_max_days";
    private static final String KEY_SORT_KEY = "sort_key";
    private static final String KEY_SORT_DIR = "sort_dir";
    private static final String KEY_QT_REFRESH = "qt_refresh_token";
    private static final String KEY_QT_ACCESS = "qt_access_token";
    private static final String KEY_QT_ACCESS_EXP = "qt_access_expiry";
    private static final String KEY_QT_API_SERVER = "qt_api_server";
    private static final String KEY_QT_USE = "qt_use";

    public static final int DEFAULT_MAX_CENTS = 5;   // $0.05
    public static final int MAX_CENTS_LIMIT = 200;   // $2.00
    public static final int DEFAULT_TOP_N = 10;
    public static final int DEFAULT_STRIKE_RANGE_PCT = 100; // ±100% = show all
    public static final int DEFAULT_EXPIRY_DAYS = 0; // 0 = expiring today only
    public static final int MAX_EXPIRY_DAYS = 365;   // next year

    public static boolean dailyEnabled(Context c) {
        return prefs(c).getBoolean(KEY_DAILY, true);
    }

    public static void setDailyEnabled(Context c, boolean v) {
        prefs(c).edit().putBoolean(KEY_DAILY, v).apply();
    }

    /** Max option price in cents (1–200). */
    public static int maxPriceCents(Context c) {
        int v = prefs(c).getInt(KEY_MAX_CENTS, DEFAULT_MAX_CENTS);
        if (v < 1) v = 1;
        if (v > MAX_CENTS_LIMIT) v = MAX_CENTS_LIMIT;
        return v;
    }

    public static void setMaxPriceCents(Context c, int cents) {
        prefs(c).edit().putInt(KEY_MAX_CENTS, cents).apply();
    }

    public static int topLargestN(Context c) {
        int v = prefs(c).getInt(KEY_TOP_LARGEST, DEFAULT_TOP_N);
        if (v < 1) v = 1;
        if (v > 20) v = 20;
        return v;
    }

    public static void setTopLargestN(Context c, int n) {
        prefs(c).edit().putInt(KEY_TOP_LARGEST, n).apply();
    }

    public static int topActiveN(Context c) {
        int v = prefs(c).getInt(KEY_TOP_ACTIVE, DEFAULT_TOP_N);
        if (v < 1) v = 1;
        if (v > 20) v = 20;
        return v;
    }

    public static void setTopActiveN(Context c, int n) {
        prefs(c).edit().putInt(KEY_TOP_ACTIVE, n).apply();
    }

    /** Strike-range filter: only show options whose strike is within ±pct%
     * of the ticker price (1–100; 100 = show all). */
    public static int strikeRangePct(Context c) {
        int v = prefs(c).getInt(KEY_STRIKE_RANGE, DEFAULT_STRIKE_RANGE_PCT);
        if (v < 1) v = 1;
        if (v > 100) v = 100;
        return v;
    }

    public static void setStrikeRangePct(Context c, int pct) {
        prefs(c).edit().putInt(KEY_STRIKE_RANGE, pct).apply();
    }

    /** Last chart range the user picked (1D/5D/30D/6M/1Y). */
    public static String chartRange(Context c) {
        String r = prefs(c).getString(KEY_CHART_RANGE, "1D");
        return r == null ? "1D" : r;
    }

    public static void setChartRange(Context c, String range) {
        prefs(c).edit().putString(KEY_CHART_RANGE, range).apply();
    }

    /** Expiry window: only options expiring within this many days are
     * scanned (0 = today only, 365 = up to a year out). */
    public static int expiryDays(Context c) {
        return expiryMaxDays(c); // v1.3 single value is now the window's end
    }

    public static void setExpiryDays(Context c, int days) {
        setExpiryMaxDays(c, days);
    }

    /** Earliest expiry in the window (days out, 0 = today). */
    public static int expiryMinDays(Context c) {
        int v = prefs(c).getInt(KEY_EXPIRY_MIN, 0);
        if (v < 0) v = 0;
        if (v > MAX_EXPIRY_DAYS) v = MAX_EXPIRY_DAYS;
        return v;
    }

    public static void setExpiryMinDays(Context c, int days) {
        prefs(c).edit().putInt(KEY_EXPIRY_MIN, days).apply();
    }

    /** Latest expiry in the window (days out). Migrates the v1.3 value. */
    public static int expiryMaxDays(Context c) {
        if (!prefs(c).contains(KEY_EXPIRY_MAX)) {
            int old = prefs(c).getInt(KEY_EXPIRY_DAYS, DEFAULT_EXPIRY_DAYS);
            return old;
        }
        int v = prefs(c).getInt(KEY_EXPIRY_MAX, DEFAULT_EXPIRY_DAYS);
        if (v < 0) v = 0;
        if (v > MAX_EXPIRY_DAYS) v = MAX_EXPIRY_DAYS;
        return v;
    }

    public static void setExpiryMaxDays(Context c, int days) {
        prefs(c).edit().putInt(KEY_EXPIRY_MAX, days).apply();
    }

    // ---------------- Questrade ----------------

    /** Stored refresh token (empty = not connected). App-private storage only. */
    public static String questradeRefreshToken(Context c) {
        return prefs(c).getString(KEY_QT_REFRESH, "");
    }

    public static String questradeAccessToken(Context c) {
        return prefs(c).getString(KEY_QT_ACCESS, "");
    }

    public static long questradeAccessExpiry(Context c) {
        return prefs(c).getLong(KEY_QT_ACCESS_EXP, 0);
    }

    public static String questradeApiServer(Context c) {
        return prefs(c).getString(KEY_QT_API_SERVER, "");
    }

    /** Persist the (rotated) tokens after an exchange. */
    public static void setQuestradeTokens(Context c, String refresh, String access,
                                          long accessExpiryMs, String apiServer) {
        prefs(c).edit()
                .putString(KEY_QT_REFRESH, refresh == null ? "" : refresh)
                .putString(KEY_QT_ACCESS, access == null ? "" : access)
                .putLong(KEY_QT_ACCESS_EXP, accessExpiryMs)
                .putString(KEY_QT_API_SERVER, apiServer == null ? "" : apiServer)
                .apply();
    }

    public static void clearQuestrade(Context c) {
        prefs(c).edit()
                .remove(KEY_QT_REFRESH)
                .remove(KEY_QT_ACCESS)
                .remove(KEY_QT_ACCESS_EXP)
                .remove(KEY_QT_API_SERVER)
                .apply();
    }

    /** "Use Questrade data when connected" switch. */
    public static boolean questradeUse(Context c) {
        return prefs(c).getBoolean(KEY_QT_USE, true);
    }

    public static void setQuestradeUse(Context c, boolean use) {
        prefs(c).edit().putBoolean(KEY_QT_USE, use).apply();
    }

    /** Results-table sort: key 0=strike, 1=ask, 2=volume, 3=OI; dir +1/-1. */
    public static int sortKey(Context c) {
        return prefs(c).getInt(KEY_SORT_KEY, Scanner.SORT_STRIKE);
    }

    public static void setSortKey(Context c, int key) {
        prefs(c).edit().putInt(KEY_SORT_KEY, key).apply();
    }

    public static int sortDir(Context c) {
        int d = prefs(c).getInt(KEY_SORT_DIR, 1);
        return d >= 0 ? 1 : -1;
    }

    public static void setSortDir(Context c, int dir) {
        prefs(c).edit().putInt(KEY_SORT_DIR, dir >= 0 ? 1 : -1).apply();
    }

    /** Favourite tickers, in the order added. */
    public static List<String> favourites(Context c) {
        String s = prefs(c).getString(KEY_FAVOURITES, "");
        List<String> out = new ArrayList<String>();
        if (s == null || s.isEmpty()) return out;
        for (String part : s.split(",")) {
            String t = part.trim().toUpperCase(java.util.Locale.US);
            if (!t.isEmpty() && !out.contains(t)) out.add(t);
        }
        return out;
    }

    public static void setFavourites(Context c, List<String> favs) {
        StringBuilder sb = new StringBuilder();
        LinkedHashSet<String> seen = new LinkedHashSet<String>();
        for (String f : favs) {
            String t = f.trim().toUpperCase(java.util.Locale.US);
            if (!t.isEmpty() && seen.add(t)) {
                if (sb.length() > 0) sb.append(",");
                sb.append(t);
            }
        }
        prefs(c).edit().putString(KEY_FAVOURITES, sb.toString()).apply();
    }

    public static void addFavourite(Context c, String ticker) {
        List<String> favs = favourites(c);
        String t = ticker.trim().toUpperCase(java.util.Locale.US);
        if (!t.isEmpty() && !favs.contains(t)) {
            favs.add(t);
            setFavourites(c, favs);
        }
    }

    public static void removeFavourite(Context c, String ticker) {
        List<String> favs = favourites(c);
        favs.remove(ticker.trim().toUpperCase(java.util.Locale.US));
        setFavourites(c, favs);
    }

    public static String lastText(Context c) {
        return prefs(c).getString(KEY_LAST_TEXT, null);
    }

    public static long lastTime(Context c) {
        return prefs(c).getLong(KEY_LAST_TIME, 0);
    }

    public static String lastJson(Context c) {
        return prefs(c).getString(KEY_LAST_JSON, null);
    }

    public static void saveResult(Context c, String text, String json, long timeMillis) {
        prefs(c).edit()
                .putString(KEY_LAST_TEXT, text)
                .putString(KEY_LAST_JSON, json)
                .putLong(KEY_LAST_TIME, timeMillis)
                .apply();
    }

    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences(FILE, Context.MODE_PRIVATE);
    }
}
