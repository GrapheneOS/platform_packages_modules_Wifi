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

package com.android.wifi.dialog;

import android.app.AlertDialog;
import android.content.Context;
import android.content.DialogInterface;
import android.content.res.Configuration;
import android.net.wifi.WifiContext;
import android.net.wifi.aware.PeerHandle;
import android.net.wifi.aware.WifiAwareManager;
import android.util.Log;
import android.view.ContextThemeWrapper;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.EditText;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

/**
 * Builder for creating Wi-Fi Dialogs.
 */
public class WifiDialogBuilder {
    private static final String TAG = "WifiDialogBuilder";

    private final Context mContext;
    private final WifiContext mWifiContext;
    private final LayoutInflater mLayoutInflater;
    private final boolean mIsVerboseLoggingEnabled;

    public WifiDialogBuilder(
            @NonNull Context context,
            @NonNull WifiContext wifiContext,
            @NonNull LayoutInflater layoutInflater,
            boolean isVerboseLoggingEnabled) {
        mContext = context;
        mWifiContext = wifiContext;
        mLayoutInflater = layoutInflater;
        mIsVerboseLoggingEnabled = isVerboseLoggingEnabled;
    }

    private int getWifiResourceId(@NonNull String name, @NonNull String type) {
        return mWifiContext.getResources().getIdentifier(
                name, type, mWifiContext.getWifiOverlayApkPkgName());
    }

    private String getWifiString(@NonNull String name) {
        return mWifiContext.getString(getWifiResourceId(name, "string"));
    }

    private int getWifiLayoutId(@NonNull String name) {
        return getWifiResourceId(name, "layout");
    }

    private int getWifiViewId(@NonNull String name) {
        return getWifiResourceId(name, "id");
    }

    private int getWifiStyleId(@NonNull String name) {
        return getWifiResourceId(name, "style");
    }

    private LayoutInflater getWifiLayoutInflater() {
        return mLayoutInflater.cloneInContext(mWifiContext);
    }

    public AlertDialog.Builder getWifiAlertDialogBuilder(@NonNull String styleName) {
        return new AlertDialog.Builder(
                new ContextThemeWrapper(mWifiContext, getWifiStyleId(styleName)));
    }

    private void addRowToP2pDialog(ViewGroup group, String name, String value) {
        View row = getWifiLayoutInflater()
                .inflate(getWifiLayoutId("wifi_p2p_dialog_row"), group, false);
        ((TextView) row.findViewById(getWifiViewId("name"))).setText(name);
        ((TextView) row.findViewById(getWifiViewId("value"))).setText(value);
        group.addView(row);
    }

    /**
     * Creates a keypad dialog for Wi-Fi Aware Pairing.
     */
    public @NonNull AlertDialog createAwarePairingKeypadDialog(
            final int dialogId,
            final int clientId,
            final int sessionId,
            final int peerId,
            final int cipherSuite,
            final String pairingAlias,
            final String peerPairingAlias) {
        final View textEntryView =
                getWifiLayoutInflater().inflate(getWifiLayoutId("wifi_p2p_dialog"), null);
        ViewGroup group = textEntryView.findViewById(getWifiViewId("info"));
        addRowToP2pDialog(
                group, "Wi-Fi Aware Pairing", "Enter PIN/Password displayed on peer device");
        textEntryView.findViewById(getWifiViewId("enter_pin_section")).setVisibility(View.VISIBLE);
        final EditText pinEditText = textEntryView.findViewById(getWifiViewId("wifi_p2p_wps_pin"));
        pinEditText.setVisibility(View.VISIBLE);

        AlertDialog dialog =
                getWifiAlertDialogBuilder("wifi_aware_pairing_keypad_dialog")
                        .setTitle("Wi-Fi Aware Pairing")
                        .setView(textEntryView)
                        .setPositiveButton(
                                getWifiString("accept"),
                                (dialogPositive, which) -> {
                                    String pin = pinEditText.getText().toString();
                                    if (mIsVerboseLoggingEnabled) {
                                        Log.v(
                                                TAG,
                                                "Aware Pairing Keypad Dialog id="
                                                        + dialogId
                                                        + " accepted with pin="
                                                        + pin);
                                    }
                                    WifiAwareManager awareManager =
                                            mContext.getSystemService(WifiAwareManager.class);
                                    if (awareManager != null) {
                                        awareManager.initiateNanPairingSetupRequestInternal(
                                                clientId,
                                                sessionId,
                                                new PeerHandle(peerId),
                                                pin,
                                                pairingAlias,
                                                cipherSuite);
                                    }
                                })
                        .setNegativeButton(
                                getWifiString("decline"),
                                (dialogNegative, which) -> {
                                    if (mIsVerboseLoggingEnabled) {
                                        Log.v(
                                                TAG,
                                                "Aware Pairing Keypad Dialog id="
                                                        + dialogId
                                                        + " declined");
                                    }
                                    WifiAwareManager awareManager =
                                            mContext.getSystemService(WifiAwareManager.class);
                                    if (awareManager != null) {
                                        awareManager.initiateNanPairingSetupRequestInternal(
                                                clientId,
                                                sessionId,
                                                new PeerHandle(peerId),
                                                "000000", // Use dummy password to trigger failure.
                                                pairingAlias,
                                                cipherSuite);
                                    }
                                })
                        .setOnCancelListener(
                                (dialogCancel) -> {
                                    if (mIsVerboseLoggingEnabled) {
                                        Log.v(
                                                TAG,
                                                "Aware Pairing Keypad Dialog id="
                                                        + dialogId
                                                        + " canceled");
                                    }
                                    WifiAwareManager awareManager =
                                            mContext.getSystemService(WifiAwareManager.class);
                                    if (awareManager != null) {
                                        awareManager.initiateNanPairingSetupRequestInternal(
                                                clientId,
                                                sessionId,
                                                new PeerHandle(peerId),
                                                "000000", // Use dummy password to trigger failure.
                                                pairingAlias,
                                                cipherSuite);
                                    }
                                })
                        .create();

        dialog.getWindow()
                .setSoftInputMode(
                        WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE
                                | WindowManager.LayoutParams.SOFT_INPUT_ADJUST_PAN);
        dialog.setOnShowListener(
                dialogShow -> {
                    if (mContext.getResources().getConfiguration().orientation
                                    == Configuration.ORIENTATION_PORTRAIT
                            || (mContext.getResources().getConfiguration().screenLayout
                                            & Configuration.SCREENLAYOUT_SIZE_MASK)
                                    >= Configuration.SCREENLAYOUT_SIZE_LARGE) {
                        pinEditText.requestFocus();
                        pinEditText.setSelection(pinEditText.getText().length());
                    }
                });
        return dialog;
    }

    /**
     * Creates a display dialog for Wi-Fi Aware Pairing.
     */
    public @NonNull AlertDialog createAwarePairingDisplayDialog(
            final int dialogId,
            final String displayPin) {
        final View textEntryView =
                getWifiLayoutInflater().inflate(getWifiLayoutId("wifi_p2p_dialog"), null);
        ViewGroup group = textEntryView.findViewById(getWifiViewId("info"));
        addRowToP2pDialog(
                group, "Wi-Fi Aware Pairing", "Display PIN/Password to peer device: " + displayPin);

        AlertDialog dialog =
                getWifiAlertDialogBuilder("wifi_aware_pairing_display_dialog")
                        .setTitle("Wi-Fi Aware Pairing")
                        .setView(textEntryView)
                        .setOnCancelListener(
                                (dialogCancel) -> {
                                    if (mIsVerboseLoggingEnabled) {
                                        Log.v(
                                                TAG,
                                                "Aware Pairing Display Dialog id="
                                                        + dialogId
                                                        + " canceled");
                                    }
                                    // No action by intention.
                                    // Wait for subscriber side to initiate the cancel.
                                }
                        )
                        .create();
        return dialog;
    }
}
