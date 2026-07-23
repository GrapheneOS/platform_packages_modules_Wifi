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

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotSame;

import android.os.Parcel;

import androidx.test.filters.SmallTest;

import org.junit.Test;

/**
 * Unit tests for {@link DeviceWiphyCapabilities}.
 */
@SmallTest
public class DeviceWiphyCapabilitiesTest {

    @Test
    public void testBuilderAndGetters() {
        int[] widths = {ScanResult.CHANNEL_WIDTH_20MHZ, ScanResult.CHANNEL_WIDTH_40MHZ};
        DeviceWiphyCapabilities caps = new DeviceWiphyCapabilities.Builder()
                .setSupportedChannelWidths(widths)
                .setMaxNumberAkms(3)
                .setMaxNumberRxSpatialStreams(2)
                .setMaxNumberTxSpatialStreams(4)
                .build();

        assertArrayEquals(widths, caps.getSupportedChannelWidths());
        assertEquals(3, caps.getMaxNumberAkms());
        assertEquals(2, caps.getMaxNumberRxSpatialStreams());
        assertEquals(4, caps.getMaxNumberTxSpatialStreams());
    }

    @Test
    public void testImmutability() {
        int[] widths = {ScanResult.CHANNEL_WIDTH_20MHZ};
        DeviceWiphyCapabilities caps = new DeviceWiphyCapabilities.Builder()
                .setSupportedChannelWidths(widths)
                .build();

        int[] returnedWidths = caps.getSupportedChannelWidths();
        assertNotSame(widths, returnedWidths);

        // Modify returned array, should not affect the object
        returnedWidths[0] = ScanResult.CHANNEL_WIDTH_80MHZ;
        assertArrayEquals(widths, caps.getSupportedChannelWidths());
    }

    @Test
    public void testParcelable() {
        int[] widths = {ScanResult.CHANNEL_WIDTH_20MHZ, ScanResult.CHANNEL_WIDTH_80MHZ};
        DeviceWiphyCapabilities caps = new DeviceWiphyCapabilities.Builder()
                .setSupportedChannelWidths(widths)
                .setMaxNumberAkms(5)
                .setMaxNumberRxSpatialStreams(3)
                .setMaxNumberTxSpatialStreams(3)
                .build();

        Parcel parcel = Parcel.obtain();
        caps.writeToParcel(parcel, 0);
        parcel.setDataPosition(0);

        DeviceWiphyCapabilities deserialized =
                DeviceWiphyCapabilities.CREATOR.createFromParcel(parcel);
        parcel.recycle();

        assertEquals(caps, deserialized);
    }
}
