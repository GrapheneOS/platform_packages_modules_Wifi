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

import com.android.server.wifi.WifiDataStall.LinkLayerStatsDeltas;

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
    LinkLayerStatsDeltas getLinkLayerStatsDeltas(WifiLinkLayerStats oldStats,
            WifiLinkLayerStats newStats) {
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
}
