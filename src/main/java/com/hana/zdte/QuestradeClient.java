package com.hana.zdte;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.UnsupportedEncodingException;
import java.net.URLEncoder;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TimeZone;

/**
 * Questrade IQ API (verified against Questrade's docs Nov 27, 2026).
 *
 * Auth: the user pastes a refresh token from Questrade's App Hub
 * (my.questrade.com -> API Centre -> personal app -> Generate new token).
 * The token is exchanged at login.questrade.com for a 30-minute access
 * token + the api_server URL; the refresh token rotates on each exchange
 * and is persisted immediately. Tokens live only in the app's private
 * storage and are sent only to Questrade — never to any other server.
 *
 * Data used: symbol search, option-chain structure, option quotes
 * (bid/ask/last/volume/OI) and the underlying quote. This gives real
 * (account-level) prices and every expiry Questrade lists — unlike the
 * free Nasdaq chain, which only returns the nearest expiries.
 * On any failure the caller falls back to the Nasdaq/Yahoo path.
 */
public class QuestradeClient {

    private static final String LOGIN_HOST = "https://login.questrade.com";
    private static final int QUOTE_CHUNK = 100; // max optionIds per POST

    /** In-memory session; persisted to Prefs whenever it changes. */
    public static class Session {
        public String accessToken;
        public String refreshToken;
        public String apiServer;      // e.g. https://api01.iq.questrade.com
        public long accessExpiryMs;   // epoch millis
    }

    private static Session session = new Session();
    private static final Object TOKEN_LOCK = new Object();
    private static final Map<String, Long> symbolIds =
            new HashMap<String, Long>();

    /** Test-only hook (same pattern as HttpUtil.testBodies). */
    public static void setTestSession(String accessToken, String apiServer) {
        session.accessToken = accessToken;
        session.apiServer = apiServer;
        session.accessExpiryMs = System.currentTimeMillis() + 3600_000L;
        session.refreshToken = "test";
    }

    /** Loads stored tokens into the session (call on app start). */
    public static void init(Context c) {
        if (c == null) return;
        session.refreshToken = Prefs.questradeRefreshToken(c);
        session.accessToken = Prefs.questradeAccessToken(c);
        session.apiServer = Prefs.questradeApiServer(c);
        session.accessExpiryMs = Prefs.questradeAccessExpiry(c);
    }

    public static boolean isConnected() {
        return session.refreshToken != null && !session.refreshToken.isEmpty();
    }

    public static boolean useQuestrade(Context c) {
        return c != null && Prefs.questradeUse(c) && isConnected();
    }

    // ---------------- auth ----------------

    /** Parses a token-exchange response. Null when it carries no access token. */
    public static Session parseTokenResponse(String body) {
        if (body == null) return null;
        try {
            JSONObject j = new JSONObject(body);
            String access = j.optString("access_token", "");
            if (access.isEmpty()) return null;
            Session s = new Session();
            s.accessToken = access;
            s.refreshToken = j.optString("refresh_token", null);
            long expiresIn = j.optLong("expires_in", 1800);
            s.accessExpiryMs = System.currentTimeMillis()
                    + expiresIn * 1000L - 60_000L; // 1-minute safety margin
            s.apiServer = normalizeApiServer(j.optString("api_server", ""));
            return s;
        } catch (Exception e) {
            return null;
        }
    }

    /** "https://api01.iq.questrade.com[/][v1]" -> "https://api01.iq.questrade.com". */
    public static String normalizeApiServer(String raw) {
        if (raw == null) return "";
        String s = raw.trim();
        while (s.endsWith("/")) s = s.substring(0, s.length() - 1);
        if (s.endsWith("/v1")) s = s.substring(0, s.length() - 3);
        return s;
    }

    private static String exchangeToken(String refreshToken) {
        try {
            String url = LOGIN_HOST + "/oauth2/token?grant_type=refresh_token"
                    + "&refresh_token=" + URLEncoder.encode(refreshToken, "UTF-8");
            return HttpUtil.get(url, null);
        } catch (UnsupportedEncodingException e) {
            return null;
        }
    }

    /**
     * Connects with a pasted refresh token: exchanges it, stores the session,
     * and validates it with GET /v1/time. Returns null on success, or a
     * short error message for the UI.
     */
    public static String connect(Context c, String refreshToken) {
        String token = refreshToken == null ? "" : refreshToken.trim();
        if (token.isEmpty()) return "Paste the refresh token from Questrade's App Hub.";
        Session s = parseTokenResponse(exchangeToken(token));
        if (s == null || s.apiServer.isEmpty()) {
            return "Questrade rejected the token (check it, or generate a new one — "
                    + "tokens expire 7 days after they are generated).";
        }
        if (s.refreshToken == null || s.refreshToken.isEmpty()) {
            s.refreshToken = token; // server did not rotate it this time
        }
        synchronized (TOKEN_LOCK) {
            session = s;
        }
        persist(c);
        String time = apiGet(c, "/time", false);
        if (time == null) return "Token accepted, but the Questrade API did not answer.";
        return null;
    }

    /** Clears the stored tokens (best-effort revoke, then wipe locally). */
    public static void disconnect(Context c) {
        synchronized (TOKEN_LOCK) {
            if (session.refreshToken != null && !session.refreshToken.isEmpty()) {
                try {
                    String url = LOGIN_HOST + "/oauth2/revoke?token="
                            + URLEncoder.encode(session.refreshToken, "UTF-8");
                    HttpUtil.get(url, null);
                } catch (Exception e) {
                    // revoke is best-effort; the local wipe below is what matters
                }
            }
            session = new Session();
        }
        if (c != null) Prefs.clearQuestrade(c);
    }

    private static void persist(Context c) {
        if (c == null) return;
        Prefs.setQuestradeTokens(c, session.refreshToken, session.accessToken,
                session.accessExpiryMs, session.apiServer);
    }

    /** A valid access token, refreshing it first when it expired. Null on failure. */
    public static String ensureAccessToken(Context c) {
        synchronized (TOKEN_LOCK) {
            long now = System.currentTimeMillis();
            if (session.accessToken != null && !session.accessToken.isEmpty()
                    && session.accessExpiryMs > now) {
                return session.accessToken;
            }
            if (session.refreshToken == null || session.refreshToken.isEmpty()) return null;
            Session s = parseTokenResponse(exchangeToken(session.refreshToken));
            if (s == null) return null;
            if (s.refreshToken == null || s.refreshToken.isEmpty()) {
                s.refreshToken = session.refreshToken;
            }
            session = s;
            persist(c);
            return session.accessToken;
        }
    }

    // ---------------- API calls ----------------

    private static Map<String, String> authHeaders(String accessToken) {
        Map<String, String> h = new HashMap<String, String>();
        h.put("Authorization", "Bearer " + accessToken);
        h.put("Accept", "application/json");
        return h;
    }

    private static String apiBase() {
        return session.apiServer == null ? "" : session.apiServer;
    }

    /** GET {apiServer}/v1{path}. Refreshes once on 401 and retries. */
    public static String apiGet(Context c, String path, boolean retryOn401) {
        String token = ensureAccessToken(c);
        if (token == null || apiBase().isEmpty()) return null;
        HttpUtil.Resp r = HttpUtil.getResp(apiBase() + "/v1" + path, authHeaders(token));
        if (r != null && r.code == 401 && retryOn401) {
            synchronized (TOKEN_LOCK) {
                session.accessExpiryMs = 0; // force a refresh
            }
            token = ensureAccessToken(c);
            if (token == null) return null;
            r = HttpUtil.getResp(apiBase() + "/v1" + path, authHeaders(token));
        }
        return r == null ? null : r.body;
    }

    /** POST {apiServer}/v1{path} with a JSON body. Same 401 retry. */
    public static String apiPostJson(Context c, String path, String jsonBody) {
        String token = ensureAccessToken(c);
        if (token == null || apiBase().isEmpty()) return null;
        HttpUtil.Resp r = HttpUtil.postJson(apiBase() + "/v1" + path, jsonBody,
                authHeaders(token));
        if (r != null && r.code == 401) {
            synchronized (TOKEN_LOCK) {
                session.accessExpiryMs = 0;
            }
            token = ensureAccessToken(c);
            if (token == null) return null;
            r = HttpUtil.postJson(apiBase() + "/v1" + path, jsonBody, authHeaders(token));
        }
        return r == null ? null : r.body;
    }

    // ---------------- symbols & quotes ----------------

    /** Questrade symbolId for a ticker (cached). 0 when not found. */
    public static long resolveSymbolId(Context c, String symbol) {
        Long cached = symbolIds.get(symbol);
        if (cached != null) return cached;
        String body = apiGet(c, "/symbols/search?prefix=" + symbol, true);
        long id = 0;
        if (body != null) {
            try {
                JSONArray arr = new JSONObject(body).optJSONArray("symbols");
                if (arr != null) {
                    JSONObject fallback = null;
                    for (int i = 0; i < arr.length(); i++) {
                        JSONObject s = arr.optJSONObject(i);
                        if (s == null) continue;
                        if (!symbol.equalsIgnoreCase(s.optString("symbol", ""))) continue;
                        if (fallback == null) fallback = s;
                        if ("Stock".equalsIgnoreCase(s.optString("securityType", ""))) {
                            fallback = s;
                            break;
                        }
                    }
                    if (fallback != null) id = fallback.optLong("symbolId", 0);
                }
            } catch (Exception e) {
                // leave 0
            }
        }
        if (id != 0) symbolIds.put(symbol, id);
        return id;
    }

    /** Last trade price for the underlying (0 when unknown). */
    public static double underlyingPrice(Context c, long symbolId) {
        String body = apiGet(c, "/markets/quotes?ids=" + symbolId, true);
        if (body == null) return 0;
        try {
            JSONArray arr = new JSONObject(body).optJSONArray("quotes");
            if (arr == null || arr.length() == 0) return 0;
            JSONObject q = arr.optJSONObject(0);
            if (!q.isNull("lastTradePrice")) return q.optDouble("lastTradePrice");
            double bid = q.optDouble("bidPrice", 0);
            double ask = q.optDouble("askPrice", 0);
            if (bid > 0 && ask > 0) return (bid + ask) / 2;
            return 0;
        } catch (Exception e) {
            return 0;
        }
    }

    // ---------------- option chain ----------------

    /** One strike's call/put ids from the chain structure. */
    private static class StrikeIds {
        double strike;
        long callId;
        long putId;
    }

    /** One expiry group with its strikes. */
    private static class ExpiryGroup {
        int daysToExpiry;
        String label; // "Nov 30"
        List<StrikeIds> strikes = new ArrayList<StrikeIds>();
    }

    /** Days from today (NY) to an ISO expiry date ("2026-11-27T00:00:00..."). */
    private static int daysToExpiry(String isoDate) {
        try {
            String day = isoDate.substring(0, 10); // yyyy-MM-dd
            SimpleDateFormat in = new SimpleDateFormat("yyyy-MM-dd", Locale.US);
            in.setTimeZone(TimeZone.getTimeZone("America/New_York"));
            SimpleDateFormat dayFmt = new SimpleDateFormat("yyyy-MM-dd", Locale.US);
            dayFmt.setTimeZone(TimeZone.getTimeZone("America/New_York"));
            long todayMs = dayFmt.parse(dayFmt.format(new Date())).getTime();
            long expMs = in.parse(day).getTime();
            return (int) ((expMs - todayMs) / 86400000L);
        } catch (Exception e) {
            return -1;
        }
    }

    private static String shortExpiry(String isoDate) {
        try {
            String day = isoDate.substring(0, 10);
            SimpleDateFormat in = new SimpleDateFormat("yyyy-MM-dd", Locale.US);
            in.setTimeZone(TimeZone.getTimeZone("America/New_York"));
            SimpleDateFormat out = new SimpleDateFormat("MMM d", Locale.US);
            out.setTimeZone(TimeZone.getTimeZone("America/New_York"));
            return out.format(in.parse(day));
        } catch (Exception e) {
            return isoDate;
        }
    }

    /**
     * Option chain from Questrade: structure first (expiries + strikes),
     * then quotes for the option ids in the window. Returns null on any
     * failure (caller falls back to Nasdaq).
     */
    public static NasdaqClient.Chain optionChain(Context c, String symbol, double maxPrice,
                                                 int minExpDays, int maxExpDays) {
        long id = resolveSymbolId(c, symbol);
        if (id == 0) return null;
        double under = underlyingPrice(c, id);

        String body = apiGet(c, "/symbols/" + id + "/options", true);
        if (body == null) return null;
        List<ExpiryGroup> groups = new ArrayList<ExpiryGroup>();
        try {
            JSONArray chain = new JSONObject(body).optJSONArray("optionChain");
            if (chain == null) return null;
            for (int i = 0; i < chain.length(); i++) {
                JSONObject exp = chain.optJSONObject(i);
                if (exp == null) continue;
                int days = daysToExpiry(exp.optString("expiryDate", ""));
                if (days < minExpDays || days > maxExpDays) continue;
                ExpiryGroup g = new ExpiryGroup();
                g.daysToExpiry = days;
                g.label = shortExpiry(exp.optString("expiryDate", ""));
                JSONArray roots = exp.optJSONArray("chainPerRoot");
                if (roots == null) continue;
                for (int j = 0; j < roots.length(); j++) {
                    JSONObject root = roots.optJSONObject(j);
                    if (root == null) continue;
                    JSONArray strikes = root.optJSONArray("chainPerStrikePrice");
                    if (strikes == null) continue;
                    for (int k = 0; k < strikes.length(); k++) {
                        JSONObject s = strikes.optJSONObject(k);
                        if (s == null) continue;
                        double strike = s.optDouble("strikePrice", 0);
                        // Fetch only strikes near the money: a cheap option
                        // never sits beyond ±50% of the underlying.
                        if (under > 0 && Math.abs(strike - under) / under > 0.5) continue;
                        StrikeIds si = new StrikeIds();
                        si.strike = strike;
                        si.callId = s.optLong("callSymbolId", 0);
                        si.putId = s.optLong("putSymbolId", 0);
                        g.strikes.add(si);
                    }
                }
                if (!g.strikes.isEmpty()) groups.add(g);
            }
        } catch (Exception e) {
            return null;
        }
        if (groups.isEmpty()) {
            // No expiries in the window, but the chain itself loaded: return
            // an empty chain with the underlying price so the caller can say so.
            NasdaqClient.Chain empty = new NasdaqClient.Chain();
            empty.underlyingPrice = under;
            return empty;
        }

        // Map option symbolId -> (strike, type, expiry group).
        Map<Long, StrikeIds> byId = new HashMap<Long, StrikeIds>();
        Map<Long, ExpiryGroup> groupById = new HashMap<Long, ExpiryGroup>();
        Map<Long, String> typeById = new HashMap<Long, String>();
        List<Long> ids = new ArrayList<Long>();
        for (ExpiryGroup g : groups) {
            for (StrikeIds si : g.strikes) {
                if (si.callId != 0) {
                    ids.add(si.callId);
                    byId.put(si.callId, si);
                    groupById.put(si.callId, g);
                    typeById.put(si.callId, "CALL");
                }
                if (si.putId != 0) {
                    ids.add(si.putId);
                    byId.put(si.putId, si);
                    groupById.put(si.putId, g);
                    typeById.put(si.putId, "PUT");
                }
            }
        }

        NasdaqClient.Chain chain = new NasdaqClient.Chain();
        chain.underlyingPrice = under;
        for (int start = 0; start < ids.size(); start += QUOTE_CHUNK) {
            List<Long> chunk = ids.subList(start, Math.min(ids.size(), start + QUOTE_CHUNK));
            StringBuilder sb = new StringBuilder("{\"optionIds\":[");
            for (int i = 0; i < chunk.size(); i++) {
                if (i > 0) sb.append(',');
                sb.append(chunk.get(i));
            }
            sb.append("]}");
            String quotesBody = apiPostJson(c, "/markets/quotes/options", sb.toString());
            if (quotesBody == null) return null;
            try {
                JSONArray quotes = new JSONObject(quotesBody).optJSONArray("optionQuotes");
                if (quotes == null) continue;
                for (int i = 0; i < quotes.length(); i++) {
                    JSONObject q = quotes.optJSONObject(i);
                    if (q == null) continue;
                    long qid = q.optLong("symbolId", 0);
                    StrikeIds si = byId.get(qid);
                    ExpiryGroup g = groupById.get(qid);
                    if (si == null || g == null) continue;
                    Double ask = q.isNull("askPrice") ? null : q.optDouble("askPrice");
                    Double last = q.isNull("lastTradePrice") ? null : q.optDouble("lastTradePrice");
                    Double price = (ask != null && ask > 0) ? ask : last;
                    if (price == null || price > maxPrice) continue;
                    Suggestion s = new Suggestion();
                    s.symbol = symbol;
                    s.type = typeById.get(qid);
                    s.strike = si.strike;
                    s.bid = q.isNull("bidPrice") ? null : q.optDouble("bidPrice");
                    s.ask = ask;
                    s.last = last;
                    s.volume = q.isNull("volume") ? "--" : String.valueOf(q.optLong("volume"));
                    s.openInterest = q.isNull("openInterest") ? "--"
                            : String.valueOf(q.optLong("openInterest"));
                    s.underlyingPrice = under;
                    s.daysToExpiry = g.daysToExpiry;
                    s.expiryLabel = g.label;
                    chain.options.add(s);
                }
            } catch (Exception e) {
                return null;
            }
        }
        return chain;
    }
}
