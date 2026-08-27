/*
 * Copyright (C) 2026 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.android.wifi.testapp;

import android.Manifest;
import android.annotation.SuppressLint;
import android.content.BroadcastReceiver;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.NetworkRequest;
import android.net.wifi.WifiInfo;
import android.net.wifi.WifiManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.util.Log;
import android.view.View;
import android.widget.Button;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

/**
 * Main landing activity of the Wi-Fi Test App.
 *
 * Provides entry points to:
 * 1. WifiUsabilityStatsEntry (Internal ML & Velocity Scorer, Detailed Metrics)
 * 2. External Scorer (Connected Network Scorer, Session Management, NUD/BSSID controls)
 */
@SuppressLint("MissingPermission")
public class MainActivity extends AppCompatActivity {

    private static final String TAG = "WifiTestApp_Main";
    private static final int PERMISSION_REQUEST_CODE = 100;
    private static final DateTimeFormatter LOG_TIME_FORMAT =
            DateTimeFormatter.ofPattern("HH:mm:ss.SSS", Locale.US)
                    .withZone(ZoneId.systemDefault());

    private WifiManager mWifiManager;
    private ConnectivityManager mConnectivityManager;
    private Handler mMainHandler;

    private TextView mTvMainWifiSummary;
    private Button mBtnNavUsabilityStats;
    private Button mBtnNavExternalScorer;
    private View mCardNavUsabilityStats;
    private View mCardNavExternalScorer;

    private TextView mTvConsoleLog;
    private ScrollView mLogScrollView;
    private Button mBtnClearLog;
    private Button mBtnCopyLog;

    private final BroadcastReceiver mWifiStateReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            String action = intent.getAction();
            if (WifiManager.NETWORK_STATE_CHANGED_ACTION.equals(action)
                    || WifiManager.RSSI_CHANGED_ACTION.equals(action)
                    || WifiManager.WIFI_STATE_CHANGED_ACTION.equals(action)) {
                updateWifiSummary();
            }
        }
    };

    private ConnectivityManager.NetworkCallback mNetworkCallback;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        mMainHandler = new Handler(Looper.getMainLooper());
        mWifiManager = getSystemService(WifiManager.class);
        mConnectivityManager = getSystemService(ConnectivityManager.class);

        initViews();
        setupNavigation();
        checkAndRequestPermissions();
        registerWifiReceivers();
        updateWifiSummary();

        log("Wi-Fi Test App launched.");
        log("Select a module above to begin testing.");
    }

    @Override
    protected void onResume() {
        super.onResume();
        updateWifiSummary();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        try {
            unregisterReceiver(mWifiStateReceiver);
        } catch (Exception e) {
            Log.d(TAG, "Receiver was not registered or failed to unregister", e);
        }

        if (mNetworkCallback != null && mConnectivityManager != null) {
            try {
                mConnectivityManager.unregisterNetworkCallback(mNetworkCallback);
            } catch (Exception e) {
                Log.d(TAG, "NetworkCallback was not registered or failed to unregister", e);
            }
        }
    }

    private void initViews() {
        mTvMainWifiSummary = findViewById(R.id.tv_main_wifi_summary);
        mBtnNavUsabilityStats = findViewById(R.id.btn_nav_usability_stats);
        mBtnNavExternalScorer = findViewById(R.id.btn_nav_external_scorer);
        mCardNavUsabilityStats = findViewById(R.id.card_nav_usability_stats);
        mCardNavExternalScorer = findViewById(R.id.card_nav_external_scorer);

        mTvConsoleLog = findViewById(R.id.tv_console_log);
        mLogScrollView = findViewById(R.id.log_scroll_view);
        mBtnClearLog = findViewById(R.id.btn_clear_log);
        mBtnCopyLog = findViewById(R.id.btn_copy_log);
    }

    private void setupNavigation() {
        View.OnClickListener launchUsabilityStats = v -> {
            log("Navigating to WifiUsabilityStatsEntry screen...");
            Intent intent = new Intent(this, UsabilityStatsActivity.class);
            startActivity(intent);
        };
        mBtnNavUsabilityStats.setOnClickListener(launchUsabilityStats);
        mCardNavUsabilityStats.setOnClickListener(launchUsabilityStats);

        View.OnClickListener launchExternalScorer = v -> {
            log("Navigating to External Scorer screen...");
            Intent intent = new Intent(this, ExternalScorerActivity.class);
            startActivity(intent);
        };
        mBtnNavExternalScorer.setOnClickListener(launchExternalScorer);
        mCardNavExternalScorer.setOnClickListener(launchExternalScorer);

        mBtnClearLog.setOnClickListener(v -> {
            mTvConsoleLog.setText("");
            log("Log cleared.");
        });

        mBtnCopyLog.setOnClickListener(v -> {
            String text = mTvConsoleLog.getText().toString();
            if (!TextUtils.isEmpty(text)) {
                ClipboardManager clipboard = getSystemService(ClipboardManager.class);
                if (clipboard != null) {
                    ClipData clip = ClipData.newPlainText("WifiTestApp_Logs", text);
                    clipboard.setPrimaryClip(clip);
                    Toast.makeText(this, "Logs copied to clipboard", Toast.LENGTH_SHORT).show();
                }
            }
        });
    }

    private void checkAndRequestPermissions() {
        String[] permissions;
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
            permissions = new String[] {
                    Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.ACCESS_COARSE_LOCATION,
                    Manifest.permission.NEARBY_WIFI_DEVICES,
                    Manifest.permission.READ_PHONE_STATE
            };
        } else {
            permissions = new String[] {
                    Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.ACCESS_COARSE_LOCATION,
                    Manifest.permission.READ_PHONE_STATE
            };
        }

        boolean allGranted = true;
        for (String perm : permissions) {
            if (ContextCompat.checkSelfPermission(this, perm)
                    != PackageManager.PERMISSION_GRANTED) {
                allGranted = false;
                break;
            }
        }

        if (!allGranted) {
            log("Requesting runtime permissions...");
            ActivityCompat.requestPermissions(this, permissions, PERMISSION_REQUEST_CODE);
        } else {
            log("All required permissions are granted.");
        }
    }

    private void registerWifiReceivers() {
        IntentFilter filter = new IntentFilter();
        filter.addAction(WifiManager.NETWORK_STATE_CHANGED_ACTION);
        filter.addAction(WifiManager.RSSI_CHANGED_ACTION);
        filter.addAction(WifiManager.WIFI_STATE_CHANGED_ACTION);
        registerReceiver(mWifiStateReceiver, filter);

        if (mConnectivityManager != null) {
            NetworkRequest request = new NetworkRequest.Builder()
                    .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
                    .build();

            mNetworkCallback = new ConnectivityManager.NetworkCallback() {
                @Override
                public void onAvailable(@NonNull Network network) {
                    mMainHandler.post(() -> {
                        updateWifiSummary();
                        log("Wi-Fi network connected: " + network);
                    });
                }

                @Override
                public void onLost(@NonNull Network network) {
                    mMainHandler.post(() -> {
                        updateWifiSummary();
                        log("Wi-Fi network disconnected: " + network);
                    });
                }
            };

            mConnectivityManager.registerNetworkCallback(request, mNetworkCallback);
        }
    }

    private void updateWifiSummary() {
        if (mWifiManager == null) {
            mTvMainWifiSummary.setText(R.string.wifi_manager_unavailable);
            return;
        }
        if (!mWifiManager.isWifiEnabled()) {
            mTvMainWifiSummary.setText(R.string.wifi_disabled);
            return;
        }
        WifiInfo info = mWifiManager.getConnectionInfo();
        if (info == null || info.getNetworkId() == -1) {
            mTvMainWifiSummary.setText(R.string.wifi_disconnected);
            return;
        }
        String ssid = info.getSSID() != null ? info.getSSID() : "<unknown>";
        int rssi = info.getRssi();
        int freq = info.getFrequency();
        int speed = info.getLinkSpeed();
        mTvMainWifiSummary.setText(
                getString(R.string.wifi_connected_summary, ssid, rssi, freq, speed));
    }

    private void log(@NonNull String message) {
        String timestamp = LOG_TIME_FORMAT.format(Instant.now());
        String line = "[" + timestamp + "] " + message + "\n";
        mTvConsoleLog.append(line);
        // Scroll only the internal console ScrollView without stealing focus from the page
        mLogScrollView.post(() -> mLogScrollView.scrollTo(0, mTvConsoleLog.getBottom()));
    }
}
