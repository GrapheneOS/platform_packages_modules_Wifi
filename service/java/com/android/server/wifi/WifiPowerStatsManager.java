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

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.util.Log;

import com.android.server.wifi.nl80211.Nl80211Native;
import com.android.wifi.flags.Flags;

import java.io.FileDescriptor;
import java.io.PrintWriter;
import java.nio.BufferUnderflowException;
import java.nio.ByteBuffer;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;

/**
 * WifiPowerStatsManager handles the business logic for retrieving and processing
 * Wi-Fi power consumption statistics using vendor commands.
 * It is responsible for calling the native layer, handling errors, and transforming
 * raw data into the immutable WifiChipStats data model.
 */
public class WifiPowerStatsManager {

    private static final String TAG = "WifiPwrStatsManager";

    private static final int MAX_HISTORY_SIZE = 10;
    private final ArrayDeque<String> mHistoryList = new ArrayDeque<>(MAX_HISTORY_SIZE);
    private static final DateTimeFormatter DATE_TIME_FORMATTER =
            DateTimeFormatter.ofPattern("MM-dd HH:mm:ss.SSS").withZone(ZoneId.systemDefault());

    private final Nl80211Native mNl80211Native;
    private final ActiveModeWarden mActiveModeWarden;
    private boolean mVerboseLoggingEnabled = false;

    /**
     * Enables or disables verbose logging for the WifiPowerStatsManager.
     *
     * @param verbose Whether to enable verbose logging.
     */
    public void enableVerboseLogging(boolean verbose) {
        mVerboseLoggingEnabled = verbose;
    }

    // Cache to store the most recent legacy statistics
    private volatile WifiLinkLayerStats mLatestLinkLayerStats;


    private static final class PwrStatAttribute {
        /* Reserved for INVALID = 0; */
        static final int NUM_WIFI_CORE = 1;
        static final int RADIO_INFO = 2;
        static final int TX_RATE_INFO = 3;
        static final int RX_RATE_INFO = 4;
        static final int CHIP_POWER_STATS = 5;
        /* Reserved for STATS_MAX = 6; */
    }

    private static final int TLV_HEADER_SIZE = 4;
    private static final int POWER_STATS_MAX_NUM_RX_LISTENING_LEVELS = 16;
    private static final int POWER_STATS_MAX_NUM_SLEEP_LEVELS = 4;

    /**
     * Constructs a new WifiPowerStatsManager.
     */
    public WifiPowerStatsManager(Nl80211Native nl80211Native,
            ActiveModeWarden activeModeWarden) {
        this.mNl80211Native = nl80211Native;
        this.mActiveModeWarden = activeModeWarden;
        Log.i(TAG, "WifiPowerStatsManager initialized.");
    }

    /**
     * Retrieves the interface name for fetching power statistics.
     * Prioritizes primary client, then tethered/local-only SoftAP.
     *
     * Note: The driver reports chip-wide statistics across all interfaces
     * regardless of the specific interface used.
     *
     * @return The interface name if found, or null otherwise.
     */
    private String getInterfaceName() {
        String interfaceName = mActiveModeWarden.getPrimaryClientModeManager()
                .getInterfaceName();
        if (interfaceName != null) {
            return interfaceName;
        }

        SoftApManager softApManager = mActiveModeWarden.getTetheredSoftApManager();
        if (softApManager != null) {
            interfaceName = softApManager.getInterfaceName();
            if (interfaceName != null) {
                return interfaceName;
            }
        }
        softApManager = mActiveModeWarden.getLocalOnlySoftApManager();
        if (softApManager != null) {
            interfaceName = softApManager.getInterfaceName();
            if (interfaceName != null) {
                return interfaceName;
            }
        }
        return null;
    }

    /**
     * Executes the vendor command to retrieve Wi-Fi power statistics from the driver.
     *
     * @return An immutable WifiChipStats snapshot upon success, or null on failure.
     */
    public WifiChipStats getWlanPwrStats() {
        String interfaceName = getInterfaceName();

        if (interfaceName == null) {
            Log.e(TAG, "Interface name is null, cannot retrieve power stats.");
            return null;
        }

        if (mNl80211Native == null) {
            Log.e(TAG, "Nl80211Native dependency is null. Cannot proceed.");
            return null;
        }

        WifiChipStats.SupportStatus chipSupportStatus =
                mNl80211Native.isGetChipStatsSupported(interfaceName);
        if (!isPowerStatsApiSupported()
                || chipSupportStatus != WifiChipStats.SupportStatus.SUPPORTED) {
            Log.e(TAG, "Power stats API is not enabled or chip stats not supported, "
                    + "returning empty stats.");
            return WifiChipStats.makeWifiChipStats(
                    WifiChipStats.STATS_SOURCE_NEW_POWER_STATS,
                    0, new WifiChipStats.CoreRadioStats[0],
                    new WifiChipStats.TxRateStats[0], new WifiChipStats.RxRateStats[0],
                    new WifiChipStats.ChipPowerState(0, 0, new int[0]));
        }
        Log.i(TAG, "Executing getWlanPwrStats() via Nl80211poxy for iface: " + interfaceName);

        ByteBuffer rawDataBuffer = mNl80211Native.getWifiChipStats(interfaceName);

        if (rawDataBuffer == null || rawDataBuffer.limit() == 0) {
            Log.e(TAG, "Vendor Command failed or returned empty data for iface: " + interfaceName);
            return null;
        }

        WifiChipStats stats = transformBufferToStats(rawDataBuffer);

        if (stats == null) {
            Log.e(TAG, "Failed to transform/parse power stats data.");
            return null;
        }

        Log.i(TAG, "Successfully retrieved power stats: " + stats);

        return stats;
    }

    public boolean isPowerStatsApiSupported() {
        return Flags.powerStatsApi();
    }

    private void addToHistory(String msg) {
        synchronized (mHistoryList) {
            if (mHistoryList.size() >= MAX_HISTORY_SIZE) {
                mHistoryList.removeFirst();
            }
            String timestamp = DATE_TIME_FORMATTER.format(Instant.now());
            mHistoryList.addLast(timestamp + " " + msg);
        }
    }

    /**
     * Dumps the power statistics history.
     */
    public void dump(FileDescriptor fd, PrintWriter pw, String[] args) {
        pw.println("Dump of WifiPowerStatsManager:");
        pw.println("--- WifiPowerStats History ---");
        synchronized (mHistoryList) {
            for (String log : mHistoryList) {
                pw.println(log);
            }
        }
        pw.println("--- End of WifiPowerStats History ---");
    }

    private WifiChipStats transformBufferToStats(ByteBuffer rawDataBuffer) {
        try {
            rawDataBuffer.order(java.nio.ByteOrder.LITTLE_ENDIAN);
            rawDataBuffer.rewind();
            if (mVerboseLoggingEnabled) {
                Log.d(TAG, "Parsing Vendor Data (Length: " + rawDataBuffer.limit() + " bytes).");
                Log.d(TAG, "transformBufferToStats: limit=" + rawDataBuffer.limit());
                byte[] bytesForDump = new byte[rawDataBuffer.limit()];
                rawDataBuffer.mark();
                rawDataBuffer.get(bytesForDump);
                rawDataBuffer.reset();
                Log.d(TAG, "Raw Data Buffer: "
                        + android.net.wifi.util.HexEncoding.encodeToString(bytesForDump));
            }

            int numWifiCore = 0;

            ByteBuffer radioInfoBuffer = null;
            ByteBuffer txRateInfoBuffer = null;
            ByteBuffer rxRateInfoBuffer = null;
            ByteBuffer chipPowerStatsBuffer = null;

            while (rawDataBuffer.remaining() >= TLV_HEADER_SIZE) {

                int length = rawDataBuffer.getShort() & 0xFFFF;
                int attributeType = rawDataBuffer.getShort() & 0xFFFF;

                if (mVerboseLoggingEnabled) {
                    Log.d(TAG, "Found Attribute type=" + attributeType + ", length=" + length);
                }

                int valueLength = length - TLV_HEADER_SIZE;

                if (valueLength < 0 || rawDataBuffer.remaining() < valueLength) {
                    Log.e(TAG, "Invalid TLV length (" + length + ") or buffer underflow.");
                    return null;
                }

                if (attributeType == PwrStatAttribute.NUM_WIFI_CORE) {
                    if (valueLength < Integer.BYTES) {
                        Log.e(TAG, "NUM_WIFI_CORE value too short.");
                        return null;
                    }
                    numWifiCore = rawDataBuffer.getInt();
                    rawDataBuffer.position(rawDataBuffer.position()
                                + (valueLength - Integer.BYTES));
                } else if (attributeType == PwrStatAttribute.RADIO_INFO) {
                    radioInfoBuffer = rawDataBuffer.slice();
                    radioInfoBuffer.limit(valueLength);
                    rawDataBuffer.position(rawDataBuffer.position() + valueLength);
                } else if (attributeType == PwrStatAttribute.TX_RATE_INFO) {
                    txRateInfoBuffer = rawDataBuffer.slice();
                    txRateInfoBuffer.limit(valueLength);
                    rawDataBuffer.position(rawDataBuffer.position() + valueLength);
                } else if (attributeType == PwrStatAttribute.RX_RATE_INFO) {
                    rxRateInfoBuffer = rawDataBuffer.slice();
                    rxRateInfoBuffer.limit(valueLength);
                    rawDataBuffer.position(rawDataBuffer.position() + valueLength);
                } else if (attributeType == PwrStatAttribute.CHIP_POWER_STATS) {
                    chipPowerStatsBuffer = rawDataBuffer.slice();
                    chipPowerStatsBuffer.limit(valueLength);
                    rawDataBuffer.position(rawDataBuffer.position() + valueLength);
                } else {
                    Log.w(TAG, "Ignoring unknown attribute type: " + attributeType);
                    rawDataBuffer.position(rawDataBuffer.position() + valueLength);
                }
            }

            if (numWifiCore <= 0 || radioInfoBuffer == null) {
                Log.e(TAG, "Missing essential power stats attributes.");
                return null;
            }

            return createPowerStatsFromBuffer(radioInfoBuffer, txRateInfoBuffer, rxRateInfoBuffer,
                    chipPowerStatsBuffer, numWifiCore);
        } catch (BufferUnderflowException e) {
            Log.e(TAG, "BufferUnderflow during power stats parsing.", e);
            return null;
        } catch (Exception e) {
            Log.e(TAG, "Generic error during power stats transformation.", e);
            return null;
        }
    }

    private WifiChipStats createPowerStatsFromBuffer(
            ByteBuffer radioInfoBuffer, ByteBuffer txRateInfoBuffer, ByteBuffer rxRateInfoBuffer,
            ByteBuffer chipPowerStatsBuffer, int numWifiCore) {

        WifiChipStats.CoreRadioStats[] coreStatsArray = parseCoreStatsArray(
                radioInfoBuffer, numWifiCore);
        if (coreStatsArray == null) {
            Log.e(TAG, "Failed to parse CoreRadioStats array from buffer.");
            return null;
        }

        WifiChipStats.TxRateStats[] txRateStats = parseTxRateStatsArray(
                txRateInfoBuffer, numWifiCore);
        if (txRateStats == null) {
            Log.e(TAG, "Failed to parse TxRateStats array from buffer.");
            return null;
        }

        WifiChipStats.RxRateStats[] rxRateStats = parseRxRateStatsArray(
                rxRateInfoBuffer, numWifiCore);
        if (rxRateStats == null) {
            Log.e(TAG, "Failed to parse RxRateStats array from buffer.");
            return null;
        }

        WifiChipStats.ChipPowerState chipPowerState = parseChipPowerState(chipPowerStatsBuffer);
        if (chipPowerState == null) {
            Log.e(TAG, "Failed to parse ChipPowerState from buffer.");
            return null;
        }

        return WifiChipStats.makeWifiChipStats(
                WifiChipStats.STATS_SOURCE_NEW_POWER_STATS,
                numWifiCore, coreStatsArray, txRateStats, rxRateStats, chipPowerState);
    }

    private List<List<WifiChipStats.RateInfo>> parseRateStatsList(
            ByteBuffer rateInfoBuffer, int numCores) {
        try {
            rateInfoBuffer.order(java.nio.ByteOrder.LITTLE_ENDIAN);
            rateInfoBuffer.rewind();
            if (mVerboseLoggingEnabled) {
                Log.d(TAG, "parseRateStatsList: numCores=" + numCores
                        + ", limit=" + rateInfoBuffer.limit());
                if (rateInfoBuffer.hasArray()) {
                    byte[] array = rateInfoBuffer.array();
                    int offset = rateInfoBuffer.arrayOffset();
                    int length = rateInfoBuffer.limit();
                    byte[] relevantData = java.util.Arrays.copyOfRange(array, offset,
                            offset + length);
                    Log.d(TAG, "Raw RateInfo Buffer: "
                            + android.net.wifi.util.HexEncoding.encodeToString(relevantData));
                } else {
                    Log.d(TAG, "Buffer is not backed by an array.");
                }
            }

            List<List<WifiChipStats.RateInfo>> allCoreRateStats = new java.util.ArrayList<>();

            for (int i = 0; i < numCores; i++) {
                int coreIndex = rateInfoBuffer.getInt();
                if (coreIndex < 0 || coreIndex >= numCores) {
                    Log.e(TAG, "Invalid core index " + coreIndex
                            + " read for expected numCores: " + numCores);
                    return null;
                }

                int numRates = rateInfoBuffer.getInt();
                if (mVerboseLoggingEnabled) {
                    Log.d(TAG, "Core " + coreIndex + " has " + numRates + " rates");
                }

                List<WifiChipStats.RateInfo> rateInfoList = new java.util.ArrayList<>(numRates);
                for (int j = 0; j < numRates; j++) {
                    int rateIndex = rateInfoBuffer.getInt();
                    int band = rateInfoBuffer.getInt();
                    int bw = rateInfoBuffer.getInt();
                    int nss = rateInfoBuffer.getInt();
                    int count = rateInfoBuffer.getInt();
                    rateInfoList.add(new WifiChipStats.RateInfo(rateIndex, band, bw, nss, count));
                }
                allCoreRateStats.add(rateInfoList);
            }
            return allCoreRateStats;
        } catch (Exception e) {
            Log.e(TAG, "Failed to parse RateStats list.", e);
            return null;
        }
    }

    // If rateInfoBuffer is null (optional attribute omitted by driver),
    // default to empty rate lists for each core.
    private WifiChipStats.TxRateStats[] parseTxRateStatsArray(
            ByteBuffer rateInfoBuffer, int numCores) {
        List<List<WifiChipStats.RateInfo>> allCoreRateStats = rateInfoBuffer != null
                ? parseRateStatsList(rateInfoBuffer, numCores) : null;

        WifiChipStats.TxRateStats[] txRateStatsArray = new WifiChipStats.TxRateStats[numCores];
        for (int i = 0; i < numCores; i++) {
            List<WifiChipStats.RateInfo> rates = (allCoreRateStats != null
                    && i < allCoreRateStats.size())
                    ? allCoreRateStats.get(i) : new java.util.ArrayList<>();
            txRateStatsArray[i] = new WifiChipStats.TxRateStats(i, rates);
        }
        return txRateStatsArray;
    }

    private WifiChipStats.RxRateStats[] parseRxRateStatsArray(
            ByteBuffer rateInfoBuffer, int numCores) {
        List<List<WifiChipStats.RateInfo>> allCoreRateStats = rateInfoBuffer != null
                ? parseRateStatsList(rateInfoBuffer, numCores) : null;

        WifiChipStats.RxRateStats[] rxRateStatsArray = new WifiChipStats.RxRateStats[numCores];
        for (int i = 0; i < numCores; i++) {
            List<WifiChipStats.RateInfo> rates = (allCoreRateStats != null
                    && i < allCoreRateStats.size())
                    ? allCoreRateStats.get(i) : new java.util.ArrayList<>();
            rxRateStatsArray[i] = new WifiChipStats.RxRateStats(i, rates);
        }
        return rxRateStatsArray;
    }

    private WifiChipStats.ChipPowerState parseChipPowerState(ByteBuffer chipPwrInfoBuffer) {
        // Default to empty power state if optional attribute is omitted by driver.
        if (chipPwrInfoBuffer == null) {
            return new WifiChipStats.ChipPowerState(0, 0, new int[0]);
        }
        try {
            chipPwrInfoBuffer.order(java.nio.ByteOrder.LITTLE_ENDIAN);
            chipPwrInfoBuffer.rewind();

            int wlanPwrOnTimeMs = chipPwrInfoBuffer.getInt();
            int sleepLevelsNum = chipPwrInfoBuffer.getInt();

            int actualLevelsNum = Math.max(0, Math.min(sleepLevelsNum,
                    POWER_STATS_MAX_NUM_SLEEP_LEVELS));
            int[] sleepTimeMsPerLevels = new int[actualLevelsNum];
            for (int i = 0; i < POWER_STATS_MAX_NUM_SLEEP_LEVELS; i++) {
                int val = chipPwrInfoBuffer.getInt();
                if (i < actualLevelsNum) {
                    sleepTimeMsPerLevels[i] = val;
                }
            }

            return new WifiChipStats.ChipPowerState(
                wlanPwrOnTimeMs, actualLevelsNum, sleepTimeMsPerLevels
            );

        } catch (Exception e) {
            Log.e(TAG, "Failed to parse ChipPowerState from buffer.", e);
            return null;
        }
    }

    private WifiChipStats.CoreRadioStats[] parseCoreStatsArray(
            ByteBuffer radioInfoBuffer, int numCores) {

        try {
            radioInfoBuffer.order(java.nio.ByteOrder.LITTLE_ENDIAN);
            radioInfoBuffer.rewind();

            WifiChipStats.CoreRadioStats[] coreStatsArray =
                    new WifiChipStats.CoreRadioStats[numCores];

            for (int i = 0; i < numCores; i++) {
                int coreIndex = radioInfoBuffer.getInt();
                int radioOnTimeMs = radioInfoBuffer.getInt();
                int txTimeMs = radioInfoBuffer.getInt();
                int rxTimeMs = radioInfoBuffer.getInt();
                int rxListeningLevelsNum = radioInfoBuffer.getInt();

                int actualLevelsNum = Math.max(0, Math.min(rxListeningLevelsNum,
                        POWER_STATS_MAX_NUM_RX_LISTENING_LEVELS));
                int[] rxListeningTimeMsPerLevels = new int[actualLevelsNum];
                for (int j = 0; j < POWER_STATS_MAX_NUM_RX_LISTENING_LEVELS; j++) {
                    int val = radioInfoBuffer.getInt();
                    if (j < actualLevelsNum) {
                        rxListeningTimeMsPerLevels[j] = val;
                    }
                }

                // Derive listening time if driver omits explicit levels
                if (actualLevelsNum == 0) {
                    actualLevelsNum = 1;
                    int derivedIdleMs = Math.max(0,
                            radioOnTimeMs - txTimeMs - rxTimeMs);
                    rxListeningTimeMsPerLevels = new int[]{derivedIdleMs};
                }

                coreStatsArray[i] = new WifiChipStats.CoreRadioStats(
                    coreIndex, radioOnTimeMs, txTimeMs, rxTimeMs,
                    actualLevelsNum, rxListeningTimeMsPerLevels
                );
            }

            return coreStatsArray;

        } catch (Exception e) {
            Log.e(TAG, "Failed to parse CoreRadioStats array.", e);
            return null;
        }
    }

    /**
     * Updates the cached LinkLayerStats.
     *
     * @param stats The fresh stats object from the driver/HAL.
     */
    public void updateLatestLinkLayerStats(@NonNull WifiLinkLayerStats stats) {
        this.mLatestLinkLayerStats = stats;
    }

    /**
     * Retrieves power statistics for metrics reporting.
     *
     * @return A unified {@link WifiChipStats} object.
     */
    @Nullable
    public synchronized WifiChipStats getPowerStatsForMetrics() {
        String interfaceName = getInterfaceName();
        WifiChipStats stats = null;

        WifiChipStats.SupportStatus chipSupportStatus = mNl80211Native != null
                ? mNl80211Native.isGetChipStatsSupported(interfaceName)
                : WifiChipStats.SupportStatus.UNKNOWN;

        if (chipSupportStatus == WifiChipStats.SupportStatus.UNKNOWN) {
            // Wi-Fi interface or capability not ready, returning null.
            return null;
        } else if (isPowerStatsApiSupported()
                && chipSupportStatus == WifiChipStats.SupportStatus.SUPPORTED) {
            stats = getWlanPwrStats();
            if (stats == null) {
                Log.e(TAG, "Failed to get power stats via new API.");
            }
        } else {
            // Power stats API or chip stats not supported, fall back to LinkLayerStats.
            stats = LinkLayerToChipStatsConverter.convert(mLatestLinkLayerStats);
        }

        if (stats != null) {
            addToHistory(stats.toString());
        }
        return stats;
    }

    /**
     * Static Utility to adapt legacy WifiLinkLayerStats to WifiChipStats.
     * Encapsulated here to keep the mapping logic self-contained.
     */
    private static class LinkLayerToChipStatsConverter {

        /**
         * Converts legacy stats to the unified chip stats model.
         */
        private static WifiChipStats convert(@Nullable WifiLinkLayerStats legacyStats) {
            if (legacyStats == null) {
                return createEmptyStats();
            }

            // Band Derivation
            int currentBand = 0;
            if (legacyStats.links != null && legacyStats.links.length > 0) {
                if (legacyStats.links[0] != null) {
                    currentBand = getBandFromFrequency(legacyStats.links[0].frequencyMhz);
                }
            }

            // Core Radio Stats Mapping
            List<WifiChipStats.CoreRadioStats> coreStatsList = new ArrayList<>();

            if (legacyStats.radioStats != null) {
                int numRadios = legacyStats.radioStats.length;
                for (int i = 0; i < numRadios; i++) {
                    if (legacyStats.radioStats[i] != null) {
                        coreStatsList.add(deriveCoreStats(legacyStats.radioStats[i]));
                    }
                }
            } else {
                coreStatsList.add(deriveCoreStatsFromTopLevel(legacyStats));
            }

            // Rate Stats Mapping
            List<WifiChipStats.TxRateStats> txRateStatsList = new ArrayList<>();
            List<WifiChipStats.RxRateStats> rxRateStatsList = new ArrayList<>();

            List<WifiChipStats.RateInfo> txRateInfos = new ArrayList<>();
            List<WifiChipStats.RateInfo> rxRateInfos = new ArrayList<>();

            if (legacyStats.peerInfo != null) {
                for (WifiLinkLayerStats.PeerInfo peer : legacyStats.peerInfo) {
                    if (peer != null && peer.rateStats != null) {
                        txRateInfos.addAll(mapRateInfos(peer.rateStats, true, currentBand));
                        rxRateInfos.addAll(mapRateInfos(peer.rateStats, false, currentBand));
                    }
                }
            }

            txRateStatsList.add(new WifiChipStats.TxRateStats(0, txRateInfos));
            rxRateStatsList.add(new WifiChipStats.RxRateStats(0, rxRateInfos));

            WifiChipStats.ChipPowerState powerState = new WifiChipStats.ChipPowerState(
                    0, 0, new int[0]);

            return WifiChipStats.makeWifiChipStats(
                    WifiChipStats.STATS_SOURCE_LEGACY,
                    coreStatsList.size(),
                    coreStatsList.toArray(new WifiChipStats.CoreRadioStats[0]),
                    txRateStatsList.toArray(new WifiChipStats.TxRateStats[0]),
                    rxRateStatsList.toArray(new WifiChipStats.RxRateStats[0]),
                    powerState
            );
        }

        private static WifiChipStats.CoreRadioStats deriveCoreStats(
                WifiLinkLayerStats.RadioStat radio) {
            long derivedIdleTime = Math.max(0,
                    (long) radio.on_time - radio.tx_time - radio.rx_time);

            return new WifiChipStats.CoreRadioStats(
                    radio.radio_id,
                    radio.on_time,
                    radio.tx_time,
                    radio.rx_time,
                    1,
                    new int[]{(int) derivedIdleTime}
            );
        }

        private static WifiChipStats.CoreRadioStats deriveCoreStatsFromTopLevel(
                WifiLinkLayerStats legacy) {
            long derivedIdleTime = Math.max(0,
                    (long) legacy.on_time - legacy.tx_time - legacy.rx_time);
            return new WifiChipStats.CoreRadioStats(
                    0, legacy.on_time, legacy.tx_time, legacy.rx_time,
                    1, new int[]{(int) derivedIdleTime});
        }

        private static List<WifiChipStats.RateInfo> mapRateInfos(
                WifiLinkLayerStats.RateStat[] legacyRates, boolean isTx, int band) {
            List<WifiChipStats.RateInfo> convertedList = new ArrayList<>();
            if (legacyRates == null) return convertedList;

            for (WifiLinkLayerStats.RateStat rateStat : legacyRates) {
                if (rateStat == null) continue;
                long count = isTx ? rateStat.txMpdu : rateStat.rxMpdu;

                if (count > 0) {
                    convertedList.add(new WifiChipStats.RateInfo(
                            rateStat.rateMcsIdx,
                            band,
                            rateStat.bw,
                            rateStat.nss,
                            (int) count
                    ));
                }
            }
            return convertedList;
        }

        private static int getBandFromFrequency(int freqMhz) {
            if (freqMhz >= 2400 && freqMhz < 2500) return 0; // 2.4 GHz
            if (freqMhz >= 4900 && freqMhz < 5900) return 1; // 5 GHz
            if (freqMhz >= 5925 && freqMhz < 7200) return 2; // 6 GHz
            return 0;
        }

        private static WifiChipStats createEmptyStats() {
            return WifiChipStats.makeWifiChipStats(
                    WifiChipStats.STATS_SOURCE_LEGACY,
                    0, new WifiChipStats.CoreRadioStats[0],
                    new WifiChipStats.TxRateStats[0],
                    new WifiChipStats.RxRateStats[0],
                    new WifiChipStats.ChipPowerState(0, 0, new int[0]));
        }
    }
}
