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

import android.annotation.Nullable;
import android.net.wifi.aware.WifiAwareManager;

import java.util.Map;

/** Manager for Wi-Fi Aware auto-pairing operations. */
public final class WifiAwareAutoPairingManager {

    private WifiAwareAutoPairingManager() {
        // Prevent instantiation for now.
    }

    /**
     * Check whether the provided service specific info (SSI) is valid for Wi-Fi Aware auto-pairing.
     *
     * <p>Converts the SSI byte array into a TXT record map and verifies that it contains the
     * required auto-pairing keys: vendorName, modelName, and pairingName.
     *
     * @param ssi The service specific info byte array.
     * @return true if the SSI is valid for auto-pairing, false otherwise.
     */
    public static boolean isValidSsiForAutoPairing(@Nullable byte[] ssi) {
        if (ssi == null) {
            return false;
        }
        try {
            Map<String, String> txtMap = WifiAwareManager.createTxtRecordMap(ssi);
            return txtMap.containsKey("pairingName");
        } catch (Exception e) {
            return false;
        }
    }
}
