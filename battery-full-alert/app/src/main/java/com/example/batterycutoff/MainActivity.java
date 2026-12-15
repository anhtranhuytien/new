package com.example.batterycutoff;

import android.Manifest;
import android.app.Activity;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.os.BatteryManager;
import android.os.Build;
import android.os.Bundle;
import android.widget.Button;
import android.widget.EditText;
import android.widget.TextView;
import android.widget.Toast;

public class MainActivity extends Activity {

    static final String PREFS = "battery_prefs";
    static final String KEY_THRESHOLD = "threshold";
    static final String KEY_RUNNING = "running";
    private static final int REQ_NOTIF = 1;

    private TextView txtBattery;
    private TextView txtStatus;
    private EditText edtThreshold;
    private Button btnToggle;
    private SharedPreferences prefs;

    private final BroadcastReceiver batteryReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            updateBattery(intent);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        txtBattery = findViewById(R.id.txtBattery);
        txtStatus = findViewById(R.id.txtStatus);
        edtThreshold = findViewById(R.id.edtThreshold);
        btnToggle = findViewById(R.id.btnToggle);
        prefs = getSharedPreferences(PREFS, MODE_PRIVATE);

        edtThreshold.setText(String.valueOf(prefs.getInt(KEY_THRESHOLD, 100)));
        btnToggle.setOnClickListener(v -> toggleMonitor());

        if (Build.VERSION.SDK_INT >= 33) {
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, REQ_NOTIF);
        }
    }

    @Override
    protected void onStart() {
        super.onStart();
        Intent sticky = registerReceiver(batteryReceiver,
                new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        if (sticky != null) {
            updateBattery(sticky);
        }
    }

    @Override
    protected void onStop() {
        super.onStop();
        unregisterReceiver(batteryReceiver);
    }

    @Override
    protected void onResume() {
        super.onResume();
        updateButton();
    }

    private void toggleMonitor() {
        if (prefs.getBoolean(KEY_RUNNING, false)) {
            stopService(new Intent(this, BatteryMonitorService.class));
            prefs.edit().putBoolean(KEY_RUNNING, false).apply();
            updateButton();
            return;
        }

        int threshold;
        try {
            threshold = Integer.parseInt(edtThreshold.getText().toString().trim());
        } catch (NumberFormatException e) {
            threshold = -1;
        }
        if (threshold < 1 || threshold > 100) {
            Toast.makeText(this, R.string.invalid_threshold, Toast.LENGTH_SHORT).show();
            return;
        }

        prefs.edit()
                .putInt(KEY_THRESHOLD, threshold)
                .putBoolean(KEY_RUNNING, true)
                .apply();

        Intent svc = new Intent(this, BatteryMonitorService.class);
        startForegroundService(svc);
        updateButton();
    }

    private void updateButton() {
        boolean running = prefs.getBoolean(KEY_RUNNING, false);
        btnToggle.setText(running ? R.string.stop_monitor : R.string.start_monitor);
        if (!running) {
            txtStatus.setText(R.string.status_idle);
        }
    }

    private void updateBattery(Intent intent) {
        int level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
        int scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, -1);
        int status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1);
        if (level < 0 || scale <= 0) {
            return;
        }
        int pct = level * 100 / scale;
        txtBattery.setText(pct + "%");

        if (status == BatteryManager.BATTERY_STATUS_FULL) {
            txtStatus.setText(R.string.status_full);
        } else if (status == BatteryManager.BATTERY_STATUS_CHARGING) {
            txtStatus.setText(R.string.status_charging);
        } else {
            txtStatus.setText(R.string.status_not_charging);
        }
    }
}
