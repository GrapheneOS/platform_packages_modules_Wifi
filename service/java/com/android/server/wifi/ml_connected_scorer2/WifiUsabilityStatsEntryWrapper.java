/*
 * Copyright (C) 2025 The Android Open Source Project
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

import static com.android.server.wifi.ml_connected_scorer2.Flags.RX_PKT_COUNT_FOR_UPDATE_STATS_THRESHOLD;
import static com.android.server.wifi.ml_connected_scorer2.Flags.SUCCESS_PKT_COUNT_VERY_HIGH_THRESHOLD;
import static com.android.server.wifi.ml_connected_scorer2.Flags.TX_PKT_COUNT_FOR_UPDATE_STATS_THRESHOLD;

import android.net.wifi.WifiUsabilityStatsEntry;

import android.util.Log;

import com.android.internal.annotations.VisibleForTesting;

import java.util.Arrays;

/** Wrapper around android.net.wifi.WifiUsabilityStatsEntry. */
final class WifiUsabilityStatsEntryWrapper {
    private static final String TAG = "WifiUsabilityStatsEntryWrapper";
    private static final boolean DBG = false;

    // Diffed cumulative features.
    @VisibleForTesting
    double radioOnTime = 0;
    @VisibleForTesting
    double txSuccess = 0;
    @VisibleForTesting
    double rxSuccess = 0;
    @VisibleForTesting
    double txRetries = 0;
    @VisibleForTesting
    double radioRxTimeMs = 0;
    @VisibleForTesting
    double radioTxTimeMs = 0;
    @VisibleForTesting
    double scanTimeMs = 0;
    @VisibleForTesting
    double roamScanTimeMs = 0;
    @VisibleForTesting
    double radioOnFreqTimeMs = 0;
    @VisibleForTesting
    double ccaBusyFreqTimeMs = 0;
    @VisibleForTesting
    double txBad = 0;
    @VisibleForTesting
    double beaconRx = 0;

    // Non-diffed features.
    @VisibleForTesting
    double linkSpeedMbps = 0;
    @VisibleForTesting
    double rxLinkSpeedMbps = 0;
    @VisibleForTesting
    double rssi = 0;

    // Derived features.
    @VisibleForTesting
    double radioOnTimePerAttempt = 0;
    @VisibleForTesting
    double txSuccessPerTxAttempt = 0;
    @VisibleForTesting
    double txRetriesPerTxAttempt = 0;
    @VisibleForTesting
    double radioTxTimeMsPerTxAttempt = 0;
    @VisibleForTesting
    double radioRxTimeMsPerRxSuccess = 0;
    @VisibleForTesting
    double channelUtilization = 0;
    @VisibleForTesting
    double txAttempts = 0;
    @VisibleForTesting
    double estTxTput = 0;
    @VisibleForTesting
    double effectiveRxLinkSpeedMbps = 0;
    @VisibleForTesting
    double effectiveRxLinkSpeedPercentage = 0;
    @VisibleForTesting
    double effectiveRxThroughput = 0;
    @VisibleForTesting
    double effectiveTxLinkSpeedMbps = 0;
    @VisibleForTesting
    double effectiveTxLinkSpeedPercentage = 0;
    @VisibleForTesting
    double effectiveTxThroughput = 0;

    private final WifiUsabilityStatsEntry mStats;

    WifiUsabilityStatsEntryWrapper(WifiUsabilityStatsEntry stats) {
        this.mStats = stats;
    }

    public WifiUsabilityStatsEntry getStats() {
        return mStats;
    }

    public void setDiffs(WifiUsabilityStatsEntry previous) {
        this.radioOnTime =
                mStats.getTotalRadioOnTimeMillis() - previous.getTotalRadioOnTimeMillis();
        this.txSuccess = mStats.getTotalTxSuccess() - previous.getTotalTxSuccess();
        this.rxSuccess = mStats.getTotalRxSuccess() - previous.getTotalRxSuccess();
        this.txRetries = mStats.getTotalTxRetries() - previous.getTotalTxRetries();
        this.radioRxTimeMs =
                mStats.getTotalRadioRxTimeMillis() - previous.getTotalRadioRxTimeMillis();
        this.radioTxTimeMs =
                mStats.getTotalRadioTxTimeMillis() - previous.getTotalRadioTxTimeMillis();
        this.scanTimeMs = mStats.getTotalScanTimeMillis()
                - previous.getTotalScanTimeMillis();
        this.roamScanTimeMs =
                mStats.getTotalRoamScanTimeMillis() - previous.getTotalRoamScanTimeMillis();
        this.radioOnFreqTimeMs =
                mStats.getTotalRadioOnFreqTimeMillis() - previous.getTotalRadioOnFreqTimeMillis();
        this.ccaBusyFreqTimeMs =
                mStats.getTotalCcaBusyFreqTimeMillis() - previous.getTotalCcaBusyFreqTimeMillis();
        this.txBad = mStats.getTotalTxBad() - previous.getTotalTxBad();
        this.beaconRx = mStats.getTotalBeaconRx() - previous.getTotalBeaconRx();

        boolean isTrafficVeryHigh =
                this.txSuccess >= SUCCESS_PKT_COUNT_VERY_HIGH_THRESHOLD
                        || this.rxSuccess >= SUCCESS_PKT_COUNT_VERY_HIGH_THRESHOLD;

        // Sanitize all features.
        if (this.radioOnTime < 0) {
            this.radioOnTime = Double.NaN;
        }
        if (this.txSuccess < 0) {
            this.txSuccess = Double.NaN;
        }
        if (this.rxSuccess < 0) {
            this.rxSuccess = Double.NaN;
        }
        if (this.txRetries < 0) {
            this.txRetries = Double.NaN;
        }
        if (this.radioRxTimeMs < 0) {
            this.radioRxTimeMs = Double.NaN;
        }
        if (this.radioTxTimeMs < 0) {
            this.radioTxTimeMs = Double.NaN;
        }
        if (this.scanTimeMs < 0) {
            this.scanTimeMs = Double.NaN;
        }
        if (this.roamScanTimeMs < 0) {
            this.roamScanTimeMs = Double.NaN;
        }
        if (this.radioOnFreqTimeMs < 0) {
            this.radioOnFreqTimeMs = Double.NaN;
        }
        if (this.ccaBusyFreqTimeMs < 0) {
            this.ccaBusyFreqTimeMs = Double.NaN;
        }
        if (this.txBad < 0) {
            this.txBad = Double.NaN;
        }
        if (this.beaconRx < 0) {
            this.beaconRx = Double.NaN;
        }

        // Derived ratios. Keep in sync with feature processing in
        // google3/learning/deepmind/applications/zebedee/connectivity/utils.py.
        // Normalize Tx
        double per = Double.NaN; //PER is Packets Error Rate
        if (Double.isNaN(txSuccess) || Double.isNaN(txRetries)) {
            this.txSuccessPerTxAttempt = Double.NaN;
            this.txRetriesPerTxAttempt = Double.NaN;
            this.txAttempts = Double.NaN;
        } else {
            this.txAttempts = txSuccess + txRetries;
            if (txAttempts == 0
                    || (txAttempts <= TX_PKT_COUNT_FOR_UPDATE_STATS_THRESHOLD
                            && txSuccess == 0)
                    || isTrafficVeryHigh) {
                this.txSuccessPerTxAttempt = Double.NaN;
                this.txRetriesPerTxAttempt = Double.NaN;
            } else {
                this.txSuccessPerTxAttempt = txSuccess / txAttempts;
                this.txRetriesPerTxAttempt = txRetries / txAttempts;
                if (!Double.isNaN(radioTxTimeMsPerTxAttempt)) {
                    this.radioTxTimeMsPerTxAttempt =
                            radioTxTimeMs / txAttempts;
                }
            }
            double txSuccessAndBad = txSuccess + txBad;
            if (Double.isNaN(txSuccess) || Double.isNaN(txBad) || txSuccessAndBad <= 0) {
                per = Double.NaN;
            } else {
                per = txBad / txSuccessAndBad;
            }
        }

        // Tx/Rx link speed and RSSI
        this.linkSpeedMbps =
            (mStats.getLinkSpeedMbps() < 0
                    || txAttempts <= TX_PKT_COUNT_FOR_UPDATE_STATS_THRESHOLD
                    || isTrafficVeryHigh)
                ? Double.NaN
                : mStats.getLinkSpeedMbps();
        this.rxLinkSpeedMbps =
            (mStats.getRxLinkSpeedMbps() < 0
                    || rxSuccess <= RX_PKT_COUNT_FOR_UPDATE_STATS_THRESHOLD
                    || isTrafficVeryHigh)
                ? Double.NaN
                : mStats.getRxLinkSpeedMbps();
        this.rssi = mStats.getRssi();

        // Normalize Rx
        if (Double.isNaN(rxSuccess) || Double.isNaN(radioRxTimeMs)) {
            this.radioRxTimeMsPerRxSuccess = Double.NaN;
        } else {
            if (rxSuccess == 0 || radioRxTimeMs == 0) {
                this.radioRxTimeMsPerRxSuccess = Double.NaN;
            } else {
                this.radioRxTimeMsPerRxSuccess =
                        radioRxTimeMs / rxSuccess;
            }
        }

        // Normalize radio on time
        if (Double.isNaN(txSuccess)
                || Double.isNaN(rxSuccess)
                || Double.isNaN(txRetries)) {
            this.radioOnTimePerAttempt = Double.NaN;
        } else {
            double attempts = txSuccess + rxSuccess + txRetries;
            double radioTime = radioOnTime - scanTimeMs;
            if (attempts == 0) {
                this.radioOnTimePerAttempt = Double.NaN;
            } else {
                if (Double.isNaN(radioOnTime) || Double.isNaN(scanTimeMs)) {
                    this.radioOnTimePerAttempt = Double.NaN;
                } else {
                    this.radioOnTimePerAttempt = radioTime / attempts;
                }
            }
        }

        // Normalize CCA
        if (Double.isNaN(ccaBusyFreqTimeMs)
                || Double.isNaN(radioOnFreqTimeMs)
                || Double.isNaN(radioRxTimeMs)
                || (radioOnFreqTimeMs <= Constants.MIN_DURATION_UPDATING_CCA_MS)) {
            this.channelUtilization = Double.NaN;
        } else {
            double ccaBusyRatio = ccaBusyFreqTimeMs / radioOnFreqTimeMs;
            this.channelUtilization =
                    (ccaBusyRatio >= 0 && ccaBusyRatio <= 1) ? ccaBusyRatio : Double.NaN;
        }
        // Derive estTxTput
        if (!Double.isNaN(channelUtilization)
                && !Double.isNaN(txRetriesPerTxAttempt)
                && !Double.isNaN(linkSpeedMbps)) {
            this.estTxTput =
                    linkSpeedMbps * (1 - txRetriesPerTxAttempt)
                            * (1 - channelUtilization);
        } else {
            this.estTxTput = Double.NaN;
        }

        // Derive TX effective link speeds and throughputs.
        if (Double.isNaN(linkSpeedMbps) || Double.isNaN(channelUtilization)) {
            this.effectiveTxLinkSpeedMbps = Double.NaN;
            this.effectiveTxLinkSpeedPercentage = Double.NaN;
            this.effectiveTxThroughput = Double.NaN;
        } else {
            this.effectiveTxLinkSpeedMbps = linkSpeedMbps * (1 - channelUtilization);
            if (mStats.getMaxSupportedTxLinkSpeed() > 0) {
                this.effectiveTxLinkSpeedPercentage =
                        linkSpeedMbps / mStats.getMaxSupportedTxLinkSpeed();
            } else {
                this.effectiveTxLinkSpeedPercentage = Double.NaN;
            }
            if (Double.isNaN(per)) {
                this.effectiveTxThroughput = Double.NaN;
            } else {
                this.effectiveTxThroughput = this.effectiveTxLinkSpeedMbps * (1 - per);
            }
        }

        // Derive RX effective link speeds and throughputs.
        if (Double.isNaN(rxLinkSpeedMbps) || Double.isNaN(channelUtilization)) {
            this.effectiveRxLinkSpeedMbps = Double.NaN;
            this.effectiveRxLinkSpeedPercentage = Double.NaN;
            this.effectiveRxThroughput = Double.NaN;
        } else {
            this.effectiveRxLinkSpeedMbps = rxLinkSpeedMbps * (1 - channelUtilization);
            if (mStats.getMaxSupportedRxLinkSpeed() > 0) {
                this.effectiveRxLinkSpeedPercentage =
                        this.effectiveRxLinkSpeedMbps / mStats.getMaxSupportedRxLinkSpeed();
            } else {
                this.effectiveRxLinkSpeedPercentage = Double.NaN;
            }
            if (Double.isNaN(per)) {
                this.effectiveRxThroughput = Double.NaN;
            } else {
                this.effectiveRxThroughput = this.effectiveRxLinkSpeedMbps * (1 - per);
            }
        }
    }

    public void setDefaultValues() {
        double[] normMeans = FeatureUtils.getNormMeans();
        if (DBG) {
            Log.d(TAG, "setDefaultValues: " + Arrays.toString(normMeans));
        }

        // Keep order of features in sync with training!
        // LINT.IfChange
        this.estTxTput = normMeans[0];
        this.linkSpeedMbps = normMeans[1];
        this.rssi = normMeans[2];
        this.channelUtilization = normMeans[3];
        this.radioOnFreqTimeMs = normMeans[4];
        this.radioOnTimePerAttempt = normMeans[5];
        this.radioRxTimeMsPerRxSuccess = normMeans[6];
        this.radioTxTimeMsPerTxAttempt = normMeans[7];
        this.roamScanTimeMs = normMeans[8];
        this.rxSuccess = normMeans[9];
        this.scanTimeMs = normMeans[10];
        this.txAttempts = normMeans[11];
        this.txBad = normMeans[12];
        this.txRetriesPerTxAttempt = normMeans[13];
        this.txSuccessPerTxAttempt = normMeans[14];
        // New features for the new model.
        this.effectiveRxLinkSpeedMbps = normMeans[15];
        this.effectiveRxLinkSpeedPercentage = normMeans[16];
        this.effectiveRxThroughput = normMeans[17];
        this.effectiveTxLinkSpeedMbps = normMeans[18];
        this.effectiveTxLinkSpeedPercentage = normMeans[19];
        this.effectiveTxThroughput = normMeans[20];
        this.rxLinkSpeedMbps = normMeans[21];
        // LINT.ThenChange(FeatureUtils.java, ml_prebuilt_rf_model2.pb.txt)
    }

    public double[] getFeaturesAsArray() {
        double[] features = new double[FeatureUtils.getNumFeaturesPerArray()];

        // Keep order of features in sync with training!
        // Feature names should be in alphabetical order.
        // LINT.IfChange
        features[0] = estTxTput;
        features[1] = linkSpeedMbps;
        features[2] = rssi;
        features[3] = channelUtilization;
        features[4] = radioOnFreqTimeMs;
        features[5] = radioOnTimePerAttempt;
        features[6] = radioRxTimeMsPerRxSuccess;
        features[7] = radioTxTimeMsPerTxAttempt;
        features[8] = roamScanTimeMs;
        features[9] = rxSuccess;
        features[10] = scanTimeMs;
        features[11] = txAttempts;
        features[12] = txBad;
        features[13] = txRetriesPerTxAttempt;
        features[14] = txSuccessPerTxAttempt;
        // New features for the new model.
        features[15] = effectiveRxLinkSpeedMbps;
        features[16] = effectiveRxLinkSpeedPercentage;
        features[17] = effectiveRxThroughput;
        features[18] = effectiveTxLinkSpeedMbps;
        features[19] = effectiveTxLinkSpeedPercentage;
        features[20] = effectiveTxThroughput;
        // The size of the features is 22(FeatureUtils.NUM_FEATURES_PER_ENTRY). Make sure that there
        // is no IndexOutOfBoundsException when adding new features.
        features[21] = rxLinkSpeedMbps;
        // LINT.ThenChange(FeatureUtils.java, ml_prebuilt_rf_model2.pb.txt)

        return features;
    }

}
