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

import static com.android.wifi.flags.Flags.FLAG_WIFICOND_REPLACEMENT_APIS;

import android.annotation.FlaggedApi;
import android.annotation.Hide;
import android.annotation.NonNull;
import android.annotation.SystemApi;
import android.net.wifi.nl80211.NativeScanResult;
import android.os.Bundle;

import java.util.List;

/**
 * Interface for intercepting and overriding Wi-Fi scan results.
 */
@Hide
@FlaggedApi(FLAG_WIFICOND_REPLACEMENT_APIS)
@SystemApi
public interface WifiScanResultInterceptor {

    /**
     * Bundle extra key for PNO settings.
     */
    String EXTRA_PNO_SETTINGS = "android.net.wifi.extra.PNO_SETTINGS";

    /**
     * Bundle extra key for scan frequencies.
     */
    String EXTRA_SCANNING_PARAM_FREQUENCIES = "android.net.wifi.extra.SCANNING_PARAM_FREQUENCIES";

    /**
     * Bundle extra key for scan type.
     *
     * <p>Valid values are:
     * <ul>
     * <li>0 for single scan</li>
     * <li>1 for PNO scan</li>
     * </ul>
     */
    String EXTRA_SCANNING_PARAM_SCAN_TYPE = "android.net.wifi.extra.SCANNING_PARAM_SCAN_TYPE";

    /**
     * Bundle extra key for hidden ssids as a list of {@link WifiSsid}.
     */
    String EXTRA_SCANNING_PARAM_HIDDEN_SSIDS = "android.net.wifi.extra.SCANNING_PARAM_HIDDEN_SSIDS";

    /**
     * Intercept and override Wi-Fi scan results.
     *
     * <p><strong>Note:</strong> This method is called synchronously from the system server's
     * Wi-Fi handler thread and executes on a Binder thread in the client process.
     * Implementations must be fast (returning within a few milliseconds) and must
     * <strong>not</strong> call back into {@link WifiManager} or other blocking APIs. Doing so
     * will block the entire Wi-Fi stack and can lead to system-wide deadlocks or watchdog reboots.
     *
     * @param scanResults List of scan results to be intercepted.
     * @param scanParameters Bundle containing scan parameters.
     * Supported keys:
     * <ul>
     * <li>{@link #EXTRA_SCANNING_PARAM_FREQUENCIES} (List of Integer)</li>
     * <li>{@link #EXTRA_SCANNING_PARAM_SCAN_TYPE} (int)</li>
     * <li>{@link #EXTRA_SCANNING_PARAM_HIDDEN_SSIDS} (List of {@link WifiSsid})</li>
     * <li>{@link #EXTRA_PNO_SETTINGS} ({@link PnoSettings})</li>
     * </ul>
     * @return List of overridden scan results.
     */
    @NonNull
    List<NativeScanResult> interceptScanResults(
            @NonNull List<NativeScanResult> scanResults, @NonNull Bundle scanParameters);
}
