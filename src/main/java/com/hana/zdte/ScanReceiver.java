package com.hana.zdte;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** Runs the daily scan in the background, then notifies and re-schedules. */
public class ScanReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(final Context context, Intent intent) {
        if (intent == null || !ScanScheduler.ACTION_DAILY.equals(intent.getAction())) return;
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    Scanner.Params p = paramsFromPrefs(context);
                    Scanner.Result res = Scanner.scan(null, p, context);
                    String text = Scanner.format(res);
                    Prefs.saveResult(context, text, Scanner.toJson(res), res.timeMillis);
                    NotificationHelper.notifyResult(context, res, text);
                } catch (Exception e) {
                    // Never crash the receiver; the next day's alarm still fires.
                } finally {
                    if (Prefs.dailyEnabled(context)) ScanScheduler.scheduleDaily(context);
                }
            }
        }).start();
    }

    /** Shared by the receiver and MainActivity: current slider/favourite settings. */
    public static Scanner.Params paramsFromPrefs(Context c) {
        Scanner.Params p = new Scanner.Params();
        p.maxPrice = Prefs.maxPriceCents(c) / 100.0;
        p.topLargestN = Prefs.topLargestN(c);
        p.topActiveN = Prefs.topActiveN(c);
        p.favourites = Prefs.favourites(c);
        p.minExpiryDays = Prefs.expiryMinDays(c);
        p.maxExpiryDays = Prefs.expiryMaxDays(c);
        p.useQuestrade = Prefs.questradeUse(c);
        return p;
    }
}
