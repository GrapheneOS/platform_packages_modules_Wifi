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
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.app.AlertDialog;
import android.content.Context;
import android.content.DialogInterface;
import android.content.res.Resources;
import android.net.wifi.WifiContext;
import android.net.wifi.aware.PeerHandle;
import android.net.wifi.aware.WifiAwareManager;
import android.text.SpannableStringBuilder;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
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

    private WifiDialogBuilder mBuilder;

    private final int mInfoId = 1001;
    private final int mWpsPinId = 1002;
    private final int mEnterPinSectionId = 1003;

    @Before
    public void setUp() throws Exception {
        MockitoAnnotations.initMocks(this);

        // Stub layout inflater
        when(mLayoutInflater.inflate(anyInt(), any())).thenReturn(mView);
        when(mLayoutInflater.inflate(anyInt(), any(), anyBoolean())).thenReturn(mView);
        when(mLayoutInflater.cloneInContext(any())).thenReturn(mLayoutInflater);
        when(mView.findViewById(eq(mInfoId))).thenReturn(mViewGroup);
        when(mView.findViewById(eq(mWpsPinId))).thenReturn(mEditText);
        when(mView.findViewById(eq(mEnterPinSectionId))).thenReturn(mView);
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
            if ("wifi_p2p_wps_pin".equals(name)) return mWpsPinId;
            if ("enter_pin_section".equals(name)) return mEnterPinSectionId;
            return (name + "_" + type).hashCode();
        });
        when(mResources.getText(anyInt())).thenReturn("Wi-Fi Aware Pairing");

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

        // Instantiate WifiDialogBuilder as spy and stub getWifiAlertDialogBuilder
        mBuilder = spy(new WifiDialogBuilder(mContext, mWifiContext, mLayoutInflater, true));
        doReturn(mMockBuilder).when(mBuilder).getWifiAlertDialogBuilder(anyString());
    }

    @Test
    public void testCreateAwarePairingKeypadDialog_Accept() throws Exception {
        when(mEditText.getText()).thenReturn(new SpannableStringBuilder("123456"));

        AlertDialog dialog = mBuilder.createAwarePairingKeypadDialog(
                1, 10, 20, 30, 1, "my_alias", "peer_alias");

        assertNotNull(dialog);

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
    public void testCreateAwarePairingKeypadDialog_Decline() throws Exception {
        AlertDialog dialog = mBuilder.createAwarePairingKeypadDialog(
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
                eq("000000"),
                eq("my_alias"),
                eq(1)
        );
    }

    @Test
    public void testCreateAwarePairingDisplayDialog() throws Exception {
        AlertDialog dialog = mBuilder.createAwarePairingDisplayDialog(1, "123456");

        assertNotNull(dialog);
        verify(mMockBuilder).setView(mView);
        verify(mMockBuilder).create();
    }
}
