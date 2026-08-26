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
import android.view.MenuItem;
import android.view.View;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.ActionBar;
import androidx.appcompat.app.AppCompatActivity;

import java.time.LocalTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

/**
 * Activity for testing External Connected Network Scorer APIs,
 * session management, NUD triggers, and BSSID blocklisting.
 */
@SuppressLint("MissingPermission")
public class ExternalScorerActivity extends AppCompatActivity
        implements WifiScorerController.Callback {

    private static final String TAG = "ExternalScorerActivity";
    private static final DateTimeFormatter LOG_TIME_FORMAT =
            DateTimeFormatter.ofPattern("HH:mm:ss.SSS", Locale.US);

    private WifiManager mWifiManager;
    private ConnectivityManager mConnectivityManager;
    private WifiScorerController mScorerController;
    private Handler mMainHandler;

    // Section 1: Connection & Session Info
    private TextView mTvWifiConnectionInfo;

    // Section 2: Registration Controls
    private TextView mTvScorerStatus;
    private Button mBtnSetScorer;
    private Button mBtnClearScorer;

    // Section 3: Scorer Actions & Triggers
    private Button mBtnTriggerStatsUpdate;
    private Button mBtnNotifyUsable;
    private Button mBtnNotifyUnusable;
    private Button mBtnRequestNud;
    private Button mBtnBlocklistBssid;
    private Button mBtnUnblockBssids;
    private CheckBox mCbPreEvaluation;

    // Section 4: Live Event Log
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
        setContentView(R.layout.activity_external_scorer);


        mMainHandler = new Handler(Looper.getMainLooper());
        mWifiManager = getSystemService(WifiManager.class);
        mConnectivityManager = getSystemService(ConnectivityManager.class);
        mScorerController = new WifiScorerController(this, this);

        initViews();
        setupButtonListeners();
        registerWifiReceivers();
        updateWifiConnectionInfo();

        log("External Scorer Screen initialized.");
        log("Click 'Register Network Scorer' to register as the active ConnectedNetworkScorer.");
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
            android.util.Log.w(TAG, "Failed to unregister receiver", e);
        }

        if (mNetworkCallback != null && mConnectivityManager != null) {
            try {
                mConnectivityManager.unregisterNetworkCallback(mNetworkCallback);
            } catch (Exception e) {
                android.util.Log.w(TAG, "Failed to unregister network callback", e);
            }
        }

        mScorerController.clearConnectedNetworkScorer();
    }

    private void initViews() {
        mTvWifiConnectionInfo = findViewById(R.id.tv_wifi_connection_info);

        mTvScorerStatus = findViewById(R.id.tv_scorer_status);
        mBtnSetScorer = findViewById(R.id.btn_set_scorer);
        mBtnClearScorer = findViewById(R.id.btn_clear_scorer);

        mBtnTriggerStatsUpdate = findViewById(R.id.btn_trigger_stats_update);
        mBtnNotifyUsable = findViewById(R.id.btn_notify_usable);
        mBtnNotifyUnusable = findViewById(R.id.btn_notify_unusable);
        mBtnRequestNud = findViewById(R.id.btn_request_nud);
        mBtnBlocklistBssid = findViewById(R.id.btn_blocklist_bssid);
        mBtnUnblockBssids = findViewById(R.id.btn_unblock_bssids);
        mCbPreEvaluation = findViewById(R.id.cb_pre_evaluation);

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

        mBtnSetScorer.setOnClickListener(v -> {
            boolean success = mScorerController.setConnectedNetworkScorer();
            updateScorerStatusUI(success, mScorerController.getCurrentSessionId());
        });

        mBtnClearScorer.setOnClickListener(v -> {
            mScorerController.clearConnectedNetworkScorer();
            updateScorerStatusUI(false, -1);
        });

        mBtnTriggerStatsUpdate.setOnClickListener(v -> {
            mScorerController.triggerUpdateOfWifiUsabilityStats();
        });

        mBtnNotifyUsable.setOnClickListener(v -> {
            mScorerController.notifyStatusUpdate(true);
        });

        mBtnNotifyUnusable.setOnClickListener(v -> {
            mScorerController.notifyStatusUpdate(false);
        });

        mBtnRequestNud.setOnClickListener(v -> {
            mScorerController.requestNudOperation();
        });

        mBtnBlocklistBssid.setOnClickListener(v -> {
            mScorerController.blocklistCurrentBssid();
        });

        mBtnUnblockBssids.setOnClickListener(v -> {
            mScorerController.unblockAllBssids();
        });

        mCbPreEvaluation.setOnCheckedChangeListener((buttonView, isChecked) -> {
            mScorerController.setPreEvaluationEnabled(isChecked);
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
                    ClipData clip = ClipData.newPlainText("WifiTestApp_ScorerLogs", text);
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

    private void updateScorerStatusUI(boolean registered, int sessionId) {
        if (registered) {
            String text = getString(R.string.status_scorer_registered);
            if (sessionId != -1) {
                text += " [Session ID: " + sessionId + "]";
            }
            mTvScorerStatus.setText(text);
            mBtnSetScorer.setEnabled(false);
            mBtnClearScorer.setEnabled(true);
        } else {
            mTvScorerStatus.setText(getString(R.string.status_scorer_unregistered));
            mBtnSetScorer.setEnabled(true);
            mBtnClearScorer.setEnabled(false);
        }
    }

    // ================= WifiScorerController.Callback Implementations =================

    @Override
    public void onUsabilityStatsReceived(int seqNum, boolean isSameBssidAndFreq,
            @NonNull WifiUsabilityStatsEntry stats) {
        log("Stats update received (Seq: #" + seqNum + ", Score: "
                + stats.getInternalScore() + ")");
    }

    @Override
    public void onScorerSessionStarted(
            int sessionId, @Nullable WifiConnectedSessionInfo sessionInfo) {
        updateScorerStatusUI(true, sessionId);
        log(">>> [Scorer Session Started] Session ID: " + sessionId
                + (sessionInfo != null ? (" (" + sessionInfo + ")") : ""));
    }

    @Override
    public void onScorerSessionStopped(int sessionId) {
        updateScorerStatusUI(mScorerController.isScorerRegistered(), -1);
        log("<<< [Scorer Session Stopped] Session ID: " + sessionId);
    }

    @Override
    public void onScoreUpdateObserverSet(@NonNull WifiManager.ScoreUpdateObserver observer) {
        log(">>> [ScoreUpdateObserver Configured by Framework]");
    }

    @Override
    public void onNetworkSwitchAccepted(
            int sessionId, int targetNetworkId, @NonNull String targetBssid) {
        log(">>> [Network Switch Accepted] session=" + sessionId
                + ", targetNetId=" + targetNetworkId + ", targetBssid=" + targetBssid);
    }

    @Override
    public void onNetworkSwitchRejected(
            int sessionId, int targetNetworkId, @NonNull String targetBssid) {
        log(">>> [Network Switch Rejected] session=" + sessionId
                + ", targetNetId=" + targetNetworkId + ", targetBssid=" + targetBssid);
    }

    @Override
    public void onL3DataStallSuspected(int sessionId) {
        log("!!! [L3 Data Stall Suspected] session=" + sessionId);
    }

    @Override
    public void onLog(@NonNull String message) {
        log(message);
    }

    private void log(@NonNull String message) {
        String timestamp = LocalTime.now(ZoneId.systemDefault()).format(LOG_TIME_FORMAT);
        String line = "[" + timestamp + "] " + message + "\n";
        mTvConsoleLog.append(line);
        // Scroll only the internal console ScrollView without stealing focus from the page
        mLogScrollView.post(() -> mLogScrollView.scrollTo(0, mTvConsoleLog.getBottom()));
    }
}
