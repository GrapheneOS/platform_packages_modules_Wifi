/*
 * Copyright (C) 2022 The Android Open Source Project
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

import static junit.framework.Assert.assertEquals;
import static junit.framework.Assert.assertFalse;
import static junit.framework.Assert.assertNull;
import static junit.framework.Assert.assertTrue;

import static org.mockito.Mockito.*;

import android.net.MacAddress;
import android.net.wifi.aware.ConfigRequest;
import android.net.wifi.aware.PublishConfig;
import android.net.wifi.aware.SubscribeConfig;
import android.net.wifi.aware.WifiAwareDataPathSecurityConfig;

import com.android.server.wifi.WifiBaseTest;
import com.android.server.wifi.aware.Capabilities;

import org.junit.Before;
import org.junit.Test;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

public class WifiNanIfaceTest extends WifiBaseTest {
    // HAL mocks
    @Mock android.hardware.wifi.V1_0.IWifiNanIface mIWifiNanIfaceHidlMock;
    @Mock android.hardware.wifi.IWifiNanIface mIWifiNanIfaceAidlMock;

    // Framework HIDL/AIDL implementation mocks
    @Mock WifiNanIfaceHidlImpl mWifiNanIfaceHidlImplMock;
    @Mock WifiNanIfaceAidlImpl mWifiNanIfaceAidlImplMock;

    private WifiNanIface mDut;

    private class WifiNanIfaceSpy extends WifiNanIface {
        WifiNanIfaceSpy(android.hardware.wifi.V1_0.IWifiNanIface nanIface) {
            super(nanIface);
        }

        WifiNanIfaceSpy(android.hardware.wifi.IWifiNanIface nanIface) {
            super(nanIface);
        }

        @Override
        protected WifiNanIfaceHidlImpl createWifiNanIfaceHidlImplMockable(
                android.hardware.wifi.V1_0.IWifiNanIface nanIface) {
            return mWifiNanIfaceHidlImplMock;
        }

        @Override
        protected WifiNanIfaceAidlImpl createWifiNanIfaceAidlImplMockable(
                android.hardware.wifi.IWifiNanIface nanIface) {
            return mWifiNanIfaceAidlImplMock;
        }
    }

    private class NullWifiNanIfaceSpy extends WifiNanIface {
        NullWifiNanIfaceSpy() {
            super(mIWifiNanIfaceAidlMock);
        }

        @Override
        protected WifiNanIfaceAidlImpl createWifiNanIfaceAidlImplMockable(
                android.hardware.wifi.IWifiNanIface nanIface) {
            return null;
        }
    }

    @Before
    public void setup() throws Exception {
        MockitoAnnotations.initMocks(this);
        mDut = new WifiNanIfaceSpy(mIWifiNanIfaceAidlMock);
    }

    /**
     * Test that we can initialize using the HIDL implementation.
     */
    @Test
    public void testInitWithHidlImpl() {
        mDut = new WifiNanIfaceSpy(mIWifiNanIfaceHidlMock);
        mDut.getName();
        verify(mWifiNanIfaceHidlImplMock).getName();
        verify(mWifiNanIfaceAidlImplMock, never()).getName();
    }

    /**
     * Test the case where the creation of the xIDL implementation
     * fails, so mWifiNanIface is null.
     */
    @Test
    public void testInitFailureCase() {
        mDut = new NullWifiNanIfaceSpy();
        assertNull(mDut.getName());
        verify(mWifiNanIfaceHidlImplMock, never()).getName();
        verify(mWifiNanIfaceAidlImplMock, never()).getName();
    }

    @Test
    public void testGetName() {
        HalTestUtils.verifyReturnValue(
                () -> mDut.getName(),
                mWifiNanIfaceAidlImplMock.getName(),
                "wlan0");
        verify(mWifiNanIfaceAidlImplMock).getName();
    }

    @Test
    public void testEnableVerboseLogging() {
        mDut.enableVerboseLogging(true);
        verify(mWifiNanIfaceAidlImplMock).enableVerboseLogging(true);
    }

    @Test
    public void testRegisterFrameworkCallback() {
        WifiNanIface.Callback callback = mock(WifiNanIface.Callback.class);
        HalTestUtils.verifyReturnValue(
                () -> mDut.registerFrameworkCallback(callback),
                mWifiNanIfaceAidlImplMock.registerFrameworkCallback(callback),
                true);
    }

    @Test
    public void testGetCapabilities() {
        HalTestUtils.verifyReturnValue(
                () -> mDut.getCapabilities((short) 10),
                mWifiNanIfaceAidlImplMock.getCapabilities((short) 10),
                true);
    }

    @Test
    public void testEnableAndConfigure() {
        ConfigRequest configRequest = mock(ConfigRequest.class);
        WifiNanIface.PowerParameters powerParameters = mock(WifiNanIface.PowerParameters.class);
        HalTestUtils.verifyReturnValue(
                () -> mDut.enableAndConfigure((short) 12, configRequest, true, false, true,
                        36, 5, 120, powerParameters),
                mWifiNanIfaceAidlImplMock.enableAndConfigure((short) 12, configRequest, true,
                        false, true, 36, 5, 120, powerParameters),
                true);
    }

    @Test
    public void testDisable() {
        HalTestUtils.verifyReturnValue(
                () -> mDut.disable((short) 15),
                mWifiNanIfaceAidlImplMock.disable((short) 15),
                true);
    }

    @Test
    public void testPublish() {
        PublishConfig publishConfig = mock(PublishConfig.class);
        byte[] nik = new byte[]{1};
        byte[] sdeaHeader = new byte[]{2};
        HalTestUtils.verifyReturnValue(
                () -> mDut.publish((short) 20, (byte) 2, publishConfig, nik, sdeaHeader),
                mWifiNanIfaceAidlImplMock.publish((short) 20, (byte) 2, publishConfig, nik,
                        sdeaHeader),
                true);
    }

    @Test
    public void testSubscribe() {
        SubscribeConfig subscribeConfig = mock(SubscribeConfig.class);
        byte[] nik = new byte[]{1};
        byte[] sdeaHeader = new byte[]{2};
        HalTestUtils.verifyReturnValue(
                () -> mDut.subscribe((short) 25, (byte) 3, subscribeConfig, nik, sdeaHeader),
                mWifiNanIfaceAidlImplMock.subscribe((short) 25, (byte) 3, subscribeConfig, nik,
                        sdeaHeader),
                true);
    }

    @Test
    public void testSendMessage() {
        MacAddress dest = MacAddress.fromString("02:00:00:00:00:00");
        byte[] message = new byte[]{3};
        byte[] sdeaHeader = new byte[]{4};
        HalTestUtils.verifyReturnValue(
                () -> mDut.sendMessage((short) 30, (byte) 4, 100, dest, message, sdeaHeader),
                mWifiNanIfaceAidlImplMock.sendMessage((short) 30, (byte) 4, 100, dest, message,
                        sdeaHeader),
                true);
    }

    @Test
    public void testStopPublish() {
        HalTestUtils.verifyReturnValue(
                () -> mDut.stopPublish((short) 35, (byte) 5),
                mWifiNanIfaceAidlImplMock.stopPublish((short) 35, (byte) 5),
                true);
    }

    @Test
    public void testStopSubscribe() {
        HalTestUtils.verifyReturnValue(
                () -> mDut.stopSubscribe((short) 40, (byte) 6),
                mWifiNanIfaceAidlImplMock.stopSubscribe((short) 40, (byte) 6),
                true);
    }

    @Test
    public void testCreateAwareNetworkInterface() {
        HalTestUtils.verifyReturnValue(
                () -> mDut.createAwareNetworkInterface((short) 45, "aware0"),
                mWifiNanIfaceAidlImplMock.createAwareNetworkInterface((short) 45, "aware0"),
                true);
    }

    @Test
    public void testDeleteAwareNetworkInterface() {
        HalTestUtils.verifyReturnValue(
                () -> mDut.deleteAwareNetworkInterface((short) 50, "aware0"),
                mWifiNanIfaceAidlImplMock.deleteAwareNetworkInterface((short) 50, "aware0"),
                true);
    }

    @Test
    public void testInitiateDataPath() {
        MacAddress peer = MacAddress.fromString("02:00:00:00:00:00");
        Capabilities capabilities = mock(Capabilities.class);
        WifiAwareDataPathSecurityConfig securityConfig =
                mock(WifiAwareDataPathSecurityConfig.class);
        byte[] appInfo = new byte[]{5};
        HalTestUtils.verifyReturnValue(
                () -> mDut.initiateDataPath((short) 55, 200, 1, 6, peer, "aware0", true,
                        appInfo, capabilities, securityConfig, (byte) 7, true),
                mWifiNanIfaceAidlImplMock.initiateDataPath((short) 55, 200, 1, 6, peer,
                        "aware0", true, appInfo, capabilities, securityConfig, (byte) 7, true),
                true);
    }

    @Test
    public void testRespondToDataPathRequest() {
        Capabilities capabilities = mock(Capabilities.class);
        WifiAwareDataPathSecurityConfig securityConfig =
                mock(WifiAwareDataPathSecurityConfig.class);
        byte[] appInfo = new byte[]{6};
        byte[] peerMac = new byte[]{1, 2, 3};
        byte[] ndiInitMac = new byte[]{4, 5, 6};
        HalTestUtils.verifyReturnValue(
                () -> mDut.respondToDataPathRequest((short) 60, true, 300, "aware0", appInfo,
                        false, capabilities, securityConfig, (byte) 8, false, peerMac,
                        ndiInitMac),
                mWifiNanIfaceAidlImplMock.respondToDataPathRequest((short) 60, true, 300,
                        "aware0", appInfo, false, capabilities, securityConfig, (byte) 8, false,
                        peerMac, ndiInitMac),
                true);
    }

    @Test
    public void testEndDataPath() {
        HalTestUtils.verifyReturnValue(
                () -> mDut.endDataPath((short) 65, 400),
                mWifiNanIfaceAidlImplMock.endDataPath((short) 65, 400),
                true);
    }

    @Test
    public void testInitiatePairing() {
        MacAddress peer = MacAddress.fromString("02:00:00:00:00:00");
        byte[] pairingIdentityKey = new byte[]{7};
        byte[] pmk = new byte[]{8};
        HalTestUtils.verifyReturnValue(
                () -> mDut.initiatePairing((short) 70, 500, peer, pairingIdentityKey, true,
                        1, pmk, "password", 2, 3),
                mWifiNanIfaceAidlImplMock.initiateNanPairingRequest((short) 70, 500, peer,
                        pairingIdentityKey, true, 1, pmk, "password", 2, 3),
                true);
    }

    @Test
    public void testEndPairing() {
        HalTestUtils.verifyReturnValue(
                () -> mDut.endPairing((short) 75, 600),
                mWifiNanIfaceAidlImplMock.endPairing((short) 75, 600),
                true);
    }

    @Test
    public void testRespondToPairingRequest() {
        byte[] pairingIdentityKey = new byte[]{9};
        byte[] pmk = new byte[]{10};
        HalTestUtils.verifyReturnValue(
                () -> mDut.respondToPairingRequest((short) 80, 700, true, pairingIdentityKey,
                        false, 2, pmk, "password", 3, 4),
                mWifiNanIfaceAidlImplMock.respondToPairingRequest((short) 80, 700, true,
                        pairingIdentityKey, false, 2, pmk, "password", 3, 4),
                true);
    }

    @Test
    public void testInitiateBootstrapping() {
        MacAddress peer = MacAddress.fromString("02:00:00:00:00:00");
        byte[] cookie = new byte[]{11};
        byte[] ssi = new byte[]{12};
        byte[] sdeaHeader = new byte[]{13};
        HalTestUtils.verifyReturnValue(
                () -> mDut.initiateBootstrapping((short) 85, 800, peer, 1, cookie, (byte) 9,
                        true, ssi, sdeaHeader),
                mWifiNanIfaceAidlImplMock.initiateNanBootstrappingRequest((short) 85, 800, peer,
                        1, cookie, (byte) 9, true, ssi, sdeaHeader),
                true);
    }

    @Test
    public void testRespondToBootstrappingRequest() {
        HalTestUtils.verifyReturnValue(
                () -> mDut.respondToBootstrappingRequest((short) 90, 900, false, (byte) 10, 2),
                mWifiNanIfaceAidlImplMock.respondToNanBootstrappingRequest((short) 90, 900, false,
                        (byte) 10, 2),
                true);
    }

    @Test
    public void testSuspendRequest() {
        HalTestUtils.verifyReturnValue(
                () -> mDut.suspendRequest((short) 95, (byte) 11),
                mWifiNanIfaceAidlImplMock.suspend((short) 95, (byte) 11),
                true);
    }

    @Test
    public void testResumeRequest() {
        HalTestUtils.verifyReturnValue(
                () -> mDut.resumeRequest((short) 100, (byte) 12),
                mWifiNanIfaceAidlImplMock.resume((short) 100, (byte) 12),
                true);
    }

    @Test
    public void testNanClusterEventType() {
        // fromHidl
        assertEquals(WifiNanIface.NanClusterEventType.DISCOVERY_MAC_ADDRESS_CHANGED,
                WifiNanIface.NanClusterEventType.fromHidl(android.hardware.wifi.V1_0
                        .NanClusterEventType.DISCOVERY_MAC_ADDRESS_CHANGED));
        assertEquals(WifiNanIface.NanClusterEventType.STARTED_CLUSTER,
                WifiNanIface.NanClusterEventType.fromHidl(
                        android.hardware.wifi.V1_0.NanClusterEventType.STARTED_CLUSTER));
        assertEquals(WifiNanIface.NanClusterEventType.JOINED_CLUSTER,
                WifiNanIface.NanClusterEventType.fromHidl(
                        android.hardware.wifi.V1_0.NanClusterEventType.JOINED_CLUSTER));
        assertEquals(-1, WifiNanIface.NanClusterEventType.fromHidl(-1));

        // fromAidl
        assertEquals(WifiNanIface.NanClusterEventType.DISCOVERY_MAC_ADDRESS_CHANGED,
                WifiNanIface.NanClusterEventType.fromAidl(
                        android.hardware.wifi.NanClusterEventType.DISCOVERY_MAC_ADDRESS_CHANGED));
        assertEquals(WifiNanIface.NanClusterEventType.STARTED_CLUSTER,
                WifiNanIface.NanClusterEventType.fromAidl(
                        android.hardware.wifi.NanClusterEventType.STARTED_CLUSTER));
        assertEquals(WifiNanIface.NanClusterEventType.JOINED_CLUSTER,
                WifiNanIface.NanClusterEventType.fromAidl(
                        android.hardware.wifi.NanClusterEventType.JOINED_CLUSTER));
        assertEquals(-1, WifiNanIface.NanClusterEventType.fromAidl(-1));
    }

    @Test
    public void testNanDataPathChannelCfg() {
        // toHidl
        assertEquals(android.hardware.wifi.V1_0.NanDataPathChannelCfg.CHANNEL_NOT_REQUESTED,
                WifiNanIface.NanDataPathChannelCfg.toHidl(
                        WifiNanIface.NanDataPathChannelCfg.CHANNEL_NOT_REQUESTED));
        assertEquals(android.hardware.wifi.V1_0.NanDataPathChannelCfg.REQUEST_CHANNEL_SETUP,
                WifiNanIface.NanDataPathChannelCfg.toHidl(
                        WifiNanIface.NanDataPathChannelCfg.REQUEST_CHANNEL_SETUP));
        assertEquals(android.hardware.wifi.V1_0.NanDataPathChannelCfg.FORCE_CHANNEL_SETUP,
                WifiNanIface.NanDataPathChannelCfg.toHidl(
                        WifiNanIface.NanDataPathChannelCfg.FORCE_CHANNEL_SETUP));
        assertEquals(-1, WifiNanIface.NanDataPathChannelCfg.toHidl(-1));

        // toAidl
        assertEquals(android.hardware.wifi.NanDataPathChannelCfg.CHANNEL_NOT_REQUESTED,
                WifiNanIface.NanDataPathChannelCfg.toAidl(
                        WifiNanIface.NanDataPathChannelCfg.CHANNEL_NOT_REQUESTED));
        assertEquals(android.hardware.wifi.NanDataPathChannelCfg.REQUEST_CHANNEL_SETUP,
                WifiNanIface.NanDataPathChannelCfg.toAidl(
                        WifiNanIface.NanDataPathChannelCfg.REQUEST_CHANNEL_SETUP));
        assertEquals(android.hardware.wifi.NanDataPathChannelCfg.FORCE_CHANNEL_SETUP,
                WifiNanIface.NanDataPathChannelCfg.toAidl(
                        WifiNanIface.NanDataPathChannelCfg.FORCE_CHANNEL_SETUP));
        assertEquals(-1, WifiNanIface.NanDataPathChannelCfg.toAidl(-1));
    }

    @Test
    public void testNanRangingIndication() {
        // fromHidl
        int hidlVal = android.hardware.wifi.V1_0.NanRangingIndication.CONTINUOUS_INDICATION_MASK
                | android.hardware.wifi.V1_0.NanRangingIndication.INGRESS_MET_MASK;
        int result = WifiNanIface.NanRangingIndication.fromHidl(hidlVal);
        assertTrue((result & WifiNanIface.NanRangingIndication.CONTINUOUS_INDICATION_MASK) != 0);
        assertTrue((result & WifiNanIface.NanRangingIndication.INGRESS_MET_MASK) != 0);
        assertFalse((result & WifiNanIface.NanRangingIndication.EGRESS_MET_MASK) != 0);

        // fromAidl
        int aidlVal = android.hardware.wifi.NanRangingIndication.EGRESS_MET_MASK;
        int resultAidl = WifiNanIface.NanRangingIndication.fromAidl(aidlVal);
        assertFalse((resultAidl & WifiNanIface.NanRangingIndication
                .CONTINUOUS_INDICATION_MASK) != 0);
        assertFalse((resultAidl & WifiNanIface.NanRangingIndication.INGRESS_MET_MASK) != 0);
        assertTrue((resultAidl & WifiNanIface.NanRangingIndication.EGRESS_MET_MASK) != 0);
    }

    @Test
    public void testNanStatusCode() {
        // fromHidl
        assertEquals(WifiNanIface.NanStatusCode.SUCCESS,
                WifiNanIface.NanStatusCode.fromHidl(android.hardware.wifi.V1_0.NanStatusType
                        .SUCCESS));
        assertEquals(WifiNanIface.NanStatusCode.INTERNAL_FAILURE,
                WifiNanIface.NanStatusCode.fromHidl(android.hardware.wifi.V1_0.NanStatusType
                        .INTERNAL_FAILURE));
        assertEquals(WifiNanIface.NanStatusCode.UNSUPPORTED_CONCURRENCY_NAN_DISABLED,
                WifiNanIface.NanStatusCode.fromHidl(
                        android.hardware.wifi.V1_0.NanStatusType
                                .UNSUPPORTED_CONCURRENCY_NAN_DISABLED));
        assertEquals(-1, WifiNanIface.NanStatusCode.fromHidl(-1));

        // fromAidl
        assertEquals(WifiNanIface.NanStatusCode.SUCCESS,
                WifiNanIface.NanStatusCode.fromAidl(android.hardware.wifi.NanStatusCode.SUCCESS));
        assertEquals(WifiNanIface.NanStatusCode.INTERNAL_FAILURE,
                WifiNanIface.NanStatusCode.fromAidl(android.hardware.wifi.NanStatusCode
                        .INTERNAL_FAILURE));
        assertEquals(WifiNanIface.NanStatusCode.NO_CONNECTION,
                WifiNanIface.NanStatusCode.fromAidl(android.hardware.wifi.NanStatusCode
                        .NO_CONNECTION));
        assertEquals(-1, WifiNanIface.NanStatusCode.fromAidl(-1));
    }
}
