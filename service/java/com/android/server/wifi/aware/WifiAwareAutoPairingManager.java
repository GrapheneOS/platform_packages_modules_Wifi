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

import android.net.wifi.util.HexEncoding;
import android.annotation.NonNull;
import android.annotation.Nullable;
import android.net.wifi.aware.AwarePairingConfig;
import android.net.wifi.aware.Characteristics;
import android.net.wifi.aware.WifiAwareManager;
import android.os.Build;
import android.os.Message;
import android.os.SystemClock;
import android.util.Log;
import android.util.SparseArray;

import com.android.server.wifi.WifiDialogManager;
import com.android.server.wifi.WifiInjector;

import java.io.FileDescriptor;
import java.io.PrintWriter;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Random;

/** Manager for Wi-Fi Aware auto-pairing operations. */
public final class WifiAwareAutoPairingManager {
    private static final String TAG = "WifiAwareAutoPairingManager";

    private byte[] mSelfSsi;
    private String mSelfPairingAlias;
    private AwarePairingConfig mSelfPairingConfig;
    private final SparseArray<AwarePairingConfig> mMatchedConfigPerPeer = new SparseArray<>();
    private final SparseArray<byte[]> mMatchedSsiPerPeer = new SparseArray<>();
    private final SparseArray<AutoPairingSession> mAutoPairingSessionsPerPeer = new SparseArray<>();
    private final ArrayDeque<AutoPairingSession> mEndedSessions = new ArrayDeque<>();

    public interface AutoPairingCallback {
        void sendMessage(Message message);
        void initiateBootStrappingSetupRequest(int clientId, int sessionId, int peerId, int method,
                long comeBackDelayMills, byte[] cookie, byte[] serviceSpecificInfo);
        void responseNanPairingSetupRequest(int clientId, int sessionId, int peerId,
                int requestId, String passphrase, String pairingDeviceAlias, boolean accept,
                int cipherSuite);
    }

    public static final String KEY_ORIGINAL_SSI = "originalSsi";
    public static final String KEY_ORIGINAL_SSI_EMPTY = "originalSsiEmpty";

    // Initial state
    public static final int STATE_UNKNOWN = 0;
    // For both publisher and subscriber. Waiting for the bootstrapping result.
    public static final int STATE_WAITING_FOR_BOOTSTRAPPING_RESULT = 1;
    // For publisher only. Waiting to receive a pairing request from the peer.
    public static final int STATE_WAITING_FOR_PAIRING_REQUEST = 2;
    // For both publisher and subscriber. Waiting to receive a pairing confirmation from the peer.
    public static final int STATE_WAITING_FOR_PAIRING_RESULT = 3;
   // For both publisher and subscriber. Auto-pairing is successful.
    public static final int STATE_PAIRING_SUCCESS = 4;

    /**
     * Represents an auto-pairing session.
     */
    public static final class AutoPairingSession {
        public final boolean isPublisher;
        // The message to be sent to the callback when the session ends.
        // Only applicable to subscribers.
        @Nullable
        public Message sessionEndMsg;
        // callback to trigger the next step of the auto-pairing session.
        public AutoPairingCallback callback;
        // The PIN or passphrase for the auto-pairing session, cached by the publisher.
        public String cachedPinPassphrase;
        // The state of the auto-pairing session.
        public int state = STATE_UNKNOWN;
        // The dialog handle for the auto-pairing session.
        public WifiDialogManager.DialogHandle dialogHandle;
        // The reason why the session ended.
        public String sessionEndReason;
        // The wall clock time when the session was created.
        public final long sessionStartTime;
        // The wall clock time when the session ended.
        public long sessionEndTime;
        // The elapsed realtime when the session was created.
        public final long elapsedRealtimeStartTime;
        // The bootstrapping method used in the session.
        public int bootstrappingMethod;

        public AutoPairingSession(boolean isPublisher, @Nullable Message msg,
                @NonNull AutoPairingCallback callback) {
            this.isPublisher = isPublisher;
            this.sessionEndMsg = msg;
            this.callback = callback;
            this.sessionStartTime = System.currentTimeMillis();
            this.elapsedRealtimeStartTime = SystemClock.elapsedRealtime();
        }

        private static final DateTimeFormatter sFormatter =
                DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSS")
                        .withZone(ZoneId.systemDefault());

        private static String formatTime(long millis) {
            if (millis == 0) return "N/A";
            return sFormatter.format(Instant.ofEpochMilli(millis));
        }

        public String toString() {
            return "AutoPairingSession{"
                    + "isPublisher=" + isPublisher
                    + ", state=" + state
                    + ", cachedPinPassphrase=" + cachedPinPassphrase
                    + ", sessionStartTime=" + formatTime(sessionStartTime)
                    + ", sessionEndTime=" + formatTime(sessionEndTime)
                    + ", sessionEndReason=" + sessionEndReason
                    + '}';
        }
    }

    private WifiAwareMetrics mWifiAwareMetrics;
    private int mUid;

    /**
     * Constructor for the {@link WifiAwareAutoPairingManager}.
     */
    public WifiAwareAutoPairingManager(WifiAwareMetrics wifiAwareMetrics, int uid) {
        mWifiAwareMetrics = wifiAwareMetrics;
        mUid = uid;
    }

    /**
     * Sets the service specific info (SSI) for the auto-pairing manager.
     *
     * @param ssi The service specific info byte array.
     */
    public void setServiceSpecificInfo(byte[] ssi) {
        mSelfSsi = ssi;
        mSelfPairingAlias = getPairingAlias(ssi);
    }

    /**
     * Gets the service specific info (SSI) for the auto-pairing manager.
     *
     * @return The service specific info byte array.
     */
    public byte[] getServiceSpecificInfo() {
        return mSelfSsi;
    }

    /**
     * Sets the pairing config for the auto-pairing manager.
     *
     * @param config The pairing config.
     */
    public void setPairingConfig(AwarePairingConfig config) {
        mSelfPairingConfig = config;
    }

    /**
     * Gets the pairing config for the auto-pairing manager.
     *
     * @return The pairing config.
     */
    public AwarePairingConfig getPairingConfig() {
        return mSelfPairingConfig;
    }

    /**
     * Handles a match event for the auto-pairing manager.
     *
     * @param peerId The ID of the peer.
     * @param config The pairing config of the peer.
     * @param ssi The service specific info of the peer.
     * @return The ID of the peer.
     */
    public int onMatch(int peerId, AwarePairingConfig config, byte[] ssi) {
        mMatchedConfigPerPeer.put(peerId, config);
        mMatchedSsiPerPeer.put(peerId, ssi);
        return peerId;
    }

  /**
     * Gets the pairing config for the given peer ID.
     *
     * @param peerId The ID of the peer.
     * @return The pairing config of the peer.
     */
    public AwarePairingConfig getMatchedConfig(int peerId) {
        return mMatchedConfigPerPeer.get(peerId);
    }

    /**
     * Gets the service specific info (SSI) for the given peer ID.
     *
     * @param peerId The ID of the peer.
     * @return The service specific info byte array.
     */
    public byte[] getMatchedSsi(int peerId) {
        return mMatchedSsiPerPeer.get(peerId);
    }

    /**
     * Handles a match expired event for the auto-pairing manager.
     *
     * @param peerId The ID of the peer.
     */
    public void onMatchExpired(int peerId) {
        mMatchedConfigPerPeer.remove(peerId);
        mMatchedSsiPerPeer.remove(peerId);
    }

    /**
     * Gets the best matching bootstrapping method for the given peer ID.
     *
     * @param peerId The ID of the peer.
     * @return The best matching bootstrapping method to use.
     */
    private int getBestMatchingBootstrappingMethod(int peerId) {
        if (mSelfPairingConfig == null) {
            Log.e(TAG, "Self pairing config is null");
            return 0;
        }
        AwarePairingConfig peerConfig = mMatchedConfigPerPeer.get(peerId);
        if (peerConfig == null) {
            Log.e(TAG, "Peer pairing config is null for peerId: " + peerId);
            return 0;
        }
        int selfMethods = mSelfPairingConfig.getBootstrappingMethods();
        int peerMethods = peerConfig.getBootstrappingMethods();

        // Prefer pincode
        if ((selfMethods & AwarePairingConfig.PAIRING_BOOTSTRAPPING_PIN_CODE_KEYPAD) != 0
                && ((peerMethods & AwarePairingConfig.PAIRING_BOOTSTRAPPING_PIN_CODE_DISPLAY)
                        != 0)) {
            return AwarePairingConfig.PAIRING_BOOTSTRAPPING_PIN_CODE_KEYPAD;
        }

        // Then passphrase
        if ((selfMethods & AwarePairingConfig.PAIRING_BOOTSTRAPPING_PASSPHRASE_KEYPAD) != 0
                && ((peerMethods & AwarePairingConfig.PAIRING_BOOTSTRAPPING_PASSPHRASE_DISPLAY)
                        != 0)) {
            return AwarePairingConfig.PAIRING_BOOTSTRAPPING_PASSPHRASE_KEYPAD;
        }
        // Other combinations are not supported.
        Log.i(TAG, "Unsupported pairing method combination for peerId: " + peerId);
        return 0;
    }

    /**
     * Ends the auto-pairing session for the given peer ID.
     *
     * @param peerId The ID of the peer.
     * @param success Whether the auto-pairing session was successful.
     */
    private void endSession(int peerId, String reason) {
        AutoPairingSession session = mAutoPairingSessionsPerPeer.get(peerId);
        if (session != null) {
            session.sessionEndReason = reason;
            session.sessionEndTime = System.currentTimeMillis();
            Log.i(TAG, "Ending session " + session);
            if (mWifiAwareMetrics != null) {
                long duration = SystemClock.elapsedRealtime() - session.elapsedRealtimeStartTime;
                mWifiAwareMetrics.recordAutoPairingSession(session.isPublisher,
                        session.bootstrappingMethod, reason, mUid, duration);
            }
            if (session.dialogHandle != null) {
                session.dialogHandle.dismissDialog();
            }
            Message msg = session.sessionEndMsg;
            AutoPairingCallback callback = session.callback;
            mAutoPairingSessionsPerPeer.remove(peerId);
            if (mEndedSessions.size() >= 10) {
                mEndedSessions.poll();
            }
            mEndedSessions.offer(session);
            if (callback != null && msg != null) {
                callback.sendMessage(msg);
            }
        }
    }

    /**
     * Gets the auto-pairing session for the given peer ID.
     *
     * @param peerId The ID of the peer.
     * @return The auto-pairing session for the given peer ID.
     */
    public AutoPairingSession getAutoPairingSession(int peerId) {
        return mAutoPairingSessionsPerPeer.get(peerId);
    }

    /**
     * Starts an auto-pairing session as a publisher.
     *
     * @param peerId The ID of the peer.
     * @param callback The callback to use for auto-pairing.
     * @return True if the auto-pairing session was started successfully, false otherwise.
     */
    public boolean startAutoPairingAsPublisher(
            int peerId, @NonNull AutoPairingCallback callback, byte[] peerSsi) {
        Log.i(TAG, "startAutoPairingAsPublisher for peerId: " + peerId);
        AutoPairingSession existingSession = mAutoPairingSessionsPerPeer.get(peerId);
        if (existingSession != null) {
            Log.e(TAG, "AutoPairingSession already exists for peerId: " + peerId);
            return false;
        }
        if (callback == null) {
            Log.e(TAG, "AutoPairingCallback is null for peerId: " + peerId);
            return false;
        }
        AutoPairingSession session = new AutoPairingSession(true, null, callback);
        session.state = STATE_WAITING_FOR_BOOTSTRAPPING_RESULT;
        mAutoPairingSessionsPerPeer.put(peerId, session);
        if (peerSsi != null) {
            mMatchedSsiPerPeer.put(peerId, peerSsi);
        }
        return true;
    }

    /**
     * Starts an auto-pairing session as a subscriber.
     *
     * @param clientId The ID of the client.
     * @param sessionId The ID of the session.
     * @param peerId The ID of the peer.
     * @param msg The message to send to the peer.
     * @param callback The callback to use for auto-pairing.
     * @return True if the auto-pairing session was started successfully, false otherwise.
     */
    public boolean startAutoPairingAsSubscriber(
            int clientId, int sessionId, int peerId, Message msg,
            @NonNull AutoPairingCallback callback) {
        Log.i(TAG, "startAutoPairingAsSubscriber for peerId: " + peerId);
        AutoPairingSession existingSession = mAutoPairingSessionsPerPeer.get(peerId);
        if (existingSession != null) {
            Log.e(TAG, "AutoPairingSession already exists for peerId: " + peerId);
            existingSession.sessionEndMsg = msg;
            return false;
        }
        if (callback == null) {
            Log.e(TAG, "AutoPairingCallback is null for peerId: " + peerId);
            return false;
        }
        AutoPairingSession session = new AutoPairingSession(false, msg, callback);
        mAutoPairingSessionsPerPeer.put(peerId, session);
        int method = getBestMatchingBootstrappingMethod(peerId);
        if (method != 0) {
            session.bootstrappingMethod = method;
            session.state = STATE_WAITING_FOR_BOOTSTRAPPING_RESULT;
            byte[] ssi = mSelfSsi == null ? null : mSelfSsi.clone();
            callback.initiateBootStrappingSetupRequest(
                    clientId, sessionId, peerId, method, 0, null, ssi);
            return true;
        }
        Log.e(TAG, "Failed to start auto bootstrapping and pairing for peerId: " + peerId);
        endSession(peerId, "Mismatching peer pairing config");
        return false;
    }

    /**
     * Handles a bootstrapping confirm event for the auto-pairing manager.
     *
     * @param clientId The ID of the client.
     * @param sessionId The ID of the session.
     * @param peerId The ID of the peer.
     * @param success Whether the bootstrapping was successful.
     * @param method The bootstrapping method used.
     * @return True if dialog was launched, false otherwise.
     */
    public boolean onBootStrappingConfirmReceived(
            int clientId, int sessionId, int peerId, boolean success, int method) {
        Log.i(TAG, "onBootStrappingConfirmReceived for peerId: " + peerId + ", success: " + success
                + ", method: " + method);
        AutoPairingSession session = mAutoPairingSessionsPerPeer.get(peerId);
        if (session == null) {
            Log.e(TAG, "Failed to get AutoPairingSession for peerId: " + peerId);
            return false;
        }
        if (session.state != STATE_WAITING_FOR_BOOTSTRAPPING_RESULT) {
            Log.e(TAG, "Unexpected state for peerId: " + peerId + ", state: " + session.state);
            return false;
        }
        if (!success) {
            Log.e(TAG, "onBootStrappingConfirmReceived failed for peerId: " + peerId);
            endSession(peerId, "Bootstrapping failed");
            return false;
        }
        session.bootstrappingMethod = method;
        WifiDialogManager dialogManager = WifiInjector.getInstance().getWifiDialogManager();
        if (dialogManager == null) {
            Log.e(TAG, "Failed to get WifiDialogManager for peerId: " + peerId);
            endSession(peerId, "Failed to get WifiDialogManager");
            return false;
        }
        String peerPairingAlias = getPairingAlias(mMatchedSsiPerPeer.get(peerId));

        if (method == AwarePairingConfig.PAIRING_BOOTSTRAPPING_PIN_CODE_DISPLAY
                || method == AwarePairingConfig.PAIRING_BOOTSTRAPPING_PASSPHRASE_DISPLAY) {
            String passphrase;
            if (method == AwarePairingConfig.PAIRING_BOOTSTRAPPING_PASSPHRASE_DISPLAY) {
                passphrase = generateRandomAlphaNumericString(8);
            } else {
                passphrase = String.format(Locale.US, "%06d", new Random().nextInt(1000000));
            }
            session.cachedPinPassphrase = passphrase;
            Log.i(TAG, "Creating AwarePairingDisplayDialog for peerId: " + peerId
                    + ", passphrase: " + passphrase);
            session.state = STATE_WAITING_FOR_PAIRING_REQUEST;
            session.dialogHandle = dialogManager.createAwarePairingDisplayDialog(
                    passphrase, peerPairingAlias);
            session.dialogHandle.launchDialog();
            return true;
        } else if (method == AwarePairingConfig.PAIRING_BOOTSTRAPPING_PIN_CODE_KEYPAD) {
            Log.i(TAG, "Creating AwarePairingKeypadPinDialog for peerId: " + peerId);
            session.state = STATE_WAITING_FOR_PAIRING_RESULT;
            session.dialogHandle = dialogManager.createAwarePairingKeypadPinDialog(
                    clientId,
                    sessionId,
                    peerId,
                    Characteristics.WIFI_AWARE_CIPHER_SUITE_NCS_PK_PASN_128,
                    mSelfPairingAlias,
                    peerPairingAlias);
            session.dialogHandle.launchDialog();
            return true;
        } else if (method == AwarePairingConfig.PAIRING_BOOTSTRAPPING_PASSPHRASE_KEYPAD) {
            Log.i(TAG, "Creating AwarePairingKeypadPassphraseDialog for peerId: " + peerId);
            session.state = STATE_WAITING_FOR_PAIRING_RESULT;
            session.dialogHandle = dialogManager.createAwarePairingKeypadPassphraseDialog(
                    clientId,
                    sessionId,
                    peerId,
                    Characteristics.WIFI_AWARE_CIPHER_SUITE_NCS_PK_PASN_128,
                    mSelfPairingAlias,
                    peerPairingAlias);
            session.dialogHandle.launchDialog();
            return true;
        }
        endSession(peerId, "Unsupported bootstrapping method");
        return false;
    }

    private String generateRandomAlphaNumericString(int length) {
        String chars = "abcdefghijklmnopqrstuvwxyz0123456789";
        StringBuilder sb = new StringBuilder();
        Random random = new Random();
        for (int i = 0; i < length; i++) {
            sb.append(chars.charAt(random.nextInt(chars.length())));
        }
        return sb.toString();
    }

    /**
     * Handles a pairing request received event for the auto-pairing manager.
     *
     * @param clientId The ID of the client.
     * @param sessionId The ID of the session.
     * @param peerId The ID of the peer.
     * @param requestId The ID of the pairing request.
     * @return True if the pairing request was handled successfully, false otherwise.
     */
    public boolean onPairingRequestReceived(int clientId, int sessionId, int peerId,
            int requestId) {
        Log.i(TAG, "onPairingRequestReceived for peerId: " + peerId + ", requestId: " + requestId);
        AutoPairingSession session = mAutoPairingSessionsPerPeer.get(peerId);
        if (session == null) {
            Log.e(TAG, "Failed to get AutoPairingSession for peerId: " + peerId);
            return false;
        }
        if (session.state != STATE_WAITING_FOR_PAIRING_REQUEST) {
            Log.e(TAG, "Unexpected state for peerId: " + peerId + ", state: " + session.state);
            return false;
        }
        if (session.callback == null) {
            Log.e(TAG, "Failed to get AutoPairingCallback for peerId: " + peerId);
            endSession(peerId, "Failed to get AutoPairingCallback");
            return false;
        }
        String passphrase = session.cachedPinPassphrase;
        if (passphrase == null) {
            Log.e(TAG, "Failed to get cached passphrase for peerId: " + peerId);
            endSession(peerId, "Failed to get cached passphrase");
            return false;
        }
        session.state = STATE_WAITING_FOR_PAIRING_RESULT;
        session.callback.responseNanPairingSetupRequest(
                clientId,
                sessionId,
                peerId,
                requestId,
                passphrase,
                mSelfPairingAlias,
                true,
                Characteristics.WIFI_AWARE_CIPHER_SUITE_NCS_PK_PASN_128);
        return true;
    }

    /**
     * Handles a pairing confirm received event for the auto-pairing manager.
     *
     * @param peerId The ID of the peer.
     * @param success Whether the pairing was successful.
     * @return True if the pairing confirm was handled successfully, false otherwise.
     */
    public boolean onPairingConfirmReceived(int peerId, boolean success) {
        Log.i(TAG, "onPairingConfirmReceived for peerId: " + peerId + ", success: " + success);
        AutoPairingSession session = mAutoPairingSessionsPerPeer.get(peerId);
        if (session == null) {
            Log.e(TAG, "Failed to get AutoPairingSession for peerId: " + peerId);
            return false;
        }
        if (session.state != STATE_WAITING_FOR_PAIRING_RESULT) {
            Log.i(
                    TAG,
                    "Unexpected state for peerId: "
                            + peerId
                            + ", state: "
                            + session.state
                            + ", expected: "
                            + STATE_WAITING_FOR_PAIRING_RESULT);
            return false;
        }
        if (success) {
            session.state = STATE_PAIRING_SUCCESS;
            endSession(peerId, "Pairing successful");
        } else {
            endSession(peerId, "Pairing failed");
        }
        return success;
    }

    /**
     * Terminates the auto-pairing manager.
     */
    public void terminate() {
        Log.i(TAG, "terminate");
        mMatchedConfigPerPeer.clear();
        mMatchedSsiPerPeer.clear();
        int[] peerIds = new int[mAutoPairingSessionsPerPeer.size()];
        for (int i = 0; i < mAutoPairingSessionsPerPeer.size(); i++) {
            peerIds[i] = mAutoPairingSessionsPerPeer.keyAt(i);
        }
        for (int peerId : peerIds) {
            endSession(peerId, "Discovery session terminated");
        }
        mSelfSsi = null;
        mSelfPairingAlias = null;
        mSelfPairingConfig = null;
    }

    /**
     * Gets the pairing alias from the service specific info (SSI) byte array.
     *
     * @param ssi The service specific info byte array.
     * @return The pairing alias.
     */
    private String getPairingAlias(byte[] ssi) {
        if (ssi != null) {
            try {
                Map<String, String> txtMap = WifiAwareManager.createTxtRecordMap(ssi);
                return txtMap.get("pairingName");
            } catch (Exception e) {
                Log.e(TAG, "Failed to parse ssi for pairingName", e);
            }
        }
        return null;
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

    /**
     * Generate the service specific info (SSI) byte array for Wi-Fi Aware auto-pairing.
     *
     * <p>Creates a TXT record map containing vendorName, modelName, and pairingName.
     *
     * @return The SSI byte array.
     */
    @NonNull
    public static byte[] generateSsiForAutoPairing(@Nullable byte[] originalSsi,
            @NonNull String pairingAlias) {
        Map<String, String> map = new HashMap<>();
        map.put("vendorName", Build.MANUFACTURER);
        map.put("modelName", Build.MODEL);
        map.put("pairingName", pairingAlias);

        String originalSsiHex = "";
        if (originalSsi != null && originalSsi.length > 0) {
            originalSsiHex = HexEncoding.encodeToString(originalSsi);
        }
        if (!originalSsiHex.isEmpty()) {
            map.put(KEY_ORIGINAL_SSI, originalSsiHex);
        } else {
            map.put(KEY_ORIGINAL_SSI_EMPTY, "true");
        }

        return WifiAwareManager.createTxtRecordTlvBuffer(map);
    }

    /**
     * Dump the internal state of the class.
     */
    public void dump(FileDescriptor fd, PrintWriter pw, String[] args) {
        pw.println("WifiAwareAutoPairingManager:");
        pw.println("  mSelfSsi: " + Arrays.toString(mSelfSsi));
        pw.println("  mSelfPairingAlias: " + mSelfPairingAlias);
        pw.println("  mSelfPairingConfig: " + mSelfPairingConfig);
        pw.println("  mMatchedConfigPerPeer: " + mMatchedConfigPerPeer);
        pw.println("  mMatchedSsiPerPeer:");
        for (int i = 0; i < mMatchedSsiPerPeer.size(); i++) {
            pw.println("    peerId " + mMatchedSsiPerPeer.keyAt(i) + ": "
                    + Arrays.toString(mMatchedSsiPerPeer.valueAt(i)));
        }
        pw.println("  mAutoPairingSessionsPerPeer: " + mAutoPairingSessionsPerPeer);
        pw.println("  mEndedSessions: " + mEndedSessions);
    }
}
