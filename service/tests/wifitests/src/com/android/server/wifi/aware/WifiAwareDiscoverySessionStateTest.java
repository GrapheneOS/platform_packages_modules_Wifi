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
import static org.mockito.Mockito.mock;

import android.net.wifi.OuiKeyedData;
import android.net.wifi.WifiInfo;
import android.net.wifi.aware.AwarePairingConfig;
import android.net.wifi.aware.IWifiAwareDiscoverySessionCallback;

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

    private WifiAwareDiscoverySessionState mDut;

    private static final int SESSION_ID = 123;
    private static final byte PUB_SUB_ID = 15;
    private static final int CLIENT_ID = 1000;
    private static final int REQUESTOR_INSTANCE_ID = 10;
    private static final byte[] PEER_MAC = new byte[] {0, 1, 2, 3, 4, 5};
    private static final byte[] SSI = new byte[] {10, 11, 12};
    private static final byte[] MATCH_FILTER = new byte[] {1, 2};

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
                        CLIENT_ID);
    }

    @Test
    public void testDiscoverySessionStatePeerIdMapping() {
        int instanceId = 123;
        byte[] mac1 = new byte[] {0x00, 0x11, 0x22, 0x33, 0x44, 0x55};
        byte[] mac2 = new byte[] {0x12, 0x13, 0x14, 0x15, 0x16, 0x17};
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
                        /* clientId= */ 10);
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
                        /* clientId= */ 10);

        assertFalse(session.isFrameworkOffloadedPairingEnabled());
        assertNull(session.getSelfServiceSpecificInfo());

        byte[] ssi = new byte[] {10, 20, 30};
        session.setFrameworkOffloadedPairingEnabled(true);
        session.setSelfServiceSpecificInfo(ssi);

        assertTrue(session.isFrameworkOffloadedPairingEnabled());
        assertArrayEquals(ssi, session.getSelfServiceSpecificInfo());
    }
}
