/*
 * Copyright (C) 2018 The Android Open Source Project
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

import static com.android.server.wifi.ActiveModeManager.ROLE_CLIENT_PRIMARY;
import static com.android.server.wifi.WifiDataStall.INVALID_THROUGHPUT;
import static com.android.server.wifi.WifiMetricsTest.TEST_IFACE_NAME;

import static org.junit.Assert.assertEquals;
import static org.junit.Assume.assumeTrue;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.any;
import static org.mockito.Mockito.anyBoolean;
import static org.mockito.Mockito.anyInt;
import static org.mockito.Mockito.anyLong;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.content.Context;
import android.net.wifi.ScanResult;
import android.net.wifi.WifiInfo;
import android.os.Handler;
import android.os.test.TestLooper;
import android.telephony.PhoneStateListener;
import android.telephony.TelephonyManager;

import androidx.test.filters.SmallTest;

import com.android.modules.utils.build.SdkLevel;
import com.android.server.wifi.ActiveModeWarden.PrimaryClientModeManagerChangedCallback;
import com.android.server.wifi.proto.nano.WifiMetricsProto.WifiIsUnusableEvent;
import com.android.wifi.flags.FeatureFlags;
import com.android.wifi.resources.R;

import org.junit.Before;
import org.junit.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.mockito.MockitoSession;

/**
 * Unit tests for {@link com.android.server.wifi.WifiDataStall}.
 */
@SmallTest
public class WifiDataStallTest extends WifiBaseTest {
    private static final int TEST_MIN_TX_BAD = 1;
    private static final int TEST_MIN_TX_SUCCESS_WITHOUT_RX = 1;
    private static final long TEST_WIFI_BYTES =
            WifiDataStall.MAX_MS_DELTA_FOR_DATA_STALL * 1000 / 8;
    private static final int TEST_RSSI = -55;
    private static final int TEST_FREQUENCY = 5850;
    private static final int TEST_CCA_LEVEL = 10;
    private static final int TEST_TX_THROUGHPUT_KBPS = 3000;
    private static final int TEST_RX_THROUGHPUT_KBPS = 4000;
    private static final long TEST_ELAPSED_TIME_MS = 10L;

    @Mock Context mContext;
    MockResources mMockResources = new MockResources();
    @Mock WifiChannelUtilization mWifiChannelUtilization;
    @Mock WifiMetrics mWifiMetrics;
    WifiDataStall mWifiDataStall;
    @Mock Clock mClock;
    @Mock DeviceConfigFacade mDeviceConfigFacade;
    @Mock ExtendedWifiInfo mWifiInfo;
    @Mock TelephonyManager mTelephonyManager;
    @Mock Handler mHandler;
    @Mock ThroughputPredictor mThroughputPredictor;
    @Mock WifiNative.ConnectionCapabilities mCapabilities;
    @Mock ActiveModeWarden mActiveModeWarden;
    @Mock ClientModeImplMonitor mClientModeImplMonitor;
    @Mock ClientModeManager mClientModeManager;
    @Mock WifiGlobals mWifiGlobals;
    @Mock WifiDataStallHelper mMockWifiDataStallHelper;
    @Mock WifiDataStall.LinkLayerStatsDeltas mMockDeltas;
    @Mock WifiDataStall.Throughput mMockTxThroughput;
    @Mock WifiDataStall.Throughput mMockRxThroughput;
    @Mock WifiVoipDetector mMockWifiVoipDetector;
    @Mock FeatureFlags mMockFeatureFlags;

    private ActiveModeWarden.ModeChangeCallback mModeChangeCallback;
    private PrimaryClientModeManagerChangedCallback mPrimaryModeChangeCallback;
    private ClientModeImplListener mClientModeImplListener;
    private final WifiLinkLayerStats mOldLlStats = new WifiLinkLayerStats();
    private final WifiLinkLayerStats mNewLlStats = new WifiLinkLayerStats();
    private MockitoSession mSession;
    private long mTxBytes = 0L;
    private long mRxBytes = 0L;
    /**
     * Sets up for unit test
     */
    @Before
    public void setUp() throws Exception {
        MockitoAnnotations.initMocks(this);
        // Ensure Looper exists
        // Required by TelephonyManager.listen()
        TestLooper looper = new TestLooper();
        when(mContext.getResources()).thenReturn(mMockResources);
        when(mContext.getSystemService(Context.TELEPHONY_SERVICE)).thenReturn(mTelephonyManager);
        when(mTelephonyManager.createForSubscriptionId(anyInt())).thenReturn(mTelephonyManager);
        when(mWifiGlobals.getPollRssiIntervalMillis()).thenReturn(3000);

        mMockResources.setInteger(
                R.integer.config_wifiDataStallMinTxBad, TEST_MIN_TX_BAD);
        mMockResources.setInteger(
                R.integer.config_wifiDataStallMinTxSuccessWithoutRx,
                TEST_MIN_TX_SUCCESS_WITHOUT_RX);
        when(mDeviceConfigFacade.getDataStallDurationMs()).thenReturn(
                DeviceConfigFacade.DEFAULT_DATA_STALL_DURATION_MS);
        when(mDeviceConfigFacade.getDataStallTxTputThrKbps()).thenReturn(
                DeviceConfigFacade.DEFAULT_DATA_STALL_TX_TPUT_THR_KBPS);
        when(mDeviceConfigFacade.getDataStallRxTputThrKbps()).thenReturn(
                DeviceConfigFacade.DEFAULT_DATA_STALL_RX_TPUT_THR_KBPS);
        when(mDeviceConfigFacade.getDataStallTxFrrThr()).thenReturn(
                DeviceConfigFacade.DEFAULT_DATA_STALL_TX_FRR_THR);
        when(mDeviceConfigFacade.getChannelUtilizationThr()).thenReturn(
                DeviceConfigFacade.DEFAULT_DATA_STALL_CHANNEL_UTILIZATION_THR);
        when(mDeviceConfigFacade.getTxTputSufficientLowThrKbps()).thenReturn(
                DeviceConfigFacade.DEFAULT_TX_TPUT_SUFFICIENT_THR_LOW_KBPS);
        when(mDeviceConfigFacade.getTxTputSufficientHighThrKbps()).thenReturn(
                DeviceConfigFacade.DEFAULT_TX_TPUT_SUFFICIENT_THR_HIGH_KBPS);
        when(mDeviceConfigFacade.getRxTputSufficientLowThrKbps()).thenReturn(
                DeviceConfigFacade.DEFAULT_RX_TPUT_SUFFICIENT_THR_LOW_KBPS);
        when(mDeviceConfigFacade.getRxTputSufficientHighThrKbps()).thenReturn(
                DeviceConfigFacade.DEFAULT_RX_TPUT_SUFFICIENT_THR_HIGH_KBPS);
        when(mDeviceConfigFacade.getTputSufficientRatioThrNum()).thenReturn(
                DeviceConfigFacade.DEFAULT_TPUT_SUFFICIENT_RATIO_THR_NUM);
        when(mDeviceConfigFacade.getTputSufficientRatioThrDen()).thenReturn(
                DeviceConfigFacade.DEFAULT_TPUT_SUFFICIENT_RATIO_THR_DEN);
        when(mDeviceConfigFacade.getTxPktPerSecondThr()).thenReturn(
                DeviceConfigFacade.DEFAULT_TX_PACKET_PER_SECOND_THR);
        when(mDeviceConfigFacade.getRxPktPerSecondThr()).thenReturn(
                DeviceConfigFacade.DEFAULT_RX_PACKET_PER_SECOND_THR);
        when(mDeviceConfigFacade.getTxLinkSpeedLowThresholdMbps()).thenReturn(
                DeviceConfigFacade.DEFAULT_TX_LINK_SPEED_LOW_THRESHOLD_MBPS);
        when(mDeviceConfigFacade.getRxLinkSpeedLowThresholdMbps()).thenReturn(
                DeviceConfigFacade.DEFAULT_RX_LINK_SPEED_LOW_THRESHOLD_MBPS);

        when(mWifiInfo.getLinkSpeed()).thenReturn(10);
        when(mWifiInfo.getRxLinkSpeedMbps()).thenReturn(10);
        when(mWifiInfo.getFrequency()).thenReturn(TEST_FREQUENCY);
        when(mWifiInfo.getBSSID()).thenReturn("5G_WiFi");
        when(mWifiInfo.getRssi()).thenReturn(TEST_RSSI);
        when(mClock.getElapsedSinceBootMillis()).thenReturn(TEST_ELAPSED_TIME_MS);

        mWifiDataStall = new WifiDataStall(mWifiMetrics, mContext,
                mDeviceConfigFacade, mWifiChannelUtilization, mClock, mHandler,
                mThroughputPredictor, mActiveModeWarden, mClientModeImplMonitor,
                mWifiGlobals, mMockWifiDataStallHelper, mMockWifiVoipDetector, mMockFeatureFlags);
        mWifiDataStall.enableVerboseLogging(true);
        mOldLlStats.txmpdu_be = 1000;
        mOldLlStats.retries_be = 1000;
        mOldLlStats.lostmpdu_be = 3000;
        mOldLlStats.rxmpdu_be = 4000;
        mOldLlStats.timeStampInMs = 10000;

        mNewLlStats.txmpdu_be = 2 * mOldLlStats.txmpdu_be;
        mNewLlStats.retries_be = 10 * mOldLlStats.retries_be;
        mNewLlStats.lostmpdu_be = mOldLlStats.lostmpdu_be;
        mNewLlStats.rxmpdu_be = mOldLlStats.rxmpdu_be + 130;
        mNewLlStats.timeStampInMs = mOldLlStats.timeStampInMs
                + WifiDataStall.MAX_MS_DELTA_FOR_DATA_STALL - 1;
        when(mWifiChannelUtilization.getUtilizationRatio(anyInt())).thenReturn(10);
        when(mThroughputPredictor.predictTxThroughput(any(), anyInt(), anyInt(), anyInt()))
                .thenReturn(50);
        when(mThroughputPredictor.predictRxThroughput(any(), anyInt(), anyInt(), anyInt()))
                .thenReturn(150);
        when(mActiveModeWarden.getPrimaryClientModeManager()).thenReturn(mClientModeManager);
        when(mMockWifiDataStallHelper.getLinkLayerStatsDeltas(any(), any()))
                .thenReturn(mMockDeltas);
        when(mMockDeltas.getTimeStampDeltaMs())
                .thenReturn(DeviceConfigFacade.DEFAULT_DATA_STALL_DURATION_MS);
        when(mMockWifiDataStallHelper.getChannelUtilization(any(), any(), anyInt()))
                .thenReturn(Math.round((float) TEST_CCA_LEVEL * 100 / 256));
        when(mMockWifiDataStallHelper.getThroughput(anyInt(), anyInt(), anyInt()))
                .thenReturn(mMockTxThroughput);
        when(mMockWifiDataStallHelper.getThroughput(anyInt(), anyInt()))
                .thenReturn(mMockRxThroughput);

        ArgumentCaptor<ActiveModeWarden.ModeChangeCallback> modeChangeCallbackArgumentCaptor =
                ArgumentCaptor.forClass(ActiveModeWarden.ModeChangeCallback.class);
        verify(mActiveModeWarden).registerModeChangeCallback(
                modeChangeCallbackArgumentCaptor.capture());
        mModeChangeCallback = modeChangeCallbackArgumentCaptor.getValue();
        ArgumentCaptor<PrimaryClientModeManagerChangedCallback>
                primaryModeChangeCallbackArgumentCaptor =
                ArgumentCaptor.forClass(PrimaryClientModeManagerChangedCallback.class);
        verify(mActiveModeWarden).registerPrimaryClientModeManagerChangedCallback(
                primaryModeChangeCallbackArgumentCaptor.capture());
        mPrimaryModeChangeCallback = primaryModeChangeCallbackArgumentCaptor.getValue();
        ArgumentCaptor<ClientModeImplListener> clientModeImplListenerArgumentCaptor =
                ArgumentCaptor.forClass(ClientModeImplListener.class);
        verify(mClientModeImplMonitor).registerListener(
                clientModeImplListenerArgumentCaptor.capture());
        mClientModeImplListener = clientModeImplListenerArgumentCaptor.getValue();
        mPrimaryModeChangeCallback.onChange(null, mock(ConcreteClientModeManager.class));
        setUpWifiBytes(1, 1);
        clearInvocations(mWifiMetrics);
    }

    private void setUpWifiBytes(long txBytes, long rxBytes) {
        mTxBytes = txBytes;
        mRxBytes = rxBytes;
    }

    /**
     * Verify that LinkLayerStats for WifiIsUnusableEvent is correctly updated
     */
    private void verifyUpdateWifiIsUnusableLinkLayerStats() {
        verify(mWifiMetrics).updateWifiIsUnusableLinkLayerStats(mMockDeltas);
    }

    private PhoneStateListener mockPhoneStateListener() {
        PhoneStateListener dataConnectionStateListener = null;
        /* Capture the PhoneStateListener */
        ArgumentCaptor<PhoneStateListener> phoneStateListenerCaptor =
                ArgumentCaptor.forClass(PhoneStateListener.class);
        verify(mTelephonyManager).listen(phoneStateListenerCaptor.capture(),
                eq(PhoneStateListener.LISTEN_DATA_CONNECTION_STATE));
        dataConnectionStateListener = phoneStateListenerCaptor.getValue();
        assertNotNull(dataConnectionStateListener);
        return dataConnectionStateListener;
    }

    private void setWifiEnabled(boolean enabled) {
        if (enabled) {
            when(mActiveModeWarden.getPrimaryClientModeManagerNullable())
                    .thenReturn(mock(ConcreteClientModeManager.class));
            mModeChangeCallback.onActiveModeManagerAdded(mock(ConcreteClientModeManager.class));
        } else {
            when(mActiveModeWarden.getPrimaryClientModeManagerNullable()).thenReturn(null);
            mModeChangeCallback.onActiveModeManagerRemoved(mock(ConcreteClientModeManager.class));
        }
    }

    /**
     * Test cellular data connection is on and then off
     */
    @Test
    public void testCellularDataConnectionOnOff() throws Exception {
        setWifiEnabled(false);
        setWifiEnabled(true);

        PhoneStateListener phoneStateListener = mockPhoneStateListener();
        phoneStateListener.onDataConnectionStateChanged(TelephonyManager.DATA_CONNECTED,
                TelephonyManager.NETWORK_TYPE_LTE);
        assertEquals(true, mWifiDataStall.isCellularDataAvailable());
        verify(mClientModeManager).onCellularConnectivityChanged(
                WifiDataStall.CELLULAR_DATA_AVAILABLE);
        phoneStateListener.onDataConnectionStateChanged(
                TelephonyManager.DATA_DISCONNECTED, TelephonyManager.NETWORK_TYPE_LTE);
        assertEquals(false, mWifiDataStall.isCellularDataAvailable());
        verify(mClientModeManager).onCellularConnectivityChanged(
                WifiDataStall.CELLULAR_DATA_NOT_AVAILABLE);
        setWifiEnabled(false);
        verify(mTelephonyManager, times(1)).listen(phoneStateListener,
                PhoneStateListener.LISTEN_NONE);
        setWifiEnabled(false);
        verify(mTelephonyManager, times(1)).listen(phoneStateListener,
                PhoneStateListener.LISTEN_NONE);
    }

    /**
     * Verify that resetPhoneStateListener re-registers the phoneStateListener so that it is
     * listening to changes to the default data subription.
     */
    @Test
    public void testCellularDataListenerReset() throws Exception {
        setWifiEnabled(false);
        setWifiEnabled(true);

        PhoneStateListener phoneStateListener = mockPhoneStateListener();
        // Verify 0 unregister and 1 register call to TelephonyManager
        verify(mTelephonyManager, never()).listen(phoneStateListener,
                PhoneStateListener.LISTEN_NONE);
        verify(mTelephonyManager, times(1)).listen(phoneStateListener,
                PhoneStateListener.LISTEN_DATA_CONNECTION_STATE);

        // Verify that resetPhoneStateListener will unregister the listener and the register it.
        mWifiDataStall.resetPhoneStateListener();
        verify(mTelephonyManager, times(1)).listen(phoneStateListener,
                PhoneStateListener.LISTEN_NONE);
        verify(mTelephonyManager, times(2)).listen(phoneStateListener,
                PhoneStateListener.LISTEN_DATA_CONNECTION_STATE);
        verify(mClientModeManager).onCellularConnectivityChanged(
                WifiDataStall.CELLULAR_DATA_UNKNOWN);

        // Verify the phone state listener still works
        phoneStateListener.onDataConnectionStateChanged(TelephonyManager.DATA_CONNECTED,
                TelephonyManager.NETWORK_TYPE_LTE);
        assertEquals(true, mWifiDataStall.isCellularDataAvailable());
        verify(mClientModeManager).onCellularConnectivityChanged(
                WifiDataStall.CELLULAR_DATA_AVAILABLE);
    }

    @Test
    public void verifyGetThroughputPredictorSpeeds() throws Exception {
        WifiDataStall.Speeds speeds;

        speeds = mWifiDataStall.getThrouhgputPredictorSpeeds(mWifiInfo, mCapabilities);
        assertEquals(150_000, speeds.DownstreamKbps);
        assertEquals(50_000, speeds.UpstreamKbps);

        speeds = mWifiDataStall.getThrouhgputPredictorSpeeds(null, mCapabilities);
        assertEquals(WifiDataStall.INVALID_THROUGHPUT, speeds.DownstreamKbps);
        assertEquals(WifiDataStall.INVALID_THROUGHPUT, speeds.UpstreamKbps);

        speeds = mWifiDataStall.getThrouhgputPredictorSpeeds(mWifiInfo, null);
        assertEquals(WifiDataStall.INVALID_THROUGHPUT, speeds.DownstreamKbps);
        assertEquals(WifiDataStall.INVALID_THROUGHPUT, speeds.UpstreamKbps);
    }

    @Test
    public void checkDataStallAndThroughputSufficiency_newStatsIsNull_returnUnknown()
            throws Exception {
        assertEquals(WifiIsUnusableEvent.TYPE_UNKNOWN, mWifiDataStall
                .checkDataStallAndThroughputSufficiency(TEST_IFACE_NAME,
                        mCapabilities, null, mWifiInfo, mTxBytes, mRxBytes));
        verify(mWifiMetrics, never()).updateWifiIsUnusableLinkLayerStats(any());
        assertNull(mWifiDataStall.mOldStats);
    }

    @Test
    public void checkDataStallAndThroughputSufficiency_invalidTxLinkSpeed_returnUnknown()
            throws Exception {
        when(mWifiInfo.getLinkSpeed()).thenReturn(-1);

        assertEquals(WifiIsUnusableEvent.TYPE_UNKNOWN, mWifiDataStall
                .checkDataStallAndThroughputSufficiency(TEST_IFACE_NAME,
                        mCapabilities, mNewLlStats, mWifiInfo, mTxBytes, mRxBytes));

        verify(mWifiMetrics, never()).updateWifiIsUnusableLinkLayerStats(any());
        assertNull(mWifiDataStall.mOldStats);
    }

    @Test
    public void checkDataStallAndThroughputSufficiency_invalidRxLinkSpeed_returnUnknown()
            throws Exception {
        when(mWifiInfo.getRxLinkSpeedMbps()).thenReturn(-1);

        assertEquals(WifiIsUnusableEvent.TYPE_UNKNOWN, mWifiDataStall
                .checkDataStallAndThroughputSufficiency(TEST_IFACE_NAME,
                        mCapabilities, mNewLlStats, mWifiInfo, mTxBytes, mRxBytes));

        verify(mWifiMetrics, never()).updateWifiIsUnusableLinkLayerStats(any());
        assertNull(mWifiDataStall.mOldStats);
    }

    @Test
    public void checkDataStallAndThroughputSufficiency_invalidRssi_returnUnknown()
            throws Exception {
        when(mWifiInfo.getRssi()).thenReturn(WifiInfo.INVALID_RSSI);

        assertEquals(WifiIsUnusableEvent.TYPE_UNKNOWN, mWifiDataStall
                .checkDataStallAndThroughputSufficiency(TEST_IFACE_NAME, mCapabilities, mNewLlStats,
                        mWifiInfo, mTxBytes, mRxBytes));

        verify(mWifiMetrics, never()).updateWifiIsUnusableLinkLayerStats(any());
        assertNull(mWifiDataStall.mOldStats);
    }

    @Test
    public void checkDataStallAndThroughputSufficiency_invalidCapabilities_returnUnknown()
            throws Exception {
        assertEquals(WifiIsUnusableEvent.TYPE_UNKNOWN, mWifiDataStall
                .checkDataStallAndThroughputSufficiency(TEST_IFACE_NAME,
                        null, mNewLlStats, mWifiInfo, mTxBytes, mRxBytes));

        verify(mWifiMetrics, never()).updateWifiIsUnusableLinkLayerStats(any());
        assertNull(mWifiDataStall.mOldStats);
    }

    @Test
    public void checkDataStallAndThroughputSufficiency_firstPoll_returnUnknown()
            throws Exception {
        assertEquals(WifiIsUnusableEvent.TYPE_UNKNOWN, mWifiDataStall
                .checkDataStallAndThroughputSufficiency(TEST_IFACE_NAME,
                        mCapabilities, mNewLlStats, mWifiInfo, mTxBytes, mRxBytes));

        verify(mWifiMetrics).incrementChannelUtilizationCount(TEST_CCA_LEVEL,
                TEST_FREQUENCY);
        verify(mWifiMetrics, never()).updateWifiIsUnusableLinkLayerStats(any());
        assertNotNull(mWifiDataStall.mOldStats);
        verify(mWifiMetrics).resetWifiIsUnusableLinkLayerStats();
    }

    @Test
    public void checkDataStallAndThroughputSufficiency_deltaTimeStampTooSmall_returnUnknown()
            throws Exception {
        when(mMockDeltas.getTimeStampDeltaMs())
                .thenReturn(DeviceConfigFacade.DEFAULT_DATA_STALL_DURATION_MS - 1);

        // First poll after new association.
        assertEquals(WifiIsUnusableEvent.TYPE_UNKNOWN,
                mWifiDataStall.checkDataStallAndThroughputSufficiency(
                        TEST_IFACE_NAME, mCapabilities, mOldLlStats, mWifiInfo, mTxBytes,
                        mRxBytes));
        assertEquals(mOldLlStats, mWifiDataStall.mOldStats);

        // Second poll after new association.
        assertEquals(WifiIsUnusableEvent.TYPE_UNKNOWN, mWifiDataStall
                .checkDataStallAndThroughputSufficiency(TEST_IFACE_NAME,
                        mCapabilities, mNewLlStats, mWifiInfo, mTxBytes, mRxBytes));
        verify(mWifiMetrics, never()).updateWifiIsUnusableLinkLayerStats(any());
        // mNewLlStats is not copied to mOldStats.
        assertEquals(mOldLlStats, mWifiDataStall.mOldStats);
    }

    @Test
    public void checkDataStallAndThroughputSufficiency_deltaTimeStampTooBig_returnUnknown()
            throws Exception {
        when(mMockDeltas.isInvalid()).thenReturn(false);
        when(mMockDeltas.getTimeStampDeltaMs()).thenReturn(
                WifiDataStall.MAX_MS_DELTA_FOR_DATA_STALL + 1);

        // 1st poll (oldStats is null, deltas is used)
        assertEquals(WifiIsUnusableEvent.TYPE_UNKNOWN, mWifiDataStall
                .checkDataStallAndThroughputSufficiency(TEST_IFACE_NAME,
                        mCapabilities, mOldLlStats, mWifiInfo, mTxBytes, mRxBytes));
        // 2nd poll (oldStats is not null, deltas is used)
        assertEquals(WifiIsUnusableEvent.TYPE_UNKNOWN, mWifiDataStall
                .checkDataStallAndThroughputSufficiency(TEST_IFACE_NAME,
                        mCapabilities, mOldLlStats, mWifiInfo, mTxBytes, mRxBytes));

        verifyUpdateWifiIsUnusableLinkLayerStats();
        verify(mWifiMetrics, never()).logWifiIsUnusableEvent(any(), anyInt());
    }

    @Test
    public void checkDataStallAndThroughputSufficiency_deltaInvalid_returnUnknown()
            throws Exception {
        when(mMockDeltas.isInvalid()).thenReturn(true);

        // First poll after new association.
        assertEquals(WifiIsUnusableEvent.TYPE_UNKNOWN, mWifiDataStall
                .checkDataStallAndThroughputSufficiency(TEST_IFACE_NAME,
                        mCapabilities, mOldLlStats, mWifiInfo, mTxBytes, mRxBytes));
        // Second poll after new association.
        assertEquals(WifiIsUnusableEvent.TYPE_UNKNOWN, mWifiDataStall
                .checkDataStallAndThroughputSufficiency(TEST_IFACE_NAME,
                        mCapabilities, mNewLlStats, mWifiInfo, mTxBytes, mRxBytes));

        verify(mWifiMetrics, never()).updateWifiIsUnusableLinkLayerStats(any());
        // mNewLlStats is copied to mOldStats.
        assertEquals(mNewLlStats, mWifiDataStall.mOldStats);
    }

    @Test
    public void checkDataStallAndThroughputSufficiency_trafficLow_returnUnknown()
            throws Exception {
        when(mMockDeltas.isInvalid()).thenReturn(false);
        when(mMockDeltas.isTxTrafficHigh()).thenReturn(false);
        when(mMockDeltas.isRxTrafficHigh()).thenReturn(false);
        when(mMockTxThroughput.getDataStall(anyBoolean())).thenReturn(true);
        when(mMockRxThroughput.getDataStall(anyBoolean())).thenReturn(true);

        // First poll after new association.
        assertEquals(WifiIsUnusableEvent.TYPE_UNKNOWN, mWifiDataStall
                .checkDataStallAndThroughputSufficiency(TEST_IFACE_NAME,
                        mCapabilities, mOldLlStats, mWifiInfo, mTxBytes, mRxBytes));
        assertEquals(mOldLlStats, mWifiDataStall.mOldStats);
        assertNotEquals(WifiDataStall.INVALID_THROUGHPUT, mWifiDataStall.getTxThroughputKbps());
        assertNotEquals(WifiDataStall.INVALID_THROUGHPUT, mWifiDataStall.getRxThroughputKbps());
        verify(mWifiMetrics, never()).updateWifiIsUnusableLinkLayerStats(any());

        // Second poll after new association.
        assertEquals(WifiIsUnusableEvent.TYPE_UNKNOWN, mWifiDataStall
                .checkDataStallAndThroughputSufficiency(TEST_IFACE_NAME,
                        mCapabilities, mNewLlStats, mWifiInfo, mTxBytes, mRxBytes));
        verify(mWifiMetrics, times(1)).updateWifiIsUnusableLinkLayerStats(any());
    }

    @Test
    public void checkDataStallAndThroughputSufficiency_noDataStall_returnUnknown()
            throws Exception {
        when(mMockDeltas.isInvalid()).thenReturn(false);
        when(mMockDeltas.isTxTrafficHigh()).thenReturn(true);
        when(mMockDeltas.isRxTrafficHigh()).thenReturn(true);
        when(mMockTxThroughput.getTputKbps()).thenReturn(TEST_TX_THROUGHPUT_KBPS);
        when(mMockRxThroughput.getTputKbps()).thenReturn(TEST_RX_THROUGHPUT_KBPS);
        when(mMockTxThroughput.getDataStall(anyBoolean())).thenReturn(false);
        when(mMockRxThroughput.getDataStall(anyBoolean())).thenReturn(false);

        // First poll after new association.
        assertEquals(WifiIsUnusableEvent.TYPE_UNKNOWN,
                mWifiDataStall.checkDataStallAndThroughputSufficiency(
                        TEST_IFACE_NAME, mCapabilities, mOldLlStats, mWifiInfo, mTxBytes,
                        mRxBytes));
        assertEquals(mOldLlStats, mWifiDataStall.mOldStats);
        verify(mWifiMetrics, never()).updateWifiIsUnusableLinkLayerStats(any());

        // Second poll after new association.
        assertEquals(WifiIsUnusableEvent.TYPE_UNKNOWN, mWifiDataStall
                .checkDataStallAndThroughputSufficiency(TEST_IFACE_NAME,
                        mCapabilities, mNewLlStats, mWifiInfo, mTxBytes, mRxBytes));
        verify(mWifiMetrics, times(1)).updateWifiIsUnusableLinkLayerStats(any());
        assertEquals(TEST_TX_THROUGHPUT_KBPS, mWifiDataStall.getTxThroughputKbps());
        assertEquals(TEST_RX_THROUGHPUT_KBPS, mWifiDataStall.getRxThroughputKbps());
    }

    @Test
    public void checkDataStallAndThroughputSufficiency_txDataStall_returnUnknown()
            throws Exception {
        when(mMockDeltas.isInvalid()).thenReturn(false);
        when(mMockDeltas.isTxTrafficHigh()).thenReturn(true);
        when(mMockDeltas.isRxTrafficHigh()).thenReturn(true);
        when(mMockTxThroughput.getDataStall(anyBoolean())).thenReturn(true);
        when(mMockRxThroughput.getDataStall(anyBoolean())).thenReturn(false);

        // First poll after new association.
        assertEquals(WifiIsUnusableEvent.TYPE_UNKNOWN,
                mWifiDataStall.checkDataStallAndThroughputSufficiency(
                        TEST_IFACE_NAME, mCapabilities, mOldLlStats, mWifiInfo, mTxBytes,
                        mRxBytes));
        assertEquals(mOldLlStats, mWifiDataStall.mOldStats);
        verify(mWifiMetrics, never()).updateWifiIsUnusableLinkLayerStats(any());

        // Second poll after new association.
        assertEquals(WifiIsUnusableEvent.TYPE_UNKNOWN, mWifiDataStall
                .checkDataStallAndThroughputSufficiency(TEST_IFACE_NAME,
                        mCapabilities, mNewLlStats, mWifiInfo, mTxBytes, mRxBytes));
        verify(mWifiMetrics, times(1)).updateWifiIsUnusableLinkLayerStats(any());
    }

    @Test
    public void checkDataStallAndThroughputSufficiency_rxDataStall_returnUnknown()
            throws Exception {
        when(mMockDeltas.isInvalid()).thenReturn(false);
        when(mMockDeltas.isTxTrafficHigh()).thenReturn(true);
        when(mMockDeltas.isRxTrafficHigh()).thenReturn(true);
        when(mMockTxThroughput.getDataStall(anyBoolean())).thenReturn(false);
        when(mMockRxThroughput.getDataStall(anyBoolean())).thenReturn(true);

        // First poll after new association.
        assertEquals(WifiIsUnusableEvent.TYPE_UNKNOWN,
                mWifiDataStall.checkDataStallAndThroughputSufficiency(
                        TEST_IFACE_NAME, mCapabilities, mOldLlStats, mWifiInfo, mTxBytes,
                        mRxBytes));
        assertEquals(mOldLlStats, mWifiDataStall.mOldStats);
        verify(mWifiMetrics, never()).updateWifiIsUnusableLinkLayerStats(any());

        // Second poll after new association.
        assertEquals(WifiIsUnusableEvent.TYPE_UNKNOWN, mWifiDataStall
                .checkDataStallAndThroughputSufficiency(TEST_IFACE_NAME,
                        mCapabilities, mNewLlStats, mWifiInfo, mTxBytes, mRxBytes));
        verify(mWifiMetrics, times(1)).updateWifiIsUnusableLinkLayerStats(any());
    }

    @Test
    public void checkDataStallAndThroughputSufficiency_bothDataStall_returnUnknown()
            throws Exception {
        when(mMockDeltas.isInvalid()).thenReturn(false);
        when(mMockDeltas.isTxTrafficHigh()).thenReturn(true);
        when(mMockDeltas.isRxTrafficHigh()).thenReturn(true);
        when(mMockTxThroughput.getDataStall(anyBoolean())).thenReturn(true);
        when(mMockRxThroughput.getDataStall(anyBoolean())).thenReturn(true);
        when(mMockTxThroughput.getTputKbps()).thenReturn(TEST_TX_THROUGHPUT_KBPS);
        when(mMockRxThroughput.getTputKbps()).thenReturn(TEST_RX_THROUGHPUT_KBPS);

        // First poll after new association.
        assertEquals(WifiIsUnusableEvent.TYPE_UNKNOWN,
                mWifiDataStall.checkDataStallAndThroughputSufficiency(
                        TEST_IFACE_NAME, mCapabilities, mOldLlStats, mWifiInfo, mTxBytes,
                        mRxBytes));
        assertEquals(mOldLlStats, mWifiDataStall.mOldStats);
        verify(mWifiMetrics, never()).updateWifiIsUnusableLinkLayerStats(any());

        // Second poll after new association.
        assertEquals(WifiIsUnusableEvent.TYPE_UNKNOWN, mWifiDataStall
                .checkDataStallAndThroughputSufficiency(TEST_IFACE_NAME,
                        mCapabilities, mNewLlStats, mWifiInfo, mTxBytes, mRxBytes));
        verify(mWifiMetrics, times(1)).updateWifiIsUnusableLinkLayerStats(any());
    }

    @Test
    public void checkDataStallAndThroughputSufficiency_twoTxDataStall_returnBadTx()
            throws Exception {
        when(mMockDeltas.isInvalid()).thenReturn(false);
        when(mMockDeltas.isTxTrafficHigh()).thenReturn(true);
        when(mMockDeltas.isRxTrafficHigh()).thenReturn(true);
        when(mMockTxThroughput.getDataStall(anyBoolean())).thenReturn(true);
        when(mMockRxThroughput.getDataStall(anyBoolean())).thenReturn(false);

        // First poll after new association.
        assertEquals(WifiIsUnusableEvent.TYPE_UNKNOWN,
                mWifiDataStall.checkDataStallAndThroughputSufficiency(
                        TEST_IFACE_NAME, mCapabilities, mOldLlStats, mWifiInfo, mTxBytes,
                        mRxBytes));
        assertEquals(mOldLlStats, mWifiDataStall.mOldStats);
        verify(mWifiMetrics, never()).updateWifiIsUnusableLinkLayerStats(any());

        // Second poll after new association.
        when(mClock.getElapsedSinceBootMillis()).thenReturn(
                TEST_ELAPSED_TIME_MS + DeviceConfigFacade.DEFAULT_DATA_STALL_DURATION_MS);
        assertEquals(WifiIsUnusableEvent.TYPE_UNKNOWN, mWifiDataStall
                .checkDataStallAndThroughputSufficiency(TEST_IFACE_NAME,
                        mCapabilities, mNewLlStats, mWifiInfo, mTxBytes, mRxBytes));
        verify(mWifiMetrics, times(1)).updateWifiIsUnusableLinkLayerStats(any());

        // Third poll after new association.
        when(mClock.getElapsedSinceBootMillis()).thenReturn(
                TEST_ELAPSED_TIME_MS + DeviceConfigFacade.DEFAULT_DATA_STALL_DURATION_MS * 2);
        assertEquals(WifiIsUnusableEvent.TYPE_DATA_STALL_BAD_TX, mWifiDataStall
                .checkDataStallAndThroughputSufficiency(TEST_IFACE_NAME,
                        mCapabilities, mNewLlStats, mWifiInfo, mTxBytes, mRxBytes));
        verify(mWifiMetrics, times(2)).updateWifiIsUnusableLinkLayerStats(any());
    }

    @Test
    public void checkDataStallAndThroughputSufficiency_twoLowThroughputDataStall_returnLowThroughput()
            throws Exception {
        when(mMockFeatureFlags.newMlScorer()).thenReturn(true);
        when(mMockDeltas.isInvalid()).thenReturn(false);
        when(mMockDeltas.isTxTrafficHigh()).thenReturn(true);
        when(mMockDeltas.isRxTrafficHigh()).thenReturn(true);
        when(mMockTxThroughput.isLowThroughput()).thenReturn(true);

        // First poll after new association.
        assertEquals(WifiIsUnusableEvent.TYPE_UNKNOWN,
                mWifiDataStall.checkDataStallAndThroughputSufficiency(
                        TEST_IFACE_NAME, mCapabilities, mOldLlStats, mWifiInfo, mTxBytes,
                        mRxBytes));
        assertEquals(mOldLlStats, mWifiDataStall.mOldStats);
        verify(mWifiMetrics, never()).updateWifiIsUnusableLinkLayerStats(any());

        // Second poll after new association.
        when(mClock.getElapsedSinceBootMillis()).thenReturn(
                TEST_ELAPSED_TIME_MS + DeviceConfigFacade.DEFAULT_DATA_STALL_DURATION_MS);
        assertEquals(WifiIsUnusableEvent.TYPE_UNKNOWN, mWifiDataStall
                .checkDataStallAndThroughputSufficiency(TEST_IFACE_NAME,
                        mCapabilities, mNewLlStats, mWifiInfo, mTxBytes, mRxBytes));
        verify(mWifiMetrics, times(1)).updateWifiIsUnusableLinkLayerStats(any());

        // Third poll after new association.
        when(mClock.getElapsedSinceBootMillis()).thenReturn(
                TEST_ELAPSED_TIME_MS + DeviceConfigFacade.DEFAULT_DATA_STALL_DURATION_MS * 2);
        assertEquals(WifiIsUnusableEvent.TYPE_DATA_STALL_LOW_THROUGHPUT, mWifiDataStall
                .checkDataStallAndThroughputSufficiency(TEST_IFACE_NAME,
                        mCapabilities, mNewLlStats, mWifiInfo, mTxBytes, mRxBytes));
        verify(mWifiMetrics, times(2)).updateWifiIsUnusableLinkLayerStats(any());
        verify(mWifiMetrics).logWifiIsUnusableEvent(TEST_IFACE_NAME,
                WifiIsUnusableEvent.TYPE_DATA_STALL_LOW_THROUGHPUT);
    }

    @Test
    public void checkDataStallAndThroughputSufficiency_twoHighRetryDataStall_returnHighRetry()
            throws Exception {
        when(mMockFeatureFlags.newMlScorer()).thenReturn(true);
        when(mMockDeltas.isInvalid()).thenReturn(false);
        when(mMockDeltas.isTxTrafficHigh()).thenReturn(true);
        when(mMockDeltas.isRxTrafficHigh()).thenReturn(true);
        when(mMockTxThroughput.isHighRetry()).thenReturn(true);

        // First poll after new association.
        assertEquals(WifiIsUnusableEvent.TYPE_UNKNOWN,
                mWifiDataStall.checkDataStallAndThroughputSufficiency(
                        TEST_IFACE_NAME, mCapabilities, mOldLlStats, mWifiInfo, mTxBytes,
                        mRxBytes));
        assertEquals(mOldLlStats, mWifiDataStall.mOldStats);
        verify(mWifiMetrics, never()).updateWifiIsUnusableLinkLayerStats(any());

        // Second poll after new association.
        when(mClock.getElapsedSinceBootMillis()).thenReturn(
                TEST_ELAPSED_TIME_MS + DeviceConfigFacade.DEFAULT_DATA_STALL_DURATION_MS);
        assertEquals(WifiIsUnusableEvent.TYPE_UNKNOWN, mWifiDataStall
                .checkDataStallAndThroughputSufficiency(TEST_IFACE_NAME,
                        mCapabilities, mNewLlStats, mWifiInfo, mTxBytes, mRxBytes));
        verify(mWifiMetrics, times(1)).updateWifiIsUnusableLinkLayerStats(any());

        // Third poll after new association.
        when(mClock.getElapsedSinceBootMillis()).thenReturn(
                TEST_ELAPSED_TIME_MS + DeviceConfigFacade.DEFAULT_DATA_STALL_DURATION_MS * 2);
        assertEquals(WifiIsUnusableEvent.TYPE_DATA_STALL_HIGH_RETRY, mWifiDataStall
                .checkDataStallAndThroughputSufficiency(TEST_IFACE_NAME,
                        mCapabilities, mNewLlStats, mWifiInfo, mTxBytes, mRxBytes));
        verify(mWifiMetrics, times(2)).updateWifiIsUnusableLinkLayerStats(any());
        verify(mWifiMetrics).logWifiIsUnusableEvent(TEST_IFACE_NAME,
                WifiIsUnusableEvent.TYPE_DATA_STALL_HIGH_RETRY);
    }

    @Test
    public void checkDataStallAndThroughputSufficiency_twoTxDataStallVoip_returnBadTxVoip()
            throws Exception {
        assumeTrue(SdkLevel.isAtLeastV());
        when(mMockDeltas.isInvalid()).thenReturn(false);
        when(mMockDeltas.isTxTrafficHigh()).thenReturn(true);
        when(mMockDeltas.isRxTrafficHigh()).thenReturn(true);
        when(mMockTxThroughput.getDataStall(anyBoolean())).thenReturn(true);
        when(mMockRxThroughput.getDataStall(anyBoolean())).thenReturn(false);
        when(mMockFeatureFlags.handleL2DataStallInMlScorer()).thenReturn(true);
        when(mMockWifiVoipDetector.isWifiVoipOn()).thenReturn(true);

        // First poll after new association.
        assertEquals(WifiIsUnusableEvent.TYPE_UNKNOWN,
                mWifiDataStall.checkDataStallAndThroughputSufficiency(
                        TEST_IFACE_NAME, mCapabilities, mOldLlStats, mWifiInfo, mTxBytes,
                        mRxBytes));
        assertEquals(mOldLlStats, mWifiDataStall.mOldStats);
        verify(mWifiMetrics, never()).updateWifiIsUnusableLinkLayerStats(any());

        // Second poll after new association.
        when(mClock.getElapsedSinceBootMillis()).thenReturn(
                TEST_ELAPSED_TIME_MS + DeviceConfigFacade.DEFAULT_DATA_STALL_DURATION_MS);
        assertEquals(WifiIsUnusableEvent.TYPE_UNKNOWN, mWifiDataStall
                .checkDataStallAndThroughputSufficiency(TEST_IFACE_NAME,
                        mCapabilities, mNewLlStats, mWifiInfo, mTxBytes, mRxBytes));
        verify(mWifiMetrics, times(1)).updateWifiIsUnusableLinkLayerStats(any());

        // Third poll after new association.
        when(mClock.getElapsedSinceBootMillis()).thenReturn(
                TEST_ELAPSED_TIME_MS + DeviceConfigFacade.DEFAULT_DATA_STALL_DURATION_MS * 2);
        assertEquals(WifiIsUnusableEvent.TYPE_DATA_STALL_BAD_TX_VOIP, mWifiDataStall
                .checkDataStallAndThroughputSufficiency(TEST_IFACE_NAME,
                        mCapabilities, mNewLlStats, mWifiInfo, mTxBytes, mRxBytes));
        verify(mWifiMetrics, times(2)).updateWifiIsUnusableLinkLayerStats(any());
    }

    @Test
    public void checkDataStallAndThroughputSufficiency_notConservativeTxDataStall_returnUnknown()
            throws Exception {
        when(mMockDeltas.isInvalid()).thenReturn(false);
        when(mMockDeltas.isTxTrafficHigh()).thenReturn(true);
        when(mMockDeltas.isRxTrafficHigh()).thenReturn(true);
        when(mMockTxThroughput.getDataStall(anyBoolean())).thenReturn(true);
        when(mMockRxThroughput.getDataStall(anyBoolean())).thenReturn(false);

        // First poll after new association.
        assertEquals(WifiIsUnusableEvent.TYPE_UNKNOWN,
                mWifiDataStall.checkDataStallAndThroughputSufficiency(
                        TEST_IFACE_NAME, mCapabilities, mOldLlStats, mWifiInfo, mTxBytes,
                        mRxBytes));
        assertEquals(mOldLlStats, mWifiDataStall.mOldStats);
        verify(mWifiMetrics, never()).updateWifiIsUnusableLinkLayerStats(any());

        // Second poll after new association.
        when(mClock.getElapsedSinceBootMillis()).thenReturn(
                TEST_ELAPSED_TIME_MS + DeviceConfigFacade.DEFAULT_DATA_STALL_DURATION_MS);
        assertEquals(WifiIsUnusableEvent.TYPE_UNKNOWN, mWifiDataStall
                .checkDataStallAndThroughputSufficiency(TEST_IFACE_NAME,
                        mCapabilities, mNewLlStats, mWifiInfo, mTxBytes, mRxBytes));
        verify(mWifiMetrics, times(1)).updateWifiIsUnusableLinkLayerStats(any());

        // Third poll after new association.
        when(mMockTxThroughput.getDataStall(anyBoolean())).thenReturn(false);
        when(mClock.getElapsedSinceBootMillis()).thenReturn(
                TEST_ELAPSED_TIME_MS + DeviceConfigFacade.DEFAULT_DATA_STALL_DURATION_MS * 2);
        assertEquals(WifiIsUnusableEvent.TYPE_UNKNOWN, mWifiDataStall
                .checkDataStallAndThroughputSufficiency(TEST_IFACE_NAME,
                        mCapabilities, mNewLlStats, mWifiInfo, mTxBytes, mRxBytes));

        // Fourth poll after new association.
        when(mClock.getElapsedSinceBootMillis()).thenReturn(
                TEST_ELAPSED_TIME_MS + DeviceConfigFacade.DEFAULT_DATA_STALL_DURATION_MS * 3);
        assertEquals(WifiIsUnusableEvent.TYPE_UNKNOWN, mWifiDataStall
                .checkDataStallAndThroughputSufficiency(TEST_IFACE_NAME,
                        mCapabilities, mNewLlStats, mWifiInfo, mTxBytes, mRxBytes));
    }

    @Test
    public void verifyDataStallTxFailureAfterConnectionEnd() throws Exception {
        checkDataStallAndThroughputSufficiency_twoTxDataStall_returnBadTx();
        clearInvocations(mWifiMetrics);

        ConcreteClientModeManager cmm = mock(ConcreteClientModeManager.class);
        when(cmm.getRole()).thenReturn(ROLE_CLIENT_PRIMARY);
        mClientModeImplListener.onConnectionEnd(cmm);

        clearInvocations(mWifiMetrics);
        mWifiDataStall.mOldStats = null;
        checkDataStallAndThroughputSufficiency_twoTxDataStall_returnBadTx();
    }

    @Test
    public void verifyDataStallTxFailureAfterWifiToggle() throws Exception {
        checkDataStallAndThroughputSufficiency_twoTxDataStall_returnBadTx();
        clearInvocations(mWifiMetrics);

        // Wifi off
        mPrimaryModeChangeCallback.onChange(mock(ConcreteClientModeManager.class), null);
        // Wifi on.
        mPrimaryModeChangeCallback.onChange(null, mock(ConcreteClientModeManager.class));

        clearInvocations(mWifiMetrics);
        mWifiDataStall.mOldStats = null;
        checkDataStallAndThroughputSufficiency_twoTxDataStall_returnBadTx();
    }

    /**
     * Verify that metrics get reset when there is a reset in WifiLinkLayerStats
     */
    @Test
    public void verifyReset() throws Exception {
        assertEquals(WifiIsUnusableEvent.TYPE_UNKNOWN, mWifiDataStall
                .checkDataStallAndThroughputSufficiency(TEST_IFACE_NAME,
                        mCapabilities, mOldLlStats, mWifiInfo, mTxBytes, mRxBytes));
        verify(mWifiMetrics).resetWifiIsUnusableLinkLayerStats();
        verify(mWifiMetrics, never()).updateWifiIsUnusableLinkLayerStats(any());
        verify(mWifiMetrics, never()).logWifiIsUnusableEvent(any(), anyInt());
    }
    @Test
    public void testLinkLayerStatsDeltas_isTxTrafficHigh() {
        WifiDataStall.LinkLayerStatsDeltas deltasHigh = new WifiDataStall.LinkLayerStatsDeltas(
                6, 5, 0, 0, 1000, 10, 10);
        assertEquals(true, deltasHigh.isTxTrafficHigh());

        WifiDataStall.LinkLayerStatsDeltas deltasLow = new WifiDataStall.LinkLayerStatsDeltas(
                5, 4, 0, 0, 1000, 10, 10);
        assertEquals(false, deltasLow.isTxTrafficHigh());
    }

    @Test
    public void testLinkLayerStatsDeltas_isRxTrafficHigh() {
        WifiDataStall.LinkLayerStatsDeltas deltasHigh = new WifiDataStall.LinkLayerStatsDeltas(
                0, 0, 0, 11, 1000, 10, 10);
        assertEquals(true, deltasHigh.isRxTrafficHigh());

        WifiDataStall.LinkLayerStatsDeltas deltasLow = new WifiDataStall.LinkLayerStatsDeltas(
                0, 0, 0, 9, 1000, 10, 10);
        assertEquals(false, deltasLow.isRxTrafficHigh());
    }

    @Test
    public void testLinkLayerStatsDeltas_isInvalid() {
        WifiDataStall.LinkLayerStatsDeltas validDeltas = new WifiDataStall.LinkLayerStatsDeltas(
                1, 1, 1, 1, 1, 1, 1);
        assertEquals(false, validDeltas.isInvalid());

        WifiDataStall.LinkLayerStatsDeltas invalidTimestamp = new WifiDataStall.LinkLayerStatsDeltas(
                1, 1, 1, 1, -1, 1, 1);
        assertEquals(true, invalidTimestamp.isInvalid());

        WifiDataStall.LinkLayerStatsDeltas invalidTxSuccess = new WifiDataStall.LinkLayerStatsDeltas(
                -1, 1, 1, 1, 1, 1, 1);
        assertEquals(true, invalidTxSuccess.isInvalid());
    }

    @Test
    public void testLinkLayerStatsDeltas_getTxPer() {
        WifiDataStall.LinkLayerStatsDeltas deltas = new WifiDataStall.LinkLayerStatsDeltas(
                100, 50, 0, 0, 1000, 10, 10);
        assertEquals(-1, deltas.getTxPer(false));

        WifiDataStall.LinkLayerStatsDeltas noTx = new WifiDataStall.LinkLayerStatsDeltas(
                0, 0, 0, 0, 1000, 10, 10);
        assertEquals(-1, noTx.getTxPer(true));

        WifiDataStall.LinkLayerStatsDeltas lowTx = new WifiDataStall.LinkLayerStatsDeltas(
                5, 4, 0, 0, 1000, 10, 10);
        assertEquals(-1, lowTx.getTxPer(true));

        WifiDataStall.LinkLayerStatsDeltas highTx = new WifiDataStall.LinkLayerStatsDeltas(
                100, 50, 10, 0, 1000, 10, 10);
        assertEquals(6, highTx.getTxPer(true));
    }

    @Test
    public void testLinkLayerStatsDeltas_getTxFrr() {
        WifiDataStall.LinkLayerStatsDeltas deltas = new WifiDataStall.LinkLayerStatsDeltas(
                100, 50, 0, 0, 1000, 10, 10);
        assertEquals(-1, deltas.getTxFrr(false));

        WifiDataStall.LinkLayerStatsDeltas noTx = new WifiDataStall.LinkLayerStatsDeltas(
                0, 0, 0, 0, 1000, 10, 10);
        assertEquals(-1, noTx.getTxFrr(true));

        WifiDataStall.LinkLayerStatsDeltas lowTx = new WifiDataStall.LinkLayerStatsDeltas(
                5, 4, 0, 0, 1000, 10, 10);
        assertEquals(-1, lowTx.getTxFrr(true));

        WifiDataStall.LinkLayerStatsDeltas highTx = new WifiDataStall.LinkLayerStatsDeltas(
                100, 50, 0, 0, 1000, 10, 10);
        assertEquals(33, highTx.getTxFrr(true));
    }

    @Test
    public void testThroughput_getDataStall_Rx() {
        when(mDeviceConfigFacade.getDataStallRxTputThrKbps()).thenReturn(100);
        when(mDeviceConfigFacade.getChannelUtilizationThr()).thenReturn(50);

        WifiDataStall.Throughput rxLowTput = new WifiDataStall.Throughput(
                mDeviceConfigFacade, 99, 10);
        assertEquals(true, rxLowTput.getDataStall(false));

        WifiDataStall.Throughput rxHighCca = new WifiDataStall.Throughput(
                mDeviceConfigFacade, 200, 50);
        assertEquals(true, rxHighCca.getDataStall(false));

        WifiDataStall.Throughput rxNormal = new WifiDataStall.Throughput(
                mDeviceConfigFacade, 200, 10);
        assertEquals(false, rxNormal.getDataStall(false));
    }

    @Test
    public void testThroughput_getDataStall_Tx() {
        when(mDeviceConfigFacade.getDataStallTxTputThrKbps()).thenReturn(100);
        when(mDeviceConfigFacade.getChannelUtilizationThr()).thenReturn(50);
        when(mDeviceConfigFacade.getDataStallTxFrrThr()).thenReturn(30);

        WifiDataStall.Throughput txLowTput = new WifiDataStall.Throughput(
                mDeviceConfigFacade, 99, 10, 10);
        assertEquals(true, txLowTput.getDataStall(false));

        WifiDataStall.Throughput txHighCca = new WifiDataStall.Throughput(
                mDeviceConfigFacade, 200, 50, 10);
        assertEquals(true, txHighCca.getDataStall(false));

        WifiDataStall.Throughput txHighPer = new WifiDataStall.Throughput(
                mDeviceConfigFacade, 200, 10, 30);
        assertEquals(true, txHighPer.getDataStall(false));

        WifiDataStall.Throughput txNormal = new WifiDataStall.Throughput(
                mDeviceConfigFacade, 200, 10, 10);
        assertEquals(false, txNormal.getDataStall(false));
    }

    @Test
    public void testCalculateTxRxThroughputEvenWhenTrafficIsLow() throws Exception {
        when(mMockDeltas.isInvalid()).thenReturn(false);
        when(mMockDeltas.isTxTrafficHigh()).thenReturn(false);
        when(mMockDeltas.isRxTrafficHigh()).thenReturn(false);

        assertEquals(WifiIsUnusableEvent.TYPE_UNKNOWN, mWifiDataStall
                .checkDataStallAndThroughputSufficiency(TEST_IFACE_NAME,
                        mCapabilities, mOldLlStats, mWifiInfo, mTxBytes, mRxBytes));

        verify(mWifiInfo).setCalculatedTxKbps(anyInt());
        verify(mWifiInfo).setCalculatedRxKbps(anyInt());
    }
}
