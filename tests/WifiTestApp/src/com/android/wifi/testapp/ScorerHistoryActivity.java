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

import android.content.ClipData;
import android.content.ClipboardManager;
import android.net.wifi.WifiUsabilityStatsEntry;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.view.View;
import android.widget.Button;
import android.widget.ListView;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;

/**
 * Activity displaying the historical timeline of internal scores, sequence numbers,
 * same AP indications, timestamps, and subsystem metrics.
 */
public class ScorerHistoryActivity extends AppCompatActivity
        implements ScorerHistoryRepository.HistoryUpdateListener {

    private static final DateTimeFormatter LOG_TIME_FORMAT =
            DateTimeFormatter.ofPattern("HH:mm:ss.SSS", Locale.US)
                    .withZone(ZoneId.systemDefault());

    private final Handler mMainHandler = new Handler(Looper.getMainLooper());
    private final ScorerHistoryRepository mRepository = ScorerHistoryRepository.getInstance();

    private TextView mTvHistoryCount;
    private TextView mTvHistoryStats;
    private Button mBtnClearHistory;
    private Button mBtnCopyHistory;

    private ListView mLvScorerHistory;
    private TextView mTvEmptyHistory;
    private ScorerHistoryAdapter mAdapter;

    private TextView mTvConsoleLog;
    private ScrollView mLogScrollView;
    private Button mBtnClearLog;
    private Button mBtnCopyLog;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_scorer_history);

        initViews();
        setupListeners();
        mRepository.addListener(this);
        refreshData();

        log("Internal Scorer History Screen initialized.");
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        mRepository.removeListener(this);
    }

    @Override
    public void onHistoryChanged() {
        mMainHandler.post(this::refreshData);
    }

    private void initViews() {
        mTvHistoryCount = findViewById(R.id.tv_history_count);
        mTvHistoryStats = findViewById(R.id.tv_history_stats);
        mBtnClearHistory = findViewById(R.id.btn_clear_history);
        mBtnCopyHistory = findViewById(R.id.btn_copy_history);

        mLvScorerHistory = findViewById(R.id.lv_scorer_history);
        mTvEmptyHistory = findViewById(R.id.tv_empty_history);

        mAdapter = new ScorerHistoryAdapter(this, mRepository.getEntriesNewestFirst());
        mLvScorerHistory.setAdapter(mAdapter);

        mTvConsoleLog = findViewById(R.id.tv_console_log);
        mLogScrollView = findViewById(R.id.log_scroll_view);
        mBtnClearLog = findViewById(R.id.btn_clear_log);
        mBtnCopyLog = findViewById(R.id.btn_copy_log);
    }

    private void setupListeners() {
        Button btnBack = findViewById(R.id.btn_back);
        if (btnBack != null) {
            btnBack.setOnClickListener(v -> finish());
        }

        mBtnClearHistory.setOnClickListener(v -> {
            mRepository.clear();
            log("Scorer history cleared.");
            Toast.makeText(this, "History cleared", Toast.LENGTH_SHORT).show();
        });

        mBtnCopyHistory.setOnClickListener(v -> copyHistoryToClipboard());

        mBtnClearLog.setOnClickListener(v -> {
            mTvConsoleLog.setText("");
            log("Log cleared.");
        });

        mBtnCopyLog.setOnClickListener(v -> {
            String text = mTvConsoleLog.getText().toString();
            if (!TextUtils.isEmpty(text)) {
                ClipboardManager clipboard = getSystemService(ClipboardManager.class);
                if (clipboard != null) {
                    ClipData clip = ClipData.newPlainText("WifiTestApp_HistoryLogs", text);
                    clipboard.setPrimaryClip(clip);
                    Toast.makeText(this, "Logs copied to clipboard", Toast.LENGTH_SHORT).show();
                }
            }
        });
    }

    private void refreshData() {
        List<ScorerHistoryEntry> entries = mRepository.getEntriesNewestFirst();
        mAdapter.updateData(entries);

        int count = entries.size();
        mTvHistoryCount.setText(getString(R.string.format_entries_count, count));

        if (count == 0) {
            mTvEmptyHistory.setVisibility(View.VISIBLE);
            mLvScorerHistory.setVisibility(View.GONE);
            mTvHistoryStats.setText(R.string.text_history_stats_empty);
        } else {
            mTvEmptyHistory.setVisibility(View.GONE);
            mLvScorerHistory.setVisibility(View.VISIBLE);

            int latestScore = entries.get(0).getScore();
            int sum = 0;
            for (ScorerHistoryEntry entry : entries) {
                sum += entry.getScore();
            }
            int avg = sum / count;
            mTvHistoryStats.setText(getString(R.string.format_history_stats, latestScore, avg));
        }
    }

    private void copyHistoryToClipboard() {
        List<ScorerHistoryEntry> entries = mRepository.getEntriesNewestFirst();
        if (entries.isEmpty()) {
            Toast.makeText(this, "No history to copy", Toast.LENGTH_SHORT).show();
            return;
        }

        StringBuilder sb = new StringBuilder();
        sb.append("Timestamp,SeqNum,Score,ScorerType,SameAP,RSSI,TxMbps,RxMbps,ChUtil\n");
        for (ScorerHistoryEntry e : entries) {
            String timeStr = LOG_TIME_FORMAT.format(Instant.ofEpochMilli(e.getTimestampMillis()));
            String typeStr = e.getScorerType() == WifiUsabilityStatsEntry.SCORER_TYPE_ML
                    ? "ML" : "VELOCITY";
            sb.append(timeStr).append(",")
                    .append(e.getSeqNum()).append(",")
                    .append(e.getScore()).append(",")
                    .append(typeStr).append(",")
                    .append(e.isSameBssidAndFreq() ? "1" : "0").append(",")
                    .append(e.getRssi()).append(",")
                    .append(e.getTxLinkSpeedMbps()).append(",")
                    .append(e.getRxLinkSpeedMbps()).append(",")
                    .append(e.getChannelUtilizationRatio()).append("\n");
        }

        ClipboardManager clipboard = getSystemService(ClipboardManager.class);
        if (clipboard != null) {
            ClipData clip = ClipData.newPlainText("WifiTestApp_ScorerHistory", sb.toString());
            clipboard.setPrimaryClip(clip);
            Toast.makeText(this, "Copied " + entries.size() + " entries to clipboard",
                    Toast.LENGTH_SHORT).show();
            log("Copied " + entries.size() + " history entries to clipboard.");
        }
    }

    private void log(@NonNull String message) {
        String timestamp = LOG_TIME_FORMAT.format(Instant.now());
        String line = "[" + timestamp + "] " + message + "\n";
        mTvConsoleLog.append(line);
        // Scroll only the internal console ScrollView without stealing focus
        mLogScrollView.post(() -> mLogScrollView.scrollTo(0, mTvConsoleLog.getBottom()));
    }
}
