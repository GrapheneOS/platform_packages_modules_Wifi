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

package android.net.wifi;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

import android.os.Parcel;

import androidx.test.filters.SmallTest;

import org.junit.Test;

/**
 * Unit tests for {@link android.net.wifi.WifiSignalPollResults}.
 */
@SmallTest
public class WifiSignalPollResultsTest {
    private static final int LINK_ID_1 = 0;
    private static final int RSSI_1 = -60;
    private static final int TX_SPEED_1 = 150;
    private static final int RX_SPEED_1 = 100;
    private static final int FREQ_1 = 2412;

    private static final int LINK_ID_2 = 1;
    private static final int RSSI_2 = -70;
    private static final int TX_SPEED_2 = 200;
    private static final int RX_SPEED_2 = 180;
    private static final int FREQ_2 = 5180;

    /**
     * Tests adding entries and retrieving them via individual link getters.
     */
    @Test
    public void testGettersAndIsAvailable() {
        WifiSignalPollResults results = new WifiSignalPollResults();

        results.addEntry(LINK_ID_1, RSSI_1, TX_SPEED_1, RX_SPEED_1, FREQ_1);
        results.addEntry(LINK_ID_2, RSSI_2, TX_SPEED_2, RX_SPEED_2, FREQ_2);

        assertTrue(results.isAvailable(LINK_ID_1));
        assertTrue(results.isAvailable(LINK_ID_2));
        assertFalse(results.isAvailable(99)); // Non-existent link

        // Verify LINK_ID_1
        assertEquals(RSSI_1, results.getRssiDbm(LINK_ID_1));
        assertEquals(TX_SPEED_1, results.getTxLinkSpeedMbps(LINK_ID_1));
        assertEquals(RX_SPEED_1, results.getRxLinkSpeedMbps(LINK_ID_1));
        assertEquals(FREQ_1, results.getFrequencyMhz(LINK_ID_1));

        // Verify LINK_ID_2
        assertEquals(RSSI_2, results.getRssiDbm(LINK_ID_2));
        assertEquals(TX_SPEED_2, results.getTxLinkSpeedMbps(LINK_ID_2));
        assertEquals(RX_SPEED_2, results.getRxLinkSpeedMbps(LINK_ID_2));
        assertEquals(FREQ_2, results.getFrequencyMhz(LINK_ID_2));
    }

    /**
     * Tests the Parcelable implementation for {@link WifiSignalPollResults}.
     */
    @Test
    public void testParcelable() {
        WifiSignalPollResults results = new WifiSignalPollResults();
        results.addEntry(LINK_ID_1, RSSI_1, TX_SPEED_1, RX_SPEED_1, FREQ_1);
        results.addEntry(LINK_ID_2, RSSI_2, TX_SPEED_2, RX_SPEED_2, FREQ_2);

        Parcel parcel = Parcel.obtain();
        results.writeToParcel(parcel, 0);
        parcel.setDataPosition(0);

        WifiSignalPollResults fromParcel = WifiSignalPollResults.CREATOR.createFromParcel(parcel);

        assertEquals(results, fromParcel);
        parcel.recycle();
    }

    /**
     * Tests the equals() and hashCode() contracts.
     */
    @Test
    public void testEqualsAndHashCode() {
        WifiSignalPollResults results1 = new WifiSignalPollResults();
        results1.addEntry(LINK_ID_1, RSSI_1, TX_SPEED_1, RX_SPEED_1, FREQ_1);

        WifiSignalPollResults results1Copy = new WifiSignalPollResults();
        results1Copy.addEntry(LINK_ID_1, RSSI_1, TX_SPEED_1, RX_SPEED_1, FREQ_1);

        WifiSignalPollResults results2 = new WifiSignalPollResults();
        results2.addEntry(LINK_ID_2, RSSI_2, TX_SPEED_2, RX_SPEED_2, FREQ_2);

        assertEquals(results1, results1Copy);
        assertEquals(results1.hashCode(), results1Copy.hashCode());
        assertNotEquals(results1, results2);
        assertNotEquals(results1.hashCode(), results2.hashCode());
    }

    /**
     * Tests toString() formatting ensures important fields are printed.
     */
    @Test
    public void testToString() {
        WifiSignalPollResults results = new WifiSignalPollResults();
        results.addEntry(LINK_ID_1, RSSI_1, TX_SPEED_1, RX_SPEED_1, FREQ_1);

        String resultsStr = results.toString();
        assertTrue(resultsStr.contains("linkId=" + LINK_ID_1));
        assertTrue(resultsStr.contains("rssi=" + RSSI_1));
        assertTrue(resultsStr.contains("txBitrate=" + TX_SPEED_1));
        assertTrue(resultsStr.contains("rxBitrate=" + RX_SPEED_1));
        assertTrue(resultsStr.contains("freq=" + FREQ_1));
    }

    /**
     * Verify convenience outer getters delegate properties to the link with the best RSSI,
     * and missing links return expected defaults.
     */
    @Test
    public void testBestLinkSelectionAndDefaults() {
        // Construct three links:
        // Link 0: worst RSSI (-75), but highest speeds (500, 450)
        // Link 1: best RSSI (-55), medium speeds (300, 250)
        // Link 2: medium RSSI (-65), lowest speeds (100, 80)
        WifiSignalPollResults results = new WifiSignalPollResults();
        results.addEntry(0, -75, 500, 450, 2412);
        results.addEntry(1, -55, 300, 250, 5180);
        results.addEntry(2, -65, 100, 80, 5825);

        // Verify that Convenience Getters without linkId return values corresponding to the BEST
        // RSSI Link (Link 1)
        assertEquals(-55, results.getRssiDbm());
        assertEquals(300, results.getTxLinkSpeedMbps());
        assertEquals(250, results.getRxLinkSpeedMbps());
        assertEquals(5180, results.getFrequencyMhz());

        // Verify individual link gets are preserved
        assertEquals(-75, results.getRssiDbm(0));
        assertEquals(500, results.getTxLinkSpeedMbps(0));

        // Scenario: Empty construction should match invalid defaults
        WifiSignalPollResults emptyResults = new WifiSignalPollResults();
        assertEquals(-127, emptyResults.getRssiDbm());
        assertEquals(0, emptyResults.getTxLinkSpeedMbps());
        assertEquals(0, emptyResults.getRxLinkSpeedMbps());
        assertEquals(0, emptyResults.getFrequencyMhz());

        // Scenario: Valid queries to non-existent links should return defaults
        assertEquals(-127, results.getRssiDbm(99));
        assertEquals(0, results.getTxLinkSpeedMbps(99));
        assertEquals(0, results.getRxLinkSpeedMbps(99));
        assertEquals(0, results.getFrequencyMhz(99));
    }

    /**
     * Verify that the class enforces the internal 16-element limit while still
     * permitting updates to already existing link IDs.
     */
    @Test
    public void testMaxEntriesLimit() {
        WifiSignalPollResults results = new WifiSignalPollResults();

        // Add the maximum allowed entries (16 entries: link IDs 0 to 15)
        for (int i = 0; i < 16; i++) {
            results.addEntry(i, -60, 100, 100, 2412);
            assertTrue(results.isAvailable(i));
        }

        // Attempting to add a 17th entry should be rejected
        results.addEntry(16, -50, 200, 200, 5180);
        assertFalse(results.isAvailable(16));

        // However, updating an existing entry should still succeed
        results.addEntry(0, -40, 500, 500, 5825);
        assertEquals(-40, results.getRssiDbm(0));
        assertEquals(500, results.getTxLinkSpeedMbps(0));
    }
}
