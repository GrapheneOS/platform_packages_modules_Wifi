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

import android.annotation.SuppressLint;
import android.content.BroadcastReceiver;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.res.ColorStateList;
import android.net.ConnectivityManager;
import android.net.LinkAddress;
import android.net.LinkProperties;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.NetworkRequest;
import android.net.wifi.WifiConnectedSessionInfo;
import android.net.wifi.WifiInfo;
import android.net.wifi.WifiManager;
import android.net.wifi.WifiUsabilityStatsEntry;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.util.Log;
import android.view.MenuItem;
import android.view.View;
import android.widget.Button;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

/**
 * Activity for displaying live WifiUsabilityStatsEntry updates,
 * including the internal ML / Velocity scorer and subsystem metrics.
 */
@SuppressLint("MissingPermission")
public class UsabilityStatsActivity extends AppCompatActivity
        implements WifiScorerController.Callback {

    private static final String TAG = "UsabilityStatsActivity";
    private static final DateTimeFormatter LOG_TIME_FORMAT =
            DateTimeFormatter.ofPattern("HH:mm:ss.SSS", Locale.US)
                    .withZone(ZoneId.systemDefault());

    private WifiManager mWifiManager;
    private ConnectivityManager mConnectivityManager;
    private WifiScorerController mScorerController;
    private Handler mMainHandler;

    // Section 1: Current Wi-Fi Connection
    private TextView mTvWifiConnectionInfo;

    // Section 2: Internal Scorer Primary Card
    private TextView mTvScorerTypeBadge;
    private TextView mTvScoreValue;
    private TextView mTvSeqNum;
    private TextView mTvSameBssidFreq;
    private TextView mTvLastUpdateTime;
    private ProgressBar mPbScoreBar;

    // Section 3: Listener Controls
    private TextView mTvListenerStatus;
    private Button mBtnStartListener;
    private Button mBtnStopListener;

    // Section 4-6: Detailed Metrics
    private TextView mTvSignalLinkDetails;
    private TextView mTvTrafficRadioDetails;
    private TextView mTvCellularCoexDetails;

    // Section 7: Live Event Log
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
                updateWifiConnectionInfo();
            }
        }
    };

    private ConnectivityManager.NetworkCallback mNetworkCallback;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_usability_stats);

        mMainHandler = new Handler(Looper.getMainLooper());
        mWifiManager = getSystemService(WifiManager.class);
        mConnectivityManager = getSystemService(ConnectivityManager.class);
        mScorerController = new WifiScorerController(this, this);

        initViews();
        setupButtonListeners();
        registerWifiReceivers();
        updateWifiConnectionInfo();

        log("WifiUsabilityStatsEntry Screen initialized.");
        log("Click 'Start Usability Listener' to receive live stats and internal ML scores.");
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        if (item.getItemId() == android.R.id.home) {
            finish();
            return true;
        }
        return super.onOptionsItemSelected(item);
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

        mScorerController.stopUsabilityStatsListener();
    }

    private void initViews() {
        mTvWifiConnectionInfo = findViewById(R.id.tv_wifi_connection_info);

        mTvScorerTypeBadge = findViewById(R.id.tv_scorer_type_badge);
        mTvScoreValue = findViewById(R.id.tv_score_value);
        mTvSeqNum = findViewById(R.id.tv_seq_num);
        mTvSameBssidFreq = findViewById(R.id.tv_same_bssid_freq);
        mTvLastUpdateTime = findViewById(R.id.tv_last_update_time);
        mPbScoreBar = findViewById(R.id.pb_score_bar);

        mTvListenerStatus = findViewById(R.id.tv_listener_status);
        mBtnStartListener = findViewById(R.id.btn_start_listener);
        mBtnStopListener = findViewById(R.id.btn_stop_listener);

        mTvSignalLinkDetails = findViewById(R.id.tv_signal_link_details);
        mTvTrafficRadioDetails = findViewById(R.id.tv_traffic_radio_details);
        mTvCellularCoexDetails = findViewById(R.id.tv_cellular_coex_details);

        mTvConsoleLog = findViewById(R.id.tv_console_log);
        mLogScrollView = findViewById(R.id.log_scroll_view);
        mBtnClearLog = findViewById(R.id.btn_clear_log);
        mBtnCopyLog = findViewById(R.id.btn_copy_log);
    }

    private void setupButtonListeners() {
        Button btnBack = findViewById(R.id.btn_back);
        if (btnBack != null) {
            btnBack.setOnClickListener(v -> finish());
        }

        View cardScorer = findViewById(R.id.card_internal_scorer);
        if (cardScorer != null) {
            cardScorer.setOnClickListener(v -> {
                Intent intent = new Intent(this, ScorerHistoryActivity.class);
                startActivity(intent);
            });
        }

        mBtnStartListener.setOnClickListener(v -> {
            boolean success = mScorerController.startUsabilityStatsListener();
            updateListenerStatusUI(success);
        });

        mBtnStopListener.setOnClickListener(v -> {
            boolean success = mScorerController.stopUsabilityStatsListener();
            updateListenerStatusUI(!success);
        });

        mBtnClearLog.setOnClickListener(v -> {
            mTvConsoleLog.setText("");
            log("Log cleared.");
        });

        mBtnCopyLog.setOnClickListener(v -> {
            String text = mTvConsoleLog.getText().toString();
            if (!TextUtils.isEmpty(text)) {
                ClipboardManager clipboard = getSystemService(ClipboardManager.class);
                if (clipboard != null) {
                    ClipData clip = ClipData.newPlainText("WifiTestApp_UsabilityLogs", text);
                    clipboard.setPrimaryClip(clip);
                    Toast.makeText(this, "Logs copied to clipboard", Toast.LENGTH_SHORT).show();
                }
            }
        });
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
                        updateWifiConnectionInfo();
                        log("Wi-Fi Network available: " + network);
                    });
                }

                @Override
                public void onLost(@NonNull Network network) {
                    mMainHandler.post(() -> {
                        updateWifiConnectionInfo();
                        log("Wi-Fi Network lost: " + network);
                    });
                }

                @Override
                public void onCapabilitiesChanged(
                        @NonNull Network network, @NonNull NetworkCapabilities capabilities) {
                    mMainHandler.post(() -> updateWifiConnectionInfo());
                }

                @Override
                public void onLinkPropertiesChanged(
                        @NonNull Network network, @NonNull LinkProperties linkProperties) {
                    mMainHandler.post(() -> updateWifiConnectionInfo());
                }
            };

            mConnectivityManager.registerNetworkCallback(request, mNetworkCallback);
        }
    }

    private void updateWifiConnectionInfo() {
        if (mWifiManager == null) return;
        WifiInfo info = mWifiManager.getConnectionInfo();
        String ipAddress = null;

        if (mConnectivityManager != null) {
            Network activeNetwork = mConnectivityManager.getActiveNetwork();
            if (activeNetwork != null) {
                LinkProperties lp = mConnectivityManager.getLinkProperties(activeNetwork);
                if (lp != null && !lp.getLinkAddresses().isEmpty()) {
                    for (LinkAddress addr : lp.getLinkAddresses()) {
                        if (addr.getAddress() != null && !addr.getAddress().isLoopbackAddress()) {
                            ipAddress = addr.getAddress().getHostAddress();
                            break;
                        }
                    }
                }
            }
        }

        mTvWifiConnectionInfo.setText(StatsFormatter.formatWifiInfo(info, ipAddress));
    }

    private void updateListenerStatusUI(boolean running) {
        if (running) {
            mTvListenerStatus.setText(
                    getString(R.string.status_listener_running_callbacks,
                            mScorerController.getCallbackCount()));
            mBtnStartListener.setEnabled(false);
            mBtnStopListener.setEnabled(true);
        } else {
            mTvListenerStatus.setText(R.string.status_listener_stopped);
            mBtnStartListener.setEnabled(true);
            mBtnStopListener.setEnabled(false);
        }
    }

    // ================= WifiScorerController.Callback Implementations =================

    @Override
    public void onUsabilityStatsReceived(int seqNum, boolean isSameBssidAndFreq,
            @NonNull WifiUsabilityStatsEntry stats) {
        int score = stats.getInternalScore();
        int scorerType = stats.getInternalScorerType();

        // 1. Update Score & Progress bar
        mTvScoreValue.setText(String.valueOf(score));
        mPbScoreBar.setProgress(score);

        int scoreColor;
        if (score >= 60) {
            scoreColor = ContextCompat.getColor(this, R.color.score_high);
        } else if (score >= 50) {
            scoreColor = ContextCompat.getColor(this, R.color.score_medium);
        } else {
            scoreColor = ContextCompat.getColor(this, R.color.score_low);
        }
        mTvScoreValue.setTextColor(scoreColor);
        mPbScoreBar.setProgressTintList(ColorStateList.valueOf(scoreColor));

        // 2. Update Scorer Type Badge
        mTvScorerTypeBadge.setText(StatsFormatter.scorerTypeToShortLabel(scorerType));
        if (scorerType == WifiUsabilityStatsEntry.SCORER_TYPE_ML) {
            mTvScorerTypeBadge.setBackgroundResource(R.drawable.tag_bg);
            mTvScorerTypeBadge.setTextColor(ContextCompat.getColor(this, R.color.badge_ml_text));
        } else {
            mTvScorerTypeBadge.setBackgroundResource(R.drawable.tag_bg);
            mTvScorerTypeBadge.setTextColor(
                    ContextCompat.getColor(this, R.color.badge_velocity_text));
        }

        // 3. Update Sequence & AP Metadata
        mTvSeqNum.setText(getString(R.string.format_seq_num, seqNum));
        mTvSameBssidFreq.setText(
                getString(
                        R.string.format_same_ap,
                        isSameBssidAndFreq ? getString(R.string.yes) : getString(R.string.no)));
        mTvLastUpdateTime.setText(
                getString(
                        R.string.format_updated_time,
                        StatsFormatter.formatTimestamp(System.currentTimeMillis())));

        // 4. Update Listener callback counter
        updateListenerStatusUI(true);

        // 5. Update Detailed Metric Cards
        mTvSignalLinkDetails.setText(StatsFormatter.formatSignalAndLinkDetails(stats));
        mTvTrafficRadioDetails.setText(StatsFormatter.formatTrafficAndRadioDetails(stats));
        mTvCellularCoexDetails.setText(StatsFormatter.formatCellularAndCoexDetails(stats));

        // 6. Log Formatted Stats Entry
        log(StatsFormatter.formatStatsEntryForLog(seqNum, isSameBssidAndFreq, stats));
    }

    @Override
    public void onScorerSessionStarted(
        int sessionId, @Nullable WifiConnectedSessionInfo sessionInfo) {}

    @Override
    public void onScorerSessionStopped(int sessionId) {}

    @Override
    public void onScoreUpdateObserverSet(@NonNull WifiManager.ScoreUpdateObserver observer) {}

    @Override
    public void onNetworkSwitchAccepted(
            int sessionId, int targetNetworkId, @NonNull String targetBssid) {}

    @Override
    public void onNetworkSwitchRejected(
            int sessionId, int targetNetworkId, @NonNull String targetBssid) {}

    @Override
    public void onL3DataStallSuspected(int sessionId) {}

    @Override
    public void onLog(@NonNull String message) {
        log(message);
    }

    private void log(@NonNull String message) {
        String timestamp = LOG_TIME_FORMAT.format(Instant.now());
        String line = "[" + timestamp + "] " + message + "\n";
        mTvConsoleLog.append(line);
        // Scroll only the internal console ScrollView without stealing focus from the page
        mLogScrollView.post(() -> mLogScrollView.scrollTo(0, mTvConsoleLog.getBottom()));
    }
}
