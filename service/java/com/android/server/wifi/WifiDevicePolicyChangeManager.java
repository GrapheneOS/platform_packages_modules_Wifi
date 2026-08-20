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

package com.android.server.wifi;

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.annotation.SuppressLint;
import android.annotation.RequiresFlag;

import android.app.admin.DevicePolicyManager;
import android.app.admin.PolicyIdentifier;
import android.app.admin.ResolvedDeviceWidePolicyCallback;
import android.app.admin.flags.Flags;
import android.app.admin.policy.DeviceConnectivityManagement.Wifi;
import android.content.Context;
import android.util.Log;

import com.android.modules.utils.HandlerExecutor;
import com.android.wifi.flags.FeatureFlags;

import java.io.FileDescriptor;
import java.io.PrintWriter;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArraySet;

/** Centralized manager to track Wifi-related device policies. */
public class WifiDevicePolicyChangeManager {
    private static final String TAG = "WifiDevicePolicyChangeManager";

    private final Context mContext;
    private final WifiThreadRunner mRunner;
    private final WifiInjector mWifiInjector;
    private final FeatureFlags mFeatureFlags;

    private final Set<DevicePolicyUpdateCallback> mCallbacks = new CopyOnWriteArraySet<>();
    private Integer mWifiSelectionPolicy;
    private Integer mLocalOnlyHotspotPolicy;
    private boolean mIsWifiServiceStarted = false;


    /** Callback to receive device policy updates. */
    public interface DevicePolicyUpdateCallback {
        /**
         * Called when the Wifi network selection policy changes.
         *
         * @param newPolicy The new policy value, one of {@link
         *     Wifi.WIFI_NETWORK_SELECTION_NO_RESTRICTION}, {@link
         *     Wifi.WIFI_NETWORK_SELECTION_MANAGED_WHEN_AVAILABLE}, or {@link
         *     Wifi.WIFI_NETWORK_SELECTION_MANAGED_ONLY}.
         */
        default void onWifiSelectionPolicyUpdate(@NonNull Integer newPolicy) {}

        /**
         * Called when the Wifi local only hotspot policy changes.
         *
         * @param newPolicy The new policy value, one of {@link
         *     Wifi.WIFI_LOCAL_ONLY_HOTSPOT_ENABLED} or {@link
         *     Wifi.WIFI_LOCAL_ONLY_HOTSPOT_DISABLED}.
         */
        default void onLocalOnlyHotspotPolicyUpdate(@NonNull Integer newPolicy) {}
    }

    public WifiDevicePolicyChangeManager(
            Context context, WifiThreadRunner threadRunner, WifiInjector wifiInjector) {
        mContext = context;
        mRunner = threadRunner;
        mWifiInjector = wifiInjector;
        mFeatureFlags = mWifiInjector.getDeviceConfigFacade().getFeatureFlags();
        if (Flags.policyStreamliningWifiNetworkSelection()) {
            mWifiSelectionPolicy = Wifi.WIFI_NETWORK_SELECTION_NO_RESTRICTION;
        }
        if (Flags.policyStreamliningWifiLocalOnlyHotspot()) {
            mLocalOnlyHotspotPolicy = Wifi.WIFI_LOCAL_ONLY_HOTSPOT_ENABLED;
        }
    }

    /**
     * Handles the boot completed event. This method registers callbacks with the {@link
     * DevicePolicyManager} to start listening for resolved device policy updates. This method is
     * idempotent and will return immediately if already initialized.
     */
    @SuppressLint("NewApi")
    public void handleBootCompleted() {
        if (mIsWifiServiceStarted) {
            return;
        }
        DevicePolicyManager dpm = mContext.getSystemService(DevicePolicyManager.class);
        if (dpm == null) {
            Log.e(TAG, "Failed to get DevicePolicyManager");
            return;
        }
        if (mFeatureFlags.managedWifiForMum()
                && Flags.policyStreamlining()
                && Flags.policyStreamliningWifiNetworkSelection()) {
            dpm.addResolvedDeviceWidePolicyCallback(
                    Wifi.WIFI_NETWORK_SELECTION,
                    new HandlerExecutor(mRunner.getHandler()),
                    new ResolvedDeviceWidePolicyCallback<Integer>() {
                        @Override
                        public void onValueChanged(
                                @NonNull PolicyIdentifier<Integer> id,
                                @Nullable Integer newValue,
                                @Nullable Integer oldValue) {
                            mRunner.post(
                                    () -> {
                                        Log.i(
                                                TAG,
                                                "Wifi selection policy changed from "
                                                        + oldValue
                                                        + " to "
                                                        + newValue);
                                        handleWifiSelectionPolicyChange(newValue);
                                    });
                        }
                    });
            Integer policyValue = dpm.getResolvedDeviceWidePolicy(Wifi.WIFI_NETWORK_SELECTION);
            if (policyValue != null) {
                handleWifiSelectionPolicyChange(policyValue);
            }
        }
        if (Flags.policyStreamliningSubscriptions()
                && Flags.policyStreamliningWifiLocalOnlyHotspot()) {
            dpm.addResolvedDeviceWidePolicyCallback(
                    Wifi.WIFI_LOCAL_ONLY_HOTSPOT,
                    new HandlerExecutor(mRunner.getHandler()),
                    new ResolvedDeviceWidePolicyCallback<Integer>() {
                        @Override
                        public void onValueChanged(
                                @NonNull PolicyIdentifier<Integer> id,
                                @Nullable Integer newValue,
                                @Nullable Integer oldValue) {
                            Log.i(
                                    TAG,
                                    "Wifi local only hotspot policy changed from "
                                            + oldValue
                                            + " to "
                                            + newValue);
                            handleLocalOnlyHotspotPolicyChange(newValue);
                        }
                    });
            Integer policyValue =
                    dpm.getResolvedDeviceWidePolicy(Wifi.WIFI_LOCAL_ONLY_HOTSPOT);
            if (policyValue != null) {
                handleLocalOnlyHotspotPolicyChange(policyValue);
            }
        }
        mIsWifiServiceStarted = true;
    }

    /** Registers a callback to receive device policy updates. */
    public void registerDevicePolicyUpdateCallback(DevicePolicyUpdateCallback callback) {
        if (!mCallbacks.add(callback)) {
            Log.w(TAG, "Callback already registered");
            return;
        }
        if (mFeatureFlags.managedWifiForMum()
                && Flags.policyStreamlining()
                && Flags.policyStreamliningWifiNetworkSelection()) {
            callback.onWifiSelectionPolicyUpdate(mWifiSelectionPolicy);
        }
        if (Flags.policyStreamliningWifiLocalOnlyHotspot()) {
            callback.onLocalOnlyHotspotPolicyUpdate(mLocalOnlyHotspotPolicy);
        }
    }

    /** Unregisters a specific callback. */
    public void unregisterDevicePolicyUpdateCallback(DevicePolicyUpdateCallback callback) {
        if (!mCallbacks.remove(callback)) {
            Log.w(TAG, "Callback not registered");
        }
    }

    private void handleWifiSelectionPolicyChange(@Nullable Integer newValue) {
        Log.i(TAG, "handleWifiSelectionPolicyChange: newValue=" + newValue);
        int newPolicyValue =
                newValue != null ? newValue : Wifi.WIFI_NETWORK_SELECTION_NO_RESTRICTION;
        if (mWifiSelectionPolicy == newPolicyValue) {
            return;
        }
        mWifiSelectionPolicy = newPolicyValue;

        for (DevicePolicyUpdateCallback cb : mCallbacks) {
            cb.onWifiSelectionPolicyUpdate(mWifiSelectionPolicy);
        }
    }

    @RequiresFlag(Flags.FLAG_POLICY_STREAMLINING_WIFI_LOCAL_ONLY_HOTSPOT)
    private void handleLocalOnlyHotspotPolicyChange(@Nullable Integer newValue) {
        Log.i(TAG, "handleLocalOnlyHotspotPolicyChange: newValue=" + newValue);
        Integer newPolicy =
                newValue != null
                        ? newValue
                        : Wifi.WIFI_LOCAL_ONLY_HOTSPOT_ENABLED;

        if (newPolicy.equals(mLocalOnlyHotspotPolicy)) {
            Log.i(TAG, "Local only hotspot policy unchanged");
            return;
        }

        mLocalOnlyHotspotPolicy = newPolicy;
        for (DevicePolicyUpdateCallback cb : mCallbacks) {
            cb.onLocalOnlyHotspotPolicyUpdate(mLocalOnlyHotspotPolicy);
        }
    }

    /**
     * @return true if local only hotspot is allowed by device policy, false otherwise.
     */
    public boolean isLocalOnlyHotspotAllowed() {
        if (!Flags.policyStreamliningWifiLocalOnlyHotspot()) {
            return true;
        }
        return mLocalOnlyHotspotPolicy == null
                || mLocalOnlyHotspotPolicy != Wifi.WIFI_LOCAL_ONLY_HOTSPOT_DISABLED;
    }

    /**
     * Dump the state of WifiDevicePolicyChangeManager.
     */
    public void dump(FileDescriptor fd, PrintWriter pw, String[] args) {
        pw.println("Dump of WifiDevicePolicyChangeManager");
        pw.println("WifiDevicePolicyChangeManager - Log Begin ----");
        pw.println("mWifiSelectionPolicy=" + mWifiSelectionPolicy);
        pw.println("mLocalOnlyHotspotPolicy=" + mLocalOnlyHotspotPolicy);
        pw.println("mIsWifiServiceStarted=" + mIsWifiServiceStarted);
        pw.println("Callbacks registered: " + mCallbacks.size());
        pw.println("WifiDevicePolicyChangeManager - Log End ----");
    }
}
