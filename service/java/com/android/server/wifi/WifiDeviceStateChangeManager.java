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

package com.android.server.wifi;

import android.annotation.SuppressLint;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.net.wifi.util.Environment;
import android.os.PowerManager;
import android.security.Flags;
import android.security.advancedprotection.AdvancedProtectionFeature;
import android.security.advancedprotection.AdvancedProtectionManager;
import android.text.TextUtils;
import android.util.ArraySet;

import com.android.internal.annotations.VisibleForTesting;
import com.android.modules.utils.HandlerExecutor;
import com.android.wifi.flags.FeatureFlags;

import java.io.FileDescriptor;
import java.io.PrintWriter;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArraySet;

/** A centralized manager to handle all the device state changes */
public class WifiDeviceStateChangeManager {
    // check screen state change every 1 hour if no updates had been received
    public static final long SCREEN_STATE_CHANGE_ACTIVE_QUERY_INTERVAL_MS = 60 * 60 * 1000;
    private static final String TAG = "WifiDeviceStateChangeManager";
    private final WifiThreadRunner mWifiThreadRunner;
    private final Context mContext;

    private final PowerManager mPowerManager;
    private final WifiInjector mWifiInjector;
    private final Clock mClock;
    private AdvancedProtectionManager mAdvancedProtectionManager;
    private FeatureFlags mFeatureFlags;

    private final Set<StateChangeCallback> mChangeCallbackList = new CopyOnWriteArraySet<>();
    private boolean mIsWifiServiceStarted = false;
    private boolean mLastScreenOn;
    private String mLastActiveScreenStateQuery = "";
    private boolean mIsStaConnected = false;
    private int mStaFrequency = 0;
    private boolean mLastDeviceIdle;
    /**
     * Callback to receive the device state change event. Caller should implement the method to
     * listen to the interested event
     */
    public interface StateChangeCallback {
        /**
         * Called when the screen state changes
         *
         * @param screenOn true for ON, false otherwise
         */
        default void onScreenStateChanged(boolean screenOn) {}

        /**
         * Called when the Advanced protection mode state changes
         *
         * @param apmOn true for ON, false otherwise
         */
        default void onAdvancedProtectionModeStateChanged(boolean apmOn) {}

        /**
         * Called when the STA connection state changes
         *
         * @param connected true for connected, false otherwise
         * @param frequency the frequency of the connected network in MHz, or 0 if disconnected
         */
        default void onStaConnectionStateChanged(boolean connected, int frequency) {}

        /**
         * Called when the device idle mode state changes
         *
         * @param isIdle true for idle, false otherwise
         */
        default void onDeviceIdleModeChanged(boolean isIdle) {}
    }

    /** Create the instance of WifiDeviceStateChangeManager. */
    public WifiDeviceStateChangeManager(Context context, WifiThreadRunner threadRunner,
            WifiInjector wifiInjector) {
        mWifiThreadRunner = threadRunner;
        mContext = context;
        mWifiInjector = wifiInjector;
        mPowerManager = mContext.getSystemService(PowerManager.class);
        mClock = wifiInjector.getClock();
    }

    @VisibleForTesting
    public Runnable mQueryScreenStateIfNeededRunnable = new Runnable() {
        @Override
        public void run() {
            boolean screenOn = mPowerManager.isInteractive();
            mLastActiveScreenStateQuery = LocalDateTime.now(ZoneId.systemDefault())
                    + " - " + "screenOn=" + screenOn;
            if (screenOn != mLastScreenOn) {
                // If screen state changed then trigger the registered callbacks
                handleScreenStateChanged(screenOn);
                return;
            }
            // Otherwise, just schedule the next query
            maybeScheduleDelayedScreenStateQuery(screenOn);
        }
    };

    /** Handle the boot completed event. Start to register the receiver and callback. */
    @SuppressLint("NewApi")
    public void handleBootCompleted() {
        mFeatureFlags = mWifiInjector.getDeviceConfigFacade().getFeatureFlags();
        IntentFilter filter = new IntentFilter();
        filter.addAction(Intent.ACTION_SCREEN_ON);
        filter.addAction(Intent.ACTION_SCREEN_OFF);
        filter.addAction(PowerManager.ACTION_DEVICE_IDLE_MODE_CHANGED);

        BroadcastReceiver screenChangedReceiver =
                new BroadcastReceiver() {
                    @Override
                    public void onReceive(Context context, Intent intent) {
                        String action = intent.getAction();
                        if (TextUtils.equals(action, Intent.ACTION_SCREEN_ON)
                                || TextUtils.equals(action, Intent.ACTION_SCREEN_OFF)) {
                            mWifiThreadRunner.post(() ->
                                    handleScreenStateChanged(TextUtils.equals(action,
                                            Intent.ACTION_SCREEN_ON)), TAG + "SCREEN_CHANGE");
                        } else if (TextUtils.equals(action,
                                PowerManager.ACTION_DEVICE_IDLE_MODE_CHANGED)) {
                            mWifiThreadRunner.post(() ->
                                    handleDeviceIdleModeChanged(mPowerManager.isDeviceIdleMode()),
                                    TAG + "IDLE_CHANGE");
                        }
                    }
                };
        if (mFeatureFlags.monitorIntentForAllUsers() && Environment.isSdkAtLeastC()) {
            mContext.registerReceiverForAllUsers(screenChangedReceiver, filter,
                    null, null);
        } else {
            mContext.registerReceiver(screenChangedReceiver, filter);
        }
        handleScreenStateChanged(mPowerManager.isInteractive());
        handleDeviceIdleModeChanged(mPowerManager.isDeviceIdleMode());
        if (Environment.isSdkAtLeastB() && isAapmApiFlagEnabled()) {
            mAdvancedProtectionManager =
                    mContext.getSystemService(AdvancedProtectionManager.class);
            if (mAdvancedProtectionManager != null) {
                mAdvancedProtectionManager.registerAdvancedProtectionCallback(
                        new HandlerExecutor(mWifiThreadRunner.getHandler()),
                        state -> {
                            handleAdvancedProtectionModeStateChanged(state);
                        });
                handleAdvancedProtectionModeStateChanged(
                        mAdvancedProtectionManager.isAdvancedProtectionEnabled());
            } else {
                handleAdvancedProtectionModeStateChanged(false);
            }
        } else {
            handleAdvancedProtectionModeStateChanged(false);
        }
        handleStaConnectionStateChanged(mIsStaConnected, mStaFrequency);
        mIsWifiServiceStarted = true;
    }

    @VisibleForTesting
    public boolean isAapmApiFlagEnabled() {
        return Flags.aapmApi();
    }

    @VisibleForTesting
    public boolean isAapmApiV2FlagEnabled() {
        return Flags.aapmApiV2();
    }

    /**
     * Checks if advanced protection is enabled on the device.
     *
     * @return {@code true} if advanced protection is enabled, {@code false} otherwise.
     */
    @SuppressLint("NewApi")
    public boolean isAapmEnabled() {
        if (Environment.isSdkAtLeastB() && mAdvancedProtectionManager != null) {
            return mAdvancedProtectionManager.isAdvancedProtectionEnabled();
        }
        return false;
    }

    /**
     * Checks if the disable insecure wifi autojoin feature is enabled.
     *
     * @return {@code true} if the feature is enabled, {@code false} otherwise.
     */
    @SuppressLint("NewApi")
    public boolean isDisableInsecureWifiAutojoinEnabled() {
        if (!Environment.isSdkAtLeastC() || mAdvancedProtectionManager == null) {
            return false;
        }
        if (!Flags.aapmFeatureDisableInsecureWifiAutojoin()) {
            return false;
        }
        if (!isAapmApiV2FlagEnabled()) {
            return false;
        }
        List<AdvancedProtectionFeature> features =
                mAdvancedProtectionManager.getAdvancedProtectionFeatures(
                        new int[] {
                            AdvancedProtectionManager
                                    .FEATURE_ID_DISALLOW_INSECURE_WIFI_AUTOJOIN
                        });
        if (features != null && !features.isEmpty()) {
            return features.get(0).isEnabled();
        }
        return false;
    }

    /**
     * Register a state change callback. When the state is changed, caller with receive the callback
     * event
     */
    @SuppressLint("NewApi")
    public void registerStateChangeCallback(StateChangeCallback callback) {
        mChangeCallbackList.add(callback);
        if (!mIsWifiServiceStarted) return;
        callback.onScreenStateChanged(mPowerManager.isInteractive());
        if (Environment.isSdkAtLeastB() && mAdvancedProtectionManager != null) {
            callback.onAdvancedProtectionModeStateChanged(
                    mAdvancedProtectionManager.isAdvancedProtectionEnabled());
        } else {
            callback.onAdvancedProtectionModeStateChanged(false);
        }
        callback.onStaConnectionStateChanged(mIsStaConnected, mStaFrequency);
        callback.onDeviceIdleModeChanged(mPowerManager.isDeviceIdleMode());
    }

    /**
     * Unregister a state change callback when caller is not interested the state change anymore.
     */
    public void unregisterStateChangeCallback(StateChangeCallback callback) {
        mChangeCallbackList.remove(callback);
    }

    /**
     * Dump the local logs.
     */
    public void dump(FileDescriptor fd, PrintWriter pw, String[] args) {
        pw.println("Dump of WifiDeviceStateChangeManager");
        pw.println("WifiDeviceStateChangeManager - Log Begin ----");
        pw.println("mLastActiveScreenStateQuery: " + mLastActiveScreenStateQuery);
        pw.println("mLastScreenOn: " + mLastScreenOn);
        pw.println("mIsStaConnected: " + mIsStaConnected);
        pw.println("mStaFrequency: " + mStaFrequency);
        pw.println("mLastDeviceIdle: " + mLastDeviceIdle);
        pw.println("WifiDeviceStateChangeManager - Log End ----");
    }

    private void maybeScheduleDelayedScreenStateQuery(boolean screenOn) {
        mWifiThreadRunner.removeCallbacks(mQueryScreenStateIfNeededRunnable);
        if (screenOn) {
            mWifiThreadRunner.postDelayed(mQueryScreenStateIfNeededRunnable,
                    SCREEN_STATE_CHANGE_ACTIVE_QUERY_INTERVAL_MS,
                    TAG + "#queryScreenStateIfNeeded", mQueryScreenStateIfNeededRunnable);
        }
    }

    private void handleScreenStateChanged(boolean screenOn) {
        mLastScreenOn = screenOn;
        for (StateChangeCallback callback : mChangeCallbackList) {
            callback.onScreenStateChanged(screenOn);
        }
        maybeScheduleDelayedScreenStateQuery(screenOn);
    }

    private void handleDeviceIdleModeChanged(boolean isIdle) {
        mLastDeviceIdle = isIdle;
        for (StateChangeCallback callback : mChangeCallbackList) {
            callback.onDeviceIdleModeChanged(isIdle);
        }
    }

    private void handleAdvancedProtectionModeStateChanged(boolean apmOn) {
        for (StateChangeCallback callback : mChangeCallbackList) {
            callback.onAdvancedProtectionModeStateChanged(apmOn);
        }
    }

    /** Handle STA connection state change */
    public void handleStaConnectionStateChanged(boolean connected, int frequency) {
        if (connected) {
            mIsStaConnected = true;
            mStaFrequency = frequency;
        } else {
            mIsStaConnected = false;
            mStaFrequency = 0;
            // If the STA is disconnected, we need to query if other CMMs are connected.
            if (mWifiInjector != null && mWifiInjector.getActiveModeWarden() != null) {
                for (ClientModeManager cmm : mWifiInjector.getActiveModeWarden()
                        .getClientModeManagers()) {
                    if (cmm.isConnected()) {
                        mIsStaConnected = true;
                        if (cmm.getConnectionInfo() != null) {
                            mStaFrequency = cmm.getConnectionInfo().getFrequency();
                        }
                        break;
                    }
                }
            }
        }
        for (StateChangeCallback callback : mChangeCallbackList) {
            callback.onStaConnectionStateChanged(mIsStaConnected, mStaFrequency);
        }
    }
}
