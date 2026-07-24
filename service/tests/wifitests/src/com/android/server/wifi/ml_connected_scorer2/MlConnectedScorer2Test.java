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

import static com.android.server.wifi.ConnectedScorer.WIFI_MAX_SCORE;
import static com.android.server.wifi.ml_connected_scorer2.MlConnectedScorer2.EXIT_VOIP_DATA_STALL_THRESHOLD_KBPS;
import static com.android.server.wifi.ml_connected_scorer2.MlConnectedScorer2.EXIT_SCORE;
import static com.android.server.wifi.ml_connected_scorer2.MlConnectedScorer2.NUD_CHECK_SCORE;
import static com.android.server.wifi.ml_connected_scorer2.MlConnectedScorer2.RECOVER_COUNT;
import static com.android.server.wifi.ml_connected_scorer2.MlConnectedScorer2.RECOVER_SCORE;
import static com.android.server.wifi.proto.nano.WifiMetricsProto.WifiIsUnusableEvent.TYPE_DATA_STALL_BAD_TX_VOIP;
import static com.android.server.wifi.proto.nano.WifiMetricsProto.WifiIsUnusableEvent.TYPE_DATA_STALL_BOTH_VOIP;
import static com.android.server.wifi.proto.nano.WifiMetricsProto.WifiIsUnusableEvent.TYPE_DATA_STALL_TX_WITHOUT_RX_VOIP;
import static com.android.server.wifi.proto.nano.WifiMetricsProto.WifiIsUnusableEvent.TYPE_UNKNOWN;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.any;
import static org.mockito.Mockito.anyBoolean;
import static org.mockito.Mockito.anyInt;
import static org.mockito.Mockito.when;

import android.net.wifi.WifiInfo;
import android.net.wifi.WifiUsabilityStatsEntry;
import android.net.wifi.WifiUsabilityStatsEntry.ContentionTimeStats;
import android.net.wifi.WifiUsabilityStatsEntry.RadioStats;
import android.net.wifi.WifiUsabilityStatsEntry.RateStats;
import android.util.SparseArray;

import androidx.test.filters.SmallTest;

import com.android.server.wifi.ConnectedScoreResult;
import com.android.server.wifi.ScoringParams;
import com.android.server.wifi.WifiGlobals;
import com.android.server.wifi.WifiVoipDetector;

import org.junit.Before;
import org.junit.Test;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

/**
 * Unit tests for {@link com.android.server.wifi.ml_connected_scorer.MlConnectedScorer2}.
 */
@SmallTest
public final class MlConnectedScorer2Test {
    private static final long TIME_STAMP_MS = 1234567L;
    private static final long THREE_SECONDS_MS = 3000L;
    private static final int TEST_RSSI = 23;
    private static final double TEST_MODEL_SCORE = 60.0;
    static final double TOL = 1e-6; // for assertEquals(double, double, tolerance)

    private MlConnectedScorer2 mScorer;

    @Mock WifiUsabilityClassifier mMockClassifier;
    @Mock WifiUsabilityClassifierFactory mMockFactory;
    @Mock MlConnectedScorerHelper mMockHelper;
    @Mock WifiInfo mMockWifiInfo;
    @Mock WifiVoipDetector mMockWifiVoipDetector;
    @Mock ScoringParams mMockScoringParams;
    @Mock WifiGlobals mMockWifiGlobals;

    @Before
    public void setUp() {
        MockitoAnnotations.initMocks(this);
        mScorer = new MlConnectedScorer2(mMockFactory, mMockHelper, mMockScoringParams,
                mMockWifiVoipDetector, mMockWifiGlobals);
        when(mMockFactory.getClassifier(anyInt())).thenReturn(mMockClassifier);
        when(mMockClassifier.calculateScore(any())).thenReturn(TEST_MODEL_SCORE);
        when(mMockHelper.isTimeStampGapTooLarge(any(WifiUsabilityStatsEntry.class),
                any(WifiUsabilityStatsEntry.class))).thenReturn(false);
        when(mMockHelper.isSameBssidAndFreq(any(), anyInt(), any(WifiInfo.class)))
                .thenReturn(true);
        when(mMockHelper.isWifiVoipOn(any(WifiVoipDetector.class))).thenReturn(true);
        when(mMockHelper.adjustScore(anyInt(), anyBoolean(), anyInt(), anyInt(),
                any(ScoringParams.class))).thenReturn(EXIT_SCORE + 1);
    }

    @Test
    public void getUpdatedScore_timeGapTooLarge_returnMaxScore() {
        when(mMockHelper.isTimeStampGapTooLarge(
                any(WifiUsabilityStatsEntry.class), any(WifiUsabilityStatsEntry.class)))
                .thenReturn(true);

        assertEquals(WIFI_MAX_SCORE,
                mScorer.getUpdatedScore(true, getUsabilityStats(TIME_STAMP_MS)), TOL);
    }

    @Test
    public void getUpdatedScore_notSameBssidAndFreq_returnMaxScore() {
        when(mMockHelper.isTimeStampGapTooLarge(
                any(WifiUsabilityStatsEntry.class), any(WifiUsabilityStatsEntry.class)))
                .thenReturn(false);

        assertEquals(WIFI_MAX_SCORE,
                mScorer.getUpdatedScore(false, getUsabilityStats(TIME_STAMP_MS)), TOL);
    }

    @Test
    public void getUpdatedScore_sameBssidAndFreq_mBufferNotCleared() {
        assertTrue(mScorer.mBuffer.isEmpty());

        mScorer.getUpdatedScore(true, getUsabilityStats(TIME_STAMP_MS));
        mScorer.getUpdatedScore(true, getUsabilityStats(TIME_STAMP_MS));

        assertEquals(2, mScorer.mBuffer.size());
    }

    @Test
    public void getUpdatedScore_notSameBssidAndFreq_mBufferCleared() {
        assertTrue(mScorer.mBuffer.isEmpty());

        mScorer.getUpdatedScore(false, getUsabilityStats(TIME_STAMP_MS));
        mScorer.getUpdatedScore(false, getUsabilityStats(TIME_STAMP_MS));

        assertEquals(1, mScorer.mBuffer.size());
    }

    @Test
    public void getUpdatedScore_nullClassifier_returnUnclassifiedScore() {
        when(mMockFactory.getClassifier(anyInt())).thenReturn(null);

        assertEquals(Constants.UNCLASSIFIED_SCORE,
                mScorer.getUpdatedScore(true, getUsabilityStats(TIME_STAMP_MS)), TOL);
    }

    @Test
    public void generateScoreResult_continuousDataStallBadTx_wifiAlwaysUnusable() {
        for (int i = 0; i < 20; i++) {
            WifiUsabilityStatsEntry stats =
                    getUsabilityStats(TIME_STAMP_MS, TYPE_DATA_STALL_BAD_TX_VOIP);
            ConnectedScoreResult result = mScorer.generateScoreResult(mMockWifiInfo,
                    stats, TIME_STAMP_MS, true);

            assertFalse(result.isWifiUsable());
        }
    }

    @Test
    public void generateScoreResult_dataStallBadTx_wifiUnusable_notRecover() {
        when(mMockHelper.isWifiVoipOn(any(WifiVoipDetector.class))).thenReturn(true);
        WifiUsabilityStatsEntry stats = getUsabilityStats(TIME_STAMP_MS,
                TYPE_DATA_STALL_BAD_TX_VOIP);
        ConnectedScoreResult result = mScorer.generateScoreResult(mMockWifiInfo,
                stats, TIME_STAMP_MS, true);
        assertFalse(result.isWifiUsable());

        when(mMockWifiInfo.getCalculatedTxKbps())
                .thenReturn(EXIT_VOIP_DATA_STALL_THRESHOLD_KBPS - 1);
        when(mMockWifiInfo.getCalculatedRxKbps())
                .thenReturn(EXIT_VOIP_DATA_STALL_THRESHOLD_KBPS - 1);
        for (int i = 0; i < 20; i++) {
            stats = getUsabilityStats(TIME_STAMP_MS, TYPE_UNKNOWN);
            result = mScorer.generateScoreResult(mMockWifiInfo,
                    stats, TIME_STAMP_MS + i * THREE_SECONDS_MS, true);
            assertFalse(result.isWifiUsable());
        }
    }

    @Test
    public void generateScoreResult_dataStallVoip_wifiUnusable_thenRecoverWithDoubleThreshold() {
        when(mMockHelper.isWifiVoipOn(any(WifiVoipDetector.class))).thenReturn(true);
        WifiUsabilityStatsEntry stats = getUsabilityStats(TIME_STAMP_MS,
                TYPE_DATA_STALL_BAD_TX_VOIP);
        ConnectedScoreResult result = mScorer.generateScoreResult(mMockWifiInfo,
                stats, TIME_STAMP_MS, true);
        assertFalse(result.isWifiUsable());

        // Recover only under the double threshold EXIT_VOIP_DATA_STALL_THRESHOLD_KBPS
        when(mMockWifiInfo.getCalculatedTxKbps())
                .thenReturn(EXIT_VOIP_DATA_STALL_THRESHOLD_KBPS);
        when(mMockWifiInfo.getCalculatedRxKbps())
                .thenReturn(EXIT_VOIP_DATA_STALL_THRESHOLD_KBPS);
        for (int i = 0; i < RECOVER_COUNT - 1; i++) {
            stats = getUsabilityStats(TIME_STAMP_MS, TYPE_UNKNOWN);
            result = mScorer.generateScoreResult(mMockWifiInfo,
                    stats, TIME_STAMP_MS + (i + 2) * THREE_SECONDS_MS, true);
            assertFalse(result.isWifiUsable());
        }
        stats = getUsabilityStats(TIME_STAMP_MS, TYPE_UNKNOWN);
        result = mScorer.generateScoreResult(mMockWifiInfo,
                stats, TIME_STAMP_MS + (RECOVER_COUNT + 2) * THREE_SECONDS_MS, true);
        assertTrue(result.isWifiUsable());
    }

    @Test
    public void generateScoreResult_dataStallVoip_wifiUnusable_thenRecoverWithVoipOff() {
        when(mMockHelper.isWifiVoipOn(any(WifiVoipDetector.class))).thenReturn(true);
        WifiUsabilityStatsEntry stats = getUsabilityStats(TIME_STAMP_MS,
                TYPE_DATA_STALL_BAD_TX_VOIP);
        ConnectedScoreResult result = mScorer.generateScoreResult(mMockWifiInfo,
                stats, TIME_STAMP_MS, true);
        assertFalse(result.isWifiUsable());

        when(mMockHelper.adjustScore(anyInt(), anyBoolean(), anyInt(), anyInt(),
                    any(ScoringParams.class))).thenReturn(MlConnectedScorer2.RECOVER_SCORE);
        when(mMockHelper.isWifiVoipOn(any(WifiVoipDetector.class))).thenReturn(false);
        stats = getUsabilityStats(TIME_STAMP_MS, TYPE_UNKNOWN);
        for (int i = 0; i < RECOVER_COUNT - 1; i++) {
            result = mScorer.generateScoreResult(mMockWifiInfo,
                    stats, TIME_STAMP_MS + (i + 2) * THREE_SECONDS_MS, true);
            assertFalse(result.isWifiUsable());
        }
        result = mScorer.generateScoreResult(mMockWifiInfo,
                stats, TIME_STAMP_MS + (RECOVER_COUNT + 2) * THREE_SECONDS_MS, true);
        assertTrue(result.isWifiUsable());
    }

    @Test
    public void generateScoreResult_dataStallBadTx_wifiAlwaysUnusable() {
        WifiUsabilityStatsEntry stats = getUsabilityStats(TIME_STAMP_MS,
                TYPE_DATA_STALL_BAD_TX_VOIP);
        ConnectedScoreResult result = mScorer.generateScoreResult(mMockWifiInfo,
                stats, TIME_STAMP_MS, true);
        assertFalse(result.isWifiUsable());

        for (int i = 1; i < 20; i++) {
            stats = getUsabilityStats(TIME_STAMP_MS, TYPE_UNKNOWN);
            result = mScorer.generateScoreResult(mMockWifiInfo,
                    stats, TIME_STAMP_MS + i * THREE_SECONDS_MS, true);
            assertFalse(result.isWifiUsable());
        }
    }

    @Test
    public void generateScoreResult_dataStallTxWithoutRx_wifiUnusable() {
        WifiUsabilityStatsEntry stats = getUsabilityStats(TIME_STAMP_MS,
                TYPE_DATA_STALL_TX_WITHOUT_RX_VOIP);
        ConnectedScoreResult result = mScorer.generateScoreResult(mMockWifiInfo,
                stats, TIME_STAMP_MS, true);

        assertFalse(result.isWifiUsable());
    }

    @Test
    public void generateScoreResult_dataStallBoth_wifiUnusable() {
        WifiUsabilityStatsEntry stats = getUsabilityStats(TIME_STAMP_MS, TYPE_DATA_STALL_BOTH_VOIP);
        ConnectedScoreResult result = mScorer.generateScoreResult(mMockWifiInfo,
                stats, TIME_STAMP_MS, true);

        assertFalse(result.isWifiUsable());
    }


    @Test
    public void generateScoreResult_dataStallTxWithoutRx_wifiUnusableThenUsable() {
        WifiUsabilityStatsEntry stats = getUsabilityStats(TIME_STAMP_MS,
                TYPE_DATA_STALL_TX_WITHOUT_RX_VOIP);
        ConnectedScoreResult result = mScorer.generateScoreResult(mMockWifiInfo,
                stats, TIME_STAMP_MS, true);
        assertFalse(result.isWifiUsable());

        // Test that the WiFi is usable after a data stall if it is not the same BSSID and frequency
        when(mMockHelper.isSameBssidAndFreq(any(), anyInt(), any(WifiInfo.class)))
                .thenReturn(false);
        stats = getUsabilityStats(TIME_STAMP_MS, TYPE_UNKNOWN);
        result = mScorer.generateScoreResult(mMockWifiInfo,
                stats, TIME_STAMP_MS + THREE_SECONDS_MS, true);
        assertTrue(result.isWifiUsable());
    }

    @Test
    public void generateScoreResult_triggerScan() {
        when(mMockWifiGlobals.getWifiLowConnectedScoreThresholdToTriggerScanForMbb())
                .thenReturn(EXIT_SCORE + 5);
        when(mMockHelper.adjustScore(anyInt(), anyBoolean(), anyInt(), anyInt(),
                any(ScoringParams.class))).thenReturn(EXIT_SCORE + 1);
        ConnectedScoreResult scoreResult =
                mScorer.generateScoreResult(
                        mMockWifiInfo, getUsabilityStats(TIME_STAMP_MS), TIME_STAMP_MS, true);

        assertEquals(scoreResult.adjustedScore(), EXIT_SCORE + 1);
        assertTrue(scoreResult.isWifiUsable());
        assertTrue(scoreResult.shouldTriggerScan());
        assertFalse(scoreResult.shouldCheckNud());
        assertFalse(scoreResult.shouldBlockBssid());
    }

    @Test
    public void generateScoreResult_notTriggerScan() {
        when(mMockWifiGlobals.getWifiLowConnectedScoreThresholdToTriggerScanForMbb())
                .thenReturn(EXIT_SCORE + 5);
        when(mMockHelper.adjustScore(anyInt(), anyBoolean(), anyInt(), anyInt(),
                any(ScoringParams.class))).thenReturn(EXIT_SCORE + 5);
        ConnectedScoreResult scoreResult =
                mScorer.generateScoreResult(
                        mMockWifiInfo, getUsabilityStats(TIME_STAMP_MS), TIME_STAMP_MS, true);

        assertEquals(scoreResult.adjustedScore(), EXIT_SCORE + 5);
        assertTrue(scoreResult.isWifiUsable());
        assertFalse(scoreResult.shouldTriggerScan());
        assertFalse(scoreResult.shouldCheckNud());
        assertFalse(scoreResult.shouldBlockBssid());
    }

    @Test
    public void generateScoreResult_triggerNud() {
        when(mMockWifiGlobals.getWifiLowConnectedScoreThresholdToTriggerScanForMbb())
                .thenReturn(EXIT_SCORE + 5);
        when(mMockHelper.adjustScore(anyInt(), anyBoolean(), anyInt(), anyInt(),
                any(ScoringParams.class))).thenReturn(NUD_CHECK_SCORE - 1);
        ConnectedScoreResult scoreResult =
                mScorer.generateScoreResult(
                        mMockWifiInfo, getUsabilityStats(TIME_STAMP_MS), TIME_STAMP_MS, true);

        assertEquals(scoreResult.adjustedScore(), NUD_CHECK_SCORE - 1);
        assertFalse(scoreResult.isWifiUsable());
        assertTrue(scoreResult.shouldTriggerScan());
        assertTrue(scoreResult.shouldCheckNud());
        assertTrue(scoreResult.shouldBlockBssid());
    }

        @Test
    public void generateScoreResult_notTriggerNud() {
        when(mMockWifiGlobals.getWifiLowConnectedScoreThresholdToTriggerScanForMbb())
                .thenReturn(EXIT_SCORE + 5);
        when(mMockHelper.adjustScore(anyInt(), anyBoolean(), anyInt(), anyInt(),
                any(ScoringParams.class))).thenReturn(NUD_CHECK_SCORE);
        ConnectedScoreResult scoreResult =
                mScorer.generateScoreResult(
                        mMockWifiInfo, getUsabilityStats(TIME_STAMP_MS), TIME_STAMP_MS, true);

        assertEquals(scoreResult.adjustedScore(), NUD_CHECK_SCORE);
        assertFalse(scoreResult.isWifiUsable());
        assertTrue(scoreResult.shouldTriggerScan());
        assertFalse(scoreResult.shouldCheckNud());
        assertTrue(scoreResult.shouldBlockBssid());
    }

    @Test
    public void generateScoreResult_blockBssidByDataStallOnlyOncePerConnection() {
        WifiUsabilityStatsEntry stats = getUsabilityStats(TIME_STAMP_MS,
                TYPE_DATA_STALL_BAD_TX_VOIP);

        // First data stall evaluation: shouldBlockBssid is true
        ConnectedScoreResult result1 = mScorer.generateScoreResult(mMockWifiInfo,
                stats, TIME_STAMP_MS, true);
        assertFalse(result1.isWifiUsable());
        assertTrue(result1.shouldBlockBssid());

        // Second data stall evaluation: shouldBlockBssid is false (already blocked)
        ConnectedScoreResult result2 = mScorer.generateScoreResult(mMockWifiInfo,
                stats, TIME_STAMP_MS + THREE_SECONDS_MS, true);
        assertFalse(result2.isWifiUsable());
        assertFalse(result2.shouldBlockBssid());

        // Reset the connection (e.g. roaming or disconnect)
        mScorer.reset();

        // Third data stall evaluation after reset: shouldBlockBssid is true again!
        ConnectedScoreResult result3 = mScorer.generateScoreResult(mMockWifiInfo,
                stats, TIME_STAMP_MS + THREE_SECONDS_MS * 2, true);
        assertFalse(result3.isWifiUsable());
        assertTrue(result3.shouldBlockBssid());
    }

    @Test
    public void generateScoreResult_blockBssidByLowScoreOnlyOncePerConnection() {
        WifiUsabilityStatsEntry stats = getUsabilityStats(TIME_STAMP_MS,
                TYPE_UNKNOWN);
        when(mMockHelper.adjustScore(anyInt(), anyBoolean(), anyInt(), anyInt(),
                any(ScoringParams.class))).thenReturn(EXIT_SCORE - 1);

        // First data stall evaluation: shouldBlockBssid is true
        ConnectedScoreResult result1 = mScorer.generateScoreResult(mMockWifiInfo,
                stats, TIME_STAMP_MS, true);
        assertFalse(result1.isWifiUsable());
        assertTrue(result1.shouldBlockBssid());

        // Second data stall evaluation: shouldBlockBssid is false (already blocked)
        ConnectedScoreResult result2 = mScorer.generateScoreResult(mMockWifiInfo,
                stats, TIME_STAMP_MS + THREE_SECONDS_MS, true);
        assertFalse(result2.isWifiUsable());
        assertFalse(result2.shouldBlockBssid());

        // Reset the connection (e.g. roaming or disconnect)
        mScorer.reset();

        // Third data stall evaluation after reset: shouldBlockBssid is true again!
        ConnectedScoreResult result3 = mScorer.generateScoreResult(mMockWifiInfo,
                stats, TIME_STAMP_MS + THREE_SECONDS_MS * 2, true);
        assertFalse(result3.isWifiUsable());
        assertTrue(result3.shouldBlockBssid());
    }

    @Test
    public void generateScoreResult_setsScorerName() {
        ConnectedScoreResult scoreResult =
                mScorer.generateScoreResult(
                        mMockWifiInfo, getUsabilityStats(TIME_STAMP_MS), TIME_STAMP_MS, true);

        assertEquals(scoreResult.scorerName(), MlConnectedScorer2.TAG);
    }

    @Test
    public void generateScoreResult_setsScorerType() {
        ConnectedScoreResult scoreResult =
                mScorer.generateScoreResult(
                        mMockWifiInfo, getUsabilityStats(TIME_STAMP_MS), TIME_STAMP_MS, true);

        assertEquals(scoreResult.scorerType(), SCORER_TYPE_ML);
    }

    private WifiUsabilityStatsEntry getUsabilityStats(long timeStampMs) {
        return getUsabilityStats(timeStampMs, TYPE_UNKNOWN);
    }

    private WifiUsabilityStatsEntry getUsabilityStats(long timeStampMs, int statusDataStall) {
        return new WifiUsabilityStatsEntry(
                timeStampMs, // long timeStampMillis
                TEST_RSSI, // int rssi
                998, // int linkSpeedMbps
                50, // long totalTxSuccess
                0, // long totalTxRetries
                0, // long totalTxBad
                50, // long totalRxSuccess
                1234567L, // long totalRadioOnTimeMillis
                1000L, // long totalRadioTxTimeMillis
                1000L, // long totalRadioRxTimeMillis
                1000L, // long totalScanTimeMillis
                0, // long totalNanScanTimeMillis
                0, // long totalBackgroundScanTimeMillis
                0, // long totalRoamScanTimeMillis
                0, // long totalPnoScanTimeMillis
                0, // long totalHotspot2ScanTimeMillis
                0, // long totalCcaBusyFreqTimeMillis
                0, // long totalRadioOnFreqTimeMillis
                0, // long totalBeaconRx
                0, // @ProbeStatus int probeStatusSinceLastUpdate
                0, // int probeElapsedTimeSinceLastUpdateMillis
                0, // int probeMcsRateSinceLastUpdate
                100, // int rxLinkSpeedMbps
                0, //int timeSliceDutyCycleInPercent,
                new ContentionTimeStats[0], //ContentionTimeStats[] contentionTimeStats,
                new RateStats[0], //RateStats[] rateStats,
                new RadioStats[0], //RadioStats[] radiostats,
                0, //int channelUtilizationRatio,
                true, // boolean isThroughputSufficient
                true, // boolean isWifiScoringEnabled
                true, // boolean isCellularDataAvailable
                0, // @NetworkType int cellularDataNetworkType
                0, // int cellularSignalStrengthDbm
                0, // int cellularSignalStrengthDb,
                false, // boolean isSameRegisteredCell
                new SparseArray<>(), // SparseArray<LinkStats> linkStats
                0, // int wifiLinkCount
                0, // @WifiManager.MloMode int mloMode
                0, //long txTransmittedBytes,
                0, // long rxTransmittedBytes,
                0, // int labelBadEventCount,
                0, //int wifiFrameworkState,
                0, // int isNetworkCapabilitiesDownstreamSufficient,
                0, //int isNetworkCapabilitiesUpstreamSufficient,
                0, //int isThroughputPredictorDownstreamSufficient,
                0, //int isThroughputPredictorUpstreamSufficient,
                false, // boolean isBluetoothConnected,
                0, // int uwbAdapterState,
                false, // boolean isLowLatencyActivated,
                0, // int maxSupportedTxLinkSpeed,
                0, //int maxSupportedRxLinkSpeed,
                0, // int voipMode,
                0, // int threadDeviceRole,
                statusDataStall, // int statusDataStall,
                0, //int internalScore,
                0); // int internalScorerType
    }
}