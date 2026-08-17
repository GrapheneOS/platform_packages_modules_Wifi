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

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.withSettings;

import com.android.dx.mockito.inline.extended.ExtendedMockito;
import com.android.server.wifi.nl80211.Nl80211Native;
import com.android.wifi.flags.Flags;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.mockito.MockitoSession;

import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.List;

/**
 * Unit tests for {@link com.android.server.wifi.WifiPowerStatsManager}.
 */
public class WifiPowerStatsManagerTest {
    private static final String TEST_INTERFACE_NAME = "wlan0";
    private static final int TLV_HEADER_SIZE = 4;

    @Mock
    private Nl80211Native mNl80211Native;
    @Mock
    private ActiveModeWarden mActiveModeWarden;
    @Mock
    private ConcreteClientModeManager mClientModeManager;

    private WifiPowerStatsManager mWifiPowerStatsManager;
    private MockitoSession mSession;

    @After
    public void tearDown() {
        if (mSession != null) {
            mSession.finishMocking();
        }
    }

    @Before
    public void setUp() {
        MockitoAnnotations.initMocks(this);
        mSession = ExtendedMockito.mockitoSession()
                .mockStatic(Flags.class, withSettings().lenient())
                .startMocking();
        when(Flags.powerStatsApi()).thenReturn(true);
        when(mActiveModeWarden.getPrimaryClientModeManager()).thenReturn(mClientModeManager);
        when(mClientModeManager.getInterfaceName()).thenReturn(TEST_INTERFACE_NAME);
        when(mNl80211Native.isGetChipStatsSupported(TEST_INTERFACE_NAME))
                .thenReturn(WifiChipStats.SupportStatus.SUPPORTED);
        mWifiPowerStatsManager = new WifiPowerStatsManager(mNl80211Native, mActiveModeWarden);
    }

    private ByteBuffer createTestPowerStatsBuffer() {
        // Create a buffer with realistic test data
        ByteBuffer buffer = ByteBuffer.allocate(512).order(ByteOrder.LITTLE_ENDIAN);

        // NUM_WIFI_CORE
        buffer.putShort((short) (TLV_HEADER_SIZE + Integer.BYTES));
        buffer.putShort((short) 1);
        buffer.putInt(1);

        // RADIO_INFO
        buffer.putShort((short) (TLV_HEADER_SIZE + 84));
        buffer.putShort((short) 2);
        buffer.putInt(0); // coreIndex
        buffer.putInt(1000); // radioOnTimeMs
        buffer.putInt(200); // txTimeMs
        buffer.putInt(300); // rxTimeMs
        buffer.putInt(1); // rxListeningLevelsNum
        buffer.putInt(100); // rxListeningTimeMsPerLevels (level 0)
        for (int i = 1; i < 16; i++) {
            buffer.putInt(0); // levels 1 to 15 (padding)
        }

        // TX_RATE_INFO
        buffer.putShort((short) (TLV_HEADER_SIZE + 28));
        buffer.putShort((short) 3);
        buffer.putInt(0); // coreIndex
        buffer.putInt(1); // numRates
        buffer.putInt(5); // rateIndex
        buffer.putInt(1); // band
        buffer.putInt(2); // bw
        buffer.putInt(3); // nss
        buffer.putInt(50); // count

        // RX_RATE_INFO
        buffer.putShort((short) (TLV_HEADER_SIZE + 28));
        buffer.putShort((short) 4);
        buffer.putInt(0); // coreIndex
        buffer.putInt(1); // numRates
        buffer.putInt(5); // rateIndex
        buffer.putInt(1); // band
        buffer.putInt(2); // bw
        buffer.putInt(3); // nss
        buffer.putInt(50); // count

        // CHIP_POWER_STATS
        buffer.putShort((short) (TLV_HEADER_SIZE + 24));
        buffer.putShort((short) 5);
        buffer.putInt(5000); // wlanPwrOnTimeMs
        buffer.putInt(1); // sleepLevelsNum
        buffer.putInt(1000); // sleepTimeMsPerLevels (level 0)
        for (int i = 1; i < 4; i++) {
            buffer.putInt(0); // levels 1 to 3 (padding)
        }

        buffer.flip();
        return buffer;
    }

    @Test
    public void testGetWlanPwrStats_NativeFailure() {
        when(mNl80211Native.getWifiChipStats(TEST_INTERFACE_NAME)).thenReturn(null);
        assertNull(mWifiPowerStatsManager.getWlanPwrStats());
    }

    @Test
    public void testGetWlanPwrStats_NullNative() {
        mWifiPowerStatsManager = new WifiPowerStatsManager(null, mActiveModeWarden);
        assertNull(mWifiPowerStatsManager.getWlanPwrStats());
    }

    @Test
    public void testGetWlanPwrStats_NullInterfaceName() {
        when(mClientModeManager.getInterfaceName()).thenReturn(null);
        assertNull(mWifiPowerStatsManager.getWlanPwrStats());
    }

    @Test
    public void testGetWlanPwrStats_EmptyBuffer() {
        when(mNl80211Native.getWifiChipStats(TEST_INTERFACE_NAME))
                .thenReturn(ByteBuffer.allocate(0));
        assertNull(mWifiPowerStatsManager.getWlanPwrStats());
    }

    @Test
    public void testGetWlanPwrStats_MalformedBuffer() {
        // This buffer is too small to contain valid data, which should cause a parsing error.
        ByteBuffer malformedBuffer = ByteBuffer.allocate(4);
        malformedBuffer.putInt(1234);
        malformedBuffer.flip();
        when(mNl80211Native.getWifiChipStats(TEST_INTERFACE_NAME)).thenReturn(malformedBuffer);
        assertNull(mWifiPowerStatsManager.getWlanPwrStats());
    }

    @Test
    public void testDump() {
        // 1. Get stats to populate the log
        ByteBuffer testBuffer = createTestPowerStatsBuffer();
        when(mNl80211Native.getWifiChipStats(TEST_INTERFACE_NAME)).thenReturn(testBuffer);
        mWifiPowerStatsManager.getWlanPwrStats();

        // 2. Capture dump output
        StringWriter sw = new StringWriter();
        PrintWriter pw = new PrintWriter(sw);
        mWifiPowerStatsManager.dump(null, pw, null);
        String dumpOutput = sw.toString();

        // 3. Verify the output
        assertTrue(dumpOutput.contains("Dump of WifiPowerStatsManager"));
    }

    @Test
    public void testGetWlanPwrStats_DeepValidation() {
        ByteBuffer testBuffer = createTestPowerStatsBuffer();
        when(mNl80211Native.getWifiChipStats(TEST_INTERFACE_NAME)).thenReturn(testBuffer);

        WifiChipStats stats = mWifiPowerStatsManager.getWlanPwrStats();

        assertNotNull("WifiChipStats object should be created", stats);
        assertEquals("numWifiCore mismatch", 1, stats.numWifiCore);

        WifiChipStats.CoreRadioStats core = stats.coreStats[0];
        assertEquals("Core index mismatch", 0, core.coreIndex);
        assertEquals("Radio on time mismatch", 1000, core.radioOnTimeMs);
        assertEquals("TX time mismatch", 200, core.txTimeMs);
        assertEquals("RX time mismatch", 300, core.rxTimeMs);
        assertEquals("RX listening levels mismatch", 1, core.rxListeningLevelsNum);
        assertEquals("RX listening time value mismatch", 100, core.rxListeningTimeMsPerLevels[0]);

        WifiChipStats.TxRateStats txRate = stats.txRateStats[0];
        assertEquals("TX Rate list size mismatch", 1, txRate.rates.size());
        WifiChipStats.RateInfo txInfo = txRate.rates.get(0);
        assertEquals("TX Rate index mismatch", 5, txInfo.rateIndex);
        assertEquals("TX Band mismatch", 1, txInfo.band);
        assertEquals("TX NSS mismatch", 3, txInfo.nss);
        assertEquals("TX Count mismatch", 50, txInfo.count);

        WifiChipStats.RxRateStats rxRate = stats.rxRateStats[0];
        assertEquals("RX Rate list size mismatch", 1, rxRate.rates.size());
        assertEquals("RX Rate count should match mock data", 50, rxRate.rates.get(0).count);

        WifiChipStats.ChipPowerState chip = stats.chipPowerState;
        assertEquals("Chip power-on time mismatch", 5000, chip.wlanPwrOnTimeMs);
        assertEquals("Sleep levels count mismatch", 1, chip.sleepLevelsNum);
        assertEquals("Sleep time value mismatch", 1000, chip.sleepTimeMsPerLevels[0]);
    }

    @Test
    public void testGetWlanPwrStats_ApiDisabled() {
        when(Flags.powerStatsApi()).thenReturn(false);

        WifiChipStats stats = mWifiPowerStatsManager.getWlanPwrStats();

        assertNotNull(stats);
        assertEquals(WifiChipStats.STATS_SOURCE_NEW_POWER_STATS, stats.statsSource);
        assertEquals(0, stats.numWifiCore);
        assertEquals(0, stats.coreStats.length);
        assertEquals(0, stats.txRateStats.length);
        assertEquals(0, stats.rxRateStats.length);
        assertNotNull(stats.chipPowerState);
        assertEquals(0, stats.chipPowerState.wlanPwrOnTimeMs);
    }

    @Test
    public void testGetWlanPwrStats_ChipStatsNotSupported() {
        when(mNl80211Native.isGetChipStatsSupported(TEST_INTERFACE_NAME))
                .thenReturn(WifiChipStats.SupportStatus.NOT_SUPPORTED);

        WifiChipStats stats = mWifiPowerStatsManager.getWlanPwrStats();

        assertNotNull(stats);
        assertEquals(WifiChipStats.STATS_SOURCE_NEW_POWER_STATS, stats.statsSource);
        assertEquals(0, stats.numWifiCore);
        assertEquals(0, stats.coreStats.length);
        assertEquals(0, stats.txRateStats.length);
        assertEquals(0, stats.rxRateStats.length);
        assertNotNull(stats.chipPowerState);
        assertEquals(0, stats.chipPowerState.wlanPwrOnTimeMs);
    }

    @Test
    public void testGetPowerStatsForMetrics_ChipStatsNotSupported_FallbackToLegacy() {
        when(Flags.powerStatsApi()).thenReturn(true);
        when(mNl80211Native.isGetChipStatsSupported(TEST_INTERFACE_NAME))
                .thenReturn(WifiChipStats.SupportStatus.NOT_SUPPORTED);

        WifiLinkLayerStats legacyStats = new WifiLinkLayerStats();
        legacyStats.on_time = 1000;
        legacyStats.tx_time = 200;
        legacyStats.rx_time = 300;
        legacyStats.on_time_scan = 50;

        legacyStats.radioStats = new WifiLinkLayerStats.RadioStat[1];
        legacyStats.radioStats[0] = new WifiLinkLayerStats.RadioStat();
        legacyStats.radioStats[0].radio_id = 0;
        legacyStats.radioStats[0].on_time = 1000;
        legacyStats.radioStats[0].tx_time = 200;
        legacyStats.radioStats[0].rx_time = 300;

        mWifiPowerStatsManager.updateLatestLinkLayerStats(legacyStats);

        WifiChipStats stats = mWifiPowerStatsManager.getPowerStatsForMetrics();

        assertNotNull(stats);
        assertEquals(WifiChipStats.STATS_SOURCE_LEGACY, stats.statsSource);
        assertEquals(1, stats.numWifiCore);
        assertEquals(1000, stats.coreStats[0].radioOnTimeMs);
    }

    @Test
    public void testGetPowerStatsForMetrics_NotReady_ReturnsNull() {
        when(Flags.powerStatsApi()).thenReturn(true);
        when(mNl80211Native.isGetChipStatsSupported(TEST_INTERFACE_NAME))
                .thenReturn(WifiChipStats.SupportStatus.UNKNOWN);

        WifiChipStats stats = mWifiPowerStatsManager.getPowerStatsForMetrics();

        assertNull(stats);
    }

    @Test
    public void testGetPowerStatsForMetrics_FallbackToLegacy() {
        when(Flags.powerStatsApi()).thenReturn(false);

        WifiLinkLayerStats legacyStats = new WifiLinkLayerStats();
        legacyStats.on_time = 1000;
        legacyStats.tx_time = 200;
        legacyStats.rx_time = 300;
        legacyStats.on_time_scan = 50;

        legacyStats.radioStats = new WifiLinkLayerStats.RadioStat[1];
        legacyStats.radioStats[0] = new WifiLinkLayerStats.RadioStat();
        legacyStats.radioStats[0].radio_id = 0;
        legacyStats.radioStats[0].on_time = 1000;
        legacyStats.radioStats[0].tx_time = 200;
        legacyStats.radioStats[0].rx_time = 300;

        mWifiPowerStatsManager.updateLatestLinkLayerStats(legacyStats);

        WifiChipStats stats = mWifiPowerStatsManager.getPowerStatsForMetrics();

        assertNotNull(stats);
        assertEquals(WifiChipStats.STATS_SOURCE_LEGACY, stats.statsSource);
        assertEquals(1, stats.numWifiCore);
        assertEquals(1000, stats.coreStats[0].radioOnTimeMs);
        assertEquals(200, stats.coreStats[0].txTimeMs);
        assertEquals(300, stats.coreStats[0].rxTimeMs);
        assertEquals(500, stats.coreStats[0].rxListeningTimeMsPerLevels[0]);

        StringWriter sw = new StringWriter();
        mWifiPowerStatsManager.dump(null, new PrintWriter(sw), null);
        assertTrue("Dump should indicate legacy source (0)",
                sw.toString().contains("statsSource=0"));
    }

    @Test
    public void testGetPowerStatsForMetrics_NativeSuccess() {
        when(Flags.powerStatsApi()).thenReturn(true);

        ByteBuffer testBuffer = createTestPowerStatsBuffer();
        when(mNl80211Native.getWifiChipStats(TEST_INTERFACE_NAME)).thenReturn(testBuffer);

        WifiChipStats stats = mWifiPowerStatsManager.getPowerStatsForMetrics();

        assertNotNull(stats);
        assertEquals(WifiChipStats.STATS_SOURCE_NEW_POWER_STATS, stats.statsSource);
        assertEquals(1, stats.numWifiCore);
        assertEquals(5000, stats.chipPowerState.wlanPwrOnTimeMs);

        StringWriter sw = new StringWriter();
        mWifiPowerStatsManager.dump(null, new PrintWriter(sw), null);
        assertTrue("Dump should indicate new power stats source (1)",
                sw.toString().contains("statsSource=1"));
    }

    @Test
    public void testGetPowerStatsForMetrics_NativeFail_ReturnsNull() {
        when(Flags.powerStatsApi()).thenReturn(true);
        when(mNl80211Native.getWifiChipStats(TEST_INTERFACE_NAME)).thenReturn(null);

        WifiChipStats stats = mWifiPowerStatsManager.getPowerStatsForMetrics();
        assertNull(stats);

        StringWriter sw = new StringWriter();
        mWifiPowerStatsManager.dump(null, new PrintWriter(sw), null);
        String dumpOutput = sw.toString();
        // Should not contain any source info because stats was null
        assertTrue(!dumpOutput.contains("Source:"));
    }

    @Test
    public void testGetWlanPwrStats_VerifiesInterfaceNameRetrieval() {
        // Setup a different interface name to verify dynamic retrieval
        String dynamicInterfaceName = "wlan1";
        when(mClientModeManager.getInterfaceName()).thenReturn(dynamicInterfaceName);
        when(mNl80211Native.isGetChipStatsSupported(dynamicInterfaceName))
                .thenReturn(WifiChipStats.SupportStatus.SUPPORTED);
        when(mNl80211Native.getWifiChipStats(dynamicInterfaceName))
                .thenReturn(createTestPowerStatsBuffer());

        mWifiPowerStatsManager.getWlanPwrStats();

        verify(mActiveModeWarden).getPrimaryClientModeManager();
        verify(mClientModeManager).getInterfaceName();
        verify(mNl80211Native).getWifiChipStats(dynamicInterfaceName);
    }

    @Test
    public void testGetWlanPwrStats_FallbackToSoftApInterfaceName() {
        when(mClientModeManager.getInterfaceName()).thenReturn(null);

        SoftApManager softApManager = mock(SoftApManager.class);
        String softApInterfaceName = "wlan_ap0";
        when(softApManager.getInterfaceName()).thenReturn(softApInterfaceName);
        when(mActiveModeWarden.getTetheredSoftApManager()).thenReturn(softApManager);

        when(mNl80211Native.isGetChipStatsSupported(softApInterfaceName))
                .thenReturn(WifiChipStats.SupportStatus.SUPPORTED);
        when(mNl80211Native.getWifiChipStats(softApInterfaceName))
                .thenReturn(createTestPowerStatsBuffer());

        WifiChipStats stats = mWifiPowerStatsManager.getWlanPwrStats();

        assertNotNull(stats);
        verify(mActiveModeWarden).getPrimaryClientModeManager();
        verify(mActiveModeWarden).getTetheredSoftApManager();
        verify(softApManager).getInterfaceName();
        verify(mNl80211Native).getWifiChipStats(softApInterfaceName);
    }

    private WifiLinkLayerStats createLegacyStatsWithNullElements() {
        WifiLinkLayerStats legacyStats = new WifiLinkLayerStats();
        legacyStats.on_time = 1000;
        legacyStats.tx_time = 200;
        legacyStats.rx_time = 300;

        // 1. Null link at index 0
        legacyStats.links = new WifiLinkLayerStats.LinkSpecificStats[1];
        legacyStats.links[0] = null;

        // 2. Null radio stat among valid ones
        legacyStats.radioStats = new WifiLinkLayerStats.RadioStat[2];
        legacyStats.radioStats[0] = null;
        legacyStats.radioStats[1] = new WifiLinkLayerStats.RadioStat();
        legacyStats.radioStats[1].radio_id = 1;
        legacyStats.radioStats[1].on_time = 500;
        legacyStats.radioStats[1].tx_time = 100;
        legacyStats.radioStats[1].rx_time = 100;

        // 3. Null peer info and 4. null rate stat among valid ones
        legacyStats.peerInfo = new WifiLinkLayerStats.PeerInfo[2];
        legacyStats.peerInfo[0] = null;
        legacyStats.peerInfo[1] = new WifiLinkLayerStats.PeerInfo();
        legacyStats.peerInfo[1].rateStats = new WifiLinkLayerStats.RateStat[2];
        legacyStats.peerInfo[1].rateStats[0] = null;
        legacyStats.peerInfo[1].rateStats[1] = new WifiLinkLayerStats.RateStat();
        legacyStats.peerInfo[1].rateStats[1].rateMcsIdx = 5;
        legacyStats.peerInfo[1].rateStats[1].txMpdu = 10;

        return legacyStats;
    }

    @Test
    public void testGetPowerStatsForMetrics_FallbackToLegacy_WithNullElements() {
        when(Flags.powerStatsApi()).thenReturn(false);

        WifiLinkLayerStats legacyStats = createLegacyStatsWithNullElements();

        mWifiPowerStatsManager.updateLatestLinkLayerStats(legacyStats);

        WifiChipStats stats = mWifiPowerStatsManager.getPowerStatsForMetrics();

        assertNotNull(stats);
        assertEquals(WifiChipStats.STATS_SOURCE_LEGACY, stats.statsSource);

        // Verify that only the 1 valid radio stat was processed
        assertEquals(1, stats.numWifiCore);
        assertEquals(1, stats.coreStats[0].coreIndex);
        assertEquals(500, stats.coreStats[0].radioOnTimeMs);

        // Verify that only the 1 valid rate stat was processed
        assertEquals(1, stats.txRateStats[0].rates.size());
        assertEquals(5, stats.txRateStats[0].rates.get(0).rateIndex);
        assertEquals(10, stats.txRateStats[0].rates.get(0).count);
    }

    @Test
    public void testGetWlanPwrStats_DeriveListeningWhenZero() {
        ByteBuffer buffer = ByteBuffer.allocate(512).order(ByteOrder.LITTLE_ENDIAN);

        // NUM_WIFI_CORE
        buffer.putShort((short) (TLV_HEADER_SIZE + Integer.BYTES));
        buffer.putShort((short) 1);
        buffer.putInt(1);

        // RADIO_INFO (with rxListeningLevelsNum = 0)
        buffer.putShort((short) (TLV_HEADER_SIZE + 84));
        buffer.putShort((short) 2);
        buffer.putInt(0); // coreIndex
        buffer.putInt(1000); // radioOnTimeMs
        buffer.putInt(200); // txTimeMs
        buffer.putInt(300); // rxTimeMs
        buffer.putInt(0); // rxListeningLevelsNum = 0
        for (int i = 0; i < 16; i++) {
            buffer.putInt(0); // 16 values consumed
        }

        // TX_RATE_INFO
        buffer.putShort((short) (TLV_HEADER_SIZE + 28));
        buffer.putShort((short) 3);
        buffer.putInt(0);
        buffer.putInt(1);
        for (int i = 0; i < 5; i++) {
            buffer.putInt(0);
        }

        // RX_RATE_INFO
        buffer.putShort((short) (TLV_HEADER_SIZE + 28));
        buffer.putShort((short) 4);
        buffer.putInt(0);
        buffer.putInt(1);
        for (int i = 0; i < 5; i++) {
            buffer.putInt(0);
        }

        // CHIP_POWER_STATS
        buffer.putShort((short) (TLV_HEADER_SIZE + 24));
        buffer.putShort((short) 5);
        buffer.putInt(5000);
        buffer.putInt(1);
        buffer.putInt(100);
        for (int i = 1; i < 4; i++) {
            buffer.putInt(0);
        }

        buffer.flip();

        when(mNl80211Native.getWifiChipStats(TEST_INTERFACE_NAME)).thenReturn(buffer);
        WifiChipStats stats = mWifiPowerStatsManager.getWlanPwrStats();

        assertNotNull(stats);
        WifiChipStats.CoreRadioStats core = stats.coreStats[0];
        assertEquals(1, core.rxListeningLevelsNum);
        assertEquals(500, core.rxListeningTimeMsPerLevels[0]);
    }

    private ByteBuffer createTestPowerStatsBufferWithOmittedAttributes() {
        // Create a buffer with only NUM_WIFI_CORE and RADIO_INFO
        ByteBuffer buffer = ByteBuffer.allocate(512).order(ByteOrder.LITTLE_ENDIAN);

        // NUM_WIFI_CORE
        buffer.putShort((short) (TLV_HEADER_SIZE + Integer.BYTES));
        buffer.putShort((short) 1);
        buffer.putInt(1);

        // RADIO_INFO
        buffer.putShort((short) (TLV_HEADER_SIZE + 84));
        buffer.putShort((short) 2);
        buffer.putInt(0); // coreIndex
        buffer.putInt(1000); // radioOnTimeMs
        buffer.putInt(200); // txTimeMs
        buffer.putInt(300); // rxTimeMs
        buffer.putInt(1); // rxListeningLevelsNum
        buffer.putInt(100); // rxListeningTimeMsPerLevels (level 0)
        for (int i = 1; i < 16; i++) {
            buffer.putInt(0); // levels 1 to 15 (padding)
        }

        buffer.flip();
        return buffer;
    }

    /**
     * Verifies that parsing succeeds and defaults are used when optional attributes
     * (TX_RATE_INFO, RX_RATE_INFO, CHIP_POWER_STATS) are omitted by the driver.
     */
    @Test
    public void testGetWlanPwrStats_OptionalAttributesOmitted() {
        ByteBuffer buffer = createTestPowerStatsBufferWithOmittedAttributes();

        when(mNl80211Native.getWifiChipStats(TEST_INTERFACE_NAME)).thenReturn(buffer);

        WifiChipStats stats = mWifiPowerStatsManager.getWlanPwrStats();

        assertNotNull(
                "WifiChipStats object should be created even if optional attributes are missing",
                stats);
        assertEquals("numWifiCore mismatch", 1, stats.numWifiCore);

        // Verify core stats are parsed correctly
        WifiChipStats.CoreRadioStats core = stats.coreStats[0];
        assertEquals("Core index mismatch", 0, core.coreIndex);
        assertEquals("Radio on time mismatch", 1000, core.radioOnTimeMs);

        // Verify optional attributes default to empty/zero
        WifiChipStats.TxRateStats txRate = stats.txRateStats[0];
        assertTrue("TX Rate list should be empty", txRate.rates.isEmpty());

        WifiChipStats.RxRateStats rxRate = stats.rxRateStats[0];
        assertTrue("RX Rate list should be empty", rxRate.rates.isEmpty());

        WifiChipStats.ChipPowerState chip = stats.chipPowerState;
        assertEquals("Chip power-on time should be 0", 0, chip.wlanPwrOnTimeMs);
        assertEquals("Sleep levels count should be 0", 0, chip.sleepLevelsNum);
        assertEquals("Sleep time array should be empty", 0, chip.sleepTimeMsPerLevels.length);
    }

    @Test
    public void testGetWlanPwrStats_PackedRateIndex() {
        ByteBuffer buffer = ByteBuffer.allocate(512).order(ByteOrder.LITTLE_ENDIAN);

        // NUM_WIFI_CORE
        buffer.putShort((short) (TLV_HEADER_SIZE + Integer.BYTES));
        buffer.putShort((short) 1);
        buffer.putInt(1);

        // RADIO_INFO
        buffer.putShort((short) (TLV_HEADER_SIZE + 84));
        buffer.putShort((short) 2);
        buffer.putInt(0); // coreIndex
        buffer.putInt(1000); // radioOnTimeMs
        buffer.putInt(200); // txTimeMs
        buffer.putInt(300); // rxTimeMs
        buffer.putInt(1); // rxListeningLevelsNum = 1
        buffer.putInt(500); // rxListeningTimeMsPerLevels[0]
        for (int i = 1; i < 16; i++) {
            buffer.putInt(0);
        }

        // TX_RATE_INFO (3 rates)
        // Rate 1: MCS11 (preamble=3, rateIdx=11) -> rateIndex = (3 << 16) | 11
        // Rate 2: CCK 5.5 Mbps (preamble=1, rateIdx=11) -> rateIndex = (1 << 16) | 11
        // Rate 3: OFDM 54 Mbps (preamble=2, rateIdx=54) -> rateIndex = (2 << 16) | 54
        buffer.putShort((short) (TLV_HEADER_SIZE + 8 + 3 * 20));
        buffer.putShort((short) 3);
        buffer.putInt(0); // coreIndex
        buffer.putInt(3); // rateInfoNum = 3

        // Rate 1
        buffer.putInt((3 << 16) | 11); // rateIndex
        buffer.putInt(2); // band
        buffer.putInt(3); // bw
        buffer.putInt(3); // nss
        buffer.putInt(500); // count

        // Rate 2
        buffer.putInt((1 << 16) | 11); // rateIndex
        buffer.putInt(0); // band
        buffer.putInt(0); // bw
        buffer.putInt(0); // nss
        buffer.putInt(10); // count

        // Rate 3
        buffer.putInt((2 << 16) | 54); // rateIndex
        buffer.putInt(1); // band
        buffer.putInt(0); // bw
        buffer.putInt(0); // nss
        buffer.putInt(20); // count

        // RX_RATE_INFO (0 rates)
        buffer.putShort((short) (TLV_HEADER_SIZE + 8));
        buffer.putShort((short) 4);
        buffer.putInt(0);
        buffer.putInt(0);

        // CHIP_POWER_STATS
        buffer.putShort((short) (TLV_HEADER_SIZE + 24));
        buffer.putShort((short) 5);
        buffer.putInt(5000);
        buffer.putInt(1);
        buffer.putInt(100);
        for (int i = 1; i < 4; i++) {
            buffer.putInt(0);
        }

        buffer.flip();

        when(mNl80211Native.getWifiChipStats(TEST_INTERFACE_NAME)).thenReturn(buffer);
        WifiChipStats stats = mWifiPowerStatsManager.getWlanPwrStats();

        assertNotNull(stats);
        assertEquals(WifiChipStats.STATS_SOURCE_NEW_POWER_STATS, stats.statsSource);
        assertEquals(1, stats.txRateStats.length);
        List<WifiChipStats.RateInfo> rates = stats.txRateStats[0].rates;
        assertEquals(3, rates.size());

        // Validate Rate 1 (MCS11)
        WifiChipStats.RateInfo rate1 = rates.get(0);
        assertEquals(3, rate1.getPreamble());
        assertEquals(11, rate1.getRateIdx());
        assertEquals(500, rate1.count);

        // Validate Rate 2 (CCK 5.5 Mbps)
        WifiChipStats.RateInfo rate2 = rates.get(1);
        assertEquals(1, rate2.getPreamble());
        assertEquals(11, rate2.getRateIdx());
        assertEquals(10, rate2.count);

        // Validate Rate 3 (OFDM 54 Mbps)
        WifiChipStats.RateInfo rate3 = rates.get(2);
        assertEquals(2, rate3.getPreamble());
        assertEquals(54, rate3.getRateIdx());
        assertEquals(20, rate3.count);
    }
}
