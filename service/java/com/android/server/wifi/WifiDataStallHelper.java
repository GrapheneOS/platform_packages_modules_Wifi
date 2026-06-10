/*
 * Copyright 2026 The Android Open Source Project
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

import static android.net.wifi.ScanResult.is24GHz;
import static com.android.server.wifi.WifiDataStall.INVALID_THROUGHPUT;
import static com.android.server.wifi.proto.nano.WifiMetricsProto.WifiIsUnusableEvent.TYPE_UNKNOWN;
import static com.android.server.wifi.proto.nano.WifiMetricsProto.WifiIsUnusableEvent.TYPE_DATA_STALL_BAD_TX_VOIP;
import static com.android.server.wifi.proto.nano.WifiMetricsProto.WifiIsUnusableEvent.TYPE_DATA_STALL_TX_WITHOUT_RX_VOIP;
import static com.android.server.wifi.proto.nano.WifiMetricsProto.WifiIsUnusableEvent.TYPE_DATA_STALL_BOTH_VOIP;
import static com.android.server.wifi.proto.nano.WifiMetricsProto.WifiIsUnusableEvent.TYPE_DATA_STALL_BAD_TX;
import static com.android.server.wifi.proto.nano.WifiMetricsProto.WifiIsUnusableEvent.TYPE_DATA_STALL_TX_WITHOUT_RX;
import static com.android.server.wifi.proto.nano.WifiMetricsProto.WifiIsUnusableEvent.TYPE_DATA_STALL_BOTH;
import static com.android.server.wifi.proto.nano.WifiMetricsProto.WifiIsUnusableEvent.TYPE_FIRMWARE_ALERT;
import static com.android.server.wifi.proto.nano.WifiMetricsProto.WifiIsUnusableEvent.TYPE_IP_REACHABILITY_LOST;
import static com.android.server.wifi.util.InformationElementUtil.BssLoad.CHANNEL_UTILIZATION_SCALE;

import android.annotation.NonNull;
import android.util.Log;
import com.android.server.wifi.WifiDataStall.LinkLayerStatsDeltas;
import com.android.server.wifi.WifiDataStall.Throughput;
import com.android.server.wifi.util.InformationElementUtil.BssLoad;

public class WifiDataStallHelper {
    private static final String TAG = "WifiDataStallHelper";

    private final DeviceConfigFacade mDeviceConfigFacade;
    private boolean mVerboseLoggingEnabled = false;

    WifiDataStallHelper(DeviceConfigFacade deviceConfigFacade) {
        mDeviceConfigFacade = deviceConfigFacade;
    }

    /**
     * Enable/Disable verbose logging.
     * @param verbose true to enable and false to disable.
     */
    void enableVerboseLogging(boolean verbose) {
        mVerboseLoggingEnabled = verbose;
    }

    /**
     * Get the link layer stats deltas between two WifiLinkLayerStats objects.
     * @param oldStats the old WifiLinkLayerStats object
     * @param newStats the new WifiLinkLayerStats object
     * @return the link layer stats deltas
     */
    LinkLayerStatsDeltas getLinkLayerStatsDeltas(@NonNull WifiLinkLayerStats oldStats,
            @NonNull WifiLinkLayerStats newStats) {
        long txSuccessDelta = (newStats.txmpdu_be + newStats.txmpdu_bk
                + newStats.txmpdu_vi + newStats.txmpdu_vo)
                - (oldStats.txmpdu_be + oldStats.txmpdu_bk
                + oldStats.txmpdu_vi + oldStats.txmpdu_vo);
        long txRetriesDelta = (newStats.retries_be + newStats.retries_bk
                + newStats.retries_vi + newStats.retries_vo)
                - (oldStats.retries_be + oldStats.retries_bk
                + oldStats.retries_vi + oldStats.retries_vo);
        long txBadDelta = (newStats.lostmpdu_be + newStats.lostmpdu_bk
                + newStats.lostmpdu_vi + newStats.lostmpdu_vo)
                - (oldStats.lostmpdu_be + oldStats.lostmpdu_bk
                + oldStats.lostmpdu_vi + oldStats.lostmpdu_vo);
        long rxSuccessDelta = (newStats.rxmpdu_be + newStats.rxmpdu_bk
                + newStats.rxmpdu_vi + newStats.rxmpdu_vo)
                - (oldStats.rxmpdu_be + oldStats.rxmpdu_bk
                + oldStats.rxmpdu_vi + oldStats.rxmpdu_vo);
        int timeStampDeltaMs = (int) (newStats.timeStampInMs - oldStats.timeStampInMs);
        return new LinkLayerStatsDeltas(txSuccessDelta, txRetriesDelta, txBadDelta, rxSuccessDelta,
                timeStampDeltaMs, mDeviceConfigFacade.getTxPktPerSecondThr(),
                mDeviceConfigFacade.getRxPktPerSecondThr());
    }

    /**
     * Refresh the channel stats and channel utilization and get the channel utilization in
     * percentage.
     * @param wifiChannelUtilization the wifi channel utilization object
     * @param newStats the new WifiLinkLayerStats object
     * @param currFrequency the current frequency
     * @return the channel utilization in percentage, or BssLoad.INVALID if not available.
     */
    int getChannelUtilization(@NonNull WifiChannelUtilization wifiChannelUtilization,
            @NonNull WifiLinkLayerStats newStats,
            int currFrequency) {
        wifiChannelUtilization.refreshChannelStatsAndChannelUtilization(newStats, currFrequency);
        int ccaLevel = wifiChannelUtilization.getUtilizationRatio(currFrequency);
        if (ccaLevel == BssLoad.INVALID) {
            return BssLoad.INVALID;
        }
        int percentage = (ccaLevel * 100) / CHANNEL_UTILIZATION_SCALE;
        if (mVerboseLoggingEnabled) {
            Log.d(TAG, " channelUtilization percentage = " + percentage);
        }
        return percentage;
    }

    /**
     * Get the throughput from the link speed, channel utilization and frame retry rate.
     * level.
     * @param linkSpeedMbps the tx link speed in Mbps
     * @param channelUtilization the channel utilization percentage
     * @param frr the frame retry rate in percentage
     * @return the throughput
     */
    Throughput getThroughput(int linkSpeedMbps, int channelUtilization, int frr) {
        long tput = (long) linkSpeedMbps * 1000 * (100 - channelUtilization) / 100
                * (100 - frr) / 100;
        return new Throughput(mDeviceConfigFacade, (int) tput, channelUtilization, frr);
    }

    /**
     * Get the throughput from the link speed and channel utilization.
     * This is used for Rx throughput calculation without PER.
     * @param linkSpeedMbps the tx link speed in Mbps
     * @param channelUtilization the channel utilization percentage
     * @return the throughput
     */
    Throughput getThroughput(int linkSpeedMbps, int channelUtilization) {
        long tput = (long) linkSpeedMbps * 1000 * (100 - channelUtilization) / 100;
        return new Throughput(mDeviceConfigFacade, (int) tput, channelUtilization);
    }

    public static String unusableEventTypeToString(int type) {
        return switch (type) {
            case TYPE_UNKNOWN -> "UNKNOWN";
            case TYPE_DATA_STALL_BAD_TX -> "DATA_STALL_BAD_TX";
            case TYPE_DATA_STALL_TX_WITHOUT_RX -> "DATA_STALL_TX_WITHOUT_RX";
            case TYPE_DATA_STALL_BOTH -> "DATA_STALL_BOTH";
            case TYPE_DATA_STALL_BAD_TX_VOIP -> "DATA_STALL_BAD_TX_VOIP";
            case TYPE_DATA_STALL_TX_WITHOUT_RX_VOIP -> "DATA_STALL_TX_WITHOUT_RX_VOIP";
            case TYPE_DATA_STALL_BOTH_VOIP -> "DATA_STALL_BOTH_VOIP";
            case TYPE_FIRMWARE_ALERT -> "FIRMWARE_ALERT";
            case TYPE_IP_REACHABILITY_LOST -> "IP_REACHABILITY_LOST";
            default -> "UNKNOWN (" + type + ")";
        };
    }
}
