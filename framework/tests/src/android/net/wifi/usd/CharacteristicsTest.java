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

package android.net.wifi.usd;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assume.assumeTrue;

import android.net.wifi.util.Environment;
import android.os.Bundle;
import android.os.Parcel;

import androidx.test.filters.SmallTest;

import org.junit.Test;

/**
 * Unit test harness for {@link Characteristics}.
 */
@SmallTest
public class CharacteristicsTest {
    @Test
    public void testGetters() {
        Bundle bundle = new Bundle();
        bundle.putInt(Characteristics.KEY_MAX_SERVICE_NAME_LENGTH, 10);
        bundle.putInt(Characteristics.KEY_MAX_SERVICE_SPECIFIC_INFO_LENGTH, 20);
        bundle.putInt(Characteristics.KEY_MAX_MATCH_FILTER_LENGTH, 30);
        bundle.putInt(Characteristics.KEY_MAX_NUM_PUBLISH_SESSIONS, 2);
        bundle.putInt(Characteristics.KEY_MAX_NUM_SUBSCRIBE_SESSIONS, 3);

        Characteristics characteristics = new Characteristics(bundle);

        assertEquals(10, characteristics.getMaxServiceNameLength());
        assertEquals(20, characteristics.getMaxServiceSpecificInfoLength());
        assertEquals(30, characteristics.getMaxMatchFilterLength());
        assertEquals(2, characteristics.getMaxNumberOfPublishSessions());
        assertEquals(3, characteristics.getMaxNumberOfSubscribeSessions());
    }

    @Test
    public void testParcelable() {
        Bundle bundle = new Bundle();
        bundle.putInt(Characteristics.KEY_MAX_SERVICE_NAME_LENGTH, 10);
        bundle.putInt(Characteristics.KEY_MAX_SERVICE_SPECIFIC_INFO_LENGTH, 20);
        bundle.putInt(Characteristics.KEY_MAX_MATCH_FILTER_LENGTH, 30);
        bundle.putInt(Characteristics.KEY_MAX_NUM_PUBLISH_SESSIONS, 2);
        bundle.putInt(Characteristics.KEY_MAX_NUM_SUBSCRIBE_SESSIONS, 3);
        bundle.putBoolean(
                Characteristics.KEY_BOOLEAN_FINDING_PROXIMITY_DETECTION_DEVICES_SUPPORTED, true);

        Characteristics characteristics = new Characteristics(bundle);

        Parcel parcel = Parcel.obtain();
        characteristics.writeToParcel(parcel, 0);
        parcel.setDataPosition(0);

        Characteristics unparcelled = Characteristics.CREATOR.createFromParcel(parcel);
        parcel.recycle();

        assertEquals(characteristics.getMaxServiceNameLength(),
                unparcelled.getMaxServiceNameLength());
        assertEquals(characteristics.getMaxServiceSpecificInfoLength(),
                unparcelled.getMaxServiceSpecificInfoLength());
        assertEquals(characteristics.getMaxMatchFilterLength(),
                unparcelled.getMaxMatchFilterLength());
        assertEquals(characteristics.getMaxNumberOfPublishSessions(),
                unparcelled.getMaxNumberOfPublishSessions());
        assertEquals(characteristics.getMaxNumberOfSubscribeSessions(),
                unparcelled.getMaxNumberOfSubscribeSessions());
        if (Environment.isSdkNewerThanB()) {
            assertEquals(characteristics.isFindingProximityDetectionDevicesSupported(),
                    unparcelled.isFindingProximityDetectionDevicesSupported());
        }
    }

    @Test
    public void testIsFindingProximityDetectionDevicesSupported() {
        assumeTrue(Environment.isSdkNewerThanB());
        Bundle bundle = new Bundle();
        bundle.putBoolean(
                Characteristics.KEY_BOOLEAN_FINDING_PROXIMITY_DETECTION_DEVICES_SUPPORTED, true);
        Characteristics characteristics = new Characteristics(bundle);
        assertTrue(characteristics.isFindingProximityDetectionDevicesSupported());

        Bundle bundle2 = new Bundle();
        bundle2.putBoolean(
                Characteristics.KEY_BOOLEAN_FINDING_PROXIMITY_DETECTION_DEVICES_SUPPORTED, false);
        Characteristics characteristics2 = new Characteristics(bundle2);
        assertFalse(characteristics2.isFindingProximityDetectionDevicesSupported());
    }
}
