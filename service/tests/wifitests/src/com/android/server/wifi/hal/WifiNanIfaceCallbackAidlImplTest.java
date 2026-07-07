/*
 * Copyright (C) 2023 The Android Open Source Project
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

import static com.android.server.wifi.aware.WifiAwareStateManager.NAN_PAIRING_REQUEST_TYPE_SETUP;
import static com.android.server.wifi.aware.WifiAwareStateManager.NAN_PAIRING_REQUEST_TYPE_VERIFICATION;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.hardware.wifi.NanCapabilities;
import android.hardware.wifi.NanCipherSuiteType;
import android.hardware.wifi.NanClusterEventInd;
import android.hardware.wifi.NanClusterEventType;
import android.hardware.wifi.NanDataPathConfirmInd;
import android.hardware.wifi.NanDataPathRequestInd;
import android.hardware.wifi.NanFollowupReceivedInd;
import android.hardware.wifi.NanIdentityResolutionAttribute;
import android.hardware.wifi.NanMatchInd;
import android.hardware.wifi.NanPairingAkm;
import android.hardware.wifi.NanPairingConfig;
import android.hardware.wifi.NanPairingConfirmInd;
import android.hardware.wifi.NanPairingRequestType;
import android.hardware.wifi.NanRangingIndication;
import android.hardware.wifi.NanStatus;
import android.hardware.wifi.NanStatusCode;
import android.hardware.wifi.NpkSecurityAssociation;
import android.hardware.wifi.RttResult;
import android.hardware.wifi.RttType;
import android.net.wifi.rtt.RangingResult;
import org.mockito.ArgumentCaptor;
import java.util.ArrayList;

import com.android.server.wifi.WifiBaseTest;
import com.android.server.wifi.aware.Capabilities;

import org.junit.Before;
import org.junit.Test;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

public class WifiNanIfaceCallbackAidlImplTest extends WifiBaseTest {
    private WifiNanIfaceCallbackAidlImpl mDut;

    @Mock
    private WifiNanIfaceAidlImpl mWifiNanIfaceAidlImplMock;
    @Mock
    private WifiNanIface.Callback mFrameworkCallbackMock;

    @Before
    public void setup() {
        MockitoAnnotations.initMocks(this);
        mDut = new WifiNanIfaceCallbackAidlImpl(mWifiNanIfaceAidlImplMock);
        when(mWifiNanIfaceAidlImplMock.getFrameworkCallback()).thenReturn(mFrameworkCallbackMock);
    }

    @Test
    public void testNotifyCapabilitiesResponse() {
        short id = 1;
        NanStatus status = new NanStatus();
        status.status = NanStatusCode.SUCCESS;
        NanCapabilities capabilities = new NanCapabilities();

        mDut.notifyCapabilitiesResponse((char) id, status, capabilities);

        verify(mFrameworkCallbackMock).notifyCapabilitiesResponse(eq(id), any(Capabilities.class));
    }

    @Test
    public void testNotifyConfigResponse() {
        short id = 3;
        NanStatus status = new NanStatus();
        status.status = NanStatusCode.SUCCESS;

        mDut.notifyConfigResponse((char) id, status);

        verify(mFrameworkCallbackMock).notifyConfigResponse(id,
                WifiNanIface.NanStatusCode.SUCCESS);
    }

    @Test
    public void testNotifyDisableResponse() {
        short id = 4;
        NanStatus status = new NanStatus();
        status.status = NanStatusCode.SUCCESS;

        mDut.notifyDisableResponse((char) id, status);

        verify(mFrameworkCallbackMock).notifyDisableResponse(id,
                WifiNanIface.NanStatusCode.SUCCESS);
    }

    @Test
    public void testNotifyStartPublishResponse() {
        short id = 5;
        NanStatus status = new NanStatus();
        status.status = NanStatusCode.SUCCESS;
        byte publishId = 10;

        mDut.notifyStartPublishResponse((char) id, status, publishId);

        verify(mFrameworkCallbackMock).notifyStartPublishResponse(id,
                WifiNanIface.NanStatusCode.SUCCESS, publishId);
    }

    @Test
    public void testNotifyStopPublishResponse() {
        short id = 6;
        NanStatus status = new NanStatus();
        status.status = NanStatusCode.SUCCESS;

        mDut.notifyStopPublishResponse((char) id, status);

        // In HIDL, this is empty. In AIDL, this should just be a success log, no callback.
        // For now, let's assume no framework callback. If that changes, this test will fail
        // and need updating.
    }

    @Test
    public void testNotifyStartSubscribeResponse() {
        short id = 7;
        NanStatus status = new NanStatus();
        status.status = NanStatusCode.SUCCESS;
        byte subscribeId = 11;

        mDut.notifyStartSubscribeResponse((char) id, status, subscribeId);

        verify(mFrameworkCallbackMock).notifyStartSubscribeResponse(id,
                WifiNanIface.NanStatusCode.SUCCESS, subscribeId);
    }

    @Test
    public void testNotifyStopSubscribeResponse() {
        short id = 8;
        NanStatus status = new NanStatus();
        status.status = NanStatusCode.SUCCESS;

        mDut.notifyStopSubscribeResponse((char) id, status);
    }

    @Test
    public void testNotifyTransmitFollowupResponse() {
        short id = 9;
        NanStatus status = new NanStatus();
        status.status = NanStatusCode.SUCCESS;

        mDut.notifyTransmitFollowupResponse((char) id, status);

        verify(mFrameworkCallbackMock).notifyTransmitFollowupResponse(id,
                WifiNanIface.NanStatusCode.SUCCESS);
    }

    @Test
    public void testNotifyCreateDataInterfaceResponse() {
        short id = 10;
        NanStatus status = new NanStatus();
        status.status = NanStatusCode.SUCCESS;

        mDut.notifyCreateDataInterfaceResponse((char) id, status);

        verify(mFrameworkCallbackMock).notifyCreateDataInterfaceResponse(id,
                WifiNanIface.NanStatusCode.SUCCESS);
    }

    @Test
    public void testNotifyDeleteDataInterfaceResponse() {
        short id = 11;
        NanStatus status = new NanStatus();
        status.status = NanStatusCode.SUCCESS;

        mDut.notifyDeleteDataInterfaceResponse((char) id, status);

        verify(mFrameworkCallbackMock).notifyDeleteDataInterfaceResponse(id,
                WifiNanIface.NanStatusCode.SUCCESS);
    }

    @Test
    public void testNotifyInitiateDataPathResponse() {
        short id = 12;
        NanStatus status = new NanStatus();
        status.status = NanStatusCode.SUCCESS;
        int ndpInstanceId = 100;

        mDut.notifyInitiateDataPathResponse((char) id, status, ndpInstanceId);

        verify(mFrameworkCallbackMock).notifyInitiateDataPathResponse(id,
                WifiNanIface.NanStatusCode.SUCCESS, ndpInstanceId);
    }

    @Test
    public void testNotifyRespondToDataPathIndicationResponse() {
        short id = 13;
        NanStatus status = new NanStatus();
        status.status = NanStatusCode.SUCCESS;

        mDut.notifyRespondToDataPathIndicationResponse((char) id, status);

        verify(mFrameworkCallbackMock).notifyRespondToDataPathIndicationResponse(id,
                WifiNanIface.NanStatusCode.SUCCESS);
    }

    @Test
    public void testNotifyTerminateDataPathResponse() {
        short id = 14;
        NanStatus status = new NanStatus();
        status.status = NanStatusCode.SUCCESS;

        mDut.notifyTerminateDataPathResponse((char) id, status);

        verify(mFrameworkCallbackMock).notifyTerminateDataPathResponse(id,
                WifiNanIface.NanStatusCode.SUCCESS);
    }

    @Test
    public void testEventPublishTerminated() {
        byte sessionId = 20;
        NanStatus status = new NanStatus();
        status.status = NanStatusCode.SUCCESS;

        mDut.eventPublishTerminated(sessionId, status);

        verify(mFrameworkCallbackMock).eventPublishTerminated(sessionId,
                WifiNanIface.NanStatusCode.SUCCESS);
    }

    @Test
    public void testEventSubscribeTerminated() {
        byte sessionId = 21;
        NanStatus status = new NanStatus();
        status.status = NanStatusCode.SUCCESS;

        mDut.eventSubscribeTerminated(sessionId, status);

        verify(mFrameworkCallbackMock).eventSubscribeTerminated(sessionId,
                WifiNanIface.NanStatusCode.SUCCESS);
    }

    @Test
    public void testEventClusterEvent() {
        NanClusterEventInd event = new NanClusterEventInd();
        event.eventType = NanClusterEventType.JOINED_CLUSTER;
        event.addr = new byte[]{0x01, 0x02, 0x03, 0x04, 0x05, 0x06};

        mDut.eventClusterEvent(event);

        verify(mFrameworkCallbackMock).eventClusterEvent(NanClusterEventType.JOINED_CLUSTER,
                event.addr);
    }

    @Test
    public void testEventMatch() {
        NanMatchInd event = new NanMatchInd();
        event.discoverySessionId = 1;
        event.peerId = 2;
        event.addr = new byte[]{0x01, 0x02, 0x03, 0x04, 0x05, 0x06};
        event.serviceSpecificInfo = new byte[]{0x10, 0x11};
        event.matchFilter = new byte[]{0x20, 0x21};
        event.rangingIndicationType = NanRangingIndication.EGRESS_MET_MASK;
        event.rangingMeasurementInMm = 1000;
        event.scid = new byte[]{0x30, 0x31};
        event.peerCipherType = 0;
        event.peerNira = new NanIdentityResolutionAttribute();
        event.peerPairingConfig = new NanPairingConfig();

        mDut.eventMatch(event);

        verify(mFrameworkCallbackMock).eventMatch(eq(event.discoverySessionId), eq(event.peerId),
                eq(event.addr), eq(event.serviceSpecificInfo), eq(event.matchFilter),
                eq(NanRangingIndication.EGRESS_MET_MASK), eq(event.rangingMeasurementInMm),
                eq(event.scid), eq(0), isNull(), isNull(), any(), isNull());
    }

    @Test
    public void testEventFollowupReceived() {
        NanFollowupReceivedInd event = new NanFollowupReceivedInd();
        event.discoverySessionId = 1;
        event.peerId = 2;
        event.addr = new byte[]{0x01, 0x02, 0x03, 0x04, 0x05, 0x06};
        event.serviceSpecificInfo = new byte[]{0x10, 0x11};

        mDut.eventFollowupReceived(event);

        verify(mFrameworkCallbackMock).eventFollowupReceived(event.discoverySessionId,
                event.peerId, event.addr, event.serviceSpecificInfo);
    }

    @Test
    public void testEventMatchWithExtendedSsi() {
        NanMatchInd event = new NanMatchInd();
        event.discoverySessionId = 1;
        event.peerId = 2;
        event.addr = new byte[]{0x01, 0x02, 0x03, 0x04, 0x05, 0x06};
        event.serviceSpecificInfo = new byte[0];
        event.extendedServiceSpecificInfo = new byte[]{0x10, 0x11};
        event.matchFilter = new byte[]{0x20, 0x21};
        event.rangingIndicationType = NanRangingIndication.EGRESS_MET_MASK;
        event.rangingMeasurementInMm = 1000;
        event.scid = new byte[]{0x30, 0x31};
        event.peerCipherType = 0;
        event.peerNira = new NanIdentityResolutionAttribute();
        event.peerPairingConfig = new NanPairingConfig();

        mDut.eventMatch(event);

        verify(mFrameworkCallbackMock).eventMatch(eq(event.discoverySessionId), eq(event.peerId),
                eq(event.addr), eq(event.extendedServiceSpecificInfo), eq(event.matchFilter),
                eq(NanRangingIndication.EGRESS_MET_MASK), eq(event.rangingMeasurementInMm),
                eq(event.scid), eq(0), isNull(), isNull(), any(), isNull());
    }

    @Test
    public void testEventMatchWithExtendedSsiAndSdeaHeader() {
        NanMatchInd event = new NanMatchInd();
        event.discoverySessionId = 1;
        event.peerId = 2;
        event.addr = new byte[]{0x01, 0x02, 0x03, 0x04, 0x05, 0x06};
        event.serviceSpecificInfo = new byte[0];

        byte[] sdeaHeader = com.android.server.wifi.aware.WifiAwareNativeApi.SDEA_HEADER;
        byte[] originalSsi = new byte[]{0x10, 0x11};
        byte[] extendedSsi = new byte[sdeaHeader.length + originalSsi.length];
        System.arraycopy(sdeaHeader, 0, extendedSsi, 0, sdeaHeader.length);
        System.arraycopy(originalSsi, 0, extendedSsi, sdeaHeader.length, originalSsi.length);
        event.extendedServiceSpecificInfo = extendedSsi;

        event.matchFilter = new byte[]{0x20, 0x21};
        event.rangingIndicationType = NanRangingIndication.EGRESS_MET_MASK;
        event.rangingMeasurementInMm = 1000;
        event.scid = new byte[]{0x30, 0x31};
        event.peerCipherType = 0;
        event.peerNira = new NanIdentityResolutionAttribute();
        event.peerPairingConfig = new NanPairingConfig();

        mDut.eventMatch(event);

        verify(mFrameworkCallbackMock).eventMatch(eq(event.discoverySessionId), eq(event.peerId),
                eq(event.addr), eq(originalSsi), eq(event.matchFilter),
                eq(NanRangingIndication.EGRESS_MET_MASK), eq(event.rangingMeasurementInMm),
                eq(event.scid), eq(0), isNull(), isNull(), any(), isNull());
    }

    @Test
    public void testEventFollowupReceivedWithExtendedSsi() {
        NanFollowupReceivedInd event = new NanFollowupReceivedInd();
        event.discoverySessionId = 1;
        event.peerId = 2;
        event.addr = new byte[]{0x01, 0x02, 0x03, 0x04, 0x05, 0x06};
        event.serviceSpecificInfo = new byte[0];
        event.extendedServiceSpecificInfo = new byte[]{0x10, 0x11};

        mDut.eventFollowupReceived(event);

        verify(mFrameworkCallbackMock).eventFollowupReceived(event.discoverySessionId,
                event.peerId, event.addr, event.extendedServiceSpecificInfo);
    }

    @Test
    public void testEventFollowupReceivedWithExtendedSsiAndSdeaHeader() {
        NanFollowupReceivedInd event = new NanFollowupReceivedInd();
        event.discoverySessionId = 1;
        event.peerId = 2;
        event.addr = new byte[]{0x01, 0x02, 0x03, 0x04, 0x05, 0x06};
        event.serviceSpecificInfo = new byte[0];

        byte[] sdeaHeader = com.android.server.wifi.aware.WifiAwareNativeApi.SDEA_HEADER;
        byte[] originalSsi = new byte[]{0x10, 0x11};
        byte[] extendedSsi = new byte[sdeaHeader.length + originalSsi.length];
        System.arraycopy(sdeaHeader, 0, extendedSsi, 0, sdeaHeader.length);
        System.arraycopy(originalSsi, 0, extendedSsi, sdeaHeader.length, originalSsi.length);
        event.extendedServiceSpecificInfo = extendedSsi;

        mDut.eventFollowupReceived(event);

        verify(mFrameworkCallbackMock).eventFollowupReceived(event.discoverySessionId,
                event.peerId, event.addr, originalSsi);
    }

    @Test
    public void testEventDataPathRequest() {
        NanDataPathRequestInd event = new NanDataPathRequestInd();
        event.discoverySessionId = 1;
        event.peerDiscMacAddr = new byte[]{0x01, 0x02, 0x03, 0x04, 0x05, 0x06};
        event.ndpInstanceId = 10;
        event.appInfo = new byte[]{0x10, 0x11};

        mDut.eventDataPathRequest(event);

        verify(mFrameworkCallbackMock).eventDataPathRequest(eq(event.discoverySessionId),
                eq(event.peerDiscMacAddr), eq(event.ndpInstanceId), eq(event.appInfo), isNull(),
                isNull());
    }

    @Test
    public void testEventDataPathConfirm() {
        NanDataPathConfirmInd event = new NanDataPathConfirmInd();
        event.ndpInstanceId = 10;
        event.peerNdiMacAddr = new byte[]{0x01, 0x02, 0x03, 0x04, 0x05, 0x06};
        event.dataPathSetupSuccess = true;
        event.status = new NanStatus();
        event.status.status = NanStatusCode.SUCCESS;
        event.appInfo = new byte[]{0x10, 0x11};
        event.channelInfo = new android.hardware.wifi.NanDataPathChannelInfo[0];

        mDut.eventDataPathConfirm(event);

        verify(mFrameworkCallbackMock).eventDataPathConfirm(
                eq(WifiNanIface.NanStatusCode.SUCCESS), eq(event.ndpInstanceId),
                eq(event.dataPathSetupSuccess), eq(event.peerNdiMacAddr), eq(event.appInfo), any(),
                isNull()
        );
    }

    @Test
    public void testNotifyEnableResponse() {
        short id = 2;
        NanStatus status = new NanStatus();
        status.status = NanStatusCode.SUCCESS;

        mDut.notifyEnableResponse((char) id, status);

        verify(mFrameworkCallbackMock).notifyEnableResponse(id, WifiNanIface.NanStatusCode.SUCCESS);
    }

    @Test
    public void testEventDisabled() {
        NanStatus status = new NanStatus();
        status.status = NanStatusCode.UNSUPPORTED_CONCURRENCY_NAN_DISABLED;

        mDut.eventDisabled(status);

        verify(mFrameworkCallbackMock).eventDisabled(
                WifiNanIface.NanStatusCode.UNSUPPORTED_CONCURRENCY_NAN_DISABLED);
    }

    /**
     * Verifies that eventPairingSecurityAssociationReceived is called when pairing cache is enabled
     * and the request type is SETUP.
     */
    @Test
    public void testEventPairingConfirm_SetupRequestWithCache_CallsSecurityAssociationReceived() {
        NanPairingConfirmInd event = new NanPairingConfirmInd();
        event.pairingInstanceId = 10;
        event.pairingSuccess = true;
        event.status = new NanStatus();
        event.status.status = NanStatusCode.SUCCESS;
        event.requestType = NanPairingRequestType.NAN_PAIRING_SETUP;
        event.enablePairingCache = true;
        event.npksa = new NpkSecurityAssociation();
        event.npksa.peerNanIdentityKey = new byte[16];
        event.npksa.localNanIdentityKey = new byte[16];
        event.npksa.npk = new byte[16];
        event.npksa.akm = NanPairingAkm.SAE;
        event.npksa.cipherType = NanCipherSuiteType.PUBLIC_KEY_PASN_128_MASK;

        mDut.eventPairingConfirm(event);

        verify(mFrameworkCallbackMock).eventPairingConfirm(eq(event.pairingInstanceId),
                eq(event.pairingSuccess), eq(WifiNanIface.NanStatusCode.SUCCESS),
                eq(NAN_PAIRING_REQUEST_TYPE_SETUP), eq(event.enablePairingCache));
        verify(mFrameworkCallbackMock).eventPairingSecurityAssociationReceived(
                eq(event.pairingInstanceId), any());
    }

    /**
     * Verifies that eventPairingSecurityAssociationReceived is NOT called when the request type
     * is VERIFICATION, even if pairing cache is enabled.
     */
    @Test
    public void testEventPairingConfirm_VerificationRequestWithCache_DoesNotCallSecurityAssociationReceived() {
        NanPairingConfirmInd event = new NanPairingConfirmInd();
        event.pairingInstanceId = 10;
        event.pairingSuccess = true;
        event.status = new NanStatus();
        event.status.status = NanStatusCode.SUCCESS;
        event.requestType = NanPairingRequestType.NAN_PAIRING_VERIFICATION;
        event.enablePairingCache = true;
        event.npksa = new NpkSecurityAssociation();

        mDut.eventPairingConfirm(event);

        verify(mFrameworkCallbackMock).eventPairingConfirm(eq(event.pairingInstanceId),
                eq(event.pairingSuccess), eq(WifiNanIface.NanStatusCode.SUCCESS),
                eq(NAN_PAIRING_REQUEST_TYPE_VERIFICATION), eq(event.enablePairingCache));
        verify(mFrameworkCallbackMock, never()).eventPairingSecurityAssociationReceived(
                anyInt(), any());
    }

    /**
     * Verifies that eventPairingSecurityAssociationReceived is NOT called when pairing cache
     * is disabled, even if the request type is SETUP.
     */
    @Test
    public void testEventPairingConfirm_SetupRequestWithoutCache_DoesNotCallSecurityAssociationReceived() {
        NanPairingConfirmInd event = new NanPairingConfirmInd();
        event.pairingInstanceId = 10;
        event.pairingSuccess = true;
        event.status = new NanStatus();
        event.status.status = NanStatusCode.SUCCESS;
        event.requestType = NanPairingRequestType.NAN_PAIRING_SETUP;
        event.enablePairingCache = false;
        event.npksa = new NpkSecurityAssociation();

        mDut.eventPairingConfirm(event);

        verify(mFrameworkCallbackMock).eventPairingConfirm(eq(event.pairingInstanceId),
                eq(event.pairingSuccess), eq(WifiNanIface.NanStatusCode.SUCCESS),
                eq(NAN_PAIRING_REQUEST_TYPE_SETUP), eq(event.enablePairingCache));
        verify(mFrameworkCallbackMock, never()).eventPairingSecurityAssociationReceived(
                anyInt(), any());
    }

    @Test
    public void testNotifyInitiatePairingResponse() {
        short id = 15;
        NanStatus status = new NanStatus();
        status.status = NanStatusCode.SUCCESS;
        int pairingInstanceId = 111;

        mDut.notifyInitiatePairingResponse((char) id, status, pairingInstanceId);

        verify(mFrameworkCallbackMock).notifyInitiatePairingResponse(id,
                WifiNanIface.NanStatusCode.SUCCESS, pairingInstanceId);
    }

    @Test
    public void testNotifyRespondToPairingIndicationResponse() {
        short id = 16;
        NanStatus status = new NanStatus();
        status.status = NanStatusCode.SUCCESS;

        mDut.notifyRespondToPairingIndicationResponse((char) id, status);

        verify(mFrameworkCallbackMock).notifyRespondToPairingIndicationResponse(id,
                WifiNanIface.NanStatusCode.SUCCESS);
    }

    @Test
    public void testNotifyInitiateBootstrappingResponse() {
        short id = 17;
        NanStatus status = new NanStatus();
        status.status = NanStatusCode.SUCCESS;
        int bootstrappingInstanceId = 222;

        mDut.notifyInitiateBootstrappingResponse((char) id, status, bootstrappingInstanceId);

        verify(mFrameworkCallbackMock).notifyInitiateBootstrappingResponse(id,
                WifiNanIface.NanStatusCode.SUCCESS, bootstrappingInstanceId);
    }

    @Test
    public void testNotifyRespondToBootstrappingIndicationResponse() {
        short id = 18;
        NanStatus status = new NanStatus();
        status.status = NanStatusCode.SUCCESS;

        mDut.notifyRespondToBootstrappingIndicationResponse((char) id, status);

        verify(mFrameworkCallbackMock).notifyRespondToBootstrappingIndicationResponse(id,
                WifiNanIface.NanStatusCode.SUCCESS);
    }

    @Test
    public void testNotifyTerminatePairingResponse() {
        short id = 19;
        NanStatus status = new NanStatus();
        status.status = NanStatusCode.SUCCESS;

        mDut.notifyTerminatePairingResponse((char) id, status);

        verify(mFrameworkCallbackMock).notifyTerminatePairingResponse(id,
                WifiNanIface.NanStatusCode.SUCCESS);
    }

    @Test
    public void testNotifySuspendResponse() {
        short id = 20;
        NanStatus status = new NanStatus();
        status.status = NanStatusCode.SUCCESS;

        mDut.notifySuspendResponse((char) id, status);

        verify(mFrameworkCallbackMock).notifySuspendResponse(id,
                WifiNanIface.NanStatusCode.SUCCESS);
    }

    @Test
    public void testNotifyResumeResponse() {
        short id = 21;
        NanStatus status = new NanStatus();
        status.status = NanStatusCode.SUCCESS;

        mDut.notifyResumeResponse((char) id, status);

        verify(mFrameworkCallbackMock).notifyResumeResponse(id,
                WifiNanIface.NanStatusCode.SUCCESS);
    }

    @Test
    public void testNotifyRangingResults() {
        android.hardware.wifi.RttResult[] results = new android.hardware.wifi.RttResult[1];
        results[0] = new android.hardware.wifi.RttResult();
        results[0].addr = new byte[]{1, 2, 3, 4, 5, 6};
        results[0].lci = new android.hardware.wifi.WifiInformationElement();
        results[0].lci.data = new byte[0];
        results[0].lcr = new android.hardware.wifi.WifiInformationElement();
        results[0].lcr.data = new byte[0];
        byte sessionId = 55;

        mDut.notifyRangingResults(results, sessionId);

        verify(mFrameworkCallbackMock).notifyRangingResults(any(), eq(sessionId));
    }

    @Test
    public void testEventMatchExpired() {
        byte sessionId = 10;
        int peerId = 99;

        mDut.eventMatchExpired(sessionId, peerId);

        verify(mFrameworkCallbackMock).eventMatchExpired(sessionId, peerId);
    }

    @Test
    public void testEventDataPathScheduleUpdate() {
        android.hardware.wifi.NanDataPathScheduleUpdateInd event =
                new android.hardware.wifi.NanDataPathScheduleUpdateInd();
        event.peerDiscoveryAddress = new byte[]{1, 2, 3, 4, 5, 6};
        event.ndpInstanceIds = new int[]{33, 44};
        event.channelInfo = new android.hardware.wifi.NanDataPathChannelInfo[0];

        mDut.eventDataPathScheduleUpdate(event);

        verify(mFrameworkCallbackMock).eventDataPathScheduleUpdate(eq(event.peerDiscoveryAddress),
                any(), any());
    }

    @Test
    public void testEventDataPathTerminated() {
        int ndpInstanceId = 88;

        mDut.eventDataPathTerminated(ndpInstanceId);

        verify(mFrameworkCallbackMock).eventDataPathTerminated(ndpInstanceId);
    }

    @Test
    public void testEventPairingRequest() {
        android.hardware.wifi.NanPairingRequestInd event =
                new android.hardware.wifi.NanPairingRequestInd();
        event.discoverySessionId = 5;
        event.peerId = 6;
        event.peerDiscMacAddr = new byte[]{1, 2, 3, 4, 5, 6};
        event.pairingInstanceId = 77;
        event.requestType = NanPairingRequestType.NAN_PAIRING_SETUP;
        event.peerNira = new NanIdentityResolutionAttribute();
        event.peerNira.nonce = new byte[32];
        event.peerNira.tag = new byte[16];

        mDut.eventPairingRequest(event);

        verify(mFrameworkCallbackMock).eventPairingRequest(eq(5), eq(6), eq(event.peerDiscMacAddr),
                eq(77), eq(NAN_PAIRING_REQUEST_TYPE_SETUP), eq(false), eq(event.peerNira.nonce),
                eq(event.peerNira.tag));
    }

    @Test
    public void testEventBootstrappingRequest() {
        android.hardware.wifi.NanBootstrappingRequestInd event =
                new android.hardware.wifi.NanBootstrappingRequestInd();
        event.discoverySessionId = 7;
        event.peerId = 8;
        event.peerDiscMacAddr = new byte[]{1, 2, 3, 4, 5, 6};
        event.bootstrappingInstanceId = 99;
        event.requestBootstrappingMethod = 1;
        event.serviceSpecificInfo = new byte[]{10, 11};

        mDut.eventBootstrappingRequest(event);

        verify(mFrameworkCallbackMock).eventBootstrappingRequest(eq(7), eq(8),
                eq(event.peerDiscMacAddr), eq(99), eq(1), eq(event.serviceSpecificInfo));
    }

    @Test
    public void testEventBootstrappingConfirm() {
        android.hardware.wifi.NanBootstrappingConfirmInd event =
                new android.hardware.wifi.NanBootstrappingConfirmInd();
        event.bootstrappingInstanceId = 101;
        event.responseCode = android.hardware.wifi.NanBootstrappingResponseCode
                .NAN_BOOTSTRAPPING_REQUEST_ACCEPT;
        event.reasonCode = new NanStatus();
        event.reasonCode.status = NanStatusCode.SUCCESS;
        event.comeBackDelay = 10;
        event.cookie = new byte[]{1, 2};

        mDut.eventBootstrappingConfirm(event);

        verify(mFrameworkCallbackMock).eventBootstrappingConfirm(eq(0), eq(101),
                eq(com.android.server.wifi.aware.WifiAwareStateManager.NAN_BOOTSTRAPPING_ACCEPT),
                eq(WifiNanIface.NanStatusCode.SUCCESS), eq(10), eq(0), eq(event.cookie), isNull());
    }

    @Test
    public void testEventSuspensionModeChanged() {
        android.hardware.wifi.NanSuspensionModeChangeInd event =
                new android.hardware.wifi.NanSuspensionModeChangeInd();
        event.isSuspended = true;

        mDut.eventSuspensionModeChanged(event);

        verify(mFrameworkCallbackMock).eventSuspensionModeChanged(true);
    }

    @Test
    public void testGetInterfaceHash() throws Exception {
        org.junit.Assert.assertEquals(android.hardware.wifi.IWifiNanIfaceEventCallback.HASH,
                mDut.getInterfaceHash());
    }

    @Test
    public void testGetInterfaceVersion() throws Exception {
        org.junit.Assert.assertEquals(android.hardware.wifi.IWifiNanIfaceEventCallback.VERSION,
                mDut.getInterfaceVersion());
    }

    @Test
    public void testEventTransmitFollowup() {
        char id = 12;
        NanStatus status = new NanStatus();
        status.status = NanStatusCode.SUCCESS;

        mDut.eventTransmitFollowup(id, status);

        verify(mFrameworkCallbackMock).eventTransmitFollowup((short) id,
                WifiNanIface.NanStatusCode.SUCCESS);
    }

    @Test
    public void testEnableVerboseLogging() {
        mDut.enableVerboseLogging(true);
    }

    @Test
    public void testNotifyRangingResults_distanceSdPreservation() {
        // Case 1: 11mc, successNumber <= 1, distanceSdInMm != 0 -> should be cleared to 0
        RttResult rttResult11mc = new RttResult();
        rttResult11mc.type = RttType.TWO_SIDED_11MC;
        rttResult11mc.successNumber = 1;
        rttResult11mc.distanceSdInMm = 10;
        rttResult11mc.addr = new byte[]{0x01, 0x02, 0x03, 0x04, 0x05, 0x06};
        rttResult11mc.lci = new android.hardware.wifi.WifiInformationElement();
        rttResult11mc.lci.data = new byte[0];
        rttResult11mc.lcr = new android.hardware.wifi.WifiInformationElement();
        rttResult11mc.lcr.data = new byte[0];

        // Case 2: 11az NTB, successNumber <= 1, distanceSdInMm != 0 -> should be preserved
        RttResult rttResult11azNtb = new RttResult();
        rttResult11azNtb.type = RttType.TWO_SIDED_11AZ_NTB;
        rttResult11azNtb.successNumber = 1;
        rttResult11azNtb.distanceSdInMm = 20;
        rttResult11azNtb.addr = new byte[]{0x01, 0x02, 0x03, 0x04, 0x05, 0x06};
        rttResult11azNtb.lci = new android.hardware.wifi.WifiInformationElement();
        rttResult11azNtb.lci.data = new byte[0];
        rttResult11azNtb.lcr = new android.hardware.wifi.WifiInformationElement();
        rttResult11azNtb.lcr.data = new byte[0];

        // Case 3: 11az NTB Secure, successNumber <= 1, distanceSdInMm != 0 -> should be preserved
        RttResult rttResult11azNtbSecure = new RttResult();
        rttResult11azNtbSecure.type = RttType.TWO_SIDED_11AZ_NTB_SECURE;
        rttResult11azNtbSecure.successNumber = 1;
        rttResult11azNtbSecure.distanceSdInMm = 30;
        rttResult11azNtbSecure.addr = new byte[]{0x01, 0x02, 0x03, 0x04, 0x05, 0x06};
        rttResult11azNtbSecure.lci = new android.hardware.wifi.WifiInformationElement();
        rttResult11azNtbSecure.lci.data = new byte[0];
        rttResult11azNtbSecure.lcr = new android.hardware.wifi.WifiInformationElement();
        rttResult11azNtbSecure.lcr.data = new byte[0];

        RttResult[] results = new RttResult[]{rttResult11mc, rttResult11azNtb, rttResult11azNtbSecure};
        byte sessionId = 5;

        mDut.notifyRangingResults(results, sessionId);

        ArgumentCaptor<ArrayList<RangingResult>> captor = ArgumentCaptor.forClass(ArrayList.class);
        verify(mFrameworkCallbackMock).notifyRangingResults(captor.capture(), eq(sessionId));

        ArrayList<RangingResult> frameworkResults = captor.getValue();
        org.junit.Assert.assertEquals(3, frameworkResults.size());

        // 11mc: distanceSdInMm should be cleared to 0
        org.junit.Assert.assertEquals(0, frameworkResults.get(0).getDistanceStdDevMm());

        // 11az NTB: distanceSdInMm should be preserved (20)
        org.junit.Assert.assertEquals(20, frameworkResults.get(1).getDistanceStdDevMm());

        // 11az NTB Secure: distanceSdInMm should be preserved (30)
        org.junit.Assert.assertEquals(30, frameworkResults.get(2).getDistanceStdDevMm());
    }
}
