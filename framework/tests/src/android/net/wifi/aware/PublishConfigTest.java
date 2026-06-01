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

package android.net.wifi.aware;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.junit.Assume.assumeTrue;

import android.net.wifi.OuiKeyedData;
import android.net.wifi.ScanResult;
import android.os.Build;
import android.os.Parcel;
import android.os.PersistableBundle;

import androidx.test.filters.SmallTest;

import com.android.modules.utils.build.SdkLevel;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/** Unit test for {@link PublishConfig} */
@SmallTest
public class PublishConfigTest {
    private static final String TEST_SERVICE_NAME = "some.service.name";
    private static final byte[] TEST_SSI = "someSsi".getBytes();
    private static final List<byte[]> TEST_MATCH_FILTER =
            Arrays.asList("filter1".getBytes(), "filter2".getBytes());

    @Test
    public void testBuilder() {
        PublishConfig.Builder builder =
                new PublishConfig.Builder()
                        .setServiceName(TEST_SERVICE_NAME)
                        .setServiceSpecificInfo(TEST_SSI)
                        .setMatchFilter(TEST_MATCH_FILTER)
                        .setPublishType(PublishConfig.PUBLISH_TYPE_SOLICITED)
                        .setTtlSec(100)
                        .setTerminateNotificationEnabled(false)
                        .setRangingEnabled(true);

        if (SdkLevel.isAtLeastT()) {
            builder.setInstantCommunicationModeEnabled(true, ScanResult.WIFI_BAND_5_GHZ);
        }
        if (SdkLevel.isAtLeastU()) {
            builder.setFrameworkOffloadedPairingEnabled(true);
            builder.setSuspendable(true);
            AwarePairingConfig pairingConfig =
                    new AwarePairingConfig.Builder().setPairingSetupEnabled(true).build();
            builder.setPairingConfig(pairingConfig);
        }
        if (SdkLevel.isAtLeastV()) {
            OuiKeyedData vendorData =
                    new OuiKeyedData.Builder(0x123456, new PersistableBundle()).build();
            builder.setVendorData(Collections.singletonList(vendorData));
        }

        PublishConfig config = builder.build();

        assertEquals(PublishConfig.PUBLISH_TYPE_SOLICITED, config.mPublishType);
        assertEquals(100, config.mTtlSec);
        assertEquals(false, config.mEnableTerminateNotification);
        assertEquals(true, config.mEnableRanging);

        if (SdkLevel.isAtLeastT()) {
            assertTrue(config.isInstantCommunicationModeEnabled());
            assertEquals(ScanResult.WIFI_BAND_5_GHZ, config.getInstantCommunicationBand());
        }
        if (SdkLevel.isAtLeastU()) {
            assertTrue(config.isFrameworkOffloadedPairingEnabled());
            assertTrue(config.isSuspendable());
            assertTrue(config.getPairingConfig() != null);
        }
        if (SdkLevel.isAtLeastV()) {
            assertEquals(1, config.getVendorData().size());
        }

        PublishConfig configCopy = new PublishConfig.Builder(config).build();
        assertEquals(config, configCopy);
    }

    @Test
    public void testBuilderDefaults() {
        PublishConfig config = new PublishConfig.Builder().build();

        assertEquals(PublishConfig.PUBLISH_TYPE_UNSOLICITED, config.mPublishType);
        assertEquals(0, config.mTtlSec);
        assertEquals(true, config.mEnableTerminateNotification);
        assertEquals(false, config.mEnableRanging);
    }

    @Test
    public void testParcel() {
        PublishConfig.Builder builder =
                new PublishConfig.Builder()
                        .setServiceName(TEST_SERVICE_NAME)
                        .setServiceSpecificInfo(TEST_SSI)
                        .setMatchFilter(TEST_MATCH_FILTER)
                        .setPublishType(PublishConfig.PUBLISH_TYPE_SOLICITED)
                        .setTtlSec(100)
                        .setTerminateNotificationEnabled(false)
                        .setRangingEnabled(true);

        if (SdkLevel.isAtLeastT()) {
            builder.setInstantCommunicationModeEnabled(true, ScanResult.WIFI_BAND_5_GHZ);
        }
        if (SdkLevel.isAtLeastU()) {
            builder.setFrameworkOffloadedPairingEnabled(true);
            builder.setSuspendable(true);
            AwarePairingConfig pairingConfig =
                    new AwarePairingConfig.Builder().setPairingSetupEnabled(true).build();
            builder.setPairingConfig(pairingConfig);
        }
        if (SdkLevel.isAtLeastV()) {
            OuiKeyedData vendorData =
                    new OuiKeyedData.Builder(0x123456, new PersistableBundle()).build();
            builder.setVendorData(Collections.singletonList(vendorData));
        }

        PublishConfig config = builder.build();

        Parcel parcel = Parcel.obtain();
        config.writeToParcel(parcel, 0);
        parcel.setDataPosition(0);
        PublishConfig configFromParcel = PublishConfig.CREATOR.createFromParcel(parcel);

        assertEquals(config, configFromParcel);
        assertEquals(config.hashCode(), configFromParcel.hashCode());
    }

    @Test
    public void testEqualsAndHashCode() {
        PublishConfig config1 =
                new PublishConfig.Builder()
                        .setServiceName(TEST_SERVICE_NAME)
                        .setServiceSpecificInfo(TEST_SSI)
                        .build();

        PublishConfig config2 =
                new PublishConfig.Builder()
                        .setServiceName(TEST_SERVICE_NAME)
                        .setServiceSpecificInfo(TEST_SSI)
                        .build();

        assertEquals(config1, config2);
        assertEquals(config1.hashCode(), config2.hashCode());

        PublishConfig config3 =
                new PublishConfig.Builder()
                        .setServiceName(TEST_SERVICE_NAME + ".other")
                        .setServiceSpecificInfo(TEST_SSI)
                        .build();
        assertNotEquals(config1, config3);
    }

    @Test
    public void testInvalidBuilder() {
        assertThrows(
                IllegalArgumentException.class,
                () -> new PublishConfig.Builder().setServiceName(null));
        assertThrows(
                IllegalArgumentException.class, () -> new PublishConfig.Builder().setTtlSec(-1));
    }
}
