package com.hana.zdte;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.os.Build;

/** Daily-scan result notification. Tapping it opens the app. */
public class NotificationHelper {

    private static final String CHANNEL_ID = "zdte_daily";
    private static final int NOTIF_ID = 2001;

    public static void notifyResult(Context c, Scanner.Result res, String text) {
        NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm == null) return;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel ch = new NotificationChannel(CHANNEL_ID,
                    "Daily 0DTE scan", NotificationManager.IMPORTANCE_DEFAULT);
            ch.setDescription("Morning scan for cheap 0DTE options");
            nm.createNotificationChannel(ch);
        }
        Intent i = new Intent(c, MainActivity.class);
        PendingIntent pi = PendingIntent.getActivity(c, 0, i,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        String title;
        int count = res.suggestionCount();
        if (res.error != null) {
            title = "0DTE scan failed";
        } else if (count == 0) {
            title = "No cheap 0DTE options today";
        } else {
            title = count + " cheap 0DTE option"
                    + (count == 1 ? "" : "s") + " found";
        }
        Notification.Builder b = new Notification.Builder(c, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.ic_dialog_info)
                .setContentTitle(title)
                .setContentText(summaryLine(res))
                .setStyle(new Notification.BigTextStyle().bigText(text))
                .setContentIntent(pi)
                .setAutoCancel(true);
        nm.notify(NOTIF_ID, b.build());
    }

    private static String summaryLine(Scanner.Result res) {
        if (res.error != null) return res.error;
        java.util.List<Suggestion> all = res.allSuggestions();
        if (all.isEmpty()) return "Nothing expiring today at " + Scanner.priceLabel(res.maxPrice) + " or less.";
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < Math.min(3, all.size()); i++) {
            Suggestion s = all.get(i);
            if (i > 0) sb.append(", ");
            sb.append(s.symbol).append(" ").append(s.type).append(" ").append(s.money(s.strike));
        }
        return sb.toString();
    }
}
