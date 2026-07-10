/*
 * Copyright (C) 2025 The Android Open Source Project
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

package android.net.wifi.rtt;

import static android.net.wifi.ScanResult.InformationElement.EID_EXTENSION_PRESENT;
import static android.net.wifi.ScanResult.InformationElement.EID_EXT_EHT_CAPABILITIES;
import static android.net.wifi.ScanResult.InformationElement.EID_EXT_HE_CAPABILITIES;
import static android.net.wifi.ScanResult.InformationElement.EID_HT_CAPABILITIES;
import static android.net.wifi.ScanResult.InformationElement.EID_VHT_CAPABILITIES;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assume.assumeTrue;
import static org.mockito.Mockito.mock;

import android.net.MacAddress;
import android.net.wifi.ScanResult;
import android.net.wifi.aware.PeerHandle;
import android.net.wifi.usd.DiscoveryResult;
import android.net.wifi.usd.ProximityRangingInfo;
import android.net.wifi.util.Environment;
import android.os.Parcel;

import androidx.test.filters.SmallTest;

import org.junit.Test;

import java.util.Arrays;

/**
 * Unit test harness for {@link ResponderConfig}.
 */
@SmallTest
public class ResponderConfigTest {

    private static final MacAddress TEST_MAC_ADDRESS =
            MacAddress.fromString("00:11:22:33:44:55");
    private static final int TEST_USD_PEER_ID = 123;
    private static final byte[] TEST_DEV_IK = new byte[16];
    private static final byte[] TEST_PMK = new byte[32];
    private static final int TEST_PREAMBLE_SCAN_RESULT = ScanResult.PREAMBLE_HE;

    static {
        Arrays.fill(TEST_DEV_IK, (byte) 0x0A);
        Arrays.fill(TEST_PMK, (byte) 0x0B);
    }

    private DiscoveryResult createTestDiscoveryResult() {
        return new DiscoveryResult.Builder(TEST_USD_PEER_ID)
                .setDeviceIdentityKey(TEST_DEV_IK)
                .setProximityRangingInfo(createTestProximityRangingInfo())
                .build();
    }

    private ProximityDetectionConfig createTestProximityDetectionConfig() {
        return new ProximityDetectionConfig.Builder(
                ProximityDetectionConfig.RANGING_SERVICE_ROLE_SEEKER)
                .setDiscoveryChannelFrequencyMhz(2412)
                .build();
    }

    private SecureRangingConfig createTestSecureRangingConfig() {
        PasnConfig pasnConfig = new PasnConfig.Builder(
                PasnConfig.AKM_SAE, PasnConfig.CIPHER_GCMP_128)
                .setPmk(TEST_PMK)
                .setProximityDetectionSeekerDeviceIdentityKey(TEST_DEV_IK)
                .build();
        return new SecureRangingConfig.Builder(pasnConfig).build();
    }

    private ProximityRangingInfo createTestProximityRangingInfo() {
        return new ProximityRangingInfo.Builder()
                .setDeviceName("Test Device")
                .set80211mcBasedRangingSupported(true)
                .setNtbSecureLtfRangingSupported(true)
                .setAuthenticatedPasnModeSupported(true)
                .setNtbRstaRoleSupported(true)
                .set80211mcBasedIstaRoleSupported(true)
                .setMaxSupportedPreambleNtb(TEST_PREAMBLE_SCAN_RESULT)
                .build();
    }

    private ScanResult.InformationElement createIE(int id, int idExt) {
        return new ScanResult.InformationElement(id, idExt, new byte[0]);
    }

    @Test
    public void testLegacyBuilderAndGetters() {
        final ResponderConfig config = new ResponderConfig.Builder()
                .setMacAddress(TEST_MAC_ADDRESS)
                .setResponderType(ResponderConfig.RESPONDER_AP)
                .set80211mcSupported(true)
                .set80211azNtbSupported(true)
                .setChannelWidth(ScanResult.CHANNEL_WIDTH_80MHZ)
                .setFrequencyMhz(5180) // Ch 36
                .setCenterFreq0Mhz(5210) // Ch 42
                .setCenterFreq1Mhz(0)
                .setPreamble(ScanResult.PREAMBLE_HE)
                .build();

        assertEquals(TEST_MAC_ADDRESS, config.getMacAddress());
        assertEquals(ResponderConfig.RESPONDER_AP, config.getResponderType());
        assertTrue(config.is80211mcSupported());
        assertTrue(config.is80211azNtbSupported());
        assertEquals(ScanResult.CHANNEL_WIDTH_80MHZ, config.getChannelWidth());
        assertEquals(5180, config.getFrequencyMhz());
        assertEquals(5210, config.getCenterFreq0Mhz());
        assertEquals(0, config.getCenterFreq1Mhz());
        assertEquals(ScanResult.PREAMBLE_HE, config.getPreamble());
    }

    @Test
    public void testIsValid() {
        final ResponderConfig configMac = new ResponderConfig.Builder()
                .setMacAddress(TEST_MAC_ADDRESS)
                .build();
        assertTrue(configMac.isValid(true));
        assertTrue(configMac.isValid(false));

        final PeerHandle mockPeerHandle = mock(PeerHandle.class);
        final ResponderConfig configPeer = new ResponderConfig.Builder()
                .setPeerHandle(mockPeerHandle)
                .setResponderType(ResponderConfig.RESPONDER_AWARE)
                .build();
        assertTrue(configPeer.isValid(true));
        assertFalse(configPeer.isValid(false));
    }

    @Test
    public void testFromScanResult_PreambleLegacy() {
        final ScanResult sr = new ScanResult.Builder()
                .setBssid(TEST_MAC_ADDRESS.toString())
                .setChannelWidth(ScanResult.CHANNEL_WIDTH_20MHZ)
                .setFrequency(2412) // Ch 1
                .setInformationElements(new ScanResult.InformationElement[]{ createIE(0, 0) })
                .build();
        final ResponderConfig config = ResponderConfig.fromScanResult(sr);

        assertEquals(TEST_MAC_ADDRESS, config.getMacAddress());
        assertEquals(ScanResult.PREAMBLE_LEGACY, config.getPreamble());
    }

    @Test
    public void testFromScanResult_PreambleHT() {
        final ScanResult sr = new ScanResult.Builder()
                .setBssid(TEST_MAC_ADDRESS.toString())
                .setChannelWidth(ScanResult.CHANNEL_WIDTH_20MHZ)
                .setFrequency(2412) // Ch 1
                .setInformationElements(new ScanResult.InformationElement[]{
                        createIE(EID_HT_CAPABILITIES, 0) })
                .build();
        final ResponderConfig config = ResponderConfig.fromScanResult(sr);

        assertEquals(ScanResult.PREAMBLE_HT, config.getPreamble());
    }

    @Test
    public void testFromScanResult_PreambleVHT() {
        final ScanResult sr = new ScanResult.Builder()
                .setBssid(TEST_MAC_ADDRESS.toString())
                .setChannelWidth(ScanResult.CHANNEL_WIDTH_40MHZ)
                .setFrequency(5180) // Ch 36
                .setInformationElements(new ScanResult.InformationElement[]{
                        createIE(EID_VHT_CAPABILITIES, 0) })
                .build();
        final ResponderConfig config = ResponderConfig.fromScanResult(sr);

        assertEquals(ScanResult.PREAMBLE_VHT, config.getPreamble());
    }

    @Test
    public void testFromScanResult_PreambleHE_6GHz() {
        final ScanResult sr = new ScanResult.Builder()
                .setBssid(TEST_MAC_ADDRESS.toString())
                .setChannelWidth(ScanResult.CHANNEL_WIDTH_80MHZ)
                .setFrequency(5975) // Ch 5
                .setInformationElements(new ScanResult.InformationElement[]{
                        createIE(EID_HT_CAPABILITIES, 0),
                        createIE(EID_VHT_CAPABILITIES, 0),
                        createIE(EID_EXTENSION_PRESENT, EID_EXT_HE_CAPABILITIES) })
                .build();
        final ResponderConfig config = ResponderConfig.fromScanResult(sr);

        assertEquals(ScanResult.PREAMBLE_HE, config.getPreamble());
    }

    @Test
    public void testFromScanResult_PreambleHE_11az() {
        final ScanResult sr = new ScanResult.Builder()
                .setBssid(TEST_MAC_ADDRESS.toString())
                .setChannelWidth(ScanResult.CHANNEL_WIDTH_80MHZ)
                .setFrequency(5180) // Ch 36
                .setInformationElements(new ScanResult.InformationElement[]{
                        createIE(EID_HT_CAPABILITIES, 0),
                        createIE(EID_VHT_CAPABILITIES, 0),
                        createIE(EID_EXTENSION_PRESENT, EID_EXT_HE_CAPABILITIES) })
                .setIs80211azNtbRTTResponder(true)
                .build();
        final ResponderConfig config = ResponderConfig.fromScanResult(sr);

        assertEquals(ScanResult.PREAMBLE_HE, config.getPreamble());
    }

    @Test
    public void testFromScanResult_PreambleEHT_6GHz() {
        final ScanResult sr = new ScanResult.Builder()
                .setBssid(TEST_MAC_ADDRESS.toString())
                .setChannelWidth(ScanResult.CHANNEL_WIDTH_160MHZ)
                .setFrequency(5975) // Ch 7
                .setInformationElements(new ScanResult.InformationElement[]{
                        createIE(EID_HT_CAPABILITIES, 0),
                        createIE(EID_VHT_CAPABILITIES, 0),
                        createIE(EID_EXTENSION_PRESENT, EID_EXT_HE_CAPABILITIES),
                        createIE(EID_EXTENSION_PRESENT, EID_EXT_EHT_CAPABILITIES) })
                .build();
        final ResponderConfig config = ResponderConfig.fromScanResult(sr);

        assertEquals(ScanResult.PREAMBLE_EHT, config.getPreamble());
    }

    @Test
    public void testBuilderAndGettersWithProximityDetection() {
        assumeTrue(Environment.isSdkNewerThanB());
        ProximityDetectionConfig pdConfig = createTestProximityDetectionConfig();
        ResponderConfig config = new ResponderConfig.Builder()
                .setUsdPeerId(TEST_USD_PEER_ID)
                .setProximityDetectionConfig(pdConfig)
                .build();

        assertEquals(TEST_USD_PEER_ID, config.getUsdPeerId());
        assertEquals(pdConfig, config.getProximityDetectionConfig());
    }

    @Test
    public void testParcelAndUnparcelWithProximityDetection() {
        assumeTrue(Environment.isSdkNewerThanB());
        ProximityDetectionConfig pdConfig = createTestProximityDetectionConfig();
        ResponderConfig originalConfig = new ResponderConfig.Builder()
                .setUsdPeerId(TEST_USD_PEER_ID)
                .setProximityDetectionConfig(pdConfig)
                .build();

        Parcel parcel = Parcel.obtain();
        originalConfig.writeToParcel(parcel, 0);
        parcel.setDataPosition(0);

        ResponderConfig unparcelledConfig = ResponderConfig.CREATOR.createFromParcel(parcel);
        parcel.recycle();

        assertEquals(originalConfig, unparcelledConfig);
        assertEquals(originalConfig.hashCode(), unparcelledConfig.hashCode());
    }

    @Test
    public void testFromProximityDetectionPeer() {
        assumeTrue(Environment.isSdkNewerThanB());
        DiscoveryResult discoveryResult = createTestDiscoveryResult();
        ProximityDetectionConfig pdConfig = createTestProximityDetectionConfig();
        SecureRangingConfig secureRangingConfig = createTestSecureRangingConfig();

        ResponderConfig config = ResponderConfig.fromProximityDetectionPeer(
                discoveryResult, pdConfig, secureRangingConfig);

        assertNotNull(config);
        assertEquals(TEST_USD_PEER_ID, config.getUsdPeerId());
        assertEquals(ResponderConfig.RESPONDER_STA, config.getResponderType());
        assertTrue(config.is80211mcSupported());
        assertTrue(config.is80211azNtbSupported());
        assertEquals(ScanResult.CHANNEL_WIDTH_20MHZ, config.getChannelWidth());
        assertEquals(TEST_PREAMBLE_SCAN_RESULT, config.getPreamble());
    }

    @Test
    public void testFromProximityDetectionPeer_only11mcSupported() {
        assumeTrue(Environment.isSdkNewerThanB());
        ProximityRangingInfo prInfo = new ProximityRangingInfo.Builder()
                .setDeviceName("Test Device")
                .set80211mcBasedRangingSupported(true)
                .setNtbSecureLtfRangingSupported(false)
                .setNtbNonSecureLtfRangingSupported(false)
                .setAuthenticatedPasnModeSupported(true)
                .set80211mcBasedRstaRoleSupported(true)
                .setMaxSupportedPacketWidth80211mcBased(ScanResult.CHANNEL_WIDTH_80MHZ)
                .setMaxSupportedPreamble80211mcBased(ScanResult.PREAMBLE_VHT)
                .setMaxSupportedPacketWidthNtb(-1) // Invalid NTB value should be ignored
                .setMaxSupportedPreambleNtb(-1) // Invalid NTB value should be ignored
                .build();
        DiscoveryResult discoveryResult = new DiscoveryResult.Builder(TEST_USD_PEER_ID)
                .setDeviceIdentityKey(TEST_DEV_IK)
                .setProximityRangingInfo(prInfo)
                .build();

        ResponderConfig config = ResponderConfig.fromProximityDetectionPeer(
                discoveryResult, createTestProximityDetectionConfig(),
                createTestSecureRangingConfig());

        assertNotNull(config);
        assertTrue(config.is80211mcSupported());
        assertFalse(config.is80211azNtbSupported());
        assertEquals(ScanResult.CHANNEL_WIDTH_80MHZ, config.getChannelWidth());
        assertEquals(ScanResult.PREAMBLE_VHT, config.getPreamble());
    }

    @Test
    public void testFromProximityDetectionPeer_only11azSupported() {
        assumeTrue(Environment.isSdkNewerThanB());
        ProximityRangingInfo prInfo = new ProximityRangingInfo.Builder()
                .setDeviceName("Test Device")
                .set80211mcBasedRangingSupported(false)
                .setNtbSecureLtfRangingSupported(true)
                .setAuthenticatedPasnModeSupported(true)
                .setNtbRstaRoleSupported(true)
                .setMaxSupportedPacketWidth80211mcBased(-1) // Invalid EDCA value should be ignored
                .setMaxSupportedPreamble80211mcBased(-1) // Invalid EDCA value should be ignored
                .setMaxSupportedPacketWidthNtb(ScanResult.CHANNEL_WIDTH_160MHZ)
                .setMaxSupportedPreambleNtb(ScanResult.PREAMBLE_HE)
                .build();
        DiscoveryResult discoveryResult = new DiscoveryResult.Builder(TEST_USD_PEER_ID)
                .setDeviceIdentityKey(TEST_DEV_IK)
                .setProximityRangingInfo(prInfo)
                .build();

        ResponderConfig config = ResponderConfig.fromProximityDetectionPeer(
                discoveryResult, createTestProximityDetectionConfig(),
                createTestSecureRangingConfig());

        assertNotNull(config);
        assertFalse(config.is80211mcSupported());
        assertTrue(config.is80211azNtbSupported());
        assertEquals(ScanResult.CHANNEL_WIDTH_160MHZ, config.getChannelWidth());
        assertEquals(ScanResult.PREAMBLE_HE, config.getPreamble());
    }

    @Test(expected = IllegalArgumentException.class)
    public void testBuilderWithNoIdentifier() {
        new ResponderConfig.Builder().build();
    }

    @Test(expected = IllegalArgumentException.class)
    public void testBuilderWithMultipleIdentifiers() {
        assumeTrue(Environment.isSdkNewerThanB());
        new ResponderConfig.Builder()
                .setMacAddress(TEST_MAC_ADDRESS)
                .setUsdPeerId(TEST_USD_PEER_ID)
                .build();
    }

    @Test(expected = IllegalArgumentException.class)
    public void testBuilderWithStaResponderAndNoProximityDetectionConfig() {
        assumeTrue(Environment.isSdkNewerThanB());
        new ResponderConfig.Builder()
                .setUsdPeerId(TEST_USD_PEER_ID)
                .setResponderType(ResponderConfig.RESPONDER_STA)
                .build();
    }
}
