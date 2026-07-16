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

import static org.junit.Assume.assumeTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.withSettings;

import android.app.admin.DevicePolicyManager;
import android.app.admin.PolicyIdentifier;
import android.app.admin.ResolvedDeviceWidePolicyCallback;
import android.app.admin.flags.Flags;
import android.net.wifi.WifiContext;
import android.os.Handler;
import android.os.test.TestLooper;

import androidx.test.filters.SmallTest;

import com.android.dx.mockito.inline.extended.ExtendedMockito;
import com.android.wifi.flags.FeatureFlags;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Captor;
import org.mockito.Mock;
import org.mockito.MockitoSession;
import org.mockito.quality.Strictness;

import java.util.concurrent.Executor;

@SmallTest
public class WifiDevicePolicyChangeManagerTest extends WifiBaseTest {

    @Mock WifiDevicePolicyChangeManager.DevicePolicyUpdateCallback mCallback;
    @Mock DevicePolicyManager mDevicePolicyManager;
    @Mock WifiInjector mWifiInjector;
    @Mock DeviceConfigFacade mDeviceConfigFacade;
    @Mock FeatureFlags mFeatureFlags;
    @Mock WifiContext mContext;

    @Captor ArgumentCaptor<ResolvedDeviceWidePolicyCallback<Integer>> mDpmCallbackCaptor;

    private TestLooper mLooper;
    private WifiThreadRunner mWifiThreadRunner;
    private WifiDevicePolicyChangeManager mWifiDevicePolicyChangeManager;
    private MockitoSession mSession;

    @Before
    public void setUp() {
        assumeTrue(isClassPresent("android.app.admin.ResolvedDeviceWidePolicyCallback"));
        // TODO: Use SDK level check rather then isClassPresent, now is ok for testing
        // assumeTrue(android.net.wifi.util.Environment.isAtLeast27Q2());
        mSession =
                ExtendedMockito.mockitoSession()
                        .initMocks(this)
                        .strictness(Strictness.LENIENT)
                        .mockStatic(Flags.class, withSettings().lenient())
                        .startMocking();

        when(mWifiInjector.getDeviceConfigFacade()).thenReturn(mDeviceConfigFacade);
        when(mDeviceConfigFacade.getFeatureFlags()).thenReturn(mFeatureFlags);
        when(mFeatureFlags.managedWifiForMum()).thenReturn(true);

        // Default platform flags to enabled
        when(Flags.policyStreamlining()).thenReturn(true);
        when(Flags.policyStreamliningWifiNetworkSelection()).thenReturn(true);

        when(mWifiInjector.getContext()).thenReturn(mContext);
        when(mContext.getSystemService(DevicePolicyManager.class)).thenReturn(mDevicePolicyManager);

        mLooper = new TestLooper();
        Handler handler = new Handler(mLooper.getLooper());
        mWifiThreadRunner = new WifiThreadRunner(handler);

        mWifiDevicePolicyChangeManager =
                new WifiDevicePolicyChangeManager(mContext, mWifiThreadRunner, mWifiInjector);
    }

    @After
    public void tearDown() {
        if (mSession != null) {
            mSession.finishMocking();
        }
    }

    @Test
    public void testWifiFlagDisabled() {
        when(mFeatureFlags.managedWifiForMum()).thenReturn(false);
        mWifiDevicePolicyChangeManager.handleBootCompleted();
        mWifiDevicePolicyChangeManager.registerDevicePolicyUpdateCallback(mCallback);
        verify(mDevicePolicyManager, never())
                .addResolvedDeviceWidePolicyCallback(any(), any(), any());
    }

    @Test
    public void testPolicyStreamliningFlagDisabled() {
        when(Flags.policyStreamlining()).thenReturn(false);
        mWifiDevicePolicyChangeManager.handleBootCompleted();
        mWifiDevicePolicyChangeManager.registerDevicePolicyUpdateCallback(mCallback);
        verify(mDevicePolicyManager, never())
                .addResolvedDeviceWidePolicyCallback(any(), any(), any());
    }

    @Test
    public void testPolicyStreamliningWifiNetworkSelectionFlagDisabled() {
        when(Flags.policyStreamliningWifiNetworkSelection()).thenReturn(false);
        mWifiDevicePolicyChangeManager.handleBootCompleted();
        mWifiDevicePolicyChangeManager.registerDevicePolicyUpdateCallback(mCallback);
        verify(mDevicePolicyManager, never())
                .addResolvedDeviceWidePolicyCallback(any(), any(), any());
    }

    @Test
    public void testPolicyChangeNotification() {
        mWifiDevicePolicyChangeManager.handleBootCompleted();
        mWifiDevicePolicyChangeManager.registerDevicePolicyUpdateCallback(mCallback);
        verify(mDevicePolicyManager)
                .addResolvedDeviceWidePolicyCallback(
                        eq(PolicyIdentifier.WIFI_NETWORK_SELECTION),
                        any(Executor.class),
                        mDpmCallbackCaptor.capture());

        // Trigger policy change
        ResolvedDeviceWidePolicyCallback<Integer> dpmCallback = mDpmCallbackCaptor.getValue();
        dpmCallback.onValueChanged(
                PolicyIdentifier.WIFI_NETWORK_SELECTION,
                PolicyIdentifier.WIFI_NETWORK_SELECTION_MANAGED_WHEN_AVAILABLE,
                PolicyIdentifier.WIFI_NETWORK_SELECTION_NO_RESTRICTION);

        mLooper.dispatchAll();

        verify(mCallback)
                .onWifiSelectionPolicyUpdate(
                        PolicyIdentifier.WIFI_NETWORK_SELECTION_MANAGED_WHEN_AVAILABLE);
    }

    @Test
    public void testUnregisterCallback() {
        mWifiDevicePolicyChangeManager.handleBootCompleted();
        mWifiDevicePolicyChangeManager.registerDevicePolicyUpdateCallback(mCallback);
        verify(mDevicePolicyManager)
                .addResolvedDeviceWidePolicyCallback(
                        eq(PolicyIdentifier.WIFI_NETWORK_SELECTION),
                        any(Executor.class),
                        mDpmCallbackCaptor.capture());

        clearInvocations(mCallback);
        mWifiDevicePolicyChangeManager.unregisterDevicePolicyUpdateCallback(mCallback);

        // Trigger policy change after unregistering
        ResolvedDeviceWidePolicyCallback<Integer> dpmCallback = mDpmCallbackCaptor.getValue();
        dpmCallback.onValueChanged(
                PolicyIdentifier.WIFI_NETWORK_SELECTION,
                PolicyIdentifier.WIFI_NETWORK_SELECTION_MANAGED_WHEN_AVAILABLE,
                PolicyIdentifier.WIFI_NETWORK_SELECTION_NO_RESTRICTION);

        mLooper.dispatchAll();

        // Verify callback is NOT notified
        verify(mCallback, never()).onWifiSelectionPolicyUpdate(any());
    }

    @Test
    public void testImmediateDispatchOnRegistration() {
        mWifiDevicePolicyChangeManager.handleBootCompleted();
        verify(mDevicePolicyManager)
                .addResolvedDeviceWidePolicyCallback(
                        eq(PolicyIdentifier.WIFI_NETWORK_SELECTION),
                        any(Executor.class),
                        mDpmCallbackCaptor.capture());

        // Trigger policy change BEFORE registering callback
        ResolvedDeviceWidePolicyCallback<Integer> dpmCallback = mDpmCallbackCaptor.getValue();
        dpmCallback.onValueChanged(
                PolicyIdentifier.WIFI_NETWORK_SELECTION,
                PolicyIdentifier.WIFI_NETWORK_SELECTION_MANAGED_ONLY,
                PolicyIdentifier.WIFI_NETWORK_SELECTION_NO_RESTRICTION);
        mLooper.dispatchAll();

        // Now register callback
        mWifiDevicePolicyChangeManager.registerDevicePolicyUpdateCallback(mCallback);

        // Verify callback is IMMEDIATELY notified with the last known policy
        verify(mCallback)
                .onWifiSelectionPolicyUpdate(PolicyIdentifier.WIFI_NETWORK_SELECTION_MANAGED_ONLY);
    }

    @Test
    public void testInitialPolicyFetchedOnBootCompleted() {
        when(mDevicePolicyManager.getResolvedDeviceWidePolicy(
                PolicyIdentifier.WIFI_NETWORK_SELECTION))
                .thenReturn(PolicyIdentifier.WIFI_NETWORK_SELECTION_MANAGED_ONLY);

        mWifiDevicePolicyChangeManager.handleBootCompleted();
        mWifiDevicePolicyChangeManager.registerDevicePolicyUpdateCallback(mCallback);

        verify(mCallback)
                .onWifiSelectionPolicyUpdate(PolicyIdentifier.WIFI_NETWORK_SELECTION_MANAGED_ONLY);
    }

    @Test
    public void testRegisterCallback_dpmIsNull() {
        when(mContext.getSystemService(DevicePolicyManager.class)).thenReturn(null);
        mWifiDevicePolicyChangeManager.handleBootCompleted();
        mWifiDevicePolicyChangeManager.registerDevicePolicyUpdateCallback(mCallback);
        verify(mDevicePolicyManager, never())
                .addResolvedDeviceWidePolicyCallback(any(), any(), any());
    }

    @Test
    public void testRegisterCallback_alreadyRegistered() {
        mWifiDevicePolicyChangeManager.handleBootCompleted();
        mWifiDevicePolicyChangeManager.registerDevicePolicyUpdateCallback(mCallback);
        verify(mDevicePolicyManager, times(1))
                .addResolvedDeviceWidePolicyCallback(
                        eq(PolicyIdentifier.WIFI_NETWORK_SELECTION),
                        any(Executor.class),
                        mDpmCallbackCaptor.capture());

        // Register again with same callback
        mWifiDevicePolicyChangeManager.registerDevicePolicyUpdateCallback(mCallback);
        clearInvocations(mCallback);

        // Trigger policy change
        ResolvedDeviceWidePolicyCallback<Integer> dpmCallback = mDpmCallbackCaptor.getValue();
        dpmCallback.onValueChanged(
                PolicyIdentifier.WIFI_NETWORK_SELECTION,
                PolicyIdentifier.WIFI_NETWORK_SELECTION_MANAGED_WHEN_AVAILABLE,
                PolicyIdentifier.WIFI_NETWORK_SELECTION_NO_RESTRICTION);

        mLooper.dispatchAll();

        // Verify callback is only notified ONCE
        verify(mCallback, times(1)).onWifiSelectionPolicyUpdate(any());
    }

    @Test
    public void testMultipleCallbacks() {
        WifiDevicePolicyChangeManager.DevicePolicyUpdateCallback callback2 =
                mock(WifiDevicePolicyChangeManager.DevicePolicyUpdateCallback.class);

        mWifiDevicePolicyChangeManager.handleBootCompleted();

        // Register first callback
        mWifiDevicePolicyChangeManager.registerDevicePolicyUpdateCallback(mCallback);
        verify(mDevicePolicyManager)
                .addResolvedDeviceWidePolicyCallback(
                        eq(PolicyIdentifier.WIFI_NETWORK_SELECTION),
                        any(Executor.class),
                        mDpmCallbackCaptor.capture());

        // Register second callback
        mWifiDevicePolicyChangeManager.registerDevicePolicyUpdateCallback(callback2);

        // Trigger policy change
        ResolvedDeviceWidePolicyCallback<Integer> dpmCallback = mDpmCallbackCaptor.getValue();
        dpmCallback.onValueChanged(
                PolicyIdentifier.WIFI_NETWORK_SELECTION,
                PolicyIdentifier.WIFI_NETWORK_SELECTION_MANAGED_WHEN_AVAILABLE,
                PolicyIdentifier.WIFI_NETWORK_SELECTION_NO_RESTRICTION);

        mLooper.dispatchAll();

        // Verify both callbacks are notified
        verify(mCallback)
                .onWifiSelectionPolicyUpdate(
                        PolicyIdentifier.WIFI_NETWORK_SELECTION_MANAGED_WHEN_AVAILABLE);
        verify(callback2)
                .onWifiSelectionPolicyUpdate(
                        PolicyIdentifier.WIFI_NETWORK_SELECTION_MANAGED_WHEN_AVAILABLE);

        // Unregister first callback
        mWifiDevicePolicyChangeManager.unregisterDevicePolicyUpdateCallback(mCallback);

        // Trigger another policy change
        dpmCallback.onValueChanged(
                PolicyIdentifier.WIFI_NETWORK_SELECTION,
                PolicyIdentifier.WIFI_NETWORK_SELECTION_MANAGED_ONLY,
                PolicyIdentifier.WIFI_NETWORK_SELECTION_MANAGED_WHEN_AVAILABLE);

        mLooper.dispatchAll();

        // Verify only callback2 is notified of the second change
        verify(mCallback, never())
                .onWifiSelectionPolicyUpdate(
                        eq(PolicyIdentifier.WIFI_NETWORK_SELECTION_MANAGED_ONLY));
        verify(callback2)
                .onWifiSelectionPolicyUpdate(PolicyIdentifier.WIFI_NETWORK_SELECTION_MANAGED_ONLY);
    }

    @Test
    public void testRegisterBeforeBootCompleted() throws Exception {
        // Register callback BEFORE boot completed
        mWifiDevicePolicyChangeManager.registerDevicePolicyUpdateCallback(mCallback);

        // Verify DPM registration has not happened yet
        verify(mDevicePolicyManager, never())
                .addResolvedDeviceWidePolicyCallback(any(), any(), any());

        // Trigger boot completed
        mWifiDevicePolicyChangeManager.handleBootCompleted();
        mLooper.dispatchAll();

        // Verify DPM registration happens now
        verify(mDevicePolicyManager)
                .addResolvedDeviceWidePolicyCallback(
                        eq(PolicyIdentifier.WIFI_NETWORK_SELECTION),
                        any(Executor.class),
                        mDpmCallbackCaptor.capture());

        // Trigger DPM callback
        ResolvedDeviceWidePolicyCallback<Integer> dpmCallback = mDpmCallbackCaptor.getValue();
        dpmCallback.onValueChanged(
                PolicyIdentifier.WIFI_NETWORK_SELECTION,
                PolicyIdentifier.WIFI_NETWORK_SELECTION_MANAGED_ONLY,
                PolicyIdentifier.WIFI_NETWORK_SELECTION_NO_RESTRICTION);
        mLooper.dispatchAll();

        // Verify callback receives the update
        verify(mCallback)
                .onWifiSelectionPolicyUpdate(PolicyIdentifier.WIFI_NETWORK_SELECTION_MANAGED_ONLY);
    }

    @Test
    public void testInitialPolicyFetchedOnBoot_registeredBefore() {
        // Register callback BEFORE boot completed
        mWifiDevicePolicyChangeManager.registerDevicePolicyUpdateCallback(mCallback);
        // Verify callback receives initial default policy (NO_RESTRICTION)
        verify(mCallback).onWifiSelectionPolicyUpdate(
                PolicyIdentifier.WIFI_NETWORK_SELECTION_NO_RESTRICTION);
        clearInvocations(mCallback);

        // Mock initial policy to fetch on boot completed
        when(mDevicePolicyManager.getResolvedDeviceWidePolicy(
                PolicyIdentifier.WIFI_NETWORK_SELECTION))
                .thenReturn(PolicyIdentifier.WIFI_NETWORK_SELECTION_MANAGED_ONLY);

        // Trigger boot completed
        mWifiDevicePolicyChangeManager.handleBootCompleted();
        mLooper.dispatchAll();

        // Verify callback receives the fetched policy (MANAGED_ONLY)
        verify(mCallback).onWifiSelectionPolicyUpdate(
                PolicyIdentifier.WIFI_NETWORK_SELECTION_MANAGED_ONLY);
    }

    @Test
    public void testPolicyChangeNoNotificationIfSameValue() {
        mWifiDevicePolicyChangeManager.handleBootCompleted();
        mWifiDevicePolicyChangeManager.registerDevicePolicyUpdateCallback(mCallback);
        verify(mDevicePolicyManager)
                .addResolvedDeviceWidePolicyCallback(
                        eq(PolicyIdentifier.WIFI_NETWORK_SELECTION),
                        any(Executor.class),
                        mDpmCallbackCaptor.capture());

        verify(mCallback)
                .onWifiSelectionPolicyUpdate(
                        PolicyIdentifier.WIFI_NETWORK_SELECTION_NO_RESTRICTION);
        clearInvocations(mCallback);

        // Trigger policy change to the same value
        ResolvedDeviceWidePolicyCallback<Integer> dpmCallback = mDpmCallbackCaptor.getValue();
        dpmCallback.onValueChanged(
                PolicyIdentifier.WIFI_NETWORK_SELECTION,
                PolicyIdentifier.WIFI_NETWORK_SELECTION_NO_RESTRICTION,
                PolicyIdentifier.WIFI_NETWORK_SELECTION_NO_RESTRICTION);
        mLooper.dispatchAll();

        // Verify callback is not called
        verify(mCallback, never()).onWifiSelectionPolicyUpdate(any());
    }

    @Test
    public void testPolicyChangeNullValueTreatedAsNoRestriction() {
        mWifiDevicePolicyChangeManager.handleBootCompleted();
        mWifiDevicePolicyChangeManager.registerDevicePolicyUpdateCallback(mCallback);
        verify(mDevicePolicyManager)
                .addResolvedDeviceWidePolicyCallback(
                        eq(PolicyIdentifier.WIFI_NETWORK_SELECTION),
                        any(Executor.class),
                        mDpmCallbackCaptor.capture());

        // First trigger change to MANAGED_WHEN_AVAILABLE
        ResolvedDeviceWidePolicyCallback<Integer> dpmCallback = mDpmCallbackCaptor.getValue();
        dpmCallback.onValueChanged(
                PolicyIdentifier.WIFI_NETWORK_SELECTION,
                PolicyIdentifier.WIFI_NETWORK_SELECTION_MANAGED_WHEN_AVAILABLE,
                PolicyIdentifier.WIFI_NETWORK_SELECTION_NO_RESTRICTION);
        mLooper.dispatchAll();
        verify(mCallback)
                .onWifiSelectionPolicyUpdate(
                        PolicyIdentifier.WIFI_NETWORK_SELECTION_MANAGED_WHEN_AVAILABLE);
        clearInvocations(mCallback);

        // Trigger change to null
        dpmCallback.onValueChanged(
                PolicyIdentifier.WIFI_NETWORK_SELECTION,
                null,
                PolicyIdentifier.WIFI_NETWORK_SELECTION_MANAGED_WHEN_AVAILABLE);
        mLooper.dispatchAll();

        // Verify it updates to WIFI_NETWORK_SELECTION_NO_RESTRICTION
        verify(mCallback)
                .onWifiSelectionPolicyUpdate(
                        PolicyIdentifier.WIFI_NETWORK_SELECTION_NO_RESTRICTION);
    }

    private static boolean isClassPresent(String className) {
        try {
            Class.forName(className);
            return true;
        } catch (ClassNotFoundException e) {
            return false;
        }
    }
}
