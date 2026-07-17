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

import static org.junit.Assert.assertNotNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.app.AlertDialog;
import android.content.Context;
import android.content.DialogInterface;
import android.content.res.Configuration;
import android.content.res.Resources;
import android.net.wifi.WifiContext;
import android.net.wifi.aware.PeerHandle;
import android.net.wifi.aware.WifiAwareManager;
import android.text.SpannableStringBuilder;
import android.text.TextWatcher;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.Button;
import android.widget.EditText;
import android.widget.TextView;

import androidx.test.ext.junit.runners.AndroidJUnit4;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

@RunWith(AndroidJUnit4.class)
public class WifiDialogBuilderTest {

    @Mock Context mContext;
    @Mock WifiContext mWifiContext;
    @Mock LayoutInflater mLayoutInflater;
    @Mock View mView;
    @Mock ViewGroup mViewGroup;
    @Mock EditText mEditText;
    @Mock Resources mResources;
    @Mock WifiAwareManager mWifiAwareManager;
    @Mock AlertDialog.Builder mMockBuilder;
    @Mock AlertDialog mAlertDialog;
    @Mock Window mWindow;
    @Mock TextView mInstructionsView;
    @Mock View mBoxesContainer;
    @Mock TextView mBox1;
    @Mock TextView mBox2;
    @Mock TextView mBox3;
    @Mock TextView mBox4;
    @Mock TextView mBox5;
    @Mock TextView mBox6;
    @Mock Button mPositiveButton;
    @Mock TextView mPinView;

    private WifiDialogBuilder mBuilder;

    private final int mInfoId = 1001;
    private final int mWifiAwarePinInputId = 1002;
    private final int mEnterPinSectionId = 1003;
    private final int mPairingInstructionsId = 1004;
    private final int mBoxesContainerId = 1005;
    private final int mBox1Id = 1006;
    private final int mBox2Id = 1007;
    private final int mBox3Id = 1008;
    private final int mBox4Id = 1009;
    private final int mBox5Id = 1010;
    private final int mBox6Id = 1011;
    private final int mWifiAwareDisplayPinId = 1012;
    private final int mWifiAwarePassphraseInputId = 1013;

    @Before
    public void setUp() throws Exception {
        MockitoAnnotations.initMocks(this);

        // Stub layout inflater
        when(mLayoutInflater.inflate(anyInt(), any())).thenReturn(mView);
        when(mLayoutInflater.inflate(anyInt(), any(), anyBoolean())).thenReturn(mView);
        when(mLayoutInflater.cloneInContext(any())).thenReturn(mLayoutInflater);

        // Stub findViewById for views in layout
        when(mView.findViewById(eq(mInfoId))).thenReturn(mViewGroup);
        when(mView.findViewById(eq(mWifiAwarePinInputId))).thenReturn(mEditText);
        when(mView.findViewById(eq(mWifiAwarePassphraseInputId))).thenReturn(mEditText);
        when(mView.findViewById(eq(mEnterPinSectionId))).thenReturn(mView);
        when(mView.findViewById(eq(mPairingInstructionsId))).thenReturn(mInstructionsView);
        when(mView.findViewById(eq(mBoxesContainerId))).thenReturn(mBoxesContainer);
        when(mView.findViewById(eq(mBox1Id))).thenReturn(mBox1);
        when(mView.findViewById(eq(mBox2Id))).thenReturn(mBox2);
        when(mView.findViewById(eq(mBox3Id))).thenReturn(mBox3);
        when(mView.findViewById(eq(mBox4Id))).thenReturn(mBox4);
        when(mView.findViewById(eq(mBox5Id))).thenReturn(mBox5);
        when(mView.findViewById(eq(mBox6Id))).thenReturn(mBox6);
        when(mView.findViewById(eq(mWifiAwareDisplayPinId))).thenReturn(mPinView);
        when(mView.findViewById(eq("name_id".hashCode()))).thenReturn(mock(TextView.class));
        when(mView.findViewById(eq("value_id".hashCode()))).thenReturn(mock(TextView.class));

        // Stub custom resource wrapper IDs
        when(mWifiContext.getResources()).thenReturn(mResources);
        when(mWifiContext.getWifiOverlayApkPkgName()).thenReturn("com.android.wifi.dialog");
        when(mResources.getIdentifier(anyString(), anyString(),
                    anyString())).thenAnswer(invocation -> {
            String name = invocation.getArgument(0);
            String type = invocation.getArgument(1);
            if ("info".equals(name)) return mInfoId;
            if ("wifi_aware_pin_input".equals(name)) return mWifiAwarePinInputId;
            if ("wifi_aware_passphrase_input".equals(name)) return mWifiAwarePassphraseInputId;
            if ("enter_pin_section".equals(name)) return mEnterPinSectionId;
            if ("pairing_instructions".equals(name)) return mPairingInstructionsId;
            if ("boxes_container".equals(name)) return mBoxesContainerId;
            if ("box1".equals(name)) return mBox1Id;
            if ("box2".equals(name)) return mBox2Id;
            if ("box3".equals(name)) return mBox3Id;
            if ("box4".equals(name)) return mBox4Id;
            if ("box5".equals(name)) return mBox5Id;
            if ("box6".equals(name)) return mBox6Id;
            if ("wifi_aware_display_pin".equals(name)) return mWifiAwareDisplayPinId;
            return (name + "_" + type).hashCode();
        });
        when(mResources.getText(anyInt())).thenReturn("Wi-Fi Aware Pairing");
        when(mContext.getResources()).thenReturn(mResources);
        Configuration config = new Configuration();
        config.orientation = Configuration.ORIENTATION_PORTRAIT;
        when(mResources.getConfiguration()).thenReturn(config);

        // Stub getString to return the resource name for verification
        when(mResources.getString(anyInt())).thenAnswer(invocation -> {
            int id = invocation.getArgument(0);
            return "string_" + id;
        });
        when(mResources.getString(anyInt(), any())).thenAnswer(invocation -> {
            int id = invocation.getArgument(0);
            Object arg = invocation.getArgument(1);
            return "string_" + id + "_" + arg;
        });

        // Mock framework services
        when(mContext.getSystemServiceName(WifiAwareManager.class)).thenReturn(
            Context.WIFI_AWARE_SERVICE);
        when(mContext.getSystemService(Context.WIFI_AWARE_SERVICE)).thenReturn(mWifiAwareManager);

        // Mock dialog builder parameters
        when(mMockBuilder.setTitle(any())).thenReturn(mMockBuilder);
        when(mMockBuilder.setView(any())).thenReturn(mMockBuilder);
        when(mMockBuilder.setPositiveButton(any(), any())).thenReturn(mMockBuilder);
        when(mMockBuilder.setNegativeButton(any(), any())).thenReturn(mMockBuilder);
        when(mMockBuilder.setOnCancelListener(any())).thenReturn(mMockBuilder);
        when(mMockBuilder.create()).thenReturn(mAlertDialog);
        when(mAlertDialog.getWindow()).thenReturn(mWindow);
        when(mAlertDialog.getButton(anyInt())).thenReturn(mPositiveButton);

        // Instantiate WifiDialogBuilder as spy and stub getWifiAlertDialogBuilder
        mBuilder = spy(new WifiDialogBuilder(mContext, mWifiContext, mLayoutInflater, true));
        doReturn(mMockBuilder).when(mBuilder).getWifiAlertDialogBuilder(anyString());
    }

    @Test
    public void testCreateAwarePairingKeypadPinDialog_Accept() throws Exception {
        int stringId = "wifi_aware_keypad_pin_instructions_peer_string".hashCode();
        when(mResources.getString(eq(stringId), any())).thenAnswer(invocation -> {
            Object arg = invocation.getArgument(1);
            return "Enter PIN on " + arg;
        });
        when(mEditText.getText()).thenReturn(new SpannableStringBuilder("123456"));
        when(mEditText.length()).thenReturn(6);

        AlertDialog dialog = mBuilder.createAwarePairingKeypadPinDialog(
                1, 10, 20, 30, 1, "my_alias", "peer_alias");

        assertNotNull(dialog);
        verify(mInstructionsView).setText("Enter PIN on peer_alias");

        // Capture positive button click listener
        ArgumentCaptor<DialogInterface.OnClickListener> listenerCaptor =
                ArgumentCaptor.forClass(DialogInterface.OnClickListener.class);
        verify(mMockBuilder).setPositiveButton(any(), listenerCaptor.capture());

        // Trigger positive button click
        listenerCaptor.getValue().onClick(mAlertDialog, DialogInterface.BUTTON_POSITIVE);

        // Verify API is triggered with correct arguments
        verify(mWifiAwareManager).initiateNanPairingSetupRequestInternal(
                eq(10),
                eq(20),
                eq(new PeerHandle(30)),
                eq("123456"),
                eq("my_alias"),
                eq(1)
        );
    }

    @Test
    public void testCreateAwarePairingKeypadPinDialog_Decline() throws Exception {
        when(mEditText.getText()).thenReturn(new SpannableStringBuilder(""));
        when(mEditText.length()).thenReturn(0);

        AlertDialog dialog = mBuilder.createAwarePairingKeypadPinDialog(
                1, 10, 20, 30, 1, "my_alias", "peer_alias");

        assertNotNull(dialog);

        // Capture negative button click listener
        ArgumentCaptor<DialogInterface.OnClickListener> listenerCaptor =
                ArgumentCaptor.forClass(DialogInterface.OnClickListener.class);
        verify(mMockBuilder).setNegativeButton(any(), listenerCaptor.capture());

        // Trigger negative button click (Decline)
        listenerCaptor.getValue().onClick(mAlertDialog, DialogInterface.BUTTON_NEGATIVE);

        // Verify API is triggered with fallback PIN
        verify(mWifiAwareManager).initiateNanPairingSetupRequestInternal(
                eq(10),
                eq(20),
                eq(new PeerHandle(30)),
                eq("INVALID_PASSPHRASE"),
                eq("my_alias"),
                eq(1)
        );
    }

    @Test
    public void testCreateAwarePairingKeypadPinDialog_NoPeerAlias() throws Exception {
        int stringId = "wifi_aware_keypad_pin_instructions_string".hashCode();
        when(mResources.getString(eq(stringId))).thenReturn("Enter PIN");
        when(mEditText.getText()).thenReturn(new SpannableStringBuilder(""));
        when(mEditText.length()).thenReturn(0);

        AlertDialog dialog = mBuilder.createAwarePairingKeypadPinDialog(
                1, 10, 20, 30, 1, "my_alias", "");

        assertNotNull(dialog);
        verify(mInstructionsView).setText("Enter PIN");
    }

    @Test
    public void testCreateAwarePairingKeypadPinDialog_TextWatcher() throws Exception {
        when(mEditText.getText()).thenReturn(new SpannableStringBuilder(""));
        when(mEditText.length()).thenReturn(0);

        AlertDialog dialog = mBuilder.createAwarePairingKeypadPinDialog(
                1, 10, 20, 30, 1, "my_alias", "peer_alias");

        assertNotNull(dialog);

        // Capture TextWatcher
        ArgumentCaptor<TextWatcher> textWatcherCaptor =
                ArgumentCaptor.forClass(TextWatcher.class);
        verify(mEditText).addTextChangedListener(textWatcherCaptor.capture());
        TextWatcher textWatcher = textWatcherCaptor.getValue();

        // Capture positive button from dialog show listener
        ArgumentCaptor<DialogInterface.OnShowListener> showListenerCaptor =
                ArgumentCaptor.forClass(DialogInterface.OnShowListener.class);
        verify(mAlertDialog).setOnShowListener(showListenerCaptor.capture());

        // Trigger show to initialize positive button
        showListenerCaptor.getValue().onShow(mAlertDialog);

        // Verify initial state of positive button (disabled because length is 0)
        verify(mPositiveButton).setEnabled(false);

        // Simulate typing 3 characters
        SpannableStringBuilder ssb = new SpannableStringBuilder("123");
        textWatcher.afterTextChanged(ssb);

        // Verify boxes updated
        verify(mBox1).setText("1");
        verify(mBox2).setText("2");
        verify(mBox3).setText("3");
        verify(mBox4).setText("");
        verify(mBox5).setText("");
        verify(mBox6).setText("");

        // Verify positive button still disabled
        verify(mPositiveButton, times(2)).setEnabled(false);

        // Simulate typing 6 characters
        ssb = new SpannableStringBuilder("123456");
        textWatcher.afterTextChanged(ssb);

        // Verify boxes updated
        verify(mBox4).setText("4");
        verify(mBox5).setText("5");
        verify(mBox6).setText("6");

        // Verify positive button enabled
        verify(mPositiveButton).setEnabled(true);
    }

    @Test
    public void testCreateAwarePairingKeypadPassphraseDialog_Accept() throws Exception {
        int stringId = "wifi_aware_keypad_passphrase_instructions_peer_string".hashCode();
        when(mResources.getString(eq(stringId), any())).thenAnswer(invocation -> {
            Object arg = invocation.getArgument(1);
            return "Enter Passphrase on " + arg;
        });
        when(mEditText.getText()).thenReturn(new SpannableStringBuilder("password123"));
        when(mEditText.length()).thenReturn(11);

        AlertDialog dialog = mBuilder.createAwarePairingKeypadPassphraseDialog(
                1, 10, 20, 30, 1, "my_alias", "peer_alias");

        assertNotNull(dialog);
        verify(mInstructionsView).setText("Enter Passphrase on peer_alias");

        // Capture positive button click listener
        ArgumentCaptor<DialogInterface.OnClickListener> listenerCaptor =
                ArgumentCaptor.forClass(DialogInterface.OnClickListener.class);
        verify(mMockBuilder).setPositiveButton(any(), listenerCaptor.capture());

        // Trigger positive button click
        listenerCaptor.getValue().onClick(mAlertDialog, DialogInterface.BUTTON_POSITIVE);

        // Verify API is triggered with correct arguments
        verify(mWifiAwareManager).initiateNanPairingSetupRequestInternal(
                eq(10),
                eq(20),
                eq(new PeerHandle(30)),
                eq("password123"),
                eq("my_alias"),
                eq(1)
        );
    }

    @Test
    public void testCreateAwarePairingKeypadPassphraseDialog_Decline() throws Exception {
        when(mEditText.getText()).thenReturn(new SpannableStringBuilder(""));
        when(mEditText.length()).thenReturn(0);

        AlertDialog dialog = mBuilder.createAwarePairingKeypadPassphraseDialog(
                1, 10, 20, 30, 1, "my_alias", "peer_alias");

        assertNotNull(dialog);

        // Capture negative button click listener
        ArgumentCaptor<DialogInterface.OnClickListener> listenerCaptor =
                ArgumentCaptor.forClass(DialogInterface.OnClickListener.class);
        verify(mMockBuilder).setNegativeButton(any(), listenerCaptor.capture());

        // Trigger negative button click (Decline)
        listenerCaptor.getValue().onClick(mAlertDialog, DialogInterface.BUTTON_NEGATIVE);

        // Verify API is triggered with fallback Passphrase (8 chars)
        verify(mWifiAwareManager).initiateNanPairingSetupRequestInternal(
                eq(10),
                eq(20),
                eq(new PeerHandle(30)),
                eq("INVALID_PASSPHRASE"),
                eq("my_alias"),
                eq(1)
        );
    }

    @Test
    public void testCreateAwarePairingKeypadPassphraseDialog_NoPeerAlias() throws Exception {
        int stringId = "wifi_aware_keypad_passphrase_instructions_string".hashCode();
        when(mResources.getString(eq(stringId))).thenReturn("Enter Passphrase");
        when(mEditText.getText()).thenReturn(new SpannableStringBuilder(""));
        when(mEditText.length()).thenReturn(0);

        AlertDialog dialog = mBuilder.createAwarePairingKeypadPassphraseDialog(
                1, 10, 20, 30, 1, "my_alias", "");

        assertNotNull(dialog);
        verify(mInstructionsView).setText("Enter Passphrase");
    }

    @Test
    public void testCreateAwarePairingKeypadPassphraseDialog_TextWatcher() throws Exception {
        when(mEditText.getText()).thenReturn(new SpannableStringBuilder(""));
        when(mEditText.length()).thenReturn(0);

        AlertDialog dialog = mBuilder.createAwarePairingKeypadPassphraseDialog(
                1, 10, 20, 30, 1, "my_alias", "peer_alias");

        assertNotNull(dialog);

        // Capture TextWatcher
        ArgumentCaptor<TextWatcher> textWatcherCaptor =
                ArgumentCaptor.forClass(TextWatcher.class);
        verify(mEditText).addTextChangedListener(textWatcherCaptor.capture());
        TextWatcher textWatcher = textWatcherCaptor.getValue();

        // Capture positive button from dialog show listener
        ArgumentCaptor<DialogInterface.OnShowListener> showListenerCaptor =
                ArgumentCaptor.forClass(DialogInterface.OnShowListener.class);
        verify(mAlertDialog).setOnShowListener(showListenerCaptor.capture());

        // Trigger show to initialize positive button
        showListenerCaptor.getValue().onShow(mAlertDialog);

        // Verify initial state of positive button (disabled because length is 0)
        verify(mPositiveButton).setEnabled(false);

        // Simulate typing 7 characters (still disabled, needs >= 8)
        SpannableStringBuilder ssb = new SpannableStringBuilder("1234567");
        textWatcher.afterTextChanged(ssb);
        verify(mPositiveButton, times(2)).setEnabled(false);

        // Simulate typing 8 characters (should be enabled)
        ssb = new SpannableStringBuilder("12345678");
        textWatcher.afterTextChanged(ssb);
        verify(mPositiveButton).setEnabled(true);
    }

    @Test
    public void testCreateAwarePairingDisplayDialog_WithPeerAlias() throws Exception {
        int peerInstructionsId = "wifi_aware_display_pin_instructions_peer_string".hashCode();
        when(mResources.getString(eq(peerInstructionsId), eq("peer_alias")))
                .thenReturn("Formatted Instructions with Peer");

        AlertDialog dialog = mBuilder.createAwarePairingDisplayDialog(1, "123456", "peer_alias");

        assertNotNull(dialog);
        verify(mMockBuilder).setView(mView);
        verify(mMockBuilder).create();
        verify(mInstructionsView).setText("Formatted Instructions with Peer");
    }

    @Test
    public void testCreateAwarePairingDisplayDialog_WithEmptyPeerAlias() throws Exception {
        int normalInstructionsId = "wifi_aware_display_pin_instructions_string".hashCode();
        when(mResources.getString(eq(normalInstructionsId))).thenReturn("Normal Instructions");

        AlertDialog dialog = mBuilder.createAwarePairingDisplayDialog(1, "123456", "");

        assertNotNull(dialog);
        verify(mMockBuilder).setView(mView);
        verify(mMockBuilder).create();
        verify(mInstructionsView).setText("Normal Instructions");
    }

    @Test
    public void testCreateAwarePairingDisplayDialog_WithNullPeerAlias() throws Exception {
        int titleId = "wifi_aware_pairing_title_string".hashCode();
        when(mResources.getString(eq(titleId))).thenReturn("Title");
        int normalInstructionsId = "wifi_aware_display_pin_instructions_string".hashCode();
        when(mResources.getString(eq(normalInstructionsId))).thenReturn("Normal Instructions");

        AlertDialog dialog = mBuilder.createAwarePairingDisplayDialog(1, "123456", null);

        assertNotNull(dialog);
        verify(mPinView).setText("123456");
        verify(mMockBuilder).setTitle("Title");
        verify(mMockBuilder).setView(mView);
        verify(mMockBuilder).create();
        verify(mInstructionsView).setText("Normal Instructions");
    }
}
