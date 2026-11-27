# 0DTE Scanner

Android app that scans, every day at **8:00 AM ET (pre-market)** — and on demand —
the **top 10 largest US stocks** (by market cap) and the **top 10 most active
stocks** (by volume), checks their option chains for **0DTE options expiring
today worth $0.05 or less** (ask price, falling back to last price), checks the
pre-market direction (pre-market price vs previous close, or the day's change
once the market is open), and suggests the matching options, closest to the
money first.

## Data sources (free, no API key, no account)

- **Largest + most active lists**: Nasdaq public screener API
  (`api.nasdaq.com/api/screener/stocks`) for market cap / volume; Yahoo
  Finance predefined most-actives screener as the first choice for the active
  list, Nasdaq volume as fallback.
- **Option chains**: Nasdaq public option-chain API
  (`api.nasdaq.com/api/quote/{SYM}/option-chain`). Verified live Nov 25, 2026:
  AAPL had 31 options expiring that day at $0.05 or less.
- **Pre-market direction**: Yahoo Finance chart API
  (`query1.finance.yahoo.com/v8/finance/chart/{SYM}`), Nasdaq quote info as
  fallback.

Yahoo's quote/options endpoints need a cookie+crumb handshake that datacenter
IPs are blocked from, which is why option chains come from Nasdaq. On a phone
both sources normally work; the app prefers Yahoo for direction and Nasdaq
for chains, and reports per-symbol failures instead of failing the whole scan.

## Behaviour

- Daily alarm at 8:00 AM America/New_York (exact alarm, re-scheduled after
  each run and after reboot). Toggle in the app; on by default.
- On a daily scan the app posts a notification with the count and the top
  picks; tapping it opens the results.
- Manual "Scan now" button; last scan is saved (as JSON) and restored on launch.
- On weekends/holidays there is no expiry, so the scan reports "no 0DTE
  options today".

## v1.1 (Nov 25, 2026)

- **Max-price slider**: $0.01–$2.00 (default $0.05) — the scan keeps only
  options at or under the chosen price.
- **Results UI**: per-stock sections that expand/collapse (tap the header),
  All / Calls / Puts filter buttons, Expand all / Collapse all, and a
  collapsible "No options at this price" section for the rest.
- **Top-N sliders**: how many largest and how many most-active stocks to
  scan (1–20 each, default 10).
- **Check a specific stock**: type a ticker, tap Check — scans just that
  stock and adds its section to the results (the ticker is prefilled in the
  favourites box so one tap adds it).
- **My favourite stocks**: add/remove tickers; favourites are included in
  every full and daily scan and marked ★ in the results.

## v1.2 (Nov 25, 2026)

- **Accordion results**: the Expand all / Collapse all buttons are gone.
  Every section starts collapsed and only one can be open at a time — tap a
  ticker to open it fully, tap another to switch, tap the open one to close it.
- **Price chart in the open section**: like the reference screenshot — big
  price, change ($ and %) with volume, after-hours/pre-market line when one
  exists, and a line chart with volume bars underneath. Range buttons
  **1D / 5D / 30D / 6M / 1Y** (Yahoo chart API; line is green when the
  period is up, red when down). Chart data is cached per ticker+range.
- **Strike-range slider**: ±1%–±100% of the ticker price (default 100% =
  show all). Only options whose strike falls inside the band are shown; the
  rest are counted in the "No options at this price" section.

## v1.3 (Nov 27, 2026)

- **Favourites & check-a-stock are one collapsible section** — tap
  "★ Favourites & check a stock" to open it, tap again to close it. Starts
  collapsed.
- **Expiry slider**: 0 days (today only / 0DTE) to 365 days (a year out).
  The scan only fetches options expiring inside the window, and each option
  carries its expiry (table shows "Today" or e.g. "Nov 30"). Note: Nasdaq's
  free chain endpoint only returns the nearest expiries, so in practice the
  slider reaches the next expiry a few days out rather than a full year.
- **Results are now a compact table**: T (C/P) | Strike | Exp | Bid | Ask |
  Last | Vol | OI, inside a horizontally scrolling table. Sort buttons:
  Strike, Ask, Vol, OI — tap to sort, tap again to reverse.
- **Chart drag**: drag across the price chart and a crosshair follows your
  finger with a tooltip showing that point's price and time (time of day on
  1D/5D, date on longer ranges).

## v1.4 (Nov 27, 2026)

- **Questrade (optional data source)**: the app can now connect to your
  Questrade account. Paste a refresh token from Questrade's App Hub (API
  Centre → Register a personal app → Generate new token) into the
  "Questrade (optional)" section and tap Connect. The token is stored only
  in the app's private storage, is sent only to Questrade, and is exchanged
  for a 30-minute access token (the refresh token rotates and is saved each
  time). When connected and switched on, scans use Questrade's option
  chains and quotes (real account-level data, every expiry Questrade lists)
  instead of the free Nasdaq chain; any Questrade failure for a symbol
  falls back to Nasdaq automatically. The daily scan uses it too.
- **Expiry is now a range**: two sliders, "Earliest expiry" and "Latest
  expiry" (0 days = today, up to 365). The scan only fetches options
  expiring between the two points; the sliders clamp so earliest never
  passes latest.

## GitHub

Source + issues: https://github.com/babakghl/zdte-scanner

## Risks (also shown in the app)

0DTE options at $0.05 or less are far out-of-the-money lottery tickets. Most
expire worthless the same day. Data is delayed ~15 minutes and comes from free
public sources — it can be wrong or briefly unavailable. This is not
financial advice, and the app places no trades.

## Build (same no-Gradle flow as the clock app)

Pure Java, minSdk 26, targetSdk 34. `./build.sh` → `dist/ZDTEScanner.apk`,
signed with the project's own debug keystore (same cert across versions, so
updates install over v1.0).
