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

package com.android.server.wifi;

import static com.google.common.truth.Truth.assertThat;
import static com.android.server.wifi.WifiDataStallHelper.DEFAULT_CCA_LEVEL_2G;
import static com.android.server.wifi.WifiDataStallHelper.DEFAULT_CCA_LEVEL_ABOVE_2G;
import static com.android.server.wifi.util.InformationElementUtil.BssLoad.CHANNEL_UTILIZATION_SCALE;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import androidx.test.filters.SmallTest;

import com.android.server.wifi.WifiDataStall.LinkLayerStatsDeltas;
import com.android.server.wifi.WifiDataStall.Throughput;
import com.android.server.wifi.proto.nano.WifiMetricsProto.WifiIsUnusableEvent;
import com.android.server.wifi.util.InformationElementUtil.BssLoad;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

/**
 * Unit tests for {@link com.android.server.wifi.WifiDataStallHelper}.
 */
@SmallTest
public class WifiDataStallHelperTest extends WifiBaseTest {
    private static final String TAG = "WifiDataStallHelperTest";

    @Mock private DeviceConfigFacade mMockDeviceConfigFacade;
    @Mock private WifiChannelUtilization mMockWifiChannelUtilization;

    private WifiDataStallHelper mWifiDataStallHelper;

    private static final int TEST_TX_PKT_PER_SECOND_THR = 10;
    private static final int TEST_RX_PKT_PER_SECOND_THR = 10;
    private static final int FREQUENCY_24GHZ = 2412;
    private static final int FREQUENCY_5GHZ = 5220;

    @Before
    public void setUp() throws Exception {
        MockitoAnnotations.initMocks(this);
        when(mMockDeviceConfigFacade.getTxPktPerSecondThr()).thenReturn(TEST_TX_PKT_PER_SECOND_THR);
        when(mMockDeviceConfigFacade.getRxPktPerSecondThr()).thenReturn(TEST_RX_PKT_PER_SECOND_THR);
        mWifiDataStallHelper = new WifiDataStallHelper(mMockDeviceConfigFacade);
    }

    private WifiLinkLayerStats createTestStats(long base, long timeStamp) {
        WifiLinkLayerStats stats = new WifiLinkLayerStats();
        stats.txmpdu_be = base + 1;
        stats.txmpdu_bk = base + 2;
        stats.txmpdu_vi = base + 3;
        stats.txmpdu_vo = base + 4;
        stats.retries_be = base + 5;
        stats.retries_bk = base + 6;
        stats.retries_vi = base + 7;
        stats.retries_vo = base + 8;
        stats.lostmpdu_be = base + 9;
        stats.lostmpdu_bk = base + 10;
        stats.lostmpdu_vi = base + 11;
        stats.lostmpdu_vo = base + 12;
        stats.rxmpdu_be = base + 13;
        stats.rxmpdu_bk = base + 14;
        stats.rxmpdu_vi = base + 15;
        stats.rxmpdu_vo = base + 16;
        stats.timeStampInMs = timeStamp;
        return stats;
    }

    @Test
    public void getLinkLayerStatsDeltas_calculatesCorrectDeltas() {
        WifiLinkLayerStats oldStats = createTestStats(100, 1000);
        WifiLinkLayerStats newStats = createTestStats(150, 3000);

        LinkLayerStatsDeltas deltas =
                mWifiDataStallHelper.getLinkLayerStatsDeltas(oldStats, newStats);

        long expectedDeltaPerCategory = 50 * 4; // Each of 4 categories increases by 50

        assertThat(deltas.getTxSuccessDelta()).isEqualTo(expectedDeltaPerCategory);
        assertThat(deltas.getTxRetriesDelta()).isEqualTo(expectedDeltaPerCategory);
        assertThat(deltas.getTxBadDelta()).isEqualTo(expectedDeltaPerCategory);
        assertThat(deltas.getRxSuccessDelta()).isEqualTo(expectedDeltaPerCategory);
        assertThat(deltas.getTimeStampDeltaMs()).isEqualTo(2000);
    }

    @Test
    public void getLinkLayerStatsDeltas_zeroDeltas() {
        WifiLinkLayerStats stats = createTestStats(100, 1000);

        LinkLayerStatsDeltas deltas = mWifiDataStallHelper.getLinkLayerStatsDeltas(stats, stats);

        assertThat(deltas.getTxSuccessDelta()).isEqualTo(0);
        assertThat(deltas.getTxRetriesDelta()).isEqualTo(0);
        assertThat(deltas.getTxBadDelta()).isEqualTo(0);
        assertThat(deltas.getRxSuccessDelta()).isEqualTo(0);
        assertThat(deltas.getTimeStampDeltaMs()).isEqualTo(0);
    }

    @Test
    public void getCcaLevel_validUtilizationRatio() {
        WifiLinkLayerStats newStats = createTestStats(100, 1000);
        int expectedCcaLevel = 50;
        when(mMockWifiChannelUtilization.getUtilizationRatio(FREQUENCY_5GHZ))
                .thenReturn(expectedCcaLevel);

        int ccaLevel = mWifiDataStallHelper.getCcaLevel(mMockWifiChannelUtilization, newStats,
                FREQUENCY_5GHZ);

        assertThat(ccaLevel).isEqualTo(expectedCcaLevel);
        verify(mMockWifiChannelUtilization).refreshChannelStatsAndChannelUtilization(newStats,
                FREQUENCY_5GHZ);
    }

    @Test
    public void getCcaLevel_invalidUtilizationRatio_2G() {
        WifiLinkLayerStats newStats = createTestStats(100, 1000);
        when(mMockWifiChannelUtilization.getUtilizationRatio(FREQUENCY_24GHZ))
                .thenReturn(BssLoad.INVALID);

        int ccaLevel = mWifiDataStallHelper.getCcaLevel(mMockWifiChannelUtilization, newStats,
                FREQUENCY_24GHZ);

        assertThat(ccaLevel).isEqualTo(DEFAULT_CCA_LEVEL_2G);
        verify(mMockWifiChannelUtilization).refreshChannelStatsAndChannelUtilization(newStats,
                FREQUENCY_24GHZ);
    }

    @Test
    public void getCcaLevel_invalidUtilizationRatio_5G() {
        WifiLinkLayerStats newStats = createTestStats(100, 1000);
        when(mMockWifiChannelUtilization.getUtilizationRatio(FREQUENCY_5GHZ))
                .thenReturn(BssLoad.INVALID);

        int ccaLevel = mWifiDataStallHelper.getCcaLevel(mMockWifiChannelUtilization, newStats,
                FREQUENCY_5GHZ);

        assertThat(ccaLevel).isEqualTo(DEFAULT_CCA_LEVEL_ABOVE_2G);
        verify(mMockWifiChannelUtilization).refreshChannelStatsAndChannelUtilization(newStats,
                FREQUENCY_5GHZ);
    }

    @Test
    public void getThroughput_withPer_calculatesCorrectly() {
        int linkSpeedMbps = 100;
        int ccaLevel = 25; // Example CCA level
        int per = 10;    // 10% packet error rate

        // Expected calculation:
        // long tput = (long) 100 * 1000 * (100 - 10) / 100;  => 90000
        // tput = 90000 * (256 - 25) / 256; => 90000 * 231 / 256 => 81210
        int expectedTputKbps = 81210;

        Throughput throughput = mWifiDataStallHelper.getThroughput(linkSpeedMbps, ccaLevel, per);

        assertThat(throughput.getTputKbps()).isEqualTo(expectedTputKbps);
    }

    @Test
    public void getThroughput_withPer_zeroLinkSpeed() {
        Throughput throughput = mWifiDataStallHelper.getThroughput(0, 25, 10);
        assertThat(throughput.getTputKbps()).isEqualTo(0);
    }

    @Test
    public void getThroughput_withPer_maxCca() {
        Throughput throughput =
                mWifiDataStallHelper.getThroughput(100, CHANNEL_UTILIZATION_SCALE, 10);
        assertThat(throughput.getTputKbps()).isEqualTo(0);
    }

    @Test
    public void getThroughput_withPer_100Per() {
        Throughput throughput = mWifiDataStallHelper.getThroughput(100, 25, 100);
        assertThat(throughput.getTputKbps()).isEqualTo(0);
    }

    @Test
    public void getThroughput_withoutPer_calculatesCorrectly() {
        int linkSpeedMbps = 100;
        int ccaLevel = 25;

        // Expected calculation:
        // long tput = (long) 100 * 1000; => 100000
        // tput = 100000 * (256 - 25) / 256; => 100000 * 231 / 256 => 90234
        int expectedTputKbps = 90234;

        Throughput throughput = mWifiDataStallHelper.getThroughput(linkSpeedMbps, ccaLevel);

        assertThat(throughput.getTputKbps()).isEqualTo(expectedTputKbps);
    }

    @Test
    public void getThroughput_withoutPer_zeroLinkSpeed() {
        Throughput throughput = mWifiDataStallHelper.getThroughput(0, 25);
        assertThat(throughput.getTputKbps()).isEqualTo(0);
    }

    @Test
    public void getThroughput_withoutPer_maxCca() {
        Throughput throughput = mWifiDataStallHelper.getThroughput(100, CHANNEL_UTILIZATION_SCALE);
        assertThat(throughput.getTputKbps()).isEqualTo(0);
    }

    @Test
    public void unusableEventTypeToString_returnsCorrectStrings() {
        assertThat(WifiDataStallHelper.unusableEventTypeToString(
                WifiIsUnusableEvent.TYPE_UNKNOWN))
                .isEqualTo("UNKNOWN");
        assertThat(WifiDataStallHelper.unusableEventTypeToString(
                WifiIsUnusableEvent.TYPE_DATA_STALL_BAD_TX_VOIP))
                .isEqualTo("DATA_STALL_BAD_TX_VOIP");
        assertThat(WifiDataStallHelper.unusableEventTypeToString(
                WifiIsUnusableEvent.TYPE_DATA_STALL_TX_WITHOUT_RX_VOIP))
                .isEqualTo("DATA_STALL_TX_WITHOUT_RX_VOIP");
        assertThat(WifiDataStallHelper.unusableEventTypeToString(
                WifiIsUnusableEvent.TYPE_DATA_STALL_BOTH_VOIP))
                .isEqualTo("DATA_STALL_BOTH_VOIP");
        assertThat(WifiDataStallHelper.unusableEventTypeToString(
                WifiIsUnusableEvent.TYPE_DATA_STALL_BAD_TX))
                .isEqualTo("DATA_STALL_BAD_TX");
        assertThat(WifiDataStallHelper.unusableEventTypeToString(
                WifiIsUnusableEvent.TYPE_DATA_STALL_TX_WITHOUT_RX))
                .isEqualTo("DATA_STALL_TX_WITHOUT_RX");
        assertThat(WifiDataStallHelper.unusableEventTypeToString(
                WifiIsUnusableEvent.TYPE_DATA_STALL_BOTH))
                .isEqualTo("DATA_STALL_BOTH");
        assertThat(WifiDataStallHelper.unusableEventTypeToString(
                WifiIsUnusableEvent.TYPE_FIRMWARE_ALERT))
                .isEqualTo("FIRMWARE_ALERT");
        assertThat(WifiDataStallHelper.unusableEventTypeToString(
                WifiIsUnusableEvent.TYPE_IP_REACHABILITY_LOST))
                .isEqualTo("IP_REACHABILITY_LOST");
        assertThat(WifiDataStallHelper.unusableEventTypeToString(999))
                .isEqualTo("UNKNOWN (999)");
    }
}
