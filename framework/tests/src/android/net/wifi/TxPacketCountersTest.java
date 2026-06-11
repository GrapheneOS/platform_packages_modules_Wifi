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
import static org.junit.Assert.assertNotEquals;

import android.os.Parcel;

import androidx.test.filters.SmallTest;

import org.junit.Test;

/**
 * Unit tests for {@link android.net.wifi.TxPacketCounters}.
 */
@SmallTest
public class TxPacketCountersTest {

    /**
     * Verify getters and constructor.
     */
    @Test
    public void testGetters() {
        TxPacketCounters counters = new TxPacketCounters(100, 5);
        assertEquals(100, counters.getTxPacketSucceeded());
        assertEquals(5, counters.getTxPacketFailed());
    }

    /**
     * Verify parceling serialization/deserialization.
     */
    @Test
    public void testParceling() {
        TxPacketCounters counters = new TxPacketCounters(250, 12);
        Parcel parcel = Parcel.obtain();
        counters.writeToParcel(parcel, 0);
        parcel.setDataPosition(0);

        TxPacketCounters deserialized = TxPacketCounters.CREATOR.createFromParcel(parcel);
        assertEquals(counters, deserialized);
        assertEquals(250, deserialized.getTxPacketSucceeded());
        assertEquals(12, deserialized.getTxPacketFailed());
        parcel.recycle();
    }

    /**
     * Verify equals and hashCode contracts.
     */
    @Test
    public void testEqualsAndHashCode() {
        TxPacketCounters counters1 = new TxPacketCounters(500, 20);
        TxPacketCounters counters2 = new TxPacketCounters(500, 20);
        TxPacketCounters counters3 = new TxPacketCounters(500, 21);
        TxPacketCounters counters4 = new TxPacketCounters(501, 20);

        assertEquals(counters1, counters2);
        assertEquals(counters1.hashCode(), counters2.hashCode());

        assertNotEquals(counters1, counters3);
        assertNotEquals(counters1, counters4);
        assertNotEquals(counters1, null);
    }

    /**
     * Verify toString output format.
     */
    @Test
    public void testToString() {
        TxPacketCounters counters = new TxPacketCounters(42, 3);
        String expected = "TxPacketCounters{txPacketSucceeded=42, txPacketFailed=3}";
        assertEquals(expected, counters.toString());
    }
}
