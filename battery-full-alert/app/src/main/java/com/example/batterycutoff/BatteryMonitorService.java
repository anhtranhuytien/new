package com.example.batterycutoff;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.ServiceInfo;
import android.media.AudioAttributes;
import android.media.RingtoneManager;
import android.net.Uri;
import android.os.BatteryManager;
import android.os.Build;
import android.os.IBinder;
import android.util.Log;

import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class BatteryMonitorService extends Service {

    private static final String TAG = "BatteryMonitor";
    private static final String CHANNEL_MONITOR = "battery_monitor";
    private static final String CHANNEL_ALERT = "battery_alert";
    private static final int NOTIF_MONITOR = 1;
    private static final int NOTIF_ALERT = 2;
    /** Khi tắt nguồn ở ngưỡng X, bật lại khi pin xuống X - RESUME_DROP. */
    private static final int RESUME_DROP = 3;

    private final ExecutorService net = Executors.newSingleThreadExecutor();
    private SharedPreferences prefs;
    private boolean alerted = false;
    private int lastPct = -1;

    private final BroadcastReceiver batteryReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            handleBattery(intent);
        }
    };

    @Override
    public void onCreate() {
        super.onCreate();
        prefs = getSharedPreferences(MainActivity.PREFS, MODE_PRIVATE);
        createChannels();

        Notification n = buildMonitorNotification(0, 100);
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(NOTIF_MONITOR, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
        } else {
            startForeground(NOTIF_MONITOR, n);
        }

        registerReceiver(batteryReceiver, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        unregisterReceiver(batteryReceiver);
        net.shutdown();
        prefs.edit().putBoolean(MainActivity.KEY_RUNNING, false).apply();
        stopForeground(STOP_FOREGROUND_REMOVE);
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    private void handleBattery(Intent intent) {
        int level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
        int scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, -1);
        int status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1);
        if (level < 0 || scale <= 0) {
            return;
        }
        int pct = level * 100 / scale;
        boolean charging = status == BatteryManager.BATTERY_STATUS_CHARGING
                || status == BatteryManager.BATTERY_STATUS_FULL;

        int threshold = prefs.getInt(MainActivity.KEY_THRESHOLD, 100);
        boolean cutOff = prefs.getBoolean(MainActivity.KEY_CUT_OFF, false);

        if (pct != lastPct) {
            lastPct = pct;
            getSystemService(NotificationManager.class)
                    .notify(NOTIF_MONITOR, buildMonitorNotification(pct, threshold));
        }

        // Đã tắt ổ cắm: bật lại khi pin xuống đủ thấp.
        if (cutOff) {
            if (pct <= threshold - RESUME_DROP) {
                String url = prefs.getString(MainActivity.KEY_URL_ON, "");
                if (!url.isEmpty()) {
                    sendCommand(url);
                }
                prefs.edit().putBoolean(MainActivity.KEY_CUT_OFF, false).apply();
            }
            return;
        }

        if (!charging) {
            alerted = false;
            return;
        }

        if (pct >= threshold) {
            if (!alerted) {
                alerted = true;
                showFullAlert(pct);
            }
            String url = prefs.getString(MainActivity.KEY_URL_OFF, "");
            if (!url.isEmpty()) {
                sendCommand(url);
                prefs.edit().putBoolean(MainActivity.KEY_CUT_OFF, true).apply();
            }
        } else {
            alerted = false;
        }
    }

    /** Gọi URL của ổ cắm thông minh trên luồng nền. */
    private void sendCommand(String urlStr) {
        net.submit(() -> {
            HttpURLConnection conn = null;
            try {
                conn = (HttpURLConnection) new URL(urlStr).openConnection();
                conn.setConnectTimeout(5000);
                conn.setReadTimeout(5000);
                conn.setRequestMethod("GET");
                int code = conn.getResponseCode();
                Log.i(TAG, "Smart plug " + urlStr + " -> HTTP " + code);
                InputStream in = code < 400 ? conn.getInputStream() : conn.getErrorStream();
                if (in != null) {
                    in.close();
                }
            } catch (Exception e) {
                Log.w(TAG, "Smart plug command failed: " + e);
            } finally {
                if (conn != null) {
                    conn.disconnect();
                }
            }
        });
    }

    private void createChannels() {
        NotificationManager nm = getSystemService(NotificationManager.class);

        NotificationChannel monitor = new NotificationChannel(
                CHANNEL_MONITOR,
                getString(R.string.fg_channel_name),
                NotificationManager.IMPORTANCE_LOW);
        nm.createNotificationChannel(monitor);

        NotificationChannel alert = new NotificationChannel(
                CHANNEL_ALERT,
                getString(R.string.alert_channel_name),
                NotificationManager.IMPORTANCE_HIGH);
        alert.enableVibration(true);
        alert.setVibrationPattern(new long[]{0, 800, 400, 800, 400, 800});
        Uri sound = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM);
        alert.setSound(sound, new AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ALARM)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build());
        nm.createNotificationChannel(alert);
    }

    private Notification buildMonitorNotification(int pct, int threshold) {
        PendingIntent open = PendingIntent.getActivity(this, 0,
                new Intent(this, MainActivity.class),
                PendingIntent.FLAG_IMMUTABLE);

        return new Notification.Builder(this, CHANNEL_MONITOR)
                .setSmallIcon(android.R.drawable.ic_lock_idle_charging)
                .setContentTitle(getString(R.string.fg_title))
                .setContentText(getString(R.string.fg_text, pct, threshold))
                .setContentIntent(open)
                .setOngoing(true)
                .build();
    }

    private void showFullAlert(int pct) {
        PendingIntent open = PendingIntent.getActivity(this, 1,
                new Intent(this, MainActivity.class),
                PendingIntent.FLAG_IMMUTABLE);

        Notification n = new Notification.Builder(this, CHANNEL_ALERT)
                .setSmallIcon(android.R.drawable.ic_lock_idle_charging)
                .setContentTitle(getString(R.string.alert_title))
                .setContentText(getString(R.string.alert_text, pct))
                .setContentIntent(open)
                .setAutoCancel(true)
                .setCategory(Notification.CATEGORY_ALARM)
                .setPriority(Notification.PRIORITY_HIGH)
                .build();

        getSystemService(NotificationManager.class).notify(NOTIF_ALERT, n);
    }
}
