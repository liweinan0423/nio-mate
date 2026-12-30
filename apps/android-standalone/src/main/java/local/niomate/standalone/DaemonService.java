package local.niomate.standalone;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

/**
 * Keeps the in-process daemon alive for polling and turns its notices.json
 * queue into Android notifications.
 */
public final class DaemonService extends Service {
    private static final String CHANNEL_SERVICE = "daemon";
    private static final String CHANNEL_ALERTS = "alerts";
    private static final int NOTIFICATION_ID = 1;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable pollNotices = new Runnable() {
        @Override public void run() {
            showNewNotices();
            handler.postDelayed(this, 30_000);
        }
    };

    static void start(Context context) {
        Intent intent = new Intent(context, DaemonService.class);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context.startForegroundService(intent);
        } else {
            context.startService(intent);
        }
    }

    @Override
    public void onCreate() {
        super.onCreate();
        NotificationManager manager = getSystemService(NotificationManager.class);
        manager.createNotificationChannel(new NotificationChannel(
                CHANNEL_SERVICE, "记录服务", NotificationManager.IMPORTANCE_LOW));
        manager.createNotificationChannel(new NotificationChannel(
                CHANNEL_ALERTS, "车辆提醒", NotificationManager.IMPORTANCE_DEFAULT));
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        Daemon.start(this);
        PendingIntent open = PendingIntent.getActivity(this, 0,
                new Intent(this, MainActivity.class),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Notification notification = new Notification.Builder(this, CHANNEL_SERVICE)
                .setSmallIcon(R.drawable.logo)
                .setContentTitle("蔚来车辆看板")
                .setContentText("正在记录行程与电量")
                .setContentIntent(open)
                .setOngoing(true)
                .build();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(NOTIFICATION_ID, notification,
                    android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC);
        } else {
            startForeground(NOTIFICATION_ID, notification);
        }
        handler.removeCallbacks(pollNotices);
        handler.post(pollNotices);
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        handler.removeCallbacks(pollNotices);
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    private void showNewNotices() {
        try {
            File file = new File(getFilesDir(), "notices.json");
            if (!file.isFile()) return;
            String text = new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
            JSONArray items = new JSONArray(text);
            SharedPreferences prefs = getSharedPreferences("daemon", MODE_PRIVATE);
            long lastId = prefs.getLong("lastNoticeId", 0);
            long maxId = lastId;
            NotificationManager manager = getSystemService(NotificationManager.class);
            for (int i = 0; i < items.length(); i++) {
                JSONObject item = items.getJSONObject(i);
                long id = item.optLong("id", 0);
                if (id <= lastId) continue;
                maxId = Math.max(maxId, id);
                PendingIntent open = PendingIntent.getActivity(this, (int) id,
                        new Intent(this, MainActivity.class),
                        PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
                Notification notification = new Notification.Builder(this, CHANNEL_ALERTS)
                        .setSmallIcon(R.drawable.logo)
                        .setContentTitle(item.optString("title", "蔚来车辆看板"))
                        .setContentText(item.optString("body", ""))
                        .setStyle(new Notification.BigTextStyle()
                                .bigText(item.optString("body", "")))
                        .setContentIntent(open)
                        .setAutoCancel(true)
                        .build();
                manager.notify(1000 + (int) id, notification);
            }
            if (maxId != lastId) prefs.edit().putLong("lastNoticeId", maxId).apply();
        } catch (Exception ignored) {
            // Queue is rewritten atomically by the daemon; retry next poll.
        }
    }
}
