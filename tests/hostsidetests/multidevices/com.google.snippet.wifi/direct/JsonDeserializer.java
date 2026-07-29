/*
 * Copyright (C) 2023 The Android Open Source Project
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

package com.google.snippet.wifi.direct;

import android.net.MacAddress;
import android.net.wifi.p2p.WifiP2pConfig;
import android.net.wifi.p2p.WifiP2pPairingBootstrappingConfig;

import org.json.JSONException;
import org.json.JSONObject;

/** Deserializes JSONObject into data objects defined in Android API. */
public class JsonDeserializer {
    private static final String PERSISTENT_MODE = "persistent_mode";
    private static final String DEVICE_ADDRESS = "device_address";
    private static final String GROUP_CLIENT_IP_PROVISIONING_MODE =
            "group_client_ip_provisioning_mode";
    private static final String GROUP_OPERATING_BAND = "group_operating_band";
    private static final String GROUP_OPERATING_FREQUENCY = "group_operating_frequency";
    private static final String NETWORK_NAME = "network_name";
    private static final String PASSPHRASE = "passphrase";
    private static final String WPS_SETUP = "wps_setup";
    private static final String PCC_MODE = "pcc_mode";
    private static final String PAIRING_BOOTSTRAPPING_CONFIG = "pairing_bootstrapping_config";
    private static final String PAIRING_BOOTSTRAPPING_METHOD = "pairing_bootstrapping_method";
    private static final String PAIRING_BOOTSTRAPPING_PASSWORD = "pairing_bootstrapping_password";
    private static final String AUTHORIZE_CONNECTION_FROM_PEER = "authorize_connection_from_peer";

    /**
     * Converts Python dict to {@link WifiP2pConfig}.
     *
     * @param jsonObject Python dict representing {@link WifiP2pConfig}.
     * @return {@link WifiP2pConfig}.
     * @throws JSONException if the JSON object is malformed.
     */
    public static WifiP2pConfig jsonToWifiP2pConfig(JSONObject jsonObject) throws JSONException {
        if (jsonObject.has(WPS_SETUP)) {
            // Create WifiP2pConfig directly.
            WifiP2pConfig config = new WifiP2pConfig();
            config.wps.setup = jsonObject.getInt(WPS_SETUP);
            if (jsonObject.has(DEVICE_ADDRESS)) {
                config.deviceAddress = jsonObject.getString(DEVICE_ADDRESS);
            }
            return config;
        }

        // Create WifiP2pConfig through builder.
        WifiP2pConfig.Builder builder = new WifiP2pConfig.Builder();
        if (jsonObject.has(PERSISTENT_MODE)) {
            builder.enablePersistentMode(jsonObject.getBoolean(PERSISTENT_MODE));
        }
        if (jsonObject.has(DEVICE_ADDRESS)) {
            builder.setDeviceAddress(MacAddress.fromString(jsonObject.getString(DEVICE_ADDRESS)));
        }
        if (jsonObject.has(GROUP_CLIENT_IP_PROVISIONING_MODE)) {
            builder.setGroupClientIpProvisioningMode(
                    jsonObject.getInt(GROUP_CLIENT_IP_PROVISIONING_MODE)
            );
        }
        if (jsonObject.has(GROUP_OPERATING_BAND)) {
            builder.setGroupOperatingBand(jsonObject.getInt(GROUP_OPERATING_BAND));
        }
        if (jsonObject.has(GROUP_OPERATING_FREQUENCY)) {
            builder.setGroupOperatingFrequency(jsonObject.getInt(GROUP_OPERATING_FREQUENCY));
        }
        if (jsonObject.has(NETWORK_NAME)) {
            builder.setNetworkName(jsonObject.getString(NETWORK_NAME));
        }
        if (jsonObject.has(PASSPHRASE)) {
            builder.setPassphrase(jsonObject.getString(PASSPHRASE));
        }
        if (android.os.Build.VERSION.SDK_INT
                >= android.os.Build.VERSION_CODES.BAKLAVA) {
            if (jsonObject.has(PCC_MODE)) {
                builder.setPccModeConnectionType(jsonObject.getInt(PCC_MODE));
            }
            if (jsonObject.has(PAIRING_BOOTSTRAPPING_CONFIG)) {
                JSONObject pairingConfigJson =
                        jsonObject.getJSONObject(PAIRING_BOOTSTRAPPING_CONFIG);
                int method = pairingConfigJson.getInt(PAIRING_BOOTSTRAPPING_METHOD);
                String password = pairingConfigJson.has(PAIRING_BOOTSTRAPPING_PASSWORD)
                        ? pairingConfigJson.getString(PAIRING_BOOTSTRAPPING_PASSWORD) : null;
                WifiP2pPairingBootstrappingConfig pairingConfig =
                        new WifiP2pPairingBootstrappingConfig(method, password);
                builder.setPairingBootstrappingConfig(pairingConfig);
            }
            if (jsonObject.has(AUTHORIZE_CONNECTION_FROM_PEER)) {
                builder.setAuthorizeConnectionFromPeerEnabled(
                        jsonObject.getBoolean(AUTHORIZE_CONNECTION_FROM_PEER));
            }
        }
        return builder.build();
    }

}
