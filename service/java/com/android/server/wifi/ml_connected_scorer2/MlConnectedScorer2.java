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

package com.android.server.wifi.ml_connected_scorer2;

import static android.net.wifi.WifiUsabilityStatsEntry.SCORER_TYPE_ML;
import static com.android.server.wifi.ml_connected_scorer2.Flags.EXIT_DATA_STALL_SPEED_THRESHOLD_KBPS;
import static com.android.server.wifi.proto.nano.WifiMetricsProto.WifiIsUnusableEvent.TYPE_DATA_STALL_BAD_TX_VOIP;
import static com.android.server.wifi.proto.nano.WifiMetricsProto.WifiIsUnusableEvent.TYPE_DATA_STALL_BOTH_VOIP;
import static com.android.server.wifi.proto.nano.WifiMetricsProto.WifiIsUnusableEvent.TYPE_DATA_STALL_TX_WITHOUT_RX_VOIP;

import android.net.wifi.WifiInfo;
import android.net.wifi.WifiUsabilityStatsEntry;
import android.util.Log;

import androidx.annotation.VisibleForTesting;

import com.android.server.wifi.ConnectedScoreResult;
import com.android.server.wifi.ConnectedScorer;
import com.android.server.wifi.ScoringParams;
import com.android.server.wifi.WifiVoipDetector;
import com.android.server.wifi.WifiGlobals;

import com.google.errorprone.annotations.CanIgnoreReturnValue;

import java.util.ArrayDeque;
import java.util.Deque;

/** Class to store a buffer of wifi stats and call classifier. */
public class MlConnectedScorer2 extends ConnectedScorer {
    public static final String TAG = "MlConnectedScorer2";
    @VisibleForTesting
    static final int EXIT_SCORE = 50;
    @VisibleForTesting
    static final int RECOVER_SCORE = EXIT_SCORE + 10;
    @VisibleForTesting
    static final int RECOVER_COUNT = 3; // The number of consecutive polls to recover.
    @VisibleForTesting
    static final int NUD_CHECK_SCORE = EXIT_SCORE - 10;
    @VisibleForTesting
    static final int EXIT_VOIP_DATA_STALL_THRESHOLD_KBPS =
            EXIT_DATA_STALL_SPEED_THRESHOLD_KBPS * 2;

    private boolean mVerboseLoggingEnabled = false;
    @VisibleForTesting
    final Deque<WifiUsabilityStatsEntryWrapper> mBuffer = new ArrayDeque<>();
    private WifiUsabilityClassifierFactory mFactory; // the factory used to get the classifier
    private MlConnectedScorerHelper mHelper;
    private String mLastBssid = null;
    private int mLastFrequency = -1;
    // If WiFi was unusable before, we need to recover it to usable if there are 3 consecutive polls
    // whose score is above RECOVER_SCORE.
    private boolean mNeedRecover = false;
    private int mRecoverCount = 0;
    // Used to ensure the BSSID is blocked only once per connection.
    private boolean mHadBlockedBssid = false;
    private ScoringParams mScoringParams;
    private WifiVoipDetector mWifiVoipDetector;
    private WifiGlobals mWifiGlobals;

    public MlConnectedScorer2(WifiUsabilityClassifierFactory factory,
            MlConnectedScorerHelper helper, ScoringParams scoringParams,
            WifiVoipDetector wifiVoipDetector,
            WifiGlobals wifiGlobals) {
        mFactory = factory;
        mHelper = helper;
        mScoringParams = scoringParams;
        mWifiVoipDetector = wifiVoipDetector;
        mWifiGlobals = wifiGlobals;
    }

    /**
     * Generate a {@link ConnectedScoreResult} based on history input data.
     */
    @Override
    public ConnectedScoreResult generateScoreResult(WifiInfo wifiInfo,
            WifiUsabilityStatsEntry stats, long millis, boolean isPrimary) {
        // Scorer just generates the ConnectedScoreResult without caring whether the network is
        // primary or not. So ignore the isPrimary parameter. The caller of this method should not
        // call this method if the network is not primary.
        boolean isSameBssidAndFreq =
                mHelper.isSameBssidAndFreq(mLastBssid, mLastFrequency, wifiInfo);
        mLastBssid = wifiInfo.getBSSID();
        mLastFrequency = wifiInfo.getFrequency();

        int score = (int) getUpdatedScore(isSameBssidAndFreq, stats);
        int adjustedScore =
                mHelper.adjustScore(score, isSameBssidAndFreq, stats.getRssi(), mLastFrequency,
                        mScoringParams);
        if (!isSameBssidAndFreq) {
            reset();
        }

        ConnectedScoreResult.Builder builder = ConnectedScoreResult.builder()
                .setScorerType(SCORER_TYPE_ML)
                .setScorerName(TAG)
                .setScore(score)
                .setAdjustedScore(adjustedScore);
        if (adjustedScore < NUD_CHECK_SCORE) {
            builder.setShouldCheckNud(true);
        }
        if (adjustedScore < mWifiGlobals.getWifiLowConnectedScoreThresholdToTriggerScanForMbb()) {
            builder.setShouldTriggerScan(true);
        }
        if (getWifiUsable(adjustedScore, stats, wifiInfo)) {
            builder.setIsWifiUsable(true);
        } else {
            builder.setIsWifiUsable(false);
            if (!mHadBlockedBssid) {
                // Block the BSSID only once per connection.
                builder.setShouldBlockBssid(true);
                mHadBlockedBssid = true;
            }
        }
        return builder.build();
    }

    private boolean getWifiUsable(int score, WifiUsabilityStatsEntry stats, WifiInfo wifiInfo) {
        boolean isWifiUsable = false;
        boolean hasVoipDataStall = stats.getStatusDataStall() == TYPE_DATA_STALL_BAD_TX_VOIP
                    || stats.getStatusDataStall() == TYPE_DATA_STALL_TX_WITHOUT_RX_VOIP
                    || stats.getStatusDataStall() == TYPE_DATA_STALL_BOTH_VOIP;
        if ((score < EXIT_SCORE) || (hasVoipDataStall && mHelper.isWifiVoipOn(mWifiVoipDetector))) {
            mNeedRecover = true;
            mRecoverCount = 0;
        } else if (mNeedRecover) {
            if (mHelper.isWifiVoipOn(mWifiVoipDetector)) {
                if ((wifiInfo.getCalculatedTxKbps() >= EXIT_VOIP_DATA_STALL_THRESHOLD_KBPS)
                        && (wifiInfo.getCalculatedRxKbps() >= EXIT_VOIP_DATA_STALL_THRESHOLD_KBPS))
                {
                    mRecoverCount++;
                } else {
                    mRecoverCount = 0;
                }
            } else if (score >= RECOVER_SCORE) {
                mRecoverCount++;
            } else {
                mRecoverCount = 0; // not reach the recover threshold in a consecutive way
            }
            if (mRecoverCount >= RECOVER_COUNT) { // Recovered
                mNeedRecover = false;
                mRecoverCount = 0;
                isWifiUsable = true;
            }
        } else {
            isWifiUsable = true;
        }
        return isWifiUsable;
    }

    /**
     * Enable/Disable verbose logging.
     */
    public void enableVerboseLogging(boolean enable) {
        mVerboseLoggingEnabled = enable;
        mHelper.enableVerboseLogging(enable);
    }
    /**
     * Return the score after it has been calculated and adjusted.
     *
     * @param isSameBssidAndFreq the flag to indicate whether the BSSID and the frequency of network
     *     stays the same or not relative to the last update of Wi-Fi usability stats.
     * @param stats the updated Wi-Fi usability statistics.
     */
    @VisibleForTesting
    double getUpdatedScore(
            boolean isSameBssidAndFreq,
            WifiUsabilityStatsEntry stats) {
        WifiUsabilityStatsEntryWrapper wrapper = new WifiUsabilityStatsEntryWrapper(stats);
        // Filter based on bssid or timestamp difference.
        boolean isTimeGapTooLarge = !mBuffer.isEmpty()
                && mHelper.isTimeStampGapTooLarge(mBuffer.peekLast().getStats(), stats);
        if (!isSameBssidAndFreq || isTimeGapTooLarge) {
            mBuffer.clear();
        }

        WifiUsabilityClassifier classifier =
                mFactory.getClassifier(Constants.RANDOM_FOREST_MODEL_ID);
        if (classifier == null) {
            Log.e(TAG, "Can't load the ML model!");
            return Constants.UNCLASSIFIED_SCORE;
        }

        if (!mBuffer.isEmpty()) {
            wrapper.setDiffs(mBuffer.peekLast().getStats());
        } else {
            wrapper.setDefaultValues();
        }
        mBuffer.add(wrapper);
        if (mBuffer.size() > Constants.MAX_BUFFER_SIZE) {
            mBuffer.remove();
        }
        if (mBuffer.size() >= Constants.MIN_BUFFER_SIZE) {
            // The value of MIN_BUFFER_SIZE is 1. So the IllegalArgumentException won't be thrown
            // because of the size check.
            return classifier.calculateScore(mBuffer);
        }
        return Constants.UNCLASSIFIED_SCORE;
    }

    /** Reset score to remove hysteresis in adjustScore() for a new connection. */
    @Override
    public void reset() {
        mNeedRecover = false;
        mRecoverCount = 0;
        mHadBlockedBssid = false;
    }
}
