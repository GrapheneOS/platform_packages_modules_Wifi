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

import static android.net.wifi.aware.AwareDataPathRequest.DATA_PATH_CONNECTION_FAILURE_REASON_INTERNAL_FAILURE;
import static android.net.wifi.aware.AwareDataPathRequest.DATA_PATH_CONNECTION_FAILURE_REASON_NO_RESOURCE;
import static android.net.wifi.aware.AwareDataPathRequest.DATA_PATH_CONNECTION_FAILURE_REASON_PEER_NOT_FOUND;
import static android.net.wifi.aware.WifiAwareManager.WIFI_AWARE_RESUME_INTERNAL_ERROR;
import static android.net.wifi.aware.WifiAwareManager.WIFI_AWARE_SUSPEND_INTERNAL_ERROR;

import static com.android.server.wifi.aware.WifiAwareStateManager.INSTANT_MODE_24GHZ;
import static com.android.server.wifi.aware.WifiAwareStateManager.INSTANT_MODE_5GHZ;
import static com.android.server.wifi.aware.WifiAwareStateManager.INSTANT_MODE_DISABLED;
import static com.android.server.wifi.aware.WifiAwareStateManager.NAN_PAIRING_REQUEST_TYPE_SETUP;
import static com.android.server.wifi.aware.WifiAwareStateManager.NAN_PAIRING_REQUEST_TYPE_VERIFICATION;
import static com.android.server.wifi.aware.WifiAwareStateManager.NDP_ID_NOT_SPECIFIED;

import android.annotation.NonNull;
import android.net.wifi.OuiKeyedData;
import android.net.wifi.WifiInfo;
import android.net.wifi.WifiScanner;
import android.net.wifi.aware.AwarePairingConfig;
import android.net.wifi.aware.IWifiAwareDiscoverySessionCallback;
import android.net.wifi.aware.PeerHandle;
import android.net.wifi.aware.PublishConfig;
import android.net.wifi.aware.SubscribeConfig;
import android.net.wifi.aware.WifiAwareDataPathSecurityConfig;
import android.net.wifi.aware.WifiAwareManager;
import android.net.wifi.aware.WifiAwareNetworkInfo;
import android.net.wifi.rtt.RangingResult;
import android.net.wifi.util.HexEncoding;
import android.os.Message;
import android.os.RemoteException;
import android.os.SystemClock;
import android.util.ArraySet;
import android.util.Log;
import android.util.SparseArray;
import android.util.SparseIntArray;

import com.android.server.wifi.hal.WifiNanIface.NanStatusCode;
import com.android.server.wifi.proto.WifiStatsLog;

import java.io.FileDescriptor;
import java.io.PrintWriter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Consumer;

/**
 * Manages the state of a single Aware discovery session (publish or subscribe).
 * Primary state consists of a callback through which session callbacks are
 * executed as well as state related to currently active discovery sessions:
 * publish/subscribe ID, and MAC address caching (hiding) from clients.
 */
public class WifiAwareDiscoverySessionState {
    private static final String TAG = "WifiAwareDiscSessState";
    private boolean mDbg = false;

    private static int sNextPeerIdToBeAllocated = 100; // used to create a unique peer ID
    public static final int INVALID_INSTANCE_ID = 0;

    private final WifiAwareMetrics mWifiAwareMetrics;
    private final WifiAwareNativeApi mWifiAwareNativeApi;
    private int mSessionId;
    private int mClientId;
    private byte mPubSubId;
    private IWifiAwareDiscoverySessionCallback mCallback;
    private boolean mIsPublishSession;
    private boolean mIsRangingEnabled;
    private final long mCreationTime;
    private long mUpdateTime;
    private boolean mInstantModeEnabled;
    private int mInstantModeBand;
    private AwarePairingConfig mPairingConfig;
    private boolean mIsFrameworkOffloadedPairingEnabled;
    private byte[] mSelfServiceSpecificInfo;
    private boolean mIsSuspendable;
    private boolean mIsSuspended;
    private WifiAwareAutoPairingManager mAutoPairingManager;
    private final HashSet<String> mPairedPeers = new HashSet<>();
    private final SparseArray<ArraySet<Integer>> mNdpIdByPeerId = new SparseArray<>();
    private final SparseIntArray mInfoPerPeerId = new SparseIntArray();
    private final SparseArray<byte[]> mInitNdiPerNdpId = new SparseArray<>();

    static class PeerInfo {
        PeerInfo(int instanceId, byte[] mac, PeerHandle peerHandle) {
            mInstanceId = instanceId;
            mMac = mac;
            mPeerHandle = peerHandle;
        }

        int mInstanceId;
        byte[] mMac;
        PeerHandle mPeerHandle;

        @Override
        public String toString() {
            StringBuilder sb = new StringBuilder("instanceId [");
            sb.append(mInstanceId).append(", mac=").append(HexEncoding.encode(mMac)).append("]");
            return sb.toString();
        }
    }

    private final SparseArray<PeerInfo> mPeerInfoByRequestorInstanceId = new SparseArray<>();

    public WifiAwareDiscoverySessionState(
            WifiAwareNativeApi wifiAwareNativeApi,
            int sessionId,
            byte pubSubId,
            IWifiAwareDiscoverySessionCallback callback,
            boolean isPublishSession,
            boolean isRangingEnabled,
            long creationTime,
            boolean instantModeEnabled,
            int instantModeBand,
            boolean isSuspendable,
            AwarePairingConfig pairingConfig,
            WifiAwareMetrics wifiAwareMetrics,
            int clientId,
            WifiAwareAutoPairingManager autoPairingManager) {
        mWifiAwareNativeApi = wifiAwareNativeApi;
        mSessionId = sessionId;
        mPubSubId = pubSubId;
        mCallback = callback;
        mIsPublishSession = isPublishSession;
        mIsRangingEnabled = isRangingEnabled;
        mCreationTime = creationTime;
        mUpdateTime = creationTime;
        mInstantModeEnabled = instantModeEnabled;
        mInstantModeBand = instantModeBand;
        mIsSuspendable = isSuspendable;
        mPairingConfig = pairingConfig;
        mWifiAwareMetrics = wifiAwareMetrics;
        mClientId = clientId;
        mAutoPairingManager = autoPairingManager;
        if (pairingConfig != null && mAutoPairingManager != null) {
            mAutoPairingManager.setPairingConfig(pairingConfig);
        }
    }

    /**
     * Enable verbose logging.
     */
    public void enableVerboseLogging(boolean verbose) {
        mDbg = verbose;
    }

    public int getSessionId() {
        return mSessionId;
    }

    public int getPubSubId() {
        return mPubSubId;
    }

    public boolean isPublishSession() {
        return mIsPublishSession;
    }

    public boolean isRangingEnabled() {
        return mIsRangingEnabled;
    }

    public void setRangingEnabled(boolean enabled) {
        mIsRangingEnabled = enabled;
    }

    public void setInstantModeEnabled(boolean enabled) {
        mInstantModeEnabled = enabled;
    }

    public void setInstantModeBand(int band) {
        mInstantModeBand = band;
    }

    public boolean isSuspendable() {
        return mIsSuspendable;
    }

    public boolean isSessionSuspended() {
        return mIsSuspended;
    }

    /**
     * Get the pairing configuration.
     */
    public AwarePairingConfig getPairingConfig() {
        return mPairingConfig;
    }

    public boolean isFrameworkOffloadedPairingEnabled() {
        return mIsFrameworkOffloadedPairingEnabled;
    }

    public void setFrameworkOffloadedPairingEnabled(boolean enabled) {
        mIsFrameworkOffloadedPairingEnabled = enabled;
        if (!enabled && mAutoPairingManager != null) {
            mAutoPairingManager.terminate();
        }
    }

    public byte[] getSelfServiceSpecificInfo() {
        return mSelfServiceSpecificInfo;
    }

    public void setSelfServiceSpecificInfo(byte[] serviceSpecificInfo) {
        mSelfServiceSpecificInfo = serviceSpecificInfo;
        if (mIsFrameworkOffloadedPairingEnabled && mAutoPairingManager != null) {
            mAutoPairingManager.setServiceSpecificInfo(serviceSpecificInfo);
        }
    }

    public void setPairingConfig(AwarePairingConfig config) {
        mPairingConfig = config;
        if (mIsFrameworkOffloadedPairingEnabled && mAutoPairingManager != null) {
            mAutoPairingManager.setPairingConfig(config);
        }
    }

    public void startAutoPairingAsPublisher(
            int peerId, WifiAwareAutoPairingManager.AutoPairingCallback callback, byte[] peerSsi) {
        if (mIsFrameworkOffloadedPairingEnabled && mAutoPairingManager != null) {
            mAutoPairingManager.startAutoPairingAsPublisher(peerId, callback, peerSsi);
        }
    }

    public void startAutoPairingAsSubscriber(
            int peerId, Message msg, WifiAwareAutoPairingManager.AutoPairingCallback callback) {
        if (mIsFrameworkOffloadedPairingEnabled && mAutoPairingManager != null) {
            mAutoPairingManager.startAutoPairingAsSubscriber(
                    mClientId, mSessionId, peerId, msg, callback);
        }
    }

    /**
     * Check if the peer is paired.
     */
    public boolean isPeerPaired(byte[] mac) {
        return mPairedPeers.contains(HexEncoding.encodeToString(mac));
    }

    /**
     * Get all NDP Ids associated with this peer
     */
    public ArraySet<Integer> getNdps(int peerId) {
        return mNdpIdByPeerId.get(peerId);
    }

    /**
     * Get the peer id of the ndp id
     */
    public int getPeerId(int ndpId) {
        for (int i = 0; i < mNdpIdByPeerId.size(); i++) {
            ArraySet<Integer> values = mNdpIdByPeerId.valueAt(i);
            if (values.contains(ndpId)) {
                return mNdpIdByPeerId.keyAt(i);
            }
        }
        return 0;
    }

    /**
     * Get the matched method from the publisher
     */
    public int getMatchedBootstrappingMethod(int method) {
        if (mPairingConfig == null) {
            return 0;
        }
        int matchingMethod = getMatchingBootstrappingMethod(method);
        if ((mPairingConfig.getBootstrappingMethods() & matchingMethod) != 0) {
            return matchingMethod;
        }
        if ((mPairingConfig.getBootstrappingMethods() & method) != 0) {
            // keep the legacy behavior
            return method;
        }
        return 0;
    }

    private static int getMatchingBootstrappingMethod(int method) {
        return switch (method) {
            case AwarePairingConfig.PAIRING_BOOTSTRAPPING_QR_SCAN ->
                    AwarePairingConfig.PAIRING_BOOTSTRAPPING_QR_DISPLAY;
            case AwarePairingConfig.PAIRING_BOOTSTRAPPING_NFC_READER ->
                    AwarePairingConfig.PAIRING_BOOTSTRAPPING_NFC_TAG;
            case AwarePairingConfig.PAIRING_BOOTSTRAPPING_NFC_TAG ->
                    AwarePairingConfig.PAIRING_BOOTSTRAPPING_NFC_READER;
            case AwarePairingConfig.PAIRING_BOOTSTRAPPING_QR_DISPLAY ->
                    AwarePairingConfig.PAIRING_BOOTSTRAPPING_QR_SCAN;
            case AwarePairingConfig.PAIRING_BOOTSTRAPPING_PIN_CODE_KEYPAD ->
                    AwarePairingConfig.PAIRING_BOOTSTRAPPING_PIN_CODE_DISPLAY;
            case AwarePairingConfig.PAIRING_BOOTSTRAPPING_PASSPHRASE_KEYPAD ->
                    AwarePairingConfig.PAIRING_BOOTSTRAPPING_PASSPHRASE_DISPLAY;
            case AwarePairingConfig.PAIRING_BOOTSTRAPPING_PIN_CODE_DISPLAY ->
                    AwarePairingConfig.PAIRING_BOOTSTRAPPING_PIN_CODE_KEYPAD;
            case AwarePairingConfig.PAIRING_BOOTSTRAPPING_PASSPHRASE_DISPLAY ->
                    AwarePairingConfig.PAIRING_BOOTSTRAPPING_PASSPHRASE_KEYPAD;
            default -> method;
        };
    }

    /**
     * Check the instant communication mode of the client.
     * @param timeout Specify a interval when instant mode config timeout
     * @return current instant mode one of the {@code INSTANT_MODE_*}
     */
    public int getInstantMode(long timeout) {
        if (SystemClock.elapsedRealtime() - mUpdateTime > timeout || !mInstantModeEnabled) {
            return INSTANT_MODE_DISABLED;
        }
        if (mInstantModeBand == WifiScanner.WIFI_BAND_5_GHZ) {
            return INSTANT_MODE_5GHZ;
        }
        return INSTANT_MODE_24GHZ;
    }

    public long getCreationTime() {
        return mCreationTime;
    }

    public IWifiAwareDiscoverySessionCallback getCallback() {
        return mCallback;
    }

    /**
     * Return the peer information of the specified peer ID - or a null if no such peer ID is
     * registered.
     */
    public PeerInfo getPeerInfo(int peerId) {
        return mPeerInfoByRequestorInstanceId.get(peerId);
    }

    /**
     * Destroy the current discovery session - stops publishing or subscribing
     * if currently active.
     */
    public void terminate() {
        try {
            mCallback.onSessionTerminated(NanStatusCode.SUCCESS);
        } catch (RemoteException e) {
            Log.w(TAG,
                    "onSessionTerminatedLocal onSessionTerminated(): RemoteException (FYI): " + e);
        }
        mCallback = null;
        mNdpIdByPeerId.clear();
        mInitNdiPerNdpId.clear();
        if (mAutoPairingManager != null) {
            mAutoPairingManager.terminate();
        }

        if (mIsPublishSession) {
            mWifiAwareNativeApi.stopPublish((short) 0, mPubSubId);
        } else {
            mWifiAwareNativeApi.stopSubscribe((short) 0, mPubSubId);
        }
    }

    /**
     * Indicates whether the publish/subscribe ID (a HAL ID) corresponds to this
     * session.
     *
     * @param pubSubId The publish/subscribe HAL ID to be tested.
     * @return true if corresponds to this session, false otherwise.
     */
    public boolean isPubSubIdSession(int pubSubId) {
        return mPubSubId == pubSubId;
    }

    /**
     * Modify a publish discovery session.
     *  @param transactionId Transaction ID for the transaction - used in the
     *            async callback to match with the original request.
     * @param config Configuration of the publish session.
     * @param nik
     */
    public boolean updatePublish(short transactionId, PublishConfig config, byte[] nik) {
        if (!mIsPublishSession) {
            Log.e(TAG, "A SUBSCRIBE session is being used to publish");
            try {
                mCallback.onSessionConfigFail(NanStatusCode.INTERNAL_FAILURE);
            } catch (RemoteException e) {
                Log.e(TAG, "updatePublish: RemoteException=" + e);
            }
            return false;
        }

        mUpdateTime = SystemClock.elapsedRealtime();
        boolean success = mWifiAwareNativeApi.publish(transactionId, mPubSubId, config, nik);
        if (!success) {
            try {
                mCallback.onSessionConfigFail(NanStatusCode.INTERNAL_FAILURE);
            } catch (RemoteException e) {
                Log.w(TAG, "updatePublish onSessionConfigFail(): RemoteException (FYI): " + e);
            }
        } else {
            setPairingConfig(config.getPairingConfig());
        }

        return success;
    }

    /**
     * Modify a subscribe discovery session.
     *  @param transactionId Transaction ID for the transaction - used in the
     *            async callback to match with the original request.
     * @param config Configuration of the subscribe session.
     * @param nik
     */
    public boolean updateSubscribe(short transactionId, SubscribeConfig config, byte[] nik) {
        if (mIsPublishSession) {
            Log.e(TAG, "A PUBLISH session is being used to subscribe");
            try {
                mCallback.onSessionConfigFail(NanStatusCode.INTERNAL_FAILURE);
            } catch (RemoteException e) {
                Log.e(TAG, "updateSubscribe: RemoteException=" + e);
            }
            return false;
        }

        mUpdateTime = SystemClock.elapsedRealtime();
        boolean success = mWifiAwareNativeApi.subscribe(transactionId, mPubSubId, config, nik);
        if (!success) {
            try {
                mCallback.onSessionConfigFail(NanStatusCode.INTERNAL_FAILURE);
            } catch (RemoteException e) {
                Log.w(TAG, "updateSubscribe onSessionConfigFail(): RemoteException (FYI): " + e);
            }
        } else {
            setPairingConfig(config.getPairingConfig());
        }

        return success;
    }

    /**
     * Send a message to a peer which is part of a discovery session.
     *
     * @param transactionId Transaction ID for the transaction - used in the
     *            async callback to match with the original request.
     * @param peerId ID of the peer. Obtained through previous communication (a
     *            match indication).
     * @param message Message byte array to send to the peer.
     * @param messageId A message ID provided by caller to be used in any
     *            callbacks related to the message (success/failure).
     */
    public boolean sendMessage(short transactionId, int peerId, byte[] message, int messageId) {
        PeerInfo peerInfo = mPeerInfoByRequestorInstanceId.get(peerId);
        if (peerInfo == null) {
            Log.e(TAG, "sendMessage: attempting to send a message to an address which didn't "
                    + "match/contact us");
            try {
                mCallback.onMessageSendFail(messageId, NanStatusCode.INTERNAL_FAILURE);
            } catch (RemoteException e) {
                Log.e(TAG, "sendMessage: RemoteException=" + e);
            }
            return false;
        }

        boolean success = mWifiAwareNativeApi.sendMessage(transactionId, mPubSubId,
                peerInfo.mInstanceId, peerInfo.mMac, message, messageId);
        if (!success) {
            try {
                mCallback.onMessageSendFail(messageId, NanStatusCode.INTERNAL_FAILURE);
            } catch (RemoteException e) {
                Log.e(TAG, "sendMessage: RemoteException=" + e);
            }
            return false;
        }

        return success;
    }

    /**
     * Request to suspend the current session.
     *
     * @param transactionId Transaction ID for the transaction - used in the async callback to match
     *     with the original request.
     */
    public boolean suspend(short transactionId) {
        if (!mWifiAwareNativeApi.suspendRequest(transactionId, mPubSubId)) {
            onSuspendFail(WIFI_AWARE_SUSPEND_INTERNAL_ERROR);
            return false;
        }
        return true;
    }

    /**
     * Notifies that session suspension has succeeded and updates the session state.
     */
    public void onSuspendSuccess() {
        mIsSuspended = true;
        try {
            mCallback.onSessionSuspendSucceeded();
        } catch (RemoteException e) {
            Log.e(TAG, "onSuspendSuccess: RemoteException=" + e);
        }
    }

    /**
     * Notify the session callback that suspension failed.
     * @param reason an {@link WifiAwareManager.SessionSuspensionFailedReasonCode} indicating why
     *               the session failed to be suspended.
     */
    public void onSuspendFail(@WifiAwareManager.SessionSuspensionFailedReasonCode int reason) {
        try {
            mCallback.onSessionSuspendFail(reason);
        } catch (RemoteException e) {
            Log.e(TAG, "onSuspendFail: RemoteException=" + e);
        }
    }

    /**
     * Request to resume the current (suspended) session.
     *
     * @param transactionId Transaction ID for the transaction - used in the async callback to match
     *     with the original request.
     */
    public boolean resume(short transactionId) {
        if (!mWifiAwareNativeApi.resumeRequest(transactionId, mPubSubId)) {
            onResumeFail(WIFI_AWARE_RESUME_INTERNAL_ERROR);
            return false;
        }
        return true;
    }

    /**
     * Notifies that has been resumed successfully and updates the session state.
     */
    public void onResumeSuccess() {
        mIsSuspended = false;
        try {
            mCallback.onSessionResumeSucceeded();
        } catch (RemoteException e) {
            Log.e(TAG, "onResumeSuccess: RemoteException=" + e);
        }
    }

    /**
     * Notify the session callback that the resumption of the session failed.
     * @param reason an {@link WifiAwareManager.SessionResumptionFailedReasonCode} indicating why
     *               the session failed to be resumed.
     */
    public void onResumeFail(@WifiAwareManager.SessionResumptionFailedReasonCode int reason) {
        try {
            mCallback.onSessionResumeFail(reason);
        } catch (RemoteException e) {
            Log.e(TAG, "onResumeFail: RemoteException=" + e);
        }
    }

    /**
     * Initiate a NAN pairing request for this publish/subscribe session
     * @param transactionId Transaction ID for the transaction - used in the
     *            async callback to match with the original request.
     * @param peerId ID of the peer. Obtained through previous communication (a
     *            match indication).
     * @param password credential for the pairing setup
     * @param requestType Setup or verification
     * @param nik NAN identity key
     * @param pmk credential for the pairing verification
     * @param akm Key exchange method is used for pairing
     * @param cipherSuite Cipher suite is used for pairing
     * @param peerNik NIK for peer device, used for verification
     * @return True if the request send succeed.
     */
    public boolean initiatePairing(short transactionId,
            int peerId, String password, int requestType, byte[] nik, byte[] pmk, int akm,
            int cipherSuite, byte[] peerNik) {
        PeerInfo peerInfo = mPeerInfoByRequestorInstanceId.get(peerId);
        if (peerInfo == null) {
            Log.e(TAG, "initiatePairing: attempting to send pairing request to an address which"
                    + "didn't match/contact us");
            if (requestType == NAN_PAIRING_REQUEST_TYPE_VERIFICATION) {
                return false;
            }
            if (mIsFrameworkOffloadedPairingEnabled && mAutoPairingManager != null) {
                mAutoPairingManager.onPairingConfirmReceived(peerId, false);
            } else {
                try {
                    mCallback.onPairingSetupConfirmed(peerId, false, null);
                } catch (RemoteException e) {
                    Log.e(TAG, "initiatePairing: RemoteException=" + e);
                }
            }
            return false;
        }

        boolean success = mWifiAwareNativeApi.initiatePairing(transactionId,
                peerInfo.mInstanceId, peerInfo.mMac, nik,
                mPairingConfig != null && mPairingConfig.isPairingCacheEnabled(),
                requestType, pmk, password, akm, cipherSuite, mPubSubId, peerNik);
        if (!success) {
            if (requestType == NAN_PAIRING_REQUEST_TYPE_VERIFICATION) {
                return false;
            }
            if (mIsFrameworkOffloadedPairingEnabled && mAutoPairingManager != null) {
                mAutoPairingManager.onPairingConfirmReceived(peerId, false);
            } else {
                try {
                    mCallback.onPairingSetupConfirmed(peerId, false, null);
                } catch (RemoteException e) {
                    Log.e(TAG, "initiatePairing: RemoteException=" + e);
                }
            }
            return false;
        }

        return true;
    }

    /**
     * Response to a NAN pairing request for this from this session
     * @param transactionId Transaction ID for the transaction - used in the
     *            async callback to match with the original request.
     * @param peerId ID of the peer. Obtained through previous communication (a
     *            match indication).
     * @param pairingId The id of the current pairing session
     * @param accept True if accpect, false otherwise
     * @param password credential for the pairing setup
     * @param requestType Setup or verification
     * @param nik NAN identity key
     * @param pmk credential for the pairing verification
     * @param akm Key exchange method is used for pairing
     * @param cipherSuite Cipher suite is used for pairing
     * @param peerNik NIK for peer device, used for verification
     * @return True if the request send succeed.
     */
    public boolean respondToPairingRequest(short transactionId, int peerId, int pairingId,
            boolean accept, byte[] nik, int requestType, byte[] pmk, String password, int akm,
            int cipherSuite, byte[] peerNik) {
        PeerInfo peerInfo = mPeerInfoByRequestorInstanceId.get(peerId);
        if (peerInfo == null) {
            Log.e(TAG, "respondToPairingRequest: attempting to response to message to an "
                    + "address which didn't match/contact us");
            if (requestType == NAN_PAIRING_REQUEST_TYPE_VERIFICATION) {
                return false;
            }
            if (mIsFrameworkOffloadedPairingEnabled && mAutoPairingManager != null) {
                mAutoPairingManager.onPairingConfirmReceived(peerId, false);
            } else {
                try {
                    mCallback.onPairingSetupConfirmed(peerId, false, null);
                } catch (RemoteException e) {
                    Log.e(TAG, "respondToPairingRequest: RemoteException=" + e);
                }
            }
            return false;
        }

        boolean success = mWifiAwareNativeApi.respondToPairingRequest(transactionId, pairingId,
                accept, nik, mPairingConfig != null && mPairingConfig.isPairingCacheEnabled(),
                requestType, pmk, password, akm, cipherSuite, mPubSubId, peerInfo.mMac, peerNik);
        if (!success) {
            if (requestType == NAN_PAIRING_REQUEST_TYPE_VERIFICATION) {
                return false;
            }
            if (mIsFrameworkOffloadedPairingEnabled && mAutoPairingManager != null) {
                mAutoPairingManager.onPairingConfirmReceived(peerId, false);
            } else {
                try {
                    mCallback.onPairingSetupConfirmed(peerId, false, null);
                } catch (RemoteException e) {
                    Log.e(TAG, "respondToPairingRequest: RemoteException=" + e);
                }
            }
            return false;
        }

        return true;
    }

    /**
     * Initiate an Aware bootstrapping request
     *
     * @param transactionId Transaction ID for the transaction - used in the
     *                      async callback to match with the original request.
     * @param peerId        ID of the peer. Obtained through previous communication (a
     *                      match indication).
     * @param method        proposed bootstrapping method
     * @param isComeBack    If the request is for a previous comeback response
     * @param ssi           Service specific information
     * @return True if the request send succeed.
     */
    public boolean initiateBootstrapping(short transactionId,
            int peerId, int method, byte[] cookie, boolean isComeBack, byte[] ssi) {
        PeerInfo peerInfo = mPeerInfoByRequestorInstanceId.get(peerId);
        if (peerInfo == null) {
            Log.e(TAG, "initiateBootstrapping: attempting to send pairing request to an address"
                    + " which didn't match/contact us");
            if (mIsFrameworkOffloadedPairingEnabled && mAutoPairingManager != null) {
                mAutoPairingManager.onBootStrappingConfirmReceived(
                        mClientId, mSessionId, peerId, false, method);
            } else {
                try {
                    mCallback.onBootstrappingVerificationConfirmed(peerId, false, method, null);
                } catch (RemoteException e) {
                    Log.e(TAG, "initiateBootstrapping: RemoteException=" + e);
                }
            }
            return false;
        }

        boolean success = mWifiAwareNativeApi.initiateBootstrapping(transactionId,
                peerInfo.mInstanceId, peerInfo.mMac, method, cookie, mPubSubId, isComeBack, ssi);
        if (!success) {
            if (mIsFrameworkOffloadedPairingEnabled && mAutoPairingManager != null) {
                mAutoPairingManager.onBootStrappingConfirmReceived(
                        mClientId, mSessionId, peerId, false, method);
            } else {
                try {
                    mCallback.onBootstrappingVerificationConfirmed(peerId, false, method, null);
                } catch (RemoteException e) {
                    Log.e(TAG, "initiateBootstrapping: RemoteException=" + e);
                }
            }
            return false;
        }

        return true;
    }

    /**
     * Respond to a bootstrapping request
     * @param transactionId Transaction ID for the transaction - used in the
     *            async callback to match with the original request.
     * @param peerId ID of the peer. Obtained through previous communication (a
     *            match indication).
     * @param bootstrappingId The id of current bootstrapping session
     * @param accept True if the method proposed by peer is accepted, false otherwise
     * @param method the accepted method
     * @return True if the send success
     */
    public boolean respondToBootstrapping(short transactionId,
            int peerId, int bootstrappingId, boolean accept, int method, byte[] peerDiscMacAddr) {
        PeerInfo peerInfo = mPeerInfoByRequestorInstanceId.get(peerId);
        if (peerInfo == null) {
            Log.e(TAG, "initiateBootstrapping: attempting to send pairing request to"
                    + " an address which didn't match/contact us");
            return false;
        }

        return mWifiAwareNativeApi.respondToBootstrappingRequest(transactionId,
                bootstrappingId, accept, mPubSubId, method, peerDiscMacAddr);
    }

    /**
     * Initiate a data path request
     * @see WifiAwareNativeApi#initiateDataPath(short, int, int, int, byte[], String, boolean,
     *      byte[], Capabilities, WifiAwareDataPathSecurityConfig, byte, boolean)
     * @return True if the request send succeed. False otherwise
     */
    public boolean initiateDataPath(short transactionId, int peerId, int channelRequestType,
            int channel, String interfaceName, byte[] appInfo, Capabilities capabilities,
            WifiAwareDataPathSecurityConfig securityConfig, boolean isLegacyApi,
            NDLSchedule[] schedules) {
        if (interfaceName == null && !isLegacyApi) {
            Log.e(TAG, "initiateDataPath: no interface");
            onDataPathRequestFailure(peerId, DATA_PATH_CONNECTION_FAILURE_REASON_NO_RESOURCE);
            return false;
        }
        PeerInfo peerInfo = mPeerInfoByRequestorInstanceId.get(peerId);
        if (peerInfo == null) {
            Log.e(TAG, "initiateDataPath: unknown peer id");
            if (!isLegacyApi) {
                onDataPathRequestFailure(peerId, DATA_PATH_CONNECTION_FAILURE_REASON_PEER_NOT_FOUND);
            }
            return false;
        }
        byte[] peer = peerInfo.mMac;
        boolean success = mWifiAwareNativeApi.initiateDataPath(transactionId, peerInfo.mInstanceId,
                channelRequestType, channel, peer, interfaceName, false,
                appInfo, capabilities, securityConfig, mPubSubId, isPeerPaired(peer), schedules);
        if (!success && !isLegacyApi) {
            onDataPathRequestFailure(peerId, DATA_PATH_CONNECTION_FAILURE_REASON_INTERNAL_FAILURE);
        }
        return success;
    }

    /**
     * Respond to a data path request
     * @see WifiAwareNativeApi#respondToDataPathRequest(short, boolean, int, String, byte[],
     *      boolean, Capabilities, WifiAwareDataPathSecurityConfig, byte, boolean)
     */
    public boolean respondToDataPathRequest(short transactionId, int peerId, boolean accept,
            int ndpId, String interfaceName, Capabilities capabilities,
            WifiAwareDataPathSecurityConfig securityConfig, boolean isLegacyApi, byte[] appInfo,
            byte[] peerMac, byte[] ndiInitMac, NDLSchedule[] schedules) {
        byte[] peer = peerMac;
        if (!isLegacyApi) {
            if (interfaceName == null) {
                onDataPathRequestFailure(peerId, DATA_PATH_CONNECTION_FAILURE_REASON_NO_RESOURCE);
                return false;
            }
            PeerInfo peerInfo = mPeerInfoByRequestorInstanceId.get(peerId);
            if (peerInfo == null) {
                Log.e(TAG, "respondToDataPathRequest: unknown peer id");
                onDataPathRequestFailure(peerId,
                        DATA_PATH_CONNECTION_FAILURE_REASON_PEER_NOT_FOUND);
                return false;
            }
            peer = peerInfo.mMac;
            if (appInfo == null) {
                appInfo = new byte[0];
            }
            ndiInitMac = mInitNdiPerNdpId.get(ndpId);
        }
        boolean success = mWifiAwareNativeApi.respondToDataPathRequest(transactionId, accept, ndpId,
                interfaceName, appInfo, false, capabilities, securityConfig, mPubSubId,
                isPeerPaired(peer), peer, ndiInitMac, schedules);
        if (!success && !isLegacyApi) {
            onDataPathRequestFailure(peerId, DATA_PATH_CONNECTION_FAILURE_REASON_INTERNAL_FAILURE);
        }
        return success;
    }

    /**
     * Terminate a data path
     * @see WifiAwareNativeApi#endDataPath(short, int, byte[], byte[], String)
     */
    public boolean endDataPath(short transactionId, int peerId, int ndpId, String ndiName) {
        ArraySet<Integer> ndps = mNdpIdByPeerId.get(peerId);
        boolean success = false;
        PeerInfo peerInfo = getPeerInfo(peerId);
        if (peerInfo == null) {
            Log.wtf(TAG, "endDataPath: with unknown peer=" + peerId);
            return false;
        }
        byte[] peerMac = peerInfo.mMac;
        byte[] ndiInitMac = null;
        if (ndpId != NDP_ID_NOT_SPECIFIED) {
            if (mIsPublishSession) {
                ndiInitMac = mInitNdiPerNdpId.get(ndpId);
            }
            // If NDP is specified, means only end a single data path, this is for the timeout case
            success = mWifiAwareNativeApi.endDataPath(transactionId, ndpId, peerMac, ndiInitMac,
                    ndiName);
            mInitNdiPerNdpId.remove(ndpId);
            if (ndps != null) {
                ndps.remove(ndpId);
                if (!ndps.isEmpty()) {
                    // If there is still active datapath, will not send callback
                    return success;
                }
            }
        } else if (ndps != null) {
            // If ndpId is not specified, means disconnect the peer, all associated NDPs will be
            // ended.
            for (int ndp : ndps) {
                ndiInitMac = mInitNdiPerNdpId.get(ndp);
                success |= mWifiAwareNativeApi.endDataPath(transactionId, ndp, peerMac,
                        ndiInitMac, ndiName);
                mInitNdiPerNdpId.remove(ndp);
            }
        }
        mNdpIdByPeerId.remove(peerId);
        try {
            mCallback.onDataPathDisconnected(peerId);
        } catch (RemoteException e) {
            Log.w(TAG, "endDataPath: RemoteException (FYI): " + e);
        }
        return success;
    }

    /**
     * Callback from HAL when a discovery occurs - i.e. when a match to an
     * active subscription request or to a solicited publish request occurs.
     * Propagates to client if registered.
     * @param requestorInstanceId The ID used to identify the peer in this
     *            matched session.
     * @param peerMac The MAC address of the peer. Never propagated to client
     *            due to privacy concerns.
     * @param serviceSpecificInfo Information from the discovery advertisement
*            (usually not used in the match decisions).
     * @param matchFilter The filter from the discovery advertisement (which was
*            used in the match decision).
     * @param rangingIndication Bit mask indicating the type of ranging event triggered.
     * @param rangeMm The range to the peer in mm (valid if rangingIndication specifies ingress
     */
    public int onMatch(int requestorInstanceId, byte[] peerMac, byte[] serviceSpecificInfo,
            byte[] matchFilter, int rangingIndication, int rangeMm, int peerCipherSuite,
            byte[] scid, String pairingAlias,
            AwarePairingConfig pairingConfig, @NonNull List<OuiKeyedData> vendorDataList,
            WifiInfo wifiInfo) {
        int peerId = getPeerIdOrAddIfNew(requestorInstanceId, peerMac, rangingIndication, wifiInfo);
        if (mIsFrameworkOffloadedPairingEnabled && mAutoPairingManager != null) {
            mAutoPairingManager.onMatch(peerId, pairingConfig, serviceSpecificInfo);
        }
        byte[] ssiToCallback = serviceSpecificInfo;
        if (mIsFrameworkOffloadedPairingEnabled && serviceSpecificInfo != null) {
            try {
                Map<String, String> txtMap = WifiAwareManager.createTxtRecordMap(
                    serviceSpecificInfo);
                if (txtMap.containsKey(WifiAwareAutoPairingManager.KEY_ORIGINAL_SSI_EMPTY)) {
                    ssiToCallback = new byte[0];
                } else if (txtMap.containsKey(WifiAwareAutoPairingManager.KEY_ORIGINAL_SSI)) {
                    String originalSsiHex = txtMap.get(
                            WifiAwareAutoPairingManager.KEY_ORIGINAL_SSI);
                    if (originalSsiHex == null || originalSsiHex.isEmpty()) {
                        ssiToCallback = new byte[0];
                    } else {
                        ssiToCallback = HexEncoding.decode(originalSsiHex);
                    }
                }
            } catch (Exception e) {
                // Ignore, keep serviceSpecificInfo
            }
        }

        OuiKeyedData[] vendorDataArray = null;
        if (!vendorDataList.isEmpty()) {
            vendorDataArray = new OuiKeyedData[vendorDataList.size()];
            vendorDataList.toArray(vendorDataArray);
        }
        int infoHashCode = Objects.hash(peerId, Arrays.hashCode(ssiToCallback),
                Arrays.hashCode(matchFilter), Arrays.hashCode(vendorDataArray));

        try {
            if (rangingIndication == 0) {
                int oldHashCode = mInfoPerPeerId.get(peerId);
                if (oldHashCode != infoHashCode) {
                    mInfoPerPeerId.put(peerId, infoHashCode);
                    // only send callback when there is an info change
                    mCallback.onMatch(peerId, ssiToCallback, matchFilter, peerCipherSuite,
                            scid,
                            pairingAlias, pairingConfig, vendorDataArray);
                }
            } else {
                mCallback.onMatchWithDistance(peerId, ssiToCallback, matchFilter, rangeMm,
                        peerCipherSuite, scid, pairingAlias, pairingConfig, vendorDataArray);
            }
        } catch (RemoteException e) {
            Log.w(TAG, "onMatch: RemoteException (FYI): " + e);
        }
        return peerId;
    }

    /**
     * Callback from HAL when a discovered peer is lost - i.e. when a discovered peer with a matched
     * session is no longer visible.
     *
     * @param requestorInstanceId The ID used to identify the peer in this matched session.
     */
    public void onMatchExpired(int requestorInstanceId) {
        int peerId = 0;
        PeerInfo peerInfo = null;
        for (int i = 0; i < mPeerInfoByRequestorInstanceId.size(); ++i) {
            peerInfo = mPeerInfoByRequestorInstanceId.valueAt(i);
            if (peerInfo.mInstanceId == requestorInstanceId) {
                peerId = mPeerInfoByRequestorInstanceId.keyAt(i);
                mPeerInfoByRequestorInstanceId.delete(peerId);
                break;
            }
        }
        if (peerId == 0) {
            return;
        }
        mPairedPeers.remove(HexEncoding.encodeToString(peerInfo.mMac));
        mInfoPerPeerId.delete(peerId);
        if (mIsFrameworkOffloadedPairingEnabled && mAutoPairingManager != null) {
            mAutoPairingManager.onMatchExpired(peerId);
        }

        try {
            mCallback.onMatchExpired(peerId);
        } catch (RemoteException e) {
            Log.w(TAG, "onMatch: RemoteException (FYI): " + e);
        }
    }

    /**
     * Callback from HAL when a message is received from a peer in a discovery
     * session. Propagated to client if registered.
     *
     * @param requestorInstanceId An ID used to identify the peer.
     * @param peerMac The MAC address of the peer sending the message. This
     *            information is never propagated to the client due to privacy
     *            concerns.
     * @param message The received message.
     */
    public void onMessageReceived(int requestorInstanceId, byte[] peerMac, byte[] message,
            WifiInfo wifiInfo) {
        int peerId = getPeerIdOrAddIfNew(requestorInstanceId, peerMac, 0, wifiInfo);

        try {
            mCallback.onMessageReceived(peerId, message);
        } catch (RemoteException e) {
            Log.w(TAG, "onMessageReceived: RemoteException (FYI): " + e);
        }
    }

    /**
     * Event that receive the pairing request from the peer
     */
    public void onPairingRequestReceived(byte[] peerMac, int pairingId) {
        PeerHandle peerHandle = getPeerHandleFromPeerMac(peerMac);
        if (peerHandle == null) {
            Log.e(TAG, "Could not find Peer Handle for the pairing request");
            return;
        }
        if (mIsFrameworkOffloadedPairingEnabled && mAutoPairingManager != null) {
            mAutoPairingManager.onPairingRequestReceived(
                    mClientId, mSessionId, peerHandle.peerId, pairingId);
        } else {
            try {
                mCallback.onPairingSetupRequestReceived(peerHandle.peerId, pairingId);
            } catch (RemoteException e) {
                Log.w(TAG, "onPairingRequestReceived: RemoteException (FYI): " + e);
            }
        }
    }

    /**
     * Event that receive the pairing request finished
     */
    public void onPairingConfirmReceived(int peerId, boolean accept, String alias,
            int requestType) {
        if (mIsFrameworkOffloadedPairingEnabled && mAutoPairingManager != null) {
            mAutoPairingManager.onPairingConfirmReceived(peerId, accept);
        } else {
            try {
                if (requestType == NAN_PAIRING_REQUEST_TYPE_SETUP) {
                    mCallback.onPairingSetupConfirmed(peerId, accept, alias);
                } else {
                    mCallback.onPairingVerificationConfirmed(peerId, accept, alias);
                }
            } catch (RemoteException e) {
                Log.w(TAG, "onPairingConfirmReceived: RemoteException (FYI): " + e);
            }
        }
        PeerInfo peerInfo = getPeerInfo(peerId);
        if (accept) {
            mPairedPeers.add(HexEncoding.encodeToString(peerInfo.mMac));
        }

    }

    /**
     * Callback from HAL when ranging results are available
     */
    public void onRangingResultsReceived(List<RangingResult> rangingResults) {
        List<RangingResult> validResults = new ArrayList<>();
        try {
            for (RangingResult rangingResult : rangingResults) {
                PeerHandle peerHandle =
                        getPeerHandleFromPeerMac(rangingResult.getMacAddress().toByteArray());
                if (peerHandle == null) {
                    Log.e(TAG, "Could not find Peer Handle for the ranging result");
                    continue;
                }
                RangingResult result = new RangingResult.Builder(
                        rangingResult).setPeerHandle(peerHandle).build();
                validResults.add(result);
            }
            mCallback.onRangingResultsReceived(validResults);
        } catch (RemoteException e) {
            Log.w(TAG, "onRangingResultsReceived: RemoteException (FYI): " + e);
        }
    }

    /**
     * Event that receive the bootstrapping request finished
     */
    public void onBootStrappingConfirmReceived(int peerId, boolean accept, int method) {
        if (mIsFrameworkOffloadedPairingEnabled && mAutoPairingManager != null) {
            mAutoPairingManager.onBootStrappingConfirmReceived(
                    mClientId, mSessionId, peerId, accept, method);
        } else {
            try {
                mCallback.onBootstrappingVerificationConfirmed(peerId, accept, method, null);
            } catch (RemoteException e) {
                Log.w(TAG, "onBootStrappingConfirmReceived: RemoteException (FYI): " + e);
            }
        }
    }

    /**
     * Event that response to bootstrapping request success
     */
    public void onBootstrappingResponseConfirmed(int peerId, int method,
            byte[] serviceSpecificInfo) {
        if (mIsFrameworkOffloadedPairingEnabled && mAutoPairingManager != null) {
            // Explicitly no-op. No need to handle this event as onBootStrappingConfirmReceived
            // will be called instead.
        } else {
            try {
                mCallback.onBootstrappingVerificationConfirmed(peerId, true,
                        getMatchedBootstrappingMethod(method), serviceSpecificInfo);
            } catch (RemoteException e) {
                Log.w(TAG, "onBootstrappingResponseConfirmed: RemoteException (FYI): " + e);
            }
        }
    }

    /**
     * Event that response to bootstrapping request failure
     */
    public void onDataPathRequestFailure(int peerId, int reason) {
        if (peerId == 0) {
            return;
        }
        try {
            mCallback.onDataPathRequestFailure(peerId, reason);
        } catch (RemoteException e) {
            Log.w(TAG, "onDatapathRequestFailure: RemoteException (FYI): " + e);
        }
    }

    /**
     * Event that receive the data path request success
     */
    public boolean onDataPathRequestSuccess(int peerId, int ndpId) {
        ArraySet<Integer> ndps = mNdpIdByPeerId.get(peerId);
        if (ndps == null) {
            ndps = new ArraySet<>();
            mNdpIdByPeerId.put(peerId, ndps);
        }
        ndps.add(ndpId);
        return true;
    }

    /**
     * Event that receive the data path request from the peer
     */
    public int onDataPathRequestReceived(byte[] mac, int ndpId, byte[] message, int clientId,
            int sessionId, WifiInfo wifiInfo, boolean found, byte[] ndiInitMac) {
        PeerHandle peerHandle = getPeerHandleFromPeerMac(mac);
        int peerId;
        if (peerHandle == null) {
            peerId = getPeerIdOrAddIfNew(INVALID_INSTANCE_ID, mac, 0,
                    wifiInfo);
        } else {
            peerId = peerHandle.peerId;
        }
        if (!found) {
            mInitNdiPerNdpId.put(ndpId, ndiInitMac);
            try {
                mCallback.onDataPathRequestReceived(peerId);
            } catch (RemoteException e) {
                Log.w(TAG, "onDataPathRequestReceived: RemoteException (FYI): " + e);
            }
        }
        return peerId;
    }

    /**
     * Event that receive the data path confirm success from the peer
     */
    public void onDataPathConfirmSuccess(int ndpId, WifiAwareNetworkInfo info) {
        int peerId = getPeerId(ndpId);
        if (peerId == 0) {
            Log.e(TAG, "onDataPathConfirm: unknown peer id");
            return;
        }

        try {
            mCallback.onDatapathConnected(peerId, info);
        } catch (RemoteException e) {
                Log.w(TAG, "onDatapathConnected: RemoteException (FYI): " + e);
        }
    }

    /**
     * Event that receive the data path confirm failure from the peer
     */
    public boolean onDataPathConfirmFailed(int ndpId, int reason) {
        int peerId = getPeerId(ndpId);
        if (peerId == 0) {
            Log.e(TAG, "onDataPathConfirm: unknown peer id");
            return false;
        }
        mInitNdiPerNdpId.remove(ndpId);
        onDataPathRequestFailure(peerId, reason);
        return true;
    }

    /**
     * Event that when data path is terminated
     */
    public void onDataPathTerminated(int ndpId) {
        int peerId = getPeerId(ndpId);
        if (peerId == 0) {
            Log.e(TAG, "onDataPathTerminated: unknown peer id");
            return;
        }
        ArraySet<Integer> ndps = mNdpIdByPeerId.get(peerId);
        ndps.remove(ndpId);
        if (!ndps.isEmpty()) {
            if (mDbg) {
                Log.v(TAG, "Still have active NDP with this peer");
            }
            return;
        }
        mNdpIdByPeerId.remove(peerId);
        mInitNdiPerNdpId.remove(ndpId);
        try {
            mCallback.onDataPathDisconnected(peerId);
        } catch (RemoteException e) {
            Log.w(TAG, "onDataPathTerminated: RemoteException (FYI): " + e);
        }
    }

    /**
     * Get the ID of the peer assign by the framework
     */
    public int getPeerIdOrAddIfNew(int requestorInstanceId, byte[] peerMac, int rangingIndication,
            WifiInfo wifiInfo) {
        // Update publish / subscribe peer found result
        mWifiAwareMetrics.updatePeerFoundResult(mClientId, mSessionId,
                WifiStatsLog.WIFI_AWARE_PEER_FOUND_REPORTED__RESULT__PEER_FOUND,
                rangingIndication, wifiInfo);

        for (int i = 0; i < mPeerInfoByRequestorInstanceId.size(); ++i) {
            PeerInfo peerInfo = mPeerInfoByRequestorInstanceId.valueAt(i);
            if (Arrays.equals(peerMac, peerInfo.mMac)) {
                if (peerInfo.mInstanceId == INVALID_INSTANCE_ID) {
                    // Update the instance ID if it was invalid.
                    peerInfo.mInstanceId = requestorInstanceId;
                }
                if (peerInfo.mInstanceId == requestorInstanceId) {
                    return peerInfo.mPeerHandle.peerId;
                }
            }
        }

        int newPeerId = sNextPeerIdToBeAllocated++;
        PeerInfo newPeerInfo = new PeerInfo(requestorInstanceId, peerMac,
                new PeerHandle(newPeerId));
        mPeerInfoByRequestorInstanceId.put(newPeerId, newPeerInfo);
        Log.d(TAG, "New peer info: peerId=" + newPeerId + ", peerInfo=" + newPeerInfo);

        return newPeerId;
    }

    /**
     * Get the peerHandle assigned by the framework from the peer mac.
     */
    public PeerHandle getPeerHandleFromPeerMac(byte[] peerMac) {
        for (int i = 0; i < mPeerInfoByRequestorInstanceId.size(); ++i) {
            PeerInfo peerInfo = mPeerInfoByRequestorInstanceId.valueAt(i);
            if (Arrays.equals(peerMac, peerInfo.mMac)) {
                return peerInfo.mPeerHandle;
            }
        }
        return null;
    }

    /**
     * Dump the internal state of the class.
     */
    public void dump(FileDescriptor fd, PrintWriter pw, String[] args) {
        pw.println("AwareSessionState:");
        pw.println("  mSessionId: " + mSessionId);
        pw.println("  mIsPublishSession: " + mIsPublishSession);
        pw.println("  mPubSubId: " + mPubSubId);
        pw.println("  mPeerInfoByRequestorInstanceId: [" + mPeerInfoByRequestorInstanceId + "]");
        if (mIsFrameworkOffloadedPairingEnabled && mAutoPairingManager != null) {
            mAutoPairingManager.dump(fd, pw, args);
        }
    }
}
