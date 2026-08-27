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

import android.net.wifi.WifiUsabilityStatsEntry;

import androidx.annotation.NonNull;

/**
 * Immutable data model representing a single recorded Wi-Fi internal score entry.
 */
public class ScorerHistoryEntry {

    private final long mTimestampMillis;
    private final int mSeqNum;
    private final boolean mIsSameBssidAndFreq;
    private final int mScore;
    private final int mScorerType;
    private final int mRssi;
    private final int mTxLinkSpeedMbps;
    private final int mRxLinkSpeedMbps;
    private final int mChannelUtilizationRatio;
    private final long mTotalTxSuccess;
    private final long mTotalTxRetries;
    private final long mTotalTxBad;
    private final long mTotalRxSuccess;

    public ScorerHistoryEntry(
            int seqNum, boolean isSameBssidAndFreq, @NonNull WifiUsabilityStatsEntry stats) {
        mTimestampMillis = System.currentTimeMillis();
        mSeqNum = seqNum;
        mIsSameBssidAndFreq = isSameBssidAndFreq;
        mScore = stats.getInternalScore();
        mScorerType = stats.getInternalScorerType();
        mRssi = stats.getRssi();
        mTxLinkSpeedMbps = stats.getLinkSpeedMbps();
        mRxLinkSpeedMbps = stats.getRxLinkSpeedMbps();
        mChannelUtilizationRatio = stats.getChannelUtilizationRatio();
        mTotalTxSuccess = stats.getTotalTxSuccess();
        mTotalTxRetries = stats.getTotalTxRetries();
        mTotalTxBad = stats.getTotalTxBad();
        mTotalRxSuccess = stats.getTotalRxSuccess();
    }

    public long getTimestampMillis() {
        return mTimestampMillis;
    }

    public int getSeqNum() {
        return mSeqNum;
    }

    public boolean isSameBssidAndFreq() {
        return mIsSameBssidAndFreq;
    }

    public int getScore() {
        return mScore;
    }

    public int getScorerType() {
        return mScorerType;
    }

    public int getRssi() {
        return mRssi;
    }

    public int getTxLinkSpeedMbps() {
        return mTxLinkSpeedMbps;
    }

    public int getRxLinkSpeedMbps() {
        return mRxLinkSpeedMbps;
    }

    public int getChannelUtilizationRatio() {
        return mChannelUtilizationRatio;
    }

    public long getTotalTxSuccess() {
        return mTotalTxSuccess;
    }

    public long getTotalTxRetries() {
        return mTotalTxRetries;
    }

    public long getTotalTxBad() {
        return mTotalTxBad;
    }

    public long getTotalRxSuccess() {
        return mTotalRxSuccess;
    }
}
