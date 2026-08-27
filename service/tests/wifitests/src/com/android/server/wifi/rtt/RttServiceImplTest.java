/*
 * Copyright (C) 2017 The Android Open Source Project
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


package com.android.server.wifi.rtt;

import static android.net.wifi.rtt.WifiRttManager.CHARACTERISTICS_KEY_BOOLEAN_LCI;
import static android.net.wifi.rtt.WifiRttManager.CHARACTERISTICS_KEY_BOOLEAN_LCR;
import static android.net.wifi.rtt.WifiRttManager.CHARACTERISTICS_KEY_BOOLEAN_ONE_SIDED_RTT;

import static com.android.server.wifi.WifiSettingsConfigStore.WIFI_VERBOSE_LOGGING_ENABLED;
import static com.android.server.wifi.rtt.RttTestUtils.compareListContentsNoOrdering;
import static com.android.server.wifi.rtt.RttTestUtils.getDummyRangingResults;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.junit.Assume.assumeFalse;
import static org.junit.Assume.assumeTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.nullable;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.validateMockitoUsage;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.withSettings;

import android.app.ActivityManager;
import android.app.AlarmManager;
import android.app.test.MockAnswerUtil;
import android.app.test.TestAlarmManager;
import android.content.AttributionSource;
import android.content.BroadcastReceiver;
import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.location.LocationManager;
import android.net.MacAddress;
import android.net.wifi.WifiConfiguration;
import android.net.wifi.WifiInfo;
import android.net.wifi.WifiManager;
import android.net.wifi.WifiSsid;
import android.net.wifi.WifiScanner;
import android.net.wifi.aware.IWifiAwareMacAddressProvider;
import android.net.wifi.aware.MacAddrMapping;
import android.net.wifi.aware.PeerHandle;
import android.net.wifi.aware.WifiAwareManager;
import android.net.wifi.rtt.ContinuousRangingResultCallback;
import android.net.wifi.rtt.IContinuousRangingResultCallback;
import android.net.wifi.rtt.IProximityDetectionMacAddressCallback;
import android.net.wifi.rtt.IRttCallback;
import android.net.wifi.rtt.ProximityDetectionCharacteristics;
import android.net.wifi.rtt.RangingRequest;
import android.net.wifi.rtt.RangingResult;
import android.net.wifi.rtt.RangingResultCallback;
import android.net.wifi.rtt.ResponderConfig;
import android.net.wifi.rtt.WifiRttManager;
import android.net.wifi.util.Environment;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.IPowerManager;
import android.os.IThermalService;
import android.os.PowerManager;
import android.os.RemoteException;
import android.os.UserHandle;
import android.os.WorkSource;
import android.os.test.TestLooper;
import android.provider.Settings;
import android.text.TextUtils;
import android.util.Pair;

import androidx.test.filters.SmallTest;

import com.android.dx.mockito.inline.extended.ExtendedMockito;
import com.android.modules.utils.build.SdkLevel;
import com.android.server.wifi.ActiveModeWarden;
import com.android.server.wifi.ClientModeImplMonitor;
import com.android.server.wifi.ClientModeManager;
import com.android.server.wifi.Clock;
import com.android.server.wifi.ConcreteClientModeManager;
import com.android.server.wifi.FrameworkFacade;
import com.android.server.wifi.HalDeviceManager;
import com.android.server.wifi.MockResources;
import com.android.server.wifi.SsidTranslator;
import com.android.server.wifi.WifiBaseTest;
import com.android.server.wifi.WifiConfigManager;
import com.android.server.wifi.WifiInjector;
import com.android.server.wifi.WifiNative;
import com.android.server.wifi.WifiSettingsConfigStore;
import com.android.server.wifi.usd.UsdRequestManager;
import com.android.server.wifi.hal.WifiRttController;
import com.android.server.wifi.proto.nano.WifiMetricsProto;
import com.android.server.wifi.util.WifiPermissionsUtil;
import com.android.wifi.flags.Flags;
import com.android.wifi.resources.R;

import org.junit.After;
import org.junit.Assert;
import org.junit.Before;
import org.junit.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.mockito.MockitoSession;
import org.mockito.quality.Strictness;


import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;


/**
 * Unit test harness for the RttServiceImpl class.
 */
@SmallTest
public class RttServiceImplTest extends WifiBaseTest {

    private static final int BACKGROUND_PROCESS_EXEC_GAP_MS = 10 * 60 * 1000;  // 10 minutes.
    private static final int MEASUREMENT_DURATION = 1000;
    private static final String TEST_ANDROID_ID = "314Deadbeef";
    private static final String TEST_PD_INTERFACE_NAME = "wlan0";
    private static final MacAddress TEST_STA_MAC_ADDRESS =
            MacAddress.fromString("2a:ab:88:48:00:1A");

    private RttServiceImplSpy mDut;
    private TestLooper mMockLooper;
    private TestAlarmManager mAlarmManager;
    @Mock private PowerManager mMockPowerManager;
    private BroadcastReceiver mPowerBcastReceiver;
    private BroadcastReceiver mLocationModeReceiver;
    private BroadcastReceiver mScanResultsBcastReceiver;
    private MockResources mMockResources = new MockResources();
    private MockitoSession mSession = null;

    private final String mPackageName = "some.package.name.for.rtt.app";
    private final String mFeatureId = "some.feature.name.for.rtt.app";
    private int mDefaultUid = 1500;
    private WorkSource mDefaultWs = new WorkSource(mDefaultUid);

    private ArgumentCaptor<Integer> mIntCaptor = ArgumentCaptor.forClass(Integer.class);
    private ArgumentCaptor<IBinder.DeathRecipient> mDeathRecipientCaptor = ArgumentCaptor
            .forClass(IBinder.DeathRecipient.class);
    private ArgumentCaptor<RangingRequest> mRequestCaptor = ArgumentCaptor.forClass(
            RangingRequest.class);
    private ArgumentCaptor<List> mListCaptor = ArgumentCaptor.forClass(List.class);
    private ArgumentCaptor<HalDeviceManager.InterfaceRttControllerLifecycleCallback>
            mRttLifecycleCbCaptor = ArgumentCaptor.forClass(
            HalDeviceManager.InterfaceRttControllerLifecycleCallback.class);
    private ArgumentCaptor<WifiRttController.RttControllerRangingResultsCallback>
            mRangingResultsCbCaptor = ArgumentCaptor.forClass(
            WifiRttController.RttControllerRangingResultsCallback.class);
    private ArgumentCaptor<ActiveModeWarden.PrimaryClientModeManagerChangedCallback>
            mPrimaryCmmChangedCallbackCaptor = ArgumentCaptor.forClass(
            ActiveModeWarden.PrimaryClientModeManagerChangedCallback.class);

    private BinderLinkToDeathAnswer mBinderLinkToDeathCounter = new BinderLinkToDeathAnswer();
    private BinderUnlinkToDeathAnswer mBinderUnlinkToDeathCounter = new BinderUnlinkToDeathAnswer();

    private InOrder mInOrder;
    private Bundle mExtras;

    @Mock
    public Context mockContext;

    @Mock
    public ActivityManager mockActivityManager;

    @Mock
    public Clock mockClock;

    @Mock
    public WifiRttController mockRttControllerHal;

    @Mock
    public HalDeviceManager mockHalDeviceManager;

    @Mock
    public RttMetrics mockMetrics;

    @Mock
    public WifiAwareManager mockAwareManager;

    @Mock
    public WifiPermissionsUtil mockPermissionUtil;

    @Mock
    public IBinder mockIbinder;

    @Mock
    public IRttCallback mockCallback;

    @Mock
    WifiSettingsConfigStore mWifiSettingsConfigStore;
    @Mock
    WifiConfigManager mWifiConfigManager;
    WifiConfiguration mWifiConfiguration = new WifiConfiguration();
    @Mock
    SsidTranslator mSsidTranslator;
    @Mock
    FrameworkFacade mFrameworkFacade;
    @Mock
    WifiNative mWifiNative;
    @Mock
    ActiveModeWarden mActiveModeWarden;
    @Mock
    SupplicantWifiRttController mMockSupplicantRttController;
    private SupplicantWifiRttController.ProximityRangingCapabilities mProximityRangingCapabilities;
    private byte[] mMockHalMacAddress;
    @Mock
    IContinuousRangingResultCallback mMockContinuousRangingResultCallback;
    @Mock
    ClientModeManager mMockClientModeManager;
    @Mock
    WifiInfo mMockWifiInfo;
    @Mock
    ConcreteClientModeManager mMockConcreteClientModeManager;
    @Mock
    ClientModeImplMonitor mMockClientModeImplMonitor;
    @Mock
    WifiInjector mWifiInjector;
    @Mock
    UsdRequestManager mUsdRequestManager;
    @Mock
    PackageManager mPackageManager;

    /**
     * Using instead of spy to avoid native crash failures - possibly due to
     * spy's copying of state.
     */
    private class RttServiceImplSpy extends RttServiceImpl {
        public int fakeUid;

        RttServiceImplSpy(Context context) {
            super(context);
        }

        /**
         * Return the fake UID instead of the real one: pseudo-spy
         * implementation.
         */
        @Override
        public int getMockableCallingUid() {
            return fakeUid;
        }
    }

    /**
     * Helper to get mock proximity ranging capabilities.
     */
    private SupplicantWifiRttController.ProximityRangingCapabilities getMockPdCapabilities() {
        android.hardware.wifi.supplicant.ProximityRangingDeviceInfo prHalCapabilities =
                new android.hardware.wifi.supplicant.ProximityRangingDeviceInfo();
        prHalCapabilities.maxNumContinuousRangingSeekerSessions = 1;
        prHalCapabilities.isConnectedMacRandomizationSupported = false;
        prHalCapabilities.protocolInfo =
                new android.hardware.wifi.supplicant.ProximityRangingProtocolInfo();
        prHalCapabilities.protocolInfo.deviceName = mDut.mProximityRangingDeviceName;
        prHalCapabilities.protocolInfo.isEdcaBasedRangingSupported = true;
        prHalCapabilities.protocolInfo.maxSupportedPacketBandwidthEdcaBased =
                android.hardware.wifi.supplicant.RttBw.BW_80MHZ;
        prHalCapabilities.protocolInfo.maxSupportedPreambleEdcaBased =
                android.hardware.wifi.supplicant.RttPreamble.VHT;
        prHalCapabilities.protocolInfo.isNtbNonSecureLtfRangingSupported = true;
        prHalCapabilities.protocolInfo.isNtbSecureLtfRangingSupported = true;
        prHalCapabilities.protocolInfo.maxSupportedPacketBandwidthNtb =
                android.hardware.wifi.supplicant.RttBw.BW_80MHZ;
        prHalCapabilities.protocolInfo.maxSupportedPreambleNtb =
                android.hardware.wifi.supplicant.RttPreamble.VHT;
        prHalCapabilities.protocolInfo.isNtbIstaRoleSupported = true;
        prHalCapabilities.protocolInfo.isNtbRstaRoleSupported = true;
        prHalCapabilities.protocolInfo.isEdcaBasedIstaRoleSupported = true;
        prHalCapabilities.protocolInfo.isEdcaBasedRstaRoleSupported = true;
        return new SupplicantWifiRttController.ProximityRangingCapabilities(prHalCapabilities);
    }

    @Before
    public void setUp() throws Exception {
        MockitoAnnotations.initMocks(this);
        mSession = ExtendedMockito.mockitoSession().strictness(Strictness.LENIENT)
                .mockStatic(Flags.class, withSettings().lenient())
                .mockStatic(WifiInjector.class, withSettings().lenient())
                .startMocking();
        when(Flags.monitorIntentForAllUsers()).thenReturn(false);
        when(WifiInjector.getInstance()).thenReturn(mWifiInjector);
        when(mWifiInjector.getUsdRequestManager()).thenReturn(mUsdRequestManager);
        mDut = new RttServiceImplSpy(mockContext);
        mDut.fakeUid = mDefaultUid;
        mMockLooper = new TestLooper();
        mExtras = new Bundle();

        when(mockContext.checkCallingOrSelfPermission(
                android.Manifest.permission.LOCATION_HARDWARE)).thenReturn(
                PackageManager.PERMISSION_GRANTED);
        when(mockContext.getPackageManager()).thenReturn(mPackageManager);
        when(mPackageManager.hasSystemFeature(PackageManager.FEATURE_PC)).thenReturn(false);

        when(mockContext.getResources()).thenReturn(mMockResources);
        mMockResources.setInteger(
                R.integer.config_wifiRttBackgroundExecGapMs, BACKGROUND_PROCESS_EXEC_GAP_MS);
        mMockResources.setStringArray(R.array.config_wifiBackgroundRttThrottleExceptionList,
                new String[0]);

        mAlarmManager = new TestAlarmManager();
        when(mockContext.getSystemService(Context.ALARM_SERVICE))
                .thenReturn(mAlarmManager.getAlarmManager());
        mInOrder = inOrder(mAlarmManager.getAlarmManager(), mockContext);

        when(mockContext.getSystemService(Context.ACTIVITY_SERVICE)).thenReturn(
                mockActivityManager);
        when(mockActivityManager.getUidImportance(anyInt())).thenReturn(
                ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND_SERVICE);

        when(mockPermissionUtil.checkCallersLocationPermission(eq(mPackageName), eq(mFeatureId),
                anyInt(), anyBoolean(), nullable(String.class))).thenReturn(true);
        when(mockPermissionUtil.isLocationModeEnabled()).thenReturn(true);
        when(mockPermissionUtil.checkNetworkStackPermission(anyInt())).thenReturn(true);
        when(mockRttControllerHal.rangeRequest(anyInt(), any(RangingRequest.class))).thenReturn(
                true);
        when(mockHalDeviceManager.isStarted()).thenReturn(true);
        when(mWifiSettingsConfigStore.get(eq(WIFI_VERBOSE_LOGGING_ENABLED))).thenReturn(true);

        when(mMockPowerManager.isDeviceIdleMode()).thenReturn(false);
        when(mockContext.getSystemServiceName(PowerManager.class)).thenReturn(
                Context.POWER_SERVICE);
        when(mockContext.getSystemService(PowerManager.class)).thenReturn(mMockPowerManager);
        when(mockContext.getContentResolver()).thenReturn(mock(ContentResolver.class));
        when(mFrameworkFacade.getSecureStringSetting(any(), eq(Settings.Secure.ANDROID_ID)))
                .thenReturn(TEST_ANDROID_ID);

        doAnswer(mBinderLinkToDeathCounter).when(mockIbinder).linkToDeath(any(), anyInt());
        doAnswer(mBinderUnlinkToDeathCounter).when(mockIbinder).unlinkToDeath(any(), anyInt());

        mDut.start(mMockLooper.getLooper(), mockClock, mockAwareManager, mockMetrics,
                mockPermissionUtil, mWifiSettingsConfigStore, mockHalDeviceManager,
                mWifiConfigManager, mSsidTranslator, mWifiNative, mActiveModeWarden,
                mMockClientModeImplMonitor);
        mMockLooper.dispatchAll();
        if (Environment.isSdkNewerThanB()) {
            verify(mActiveModeWarden).registerPrimaryClientModeManagerChangedCallback(
                    mPrimaryCmmChangedCallbackCaptor.capture());
        }
        ArgumentCaptor<BroadcastReceiver> bcastRxCaptor = ArgumentCaptor.forClass(
                BroadcastReceiver.class);
        verify(mockContext).registerReceiver(bcastRxCaptor.capture(),
                argThat(filter -> filter.hasAction(PowerManager.ACTION_DEVICE_IDLE_MODE_CHANGED)),
                eq(null), any(Handler.class));
        verify(mockContext).registerReceiverForAllUsers(bcastRxCaptor.capture(),
                argThat(filter -> filter.hasAction(LocationManager.MODE_CHANGED_ACTION)),
                eq(null), any(Handler.class));
        mPowerBcastReceiver = bcastRxCaptor.getAllValues().get(0);
        mLocationModeReceiver = bcastRxCaptor.getAllValues().get(1);

        ArgumentCaptor<BroadcastReceiver> scanBcastRxCaptor = ArgumentCaptor.forClass(
                BroadcastReceiver.class);
        verify(mockContext).registerReceiverForAllUsers(scanBcastRxCaptor.capture(),
                argThat(filter -> filter.hasAction(WifiManager.SCAN_RESULTS_AVAILABLE_ACTION)),
                eq(null), any(Handler.class));
        mScanResultsBcastReceiver = scanBcastRxCaptor.getValue();

        verify(mockHalDeviceManager).registerRttControllerLifecycleCallback(
                mRttLifecycleCbCaptor.capture(), any());
        mRttLifecycleCbCaptor.getValue().onNewRttController(mockRttControllerHal);
        verify(mockRttControllerHal).registerRangingResultsCallback(
                mRangingResultsCbCaptor.capture());

        validateCorrectRttStatusChangeBroadcast();
        assertTrue(mDut.isAvailable());

        WifiRttController.Capabilities cap = new WifiRttController.Capabilities();
        cap.lcrSupported = true;
        cap.oneSidedRttSupported = true;
        cap.ntbInitiatorSupported = true;
        cap.lciSupported = true;
        when(mockRttControllerHal.getRttCapabilities()).thenReturn(cap);
        mDut.getRttCharacteristics();
        verify(mockRttControllerHal).getRttCapabilities();
        if (Environment.isSdkNewerThanB()) {
            verify(mMockClientModeImplMonitor).registerListener(any());
            assertNotNull(mDut.mProximityRangingRandomizedMacAddress);
            assertNotNull(mDut.mProximityRangingDeviceName);
        } else {
            verify(mMockClientModeImplMonitor, never()).registerListener(any());
            assertNull(mDut.mProximityRangingRandomizedMacAddress);
            assertNull(mDut.mProximityRangingDeviceName);
        }
    }

    @After
    public void tearDown() throws Exception {
        validateMockitoUsage();
        if (mSession != null) {
            mSession.finishMocking();
        }

        assertEquals("Binder links != unlinks to death (size)",
                mBinderLinkToDeathCounter.mUniqueExecs.size(),
                mBinderUnlinkToDeathCounter.mUniqueExecs.size());
        assertEquals("Binder links != unlinks to death", mBinderLinkToDeathCounter.mUniqueExecs,
                mBinderUnlinkToDeathCounter.mUniqueExecs);
    }

    @Test
    public void testRegisterReceiverForAllUsersWhenFlagOn() throws Exception {
        assumeTrue(Environment.isSdkAtLeastC());
        when(Flags.monitorIntentForAllUsers()).thenReturn(true);
        mDut.start(mMockLooper.getLooper(), mockClock, mockAwareManager, mockMetrics,
                mockPermissionUtil, mWifiSettingsConfigStore, mockHalDeviceManager,
                mWifiConfigManager, mSsidTranslator, mWifiNative, mActiveModeWarden,
                mMockClientModeImplMonitor);
        mMockLooper.dispatchAll();
        verify(mockContext).registerReceiverForAllUsers(any(BroadcastReceiver.class),
                argThat(filter -> filter.hasAction(PowerManager.ACTION_DEVICE_IDLE_MODE_CHANGED)),
                eq(null), any(Handler.class));
    }

    /**
     * Validate that we react correctly (i.e. enable/disable RTT availability) when
     * notified that the RTT controller has disappeared and appeared.
     */
    @Test
    public void testRttControllerLifecycle() throws Exception {
        // RTT controller disappears
        mRttLifecycleCbCaptor.getValue().onRttControllerDestroyed();
        assertFalse(mDut.isAvailable());
        validateCorrectRttStatusChangeBroadcast();

        // RTT controller re-appears
        mRttLifecycleCbCaptor.getValue().onNewRttController(mockRttControllerHal);
        verify(mockRttControllerHal, times(2)).registerRangingResultsCallback(any());
        assertTrue(mDut.isAvailable());
        verify(mockMetrics).enableVerboseLogging(anyBoolean());
        verifyNoMoreInteractions(mockRttControllerHal);
        validateCorrectRttStatusChangeBroadcast();


        // RTT controller switch - previous is invalid and new one is created. Should not send the
        // broadcast
        mRttLifecycleCbCaptor.getValue().onNewRttController(mockRttControllerHal);
        verify(mockRttControllerHal, times(3)).registerRangingResultsCallback(any());
        mInOrder.verify(mockContext, never())
                .sendBroadcastAsUser(any(Intent.class), eq(UserHandle.ALL));
    }

    /**
     * Validate successful ranging flow.
     */
    @Test
    public void testRangingFlow() throws Exception {
        int numIter = 10;
        RangingRequest[] requests = new RangingRequest[numIter];
        List<Pair<List<RangingResult>, List<RangingResult>>> results = new ArrayList<>();

        for (int i = 0; i < numIter; ++i) { // even: MC, non-MC, Aware, odd: MC only
            if (i % 2 == 0) {
                requests[i] = RttTestUtils.getDummyRangingRequestMcOnly((byte) i,
                        RangingRequest.getDefaultRttBurstSize());
            } else {
                requests[i] = RttTestUtils.getDummyRangingRequest((byte) i);
            }
            results.add(RttTestUtils.getDummyRangingResults(requests[i]));
        }

        ClockAnswer clock = new ClockAnswer();
        doAnswer(clock).when(mockClock).getWallClockMillis();
        clock.time = 100;
        // (1) request 10 ranging operations
        for (int i = 0; i < numIter; ++i) {
            mDut.startRanging(mockIbinder, mPackageName, mFeatureId, null, requests[i],
                    mockCallback, mExtras);
        }
        mMockLooper.dispatchAll();

        for (int i = 0; i < numIter; ++i) {
            clock.time += MEASUREMENT_DURATION;
            // (2) verify that the request was issued to the WifiRttController
            verify(mockRttControllerHal).rangeRequest(mIntCaptor.capture(), eq(requests[i]));
            verifyWakeupSet(i % 2 != 0 ? RttServiceImpl.HAL_AWARE_RANGING_TIMEOUT_MS
                    : RttServiceImpl.HAL_RANGING_TIMEOUT_MS, 0);

            // (3) HAL calls back with result
            mRangingResultsCbCaptor.getValue()
                    .onRangingResults(mIntCaptor.getValue(), results.get(i).second);
            mMockLooper.dispatchAll();

            // (4) verify that results dispatched
            verify(mockCallback).onRangingResults(results.get(i).second);
            verifyWakeupCancelled();

            // (5) replicate results - shouldn't dispatch another callback
            mRangingResultsCbCaptor.getValue()
                    .onRangingResults(mIntCaptor.getValue(), results.get(i).second);
            mMockLooper.dispatchAll();
        }

        // verify metrics
        for (int i = 0; i < numIter; ++i) {
            verify(mockMetrics).recordRequest(eq(mDefaultWs), eq(requests[i]));
            verify(mockMetrics).recordResult(eq(requests[i]), eq(results.get(i).second),
                    eq(MEASUREMENT_DURATION));
        }
        verify(mockMetrics, times(numIter)).recordOverallStatus(
                WifiMetricsProto.WifiRttLog.OVERALL_SUCCESS);
        verify(mockMetrics).enableVerboseLogging(anyBoolean());
        verifyNoMoreInteractions(mockRttControllerHal, mockMetrics, mockCallback,
                mAlarmManager.getAlarmManager());
    }

    /**
     * Validate a downgraded secure ranging flow.
     */
    @Test
    public void testSecureRangingDowngrade() throws RemoteException {
        // Reset RTT controller capabilities.
        mDut.setRttCapabilitiesForTest(null);
        RangingRequest request = RttTestUtils.getDummySecureRangingRequest(
                RangingRequest.SECURITY_MODE_OPPORTUNISTIC);
        mWifiConfiguration.preSharedKey = "TEST_PASSWORD";
        WifiSsid ssid = request.mRttPeers.get(
                1).getSecureRangingConfig().getPasnConfig().getWifiSsid();
        when(mWifiConfigManager.getConfiguredNetworkWithPassword(eq(ssid),
                eq(WifiConfiguration.SECURITY_TYPE_SAE))).thenReturn(mWifiConfiguration);
        when(mSsidTranslator.getTranslatedSsid(eq(ssid))).thenReturn(ssid);

        // Make sure the second peer is configured with no password for SAE.
        assertNull(request.mRttPeers.get(1).getSecureRangingConfig().getPasnConfig().getPassword());

        ClockAnswer clock = new ClockAnswer();
        doAnswer(clock).when(mockClock).getWallClockMillis();
        clock.time = 100;
        mDut.startRanging(mockIbinder, mPackageName, mFeatureId, null, request, mockCallback,
                mExtras);
        mMockLooper.dispatchAll();
        verify(mockRttControllerHal).rangeRequest(mIntCaptor.capture(), mRequestCaptor.capture());
        verifyWakeupSet(RttServiceImpl.HAL_RANGING_TIMEOUT_MS, 0);
        // Verify the timeout was set to default value HAL_RANGING_TIMEOUT_MS
        RangingRequest halRequest = mRequestCaptor.getValue();
        assertNotEquals("Request to WifiRttController is not null", null, halRequest);
        assertEquals("Size of request", request.mRttPeers.size(), halRequest.mRttPeers.size());

        // Verify ranging results are processed correctly
        Pair<List<RangingResult>, List<RangingResult>> resultsPair = getDummyRangingResults(
                halRequest);
        mRangingResultsCbCaptor.getValue().onRangingResults(mIntCaptor.getValue(),
                resultsPair.second);
        mMockLooper.dispatchAll();
        verify(mockCallback).onRangingResults(mListCaptor.capture());
        assertTrue(compareListContentsNoOrdering(resultsPair.second, mListCaptor.getValue()));

        verifyWakeupCancelled();
        verifyNoMoreInteractions(mockRttControllerHal, mockCallback,
                mAlarmManager.getAlarmManager());
    }

    /**
     * Validate a successful secure ranging flow.
     */
    @Test
    public void testSecureRanging() throws RemoteException {
        RangingRequest request = RttTestUtils.getDummySecureRangingRequest(
                RangingRequest.SECURITY_MODE_OPPORTUNISTIC);
        mWifiConfiguration.preSharedKey = "TEST_PASSWORD";
        WifiSsid ssid = request.mRttPeers.get(
                1).getSecureRangingConfig().getPasnConfig().getWifiSsid();
        when(mWifiConfigManager.getConfiguredNetworkWithPassword(eq(ssid),
                eq(WifiConfiguration.SECURITY_TYPE_SAE))).thenReturn(mWifiConfiguration);
        when(mSsidTranslator.getTranslatedSsid(eq(ssid))).thenReturn(ssid);

        // Make sure the second peer is configured with no password for SAE.
        assertNull(request.mRttPeers.get(1).getSecureRangingConfig().getPasnConfig().getPassword());

        ClockAnswer clock = new ClockAnswer();
        doAnswer(clock).when(mockClock).getWallClockMillis();
        clock.time = 100;
        mDut.startRanging(mockIbinder, mPackageName, mFeatureId, null, request, mockCallback,
                mExtras);
        mMockLooper.dispatchAll();
        verify(mockRttControllerHal).rangeRequest(mIntCaptor.capture(), mRequestCaptor.capture());
        verifyWakeupSet(request.mRttPeers.get(1).getNtbMaxTimeBetweenMeasurementsMicros() / 1000,
                0);
        RangingRequest halRequest = mRequestCaptor.getValue();
        assertNotEquals("Request to WifiRttController is not null", null, halRequest);
        assertEquals("Size of request", request.mRttPeers.size(), halRequest.mRttPeers.size());

        for (int i = 0; i < request.mRttPeers.size(); ++i) {
            assertEquals("SecureRangingConfig is not same",
                    request.mRttPeers.get(i).getSecureRangingConfig(),
                    halRequest.mRttPeers.get(i).getSecureRangingConfig());
        }

        // Make sure password is set for second peer from WifiConfiguration for the SAE.
        assertEquals("Password is not set", "TEST_PASSWORD", halRequest.mRttPeers.get(
                1).getSecureRangingConfig().getPasnConfig().getPassword());

        // Verify ranging results are processed correctly
        Pair<List<RangingResult>, List<RangingResult>> resultsPair = getDummyRangingResults(
                halRequest);
        mRangingResultsCbCaptor.getValue().onRangingResults(mIntCaptor.getValue(),
                resultsPair.first);
        mMockLooper.dispatchAll();
        verify(mockCallback).onRangingResults(mListCaptor.capture());
        assertTrue(compareListContentsNoOrdering(resultsPair.second, mListCaptor.getValue()));

        verifyWakeupCancelled();
        verifyNoMoreInteractions(mockRttControllerHal, mockCallback,
                mAlarmManager.getAlarmManager());
    }

    /**
     * Validate a successful ranging flow with PeerHandles (i.e. verify translations)
     */
    @Test
    public void testRangingFlowUsingAwarePeerHandles() throws Exception {
        if (SdkLevel.isAtLeastT()) {
            when(mockPermissionUtil.checkNearbyDevicesPermission(any(), eq(true), any()))
                    .thenReturn(true);
        }
        RangingRequest request = RttTestUtils.getDummyRangingRequest((byte) 0xA);
        PeerHandle peerHandle1 = new PeerHandle(1022);
        PeerHandle peerHandle2 = new PeerHandle(1023);
        PeerHandle peerHandle3 = new PeerHandle(1024);
        request.mRttPeers.add(ResponderConfig.fromWifiAwarePeerHandleWithDefaults(peerHandle1));
        request.mRttPeers.add(ResponderConfig.fromWifiAwarePeerHandleWithDefaults(peerHandle2));
        request.mRttPeers.add(ResponderConfig.fromWifiAwarePeerHandleWithDefaults(peerHandle3));
        MacAddrMapping peerMapping1 = new MacAddrMapping();
        MacAddrMapping peerMapping2 = new MacAddrMapping();
        MacAddrMapping peerMapping3 = new MacAddrMapping();
        peerMapping1.peerId = peerHandle1.peerId;
        peerMapping2.peerId = peerHandle2.peerId;
        peerMapping3.peerId = peerHandle3.peerId;
        peerMapping1.macAddress = MacAddress.fromString("AA:BB:CC:DD:EE:FF").toByteArray();
        peerMapping2.macAddress = MacAddress.fromString("BB:BB:BB:EE:EE:EE").toByteArray();
        peerMapping3.macAddress = null; // bad answer from Aware (expired?)
        MacAddrMapping[] peerHandleToMacList = {peerMapping1, peerMapping2, peerMapping3};

        AwareTranslatePeerHandlesToMac answer = new AwareTranslatePeerHandlesToMac(mDefaultUid,
                peerHandleToMacList);
        doAnswer(answer).when(mockAwareManager).requestMacAddresses(anyInt(), any(), any());

        // issue request
        ClockAnswer clock = new ClockAnswer();
        doAnswer(clock).when(mockClock).getWallClockMillis();
        clock.time = 100;
        mDut.startRanging(mockIbinder, mPackageName, mFeatureId, null, request,
                mockCallback, mExtras);
        mMockLooper.dispatchAll();

        // verify that the request is translated from the PeerHandle issued to WifiRttController
        verify(mockRttControllerHal).rangeRequest(mIntCaptor.capture(), mRequestCaptor.capture());
        verifyWakeupSet(RttServiceImpl.HAL_AWARE_RANGING_TIMEOUT_MS, 0);

        RangingRequest finalRequest = mRequestCaptor.getValue();
        assertNotEquals("Request to WifiRttController is not null", null, finalRequest);
        assertEquals("Size of request", request.mRttPeers.size() - 1,
                finalRequest.mRttPeers.size());
        assertEquals("Aware peer 1 MAC", MacAddress.fromBytes(peerMapping1.macAddress),
                finalRequest.mRttPeers.get(finalRequest.mRttPeers.size() - 2).macAddress);
        assertEquals("Aware peer 2 MAC", MacAddress.fromBytes(peerMapping2.macAddress),
                finalRequest.mRttPeers.get(finalRequest.mRttPeers.size() - 1).macAddress);

        // issue results - but remove the one for peer #2
        Pair<List<RangingResult>, List<RangingResult>> results =
                RttTestUtils.getDummyRangingResults(mRequestCaptor.getValue());
        results.first.remove(results.first.size() - 1);
        RangingResult removed = results.second.remove(results.second.size() - 1);
        results.second.add(new RangingResult.Builder()
                .setPeerHandle(removed.getPeerHandle())
                .build());
        clock.time += MEASUREMENT_DURATION;
        mRangingResultsCbCaptor.getValue()
                .onRangingResults(mIntCaptor.getValue(), results.first);
        mMockLooper.dispatchAll();

        // verify that results with MAC addresses filtered out and replaced by PeerHandles issued
        // to callback
        verify(mockCallback).onRangingResults(mListCaptor.capture());
        verifyWakeupCancelled();

        assertEquals(results.second, mListCaptor.getValue());
        assertTrue(compareListContentsNoOrdering(results.second, mListCaptor.getValue()));

        // verify metrics
        verify(mockMetrics).recordRequest(eq(mDefaultWs), eq(request));
        verify(mockMetrics).recordResult(eq(finalRequest), eq(results.first),
                eq(MEASUREMENT_DURATION));
        verify(mockMetrics).recordOverallStatus(WifiMetricsProto.WifiRttLog.OVERALL_SUCCESS);
        verify(mockMetrics).enableVerboseLogging(anyBoolean());
        verifyNoMoreInteractions(mockRttControllerHal, mockMetrics, mockCallback,
                mAlarmManager.getAlarmManager());
        if (SdkLevel.isAtLeastT()) {
            // Nearby permission should never be checked here since the request contains APs others
            // than Aware APs.
            verify(mockPermissionUtil, never()).checkNearbyDevicesPermission(any(), anyBoolean(),
                    any());
        }
    }

    /**
     * Verify that for ranging request to only aware APs (using PeerHandle), nearby devices'
     * permission can be used to bypass location check.
     * @throws Exception
     */
    @Test
    public void testRangingOnlyAwareApsWithPeerHandle() throws Exception {
        final int burstSize = 31;
        assumeTrue(SdkLevel.isAtLeastT());
        mExtras.putParcelable(WifiManager.EXTRA_PARAM_KEY_ATTRIBUTION_SOURCE, mock(
                AttributionSource.class));
        when(mockPermissionUtil.checkNearbyDevicesPermission(any(), eq(true), any()))
                .thenReturn(true);
        PeerHandle peerHandle1 = new PeerHandle(1022);
        PeerHandle peerHandle2 = new PeerHandle(1023);
        RangingRequest request =
                new RangingRequest.Builder()
                        .addWifiAwarePeer(peerHandle1)
                        .addWifiAwarePeer(peerHandle2)
                        .setRttBurstSize(burstSize)
                        .build();

        MacAddrMapping peerMapping1 = new MacAddrMapping();
        MacAddrMapping peerMapping2 = new MacAddrMapping();
        peerMapping1.peerId = peerHandle1.peerId;
        peerMapping2.peerId = peerHandle2.peerId;
        peerMapping1.macAddress = MacAddress.fromString("08:09:08:07:06:01").toByteArray();
        peerMapping2.macAddress = MacAddress.fromString("08:09:08:07:06:02").toByteArray();
        MacAddrMapping[] peerHandleToMacList = {peerMapping1, peerMapping2};

        AwareTranslatePeerHandlesToMac answer = new AwareTranslatePeerHandlesToMac(mDefaultUid,
                peerHandleToMacList);
        doAnswer(answer).when(mockAwareManager).requestMacAddresses(anyInt(), any(), any());

        // issue request
        ClockAnswer clock = new ClockAnswer();
        doAnswer(clock).when(mockClock).getWallClockMillis();
        clock.time = 100;
        mDut.startRanging(mockIbinder, mPackageName, mFeatureId, null, request,
                mockCallback, mExtras);
        mMockLooper.dispatchAll();

        // verify that the request is translated from the PeerHandle issued to WifiRttController
        verify(mockRttControllerHal).rangeRequest(mIntCaptor.capture(), mRequestCaptor.capture());
        verifyWakeupSet(RttServiceImpl.HAL_AWARE_RANGING_TIMEOUT_MS, 0);

        assertEquals(burstSize, mRequestCaptor.getValue().getRttBurstSize());

        // issue results
        Pair<List<RangingResult>, List<RangingResult>> results =
                RttTestUtils.getDummyRangingResults(mRequestCaptor.getValue());
        clock.time += MEASUREMENT_DURATION;
        mRangingResultsCbCaptor.getValue()
                .onRangingResults(mIntCaptor.getValue(), results.first);
        mMockLooper.dispatchAll();

        // Verify permission checks. Post T Aware ranging can be done with nearby permission.
        verify(mockPermissionUtil, times(2)).checkNearbyDevicesPermission(
                any(), eq(true), any());
        verify(mockPermissionUtil, never()).enforceFineLocationPermission(any(), any(), anyInt());
    }

    /**
     * Verify that for ranging request to Aware APs specified by MAC address (not PeerHandle),
     * nearby devices' permission is NOT sufficient, and location permission is required.
     */
    @Test
    public void testRangingAwareApsByMacAddressRequiresLocation() throws Exception {
        final int burstSize = 31;
        assumeTrue(SdkLevel.isAtLeastT());
        mExtras.putParcelable(WifiManager.EXTRA_PARAM_KEY_ATTRIBUTION_SOURCE, mock(
                AttributionSource.class));
        // Grant nearby permission, but NOT location
        when(mockPermissionUtil.checkNearbyDevicesPermission(any(), eq(true), any()))
                .thenReturn(true);
        // Throw exception if location permission is checked (to simulate it being missing)
        doThrow(new SecurityException()).when(mockPermissionUtil)
                .enforceFineLocationPermission(any(), any(), anyInt());

        RangingRequest request =
                new RangingRequest.Builder()
                        .addWifiAwarePeer(MacAddress.fromString("08:09:08:07:06:01"))
                        .setRttBurstSize(burstSize)
                        .build();

        // issue request - should fail with SecurityException because it falls back to location
        assertThrows(SecurityException.class, () ->
                mDut.startRanging(mockIbinder, mPackageName, mFeatureId, null, request,
                        mockCallback, mExtras));
        mMockLooper.dispatchAll();

        // Verify that RttController was never called (request blocked)
        verify(mockRttControllerHal, never()).rangeRequest(anyInt(), any());

        // Verify that fine location permission WAS enforced
        verify(mockPermissionUtil).enforceFineLocationPermission(eq(mPackageName), eq(mFeatureId),
                anyInt());
    }

    /**
     * Verify that for ranging request to Aware APs specified by MAC address (not PeerHandle),
     * if the caller is not privileged, and location permission is lost before results arrive,
     * the results are not delivered.
     */
    @Test
    public void testRangingAwareApsByMacAddress_locationPermissionLost() throws Exception {
        final int burstSize = 31;
        assumeTrue(SdkLevel.isAtLeastT());
        mExtras.putParcelable(WifiManager.EXTRA_PARAM_KEY_ATTRIBUTION_SOURCE, mock(
                AttributionSource.class));

        // Mock non-privileged caller (no LOCATION_HARDWARE)
        when(mockContext.checkCallingOrSelfPermission(
                android.Manifest.permission.LOCATION_HARDWARE)).thenReturn(
                PackageManager.PERMISSION_DENIED);

        // Grant nearby permission
        when(mockPermissionUtil.checkNearbyDevicesPermission(any(), eq(true), any()))
                .thenReturn(true);

        // Grant location permission initially
        when(mockPermissionUtil.checkCallersLocationPermission(eq(mPackageName), eq(mFeatureId),
                anyInt(), anyBoolean(), nullable(String.class))).thenReturn(true);
        when(mockPermissionUtil.isLocationModeEnabled()).thenReturn(true);

        RangingRequest request =
                new RangingRequest.Builder()
                        .addWifiAwarePeer(MacAddress.fromString("08:09:08:07:06:01"))
                        .setRttBurstSize(burstSize)
                        .build();

        // issue request - should succeed because location permission is present
        ClockAnswer clock = new ClockAnswer();
        doAnswer(clock).when(mockClock).getWallClockMillis();
        clock.time = 100;
        mDut.startRanging(mockIbinder, mPackageName, mFeatureId, null, request,
                mockCallback, mExtras);
        mMockLooper.dispatchAll();

        verify(mockRttControllerHal).rangeRequest(mIntCaptor.capture(), mRequestCaptor.capture());

        // Now revoke location permission
        when(mockPermissionUtil.checkCallersLocationPermission(eq(mPackageName), eq(mFeatureId),
                anyInt(), anyBoolean(), nullable(String.class))).thenReturn(false);

        // issue results
        Pair<List<RangingResult>, List<RangingResult>> results =
                RttTestUtils.getDummyRangingResults(mRequestCaptor.getValue());
        clock.time += MEASUREMENT_DURATION;
        mRangingResultsCbCaptor.getValue()
                .onRangingResults(mIntCaptor.getValue(), results.first);
        mMockLooper.dispatchAll();

        // Verify failure callback
        verify(mockCallback).onRangingFailure(RangingResultCallback.STATUS_CODE_FAIL);
        verify(mockCallback, never()).onRangingResults(any());
    }

    /**
     * Verify that for ranging request to Aware APs specified by MAC address (not PeerHandle),
     * if the caller is privileged (has LOCATION_HARDWARE) and passes a workSource,
     * they can bypass location permission check (nearby permission is still checked/required).
     */
    @Test
    public void testRangingAwareApsByMacAddress_privilegedBypassesLocation() throws Exception {
        final int burstSize = 31;
        assumeTrue(SdkLevel.isAtLeastT());
        mExtras.putParcelable(WifiManager.EXTRA_PARAM_KEY_ATTRIBUTION_SOURCE, mock(
                AttributionSource.class));

        // Mock privileged caller (has LOCATION_HARDWARE)
        when(mockContext.checkCallingOrSelfPermission(
                android.Manifest.permission.LOCATION_HARDWARE)).thenReturn(
                PackageManager.PERMISSION_GRANTED);

        // Grant nearby permission, but NOT location
        when(mockPermissionUtil.checkNearbyDevicesPermission(any(), eq(true), any()))
                .thenReturn(true);
        when(mockPermissionUtil.checkCallersLocationPermission(eq(mPackageName), eq(mFeatureId),
                anyInt(), anyBoolean(), nullable(String.class))).thenReturn(false);

        RangingRequest request =
                new RangingRequest.Builder()
                        .addWifiAwarePeer(MacAddress.fromString("08:09:08:07:06:01"))
                        .setRttBurstSize(burstSize)
                        .build();

        WorkSource workSource = new WorkSource(mDefaultUid);

        // issue request - should succeed because caller is privileged and we have nearby
        ClockAnswer clock = new ClockAnswer();
        doAnswer(clock).when(mockClock).getWallClockMillis();
        clock.time = 100;
        mDut.startRanging(mockIbinder, mPackageName, mFeatureId, workSource, request,
                mockCallback, mExtras);
        mMockLooper.dispatchAll();

        verify(mockRttControllerHal).rangeRequest(mIntCaptor.capture(), mRequestCaptor.capture());

        // issue results
        Pair<List<RangingResult>, List<RangingResult>> results =
                RttTestUtils.getDummyRangingResults(mRequestCaptor.getValue());
        clock.time += MEASUREMENT_DURATION;
        mRangingResultsCbCaptor.getValue()
                .onRangingResults(mIntCaptor.getValue(), results.first);
        mMockLooper.dispatchAll();

        // Verify success callback (results delivered) despite no location permission
        verify(mockCallback).onRangingResults(any());
        verify(mockCallback, never()).onRangingFailure(anyInt());
    }

    /**
     * Validate failed ranging flow (WifiRttController failure).
     */
    @Test
    public void testRangingFlowHalFailure() throws Exception {
        int numIter = 10;
        RangingRequest[] requests = new RangingRequest[numIter];
        List<Pair<List<RangingResult>, List<RangingResult>>> results = new ArrayList<>();

        for (int i = 0; i < numIter; ++i) {
            requests[i] = RttTestUtils.getDummyRangingRequest((byte) i);
            results.add(RttTestUtils.getDummyRangingResults(requests[i]));
        }

        // (1) request 10 ranging operations: fail the first one
        when(mockRttControllerHal.rangeRequest(anyInt(), any(RangingRequest.class))).thenReturn(
                false);
        mDut.startRanging(mockIbinder, mPackageName, mFeatureId, null, requests[0],
                mockCallback, mExtras);
        mMockLooper.dispatchAll();

        when(mockRttControllerHal.rangeRequest(anyInt(), any(RangingRequest.class))).thenReturn(
                true);
        for (int i = 1; i < numIter; ++i) {
            mDut.startRanging(mockIbinder, mPackageName, mFeatureId, null, requests[i],
                    mockCallback, mExtras);
        }
        mMockLooper.dispatchAll();

        for (int i = 0; i < numIter; ++i) {
            // (2) verify that the request was issued to the WifiRttController
            verify(mockRttControllerHal).rangeRequest(mIntCaptor.capture(), eq(requests[i]));

            // (3) verify that failure callback dispatched (for the WifiRttController failure)
            if (i == 0) {
                verify(mockCallback).onRangingFailure(RangingResultCallback.STATUS_CODE_FAIL);
            } else {
                verifyWakeupSet(RttServiceImpl.HAL_AWARE_RANGING_TIMEOUT_MS, 0);
            }

            // (4) on failed HAL: even if the HAL calls back with result we shouldn't dispatch
            // callback, otherwise expect result
            mRangingResultsCbCaptor.getValue()
                    .onRangingResults(mIntCaptor.getValue(), results.get(i).second);
            mMockLooper.dispatchAll();

            if (i != 0) {
                verify(mockCallback).onRangingResults(results.get(i).second);
                verifyWakeupCancelled();
            }
        }

        // verify metrics
        for (int i = 0; i < numIter; ++i) {
            verify(mockMetrics).recordRequest(eq(mDefaultWs), eq(requests[i]));
            if (i != 0) {
                verify(mockMetrics).recordResult(eq(requests[i]), eq(results.get(i).second),
                        anyInt());
            }
        }
        verify(mockMetrics).recordOverallStatus(WifiMetricsProto.WifiRttLog.OVERALL_HAL_FAILURE);
        verify(mockMetrics, times(numIter - 1)).recordOverallStatus(
                WifiMetricsProto.WifiRttLog.OVERALL_SUCCESS);
        verify(mockMetrics).enableVerboseLogging(anyBoolean());
        verifyNoMoreInteractions(mockRttControllerHal, mockMetrics, mockCallback,
                mAlarmManager.getAlarmManager());
    }

    /**
     * Validate a ranging flow for an app whose LOCATION runtime permission is revoked.
     */
    @Test
    public void testRangingRequestWithoutRuntimePermission() throws Exception {
        RangingRequest request = RttTestUtils.getDummyRangingRequest((byte) 0);
        Pair<List<RangingResult>, List<RangingResult>> results =
                RttTestUtils.getDummyRangingResults(request);

        // (1) request ranging operation
        mDut.startRanging(mockIbinder, mPackageName, mFeatureId, null, request,
                mockCallback, mExtras);
        mMockLooper.dispatchAll();

        // (2) verify that the request was issued to the WifiRttController
        verify(mockRttControllerHal).rangeRequest(mIntCaptor.capture(), eq(request));
        verifyWakeupSet(RttServiceImpl.HAL_AWARE_RANGING_TIMEOUT_MS, 0);

        // (3) HAL calls back with result - should get a FAILED callback
        when(mockPermissionUtil.checkCallersLocationPermission(eq(mPackageName), eq(mFeatureId),
                anyInt(), anyBoolean(), nullable(String.class))).thenReturn(false);

        mRangingResultsCbCaptor.getValue()
                .onRangingResults(mIntCaptor.getValue(), results.second);
        mMockLooper.dispatchAll();

        verify(mockCallback).onRangingFailure(eq(RangingResultCallback.STATUS_CODE_FAIL));
        verifyWakeupCancelled();

        // verify metrics
        verify(mockMetrics).recordRequest(eq(mDefaultWs), eq(request));
        verify(mockMetrics).recordOverallStatus(
                WifiMetricsProto.WifiRttLog.OVERALL_LOCATION_PERMISSION_MISSING);
        verify(mockMetrics).enableVerboseLogging(anyBoolean());
        verifyNoMoreInteractions(mockRttControllerHal, mockMetrics, mockCallback,
                mAlarmManager.getAlarmManager());
    }

    /**
     * Validate that the ranging app's binder death clears record of request - no callbacks are
     * attempted.
     */
    @Test
    public void testBinderDeathOfRangingApp() throws Exception {
        int numIter = 10;
        RangingRequest[] requests = new RangingRequest[numIter];
        List<Pair<List<RangingResult>, List<RangingResult>>> results = new ArrayList<>();

        for (int i = 0; i < numIter; ++i) {
            requests[i] = RttTestUtils.getDummyRangingRequest((byte) i);
            results.add(RttTestUtils.getDummyRangingResults(requests[i]));
        }

        // (1) request 10 ranging operations: even/odd with different UIDs
        for (int i = 0; i < numIter; ++i) {
            mDut.fakeUid = mDefaultUid + i % 2;
            mDut.startRanging(mockIbinder, mPackageName, mFeatureId, null, requests[i],
                    mockCallback, mExtras);
        }
        mMockLooper.dispatchAll();

        // (2) capture death listeners
        verify(mockIbinder, times(numIter)).linkToDeath(mDeathRecipientCaptor.capture(), anyInt());

        for (int i = 0; i < numIter; ++i) {
            // (3) verify first request and all odd requests were issued to the WifiRttController
            if (i == 0 || i % 2 == 1) {
                verify(mockRttControllerHal).rangeRequest(mIntCaptor.capture(), eq(requests[i]));
                verifyWakeupSet(RttServiceImpl.HAL_AWARE_RANGING_TIMEOUT_MS, 0);
            }

            // (4) trigger first death recipient (which will map to the even UID)
            if (i == 0) {
                mDeathRecipientCaptor.getAllValues().get(0).binderDied();
                mMockLooper.dispatchAll();

                verify(mockRttControllerHal).rangeCancel(eq(mIntCaptor.getValue()),
                        (ArrayList) mListCaptor.capture());
                RangingRequest request0 = requests[0];
                assertEquals(request0.mRttPeers.size(), mListCaptor.getValue().size());
                assertTrue(MacAddress.fromString("00:01:02:03:04:00")
                        .equals(mListCaptor.getValue().get(0)));
                assertTrue(MacAddress.fromString("0A:0B:0C:0D:0E:00")
                        .equals(mListCaptor.getValue().get(1)));
                assertTrue(MacAddress.fromString("08:09:08:07:06:05")
                        .equals(mListCaptor.getValue().get(2)));
            }

            // (5) HAL calls back with all results - should get requests for the odd attempts and
            // should only get callbacks for the odd attempts (the non-dead UID), but this simulates
            // invalid results (or possibly the firmware not cancelling some requests)
            mRangingResultsCbCaptor.getValue()
                    .onRangingResults(mIntCaptor.getValue(), results.get(i).second);
            mMockLooper.dispatchAll();
            if (i == 0) {
                verifyWakeupCancelled(); // as the first (dispatched) request is aborted
            }
            if (i % 2 == 1) {
                verify(mockCallback).onRangingResults(results.get(i).second);
                verifyWakeupCancelled();
            }
        }

        // verify metrics
        WorkSource oddWs = new WorkSource(mDefaultUid + 1);
        for (int i = 0; i < numIter; ++i) {
            verify(mockMetrics).recordRequest(eq((i % 2) == 0 ? mDefaultWs : oddWs),
                    eq(requests[i]));
            if (i % 2 == 1) {
                verify(mockMetrics).recordResult(eq(requests[i]), eq(results.get(i).second),
                        anyInt());
            }
        }
        verify(mockMetrics, times(numIter / 2)).recordOverallStatus(
                WifiMetricsProto.WifiRttLog.OVERALL_SUCCESS);
        verify(mockMetrics).enableVerboseLogging(anyBoolean());
        verifyNoMoreInteractions(mockRttControllerHal, mockMetrics, mockCallback,
                mAlarmManager.getAlarmManager());
    }

    /**
     * Validate that a ranging app which uses WorkSource and dies (binder death) results in the
     * request cleanup.
     */
    @Test
    public void testBinderDeathWithWorkSource() throws Exception {
        WorkSource ws = new WorkSource(100);

        RangingRequest request = RttTestUtils.getDummyRangingRequest((byte) 0);
        Pair<List<RangingResult>, List<RangingResult>> results =
                RttTestUtils.getDummyRangingResults(request);

        // (1) request ranging operation
        mDut.startRanging(mockIbinder, mPackageName, mFeatureId, ws, request, mockCallback,
                mExtras);
        mMockLooper.dispatchAll();

        verify(mockIbinder).linkToDeath(mDeathRecipientCaptor.capture(), anyInt());
        verify(mockRttControllerHal).rangeRequest(mIntCaptor.capture(), eq(request));
        verifyWakeupSet(RttServiceImpl.HAL_AWARE_RANGING_TIMEOUT_MS, 0);

        // (2) execute binder death
        mDeathRecipientCaptor.getValue().binderDied();
        mMockLooper.dispatchAll();

        verify(mockRttControllerHal).rangeCancel(eq(mIntCaptor.getValue()), any());
        verifyWakeupCancelled();

        // (3) provide results back - should be ignored
        mRangingResultsCbCaptor.getValue()
                .onRangingResults(mIntCaptor.getValue(), results.second);
        mMockLooper.dispatchAll();

        // verify metrics
        verify(mockMetrics).recordRequest(eq(ws), eq(request));
        verify(mockMetrics).enableVerboseLogging(anyBoolean());
        verifyNoMoreInteractions(mockRttControllerHal, mockMetrics, mockCallback,
                mAlarmManager.getAlarmManager());
    }

    /**
     * Validate that when a cancelRanging is called, using the same work source specification as the
     * request, that the request is cancelled.
     */
    @Test
    public void testCancelRangingFullMatch() throws Exception {
        int uid1 = 10;
        int uid2 = 20;
        int uid3 = 30;
        int uid4 = 40;
        WorkSource worksourceRequest = new WorkSource(uid1);
        worksourceRequest.add(uid2);
        worksourceRequest.add(uid3);
        worksourceRequest.createWorkChain().addNode(uid4, "foo");
        WorkSource worksourceCancel = new WorkSource(uid2);
        worksourceCancel.add(uid3);
        worksourceCancel.add(uid1);
        worksourceCancel.createWorkChain().addNode(uid4, "foo");

        RangingRequest request = RttTestUtils.getDummyRangingRequest((byte) 0);
        Pair<List<RangingResult>, List<RangingResult>> results =
                RttTestUtils.getDummyRangingResults(request);

        // (1) request ranging operation
        mDut.startRanging(mockIbinder, mPackageName, mFeatureId, worksourceRequest, request,
                mockCallback, mExtras);
        mMockLooper.dispatchAll();

        // verify metrics
        verify(mockMetrics).recordRequest(eq(worksourceRequest), eq(request));

        // (2) verify that the request was issued to the WifiRttController
        verify(mockRttControllerHal).rangeRequest(mIntCaptor.capture(), eq(request));
        verifyWakeupSet(RttServiceImpl.HAL_AWARE_RANGING_TIMEOUT_MS, 0);

        // (3) cancel the request
        mDut.cancelRanging(worksourceCancel);
        mMockLooper.dispatchAll();

        verify(mockRttControllerHal).rangeCancel(eq(mIntCaptor.getValue()), any());
        verifyWakeupCancelled();

        // (4) send results back from the HAL
        mRangingResultsCbCaptor.getValue()
                .onRangingResults(mIntCaptor.getValue(), results.second);
        mMockLooper.dispatchAll();

        verify(mockMetrics).enableVerboseLogging(anyBoolean());
        verifyNoMoreInteractions(mockRttControllerHal, mockMetrics, mockCallback,
                mAlarmManager.getAlarmManager());
    }

    /**
     * Validate that when a cancelRanging is called - but specifies a subset of the WorkSource
     * uids then the ranging proceeds.
     */
    @Test
    public void testCancelRangingPartialMatch() throws Exception {
        int uid1 = 10;
        int uid2 = 20;
        int uid3 = 30;
        WorkSource worksourceRequest = new WorkSource(uid1);
        worksourceRequest.add(uid2);
        worksourceRequest.createWorkChain().addNode(uid3, null);
        WorkSource worksourceCancel = new WorkSource(uid1);
        worksourceCancel.add(uid2);

        RangingRequest request = RttTestUtils.getDummyRangingRequest((byte) 0);
        Pair<List<RangingResult>, List<RangingResult>> results =
                RttTestUtils.getDummyRangingResults(request);

        // (1) request ranging operation
        mDut.startRanging(mockIbinder, mPackageName, mFeatureId, worksourceRequest, request,
                mockCallback, mExtras);
        mMockLooper.dispatchAll();

        // verify metrics
        verify(mockMetrics).recordRequest(eq(worksourceRequest), eq(request));

        // (2) verify that the request was issued to the WifiRttController
        verify(mockRttControllerHal).rangeRequest(mIntCaptor.capture(), eq(request));
        verifyWakeupSet(RttServiceImpl.HAL_AWARE_RANGING_TIMEOUT_MS, 0);

        // (3) cancel the request
        mDut.cancelRanging(worksourceCancel);

        // (4) send results back from the HAL
        mRangingResultsCbCaptor.getValue()
                .onRangingResults(mIntCaptor.getValue(), results.second);
        mMockLooper.dispatchAll();

        verify(mockCallback).onRangingResults(results.second);
        verifyWakeupCancelled();

        // verify metrics
        verify(mockMetrics).recordResult(eq(request), eq(results.second), anyInt());
        verify(mockMetrics).recordOverallStatus(WifiMetricsProto.WifiRttLog.OVERALL_SUCCESS);
        verify(mockMetrics).enableVerboseLogging(anyBoolean());
        verifyNoMoreInteractions(mockRttControllerHal, mockMetrics, mockCallback,
                mAlarmManager.getAlarmManager());
    }

    /**
     * Validate that when an unexpected result is provided by the HAL it is not propagated to
     * caller (unexpected = different command ID).
     */
    @Test
    public void testUnexpectedResult() throws Exception {
        RangingRequest request = RttTestUtils.getDummyRangingRequest((byte) 0);
        Pair<List<RangingResult>, List<RangingResult>> results =
                RttTestUtils.getDummyRangingResults(request);

        // (1) request ranging operation
        mDut.startRanging(mockIbinder, mPackageName, mFeatureId, null, request,
                mockCallback, mExtras);
        mMockLooper.dispatchAll();

        // (2) verify that the request was issued to the WifiRttController
        verify(mockRttControllerHal).rangeRequest(mIntCaptor.capture(), eq(request));
        verifyWakeupSet(RttServiceImpl.HAL_AWARE_RANGING_TIMEOUT_MS, 0);

        // (3) HAL calls back with result - but wrong ID
        mRangingResultsCbCaptor.getValue()
                .onRangingResults(mIntCaptor.getValue() + 1,
                RttTestUtils.getDummyRangingResults(null).second);
        mMockLooper.dispatchAll();

        // (4) now send results with correct ID (different set of results to differentiate)
        mRangingResultsCbCaptor.getValue()
                .onRangingResults(mIntCaptor.getValue(), results.second);
        mMockLooper.dispatchAll();

        // (5) verify that results dispatched
        verify(mockCallback).onRangingResults(results.second);
        verifyWakeupCancelled();

        // verify metrics
        verify(mockMetrics).recordRequest(eq(mDefaultWs), eq(request));
        verify(mockMetrics).recordResult(eq(request), eq(results.second), anyInt());
        verify(mockMetrics).recordOverallStatus(WifiMetricsProto.WifiRttLog.OVERALL_SUCCESS);
        verify(mockMetrics).enableVerboseLogging(anyBoolean());
        verifyNoMoreInteractions(mockRttControllerHal, mockMetrics, mockCallback,
                mAlarmManager.getAlarmManager());
    }

    /**
     * Validate that the HAL returns results with "missing" entries (i.e. some requests don't get
     * results) they are filled-in with FAILED results.
     */
    @Test
    public void testMissingResults() throws Exception {
        RangingRequest request = RttTestUtils.getDummyRangingRequest((byte) 0);
        Pair<List<RangingResult>, List<RangingResult>> results =
                RttTestUtils.getDummyRangingResults(request);
        results.first.remove(1); // remove a direct AWARE request
        RangingResult removed = results.second.remove(1);
        results.second.add(new RangingResult.Builder()
                .setMacAddress(removed.getMacAddress())
                .build());
        results.first.remove(0); // remove an AP request
        removed = results.second.remove(0);
        results.second.add(new RangingResult.Builder()
                .setMacAddress(removed.getMacAddress())
                .build());

        // (1) request ranging operation
        mDut.startRanging(mockIbinder, mPackageName, mFeatureId, null, request,
                mockCallback, mExtras);
        mMockLooper.dispatchAll();

        // (2) verify that the request was issued to the WifiRttController
        verify(mockRttControllerHal).rangeRequest(mIntCaptor.capture(), eq(request));
        verifyWakeupSet(RttServiceImpl.HAL_AWARE_RANGING_TIMEOUT_MS, 0);

        // (3) return results with missing entries
        mRangingResultsCbCaptor.getValue()
                .onRangingResults(mIntCaptor.getValue(), results.second);
        mMockLooper.dispatchAll();

        // (5) verify that (full) results dispatched
        verify(mockCallback).onRangingResults(mListCaptor.capture());
        assertTrue(compareListContentsNoOrdering(results.second, mListCaptor.getValue()));
        verifyWakeupCancelled();

        // verify metrics
        verify(mockMetrics).recordRequest(eq(mDefaultWs), eq(request));
        verify(mockMetrics).recordResult(eq(request), eq(results.second), anyInt());
        verify(mockMetrics).recordOverallStatus(WifiMetricsProto.WifiRttLog.OVERALL_SUCCESS);
        verify(mockMetrics).enableVerboseLogging(anyBoolean());
        verifyNoMoreInteractions(mockRttControllerHal, mockMetrics, mockCallback,
                mAlarmManager.getAlarmManager());
    }

    /**
     * Validate that when HAL returns an empty result set (completely empty) - they are filled-in
     * with FAILED results.
     */
    @Test
    public void testMissingAllResults() throws Exception {
        RangingRequest request = RttTestUtils.getDummyRangingRequest((byte) 0);
        Pair<List<RangingResult>, List<RangingResult>> results =
                RttTestUtils.getDummyRangingResults(request);
        List<RangingResult> allFailResults = new ArrayList<>();
        for (RangingResult result : results.second) {
            allFailResults.add(new RangingResult.Builder()
                    .setMacAddress(result.getMacAddress())
                    .build());
        }

        // (1) request ranging operation
        mDut.startRanging(mockIbinder, mPackageName, mFeatureId, null, request,
                mockCallback, mExtras);
        mMockLooper.dispatchAll();

        // (2) verify that the request was issued to the WifiRttController
        verify(mockRttControllerHal).rangeRequest(mIntCaptor.capture(), eq(request));
        verifyWakeupSet(RttServiceImpl.HAL_AWARE_RANGING_TIMEOUT_MS, 0);

        // (3) return results with ALL results missing
        mRangingResultsCbCaptor.getValue()
                .onRangingResults(mIntCaptor.getValue(), new ArrayList<>());
        mMockLooper.dispatchAll();

        // (5) verify that (full) results dispatched
        verify(mockCallback).onRangingResults(mListCaptor.capture());
        assertTrue(compareListContentsNoOrdering(allFailResults, mListCaptor.getValue()));
        verifyWakeupCancelled();

        // verify metrics
        verify(mockMetrics).recordRequest(eq(mDefaultWs), eq(request));
        verify(mockMetrics).recordResult(eq(request), eq(new ArrayList<>()), anyInt());
        verify(mockMetrics).recordOverallStatus(WifiMetricsProto.WifiRttLog.OVERALL_SUCCESS);
        verify(mockMetrics).enableVerboseLogging(anyBoolean());
        verifyNoMoreInteractions(mockRttControllerHal, mockMetrics, mockCallback,
                mAlarmManager.getAlarmManager());
    }

    /**
     * Validate that when the HAL times out we fail, clean-up the queue and move to the next
     * request.
     */
    @Test
    public void testRangingTimeout() throws Exception {
        RangingRequest request1 = RttTestUtils.getDummyRangingRequest((byte) 1);
        RangingRequest request2 = RttTestUtils.getDummyRangingRequest((byte) 2);
        Pair<List<RangingResult>, List<RangingResult>> result1 =
                RttTestUtils.getDummyRangingResults(request1);
        Pair<List<RangingResult>, List<RangingResult>> result2 =
                RttTestUtils.getDummyRangingResults(request2);

        // (1) request 2 ranging operation
        mDut.startRanging(mockIbinder, mPackageName, mFeatureId, null, request1,
                mockCallback, mExtras);
        mDut.startRanging(mockIbinder, mPackageName, mFeatureId, null, request2,
                mockCallback, mExtras);
        mMockLooper.dispatchAll();

        // verify that request 1 was issued to the WifiRttController
        verify(mockRttControllerHal).rangeRequest(mIntCaptor.capture(), eq(request1));
        int cmdId1 = mIntCaptor.getValue();
        verifyWakeupSet(RttServiceImpl.HAL_AWARE_RANGING_TIMEOUT_MS, 0);

        // (2) time-out
        mAlarmManager.dispatch(RttServiceImpl.HAL_RANGING_TIMEOUT_TAG);
        mMockLooper.dispatchAll();

        // verify that the failure callback + request 2 were issued to the WifiRttController
        verify(mockRttControllerHal).rangeCancel(eq(cmdId1), any());
        verify(mockCallback).onRangingFailure(RangingResultCallback.STATUS_CODE_FAIL);
        verify(mockRttControllerHal).rangeRequest(mIntCaptor.capture(), eq(request2));
        verifyWakeupSet(RttServiceImpl.HAL_AWARE_RANGING_TIMEOUT_MS, 0);

        // (3) send both result 1 and result 2
        mRangingResultsCbCaptor.getValue()
                .onRangingResults(cmdId1, result1.second);
        mRangingResultsCbCaptor.getValue()
                .onRangingResults(mIntCaptor.getValue(), result2.second);
        mMockLooper.dispatchAll();

        // verify that only result 2 is forwarded to client
        verify(mockCallback).onRangingResults(result2.second);
        verifyWakeupCancelled();

        // verify metrics
        verify(mockMetrics).recordRequest(eq(mDefaultWs), eq(request1));
        verify(mockMetrics).recordRequest(eq(mDefaultWs), eq(request2));
        verify(mockMetrics).recordResult(eq(request2), eq(result2.second), anyInt());
        verify(mockMetrics).recordOverallStatus(WifiMetricsProto.WifiRttLog.OVERALL_TIMEOUT);
        verify(mockMetrics).recordOverallStatus(WifiMetricsProto.WifiRttLog.OVERALL_SUCCESS);
        verify(mockMetrics).enableVerboseLogging(anyBoolean());
        verifyNoMoreInteractions(mockRttControllerHal, mockMetrics, mockCallback,
                mAlarmManager.getAlarmManager());
    }

    /**
     * Validate that ranging requests from background apps are throttled. The sequence is:
     * - Time 1: Background request -> ok
     * - Time 2 = t1 + 0.5gap: Background request -> fail (throttled)
     * - Time 3 = t1 + 1.1gap: Background request -> ok
     * - Time 4 = t3 + small: Foreground request -> ok
     * - Time 5 = t4 + small: Background request -> fail (throttled)
     */
    @Test
    public void testRangingThrottleBackground() throws Exception {
        RangingRequest request1 = RttTestUtils.getDummyRangingRequest((byte) 1);
        RangingRequest request2 = RttTestUtils.getDummyRangingRequest((byte) 2);
        RangingRequest request3 = RttTestUtils.getDummyRangingRequest((byte) 3);
        RangingRequest request4 = RttTestUtils.getDummyRangingRequest((byte) 4);
        RangingRequest request5 = RttTestUtils.getDummyRangingRequest((byte) 5);
        RangingRequest request6 = RttTestUtils.getDummyRangingRequest((byte) 6);

        Pair<List<RangingResult>, List<RangingResult>> result1 =
                RttTestUtils.getDummyRangingResults(request1);
        Pair<List<RangingResult>, List<RangingResult>> result3 =
                RttTestUtils.getDummyRangingResults(request3);
        Pair<List<RangingResult>, List<RangingResult>> result4 =
                RttTestUtils.getDummyRangingResults(request4);
        Pair<List<RangingResult>, List<RangingResult>> result6 =
                RttTestUtils.getDummyRangingResults(request6);

        InOrder cbInorder = inOrder(mockCallback);

        ClockAnswer clock = new ClockAnswer();
        doAnswer(clock).when(mockClock).getElapsedSinceBootMillis();
        when(mockActivityManager.getUidImportance(anyInt())).thenReturn(
                ActivityManager.RunningAppProcessInfo.IMPORTANCE_GONE); // far background

        // (1) issue a request at time t1: should be dispatched since first one!
        clock.time = 100;
        mDut.startRanging(mockIbinder, mPackageName, mFeatureId, null, request1,
                mockCallback, mExtras);
        mMockLooper.dispatchAll();

        verify(mockRttControllerHal).rangeRequest(mIntCaptor.capture(), eq(request1));
        verifyWakeupSet(RttServiceImpl.HAL_AWARE_RANGING_TIMEOUT_MS, clock.time);

        // (1.1) get result
        mRangingResultsCbCaptor.getValue()
                .onRangingResults(mIntCaptor.getValue(), result1.second);
        mMockLooper.dispatchAll();

        cbInorder.verify(mockCallback).onRangingResults(result1.second);
        verifyWakeupCancelled();

        // (2) issue a request at time t2 = t1 + 0.5 gap: should be rejected (throttled)
        clock.time = 100 + BACKGROUND_PROCESS_EXEC_GAP_MS / 2;
        mDut.startRanging(mockIbinder, mPackageName, mFeatureId, null, request2,
                mockCallback, mExtras);
        mMockLooper.dispatchAll();

        cbInorder.verify(mockCallback).onRangingFailure(RangingResultCallback.STATUS_CODE_FAIL);

        // (3) issue a request at time t3 = t1 + 1.1 gap: should be dispatched since enough time
        clock.time = 100 + BACKGROUND_PROCESS_EXEC_GAP_MS * 11 / 10;
        mDut.startRanging(mockIbinder, mPackageName, mFeatureId, null, request3,
                mockCallback, mExtras);
        mMockLooper.dispatchAll();

        verify(mockRttControllerHal).rangeRequest(mIntCaptor.capture(), eq(request3));
        verifyWakeupSet(RttServiceImpl.HAL_AWARE_RANGING_TIMEOUT_MS, clock.time);

        // (3.1) get result
        mRangingResultsCbCaptor.getValue()
                .onRangingResults(mIntCaptor.getValue(), result3.second);
        mMockLooper.dispatchAll();

        cbInorder.verify(mockCallback).onRangingResults(result3.second);
        verifyWakeupCancelled();

        // (4) issue a foreground request at t4 = t3 + small: should be dispatched (foreground!)
        when(mockActivityManager.getUidImportance(anyInt())).thenReturn(
                ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND);

        clock.time = clock.time + 5;
        mDut.startRanging(mockIbinder, mPackageName, mFeatureId, null, request4,
                mockCallback, mExtras);
        mMockLooper.dispatchAll();

        verify(mockRttControllerHal).rangeRequest(mIntCaptor.capture(), eq(request4));
        verifyWakeupSet(RttServiceImpl.HAL_AWARE_RANGING_TIMEOUT_MS, clock.time);

        // (4.1) get result
        mRangingResultsCbCaptor.getValue()
                .onRangingResults(mIntCaptor.getValue(), result4.second);
        mMockLooper.dispatchAll();

        cbInorder.verify(mockCallback).onRangingResults(result4.second);
        verifyWakeupCancelled();

        // (5) issue a background request at t5 = t4 + small: should be rejected (throttled)
        when(mockActivityManager.getUidImportance(anyInt())).thenReturn(
                ActivityManager.RunningAppProcessInfo.IMPORTANCE_GONE);

        clock.time = clock.time + 5;
        mDut.startRanging(mockIbinder, mPackageName, mFeatureId, null, request5,
                mockCallback, mExtras);
        mMockLooper.dispatchAll();

        cbInorder.verify(mockCallback).onRangingFailure(RangingResultCallback.STATUS_CODE_FAIL);

        // (6) issue a background request from exception list at t6 = t5 + small: should be
        // dispatched
        when(mockActivityManager.getUidImportance(anyInt())).thenReturn(
                ActivityManager.RunningAppProcessInfo.IMPORTANCE_GONE);
        mMockResources.setStringArray(R.array.config_wifiBackgroundRttThrottleExceptionList,
                new String[]{mPackageName});

        clock.time = clock.time + 5;
        mDut.startRanging(mockIbinder, mPackageName, mFeatureId, null, request6,
                mockCallback, mExtras);
        mMockLooper.dispatchAll();

        verify(mockRttControllerHal).rangeRequest(mIntCaptor.capture(), eq(request6));
        verifyWakeupSet(RttServiceImpl.HAL_AWARE_RANGING_TIMEOUT_MS, clock.time);

        // (6.1) get result
        mRangingResultsCbCaptor.getValue()
                .onRangingResults(mIntCaptor.getValue(), result6.second);
        mMockLooper.dispatchAll();

        cbInorder.verify(mockCallback).onRangingResults(result6.second);
        verifyWakeupCancelled();

        // verify metrics
        verify(mockMetrics).recordRequest(eq(mDefaultWs), eq(request1));
        verify(mockMetrics).recordRequest(eq(mDefaultWs), eq(request2));
        verify(mockMetrics).recordRequest(eq(mDefaultWs), eq(request3));
        verify(mockMetrics).recordRequest(eq(mDefaultWs), eq(request4));
        verify(mockMetrics).recordRequest(eq(mDefaultWs), eq(request5));
        verify(mockMetrics).recordRequest(eq(mDefaultWs), eq(request6));
        verify(mockMetrics).recordResult(eq(request1), eq(result1.second), anyInt());
        verify(mockMetrics).recordResult(eq(request3), eq(result3.second), anyInt());
        verify(mockMetrics).recordResult(eq(request4), eq(result4.second), anyInt());
        verify(mockMetrics).recordResult(eq(request6), eq(result6.second), anyInt());
        verify(mockMetrics, times(2)).recordOverallStatus(
                WifiMetricsProto.WifiRttLog.OVERALL_THROTTLE);
        verify(mockMetrics, times(4)).recordOverallStatus(
                WifiMetricsProto.WifiRttLog.OVERALL_SUCCESS);
        verify(mockMetrics).enableVerboseLogging(anyBoolean());
        verifyNoMoreInteractions(mockRttControllerHal, mockMetrics, mockCallback,
                mAlarmManager.getAlarmManager());
    }

    /**
     * Validate that throttling of background request handles multiple work source correctly:
     * - Time t1: background request uid=10: ok
     * - Time t2 = t1+small: background request ws={10,20}: ok
     * - Time t3 = t1+gap: background request uid=10: fail (throttled)
     */
    @Test
    public void testRangingThrottleBackgroundWorkSources() throws Exception {
        runTestRangingThrottleBackgroundWorkSources(false);
    }

    @Test
    public void testRangingThrottleBackgroundChainedWorkSources() throws Exception {
        runTestRangingThrottleBackgroundWorkSources(true);
    }

    private void runTestRangingThrottleBackgroundWorkSources(boolean isChained) throws Exception {
        final WorkSource wsReq1 = new WorkSource();
        final WorkSource wsReq2 = new WorkSource();
        if (isChained) {
            wsReq1.createWorkChain().addNode(10, "foo");

            wsReq2.createWorkChain().addNode(10, "foo");
            wsReq2.createWorkChain().addNode(20, "bar");
        } else {
            wsReq1.add(10);

            wsReq2.add(10);
            wsReq2.add(20);
        }

        RangingRequest request1 = RttTestUtils.getDummyRangingRequest((byte) 1);
        RangingRequest request2 = RttTestUtils.getDummyRangingRequest((byte) 2);
        RangingRequest request3 = RttTestUtils.getDummyRangingRequest((byte) 3);

        Pair<List<RangingResult>, List<RangingResult>> result1 =
                RttTestUtils.getDummyRangingResults(request1);
        Pair<List<RangingResult>, List<RangingResult>> result2 =
                RttTestUtils.getDummyRangingResults(request2);

        InOrder cbInorder = inOrder(mockCallback);

        ClockAnswer clock = new ClockAnswer();
        doAnswer(clock).when(mockClock).getElapsedSinceBootMillis();
        when(mockActivityManager.getUidImportance(anyInt())).thenReturn(
                ActivityManager.RunningAppProcessInfo.IMPORTANCE_GONE); // far background

        // (1) issue a request at time t1 for {10}: should be dispatched since first one!
        clock.time = 100;
        mDut.startRanging(mockIbinder, mPackageName, mFeatureId, wsReq1, request1,
                mockCallback, mExtras);
        mMockLooper.dispatchAll();

        verify(mockRttControllerHal).rangeRequest(mIntCaptor.capture(), eq(request1));
        verifyWakeupSet(RttServiceImpl.HAL_AWARE_RANGING_TIMEOUT_MS, clock.time);

        // (1.1) get result
        mRangingResultsCbCaptor.getValue()
                .onRangingResults(mIntCaptor.getValue(), result1.second);
        mMockLooper.dispatchAll();

        cbInorder.verify(mockCallback).onRangingResults(result1.second);
        verifyWakeupCancelled();

        // (2) issue a request at time t2 = t1 + 0.5 gap for {10,20}: should be dispatched since
        //     uid=20 should not be throttled
        clock.time = 100 + BACKGROUND_PROCESS_EXEC_GAP_MS / 2;
        mDut.startRanging(mockIbinder, mPackageName, mFeatureId, wsReq2, request2,
                mockCallback, mExtras);
        mMockLooper.dispatchAll();

        verify(mockRttControllerHal).rangeRequest(mIntCaptor.capture(), eq(request2));
        verifyWakeupSet(RttServiceImpl.HAL_AWARE_RANGING_TIMEOUT_MS, clock.time);

        // (2.1) get result
        mRangingResultsCbCaptor.getValue()
                .onRangingResults(mIntCaptor.getValue(), result2.second);
        mMockLooper.dispatchAll();

        cbInorder.verify(mockCallback).onRangingResults(result2.second);
        verifyWakeupCancelled();

        // (3) issue a request at t3 = t1 + 1.1 * gap for {10}: should be rejected (throttled)
        clock.time = 100 + BACKGROUND_PROCESS_EXEC_GAP_MS * 11 / 10;
        mDut.startRanging(mockIbinder, mPackageName, mFeatureId, wsReq1, request3,
                mockCallback, mExtras);
        mMockLooper.dispatchAll();

        cbInorder.verify(mockCallback).onRangingFailure(RangingResultCallback.STATUS_CODE_FAIL);

        // verify metrics
        verify(mockMetrics).recordRequest(eq(wsReq1), eq(request1));
        verify(mockMetrics).recordRequest(eq(wsReq2), eq(request2));
        verify(mockMetrics).recordRequest(eq(wsReq1), eq(request3));
        verify(mockMetrics).recordResult(eq(request1), eq(result1.second), anyInt());
        verify(mockMetrics).recordResult(eq(request2), eq(result2.second), anyInt());
        verify(mockMetrics).recordOverallStatus(WifiMetricsProto.WifiRttLog.OVERALL_THROTTLE);
        verify(mockMetrics, times(2)).recordOverallStatus(
                WifiMetricsProto.WifiRttLog.OVERALL_SUCCESS);
        verify(mockMetrics).enableVerboseLogging(anyBoolean());
        verifyNoMoreInteractions(mockRttControllerHal, mockMetrics, mockCallback,
                mAlarmManager.getAlarmManager());
    }

    /**
     * Validate that flooding the service with ranging requests will cause it to start rejecting
     * rejects from the flooding uid. Single UID.
     */
    @Test
    public void testRejectFloodingRequestsSingleUid() throws Exception {
        runFloodRequestsTest(true, false);
    }

    /**
     * Validate that flooding the service with ranging requests will cause it to start rejecting
     * rejects from the flooding uid. WorkSource (all identical).
     */
    @Test
    public void testRejectFloodingRequestsIdenticalWorksources() throws Exception {
        runFloodRequestsTest(false, false);
    }

    @Test
    public void testRejectFloodingRequestsIdenticalChainedWorksources() throws Exception {
        runFloodRequestsTest(false, true);
    }

    /**
     * Validate that flooding the service with ranging requests will cause it to start rejecting
     * rejects from the flooding uid. WorkSource (with one constant UID but other varying UIDs -
     * the varying UIDs should prevent the flood throttle)
     */
    @Test
    public void testDontRejectFloodingRequestsVariousUids() throws Exception {
        RangingRequest request = RttTestUtils.getDummyRangingRequest((byte) 1);
        WorkSource ws = new WorkSource(10);

        // 1. issue a request
        mDut.startRanging(mockIbinder, mPackageName, mFeatureId, ws, request,
                mockCallback, mExtras);
        mMockLooper.dispatchAll();

        verify(mockRttControllerHal).rangeRequest(mIntCaptor.capture(), eq(request));
        verifyWakeupSet(RttServiceImpl.HAL_AWARE_RANGING_TIMEOUT_MS, 0);

        // 2. issue FLOOD LEVEL requests + 10 at various UIDs - no failure expected
        for (int i = 0; i < RttServiceImpl.MAX_QUEUED_PER_UID + 10; ++i) {
            WorkSource wsExtra = new WorkSource(ws);
            wsExtra.add(11 + i);
            mDut.startRanging(mockIbinder, mPackageName, mFeatureId, wsExtra, request,
                    mockCallback, mExtras);
        }
        mMockLooper.dispatchAll();

        // 3. clear queue
        mDut.disable();
        mMockLooper.dispatchAll();

        verifyWakeupCancelled();
        verify(mockRttControllerHal).rangeCancel(eq(mIntCaptor.getValue()), any());
        verify(mockCallback, times(RttServiceImpl.MAX_QUEUED_PER_UID + 11))
                .onRangingFailure(RangingResultCallback.STATUS_CODE_FAIL_RTT_NOT_AVAILABLE);

        // verify metrics
        for (int i = 0; i < RttServiceImpl.MAX_QUEUED_PER_UID + 11; ++i) {
            WorkSource wsExtra = new WorkSource(10);
            if (i != 0) {
                wsExtra.add(10 + i);
            }
            verify(mockMetrics).recordRequest(eq(wsExtra), eq(request));
        }
        verify(mockMetrics, times(RttServiceImpl.MAX_QUEUED_PER_UID + 11))
                .recordOverallStatus(WifiMetricsProto.WifiRttLog.OVERALL_RTT_NOT_AVAILABLE);
        verify(mockMetrics).enableVerboseLogging(anyBoolean());
        verifyNoMoreInteractions(mockRttControllerHal, mockMetrics, mockCallback,
                mAlarmManager.getAlarmManager());
    }

    @Test
    public void testGetRttCharacteristics() {
        WifiRttController.Capabilities cap = new WifiRttController.Capabilities();
        when(mockRttControllerHal.getRttCapabilities()).thenReturn(cap);
        Bundle characteristics = mDut.getRttCharacteristics();
        assertTrue(characteristics.getBoolean(CHARACTERISTICS_KEY_BOOLEAN_ONE_SIDED_RTT));
        assertTrue(characteristics.getBoolean(CHARACTERISTICS_KEY_BOOLEAN_LCI));
        assertTrue(characteristics.getBoolean(CHARACTERISTICS_KEY_BOOLEAN_LCR));
    }

    /**
     * Utility to run configurable tests for flooding range requests.
     * - Execute a single request
     * - Flood service with requests: using same ID or same WorkSource
     * - Provide results (to clear queue) and execute another test: validate succeeds
     */
    private void runFloodRequestsTest(boolean useUids, boolean useChainedWorkSources)
            throws Exception {
        RangingRequest request = RttTestUtils.getDummyRangingRequest((byte) 1);
        Pair<List<RangingResult>, List<RangingResult>> result =
                RttTestUtils.getDummyRangingResults(request);

        WorkSource ws = new WorkSource();
        if (useChainedWorkSources) {
            ws.createWorkChain().addNode(10, "foo");
            ws.createWorkChain().addNode(20, "bar");
            ws.createWorkChain().addNode(30, "baz");
        } else {
            ws.add(10);
            ws.add(20);
            ws.add(30);
        }

        InOrder cbInorder = inOrder(mockCallback);
        InOrder controllerInorder = inOrder(mockRttControllerHal);

        // 1. issue a request
        mDut.startRanging(mockIbinder, mPackageName, mFeatureId, useUids ? null : ws, request,
                mockCallback, mExtras);
        mMockLooper.dispatchAll();

        controllerInorder.verify(mockRttControllerHal).rangeRequest(
                mIntCaptor.capture(), eq(request));
        verifyWakeupSet(RttServiceImpl.HAL_AWARE_RANGING_TIMEOUT_MS, 0);

        // 2. issue FLOOD LEVEL requests + 10: should get 11 failures (10 extra + 1 original)
        for (int i = 0; i < RttServiceImpl.MAX_QUEUED_PER_UID + 10; ++i) {
            mDut.startRanging(mockIbinder, mPackageName, mFeatureId, useUids ? null : ws, request,
                    mockCallback, mExtras);
        }
        mMockLooper.dispatchAll();

        cbInorder.verify(mockCallback, times(11)).onRangingFailure(
                RangingResultCallback.STATUS_CODE_FAIL);

        // 3. provide results
        mRangingResultsCbCaptor.getValue()
                .onRangingResults(mIntCaptor.getValue(), result.second);
        mMockLooper.dispatchAll();

        cbInorder.verify(mockCallback).onRangingResults(result.second);
        verifyWakeupCancelled();

        controllerInorder.verify(mockRttControllerHal).rangeRequest(
                mIntCaptor.capture(), eq(request));
        verifyWakeupSet(RttServiceImpl.HAL_AWARE_RANGING_TIMEOUT_MS, 0);

        // 4. issue a request: don't expect a failure
        mDut.startRanging(mockIbinder, mPackageName, mFeatureId, useUids ? null : ws, request,
                mockCallback, mExtras);
        mMockLooper.dispatchAll();

        // 5. clear queue
        mDut.disable();
        mMockLooper.dispatchAll();

        verifyWakeupCancelled();
        controllerInorder.verify(mockRttControllerHal).rangeCancel(
                eq(mIntCaptor.getValue()), any());
        cbInorder.verify(mockCallback, times(RttServiceImpl.MAX_QUEUED_PER_UID)).onRangingFailure(
                RangingResultCallback.STATUS_CODE_FAIL_RTT_NOT_AVAILABLE);

        // verify metrics
        verify(mockMetrics, times(RttServiceImpl.MAX_QUEUED_PER_UID + 12)).recordRequest(
                eq(useUids ? mDefaultWs : ws), eq(request));
        verify(mockMetrics).recordResult(eq(request), eq(result.second), anyInt());
        verify(mockMetrics, times(11)).recordOverallStatus(
                WifiMetricsProto.WifiRttLog.OVERALL_THROTTLE);
        verify(mockMetrics, times(RttServiceImpl.MAX_QUEUED_PER_UID)).recordOverallStatus(
                WifiMetricsProto.WifiRttLog.OVERALL_RTT_NOT_AVAILABLE);
        verify(mockMetrics).recordOverallStatus(WifiMetricsProto.WifiRttLog.OVERALL_SUCCESS);
        verify(mockMetrics).enableVerboseLogging(anyBoolean());
        verifyNoMoreInteractions(mockRttControllerHal, mockMetrics, mockCallback,
                mAlarmManager.getAlarmManager());
    }

    /**
     * Validate that when Wi-Fi gets disabled (HAL level) the ranging queue gets cleared.
     */
    @Test
    public void testDisableWifiFlow() throws Exception {
        runDisableRttFlow(FAILURE_MODE_DISABLE_WIFI);
    }

    /**
     * Validate that when Doze mode starts, RTT gets disabled and the ranging queue gets cleared.
     */
    @Test
    public void testDozeModeFlow() throws Exception {
        runDisableRttFlow(FAILURE_MODE_ENABLE_DOZE);
    }

    /**
     * Validate that when locationing is disabled, RTT gets disabled and the ranging queue gets
     * cleared.
     */
    @Test
    public void testLocationingOffFlow() throws Exception {
        runDisableRttFlow(FAILURE_MODE_DISABLE_LOCATIONING);
    }


    private static final int FAILURE_MODE_DISABLE_WIFI = 0;
    private static final int FAILURE_MODE_ENABLE_DOZE = 1;
    private static final int FAILURE_MODE_DISABLE_LOCATIONING = 2;

    /**
     * Actually execute the disable RTT flow: either by disabling Wi-Fi or enabling doze.
     *
     * @param failureMode The mechanism by which RTT is to be disabled. One of the FAILURE_MODE_*
     *                    constants above.
     */
    private void runDisableRttFlow(int failureMode) throws Exception {
        RangingRequest request1 = RttTestUtils.getDummyRangingRequest((byte) 1);
        RangingRequest request2 = RttTestUtils.getDummyRangingRequest((byte) 2);
        RangingRequest request3 = RttTestUtils.getDummyRangingRequest((byte) 3);

        IRttCallback mockCallback2 = mock(IRttCallback.class);
        IRttCallback mockCallback3 = mock(IRttCallback.class);

        // (1) request 2 ranging operations: request 1 should be sent to the WifiRttController
        mDut.startRanging(mockIbinder, mPackageName, mFeatureId, null, request1,
                mockCallback, mExtras);
        mDut.startRanging(mockIbinder, mPackageName, mFeatureId, null, request2,
                mockCallback2, mExtras);
        mMockLooper.dispatchAll();

        verify(mockRttControllerHal).rangeRequest(mIntCaptor.capture(), eq(request1));
        verifyWakeupSet(RttServiceImpl.HAL_AWARE_RANGING_TIMEOUT_MS, 0);

        // (2) disable RTT: all requests should "fail"
        if (failureMode == FAILURE_MODE_DISABLE_WIFI) {
            mRttLifecycleCbCaptor.getValue().onRttControllerDestroyed();
        } else if (failureMode == FAILURE_MODE_ENABLE_DOZE) {
            simulatePowerStateChangeDoze(true);
        } else if (failureMode == FAILURE_MODE_DISABLE_LOCATIONING) {
            when(mockPermissionUtil.isLocationModeEnabled()).thenReturn(false);
            simulateLocationModeChange();
        }
        mMockLooper.dispatchAll();

        assertFalse(mDut.isAvailable());
        validateCorrectRttStatusChangeBroadcast();
        if (failureMode != FAILURE_MODE_DISABLE_WIFI) {
            verify(mockRttControllerHal).rangeCancel(eq(mIntCaptor.getValue()), any());
        }
        verify(mockCallback).onRangingFailure(
                RangingResultCallback.STATUS_CODE_FAIL_RTT_NOT_AVAILABLE);
        verify(mockCallback2).onRangingFailure(
                RangingResultCallback.STATUS_CODE_FAIL_RTT_NOT_AVAILABLE);
        verifyWakeupCancelled();

        // (3) issue another request: it should fail
        mDut.startRanging(mockIbinder, mPackageName, mFeatureId, null, request3,
                mockCallback3, mExtras);
        mMockLooper.dispatchAll();

        verify(mockCallback3).onRangingFailure(
                RangingResultCallback.STATUS_CODE_FAIL_RTT_NOT_AVAILABLE);

        // (4) enable RTT: nothing should happen (no requests in queue!)
        if (failureMode == FAILURE_MODE_DISABLE_WIFI) {
            mRttLifecycleCbCaptor.getValue().onNewRttController(mockRttControllerHal);
            verify(mockRttControllerHal, times(2)).registerRangingResultsCallback(any());
        } else if (failureMode == FAILURE_MODE_ENABLE_DOZE) {
            simulatePowerStateChangeDoze(false);
        } else if (failureMode == FAILURE_MODE_DISABLE_LOCATIONING) {
            when(mockPermissionUtil.isLocationModeEnabled()).thenReturn(true);
            simulateLocationModeChange();
        }
        mMockLooper.dispatchAll();

        assertTrue(mDut.isAvailable());
        validateCorrectRttStatusChangeBroadcast();

        // verify metrics
        verify(mockMetrics).recordRequest(eq(mDefaultWs), eq(request1));
        verify(mockMetrics).recordRequest(eq(mDefaultWs), eq(request2));
        verify(mockMetrics, times(3)).recordOverallStatus(
                WifiMetricsProto.WifiRttLog.OVERALL_RTT_NOT_AVAILABLE);
        verify(mockMetrics).enableVerboseLogging(anyBoolean());
        verifyNoMoreInteractions(mockRttControllerHal, mockMetrics, mockCallback, mockCallback2,
                mockCallback3, mAlarmManager.getAlarmManager());
    }

    /*
     * Utilities
     */

    /**
     * Simulate power state change due to doze. Changes the power manager return values and
     * dispatches a broadcast.
     */
    private void simulatePowerStateChangeDoze(boolean isDozeOn) {
        when(mMockPowerManager.isDeviceIdleMode()).thenReturn(isDozeOn);

        Intent intent = new Intent(PowerManager.ACTION_DEVICE_IDLE_MODE_CHANGED);
        mPowerBcastReceiver.onReceive(mockContext, intent);
    }

    /**
     * Simulate the broadcast which is dispatched when a LOCATION_MODE is modified.
     */
    private void simulateLocationModeChange() {
        Intent intent = new Intent(LocationManager.MODE_CHANGED_ACTION);
        mLocationModeReceiver.onReceive(mockContext, intent);
    }

    private void verifyWakeupSet(long timeout, long baseTime) {
        ArgumentCaptor<Long> longCaptor = ArgumentCaptor.forClass(Long.class);

        mInOrder.verify(mAlarmManager.getAlarmManager()).setExact(anyInt(), longCaptor.capture(),
                eq(RttServiceImpl.HAL_RANGING_TIMEOUT_TAG), any(AlarmManager.OnAlarmListener.class),
                any(Handler.class));

        assertEquals(baseTime + timeout, longCaptor.getValue().longValue());
    }

    private void verifyWakeupCancelled() {
        mInOrder.verify(mAlarmManager.getAlarmManager()).cancel(
                any(AlarmManager.OnAlarmListener.class));
    }

    /**
     * Validates that the broadcast sent on RTT status change is correct.
     *
     */
    private void validateCorrectRttStatusChangeBroadcast() {
        ArgumentCaptor<Intent> intent = ArgumentCaptor.forClass(Intent.class);

        mInOrder.verify(mockContext).sendBroadcastAsUser(intent.capture(), eq(UserHandle.ALL));
        assertEquals(intent.getValue().getAction(), WifiRttManager.ACTION_WIFI_RTT_STATE_CHANGED);
    }

    private class AwareTranslatePeerHandlesToMac extends MockAnswerUtil.AnswerWithArguments {
        private int mExpectedUid;
        private MacAddrMapping[] mPeerIdToMacList;

        AwareTranslatePeerHandlesToMac(int expectedUid, MacAddrMapping[] peerIdToMacList) {
            mExpectedUid = expectedUid;
            mPeerIdToMacList = peerIdToMacList;
        }

        public void answer(int uid, int[] peerIds, IWifiAwareMacAddressProvider callback) {
            assertEquals("Invalid UID", mExpectedUid, uid);

            List<MacAddrMapping> result = new ArrayList();
            for (int peerId: peerIds) {
                byte[] macBytes = null;
                for (MacAddrMapping mapping : mPeerIdToMacList) {
                    if (mapping.peerId == peerId) {
                        macBytes = mapping.macAddress;
                        break;
                    }
                }
                MacAddrMapping mapping = new MacAddrMapping();
                mapping.peerId = peerId;
                mapping.macAddress = macBytes;
                result.add(mapping);
            }

            try {
                callback.macAddress(result.toArray(new MacAddrMapping[0]));
            } catch (RemoteException e) {
                e.printStackTrace();
            }
        }
    }

    private class BinderDeathAnswerBase extends MockAnswerUtil.AnswerWithArguments {
        protected Set<IBinder.DeathRecipient> mUniqueExecs = new HashSet<>();
    }

    private class BinderLinkToDeathAnswer extends BinderDeathAnswerBase {
        public void answer(IBinder.DeathRecipient recipient, int flags) {
            mUniqueExecs.add(recipient);
        }
    }

    private class BinderUnlinkToDeathAnswer extends BinderDeathAnswerBase {
        public boolean answer(IBinder.DeathRecipient recipient, int flags) {
            mUniqueExecs.add(recipient);
            return true;
        }
    }

    private class ClockAnswer extends MockAnswerUtil.AnswerWithArguments {
        public long time;

        public long answer() {
            return time;
        }
    }

    @Mock
    WifiRttController.Capabilities mMockCapabilities;

    /**
     * Helper to create a mock ResponderConfig.
     */
    private ResponderConfig createMockResponderConfig(int type, boolean is80211azNtbSupported,
            long ntbMaxTimeMicros) {
        ResponderConfig mockConfig = mock(ResponderConfig.class);
        when(mockConfig.getResponderType()).thenReturn(type);
        when(mockConfig.is80211azNtbSupported()).thenReturn(is80211azNtbSupported);
        when(mockConfig.getNtbMaxTimeBetweenMeasurementsMicros()).thenReturn(ntbMaxTimeMicros);
        return mockConfig;
    }

    @Test
    public void calculateTimeout_emptyResponderList_returnsBaseTimeout() {
        List<ResponderConfig> responders = Collections.emptyList();
        long timeout = RttServiceImpl.calculateRangeRequestTimeoutMs(responders, mMockCapabilities);
        Assert.assertEquals(RttServiceImpl.HAL_RANGING_TIMEOUT_MS, timeout);
    }

    @Test
    public void calculateTimeout_nullResponderList_returnsBaseTimeout() {
        long timeout = RttServiceImpl.calculateRangeRequestTimeoutMs(null, mMockCapabilities);
        Assert.assertEquals(RttServiceImpl.HAL_RANGING_TIMEOUT_MS, timeout);
    }

    @Test
    public void calculateTimeout_noSpecialResponders_returnsBaseTimeout() {
        ResponderConfig normalResponder = createMockResponderConfig(ResponderConfig.RESPONDER_AP,
                false, 0); // Assuming RESPONDER_AP is a valid type
        List<ResponderConfig> responders = Collections.singletonList(normalResponder);

        long timeout = RttServiceImpl.calculateRangeRequestTimeoutMs(responders, mMockCapabilities);
        Assert.assertEquals(RttServiceImpl.HAL_RANGING_TIMEOUT_MS, timeout);
    }

    @Test
    public void calculateTimeout_oneAwareResponder_returnsAwareTimeout() {
        ResponderConfig awareResponder = createMockResponderConfig(ResponderConfig.RESPONDER_AWARE,
                false, 0);
        List<ResponderConfig> responders = Collections.singletonList(awareResponder);

        long timeout = RttServiceImpl.calculateRangeRequestTimeoutMs(responders, mMockCapabilities);
        Assert.assertEquals(RttServiceImpl.HAL_AWARE_RANGING_TIMEOUT_MS, timeout);
    }

    @Test
    public void calculateTimeout_awareAndNormalResponders_returnsAwareTimeout() {
        ResponderConfig awareResponder = createMockResponderConfig(ResponderConfig.RESPONDER_AWARE,
                false, 0);
        ResponderConfig normalResponder = createMockResponderConfig(ResponderConfig.RESPONDER_AP,
                false, 0);
        List<ResponderConfig> responders = Arrays.asList(normalResponder, awareResponder);

        long timeout = RttServiceImpl.calculateRangeRequestTimeoutMs(responders, mMockCapabilities);
        Assert.assertEquals(RttServiceImpl.HAL_AWARE_RANGING_TIMEOUT_MS, timeout);
    }

    @Test
    public void calculateTimeout_ntbSupported_ntbResponder_returnsNtbTimeout() {
        mMockCapabilities.ntbInitiatorSupported = true;
        long ntbTimeMicros = 15000_000; // 15 seconds
        long ntbTimeMillis = ntbTimeMicros / 1000;

        ResponderConfig ntbResponder = createMockResponderConfig(ResponderConfig.RESPONDER_AP, true,
                ntbTimeMicros);
        List<ResponderConfig> responders = Collections.singletonList(ntbResponder);

        long expectedTimeout = Math.max(RttServiceImpl.HAL_RANGING_TIMEOUT_MS, ntbTimeMillis);

        long timeout = RttServiceImpl.calculateRangeRequestTimeoutMs(responders, mMockCapabilities);
        assertEquals(expectedTimeout, timeout);
    }

    @Test
    public void calculateTimeout_ntbNotSupportedByInitiator_ntbResponder_returnsBaseTimeout() {
        mMockCapabilities.ntbInitiatorSupported = false; // Initiator doesn't
        // support NTB
        long ntbTimeMicros = 15000_000; // 15 seconds

        ResponderConfig ntbResponder = createMockResponderConfig(ResponderConfig.RESPONDER_AP, true,
                ntbTimeMicros); // Responder supports NTB
        List<ResponderConfig> responders = Collections.singletonList(ntbResponder);

        long timeout = RttServiceImpl.calculateRangeRequestTimeoutMs(responders, mMockCapabilities);
        Assert.assertEquals(RttServiceImpl.HAL_RANGING_TIMEOUT_MS, timeout); // Should fallback
        // to base
    }

    @Test
    public void calculateTimeout_ntbSupported_ntbResponderNotSupported_returnsBaseTimeout() {
        mMockCapabilities.ntbInitiatorSupported = true;
        long ntbTimeMicros = 15000_000; // 15 seconds

        ResponderConfig nonNtbResponder = createMockResponderConfig(ResponderConfig.RESPONDER_AP,
                false, ntbTimeMicros); // Responder doesn't support
        // NTB
        List<ResponderConfig> responders = Collections.singletonList(nonNtbResponder);

        long timeout = RttServiceImpl.calculateRangeRequestTimeoutMs(responders, mMockCapabilities);
        Assert.assertEquals(RttServiceImpl.HAL_RANGING_TIMEOUT_MS, timeout); // Should fallback
        // to base
    }

    @Test
    public void calculateTimeout_awareAndNtbResponders_ntbHigher_returnsNtbTimeout() {
        mMockCapabilities.ntbInitiatorSupported = true;
        long ntbTimeMicros =
                (RttServiceImpl.HAL_AWARE_RANGING_TIMEOUT_MS + 1000) * 1000; // NTB time >
        // Aware time
        long ntbTimeMillis = ntbTimeMicros / 1000;

        ResponderConfig awareResponder = createMockResponderConfig(ResponderConfig.RESPONDER_AWARE,
                false, 0);
        ResponderConfig ntbResponder = createMockResponderConfig(ResponderConfig.RESPONDER_AP, true,
                ntbTimeMicros);
        List<ResponderConfig> responders = Arrays.asList(awareResponder, ntbResponder);

        long expectedTimeout = Math.max(RttServiceImpl.HAL_AWARE_RANGING_TIMEOUT_MS, ntbTimeMillis);

        long timeout = RttServiceImpl.calculateRangeRequestTimeoutMs(responders, mMockCapabilities);
        assertEquals(expectedTimeout, timeout);
    }

    @Test
    public void calculateTimeout_awareAndNtbResponders_awareHigher_returnsAwareTimeout() {
        mMockCapabilities.ntbInitiatorSupported = true;
        // NTB time < Aware time (after conversion to ms)
        long ntbTimeMicros = (RttServiceImpl.HAL_AWARE_RANGING_TIMEOUT_MS - 1000) * 1000;
        if (ntbTimeMicros < 0) {
            ntbTimeMicros = RttServiceImpl.HAL_RANGING_TIMEOUT_MS * 500; // ensure
        }
        // positive and smaller
        long ntbTimeMillis = ntbTimeMicros / 1000;


        ResponderConfig awareResponder = createMockResponderConfig(ResponderConfig.RESPONDER_AWARE,
                false, 0);
        ResponderConfig ntbResponder = createMockResponderConfig(ResponderConfig.RESPONDER_AP, true,
                ntbTimeMicros);
        List<ResponderConfig> responders = Arrays.asList(awareResponder, ntbResponder);

        long expectedTimeout = Math.max(RttServiceImpl.HAL_AWARE_RANGING_TIMEOUT_MS, ntbTimeMillis);
        // In this setup, Aware timeout should be greater
        expectedTimeout = Math.max(expectedTimeout, RttServiceImpl.HAL_RANGING_TIMEOUT_MS);


        long timeout = RttServiceImpl.calculateRangeRequestTimeoutMs(responders, mMockCapabilities);
        Assert.assertEquals(expectedTimeout, timeout);
    }

    @Test
    public void calculateTimeout_nullCapabilities_ntbResponder_returnsBaseOrDefaultAware() {
        // If capabilities is null, ntbInitiatorSupported check should effectively be false.
        long ntbTimeMicros = 15000_000; // 15 seconds

        ResponderConfig ntbResponder = createMockResponderConfig(ResponderConfig.RESPONDER_AP, true,
                ntbTimeMicros);
        ResponderConfig awareResponder = createMockResponderConfig(ResponderConfig.RESPONDER_AWARE,
                false, 0);

        List<ResponderConfig> respondersNtbOnly = Collections.singletonList(ntbResponder);
        long timeoutNtbOnly = RttServiceImpl.calculateRangeRequestTimeoutMs(respondersNtbOnly,
                null); // Pass null capabilities
        Assert.assertEquals(RttServiceImpl.HAL_RANGING_TIMEOUT_MS, timeoutNtbOnly);

        List<ResponderConfig> respondersWithAware = Arrays.asList(ntbResponder, awareResponder);
        long timeoutWithAware = RttServiceImpl.calculateRangeRequestTimeoutMs(respondersWithAware,
                null); // Pass null capabilities
        Assert.assertEquals(RttServiceImpl.HAL_AWARE_RANGING_TIMEOUT_MS, timeoutWithAware);
    }

    /**
     * Validate that when the HAL returns results with "busy" entries (i.e. some requests
     * failed because the peer is busy) they are filled-in with FAILED_BUSY results.
     */
    @Test
    public void testBusyResults() throws Exception {
        RangingRequest request = RttTestUtils.getDummyRangingRequest((byte) 0);
        List<RangingResult> halResults = new ArrayList<>();
        List<RangingResult> expectedResults = new ArrayList<>();
        final int retryAfterDurationMillis = 1234;

        // result 0: success
        halResults.add(new RangingResult.Builder()
                .setStatus(WifiRttController.FRAMEWORK_RTT_STATUS_SUCCESS)
                .setMacAddress(request.mRttPeers.get(0).macAddress).build());
        expectedResults.add(new RangingResult.Builder()
                .setStatus(RangingResult.STATUS_SUCCESS)
                .setMacAddress(request.mRttPeers.get(0).macAddress).build());

        // result 1: busy
        halResults.add(new RangingResult.Builder()
                .setStatus(WifiRttController.FRAMEWORK_RTT_STATUS_FAIL_BUSY_TRY_LATER)
                .setMacAddress(request.mRttPeers.get(1).macAddress)
                .setRetryAfterDurationMillis(retryAfterDurationMillis).build());
        expectedResults.add(new RangingResult.Builder()
                .setStatus(RangingResult.STATUS_BUSY_TRY_LATER)
                .setMacAddress(request.mRttPeers.get(1).macAddress)
                .setRetryAfterDurationMillis(retryAfterDurationMillis).build());

        // result 2: fail
        halResults.add(new RangingResult.Builder()
                .setStatus(WifiRttController.FRAMEWORK_RTT_STATUS_FAILURE)
                .setMacAddress(request.mRttPeers.get(2).macAddress).build());
        expectedResults.add(new RangingResult.Builder()
                .setStatus(RangingResult.STATUS_FAIL)
                .setMacAddress(request.mRttPeers.get(2).macAddress).build());


        // (1) request ranging operation
        mDut.startRanging(mockIbinder, mPackageName, mFeatureId, null, request,
                mockCallback, mExtras);
        mMockLooper.dispatchAll();

        // (2) verify that the request was issued to the WifiRttController
        verify(mockRttControllerHal).rangeRequest(mIntCaptor.capture(), eq(request));
        verifyWakeupSet(RttServiceImpl.HAL_AWARE_RANGING_TIMEOUT_MS, 0);

        // (3) return results with missing entries
        mRangingResultsCbCaptor.getValue()
                .onRangingResults(mIntCaptor.getValue(), halResults);
        mMockLooper.dispatchAll();

        // (5) verify that (full) results dispatched
        verify(mockCallback).onRangingResults(mListCaptor.capture());
        assertTrue(compareListContentsNoOrdering(expectedResults, mListCaptor.getValue()));
        verifyWakeupCancelled();

        // verify metrics
        verify(mockMetrics).recordRequest(eq(mDefaultWs), eq(request));
        verify(mockMetrics).recordResult(eq(request), eq(halResults), anyInt());
        verify(mockMetrics).recordOverallStatus(WifiMetricsProto.WifiRttLog.OVERALL_SUCCESS);
        verify(mockMetrics).enableVerboseLogging(anyBoolean());
        verifyNoMoreInteractions(mockRttControllerHal, mockMetrics, mockCallback,
                mAlarmManager.getAlarmManager());
    }

    @Test
    public void testGetProximityDetectionCharacteristics_whenDisabled_returnsNull()
            throws Exception {
        assumeTrue(Environment.isSdkNewerThanB());
        ProximityDetectionCharacteristics characteristics =
                mDut.getProximityDetectionCharacteristics();
        mMockLooper.dispatchAll();
        assertNull(characteristics);
    }

    @Test
    public void testGetProximityDetectionCharacteristics() throws Exception {
        setupRttServiceForProximityRanging();
        ProximityDetectionCharacteristics characteristics =
                mDut.getProximityDetectionCharacteristics();
        mMockLooper.dispatchAll();
        assertNotNull(characteristics);
        // check that default device name is set
        assertNotNull(characteristics.getProximityDetectionDeviceName());
        assertEquals(mProximityRangingCapabilities.deviceName,
                characteristics.getProximityDetectionDeviceName());
    }

    @Test
    public void testSetProximityDetectionDeviceName() throws Exception {
        setupRttServiceForProximityRanging();
        String deviceName = "testDevice";
        mDut.setProximityDetectionDeviceName(deviceName);
        mMockLooper.dispatchAll();
        verify(mMockSupplicantRttController).setProximityRangingDeviceName(eq(deviceName));
        assertEquals(deviceName, mDut.mProximityRangingDeviceName);
    }

    @Test
    public void testGetProximityDetectionRandomizedMacAddress_whenDisabled_returnsNull()
            throws Exception {
        assumeTrue(Environment.isSdkNewerThanB());
        MacAddress macAddress = mDut.getProximityDetectionRandomizedMacAddress();
        mMockLooper.dispatchAll();
        assertNull(macAddress);
    }

    @Test
    public void testGetProximityDetectionRandomizedMacAddress() throws Exception {
        setupRttServiceForProximityRanging();
        MacAddress macAddress = mDut.getProximityDetectionRandomizedMacAddress();
        mMockLooper.dispatchAll();
        assertNotNull(macAddress);
        assertEquals(mDut.mProximityRangingRandomizedMacAddress, macAddress);
    }

    @Test
    public void testStartContinuousRangingSuccess() throws Exception {
        setupRttServiceForProximityRanging();
        RangingRequest request = RttTestUtils.getDummyContinuousRangingRequest();
        IContinuousRangingResultCallback callback = mock(IContinuousRangingResultCallback.class);
        IBinder binder = mock(IBinder.class);
        when(callback.asBinder()).thenReturn(binder);
        when(mMockSupplicantRttController.rangeRequest(anyInt(), any(RangingRequest.class)))
                .thenReturn(true);
        mDut.startContinuousRanging(binder, mPackageName, mFeatureId, null, request,
                callback);
        mMockLooper.dispatchAll();

        verify(mMockSupplicantRttController).rangeRequest(mIntCaptor.capture(),
                mRequestCaptor.capture());
    }

    @Test
    public void testStartContinuousRanging_PreservesCustomizedProperties() throws Exception {
        setupRttServiceForProximityRanging();
        RangingRequest dummyRequest = RttTestUtils.getDummyContinuousRangingRequest();
        ResponderConfig responder = dummyRequest.mRttPeers.get(0);

        int customBurstSize = 15;
        int customSecurityMode = RangingRequest.SECURITY_MODE_OPPORTUNISTIC;

        RangingRequest request = new RangingRequest.Builder()
                .addResponder(responder)
                .setRttBurstSize(customBurstSize)
                .setSecurityMode(customSecurityMode)
                .build();

        IContinuousRangingResultCallback callback = mock(IContinuousRangingResultCallback.class);
        IBinder binder = mock(IBinder.class);
        when(callback.asBinder()).thenReturn(binder);
        when(mMockSupplicantRttController.rangeRequest(anyInt(), any(RangingRequest.class)))
                .thenReturn(true);

        mDut.startContinuousRanging(binder, mPackageName, mFeatureId, null, request,
                callback);
        mMockLooper.dispatchAll();

        verify(mMockSupplicantRttController).rangeRequest(mIntCaptor.capture(),
                mRequestCaptor.capture());

        RangingRequest capturedRequest = mRequestCaptor.getValue();
        assertNotNull(capturedRequest);
        assertEquals(customBurstSize, capturedRequest.getRttBurstSize());
        assertEquals(customSecurityMode, capturedRequest.getSecurityMode());
    }

    @Test
    public void testStartContinuousRangingSuccessWithUsdPeerId() throws Exception {
        setupRttServiceForProximityRanging();
        RangingRequest request = RttTestUtils.getDummyContinuousRangingRequestWithUsdPeerId();
        IContinuousRangingResultCallback callback = mock(IContinuousRangingResultCallback.class);
        IBinder binder = mock(IBinder.class);
        when(callback.asBinder()).thenReturn(binder);
        when(mUsdRequestManager.getMacAddressFromUsdPeerId(1234))
                .thenReturn(TEST_STA_MAC_ADDRESS.toByteArray());
        when(mMockSupplicantRttController.rangeRequest(anyInt(), any(RangingRequest.class)))
                .thenReturn(true);

        mDut.startContinuousRanging(binder, mPackageName, mFeatureId, null, request,
                callback);
        mMockLooper.dispatchAll();

        verify(mUsdRequestManager).getMacAddressFromUsdPeerId(1234);
        verify(mMockSupplicantRttController).rangeRequest(mIntCaptor.capture(),
                mRequestCaptor.capture());

        RangingRequest sentRequest = mRequestCaptor.getValue();
        assertEquals(1, sentRequest.mRttPeers.size());
        assertEquals(TEST_STA_MAC_ADDRESS,
                sentRequest.mRttPeers.get(0).getMacAddress());
    }

    @Test
    public void testContinuousRangingResultsWithUsdPeerId() throws Exception {
        setupRttServiceForProximityRanging();
        RangingRequest request = RttTestUtils.getDummyContinuousRangingRequestWithUsdPeerId();
        IContinuousRangingResultCallback callback = mock(IContinuousRangingResultCallback.class);
        IBinder binder = mock(IBinder.class);
        when(callback.asBinder()).thenReturn(binder);

        // USD peer ID translation to MAC
        when(mUsdRequestManager.getMacAddressFromUsdPeerId(1234))
                .thenReturn(TEST_STA_MAC_ADDRESS.toByteArray());
        when(mMockSupplicantRttController.rangeRequest(anyInt(), any(RangingRequest.class)))
                .thenReturn(true);

        mDut.startContinuousRanging(binder, mPackageName, mFeatureId, mDefaultWs, request,
                callback);
        mMockLooper.dispatchAll();

        verify(mMockSupplicantRttController).rangeRequest(mIntCaptor.capture(), any());
        int cmdId = mIntCaptor.getValue();

        // Create HAL ranging results using the translated MAC address
        List<RangingResult> halResults = new ArrayList<>();
        halResults.add(new RangingResult.Builder()
                .setStatus(WifiRttController.FRAMEWORK_RTT_STATUS_SUCCESS)
                .setMacAddress(TEST_STA_MAC_ADDRESS)
                .setDistanceMm(100)
                .build());

        // Simulate HAL sending the results
        mDut.mSupplicantRttEventCallback.onRangingResults(cmdId, halResults);
        mMockLooper.dispatchAll();

        // Verify the callback receives the results with USD peer ID mapped back
        verify(callback).onRangingResults(mListCaptor.capture());
        List<RangingResult> appResults = mListCaptor.getValue();
        assertEquals(1, appResults.size());
        RangingResult appResult = appResults.get(0);

        assertEquals(RangingResult.STATUS_SUCCESS, appResult.getStatus());
        assertEquals(TEST_STA_MAC_ADDRESS, appResult.getMacAddress());
        assertEquals(1234, appResult.getUsdPeerId());
        assertEquals(100, appResult.getDistanceMm());
    }

    @Test
    public void testContinuousRangingResults_nullResults() throws Exception {
        setupRttServiceForProximityRanging();
        RangingRequest request = RttTestUtils.getDummyContinuousRangingRequest();
        IContinuousRangingResultCallback callback = mock(IContinuousRangingResultCallback.class);
        IBinder binder = mock(IBinder.class);
        when(callback.asBinder()).thenReturn(binder);
        when(mMockSupplicantRttController.rangeRequest(anyInt(), any(RangingRequest.class)))
                .thenReturn(true);

        mDut.startContinuousRanging(binder, mPackageName, mFeatureId, mDefaultWs, request,
                callback);
        mMockLooper.dispatchAll();

        verify(mMockSupplicantRttController).rangeRequest(mIntCaptor.capture(), any());
        int cmdId = mIntCaptor.getValue();

        // Pass null results
        mDut.mSupplicantRttEventCallback.onRangingResults(cmdId, null);
        mMockLooper.dispatchAll();

        verify(callback).onRangingResults(mListCaptor.capture());
        assertTrue(mListCaptor.getValue().isEmpty());
    }

    @Test
    public void testContinuousRangingResults_emptyResults() throws Exception {
        setupRttServiceForProximityRanging();
        RangingRequest request = RttTestUtils.getDummyContinuousRangingRequest();
        IContinuousRangingResultCallback callback = mock(IContinuousRangingResultCallback.class);
        IBinder binder = mock(IBinder.class);
        when(callback.asBinder()).thenReturn(binder);
        when(mMockSupplicantRttController.rangeRequest(anyInt(), any(RangingRequest.class)))
                .thenReturn(true);

        mDut.startContinuousRanging(binder, mPackageName, mFeatureId, mDefaultWs, request,
                callback);
        mMockLooper.dispatchAll();

        verify(mMockSupplicantRttController).rangeRequest(mIntCaptor.capture(), any());
        int cmdId = mIntCaptor.getValue();

        // Pass empty results
        mDut.mSupplicantRttEventCallback.onRangingResults(cmdId, new ArrayList<>());
        mMockLooper.dispatchAll();

        verify(callback).onRangingResults(mListCaptor.capture());
        assertTrue(mListCaptor.getValue().isEmpty());
    }

    @Test
    public void testContinuousRangingResults_multipleResults() throws Exception {
        setupRttServiceForProximityRanging();
        RangingRequest request = RttTestUtils.getDummyContinuousRangingRequest();
        IContinuousRangingResultCallback callback = mock(IContinuousRangingResultCallback.class);
        IBinder binder = mock(IBinder.class);
        when(callback.asBinder()).thenReturn(binder);
        when(mMockSupplicantRttController.rangeRequest(anyInt(), any(RangingRequest.class)))
                .thenReturn(true);

        mDut.startContinuousRanging(binder, mPackageName, mFeatureId, mDefaultWs, request,
                callback);
        mMockLooper.dispatchAll();

        verify(mMockSupplicantRttController).rangeRequest(mIntCaptor.capture(), any());
        int cmdId = mIntCaptor.getValue();

        // Pass multiple results
        List<RangingResult> halResults = new ArrayList<>();
        halResults.add(new RangingResult.Builder()
                .setStatus(WifiRttController.FRAMEWORK_RTT_STATUS_SUCCESS)
                .setMacAddress(TEST_STA_MAC_ADDRESS)
                .setDistanceMm(100)
                .build());
        halResults.add(new RangingResult.Builder()
                .setStatus(WifiRttController.FRAMEWORK_RTT_STATUS_SUCCESS)
                .setMacAddress(TEST_STA_MAC_ADDRESS)
                .setDistanceMm(200)
                .build());
        mDut.mSupplicantRttEventCallback.onRangingResults(cmdId, halResults);
        mMockLooper.dispatchAll();

        verify(callback).onRangingResults(mListCaptor.capture());
        assertTrue(mListCaptor.getValue().isEmpty());
    }

    @Test
    public void testStartContinuousRangingWithUsdPeerIdNotFound() throws Exception {
        setupRttServiceForProximityRanging();
        RangingRequest request = RttTestUtils.getDummyContinuousRangingRequestWithUsdPeerId();
        IContinuousRangingResultCallback callback = mock(IContinuousRangingResultCallback.class);
        IBinder binder = mock(IBinder.class);
        when(callback.asBinder()).thenReturn(binder);

        when(mUsdRequestManager.getMacAddressFromUsdPeerId(1234)).thenReturn(null);

        mDut.startContinuousRanging(binder, mPackageName, mFeatureId, null, request,
                callback);
        mMockLooper.dispatchAll();

        verify(mUsdRequestManager).getMacAddressFromUsdPeerId(1234);
        verify(callback).onRangingFailure(ContinuousRangingResultCallback.FAILURE_REASON_GENERIC);
    }

    @Test
    public void testStartContinuousRangingWithUsdPeerId_UsdManagerNull() throws Exception {
        setupRttServiceForProximityRanging();
        RangingRequest request = RttTestUtils.getDummyContinuousRangingRequestWithUsdPeerId();
        IContinuousRangingResultCallback callback = mock(IContinuousRangingResultCallback.class);
        IBinder binder = mock(IBinder.class);
        when(callback.asBinder()).thenReturn(binder);

        // Mock UsdRequestManager returning null
        when(mWifiInjector.getUsdRequestManager()).thenReturn(null);

        mDut.startContinuousRanging(binder, mPackageName, mFeatureId, null, request, callback);
        mMockLooper.dispatchAll();

        verify(callback).onRangingFailure(ContinuousRangingResultCallback.FAILURE_REASON_GENERIC);
    }

    @Test
    public void testStartContinuousRanging_SupplicantWifiRttControllerIsNullDuringExecution()
        throws Exception {
        setupRttServiceForProximityRanging();
        RangingRequest request = RttTestUtils.getDummyContinuousRangingRequest();
        IContinuousRangingResultCallback callback = mock(IContinuousRangingResultCallback.class);
        IBinder binder = mock(IBinder.class);
        when(callback.asBinder()).thenReturn(binder);

        // Call startContinuousRanging while mSupplicantWifiRttController is non-null
        // so it passes the initial synchronous check and gets posted to the handler thread.
        mDut.startContinuousRanging(binder, mPackageName, mFeatureId, mDefaultWs,
                request, callback);

        // Nullify the controller before the handler processes the message to hit the first branch
        mDut.mSupplicantWifiRttController = null;
        mMockLooper.dispatchAll();

        // Verify the failure callback and metrics recording
        verify(callback).onRangingFailure(
                ContinuousRangingResultCallback.FAILURE_REASON_RTT_NOT_AVAILABLE);
        verify(mockMetrics).recordContinuousRangingStartStatus(
                ContinuousRangingResultCallback.FAILURE_REASON_RTT_NOT_AVAILABLE, request);
    }

    @Test
    public void testStartContinuousRanging_AnotherContinuousSessionActive() throws Exception {
        setupRttServiceForProximityRanging();
        when(mMockSupplicantRttController.rangeRequest(anyInt(), any(RangingRequest.class)))
                .thenReturn(true);

        // 1. Start the FIRST continuous ranging session so mContinuousRangingSessions is NOT empty
        RangingRequest request1 = RttTestUtils.getDummyContinuousRangingRequest();
        IContinuousRangingResultCallback callback1 = mock(IContinuousRangingResultCallback.class);
        IBinder binder1 = mock(IBinder.class);
        when(callback1.asBinder()).thenReturn(binder1);
        mDut.startContinuousRanging(binder1, mPackageName, mFeatureId, mDefaultWs,
                request1, callback1);
        mMockLooper.dispatchAll();

        // 2. Try to start a SECOND continuous ranging session to hit the second branch
        RangingRequest request2 = RttTestUtils.getDummyContinuousRangingRequest();
        IContinuousRangingResultCallback callback2 = mock(IContinuousRangingResultCallback.class);
        IBinder binder2 = mock(IBinder.class);
        when(callback2.asBinder()).thenReturn(binder2);

        mDut.startContinuousRanging(binder2, mPackageName, mFeatureId, mDefaultWs,
                request2, callback2);
        mMockLooper.dispatchAll();

        // Verify the failure callback and metrics recording for the second request
        verify(callback2).onRangingFailure(
                ContinuousRangingResultCallback.FAILURE_REASON_RTT_BUSY);
        verify(mockMetrics).recordContinuousRangingStartStatus(
                ContinuousRangingResultCallback.FAILURE_REASON_RTT_BUSY, request2);
    }

    @Test
    public void testStartContinuousRangingWithUsdPeerId_FlagDisabled() throws Exception {
        setupRttServiceForProximityRanging();

        // Disable the proximityRangingImpl flag
        when(Flags.proximityRangingImpl()).thenReturn(false);

        RangingRequest request = RttTestUtils.getDummyContinuousRangingRequestWithUsdPeerId();
        IContinuousRangingResultCallback callback = mock(IContinuousRangingResultCallback.class);
        IBinder binder = mock(IBinder.class);
        when(callback.asBinder()).thenReturn(binder);

        mDut.startContinuousRanging(binder, mPackageName, mFeatureId, null, request, callback);
        mMockLooper.dispatchAll();

        // Verifies that the failure callback is triggered when trying to use USD peer ID
        // while the feature flag is disabled
        verify(callback).onRangingFailure(
                ContinuousRangingResultCallback.FAILURE_REASON_RTT_NOT_AVAILABLE);
    }

    @Test
    public void testStartContinuousRangingWithInvalidRequest() throws Exception {
        setupRttServiceForProximityRanging();
        IContinuousRangingResultCallback callback = mock(IContinuousRangingResultCallback.class);

        // Null request
        assertThrows(IllegalArgumentException.class,
                () -> mDut.startContinuousRanging(mockIbinder, mPackageName, mFeatureId, null,
                        null, callback));

        // Empty request
        RangingRequest emptyRequest = new RangingRequest.Builder().build();
        assertThrows(IllegalArgumentException.class,
                () -> mDut.startContinuousRanging(mockIbinder, mPackageName, mFeatureId, null,
                        emptyRequest, callback));

        // Non-STA responder
        RangingRequest nonStaRequest = RttTestUtils.getDummyRangingRequest((byte) 1);
        assertThrows(IllegalArgumentException.class,
                () -> mDut.startContinuousRanging(mockIbinder, mPackageName, mFeatureId, null,
                        nonStaRequest, callback));

        // Missing MAC address and USD Peer ID
        ResponderConfig dummyConfig = RttTestUtils.getDummyContinuousRangingRequest()
                .mRttPeers.get(0);
        ResponderConfig invalidPeerResponder = new ResponderConfig.Builder()
                .setPeerHandle(new PeerHandle(1234))
                .setResponderType(ResponderConfig.RESPONDER_STA)
                .setSecureRangingConfig(dummyConfig.getSecureRangingConfig())
                .setProximityDetectionConfig(dummyConfig.getProximityDetectionConfig())
                .build();
        RangingRequest invalidPeerRequest = new RangingRequest.Builder()
                .addResponder(invalidPeerResponder)
                .build();
        mDut.startContinuousRanging(mockIbinder, mPackageName, mFeatureId, null,
                invalidPeerRequest, callback);
        mMockLooper.dispatchAll();
        verify(callback).onRangingFailure(ContinuousRangingResultCallback.FAILURE_REASON_GENERIC);
    }

    @Test
    public void testStartContinuousRangingWithProximityRangingImplFlagDisabled() throws Exception {
        when(Flags.proximityRangingImpl()).thenReturn(false);
        setupRttServiceForProximityRanging();
        RangingRequest request = RttTestUtils.getDummyContinuousRangingRequest();
        IContinuousRangingResultCallback callback = mock(IContinuousRangingResultCallback.class);

        mDut.startContinuousRanging(mockIbinder, mPackageName, mFeatureId, null, request,
                callback);
        mMockLooper.dispatchAll();

        verify(callback).onRangingFailure(ContinuousRangingResultCallback.FAILURE_REASON_GENERIC);
    }

    @Test
    public void testStopContinuousRanging() throws Exception {
        setupRttServiceForProximityRanging();
        mDut.stopContinuousRanging(null);
        mMockLooper.dispatchAll();
        // No exception should be thrown
    }

    /**
     * Verify that isScanning() returning true defers continuous ranging requests to
     * mPendingRetrySession instead of immediately initiating the request.
     */
    @Test
    public void testStartContinuousRanging_DeferredWhenScanning() throws Exception {
        setupRttServiceForProximityRanging();

        WifiScanner mockWifiScanner = mock(WifiScanner.class);
        when(mWifiInjector.getWifiScanner()).thenReturn(mockWifiScanner);
        when(mockWifiScanner.isScanning()).thenReturn(true);

        RangingRequest request = RttTestUtils.getDummyContinuousRangingRequest();
        IContinuousRangingResultCallback callback = mock(IContinuousRangingResultCallback.class);
        IBinder binder = mock(IBinder.class);
        when(callback.asBinder()).thenReturn(binder);

        mDut.startContinuousRanging(binder, mPackageName, mFeatureId, mDefaultWs, request,
                callback);
        mMockLooper.dispatchAll();

        // Verify rangeRequest was NOT called because scanning is active and request is kept pending
        verify(mMockSupplicantRttController, never()).rangeRequest(anyInt(), any());
    }

    /**
     * Verify automatic resumption of pending sessions on SCAN_RESULTS_AVAILABLE_ACTION broadcast.
     */
    @Test
    public void testContinuousRanging_ResumesOnScanResultsAvailableBroadcast() throws Exception {
        setupRttServiceForProximityRanging();

        WifiScanner mockWifiScanner = mock(WifiScanner.class);
        when(mWifiInjector.getWifiScanner()).thenReturn(mockWifiScanner);
        when(mockWifiScanner.isScanning()).thenReturn(true);
        when(mMockSupplicantRttController.rangeRequest(anyInt(), any(RangingRequest.class)))
                .thenReturn(true);

        RangingRequest request = RttTestUtils.getDummyContinuousRangingRequest();
        IContinuousRangingResultCallback callback = mock(IContinuousRangingResultCallback.class);
        IBinder binder = mock(IBinder.class);
        when(callback.asBinder()).thenReturn(binder);

        // Start continuous ranging while scanning is active -> gets deferred
        mDut.startContinuousRanging(binder, mPackageName, mFeatureId, mDefaultWs, request,
                callback);
        mMockLooper.dispatchAll();
        verify(mMockSupplicantRttController, never()).rangeRequest(anyInt(), any());

        // Scanning finishes
        when(mockWifiScanner.isScanning()).thenReturn(false);

        // Broadcast SCAN_RESULTS_AVAILABLE_ACTION
        mScanResultsBcastReceiver.onReceive(mockContext,
                new Intent(WifiManager.SCAN_RESULTS_AVAILABLE_ACTION));
        mMockLooper.dispatchAll();

        // Verify rangeRequest is now called for the resumed session
        verify(mMockSupplicantRttController).rangeRequest(mIntCaptor.capture(),
                mRequestCaptor.capture());
    }

    /**
     * Verify unification of single pending continuous ranging session (mPendingRetrySession):
     * starting a second continuous ranging session while one is pending fails with RTT_BUSY,
     * and stopping continuous ranging clears the pending session.
     */
    @Test
    public void testContinuousRanging_SinglePendingSessionUnification() throws Exception {
        setupRttServiceForProximityRanging();

        WifiScanner mockWifiScanner = mock(WifiScanner.class);
        when(mWifiInjector.getWifiScanner()).thenReturn(mockWifiScanner);
        when(mockWifiScanner.isScanning()).thenReturn(true);

        // 1. Start first session while device busy -> goes into mPendingRetrySession
        RangingRequest request1 = RttTestUtils.getDummyContinuousRangingRequest();
        IContinuousRangingResultCallback callback1 = mock(IContinuousRangingResultCallback.class);
        IBinder binder1 = mock(IBinder.class);
        when(callback1.asBinder()).thenReturn(binder1);

        mDut.startContinuousRanging(binder1, mPackageName, mFeatureId, mDefaultWs, request1,
                callback1);
        mMockLooper.dispatchAll();

        // 2. Start second session while first is pending -> should be rejected with RTT_BUSY
        RangingRequest request2 = RttTestUtils.getDummyContinuousRangingRequest();
        IContinuousRangingResultCallback callback2 = mock(IContinuousRangingResultCallback.class);
        IBinder binder2 = mock(IBinder.class);
        when(callback2.asBinder()).thenReturn(binder2);

        mDut.startContinuousRanging(binder2, mPackageName, mFeatureId, mDefaultWs, request2,
                callback2);
        mMockLooper.dispatchAll();

        verify(callback2).onRangingFailure(ContinuousRangingResultCallback.FAILURE_REASON_RTT_BUSY);

        // Register MAC callback to verify rotation
        IProximityDetectionMacAddressCallback macCallback =
                mock(IProximityDetectionMacAddressCallback.class);
        when(macCallback.asBinder()).thenReturn(mock(IBinder.class));
        mDut.registerProximityDetectionMacAddressCallback(macCallback);
        mMockLooper.dispatchAll();
        // Initial callback invocation upon registration
        verify(macCallback, times(1)).onResult(any());

        // 3. Stop the pending continuous ranging session
        mDut.stopContinuousRanging(mDefaultWs);
        mMockLooper.dispatchAll();

        verify(callback1).onRangingStopped(
                ContinuousRangingResultCallback.TERMINATE_REASON_USER_REQUEST);
        // Verify MAC and device name rotation occurred upon cancelling pending session
        verify(macCallback, times(2)).onResult(any());
        verify(mMockSupplicantRttController, times(2)).setProximityRangingMacAddress(any());
        verify(mMockSupplicantRttController, times(2)).setProximityRangingDeviceName(any());
    }

    /**
     * Verify over-the-air negotiation failure polling retries.
     */
    @Test
    public void testContinuousRanging_OtaNegotiationFailureRetry() throws Exception {
        setupRttServiceForProximityRanging();

        when(mMockSupplicantRttController.rangeRequest(anyInt(), any(RangingRequest.class)))
                .thenReturn(true);

        RangingRequest request = RttTestUtils.getDummyContinuousRangingRequest();
        IContinuousRangingResultCallback callback = mock(IContinuousRangingResultCallback.class);
        IBinder binder = mock(IBinder.class);
        when(callback.asBinder()).thenReturn(binder);

        // 1. Start continuous ranging session successfully
        mDut.startContinuousRanging(binder, mPackageName, mFeatureId, mDefaultWs, request,
                callback);
        mMockLooper.dispatchAll();

        verify(mMockSupplicantRttController).rangeRequest(mIntCaptor.capture(), any());
        int cmdId = mIntCaptor.getValue();

        // 2. Trigger OTA negotiation failure
        mDut.mSupplicantRttEventCallback.onContinuousRangingTerminated(
                cmdId, ContinuousRangingResultCallback.FAILURE_REASON_RTT_PD_NEGOTIATION_FAILED);
        mMockLooper.dispatchAll();

        // Callback should NOT be notified yet because it's retrying
        verify(callback, never()).onRangingStopped(anyInt());

        // 3. Move time forward by POLLING_RETRY_INTERVAL_MS (5000ms) to trigger
        // mPollingRetryRunnable
        mMockLooper.moveTimeForward(RttServiceImpl.POLLING_RETRY_INTERVAL_MS);
        mMockLooper.dispatchAll();

        // Verify rangeRequest was called a second time for retry #1
        verify(mMockSupplicantRttController, times(2)).rangeRequest(anyInt(), any());
    }

    /**
     * Verify disarming of mPollingRetryRunnable when continuous ranging is stopped while a retry
     * is pending.
     */
    @Test
    public void testContinuousRanging_OtaNegotiationFailureDisarmOnStop() throws Exception {
        setupRttServiceForProximityRanging();

        when(mMockSupplicantRttController.rangeRequest(anyInt(), any(RangingRequest.class)))
                .thenReturn(true);

        RangingRequest request = RttTestUtils.getDummyContinuousRangingRequest();
        IContinuousRangingResultCallback callback = mock(IContinuousRangingResultCallback.class);
        IBinder binder = mock(IBinder.class);
        when(callback.asBinder()).thenReturn(binder);

        mDut.startContinuousRanging(binder, mPackageName, mFeatureId, mDefaultWs, request,
                callback);
        mMockLooper.dispatchAll();

        verify(mMockSupplicantRttController).rangeRequest(mIntCaptor.capture(), any());
        int cmdId = mIntCaptor.getValue();

        // Trigger OTA negotiation failure -> schedules mPollingRetryRunnable
        mDut.mSupplicantRttEventCallback.onContinuousRangingTerminated(
                cmdId, ContinuousRangingResultCallback.FAILURE_REASON_RTT_PD_NEGOTIATION_FAILED);
        mMockLooper.dispatchAll();

        // Stop continuous ranging before polling timer fires
        mDut.stopContinuousRanging(mDefaultWs);
        mMockLooper.dispatchAll();

        // Verify session stopped callback sent
        verify(callback).onRangingStopped(
                ContinuousRangingResultCallback.TERMINATE_REASON_USER_REQUEST);

        // Move time forward past polling retry interval -> runnable was disarmed, so no
        // additional rangeRequest call
        mMockLooper.moveTimeForward(RttServiceImpl.POLLING_RETRY_INTERVAL_MS);
        mMockLooper.dispatchAll();

        verify(mMockSupplicantRttController, times(1)).rangeRequest(anyInt(), any());
    }

    @Test
    public void testSetWifiState_SdkNotNewerThanB() throws Exception {
        assumeFalse(Environment.isSdkNewerThanB());
        ClientModeManager clientModeManager = mock(ClientModeManager.class);
        when(mActiveModeWarden.getPrimaryClientModeManager()).thenReturn(clientModeManager);
        when(clientModeManager.getInterfaceName()).thenReturn(TEST_PD_INTERFACE_NAME);

        when(mWifiNative.isSupplicantAidlServiceVersionAtLeast(5)).thenReturn(true);

        mDut.setWifiState(WifiManager.WIFI_STATE_ENABLED);

        assertNull(mDut.mSupplicantWifiRttController);
        verify(mWifiNative, never()).createSupplicantWifiRttController(anyString());
    }

    private void setupRttServiceForProximityRanging() throws Exception {
        assumeTrue(Environment.isSdkNewerThanB());
        when(Flags.proximityRangingImpl()).thenReturn(true);
        mDut.mSupplicantWifiRttController = mMockSupplicantRttController;
        when(mActiveModeWarden.getPrimaryClientModeManager()).thenReturn(mMockClientModeManager);
        when(mMockClientModeManager.getInterfaceName()).thenReturn(TEST_PD_INTERFACE_NAME);
        when(mMockConcreteClientModeManager.getInterfaceName()).thenReturn(TEST_PD_INTERFACE_NAME);
        when(mWifiNative.isSupplicantAidlServiceVersionAtLeast(5))
                .thenReturn(true);
        when(mWifiNative.createSupplicantWifiRttController(TEST_PD_INTERFACE_NAME))
                .thenReturn(mMockSupplicantRttController);

        when(mMockConcreteClientModeManager.getConnectionInfo()).thenReturn(mMockWifiInfo);
        when(mMockWifiInfo.getMacAddress()).thenReturn(TEST_STA_MAC_ADDRESS.toString());

        // Mock HAL MAC address interaction
        doAnswer(new MockAnswerUtil.AnswerWithArguments() {
            @SuppressWarnings({"UnusedMethod", "EffectivelyPrivate"})
            public void answer(byte[] mac) throws Exception {
                mMockHalMacAddress = mac;
            }
        }).when(mMockSupplicantRttController).setProximityRangingMacAddress(any());
        doAnswer(new MockAnswerUtil.AnswerWithArguments() {
            @SuppressWarnings({"UnusedMethod", "EffectivelyPrivate"})
            public byte[] answer() throws Exception {
                return mMockHalMacAddress;
            }
        }).when(mMockSupplicantRttController).getProximityRangingMacAddress();

        doNothing().when(mMockSupplicantRttController).setProximityRangingDeviceName(anyString());

        when(mMockSupplicantRttController.getName()).thenReturn(TEST_PD_INTERFACE_NAME);
        mProximityRangingCapabilities = getMockPdCapabilities();
        when(mMockSupplicantRttController.getProximityRangingCapabilities()).thenReturn(
                mProximityRangingCapabilities);

        // Simulate Wi-Fi primary CMM changed to trigger RTT controller initialization
        mPrimaryCmmChangedCallbackCaptor.getValue().onChange(null, mMockConcreteClientModeManager);
        verify(mMockSupplicantRttController).setProximityRangingDeviceName(
                eq(mDut.mProximityRangingDeviceName));
        verify(mMockSupplicantRttController).setProximityRangingMacAddress(
                eq(mDut.mProximityRangingRandomizedMacAddress.toByteArray()));
    }

    @Test
    public void testInitializeSupplicantWifiRttController() throws Exception {
        setupRttServiceForProximityRanging();
        // Test success case
        verify(mMockSupplicantRttController).getName();
        verify(mMockSupplicantRttController).setProximityRangingDeviceName(any());
        verify(mMockSupplicantRttController).setProximityRangingMacAddress(any());
        verify(mMockSupplicantRttController).getProximityRangingCapabilities();

        // Test failure cases
        mDut.mSupplicantWifiRttController = null;
        assertFalse(mDut.initializeSupplicantWifiRttController());

        when(mMockSupplicantRttController.getName()).thenReturn(null);
        mDut.mSupplicantWifiRttController = mMockSupplicantRttController;
        assertFalse(mDut.initializeSupplicantWifiRttController());

        when(mMockSupplicantRttController.getName()).thenReturn(TEST_PD_INTERFACE_NAME);
        when(mMockSupplicantRttController.getProximityRangingCapabilities()).thenReturn(null);
        mDut.mSupplicantWifiRttController = mMockSupplicantRttController;
        assertFalse(mDut.initializeSupplicantWifiRttController());

        // Test Aware Ranging only when proximity capabilities are null
        when(mMockSupplicantRttController.isAwareRangingSupported()).thenReturn(true);
        assertTrue(mDut.initializeSupplicantWifiRttController());

        // Test when mProximityRangingDeviceName is null and proximity capabilities are present
        mDut.mProximityRangingDeviceName = null;
        when(mMockSupplicantRttController.getProximityRangingCapabilities()).thenReturn(
                mProximityRangingCapabilities);
        clearInvocations(mMockSupplicantRttController);
        when(mMockSupplicantRttController.getName()).thenReturn(TEST_PD_INTERFACE_NAME);
        when(mMockSupplicantRttController.getProximityRangingCapabilities()).thenReturn(
                mProximityRangingCapabilities);
        assertTrue(mDut.initializeSupplicantWifiRttController());
        verify(mMockSupplicantRttController, never()).setProximityRangingDeviceName(null);
    }

    @Test
    public void testWifiStateChanged() throws Exception {
        setupRttServiceForProximityRanging();

        assertNotNull(mDut.mSupplicantWifiRttController);
        verify(mWifiNative).createSupplicantWifiRttController(eq(TEST_PD_INTERFACE_NAME));
        verify(mMockSupplicantRttController).registerRttEventCallback(
                mDut.mSupplicantRttEventCallback);
        // We already have a test for initializeSupplicantWifiRttController, so no explicit verify
        // call for mDut.initializeSupplicantWifiRttController() here.

        // Reset mocks for next scenario
        mDut.setWifiState(WifiManager.WIFI_STATE_DISABLED);
        reset(mWifiNative);
        reset(mMockSupplicantRttController);
        mDut.mSupplicantWifiRttController = null; // Clear state for the next test case

        // Scenario 3: Wi-Fi ENABLED - mWifiNative.isSupplicantAidlServiceVersionAtLeast(5) is
        // false
        when(mWifiNative.isSupplicantAidlServiceVersionAtLeast(5))
                .thenReturn(false);

        mDut.setWifiState(WifiManager.WIFI_STATE_ENABLED);
        assertNull(mDut.mSupplicantWifiRttController);
        verify(mWifiNative, never()).createSupplicantWifiRttController(anyString());

        // Reset mocks
        mDut.setWifiState(WifiManager.WIFI_STATE_DISABLED);
        reset(mWifiNative, mMockSupplicantRttController);
        mDut.mSupplicantWifiRttController = null;

        // Scenario 4: Wi-Fi DISABLED
        mDut.setWifiState(WifiManager.WIFI_STATE_DISABLED);
        assertNull(mDut.mSupplicantWifiRttController);
    }

    @Test
    public void testPrimaryCmmChangedCallback() throws Exception {
        setupRttServiceForProximityRanging();

        mDut.setWifiState(WifiManager.WIFI_STATE_DISABLED);
        reset(mWifiNative, mMockSupplicantRttController);
        mDut.mProximityRangingIfaceName = null;
        mDut.mSupplicantWifiRttController = null; // Clear state for the next test case

        // Scenario 1: Primary CMM changed from null to valid --
        // createSupplicantWifiRttController returns null
        when(mWifiNative.isSupplicantAidlServiceVersionAtLeast(5))
                .thenReturn(true);
        when(mWifiNative.createSupplicantWifiRttController(eq(TEST_PD_INTERFACE_NAME)))
                .thenReturn(null);

        mPrimaryCmmChangedCallbackCaptor.getValue().onChange(null, mMockConcreteClientModeManager);

        assertNull(mDut.mSupplicantWifiRttController);
        verify(mWifiNative).createSupplicantWifiRttController(eq(TEST_PD_INTERFACE_NAME));
        verify(mMockSupplicantRttController, never()).registerRttEventCallback(any());

        // Reset mocks
        mDut.setWifiState(WifiManager.WIFI_STATE_DISABLED);
        reset(mWifiNative, mMockSupplicantRttController);
        mDut.mSupplicantWifiRttController = null;
        mDut.mProximityRangingIfaceName = null;

        // Scenario 2: Primary CMM changed from null to valid --
        // initializeSupplicantWifiRttController returns false
        when(mWifiNative.isSupplicantAidlServiceVersionAtLeast(5))
                .thenReturn(true);
        when(mWifiNative.createSupplicantWifiRttController(eq(TEST_PD_INTERFACE_NAME)))
                .thenReturn(mMockSupplicantRttController);
        when(mMockSupplicantRttController.getName()).thenReturn(TEST_PD_INTERFACE_NAME);
        when(mMockSupplicantRttController.getProximityRangingCapabilities()).thenReturn(null);

        mPrimaryCmmChangedCallbackCaptor.getValue().onChange(null, mMockConcreteClientModeManager);

        assertNull(mDut.mSupplicantWifiRttController);
        verify(mWifiNative).createSupplicantWifiRttController(eq(TEST_PD_INTERFACE_NAME));
        verify(mMockSupplicantRttController).registerRttEventCallback(
                mDut.mSupplicantRttEventCallback);
    }

    /**
     * Helper to setup RttServiceImpl for Proximity Ranging tests.
     */

    @Test
    public void testRegisterProximityDetectionMacAddressCallback_immediateCallback() throws
            Exception {
        setupRttServiceForProximityRanging();
        IProximityDetectionMacAddressCallback callback =
                mock(IProximityDetectionMacAddressCallback.class);
        IBinder binder = mock(IBinder.class);
        when(callback.asBinder()).thenReturn(binder);
        MacAddress macAddress = mDut.getProximityDetectionRandomizedMacAddress();

        mDut.registerProximityDetectionMacAddressCallback(callback);
        mMockLooper.dispatchAll();

        verify(callback).onResult(eq(macAddress));
    }

    @Test
    public void testRegisterProximityDetectionMacAddressCallback_SecurityException()
            throws Exception {
        setupRttServiceForProximityRanging();
        IProximityDetectionMacAddressCallback callback =
                mock(IProximityDetectionMacAddressCallback.class);
        IBinder binder = mock(IBinder.class);
        when(callback.asBinder()).thenReturn(binder);
        doThrow(new SecurityException("Binder invocation to an incorrect interface"))
                .when(callback).onResult(any());

        mDut.registerProximityDetectionMacAddressCallback(callback);
        mMockLooper.dispatchAll();
    }

    @Test
    public void testUpdateProximityRangingMacAddressAndNotify_SecurityException()
            throws Exception {
        setupRttServiceForProximityRanging();
        IProximityDetectionMacAddressCallback callback =
                mock(IProximityDetectionMacAddressCallback.class);
        IBinder binder = mock(IBinder.class);
        when(callback.asBinder()).thenReturn(binder);
        mDut.registerProximityDetectionMacAddressCallback(callback);
        mMockLooper.dispatchAll();

        doThrow(new SecurityException("Binder invocation to an incorrect interface"))
                .when(callback).onResult(any());

        mPrimaryCmmChangedCallbackCaptor.getValue().onChange(null, mMockConcreteClientModeManager);
        mMockLooper.dispatchAll();
    }


    @Test
    public void testContinuousRangingSuccess() throws Exception {
        setupRttServiceForProximityRanging();
        IContinuousRangingResultCallback callback = mock(IContinuousRangingResultCallback.class);
        IBinder binder = mock(IBinder.class);
        when(callback.asBinder()).thenReturn(binder);
        ArgumentCaptor<RangingRequest> requestCaptor =
                ArgumentCaptor.forClass(RangingRequest.class);
        when(mMockSupplicantRttController.rangeRequest(anyInt(), any(RangingRequest.class)))
                .thenReturn(true);

        RangingRequest request = RttTestUtils.getDummyContinuousRangingRequest();
        mDut.startContinuousRanging(binder, mPackageName, mFeatureId, mDefaultWs, request,
                callback);
        mMockLooper.dispatchAll();

        verify(mMockSupplicantRttController).rangeRequest(mIntCaptor.capture(),
                requestCaptor.capture());
        assertEquals(request, requestCaptor.getValue());

        // Stop the ranging
        mDut.stopContinuousRanging(mDefaultWs);
        mMockLooper.dispatchAll();

        verify(mMockSupplicantRttController).rangeCancel(eq(mIntCaptor.getValue()), any());

        // Simulate termination callback from HAL
        mDut.mSupplicantRttEventCallback.onContinuousRangingTerminated(mIntCaptor.getValue(),
                ContinuousRangingResultCallback.TERMINATE_REASON_USER_REQUEST);
        mMockLooper.dispatchAll();

        verify(callback).onRangingStopped(
                ContinuousRangingResultCallback.TERMINATE_REASON_USER_REQUEST);
    }

    @Test
    public void testConcurrentRangingFailureAndStartNewRangingRequestSuccessfully()
        throws Exception {
        setupRttServiceForProximityRanging();
        IContinuousRangingResultCallback callback = mock(IContinuousRangingResultCallback.class);
        IBinder binder = mock(IBinder.class);
        when(callback.asBinder()).thenReturn(binder);
        when(mMockSupplicantRttController.rangeRequest(anyInt(), any(RangingRequest.class)))
                .thenReturn(true);

        // Start the first continuous ranging session
        RangingRequest request = RttTestUtils.getDummyContinuousRangingRequest();
        mDut.startContinuousRanging(binder, mPackageName, mFeatureId, mDefaultWs, request,
                callback);
        mMockLooper.dispatchAll();
        verify(mMockSupplicantRttController).rangeRequest(mIntCaptor.capture(), any());
        int continuousCmdId = mIntCaptor.getValue();

        // Try to start another continuous ranging session
        IContinuousRangingResultCallback anotherCallback = mock(
                IContinuousRangingResultCallback.class);
        IBinder anotherBinder = mock(IBinder.class);
        when(anotherCallback.asBinder()).thenReturn(anotherBinder);
        mDut.startContinuousRanging(anotherBinder, mPackageName, mFeatureId, mDefaultWs, request,
                anotherCallback);
        mMockLooper.dispatchAll();
        verify(anotherCallback).onRangingFailure(
                ContinuousRangingResultCallback.FAILURE_REASON_RTT_BUSY);

        // Try to start a one-shot ranging session
        IRttCallback oneShotCallback = mock(IRttCallback.class);
        mDut.startRanging(mock(IBinder.class), mPackageName, mFeatureId, null, request,
                oneShotCallback, mExtras);
        mMockLooper.dispatchAll();
        verify(oneShotCallback).onRangingFailure(RangingResultCallback.STATUS_CODE_FAIL);

        // Deliver results for continuous ranging to ensure it's still working
        List<RangingResult> results = RttTestUtils.getDummyRangingResults(request).first;
        mDut.mSupplicantRttEventCallback.onRangingResults(continuousCmdId, results);
        mMockLooper.dispatchAll();
        verify(callback).onRangingResults(any());

        // Stop the first continuous ranging session
        mDut.stopContinuousRanging(mDefaultWs);
        mMockLooper.dispatchAll();
        verify(mMockSupplicantRttController).rangeCancel(eq(continuousCmdId), any());
        mDut.mSupplicantRttEventCallback.onContinuousRangingTerminated(continuousCmdId,
                ContinuousRangingResultCallback.TERMINATE_REASON_USER_REQUEST);
        mMockLooper.dispatchAll();

        // Trigger single shot ranging request and verify it succeeds after the continuous
        // ranging session is stopped
        IRttCallback restartOneShotCallback = mock(IRttCallback.class);
        mDut.startRanging(mock(IBinder.class), mPackageName, mFeatureId, null, request,
                restartOneShotCallback, mExtras);
        mMockLooper.dispatchAll();
        verify(mockRttControllerHal).rangeRequest(anyInt(), any(RangingRequest.class));
        // Check the onRangingFailure is not called for the one-shot request since it should succeed
        verify(restartOneShotCallback, never()).onRangingFailure(anyInt());

    }



    @Test
    public void testContinuousRangingCleanupOnWifiDisabled() throws Exception {
        setupRttServiceForProximityRanging();
        IContinuousRangingResultCallback callback = mock(IContinuousRangingResultCallback.class);
        IBinder binder = mock(IBinder.class);
        when(callback.asBinder()).thenReturn(binder);
        when(mMockSupplicantRttController.rangeRequest(anyInt(), any(RangingRequest.class)))
                .thenReturn(true);

        RangingRequest request = RttTestUtils.getDummyContinuousRangingRequest();
        mDut.startContinuousRanging(binder, mPackageName, mFeatureId, mDefaultWs, request,
                callback);
        mMockLooper.dispatchAll();

        // Simulate Wi-Fi disabled
        mDut.setWifiState(WifiManager.WIFI_STATE_DISABLED);

        verify(mMockSupplicantRttController).rangeCancel(anyInt(), any());
        verify(callback).onRangingStopped(
                ContinuousRangingResultCallback.TERMINATE_REASON_UNKNOWN);
    }

    @Test
    public void testContinuousRangingCleanupOnBinderDeath() throws Exception {
        setupRttServiceForProximityRanging();
        IContinuousRangingResultCallback callback = mock(IContinuousRangingResultCallback.class);
        IBinder binder = mock(IBinder.class);
        when(callback.asBinder()).thenReturn(binder);
        ArgumentCaptor<IBinder.DeathRecipient> drCaptor =
                ArgumentCaptor.forClass(IBinder.DeathRecipient.class);
        doNothing().when(binder).linkToDeath(drCaptor.capture(), anyInt());
        when(mMockSupplicantRttController.rangeRequest(anyInt(), any(RangingRequest.class)))
                .thenReturn(true);

        RangingRequest request = RttTestUtils.getDummyContinuousRangingRequest();
        mDut.startContinuousRanging(binder, mPackageName, mFeatureId, mDefaultWs, request,
                callback);
        mMockLooper.dispatchAll();

        // Simulate binder death
        drCaptor.getValue().binderDied();
        mMockLooper.dispatchAll();

        verify(mMockSupplicantRttController).rangeCancel(anyInt(), any());
        verify(callback).onRangingStopped(
                ContinuousRangingResultCallback.TERMINATE_REASON_UNKNOWN);
    }

    @Test
    public void testContinuousRangingCleanupOnHalTermination() throws Exception {
        setupRttServiceForProximityRanging();
        IContinuousRangingResultCallback callback = mock(IContinuousRangingResultCallback.class);
        IBinder binder = mock(IBinder.class);
        when(callback.asBinder()).thenReturn(binder);
        ArgumentCaptor<Integer> cmdIdCaptor = ArgumentCaptor.forClass(Integer.class);
        when(mMockSupplicantRttController.rangeRequest(cmdIdCaptor.capture(),
                any(RangingRequest.class)))
                .thenReturn(true);

        RangingRequest request = RttTestUtils.getDummyContinuousRangingRequest();
        mDut.startContinuousRanging(binder, mPackageName, mFeatureId, mDefaultWs, request,
                callback);
        mMockLooper.dispatchAll();

        // Simulate HAL-initiated termination
        final int terminationReason = ContinuousRangingResultCallback
                .TERMINATE_REASON_RECEIVED_RTT_TERMINATE;
        mDut.mSupplicantRttEventCallback.onContinuousRangingTerminated(cmdIdCaptor.getValue(),
                terminationReason);
        mMockLooper.dispatchAll();

        verify(callback).onRangingStopped(eq(terminationReason));
    }

    @Test
    public void testConvertProximityRangingCapabilitiesToBundle_nullCapabilities() {
        assumeTrue(Environment.isSdkNewerThanB());
        Bundle characteristics = mDut.convertProximityRangingCapabilitiesToBundle(null);
        assertNotNull(characteristics);
        assertTrue(characteristics.isEmpty());
    }

    @Test
    public void testConvertProximityRangingCapabilitiesToBundle_fullCapabilities() {
        assumeTrue(Environment.isSdkNewerThanB());
        SupplicantWifiRttController.ProximityRangingCapabilities capabilities =
                getMockPdCapabilities();

        Bundle characteristics = mDut.convertProximityRangingCapabilitiesToBundle(capabilities);
        assertNotNull(characteristics);
        assertFalse(characteristics.isEmpty());

        assertEquals(capabilities.maxNumContinuousRangingSeekerSessions,
                characteristics.getInt(ProximityDetectionCharacteristics
                        .KEY_INT_MAX_NUM_CONTINUOUS_RANGING_SEEKER_SESSIONS));
        assertEquals(capabilities.maxNumContinuousRangingAdvertiserSessions,
                characteristics.getInt(ProximityDetectionCharacteristics
                        .KEY_INT_MAX_NUM_CONTINUOUS_RANGING_ADVERTISER_SESSIONS));
        assertEquals(capabilities.isConcurrentIStaRStaOperationSupported,
                characteristics.getBoolean(ProximityDetectionCharacteristics
                        .KEY_BOOLEAN_CONCURRENT_ISTA_RSTA_OPERATION_SUPPORTED));
        assertEquals(capabilities.minAllowedRangingInterval80211mc,
                characteristics.getInt(ProximityDetectionCharacteristics
                        .KEY_INT_MIN_ALLOWED_RANGING_INTERVAL_80211MC_MS));
        assertEquals(capabilities.minAllowedRangingIntervalNtbMs,
                characteristics.getInt(ProximityDetectionCharacteristics
                        .KEY_INT_MIN_ALLOWED_RANGING_INTERVAL_NTB_MS));
        assertEquals(capabilities.deviceName,
                characteristics.getString(ProximityDetectionCharacteristics
                        .KEY_STRING_PROXIMITY_DETECTION_DEVICE_NAME));
        assertEquals(capabilities.is80211mcBasedRangingSupported,
                characteristics.getBoolean(ProximityDetectionCharacteristics
                        .KEY_BOOLEAN_80211MC_BASED_RANGING_SUPPORTED));
        assertEquals(capabilities.isNtbSecureLtfRangingSupported,
                characteristics.getBoolean(ProximityDetectionCharacteristics
                        .KEY_BOOLEAN_NTB_SECURE_HE_LTF_RANGING_SUPPORTED));
        assertEquals(capabilities.isNtbNonSecureLtfRangingSupported,
                characteristics.getBoolean(ProximityDetectionCharacteristics
                        .KEY_BOOLEAN_NTB_NON_SECURE_HE_LTF_RANGING_SUPPORTED));
        assertEquals(capabilities.is80211mcBasedIstaRoleSupported,
                characteristics.getBoolean(ProximityDetectionCharacteristics
                        .KEY_BOOLEAN_80211MC_BASED_ISTA_ROLE));
        assertEquals(capabilities.is80211mcBasedRstaRoleSupported,
                characteristics.getBoolean(ProximityDetectionCharacteristics
                        .KEY_BOOLEAN_80211MC_BASED_RSTA_ROLE));
        assertEquals(capabilities.isNtbIstaRoleSupported,
                characteristics.getBoolean(ProximityDetectionCharacteristics
                        .KEY_BOOLEAN_NTB_ISTA_ROLE));
        assertEquals(capabilities.isNtbRstaRoleSupported,
                characteristics.getBoolean(ProximityDetectionCharacteristics
                        .KEY_BOOLEAN_NTB_RSTA_ROLE));
        assertEquals(capabilities.maxSupportedPacketBandwidth80211mcBased,
                characteristics.getInt(ProximityDetectionCharacteristics
                        .KEY_INT_MAX_SUPPORTED_PACKET_WIDTH_80211MC_BASED));
        assertEquals(capabilities.maxSupportedPreamble80211mcBased,
                characteristics.getInt(ProximityDetectionCharacteristics
                        .KEY_INT_MAX_SUPPORTED_PREAMBLE_80211MC_BASED));
        assertEquals(capabilities.maxSupportedPacketBandwidthNtb,
                characteristics.getInt(ProximityDetectionCharacteristics
                        .KEY_INT_MAX_SUPPORTED_PACKET_WIDTH_NTB));
        assertEquals(capabilities.maxSupportedPreambleNtb,
                characteristics.getInt(ProximityDetectionCharacteristics
                        .KEY_INT_MAX_SUPPORTED_PREAMBLE_NTB));
        assertEquals(capabilities.isUnauthenticatedPasnModeSupported,
                characteristics.getBoolean(ProximityDetectionCharacteristics
                        .KEY_BOOLEAN_UNAUTHENTICATED_PASN));
        assertEquals(capabilities.isAuthenticatedPasnModeSupported,
                characteristics.getBoolean(ProximityDetectionCharacteristics
                        .KEY_BOOLEAN_AUTHENTICATED_PASN));
    }

    @Test
    public void testPrimaryCmmChangedCallback_nullCmm() throws Exception {
        assumeTrue(Environment.isSdkNewerThanB());
        mPrimaryCmmChangedCallbackCaptor.getValue().onChange(null, null);
        // Nothing should happen, mSupplicantWifiRttController should not be touched
        verify(mWifiNative, never()).createSupplicantWifiRttController(anyString());
    }

    @Test
    public void testPrimaryCmmChangedCallback_sameIface() throws Exception {
        assumeTrue(Environment.isSdkNewerThanB());
        setupRttServiceForProximityRanging(); // this sets iface to TEST_PD_INTERFACE_NAME

        ConcreteClientModeManager sameCmm = mock(ConcreteClientModeManager.class);
        when(sameCmm.getInterfaceName()).thenReturn(TEST_PD_INTERFACE_NAME);

        mPrimaryCmmChangedCallbackCaptor.getValue().onChange(null, sameCmm);
        // Only the initial creation from setup
        verify(mWifiNative, times(1)).createSupplicantWifiRttController(eq(TEST_PD_INTERFACE_NAME));
    }

    @Test
    public void testPrimaryCmmChangedCallback_newIfaceSuccess() throws Exception {
        assumeTrue(Environment.isSdkNewerThanB());
        setupRttServiceForProximityRanging();

        String newIface = "wlan1";
        ConcreteClientModeManager newCmm = mock(ConcreteClientModeManager.class);
        when(newCmm.getInterfaceName()).thenReturn(newIface);
        SupplicantWifiRttController mockNewSupplicantRttController =
                mock(SupplicantWifiRttController.class);
        when(mWifiNative.createSupplicantWifiRttController(newIface))
                .thenReturn(mockNewSupplicantRttController);
        when(mockNewSupplicantRttController.getName()).thenReturn(newIface);
        when(mockNewSupplicantRttController.getProximityRangingCapabilities())
                .thenReturn(mProximityRangingCapabilities);
        doAnswer(new MockAnswerUtil.AnswerWithArguments() {
            @SuppressWarnings({"UnusedMethod", "EffectivelyPrivate"})
            public void answer(byte[] mac) throws Exception {
                mMockHalMacAddress = mac;
            }
        }).when(mockNewSupplicantRttController).setProximityRangingMacAddress(any());
        doAnswer(new MockAnswerUtil.AnswerWithArguments() {
            @SuppressWarnings({"UnusedMethod", "EffectivelyPrivate"})
            public byte[] answer() throws Exception {
                return mMockHalMacAddress;
            }
        }).when(mockNewSupplicantRttController).getProximityRangingMacAddress();

        mPrimaryCmmChangedCallbackCaptor.getValue().onChange(null, newCmm);

        verify(mWifiNative).createSupplicantWifiRttController(newIface);
        verify(mockNewSupplicantRttController)
                .registerRttEventCallback(mDut.mSupplicantRttEventCallback);
        assertEquals(mockNewSupplicantRttController, mDut.mSupplicantWifiRttController);
    }

    @Test
    public void testPrimaryCmmChangedCallback_newIfaceFailureCreate() throws Exception {
        assumeTrue(Environment.isSdkNewerThanB());
        setupRttServiceForProximityRanging();

        String newIface = "wlan1";
        ConcreteClientModeManager newCmm = mock(ConcreteClientModeManager.class);
        when(newCmm.getInterfaceName()).thenReturn(newIface);
        when(mWifiNative.createSupplicantWifiRttController(newIface)).thenReturn(null);

        mPrimaryCmmChangedCallbackCaptor.getValue().onChange(null, newCmm);

        verify(mWifiNative).createSupplicantWifiRttController(newIface);
        assertNull(mDut.mSupplicantWifiRttController);
    }

    @Test
    public void testPrimaryCmmChangedCallback_newIfaceFailureInit() throws Exception {
        assumeTrue(Environment.isSdkNewerThanB());
        setupRttServiceForProximityRanging();

        String newIface = "wlan1";
        ConcreteClientModeManager newCmm = mock(ConcreteClientModeManager.class);
        when(newCmm.getInterfaceName()).thenReturn(newIface);
        SupplicantWifiRttController mockNewSupplicantRttController =
                mock(SupplicantWifiRttController.class);
        when(mWifiNative.createSupplicantWifiRttController(newIface))
                .thenReturn(mockNewSupplicantRttController);
        when(mockNewSupplicantRttController.getName()).thenReturn(newIface);
        when(mockNewSupplicantRttController.getProximityRangingCapabilities())
                .thenReturn(null); // Causes initialization to fail

        mPrimaryCmmChangedCallbackCaptor.getValue().onChange(null, newCmm);

        verify(mWifiNative).createSupplicantWifiRttController(newIface);
        assertNull(mDut.mSupplicantWifiRttController);
    }

    @Test
    public void testProximityRangingMacAddress_withOutRandomizationSupport_OnL2ConnectionEvents()
            throws Exception {
        // Setup
        setupRttServiceForProximityRanging();

        // Trigger L2 connected event
        mDut.new ClientModeImplListenerInternal().onL2Connected(mMockConcreteClientModeManager);

        // Connected MAC randomization is disabled by default from getMockPdCapabilities()
        // Expect to use STA MAC address for ranging
        verify(mMockSupplicantRttController).setProximityRangingMacAddress(
                eq(TEST_STA_MAC_ADDRESS.toByteArray()));
        assertEquals(TEST_STA_MAC_ADDRESS, mDut.mConnectedIfaceMacAddress);
        assertEquals(TEST_STA_MAC_ADDRESS, mDut.mProximityRangingRandomizedMacAddress);

        // Trigger connection end
        mDut.new ClientModeImplListenerInternal().onConnectionEnd(mMockConcreteClientModeManager);

        assertNull(mDut.mConnectedIfaceMacAddress);
    }

    @Test
    public void testProximityRangingMacAddress_withRandomizationSupport()
            throws Exception {
        setupRttServiceForProximityRanging();
        mProximityRangingCapabilities.isConnectedMacRandomizationSupported = true;

        // Trigger L2 connected event
        mDut.new ClientModeImplListenerInternal().onL2Connected(mMockConcreteClientModeManager);

        // Expect not to use STA MAC address for ranging
        verify(mMockSupplicantRttController, times(1)).setProximityRangingMacAddress(any());
        assertNull(mDut.mConnectedIfaceMacAddress);
        assertNotEquals(TEST_STA_MAC_ADDRESS, mDut.mProximityRangingRandomizedMacAddress);

        // Trigger connection end
        mDut.new ClientModeImplListenerInternal().onConnectionEnd(mMockConcreteClientModeManager);

        assertNull(mDut.mConnectedIfaceMacAddress);
    }

    @Test
    public void testProximityRangingMacAddress_onL2ConnectionEvents_NonMatchingIface()
            throws Exception {
        setupRttServiceForProximityRanging();
        ConcreteClientModeManager nonMatchingCmm = mock(ConcreteClientModeManager.class);
        when(nonMatchingCmm.getInterfaceName()).thenReturn("otherIface");

        // Trigger L2 connected event for other interface
        mDut.new ClientModeImplListenerInternal().onL2Connected(nonMatchingCmm);

        // Verify nothing changed
        assertNull(mDut.mConnectedIfaceMacAddress);
        verify(nonMatchingCmm, never()).getConnectionInfo();

        // Trigger connection end for other interface
        mDut.mConnectedIfaceMacAddress = TEST_STA_MAC_ADDRESS;
        mDut.new ClientModeImplListenerInternal().onConnectionEnd(nonMatchingCmm);

        // Verify it wasn't cleared
        assertEquals(TEST_STA_MAC_ADDRESS, mDut.mConnectedIfaceMacAddress);
    }

    @Test
    public void testProximityRangingMacAddress_onL2Connected_OngoingRanging()
            throws Exception {
        setupRttServiceForProximityRanging();
        IContinuousRangingResultCallback callback = mock(IContinuousRangingResultCallback.class);
        IBinder binder = mock(IBinder.class);
        when(callback.asBinder()).thenReturn(binder);
        when(mMockSupplicantRttController.rangeRequest(anyInt(), any(RangingRequest.class)))
                .thenReturn(true);

        // Start ranging
        RangingRequest request = RttTestUtils.getDummyContinuousRangingRequest();
        mDut.startContinuousRanging(binder, mPackageName, mFeatureId, mDefaultWs, request,
                callback);
        mMockLooper.dispatchAll();

        // Capture MAC address updates before connection
        verify(mMockSupplicantRttController, times(1)).setProximityRangingMacAddress(any());

        // Trigger L2 connected event
        mDut.new ClientModeImplListenerInternal().onL2Connected(mMockConcreteClientModeManager);

        // Verify mConnectedIfaceMacAddress is updated but setProximityRangingMacAddress NOT called
        assertEquals(TEST_STA_MAC_ADDRESS, mDut.mConnectedIfaceMacAddress);
        verify(mMockSupplicantRttController, times(1)).setProximityRangingMacAddress(any());
    }

    @Test
    public void testProximityRangingMacAddress_onL2Connected_InvalidMac()
            throws Exception {
        setupRttServiceForProximityRanging();

        // Scenario 1: Default MAC address
        when(mMockWifiInfo.getMacAddress()).thenReturn(WifiInfo.DEFAULT_MAC_ADDRESS);
        mDut.new ClientModeImplListenerInternal().onL2Connected(mMockConcreteClientModeManager);
        assertNull(mDut.mConnectedIfaceMacAddress);

        // Scenario 2: Empty MAC address
        when(mMockWifiInfo.getMacAddress()).thenReturn("");
        mDut.new ClientModeImplListenerInternal().onL2Connected(mMockConcreteClientModeManager);
        assertNull(mDut.mConnectedIfaceMacAddress);

        // Scenario 3: Null MAC address
        when(mMockWifiInfo.getMacAddress()).thenReturn(null);
        mDut.new ClientModeImplListenerInternal().onL2Connected(mMockConcreteClientModeManager);
        assertNull(mDut.mConnectedIfaceMacAddress);
    }

    @Test
    public void testIdentifierRandomizationOnSessionEnd() throws Exception {
        setupRttServiceForProximityRanging();
        IContinuousRangingResultCallback callback = mock(IContinuousRangingResultCallback.class);
        IBinder binder = mock(IBinder.class);
        when(callback.asBinder()).thenReturn(binder);
        when(mMockSupplicantRttController.rangeRequest(anyInt(), any(RangingRequest.class)))
                .thenReturn(true);

        final String initialDeviceName = mDut.mProximityRangingDeviceName;
        final MacAddress initialMacAddress = mDut.mProximityRangingRandomizedMacAddress;
        assertFalse(TextUtils.isEmpty(initialDeviceName));
        assertNotNull(initialMacAddress);

        // Trigger
        RangingRequest request = RttTestUtils.getDummyContinuousRangingRequest();
        mDut.startContinuousRanging(binder, mPackageName, mFeatureId, mDefaultWs, request,
                callback);
        mMockLooper.dispatchAll();

        // Stop the ranging
        mDut.stopContinuousRanging(mDefaultWs);
        mMockLooper.dispatchAll();

        // Verify
        assertFalse(TextUtils.isEmpty(mDut.mProximityRangingDeviceName));
        assertNotEquals(initialDeviceName, mDut.mProximityRangingDeviceName);
        assertNotEquals(initialMacAddress, mDut.mProximityRangingRandomizedMacAddress);
        verify(mMockSupplicantRttController).setProximityRangingDeviceName(
                eq(mDut.mProximityRangingDeviceName));
        verify(mMockSupplicantRttController).setProximityRangingMacAddress(
                eq(mDut.mProximityRangingRandomizedMacAddress.toByteArray()));
    }

    /**
     * Verify that if a single-shot RTT is active, a new continuous ranging request is deferred.
     */
    @Test
    public void testContinuousRangingDeferredWhenSingleShotActive() throws Exception {
        setupRttServiceForProximityRanging();

        // Start a single-shot request
        RangingRequest ssRequest = RttTestUtils.getDummyRangingRequest((byte) 0x1);
        mDut.startRanging(mockIbinder, mPackageName, mFeatureId, null, ssRequest,
                mockCallback, mExtras);
        mMockLooper.dispatchAll();

        // Verify single-shot started
        verify(mockRttControllerHal).rangeRequest(mIntCaptor.capture(), eq(ssRequest));
        int ssCmdId = mIntCaptor.getValue();

        // Start continuous ranging request
        RangingRequest continuousRequest = RttTestUtils.getDummyContinuousRangingRequest();
        IContinuousRangingResultCallback continuousCallback =
                mock(IContinuousRangingResultCallback.class);
        IBinder continuousBinder = mock(IBinder.class);
        when(continuousCallback.asBinder()).thenReturn(continuousBinder);
        when(mMockSupplicantRttController.rangeRequest(anyInt(), any(RangingRequest.class)))
                .thenReturn(true);

        mDut.startContinuousRanging(continuousBinder, mPackageName, mFeatureId, null,
                continuousRequest, continuousCallback);
        mMockLooper.dispatchAll();

        // Verify continuous ranging NOT started (rangeRequest NOT called on supplicant controller)
        verify(mMockSupplicantRttController, never())
                .rangeRequest(anyInt(), any(RangingRequest.class));

        // Clean up: Finish single-shot to start continuous, then stop continuous
        List<RangingResult> ssResults = RttTestUtils.getDummyRangingResults(ssRequest).second;
        mRangingResultsCbCaptor.getValue().onRangingResults(ssCmdId, ssResults);
        mMockLooper.dispatchAll();
        mDut.stopContinuousRanging(null);
        mMockLooper.dispatchAll();
    }

    /**
     * Verify that when the active single-shot RTT finishes, the deferred continuous ranging
     * request is started automatically.
     */
    @Test
    public void testContinuousRangingStartsAfterActiveSingleShotFinishes() throws Exception {
        setupRttServiceForProximityRanging();

        // Start a single-shot request
        RangingRequest ssRequest = RttTestUtils.getDummyRangingRequest((byte) 0x1);
        mDut.startRanging(mockIbinder, mPackageName, mFeatureId, null, ssRequest,
                mockCallback, mExtras);
        mMockLooper.dispatchAll();

        // Get cmdId for single-shot
        verify(mockRttControllerHal).rangeRequest(mIntCaptor.capture(), eq(ssRequest));
        int ssCmdId = mIntCaptor.getValue();

        // Start continuous ranging request (will be deferred)
        RangingRequest continuousRequest = RttTestUtils.getDummyContinuousRangingRequest();
        IContinuousRangingResultCallback continuousCallback =
                mock(IContinuousRangingResultCallback.class);
        IBinder continuousBinder = mock(IBinder.class);
        when(continuousCallback.asBinder()).thenReturn(continuousBinder);
        when(mMockSupplicantRttController.rangeRequest(anyInt(), any(RangingRequest.class)))
                .thenReturn(true);

        mDut.startContinuousRanging(continuousBinder, mPackageName, mFeatureId, null,
                continuousRequest, continuousCallback);
        mMockLooper.dispatchAll();

        // Verify continuous ranging NOT started yet
        verify(mMockSupplicantRttController, never())
                .rangeRequest(anyInt(), any(RangingRequest.class));

        // Deliver results for single-shot RTT to finish it
        List<RangingResult> ssResults = RttTestUtils.getDummyRangingResults(ssRequest).second;
        mRangingResultsCbCaptor.getValue().onRangingResults(ssCmdId, ssResults);
        mMockLooper.dispatchAll();

        // Verify single-shot callback called
        verify(mockCallback).onRangingResults(ssResults);

        // Verify continuous ranging is now started
        verify(mMockSupplicantRttController).rangeRequest(anyInt(), eq(continuousRequest));
    }

    /**
     * Verify that a new single-shot request is rejected if a continuous ranging session is active.
     */
    @Test
    public void testSingleShotRejectedWhenContinuousRangingActive() throws Exception {
        setupRttServiceForProximityRanging();

        // Start continuous ranging request
        RangingRequest continuousRequest = RttTestUtils.getDummyContinuousRangingRequest();
        IContinuousRangingResultCallback continuousCallback =
                mock(IContinuousRangingResultCallback.class);
        IBinder continuousBinder = mock(IBinder.class);
        when(continuousCallback.asBinder()).thenReturn(continuousBinder);
        when(mMockSupplicantRttController.rangeRequest(anyInt(), any(RangingRequest.class)))
                .thenReturn(true);

        mDut.startContinuousRanging(continuousBinder, mPackageName, mFeatureId, null,
                continuousRequest, continuousCallback);
        mMockLooper.dispatchAll();

        // Verify continuous ranging started
        verify(mMockSupplicantRttController).rangeRequest(anyInt(), eq(continuousRequest));

        // Start a single-shot request
        RangingRequest ssRequest = RttTestUtils.getDummyRangingRequest((byte) 0x1);
        IRttCallback ssCallback = mock(IRttCallback.class);
        IBinder ssBinder = mock(IBinder.class);
        when(ssCallback.asBinder()).thenReturn(ssBinder);

        mDut.startRanging(ssBinder, mPackageName, mFeatureId, null, ssRequest,
                ssCallback, mExtras);
        mMockLooper.dispatchAll();

        // Verify single-shot rejected (onRangingFailure called, rangeRequest NOT called)
        verify(ssCallback).onRangingFailure(RangingResultCallback.STATUS_CODE_FAIL);
        verify(mockRttControllerHal, never()).rangeRequest(anyInt(), any(RangingRequest.class));
    }

    /**
     * Verify that a new single-shot request is rejected if a continuous ranging request is
     * pending.
     */
    @Test
    public void testSingleShotRejectedWhenContinuousRangingPending() throws Exception {
        setupRttServiceForProximityRanging();

        // Start a single-shot request to block the queue
        RangingRequest ssRequest1 = RttTestUtils.getDummyRangingRequest((byte) 0x1);
        mDut.startRanging(mockIbinder, mPackageName, mFeatureId, null, ssRequest1,
                mockCallback, mExtras);
        mMockLooper.dispatchAll();
        verify(mockRttControllerHal).rangeRequest(mIntCaptor.capture(), eq(ssRequest1));
        int ssCmdId1 = mIntCaptor.getValue();

        // Start continuous ranging request (will be deferred/pending)
        RangingRequest continuousRequest = RttTestUtils.getDummyContinuousRangingRequest();
        IContinuousRangingResultCallback continuousCallback =
                mock(IContinuousRangingResultCallback.class);
        IBinder continuousBinder = mock(IBinder.class);
        when(continuousCallback.asBinder()).thenReturn(continuousBinder);
        when(mMockSupplicantRttController.rangeRequest(anyInt(), any(RangingRequest.class)))
                .thenReturn(true);

        mDut.startContinuousRanging(continuousBinder, mPackageName, mFeatureId, null,
                continuousRequest, continuousCallback);
        mMockLooper.dispatchAll();

        // Start a second single-shot request
        RangingRequest ssRequest2 = RttTestUtils.getDummyRangingRequest((byte) 0x2);
        IRttCallback ssCallback2 = mock(IRttCallback.class);
        IBinder ssBinder2 = mock(IBinder.class);
        when(ssCallback2.asBinder()).thenReturn(ssBinder2);

        mDut.startRanging(ssBinder2, mPackageName, mFeatureId, null, ssRequest2,
                ssCallback2, mExtras);
        mMockLooper.dispatchAll();

        // Verify second single-shot rejected immediately
        verify(ssCallback2).onRangingFailure(RangingResultCallback.STATUS_CODE_FAIL);
        verify(mockRttControllerHal, never()).rangeRequest(anyInt(), eq(ssRequest2));

        // Clean up: Finish ssRequest1 to start continuous, then stop continuous
        List<RangingResult> ssResults1 = RttTestUtils.getDummyRangingResults(ssRequest1).second;
        mRangingResultsCbCaptor.getValue().onRangingResults(ssCmdId1, ssResults1);
        mMockLooper.dispatchAll();
        mDut.stopContinuousRanging(null);
        mMockLooper.dispatchAll();
    }

    /**
     * Verify that a new continuous request is rejected if another continuous request is already
     * pending.
     */
    @Test
    public void testContinuousRangingRejectedWhenAnotherContinuousPending() throws Exception {
        setupRttServiceForProximityRanging();

        // Start a single-shot request to block the queue
        RangingRequest ssRequest = RttTestUtils.getDummyRangingRequest((byte) 0x1);
        mDut.startRanging(mockIbinder, mPackageName, mFeatureId, null, ssRequest,
                mockCallback, mExtras);
        mMockLooper.dispatchAll();
        verify(mockRttControllerHal).rangeRequest(mIntCaptor.capture(), eq(ssRequest));
        int ssCmdId = mIntCaptor.getValue();

        // Start first continuous ranging request (will be deferred/pending)
        RangingRequest continuousRequest1 = RttTestUtils.getDummyContinuousRangingRequest();
        IContinuousRangingResultCallback continuousCallback1 =
                mock(IContinuousRangingResultCallback.class);
        IBinder continuousBinder1 = mock(IBinder.class);
        when(continuousCallback1.asBinder()).thenReturn(continuousBinder1);
        when(mMockSupplicantRttController.rangeRequest(anyInt(), any(RangingRequest.class)))
                .thenReturn(true);

        mDut.startContinuousRanging(continuousBinder1, mPackageName, mFeatureId, null,
                continuousRequest1, continuousCallback1);
        mMockLooper.dispatchAll();

        // Start second continuous ranging request
        RangingRequest continuousRequest2 = RttTestUtils.getDummyContinuousRangingRequest();
        IContinuousRangingResultCallback continuousCallback2 =
                mock(IContinuousRangingResultCallback.class);
        IBinder continuousBinder2 = mock(IBinder.class);
        when(continuousCallback2.asBinder()).thenReturn(continuousBinder2);

        mDut.startContinuousRanging(continuousBinder2, mPackageName, mFeatureId, null,
                continuousRequest2, continuousCallback2);
        mMockLooper.dispatchAll();

        // Verify second continuous request rejected with RTT_BUSY
        verify(continuousCallback2).onRangingFailure(
                ContinuousRangingResultCallback.FAILURE_REASON_RTT_BUSY);
        verify(mMockSupplicantRttController, never())
                .rangeRequest(anyInt(), eq(continuousRequest2));

        // Clean up: Finish ssRequest to start continuous1, then stop continuous1
        List<RangingResult> ssResults = RttTestUtils.getDummyRangingResults(ssRequest).second;
        mRangingResultsCbCaptor.getValue().onRangingResults(ssCmdId, ssResults);
        mMockLooper.dispatchAll();
        mDut.stopContinuousRanging(null);
        mMockLooper.dispatchAll();
    }

    /**
     * Verify that pending single-shot RTTs in the queue are resumed and dispatched after the
     * continuous ranging session is stopped.
     */
    @Test
    public void testSingleShotQueueResumedAfterContinuousRangingFinished() throws Exception {
        setupRttServiceForProximityRanging();

        // Start a single-shot request (will be active)
        RangingRequest ssRequest1 = RttTestUtils.getDummyRangingRequest((byte) 0x1);
        mDut.startRanging(mockIbinder, mPackageName, mFeatureId, null, ssRequest1,
                mockCallback, mExtras);
        mMockLooper.dispatchAll();
        verify(mockRttControllerHal).rangeRequest(mIntCaptor.capture(), eq(ssRequest1));
        int ssCmdId1 = mIntCaptor.getValue();

        // Queue a second single-shot request (will be pending in queue)
        RangingRequest ssRequest2 = RttTestUtils.getDummyRangingRequest((byte) 0x2);
        IRttCallback ssCallback2 = mock(IRttCallback.class);
        IBinder ssBinder2 = mock(IBinder.class);
        when(ssCallback2.asBinder()).thenReturn(ssBinder2);
        mDut.startRanging(ssBinder2, mPackageName, mFeatureId, null, ssRequest2,
                ssCallback2, mExtras);
        mMockLooper.dispatchAll();

        // Verify second single-shot NOT started yet (active is still running)
        verify(mockRttControllerHal, never()).rangeRequest(anyInt(), eq(ssRequest2));

        // Start continuous ranging request (will be deferred)
        RangingRequest continuousRequest = RttTestUtils.getDummyContinuousRangingRequest();
        IContinuousRangingResultCallback continuousCallback =
                mock(IContinuousRangingResultCallback.class);
        IBinder continuousBinder = mock(IBinder.class);
        when(continuousCallback.asBinder()).thenReturn(continuousBinder);
        when(mMockSupplicantRttController.rangeRequest(anyInt(), any(RangingRequest.class)))
                .thenReturn(true);

        mDut.startContinuousRanging(continuousBinder, mPackageName, mFeatureId, null,
                continuousRequest, continuousCallback);
        mMockLooper.dispatchAll();

        // Deliver results for first single-shot to finish it
        List<RangingResult> ssResults1 = RttTestUtils.getDummyRangingResults(ssRequest1).second;
        mRangingResultsCbCaptor.getValue().onRangingResults(ssCmdId1, ssResults1);
        mMockLooper.dispatchAll();

        // Verify first single-shot finished, and continuous ranging started
        verify(mockCallback).onRangingResults(ssResults1);
        verify(mMockSupplicantRttController)
                .rangeRequest(mIntCaptor.capture(), eq(continuousRequest));
        int continuousCmdId = mIntCaptor.getValue();

        // Verify second single-shot is STILL pending (suspended by active continuous ranging)
        verify(mockRttControllerHal, never()).rangeRequest(anyInt(), eq(ssRequest2));

        // Stop continuous ranging
        mDut.stopContinuousRanging(null);
        mMockLooper.dispatchAll();

        // Verify continuous ranging stopped
        verify(continuousCallback).onRangingStopped(
                ContinuousRangingResultCallback.TERMINATE_REASON_USER_REQUEST);

        // Verify second single-shot is now started
        verify(mockRttControllerHal).rangeRequest(mIntCaptor.capture(), eq(ssRequest2));
        int ssCmdId2 = mIntCaptor.getValue();

        // Verify command IDs: continuousCmdId is larger by 1 than ssCmdId1,
        // and smaller by 1 than ssCmdId2
        assertEquals(ssCmdId1 + 1, continuousCmdId);
        assertEquals(continuousCmdId + 1, ssCmdId2);
    }

    /**
     * Verify that if the client dies while a continuous request is pending, the pending request
     * is cleaned up.
     */
    @Test
    public void testPendingContinuousRequestCleanedUpOnBinderDeath() throws Exception {
        setupRttServiceForProximityRanging();

        // Start a single-shot request to block the queue
        RangingRequest ssRequest = RttTestUtils.getDummyRangingRequest((byte) 0x1);
        mDut.startRanging(mockIbinder, mPackageName, mFeatureId, null, ssRequest,
                mockCallback, mExtras);
        mMockLooper.dispatchAll();

        // Start continuous ranging request (will be deferred/pending)
        RangingRequest continuousRequest = RttTestUtils.getDummyContinuousRangingRequest();
        IContinuousRangingResultCallback continuousCallback =
                mock(IContinuousRangingResultCallback.class);
        IBinder continuousBinder = mock(IBinder.class);
        doAnswer(mBinderLinkToDeathCounter).when(continuousBinder).linkToDeath(any(), anyInt());
        doAnswer(mBinderUnlinkToDeathCounter).when(continuousBinder).unlinkToDeath(any(), anyInt());
        when(continuousCallback.asBinder()).thenReturn(continuousBinder);

        mDut.startContinuousRanging(continuousBinder, mPackageName, mFeatureId, null,
                continuousRequest, continuousCallback);
        mMockLooper.dispatchAll();

        // Verify death recipient registered for continuous binder
        verify(continuousBinder).linkToDeath(mDeathRecipientCaptor.capture(), anyInt());

        // Trigger binder death
        mDeathRecipientCaptor.getValue().binderDied();
        mMockLooper.dispatchAll();

        // Verify pending request cleaned up
        verify(continuousCallback).onRangingStopped(
                ContinuousRangingResultCallback.TERMINATE_REASON_UNKNOWN);

        // Finish single-shot
        verify(mockRttControllerHal).rangeRequest(mIntCaptor.capture(), eq(ssRequest));
        int ssCmdId = mIntCaptor.getValue();
        List<RangingResult> ssResults = RttTestUtils.getDummyRangingResults(ssRequest).first;
        mRangingResultsCbCaptor.getValue().onRangingResults(ssCmdId, ssResults);
        mMockLooper.dispatchAll();

        // Verify continuous ranging was NOT started after single-shot finished (because it was
        // cleaned up)
        verify(mMockSupplicantRttController, never())
                .rangeRequest(anyInt(), any(RangingRequest.class));
    }

    /**
     * Verify that if Wi-Fi is disabled while a continuous request is pending, the pending request
     * is cleaned up.
     */
    @Test
    public void testPendingContinuousRequestCleanedUpOnWifiDisabled() throws Exception {
        setupRttServiceForProximityRanging();

        // Start a single-shot request to block the queue
        RangingRequest ssRequest = RttTestUtils.getDummyRangingRequest((byte) 0x1);
        mDut.startRanging(mockIbinder, mPackageName, mFeatureId, null, ssRequest,
                mockCallback, mExtras);
        mMockLooper.dispatchAll();

        // Start continuous ranging request (will be deferred/pending)
        RangingRequest continuousRequest = RttTestUtils.getDummyContinuousRangingRequest();
        IContinuousRangingResultCallback continuousCallback =
                mock(IContinuousRangingResultCallback.class);
        IBinder continuousBinder = mock(IBinder.class);
        doAnswer(mBinderLinkToDeathCounter).when(continuousBinder).linkToDeath(any(), anyInt());
        doAnswer(mBinderUnlinkToDeathCounter).when(continuousBinder).unlinkToDeath(any(), anyInt());
        when(continuousCallback.asBinder()).thenReturn(continuousBinder);
        when(mMockSupplicantRttController.rangeRequest(anyInt(), any(RangingRequest.class)))
                .thenReturn(true);

        mDut.startContinuousRanging(continuousBinder, mPackageName, mFeatureId, null,
                continuousRequest, continuousCallback);
        mMockLooper.dispatchAll();

        // Simulate Wi-Fi disabled
        mDut.setWifiState(WifiManager.WIFI_STATE_DISABLED);
        mMockLooper.dispatchAll();

        // Verify pending request cleaned up (callback notified)
        verify(continuousCallback).onRangingStopped(
                ContinuousRangingResultCallback.TERMINATE_REASON_UNKNOWN);

        // Finish single-shot (it might also fail due to Wi-Fi disabled, but we want to check if
        // continuous was started)
        verify(mockRttControllerHal).rangeRequest(mIntCaptor.capture(), eq(ssRequest));
        int ssCmdId = mIntCaptor.getValue();
        List<RangingResult> ssResults = RttTestUtils.getDummyRangingResults(ssRequest).first;
        mRangingResultsCbCaptor.getValue().onRangingResults(ssCmdId, ssResults);
        mMockLooper.dispatchAll();

        // Verify continuous ranging was NOT started after single-shot finished (because it was
        // cleaned up)
        verify(mMockSupplicantRttController, never())
                .rangeRequest(anyInt(), any(RangingRequest.class));
    }

    /**
     * Verify that when startContinuousRangingRequestInternal is executed with a null RTT
     * controller while a request is in pending retry session, metrics are recorded,
     * the failure callback is invoked, and mPendingRetrySession is cleared.
     */
    @Test
    public void testStartContinuousRangingSupplicantWifiRttControllerNullClearsPendingRetrySession()
            throws Exception {
        setupRttServiceForProximityRanging();

        WifiScanner mockWifiScanner = mock(WifiScanner.class);
        when(mWifiInjector.getWifiScanner()).thenReturn(mockWifiScanner);
        when(mockWifiScanner.isScanning()).thenReturn(true);

        RangingRequest request = RttTestUtils.getDummyContinuousRangingRequest();
        IContinuousRangingResultCallback callback = mock(IContinuousRangingResultCallback.class);
        IBinder binder = mock(IBinder.class);
        when(callback.asBinder()).thenReturn(binder);

        // Start continuous ranging while device is busy (scanning)
        // --> stored in mPendingRetrySession
        mDut.startContinuousRanging(binder, mPackageName, mFeatureId, mDefaultWs,
                request, callback);
        mMockLooper.dispatchAll();

        // Verify request was deferred
        verify(mMockSupplicantRttController, never()).rangeRequest(anyInt(), any());

        // Set RTT controller to null before draining pending sessions
        mDut.mSupplicantWifiRttController = null;
        when(mockWifiScanner.isScanning()).thenReturn(false);

        // Trigger drainPendingRetrySessions via scan results broadcast
        mScanResultsBcastReceiver.onReceive(mockContext,
                new Intent(WifiManager.SCAN_RESULTS_AVAILABLE_ACTION));
        mMockLooper.dispatchAll();

        // Verify failure callback and metrics
        verify(callback).onRangingFailure(ContinuousRangingResultCallback.FAILURE_REASON_GENERIC);
        verify(mockMetrics).recordContinuousRangingStartStatus(
                ContinuousRangingResultCallback.FAILURE_REASON_GENERIC, request);

        // Verify mPendingRetrySession is cleared by starting a new request which succeeds
        mDut.mSupplicantWifiRttController = mMockSupplicantRttController;
        when(mMockSupplicantRttController.rangeRequest(anyInt(), any(RangingRequest.class)))
                .thenReturn(true);
        RangingRequest request2 = RttTestUtils.getDummyContinuousRangingRequest();
        IContinuousRangingResultCallback callback2 = mock(IContinuousRangingResultCallback.class);
        IBinder binder2 = mock(IBinder.class);
        when(callback2.asBinder()).thenReturn(binder2);

        mDut.startContinuousRanging(binder2, mPackageName, mFeatureId, mDefaultWs,
                request2, callback2);
        mMockLooper.dispatchAll();

        verify(mMockSupplicantRttController).rangeRequest(anyInt(), eq(request2));
    }

    /**
     * Verify continuous ranging session WorkSource matching during stopContinuousRanging.
     */
    @Test
    public void testStopContinuousRangingWorkSourceMatching() throws Exception {
        setupRttServiceForProximityRanging();
        when(mMockSupplicantRttController.rangeRequest(anyInt(), any(RangingRequest.class)))
                .thenReturn(true);

        WorkSource ws1 = new WorkSource(1001);
        WorkSource ws2 = new WorkSource(1002);

        RangingRequest request1 = RttTestUtils.getDummyContinuousRangingRequest();
        IContinuousRangingResultCallback callback1 = mock(IContinuousRangingResultCallback.class);
        IBinder binder1 = mock(IBinder.class);
        when(callback1.asBinder()).thenReturn(binder1);

        // Start session with ws1
        mDut.startContinuousRanging(binder1, mPackageName, mFeatureId, ws1,
                request1, callback1);
        mMockLooper.dispatchAll();

        verify(mMockSupplicantRttController).rangeRequest(mIntCaptor.capture(), any());
        int cmdId1 = mIntCaptor.getValue();

        // Attempt to stop with non-matching WorkSource (ws2) with uid = 0 so WorkSource matching is tested
        mDut.fakeUid = 0;
        mDut.stopContinuousRanging(ws2);
        mMockLooper.dispatchAll();

        // Verify session was NOT stopped
        verify(callback1, never()).onRangingStopped(anyInt());

        // Stop with matching WorkSource (ws1)
        mDut.stopContinuousRanging(ws1);
        mMockLooper.dispatchAll();

        // Verify session stopped and rangeCancel called
        verify(callback1).onRangingStopped(
                ContinuousRangingResultCallback.TERMINATE_REASON_USER_REQUEST);
        verify(mMockSupplicantRttController).rangeCancel(eq(cmdId1), any());
    }

    /**
     * Verify ClientModeImplListener callbacks (onInternetValidated, onInternetValidationFailed,
     * onConnectionEnd) post executeNextRangingRequestIfPossible to process pending requests.
     */
    @Test
    public void testClientModeImplListenerInternetValidationAndConnectionEndTriggersPendingRanging()
            throws Exception {
        setupRttServiceForProximityRanging();

        RttServiceImpl.ClientModeImplListenerInternal listener =
                mDut.new ClientModeImplListenerInternal();

        // 1. Verify onInternetValidated posts executeNextRangingRequestIfPossible
        listener.onInternetValidated(mMockConcreteClientModeManager);
        mMockLooper.dispatchAll();

        // 2. Verify onInternetValidationFailed posts executeNextRangingRequestIfPossible
        listener.onInternetValidationFailed(mMockConcreteClientModeManager, false);
        mMockLooper.dispatchAll();

        // 3. Verify onConnectionEnd posts executeNextRangingRequestIfPossible
        listener.onConnectionEnd(mMockConcreteClientModeManager);
        mMockLooper.dispatchAll();
    }

    private void setupAwareRttViaSupplicant(boolean supported) throws Exception {
        setupRttServiceForProximityRanging();
        when(mWifiNative.isUsingAidlMainlineSupplicantService()).thenReturn(supported);
        when(mWifiNative.isSupplicantAidlServiceVersionAtLeast(6)).thenReturn(supported);
        when(mMockSupplicantRttController.isAwareRangingSupported()).thenReturn(supported);
        when(mPackageManager.hasSystemFeature(PackageManager.FEATURE_PC)).thenReturn(supported);
        mMockResources.setBoolean(R.bool.config_wifiAwareUseSupplicant, supported);
    }

    @Test
    public void testAwareRangingRoutedToSupplicantWhenSupported() throws Exception {
        setupAwareRttViaSupplicant(true);

        RangingRequest request = new RangingRequest.Builder()
                .addWifiAwarePeer(MacAddress.fromString("08:09:08:07:06:01"))
                .build();

        when(mMockSupplicantRttController.rangeRequest(anyInt(), any(RangingRequest.class)))
                .thenReturn(true);

        mDut.startRanging(mockIbinder, mPackageName, mFeatureId, null, request,
                mockCallback, mExtras);
        mMockLooper.dispatchAll();

        verify(mMockSupplicantRttController).rangeRequest(mIntCaptor.capture(), eq(request));
        verify(mockRttControllerHal, never()).rangeRequest(anyInt(), any());
        verifyWakeupSet(RttServiceImpl.HAL_AWARE_RANGING_TIMEOUT_MS, 0);

        // Deliver results to clean up and trigger unlinkToDeath
        int cmdId = mIntCaptor.getValue();
        List<RangingResult> results = RttTestUtils.getDummyRangingResults(request).first;
        mDut.mSupplicantRttEventCallback.onRangingResults(cmdId, results);
        mMockLooper.dispatchAll();
        verify(mockCallback).onRangingResults(results);
        verifyWakeupCancelled();
    }

    @Test
    public void testAwareRangingSupportedWithMainlineSupplicantEvenIfVersionBelow6()
            throws Exception {
        setupRttServiceForProximityRanging();
        when(mWifiNative.isUsingAidlMainlineSupplicantService()).thenReturn(true);
        when(mWifiNative.isSupplicantAidlServiceVersionAtLeast(6)).thenReturn(false);
        when(mMockSupplicantRttController.isAwareRangingSupported()).thenReturn(true);
        when(mPackageManager.hasSystemFeature(PackageManager.FEATURE_PC)).thenReturn(true);
        mMockResources.setBoolean(R.bool.config_wifiAwareUseSupplicant, true);

        RangingRequest request = new RangingRequest.Builder()
                .addWifiAwarePeer(MacAddress.fromString("08:09:08:07:06:01"))
                .build();

        when(mMockSupplicantRttController.rangeRequest(anyInt(), any(RangingRequest.class)))
                .thenReturn(true);

        mDut.startRanging(mockIbinder, mPackageName, mFeatureId, null, request,
                mockCallback, mExtras);
        mMockLooper.dispatchAll();

        verify(mMockSupplicantRttController).rangeRequest(mIntCaptor.capture(), eq(request));
        verify(mockRttControllerHal, never()).rangeRequest(anyInt(), any());
        verifyWakeupSet(RttServiceImpl.HAL_AWARE_RANGING_TIMEOUT_MS, 0);

        // Deliver results to clean up and trigger unlinkToDeath
        int cmdId = mIntCaptor.getValue();
        List<RangingResult> results = RttTestUtils.getDummyRangingResults(request).first;
        mDut.mSupplicantRttEventCallback.onRangingResults(cmdId, results);
        mMockLooper.dispatchAll();
        verify(mockCallback).onRangingResults(results);
        verifyWakeupCancelled();
    }

    @Test
    public void testAwareRangingFallbackToVendorHalWhenSupplicantNotSupported()
            throws Exception {
        // We don't call setupAwareRttViaSupplicant, so mSupplicantWifiRttController remains null
        // and isAwareRttViaSupplicantSupported() will be false.

        RangingRequest request = new RangingRequest.Builder()
                .addWifiAwarePeer(MacAddress.fromString("08:09:08:07:06:01"))
                .build();

        when(mockRttControllerHal.rangeRequest(anyInt(), any(RangingRequest.class)))
                .thenReturn(true);

        mDut.startRanging(mockIbinder, mPackageName, mFeatureId, null, request,
                mockCallback, mExtras);
        mMockLooper.dispatchAll();

        verify(mockRttControllerHal).rangeRequest(mIntCaptor.capture(), eq(request));
        assertNull(mDut.mSupplicantWifiRttController);

        // Deliver results to clean up and trigger unlinkToDeath
        int cmdId = mIntCaptor.getValue();
        List<RangingResult> results = RttTestUtils.getDummyRangingResults(request).second;
        mRangingResultsCbCaptor.getValue().onRangingResults(cmdId, results);
        mMockLooper.dispatchAll();
        verify(mockCallback).onRangingResults(results);
    }

    @Test
    public void testAwareRangingFallbackToVendorHalWhenSupplicantRequestFails()
            throws Exception {
        setupAwareRttViaSupplicant(true);

        RangingRequest request = new RangingRequest.Builder()
                .addWifiAwarePeer(MacAddress.fromString("08:09:08:07:06:01"))
                .build();

        // Supplicant request fails
        when(mMockSupplicantRttController.rangeRequest(anyInt(), any(RangingRequest.class)))
                .thenReturn(false);
        // Vendor HAL succeeds
        when(mockRttControllerHal.rangeRequest(anyInt(), any(RangingRequest.class)))
                .thenReturn(true);

        mDut.startRanging(mockIbinder, mPackageName, mFeatureId, null, request,
                mockCallback, mExtras);
        mMockLooper.dispatchAll();

        verify(mMockSupplicantRttController).rangeRequest(mIntCaptor.capture(), eq(request));
        verify(mockRttControllerHal).rangeRequest(eq(mIntCaptor.getValue()), eq(request));

        // Deliver results to clean up and trigger unlinkToDeath
        int cmdId = mIntCaptor.getValue();
        List<RangingResult> results = RttTestUtils.getDummyRangingResults(request).second;
        mRangingResultsCbCaptor.getValue().onRangingResults(cmdId, results);
        mMockLooper.dispatchAll();
        verify(mockCallback).onRangingResults(results);
    }

    @Test
    public void testSupplicantCallbackOnRangingResults_SingleShot() throws Exception {
        setupAwareRttViaSupplicant(true);

        RangingRequest request = new RangingRequest.Builder()
                .addWifiAwarePeer(MacAddress.fromString("08:09:08:07:06:01"))
                .build();

        when(mMockSupplicantRttController.rangeRequest(anyInt(), any(RangingRequest.class)))
                .thenReturn(true);

        mDut.startRanging(mockIbinder, mPackageName, mFeatureId, null, request,
                mockCallback, mExtras);
        mMockLooper.dispatchAll();

        verify(mMockSupplicantRttController).rangeRequest(mIntCaptor.capture(), eq(request));
        int cmdId = mIntCaptor.getValue();

        // Deliver results via supplicant callback
        List<RangingResult> results = RttTestUtils.getDummyRangingResults(request).first;
        mDut.mSupplicantRttEventCallback.onRangingResults(cmdId, results);
        mMockLooper.dispatchAll();

        verify(mockCallback).onRangingResults(results);
    }
}

