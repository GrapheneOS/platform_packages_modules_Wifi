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

package com.android.server.wifi.hal;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.hardware.wifi.V1_0.NanClusterEventInd;
import android.hardware.wifi.V1_0.NanClusterEventType;
import android.hardware.wifi.V1_0.NanDataPathConfirmInd;
import android.hardware.wifi.V1_0.NanDataPathRequestInd;
import android.hardware.wifi.V1_0.NanFollowupReceivedInd;
import android.hardware.wifi.V1_0.NanMatchInd;
import android.hardware.wifi.V1_0.NanStatusType;
import android.hardware.wifi.V1_0.WifiNanStatus;
import android.hardware.wifi.V1_2.NanDataPathScheduleUpdateInd;
import android.hardware.wifi.V1_6.NanCipherSuiteType;
import android.net.wifi.aware.Characteristics;

import com.android.server.wifi.WifiBaseTest;
import com.android.server.wifi.aware.Capabilities;

import org.junit.Before;
import org.junit.Test;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

import java.util.ArrayList;

public class WifiNanIfaceCallbackHidlImplTest extends WifiBaseTest {
    private WifiNanIfaceCallbackHidlImpl mDut;

    @Mock
    private WifiNanIfaceHidlImpl mWifiNanIfaceHidlImplMock;
    @Mock
    private WifiNanIface.Callback mFrameworkCallbackMock;

    @Before
    public void setup() {
        MockitoAnnotations.initMocks(this);
        mDut = new WifiNanIfaceCallbackHidlImpl(mWifiNanIfaceHidlImplMock);
        when(mWifiNanIfaceHidlImplMock.getFrameworkCallback()).thenReturn(mFrameworkCallbackMock);
    }

    @Test
    public void testNotifyCapabilitiesResponse() {
        short id = 1;
        WifiNanStatus status = new WifiNanStatus();
        status.status = NanStatusType.SUCCESS;
        android.hardware.wifi.V1_0.NanCapabilities capabilities =
                new android.hardware.wifi.V1_0.NanCapabilities();

        mDut.notifyCapabilitiesResponse(id, status, capabilities);

        verify(mFrameworkCallbackMock).notifyCapabilitiesResponse(eq(id), any(Capabilities.class));
    }

    @Test
    public void testNotifyCapabilitiesResponse_1_5() {
        short id = 2;
        WifiNanStatus status = new WifiNanStatus();
        status.status = NanStatusType.SUCCESS;
        android.hardware.wifi.V1_5.NanCapabilities capabilities =
                new android.hardware.wifi.V1_5.NanCapabilities();

        mDut.notifyCapabilitiesResponse_1_5(id, status, capabilities);

        verify(mFrameworkCallbackMock).notifyCapabilitiesResponse(eq(id), any(Capabilities.class));
    }

    @Test
    public void testNotifyCapabilitiesResponse_1_6() {
        short id = 3;
        WifiNanStatus status = new WifiNanStatus();
        status.status = NanStatusType.SUCCESS;
        android.hardware.wifi.V1_6.NanCapabilities capabilities =
                new android.hardware.wifi.V1_6.NanCapabilities();

        mDut.notifyCapabilitiesResponse_1_6(id, status, capabilities);

        verify(mFrameworkCallbackMock).notifyCapabilitiesResponse(eq(id), any(Capabilities.class));
    }

    @Test
    public void testNotifyEnableResponse() {
        short id = 4;
        WifiNanStatus status = new WifiNanStatus();
        status.status = NanStatusType.SUCCESS;

        mDut.notifyEnableResponse(id, status);

        verify(mFrameworkCallbackMock).notifyEnableResponse(id, WifiNanIface.NanStatusCode.SUCCESS);
    }

    @Test
    public void testNotifyConfigResponse() {
        short id = 5;
        WifiNanStatus status = new WifiNanStatus();
        status.status = NanStatusType.SUCCESS;

        mDut.notifyConfigResponse(id, status);

        verify(mFrameworkCallbackMock).notifyConfigResponse(id, WifiNanIface.NanStatusCode.SUCCESS);
    }

    @Test
    public void testNotifyDisableResponse() {
        short id = 6;
        WifiNanStatus status = new WifiNanStatus();
        status.status = NanStatusType.SUCCESS;

        mDut.notifyDisableResponse(id, status);

        verify(mFrameworkCallbackMock).notifyDisableResponse(id,
                WifiNanIface.NanStatusCode.SUCCESS);
    }

    @Test
    public void testNotifyStartPublishResponse() {
        short id = 7;
        WifiNanStatus status = new WifiNanStatus();
        status.status = NanStatusType.SUCCESS;
        byte publishId = 10;

        mDut.notifyStartPublishResponse(id, status, publishId);

        verify(mFrameworkCallbackMock).notifyStartPublishResponse(id,
                WifiNanIface.NanStatusCode.SUCCESS, publishId);
    }

    @Test
    public void testNotifyStopPublishResponse() {
        short id = 8;
        WifiNanStatus status = new WifiNanStatus();
        status.status = NanStatusType.SUCCESS;

        mDut.notifyStopPublishResponse(id, status);
        // NOP in framework
    }

    @Test
    public void testNotifyStartSubscribeResponse() {
        short id = 9;
        WifiNanStatus status = new WifiNanStatus();
        status.status = NanStatusType.SUCCESS;
        byte subscribeId = 11;

        mDut.notifyStartSubscribeResponse(id, status, subscribeId);

        verify(mFrameworkCallbackMock).notifyStartSubscribeResponse(id,
                WifiNanIface.NanStatusCode.SUCCESS, subscribeId);
    }

    @Test
    public void testNotifyStopSubscribeResponse() {
        short id = 10;
        WifiNanStatus status = new WifiNanStatus();
        status.status = NanStatusType.SUCCESS;

        mDut.notifyStopSubscribeResponse(id, status);
        // NOP in framework
    }

    @Test
    public void testNotifyTransmitFollowupResponse() {
        short id = 11;
        WifiNanStatus status = new WifiNanStatus();
        status.status = NanStatusType.SUCCESS;

        mDut.notifyTransmitFollowupResponse(id, status);

        verify(mFrameworkCallbackMock).notifyTransmitFollowupResponse(id,
                WifiNanIface.NanStatusCode.SUCCESS);
    }

    @Test
    public void testNotifyCreateDataInterfaceResponse() {
        short id = 12;
        WifiNanStatus status = new WifiNanStatus();
        status.status = NanStatusType.SUCCESS;

        mDut.notifyCreateDataInterfaceResponse(id, status);

        verify(mFrameworkCallbackMock).notifyCreateDataInterfaceResponse(id,
                WifiNanIface.NanStatusCode.SUCCESS);
    }

    @Test
    public void testNotifyDeleteDataInterfaceResponse() {
        short id = 13;
        WifiNanStatus status = new WifiNanStatus();
        status.status = NanStatusType.SUCCESS;

        mDut.notifyDeleteDataInterfaceResponse(id, status);

        verify(mFrameworkCallbackMock).notifyDeleteDataInterfaceResponse(id,
                WifiNanIface.NanStatusCode.SUCCESS);
    }

    @Test
    public void testNotifyInitiateDataPathResponse() {
        short id = 14;
        WifiNanStatus status = new WifiNanStatus();
        status.status = NanStatusType.SUCCESS;
        int ndpInstanceId = 100;

        mDut.notifyInitiateDataPathResponse(id, status, ndpInstanceId);

        verify(mFrameworkCallbackMock).notifyInitiateDataPathResponse(id,
                WifiNanIface.NanStatusCode.SUCCESS, ndpInstanceId);
    }

    @Test
    public void testNotifyRespondToDataPathIndicationResponse() {
        short id = 15;
        WifiNanStatus status = new WifiNanStatus();
        status.status = NanStatusType.SUCCESS;

        mDut.notifyRespondToDataPathIndicationResponse(id, status);

        verify(mFrameworkCallbackMock).notifyRespondToDataPathIndicationResponse(id,
                WifiNanIface.NanStatusCode.SUCCESS);
    }

    @Test
    public void testNotifyTerminateDataPathResponse() {
        short id = 16;
        WifiNanStatus status = new WifiNanStatus();
        status.status = NanStatusType.SUCCESS;

        mDut.notifyTerminateDataPathResponse(id, status);

        verify(mFrameworkCallbackMock).notifyTerminateDataPathResponse(id,
                WifiNanIface.NanStatusCode.SUCCESS);
    }

    @Test
    public void testEventClusterEvent() {
        NanClusterEventInd event = new NanClusterEventInd();
        event.eventType = NanClusterEventType.JOINED_CLUSTER;
        event.addr = new byte[]{1, 2, 3, 4, 5, 6};

        mDut.eventClusterEvent(event);

        verify(mFrameworkCallbackMock).eventClusterEvent(
                com.android.server.wifi.hal.WifiNanIface.NanClusterEventType.JOINED_CLUSTER,
                event.addr);
    }

    @Test
    public void testEventDisabled() {
        WifiNanStatus status = new WifiNanStatus();
        status.status = NanStatusType.UNSUPPORTED_CONCURRENCY_NAN_DISABLED;

        mDut.eventDisabled(status);

        verify(mFrameworkCallbackMock).eventDisabled(
                WifiNanIface.NanStatusCode.UNSUPPORTED_CONCURRENCY_NAN_DISABLED);
    }

    @Test
    public void testEventPublishTerminated() {
        byte sessionId = 20;
        WifiNanStatus status = new WifiNanStatus();
        status.status = NanStatusType.SUCCESS;

        mDut.eventPublishTerminated(sessionId, status);

        verify(mFrameworkCallbackMock).eventPublishTerminated(sessionId,
                WifiNanIface.NanStatusCode.SUCCESS);
    }

    @Test
    public void testEventSubscribeTerminated() {
        byte sessionId = 21;
        WifiNanStatus status = new WifiNanStatus();
        status.status = NanStatusType.SUCCESS;

        mDut.eventSubscribeTerminated(sessionId, status);

        verify(mFrameworkCallbackMock).eventSubscribeTerminated(sessionId,
                WifiNanIface.NanStatusCode.SUCCESS);
    }

    @Test
    public void testEventMatch() {
        NanMatchInd event = new NanMatchInd();
        event.discoverySessionId = 5;
        event.peerId = 6;
        event.addr = new byte[]{1, 2, 3, 4, 5, 6};
        event.serviceSpecificInfo = new ArrayList<>();
        event.matchFilter = new ArrayList<>();
        event.rangingIndicationType = com.android.server.wifi.hal.WifiNanIface
                .NanRangingIndication.EGRESS_MET_MASK;
        event.rangingMeasurementInCm = 100;

        mDut.eventMatch(event);

        verify(mFrameworkCallbackMock).eventMatch(eq((byte) 5), eq(6), eq(event.addr),
                any(byte[].class), any(byte[].class),
                eq(com.android.server.wifi.hal.WifiNanIface.NanRangingIndication.EGRESS_MET_MASK),
                eq(1000), any(byte[].class), eq(0), isNull(), isNull(), isNull(), isNull());
    }

    @Test
    public void testEventMatch_1_6() {
        android.hardware.wifi.V1_6.NanMatchInd event = new android.hardware.wifi.V1_6.NanMatchInd();
        event.discoverySessionId = 7;
        event.peerId = 8;
        event.addr = new byte[]{1, 2, 3, 4, 5, 6};
        event.serviceSpecificInfo = new ArrayList<>();
        event.matchFilter = new ArrayList<>();
        event.rangingIndicationType = com.android.server.wifi.hal.WifiNanIface
                .NanRangingIndication.EGRESS_MET_MASK;
        event.rangingMeasurementInMm = 1000;
        event.scid = new ArrayList<>();
        event.peerCipherType = NanCipherSuiteType.SHARED_KEY_128_MASK;

        mDut.eventMatch_1_6(event);

        verify(mFrameworkCallbackMock).eventMatch(eq((byte) 7), eq(8), eq(event.addr),
                any(byte[].class), any(byte[].class),
                eq(com.android.server.wifi.hal.WifiNanIface.NanRangingIndication.EGRESS_MET_MASK),
                eq(1000), any(byte[].class),
                eq(Characteristics.WIFI_AWARE_CIPHER_SUITE_NCS_SK_128),
                isNull(), isNull(), isNull(), isNull());
    }

    @Test
    public void testEventMatchExpired() {
        byte sessionId = 10;
        int peerId = 99;

        mDut.eventMatchExpired(sessionId, peerId);

        verify(mFrameworkCallbackMock).eventMatchExpired(sessionId, peerId);
    }

    @Test
    public void testEventFollowupReceived() {
        NanFollowupReceivedInd event = new NanFollowupReceivedInd();
        event.discoverySessionId = 5;
        event.peerId = 6;
        event.addr = new byte[]{1, 2, 3, 4, 5, 6};
        event.serviceSpecificInfo = new ArrayList<>();

        mDut.eventFollowupReceived(event);

        verify(mFrameworkCallbackMock).eventFollowupReceived(eq((byte) 5), eq(6), eq(event.addr),
                any(byte[].class));
    }

    @Test
    public void testEventTransmitFollowup() {
        short id = 77;
        WifiNanStatus status = new WifiNanStatus();
        status.status = NanStatusType.SUCCESS;

        mDut.eventTransmitFollowup(id, status);

        verify(mFrameworkCallbackMock).eventTransmitFollowup(id,
                WifiNanIface.NanStatusCode.SUCCESS);
    }

    @Test
    public void testEventDataPathRequest() {
        NanDataPathRequestInd event = new NanDataPathRequestInd();
        event.discoverySessionId = 5;
        event.peerDiscMacAddr = new byte[]{1, 2, 3, 4, 5, 6};
        event.ndpInstanceId = 88;
        event.appInfo = new ArrayList<>();

        mDut.eventDataPathRequest(event);

        verify(mFrameworkCallbackMock).eventDataPathRequest(eq((byte) 5), eq(event.peerDiscMacAddr),
                eq(88), any(byte[].class), isNull(), isNull());
    }

    @Test
    public void testEventDataPathConfirm() {
        NanDataPathConfirmInd event = new NanDataPathConfirmInd();
        event.ndpInstanceId = 99;
        event.peerNdiMacAddr = new byte[]{1, 2, 3, 4, 5, 6};
        event.dataPathSetupSuccess = true;
        event.status = new WifiNanStatus();
        event.status.status = NanStatusType.SUCCESS;
        event.appInfo = new ArrayList<>();

        mDut.eventDataPathConfirm(event);

        verify(mFrameworkCallbackMock).eventDataPathConfirm(
                eq(WifiNanIface.NanStatusCode.SUCCESS), eq(99), eq(true), eq(event.peerNdiMacAddr),
                any(byte[].class), isNull(), isNull());
    }

    @Test
    public void testEventDataPathConfirm_1_2() {
        android.hardware.wifi.V1_2.NanDataPathConfirmInd event =
                new android.hardware.wifi.V1_2.NanDataPathConfirmInd();
        event.V1_0 = new NanDataPathConfirmInd();
        event.V1_0.ndpInstanceId = 99;
        event.V1_0.peerNdiMacAddr = new byte[]{1, 2, 3, 4, 5, 6};
        event.V1_0.dataPathSetupSuccess = true;
        event.V1_0.status = new WifiNanStatus();
        event.V1_0.status.status = NanStatusType.SUCCESS;
        event.V1_0.appInfo = new ArrayList<>();
        event.channelInfo = new ArrayList<>();

        mDut.eventDataPathConfirm_1_2(event);

        verify(mFrameworkCallbackMock).eventDataPathConfirm(
                eq(WifiNanIface.NanStatusCode.SUCCESS), eq(99), eq(true),
                eq(event.V1_0.peerNdiMacAddr), any(byte[].class), any(), isNull());
    }

    @Test
    public void testEventDataPathConfirm_1_6() {
        android.hardware.wifi.V1_6.NanDataPathConfirmInd event =
                new android.hardware.wifi.V1_6.NanDataPathConfirmInd();
        event.V1_0 = new NanDataPathConfirmInd();
        event.V1_0.ndpInstanceId = 99;
        event.V1_0.peerNdiMacAddr = new byte[]{1, 2, 3, 4, 5, 6};
        event.V1_0.dataPathSetupSuccess = true;
        event.V1_0.status = new WifiNanStatus();
        event.V1_0.status.status = NanStatusType.SUCCESS;
        event.V1_0.appInfo = new ArrayList<>();
        event.channelInfo = new ArrayList<>();

        mDut.eventDataPathConfirm_1_6(event);

        verify(mFrameworkCallbackMock).eventDataPathConfirm(
                eq(WifiNanIface.NanStatusCode.SUCCESS), eq(99), eq(true),
                eq(event.V1_0.peerNdiMacAddr), any(byte[].class), any(), isNull());
    }

    @Test
    public void testEventDataPathScheduleUpdate() {
        NanDataPathScheduleUpdateInd event = new NanDataPathScheduleUpdateInd();
        event.peerDiscoveryAddress = new byte[]{1, 2, 3, 4, 5, 6};
        event.ndpInstanceIds = new ArrayList<>();
        event.ndpInstanceIds.add(101);
        event.channelInfo = new ArrayList<>();

        mDut.eventDataPathScheduleUpdate(event);

        verify(mFrameworkCallbackMock).eventDataPathScheduleUpdate(
                eq(event.peerDiscoveryAddress), any(), any());
    }

    @Test
    public void testEventDataPathScheduleUpdate_1_6() {
        android.hardware.wifi.V1_6.NanDataPathScheduleUpdateInd event =
                new android.hardware.wifi.V1_6.NanDataPathScheduleUpdateInd();
        event.peerDiscoveryAddress = new byte[]{1, 2, 3, 4, 5, 6};
        event.ndpInstanceIds = new ArrayList<>();
        event.ndpInstanceIds.add(101);
        event.channelInfo = new ArrayList<>();

        mDut.eventDataPathScheduleUpdate_1_6(event);

        verify(mFrameworkCallbackMock).eventDataPathScheduleUpdate(
                eq(event.peerDiscoveryAddress), any(), any());
    }

    @Test
    public void testEventDataPathTerminated() {
        int ndpInstanceId = 120;

        mDut.eventDataPathTerminated(ndpInstanceId);

        verify(mFrameworkCallbackMock).eventDataPathTerminated(ndpInstanceId);
    }

    @Test
    public void testEnableVerboseLogging() {
        mDut.enableVerboseLogging(true);
    }
}
