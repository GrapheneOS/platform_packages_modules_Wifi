/*
 * Copyright 2018 The Android Open Source Project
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

import static com.android.server.wifi.util.InformationElementUtil.BssLoad.CHANNEL_UTILIZATION_SCALE;
import static com.android.server.wifi.ExtendedWifiInfo.INVALID_FRAME_RETRY_RATE;
import static com.android.server.wifi.ExtendedWifiInfo.INVALID_CHANNEL_UTILIZATION;
import static com.android.server.wifi.ExtendedWifiInfo.INVALID_PACKET_ERROR_RATE;

import android.annotation.Hide;
import android.annotation.IntDef;
import android.annotation.NonNull;
import android.annotation.Nullable;
import android.content.Context;
import android.net.wifi.ScanResult;
import android.net.wifi.WifiAnnotations;
import android.net.wifi.WifiInfo;
import android.net.wifi.WifiManager.DeviceMobilityState;
import android.os.Handler;
import android.telephony.PhoneStateListener;
import android.telephony.SubscriptionManager;
import android.telephony.TelephonyManager;
import android.util.Log;

import com.android.internal.annotations.VisibleForTesting;
import com.android.modules.utils.HandlerExecutor;
import com.android.modules.utils.build.SdkLevel;
import com.android.server.wifi.ActiveModeWarden.PrimaryClientModeManagerChangedCallback;
import com.android.server.wifi.WifiNative.ConnectionCapabilities;
import com.android.server.wifi.proto.nano.WifiMetricsProto.WifiIsUnusableEvent;
import com.android.server.wifi.util.InformationElementUtil.BssLoad;
import com.android.wifi.flags.FeatureFlags;

import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;

/**
 * Looks for Wifi data stalls
 */
public class WifiDataStall {
    private static final String TAG = "WifiDataStall";
    private boolean mVerboseLoggingEnabled = false;
    public static final int INVALID_THROUGHPUT = -1;
    // Maximum time gap between two WifiLinkLayerStats to trigger a data stall
    public static final int MAX_MS_DELTA_FOR_DATA_STALL = 60 * 1000; // 1 minute
    // Maximum time that a data stall start time stays valid.
    public static final long VALIDITY_PERIOD_OF_DATA_STALL_START_MS = 30 * 1000; // 0.5 minutes
    // Minimum time interval in ms between two link layer stats cache updates
    private static final int LLSTATS_CACHE_UPDATE_INTERVAL_MIN_MS = 30_000;
    // Maximum time margin between two link layer stats for connection duration update
    public static final int MAX_TIME_MARGIN_LAST_TWO_POLLS_MS = 200;
    // Default channel utilization percentage when CCA stats are not available
    public static final int DEFAULT_CHANNEL_UTILIZATION_2G = 16;
    public static final int DEFAULT_CHANNEL_UTILIZATION_ABOVE_2G = 6;
    // Default Tx frame retry rate in percentage when there is no Tx attempt or link layer stats
    private static final int DEFAULT_TX_FRAME_RETRY_RATE = 5;

    private final DeviceConfigFacade mDeviceConfigFacade;
    private final WifiMetrics mWifiMetrics;
    private final Context mContext;
    private final WifiChannelUtilization mWifiChannelUtilization;
    private TelephonyManager mTelephonyManager;
    private final ThroughputPredictor mThroughputPredictor;
    private final ActiveModeWarden mActiveModeWarden;
    private final ClientModeImplMonitor mClientModeImplMonitor;
    private final WifiGlobals mWifiGlobals;
    private final WifiDataStallHelper mWifiDataStallHelper;
    private final WifiVoipDetector mWifiVoipDetector;
    private final FeatureFlags mFeatureFlags;

    private int mLastFrequency = -1;
    private String mLastBssid;
    private long mDataStallStartTimeMs = -1;
    private long mNewDataStallStartTimeMs = -1;
    private Clock mClock;
    private boolean mDataStallTx = false;
    private boolean mDataStallRx = false;
    private boolean mDataStallLowThroughput = false;
    private boolean mDataStallHighRetry = false;
    private long mLastTxBytes;
    private long mLastRxBytes;
    private boolean mIsThroughputSufficient = true;
    private boolean mIsCellularDataAvailable = false;
    private final PhoneStateListener mPhoneStateListener;
    private boolean mPhoneStateListenerEnabled = false;
    private int mTxTputKbps = INVALID_THROUGHPUT;
    private int mRxTputKbps = INVALID_THROUGHPUT;
    private @WifiAnnotations.ChannelWidth int mChannelBandwidth = ScanResult.UNSPECIFIED;
    /**
     * Maintain a private copy of the old link layer stats.
     * If the newStats is ignored, we don't update mOldStats.
     * If the newStats is used, we update mOldStats to newStats.
     */
    @VisibleForTesting
    WifiLinkLayerStats mOldStats;

    @Hide
    @IntDef(prefix = { "CELLULAR_DATA_" }, value = {
            CELLULAR_DATA_UNKNOWN,
            CELLULAR_DATA_AVAILABLE,
            CELLULAR_DATA_NOT_AVAILABLE,
    })
    @Retention(RetentionPolicy.SOURCE)
    public @interface CellularDataStatusCode {}
    public static final int CELLULAR_DATA_UNKNOWN = 0;
    public static final int CELLULAR_DATA_AVAILABLE = 1;
    public static final int CELLULAR_DATA_NOT_AVAILABLE = 2;

    private class ModeChangeCallback implements ActiveModeWarden.ModeChangeCallback {
        @Override
        public void onActiveModeManagerAdded(@NonNull ActiveModeManager activeModeManager) {
            update();
        }

        @Override
        public void onActiveModeManagerRemoved(@NonNull ActiveModeManager activeModeManager) {
            update();
        }

        @Override
        public void onActiveModeManagerRoleChanged(@NonNull ActiveModeManager activeModeManager) {
            update();
        }

        private void update() {
            // Register/Unregister phone listener on wifi on/off.
            if (mActiveModeWarden.getPrimaryClientModeManagerNullable() != null) {
                enablePhoneStateListener();
            } else {
                disablePhoneStateListener();
            }
        }
    }

    private class PrimaryModeChangeCallback implements PrimaryClientModeManagerChangedCallback {
        @Override
        public void onChange(
                @Nullable ConcreteClientModeManager prevPrimaryClientModeManager,
                @Nullable ConcreteClientModeManager newPrimaryClientModeManager) {
            // This is needed to reset state on an MBB switch or wifi toggle.
            if (prevPrimaryClientModeManager != null) {
                logd("reset due to wifi off or MBB switch");
                reset();
            }
            if (newPrimaryClientModeManager != null) {
                init();
            }
        }
    }

    private class ClientModeImplListenerInternal implements ClientModeImplListener {
        @Override
        public void onConnectionEnd(@NonNull ConcreteClientModeManager clientModeManager) {
            if (clientModeManager.getRole() == ActiveModeManager.ROLE_CLIENT_PRIMARY) {
                reset();
            }
        }
    }

    public WifiDataStall(WifiMetrics wifiMetrics, Context context,
            DeviceConfigFacade deviceConfigFacade, WifiChannelUtilization wifiChannelUtilization,
            Clock clock, Handler handler, ThroughputPredictor throughputPredictor,
            ActiveModeWarden activeModeWarden, ClientModeImplMonitor clientModeImplMonitor,
            WifiGlobals wifiGlobals, WifiDataStallHelper wifiDataStallHelper,
            WifiVoipDetector wifiVoipDetector, FeatureFlags featureFlags) {
        mDeviceConfigFacade = deviceConfigFacade;
        mWifiMetrics = wifiMetrics;
        mContext = context;
        mClock = clock;
        mWifiChannelUtilization = wifiChannelUtilization;
        mWifiChannelUtilization.setCacheUpdateIntervalMs(LLSTATS_CACHE_UPDATE_INTERVAL_MIN_MS);
        mThroughputPredictor = throughputPredictor;
        mActiveModeWarden = activeModeWarden;
        mClientModeImplMonitor = clientModeImplMonitor;
        mWifiGlobals = wifiGlobals;
        mWifiVoipDetector = wifiVoipDetector;
        mWifiDataStallHelper = wifiDataStallHelper;
        mFeatureFlags = featureFlags;
        mPhoneStateListener = new PhoneStateListener(new HandlerExecutor(handler)) {
            @Override
            public void onDataConnectionStateChanged(int state, int networkType) {
                if (state != TelephonyManager.DATA_CONNECTED
                        && state != TelephonyManager.DATA_DISCONNECTED) {
                    Log.e(TAG, "onDataConnectionStateChanged unexpected State: " + state);
                    return;
                }
                mIsCellularDataAvailable = state == TelephonyManager.DATA_CONNECTED;
                mActiveModeWarden.getPrimaryClientModeManager()
                        .onCellularConnectivityChanged(mIsCellularDataAvailable
                                ? CELLULAR_DATA_AVAILABLE : CELLULAR_DATA_NOT_AVAILABLE);
                logd("Cellular Data: " + mIsCellularDataAvailable);
            }
        };
        mActiveModeWarden.registerPrimaryClientModeManagerChangedCallback(
                new PrimaryModeChangeCallback());
        mActiveModeWarden.registerModeChangeCallback(new ModeChangeCallback());
        mClientModeImplMonitor.registerListener(new ClientModeImplListenerInternal());
    }

    /**
     * initialization after wifi is enabled
     */
    private void init() {
        mWifiChannelUtilization.init(null);
        reset();
    }

    /**
     * Reset internal variables
     */
    private void reset() {
        mLastTxBytes = 0;
        mLastRxBytes = 0;
        mLastFrequency = -1;
        mLastBssid = null;
        mDataStallStartTimeMs = -1;
        mNewDataStallStartTimeMs = -1;
        mDataStallTx = false;
        mDataStallRx = false;
        mDataStallLowThroughput = false;
        mDataStallHighRetry = false;
        mIsThroughputSufficient = true;
        mTxTputKbps = INVALID_THROUGHPUT;
        mRxTputKbps = INVALID_THROUGHPUT;
        mChannelBandwidth = ScanResult.UNSPECIFIED;
        mOldStats = null;
        mWifiMetrics.resetWifiIsUnusableLinkLayerStats();
    }

    private void createTelephonyManagerForDefaultDataSubIfNeeded() {
        if (mTelephonyManager == null) {
            mTelephonyManager = (TelephonyManager) mContext
                    .getSystemService(Context.TELEPHONY_SERVICE);
        }
        int defaultSubscriptionId = SubscriptionManager.getDefaultDataSubscriptionId();
        if (defaultSubscriptionId != SubscriptionManager.INVALID_SUBSCRIPTION_ID
                && defaultSubscriptionId != mTelephonyManager.getSubscriptionId()) {
            mTelephonyManager = mTelephonyManager.createForSubscriptionId(
                    SubscriptionManager.getDefaultDataSubscriptionId());
        }
    }

    /**
     * Reset the PhoneStateListener to listen on the default data SIM.
     */
    public void resetPhoneStateListener() {
        disablePhoneStateListener();
        mActiveModeWarden.getPrimaryClientModeManager()
                .onCellularConnectivityChanged(CELLULAR_DATA_UNKNOWN);
        enablePhoneStateListener();
    }

    /**
     * Enable phone state listener
     */
    private void enablePhoneStateListener() {
        createTelephonyManagerForDefaultDataSubIfNeeded();
        if (mTelephonyManager != null && !mPhoneStateListenerEnabled) {
            mPhoneStateListenerEnabled = true;
            mTelephonyManager.listen(mPhoneStateListener,
                    PhoneStateListener.LISTEN_DATA_CONNECTION_STATE);
        }
    }

    /**
     * Disable phone state listener
     */
    private void disablePhoneStateListener() {
        if (mTelephonyManager != null && mPhoneStateListenerEnabled) {
            mPhoneStateListenerEnabled = false;
            mTelephonyManager.listen(mPhoneStateListener, PhoneStateListener.LISTEN_NONE);
        }
    }

    /**
     * Enable/Disable verbose logging.
     * @param verbose true to enable and false to disable.
     */
    public void enableVerboseLogging(boolean verbose) {
        mVerboseLoggingEnabled = verbose;
        mWifiChannelUtilization.enableVerboseLogging(verbose);
        mWifiDataStallHelper.enableVerboseLogging(verbose);
    }

    /**
     * Update device mobility state
     * @param newState the new device mobility state
     */
    public void setDeviceMobilityState(@DeviceMobilityState int newState) {
        mWifiChannelUtilization.setDeviceMobilityState(newState);
    }

    /**
     * Check if current link layer throughput is sufficient.
     * This should be called after checkDataStallAndThroughputSufficiency().
     * @return true if it is sufficient or false if it is insufficient
     */
    public boolean isThroughputSufficient() {
        return mIsThroughputSufficient;
    }

    /**
     * Check if cellular data is available
     * @return true if it is available and false otherwise
     */
    public boolean isCellularDataAvailable() {
        return mIsCellularDataAvailable;
    }

    /**
     * Get the latest Tx throughput based on Tx link speed, PER and channel utilization
     * @return the latest estimated Tx throughput in Kbps if it is available
     *  or INVALID_THROUGHPUT if it is not available
     */
    public int getTxThroughputKbps() {
        logd("tx tput in kbps: " + mTxTputKbps);
        return mTxTputKbps;
    }

    /**
     * Get the latest Rx throughput based on Rx link speed and channel utilization
     * @return the latest estimated Rx throughput in Kbps if it is available
     *  or INVALID_THROUGHPUT if it is not available
     */
    public int getRxThroughputKbps() {
        logd("rx tput in kbps: " + mRxTputKbps);
        return mRxTputKbps;
    }

    public static class Speeds {
        public int DownstreamKbps = INVALID_THROUGHPUT;
        public int UpstreamKbps = INVALID_THROUGHPUT;
    }

    /**
     * Returns link capacity estimate derived from ThrouhgputPredictor.
     */
    public Speeds getThrouhgputPredictorSpeeds(
            WifiInfo wifiInfo,
            ConnectionCapabilities connectionCapabilities) {
        // Defaults to INVALID_THROUGHPUT.
        Speeds speeds = new Speeds();

        if (wifiInfo == null) {
            return speeds;
        }
        int currFrequency = wifiInfo.getFrequency();
        int rssi = wifiInfo.getRssi();
        if (rssi == WifiInfo.INVALID_RSSI) {
            return speeds;
        }

        if (connectionCapabilities == null) {
            return speeds;
        }

        int ccaLevel = mWifiChannelUtilization.getUtilizationRatio(currFrequency);

        speeds.DownstreamKbps = mThroughputPredictor.predictRxThroughput(connectionCapabilities,
                rssi, currFrequency, ccaLevel) * 1000;
        speeds.UpstreamKbps = mThroughputPredictor.predictTxThroughput(connectionCapabilities,
                rssi, currFrequency, ccaLevel) * 1000;

        return speeds;
    }

    /**
     * Get the number of tx bytes transmitted on current interface since the interface is created
     * @return the number of tx bytes transmitted
     */
    public long getTxTransmittedBytes() {
        return mLastTxBytes;
    }

    /**
     * Get the number of rx bytes transmitted on current interface since the interface is created
     * @return the number of tx bytes transmitted
     */
    public long getRxTransmittedBytes() {
        return mLastRxBytes;
    }

    /**
     * Link layer stats deltas for data stall detection.
     */
    static class LinkLayerStatsDeltas {
        private final long mTxSuccessDelta;
        private final long mTxRetriesDelta;
        private final long mTxBadDelta;
        private final long mRxSuccessDelta;
        // The time stamp difference between the last two polled stats
        private final int mTimeStampDeltaMs;
        private final int mTxPktPerSecondThr;
        private final int mRxPktPerSecondThr;

        LinkLayerStatsDeltas(long txSuccessDelta, long txRetriesDelta, long txBadDelta,
                long rxSuccessDelta, int timeStampDeltaMs, int txPktPerSecondThr,
                int rxPktPerSecondThr) {
            mTxSuccessDelta = txSuccessDelta;
            mTxRetriesDelta = txRetriesDelta;
            mTxBadDelta = txBadDelta;
            mRxSuccessDelta = rxSuccessDelta;
            mTimeStampDeltaMs = timeStampDeltaMs;
            mTxPktPerSecondThr = txPktPerSecondThr;
            mRxPktPerSecondThr = rxPktPerSecondThr;
        }

        LinkLayerStatsDeltas() {
            mTxSuccessDelta = 0;
            mTxRetriesDelta = 0;
            mTxBadDelta = 0;
            mRxSuccessDelta = 0;
            mTimeStampDeltaMs = 0;
            mTxPktPerSecondThr = 0;
            mRxPktPerSecondThr = 0;
        }

        public long getTxSuccessDelta() {
            return mTxSuccessDelta;
        }

        public long getTxRetriesDelta() {
            return mTxRetriesDelta;
        }

        public long getTxBadDelta() {
            return mTxBadDelta;
        }

        public long getRxSuccessDelta() {
            return mRxSuccessDelta;
        }

        public int getTimeStampDeltaMs() {
            return mTimeStampDeltaMs;
        }

        public long getTotalTxDelta() {
            return mTxSuccessDelta + mTxRetriesDelta;
        }

        public boolean isTxTrafficHigh() {
            return (getTotalTxDelta() * 1000)
                    > (mTxPktPerSecondThr * ((long) mTimeStampDeltaMs));
        }

        public boolean isRxTrafficHigh() {
            return (mRxSuccessDelta * 1000)
                    > (mRxPktPerSecondThr * ((long) mTimeStampDeltaMs));
        }

        public boolean isInvalid() {
            return mTimeStampDeltaMs < 0
                    || mTxSuccessDelta < 0
                    || mTxRetriesDelta < 0
                    || mTxBadDelta < 0
                    || mRxSuccessDelta < 0;
        }

        /**
         * Get the Tx packet error rate from the link layer stats deltas.
         * @param isSameBssidAndFreq true if the bssid and frequency are the same
         * @return the Tx packet error rate
         */
        int getTxPer(boolean isSameBssidAndFreq) {
            if (!isSameBssidAndFreq) {
                return INVALID_PACKET_ERROR_RATE;
            }
            long txAttempts = mTxSuccessDelta + mTxRetriesDelta;
            if (txAttempts <= 0 || !isTxTrafficHigh()) {
                return INVALID_PACKET_ERROR_RATE;
            }
            return (int) (mTxBadDelta * 100 / txAttempts);
        }

        /**
         * Get the Tx frame retry rate from the link layer stats deltas.
         * @param isSameBssidAndFreq true if the bssid and frequency are the same
         * @return the Tx frame retry rate
         */
        int getTxFrr(boolean isSameBssidAndFreq) {
            if (!isSameBssidAndFreq) {
                return INVALID_FRAME_RETRY_RATE;
            }
            long txAttempts = mTxSuccessDelta + mTxRetriesDelta;
            if (txAttempts <= 0 || !isTxTrafficHigh()) {
                return INVALID_FRAME_RETRY_RATE;
            }
            return (int) (mTxRetriesDelta * 100 / txAttempts);
        }
    }

    /**
     * Throughput for data stall detection.
     */

    static class Throughput {
        private final DeviceConfigFacade mDeviceConfigFacade;
        private final int mTputKbps;
        private final int mChannelUtilization;
        private final int mFrr;

        Throughput(DeviceConfigFacade deviceConfigFacade, int tputKbps,
                int channelUtilization, int frr) {
            mDeviceConfigFacade = deviceConfigFacade;
            mTputKbps = tputKbps;
            mChannelUtilization = channelUtilization;
            mFrr = frr;
        }

        Throughput(DeviceConfigFacade deviceConfigFacade, int tputKbps,
                int channelUtilization) {
            // INVALID_FRAME_RETRY_RATE indicates Rx throughput.
            this(deviceConfigFacade, tputKbps, channelUtilization, INVALID_FRAME_RETRY_RATE);
        }

        int getTputKbps() {
            return mTputKbps;
        }

        boolean getDataStall(boolean isWifiVoipOn) {
            final int tputThrKbps;
            if (mFrr == INVALID_FRAME_RETRY_RATE) { // Rx data stall detection.
                tputThrKbps = isWifiVoipOn ? mDeviceConfigFacade.getDataStallRxTputThrVoipKbps()
                        : mDeviceConfigFacade.getDataStallRxTputThrKbps();
                return mTputKbps < tputThrKbps
                        || mChannelUtilization >= mDeviceConfigFacade.getChannelUtilizationThr();
            }
            // Tx data stall detection.
            tputThrKbps = isWifiVoipOn
                    ? mDeviceConfigFacade.getDataStallTxTputThrVoipKbps()
                    : mDeviceConfigFacade.getDataStallTxTputThrKbps();
            return mTputKbps < tputThrKbps
                    || mChannelUtilization >= mDeviceConfigFacade.getChannelUtilizationThr()
                    || mFrr >= mDeviceConfigFacade.getDataStallTxFrrThr();
        }

        boolean isLowThroughput() {
            return mTputKbps < 4000; // 4Mbps
        }

        boolean isHighRetry() {
            if (mFrr == INVALID_FRAME_RETRY_RATE) { // Rx, no retry rate information
                return false;
            }
            return (mFrr > 73) || (mTputKbps < 13700); // 13.7Mbps
        }
    }

    /**
     * Update data stall detection, check throughput sufficiency and report wifi health stat
     * with the latest link layer stats
     * @param connectionCapabilities Connection capabilities.
     * @param newStats most recent WifiLinkLayerStats
     * @param wifiInfo WifiInfo for current connection
     * @return trigger type of WifiIsUnusableEvent
     *
     * Note: This is only collected for primary STA currently because RSSI polling is disabled for
     * non-primary STAs.
     */
    public int checkDataStallAndThroughputSufficiency(
            @NonNull String ifaceName,
            @NonNull ConnectionCapabilities connectionCapabilities,
            @Nullable WifiLinkLayerStats newStats,
            @NonNull ExtendedWifiInfo wifiInfo,
            long txBytes, long rxBytes) {
        int txLinkSpeedMbps = wifiInfo.getLinkSpeed();
        int rxLinkSpeedMbps = wifiInfo.getRxLinkSpeedMbps();
        if (newStats == null || txLinkSpeedMbps < 0 || rxLinkSpeedMbps < 0
                || wifiInfo.getRssi() == WifiInfo.INVALID_RSSI || connectionCapabilities == null) {
            Log.e(TAG, "Ignore this poll. newStats: " + newStats
                    + " txLinkSpeedMbps: " + txLinkSpeedMbps
                    + " rxLinkSpeedMbps: " + rxLinkSpeedMbps
                    + " rssi: " + wifiInfo.getRssi()
                    + " connectionCapabilities: " + connectionCapabilities);
            wifiInfo.setChannelUtilization(INVALID_CHANNEL_UTILIZATION);
            wifiInfo.setTxPacketErrorRate(INVALID_PACKET_ERROR_RATE);
            wifiInfo.setTxFrameRetryRate(INVALID_FRAME_RETRY_RATE);
            return WifiIsUnusableEvent.TYPE_UNKNOWN;
        }

        int currFrequency = wifiInfo.getFrequency();
        int channelUtilization = mWifiDataStallHelper.getChannelUtilization(mWifiChannelUtilization,
                newStats, currFrequency);
        wifiInfo.setChannelUtilization(channelUtilization);
        if (channelUtilization == BssLoad.INVALID) {
            channelUtilization = ScanResult.is24GHz(currFrequency)
                    ? DEFAULT_CHANNEL_UTILIZATION_2G
                    : DEFAULT_CHANNEL_UTILIZATION_ABOVE_2G;
        }

        int ccaLevel = channelUtilization * CHANNEL_UTILIZATION_SCALE / 100;
        mWifiMetrics.incrementChannelUtilizationCount(ccaLevel, currFrequency);

        if (mOldStats == null) {
            Log.i(TAG, "First poll after new association.");
            mTxTputKbps = mThroughputPredictor.predictTxThroughput(connectionCapabilities,
                    wifiInfo.getRssi(), currFrequency, ccaLevel) * 1000;
            mRxTputKbps = mThroughputPredictor.predictRxThroughput(connectionCapabilities,
                    wifiInfo.getRssi(), currFrequency, ccaLevel) * 1000;
            mIsThroughputSufficient = true;
            mWifiMetrics.resetWifiIsUnusableLinkLayerStats();
            mWifiMetrics.incrementThroughputKbpsCount(mTxTputKbps, mRxTputKbps, currFrequency);
            wifiInfo.setCalculatedTxKbps(mTxTputKbps);
            wifiInfo.setCalculatedRxKbps(mRxTputKbps);
            wifiInfo.setTxPacketErrorRate(INVALID_PACKET_ERROR_RATE);
            wifiInfo.setTxFrameRetryRate(INVALID_FRAME_RETRY_RATE);
            mOldStats = newStats;
            return WifiIsUnusableEvent.TYPE_UNKNOWN;
        }

        LinkLayerStatsDeltas deltas =
                mWifiDataStallHelper.getLinkLayerStatsDeltas(mOldStats, newStats);
        if (deltas.getTimeStampDeltaMs() < mDeviceConfigFacade.getDataStallDurationMs()) {
            /*
             * Some OEMs may set the polling interval to be very small, e.g., 1 second. We should
             * skip some polls to make sure that the time stamp delta is big enough to avoid false
             * positives. We don't set the newStats to mOldStats here to avoid the same small delta
             * time stamp for the next poll.
             */
            Log.d(TAG, "Time stamp delta is too small(" + deltas.getTimeStampDeltaMs()
                    + " ms). Ignore this poll.");
            wifiInfo.setTxPacketErrorRate(INVALID_PACKET_ERROR_RATE);
            wifiInfo.setTxFrameRetryRate(INVALID_FRAME_RETRY_RATE);
            return WifiIsUnusableEvent.TYPE_UNKNOWN;
        }
        mOldStats = newStats;
        if (deltas.isInvalid()) {
            Log.e(TAG, "Link layer stats deltas are invalid. Wait for next poll.");
            mIsThroughputSufficient = true;
            // There was a reset in WifiLinkLayerStats
            mWifiMetrics.resetWifiIsUnusableLinkLayerStats();
            wifiInfo.setTxPacketErrorRate(INVALID_PACKET_ERROR_RATE);
            wifiInfo.setTxFrameRetryRate(INVALID_FRAME_RETRY_RATE);
            return WifiIsUnusableEvent.TYPE_UNKNOWN;
        }

        mWifiMetrics.updateWifiIsUnusableLinkLayerStats(deltas);

        boolean isSameBssidAndFreq = mLastBssid == null || mLastFrequency == -1
                || (mLastBssid.equals(wifiInfo.getBSSID())
                && mLastFrequency == currFrequency);
        mLastFrequency = currFrequency;
        mLastBssid = wifiInfo.getBSSID();

        int txPer = deltas.getTxPer(isSameBssidAndFreq);
        int txFrr = deltas.getTxFrr(isSameBssidAndFreq);
        wifiInfo.setTxPacketErrorRate(txPer);
        wifiInfo.setTxFrameRetryRate(txFrr);

        boolean dataStallTx = false;
        boolean dataStallRx = false;
        boolean dataStallLowThroughput = false;
        boolean dataStallHighRetry = false;
        boolean isTxTrafficHigh = deltas.isTxTrafficHigh();
        boolean isRxTrafficHigh = deltas.isRxTrafficHigh();
        boolean isWifiVoipOn = SdkLevel.isAtLeastV()
                && mWifiVoipDetector != null
                && mFeatureFlags.handleL2DataStallInMlScorer()
                && mWifiVoipDetector.isWifiVoipOn();
        Throughput txThroughput =
                mWifiDataStallHelper.getThroughput(txLinkSpeedMbps, channelUtilization,
                        txFrr == INVALID_FRAME_RETRY_RATE ? DEFAULT_TX_FRAME_RETRY_RATE : txFrr);
        mTxTputKbps = txThroughput.getTputKbps();
        wifiInfo.setCalculatedTxKbps(mTxTputKbps);
        if (isTxTrafficHigh) {
            dataStallTx = txThroughput.getDataStall(isWifiVoipOn);
            dataStallLowThroughput = txThroughput.isLowThroughput();
            dataStallHighRetry = txThroughput.isHighRetry();
        }

        Throughput rxThroughput =
                mWifiDataStallHelper.getThroughput(rxLinkSpeedMbps, channelUtilization);
        mRxTputKbps = rxThroughput.getTputKbps();
        wifiInfo.setCalculatedRxKbps(mRxTputKbps);
        if (isRxTrafficHigh) {
            dataStallRx = rxThroughput.getDataStall(isWifiVoipOn);
            dataStallLowThroughput = dataStallLowThroughput || rxThroughput.isLowThroughput();
        }
        mWifiMetrics.incrementThroughputKbpsCount(mTxTputKbps, mRxTputKbps, currFrequency);

        int timeStampDeltaMs = deltas.getTimeStampDeltaMs();
        mIsThroughputSufficient = isThroughputSufficientInternal(mTxTputKbps, mRxTputKbps,
                isTxTrafficHigh, isRxTrafficHigh, timeStampDeltaMs, txBytes, rxBytes);

        mChannelBandwidth = connectionCapabilities != null
                ? mChannelBandwidth = connectionCapabilities.channelBandwidth
                : ScanResult.UNSPECIFIED;

        int maxTimeDeltaMs = mWifiGlobals.getPollRssiIntervalMillis()
                + MAX_TIME_MARGIN_LAST_TWO_POLLS_MS;
        if (timeStampDeltaMs > 0 && timeStampDeltaMs <= maxTimeDeltaMs)
        {
            mWifiMetrics.incrementConnectionDuration(ifaceName, timeStampDeltaMs,
                    mIsThroughputSufficient, mIsCellularDataAvailable, wifiInfo.getRssi(),
                    mTxTputKbps, mRxTputKbps, txLinkSpeedMbps, rxLinkSpeedMbps, mChannelBandwidth);
        }

        if (timeStampDeltaMs > MAX_MS_DELTA_FOR_DATA_STALL) {
            Log.e(TAG, "Time stamp delta is too large. Reset data stall state.");
            resetDataStallVariables();
            return WifiIsUnusableEvent.TYPE_UNKNOWN;
        }
        int result = detectConsecutiveTwoDataStalls(ifaceName, dataStallTx, dataStallRx,
                isWifiVoipOn);
        if (mFeatureFlags.newMlScorer()) {
            int newResult = detectConsecutiveTwoNewDataStalls(ifaceName, dataStallLowThroughput,
                    dataStallHighRetry);
            if (result == WifiIsUnusableEvent.TYPE_UNKNOWN) {
                result = newResult;
            }
        }
        return result;
    }

    private void resetDataStallVariables() {
        mDataStallStartTimeMs = -1;
        mDataStallTx = false;
        mDataStallRx = false;
    }

    private void resetNewDataStallVariables() {
        mNewDataStallStartTimeMs = -1;
        mDataStallLowThroughput = false;
        mDataStallHighRetry = false;
    }

    // Data stall event is triggered if there are consecutive Tx and/or Rx data stalls
    // 1st data stall should be preceded by no data stall
    // Reset mDataStallStartTimeMs to -1 if currently there is no Tx or Rx data stall
    private int detectConsecutiveTwoDataStalls(String ifaceName, boolean dataStallTx,
            boolean dataStallRx, boolean isWifiVoipOn) {
        int result = WifiIsUnusableEvent.TYPE_UNKNOWN;
        if (!dataStallTx && !dataStallRx) {
            resetDataStallVariables();
            return result;
        }

        mDataStallTx = mDataStallTx || dataStallTx;
        mDataStallRx = mDataStallRx || dataStallRx;
        if (mDataStallStartTimeMs == -1) {
            mDataStallStartTimeMs = mClock.getElapsedSinceBootMillis();
            return result;
        } else {
            long elapsedTimeMs = mClock.getElapsedSinceBootMillis() - mDataStallStartTimeMs;
            if (elapsedTimeMs <= VALIDITY_PERIOD_OF_DATA_STALL_START_MS) {
                result = calculateUsabilityEventType(ifaceName, mDataStallTx, mDataStallRx,
                        isWifiVoipOn);
            } // otherwise, just reset the data stall state.
            resetDataStallVariables();
        }
        return result;
    }

    private int detectConsecutiveTwoNewDataStalls(String ifaceName, boolean dataStallLowThroughput,
            boolean dataStallHighRetry) {
        int result = WifiIsUnusableEvent.TYPE_UNKNOWN;
        if (!dataStallLowThroughput && !dataStallHighRetry) {
            resetNewDataStallVariables();
            return result;
        }
        mDataStallLowThroughput = mDataStallLowThroughput || dataStallLowThroughput;
        mDataStallHighRetry = mDataStallHighRetry || dataStallHighRetry;
        if (mNewDataStallStartTimeMs == -1) {
            mNewDataStallStartTimeMs = mClock.getElapsedSinceBootMillis();
            return result;
        } else {
            long elapsedTimeMs = mClock.getElapsedSinceBootMillis() - mNewDataStallStartTimeMs;
            if (elapsedTimeMs <= VALIDITY_PERIOD_OF_DATA_STALL_START_MS) {
                if (mDataStallLowThroughput) {
                    result = WifiIsUnusableEvent.TYPE_DATA_STALL_LOW_THROUGHPUT;
                } else if (mDataStallHighRetry) {
                    result = WifiIsUnusableEvent.TYPE_DATA_STALL_HIGH_RETRY;
                }
                if (result != WifiIsUnusableEvent.TYPE_UNKNOWN) {
                    mWifiMetrics.logWifiIsUnusableEvent(ifaceName, result);
                }
            } // otherwise, just reset the data stall state.
            resetNewDataStallVariables();
        }
        return result;
    }

    private int calculateUsabilityEventType(String ifaceName, boolean dataStallTx,
            boolean dataStallRx, boolean isWifiVoipOn) {
        int result = WifiIsUnusableEvent.TYPE_UNKNOWN;
        if (dataStallTx && dataStallRx) {
            result = isWifiVoipOn ? WifiIsUnusableEvent.TYPE_DATA_STALL_BOTH_VOIP
                    : WifiIsUnusableEvent.TYPE_DATA_STALL_BOTH;
        } else if (dataStallTx) {
            result = isWifiVoipOn ? WifiIsUnusableEvent.TYPE_DATA_STALL_BAD_TX_VOIP
                    : WifiIsUnusableEvent.TYPE_DATA_STALL_BAD_TX;
        } else if (dataStallRx) {
            result = isWifiVoipOn ? WifiIsUnusableEvent.TYPE_DATA_STALL_TX_WITHOUT_RX_VOIP
                    : WifiIsUnusableEvent.TYPE_DATA_STALL_TX_WITHOUT_RX;
        }
        mWifiMetrics.logWifiIsUnusableEvent(ifaceName, result);
        return result;
    }

    private boolean isThroughputSufficientInternal(int l2TxTputKbps, int l2RxTputKbps,
            boolean isTxTrafficHigh, boolean isRxTrafficHigh, int timeStampDeltaMs,
            long txBytes, long rxBytes) {
        if (timeStampDeltaMs > MAX_MS_DELTA_FOR_DATA_STALL
                || mLastTxBytes == 0 || mLastRxBytes == 0) {
            mLastTxBytes = txBytes;
            mLastRxBytes = rxBytes;
            return true;
        }

        int l3TxTputKbps = (int) ((txBytes - mLastTxBytes) * 8 / timeStampDeltaMs);
        int l3RxTputKbps = (int) ((rxBytes - mLastRxBytes) * 8 / timeStampDeltaMs);

        mLastTxBytes = txBytes;
        mLastRxBytes = rxBytes;

        boolean isTxTputSufficient = isL2ThroughputSufficient(l2TxTputKbps, l3TxTputKbps, false);
        boolean isRxTputSufficient = isL2ThroughputSufficient(l2RxTputKbps, l3RxTputKbps, true);
        isTxTputSufficient = detectAndOverrideFalseInSufficient(
                isTxTputSufficient, isTxTrafficHigh, mIsThroughputSufficient);
        isRxTputSufficient = detectAndOverrideFalseInSufficient(
                isRxTputSufficient, isRxTrafficHigh, mIsThroughputSufficient);

        boolean isThroughputSufficient = isTxTputSufficient && isRxTputSufficient;

        StringBuilder sb = new StringBuilder();
        logd(sb.append("L2 txTputKbps: ").append(l2TxTputKbps)
                .append(", rxTputKbps: ").append(l2RxTputKbps)
                .append(", L3 txTputKbps: ").append(l3TxTputKbps)
                .append(", rxTputKbps: ").append(l3RxTputKbps)
                .append(", TxTrafficHigh: ").append(isTxTrafficHigh)
                .append(", RxTrafficHigh: ").append(isRxTrafficHigh)
                .append(", Throughput Sufficient: ").append(isThroughputSufficient)
                .toString());
        return isThroughputSufficient;
    }

    /**
     * L2 tput is sufficient when one of the following conditions is met
     * 1) L3 tput is low and L2 tput is above its low threshold
     * 2) L3 tput is not low and L2 tput over L3 tput ratio is above sufficientRatioThr
     * 3) L3 tput is not low and L2 tput is above its high threshold
     * 4) L2 tput is invalid
     */
    private boolean isL2ThroughputSufficient(int l2TputKbps, int l3TputKbps, boolean isForRxTput) {
        if (l2TputKbps == INVALID_THROUGHPUT) return true;
        int tputSufficientLowThrKbps = mDeviceConfigFacade.getTxTputSufficientLowThrKbps();
        int tputSufficientHighThrKbps = mDeviceConfigFacade.getTxTputSufficientHighThrKbps();
        if (isForRxTput) {
            tputSufficientLowThrKbps = mDeviceConfigFacade.getRxTputSufficientLowThrKbps();
            tputSufficientHighThrKbps = mDeviceConfigFacade.getRxTputSufficientHighThrKbps();
        }
        boolean isL3TputLow = (l3TputKbps * mDeviceConfigFacade.getTputSufficientRatioThrNum())
                < (tputSufficientLowThrKbps * mDeviceConfigFacade.getTputSufficientRatioThrDen());
        boolean isL2TputAboveLowThr = l2TputKbps >= tputSufficientLowThrKbps;
        if (isL3TputLow) return isL2TputAboveLowThr;

        boolean isL2TputAboveHighThr = l2TputKbps >= tputSufficientHighThrKbps;
        boolean isL2L3TputRatioAboveThr =
                (l2TputKbps * mDeviceConfigFacade.getTputSufficientRatioThrDen())
                >= (l3TputKbps * mDeviceConfigFacade.getTputSufficientRatioThrNum());
        return isL2TputAboveHighThr || isL2L3TputRatioAboveThr;
    }

    private boolean detectAndOverrideFalseInSufficient(boolean isTputSufficient,
            boolean isTrafficHigh, boolean lastIsTputSufficient) {
        boolean possibleFalseInsufficient = (!isTrafficHigh && !isTputSufficient);
        return  possibleFalseInsufficient ? lastIsTputSufficient : isTputSufficient;
    }

    private void logd(String string) {
        if (mVerboseLoggingEnabled) {
            Log.d(TAG, string, null);
        }
    }
}
