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

import static com.android.server.wifi.ml_connected_scorer2.Constants.POLLING_DELAY_MS;
import static com.android.server.wifi.ml_connected_scorer2.Constants.POLLING_INTERVAL_MS;
import static com.android.server.wifi.ml_connected_scorer2.Flags.SCORE_LOW_RSSI_THR_DBM;

import static org.junit.Assert.assertTrue;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assume.assumeTrue;
import static org.junit.Assume.assumeFalse;
import static org.mockito.Mockito.when;

import android.net.wifi.WifiInfo;
import android.net.wifi.WifiUsabilityStatsEntry;

import androidx.test.filters.SmallTest;

import com.android.server.wifi.ScoringParams;
import com.android.server.wifi.WifiVoipDetector;
import com.android.modules.utils.build.SdkLevel;

import org.junit.Before;
import org.junit.Test;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

/**
 * Unit tests for {@link com.android.server.wifi.ml_connected_scorer2.MlConnectedScorerHelper}.
 */
@SmallTest
public final class MlConnectedScorerHelperTest {
    private static final String TEST_BSSID_1 = "test_bssid_1";
    private static final int TEST_FREQUENCY_1 = 5000;
    private static final String TEST_BSSID_2 = "test_bssid_2";
    private static final int TEST_FREQUENCY_2 = 6000;
    private static final long TIME_STAMP_MS = 1234567L;
    private static final double TEST_TOTAL_TX_BAD_DIFF = 1000;
    private static final double TEST_TOTAL_TX_SUCCESS_DIFF = 2000;
    private MlConnectedScorerHelper mHelper;

    @Mock WifiUsabilityStatsEntry mMockStatsEntry1;
    @Mock WifiUsabilityStatsEntry mMockStatsEntry2;
    @Mock WifiInfo mMockWifiInfo;
    @Mock ScoringParams mMockScoringParams;
    @Mock WifiVoipDetector mMockWifiVoipDetector;

    @Before
    public void setUp() {
        MockitoAnnotations.initMocks(this);
        mHelper = new MlConnectedScorerHelper();
        when(mMockWifiInfo.getBSSID()).thenReturn(TEST_BSSID_1);
        when(mMockWifiInfo.getFrequency()).thenReturn(TEST_FREQUENCY_1);
    }

    @Test
    public void isSameBssidAndFreq_invalidBssid_returnTrue() {
        assertTrue(mHelper.isSameBssidAndFreq(null, TEST_FREQUENCY_1, mMockWifiInfo));
    }

    @Test
    public void isSameBssidAndFreq_invalidFrequency_returnTrue() {
        assertTrue(mHelper.isSameBssidAndFreq(TEST_BSSID_1, -1, mMockWifiInfo));
    }

    @Test
    public void isSameBssidAndFreq_totallySame_returnTrue() {
        assertTrue(mHelper.isSameBssidAndFreq(TEST_BSSID_1, TEST_FREQUENCY_1, mMockWifiInfo));
    }

    @Test
    public void isSameBssidAndFreq_notSameBssid_returnFalse() {
        assertFalse(mHelper.isSameBssidAndFreq(TEST_BSSID_2, TEST_FREQUENCY_1, mMockWifiInfo));
    }

    @Test
    public void isSameBssidAndFreq_notSameFrequency_returnFalse() {
        assertFalse(mHelper.isSameBssidAndFreq(TEST_BSSID_1, TEST_FREQUENCY_2, mMockWifiInfo));
    }

    @Test
    public void isTimeStampGapTooLarge_returnTrue() {
        when(mMockStatsEntry1.getTimeStampMillis()).thenReturn(TIME_STAMP_MS);
        when(mMockStatsEntry2.getTimeStampMillis()).thenReturn(
                TIME_STAMP_MS + POLLING_INTERVAL_MS + POLLING_DELAY_MS + 1);

        assertTrue(mHelper.isTimeStampGapTooLarge(mMockStatsEntry1, mMockStatsEntry2));
    }

    @Test
    public void isTimeStampGapTooLarge_returnFalse1() {
        when(mMockStatsEntry1.getTimeStampMillis()).thenReturn(TIME_STAMP_MS);
        when(mMockStatsEntry2.getTimeStampMillis()).thenReturn(
                TIME_STAMP_MS + POLLING_INTERVAL_MS + POLLING_DELAY_MS);

        assertFalse(mHelper.isTimeStampGapTooLarge(mMockStatsEntry1, mMockStatsEntry2));
    }

    @Test
    public void isTimeStampGapTooLarge_returnFalse2() {
        when(mMockStatsEntry1.getTimeStampMillis()).thenReturn(TIME_STAMP_MS);
        when(mMockStatsEntry2.getTimeStampMillis()).thenReturn(TIME_STAMP_MS + 1);

        assertFalse(mHelper.isTimeStampGapTooLarge(mMockStatsEntry1, mMockStatsEntry2));
    }

    @Test
    public void isLinkQualityBad_lowRssi_returnTrue1() {
        assertTrue(mHelper.isLinkQualityBad(TEST_TOTAL_TX_BAD_DIFF, TEST_TOTAL_TX_SUCCESS_DIFF,
                SCORE_LOW_RSSI_THR_DBM));
    }

    @Test
    public void isLinkQualityBad_lowRssi_returnTrue2() {
        assertTrue(mHelper.isLinkQualityBad(TEST_TOTAL_TX_BAD_DIFF, TEST_TOTAL_TX_SUCCESS_DIFF,
                SCORE_LOW_RSSI_THR_DBM - 1));
    }

    @Test
    public void adjustScore_returnsZeroWhenRssiIsExtremelyLow() {
        int frequency = 5000;
        int exitRssi = -70;
        when(mMockScoringParams.getExitRssi(frequency)).thenReturn(exitRssi);

        // Condition: rssi < exitRssi - 3
        int rssi = exitRssi - 4;
        int initialScore = 50;

        int adjustedScore = mHelper.adjustScore(
                initialScore, true, rssi, frequency, mMockScoringParams);

        // Expecting 0 since it should force a low score for outliers
        assertEquals(0, adjustedScore);
    }

    @Test
    public void adjustScore_returnsMaxScoreWhenNotSameBssidAndFreq() {
        int frequency = 5000;
        int exitRssi = -70;
        when(mMockScoringParams.getExitRssi(frequency)).thenReturn(exitRssi);

        // Ensure RSSI is high enough to bypass the first condition
        int rssi = exitRssi - 3;
        int initialScore = 50;

        int adjustedScore = mHelper.adjustScore(
                initialScore, false, rssi, frequency, mMockScoringParams);

        // Expecting MAX_SCORE since isSameBssidAndFreq is false
        assertEquals((int) Constants.MAX_SCORE, adjustedScore);
    }

    @Test
    public void adjustScore_returnsOriginalScoreWhenConditionsMet() {
        int frequency = 5000;
        int exitRssi = -70;
        when(mMockScoringParams.getExitRssi(frequency)).thenReturn(exitRssi);

        // Ensure RSSI is high enough to bypass the first condition
        int rssi = exitRssi;
        int initialScore = 50;

        int adjustedScore = mHelper.adjustScore(
                initialScore, true, rssi, frequency, mMockScoringParams);

        // Expecting the original score to be returned
        assertEquals(initialScore, adjustedScore);
    }

    @Test
    public void isWifiVoipOn_atLeastV_returnTrue() {
        assumeTrue(SdkLevel.isAtLeastV());
        when(mMockWifiVoipDetector.isWifiVoipOn()).thenReturn(true);
        assertTrue(mHelper.isWifiVoipOn(mMockWifiVoipDetector));
    }

    @Test
    public void isWifiVoipOn_atLeastV_returnFalse() {
        assumeTrue(SdkLevel.isAtLeastV());
        when(mMockWifiVoipDetector.isWifiVoipOn()).thenReturn(false);
        assertFalse(mHelper.isWifiVoipOn(mMockWifiVoipDetector));
    }

    @Test
    public void isWifiVoipOn_notAtLeastV_returnFalse() {
        assumeFalse(SdkLevel.isAtLeastV());
        when(mMockWifiVoipDetector.isWifiVoipOn()).thenReturn(true);
        assertFalse(mHelper.isWifiVoipOn(mMockWifiVoipDetector));
        when(mMockWifiVoipDetector.isWifiVoipOn()).thenReturn(false);
        assertFalse(mHelper.isWifiVoipOn(mMockWifiVoipDetector));
    }
}
