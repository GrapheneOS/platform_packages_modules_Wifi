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

/** Unit test for {@link SubscribeConfig} */
@SmallTest
public class SubscribeConfigTest {
    private static final String TEST_SERVICE_NAME = "some.service.name";
    private static final byte[] TEST_SSI = "someSsi".getBytes();
    private static final List<byte[]> TEST_MATCH_FILTER =
            Arrays.asList("filter1".getBytes(), "filter2".getBytes());

    @Test
    public void testBuilder() {
        SubscribeConfig.Builder builder =
                new SubscribeConfig.Builder()
                        .setServiceName(TEST_SERVICE_NAME)
                        .setServiceSpecificInfo(TEST_SSI)
                        .setMatchFilter(TEST_MATCH_FILTER)
                        .setSubscribeType(SubscribeConfig.SUBSCRIBE_TYPE_ACTIVE)
                        .setTtlSec(100)
                        .setTerminateNotificationEnabled(false)
                        .setIngressDistanceMm(1000)
                        .setEgressDistanceMm(2000)
                        .setPeriodicRangingEnabled(true)
                        .setPeriodicRangingInterval(SubscribeConfig.PERIODIC_RANGING_INTERVAL_512TU)
                        .setRttBurstSize(8)
                        .setFrequencyMhz(2412)
                        .setCenterFreq0Mhz(2412)
                        .setCenterFreq1Mhz(0)
                        .setPreamble(ScanResult.PREAMBLE_HT)
                        .setChannelWidth(ScanResult.CHANNEL_WIDTH_20MHZ);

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

        SubscribeConfig config = builder.build();

        assertEquals(SubscribeConfig.SUBSCRIBE_TYPE_ACTIVE, config.mSubscribeType);
        assertEquals(100, config.mTtlSec);
        assertEquals(false, config.mEnableTerminateNotification);
        assertEquals(1000, config.getIngressDistanceMm());
        assertEquals(2000, config.getEgressDistanceMm());
        assertEquals(true, config.isPeriodicRangingEnabled());
        assertEquals(
                SubscribeConfig.PERIODIC_RANGING_INTERVAL_512TU,
                config.getPeriodicRangingInterval());
        assertEquals(8, config.getRttBurstSize());
        assertEquals(2412, config.getFrequencyMhz());
        assertEquals(2412, config.getCenterFreq0Mhz());
        assertEquals(0, config.getCenterFreq1Mhz());
        assertEquals(ScanResult.PREAMBLE_HT, config.getPreamble());
        assertEquals(ScanResult.CHANNEL_WIDTH_20MHZ, config.getChannelWidth());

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

        SubscribeConfig configCopy = new SubscribeConfig.Builder(config).build();
        assertEquals(config, configCopy);
    }

    @Test
    public void testBuilderDefaults() {
        SubscribeConfig config = new SubscribeConfig.Builder().build();

        assertEquals(SubscribeConfig.SUBSCRIBE_TYPE_PASSIVE, config.mSubscribeType);
        assertEquals(0, config.mTtlSec);
        assertEquals(true, config.mEnableTerminateNotification);
        assertThrows(IllegalStateException.class, () -> config.getIngressDistanceMm());
        assertThrows(IllegalStateException.class, () -> config.getEgressDistanceMm());
    }

    @Test
    public void testParcel() {
        SubscribeConfig.Builder builder =
                new SubscribeConfig.Builder()
                        .setServiceName(TEST_SERVICE_NAME)
                        .setServiceSpecificInfo(TEST_SSI)
                        .setMatchFilter(TEST_MATCH_FILTER)
                        .setSubscribeType(SubscribeConfig.SUBSCRIBE_TYPE_ACTIVE)
                        .setTtlSec(100)
                        .setTerminateNotificationEnabled(false)
                        .setIngressDistanceMm(1000)
                        .setEgressDistanceMm(2000)
                        .setPeriodicRangingEnabled(true)
                        .setPeriodicRangingInterval(SubscribeConfig.PERIODIC_RANGING_INTERVAL_512TU)
                        .setRttBurstSize(8)
                        .setFrequencyMhz(2412)
                        .setCenterFreq0Mhz(2412)
                        .setCenterFreq1Mhz(0)
                        .setPreamble(ScanResult.PREAMBLE_HT)
                        .setChannelWidth(ScanResult.CHANNEL_WIDTH_20MHZ);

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

        SubscribeConfig config = builder.build();

        Parcel parcel = Parcel.obtain();
        config.writeToParcel(parcel, 0);
        parcel.setDataPosition(0);
        SubscribeConfig configFromParcel = SubscribeConfig.CREATOR.createFromParcel(parcel);

        assertEquals(config, configFromParcel);
        assertEquals(config.hashCode(), configFromParcel.hashCode());
    }

    @Test
    public void testEqualsAndHashCode() {
        SubscribeConfig config1 =
                new SubscribeConfig.Builder()
                        .setServiceName(TEST_SERVICE_NAME)
                        .setServiceSpecificInfo(TEST_SSI)
                        .build();

        SubscribeConfig config2 =
                new SubscribeConfig.Builder()
                        .setServiceName(TEST_SERVICE_NAME)
                        .setServiceSpecificInfo(TEST_SSI)
                        .build();

        assertEquals(config1, config2);
        assertEquals(config1.hashCode(), config2.hashCode());

        SubscribeConfig config3 =
                new SubscribeConfig.Builder()
                        .setServiceName(TEST_SERVICE_NAME + ".other")
                        .setServiceSpecificInfo(TEST_SSI)
                        .build();
        assertNotEquals(config1, config3);
    }

    @Test
    public void testBuilderInvalid() {
        assertThrows(
                IllegalArgumentException.class,
                () -> new SubscribeConfig.Builder().setServiceName(null));
        assertThrows(
                IllegalArgumentException.class, () -> new SubscribeConfig.Builder().setTtlSec(-1));
    }
}
