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

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import androidx.test.filters.SmallTest;

import org.junit.Test;

/**
 * Unit tests for {@link ScheduleBitmap}.
 */
@SmallTest
public class ScheduleBitmapTest {

    @Test
    public void testDefaultConstructor() {
        ScheduleBitmap bitmap = new ScheduleBitmap();
        assertEquals(0L, bitmap.getValue());
        assertFalse(bitmap.mIsFrequencySet);
        assertEquals(0, bitmap.mChannelFrequency);
        assertEquals(0, bitmap.mBand);
        assertEquals(0, bitmap.mPreference);
    }

    @Test
    public void testParameterizedConstructorAndHexFormatting() {
        // Value requiring 8-character zero-padding
        ScheduleBitmap bitmap1 = new ScheduleBitmap(0x1AL, true, 2412, 1, 5);
        assertEquals(0x1AL, bitmap1.getValue());
        assertEquals("0000001a", bitmap1.mBitmap);
        assertTrue(bitmap1.mIsFrequencySet);
        assertEquals(2412, bitmap1.mChannelFrequency);
        assertEquals(1, bitmap1.mBand);
        assertEquals(5, bitmap1.mPreference);

        // Value with 8 full hex chars
        ScheduleBitmap bitmap2 = new ScheduleBitmap(0xFFFFFFFFL, false, 0, 0, 0);
        assertEquals(0xFFFFFFFFL, bitmap2.getValue());
        assertEquals("ffffffff", bitmap2.mBitmap);
    }

    @Test
    public void testGetValueFromHexString() {
        ScheduleBitmap bitmap = new ScheduleBitmap();
        bitmap.mBitmap = "000000ff";
        bitmap.mIsBitmapValueParsed = false;
        assertEquals(255L, bitmap.getValue());
        assertTrue(bitmap.mIsBitmapValueParsed);

        // Subsequent call returns cached parsed value
        assertEquals(255L, bitmap.getValue());
    }

    @Test
    public void testGetValueFromInvalidHexString() {
        ScheduleBitmap bitmap = new ScheduleBitmap();
        bitmap.mBitmap = "invalid_hex";
        bitmap.mIsBitmapValueParsed = false;
        assertEquals(0L, bitmap.getValue());
        assertTrue(bitmap.mIsBitmapValueParsed);
    }

    @Test
    public void testEqualsAndHashCode() {
        ScheduleBitmap bitmap1 = new ScheduleBitmap(0x1234L, true, 5180, 2, 3);
        ScheduleBitmap bitmap2 = new ScheduleBitmap(0x1234L, true, 5180, 2, 3);
        ScheduleBitmap bitmap3 = new ScheduleBitmap(0x1234L, false, 5180, 2, 3);
        ScheduleBitmap bitmap4 = new ScheduleBitmap(0x5678L, true, 5180, 2, 3);
        ScheduleBitmap bitmap5 = new ScheduleBitmap(0x1234L, true, 5200, 2, 3);
        ScheduleBitmap bitmap6 = new ScheduleBitmap(0x1234L, true, 5180, 1, 3);
        ScheduleBitmap bitmap7 = new ScheduleBitmap(0x1234L, true, 5180, 2, 4);

        assertTrue(bitmap1.equals(bitmap1));
        assertTrue(bitmap1.equals(bitmap2));
        assertTrue(bitmap2.equals(bitmap1));
        assertEquals(bitmap1.hashCode(), bitmap2.hashCode());

        assertFalse(bitmap1.equals(null));
        assertFalse(bitmap1.equals("different object type"));
        assertFalse(bitmap1.equals(bitmap3));
        assertFalse(bitmap1.equals(bitmap4));
        assertFalse(bitmap1.equals(bitmap5));
        assertFalse(bitmap1.equals(bitmap6));
        assertFalse(bitmap1.equals(bitmap7));
        assertNotEquals(bitmap1.hashCode(), bitmap4.hashCode());

        // Default constructed (mBitmap=null) vs constructed with value 0
        ScheduleBitmap defaultBitmap = new ScheduleBitmap();
        ScheduleBitmap zeroBitmap = new ScheduleBitmap(0L, false, 0, 0, 0);
        assertTrue(defaultBitmap.equals(zeroBitmap));
        assertTrue(zeroBitmap.equals(defaultBitmap));
        assertEquals(defaultBitmap.hashCode(), zeroBitmap.hashCode());
    }

    @Test
    public void testToString() {
        ScheduleBitmap bitmap = new ScheduleBitmap(0x1AL, true, 2412, 1, 5);
        String str = bitmap.toString();
        assertNotNull(str);
        assertTrue(str.contains("0000001a"));
        assertTrue(str.contains("isFrequencySet=true"));
        assertTrue(str.contains("channelFrequency=2412"));
        assertTrue(str.contains("band=1"));
        assertTrue(str.contains("preference=5"));
    }
}

