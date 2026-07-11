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

import static com.android.server.wifi.aware.WifiAwareDiscoverySessionState.INVALID_INSTANCE_ID;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import android.net.wifi.WifiInfo;
import android.net.wifi.aware.AwarePairingConfig;
import android.net.wifi.aware.IWifiAwareDiscoverySessionCallback;
import android.os.Message;

import androidx.test.filters.SmallTest;

import com.android.server.wifi.WifiBaseTest;

import org.junit.Before;
import org.junit.Test;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

import java.util.ArrayList;
import java.util.Arrays;

/** Unit tests for {@link WifiAwareDiscoverySessionState}. */
@SmallTest
public class WifiAwareDiscoverySessionStateTest extends WifiBaseTest {

    @Mock private WifiAwareNativeApi mMockNativeApi;
    @Mock private IWifiAwareDiscoverySessionCallback mMockCallback;
    @Mock private WifiAwareMetrics mMockMetrics;
    @Mock private WifiInfo mMockWifiInfo;
    @Mock private WifiAwareAutoPairingManager mMockAutoPairingManager;

    private WifiAwareDiscoverySessionState mDut;

    private static final int SESSION_ID = 123;
    private static final byte PUB_SUB_ID = 15;
    private static final int CLIENT_ID = 1000;
    private static final int REQUESTOR_INSTANCE_ID = 10;
    private static final byte[] PEER_MAC = {0, 1, 2, 3, 4, 5};
    private static final byte[] SSI = {10, 11, 12};
    private static final byte[] MATCH_FILTER = {1, 2};

    @Before
    public void setUp() throws Exception {
        MockitoAnnotations.initMocks(this);
        mDut =
                new WifiAwareDiscoverySessionState(
                        mMockNativeApi,
                        SESSION_ID,
                        PUB_SUB_ID,
                        mMockCallback,
                        true,
                        false,
                        1000L,
                        false,
                        0,
                        false,
                        null,
                        mMockMetrics,
                        CLIENT_ID,
                        mMockAutoPairingManager);
    }

    @Test
    public void testDiscoverySessionStatePeerIdMapping() {
        int instanceId = 123;
        byte[] mac1 = {0x00, 0x11, 0x22, 0x33, 0x44, 0x55};
        byte[] mac2 = {0x12, 0x13, 0x14, 0x15, 0x16, 0x17};
        WifiAwareDiscoverySessionState session =
                new WifiAwareDiscoverySessionState(
                        /* wifiAwareNativeApi= */ null,
                        /* sessionId= */ 100,
                        /* pubSubId= */ (byte) 0,
                        /* callback= */ null,
                        /* isPublishSession= */ true,
                        /* isRangingEnabled= */ false,
                        /* creationTime= */ 1234L,
                        /* instantModeEnabled= */ false,
                        /* instantModeBand= */ 0,
                        /* isSuspendable= */ false,
                        /* pairingConfig= */ null,
                        /* wifiAwareMetrics= */ mMockMetrics,
                        /* clientId= */ 10,
                        /* autoPairingManager= */ mMockAutoPairingManager);
        int peerId0 = session.getPeerIdOrAddIfNew(INVALID_INSTANCE_ID, mac1, 0, null);
        int peerId1 = session.getPeerIdOrAddIfNew(instanceId, mac1, 0, null);
        int peerId2 = session.getPeerIdOrAddIfNew(instanceId, mac2, 0, null);
        int peerId1Again = session.getPeerIdOrAddIfNew(instanceId, mac1, 0, null);

        assertEquals("Valid instanceId should override the invalid instanceId", peerId0, peerId1);
        assertEquals("Same MAC should return same peer ID", peerId1, peerId1Again);
        assertNotEquals("Different MACs should return different peer IDs", peerId1, peerId2);

        WifiAwareDiscoverySessionState.PeerInfo peerInfo1 = session.getPeerInfo(peerId1);
        assertNotNull("PeerInfo(1) cannot be null", peerInfo1);
        assertEquals("InstanceId(1) mismatch", instanceId, peerInfo1.mInstanceId);
        assertTrue("Mac(1) mismatch", Arrays.equals(mac1, peerInfo1.mMac));
        assertNotNull("PeerHandle(1) cannot be null", peerInfo1.mPeerHandle);
        assertEquals(" PeerId(1) mismatch", peerId1, peerInfo1.mPeerHandle.peerId);

        WifiAwareDiscoverySessionState.PeerInfo peerInfo2 = session.getPeerInfo(peerId2);
        assertNotNull("PeerInfo(2) cannot be null", peerInfo2);
        assertEquals("InstanceId(2) mismatch", instanceId, peerInfo2.mInstanceId);
        assertTrue("Mac(2) mismatch", Arrays.equals(mac2, peerInfo2.mMac));
        assertNotNull("PeerHandle(2) cannot be null", peerInfo2.mPeerHandle);
        assertEquals("PeerId(2) mismatch", peerId2, peerInfo2.mPeerHandle.peerId);
    }

    @Test
    public void testDiscoverySessionStateFrameworkOffloadedPairing() {
        WifiAwareDiscoverySessionState session =
                new WifiAwareDiscoverySessionState(
                        /* wifiAwareNativeApi= */ null,
                        /* sessionId= */ 100,
                        /* pubSubId= */ (byte) 0,
                        /* callback= */ null,
                        /* isPublishSession= */ true,
                        /* isRangingEnabled= */ false,
                        /* creationTime= */ 1234L,
                        /* instantModeEnabled= */ false,
                        /* instantModeBand= */ 0,
                        /* isSuspendable= */ false,
                        /* pairingConfig= */ null,
                        /* wifiAwareMetrics= */ mMockMetrics,
                        /* clientId= */ 10,
                        /* autoPairingManager= */ mMockAutoPairingManager);

        assertFalse(session.isFrameworkOffloadedPairingEnabled());
        assertNull(session.getSelfServiceSpecificInfo());

        byte[] ssi = {10, 20, 30};
        session.setFrameworkOffloadedPairingEnabled(true);
        session.setSelfServiceSpecificInfo(ssi);

        assertTrue(session.isFrameworkOffloadedPairingEnabled());
        assertArrayEquals(ssi, session.getSelfServiceSpecificInfo());
    }

    @Test
    public void testAutoPairingManager_setConfigAndSsi() {
        mDut.setFrameworkOffloadedPairingEnabled(true);
        byte[] ssi = {1, 2, 3};
        mDut.setSelfServiceSpecificInfo(ssi);
        verify(mMockAutoPairingManager).setServiceSpecificInfo(ssi);

        AwarePairingConfig pairingConfig = new AwarePairingConfig.Builder().build();
        mDut.setPairingConfig(pairingConfig);
        verify(mMockAutoPairingManager).setPairingConfig(pairingConfig);
    }

    @Test
    public void testAutoPairingManager_startSessions() {
        mDut.setFrameworkOffloadedPairingEnabled(true);
        WifiAwareAutoPairingManager.AutoPairingCallback mockCallback =
                mock(WifiAwareAutoPairingManager.AutoPairingCallback.class);
        mDut.startAutoPairingAsPublisher(100, mockCallback, null);
        verify(mMockAutoPairingManager).startAutoPairingAsPublisher(100, mockCallback, null);

        Message msg = Message.obtain();
        mDut.startAutoPairingAsSubscriber(100, msg, mockCallback);
        verify(mMockAutoPairingManager)
                .startAutoPairingAsSubscriber(CLIENT_ID, SESSION_ID, 100, msg, mockCallback);
    }

    @Test
    public void testAutoPairingManager_startSessions_withSsi() {
        mDut.setFrameworkOffloadedPairingEnabled(true);
        WifiAwareAutoPairingManager.AutoPairingCallback mockCallback =
                mock(WifiAwareAutoPairingManager.AutoPairingCallback.class);
        byte[] ssi = {1, 2, 3};
        mDut.startAutoPairingAsPublisher(100, mockCallback, ssi);
        verify(mMockAutoPairingManager).startAutoPairingAsPublisher(100, mockCallback, ssi);
    }

    @Test
    public void testAutoPairingManager_onMatchEvents() {
        mDut.setFrameworkOffloadedPairingEnabled(true);
        AwarePairingConfig pairingConfig = new AwarePairingConfig.Builder().build();
        mDut.onMatch(REQUESTOR_INSTANCE_ID, PEER_MAC, SSI, MATCH_FILTER, 0, 0, 0, null, null,
                pairingConfig, new ArrayList<>(), mMockWifiInfo);
        verify(mMockAutoPairingManager).onMatch(anyInt(), eq(pairingConfig), eq(SSI));

        mDut.onMatchExpired(REQUESTOR_INSTANCE_ID);
        verify(mMockAutoPairingManager).onMatchExpired(anyInt());
    }

    @Test
    public void testAutoPairingManager_onPairingAndBootstrappingEvents() throws Exception {
        mDut.setFrameworkOffloadedPairingEnabled(true);
        AwarePairingConfig pairingConfig = new AwarePairingConfig.Builder().build();
        int peerId = mDut.getPeerIdOrAddIfNew(REQUESTOR_INSTANCE_ID, PEER_MAC, 0, mMockWifiInfo);

        mDut.onBootStrappingConfirmReceived(peerId, true, 1);
        verify(mMockAutoPairingManager).onBootStrappingConfirmReceived(CLIENT_ID, SESSION_ID,
                peerId, true, 1);

        mDut.onPairingRequestReceived(PEER_MAC, 1234);
        verify(mMockAutoPairingManager).onPairingRequestReceived(eq(CLIENT_ID), eq(SESSION_ID),
                eq(peerId), eq(1234));

        mDut.onPairingConfirmReceived(peerId, true, "alias", 0);
        verify(mMockAutoPairingManager).onPairingConfirmReceived(peerId, true);
        verify(mMockCallback).onPairingSetupConfirmed(peerId, true, "alias");

        mDut.onPairingConfirmReceived(peerId, true, "alias", 1);
        verify(mMockAutoPairingManager, times(2)).onPairingConfirmReceived(peerId, true);
        verify(mMockCallback).onPairingVerificationConfirmed(peerId, true, "alias");

        // Verify that the session callbacks are never called.
        verify(mMockCallback, never()).onPairingSetupRequestReceived(anyInt(), anyInt());
        verify(mMockCallback, never()).onBootstrappingVerificationConfirmed(anyInt(), anyBoolean(),
                anyInt(), any());
    }

    @Test
    public void testAutoPairingManager_initiatePairingAndBootstrappingFailure() throws Exception {
        // Auto-pairing is enabled.
        mDut.setFrameworkOffloadedPairingEnabled(true);
        int peerId = 1234;

        // Bootstrapping & Pairing initiate failure should be handled by the auto-pairing manager.
        mDut.initiateBootstrapping((short) 1, peerId, 1, null, false, null);
        verify(mMockAutoPairingManager).onBootStrappingConfirmReceived(anyInt(), anyInt(),
                eq(peerId), eq(false), anyInt());
        mDut.initiatePairing((short) 1, peerId, "password", 0, null, null, 0, 0, null);
        verify(mMockAutoPairingManager).onPairingConfirmReceived(peerId, false);
        mDut.respondToPairingRequest((short) 1, peerId, 1, true, null, 0, null, "password", 0, 0,
                null);
        verify(mMockAutoPairingManager, times(2)).onPairingConfirmReceived(peerId, false);

        // Verify that the session callbacks are called.
        verify(mMockCallback, times(2)).onPairingSetupConfirmed(eq(peerId), eq(false), isNull());

        // Verify that the session callbacks are never called.
        verify(mMockCallback, never()).onPairingSetupRequestReceived(anyInt(), anyInt());
        verify(mMockCallback, never()).onPairingVerificationConfirmed(anyInt(), anyBoolean(),
                any());
        verify(mMockCallback, never()).onBootstrappingVerificationConfirmed(anyInt(), anyBoolean(),
                anyInt(), any());
    }

    @Test
    public void testAutoPairingManager_terminate() {
        mDut.setFrameworkOffloadedPairingEnabled(true);
        mDut.setFrameworkOffloadedPairingEnabled(false);
        verify(mMockAutoPairingManager).terminate();

        mDut.terminate();
        verify(mMockAutoPairingManager, times(2)).terminate();
    }

    @Test
    public void testOnMatch_extractsOriginalSsi() throws Exception {
        mDut.setFrameworkOffloadedPairingEnabled(true);
        byte[] originalSsi = new byte[] {5, 6, 7};
        byte[] autoPairingSsi = WifiAwareAutoPairingManager.generateSsiForAutoPairing(originalSsi,
                "Android1234");

        AwarePairingConfig pairingConfig = new AwarePairingConfig.Builder().build();
        mDut.onMatch(REQUESTOR_INSTANCE_ID, PEER_MAC, autoPairingSsi, MATCH_FILTER, 0, 0, 0, null,
                null, pairingConfig, new ArrayList<>(), mMockWifiInfo);

        verify(mMockAutoPairingManager).onMatch(anyInt(), eq(pairingConfig), eq(autoPairingSsi));
        verify(mMockCallback).onMatch(anyInt(), eq(originalSsi), eq(MATCH_FILTER), anyInt(),
                any(), any(), eq(pairingConfig), any());
    }

    @Test
    public void testOnMatch_extractsEmptyOriginalSsi() throws Exception {
        mDut.setFrameworkOffloadedPairingEnabled(true);
        byte[] originalSsi = new byte[0];
        byte[] autoPairingSsi = WifiAwareAutoPairingManager.generateSsiForAutoPairing(originalSsi,
                "Android1234");

        AwarePairingConfig pairingConfig = new AwarePairingConfig.Builder().build();
        mDut.onMatch(REQUESTOR_INSTANCE_ID, PEER_MAC, autoPairingSsi, MATCH_FILTER, 0, 0, 0, null,
                null, pairingConfig, new ArrayList<>(), mMockWifiInfo);

        verify(mMockCallback).onMatch(anyInt(), eq(originalSsi), eq(MATCH_FILTER), anyInt(),
                any(), any(), eq(pairingConfig), any());
    }

    @Test
    public void testOnMatch_noOriginalSsi() throws Exception {
        mDut.setFrameworkOffloadedPairingEnabled(true);
        byte[] ssi = new byte[] {1, 2, 3};

        AwarePairingConfig pairingConfig = new AwarePairingConfig.Builder().build();
        mDut.onMatch(REQUESTOR_INSTANCE_ID, PEER_MAC, ssi, MATCH_FILTER, 0, 0, 0, null, null,
                pairingConfig, new ArrayList<>(), mMockWifiInfo);

        verify(mMockCallback).onMatch(anyInt(), eq(ssi), eq(MATCH_FILTER), anyInt(),
                any(), any(), eq(pairingConfig), any());
    }

    @Test
    public void testOnMatchWithDistance_extractsOriginalSsi() throws Exception {
        mDut.setFrameworkOffloadedPairingEnabled(true);
        byte[] originalSsi = new byte[] {5, 6, 7};
        byte[] autoPairingSsi = WifiAwareAutoPairingManager.generateSsiForAutoPairing(originalSsi,
                "Android1234");

        AwarePairingConfig pairingConfig = new AwarePairingConfig.Builder().build();
        mDut.onMatch(REQUESTOR_INSTANCE_ID, PEER_MAC, autoPairingSsi, MATCH_FILTER, 1, 1000, 0,
                null, null, pairingConfig, new ArrayList<>(), mMockWifiInfo);

        verify(mMockCallback).onMatchWithDistance(anyInt(), eq(originalSsi), eq(MATCH_FILTER),
                eq(1000), anyInt(), any(), any(), eq(pairingConfig), any());
    }
}
