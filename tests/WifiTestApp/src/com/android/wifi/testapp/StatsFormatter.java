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

import android.net.wifi.WifiInfo;
import android.net.wifi.WifiUsabilityStatsEntry;
import android.telephony.TelephonyManager;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

/**
 * Utility class to format Wi-Fi usability statistics, scorer results, and network info.
 */
public final class StatsFormatter {

    private static final DateTimeFormatter TIME_FORMAT =
            DateTimeFormatter.ofPattern("HH:mm:ss.SSS", Locale.US)
                    .withZone(ZoneId.systemDefault());

    private StatsFormatter() {}

    /**
     * Converts a millisecond timestamp to a formatted time string.
     */
    public static String formatTimestamp(long timeMillis) {
        if (timeMillis <= 0) {
            return "N/A";
        }
        return TIME_FORMAT.format(Instant.ofEpochMilli(timeMillis));
    }

    /**
     * Returns a human-readable representation of the scorer type.
     */
    public static String scorerTypeToString(int scorerType) {
        return switch (scorerType) {
            case WifiUsabilityStatsEntry.SCORER_TYPE_ML -> "ML Scorer (1)";
            case WifiUsabilityStatsEntry.SCORER_TYPE_VELOCITY -> "Velocity Scorer (0)";
            case WifiUsabilityStatsEntry.SCORER_TYPE_INVALID -> "Invalid (-1)";
            default -> "Unknown (" + scorerType + ")";
        };
    }

    /**
     * Returns a short label for the scorer type.
     */
    public static String scorerTypeToShortLabel(int scorerType) {
        return switch (scorerType) {
            case WifiUsabilityStatsEntry.SCORER_TYPE_ML -> "ML SCORER";
            case WifiUsabilityStatsEntry.SCORER_TYPE_VELOCITY -> "VELOCITY SCORER";
            case WifiUsabilityStatsEntry.SCORER_TYPE_INVALID -> "INVALID SCORER";
            default -> "SCORER (" + scorerType + ")";
        };
    }

    /**
     * Returns a human-readable representation of the link probe status.
     */
    public static String probeStatusToString(int probeStatus) {
        return switch (probeStatus) {
            case WifiUsabilityStatsEntry.PROBE_STATUS_SUCCESS -> "Success (2)";
            case WifiUsabilityStatsEntry.PROBE_STATUS_FAILURE -> "Failure (3)";
            case WifiUsabilityStatsEntry.PROBE_STATUS_NO_PROBE -> "No Probe (1)";
            case WifiUsabilityStatsEntry.PROBE_STATUS_UNKNOWN -> "Unknown (0)";
            default -> "Code " + probeStatus;
        };
    }

    /**
     * Returns a human-readable representation of cellular network type.
     */
    public static String cellularNetworkTypeToString(int networkType) {
        return switch (networkType) {
            case TelephonyManager.NETWORK_TYPE_NR -> "5G NR (" + networkType + ")";
            case TelephonyManager.NETWORK_TYPE_LTE -> "4G LTE (" + networkType + ")";
            case TelephonyManager.NETWORK_TYPE_HSPAP,
                 TelephonyManager.NETWORK_TYPE_HSPA,
                 TelephonyManager.NETWORK_TYPE_HSDPA,
                 TelephonyManager.NETWORK_TYPE_HSUPA,
                 TelephonyManager.NETWORK_TYPE_UMTS -> "3G UMTS/HSPA (" + networkType + ")";
            case TelephonyManager.NETWORK_TYPE_EDGE,
                 TelephonyManager.NETWORK_TYPE_GPRS,
                 TelephonyManager.NETWORK_TYPE_GSM -> "2G GSM/EDGE (" + networkType + ")";
            case TelephonyManager.NETWORK_TYPE_IWLAN -> "IWLAN (" + networkType + ")";
            case TelephonyManager.NETWORK_TYPE_UNKNOWN -> "None / Unknown (0)";
            default -> "Type " + networkType;
        };
    }

    /**
     * Formats the primary signal and link speed details for the UI card.
     */
    public static String formatSignalAndLinkDetails(@NonNull WifiUsabilityStatsEntry stats) {
        StringBuilder sb = new StringBuilder();
        sb.append("RSSI: ").append(stats.getRssi()).append(" dBm\n");
        sb.append("Tx Link Speed: ").append(stats.getLinkSpeedMbps()).append(" Mbps")
          .append(" | Rx Link Speed: ").append(stats.getRxLinkSpeedMbps()).append(" Mbps\n");
        sb.append("Channel Utilization: ").append(stats.getChannelUtilizationRatio()).append("/255")
          .append(" | Duty Cycle: ").append(stats.getTimeSliceDutyCycleInPercent()).append("%\n");
        sb.append("Probe Status: ")
          .append(probeStatusToString(stats.getProbeStatusSinceLastUpdate()))
          .append(" (MCS: ").append(stats.getProbeMcsRateSinceLastUpdate())
          .append(", Elapsed: ")
          .append(stats.getProbeElapsedTimeSinceLastUpdateMillis()).append(" ms)\n");

        int[] linkIds = stats.getLinkIds();
        if (linkIds != null && linkIds.length > 0) {
            sb.append("MLO Links (").append(linkIds.length).append("): ");
            for (int i = 0; i < linkIds.length; i++) {
                int linkId = linkIds[i];
                if (i > 0) sb.append(", ");
                sb.append("[#").append(linkId)
                  .append(" RSSI:").append(stats.getRssi(linkId))
                  .append(" Tx:").append(stats.getTxLinkSpeedMbps(linkId)).append("M]");
            }
        } else {
            sb.append("MLO: Single Link");
        }
        return sb.toString();
    }

    /**
     * Formats the packet traffic and radio time details for the UI card.
     */
    public static String formatTrafficAndRadioDetails(@NonNull WifiUsabilityStatsEntry stats) {
        StringBuilder sb = new StringBuilder();
        sb.append("Tx Success: ").append(stats.getTotalTxSuccess())
          .append(" | Tx Retries: ").append(stats.getTotalTxRetries())
          .append(" | Tx Bad: ").append(stats.getTotalTxBad()).append("\n");
        sb.append("Rx Success: ").append(stats.getTotalRxSuccess()).append("\n");
        sb.append("Radio On Time: ").append(stats.getTotalRadioOnTimeMillis()).append(" ms")
          .append(" | Tx: ").append(stats.getTotalRadioTxTimeMillis()).append(" ms")
          .append(" | Rx: ").append(stats.getTotalRadioRxTimeMillis()).append(" ms\n");
        sb.append("Scan Time: ").append(stats.getTotalScanTimeMillis()).append(" ms")
          .append(" | CCA Busy: ").append(stats.getTotalCcaBusyFreqTimeMillis()).append(" ms\n");
        sb.append("Beacon Rx: ").append(stats.getTotalBeaconRx());
        return sb.toString();
    }

    /**
     * Formats cellular and environment coexistence details for the UI card.
     */
    public static String formatCellularAndCoexDetails(@NonNull WifiUsabilityStatsEntry stats) {
        StringBuilder sb = new StringBuilder();
        sb.append("Cellular Net Type: ")
          .append(cellularNetworkTypeToString(stats.getCellularDataNetworkType())).append("\n");
        sb.append("Cell Signal: ").append(stats.getCellularSignalStrengthDbm()).append(" dBm (")
          .append(stats.getCellularSignalStrengthDb()).append(" dB)")
          .append(" | Same Cell: ")
          .append(stats.isSameRegisteredCell() ? "Yes" : "No").append("\n");
        sb.append("Cellular Data Available: ")
          .append(stats.isCellularDataAvailable() ? "Yes" : "No").append("\n");
        sb.append("Throughput Sufficient: ")
          .append(stats.isThroughputSufficient() ? "Yes" : "No")
          .append(" | Scoring Enabled: ")
          .append(stats.isWifiScoringEnabled() ? "Yes" : "No");
        return sb.toString();
    }

    /**
     * Generates a complete structured log string for an incoming stats update.
     */
    public static String formatStatsEntryForLog(int seqNum, boolean isSameBssidAndFreq,
            @NonNull WifiUsabilityStatsEntry stats) {
        StringBuilder sb = new StringBuilder();
        sb.append("=== [Usability Stats Callback #").append(seqNum).append("] ===\n");
        sb.append("  • Time: ").append(formatTimestamp(stats.getTimeStampMillis()))
          .append(" (Sample Time: ").append(stats.getTimeStampMillis()).append(" ms)\n");
        sb.append("  • Internal Score: ").append(stats.getInternalScore()).append(" / 100\n");
        sb.append("  • Internal Scorer Type: ")
          .append(scorerTypeToString(stats.getInternalScorerType())).append("\n");
        sb.append("  • Same BSSID & Freq: ").append(isSameBssidAndFreq).append("\n");
        sb.append("  • Signal: RSSI=").append(stats.getRssi()).append(" dBm, TxSpeed=")
          .append(stats.getLinkSpeedMbps()).append(" Mbps, RxSpeed=")
          .append(stats.getRxLinkSpeedMbps()).append(" Mbps\n");
        sb.append("  • Packets: TxSuccess=").append(stats.getTotalTxSuccess())
          .append(", TxRetries=").append(stats.getTotalTxRetries())
          .append(", TxBad=").append(stats.getTotalTxBad())
          .append(", RxSuccess=").append(stats.getTotalRxSuccess()).append("\n");
        sb.append("  • Radio Times (ms): On=").append(stats.getTotalRadioOnTimeMillis())
          .append(", Tx=").append(stats.getTotalRadioTxTimeMillis())
          .append(", Rx=").append(stats.getTotalRadioRxTimeMillis())
          .append(", Scan=").append(stats.getTotalScanTimeMillis())
          .append(", CCABusy=").append(stats.getTotalCcaBusyFreqTimeMillis()).append("\n");
        sb.append("  • Probe: Status=")
          .append(probeStatusToString(stats.getProbeStatusSinceLastUpdate()))
          .append(", MCS=").append(stats.getProbeMcsRateSinceLastUpdate())
          .append(", Elapsed=")
          .append(stats.getProbeElapsedTimeSinceLastUpdateMillis()).append(" ms\n");
        sb.append("  • Cellular: Type=")
          .append(cellularNetworkTypeToString(stats.getCellularDataNetworkType()))
          .append(", Signal=").append(stats.getCellularSignalStrengthDbm()).append(" dBm\n");
        sb.append("  • Scoring: ThroughputSufficient=").append(stats.isThroughputSufficient())
          .append(", ScoringEnabled=").append(stats.isWifiScoringEnabled()).append("\n");
        return sb.toString();
    }

    /**
     * Formats current active Wi-Fi connection info.
     */
    public static String formatWifiInfo(@Nullable WifiInfo wifiInfo, @Nullable String ipAddress) {
        if (wifiInfo == null || wifiInfo.getNetworkId() == -1) {
            return "SSID: Not Connected\nBSSID: --\nRSSI: -- dBm | Frequency: -- MHz\nIP: --";
        }
        StringBuilder sb = new StringBuilder();
        sb.append("SSID: ")
          .append(wifiInfo.getSSID() != null ? wifiInfo.getSSID() : "<unknown>").append("\n");
        sb.append("BSSID: ")
          .append(wifiInfo.getBSSID() != null ? wifiInfo.getBSSID() : "--").append("\n");
        sb.append("RSSI: ").append(wifiInfo.getRssi()).append(" dBm")
          .append(" | Frequency: ").append(wifiInfo.getFrequency()).append(" MHz")
          .append(" | LinkSpeed: ").append(wifiInfo.getLinkSpeed()).append(" Mbps\n");
        sb.append("IP: ").append(ipAddress != null ? ipAddress : "--");
        return sb.toString();
    }
}
