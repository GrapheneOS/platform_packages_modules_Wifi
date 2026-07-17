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
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.util.Log;
import android.view.ContextThemeWrapper;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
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

    private String getWifiString(@NonNull String name, Object... formatArgs) {
        return mWifiContext.getString(getWifiResourceId(name, "string"), formatArgs);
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
     * Creates a keypad PIN dialog for Wi-Fi Aware Pairing.
     */
    public @NonNull AlertDialog createAwarePairingKeypadPinDialog(
            final int dialogId,
            final int clientId,
            final int sessionId,
            final int peerId,
            final int cipherSuite,
            final String pairingAlias,
            final String peerPairingAlias) {
        final View textEntryView =
                getWifiLayoutInflater()
                        .inflate(getWifiLayoutId("wifi_aware_pairing_keypad_dialog"), null);

        TextView instructionsView =
                textEntryView.findViewById(getWifiViewId("pairing_instructions"));
        if (instructionsView != null) {
            if (!TextUtils.isEmpty(peerPairingAlias)) {
                instructionsView.setText(
                        getWifiString("wifi_aware_keypad_pin_instructions_peer", peerPairingAlias));
            } else {
                instructionsView.setText(getWifiString("wifi_aware_keypad_pin_instructions"));
            }
        }

        final EditText pinEditText =
                textEntryView.findViewById(getWifiViewId("wifi_aware_pin_input"));
        final View boxesContainer = textEntryView.findViewById(getWifiViewId("boxes_container"));
        final TextView[] pinBoxes =
                new TextView[] {
                    textEntryView.findViewById(getWifiViewId("box1")),
                    textEntryView.findViewById(getWifiViewId("box2")),
                    textEntryView.findViewById(getWifiViewId("box3")),
                    textEntryView.findViewById(getWifiViewId("box4")),
                    textEntryView.findViewById(getWifiViewId("box5")),
                    textEntryView.findViewById(getWifiViewId("box6"))
                };

        if (boxesContainer != null && pinEditText != null) {
            boxesContainer.setOnClickListener(
                    v -> {
                        pinEditText.requestFocus();
                        InputMethodManager imm =
                            mContext.getSystemService(InputMethodManager.class);
                        if (imm != null) {
                            imm.showSoftInput(pinEditText, InputMethodManager.SHOW_IMPLICIT);
                        }
                    });
        }

        AlertDialog dialog =
                getWifiAlertDialogBuilder("wifi_aware_pairing_keypad_dialog")
                        .setTitle(getWifiString("wifi_aware_pairing_title"))
                        .setView(textEntryView)
                        .setPositiveButton(
                                getWifiString("accept"),
                                (dialogPositive, which) -> {
                                    String pin =
                                            pinEditText != null
                                                    ? pinEditText.getText().toString()
                                                    : "";
                                    if (mIsVerboseLoggingEnabled) {
                                        Log.v(
                                                TAG,
                                                "Aware Pairing Keypad PIN Dialog id="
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
                                                "Aware Pairing Keypad PIN Dialog id="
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
                                                // Use dummy passphrase to trigger failure.
                                                "INVALID_PASSPHRASE",
                                                pairingAlias,
                                                cipherSuite);
                                    }
                                })
                        .setOnCancelListener(
                                (dialogCancel) -> {
                                    if (mIsVerboseLoggingEnabled) {
                                        Log.v(
                                                TAG,
                                                "Aware Pairing Keypad PIN Dialog id="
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
                                                // Use dummy passphrase to trigger failure.
                                                "INVALID_PASSPHRASE",
                                                pairingAlias,
                                                cipherSuite);
                                    }
                                })
                        .create();

        if (pinEditText != null) {
            pinEditText.addTextChangedListener(
                    new TextWatcher() {
                        @Override
                        public void beforeTextChanged(
                                CharSequence s, int start, int count, int after) {}

                        @Override
                        public void onTextChanged(
                                CharSequence s, int start, int before, int count) {}

                        @Override
                        public void afterTextChanged(Editable s) {
                            int len = s.length();
                            for (int i = 0; i < 6; i++) {
                                if (pinBoxes[i] != null) {
                                    if (i < len) {
                                        pinBoxes[i].setText(String.valueOf(s.charAt(i)));
                                    } else {
                                        pinBoxes[i].setText("");
                                    }
                                }
                            }
                            Button positiveButton =
                                    dialog.getButton(DialogInterface.BUTTON_POSITIVE);
                            if (positiveButton != null) {
                                positiveButton.setEnabled(len == 6);
                            }
                        }
                    });
        }

        dialog.getWindow()
                .setSoftInputMode(
                        WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE
                                | WindowManager.LayoutParams.SOFT_INPUT_ADJUST_PAN);
        dialog.setOnShowListener(
                dialogShow -> {
                    if (pinEditText != null) {
                        if (mContext.getResources().getConfiguration().orientation
                                        == Configuration.ORIENTATION_PORTRAIT
                                || (mContext.getResources().getConfiguration().screenLayout
                                                & Configuration.SCREENLAYOUT_SIZE_MASK)
                                        >= Configuration.SCREENLAYOUT_SIZE_LARGE) {
                            pinEditText.requestFocus();
                            pinEditText.setSelection(pinEditText.getText().length());
                        }
                        Button positiveButton = dialog.getButton(DialogInterface.BUTTON_POSITIVE);
                        if (positiveButton != null) {
                            positiveButton.setEnabled(pinEditText.length() == 6);
                        }
                    }
                });
        return dialog;
    }

    /**
     * Creates a keypad passphrase dialog for Wi-Fi Aware Pairing.
     */
    public @NonNull AlertDialog createAwarePairingKeypadPassphraseDialog(
            final int dialogId,
            final int clientId,
            final int sessionId,
            final int peerId,
            final int cipherSuite,
            final String pairingAlias,
            final String peerPairingAlias) {
        final View textEntryView =
                getWifiLayoutInflater()
                        .inflate(
                                getWifiLayoutId(
                                        "wifi_aware_pairing_keypad_passphrase_dialog"),
                                null);

        TextView instructionsView =
                textEntryView.findViewById(getWifiViewId("pairing_instructions"));
        if (instructionsView != null) {
            if (!TextUtils.isEmpty(peerPairingAlias)) {
                instructionsView.setText(
                        getWifiString(
                                "wifi_aware_keypad_passphrase_instructions_peer",
                                peerPairingAlias));
            } else {
                instructionsView.setText(
                        getWifiString("wifi_aware_keypad_passphrase_instructions"));
            }
        }

        final EditText passphraseEditText =
                textEntryView.findViewById(getWifiViewId("wifi_aware_passphrase_input"));

        AlertDialog dialog =
                getWifiAlertDialogBuilder("wifi_aware_pairing_keypad_dialog")
                        .setTitle(getWifiString("wifi_aware_pairing_title"))
                        .setView(textEntryView)
                        .setPositiveButton(
                                getWifiString("accept"),
                                (dialogPositive, which) -> {
                                    String passphrase =
                                            passphraseEditText != null
                                                    ? passphraseEditText.getText().toString()
                                                    : "";
                                    if (mIsVerboseLoggingEnabled) {
                                        Log.v(
                                                TAG,
                                                "Aware Pairing Keypad Passphrase Dialog id="
                                                        + dialogId
                                                        + " accepted");
                                    }
                                    WifiAwareManager awareManager =
                                            mContext.getSystemService(WifiAwareManager.class);
                                    if (awareManager != null) {
                                        awareManager.initiateNanPairingSetupRequestInternal(
                                                clientId,
                                                sessionId,
                                                new PeerHandle(peerId),
                                                passphrase,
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
                                                "Aware Pairing Keypad Passphrase Dialog id="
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
                                                // Use dummy passphrase to trigger failure.
                                                "INVALID_PASSPHRASE",
                                                pairingAlias,
                                                cipherSuite);
                                    }
                                })
                        .setOnCancelListener(
                                (dialogCancel) -> {
                                    if (mIsVerboseLoggingEnabled) {
                                        Log.v(
                                                TAG,
                                                "Aware Pairing Keypad Passphrase Dialog id="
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
                                                // Use dummy passphrase to trigger failure.
                                                "INVALID_PASSPHRASE",
                                                pairingAlias,
                                                cipherSuite);
                                    }
                                })
                        .create();

        if (passphraseEditText != null) {
            passphraseEditText.addTextChangedListener(
                    new TextWatcher() {
                        @Override
                        public void beforeTextChanged(
                                CharSequence s, int start, int count, int after) {}

                        @Override
                        public void onTextChanged(
                                CharSequence s, int start, int before, int count) {}

                        @Override
                        public void afterTextChanged(Editable s) {
                            Button positiveButton =
                                    dialog.getButton(DialogInterface.BUTTON_POSITIVE);
                            if (positiveButton != null) {
                                positiveButton.setEnabled(s.length() >= 8);
                            }
                        }
                    });
        }

        dialog.getWindow()
                .setSoftInputMode(
                        WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE
                                | WindowManager.LayoutParams.SOFT_INPUT_ADJUST_PAN);
        dialog.setOnShowListener(
                dialogShow -> {
                    if (passphraseEditText != null) {
                        if (mContext.getResources().getConfiguration().orientation
                                        == Configuration.ORIENTATION_PORTRAIT
                                || (mContext.getResources().getConfiguration().screenLayout
                                                & Configuration.SCREENLAYOUT_SIZE_MASK)
                                        >= Configuration.SCREENLAYOUT_SIZE_LARGE) {
                            passphraseEditText.requestFocus();
                            passphraseEditText.setSelection(passphraseEditText.getText().length());
                        }
                        Button positiveButton = dialog.getButton(DialogInterface.BUTTON_POSITIVE);
                        if (positiveButton != null) {
                            positiveButton.setEnabled(passphraseEditText.length() >= 8);
                        }
                    }
                });
        return dialog;
    }

    /**
     * Creates a display dialog for Wi-Fi Aware Pairing.
     */
    public @NonNull AlertDialog createAwarePairingDisplayDialog(
            final int dialogId,
            final String displayPin,
            final String peerPairingAlias) {
        final View textEntryView =
                getWifiLayoutInflater()
                        .inflate(getWifiLayoutId("wifi_aware_pairing_display_dialog"), null);

        TextView instructionsView =
                textEntryView.findViewById(getWifiViewId("pairing_instructions"));
        if (instructionsView != null) {
            if (!TextUtils.isEmpty(peerPairingAlias)) {
                instructionsView.setText(
                        getWifiString("wifi_aware_display_pin_instructions_peer",
                                peerPairingAlias));
            } else {
                instructionsView.setText(getWifiString("wifi_aware_display_pin_instructions"));
            }
        }

        TextView pinView = textEntryView.findViewById(getWifiViewId("wifi_aware_display_pin"));
        if (pinView != null) {
            pinView.setText(displayPin);
        }

        AlertDialog dialog =
                getWifiAlertDialogBuilder("wifi_aware_pairing_display_dialog")
                        .setTitle(getWifiString("wifi_aware_pairing_title"))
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
