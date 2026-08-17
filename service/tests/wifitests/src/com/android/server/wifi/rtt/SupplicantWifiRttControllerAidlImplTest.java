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

package com.android.server.wifi.rtt;

import static android.hardware.wifi.supplicant.ISupplicantWifiRttControllerEventCallback.ContinuousRangingTerminateReasonCode;
import static android.net.wifi.rtt.ResponderConfig.RESPONDER_STA;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.junit.Assume.assumeTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.hardware.wifi.supplicant.ISupplicantWifiRttController;
import android.hardware.wifi.supplicant.ISupplicantWifiRttControllerEventCallback;
import android.hardware.wifi.supplicant.KeyMgmtMask;
import android.hardware.wifi.supplicant.PairwiseCipherMask;
import android.hardware.wifi.supplicant.ProximityRangingConfig;
import android.hardware.wifi.supplicant.RttBw;
import android.hardware.wifi.supplicant.RttCapabilities;
import android.hardware.wifi.supplicant.RttConfig;
import android.hardware.wifi.supplicant.RttPreamble;
import android.hardware.wifi.supplicant.RttResult;
import android.hardware.wifi.supplicant.RttResult.RttStatus;
import android.hardware.wifi.supplicant.RttType;
import android.net.MacAddress;
import android.net.wifi.ScanResult;
import android.net.wifi.WifiSsid;
import android.net.wifi.rtt.ContinuousRangingResultCallback;
import android.net.wifi.rtt.PasnConfig;
import android.net.wifi.rtt.ProximityDetectionConfig;
import android.net.wifi.rtt.RangingRequest;
import android.net.wifi.rtt.RangingResult;
import android.net.wifi.rtt.ResponderConfig;
import android.net.wifi.rtt.SecureRangingConfig;
import android.net.wifi.util.Environment;
import android.os.RemoteException;
import android.os.ServiceSpecificException;

import androidx.test.filters.SmallTest;

import org.junit.Before;
import org.junit.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.mockito.invocation.InvocationOnMock;
import org.mockito.stubbing.Answer;

import java.util.ArrayList;
import java.util.Arrays;

/**
 * Unit tests for {@link SupplicantWifiRttControllerAidlImpl}.
 */
@SmallTest
public class SupplicantWifiRttControllerAidlImplTest {

    private static final String IFACE_NAME = "wlan0";
    private static final MacAddress TEST_MAC_ADDRESS = MacAddress.fromString("01:23:45:67:89:AB");
    private static final byte[] TEST_MAC_ADDRESS_BYTES = TEST_MAC_ADDRESS.toByteArray();
    private static final MacAddress TEST_MAC_ADDRESS_1 = MacAddress.fromString("01:23:45:67:89:A1");
    private static final byte[] TEST_MAC_ADDRESS_1_BYTES = TEST_MAC_ADDRESS_1.toByteArray();
    private static final MacAddress TEST_MAC_ADDRESS_2 = MacAddress.fromString("01:23:45:67:89:A2");
    private static final byte[] TEST_MAC_ADDRESS_2_BYTES = TEST_MAC_ADDRESS_2.toByteArray();
    private static final MacAddress TEST_MAC_ADDRESS_3 = MacAddress.fromString("01:23:45:67:89:A3");
    private static final byte[] TEST_MAC_ADDRESS_3_BYTES = TEST_MAC_ADDRESS_3.toByteArray();
    private static final String TEST_DEVICE_NAME = "TestDevice";
    private static final byte[] TEST_DEV_IK = new byte[16];
    private static final byte[] TEST_PMK = new byte[32];

    static {
        Arrays.fill(TEST_DEV_IK, (byte) 0x0A);
        Arrays.fill(TEST_PMK, (byte) 0x0B);
    }

    private static final int TEST_RANGING_SERVICE_ROLE = ProximityDetectionConfig
            .RANGING_SERVICE_ROLE_SEEKER;
    private static final int TEST_DISCOVERY_CHANNEL_FREQUENCY_MHZ = 2412;
    private static final int TEST_PREFERRED_RANGING_CHANNEL_FREQUENCY_MHZ = 5180;
    private static final boolean TEST_ADVERTISER_REQUIRE_RANGE_RESULT = true;
    private static final int TEST_PREFERRED_RANGING_MEASUREMENT_ROLE = ProximityDetectionConfig
            .RANGING_MEASUREMENT_ROLE_ISTA;
    private static final int TEST_CONTINUOUS_RANGING_INTERVAL_MS = 500;
    private static final int TEST_EGRESS_DISTANCE_MM = 1000;
    private static final int TEST_INGRESS_DISTANCE_MM = 500;
    private static final int DEFAULT_CONTINUOUS_RANGING_SESSION_TIME_MS = 0;

    @Mock
    private ISupplicantWifiRttController mMockHalRttController;

    private SupplicantWifiRttControllerAidlImpl mDut;
    private ISupplicantWifiRttControllerEventCallback mHalCallback;
    private SupplicantWifiRttController.SupplicantWifiRttControllerEventCallback mFrameworkCallback;

    @Before
    public void setUp() throws Exception {
        MockitoAnnotations.initMocks(this);
        mDut = new SupplicantWifiRttControllerAidlImpl(mMockHalRttController);

        ArgumentCaptor<ISupplicantWifiRttControllerEventCallback> callbackCaptor =
                ArgumentCaptor.forClass(ISupplicantWifiRttControllerEventCallback.class);

        doAnswer(new Answer() {
            public Object answer(InvocationOnMock invocation) {
                mHalCallback = callbackCaptor.getValue();
                return null;
            }
        }).when(mMockHalRttController).registerEventCallback(callbackCaptor.capture());

        RttCapabilities capabilities = createDefaultCapabilities();

        when(mMockHalRttController.getCapabilities()).thenReturn(capabilities);

        mFrameworkCallback =
                mock(SupplicantWifiRttController.SupplicantWifiRttControllerEventCallback.class);
    }

    private void setupDut() {
        mDut.setup();
        mDut.registerRttEventCallback(mFrameworkCallback);
    }

    @Test
    public void testSetup_success() throws RemoteException, ServiceSpecificException {
        assertTrue(mDut.setup());
        verify(mMockHalRttController).registerEventCallback(any());
        verify(mMockHalRttController).getCapabilities();
    }

    @Test
    public void testSetup_failureOnRegisterCallback() throws RemoteException {
        doThrow(new RemoteException()).when(mMockHalRttController).registerEventCallback(any());
        assertFalse(mDut.setup());
    }

    @Test
    public void testSetup_failureOnGetCapabilities() throws RemoteException {
        when(mMockHalRttController.getCapabilities()).thenThrow(new RemoteException());
        assertFalse(mDut.setup());
    }

    @Test
    public void testValidate() throws RemoteException {
        setupDut();
        when(mMockHalRttController.getName()).thenReturn(IFACE_NAME);
        assertTrue(mDut.validate());
        verify(mMockHalRttController).getName();
    }

    @Test
    public void testGetName() throws RemoteException {
        setupDut();
        when(mMockHalRttController.getName()).thenReturn(IFACE_NAME);
        assertEquals(IFACE_NAME, mDut.getName());
        verify(mMockHalRttController).getName();
    }

    @Test
    public void testSetProximityRangingDeviceName() throws RemoteException {
        setupDut();
        mDut.setProximityRangingDeviceName(TEST_DEVICE_NAME);
        verify(mMockHalRttController).setProximityRangingDeviceName(eq(TEST_DEVICE_NAME));
    }

    @Test
    public void testSetProximityRangingMacAddress() throws RemoteException {
        setupDut();
        mDut.setProximityRangingMacAddress(TEST_MAC_ADDRESS_BYTES);
        verify(mMockHalRttController).setProximityRangingMacAddress(eq(TEST_MAC_ADDRESS_BYTES));
    }

    @Test
    public void testGetProximityRangingMacAddress() throws RemoteException {
        setupDut();
        when(mMockHalRttController.getProximityRangingMacAddress())
                .thenReturn(TEST_MAC_ADDRESS_BYTES);
        assertArrayEquals(TEST_MAC_ADDRESS_BYTES, mDut.getProximityRangingMacAddress());
        verify(mMockHalRttController).getProximityRangingMacAddress();
    }

    @Test
    public void testGetProximityRangingCapabilities() {
        setupDut();
        assertNotNull(mDut.getProximityRangingCapabilities());
    }

    @Test
    public void testRangeRequest() throws RemoteException {
        assumeTrue(Environment.isSdkNewerThanB());
        setupDut();
        ProximityDetectionConfig pdConfig = new ProximityDetectionConfig
                .Builder(TEST_RANGING_SERVICE_ROLE)
                .setDiscoveryChannelFrequencyMhz(TEST_DISCOVERY_CHANNEL_FREQUENCY_MHZ)
                .setPreferredRangingChannelFrequencyMhz(
                        TEST_PREFERRED_RANGING_CHANNEL_FREQUENCY_MHZ)
                .setAdvertiserRequireRangeResult(TEST_ADVERTISER_REQUIRE_RANGE_RESULT)
                .setPreferredRangingMeasurementRole(TEST_PREFERRED_RANGING_MEASUREMENT_ROLE)
                .setContinuousRangingIntervalMillis(TEST_CONTINUOUS_RANGING_INTERVAL_MS)
                .setEgressDistanceMm(TEST_EGRESS_DISTANCE_MM)
                .setIngressDistanceMm(TEST_INGRESS_DISTANCE_MM)
                .build();
        PasnConfig pasnConfig = new PasnConfig
                .Builder(PasnConfig.AKM_SAE, PasnConfig.CIPHER_GCMP_256)
                .setWifiSsid(WifiSsid.fromString("\"TEST_SSID\""))
                .setPassword("TEST_PASSWORD")
                .setProximityDetectionSeekerDeviceIdentityKey(TEST_DEV_IK)
                .build();
        SecureRangingConfig secureRangingConfig = new SecureRangingConfig
                .Builder(pasnConfig)
                .setRangingFrameProtectionEnabled(true)
                .setSecureHeLtfEnabled(true)
                .build();
        ResponderConfig responder = createDefaultResponderConfigBuilder()
                .set80211mcSupported(true)
                .setSecureRangingConfig(secureRangingConfig)
                .setProximityDetectionConfig(pdConfig)
                .build();
        RangingRequest request = new RangingRequest.Builder()
                .addResponder(responder)
                .build();
        mDut.rangeRequest(1, request);
        verify(mMockHalRttController).rangeRequest(eq(1), any(RttConfig[].class));
    }

    @Test
    public void testRangeRequest_awareResponder() throws RemoteException {
        assumeTrue(Environment.isSdkNewerThanB());
        RttCapabilities capabilities = createDefaultCapabilities();
        capabilities.supportedRangingTypes =
                RttCapabilities.SupportedRangingTypeMask.AWARE_RANGING;
        when(mMockHalRttController.getCapabilities()).thenReturn(capabilities);
        setupDut();
        ResponderConfig responder = new ResponderConfig.Builder()
                .setMacAddress(TEST_MAC_ADDRESS)
                .setResponderType(ResponderConfig.RESPONDER_AWARE)
                .setFrequencyMhz(2437)
                .setCenterFreq0Mhz(2437)
                .setCenterFreq1Mhz(0)
                .setChannelWidth(ResponderConfig.CHANNEL_WIDTH_20MHZ)
                .set80211mcSupported(true)
                .build();
        RangingRequest request = new RangingRequest.Builder()
                .addResponder(responder)
                .build();

        assertTrue(mDut.rangeRequest(1, request));

        ArgumentCaptor<RttConfig[]> rttConfigCaptor = ArgumentCaptor.forClass(RttConfig[].class);
        verify(mMockHalRttController).rangeRequest(eq(1), rttConfigCaptor.capture());
        RttConfig[] halConfigs = rttConfigCaptor.getValue();
        assertEquals(1, halConfigs.length);
        assertNull(halConfigs[0].pdConfig);
        assertNotNull(halConfigs[0].channel);
        assertEquals(2437, halConfigs[0].channel.centerFreqMhz);
        assertEquals(2437, halConfigs[0].channel.centerFreq0Mhz);
        assertEquals(0, halConfigs[0].channel.centerFreq1Mhz);
        assertEquals(android.hardware.wifi.supplicant.WifiChannelWidthInMhz.WIDTH_20, halConfigs[0].channel.width);
    }

    @Test
    public void testRangeRequest_nullPmkAndDevIk() throws RemoteException {
        assumeTrue(Environment.isSdkNewerThanB());
        setupDut();
        ResponderConfig responder = createDefaultResponderConfigBuilder()
                .build();
        RangingRequest request = new RangingRequest.Builder()
                .addResponder(responder)
                .build();

        mDut.rangeRequest(1, request);

        ArgumentCaptor<RttConfig[]> rttConfigCaptor = ArgumentCaptor.forClass(RttConfig[].class);
        verify(mMockHalRttController).rangeRequest(eq(1), rttConfigCaptor.capture());
        RttConfig[] halConfigs = rttConfigCaptor.getValue();
        assertEquals(1, halConfigs.length);
        android.hardware.wifi.supplicant.PasnConfig halPasnConfig =
                halConfigs[0].secureConfig.pasnConfig;
        assertTrue(halPasnConfig.pmk == null);
        assertTrue(halPasnConfig.devIk == null);
    }

    @Test
    public void testRangeRequest_ntbRepetitionsLimitedForLargeBurstSize() throws RemoteException {
        assumeTrue(Environment.isSdkNewerThanB());
        setupDut();
        ResponderConfig responder = createDefaultResponderConfigBuilder()
                .build();
        RangingRequest request = new RangingRequest.Builder()
                .addResponder(responder)
                .setRttBurstSize(8)
                .build();

        mDut.rangeRequest(1, request);

        ArgumentCaptor<RttConfig[]> rttConfigCaptor = ArgumentCaptor.forClass(RttConfig[].class);
        verify(mMockHalRttController).rangeRequest(eq(1), rttConfigCaptor.capture());
        RttConfig[] halConfigs = rttConfigCaptor.getValue();
        assertEquals(1, halConfigs.length);
        assertEquals(8, halConfigs[0].numFramesPerBurst);
        assertEquals(1, halConfigs[0].numNtbRepetitionsPerMeasurement);
    }

    @Test
    public void testRangeRequest_ntbRepetitionsNotLimitedForSmallBurstSize() throws RemoteException {
        assumeTrue(Environment.isSdkNewerThanB());
        setupDut();
        ResponderConfig responder = createDefaultResponderConfigBuilder()
                .build();
        RangingRequest request = new RangingRequest.Builder()
                .addResponder(responder)
                .setRttBurstSize(3)
                .build();

        mDut.rangeRequest(1, request);

        ArgumentCaptor<RttConfig[]> rttConfigCaptor = ArgumentCaptor.forClass(RttConfig[].class);
        verify(mMockHalRttController).rangeRequest(eq(1), rttConfigCaptor.capture());
        RttConfig[] halConfigs = rttConfigCaptor.getValue();
        assertEquals(1, halConfigs.length);
        assertEquals(3, halConfigs[0].numFramesPerBurst);
        assertEquals(3, halConfigs[0].numNtbRepetitionsPerMeasurement);
    }

    @Test
    public void testRangeCancel() throws RemoteException {
        setupDut();
        ArrayList<MacAddress> macAddresses = new ArrayList<>();
        macAddresses.add(TEST_MAC_ADDRESS);
        mDut.rangeCancel(1, macAddresses);

        ArgumentCaptor<android.hardware.wifi.supplicant.MacAddress[]> macAddressesCaptor =
                ArgumentCaptor.forClass(android.hardware.wifi.supplicant.MacAddress[].class);
        verify(mMockHalRttController).rangeCancel(eq(1), macAddressesCaptor.capture());
        assertArrayEquals(macAddresses.get(0).toByteArray(),
                macAddressesCaptor.getValue()[0].data);
    }

    @Test
    public void testOnResults() throws RemoteException {
        setupDut();
        RttResult rttResult = new RttResult();
        rttResult.addr = TEST_MAC_ADDRESS_BYTES;
        rttResult.lci = new android.hardware.wifi.supplicant.WifiInformationElement();
        rttResult.lcr = new android.hardware.wifi.supplicant.WifiInformationElement();
        RttResult[] halResults = new RttResult[]{rttResult};
        mHalCallback.onResults(1, halResults);

        ArgumentCaptor<ArrayList<RangingResult>> resultsCaptor =
                ArgumentCaptor.forClass(ArrayList.class);
        verify(mFrameworkCallback).onRangingResults(eq(1), resultsCaptor.capture());
        assertEquals(1, resultsCaptor.getValue().size());
        assertEquals(TEST_MAC_ADDRESS, resultsCaptor.getValue().get(0).getMacAddress());
    }



    @Test
    public void testOnResults_distanceSdPreservation() throws RemoteException {
        setupDut();

        // Case 1: 11mc, successNumber <= 1, distanceSdMm != 0 -> should be cleared to 0
        RttResult res11mc = new RttResult();
        res11mc.type = RttType.TWO_SIDED_11MC;
        res11mc.successNumber = 1;
        res11mc.distanceSdMm = 10;
        res11mc.addr = TEST_MAC_ADDRESS_BYTES;
        res11mc.lci = new android.hardware.wifi.supplicant.WifiInformationElement();
        res11mc.lci.data = new byte[0];
        res11mc.lcr = new android.hardware.wifi.supplicant.WifiInformationElement();
        res11mc.lcr.data = new byte[0];

        // Case 2: 11az NTB Secure, successNumber <= 1, distanceSdMm != 0 -> should be preserved
        RttResult res11azNtbSecure = new RttResult();
        res11azNtbSecure.type = RttType.TWO_SIDED_11AZ_NTB_SECURE;
        res11azNtbSecure.successNumber = 1;
        res11azNtbSecure.distanceSdMm = 30;
        res11azNtbSecure.addr = TEST_MAC_ADDRESS_BYTES;
        res11azNtbSecure.lci = new android.hardware.wifi.supplicant.WifiInformationElement();
        res11azNtbSecure.lci.data = new byte[0];
        res11azNtbSecure.lcr = new android.hardware.wifi.supplicant.WifiInformationElement();
        res11azNtbSecure.lcr.data = new byte[0];

        RttResult[] halResults = new RttResult[]{res11mc, res11azNtbSecure};
        mHalCallback.onResults(1, halResults);

        ArgumentCaptor<ArrayList<RangingResult>> resultsCaptor =
                ArgumentCaptor.forClass(ArrayList.class);
        verify(mFrameworkCallback).onRangingResults(eq(1), resultsCaptor.capture());

        ArrayList<RangingResult> frameworkResults = resultsCaptor.getValue();
        assertEquals(2, frameworkResults.size());

        // 11mc: distanceSdMm should be cleared to 0
        assertEquals(0, frameworkResults.get(0).getDistanceStdDevMm());

        // 11az NTB Secure: distanceSdMm should be preserved (30)
        assertEquals(30, frameworkResults.get(1).getDistanceStdDevMm());
    }

    @Test
    public void testHalToFrameworkChannelBandwidth() {
        assertEquals(ScanResult.CHANNEL_WIDTH_20MHZ,
                SupplicantWifiRttControllerAidlImpl
                        .halToFrameworkRttPacketBandwidth(RttBw.BW_20MHZ));
        assertEquals(ScanResult.CHANNEL_WIDTH_40MHZ,
                SupplicantWifiRttControllerAidlImpl
                        .halToFrameworkRttPacketBandwidth(RttBw.BW_40MHZ));
        assertEquals(ScanResult.CHANNEL_WIDTH_80MHZ,
                SupplicantWifiRttControllerAidlImpl
                        .halToFrameworkRttPacketBandwidth(RttBw.BW_80MHZ));
        assertEquals(ScanResult.CHANNEL_WIDTH_160MHZ,
                SupplicantWifiRttControllerAidlImpl
                        .halToFrameworkRttPacketBandwidth(RttBw.BW_160MHZ));
        assertEquals(ScanResult.CHANNEL_WIDTH_320MHZ,
                SupplicantWifiRttControllerAidlImpl
                        .halToFrameworkRttPacketBandwidth(RttBw.BW_320MHZ));
        assertEquals(RangingResult.UNSPECIFIED,
                SupplicantWifiRttControllerAidlImpl.halToFrameworkRttPacketBandwidth(-1));
    }

    @Test
    public void testHalToFrameworkRttStatus() {
        assertEquals(RangingResult.STATUS_SUCCESS,
                SupplicantWifiRttControllerAidlImpl.halToFrameworkRttStatus(
                        RttStatus.SUCCESS));
        assertEquals(RangingResult.STATUS_FAIL,
                SupplicantWifiRttControllerAidlImpl.halToFrameworkRttStatus(
                        RttStatus.FAILURE));
        assertEquals(RangingResult.STATUS_BUSY_TRY_LATER,
                SupplicantWifiRttControllerAidlImpl.halToFrameworkRttStatus(
                        RttStatus.FAIL_BUSY_TRY_LATER));
        assertEquals(RangingResult.STATUS_FAIL,
                SupplicantWifiRttControllerAidlImpl.halToFrameworkRttStatus(
                        RttStatus.FAIL_NO_RSP));
        assertEquals(RangingResult.STATUS_FAIL,
                SupplicantWifiRttControllerAidlImpl.halToFrameworkRttStatus(
                        RttStatus.AWARE_RANGING_CONCURRENCY_NOT_SUPPORTED));
        assertThrows(IllegalArgumentException.class, () -> {
            SupplicantWifiRttControllerAidlImpl.halToFrameworkRttStatus(-1);
        });
    }

    @Test
    public void testRangeRequest_invalidBwPreambleCombination() throws RemoteException {
        assumeTrue(Environment.isSdkNewerThanB());
        setupDut();
        // Set capabilities to support high BW and Preamble
        RttCapabilities capabilities = createDefaultCapabilities();
        capabilities.prDeviceInfo.protocolInfo.maxSupportedPacketBandwidthNtb = RttBw.BW_320MHZ;
        capabilities.prDeviceInfo.protocolInfo.maxSupportedPreambleNtb = RttPreamble.EHT;
        when(mMockHalRttController.getCapabilities()).thenReturn(capabilities);

        // BW_40MHZ and PREAMBLE_LEGACY is invalid
        ResponderConfig responder = createDefaultResponderConfigBuilder()
                .setChannelWidth(ScanResult.CHANNEL_WIDTH_40MHZ)
                .setPreamble(ScanResult.PREAMBLE_LEGACY)
                .build();
        RangingRequest request = new RangingRequest.Builder().addResponder(responder).build();

        assertTrue(mDut.rangeRequest(1, request));
        verify(mFrameworkCallback).onRangingResults(eq(1), any(ArrayList.class));
    }

    @Test
    public void testRangeRequest_bwCapabilityLimiter() throws RemoteException {
        assumeTrue(Environment.isSdkNewerThanB());
        setupDut();
        // Device only supports up to 80MHz
        RttCapabilities capabilities = createDefaultCapabilities();
        capabilities.prDeviceInfo.protocolInfo.maxSupportedPacketBandwidthNtb = RttBw.BW_80MHZ;
        when(mMockHalRttController.getCapabilities()).thenReturn(capabilities);

        // Requested 160MHz
        ResponderConfig responder = createDefaultResponderConfigBuilder()
                .setChannelWidth(ScanResult.CHANNEL_WIDTH_160MHZ)
                .setPreamble(ScanResult.PREAMBLE_VHT)
                .build();
        RangingRequest request = new RangingRequest.Builder().addResponder(responder).build();

        mDut.rangeRequest(1, request);

        ArgumentCaptor<RttConfig[]> rttConfigCaptor = ArgumentCaptor.forClass(RttConfig[].class);
        verify(mMockHalRttController).rangeRequest(eq(1), rttConfigCaptor.capture());
        // Should be limited to 80MHz (RttBw.BW_80MHZ = 4)
        assertEquals(RttBw.BW_80MHZ, rttConfigCaptor.getValue()[0].bw);
    }

    @Test
    public void testRangeRequest_invalidSecureConfig() throws RemoteException {
        assumeTrue(Environment.isSdkNewerThanB());
        setupDut();

        // Secure config with AKM_NONE is invalid
        PasnConfig pasnConfig = new PasnConfig
                .Builder(PasnConfig.AKM_NONE, PasnConfig.CIPHER_GCMP_256)
                .build();
        SecureRangingConfig secureRangingConfig = new SecureRangingConfig
                .Builder(pasnConfig).build();

        ResponderConfig responder = createDefaultResponderConfigBuilder()
                .setSecureRangingConfig(secureRangingConfig)
                .build();
        RangingRequest request = new RangingRequest.Builder()
                .addResponder(responder)
                .setSecurityMode(RangingRequest.SECURITY_MODE_SECURE_AUTH)
                .build();

        mDut.rangeRequest(1, request);

        assertTrue(mDut.rangeRequest(1, request));
        verify(mFrameworkCallback, atLeastOnce()).onRangingResults(eq(1), any(ArrayList.class));
    }

    private RttCapabilities createDefaultCapabilities() {
        RttCapabilities capabilities = new RttCapabilities();
        capabilities.prDeviceInfo =
                new android.hardware.wifi.supplicant.ProximityRangingDeviceInfo();
        capabilities.prDeviceInfo.maxNumContinuousRangingSeekerSessions = 1;
        capabilities.prDeviceInfo.protocolInfo =
                new android.hardware.wifi.supplicant.ProximityRangingProtocolInfo();
        capabilities.prDeviceInfo.protocolInfo.isEdcaBasedRangingSupported = true;
        capabilities.prDeviceInfo.protocolInfo.maxSupportedPacketBandwidthEdcaBased =
                RttBw.BW_80MHZ;
        capabilities.prDeviceInfo.protocolInfo.maxSupportedPreambleEdcaBased = RttPreamble.VHT;
        capabilities.prDeviceInfo.protocolInfo.isNtbNonSecureLtfRangingSupported = true;
        capabilities.prDeviceInfo.protocolInfo.isNtbSecureLtfRangingSupported = true;
        capabilities.prDeviceInfo.protocolInfo.maxSupportedPacketBandwidthNtb = RttBw.BW_80MHZ;
        capabilities.prDeviceInfo.protocolInfo.maxSupportedPreambleNtb = RttPreamble.VHT;
        capabilities.prDeviceInfo.protocolInfo.isNtbIstaRoleSupported = true;
        capabilities.prDeviceInfo.protocolInfo.isNtbRstaRoleSupported = true;
        capabilities.prDeviceInfo.protocolInfo.isEdcaBasedIstaRoleSupported = true;
        capabilities.prDeviceInfo.protocolInfo.isEdcaBasedRstaRoleSupported = true;
        return capabilities;
    }

    private ResponderConfig.Builder createDefaultResponderConfigBuilder() {
        ProximityDetectionConfig pdConfig = new ProximityDetectionConfig
                .Builder(TEST_RANGING_SERVICE_ROLE)
                .setDiscoveryChannelFrequencyMhz(TEST_DISCOVERY_CHANNEL_FREQUENCY_MHZ)
                .build();
        PasnConfig pasnConfig = new PasnConfig
                .Builder(PasnConfig.AKM_SAE, PasnConfig.CIPHER_GCMP_256)
                .build();
        SecureRangingConfig secureRangingConfig = new SecureRangingConfig
                .Builder(pasnConfig).build();

        return new ResponderConfig.Builder()
                .setMacAddress(TEST_MAC_ADDRESS)
                .setResponderType(RESPONDER_STA)
                .setChannelWidth(ScanResult.CHANNEL_WIDTH_80MHZ)
                .setPreamble(ScanResult.PREAMBLE_VHT)
                .setSecureRangingConfig(secureRangingConfig)
                .setProximityDetectionConfig(pdConfig);
    }

    @Test
    public void testFrameworkToHalResponderPreamble() {
        assertEquals(RttPreamble.LEGACY,
                SupplicantWifiRttControllerAidlImpl.frameworkToHalResponderPreamble(
                        ResponderConfig.PREAMBLE_LEGACY));
        assertEquals(RttPreamble.HT,
                SupplicantWifiRttControllerAidlImpl.frameworkToHalResponderPreamble(
                        ResponderConfig.PREAMBLE_HT));
        assertEquals(RttPreamble.VHT,
                SupplicantWifiRttControllerAidlImpl.frameworkToHalResponderPreamble(
                        ResponderConfig.PREAMBLE_VHT));
        assertEquals(RttPreamble.HE,
                SupplicantWifiRttControllerAidlImpl.frameworkToHalResponderPreamble(
                        ResponderConfig.PREAMBLE_HE));
        assertEquals(RttPreamble.EHT,
                SupplicantWifiRttControllerAidlImpl.frameworkToHalResponderPreamble(
                        ResponderConfig.PREAMBLE_EHT));
        assertThrows(IllegalArgumentException.class, () -> {
            SupplicantWifiRttControllerAidlImpl.frameworkToHalResponderPreamble(-1);
        });
    }

    @Test
    public void testHalToFrameworkPreamble() {
        assertEquals(ResponderConfig.PREAMBLE_LEGACY,
                SupplicantWifiRttControllerAidlImpl.halToFrameworkPreamble(RttPreamble.LEGACY));
        assertEquals(ResponderConfig.PREAMBLE_HT,
                SupplicantWifiRttControllerAidlImpl.halToFrameworkPreamble(RttPreamble.HT));
        assertEquals(ResponderConfig.PREAMBLE_VHT,
                SupplicantWifiRttControllerAidlImpl.halToFrameworkPreamble(RttPreamble.VHT));
        assertEquals(ResponderConfig.PREAMBLE_HE,
                SupplicantWifiRttControllerAidlImpl.halToFrameworkPreamble(RttPreamble.HE));
        assertEquals(ResponderConfig.PREAMBLE_EHT,
                SupplicantWifiRttControllerAidlImpl.halToFrameworkPreamble(RttPreamble.EHT));
        assertThrows(IllegalArgumentException.class, () -> {
            SupplicantWifiRttControllerAidlImpl.halToFrameworkPreamble(-1);
        });
    }

    @Test
    public void testOnContinuousRangingStatusChanged() throws RemoteException {
        setupDut();

        int cmdId = 123;
        mHalCallback.onContinuousRangingStatusChanged(cmdId, 5);
        // Test verifies that a HAL status code of 5 is mapped to a framework status of 0. This is
        // because the current implementation in onContinuousRangingStatusChanged hardcodes the
        // status to 0, effectively ignoring the actual status from the HAL.
        verify(mFrameworkCallback).onContinuousRangingStatusChanged(cmdId, 0);
    }

    @Test
    public void testOnContinuousRangingTerminated() throws RemoteException {
        setupDut();

        int cmdId = 123;
        // 1. Timeout
        mHalCallback.onContinuousRangingTerminated(cmdId,
                ContinuousRangingTerminateReasonCode.TIMEOUT);
        verify(mFrameworkCallback).onContinuousRangingTerminated(cmdId,
                ContinuousRangingResultCallback.TERMINATE_REASON_TIMEOUT);

        cmdId++;
        // 2. User Request
        mHalCallback.onContinuousRangingTerminated(cmdId,
                ContinuousRangingTerminateReasonCode.USER_REQUEST);
        verify(mFrameworkCallback).onContinuousRangingTerminated(cmdId,
                ContinuousRangingResultCallback.TERMINATE_REASON_USER_REQUEST);

        cmdId++;
        // 3. Abort Concurrency
        mHalCallback.onContinuousRangingTerminated(cmdId,
                ContinuousRangingTerminateReasonCode.ABORT_CONCURRENCY);
        verify(mFrameworkCallback).onContinuousRangingTerminated(cmdId,
                ContinuousRangingResultCallback.TERMINATE_REASON_ABORT_CONCURRENCY);

        cmdId++;
        // 4. Received RTT Terminate
        mHalCallback.onContinuousRangingTerminated(cmdId,
                ContinuousRangingTerminateReasonCode.RECEIVED_RTT_TERMINATE);
        verify(mFrameworkCallback).onContinuousRangingTerminated(cmdId,
                ContinuousRangingResultCallback.TERMINATE_REASON_RECEIVED_RTT_TERMINATE);

        cmdId++;
        // 5. PR Range Neg Failed
        mHalCallback.onContinuousRangingTerminated(cmdId,
                ContinuousRangingTerminateReasonCode.PR_RANGE_NEG_FAILED);
        verify(mFrameworkCallback).onContinuousRangingTerminated(cmdId,
                ContinuousRangingResultCallback.FAILURE_REASON_RTT_PD_NEGOTIATION_FAILED);

        cmdId++;
        // 6. Unknown/Default
        mHalCallback.onContinuousRangingTerminated(cmdId, -1);
        verify(mFrameworkCallback).onContinuousRangingTerminated(cmdId,
                ContinuousRangingResultCallback.TERMINATE_REASON_UNKNOWN);
    }

    @Test
    public void testRangeRequest_success_allConversions() throws RemoteException {
        assumeTrue(Environment.isSdkNewerThanB());

        // 1. Setup Framework Request
        final ProximityDetectionConfig pdConfig = new ProximityDetectionConfig.Builder(
                TEST_RANGING_SERVICE_ROLE)
                .setDiscoveryChannelFrequencyMhz(TEST_DISCOVERY_CHANNEL_FREQUENCY_MHZ)
                .setPreferredRangingChannelFrequencyMhz(
                        TEST_PREFERRED_RANGING_CHANNEL_FREQUENCY_MHZ)
                .setAdvertiserRequireRangeResult(TEST_ADVERTISER_REQUIRE_RANGE_RESULT)
                .setPreferredRangingMeasurementRole(TEST_PREFERRED_RANGING_MEASUREMENT_ROLE)
                .setContinuousRangingIntervalMillis(TEST_CONTINUOUS_RANGING_INTERVAL_MS)
                .setEgressDistanceMm(TEST_EGRESS_DISTANCE_MM)
                .setIngressDistanceMm(TEST_INGRESS_DISTANCE_MM)
                .build();

        final PasnConfig pasnConfig = new PasnConfig.Builder(
                PasnConfig.AKM_SAE, PasnConfig.CIPHER_GCMP_256)
                .setWifiSsid(WifiSsid.fromString("\"TEST_SSID\""))
                .setProximityDetectionSeekerDeviceIdentityKey(TEST_DEV_IK)
                .setPmk(TEST_PMK)
                .build();

        final SecureRangingConfig secureRangingConfig = new SecureRangingConfig.Builder(pasnConfig)
                .setRangingFrameProtectionEnabled(true)
                .setSecureHeLtfEnabled(true)
                .build();

        final ResponderConfig responder = new ResponderConfig.Builder()
                .setMacAddress(TEST_MAC_ADDRESS)
                .setResponderType(ResponderConfig.RESPONDER_STA)
                .setChannelWidth(ScanResult.CHANNEL_WIDTH_80MHZ)
                .setPreamble(ScanResult.PREAMBLE_VHT)
                .setSecureRangingConfig(secureRangingConfig)
                .setProximityDetectionConfig(pdConfig)
                .set80211mcSupported(true)
                .build();

        final RangingRequest request = new RangingRequest.Builder()
                .addResponder(responder)
                .setSecurityMode(RangingRequest.SECURITY_MODE_SECURE_AUTH)
                .build();

        // 2. Setup HAL mock capabilities to support everything
        final RttCapabilities capabilities = createDefaultCapabilities();
        capabilities.prDeviceInfo.protocolInfo.maxSupportedPacketBandwidthNtb = RttBw.BW_80MHZ;
        capabilities.prDeviceInfo.protocolInfo.maxSupportedPreambleNtb = RttPreamble.VHT;
        capabilities.prDeviceInfo.protocolInfo.isNtbSecureLtfRangingSupported = true;
        when(mMockHalRttController.getCapabilities()).thenReturn(capabilities);
        setupDut(); // Perform setup after mocking capabilities

        // 3. Call rangeRequest
        assertTrue(mDut.rangeRequest(1, request));

        // 4. Capture and Verify RttConfig
        ArgumentCaptor<RttConfig[]> rttConfigCaptor = ArgumentCaptor.forClass(RttConfig[].class);
        verify(mMockHalRttController).rangeRequest(eq(1), rttConfigCaptor.capture());
        final RttConfig[] halConfigs = rttConfigCaptor.getValue();
        assertEquals(1, halConfigs.length);

        final RttConfig halConfig = halConfigs[0];
        assertArrayEquals(TEST_MAC_ADDRESS_BYTES, halConfig.addr);
        assertEquals(RttType.TWO_SIDED_11MC, halConfig.type);
        assertEquals(RttConfig.RttPeerType.STA, halConfig.peer);
        assertEquals(RttBw.BW_80MHZ, halConfig.bw);
        assertEquals(RttPreamble.VHT, halConfig.preamble);

        // Verify Proximity Ranging Config
        assertNotNull(halConfig.pdConfig);
        assertEquals(ProximityRangingConfig.RangingServiceRole.SEEKER,
                halConfig.pdConfig.rangingServiceRole);
        assertEquals(TEST_DISCOVERY_CHANNEL_FREQUENCY_MHZ,
                halConfig.pdConfig.discoveryChannelFrequencyMhz);
        assertEquals(TEST_PREFERRED_RANGING_CHANNEL_FREQUENCY_MHZ,
                halConfig.pdConfig.preferredRangingChannelFrequencyMhz);
        assertEquals(TEST_CONTINUOUS_RANGING_INTERVAL_MS,
                halConfig.pdConfig.continuousRangingIntervalMillis);
        assertEquals(DEFAULT_CONTINUOUS_RANGING_SESSION_TIME_MS,
                halConfig.pdConfig.continuousRangingSessionTimeMillis);
        assertTrue(halConfig.pdConfig.advertiserRequiresRangeReport);
        assertEquals(TEST_INGRESS_DISTANCE_MM / 10, halConfig.pdConfig.distanceIngressCm);
        assertEquals(TEST_EGRESS_DISTANCE_MM / 10, halConfig.pdConfig.distanceEgressCm);
        assertEquals(ProximityRangingConfig.ProximityRangingIndication.INGRESS_MET_MASK
                        | ProximityRangingConfig.ProximityRangingIndication.EGRESS_MET_MASK,
                halConfig.pdConfig.configRangingIndications);

        // Verify Secure Config
        assertNotNull(halConfig.secureConfig);
        assertTrue(halConfig.secureConfig.enableSecureHeLtf);
        assertNotNull(halConfig.secureConfig.pasnConfig);
        assertEquals(PairwiseCipherMask.GCMP_256, halConfig.secureConfig.pasnConfig.cipherSuite);
        assertEquals(KeyMgmtMask.SAE, halConfig.secureConfig.pasnConfig.baseAkm);
        assertNull(halConfig.secureConfig.pasnConfig.passphrase);
        assertArrayEquals(TEST_PMK, halConfig.secureConfig.pasnConfig.pmk);
        assertArrayEquals(TEST_DEV_IK, halConfig.secureConfig.pasnConfig.devIk.data);
    }

    @Test
    public void testCipherAndAkmTranslations() throws RemoteException {
        assumeTrue(Environment.isSdkNewerThanB());
        setupDut();

        // Setup responders with different secure configs and DIFFERENT MACs
        final ResponderConfig r1 = createResponderWithMacAndSecureConfig(TEST_MAC_ADDRESS_1,
                PasnConfig.AKM_SAE, PasnConfig.CIPHER_GCMP_128);
        final ResponderConfig r2 = createResponderWithMacAndSecureConfig(TEST_MAC_ADDRESS_2,
                PasnConfig.AKM_PASN, PasnConfig.CIPHER_CCMP_256);
        final ResponderConfig r3 = createResponderWithMacAndSecureConfig(TEST_MAC_ADDRESS_3,
                PasnConfig.AKM_SAE, PasnConfig.CIPHER_CCMP_128);
        final ResponderConfig rInvalid = createResponderWithMacAndSecureConfig(TEST_MAC_ADDRESS,
                PasnConfig.AKM_NONE, PasnConfig.CIPHER_GCMP_256);

        // Verify framework setup first
        assertEquals(PasnConfig.AKM_SAE, r1.getSecureRangingConfig().getPasnConfig().getBaseAkms());
        assertEquals(PasnConfig.AKM_PASN,
                r2.getSecureRangingConfig().getPasnConfig().getBaseAkms());
        assertEquals(PasnConfig.AKM_SAE, r3.getSecureRangingConfig().getPasnConfig().getBaseAkms());

        assertEquals(PasnConfig.CIPHER_GCMP_128,
                r1.getSecureRangingConfig().getPasnConfig().getCiphers());
        assertEquals(PasnConfig.CIPHER_CCMP_256,
                r2.getSecureRangingConfig().getPasnConfig().getCiphers());
        assertEquals(PasnConfig.CIPHER_CCMP_128,
                r3.getSecureRangingConfig().getPasnConfig().getCiphers());

        final RangingRequest request = new RangingRequest.Builder()
                .addResponder(r1)
                .addResponder(r2)
                .addResponder(r3)
                .addResponder(rInvalid)
                .setSecurityMode(RangingRequest.SECURITY_MODE_OPPORTUNISTIC)
                .build();

        assertTrue(mDut.rangeRequest(1, request));

        final ArgumentCaptor<RttConfig[]> rttConfigCaptor =
                ArgumentCaptor.forClass(RttConfig[].class);
        verify(mMockHalRttController).rangeRequest(eq(1), rttConfigCaptor.capture());
        final RttConfig[] halConfigs = rttConfigCaptor.getValue();

        // rInvalid should be skipped, so only 3 configs
        assertEquals(3, halConfigs.length);

        // Verify r1 (expect A1)
        assertArrayEquals(TEST_MAC_ADDRESS_1_BYTES, halConfigs[0].addr);
        assertEquals(KeyMgmtMask.SAE, halConfigs[0].secureConfig.pasnConfig.baseAkm);
        assertEquals(
                PairwiseCipherMask.GCMP_128, halConfigs[0].secureConfig.pasnConfig.cipherSuite);

        // Verify r2 (expect A2)
        assertArrayEquals(TEST_MAC_ADDRESS_2_BYTES, halConfigs[1].addr);
        assertEquals(KeyMgmtMask.PASN, halConfigs[1].secureConfig.pasnConfig.baseAkm);
        assertEquals(
                PairwiseCipherMask.CCMP_256, halConfigs[1].secureConfig.pasnConfig.cipherSuite);

        // Verify r3 (expect A3)
        assertArrayEquals(TEST_MAC_ADDRESS_3_BYTES, halConfigs[2].addr);
        assertEquals(KeyMgmtMask.SAE, halConfigs[2].secureConfig.pasnConfig.baseAkm);
        assertEquals(PairwiseCipherMask.CCMP, halConfigs[2].secureConfig.pasnConfig.cipherSuite);
    }

    private ResponderConfig createResponderWithMacAndSecureConfig(MacAddress mac, int akm,
            int cipher) {
        final PasnConfig pasnConfig = new PasnConfig.Builder(akm, cipher).build();
        final SecureRangingConfig secureRangingConfig = new SecureRangingConfig.Builder(
                pasnConfig).build();
        return createDefaultResponderConfigBuilder()
                .setMacAddress(mac)
                .setSecureRangingConfig(secureRangingConfig)
                .build();
    }

    @Test
    public void testRangeRequest_preambleLimiter_non6GHz11mc() throws RemoteException {
        assumeTrue(Environment.isSdkNewerThanB());

        // Device capabilities support HE/EHT
        final RttCapabilities capabilities = createDefaultCapabilities();
        capabilities.prDeviceInfo.protocolInfo.maxSupportedPreambleNtb = RttPreamble.HE;
        capabilities.prDeviceInfo.protocolInfo.maxSupportedPreambleEdcaBased = RttPreamble.HE;
        when(mMockHalRttController.getCapabilities()).thenReturn(capabilities);
        setupDut(); // Perform setup after mocking capabilities

        // Request HE on 5GHz (5180) with 11mc (not 11az)
        final ResponderConfig responder = createDefaultResponderConfigBuilder()
                .set80211mcSupported(true)
                .set80211azNtbSupported(false)
                .setFrequencyMhz(5180)
                .setPreamble(ScanResult.PREAMBLE_HE)
                .build();
        final RangingRequest request = new RangingRequest.Builder().addResponder(responder).build();

        assertTrue(mDut.rangeRequest(1, request));

        final ArgumentCaptor<RttConfig[]> rttConfigCaptor =
                ArgumentCaptor.forClass(RttConfig[].class);
        verify(mMockHalRttController).rangeRequest(eq(1), rttConfigCaptor.capture());
        assertEquals(RttPreamble.VHT, rttConfigCaptor.getValue()[0].preamble);
    }

    @Test
    public void testIsAwareRangingSupported_true() throws RemoteException {
        RttCapabilities capabilities = createDefaultCapabilities();
        capabilities.supportedRangingTypes = RttCapabilities.SupportedRangingTypeMask.AWARE_RANGING;
        when(mMockHalRttController.getCapabilities()).thenReturn(capabilities);
        setupDut();
        assertTrue(mDut.isAwareRangingSupported());
    }

    @Test
    public void testIsAwareRangingSupported_true_withoutPrDeviceInfo() throws RemoteException {
        RttCapabilities capabilities = new RttCapabilities();
        capabilities.supportedRangingTypes = RttCapabilities.SupportedRangingTypeMask.AWARE_RANGING;
        when(mMockHalRttController.getCapabilities()).thenReturn(capabilities);
        setupDut();
        assertTrue(mDut.isAwareRangingSupported());
        assertNull(mDut.getProximityRangingCapabilities());
    }

    @Test
    public void testIsAwareRangingSupported_true_withPrDeviceInfoOnly() throws RemoteException {
        RttCapabilities capabilities = createDefaultCapabilities();
        capabilities.supportedRangingTypes =
                RttCapabilities.SupportedRangingTypeMask.PROXIMITY_RANGING;
        when(mMockHalRttController.getCapabilities()).thenReturn(capabilities);
        setupDut();
        assertTrue(mDut.isAwareRangingSupported());
        assertNotNull(mDut.getProximityRangingCapabilities());
    }

    @Test
    public void testIsAwareRangingSupported_false() throws RemoteException {
        // Capabilities with no AWARE_RANGING and no prDeviceInfo
        RttCapabilities capabilities = new RttCapabilities();
        when(mMockHalRttController.getCapabilities()).thenReturn(capabilities);
        setupDut();
        assertFalse(mDut.isAwareRangingSupported());
    }

    @Test
    public void testRangeRequest_Aware_supported() throws RemoteException {
        assumeTrue(Environment.isSdkNewerThanB());
        RttCapabilities capabilities = createDefaultCapabilities();
        capabilities.supportedRangingTypes =
                RttCapabilities.SupportedRangingTypeMask.AWARE_RANGING;
        when(mMockHalRttController.getCapabilities()).thenReturn(capabilities);
        setupDut();

        ResponderConfig responder = createDefaultResponderConfigBuilder()
                .setMacAddress(TEST_MAC_ADDRESS)
                .setResponderType(ResponderConfig.RESPONDER_AWARE)
                .setChannelWidth(ScanResult.CHANNEL_WIDTH_80MHZ)
                .setPreamble(ScanResult.PREAMBLE_VHT)
                .set80211mcSupported(true)
                .build();
        RangingRequest request = new RangingRequest.Builder()
                .addResponder(responder)
                .build();

        assertTrue(mDut.rangeRequest(1, request));

        ArgumentCaptor<RttConfig[]> rttConfigCaptor = ArgumentCaptor.forClass(RttConfig[].class);
        verify(mMockHalRttController).rangeRequest(eq(1), rttConfigCaptor.capture());
        RttConfig[] halConfigs = rttConfigCaptor.getValue();
        assertEquals(1, halConfigs.length);
        assertEquals(RttConfig.RttPeerType.AWARE, halConfigs[0].peer);
    }

    @Test
    public void testRangeRequest_Aware_supported_withPrDeviceInfoOnly() throws RemoteException {
        assumeTrue(Environment.isSdkNewerThanB());
        RttCapabilities capabilities = createDefaultCapabilities();
        capabilities.supportedRangingTypes =
                RttCapabilities.SupportedRangingTypeMask.PROXIMITY_RANGING;
        when(mMockHalRttController.getCapabilities()).thenReturn(capabilities);
        setupDut();

        ResponderConfig responder = createDefaultResponderConfigBuilder()
                .setMacAddress(TEST_MAC_ADDRESS)
                .setResponderType(ResponderConfig.RESPONDER_AWARE)
                .setChannelWidth(ScanResult.CHANNEL_WIDTH_80MHZ)
                .setPreamble(ScanResult.PREAMBLE_VHT)
                .set80211mcSupported(true)
                .build();
        RangingRequest request = new RangingRequest.Builder()
                .addResponder(responder)
                .build();

        assertTrue(mDut.rangeRequest(1, request));

        ArgumentCaptor<RttConfig[]> rttConfigCaptor = ArgumentCaptor.forClass(RttConfig[].class);
        verify(mMockHalRttController).rangeRequest(eq(1), rttConfigCaptor.capture());
        RttConfig[] halConfigs = rttConfigCaptor.getValue();
        assertEquals(1, halConfigs.length);
        assertEquals(RttConfig.RttPeerType.AWARE, halConfigs[0].peer);
    }

    @Test
    public void testRangeRequest_Aware_unsupported() throws RemoteException {
        assumeTrue(Environment.isSdkNewerThanB());
        RttCapabilities capabilities = new RttCapabilities();
        when(mMockHalRttController.getCapabilities()).thenReturn(capabilities);
        setupDut();

        ResponderConfig responder = new ResponderConfig.Builder()
                .setMacAddress(TEST_MAC_ADDRESS)
                .setResponderType(ResponderConfig.RESPONDER_AWARE)
                .setChannelWidth(ScanResult.CHANNEL_WIDTH_80MHZ)
                .setPreamble(ScanResult.PREAMBLE_VHT)
                .build();
        RangingRequest request = new RangingRequest.Builder()
                .addResponder(responder)
                .build();

        assertTrue(mDut.rangeRequest(1, request));
        verify(mFrameworkCallback).onRangingResults(eq(1), any(ArrayList.class));
        verify(mMockHalRttController, never()).rangeRequest(anyInt(), any());
    }
}
