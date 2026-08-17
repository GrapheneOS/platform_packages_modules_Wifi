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

import java.util.Arrays;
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
        assertTrue(verboseStr.contains("Rate CCK 2 Mbps [6 GHz, 160 MHz, NSS5]: count 5"));
        assertTrue(verboseStr.contains("Overall Chip Power State:"));
        assertTrue(verboseStr.contains("Total Power-on Time: 1000 ms"));
        assertTrue(verboseStr.contains("Sleep Level Durations: [100, 200] ms"));

        // Test toVerboseString with legacy stats source
        WifiChipStats wifiChipStatsLegacy = WifiChipStats.makeWifiChipStats(
                WifiChipStats.STATS_SOURCE_LEGACY,
                1,
                new WifiChipStats.CoreRadioStats[]{coreRadioStats},
                new WifiChipStats.TxRateStats[]{txRateStats},
                new WifiChipStats.RxRateStats[]{rxRateStats},
                chipPowerState);
        String legacyVerboseStr = wifiChipStatsLegacy.toVerboseString();
        assertTrue(legacyVerboseStr.contains("Rate index 1 [6 GHz, 160 MHz, NSS5]: count 5"));
    }

    @Test
    public void testRateInfoPreambleAndRateIdx() {
        // Test when preamble = 0 (legacy enum mode in new power stats)
        WifiChipStats.RateInfo legacyModeRate = new WifiChipStats.RateInfo(12, 1, 2, 1, 100);
        assertEquals(0, legacyModeRate.getPreamble());
        assertEquals(12, legacyModeRate.getRateIdx());
        assertTrue(legacyModeRate.toString().contains("idx=12"));

        // Test packed preamble and rate index: preamble=3 (MCS for HT/VHT/HE/EHT),
        // rateIdx=11 (MCS11)
        int packedMcsIdx = (3 << 16) | 11;
        WifiChipStats.RateInfo mcsRate = new WifiChipStats.RateInfo(packedMcsIdx, 2, 3, 3, 500);
        assertEquals(3, mcsRate.getPreamble());
        assertEquals(11, mcsRate.getRateIdx());

        // Test CCK (preamble=1, rateIdx=11 -> 5.5 Mbps)
        WifiChipStats.RateInfo cckRate = new WifiChipStats.RateInfo((1 << 16) | 11, 0, 0, 0, 10);
        // Test OFDM (preamble=2, rateIdx=54 -> 54 Mbps)
        WifiChipStats.RateInfo ofdmRate = new WifiChipStats.RateInfo((2 << 16) | 54, 1, 0, 0, 20);

        WifiChipStats stats = WifiChipStats.makeWifiChipStats(
                WifiChipStats.STATS_SOURCE_NEW_POWER_STATS,
                1,
                new WifiChipStats.CoreRadioStats[0],
                new WifiChipStats.TxRateStats[]{
                        new WifiChipStats.TxRateStats(
                                0,
                                Arrays.asList(mcsRate, cckRate, ofdmRate, legacyModeRate))
                },
                new WifiChipStats.RxRateStats[0],
                new WifiChipStats.ChipPowerState(0, 0, new int[0]));
        String verboseStr = stats.toVerboseString();
        assertTrue(verboseStr.contains("Rate MCS11 [6 GHz, 160 MHz, NSS4]: count 500"));
        assertTrue(verboseStr.contains("Rate CCK 5.5 Mbps [2.4 GHz, 20 MHz, NSS1]: count 10"));
        assertTrue(verboseStr.contains("Rate OFDM 54 Mbps [5 GHz, 20 MHz, NSS1]: count 20"));
        assertTrue(verboseStr.contains("Rate MCS0 [5 GHz, 80 MHz, NSS2]: count 100"));
    }
}
