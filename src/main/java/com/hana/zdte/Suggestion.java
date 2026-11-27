package com.hana.zdte;

/** One cheap option (default $0.05 or less), with the stock's direction. */
public class Suggestion {
    public String symbol;
    public String type;            // "CALL" or "PUT"
    public double strike;
    public Double bid;             // may be null ("--")
    public Double ask;             // may be null
    public Double last;            // may be null
    public String volume;          // raw, may be "--"
    public String openInterest;    // raw, may be "--"
    public double underlyingPrice;
    public double directionPct;    // e.g. -0.98 means down 0.98%
    public String directionLabel;  // "pre-market" or "today"
    public int daysToExpiry;       // 0 = expires today (0DTE)
    public String expiryLabel;     // e.g. "Nov 25", null when unknown

    /** Short expiry label for the table: "Today" for 0DTE, else "Nov 25". */
    public String expiryShort() {
        if (daysToExpiry == 0) return "Today";
        return expiryLabel == null ? daysToExpiry + "d" : expiryLabel;
    }

    /** Numeric volume for sorting ("--" sorts last). */
    public long volumeNum() {
        return parseNum(volume);
    }

    /** Numeric open interest for sorting ("--" sorts last). */
    public long openInterestNum() {
        return parseNum(openInterest);
    }

    /** "12,345" -> 12345; "--" / empty -> -1. */
    public static long parseNum(String raw) {
        if (raw == null) return -1;
        String t = raw.replace(",", "").trim();
        if (t.isEmpty() || "--".equals(t)) return -1;
        try {
            return Long.parseLong(t);
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    /** Price used for the $0.05 test: ask when available, else last. */
    public Double price() {
        if (ask != null && ask > 0) return ask;
        return last;
    }

    public String arrow() {
        if (directionPct > 0.05) return "\u25B2";   // ▲
        if (directionPct < -0.05) return "\u25BC";  // ▼
        return "\u25AC";                            // ▬
    }

    public String money(double v) {
        if (v == Math.floor(v)) return String.format(java.util.Locale.US, "%.0f", v);
        return String.format(java.util.Locale.US, "%.2f", v);
    }
}
