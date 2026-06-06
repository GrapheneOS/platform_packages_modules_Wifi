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

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.Collections;

/**
 * Unit tests for {@link com.android.server.wifi.WifiChipStats}.
 */
public class WifiChipStatsTest {

    @Test
    public void testWifiChipStatsConstructionAndToString() {
        // Test CoreRadioStats
        WifiChipStats.CoreRadioStats coreRadioStats = new WifiChipStats.CoreRadioStats(
                0, 100, 20, 30, 2, new int[]{10, 20});
        assertEquals(0, coreRadioStats.coreIndex);
        assertEquals(100, coreRadioStats.radioOnTimeMs);
        assertTrue(coreRadioStats.toString().contains("coreIndex=0"));

        // Test RateInfo
        WifiChipStats.RateInfo rateInfo = new WifiChipStats.RateInfo(1, 2, 3, 4, 5);
        assertEquals(1, rateInfo.rateIndex);
        assertEquals(5, rateInfo.count);
        assertTrue(rateInfo.toString().contains("idx=1"));

        // Test TxRateStats
        WifiChipStats.TxRateStats txRateStats = new WifiChipStats.TxRateStats(
                0, Collections.singletonList(rateInfo));
        assertEquals(0, txRateStats.coreIndex);
        assertEquals(1, txRateStats.rates.size());
        assertTrue(txRateStats.toString().contains("coreIndex=0"));

        // Test RxRateStats
        WifiChipStats.RxRateStats rxRateStats = new WifiChipStats.RxRateStats(
                0, Collections.singletonList(rateInfo));
        assertEquals(0, rxRateStats.coreIndex);
        assertEquals(1, rxRateStats.rates.size());
        assertTrue(rxRateStats.toString().contains("coreIndex=0"));

        // Test ChipPowerState
        WifiChipStats.ChipPowerState chipPowerState = new WifiChipStats.ChipPowerState(
                1000, 2, new int[]{100, 200});
        assertEquals(1000, chipPowerState.wlanPwrOnTimeMs);
        assertEquals(2, chipPowerState.sleepLevelsNum);
        assertTrue(chipPowerState.toString().contains("onTimeMs=1000"));

        // Test WifiChipStats factory and top-level toString
        WifiChipStats wifiChipStatsNew = WifiChipStats.makeWifiChipStats(
                WifiChipStats.STATS_SOURCE_NEW_POWER_STATS,
                1,
                new WifiChipStats.CoreRadioStats[]{coreRadioStats},
                new WifiChipStats.TxRateStats[]{txRateStats},
                new WifiChipStats.RxRateStats[]{rxRateStats},
                chipPowerState);
        assertEquals(WifiChipStats.STATS_SOURCE_NEW_POWER_STATS, wifiChipStatsNew.statsSource);
        assertEquals(1, wifiChipStatsNew.numWifiCore);
        assertEquals(coreRadioStats, wifiChipStatsNew.coreStats[0]);
        assertEquals(txRateStats, wifiChipStatsNew.txRateStats[0]);
        assertEquals(rxRateStats, wifiChipStatsNew.rxRateStats[0]);
        assertEquals(chipPowerState, wifiChipStatsNew.chipPowerState);
        assertTrue(wifiChipStatsNew.toString().contains("numWifiCore=1"));

        // Test toVerboseString
        String verboseStr = wifiChipStatsNew.toVerboseString();
        assertTrue(verboseStr.contains("Wi-Fi Power Stats:"));
        assertTrue(verboseStr.contains("Number of Wi-Fi Cores: 1"));
        assertTrue(verboseStr.contains("Core Radio Usage Statistics:"));
        assertTrue(verboseStr.contains("Core [0]:"));
        assertTrue(verboseStr.contains("Radio On Time: 100 ms"));
        assertTrue(verboseStr.contains("TX Time:       20 ms"));
        assertTrue(verboseStr.contains("RX Time:       30 ms"));
        assertTrue(verboseStr.contains("TX Rate Statistics:"));
        assertTrue(verboseStr.contains("RX Rate Statistics:"));
        assertTrue(verboseStr.contains("Rate index 1 [6 GHz, 160 MHz, NSS5]: count 5"));
        assertTrue(verboseStr.contains("Overall Chip Power State:"));
        assertTrue(verboseStr.contains("Total Power-on Time: 1000 ms"));
        assertTrue(verboseStr.contains("Sleep Level Durations: [100, 200] ms"));
    }
}
