package com.hana.zdte;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.DashPathEffect;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.View;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;

/**
 * Price line chart with volume bars, in the style of the reference
 * screenshot: coloured line (green up / red down) with a soft fill under
 * it, grey volume bars along the bottom, and a dot on the last point.
 * Pure Canvas — no chart library.
 */
public class PriceChartView extends View {

    private static final int GREEN = 0xFF34A853;
    private static final int RED = 0xFFEA4335;
    private static final int VOLUME_GREY = 0xFF5F6368;
    private static final int GRID_GREY = 0xFF3C4043;

    private ChartData data;
    private final Paint linePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint volPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint dotPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint crossPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint tipBgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint tipPricePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint tipTimePaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    /** Dragged point: -1 = none. Kept until the next drag or new data. */
    private int selectedIndex = -1;
    private float[] lastXs;
    private float[] lastYs;
    private float lastPadL;
    private float lastPadR;
    private float lastChartBottom;
    private float downX;
    private float downY;

    public PriceChartView(Context context) {
        super(context);
        init();
    }

    public PriceChartView(Context context, AttributeSet attrs) {
        super(context, attrs);
        init();
    }

    private void init() {
        linePaint.setStyle(Paint.Style.STROKE);
        linePaint.setStrokeWidth(dp(2));
        linePaint.setStrokeJoin(Paint.Join.ROUND);
        linePaint.setStrokeCap(Paint.Cap.ROUND);
        fillPaint.setStyle(Paint.Style.FILL);
        volPaint.setStyle(Paint.Style.FILL);
        volPaint.setColor(VOLUME_GREY);
        dotPaint.setStyle(Paint.Style.FILL);
        textPaint.setColor(0xFF9AA0A6);
        textPaint.setTextSize(dp(12));
        crossPaint.setStyle(Paint.Style.STROKE);
        crossPaint.setColor(0xFF9AA0A6);
        crossPaint.setStrokeWidth(1);
        crossPaint.setPathEffect(new DashPathEffect(new float[]{dp(4), dp(4)}, 0));
        tipBgPaint.setStyle(Paint.Style.FILL);
        tipBgPaint.setColor(0xFF202124);
        tipBgPaint.setStrokeWidth(1);
        tipPricePaint.setColor(Color.WHITE);
        tipPricePaint.setTextSize(dp(14));
        tipPricePaint.setFakeBoldText(true);
        tipTimePaint.setColor(0xFF9AA0A6);
        tipTimePaint.setTextSize(dp(12));
    }

    private float dp(float v) {
        return v * getResources().getDisplayMetrics().density;
    }

    public void setData(ChartData d) {
        data = d;
        selectedIndex = -1;
        invalidate();
    }

    public ChartData getData() {
        return data;
    }

    /** Drag across the chart: snaps to the nearest point and shows its
     * price and time. Horizontal drags keep the ScrollView out of the way. */
    @Override
    public boolean onTouchEvent(MotionEvent e) {
        if (data == null || data.closes == null || data.closes.length < 2) {
            return super.onTouchEvent(e);
        }
        switch (e.getAction()) {
            case MotionEvent.ACTION_DOWN:
                downX = e.getX();
                downY = e.getY();
                selectNearest(e.getX());
                return true;
            case MotionEvent.ACTION_MOVE:
                float dx = Math.abs(e.getX() - downX);
                float dy = Math.abs(e.getY() - downY);
                if (dx > dy && dx > dp(4)) {
                    getParent().requestDisallowInterceptTouchEvent(true);
                }
                selectNearest(e.getX());
                return true;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                getParent().requestDisallowInterceptTouchEvent(false);
                return true;
            default:
                return super.onTouchEvent(e);
        }
    }

    private void selectNearest(float x) {
        if (lastXs == null || lastXs.length == 0) return;
        float stepX = (getWidth() - lastPadL - lastPadR) / (float) (lastXs.length - 1);
        int idx = Math.round((x - lastPadL) / stepX);
        if (idx < 0) idx = 0;
        if (idx > lastXs.length - 1) idx = lastXs.length - 1;
        if (idx != selectedIndex) {
            selectedIndex = idx;
            invalidate();
        }
    }

    /** Time label for the tooltip, in New York time. */
    private String timeLabel(long epochSeconds) {
        String pattern;
        if ("1D".equals(data.range)) {
            pattern = "h:mm a";
        } else if ("5D".equals(data.range)) {
            pattern = "EEE h:mm a";
        } else {
            pattern = "MMM d";
        }
        SimpleDateFormat f = new SimpleDateFormat(pattern, Locale.US);
        f.setTimeZone(TimeZone.getTimeZone("America/New_York"));
        return f.format(new Date(epochSeconds * 1000));
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        int w = getWidth();
        int h = getHeight();
        if (w <= 0 || h <= 0) return;
        if (data == null || data.closes == null || data.closes.length < 2) {
            canvas.drawText("No chart data", dp(8), h / 2f, textPaint);
            return;
        }

        float padL = dp(4);
        float padR = dp(4);
        float padT = dp(8);
        float volH = h * 0.18f;
        float chartH = h - volH - dp(10) - padT;
        float chartBottom = padT + chartH;

        double min = Double.MAX_VALUE;
        double max = -Double.MAX_VALUE;
        long maxVol = 0;
        for (double c : data.closes) {
            if (c < min) min = c;
            if (c > max) max = c;
        }
        for (long v : data.volumes) {
            if (v > maxVol) maxVol = v;
        }
        if (max - min < 1e-9) { max = min + 1; }

        int n = data.closes.length;
        float stepX = (w - padL - padR) / (float) (n - 1);
        float[] xs = new float[n];
        float[] ys = new float[n];
        for (int i = 0; i < n; i++) {
            xs[i] = padL + i * stepX;
            ys[i] = (float) (padT + (max - data.closes[i]) / (max - min) * chartH);
        }
        lastXs = xs;
        lastYs = ys;
        lastPadL = padL;
        lastPadR = padR;
        lastChartBottom = chartBottom;

        int color = data.lineUp() ? GREEN : RED;
        linePaint.setColor(color);
        dotPaint.setColor(color);

        // Soft fill under the line.
        Path fill = new Path();
        fill.moveTo(xs[0], chartBottom);
        for (int i = 0; i < n; i++) fill.lineTo(xs[i], ys[i]);
        fill.lineTo(xs[n - 1], chartBottom);
        fill.close();
        fillPaint.setShader(new LinearGradient(0, padT, 0, chartBottom,
                Color.argb(70, Color.red(color), Color.green(color), Color.blue(color)),
                Color.argb(0, Color.red(color), Color.green(color), Color.blue(color)),
                Shader.TileMode.CLAMP));
        canvas.drawPath(fill, fillPaint);

        // Line.
        Path line = new Path();
        line.moveTo(xs[0], ys[0]);
        for (int i = 1; i < n; i++) line.lineTo(xs[i], ys[i]);
        canvas.drawPath(line, linePaint);

        // Last-point dot.
        canvas.drawCircle(xs[n - 1], ys[n - 1], dp(4), dotPaint);

        // Dragged point: crosshair + price/time tooltip.
        if (selectedIndex >= 0 && selectedIndex < n) {
            float cx = xs[selectedIndex];
            float cy = ys[selectedIndex];
            canvas.drawLine(cx, padT, cx, chartBottom, crossPaint);
            canvas.drawLine(padL, cy, w - padR, cy, crossPaint);
            canvas.drawCircle(cx, cy, dp(5), dotPaint);
            canvas.drawCircle(cx, cy, dp(5), crossPaint);

            String priceText = "$" + String.format(Locale.US, "%,.2f",
                    data.closes[selectedIndex]);
            String timeText = (data.timestamps != null
                    && selectedIndex < data.timestamps.length)
                    ? timeLabel(data.timestamps[selectedIndex]) : "";
            float tw = Math.max(tipPricePaint.measureText(priceText),
                    tipTimePaint.measureText(timeText));
            float pad = dp(8);
            float boxW = tw + pad * 2;
            float boxH = dp(14) + dp(12) + pad * 2 + dp(4);
            float boxX = cx - boxW / 2;
            if (boxX < 0) boxX = 0;
            if (boxX + boxW > w) boxX = w - boxW;
            float boxY = cy - boxH - dp(10);
            if (boxY < 0) boxY = cy + dp(10);
            RectF box = new RectF(boxX, boxY, boxX + boxW, boxY + boxH);
            canvas.drawRoundRect(box, dp(6), dp(6), tipBgPaint);
            Paint border = new Paint(Paint.ANTI_ALIAS_FLAG);
            border.setStyle(Paint.Style.STROKE);
            border.setColor(0xFF5F6368);
            border.setStrokeWidth(1);
            canvas.drawRoundRect(box, dp(6), dp(6), border);
            canvas.drawText(priceText, boxX + pad, boxY + pad + dp(14), tipPricePaint);
            canvas.drawText(timeText, boxX + pad,
                    boxY + pad + dp(14) + dp(12) + dp(4), tipTimePaint);
        }

        // Volume bars along the bottom.
        if (maxVol > 0) {
            float barW = Math.max(1f, stepX * 0.6f);
            float volTop = chartBottom + dp(6);
            for (int i = 0; i < n; i++) {
                float bh = (float) data.volumes[i] / maxVol * volH;
                if (bh < 1) bh = 1;
                canvas.drawRect(xs[i] - barW / 2, volTop + volH - bh,
                        xs[i] + barW / 2, volTop + volH, volPaint);
            }
        }

        // Faint top divider, like the reference.
        Paint div = new Paint();
        div.setColor(GRID_GREY);
        div.setStrokeWidth(1);
        canvas.drawLine(0, 0, w, 0, div);
    }
}
