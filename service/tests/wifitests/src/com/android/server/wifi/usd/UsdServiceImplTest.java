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

package com.android.server.wifi.usd;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.verify;

import android.app.AlarmManager;
import android.content.Context;
import android.net.MacAddress;
import android.net.wifi.IBooleanListener;
import android.net.wifi.usd.Characteristics;
import android.net.wifi.usd.IPublishSessionCallback;
import android.net.wifi.usd.ISubscribeSessionCallback;
import android.net.wifi.usd.PublishConfig;
import android.net.wifi.usd.SubscribeConfig;
import android.os.IBinder;
import android.os.Process;
import android.os.RemoteException;

import androidx.test.filters.SmallTest;

import com.android.server.wifi.ActiveModeWarden;
import com.android.server.wifi.ClientModeManager;
import com.android.server.wifi.Clock;
import com.android.server.wifi.SupplicantStaIfaceHal;
import com.android.server.wifi.WifiBaseTest;
import com.android.server.wifi.WifiInjector;
import com.android.server.wifi.WifiNative;
import com.android.server.wifi.WifiThreadRunner;
import com.android.server.wifi.util.WifiPermissionsUtil;

import org.junit.Before;
import org.junit.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

/**
 * Unit tests for {@link UsdServiceImpl}.
 */
@SmallTest
public class UsdServiceImplTest extends WifiBaseTest {
    private static final int TEST_PUBLISH_ID = 1;
    private static final int TEST_SUBSCRIBE_ID = 2;

    private UsdServiceImpl mUsdServiceImpl;

    @Mock Context mContext;
    @Mock WifiInjector mWifiInjector;
    @Mock WifiNative mWifiNative;
    @Mock WifiPermissionsUtil mWifiPermissionsUtil;
    @Mock WifiThreadRunner mWifiThreadRunner;
    @Mock ActiveModeWarden mActiveModeWarden;
    @Mock ClientModeManager mClientModeManager;
    @Mock Clock mClock;
    @Mock AlarmManager mAlarmManager;

    @Mock IPublishSessionCallback mPublishSessionCallback;
    @Mock ISubscribeSessionCallback mSubscribeSessionCallback;
    @Mock IBooleanListener mBooleanListener;

    private SupplicantStaIfaceHal.UsdCapabilitiesInternal mUsdCapabilities;
    private UsdRequestManager.UsdNativeEventsCallback mUsdNativeEventsCallback;
    private static final String USD_INTERFACE_NAME = "wlan0";
    private final PublishConfig mPublishConfig =
            new PublishConfig.Builder("TestService").build();
    private final SubscribeConfig mSubscribeConfig =
            new SubscribeConfig.Builder("TestService").build();
    private final byte[] mSsi = new byte[]{1, 2};

    @Before
    public void setUp() throws Exception {
        MockitoAnnotations.openMocks(this);

        mUsdCapabilities = new SupplicantStaIfaceHal.UsdCapabilitiesInternal(true, true, 1024, 255,
                255, 1, 1, false);
        when(mWifiNative.getUsdCapabilities()).thenReturn(mUsdCapabilities);
        when(mWifiInjector.getWifiNative()).thenReturn(mWifiNative);
        when(mWifiInjector.getWifiPermissionsUtil()).thenReturn(mWifiPermissionsUtil);
        when(mWifiInjector.getWifiThreadRunner()).thenReturn(mWifiThreadRunner);
        when(mWifiInjector.getActiveModeWarden()).thenReturn(mActiveModeWarden);
        when(mActiveModeWarden.getPrimaryClientModeManager()).thenReturn(mClientModeManager);
        when(mClientModeManager.getInterfaceName()).thenReturn(USD_INTERFACE_NAME);
        when(mWifiInjector.getClock()).thenReturn(mClock);
        when(mWifiInjector.getAlarmManager()).thenReturn(mAlarmManager);
        when(mWifiPermissionsUtil.checkManageWifiNetworkSelectionPermission(anyInt()))
                .thenReturn(true);
        when(mWifiNative.startUsdPublish(eq(USD_INTERFACE_NAME), anyInt(), eq(mPublishConfig)))
                .thenReturn(true);
        when(mWifiNative.startUsdSubscribe(eq(USD_INTERFACE_NAME), anyInt(), eq(mSubscribeConfig)))
                .thenReturn(true);
        when(mPublishSessionCallback.asBinder()).thenReturn(mock(IBinder.class));
        when(mSubscribeSessionCallback.asBinder()).thenReturn(mock(IBinder.class));
        when(mBooleanListener.asBinder()).thenReturn(mock(IBinder.class));

        // Mock WifiThreadRunner to execute runnables immediately
        doAnswer(invocation -> {
            Runnable runnable = invocation.getArgument(0);
            runnable.run();
            return true;
        }).when(mWifiThreadRunner).post(any(Runnable.class));

        // Capture events callback
        doAnswer(invocation -> {
            mUsdNativeEventsCallback = invocation.getArgument(0);
            return null;
        }).when(mWifiNative).registerUsdEventsCallback(any());

        mUsdServiceImpl = new UsdServiceImpl(mContext);

        // Call start() to initialize dependencies
        mUsdServiceImpl.start(mWifiInjector);
    }

    @Test
    public void testGetCharacteristics_Success() {
        Characteristics result = mUsdServiceImpl.getCharacteristics();

        assertNotNull(result);
        assertEquals(mUsdCapabilities.maxNumSubscribeSessions,
                result.getMaxNumberOfSubscribeSessions());
        assertEquals(mUsdCapabilities.maxNumPublishSessions,
                result.getMaxNumberOfPublishSessions());
        verify(mWifiPermissionsUtil).checkManageWifiNetworkSelectionPermission(Process.myUid());
        verify(mWifiNative, atLeastOnce()).getUsdCapabilities();
    }

    @Test
    public void testGetCharacteristics_PermissionDenied() {
        when(mWifiPermissionsUtil.checkManageWifiNetworkSelectionPermission(anyInt()))
                .thenReturn(false);

        assertThrows(SecurityException.class, () -> mUsdServiceImpl.getCharacteristics());
        verify(mWifiPermissionsUtil).checkManageWifiNetworkSelectionPermission(Process.myUid());
    }

    @Test
    public void testPublish_Success() {
        mUsdServiceImpl.publish(mPublishConfig, mPublishSessionCallback);

        verify(mWifiPermissionsUtil).checkManageWifiNetworkSelectionPermission(Process.myUid());
        verify(mWifiNative).startUsdPublish(eq(USD_INTERFACE_NAME), anyInt(), eq(mPublishConfig));
    }

    @Test
    public void testPublish_NullConfig() {
        assertThrows(NullPointerException.class,
                () -> mUsdServiceImpl.publish(null, mPublishSessionCallback));
    }

    @Test
    public void testPublish_NullCallback() {
        assertThrows(NullPointerException.class,
                () -> mUsdServiceImpl.publish(mPublishConfig, null));
    }

    @Test
    public void testPublish_PermissionDenied() {
        when(mWifiPermissionsUtil.checkManageWifiNetworkSelectionPermission(anyInt()))
                .thenReturn(false);

        assertThrows(SecurityException.class,
                () -> mUsdServiceImpl.publish(mPublishConfig, mPublishSessionCallback));
        verify(mWifiNative, never()).startUsdPublish(any(), anyInt(), any());
    }

    @Test
    public void testSubscribe_Success() {
        mUsdServiceImpl.subscribe(mSubscribeConfig, mSubscribeSessionCallback);

        verify(mWifiPermissionsUtil).checkManageWifiNetworkSelectionPermission(Process.myUid());
        verify(mWifiNative).startUsdSubscribe(eq(USD_INTERFACE_NAME), anyInt(),
                eq(mSubscribeConfig));
    }

    @Test
    public void testSubscribe_PermissionDenied() {
        when(mWifiPermissionsUtil.checkManageWifiNetworkSelectionPermission(anyInt()))
                .thenReturn(false);

        assertThrows(SecurityException.class,
                () -> mUsdServiceImpl.subscribe(mSubscribeConfig, mSubscribeSessionCallback));
        verify(mWifiNative, never()).startUsdSubscribe(any(), anyInt(), any());
    }

    @Test
    public void testSendMessage_Success() throws RemoteException {
        // 1. Subscribe
        mUsdServiceImpl.subscribe(mSubscribeConfig, mSubscribeSessionCallback);

        ArgumentCaptor<Integer> cmdIdCaptor = ArgumentCaptor.forClass(Integer.class);
        verify(mWifiNative).startUsdSubscribe(eq(USD_INTERFACE_NAME), cmdIdCaptor.capture(),
                eq(mSubscribeConfig));
        int cmdId = cmdIdCaptor.getValue();

        // 2. Trigger subscribe started
        mUsdNativeEventsCallback.onUsdSubscribeStarted(cmdId, TEST_SUBSCRIBE_ID);
        verify(mSubscribeSessionCallback).onSubscribeStarted(TEST_SUBSCRIBE_ID);

        // 3. Discover peer
        MacAddress peerMac = MacAddress.fromString("11:22:33:44:55:66");
        UsdRequestManager.UsdHalDiscoveryInfo discoveryInfo =
                new UsdRequestManager.UsdHalDiscoveryInfo(
                        TEST_SUBSCRIBE_ID, 3003, peerMac, mSsi, 0, false, null, null, null);
        mUsdNativeEventsCallback.onUsdServiceDiscovered(discoveryInfo);

        ArgumentCaptor<Integer> peerIdCaptor = ArgumentCaptor.forClass(Integer.class);
        verify(mSubscribeSessionCallback).onSubscribeDiscovered(peerIdCaptor.capture(),
                any(), anyInt(), anyBoolean(), any(), any());
        int peerId = peerIdCaptor.getValue();

        // 4. Send message
        when(mWifiNative.sendUsdMessage(eq(USD_INTERFACE_NAME), eq(TEST_SUBSCRIBE_ID), eq(3003),
                eq(peerMac), eq(mSsi))).thenReturn(true);

        mUsdServiceImpl.sendMessage(TEST_SUBSCRIBE_ID, peerId, mSsi, mBooleanListener);

        // 5. Verify
        verify(mWifiNative).sendUsdMessage(
                USD_INTERFACE_NAME, TEST_SUBSCRIBE_ID, 3003, peerMac, mSsi);
        verify(mBooleanListener).onResult(true);
    }

    @Test
    public void testSendMessage_PermissionDenied() {
        when(mWifiPermissionsUtil.checkManageWifiNetworkSelectionPermission(anyInt()))
                .thenReturn(false);

        assertThrows(SecurityException.class,
                () -> mUsdServiceImpl.sendMessage(1, 2, mSsi, mBooleanListener));
        verify(mWifiNative, never()).sendUsdMessage(any(), anyInt(), anyInt(), any(), any());
    }

    @Test
    public void testCancelSubscribe_Success() throws RemoteException {
        // Start subscribe
        mUsdServiceImpl.subscribe(mSubscribeConfig, mSubscribeSessionCallback);

        ArgumentCaptor<Integer> cmdIdCaptor = ArgumentCaptor.forClass(Integer.class);
        verify(mWifiNative).startUsdSubscribe(eq(USD_INTERFACE_NAME), cmdIdCaptor.capture(),
                eq(mSubscribeConfig));
        int cmdId = cmdIdCaptor.getValue();
        mUsdNativeEventsCallback.onUsdSubscribeStarted(cmdId, TEST_SUBSCRIBE_ID);

        // Cancel
        mUsdServiceImpl.cancelSubscribe(TEST_SUBSCRIBE_ID);
        verify(mWifiNative).cancelUsdSubscribe(USD_INTERFACE_NAME, TEST_SUBSCRIBE_ID);
    }

    @Test
    public void testCancelSubscribe_PermissionDenied() {
        when(mWifiPermissionsUtil.checkManageWifiNetworkSelectionPermission(anyInt()))
                .thenReturn(false);

        assertThrows(SecurityException.class, () -> mUsdServiceImpl.cancelSubscribe(1));
        verify(mWifiNative, never()).cancelUsdSubscribe(any(), anyInt());
    }

    @Test
    public void testCancelPublish_Success() throws RemoteException {
        // Start publish
        mUsdServiceImpl.publish(mPublishConfig, mPublishSessionCallback);

        ArgumentCaptor<Integer> cmdIdCaptor = ArgumentCaptor.forClass(Integer.class);
        verify(mWifiNative).startUsdPublish(eq(USD_INTERFACE_NAME), cmdIdCaptor.capture(),
                eq(mPublishConfig));
        int cmdId = cmdIdCaptor.getValue();
        mUsdNativeEventsCallback.onUsdPublishStarted(cmdId, TEST_PUBLISH_ID);

        // Cancel
        mUsdServiceImpl.cancelPublish(TEST_PUBLISH_ID);
        verify(mWifiNative).cancelUsdPublish(USD_INTERFACE_NAME, TEST_PUBLISH_ID);
    }

    @Test
    public void testCancelPublish_PermissionDenied() {
        when(mWifiPermissionsUtil.checkManageWifiNetworkSelectionPermission(anyInt()))
                .thenReturn(false);

        assertThrows(SecurityException.class, () -> mUsdServiceImpl.cancelPublish(1));
        verify(mWifiNative, never()).cancelUsdPublish(any(), anyInt());
    }

    @Test
    public void testUpdatePublish_Success() {
        // Start publish
        mUsdServiceImpl.publish(mPublishConfig, mPublishSessionCallback);

        ArgumentCaptor<Integer> cmdIdCaptor = ArgumentCaptor.forClass(Integer.class);
        verify(mWifiNative).startUsdPublish(eq(USD_INTERFACE_NAME), cmdIdCaptor.capture(),
                eq(mPublishConfig));
        int cmdId = cmdIdCaptor.getValue();

        mUsdNativeEventsCallback.onUsdPublishStarted(cmdId, TEST_PUBLISH_ID);

        // Update
        mUsdServiceImpl.updatePublish(TEST_PUBLISH_ID, mSsi);
        verify(mWifiNative).updateUsdPublish(USD_INTERFACE_NAME, TEST_PUBLISH_ID, mSsi);
    }

    @Test
    public void testUpdatePublish_PermissionDenied() {
        when(mWifiPermissionsUtil.checkManageWifiNetworkSelectionPermission(anyInt()))
                .thenReturn(false);

        assertThrows(SecurityException.class, () -> mUsdServiceImpl.updatePublish(1, mSsi));
        verify(mWifiNative, never()).updateUsdPublish(any(), anyInt(), any());
    }

    @Test
    public void testRegisterPublisherStatusListener_Success() throws RemoteException {
        mUsdServiceImpl.registerPublisherStatusListener(mBooleanListener);
        verify(mBooleanListener).onResult(true);
    }

    @Test
    public void testRegisterPublisherStatusListener_PermissionDenied() {
        when(mWifiPermissionsUtil.checkManageWifiNetworkSelectionPermission(anyInt()))
                .thenReturn(false);

        assertThrows(SecurityException.class,
                () -> mUsdServiceImpl.registerPublisherStatusListener(mBooleanListener));
    }

    @Test
    public void testUnregisterPublisherStatusListener_Success() {
        mUsdServiceImpl.unregisterPublisherStatusListener(mBooleanListener);
        verify(mWifiPermissionsUtil).checkManageWifiNetworkSelectionPermission(Process.myUid());
    }

    @Test
    public void testUnregisterPublisherStatusListener_PermissionDenied() {
        when(mWifiPermissionsUtil.checkManageWifiNetworkSelectionPermission(anyInt()))
                .thenReturn(false);

        assertThrows(SecurityException.class,
                () -> mUsdServiceImpl.unregisterPublisherStatusListener(mBooleanListener));
    }

    @Test
    public void testRegisterSubscriberStatusListener_Success() throws RemoteException {
        mUsdServiceImpl.registerSubscriberStatusListener(mBooleanListener);
        verify(mBooleanListener).onResult(true);
    }

    @Test
    public void testRegisterSubscriberStatusListener_PermissionDenied() {
        when(mWifiPermissionsUtil.checkManageWifiNetworkSelectionPermission(anyInt()))
                .thenReturn(false);

        assertThrows(SecurityException.class,
                () -> mUsdServiceImpl.registerSubscriberStatusListener(mBooleanListener));
    }

    @Test
    public void testUnregisterSubscriberStatusListener_Success() {
        mUsdServiceImpl.unregisterSubscriberStatusListener(mBooleanListener);
        verify(mWifiPermissionsUtil).checkManageWifiNetworkSelectionPermission(Process.myUid());
    }

    @Test
    public void testUnregisterSubscriberStatusListener_PermissionDenied() {
        when(mWifiPermissionsUtil.checkManageWifiNetworkSelectionPermission(anyInt()))
                .thenReturn(false);

        assertThrows(SecurityException.class,
                () -> mUsdServiceImpl.unregisterSubscriberStatusListener(mBooleanListener));
    }
}
