/*
 * Copyright (C) 2016 The Android Open Source Project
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

import android.annotation.NonNull;
import android.net.wifi.WifiContext;
import android.os.Handler;
import android.os.WorkSource;
import android.util.Log;

import com.android.internal.annotations.VisibleForTesting;
import com.android.server.wifi.HalDeviceManager;
import com.android.server.wifi.MainlineSupplicantAidlManager;
import com.android.server.wifi.SelfRecovery;
import com.android.server.wifi.WifiInjector;
import com.android.server.wifi.WifiMetrics;
import com.android.server.wifi.WifiNative;
import com.android.server.wifi.hal.WifiNanIface;
import com.android.server.wifi.proto.WifiStatsLog;
import com.android.wifi.flags.FeatureFlags;

import java.io.FileDescriptor;
import java.io.PrintWriter;

/**
 * Manages the interface to the Wi-Fi Aware HAL.
 */
public class WifiAwareNativeManager {
    private static final String TAG = "WifiAwareNativeManager";
    private boolean mVerboseLoggingEnabled = false;

    private final WifiAwareStateManager mWifiAwareStateManager;
    private final HalDeviceManager mHalDeviceManager;
    private final WifiNative mWifiNative;
    private final MainlineSupplicantAidlManager mMainlineSupplicant;
    private final SelfRecovery mSelfRecovery;
    private Handler mHandler;
    private final WifiAwareNativeCallback mWifiAwareNativeCallback;
    private final FeatureFlags mFeatureFlags;
    private WifiNanIface mVendorHalNanIface = null;
    private WifiNative.Iface mWifiNativeNanIface;
    private AwareIfaceAidlSupplicantImpl mSupplicantNanIface;
    private final WifiContext mContext;
    private InterfaceDestroyedListener mInterfaceDestroyedListener;
    private final SupplicantDeathHandler mSupplicantDeathHandler = new SupplicantDeathHandler();
    private final WifiMetrics mWifiMetrics;
    private int mReferenceCount = 0;
    // All accesses to mPendingParentIface must occur on the Aware handler thread (mHandler)
    // to ensure visibility and prevent race conditions without requiring volatile or locks.
    private String mPendingParentIface = null;
    private final WifiNative.SupplicantIfaceListener mSupplicantIfaceListener =
            new WifiNative.SupplicantIfaceListener() {
                @Override
                public void onIfaceStateChanged(String ifaceName, boolean isAdded) {
                    // Supplicant callbacks may arrive on a different thread
                    // (e.g. Wi-Fi main thread). Post to mHandler immediately so
                    // mPendingParentIface is accessed exclusively on the Aware handler thread.
                    mHandler.post(() -> {
                        if (isAdded && mPendingParentIface != null
                                && mPendingParentIface.equals(ifaceName)) {
                            Log.i(TAG, "Parent interface " + ifaceName
                                    + " is now ready in supplicant. "
                                    + "Retrying Aware initialization.");
                            clearPendingParentIfaceAndListener();
                            mWifiAwareStateManager.tryToGetAwareCapability();
                        }
                    });
                }
            };

    WifiAwareNativeManager(WifiAwareStateManager awareStateManager,
            HalDeviceManager halDeviceManager,
            WifiAwareNativeCallback wifiAwareNativeCallback,
            WifiNative wifiNative,
            FeatureFlags featureFlags,
            WifiInjector wifiInjector) {
        mWifiAwareStateManager = awareStateManager;
        mHalDeviceManager = halDeviceManager;
        mWifiNative = wifiNative;
        mFeatureFlags = featureFlags;
        mWifiAwareNativeCallback = wifiAwareNativeCallback;
        mMainlineSupplicant = wifiInjector.getMainlineSupplicantAidlManager();
        mContext = wifiInjector.getContext();
        mSelfRecovery = wifiInjector.getSelfRecovery();
        mWifiMetrics = wifiInjector.getWifiMetrics();
    }

    /**
     * Enable/Disable verbose logging.
     */
    public void enableVerboseLogging(boolean verboseEnabled, boolean halVerboseEnabled) {
        mVerboseLoggingEnabled = verboseEnabled;
        if (mVendorHalNanIface != null) {
            mVendorHalNanIface.enableVerboseLogging(halVerboseEnabled);
        }
        if (mSupplicantNanIface != null) {
            mSupplicantNanIface.enableVerboseLogging(halVerboseEnabled);
        }
    }

    /**
     * Get the NAN interface.
     */
    public AwareIfaceAidlSupplicantImpl getSupplicantNanIface() {
        return mSupplicantNanIface;
    }

    /**
     * Initialize the class - intended for late initialization.
     *
     * @param handler Handler on which to execute interface available callbacks.
     */
    public void start(Handler handler) {
        mHandler = handler;
        mHalDeviceManager.initialize();
        mHalDeviceManager.registerStatusListener(
                new HalDeviceManager.ManagerStatusListener() {
                    @Override
                    public void onStatusChanged() {
                        if (mVerboseLoggingEnabled) Log.v(TAG, "onStatusChanged");
                        // only care about isStarted (Wi-Fi started) not isReady - since if not
                        // ready then Wi-Fi will also be down.
                        if (mHalDeviceManager.isStarted()) {
                            // Skip NAN interface creation while recovery is in progress to avoid
                            // interfering with the recovery process and causing a recovery loop.
                            if (mSelfRecovery.isRecoveryInProgress()) {
                                Log.d(TAG, "onStatusChanged: HAL started but recovery in"
                                        + " progress, skip tryToGetAwareCapability");
                                return;
                            }
                            mWifiAwareStateManager.tryToGetAwareCapability();
                        } else {
                            awareIsDown(mWifiAwareStateManager.isD2dAllowedWhenStaDisabled());
                        }
                    }
                }, mHandler);
        if ((mHalDeviceManager.isStarted() || mWifiAwareStateManager.isD2dAllowedWhenStaDisabled())
                && !mSelfRecovery.isRecoveryInProgress()) {
            mWifiAwareStateManager.tryToGetAwareCapability();
        }
    }

    /**
     * Returns the WifiNanIface through which commands to the NAN HAL are dispatched.
     * Return may be null if not initialized/available.
     */
    @VisibleForTesting(visibility = VisibleForTesting.Visibility.PACKAGE)
    public WifiNanIface getWifiNanIface() {
        return mVendorHalNanIface;
    }

    /**
     * Attempt to obtain the HAL NAN interface.
     */
    public void tryToGetAware(@NonNull WorkSource requestorWs) {
        if (mVerboseLoggingEnabled) {
            Log.d(TAG, "tryToGetAware: mWifiNanIface=" + mVendorHalNanIface
                    + ", mReferenceCount=" + mReferenceCount + ", requestorWs=" + requestorWs);
        }

        if (mVendorHalNanIface != null) {
            mReferenceCount++;
            return;
        }
        if (mHalDeviceManager == null) {
            Log.e(TAG, "tryToGetAware: mHalDeviceManager is null!?");
            awareIsDown(mWifiAwareStateManager.isD2dAllowedWhenStaDisabled());
            return;
        }

        mInterfaceDestroyedListener = new InterfaceDestroyedListener();
        // Get the NAN interface from the vendor HAL.
        mWifiNativeNanIface = mWifiNative.createNanIface(mInterfaceDestroyedListener,
                mHandler, requestorWs);
        if (mWifiNativeNanIface != null) {
            mVendorHalNanIface = (WifiNanIface) mWifiNativeNanIface.iface;
        }
        if (mVendorHalNanIface == null) {
            Log.e(TAG, "Was not able to obtain a WifiNanIface (even though enabled!?)");
            awareIsDown(true);
            return;
        }
        if (mVerboseLoggingEnabled) Log.v(TAG, "Obtained a WifiNanIface");
        boolean configWifiAwareUseSupplicant = mContext.getResourceCache().getBoolean(
                com.android.wifi.resources.R.bool.config_wifiAwareUseSupplicant);
        Log.d(TAG, "config_wifiAwareUseSupplicant: " + configWifiAwareUseSupplicant);
        boolean useSupplicant = mMainlineSupplicant.isServiceAvailableMockable(mContext)
                && (MainlineSupplicantAidlManager.hasPcFeature(mContext)
                || configWifiAwareUseSupplicant);
        if (useSupplicant && mWifiNativeNanIface != null
                && mWifiNativeNanIface.name!= null
                && !mWifiNativeNanIface.name.contains("-")) {
            mWifiNativeNanIface.name = getSupplicantNanIfaceName(mWifiNativeNanIface.name);
        }
        if (useSupplicant) {
            String parentIfaceName = null;
            int hyphenIndex = mWifiNativeNanIface.name.lastIndexOf('-');
            if (hyphenIndex != -1) {
                parentIfaceName = mWifiNativeNanIface.name.substring(hyphenIndex + 1);
            }
            if (parentIfaceName != null
                    && !mWifiNative.isStaIfaceSetupInSupplicant(parentIfaceName)) {
                Log.i(TAG, "Parent interface " + parentIfaceName + " not ready in supplicant. "
                        + "Deferring Aware initialization.");
                mPendingParentIface = parentIfaceName;
                mWifiNative.registerSupplicantIfaceListener(mSupplicantIfaceListener);

                // Deactivate the listener to prevent triggering awareIsDown()
                if (mInterfaceDestroyedListener != null) {
                    mInterfaceDestroyedListener.active = false;
                    mInterfaceDestroyedListener = null;
                }
                mHalDeviceManager.removeIface(mVendorHalNanIface);
                if (mWifiNativeNanIface != null) {
                    final int nanIfaceId = mWifiNativeNanIface.id;
                    // Clean the reference first to avoid re-entry loops during teardown
                    mWifiNativeNanIface = null;
                    mWifiNative.teardownNanIface(nanIfaceId);
                }
                mVendorHalNanIface = null;
                return;
            }
            clearPendingParentIfaceAndListener();
            mMainlineSupplicant.registerDeathHandler(mSupplicantDeathHandler);
            if (!mMainlineSupplicant.isInitializationComplete()) {
                if (!mMainlineSupplicant.startDaemon()) {
                    Log.e(TAG, "Unable to start the supplicant daemon");
                    mHalDeviceManager.removeIface(mVendorHalNanIface);
                    awareIsDown(true);
                    return;
                }
            }
            // Use the NAN interface name from the vendor HAL interface.
            mSupplicantNanIface = mMainlineSupplicant.getWifiNanIface(mWifiNativeNanIface.name);
            if (mSupplicantNanIface == null) {
                Log.e(TAG, "Unable to get WifiNanIface from the supplicant daemon");
                mHalDeviceManager.removeIface(mVendorHalNanIface);
                awareIsDown(true);
                return;
            }
            if (!mSupplicantNanIface.registerFrameworkCallback(mWifiAwareNativeCallback)) {
                Log.e(TAG, "Unable to register callback with WifiNanIface");
                mSupplicantNanIface = null;
                mHalDeviceManager.removeIface(mVendorHalNanIface);
                awareIsDown(true);
                return;
            }
            mSupplicantNanIface.enableVerboseLogging(mVerboseLoggingEnabled);
        } else if (!mVendorHalNanIface.registerFrameworkCallback(mWifiAwareNativeCallback)) {
            Log.e(TAG, "Unable to register callback with WifiNanIface");
            mHalDeviceManager.removeIface(mVendorHalNanIface);
            awareIsDown(mWifiAwareStateManager.isD2dAllowedWhenStaDisabled());
            return;
        }
        mReferenceCount = 1;
        if (mWifiMetrics != null) {
            mWifiMetrics.updateWifiRole(WifiMetrics.WIFI_ROLE_AWARE_ENABLED, true);
            mWifiMetrics.cacheWifiPowerStats(
                    WifiStatsLog.WIFI_POWER_STATS_REPORTED__REPORTING_EVENT__EVENT_AWARE_ON);
        }
        mVendorHalNanIface.enableVerboseLogging(mVerboseLoggingEnabled);
    }

    private void clearPendingParentIfaceAndListener() {
        mPendingParentIface = null;
        mWifiNative.unregisterSupplicantIfaceListener(mSupplicantIfaceListener);
    }

    /**
     * Release the HAL NAN interface.
     */
    public void releaseAware() {
        if (mVerboseLoggingEnabled) {
            Log.d(TAG, "releaseAware: mWifiNanIface=" + mVendorHalNanIface + ", mReferenceCount="
                    + mReferenceCount);
        }

        if (mVendorHalNanIface == null) {
            return;
        }
        if (mHalDeviceManager == null) {
            Log.e(TAG, "releaseAware: mHalDeviceManager is null!?");
            return;
        }

        mReferenceCount--;
        if (mReferenceCount != 0) {
            return;
        }
        // Clear mPendingParentIface and unregister mSupplicantIfaceListener, as the Aware has been
        // released.
        clearPendingParentIfaceAndListener();
        // Remove the NAN interface from the supplicant first before vendor HAL clean the interface
        // name.
        if (mSupplicantNanIface != null) {
            mMainlineSupplicant.removeWifiNanIface(mWifiNativeNanIface.name);
            mSupplicantNanIface = null;
        }
        mInterfaceDestroyedListener.active = false;
        mInterfaceDestroyedListener = null;
        mHalDeviceManager.removeIface(mVendorHalNanIface);
        if (mWifiNativeNanIface != null) {
            final int nanIfaceId = mWifiNativeNanIface.id;
                // HAL may be stop when Nan is toredown,
                // clean mNanIface first to avoid infinite loop in clean up
            mWifiNativeNanIface = null;
            mWifiNative.teardownNanIface(nanIfaceId);
        }
        mVendorHalNanIface = null;
        if (mWifiMetrics != null) {
            mWifiMetrics.reportWifiPowerStats(
                    WifiStatsLog.WIFI_POWER_STATS_REPORTED__REPORTING_EVENT__EVENT_AWARE_OFF);
            mWifiMetrics.updateWifiRole(WifiMetrics.WIFI_ROLE_AWARE_ENABLED, false);
        }
        mWifiAwareNativeCallback.resetChannelInfo();
    }

    /**
     * Replace requestorWs in-place when iface is already enabled.
     */
    public boolean replaceRequestorWs(@NonNull WorkSource requestorWs) {
        if (mVerboseLoggingEnabled) {
            Log.d(TAG, "replaceRequestorWs: mWifiNanIface=" + mVendorHalNanIface
                    + ", mReferenceCount=" + mReferenceCount + ", requestorWs=" + requestorWs);
        }

        if (mVendorHalNanIface == null) {
            return false;
        }
        if (mHalDeviceManager == null) {
            Log.e(TAG, "tryToGetAware: mHalDeviceManager is null!?");
            awareIsDown(mWifiAwareStateManager.isD2dAllowedWhenStaDisabled());
            return false;
        }

        return mHalDeviceManager.replaceRequestorWsForNanIface(mVendorHalNanIface, requestorWs);
    }

    private void awareIsDown(boolean markAsAvailable) {
        if (mVerboseLoggingEnabled) {
            Log.d(TAG, "awareIsDown: mWifiNanIface=" + mVendorHalNanIface
                    + ", mReferenceCount =" + mReferenceCount);
        }
        // Clear mPendingParentIface and unregister mSupplicantIfaceListener, as the Aware was down.
        clearPendingParentIfaceAndListener();

        if (mReferenceCount == 0) {
            if (mVerboseLoggingEnabled) {
                Log.d(TAG, "awareIsDown: mReferenceCount is 0, aware is not enabled, "
                    + "no need to clean up");
            }
            return;
        }
        // Remove the NAN interface from the supplicant first before vendor HAL clean the interface
        // name.
        if (mSupplicantNanIface != null) {
            mMainlineSupplicant.removeWifiNanIface(mWifiNativeNanIface.name);
            mSupplicantNanIface = null;
        }
        if (mWifiNativeNanIface != null) {
            final int nanIfaceId = mWifiNativeNanIface.id;
            // HAL may be stop when Nan is toredown,
            // clean mNanIface first to avoid infinite loop in clean up
            mWifiNativeNanIface = null;
            mWifiNative.teardownNanIface(nanIfaceId);
        }
        mMainlineSupplicant.unregisterDeathHandler(mSupplicantDeathHandler);
        mVendorHalNanIface = null;
        mReferenceCount = 0;
        if (mWifiMetrics != null) {
            mWifiMetrics.reportWifiPowerStats(
                    WifiStatsLog.WIFI_POWER_STATS_REPORTED__REPORTING_EVENT__EVENT_AWARE_OFF);
            mWifiMetrics.updateWifiRole(WifiMetrics.WIFI_ROLE_AWARE_ENABLED, false);
        }
        mWifiAwareStateManager.disableUsage(markAsAvailable);
    }

    private class InterfaceDestroyedListener implements
            HalDeviceManager.InterfaceDestroyedListener {
        public boolean active = true;

        @Override
        public void onDestroyed(@NonNull String ifaceName) {
            if (mVerboseLoggingEnabled) {
                Log.d(TAG, "Interface was destroyed: mWifiNanIface=" + mVendorHalNanIface
                        + ", active=" + active);
            }
            if (active && mVendorHalNanIface != null) {
                awareIsDown(true);
            } // else: we released it locally so no need to disable usage
        }
    }

    private class SupplicantDeathHandler implements WifiNative.SupplicantDeathEventHandler {
        @Override
        public void onDeath() {
            if (mVerboseLoggingEnabled) {
                Log.d(TAG, "Supplicant death handler called");
            }
            if (mSupplicantNanIface != null) {
                mHalDeviceManager.removeIface(mVendorHalNanIface);
                awareIsDown(mWifiAwareStateManager.isD2dAllowedWhenStaDisabled());
            }
        }
    }

    private String getSupplicantNanIfaceName(String halIfaceName) {
        if (halIfaceName.contains("-")) {
            return halIfaceName;
        }
        // Extract index from halIfaceName (e.g. wlan0 -> 0)
        String indexStr = halIfaceName.replaceAll("\\D+", "");
        String nanIfaceName = "nan" + (indexStr.isEmpty() ? "0" : indexStr);
        return nanIfaceName + "-" + halIfaceName;
    }

    /**
     * Dump the internal state of the class.
     */
    public void dump(FileDescriptor fd, PrintWriter pw, String[] args) {
        pw.println("WifiAwareNativeManager:");
        pw.println("  mWifiNanIface: " + mVendorHalNanIface);
        pw.println("  mReferenceCount: " + mReferenceCount);
        mWifiAwareNativeCallback.dump(fd, pw, args);
    }
}
