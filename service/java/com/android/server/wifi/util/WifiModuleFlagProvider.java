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

package com.android.server.wifi.util;

import com.android.net.module.util.ModuleFlagProvider;

import java.util.Objects;

/**
 * Implementation of {@link ModuleFlagProvider.FlagProvider} for the Wifi module.
 *
 * <p>This class is used by connectivity static libraries (which are shared between
 * Connectivity, Wifi, and other modules) to access aconfig flags defined in the
 * Wifi module. This allows shared code to gate features based on flags that are
 * specific to the module it is currently running in.
 */
public class WifiModuleFlagProvider implements ModuleFlagProvider.FlagProvider {
    @Override
    public boolean isFeatureFlagEnabled(String featureName) {
        if (Objects.equals(featureName, ModuleFlagProvider.FLAG_NETLINK_NO_TIMEOUTS)) {
            // Wifi does not yet have a flag for this, but we can add one if needed.
            // For now, return false.
            return false;
        }
        if (Objects.equals(featureName, ModuleFlagProvider.FLAG_PACKETREADER_NOTHROW)) {
            return com.android.wifi.flags.Flags.packetReaderNoThrow();
        }
        throw new IllegalArgumentException("Unknown feature flag: " + featureName);
    }
}
