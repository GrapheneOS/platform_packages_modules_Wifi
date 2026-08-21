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

package com.android.server.wifi.aware;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import android.net.wifi.aware.AwarePairingConfig;
import android.net.wifi.aware.IdentityChangedListener;
import android.net.wifi.aware.WifiAwareChannelInfo;
import android.net.wifi.rtt.RangingResult;
import android.util.SparseArray;

import androidx.test.filters.SmallTest;

import com.android.modules.utils.BasicShellCommandHandler;
import com.android.server.wifi.WifiBaseTest;
import com.android.server.wifi.hal.WifiNanIface.NanClusterEventType;
import com.android.server.wifi.hal.WifiNanIface.NanStatusCode;

import org.json.JSONObject;
import org.junit.Before;
import org.junit.Test;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

import java.io.PrintWriter;
import java.io.StringWriter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/**
 * Unit test harness for WifiAwareNativeCallback class.
 */
@SmallTest
public class WifiAwareNativeCallbackTest extends WifiBaseTest {
    private WifiAwareNativeCallback mDut;
    @Mock private WifiAwareStateManager mWifiAwareStateManager;

    @Before
    public void setUp() throws Exception {
        MockitoAnnotations.initMocks(this);
        mDut = new WifiAwareNativeCallback(mWifiAwareStateManager);
    }

    @Test
    public void testForwardCallbacks() {
        mDut.notifyDisableResponse((short) 1, 0);
        verify(mWifiAwareStateManager).onDisableResponse((short) 1, 0);

        mDut.eventDisabled(0);
        verify(mWifiAwareStateManager).onAwareDownNotification(0);

        mDut.notifyScheduleUpdated((short) 10, NanStatusCode.SUCCESS);
        verify(mWifiAwareStateManager).onSetScheduleResponse((short) 10, NanStatusCode.SUCCESS);
    }

    @Test
    public void testThreadSafetyCallbackCounter() throws Exception {
        int numThreads = 10;
        int numIterations = 1000;
        ExecutorService executor = Executors.newFixedThreadPool(numThreads);
        CountDownLatch latch = new CountDownLatch(numThreads);

        for (int i = 0; i < numThreads; i++) {
            executor.submit(() -> {
                try {
                    for (int j = 0; j < numIterations; j++) {
                        mDut.eventDisabled(0);
                    }
                } finally {
                    latch.countDown();
                }
            });
        }

        assertTrue(latch.await(5, TimeUnit.SECONDS));
        executor.shutdown();

        java.lang.reflect.Field field = WifiAwareNativeCallback.class
                .getDeclaredField("mCallbackCounter");
        field.setAccessible(true);
        android.util.SparseIntArray counter = (android.util.SparseIntArray) field.get(mDut);

        // CB_EV_DISABLED is 1
        assertEquals(numThreads * numIterations, counter.get(1));
    }

    @Test
    public void testThreadSafetyChannelInfo() throws Exception {
        int numThreads = 10;
        int numIterations = 100;
        ExecutorService executor = Executors.newFixedThreadPool(numThreads);
        CountDownLatch latch = new CountDownLatch(numThreads);

        for (int i = 0; i < numThreads; i++) {
            final int threadId = i;
            executor.submit(() -> {
                try {
                    for (int j = 0; j < numIterations; j++) {
                        int ndpId = threadId * numIterations + j;
                        List<WifiAwareChannelInfo> channels = new ArrayList<>();
                        channels.add(new WifiAwareChannelInfo(2412 + ndpId, 0, 1));
                        mDut.eventDataPathConfirm(0, ndpId, true, new byte[6], new byte[0],
                                channels, null);
                        mDut.eventDataPathTerminated(ndpId);
                    }
                } finally {
                    latch.countDown();
                }
            });
        }

        assertTrue(latch.await(5, TimeUnit.SECONDS));
        executor.shutdown();

        java.lang.reflect.Field field = WifiAwareNativeCallback.class
                .getDeclaredField("mChannelInfoPerNdp");
        field.setAccessible(true);
        SparseArray<List<WifiAwareChannelInfo>> channelInfo =
                (SparseArray<List<WifiAwareChannelInfo>>) field.get(mDut);

        assertEquals(0, channelInfo.size());
    }

    @Test
    public void testNotifyCapabilitiesResponse() {
        Capabilities capabilities = new Capabilities();
        mDut.notifyCapabilitiesResponse((short) 12, capabilities);
        verify(mWifiAwareStateManager).onCapabilitiesUpdateResponse((short) 12, capabilities);
    }

    @Test
    public void testNotifyRangingResults() {
        ArrayList<RangingResult> rangingResults = new ArrayList<>();
        mDut.notifyRangingResults(rangingResults, (byte) 3);
        verify(mWifiAwareStateManager).onRangingResults(rangingResults, (byte) 3);
    }

    @Test
    public void testNotifyEnableResponseSuccess() {
        mDut.notifyEnableResponse((short) 15, NanStatusCode.SUCCESS);
        verify(mWifiAwareStateManager).onConfigSuccessResponse((short) 15);
    }

    @Test
    public void testNotifyEnableResponseAlreadyEnabled() {
        mDut.notifyEnableResponse((short) 15, NanStatusCode.ALREADY_ENABLED);
        verify(mWifiAwareStateManager).onConfigSuccessResponse((short) 15);
    }

    @Test
    public void testNotifyEnableResponseFail() {
        mDut.notifyEnableResponse((short) 15, NanStatusCode.INTERNAL_FAILURE);
        verify(mWifiAwareStateManager).onConfigFailedResponse(
                (short) 15, NanStatusCode.INTERNAL_FAILURE);
    }

    @Test
    public void testNotifyConfigResponseSuccess() {
        mDut.notifyConfigResponse((short) 18, NanStatusCode.SUCCESS);
        verify(mWifiAwareStateManager).onConfigSuccessResponse((short) 18);
    }

    @Test
    public void testNotifyConfigResponseFail() {
        mDut.notifyConfigResponse((short) 18, NanStatusCode.INTERNAL_FAILURE);
        verify(mWifiAwareStateManager).onConfigFailedResponse(
                (short) 18, NanStatusCode.INTERNAL_FAILURE);
    }

    @Test
    public void testNotifyDisableResponse() {
        mDut.notifyDisableResponse((short) 21, NanStatusCode.SUCCESS);
        verify(mWifiAwareStateManager).onDisableResponse((short) 21, NanStatusCode.SUCCESS);
    }

    @Test
    public void testNotifyStartPublishResponseSuccess() {
        mDut.notifyStartPublishResponse((short) 24, NanStatusCode.SUCCESS, (byte) 4);
        verify(mWifiAwareStateManager).onSessionConfigSuccessResponse((short) 24, true, (byte) 4);
    }

    @Test
    public void testNotifyStartPublishResponseFail() {
        mDut.notifyStartPublishResponse((short) 24, NanStatusCode.INTERNAL_FAILURE, (byte) 4);
        verify(mWifiAwareStateManager).onSessionConfigFailResponse(
                (short) 24, true, NanStatusCode.INTERNAL_FAILURE);
    }

    @Test
    public void testNotifyStartSubscribeResponseSuccess() {
        mDut.notifyStartSubscribeResponse((short) 27, NanStatusCode.SUCCESS, (byte) 5);
        verify(mWifiAwareStateManager).onSessionConfigSuccessResponse((short) 27, false, (byte) 5);
    }

    @Test
    public void testNotifyStartSubscribeResponseFail() {
        mDut.notifyStartSubscribeResponse((short) 27, NanStatusCode.INTERNAL_FAILURE, (byte) 5);
        verify(mWifiAwareStateManager).onSessionConfigFailResponse(
                (short) 27, false, NanStatusCode.INTERNAL_FAILURE);
    }

    @Test
    public void testNotifyTransmitFollowupResponseSuccess() {
        mDut.notifyTransmitFollowupResponse((short) 30, NanStatusCode.SUCCESS);
        verify(mWifiAwareStateManager).onMessageSendQueuedSuccessResponse((short) 30);
    }

    @Test
    public void testNotifyTransmitFollowupResponseFail() {
        mDut.notifyTransmitFollowupResponse((short) 30, NanStatusCode.INTERNAL_FAILURE);
        verify(mWifiAwareStateManager).onMessageSendQueuedFailResponse(
                (short) 30, NanStatusCode.INTERNAL_FAILURE);
    }

    @Test
    public void testNotifyCreateDataInterfaceResponseSuccess() {
        mDut.notifyCreateDataInterfaceResponse((short) 33, NanStatusCode.SUCCESS);
        verify(mWifiAwareStateManager).onCreateDataPathInterfaceResponse(
                (short) 33, true, NanStatusCode.SUCCESS);
    }

    @Test
    public void testNotifyCreateDataInterfaceResponseFail() {
        mDut.notifyCreateDataInterfaceResponse((short) 33, NanStatusCode.INTERNAL_FAILURE);
        verify(mWifiAwareStateManager).onCreateDataPathInterfaceResponse(
                (short) 33, false, NanStatusCode.INTERNAL_FAILURE);
    }

    @Test
    public void testNotifyDeleteDataInterfaceResponseSuccess() {
        mDut.notifyDeleteDataInterfaceResponse((short) 36, NanStatusCode.SUCCESS);
        verify(mWifiAwareStateManager).onDeleteDataPathInterfaceResponse(
                (short) 36, true, NanStatusCode.SUCCESS);
    }

    @Test
    public void testNotifyDeleteDataInterfaceResponseFail() {
        mDut.notifyDeleteDataInterfaceResponse((short) 36, NanStatusCode.INTERNAL_FAILURE);
        verify(mWifiAwareStateManager).onDeleteDataPathInterfaceResponse(
                (short) 36, false, NanStatusCode.INTERNAL_FAILURE);
    }

    @Test
    public void testNotifyInitiateDataPathResponseSuccess() {
        mDut.notifyInitiateDataPathResponse((short) 39, NanStatusCode.SUCCESS, 88);
        verify(mWifiAwareStateManager).onInitiateDataPathResponseSuccess((short) 39, 88);
    }

    @Test
    public void testNotifyInitiateDataPathResponseFail() {
        mDut.notifyInitiateDataPathResponse((short) 39, NanStatusCode.INTERNAL_FAILURE, 88);
        verify(mWifiAwareStateManager).onInitiateDataPathResponseFail(
                (short) 39, NanStatusCode.INTERNAL_FAILURE);
    }

    @Test
    public void testNotifyRespondToDataPathIndicationResponseSuccess() {
        mDut.notifyRespondToDataPathIndicationResponse((short) 42, NanStatusCode.SUCCESS);
        verify(mWifiAwareStateManager).onRespondToDataPathSetupRequestResponse(
                (short) 42, true, NanStatusCode.SUCCESS);
    }

    @Test
    public void testNotifyRespondToDataPathIndicationResponseFail() {
        mDut.notifyRespondToDataPathIndicationResponse((short) 42, NanStatusCode.INTERNAL_FAILURE);
        verify(mWifiAwareStateManager).onRespondToDataPathSetupRequestResponse(
                (short) 42, false, NanStatusCode.INTERNAL_FAILURE);
    }

    @Test
    public void testNotifyTerminateDataPathResponseSuccess() {
        mDut.notifyTerminateDataPathResponse((short) 45, NanStatusCode.SUCCESS);
        verify(mWifiAwareStateManager).onEndDataPathResponse(
                (short) 45, true, NanStatusCode.SUCCESS);
    }

    @Test
    public void testNotifyTerminateDataPathResponseFail() {
        mDut.notifyTerminateDataPathResponse((short) 45, NanStatusCode.INTERNAL_FAILURE);
        verify(mWifiAwareStateManager).onEndDataPathResponse(
                (short) 45, false, NanStatusCode.INTERNAL_FAILURE);
    }

    @Test
    public void testNotifyInitiatePairingResponseSuccess() {
        mDut.notifyInitiatePairingResponse((short) 48, NanStatusCode.SUCCESS, 99);
        verify(mWifiAwareStateManager).onInitiatePairingResponseSuccess((short) 48, 99);
    }

    @Test
    public void testNotifyInitiatePairingResponseFail() {
        mDut.notifyInitiatePairingResponse((short) 48, NanStatusCode.INTERNAL_FAILURE, 99);
        verify(mWifiAwareStateManager).onInitiatePairingResponseFail(
                (short) 48, NanStatusCode.INTERNAL_FAILURE);
    }

    @Test
    public void testNotifyRespondToPairingIndicationResponseSuccess() {
        mDut.notifyRespondToPairingIndicationResponse((short) 51, NanStatusCode.SUCCESS);
        verify(mWifiAwareStateManager).onRespondToPairingIndicationResponseSuccess((short) 51);
    }

    @Test
    public void testNotifyRespondToPairingIndicationResponseFail() {
        mDut.notifyRespondToPairingIndicationResponse((short) 51, NanStatusCode.INTERNAL_FAILURE);
        verify(mWifiAwareStateManager).onRespondToPairingIndicationResponseFail(
                (short) 51, NanStatusCode.INTERNAL_FAILURE);
    }

    @Test
    public void testNotifyInitiateBootstrappingResponseSuccess() {
        mDut.notifyInitiateBootstrappingResponse((short) 54, NanStatusCode.SUCCESS, 101);
        verify(mWifiAwareStateManager).onInitiateBootStrappingResponseSuccess((short) 54, 101);
    }

    @Test
    public void testNotifyInitiateBootstrappingResponseFail() {
        mDut.notifyInitiateBootstrappingResponse((short) 54, NanStatusCode.INTERNAL_FAILURE, 101);
        verify(mWifiAwareStateManager).onInitiateBootStrappingResponseFail(
                (short) 54, NanStatusCode.INTERNAL_FAILURE);
    }

    @Test
    public void testNotifyRespondToBootstrappingIndicationResponseSuccess() {
        mDut.notifyRespondToBootstrappingIndicationResponse((short) 57, NanStatusCode.SUCCESS);
        verify(mWifiAwareStateManager).onRespondToBootstrappingIndicationResponseSuccess(
                (short) 57);
    }

    @Test
    public void testNotifyRespondToBootstrappingIndicationResponseFail() {
        mDut.notifyRespondToBootstrappingIndicationResponse(
                (short) 57, NanStatusCode.INTERNAL_FAILURE);
        verify(mWifiAwareStateManager).onRespondToBootstrappingIndicationResponseFail(
                (short) 57, NanStatusCode.INTERNAL_FAILURE);
    }

    @Test
    public void testNotifySuspendResponse() {
        mDut.notifySuspendResponse((short) 60, NanStatusCode.SUCCESS);
        verify(mWifiAwareStateManager).onSuspendResponse((short) 60, NanStatusCode.SUCCESS);
    }

    @Test
    public void testNotifyResumeResponse() {
        mDut.notifyResumeResponse((short) 63, NanStatusCode.SUCCESS);
        verify(mWifiAwareStateManager).onResumeResponse((short) 63, NanStatusCode.SUCCESS);
    }

    @Test
    public void testNotifyTerminatePairingResponseSuccess() {
        mDut.notifyTerminatePairingResponse((short) 66, NanStatusCode.SUCCESS);
        verify(mWifiAwareStateManager).onEndPairingResponse(
                (short) 66, true, NanStatusCode.SUCCESS);
    }

    @Test
    public void testNotifyTerminatePairingResponseFail() {
        mDut.notifyTerminatePairingResponse((short) 66, NanStatusCode.INTERNAL_FAILURE);
        verify(mWifiAwareStateManager).onEndPairingResponse(
                (short) 66, false, NanStatusCode.INTERNAL_FAILURE);
    }

    @Test
    public void testEventClusterEventMacChanged() {
        byte[] addr = new byte[] {0x11, 0x22, 0x33, 0x44, 0x55, 0x66};
        mDut.eventClusterEvent(NanClusterEventType.DISCOVERY_MAC_ADDRESS_CHANGED, addr);
        verify(mWifiAwareStateManager).onInterfaceAddressChangeNotification(addr);
    }

    @Test
    public void testEventClusterEventStarted() {
        byte[] addr = new byte[] {0x11, 0x22, 0x33, 0x44, 0x55, 0x66};
        mDut.eventClusterEvent(NanClusterEventType.STARTED_CLUSTER, addr);
        verify(mWifiAwareStateManager).onClusterChangeNotification(
                IdentityChangedListener.CLUSTER_CHANGE_EVENT_STARTED, addr);
    }

    @Test
    public void testEventClusterEventJoined() {
        byte[] addr = new byte[] {0x11, 0x22, 0x33, 0x44, 0x55, 0x66};
        mDut.eventClusterEvent(NanClusterEventType.JOINED_CLUSTER, addr);
        verify(mWifiAwareStateManager).onClusterChangeNotification(
                IdentityChangedListener.CLUSTER_CHANGE_EVENT_JOINED, addr);
    }

    @Test
    public void testEventClusterEventInvalid() {
        byte[] addr = new byte[] {0x11, 0x22, 0x33, 0x44, 0x55, 0x66};
        mDut.eventClusterEvent(999, addr);
        verifyNoMoreInteractions(mWifiAwareStateManager);
    }

    @Test
    public void testEventDisabled() {
        mDut.eventDisabled(NanStatusCode.INTERNAL_FAILURE);
        verify(mWifiAwareStateManager).onAwareDownNotification(NanStatusCode.INTERNAL_FAILURE);
    }

    @Test
    public void testEventPublishTerminated() {
        mDut.eventPublishTerminated((byte) 6, NanStatusCode.SUCCESS);
        verify(mWifiAwareStateManager).onSessionTerminatedNotification(
                (byte) 6, NanStatusCode.SUCCESS, true);
    }

    @Test
    public void testEventSubscribeTerminated() {
        mDut.eventSubscribeTerminated((byte) 7, NanStatusCode.SUCCESS);
        verify(mWifiAwareStateManager).onSessionTerminatedNotification(
                (byte) 7, NanStatusCode.SUCCESS, false);
    }

    @Test
    public void testEventMatch() {
        byte[] addr = new byte[] {1, 2, 3};
        byte[] ssi = new byte[] {4, 5};
        byte[] matchFilter = new byte[] {6};
        byte[] scid = new byte[] {7};
        byte[] nonce = new byte[] {8};
        byte[] tag = new byte[] {9};
        AwarePairingConfig pairingConfig = new AwarePairingConfig.Builder().build();

        mDut.eventMatch((byte) 8, 1234, addr, ssi, matchFilter, 2, 1500, scid, 1, nonce, tag,
                pairingConfig, null);
        verify(mWifiAwareStateManager).onMatchNotification((byte) 8, 1234, addr, ssi, matchFilter,
                2, 1500, scid, 1, nonce, tag, pairingConfig, null);
    }

    @Test
    public void testEventMatchExpired() {
        mDut.eventMatchExpired((byte) 9, 5678);
        verify(mWifiAwareStateManager).onMatchExpiredNotification((byte) 9, 5678);
    }

    @Test
    public void testEventFollowupReceived() {
        byte[] addr = new byte[] {1, 2};
        byte[] ssi = new byte[] {3, 4};
        mDut.eventFollowupReceived((byte) 10, 999, addr, ssi);
        verify(mWifiAwareStateManager).onMessageReceivedNotification((byte) 10, 999, addr, ssi);
    }

    @Test
    public void testEventTransmitFollowupSuccess() {
        mDut.eventTransmitFollowup((short) 72, NanStatusCode.SUCCESS);
        verify(mWifiAwareStateManager).onMessageSendSuccessNotification((short) 72);
    }

    @Test
    public void testEventTransmitFollowupFail() {
        mDut.eventTransmitFollowup((short) 72, NanStatusCode.INTERNAL_FAILURE);
        verify(mWifiAwareStateManager).onMessageSendFailNotification(
                (short) 72, NanStatusCode.INTERNAL_FAILURE);
    }

    @Test
    public void testEventDataPathRequest() {
        byte[] peerMac = new byte[] {1, 2, 3};
        byte[] appInfo = new byte[] {4, 5};
        byte[] initMac = new byte[] {6, 7};
        mDut.eventDataPathRequest((byte) 11, peerMac, 34, appInfo, initMac, null);
        verify(mWifiAwareStateManager).onDataPathRequestNotification(
                (byte) 11, peerMac, 34, appInfo, initMac, null);
    }

    @Test
    public void testEventDataPathConfirm() {
        byte[] peerMac = new byte[] {1, 2, 3};
        byte[] appInfo = new byte[] {4, 5};
        List<WifiAwareChannelInfo> channels = new ArrayList<>();
        mDut.eventDataPathConfirm(NanStatusCode.SUCCESS, 35, true, peerMac, appInfo,
                channels, null);
        verify(mWifiAwareStateManager).onDataPathConfirmNotification(
                35, peerMac, true, NanStatusCode.SUCCESS, appInfo, channels, null);
    }

    @Test
    public void testEventDataPathScheduleUpdate() {
        byte[] peerMac = new byte[] {1, 2, 3};
        ArrayList<Integer> ndpIds = new ArrayList<>();
        ndpIds.add(36);
        List<WifiAwareChannelInfo> channels = new ArrayList<>();
        mDut.eventDataPathScheduleUpdate(peerMac, ndpIds, channels);
        verify(mWifiAwareStateManager).onDataPathScheduleUpdateNotification(
                peerMac, ndpIds, channels);
    }

    @Test
    public void testEventDataPathTerminated() {
        mDut.eventDataPathTerminated(37);
        verify(mWifiAwareStateManager).onDataPathEndNotification(37);
    }

    @Test
    public void testEventPairingRequest() {
        byte[] peerMac = new byte[] {1, 2};
        byte[] nonce = new byte[] {3, 4};
        byte[] tag = new byte[] {5, 6};
        mDut.eventPairingRequest(12, 1001, peerMac, 38, 2, true, nonce, tag);
        verify(mWifiAwareStateManager).onPairingRequestNotification(
                12, 1001, peerMac, 38, 2, true, nonce, tag);
    }

    @Test
    public void testEventPairingConfirm() {
        mDut.eventPairingConfirm(39, true, NanStatusCode.SUCCESS, 1, false);
        verify(mWifiAwareStateManager).onPairingConfirmNotification(
                39, true, NanStatusCode.SUCCESS, 1, false);
    }

    @Test
    public void testEventBootstrappingRequest() {
        byte[] peerMac = new byte[] {1, 2};
        byte[] ssi = new byte[] {3, 4};
        mDut.eventBootstrappingRequest(13, 1002, peerMac, 40, 4, ssi);
        verify(mWifiAwareStateManager).onBootstrappingRequestNotification(
                13, 1002, peerMac, 40, 4, ssi);
    }

    @Test
    public void testEventBootstrappingConfirm() {
        byte[] cookie = new byte[] {1, 2};
        byte[] peerMac = new byte[] {3, 4};
        mDut.eventBootstrappingConfirm(14, 41, 1, NanStatusCode.SUCCESS, 30, 2, cookie, peerMac);
        verify(mWifiAwareStateManager).onBootstrappingConfirmNotification(
                14, 41, 1, NanStatusCode.SUCCESS, 30, 2, cookie, peerMac);
    }

    @Test
    public void testEventSuspensionModeChanged() {
        mDut.eventSuspensionModeChanged(true);
        verify(mWifiAwareStateManager).onSuspensionModeChangedNotification(true);
    }

    @Test
    public void testEventPairingSecurityAssociationReceived() {
        PairingConfigManager.PairingSecurityAssociationInfo npksa =
                mock(PairingConfigManager.PairingSecurityAssociationInfo.class);
        mDut.eventPairingSecurityAssociationReceived(42, npksa);
        verify(mWifiAwareStateManager).onPairingSecurityAssociationReceived(42, npksa);
    }

    @Test
    public void testShellCommandGetCbCount() throws Exception {
        BasicShellCommandHandler parentShell = mock(BasicShellCommandHandler.class);
        StringWriter outStringWriter = new StringWriter();
        PrintWriter outPrintWriter = new PrintWriter(outStringWriter);
        StringWriter errStringWriter = new StringWriter();
        PrintWriter errPrintWriter = new PrintWriter(errStringWriter);
        when(parentShell.getOutPrintWriter()).thenReturn(outPrintWriter);
        when(parentShell.getErrPrintWriter()).thenReturn(errPrintWriter);

        when(parentShell.getNextArgRequired()).thenReturn("get_cb_count");
        when(parentShell.getNextOption()).thenReturn(null);

        // trigger a callback to increment count
        mDut.eventDisabled(NanStatusCode.INTERNAL_FAILURE);

        int result = mDut.onCommand(parentShell);
        assertEquals(0, result);

        JSONObject j = new JSONObject(outStringWriter.toString().trim());
        // CB_EV_DISABLED is 1
        assertEquals(1, j.getInt("1"));
    }

    @Test
    public void testShellCommandGetCbCountReset() throws Exception {
        BasicShellCommandHandler parentShell = mock(BasicShellCommandHandler.class);
        StringWriter outStringWriter = new StringWriter();
        PrintWriter outPrintWriter = new PrintWriter(outStringWriter);
        StringWriter errStringWriter = new StringWriter();
        PrintWriter errPrintWriter = new PrintWriter(errStringWriter);
        when(parentShell.getOutPrintWriter()).thenReturn(outPrintWriter);
        when(parentShell.getErrPrintWriter()).thenReturn(errPrintWriter);

        when(parentShell.getNextArgRequired()).thenReturn("get_cb_count");
        when(parentShell.getNextOption()).thenReturn("--reset");

        // trigger a callback to increment count
        mDut.eventDisabled(NanStatusCode.INTERNAL_FAILURE);

        int result = mDut.onCommand(parentShell);
        assertEquals(0, result);

        JSONObject j = new JSONObject(outStringWriter.toString().trim());
        assertEquals(1, j.getInt("1"));

        // count should be reset
        outStringWriter.getBuffer().setLength(0);
        when(parentShell.getNextOption()).thenReturn(null);
        result = mDut.onCommand(parentShell);
        assertEquals(0, result);
        JSONObject j2 = new JSONObject(outStringWriter.toString().trim());
        assertTrue(j2.length() == 0);
    }

    @Test
    public void testShellCommandGetChannelInfo() throws Exception {
        BasicShellCommandHandler parentShell = mock(BasicShellCommandHandler.class);
        StringWriter outStringWriter = new StringWriter();
        PrintWriter outPrintWriter = new PrintWriter(outStringWriter);
        StringWriter errStringWriter = new StringWriter();
        PrintWriter errPrintWriter = new PrintWriter(errStringWriter);
        when(parentShell.getOutPrintWriter()).thenReturn(outPrintWriter);
        when(parentShell.getErrPrintWriter()).thenReturn(errPrintWriter);

        when(parentShell.getNextArgRequired()).thenReturn("get_channel_info");
        when(parentShell.getNextOption()).thenReturn(null);

        // trigger a callback that adds channel info
        byte[] peerMac = new byte[] {1, 2, 3};
        byte[] appInfo = new byte[] {4, 5};
        WifiAwareChannelInfo channelInfo = mock(WifiAwareChannelInfo.class);
        when(channelInfo.getChannelFrequencyMhz()).thenReturn(5180);
        when(channelInfo.getChannelBandwidth()).thenReturn(1);
        when(channelInfo.getSpatialStreamCount()).thenReturn(2);
        List<WifiAwareChannelInfo> channels = Collections.singletonList(channelInfo);
        mDut.eventDataPathConfirm(NanStatusCode.SUCCESS, 88, true, peerMac, appInfo,
                channels, null);

        int result = mDut.onCommand(parentShell);
        assertEquals(0, result);

        JSONObject j = new JSONObject(outStringWriter.toString().trim());
        JSONObject channelObj = j.getJSONArray("88").getJSONObject(0);
        assertEquals(5180, channelObj.getInt("channelFreq"));
        assertEquals(1, channelObj.getInt("channelBandwidth"));
        assertEquals(2, channelObj.getInt("numSpatialStreams"));
    }

    @Test
    public void testShellCommandUnknownCommand() throws Exception {
        BasicShellCommandHandler parentShell = mock(BasicShellCommandHandler.class);
        StringWriter outStringWriter = new StringWriter();
        PrintWriter outPrintWriter = new PrintWriter(outStringWriter);
        StringWriter errStringWriter = new StringWriter();
        PrintWriter errPrintWriter = new PrintWriter(errStringWriter);
        when(parentShell.getOutPrintWriter()).thenReturn(outPrintWriter);
        when(parentShell.getErrPrintWriter()).thenReturn(errPrintWriter);

        when(parentShell.getNextArgRequired()).thenReturn("unknown_cmd");

        int result = mDut.onCommand(parentShell);
        assertEquals(-1, result);
        assertTrue(errStringWriter.toString().contains("Unknown"));
    }

    @Test
    public void testOnHelp() {
        BasicShellCommandHandler parentShell = mock(BasicShellCommandHandler.class);
        StringWriter outStringWriter = new StringWriter();
        PrintWriter outPrintWriter = new PrintWriter(outStringWriter);
        when(parentShell.getOutPrintWriter()).thenReturn(outPrintWriter);

        mDut.onHelp("native_cb", parentShell);
        String helpOut = outStringWriter.toString();
        assertTrue(helpOut.contains("get_cb_count"));
        assertTrue(helpOut.contains("get_channel_info"));
    }

    @Test
    public void testOnReset() {
        mDut.onReset();
    }

    @Test
    public void testEnableVerboseLogging() {
        mDut.enableVerboseLogging(true);
        mDut.enableVerboseLogging(false);
    }

    @Test
    public void testDump() {
        StringWriter sw = new StringWriter();
        PrintWriter pw = new PrintWriter(sw);
        mDut.dump(null, pw, null);
        String dumpOut = sw.toString();
        assertTrue(dumpOut.contains("WifiAwareNativeCallback:"));
    }
}
