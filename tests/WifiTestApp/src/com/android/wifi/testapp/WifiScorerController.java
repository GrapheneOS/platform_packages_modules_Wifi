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

package com.android.wifi.testapp;

import android.annotation.SuppressLint;
import android.content.Context;
import android.net.wifi.WifiConnectedSessionInfo;
import android.net.wifi.WifiManager;
import android.net.wifi.WifiUsabilityStatsEntry;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.concurrent.Executor;
import java.util.concurrent.Executors;

/**
 * Controller to manage Wi-Fi usability stats listener, connected network scorer,
 * and score update observer.
 */
@SuppressLint("MissingPermission")
public class WifiScorerController {

    private static final String TAG = "WifiScorerController";

    /**
     * Callback interface for controller events and UI updates.
     */
    public interface Callback {
        void onUsabilityStatsReceived(int seqNum, boolean isSameBssidAndFreq,
                @NonNull WifiUsabilityStatsEntry stats);
        void onScorerSessionStarted(int sessionId, @Nullable WifiConnectedSessionInfo sessionInfo);
        void onScorerSessionStopped(int sessionId);
        void onScoreUpdateObserverSet(@NonNull WifiManager.ScoreUpdateObserver observer);
        void onNetworkSwitchAccepted(
                int sessionId, int targetNetworkId, @NonNull String targetBssid);
        void onNetworkSwitchRejected(
                int sessionId, int targetNetworkId, @NonNull String targetBssid);
        void onL3DataStallSuspected(int sessionId);
        void onLog(@NonNull String message);
    }

    private final WifiManager mWifiManager;
    private final Callback mCallback;
    private final Handler mMainHandler = new Handler(Looper.getMainLooper());
    private final Executor mExecutor = Executors.newSingleThreadExecutor();

    private volatile boolean mIsListenerRegistered = false;
    private volatile boolean mIsScorerRegistered = false;
    private volatile int mCurrentSessionId = -1;
    private volatile WifiManager.ScoreUpdateObserver mScoreUpdateObserver;
    private int mCallbackCount = 0;

    private final WifiManager.OnWifiUsabilityStatsListener mUsabilityStatsListener =
            new WifiManager.OnWifiUsabilityStatsListener() {
                @Override
                public void onWifiUsabilityStats(int seqNum, boolean isSameBssidAndFreq,
                        @NonNull WifiUsabilityStatsEntry stats) {
                    mCallbackCount++;
                    ScorerHistoryRepository.getInstance().addEntry(
                            new ScorerHistoryEntry(seqNum, isSameBssidAndFreq, stats));
                    mMainHandler.post(() -> {
                        if (mCallback != null) {
                            mCallback.onUsabilityStatsReceived(seqNum, isSameBssidAndFreq, stats);
                        }
                    });
                }
            };

    private final WifiManager.WifiConnectedNetworkScorer mConnectedNetworkScorer =
            new WifiManager.WifiConnectedNetworkScorer() {
                @Override
                public void onStart(@NonNull WifiConnectedSessionInfo sessionInfo) {
                    mCurrentSessionId = sessionInfo.getSessionId();
                    mMainHandler.post(() -> {
                        if (mCallback != null) {
                            mCallback.onScorerSessionStarted(mCurrentSessionId, sessionInfo);
                        }
                    });
                }

                @Override
                public void onStart(int sessionId) {
                    mCurrentSessionId = sessionId;
                    mMainHandler.post(() -> {
                        if (mCallback != null) {
                            mCallback.onScorerSessionStarted(sessionId, null);
                        }
                    });
                }

                @Override
                public void onStop(int sessionId) {
                    mCurrentSessionId = -1;
                    mMainHandler.post(() -> {
                        if (mCallback != null) {
                            mCallback.onScorerSessionStopped(sessionId);
                        }
                    });
                }

                @Override
                public void onSetScoreUpdateObserver(
                        @NonNull WifiManager.ScoreUpdateObserver observerImpl) {
                    mScoreUpdateObserver = observerImpl;
                    mMainHandler.post(() -> {
                        if (mCallback != null) {
                            mCallback.onScoreUpdateObserverSet(observerImpl);
                        }
                    });
                }

                @Override
                public void onNetworkSwitchAccepted(
                        int sessionId, int targetNetworkId, @NonNull String targetBssid) {
                    mMainHandler.post(() -> {
                        if (mCallback != null) {
                            mCallback.onNetworkSwitchAccepted(
                                    sessionId, targetNetworkId, targetBssid);
                        }
                    });
                }

                @Override
                public void onNetworkSwitchRejected(
                        int sessionId, int targetNetworkId, @NonNull String targetBssid) {
                    mMainHandler.post(() -> {
                        if (mCallback != null) {
                            mCallback.onNetworkSwitchRejected(
                                    sessionId, targetNetworkId, targetBssid);
                        }
                    });
                }

                @Override
                public void onL3DataStallSuspected(int sessionId) {
                    mMainHandler.post(() -> {
                        if (mCallback != null) {
                            mCallback.onL3DataStallSuspected(sessionId);
                        }
                    });
                }
            };

    public WifiScorerController(@NonNull Context context, @NonNull Callback callback) {
        mCallback = callback;
        mWifiManager = context.getSystemService(WifiManager.class);
    }

    /**
     * Starts listening for Wi-Fi usability statistics updates.
     */
    public boolean startUsabilityStatsListener() {
        if (mWifiManager == null) {
            log("Error: WifiManager is null");
            return false;
        }
        if (mIsListenerRegistered) {
            log("Usability Stats Listener is already running");
            return true;
        }
        try {
            mWifiManager.addOnWifiUsabilityStatsListener(mExecutor, mUsabilityStatsListener);
            mIsListenerRegistered = true;
            mCallbackCount = 0;
            log("Successfully registered OnWifiUsabilityStatsListener");
            return true;
        } catch (Exception e) {
            log("Failed to register OnWifiUsabilityStatsListener: " + e.getMessage());
            Log.e(TAG, "Failed to register listener", e);
            return false;
        }
    }

    /**
     * Stops listening for Wi-Fi usability statistics updates.
     */
    public boolean stopUsabilityStatsListener() {
        if (mWifiManager == null) {
            log("Error: WifiManager is null");
            return false;
        }
        if (!mIsListenerRegistered) {
            log("Usability Stats Listener is not running");
            return true;
        }
        try {
            mWifiManager.removeOnWifiUsabilityStatsListener(mUsabilityStatsListener);
            mIsListenerRegistered = false;
            log("Successfully unregistered OnWifiUsabilityStatsListener");
            return true;
        } catch (Exception e) {
            log("Failed to unregister OnWifiUsabilityStatsListener: " + e.getMessage());
            Log.e(TAG, "Failed to unregister listener", e);
            return false;
        }
    }

    /**
     * Registers this app as the connected network scorer.
     */
    public boolean setConnectedNetworkScorer() {
        if (mWifiManager == null) {
            log("Error: WifiManager is null");
            return false;
        }
        try {
            boolean success = mWifiManager.setWifiConnectedNetworkScorer(
                    mExecutor, mConnectedNetworkScorer);
            mIsScorerRegistered = success;
            log("setWifiConnectedNetworkScorer result: " + success);
            return success;
        } catch (Exception e) {
            log("Failed to set WifiConnectedNetworkScorer: " + e.getMessage());
            Log.e(TAG, "Failed to set scorer", e);
            return false;
        }
    }

    /**
     * Clears the connected network scorer.
     */
    public boolean clearConnectedNetworkScorer() {
        if (mWifiManager == null) {
            log("Error: WifiManager is null");
            return false;
        }
        try {
            mWifiManager.clearWifiConnectedNetworkScorer();
            mIsScorerRegistered = false;
            mScoreUpdateObserver = null;
            mCurrentSessionId = -1;
            log("Successfully cleared WifiConnectedNetworkScorer");
            return true;
        } catch (Exception e) {
            log("Failed to clear WifiConnectedNetworkScorer: " + e.getMessage());
            Log.e(TAG, "Failed to clear scorer", e);
            return false;
        }
    }

    /**
     * Triggers an immediate update of Wi-Fi usability stats.
     */
    public boolean triggerUpdateOfWifiUsabilityStats() {
        if (mScoreUpdateObserver == null) {
            log("Cannot trigger stats update: ScoreUpdateObserver is not set");
            return false;
        }
        if (mCurrentSessionId == -1) {
            log("Cannot trigger stats update: No active connected session");
            return false;
        }
        try {
            mScoreUpdateObserver.triggerUpdateOfWifiUsabilityStats(mCurrentSessionId);
            log("Triggered updateOfWifiUsabilityStats for session: " + mCurrentSessionId);
            return true;
        } catch (Exception e) {
            log("Failed to trigger updateOfWifiUsabilityStats: " + e.getMessage());
            return false;
        }
    }

    /**
     * Notifies framework of network usability status.
     */
    public boolean notifyStatusUpdate(boolean isUsable) {
        if (mScoreUpdateObserver == null || mCurrentSessionId == -1) {
            log("Cannot notify status update: Observer or Session not active");
            return false;
        }
        try {
            mScoreUpdateObserver.notifyStatusUpdate(mCurrentSessionId, isUsable);
            log("Notified status update: session=" + mCurrentSessionId + ", isUsable=" + isUsable);
            return true;
        } catch (Exception e) {
            log("Failed to notify status update: " + e.getMessage());
            return false;
        }
    }

    /**
     * Notifies framework of a score update.
     */
    public boolean notifyScoreUpdate(int score) {
        if (mScoreUpdateObserver == null || mCurrentSessionId == -1) {
            log("Cannot notify score update: Observer or Session not active");
            return false;
        }
        try {
            mScoreUpdateObserver.notifyScoreUpdate(mCurrentSessionId, score);
            log("Notified score update: session=" + mCurrentSessionId + ", score=" + score);
            return true;
        } catch (Exception e) {
            log("Failed to notify score update: " + e.getMessage());
            return false;
        }
    }

    /**
     * Requests a Neighbor Unreachability Detection (NUD) operation.
     */
    public boolean requestNudOperation() {
        if (mScoreUpdateObserver == null || mCurrentSessionId == -1) {
            log("Cannot request NUD: Observer or Session not active");
            return false;
        }
        try {
            mScoreUpdateObserver.requestNudOperation(mCurrentSessionId);
            log("Requested NUD operation for session: " + mCurrentSessionId);
            return true;
        } catch (Exception e) {
            log("Failed to request NUD: " + e.getMessage());
            return false;
        }
    }

    /**
     * Blocklists the currently connected BSSID.
     */
    public boolean blocklistCurrentBssid() {
        if (mScoreUpdateObserver == null || mCurrentSessionId == -1) {
            log("Cannot blocklist BSSID: Observer or Session not active");
            return false;
        }
        try {
            mScoreUpdateObserver.blocklistCurrentBssid(mCurrentSessionId);
            log("Blocklisted current BSSID for session: " + mCurrentSessionId);
            return true;
        } catch (Exception e) {
            log("Failed to blocklist BSSID: " + e.getMessage());
            return false;
        }
    }

    /**
     * Unblocks all previously blocked BSSIDs.
     */
    public boolean unblockAllBssids() {
        if (mScoreUpdateObserver == null) {
            log("Cannot unblock BSSIDs: ScoreUpdateObserver is not set");
            return false;
        }
        try {
            mScoreUpdateObserver.unblockAllBssids();
            log("Unblocked all BSSIDs");
            return true;
        } catch (Exception e) {
            log("Failed to unblock all BSSIDs: " + e.getMessage());
            return false;
        }
    }

    /**
     * Controls pre-evaluation for the connected network.
     */
    public boolean setPreEvaluationEnabled(boolean enabled) {
        if (mScoreUpdateObserver == null) {
            log("Cannot set pre-evaluation: ScoreUpdateObserver is not set");
            return false;
        }
        try {
            mScoreUpdateObserver.setPreEvaluationEnabled(enabled);
            log("Set pre-evaluation enabled: " + enabled);
            return true;
        } catch (Exception e) {
            log("Failed to set pre-evaluation: " + e.getMessage());
            return false;
        }
    }

    /**
     * Injects a Wi-Fi usability score update to the framework.
     */
    public boolean updateWifiUsabilityScore(int seqNum, int score, int predictionHorizonSec) {
        if (mWifiManager == null) {
            log("Error: WifiManager is null");
            return false;
        }
        try {
            mWifiManager.updateWifiUsabilityScore(seqNum, score, predictionHorizonSec);
            log("Sent updateWifiUsabilityScore: seqNum=" + seqNum
                    + ", score=" + score + ", horizon=" + predictionHorizonSec + "s");
            return true;
        } catch (Exception e) {
            log("Failed to send updateWifiUsabilityScore: " + e.getMessage());
            return false;
        }
    }

    public boolean isListenerRegistered() {
        return mIsListenerRegistered;
    }

    public boolean isScorerRegistered() {
        return mIsScorerRegistered;
    }

    public int getCurrentSessionId() {
        return mCurrentSessionId;
    }

    public int getCallbackCount() {
        return mCallbackCount;
    }

    private void log(@NonNull String message) {
        mMainHandler.post(() -> {
            if (mCallback != null) {
                mCallback.onLog(message);
            }
        });
    }
}
