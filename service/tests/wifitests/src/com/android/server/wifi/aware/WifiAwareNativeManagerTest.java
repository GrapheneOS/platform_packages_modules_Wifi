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

package com.android.server.wifi.aware;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import android.content.pm.PackageManager;
import android.hardware.wifi.V1_0.WifiStatus;
import android.hardware.wifi.V1_0.WifiStatusCode;
import android.net.wifi.WifiContext;
import android.net.wifi.util.WifiResourceCache;
import android.os.Handler;
import android.os.WorkSource;

import androidx.test.filters.SmallTest;

import com.android.server.wifi.HalDeviceManager;
import com.android.server.wifi.MainlineSupplicantAidlManager;
import com.android.server.wifi.SelfRecovery;
import com.android.server.wifi.WifiBaseTest;
import com.android.server.wifi.WifiInjector;
import com.android.server.wifi.WifiMetrics;
import com.android.server.wifi.WifiNative;
import com.android.server.wifi.hal.WifiNanIface;
import com.android.server.wifi.proto.WifiStatsLog;
import com.android.wifi.flags.FeatureFlags;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.ErrorCollector;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

/**
 * Unit test harness for WifiAwareNativeManager.
 */
@SmallTest
public class WifiAwareNativeManagerTest extends WifiBaseTest {
    private static final WorkSource TEST_WS = new WorkSource();

    private WifiAwareNativeManager mDut;
    @Mock private WifiAwareStateManager mWifiAwareStateManagerMock;
    @Mock private HalDeviceManager mHalDeviceManager;
    @Mock private WifiAwareNativeCallback mWifiAwareNativeCallback;
    @Mock private WifiNanIface mWifiNanIfaceMock;
    @Mock private WifiNative.Iface mWifiNativeNanIfaceMock;
    @Mock private WifiNative mWifiNative;
    @Mock private FeatureFlags mFeatureFlags;
    @Mock private Handler mHandlerMock;
    @Mock private WifiInjector mWifiInjector;
    @Mock private MainlineSupplicantAidlManager mMainlineSupplicant;
    @Mock private AwareIfaceAidlSupplicantImpl mSupplicantNanIface;
    @Mock private WifiContext mContext;
    @Mock private PackageManager mPackageManager;
    @Mock private SelfRecovery mSelfRecovery;
    @Mock private WifiResourceCache mResourceCache;
    @Mock private WifiMetrics mWifiMetrics;
    private ArgumentCaptor<HalDeviceManager.ManagerStatusListener> mManagerStatusListenerCaptor =
            ArgumentCaptor.forClass(HalDeviceManager.ManagerStatusListener.class);
    private ArgumentCaptor<HalDeviceManager.InterfaceDestroyedListener>
            mDestroyedListenerCaptor = ArgumentCaptor.forClass(
            HalDeviceManager.InterfaceDestroyedListener.class);
    private InOrder mInOrder;
    @Rule public ErrorCollector collector = new ErrorCollector();

    private WifiStatus mStatusOk;
    private static final String IFACE_NAME = "aware0";

    @Before
    public void setUp() throws Exception {
        MockitoAnnotations.initMocks(this);

        mStatusOk = new WifiStatus();
        mStatusOk.code = WifiStatusCode.SUCCESS;

        when(mWifiNanIfaceMock.registerFrameworkCallback(any())).thenReturn(true);
        when(mWifiInjector.getMainlineSupplicantAidlManager()).thenReturn(mMainlineSupplicant);
        when(mWifiInjector.getContext()).thenReturn(mContext);
        when(mContext.getResourceCache()).thenReturn(mResourceCache);
        when(mResourceCache.getBoolean(com.android.wifi.resources.R.bool.config_wifiAwareUseSupplicant))
                .thenReturn(true);
        when(mWifiInjector.getSelfRecovery()).thenReturn(mSelfRecovery);
        when(mContext.getPackageManager()).thenReturn(mPackageManager);
        when(mMainlineSupplicant.isInitializationComplete()).thenReturn(false);
        when(mMainlineSupplicant.getWifiNanIface(anyString())).thenReturn(mSupplicantNanIface);
        when(mMainlineSupplicant.startDaemon()).thenReturn(true);
        when(mSelfRecovery.isRecoveryInProgress()).thenReturn(false);
        when(mSupplicantNanIface.registerFrameworkCallback(any())).thenReturn(true);
        when(mWifiInjector.getWifiMetrics()).thenReturn(mWifiMetrics);
        mDut = new WifiAwareNativeManager(mWifiAwareStateManagerMock, mHalDeviceManager,
                mWifiAwareNativeCallback, mWifiNative, mFeatureFlags, mWifiInjector);
        mDut.enableVerboseLogging(true, true);
        mDut.start(mHandlerMock);

        mInOrder = inOrder(mWifiAwareStateManagerMock, mHalDeviceManager,
                mWifiNanIfaceMock, mWifiNative, mMainlineSupplicant, mSupplicantNanIface,
                mWifiMetrics);

        // validate (and capture) that register manage status callback
        mInOrder.verify(mHalDeviceManager).initialize();
        mInOrder.verify(mHalDeviceManager).registerStatusListener(
                mManagerStatusListenerCaptor.capture(), any());
        mInOrder.verify(mWifiAwareStateManagerMock).isD2dAllowedWhenStaDisabled();
        mWifiNativeNanIfaceMock.iface = mWifiNanIfaceMock;
        mWifiNativeNanIfaceMock.name = IFACE_NAME;
    }

    /**
     * Test the control flow of the manager when Aware isn't being actively used:
     *
     * 1. onStatusChange (ready/started)
     * 2. on available -> enableUsage
     * 3. onStatusChange (!started) -> disableUsage
     * 4. onStatusChange (ready/started) + available -> enableUsage
     * 5. on not available -> disableUsage
     *
     * --> no interface creation at any point!
     */
    @Test
    public void testControlFlowWithoutInterface() {
        when(mWifiAwareStateManagerMock.isD2dAllowedWhenStaDisabled()).thenReturn(true);
        // configure HalDeviceManager as ready/wifi started (and to return an interface if
        // requested)
        when(mHalDeviceManager.isStarted()).thenReturn(true);

        // 1. onStatusChange (ready/started)
        mManagerStatusListenerCaptor.getValue().onStatusChanged();
        mInOrder.verify(mWifiAwareStateManagerMock).tryToGetAwareCapability();

        // 2. onStatusChange (not ready) -> disableUsage
        when(mHalDeviceManager.isStarted()).thenReturn(false);
        mManagerStatusListenerCaptor.getValue().onStatusChanged();
        mInOrder.verify(mWifiAwareStateManagerMock).isD2dAllowedWhenStaDisabled();


        // 3. onStatusChange (ready/started) + available -> enableUsage
        when(mHalDeviceManager.isStarted()).thenReturn(true);
        mManagerStatusListenerCaptor.getValue().onStatusChanged();
        mInOrder.verify(mWifiAwareStateManagerMock).tryToGetAwareCapability();
        mInOrder.verify(mWifiNative, never()).createNanIface(any(), any(), any());
        verifyNoMoreInteractions(mWifiAwareStateManagerMock, mWifiNanIfaceMock);
        assertNull("Interface non-null!", mDut.getWifiNanIface());
    }

    /**
     * Test the control flow (and reference counting) of the manager when Aware is actively used and
     * reference counted (i.e. irregular requests/releases).
     */
    @Test
    public void testReferenceCounting() throws Exception {
        // configure HalDeviceManager as ready/wifi started (and to return an interface if
        // requested)
        when(mHalDeviceManager.isStarted()).thenReturn(true);
        when(mWifiNative.createNanIface(any(), any(), any()))
                .thenReturn(mWifiNativeNanIfaceMock);

        // 1. onStatusChange (ready/started)
        mManagerStatusListenerCaptor.getValue().onStatusChanged();
        mInOrder.verify(mWifiAwareStateManagerMock).tryToGetAwareCapability();
        assertNull("Interface non-null!", mDut.getWifiNanIface());

        // 2. request (interface obtained)
        mDut.tryToGetAware(TEST_WS);
        mInOrder.verify(mWifiNative).createNanIface(mDestroyedListenerCaptor.capture(),
                any(), eq(TEST_WS));
        mInOrder.verify(mWifiNanIfaceMock).registerFrameworkCallback(any());
        mInOrder.verify(mWifiMetrics).updateWifiRole(WifiMetrics.WIFI_ROLE_AWARE_ENABLED, true);
        mInOrder.verify(mWifiMetrics).cacheWifiPowerStats(
                WifiStatsLog.WIFI_POWER_STATS_REPORTED__REPORTING_EVENT__EVENT_AWARE_ON);
        mInOrder.verify(mWifiNanIfaceMock).enableVerboseLogging(anyBoolean());
        assertEquals("Interface mismatch", mWifiNanIfaceMock, mDut.getWifiNanIface());

        // 3. release (interface released)
        mDut.releaseAware();
        mInOrder.verify(mHalDeviceManager).removeIface(mWifiNanIfaceMock);
        mInOrder.verify(mWifiNative).teardownNanIface(anyInt());
        mInOrder.verify(mWifiMetrics).reportWifiPowerStats(
                WifiStatsLog.WIFI_POWER_STATS_REPORTED__REPORTING_EVENT__EVENT_AWARE_OFF);
        mInOrder.verify(mWifiMetrics).updateWifiRole(WifiMetrics.WIFI_ROLE_AWARE_ENABLED, false);
        assertNull("Interface non-null!", mDut.getWifiNanIface());

        mDestroyedListenerCaptor.getValue().onDestroyed("nan0");

        // 4. request (interface obtained)
        mDut.tryToGetAware(TEST_WS);
        mInOrder.verify(mWifiNative).createNanIface(mDestroyedListenerCaptor.capture(),
                any(), eq(TEST_WS));
        mInOrder.verify(mWifiNanIfaceMock).registerFrameworkCallback(any());
        mInOrder.verify(mWifiMetrics).updateWifiRole(WifiMetrics.WIFI_ROLE_AWARE_ENABLED, true);
        mInOrder.verify(mWifiMetrics).cacheWifiPowerStats(
                WifiStatsLog.WIFI_POWER_STATS_REPORTED__REPORTING_EVENT__EVENT_AWARE_ON);
        mInOrder.verify(mWifiNanIfaceMock).enableVerboseLogging(anyBoolean());
        assertEquals("Interface mismatch", mWifiNanIfaceMock, mDut.getWifiNanIface());

        // 5. request (nop - already have interface)
        mDut.tryToGetAware(TEST_WS);
        assertEquals("Interface mismatch", mWifiNanIfaceMock, mDut.getWifiNanIface());

        // 6. release (nop - reference counting requests)
        mDut.releaseAware();
        assertEquals("Interface mismatch", mWifiNanIfaceMock, mDut.getWifiNanIface());

        // 7. release (interface released)
        mDut.releaseAware();
        mInOrder.verify(mHalDeviceManager).removeIface(mWifiNanIfaceMock);
        mInOrder.verify(mWifiNative).teardownNanIface(anyInt());
        assertNull("Interface non-null!", mDut.getWifiNanIface());

        mDestroyedListenerCaptor.getValue().onDestroyed("nan0");
        mInOrder.verify(mWifiNative, never()).createNanIface(any(), any(), any());
        mInOrder.verify(mHalDeviceManager, never()).removeIface(any());
        mInOrder.verify(mWifiNative, never()).teardownNanIface(anyInt());
        verifyNoMoreInteractions(mWifiAwareStateManagerMock, mWifiNanIfaceMock);
    }

    /**
     * Test the control flow when the interface gets deleted due to external
     */
    @Test
    public void testRequestFlowWithAsyncDeletes() throws Exception {
        // configure HalDeviceManager as ready/wifi started (and to return an interface if
        // requested)
        when(mHalDeviceManager.isStarted()).thenReturn(true);
        when(mWifiNative.createNanIface(any(), any(), any()))
                .thenReturn(mWifiNativeNanIfaceMock);

        // 1. onStatusChange (ready/started)
        mManagerStatusListenerCaptor.getValue().onStatusChanged();
        mInOrder.verify(mWifiAwareStateManagerMock).tryToGetAwareCapability();
        assertNull("Interface non-null!", mDut.getWifiNanIface());

        // 2. request (interface obtained)
        mDut.tryToGetAware(TEST_WS);
        mInOrder.verify(mWifiNative).createNanIface(mDestroyedListenerCaptor.capture(),
                any(), eq(TEST_WS));
        mInOrder.verify(mWifiNanIfaceMock).registerFrameworkCallback(any());
        mInOrder.verify(mWifiNanIfaceMock).enableVerboseLogging(anyBoolean());
        assertEquals("Interface mismatch", mWifiNanIfaceMock, mDut.getWifiNanIface());

        // 3. interface gets destroyed
        mDestroyedListenerCaptor.getValue().onDestroyed("nan0");

        mInOrder.verify(mWifiAwareStateManagerMock).disableUsage(true);
        assertNull("Interface non-null!", mDut.getWifiNanIface());

        // 4. a release doesn't do much
        mDut.releaseAware();

        mInOrder.verify(mWifiNative, never()).createNanIface(any(), any(), any());
        mInOrder.verify(mHalDeviceManager, never()).removeIface(any());
        mInOrder.verify(mWifiNative, never()).teardownNanIface(anyInt());
        verifyNoMoreInteractions(mWifiAwareStateManagerMock, mWifiNanIfaceMock);
    }

    /**
     * Test the control flow (and reference counting) of the manager when Aware is actively used and
     * reference counted (i.e. irregular requests/releases).
     */
    @Test
    public void testReferenceCountingWithSupplicant() throws Exception {
        when(mMainlineSupplicant.isServiceAvailableMockable(any())).thenReturn(true);
        when(mPackageManager.hasSystemFeature(PackageManager.FEATURE_PC)).thenReturn(true);
        when(mWifiNative.isStaIfaceSetupInSupplicant(anyString())).thenReturn(true);
        // configure HalDeviceManager as ready/wifi started (and to return an interface if
        // requested)
        when(mHalDeviceManager.isStarted()).thenReturn(true);
        when(mWifiNative.createNanIface(any(), any(), any()))
                .thenReturn(mWifiNativeNanIfaceMock);

        String expectedSupplicantIfaceName = "nan0-" + IFACE_NAME;

        // 1. onStatusChange (ready/started)
        mManagerStatusListenerCaptor.getValue().onStatusChanged();
        mInOrder.verify(mWifiAwareStateManagerMock).tryToGetAwareCapability();
        assertNull("Interface non-null!", mDut.getWifiNanIface());

        // 2. request (interface obtained)
        mDut.tryToGetAware(TEST_WS);
        mInOrder.verify(mWifiNative).createNanIface(mDestroyedListenerCaptor.capture(),
                any(), eq(TEST_WS));
        mInOrder.verify(mMainlineSupplicant).startDaemon();
        mInOrder.verify(mMainlineSupplicant).getWifiNanIface(expectedSupplicantIfaceName);
        mInOrder.verify(mSupplicantNanIface).registerFrameworkCallback(any());
        mInOrder.verify(mSupplicantNanIface).enableVerboseLogging(anyBoolean());
        mInOrder.verify(mWifiNanIfaceMock).enableVerboseLogging(anyBoolean());
        assertEquals("Interface mismatch", mWifiNanIfaceMock, mDut.getWifiNanIface());
        assertEquals("Supplicant mismatch", mSupplicantNanIface, mDut.getSupplicantNanIface());

        // 3. release (interface released)
        mDut.releaseAware();
        mInOrder.verify(mMainlineSupplicant).removeWifiNanIface(eq(expectedSupplicantIfaceName));
        mInOrder.verify(mHalDeviceManager).removeIface(mWifiNanIfaceMock);
        mInOrder.verify(mWifiNative).teardownNanIface(anyInt());
        assertNull("Interface non-null!", mDut.getWifiNanIface());
        assertNull("Supplicant non-null!", mDut.getSupplicantNanIface());

        mDestroyedListenerCaptor.getValue().onDestroyed("nan0");

        // 4. request (interface obtained)
        mDut.tryToGetAware(TEST_WS);
        mInOrder.verify(mWifiNative).createNanIface(mDestroyedListenerCaptor.capture(),
                any(), eq(TEST_WS));
        mInOrder.verify(mMainlineSupplicant).startDaemon();
        mInOrder.verify(mMainlineSupplicant).getWifiNanIface(expectedSupplicantIfaceName);
        mInOrder.verify(mSupplicantNanIface).registerFrameworkCallback(any());
        mInOrder.verify(mSupplicantNanIface).enableVerboseLogging(anyBoolean());
        mInOrder.verify(mWifiNanIfaceMock).enableVerboseLogging(anyBoolean());
        assertEquals("Interface mismatch", mWifiNanIfaceMock, mDut.getWifiNanIface());
        assertEquals("Supplicant mismatch", mSupplicantNanIface, mDut.getSupplicantNanIface());


        // 5. request (nop - already have interface)
        mDut.tryToGetAware(TEST_WS);
        assertEquals("Interface mismatch", mWifiNanIfaceMock, mDut.getWifiNanIface());
        assertEquals("Supplicant mismatch", mSupplicantNanIface, mDut.getSupplicantNanIface());

        // 6. release (nop - reference counting requests)
        mDut.releaseAware();
        assertEquals("Interface mismatch", mWifiNanIfaceMock, mDut.getWifiNanIface());
        assertEquals("Supplicant mismatch", mSupplicantNanIface, mDut.getSupplicantNanIface());


        // 7. release (interface released)
        mDut.releaseAware();
        mInOrder.verify(mMainlineSupplicant).removeWifiNanIface(eq(expectedSupplicantIfaceName));
        mInOrder.verify(mHalDeviceManager).removeIface(mWifiNanIfaceMock);
        mInOrder.verify(mWifiNative).teardownNanIface(anyInt());
        assertNull("Interface non-null!", mDut.getWifiNanIface());

        mDestroyedListenerCaptor.getValue().onDestroyed("nan0");
        mInOrder.verify(mWifiNative, never()).createNanIface(any(), any(), any());
        mInOrder.verify(mHalDeviceManager, never()).removeIface(any());
        mInOrder.verify(mWifiNative, never()).teardownNanIface(anyInt());
        mInOrder.verify(mMainlineSupplicant, never()).removeWifiNanIface(anyString());
        verifyNoMoreInteractions(mWifiAwareStateManagerMock, mWifiNanIfaceMock,
                mSupplicantNanIface);
    }

    private void setupDeferralWhenParentNotReady() {
        when(mMainlineSupplicant.isServiceAvailableMockable(any())).thenReturn(true);
        when(mPackageManager.hasSystemFeature(PackageManager.FEATURE_PC)).thenReturn(true);

        mWifiNativeNanIfaceMock.name = "wifi_nan-wlan0";
        when(mHalDeviceManager.isStarted()).thenReturn(true);
        when(mWifiNative.createNanIface(any(), any(), any()))
                .thenReturn(mWifiNativeNanIfaceMock);

        when(mWifiNative.isStaIfaceSetupInSupplicant("wlan0")).thenReturn(false);
        mDut.tryToGetAware(TEST_WS);
    }

    @Test
    public void testTryToGetAware_deferralWhenParentNotReady() {
        setupDeferralWhenParentNotReady();

        // Verify we created the interface and captured the listener
        mInOrder.verify(mWifiNative).createNanIface(mDestroyedListenerCaptor.capture(),
                any(), eq(TEST_WS));

        // Verify we checked if parent is ready
        mInOrder.verify(mWifiNative).isStaIfaceSetupInSupplicant("wlan0");

        // Verify we deferred:
        // 1. Registered listener
        ArgumentCaptor<WifiNative.SupplicantIfaceListener> listenerCaptor =
                ArgumentCaptor.forClass(WifiNative.SupplicantIfaceListener.class);
        mInOrder.verify(mWifiNative).registerSupplicantIfaceListener(listenerCaptor.capture());
        // 2. Cleaned up the HAL interface
        mInOrder.verify(mHalDeviceManager).removeIface(mWifiNanIfaceMock);
        // 3. Cleaned up the native interface (Teardown)
        mInOrder.verify(mWifiNative).teardownNanIface(anyInt());
        // 4. Supplicant NAN interface was NOT requested
        mInOrder.verify(mMainlineSupplicant, never()).getWifiNanIface(anyString());
        assertNull("Interface non-null!", mDut.getWifiNanIface());

        // Trigger the destroyed listener (simulating the HAL callback)
        mDestroyedListenerCaptor.getValue().onDestroyed("wifi_nan-wlan0");
        // Verify that awareIsDown was NOT called (which would call disableUsage)
        verify(mWifiAwareStateManagerMock, never()).disableUsage(anyBoolean());

        // Now mock parent interface becoming ready
        when(mWifiNative.isStaIfaceSetupInSupplicant("wlan0")).thenReturn(true);
        // Trigger the listener callback
        listenerCaptor.getValue().onIfaceStateChanged("wlan0", true);

        // Capture the runnable posted to the handler and run it
        ArgumentCaptor<Runnable> runnableCaptor = ArgumentCaptor.forClass(Runnable.class);
        verify(mHandlerMock).post(runnableCaptor.capture());
        runnableCaptor.getValue().run();

        // Verify listener unregistration and capability check occurred on handler thread
        mInOrder.verify(mWifiNative).unregisterSupplicantIfaceListener(listenerCaptor.getValue());
        mInOrder.verify(mWifiAwareStateManagerMock).tryToGetAwareCapability();
    }

    @Test
    public void testTryToGetAware_clearsPendingParentIfaceWhenParentReady() throws Exception {
        // 1. Initial attempt: parent is not ready in supplicant -> deferral
        setupDeferralWhenParentNotReady();

        ArgumentCaptor<WifiNative.SupplicantIfaceListener> listenerCaptor =
                ArgumentCaptor.forClass(WifiNative.SupplicantIfaceListener.class);
        mInOrder.verify(mWifiNative).registerSupplicantIfaceListener(listenerCaptor.capture());

        // 2. Second attempt: parent is now ready -> proceeds without deferral
        when(mWifiNative.isStaIfaceSetupInSupplicant("wlan0")).thenReturn(true);
        when(mMainlineSupplicant.isInitializationComplete()).thenReturn(true);
        when(mMainlineSupplicant.getWifiNanIface(anyString())).thenReturn(mSupplicantNanIface);
        when(mSupplicantNanIface.registerFrameworkCallback(any())).thenReturn(true);

        mDut.tryToGetAware(TEST_WS);

        // Verify clearPendingParentIfaceAndListener unregisters listener immediately upon proceed
        mInOrder.verify(mWifiNative).unregisterSupplicantIfaceListener(listenerCaptor.getValue());
        assertEquals(mSupplicantNanIface, mDut.getSupplicantNanIface());

        // 3. Stale callback arriving later should be ignored since pending iface was cleared
        listenerCaptor.getValue().onIfaceStateChanged("wlan0", true);
        ArgumentCaptor<Runnable> runnableCaptor = ArgumentCaptor.forClass(Runnable.class);
        verify(mHandlerMock).post(runnableCaptor.capture());
        runnableCaptor.getValue().run();

        verify(mWifiAwareStateManagerMock, never()).tryToGetAwareCapability();
    }

    @Test
    public void testOnIfaceStateChanged_ignoresMismatchOrRemoval() throws Exception {
        setupDeferralWhenParentNotReady();

        ArgumentCaptor<WifiNative.SupplicantIfaceListener> listenerCaptor =
                ArgumentCaptor.forClass(WifiNative.SupplicantIfaceListener.class);
        mInOrder.verify(mWifiNative).registerSupplicantIfaceListener(listenerCaptor.capture());

        // 1. Callback for a different interface name -> should be ignored
        listenerCaptor.getValue().onIfaceStateChanged("wlan1", true);
        ArgumentCaptor<Runnable> runnableCaptor1 = ArgumentCaptor.forClass(Runnable.class);
        verify(mHandlerMock).post(runnableCaptor1.capture());
        runnableCaptor1.getValue().run();
        verify(mWifiNative, never()).unregisterSupplicantIfaceListener(any());

        // 2. Callback with isAdded = false -> should be ignored
        listenerCaptor.getValue().onIfaceStateChanged("wlan0", false);
        ArgumentCaptor<Runnable> runnableCaptor2 = ArgumentCaptor.forClass(Runnable.class);
        verify(mHandlerMock, times(2)).post(runnableCaptor2.capture());
        runnableCaptor2.getValue().run();
        verify(mWifiNative, never()).unregisterSupplicantIfaceListener(any());
        verify(mWifiAwareStateManagerMock, never()).tryToGetAwareCapability();
    }

    @Test
    public void testAwareIsDown_clearsPendingParentIfaceWhenDeferred() throws Exception {
        setupDeferralWhenParentNotReady();

        ArgumentCaptor<WifiNative.SupplicantIfaceListener> listenerCaptor =
                ArgumentCaptor.forClass(WifiNative.SupplicantIfaceListener.class);
        mInOrder.verify(mWifiNative).registerSupplicantIfaceListener(listenerCaptor.capture());

        // Simulate Aware subsystem going down while deferral is pending
        when(mHalDeviceManager.isStarted()).thenReturn(false);
        mManagerStatusListenerCaptor.getValue().onStatusChanged();

        // Verify listener is unregistered immediately
        mInOrder.verify(mWifiNative).unregisterSupplicantIfaceListener(listenerCaptor.getValue());
    }

    @Test
    public void testReleaseAware_deferredFlowFullLifecycle() throws Exception {
        // 1. Setup deferral
        setupDeferralWhenParentNotReady();

        ArgumentCaptor<WifiNative.SupplicantIfaceListener> listenerCaptor =
                ArgumentCaptor.forClass(WifiNative.SupplicantIfaceListener.class);

        // Verify deferral calls in order
        mInOrder.verify(mWifiNative).createNanIface(mDestroyedListenerCaptor.capture(),
                any(), eq(TEST_WS));
        mInOrder.verify(mWifiNative).isStaIfaceSetupInSupplicant("wlan0");
        mInOrder.verify(mWifiNative).registerSupplicantIfaceListener(listenerCaptor.capture());
        mInOrder.verify(mHalDeviceManager).removeIface(mWifiNanIfaceMock);
        mInOrder.verify(mWifiNative).teardownNanIface(anyInt());

        // 2. Simulate releaseAware called (e.g. from capability query cleanup)
        mDut.releaseAware();
        mInOrder.verify(mWifiNative, never()).unregisterSupplicantIfaceListener(any());
        mInOrder.verify(mHalDeviceManager, never()).removeIface(any());

        // 3. Parent interface becomes ready
        listenerCaptor.getValue().onIfaceStateChanged("wlan0", true);
        ArgumentCaptor<Runnable> runnableCaptor = ArgumentCaptor.forClass(Runnable.class);
        verify(mHandlerMock).post(runnableCaptor.capture());
        runnableCaptor.getValue().run();

        // Verify listener is unregistered and retry triggered
        mInOrder.verify(mWifiNative).unregisterSupplicantIfaceListener(listenerCaptor.getValue());
        mInOrder.verify(mWifiAwareStateManagerMock).tryToGetAwareCapability();

        // 4. StateMachine retries tryToGetAware (now parent is ready)
        // Setup mock for successful creation
        when(mMainlineSupplicant.isServiceAvailableMockable(any())).thenReturn(true);
        when(mWifiNative.isStaIfaceSetupInSupplicant("wlan0")).thenReturn(true);
        mWifiNativeNanIfaceMock.name = "wifi_nan-wlan0";
        when(mHalDeviceManager.isStarted()).thenReturn(true);
        when(mWifiNative.createNanIface(any(), any(), any()))
                .thenReturn(mWifiNativeNanIfaceMock);
        when(mMainlineSupplicant.isInitializationComplete()).thenReturn(true);
        when(mMainlineSupplicant.getWifiNanIface(anyString())).thenReturn(mSupplicantNanIface);
        when(mSupplicantNanIface.registerFrameworkCallback(any())).thenReturn(true);

        mDut.tryToGetAware(TEST_WS);

        // Verify retry success calls in order
        mInOrder.verify(mWifiNative).createNanIface(any(), any(), any());
        mInOrder.verify(mWifiNative).isStaIfaceSetupInSupplicant("wlan0");
        mInOrder.verify(mMainlineSupplicant).getWifiNanIface(anyString());
        mInOrder.verify(mSupplicantNanIface).registerFrameworkCallback(any());

        // 5. Release Aware (e.g. after capability query completes)
        mDut.releaseAware();

        // Verify interface is torn down and listener is unregistered (again)
        mInOrder.verify(mWifiNative).unregisterSupplicantIfaceListener(listenerCaptor.getValue());
        mInOrder.verify(mMainlineSupplicant).removeWifiNanIface(anyString());
        mInOrder.verify(mHalDeviceManager).removeIface(mWifiNanIfaceMock);
        mInOrder.verify(mWifiNative).teardownNanIface(anyInt());
    }
}

