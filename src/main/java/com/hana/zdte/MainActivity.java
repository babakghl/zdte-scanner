package com.hana.zdte;

import android.Manifest;
import android.app.Activity;
import android.content.pm.PackageManager;
import android.graphics.Typeface;
import android.os.Build;
import android.os.Bundle;
import android.view.View;
import android.widget.Button;
import android.widget.CompoundButton;
import android.widget.EditText;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TableLayout;
import android.widget.TableRow;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

public class MainActivity extends Activity {

    private static final int FILTER_ALL = 0;
    private static final int FILTER_CALLS = 1;
    private static final int FILTER_PUTS = 2;
    private static final String[] CHART_RANGES = {"1D", "5D", "30D", "6M", "1Y"};

    private static final int GREEN = 0xFF34A853;
    private static final int RED = 0xFFEA4335;
    private static final int GREY = 0xFF9AA0A6;

    private Button btnScan;
    private Switch swDaily;
    private TextView tvStatus;
    private LinearLayout resultsContainer;
    private LinearLayout favContainer;

    private SeekBar sbPrice;
    private TextView tvPriceValue;
    private SeekBar sbLargest;
    private TextView tvLargestValue;
    private SeekBar sbActive;
    private TextView tvActiveValue;
    private SeekBar sbStrike;
    private TextView tvStrikeValue;
    private SeekBar sbExpiryMin;
    private TextView tvExpiryMinValue;
    private SeekBar sbExpiryMax;
    private TextView tvExpiryMaxValue;
    private TextView tvFavCheckHeader;
    private LinearLayout favCheckBody;
    private EditText etCheck;
    private EditText etFav;
    private TextView tvQtStatus;
    private EditText etQtToken;
    private Switch swQtUse;

    private Button btnFilterAll;
    private Button btnFilterCalls;
    private Button btnFilterPuts;
    private Button btnSortStrike;
    private Button btnSortAsk;
    private Button btnSortVol;
    private Button btnSortOi;
    private int sortKey;
    private int sortDir;

    private Scanner.Result currentResult;
    private int filter = FILTER_ALL;
    /** Accordion: at most one section open; null means all collapsed. */
    private String expandedSymbol;
    private volatile boolean scanning = false;

    // Chart state for the currently open section.
    private String chartRange;
    private final Map<String, Map<String, ChartData>> chartCache =
            new HashMap<String, Map<String, ChartData>>();
    private final Set<String> chartLoading = new HashSet<String>();
    private PriceChartView chartView;
    private TextView chartNameTv;
    private TextView chartSubTv;
    private TextView chartPriceTv;
    private TextView chartChangeTv;
    private TextView chartAfterTv;
    private TextView chartLoadingTv;
    private final List<Button> chartRangeButtons = new ArrayList<Button>();

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);
        chartRange = Prefs.chartRange(this);

        btnScan = findViewById(R.id.btnScan);
        swDaily = findViewById(R.id.swDaily);
        tvStatus = findViewById(R.id.tvStatus);
        resultsContainer = findViewById(R.id.resultsContainer);
        favContainer = findViewById(R.id.favContainer);
        favContainer.setOrientation(LinearLayout.VERTICAL);

        sbPrice = findViewById(R.id.sbPrice);
        tvPriceValue = findViewById(R.id.tvPriceValue);
        sbLargest = findViewById(R.id.sbLargest);
        tvLargestValue = findViewById(R.id.tvLargestValue);
        sbActive = findViewById(R.id.sbActive);
        tvActiveValue = findViewById(R.id.tvActiveValue);
        sbStrike = findViewById(R.id.sbStrike);
        tvStrikeValue = findViewById(R.id.tvStrikeValue);
        sbExpiryMin = findViewById(R.id.sbExpiryMin);
        tvExpiryMinValue = findViewById(R.id.tvExpiryMinValue);
        sbExpiryMax = findViewById(R.id.sbExpiryMax);
        tvExpiryMaxValue = findViewById(R.id.tvExpiryMaxValue);
        tvFavCheckHeader = findViewById(R.id.tvFavCheckHeader);
        favCheckBody = findViewById(R.id.favCheckBody);
        etCheck = findViewById(R.id.etCheck);
        etFav = findViewById(R.id.etFav);
        tvQtStatus = findViewById(R.id.tvQtStatus);
        etQtToken = findViewById(R.id.etQtToken);
        swQtUse = findViewById(R.id.swQtUse);

        btnFilterAll = findViewById(R.id.btnFilterAll);
        btnFilterCalls = findViewById(R.id.btnFilterCalls);
        btnFilterPuts = findViewById(R.id.btnFilterPuts);
        btnSortStrike = findViewById(R.id.btnSortStrike);
        btnSortAsk = findViewById(R.id.btnSortAsk);
        btnSortVol = findViewById(R.id.btnSortVol);
        btnSortOi = findViewById(R.id.btnSortOi);
        sortKey = Prefs.sortKey(this);
        sortDir = Prefs.sortDir(this);

        QuestradeClient.init(this);
        setupSliders();
        setupCollapsible();
        setupQuestrade();
        setupFavourites();
        setupCheckStock();
        setupFilters();
        setupSortButtons();

        swDaily.setChecked(Prefs.dailyEnabled(this));
        swDaily.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(CompoundButton buttonView, boolean isChecked) {
                Prefs.setDailyEnabled(MainActivity.this, isChecked);
                if (isChecked) {
                    ScanScheduler.scheduleDaily(MainActivity.this);
                    Toast.makeText(MainActivity.this,
                            "Daily scan on — 8:00 AM ET", Toast.LENGTH_SHORT).show();
                } else {
                    ScanScheduler.cancelDaily(MainActivity.this);
                    Toast.makeText(MainActivity.this,
                            "Daily scan off", Toast.LENGTH_SHORT).show();
                }
            }
        });

        btnScan.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                runScan();
            }
        });

        // Restore the last scan (all sections collapsed).
        currentResult = Scanner.fromJson(Prefs.lastJson(this));
        if (currentResult != null) {
            tvStatus.setText("Last scan restored.");
            renderResults();
        }

        // Daily scan is on by default — make sure the alarm exists.
        if (Prefs.dailyEnabled(this)) ScanScheduler.scheduleDaily(this);

        // Notification permission (Android 13+).
        if (Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                        != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 1);
        }
    }

    // ---------------- settings ----------------

    private void setupSliders() {
        sbPrice.setProgress(Prefs.maxPriceCents(this) - 1);
        updatePriceLabel();
        sbPrice.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar s, int p, boolean fromUser) {
                if (!fromUser) return;
                Prefs.setMaxPriceCents(MainActivity.this, p + 1);
                updatePriceLabel();
            }
            @Override public void onStartTrackingTouch(SeekBar s) {}
            @Override public void onStopTrackingTouch(SeekBar s) {}
        });

        sbLargest.setProgress(Prefs.topLargestN(this) - 1);
        updateLargestLabel();
        sbLargest.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar s, int p, boolean fromUser) {
                if (!fromUser) return;
                Prefs.setTopLargestN(MainActivity.this, p + 1);
                updateLargestLabel();
            }
            @Override public void onStartTrackingTouch(SeekBar s) {}
            @Override public void onStopTrackingTouch(SeekBar s) {}
        });

        sbActive.setProgress(Prefs.topActiveN(this) - 1);
        updateActiveLabel();
        sbActive.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar s, int p, boolean fromUser) {
                if (!fromUser) return;
                Prefs.setTopActiveN(MainActivity.this, p + 1);
                updateActiveLabel();
            }
            @Override public void onStartTrackingTouch(SeekBar s) {}
            @Override public void onStopTrackingTouch(SeekBar s) {}
        });

        sbStrike.setProgress(Prefs.strikeRangePct(this) - 1);
        updateStrikeLabel();
        sbStrike.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar s, int p, boolean fromUser) {
                if (!fromUser) return;
                Prefs.setStrikeRangePct(MainActivity.this, p + 1);
                updateStrikeLabel();
                renderResults(); // live-filter the open results
            }
            @Override public void onStartTrackingTouch(SeekBar s) {}
            @Override public void onStopTrackingTouch(SeekBar s) {}
        });

        sbExpiryMin.setProgress(Prefs.expiryMinDays(this));
        sbExpiryMax.setProgress(Prefs.expiryMaxDays(this));
        updateExpiryLabels();
        sbExpiryMin.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar s, int p, boolean fromUser) {
                if (!fromUser) return;
                Prefs.setExpiryMinDays(MainActivity.this, p);
                if (p > Prefs.expiryMaxDays(MainActivity.this)) {
                    Prefs.setExpiryMaxDays(MainActivity.this, p);
                    sbExpiryMax.setProgress(p);
                }
                updateExpiryLabels();
                renderResults(); // live-filter the open results
            }
            @Override public void onStartTrackingTouch(SeekBar s) {}
            @Override public void onStopTrackingTouch(SeekBar s) {}
        });
        sbExpiryMax.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar s, int p, boolean fromUser) {
                if (!fromUser) return;
                Prefs.setExpiryMaxDays(MainActivity.this, p);
                if (p < Prefs.expiryMinDays(MainActivity.this)) {
                    Prefs.setExpiryMinDays(MainActivity.this, p);
                    sbExpiryMin.setProgress(p);
                }
                updateExpiryLabels();
                renderResults(); // live-filter the open results
            }
            @Override public void onStartTrackingTouch(SeekBar s) {}
            @Override public void onStopTrackingTouch(SeekBar s) {}
        });
    }

    /** One collapsible section holding favourites + check-a-stock. */
    private void setupCollapsible() {
        tvFavCheckHeader.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                boolean open = favCheckBody.getVisibility() != View.VISIBLE;
                favCheckBody.setVisibility(open ? View.VISIBLE : View.GONE);
                tvFavCheckHeader.setText((open ? "\u25BE " : "\u25B8 ")
                        + "\u2605 Favourites & check a stock");
            }
        });
    }

    private void updatePriceLabel() {
        tvPriceValue.setText("Max option price: "
                + Scanner.priceLabel(Prefs.maxPriceCents(this) / 100.0));
    }

    private void updateLargestLabel() {
        tvLargestValue.setText("Top largest stocks: " + Prefs.topLargestN(this));
    }

    private void updateActiveLabel() {
        tvActiveValue.setText("Top most active stocks: " + Prefs.topActiveN(this));
    }

    private void updateStrikeLabel() {
        int pct = Prefs.strikeRangePct(this);
        tvStrikeValue.setText("Strike range: ±" + pct + "% of price"
                + (pct >= 100 ? " (all)" : ""));
    }

    private void updateExpiryLabels() {
        int min = Prefs.expiryMinDays(this);
        int max = Prefs.expiryMaxDays(this);
        tvExpiryMinValue.setText("Earliest expiry: " + expiryDayLabel(min));
        tvExpiryMaxValue.setText("Latest expiry: " + expiryDayLabel(max) + " — next scan");
    }

    private String expiryDayLabel(int days) {
        if (days == 0) return "today (0 days)";
        if (days == 1) return "tomorrow (1 day)";
        if (days >= 365) return "1 year (365 days)";
        return days + " days out";
    }

    /** Questrade connect section. */
    private void setupQuestrade() {
        refreshQtStatus();
        swQtUse.setChecked(Prefs.questradeUse(this));
        swQtUse.setEnabled(QuestradeClient.isConnected());
        swQtUse.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(CompoundButton buttonView, boolean isChecked) {
                Prefs.setQuestradeUse(MainActivity.this, isChecked);
                refreshQtStatus();
            }
        });
        findViewById(R.id.btnQtConnect).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                final String token = etQtToken.getText().toString().trim();
                if (token.isEmpty()) {
                    Toast.makeText(MainActivity.this,
                            "Paste your Questrade refresh token first.",
                            Toast.LENGTH_SHORT).show();
                    return;
                }
                tvQtStatus.setText("Connecting to Questrade…");
                new Thread(new Runnable() {
                    @Override
                    public void run() {
                        final String err = QuestradeClient.connect(MainActivity.this, token);
                        runOnUiThread(new Runnable() {
                            @Override
                            public void run() {
                                if (err == null) {
                                    etQtToken.setText("");
                                    Toast.makeText(MainActivity.this,
                                            "Connected to Questrade.",
                                            Toast.LENGTH_SHORT).show();
                                } else {
                                    Toast.makeText(MainActivity.this, err,
                                            Toast.LENGTH_LONG).show();
                                }
                                refreshQtStatus();
                            }
                        });
                    }
                }).start();
            }
        });
        findViewById(R.id.btnQtDisconnect).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                new Thread(new Runnable() {
                    @Override
                    public void run() {
                        QuestradeClient.disconnect(MainActivity.this);
                        runOnUiThread(new Runnable() {
                            @Override
                            public void run() {
                                refreshQtStatus();
                                Toast.makeText(MainActivity.this,
                                        "Disconnected from Questrade.",
                                        Toast.LENGTH_SHORT).show();
                            }
                        });
                    }
                }).start();
            }
        });
    }

    private void refreshQtStatus() {
        if (QuestradeClient.isConnected()) {
            swQtUse.setEnabled(true);
            tvQtStatus.setText(Prefs.questradeUse(this)
                    ? "Connected to Questrade — scans use your Questrade data."
                    : "Connected to Questrade — switch on to use its data.");
        } else {
            swQtUse.setEnabled(false);
            tvQtStatus.setText("Not connected — using Nasdaq / Yahoo data.");
        }
    }

    // ---------------- favourites ----------------

    private void setupFavourites() {
        renderFavChips();
        findViewById(R.id.btnFavAdd).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                String t = etFav.getText().toString().trim().toUpperCase(Locale.US);
                if (t.isEmpty()) return;
                Prefs.addFavourite(MainActivity.this, t);
                etFav.setText("");
                renderFavChips();
                Toast.makeText(MainActivity.this, t + " added to favourites",
                        Toast.LENGTH_SHORT).show();
            }
        });
    }

    private void renderFavChips() {
        favContainer.removeAllViews();
        List<String> favs = Prefs.favourites(this);
        if (favs.isEmpty()) {
            TextView none = new TextView(this);
            none.setText("No favourites yet — add one above.");
            none.setTextSize(13);
            favContainer.addView(none);
            return;
        }
        for (final String sym : favs) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            TextView tv = new TextView(this);
            tv.setText("\u2605 " + sym);
            tv.setTextSize(15);
            tv.setPadding(0, 8, 16, 8);
            Button x = new Button(this);
            x.setText("\u2715");
            x.setMinWidth(0);
            x.setMinimumWidth(0);
            x.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    Prefs.removeFavourite(MainActivity.this, sym);
                    renderFavChips();
                }
            });
            row.addView(tv);
            row.addView(x);
            favContainer.addView(row);
        }
    }

    // ---------------- check a specific stock ----------------

    private void setupCheckStock() {
        findViewById(R.id.btnCheck).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                final String sym = etCheck.getText().toString().trim().toUpperCase(Locale.US);
                if (sym.isEmpty() || scanning) return;
                scanning = true;
                tvStatus.setText("Checking " + sym + "…");
                final double maxPrice = Prefs.maxPriceCents(MainActivity.this) / 100.0;
                final int minExp = Prefs.expiryMinDays(MainActivity.this);
                final int maxExp = Prefs.expiryMaxDays(MainActivity.this);
                new Thread(new Runnable() {
                    @Override
                    public void run() {
                        final Scanner.StockResult sr =
                                Scanner.scanOne(sym, maxPrice, minExp, maxExp, null,
                                        MainActivity.this);
                        runOnUiThread(new Runnable() {
                            @Override
                            public void run() {
                                scanning = false;
                                mergeSingleResult(sr);
                                tvStatus.setText("Checked " + sym + " — "
                                        + sr.options.size() + " option"
                                        + (sr.options.size() == 1 ? "" : "s") + " found.");
                                etFav.setText(sym); // one tap to favourite it
                                renderResults();
                            }
                        });
                    }
                }).start();
            }
        });
    }

    /** Adds/replaces one stock's section in the current results and opens it. */
    private void mergeSingleResult(Scanner.StockResult sr) {
        if (currentResult == null) {
            currentResult = new Scanner.Result();
            currentResult.timeMillis = System.currentTimeMillis();
            currentResult.maxPrice = Prefs.maxPriceCents(this) / 100.0;
        }
        sr.favourite = Prefs.favourites(this).contains(sr.symbol);
        boolean replaced = false;
        for (int i = 0; i < currentResult.stocks.size(); i++) {
            if (currentResult.stocks.get(i).symbol.equals(sr.symbol)) {
                currentResult.stocks.set(i, sr);
                replaced = true;
                break;
            }
        }
        if (!replaced) currentResult.stocks.add(sr);
        expandedSymbol = sr.symbol;
    }

    // ---------------- filter ----------------

    private void setupFilters() {
        btnFilterAll.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { setFilter(FILTER_ALL); }
        });
        btnFilterCalls.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { setFilter(FILTER_CALLS); }
        });
        btnFilterPuts.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { setFilter(FILTER_PUTS); }
        });
        updateFilterButtons();
    }

    private void setFilter(int f) {
        filter = f;
        updateFilterButtons();
        renderResults();
    }

    private void updateFilterButtons() {
        btnFilterAll.setTypeface(null, filter == FILTER_ALL ? Typeface.BOLD : Typeface.NORMAL);
        btnFilterCalls.setTypeface(null, filter == FILTER_CALLS ? Typeface.BOLD : Typeface.NORMAL);
        btnFilterPuts.setTypeface(null, filter == FILTER_PUTS ? Typeface.BOLD : Typeface.NORMAL);
    }

    // ---------------- sort ----------------

    private void setupSortButtons() {
        btnSortStrike.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { setSort(Scanner.SORT_STRIKE, 1); }
        });
        btnSortAsk.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { setSort(Scanner.SORT_ASK, 1); }
        });
        btnSortVol.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { setSort(Scanner.SORT_VOLUME, -1); }
        });
        btnSortOi.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { setSort(Scanner.SORT_OI, -1); }
        });
        updateSortButtons();
    }

    /** Tap a sort button: same key flips direction, new key uses its default. */
    private void setSort(int key, int defaultDir) {
        if (key == sortKey) {
            sortDir = -sortDir;
        } else {
            sortKey = key;
            sortDir = defaultDir;
        }
        Prefs.setSortKey(this, sortKey);
        Prefs.setSortDir(this, sortDir);
        updateSortButtons();
        renderResults();
    }

    private void updateSortButtons() {
        setSortButton(btnSortStrike, Scanner.SORT_STRIKE, "Strike");
        setSortButton(btnSortAsk, Scanner.SORT_ASK, "Ask");
        setSortButton(btnSortVol, Scanner.SORT_VOLUME, "Vol");
        setSortButton(btnSortOi, Scanner.SORT_OI, "OI");
    }

    private void setSortButton(Button b, int key, String label) {
        if (key == sortKey) {
            b.setText(label + (sortDir > 0 ? " \u25B2" : " \u25BC"));
            b.setTypeface(null, Typeface.BOLD);
        } else {
            b.setText(label);
            b.setTypeface(null, Typeface.NORMAL);
        }
    }

    // ---------------- full scan ----------------

    private void runScan() {
        if (scanning) return;
        scanning = true;
        btnScan.setEnabled(false);
        tvStatus.setText("Scanning…");
        final Scanner.Params p = ScanReceiver.paramsFromPrefs(this);
        new Thread(new Runnable() {
            @Override
            public void run() {
                final Scanner.Result res = Scanner.scan(new Scanner.Progress() {
                    @Override
                    public void onStatus(final String text) {
                        runOnUiThread(new Runnable() {
                            @Override
                            public void run() {
                                tvStatus.setText(text);
                            }
                        });
                    }
                }, p, MainActivity.this);
                final String text = Scanner.format(res);
                Prefs.saveResult(MainActivity.this, text, Scanner.toJson(res), res.timeMillis);
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        scanning = false;
                        btnScan.setEnabled(true);
                        currentResult = res;
                        expandedSymbol = null; // all collapsed after a fresh scan
                        if (res.error != null) {
                            tvStatus.setText("Scan failed.");
                        } else {
                            tvStatus.setText("Done — " + res.suggestionCount()
                                    + " cheap option"
                                    + (res.suggestionCount() == 1 ? "" : "s") + " found"
                                    + " (via " + res.dataSource + ").");
                        }
                        renderResults();
                    }
                });
            }
        }).start();
    }

    // ---------------- results rendering ----------------

    /** Options visible under the Calls/Puts filter, the strike-range slider
     * and the expiry-range sliders. */
    private List<Suggestion> visibleOptions(Scanner.StockResult sr) {
        List<Suggestion> out = new ArrayList<Suggestion>();
        int pct = Prefs.strikeRangePct(this);
        int minExp = Prefs.expiryMinDays(this);
        int maxExp = Prefs.expiryMaxDays(this);
        for (Suggestion s : sr.options) {
            if (filter == FILTER_CALLS && !"CALL".equals(s.type)) continue;
            if (filter == FILTER_PUTS && !"PUT".equals(s.type)) continue;
            if (s.daysToExpiry < minExp || s.daysToExpiry > maxExp) continue;
            if (sr.underlyingPrice > 0 && pct < 100) {
                double diff = Math.abs(s.strike - sr.underlyingPrice)
                        / sr.underlyingPrice * 100;
                if (diff > pct) continue;
            }
            out.add(s);
        }
        Scanner.sortOptions(out, sortKey, sortDir);
        return out;
    }

    private void renderResults() {
        resultsContainer.removeAllViews();
        chartView = null;
        chartRangeButtons.clear();
        if (currentResult == null) return;
        if (currentResult.error != null) {
            TextView err = new TextView(this);
            err.setText(currentResult.error);
            err.setTextSize(14);
            resultsContainer.addView(err);
            return;
        }
        List<Scanner.StockResult> withOptions = new ArrayList<Scanner.StockResult>();
        List<String> notes = new ArrayList<String>();
        int strikePct = Prefs.strikeRangePct(this);
        int minExp = Prefs.expiryMinDays(this);
        int maxExp = Prefs.expiryMaxDays(this);
        for (Scanner.StockResult sr : currentResult.stocks) {
            List<Suggestion> visible = visibleOptions(sr);
            if (visible.isEmpty()) {
                if (!sr.options.isEmpty()) {
                    int expHidden = 0;
                    int strikeHidden = 0;
                    for (Suggestion s : sr.options) {
                        if (s.daysToExpiry < minExp || s.daysToExpiry > maxExp) expHidden++;
                        else if (sr.underlyingPrice > 0 && strikePct < 100
                                && Math.abs(s.strike - sr.underlyingPrice)
                                        / sr.underlyingPrice * 100 > strikePct) {
                            strikeHidden++;
                        }
                    }
                    if (expHidden > 0 && strikeHidden == 0) {
                        notes.add(sr.symbol + ": " + expHidden + " option"
                                + (expHidden == 1 ? "" : "s")
                                + " expire outside the chosen window");
                    } else if (strikeHidden > 0 && expHidden == 0) {
                        notes.add(sr.symbol + ": " + sr.options.size()
                                + " option" + (sr.options.size() == 1 ? "" : "s")
                                + " outside the ±" + strikePct + "% strike range");
                    } else {
                        notes.add(sr.symbol + ": " + sr.options.size()
                                + " option" + (sr.options.size() == 1 ? "" : "s")
                                + " hidden by the current filters");
                    }
                } else if (sr.note != null) {
                    notes.add(sr.note);
                }
            } else {
                withOptions.add(sr);
            }
        }
        if (withOptions.isEmpty() && notes.isEmpty()) {
            TextView none = new TextView(this);
            none.setText("No options expiring in the chosen window at "
                    + Scanner.priceLabel(currentResult.maxPrice) + " or less.");
            none.setTextSize(14);
            resultsContainer.addView(none);
        }
        for (Scanner.StockResult sr : withOptions) {
            addStockSection(sr, visibleOptions(sr));
        }
        if (!notes.isEmpty()) {
            addNotesSection(notes);
        }
    }

    private void addStockSection(final Scanner.StockResult sr, List<Suggestion> opts) {
        final String key = sr.symbol;
        final boolean open = key.equals(expandedSymbol);

        LinearLayout section = new LinearLayout(this);
        section.setOrientation(LinearLayout.VERTICAL);
        section.setPadding(0, 6, 0, 6);

        final TextView header = new TextView(this);
        header.setTextSize(16);
        header.setTypeface(null, Typeface.BOLD);
        header.setText(headerText(sr, opts.size(), open));
        header.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                // Accordion: tapping closes the open one and opens this one.
                expandedSymbol = open ? null : key;
                renderResults();
            }
        });
        section.addView(header);

        if (open) {
            LinearLayout body = new LinearLayout(this);
            body.setOrientation(LinearLayout.VERTICAL);
            addChartBlock(body, sr);
            body.addView(buildOptionsTable(opts));
            section.addView(body);
        }
        resultsContainer.addView(section);
    }

    /** Compact table: T | Strike | Exp | Bid | Ask | Last | Vol | OI. */
    private HorizontalScrollView buildOptionsTable(List<Suggestion> opts) {
        TableLayout table = new TableLayout(this);
        table.setPadding(0, 8, 0, 4);
        addTableRow(table, new String[]{"T", "Strike", "Exp", "Bid", "Ask", "Last", "Vol", "OI"},
                true, null);
        for (Suggestion s : opts) {
            addTableRow(table, new String[]{
                    "CALL".equals(s.type) ? "C" : "P",
                    s.money(s.strike),
                    s.expiryShort(),
                    moneyShort(s.bid),
                    moneyShort(s.ask),
                    moneyShort(s.last),
                    s.volume,
                    s.openInterest
            }, false, s.type);
        }
        HorizontalScrollView scroll = new HorizontalScrollView(this);
        scroll.addView(table);
        return scroll;
    }

    private void addTableRow(TableLayout table, String[] cells, boolean header, String type) {
        TableRow row = new TableRow(this);
        for (int i = 0; i < cells.length; i++) {
            TextView tv = new TextView(this);
            tv.setTypeface(Typeface.MONOSPACE);
            tv.setTextSize(12);
            tv.setPadding(6, 2, 6, 2);
            tv.setText(cells[i]);
            if (header) {
                tv.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
            } else if (i == 0) {
                tv.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
                tv.setTextColor("CALL".equals(type) ? 0xFF2E7D32 : 0xFFC62828);
            }
            row.addView(tv);
        }
        table.addView(row);
    }

    /** "$0.04" for money, "--" when null. */
    private String moneyShort(Double v) {
        if (v == null) return "--";
        return String.format(Locale.US, "$%.2f", v);
    }

    private String headerText(Scanner.StockResult sr, int count, boolean open) {
        StringBuilder sb = new StringBuilder();
        sb.append(open ? "\u25BE " : "\u25B8 ");  // ▾ / ▸
        if (sr.favourite) sb.append("\u2605 ");   // ★
        sb.append(sr.symbol);
        if (sr.underlyingPrice > 0) {
            sb.append(" $").append(String.format(Locale.US, "%.2f", sr.underlyingPrice));
        }
        sb.append(" ").append(Scanner.arrow(sr.directionPct)).append(" ")
                .append(String.format(Locale.US, "%+.2f%%", sr.directionPct))
                .append(" (").append(sr.directionLabel).append(")");
        sb.append(" · ").append(count);
        return sb.toString();
    }

    private void addNotesSection(List<String> notes) {
        final String key = "notes";
        final boolean open = key.equals(expandedSymbol);
        LinearLayout section = new LinearLayout(this);
        section.setOrientation(LinearLayout.VERTICAL);
        section.setPadding(0, 6, 0, 6);
        final TextView header = new TextView(this);
        header.setTextSize(15);
        header.setTypeface(null, Typeface.BOLD);
        header.setText((open ? "\u25BE " : "\u25B8 ")
                + "No options at this price (" + notes.size() + ")");
        header.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                expandedSymbol = open ? null : key;
                renderResults();
            }
        });
        section.addView(header);
        if (open) {
            LinearLayout body = new LinearLayout(this);
            body.setOrientation(LinearLayout.VERTICAL);
            for (String n : notes) {
                TextView row = new TextView(this);
                row.setTextSize(13);
                row.setText("· " + n);
                body.addView(row);
            }
            section.addView(body);
        }
        resultsContainer.addView(section);
    }

    // ---------------- price chart ----------------

    /** Chart header + chart + range buttons, inside the open section. */
    private void addChartBlock(LinearLayout body, final Scanner.StockResult sr) {
        chartNameTv = new TextView(this);
        chartNameTv.setTextSize(17);
        chartNameTv.setTypeface(null, Typeface.BOLD);
        chartSubTv = new TextView(this);
        chartSubTv.setTextSize(13);
        chartSubTv.setTextColor(GREY);
        chartPriceTv = new TextView(this);
        chartPriceTv.setTextSize(28);
        chartPriceTv.setTypeface(null, Typeface.BOLD);
        chartChangeTv = new TextView(this);
        chartChangeTv.setTextSize(14);
        chartAfterTv = new TextView(this);
        chartAfterTv.setTextSize(13);
        chartAfterTv.setTextColor(GREY);
        chartLoadingTv = new TextView(this);
        chartLoadingTv.setTextSize(13);
        chartLoadingTv.setTextColor(GREY);

        chartView = new PriceChartView(this);
        int h = (int) (220 * getResources().getDisplayMetrics().density);
        chartView.setLayoutParams(new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, h));

        LinearLayout rangeRow = new LinearLayout(this);
        rangeRow.setOrientation(LinearLayout.HORIZONTAL);
        for (final String r : CHART_RANGES) {
            Button b = new Button(this);
            b.setText(r);
            b.setMinWidth(0);
            b.setMinimumWidth(0);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    0, LinearLayout.LayoutParams.WRAP_CONTENT, 1);
            b.setLayoutParams(lp);
            b.setTypeface(null, r.equals(chartRange) ? Typeface.BOLD : Typeface.NORMAL);
            b.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    if (r.equals(chartRange)) return;
                    chartRange = r;
                    Prefs.setChartRange(MainActivity.this, r);
                    for (Button rb : chartRangeButtons) {
                        rb.setTypeface(null, rb.getText().toString().equals(chartRange)
                                ? Typeface.BOLD : Typeface.NORMAL);
                    }
                    ensureChartLoaded(sr);
                }
            });
            chartRangeButtons.add(b);
            rangeRow.addView(b);
        }

        body.addView(chartNameTv);
        body.addView(chartSubTv);
        body.addView(chartPriceTv);
        body.addView(chartChangeTv);
        body.addView(chartAfterTv);
        body.addView(chartView);
        body.addView(rangeRow);
        TextView chartHint = new TextView(this);
        chartHint.setTextSize(12);
        chartHint.setTextColor(GREY);
        chartHint.setText("Drag across the chart to see price & time.");
        body.addView(chartHint);
        body.addView(chartLoadingTv);

        ensureChartLoaded(sr);
    }

    private void ensureChartLoaded(final Scanner.StockResult sr) {
        Map<String, ChartData> byRange = chartCache.get(sr.symbol);
        ChartData cached = byRange == null ? null : byRange.get(chartRange);
        if (cached != null) {
            fillChartWidgets(cached, sr);
            return;
        }
        chartLoadingTv.setText("Loading chart…");
        chartLoadingTv.setVisibility(View.VISIBLE);
        chartView.setData(null);
        final String symbol = sr.symbol;
        final String range = chartRange;
        String key = symbol + "|" + range;
        if (chartLoading.contains(key)) return;
        chartLoading.add(key);
        new Thread(new Runnable() {
            @Override
            public void run() {
                final ChartData d = YahooClient.getChart(symbol, range);
                chartLoading.remove(symbol + "|" + range);
                if (d != null) {
                    Map<String, ChartData> byRange = chartCache.get(symbol);
                    if (byRange == null) {
                        byRange = new HashMap<String, ChartData>();
                        chartCache.put(symbol, byRange);
                    }
                    byRange.put(range, d);
                }
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        if (!symbol.equals(expandedSymbol)) return;
                        if (chartView == null || chartLoadingTv == null) return;
                        if (d == null) {
                            chartLoadingTv.setText("Chart unavailable right now.");
                        } else {
                            fillChartWidgets(d, sr);
                        }
                    }
                });
            }
        }).start();
    }

    private void fillChartWidgets(ChartData d, Scanner.StockResult sr) {
        if (chartView == null) return;
        chartLoadingTv.setVisibility(View.GONE);
        String name = sr.name != null ? sr.name : d.symbol;
        chartNameTv.setText(name);
        String exch = d.exchange == null ? "" : d.exchange;
        if ("NasdaqGS".equals(exch) || "NMS".equals(exch)) exch = "NASDAQ";
        chartSubTv.setText(d.symbol + (exch.isEmpty() ? "" : " · " + exch) + " · USD");
        double price = d.price > 0 ? d.price : sr.underlyingPrice;
        chartPriceTv.setText("$" + String.format(Locale.US, "%,.2f", price));
        boolean up = d.change >= 0;
        int color = up ? GREEN : RED;
        String arrow = up ? "\u2191 " : "\u2193 ";
        chartChangeTv.setTextColor(color);
        chartChangeTv.setText(arrow
                + String.format(Locale.US, "$%.2f (%+.2f%%)", d.change, d.changePct)
                + " · Vol: " + formatVolume(d.volume));
        Double ext = d.postMarketPrice != null ? d.postMarketPrice : d.preMarketPrice;
        if (ext != null && price > 0) {
            double pct = (ext - price) / price * 100;
            String label = d.postMarketPrice != null ? "After hours " : "Pre-market ";
            chartAfterTv.setText(label + "$"
                    + String.format(Locale.US, "%.2f (%+.2f%%)", ext, pct));
            chartAfterTv.setVisibility(View.VISIBLE);
        } else {
            chartAfterTv.setVisibility(View.GONE);
        }
        chartView.setData(d);
    }

    private String formatVolume(long v) {
        if (v >= 1_000_000_000L) return String.format(Locale.US, "%.1fB", v / 1e9);
        if (v >= 1_000_000L) return String.format(Locale.US, "%.1fM", v / 1e6);
        if (v >= 1_000L) return String.format(Locale.US, "%.1fK", v / 1e3);
        return String.valueOf(v);
    }

    private String money(Double v) {
        if (v == null) return "--";
        return String.format(Locale.US, "$%.2f", v);
    }
}
