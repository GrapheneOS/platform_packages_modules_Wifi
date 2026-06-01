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
import static org.junit.Assert.assertTrue;

import android.net.wifi.aware.WifiAwareManager;
import android.os.Build;

import androidx.test.filters.SmallTest;

import com.android.server.wifi.WifiBaseTest;

import org.junit.Test;

import java.util.HashMap;
import java.util.Map;

/** Unit test for {@link WifiAwareAutoPairingManager} */
@SmallTest
public class WifiAwareAutoPairingManagerTest extends WifiBaseTest {

    @Test
    public void testIsValidSsiForAutoPairing_nullSsi() {
        assertFalse(WifiAwareAutoPairingManager.isValidSsiForAutoPairing(null));
    }

    @Test
    public void testIsValidSsiForAutoPairing_invalidTlvBuffer() {
        byte[] invalidSsi = new byte[] {0, 1, 2, 3};
        assertFalse(WifiAwareAutoPairingManager.isValidSsiForAutoPairing(invalidSsi));
    }

    @Test
    public void testIsValidSsiForAutoPairing_validSsi() {
        Map<String, String> map = new HashMap<>();
        map.put("pairingName", "Pixel-1234");

        byte[] ssi = WifiAwareManager.createTxtRecordTlvBuffer(map);
        assertTrue(WifiAwareAutoPairingManager.isValidSsiForAutoPairing(ssi));
    }


    @Test
    public void testIsValidSsiForAutoPairing_missingPairingName() {
        Map<String, String> map = new HashMap<>();
        byte[] ssi = WifiAwareManager.createTxtRecordTlvBuffer(map);
        assertFalse(WifiAwareAutoPairingManager.isValidSsiForAutoPairing(ssi));
    }

    @Test
    public void testGenerateSsiForAutoPairing() {
        byte[] ssi = WifiAwareAutoPairingManager.generateSsiForAutoPairing();
        Map<String, String> txtMap = WifiAwareManager.createTxtRecordMap(ssi);

        assertEquals(Build.MANUFACTURER, txtMap.get("vendorName"));
        assertEquals(Build.MODEL, txtMap.get("modelName"));
        assertTrue(txtMap.get("pairingName").startsWith("Android"));
        assertEquals(11, txtMap.get("pairingName").length());
    }
}
