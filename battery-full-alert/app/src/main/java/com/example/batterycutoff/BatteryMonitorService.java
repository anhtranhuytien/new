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
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.util.Log;

import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.Calendar;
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

    /** Lịch sạc chậm: bật từ 23:00, pin đầy trước 07:00. */
    private static final int SCHEDULE_START_MIN = 23 * 60;
    private static final int SCHEDULE_END_MIN = 7 * 60;
    /** Chu kỳ bật/tắt ổ cắm trong chế độ sạc chậm (phút). */
    private static final int CYCLE_MIN = 15;
    /** Tốc độ sạc ước tính (%/phút), lấy thấp để sạc đầy sớm hơn 7h một chút. */
    private static final double RATE_PCT_PER_MIN = 0.7;
    private static final long TICK_MS = 60_000L;

    private final ExecutorService net = Executors.newSingleThreadExecutor();
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable tick = this::tick;
    private SharedPreferences prefs;
    private boolean alerted = false;
    private int lastPct = -1;
    /** Trạng thái ổ cắm đã gửi lần cuối (null = chưa gửi). */
    private Boolean lastSentOn = null;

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
        handler.postDelayed(tick, TICK_MS);
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        handler.removeCallbacks(tick);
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
        lastPct = pct;
        boolean charging = status == BatteryManager.BATTERY_STATUS_CHARGING
                || status == BatteryManager.BATTERY_STATUS_FULL;

        int threshold = prefs.getInt(MainActivity.KEY_THRESHOLD, 100);

        getSystemService(NotificationManager.class)
                .notify(NOTIF_MONITOR, buildMonitorNotification(pct, threshold));

        if (!charging) {
            alerted = false;
        } else if (pct >= threshold) {
            if (!alerted) {
                alerted = true;
                showFullAlert(pct);
            }
        } else {
            alerted = false;
        }

        // Chế độ sạc chậm do tick() điều khiển, không cắt tức thì ở đây.
        if (isScheduleOn()) {
            return;
        }

        boolean cutOff = prefs.getBoolean(MainActivity.KEY_CUT_OFF, false);
        if (cutOff) {
            if (pct <= threshold - RESUME_DROP) {
                sendState(true);
                prefs.edit().putBoolean(MainActivity.KEY_CUT_OFF, false).apply();
            }
            return;
        }

        if (charging && pct >= threshold) {
            sendState(false);
            prefs.edit().putBoolean(MainActivity.KEY_CUT_OFF, true).apply();
        }
    }

    private boolean isScheduleOn() {
        return prefs.getBoolean(MainActivity.KEY_SCHEDULE, false);
    }

    /** Chạy mỗi phút: quyết định bật/tắt ổ cắm theo lịch sạc chậm. */
    private void tick() {
        if (isScheduleOn() && lastPct >= 0) {
            sendState(desiredScheduleOn());
        }
        handler.postDelayed(tick, TICK_MS);
    }

    /**
     * Ngoài khung 23h–7h: bật ổ cắm (sạc bình thường).
     * Trong khung: bật theo tỷ lệ cần thiết để pin đầy trước 7h.
     */
    private boolean desiredScheduleOn() {
        Calendar cal = Calendar.getInstance();
        int nowMin = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE);
        boolean inWindow = nowMin >= SCHEDULE_START_MIN || nowMin < SCHEDULE_END_MIN;
        if (!inWindow) {
            return true;
        }

        int threshold = prefs.getInt(MainActivity.KEY_THRESHOLD, 100);
        if (lastPct >= threshold) {
            return false;
        }

        int remaining = nowMin < SCHEDULE_END_MIN
                ? SCHEDULE_END_MIN - nowMin
                : (24 * 60 - nowMin) + SCHEDULE_END_MIN;
        double onMinNeeded = (threshold - lastPct) / RATE_PCT_PER_MIN;
        double duty = Math.min(1.0, onMinNeeded / remaining);

        int onLen = (int) Math.ceil(duty * CYCLE_MIN);
        int posInCycle = nowMin % CYCLE_MIN;
        return posInCycle < onLen;
    }

    /** Gửi lệnh bật/tắt ổ cắm, chỉ khi trạng thái thay đổi. */
    private void sendState(boolean on) {
        if (lastSentOn != null && lastSentOn == on) {
            return;
        }
        String url = prefs.getString(on ? MainActivity.KEY_URL_ON : MainActivity.KEY_URL_OFF, "");
        if (url.isEmpty()) {
            return;
        }
        lastSentOn = on;
        sendCommand(url);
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
