package com.hana.zdte;

/** Price history for one ticker and one range, from Yahoo's chart API. */
public class ChartData {
    public String symbol;
    public String exchange;          // e.g. "NasdaqGS"
    public double price;             // regular-market price
    public double prevClose;
    public double change;            // price - prevClose
    public double changePct;
    public long volume;
    public Double postMarketPrice;   // after-hours, null when none
    public Double preMarketPrice;    // pre-market, null when none
    public double[] closes;          // one per timestamp, nulls removed
    public long[] volumes;           // aligned with closes
    public long[] timestamps;        // epoch seconds, aligned with closes
    public String range;             // "1D", "5D", "30D", "6M", "1Y"

    /** Line colour rule, like the reference: for 1D the day's move vs the
     * previous close decides; for longer ranges the period's own move does. */
    public boolean lineUp() {
        if ("1D".equals(range)) return change >= 0;
        return isUp();
    }

    public boolean isUp() {
        return closes != null && closes.length > 1
                && closes[closes.length - 1] >= closes[0];
    }
}
