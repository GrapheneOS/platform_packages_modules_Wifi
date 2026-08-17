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

import java.util.Arrays;
import java.util.List;

/**
 * WifiChipStats represents a snapshot of Wi-Fi chip statistics,
 * including per-core radio and rate information, and overall chip power state.
 */
public class WifiChipStats {

    /**
     * Represents the support status of getting chip statistics.
     */
    public enum SupportStatus {
        /** Wi-Fi is in disabled state or not powered on. */
        UNKNOWN,
        /** Chip supports getting statistics. */
        SUPPORTED,
        /** Chip does not support getting statistics. */
        NOT_SUPPORTED,
    }

    public static final int STATS_SOURCE_LEGACY = 0;
    public static final int STATS_SOURCE_NEW_POWER_STATS = 1;

    public final int statsSource;

    public final int numWifiCore;
    public final CoreRadioStats[] coreStats;
    public final TxRateStats[] txRateStats;
    public final RxRateStats[] rxRateStats;
    public final ChipPowerState chipPowerState;

    private WifiChipStats(
            int statsSource,
            int numWifiCore,
            CoreRadioStats[] coreStats,
            TxRateStats[] txRateStats, RxRateStats[] rxRateStats,
            ChipPowerState chipPowerState
    ) {
        this.statsSource = statsSource;
        this.numWifiCore = numWifiCore;
        this.coreStats = coreStats;
        this.txRateStats = txRateStats;
        this.rxRateStats = rxRateStats;
        this.chipPowerState = chipPowerState;
    }

    /**
     * Factory method to create a new, immutable instance of WifiChipStats.
     *
     * @param numWifiCore The number of Wi-Fi cores reported by the driver.
     * @param coreStats Array of per-core radio usage statistics.
     * @param txRateStats Array of per-core TX rate statistics.
     * @param rxRateStats Array of per-core RX rate statistics.
     * @param chipPowerState Overall chip power and sleep level durations.
     * @return A new {@code WifiChipStats} instance populated with the parsed data.
     */
    public static WifiChipStats makeWifiChipStats(
            int statsSource,
            int numWifiCore,
            CoreRadioStats[] coreStats,
            TxRateStats[] txRateStats, RxRateStats[] rxRateStats,
            ChipPowerState chipPowerState
    ) {
        return new WifiChipStats(statsSource, numWifiCore, coreStats, txRateStats,
                rxRateStats, chipPowerState);
    }

    @Override
    public String toString() {
        return "WifiChipStats{"
                + "statsSource=" + statsSource
                + ", numWifiCore=" + numWifiCore
                + ", coreStats=" + Arrays.toString(coreStats)
                + ", txRateStats=" + Arrays.toString(txRateStats)
                + ", rxRateStats=" + Arrays.toString(rxRateStats)
                + ", chipPowerState=" + chipPowerState
                + '}';
    }

    /**
     * Formats the chip statistics into a clean and user-friendly string.
     */
    public String toVerboseString() {
        StringBuilder sb = new StringBuilder();
        sb.append("Wi-Fi Power Stats:\n");
        sb.append("  Number of Wi-Fi Cores: ").append(numWifiCore).append("\n");

        if (coreStats != null && coreStats.length > 0) {
            sb.append("  Core Radio Usage Statistics:\n");
            for (CoreRadioStats core : coreStats) {
                if (core == null) continue;
                sb.append("    Core [").append(core.coreIndex).append("]:\n");
                sb.append("      Radio On Time: ").append(core.radioOnTimeMs).append(" ms\n");
                sb.append("      TX Time:       ").append(core.txTimeMs).append(" ms\n");
                sb.append("      RX Time:       ").append(core.rxTimeMs).append(" ms\n");
                sb.append("      RX Idle/Listening Levels: ")
                        .append(core.rxListeningLevelsNum).append("\n");
                sb.append("      RX Idle/Listening Durations: ");
                if (core.rxListeningTimeMsPerLevels != null) {
                    sb.append(Arrays.toString(core.rxListeningTimeMsPerLevels)).append(" ms\n");
                } else {
                    sb.append("[] ms\n");
                }
            }
        }

        if (txRateStats != null && txRateStats.length > 0) {
            sb.append("  TX Rate Statistics:\n");
            for (TxRateStats coreTx : txRateStats) {
                if (coreTx == null) continue;
                sb.append("    Core [").append(coreTx.coreIndex).append("]:\n");
                if (coreTx.rates == null || coreTx.rates.isEmpty()) {
                    sb.append("      No TX rates reported.\n");
                } else {
                    for (RateInfo rate : coreTx.rates) {
                        sb.append("      - ")
                                .append(describeRateInfo(rate, statsSource)).append("\n");
                    }
                }
            }
        }

        if (rxRateStats != null && rxRateStats.length > 0) {
            sb.append("  RX Rate Statistics:\n");
            for (RxRateStats coreRx : rxRateStats) {
                if (coreRx == null) continue;
                sb.append("    Core [").append(coreRx.coreIndex).append("]:\n");
                if (coreRx.rates == null || coreRx.rates.isEmpty()) {
                    sb.append("      No RX rates reported.\n");
                } else {
                    for (RateInfo rate : coreRx.rates) {
                        sb.append("      - ")
                                .append(describeRateInfo(rate, statsSource)).append("\n");
                    }
                }
            }
        }

        if (chipPowerState != null) {
            sb.append("  Overall Chip Power State:\n");
            sb.append("    Total Power-on Time: ")
                    .append(chipPowerState.wlanPwrOnTimeMs).append(" ms\n");
            sb.append("    Sleep Levels Count:  ")
                    .append(chipPowerState.sleepLevelsNum).append("\n");
            sb.append("    Sleep Level Durations: ");
            if (chipPowerState.sleepTimeMsPerLevels != null) {
                sb.append(Arrays.toString(chipPowerState.sleepTimeMsPerLevels)).append(" ms\n");
            } else {
                sb.append("[] ms\n");
            }
        }

        return sb.toString().trim();
    }

    private static String describeRateInfo(RateInfo rate, int statsSource) {
        if (rate == null) return "null";
        String bandStr = switch (rate.band) {
            case 0 -> "2.4 GHz";
            case 1 -> "5 GHz";
            case 2 -> "6 GHz";
            default -> "Unknown (" + rate.band + ")";
        };
        String bwStr = switch (rate.bw) {
            case 0 -> "20 MHz";
            case 1 -> "40 MHz";
            case 2 -> "80 MHz";
            case 3 -> "160 MHz";
            case 4 -> "320 MHz";
            default -> "Unknown (" + rate.bw + ")";
        };
        String nssStr = "NSS" + (rate.nss + 1);
        String rateDesc;
        if (statsSource == STATS_SOURCE_NEW_POWER_STATS) {
            int preamble = rate.getPreamble();
            int rateIdx = rate.getRateIdx();
            if (preamble == 0) {
                String legacyStr;
                if (rateIdx >= 0 && rateIdx <= 3) {
                    String[] cckRates = {"1", "2", "5.5", "11"};
                    legacyStr = "CCK " + cckRates[rateIdx] + " Mbps";
                } else if (rateIdx >= 4 && rateIdx <= 11) {
                    int[] ofdmRates = {6, 9, 12, 18, 24, 36, 48, 54};
                    legacyStr = "OFDM " + ofdmRates[rateIdx - 4] + " Mbps";
                } else if (rateIdx >= 12 && rateIdx <= 25) {
                    legacyStr = "MCS" + (rateIdx - 12);
                } else {
                    legacyStr = "index " + rateIdx;
                }
                rateDesc = "Rate " + legacyStr;
            } else if (preamble == 1) {
                String cckRate = (rateIdx % 2 == 0)
                        ? String.valueOf(rateIdx / 2)
                        : String.valueOf(rateIdx / 2.0);
                rateDesc = "Rate CCK " + cckRate + " Mbps";
            } else if (preamble == 2) {
                rateDesc = "Rate OFDM " + rateIdx + " Mbps";
            } else if (preamble == 3) {
                rateDesc = "Rate MCS" + rateIdx;
            } else {
                rateDesc = "Rate preamble(" + preamble + ") index " + rateIdx;
            }
        } else {
            rateDesc = "Rate index " + rate.rateIndex;
        }
        return rateDesc
                + " [" + bandStr + ", " + bwStr + ", " + nssStr + "]: count " + rate.count;
    }

    /**
     * This class defines radio statistics for a single Wi-Fi core.
     */
    public static class CoreRadioStats {
        // Radio Stats (per core) parameters
        public final int coreIndex;         // e.g., Main core, Aux core
        public final int radioOnTimeMs;     // Duration the radio is on (unit: ms)
        public final int txTimeMs;          // Duration the radio is in transmit state (unit: ms)
        public final int rxTimeMs;    // Duration the radio is in receiving data state (unit: ms)
        public final int rxListeningLevelsNum; // Number of receiving idle/listening levels
        public final int[] rxListeningTimeMsPerLevels; // Duration in each rx idle/listening
                                                       // state (unit: ms)

        /**
         * Constructor for CoreRadioStats.
         */
        public CoreRadioStats(int coreIndex, int radioOnTimeMs, int txTimeMs, int rxTimeMs,
                                     int rxListeningLevelsNum, int[] rxListeningTimeMsPerLevels) {
            this.coreIndex = coreIndex;
            this.radioOnTimeMs = radioOnTimeMs;
            this.txTimeMs = txTimeMs;
            this.rxTimeMs = rxTimeMs;
            this.rxListeningLevelsNum = rxListeningLevelsNum;
            this.rxListeningTimeMsPerLevels = rxListeningTimeMsPerLevels;
        }

        @Override
        public String toString() {
            return "CoreStats{"
                    + "coreIndex=" + coreIndex
                    + ", radioOnTimeMs=" + radioOnTimeMs
                    + ", txTimeMs=" + txTimeMs
                    + ", rxTimeMs=" + rxTimeMs
                    + ", rxListenLvlNum=" + rxListeningLevelsNum
                    + ", rxListenLvlTimeMs=" + Arrays.toString(rxListeningTimeMsPerLevels)
                    + '}';
        }
    }

    /**
     * This class defines the detailed information for a single transmit or receive data rate.
     */
    public static class RateInfo {
        /**
         * Packed rate index representing both preamble and rate code/MCS index.
         * Bits [31:16] Preamble information. 0: Legacy, 1: CCK, 2: OFDM, 3: HT/VHT/HE/EHT.
         * Bits [15:0] When preamble != 0: OFDM/CCK rate code as per IEEE std (CCK in 0.5 Mbps,
         * OFDM in Mbps); HT/VHT/HE/EHT: MCS index. When preamble == 0: legacy index (0..25).
         */
        public final int rateIndex;
        public final int band;      // Operating band (0: 2.4 GHz, 1: 5 GHz, 2: 6 GHz)
        public final int bw;        // Bandwidth (0: 20 MHz, 1: 40 MHz, 2: 80 MHz, etc.)
        public final int nss;       // Number of spatial streams (0: NSS1, 1: NSS2, etc.)
        public final int count;     // Number of frames (or packets) transmitted or received
                                    // using this specific rate combination.

        /**
         * Constructor for RateInfo.
         */
        public RateInfo(int rateIndex, int band, int bw, int nss, int count) {
            this.rateIndex = rateIndex;
            this.band = band;
            this.bw = bw;
            this.nss = nss;
            this.count = count;
        }

        /**
         * Returns the preamble type (upper 16 bits of {@link #rateIndex}).
         * 0: Legacy, 1: CCK, 2: OFDM, 3: HT/VHT/HE/EHT.
         */
        public int getPreamble() {
            return (rateIndex >>> 16) & 0xFFFF;
        }

        /**
         * Returns the rate code or MCS index (lower 16 bits of {@link #rateIndex}).
         * When preamble != 0: OFDM/CCK rate code as per IEEE std (CCK in 0.5 Mbps,
         * OFDM in Mbps) or HT/VHT/HE/EHT MCS index. When preamble == 0: legacy index (0..25).
         */
        public int getRateIdx() {
            return rateIndex & 0xFFFF;
        }

        @Override
        public String toString() {
            return "RateInfo{idx=" + getRateIdx()
                    + ", preamble=" + getPreamble()
                    + ", band=" + band
                    + ", bw=" + bw
                    + ", nss=" + nss
                    + ", count=" + count
                    + '}';
        }
    }

    /**
     * TX rate statistics for a single Wi-Fi core.
     */
    public static class TxRateStats {
        public final int coreIndex;
        public final List<RateInfo> rates;

        public TxRateStats(int coreIndex, List<RateInfo> rates) {
            this.coreIndex = coreIndex;
            this.rates = rates;
        }

        @Override
        public String toString() {
            return "TxRateStats{"
                    + "coreIndex=" + coreIndex
                    + ", rates=" + rates
                    + '}';
        }
    }

    /**
     * RX rate statistics for a single Wi-Fi core.
     */
    public static class RxRateStats {
        public final int coreIndex;
        public final List<RateInfo> rates;

        public RxRateStats(int coreIndex, List<RateInfo> rates) {
            this.coreIndex = coreIndex;
            this.rates = rates;
        }

        @Override
        public String toString() {
            return "RxRateStats{"
                    + "coreIndex=" + coreIndex
                    + ", rates=" + rates
                    + '}';
        }
    }

    /**
     * This class defines the overall power state parameters for the Wi-Fi chip.
     */
    public static class ChipPowerState {
        public final int wlanPwrOnTimeMs;        // Total time the chip is powered on (unit: ms)
        public final int sleepLevelsNum;        // The number of sleep levels
        public final int[] sleepTimeMsPerLevels; // Total time in each sleep level (unit: ms)

        /**
         * Constructor for ChipPowerState.
         */
        public ChipPowerState(int wlanPwrOnTimeMs, int sleepLevelsNum, int[] sleepTimeMsPerLevels) {
            this.wlanPwrOnTimeMs = wlanPwrOnTimeMs;
            this.sleepLevelsNum = sleepLevelsNum;
            this.sleepTimeMsPerLevels = sleepTimeMsPerLevels;
        }

        @Override
        public String toString() {
            return "ChipPowerState{onTimeMs=" + wlanPwrOnTimeMs
                    + ", sleepLvlNum=" + sleepLevelsNum
                    + ", sleepTimeMs=" + Arrays.toString(sleepTimeMsPerLevels)
                    + '}';
        }
    }
}

