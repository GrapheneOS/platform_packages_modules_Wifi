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
 *. See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.android.server.wifi.aware;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.any;
import static org.mockito.Mockito.anyBoolean;
import static org.mockito.Mockito.anyInt;
import static org.mockito.Mockito.anyLong;
import static org.mockito.Mockito.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.eq;
import static org.mockito.Mockito.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.nullable;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.net.wifi.aware.AwarePairingConfig;
import android.net.wifi.aware.Characteristics;
import android.net.wifi.aware.WifiAwareManager;
import android.net.wifi.util.HexEncoding;
import android.os.Build;
import android.os.Message;

import androidx.test.filters.SmallTest;

import com.android.dx.mockito.inline.extended.ExtendedMockito;
import com.android.dx.mockito.inline.extended.StaticMockitoSession;
import com.android.server.wifi.WifiBaseTest;
import com.android.server.wifi.WifiDialogManager;
import com.android.server.wifi.WifiInjector;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.mockito.quality.Strictness;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/** Unit test for {@link WifiAwareAutoPairingManager} */
@SmallTest
public class WifiAwareAutoPairingManagerTest extends WifiBaseTest {
    public static final int TEST_PEER_ID = 100;
    private static final String TEST_PAIRING_ALIAS = "Android1234";
    private static final int TEST_UID = 2001;
    private static final String TEST_TAG = "TestAttributionTag";
    @Mock private WifiInjector mWifiInjectorMock;
    @Mock private WifiDialogManager mWifiDialogManagerMock;
    @Mock private WifiDialogManager.DialogHandle mDialogHandleMock;
    @Mock private WifiAwareAutoPairingManager.AutoPairingCallback mCallbackMock;
    @Mock private WifiAwareMetrics mWifiAwareMetricsMock;

    private StaticMockitoSession mSession;
    private WifiAwareAutoPairingManager mDut;
    private AwarePairingConfig mConfigDisplay;
    private AwarePairingConfig mConfigKeypad;
    private byte[] mSelfSsi;
    private byte[] mPeerSsi;
    private Message mMsg;

    @Before
    public void setUp() throws Exception {
        MockitoAnnotations.initMocks(this);
        mSession = ExtendedMockito.mockitoSession()
                .strictness(Strictness.LENIENT)
                .mockStatic(WifiInjector.class)
                .startMocking();

        when(WifiInjector.getInstance()).thenReturn(mWifiInjectorMock);
        when(mWifiInjectorMock.getWifiDialogManager()).thenReturn(mWifiDialogManagerMock);
        when(mWifiDialogManagerMock.createAwarePairingDisplayDialog(
                 nullable(String.class), nullable(String.class)))
                .thenReturn(mDialogHandleMock);
        when(mWifiDialogManagerMock.createAwarePairingKeypadPinDialog(
                anyInt(), anyInt(), anyInt(), anyInt(), nullable(String.class),
                nullable(String.class)))
                .thenReturn(mDialogHandleMock);
        when(mWifiDialogManagerMock.createAwarePairingKeypadPassphraseDialog(
                anyInt(), anyInt(), anyInt(), anyInt(), nullable(String.class),
                nullable(String.class)))
                .thenReturn(mDialogHandleMock);

        mDut = new WifiAwareAutoPairingManager(mWifiAwareMetricsMock, TEST_UID);
        mMsg = Message.obtain();

        mConfigDisplay = new AwarePairingConfig.Builder()
                .setPairingSetupEnabled(true)
                .setBootstrappingMethods(AwarePairingConfig.PAIRING_BOOTSTRAPPING_PIN_CODE_DISPLAY
                        | AwarePairingConfig.PAIRING_BOOTSTRAPPING_PASSPHRASE_DISPLAY)
                .build();

        mConfigKeypad = new AwarePairingConfig.Builder()
                .setPairingSetupEnabled(true)
                .setBootstrappingMethods(AwarePairingConfig.PAIRING_BOOTSTRAPPING_PIN_CODE_KEYPAD
                        | AwarePairingConfig.PAIRING_BOOTSTRAPPING_PASSPHRASE_KEYPAD)
                .build();

        Map<String, String> map = new HashMap<>();
        map.put("pairingName", "Pixel-1234");
        mSelfSsi = WifiAwareManager.createTxtRecordTlvBuffer(map);
        map.put("pairingName", "Pixel-5678");
        mPeerSsi = WifiAwareManager.createTxtRecordTlvBuffer(map);
    }

    private void setupValidMatch() {
        mDut.setPairingConfig(mConfigKeypad);
        mDut.onMatch(TEST_PEER_ID, mConfigDisplay, mPeerSsi);
        mDut.setServiceSpecificInfo(mSelfSsi);
    }

    @After
    public void tearDown() throws Exception {
        mSession.finishMocking();
    }

    @Test
    public void testIsValidSsiForAutoPairing_nullSsi() {
        assertFalse(WifiAwareAutoPairingManager.isValidSsiForAutoPairing(null));
    }

    @Test
    public void testIsValidSsiForAutoPairing_invalidTlvBuffer() {
        byte[] invalidSsi = new byte[] {0, 1, 2, 3};
        assertFalse(WifiAwareAutoPairingManager.isValidSsiForAutoPairing(invalidSsi));
    }

    @Test
    public void testIsValidSsiForAutoPairing_validSsi() {
        assertTrue(WifiAwareAutoPairingManager.isValidSsiForAutoPairing(mSelfSsi));
    }

    @Test
    public void testIsValidSsiForAutoPairing_missingPairingName() {
        Map<String, String> map = new HashMap<>();
        byte[] ssi = WifiAwareManager.createTxtRecordTlvBuffer(map);
        assertFalse(WifiAwareAutoPairingManager.isValidSsiForAutoPairing(ssi));
    }

    @Test
    public void testGenerateSsiForAutoPairing_nullOriginalSsi() {
        byte[] ssi = WifiAwareAutoPairingManager.generateSsiForAutoPairing(null,
                TEST_PAIRING_ALIAS);
        Map<String, String> txtMap = WifiAwareManager.createTxtRecordMap(ssi);

        assertEquals(Build.MANUFACTURER, txtMap.get("vendorName"));
        assertEquals(Build.MODEL, txtMap.get("modelName"));
        assertEquals(TEST_PAIRING_ALIAS, txtMap.get("pairingName"));
        assertFalse(txtMap.containsKey(WifiAwareAutoPairingManager.KEY_ORIGINAL_SSI));
        assertTrue(txtMap.containsKey(WifiAwareAutoPairingManager.KEY_ORIGINAL_SSI_EMPTY));
    }

    @Test
    public void testGenerateSsiForAutoPairing_emptyOriginalSsi() {
        byte[] ssi = WifiAwareAutoPairingManager.generateSsiForAutoPairing(new byte[0],
                TEST_PAIRING_ALIAS);
        Map<String, String> txtMap = WifiAwareManager.createTxtRecordMap(ssi);

        assertEquals(Build.MANUFACTURER, txtMap.get("vendorName"));
        assertEquals(Build.MODEL, txtMap.get("modelName"));
        assertEquals(TEST_PAIRING_ALIAS, txtMap.get("pairingName"));
        assertFalse(txtMap.containsKey(WifiAwareAutoPairingManager.KEY_ORIGINAL_SSI));
        assertTrue(txtMap.containsKey(WifiAwareAutoPairingManager.KEY_ORIGINAL_SSI_EMPTY));
    }

    @Test
    public void testGenerateSsiForAutoPairing_withOriginalSsi() {
        byte[] originalSsi = new byte[]{0x01, 0x02, 0x03, (byte) 0xff};
        byte[] ssi = WifiAwareAutoPairingManager.generateSsiForAutoPairing(originalSsi,
                TEST_PAIRING_ALIAS);
        Map<String, String> txtMap = WifiAwareManager.createTxtRecordMap(ssi);

        assertEquals(Build.MANUFACTURER, txtMap.get("vendorName"));
        assertEquals(Build.MODEL, txtMap.get("modelName"));
        assertEquals(TEST_PAIRING_ALIAS, txtMap.get("pairingName"));
        String hexString = "010203FF";
        assertEquals(hexString, txtMap.get(WifiAwareAutoPairingManager.KEY_ORIGINAL_SSI));
        assertArrayEquals(originalSsi, HexEncoding.decode(hexString));
        assertFalse(txtMap.containsKey(WifiAwareAutoPairingManager.KEY_ORIGINAL_SSI_EMPTY));
    }

    @Test
    public void testSetGetPairingConfigAndSsi() {
        mDut.setPairingConfig(mConfigDisplay);
        assertEquals(mConfigDisplay, mDut.getPairingConfig());

        mDut.setServiceSpecificInfo(mSelfSsi);
        assertEquals(mSelfSsi, mDut.getServiceSpecificInfo());
    }

    @Test
    public void testOnMatchAndExpired() {
        mDut.onMatch(TEST_PEER_ID, mConfigDisplay, mPeerSsi);
        assertEquals(mConfigDisplay, mDut.getMatchedConfig(TEST_PEER_ID));
        assertEquals(mPeerSsi, mDut.getMatchedSsi(TEST_PEER_ID));

        mDut.onMatchExpired(TEST_PEER_ID);
        assertEquals(null, mDut.getMatchedConfig(TEST_PEER_ID));
        assertEquals(null, mDut.getMatchedSsi(TEST_PEER_ID));
    }

    @Test
    public void testStartAutoPairingAsPublisher_nullCallback() {
        assertFalse(mDut.startAutoPairingAsPublisher(TEST_PEER_ID, null, null));
    }

    @Test
    public void testStartAutoPairingAsPublisher_alreadyExists() {
        assertTrue(mDut.startAutoPairingAsPublisher(TEST_PEER_ID, mCallbackMock, mPeerSsi));
        assertFalse(mDut.startAutoPairingAsPublisher(TEST_PEER_ID, mCallbackMock, mPeerSsi));
        assertEquals(mPeerSsi, mDut.getMatchedSsi(TEST_PEER_ID));
    }

    @Test
    public void testStartAutoPairingAsSubscriber_nullCallback() {
        setupValidMatch();
        assertFalse(mDut.startAutoPairingAsSubscriber(1, 2, TEST_PEER_ID, mMsg, null));
    }

    @Test
    public void testStartAutoPairingAsSubscriber_alreadyExists() {
        setupValidMatch();
        assertTrue(mDut.startAutoPairingAsSubscriber(1, 2, TEST_PEER_ID, mMsg, mCallbackMock));
        assertFalse(mDut.startAutoPairingAsSubscriber(1, 2, TEST_PEER_ID, mMsg, mCallbackMock));
    }

    @Test
    public void testStartAutoPairingAsSubscriber_noMatchingMethod() {
        mDut.setPairingConfig(mConfigDisplay);
        mDut.onMatch(TEST_PEER_ID, mConfigDisplay, mPeerSsi);
        // Display to Display is incompatible (needs Keypad on one side)
        assertFalse(mDut.startAutoPairingAsSubscriber(1, 2, TEST_PEER_ID, mMsg, mCallbackMock));
        verify(mCallbackMock).sendMessage(mMsg);
        verify(mWifiAwareMetricsMock).recordAutoPairingSession(
                eq(false),
                eq(0),
                eq("Mismatching peer pairing config"),
                eq(TEST_UID),
                anyLong()
        );
    }

    @Test
    public void testStartAutoPairingAsSubscriber_successPincode() {
        setupValidMatch();
        assertTrue(mDut.startAutoPairingAsSubscriber(1, 2, TEST_PEER_ID, mMsg, mCallbackMock));
        // duplicate call is rejected, and is no-op
        assertFalse(mDut.startAutoPairingAsSubscriber(1, 2, TEST_PEER_ID, mMsg, mCallbackMock));
        verify(mCallbackMock).initiateBootStrappingSetupRequest(
                eq(1), eq(2), eq(TEST_PEER_ID),
                eq(AwarePairingConfig.PAIRING_BOOTSTRAPPING_PIN_CODE_KEYPAD),
                eq(0L), isNull(), eq(mSelfSsi));
    }

    @Test
    public void testStartAutoPairingAsSubscriber_successPassphrase() {
        mDut.setPairingConfig(mConfigKeypad);
        mDut.setServiceSpecificInfo(mSelfSsi);
        // Peer supports only passphrase display
        AwarePairingConfig peerConfig = new AwarePairingConfig.Builder()
                .setPairingSetupEnabled(true)
                .setBootstrappingMethods(
                        AwarePairingConfig.PAIRING_BOOTSTRAPPING_PASSPHRASE_DISPLAY)
                .build();
        mDut.onMatch(TEST_PEER_ID, peerConfig, mPeerSsi);
        assertTrue(mDut.startAutoPairingAsSubscriber(1, 2, TEST_PEER_ID, mMsg, mCallbackMock));
        verify(mCallbackMock).initiateBootStrappingSetupRequest(
                eq(1), eq(2), eq(TEST_PEER_ID),
                eq(AwarePairingConfig.PAIRING_BOOTSTRAPPING_PASSPHRASE_KEYPAD),
                eq(0L), isNull(), eq(mSelfSsi));
    }

    @Test
    public void testOnBootStrappingConfirmReceived_noSession() {
        assertFalse(mDut.onBootStrappingConfirmReceived(1, 2, TEST_PEER_ID, true,
                AwarePairingConfig.PAIRING_BOOTSTRAPPING_PIN_CODE_DISPLAY));
    }

    @Test
    public void testOnBootStrappingConfirmReceived_unexpectedState() {
        assertTrue(mDut.startAutoPairingAsPublisher(TEST_PEER_ID, mCallbackMock, mPeerSsi));
        // trigger confirm twice
        assertTrue(mDut.onBootStrappingConfirmReceived(1, 2, TEST_PEER_ID, true,
                AwarePairingConfig.PAIRING_BOOTSTRAPPING_PIN_CODE_DISPLAY));
        assertFalse(mDut.onBootStrappingConfirmReceived(1, 2, TEST_PEER_ID, true,
                AwarePairingConfig.PAIRING_BOOTSTRAPPING_PIN_CODE_DISPLAY));
        assertEquals(mPeerSsi, mDut.getMatchedSsi(TEST_PEER_ID));
    }

    @Test
    public void testOnBootStrappingConfirmReceived_failure() {
        setupValidMatch();
        assertTrue(mDut.startAutoPairingAsSubscriber(1, 2, TEST_PEER_ID, mMsg, mCallbackMock));
        assertFalse(mDut.onBootStrappingConfirmReceived(1, 2, TEST_PEER_ID, false,
                AwarePairingConfig.PAIRING_BOOTSTRAPPING_PIN_CODE_KEYPAD));
        verify(mCallbackMock).sendMessage(mMsg);
        verify(mWifiAwareMetricsMock).recordAutoPairingSession(
                eq(false),
                eq(AwarePairingConfig.PAIRING_BOOTSTRAPPING_PIN_CODE_KEYPAD),
                eq("Bootstrapping failed"),
                eq(TEST_UID),
                anyLong()
        );
    }

    @Test
    public void testOnBootStrappingConfirmReceived_nullDialogManager() {
        setupValidMatch();
        when(mWifiInjectorMock.getWifiDialogManager()).thenReturn(null);
        assertTrue(mDut.startAutoPairingAsSubscriber(1, 2, TEST_PEER_ID, mMsg, mCallbackMock));
        assertFalse(mDut.onBootStrappingConfirmReceived(1, 2, TEST_PEER_ID, true,
                AwarePairingConfig.PAIRING_BOOTSTRAPPING_PIN_CODE_KEYPAD));
        verify(mCallbackMock).sendMessage(mMsg);
        verify(mWifiAwareMetricsMock).recordAutoPairingSession(
                eq(false),
                eq(AwarePairingConfig.PAIRING_BOOTSTRAPPING_PIN_CODE_KEYPAD),
                eq("Failed to get WifiDialogManager"),
                eq(TEST_UID),
                anyLong()
        );
    }

    @Test
    public void testOnBootStrappingConfirmReceived_displayMethod_pin() {
        mDut.setServiceSpecificInfo(mSelfSsi);
        assertTrue(mDut.startAutoPairingAsPublisher(TEST_PEER_ID, mCallbackMock, mPeerSsi));
        assertEquals(mPeerSsi, mDut.getMatchedSsi(TEST_PEER_ID));
        assertTrue(mDut.onBootStrappingConfirmReceived(1, 2, TEST_PEER_ID, true,
                AwarePairingConfig.PAIRING_BOOTSTRAPPING_PIN_CODE_DISPLAY));

        // duplicate call is no-op and returns false
        assertFalse(mDut.onBootStrappingConfirmReceived(1, 2, TEST_PEER_ID, true,
                AwarePairingConfig.PAIRING_BOOTSTRAPPING_PASSPHRASE_DISPLAY));

        ArgumentCaptor<String> passwordCaptor = ArgumentCaptor.forClass(String.class);
        verify(mWifiDialogManagerMock).createAwarePairingDisplayDialog(passwordCaptor.capture(),
                eq("Pixel-5678"));
        verify(mDialogHandleMock).launchDialog();

        String password = passwordCaptor.getValue();
        assertNotNull(password);
        assertEquals(6, password.length());
        assertTrue(password.matches("^[0-9]+$"));
    }

    @Test
    public void testOnBootStrappingConfirmReceived_displayMethod_pin_foreignLocale() {
        Locale defaultLocale = Locale.getDefault();
        try {
            Locale.setDefault(new Locale("ar"));
            mDut.setServiceSpecificInfo(mSelfSsi);
            assertTrue(mDut.startAutoPairingAsPublisher(TEST_PEER_ID, mCallbackMock, mPeerSsi));
            assertEquals(mPeerSsi, mDut.getMatchedSsi(TEST_PEER_ID));
            assertTrue(mDut.onBootStrappingConfirmReceived(1, 2, TEST_PEER_ID, true,
                    AwarePairingConfig.PAIRING_BOOTSTRAPPING_PIN_CODE_DISPLAY));

            ArgumentCaptor<String> passwordCaptor = ArgumentCaptor.forClass(String.class);
            verify(mWifiDialogManagerMock).createAwarePairingDisplayDialog(passwordCaptor.capture(),
                    eq("Pixel-5678"));
            verify(mDialogHandleMock).launchDialog();

            String password = passwordCaptor.getValue();
            assertNotNull(password);
            assertEquals(6, password.length());
            assertTrue(password.matches("^[0-9]+$"));
        } finally {
            Locale.setDefault(defaultLocale);
        }
    }

    @Test
    public void testOnBootStrappingConfirmReceived_displayMethod_passphrase() {
        mDut.setServiceSpecificInfo(mSelfSsi);
        assertTrue(mDut.startAutoPairingAsPublisher(TEST_PEER_ID, mCallbackMock, mPeerSsi));
        assertEquals(mPeerSsi, mDut.getMatchedSsi(TEST_PEER_ID));
        assertTrue(mDut.onBootStrappingConfirmReceived(1, 2, TEST_PEER_ID, true,
                AwarePairingConfig.PAIRING_BOOTSTRAPPING_PASSPHRASE_DISPLAY));

        // duplicate call is no-op and returns false
        assertFalse(mDut.onBootStrappingConfirmReceived(1, 2, TEST_PEER_ID, true,
                AwarePairingConfig.PAIRING_BOOTSTRAPPING_PIN_CODE_DISPLAY));

        ArgumentCaptor<String> passwordCaptor = ArgumentCaptor.forClass(String.class);
        verify(mWifiDialogManagerMock).createAwarePairingDisplayDialog(passwordCaptor.capture(),
                eq("Pixel-5678"));
        verify(mDialogHandleMock).launchDialog();

        String password = passwordCaptor.getValue();
        assertNotNull(password);
        assertEquals(8, password.length());
        assertTrue(password.matches("^[a-z0-9]+$"));
    }

    @Test
    public void testOnBootStrappingConfirmReceived_displayMethod_nullSsi() {
        mDut.setServiceSpecificInfo(mSelfSsi);
        assertTrue(mDut.startAutoPairingAsPublisher(TEST_PEER_ID, mCallbackMock, null));
        assertEquals(null, mDut.getMatchedSsi(TEST_PEER_ID));
        assertTrue(mDut.onBootStrappingConfirmReceived(1, 2, TEST_PEER_ID, true,
                AwarePairingConfig.PAIRING_BOOTSTRAPPING_PIN_CODE_DISPLAY));

        verify(mWifiDialogManagerMock).createAwarePairingDisplayDialog(anyString(),
                isNull());
        verify(mDialogHandleMock).launchDialog();
    }

    @Test
    public void testOnBootStrappingConfirmReceived_displayMethod_invalidSsi() {
        mDut.setServiceSpecificInfo(mSelfSsi);
        byte[] invalidSsi = new byte[] {0, 1, 2, 3};
        assertTrue(mDut.startAutoPairingAsPublisher(TEST_PEER_ID, mCallbackMock, invalidSsi));
        assertEquals(invalidSsi, mDut.getMatchedSsi(TEST_PEER_ID));
        assertTrue(mDut.onBootStrappingConfirmReceived(1, 2, TEST_PEER_ID, true,
                AwarePairingConfig.PAIRING_BOOTSTRAPPING_PIN_CODE_DISPLAY));

        verify(mWifiDialogManagerMock).createAwarePairingDisplayDialog(anyString(),
                isNull());
        verify(mDialogHandleMock).launchDialog();
    }

    @Test
    public void testOnBootStrappingConfirmReceived_keypadMethod_pin() {
        setupValidMatch();
        assertTrue(mDut.startAutoPairingAsSubscriber(1, 2, TEST_PEER_ID, mMsg, mCallbackMock));
        assertTrue(mDut.onBootStrappingConfirmReceived(1, 2, TEST_PEER_ID, true,
                AwarePairingConfig.PAIRING_BOOTSTRAPPING_PIN_CODE_KEYPAD));
        // duplicate call is no-op and returns false
        assertFalse(mDut.onBootStrappingConfirmReceived(1, 2, TEST_PEER_ID, true,
                AwarePairingConfig.PAIRING_BOOTSTRAPPING_PASSPHRASE_KEYPAD));

        verify(mWifiDialogManagerMock).createAwarePairingKeypadPinDialog(
                eq(1), eq(2), eq(TEST_PEER_ID), anyInt(), eq("Pixel-1234"), eq("Pixel-5678"));
        verify(mDialogHandleMock).launchDialog();
    }

    @Test
    public void testOnBootStrappingConfirmReceived_keypadMethod_passphrase() {
        setupValidMatch();
        assertTrue(mDut.startAutoPairingAsSubscriber(1, 2, TEST_PEER_ID, mMsg, mCallbackMock));
        assertTrue(mDut.onBootStrappingConfirmReceived(1, 2, TEST_PEER_ID, true,
                AwarePairingConfig.PAIRING_BOOTSTRAPPING_PASSPHRASE_KEYPAD));
        // duplicate call is no-op and returns false
        assertFalse(mDut.onBootStrappingConfirmReceived(1, 2, TEST_PEER_ID, true,
                AwarePairingConfig.PAIRING_BOOTSTRAPPING_PIN_CODE_KEYPAD));

        verify(mWifiDialogManagerMock).createAwarePairingKeypadPassphraseDialog(
                eq(1), eq(2), eq(TEST_PEER_ID), anyInt(), eq("Pixel-1234"), eq("Pixel-5678"));
        verify(mDialogHandleMock).launchDialog();
    }

    @Test
    public void testOnBootStrappingConfirmReceived_unknownMethod() {
        setupValidMatch();
        assertTrue(mDut.startAutoPairingAsSubscriber(1, 2, TEST_PEER_ID, mMsg, mCallbackMock));
        assertFalse(mDut.onBootStrappingConfirmReceived(1, 2, TEST_PEER_ID, true, 9999));
        verify(mCallbackMock).sendMessage(mMsg);
        verify(mWifiAwareMetricsMock).recordAutoPairingSession(
                eq(false),
                eq(9999),
                eq("Unsupported bootstrapping method"),
                eq(TEST_UID),
                anyLong()
        );
    }

    @Test
    public void testOnPairingRequestReceived_noSession() {
        assertFalse(mDut.onPairingRequestReceived(1, 2, TEST_PEER_ID, 1234));
    }

    @Test
    public void testOnPairingRequestReceived_unexpectedState() {
        assertTrue(mDut.startAutoPairingAsPublisher(TEST_PEER_ID, mCallbackMock, mPeerSsi));
        assertFalse(mDut.onPairingRequestReceived(1, 2, TEST_PEER_ID, 1234));
    }

    @Test
    public void testOnPairingRequestReceived_success() {
        mDut.setServiceSpecificInfo(mSelfSsi);
        assertTrue(mDut.startAutoPairingAsPublisher(TEST_PEER_ID, mCallbackMock, mPeerSsi));
        assertTrue(mDut.onBootStrappingConfirmReceived(1, 2, TEST_PEER_ID, true,
                AwarePairingConfig.PAIRING_BOOTSTRAPPING_PIN_CODE_DISPLAY));

        assertTrue(mDut.onPairingRequestReceived(1, 2, TEST_PEER_ID, 1234));
        verify(mCallbackMock).responseNanPairingSetupRequest(
                eq(1), eq(2), eq(TEST_PEER_ID), eq(1234), anyString(), eq("Pixel-1234"), eq(true),
                anyInt());
    }

    @Test
    public void testOnPairingConfirmReceived_noSession() {
        assertFalse(mDut.onPairingConfirmReceived(TEST_PEER_ID, true));
    }

    @Test
    public void testOnPairingConfirmReceived_unexpectedState() {
        assertTrue(mDut.startAutoPairingAsPublisher(TEST_PEER_ID, mCallbackMock, mPeerSsi));
        assertFalse(mDut.onPairingConfirmReceived(TEST_PEER_ID, true));
    }

    @Test
    public void testOnPairingConfirmReceived_success_publisher() {
        mDut.setServiceSpecificInfo(mSelfSsi);
        assertTrue(mDut.startAutoPairingAsPublisher(TEST_PEER_ID, mCallbackMock, mPeerSsi));
        assertTrue(mDut.onBootStrappingConfirmReceived(1, 2, TEST_PEER_ID, true,
                AwarePairingConfig.PAIRING_BOOTSTRAPPING_PIN_CODE_DISPLAY));
        assertTrue(mDut.onPairingRequestReceived(1, 2, TEST_PEER_ID, 1234));
        verify(mCallbackMock).responseNanPairingSetupRequest(
                eq(1), eq(2), eq(TEST_PEER_ID), eq(1234), anyString(), eq("Pixel-1234"), eq(true),
                anyInt());
        assertTrue(mDut.onPairingConfirmReceived(TEST_PEER_ID, true));
        verify(mDialogHandleMock).dismissDialog();
        verify(mCallbackMock, never()).sendMessage(any());
        verify(mWifiAwareMetricsMock).recordAutoPairingSession(
                eq(true),
                eq(AwarePairingConfig.PAIRING_BOOTSTRAPPING_PIN_CODE_DISPLAY),
                eq("Pairing successful"),
                eq(TEST_UID),
                anyLong()
        );
    }

    @Test
    public void testOnPairingConfirmReceived_failure_publisher() {
        mDut.setServiceSpecificInfo(mSelfSsi);
        assertTrue(mDut.startAutoPairingAsPublisher(TEST_PEER_ID, mCallbackMock, mPeerSsi));
        assertTrue(mDut.onBootStrappingConfirmReceived(1, 2, TEST_PEER_ID, true,
                AwarePairingConfig.PAIRING_BOOTSTRAPPING_PIN_CODE_DISPLAY));
        assertTrue(mDut.onPairingRequestReceived(1, 2, TEST_PEER_ID, 1234));
        verify(mCallbackMock).responseNanPairingSetupRequest(
                eq(1), eq(2), eq(TEST_PEER_ID), eq(1234), anyString(), eq("Pixel-1234"), eq(true),
                anyInt());
        assertFalse(mDut.onPairingConfirmReceived(TEST_PEER_ID, false));
        verify(mDialogHandleMock).dismissDialog();
        verify(mCallbackMock, never()).sendMessage(any());
        verify(mWifiAwareMetricsMock).recordAutoPairingSession(
                eq(true),
                eq(AwarePairingConfig.PAIRING_BOOTSTRAPPING_PIN_CODE_DISPLAY),
                eq("Pairing failed"),
                eq(TEST_UID),
                anyLong()
        );
    }

    @Test
    public void testOnPairingConfirmReceived_success_subscriber() {
        setupValidMatch();
        assertTrue(mDut.startAutoPairingAsSubscriber(1, 2, TEST_PEER_ID, mMsg, mCallbackMock));
        assertTrue(mDut.onBootStrappingConfirmReceived(1, 2, TEST_PEER_ID, true,
                AwarePairingConfig.PAIRING_BOOTSTRAPPING_PIN_CODE_KEYPAD));

        assertTrue(mDut.onPairingConfirmReceived(TEST_PEER_ID, true));
        verify(mDialogHandleMock).dismissDialog();
        verify(mCallbackMock).sendMessage(mMsg);
        verify(mWifiAwareMetricsMock).recordAutoPairingSession(
                eq(false),
                eq(AwarePairingConfig.PAIRING_BOOTSTRAPPING_PIN_CODE_KEYPAD),
                eq("Pairing successful"),
                eq(TEST_UID),
                anyLong()
        );
    }

    @Test
    public void testOnPairingConfirmReceived_failure_subscriber() {
        setupValidMatch();
        assertTrue(mDut.startAutoPairingAsSubscriber(1, 2, TEST_PEER_ID, mMsg, mCallbackMock));
        assertTrue(mDut.onBootStrappingConfirmReceived(1, 2, TEST_PEER_ID, true,
                AwarePairingConfig.PAIRING_BOOTSTRAPPING_PIN_CODE_KEYPAD));

        assertFalse(mDut.onPairingConfirmReceived(TEST_PEER_ID, false));
        verify(mDialogHandleMock).dismissDialog();
        verify(mCallbackMock).sendMessage(mMsg);
        verify(mWifiAwareMetricsMock).recordAutoPairingSession(
                eq(false),
                eq(AwarePairingConfig.PAIRING_BOOTSTRAPPING_PIN_CODE_KEYPAD),
                eq("Pairing failed"),
                eq(TEST_UID),
                anyLong()
        );
    }

    @Test
    public void testTerminate() {
        mDut.setPairingConfig(mConfigDisplay);
        mDut.setServiceSpecificInfo(mSelfSsi);
        mDut.onMatch(TEST_PEER_ID, mConfigDisplay, mPeerSsi);
        mDut.startAutoPairingAsPublisher(TEST_PEER_ID, mCallbackMock, mPeerSsi);
        assertTrue(mDut.onBootStrappingConfirmReceived(1, 2, TEST_PEER_ID, true,
                AwarePairingConfig.PAIRING_BOOTSTRAPPING_PIN_CODE_DISPLAY));

        mDut.terminate();

        assertEquals(null, mDut.getPairingConfig());
        assertEquals(null, mDut.getServiceSpecificInfo());
        assertEquals(null, mDut.getAutoPairingSession(TEST_PEER_ID));
        verify(mDialogHandleMock).dismissDialog();
        verify(mWifiAwareMetricsMock).recordAutoPairingSession(
                eq(true),
                eq(AwarePairingConfig.PAIRING_BOOTSTRAPPING_PIN_CODE_DISPLAY),
                eq("Discovery session terminated"),
                eq(TEST_UID),
                anyLong()
        );

        java.io.StringWriter sw = new java.io.StringWriter();
        java.io.PrintWriter pw = new java.io.PrintWriter(sw);
        mDut.dump(null, pw, null);
        assertTrue(sw.toString().contains("Discovery session terminated"));
    }

    @Test
    public void testDump() {
        mDut.setPairingConfig(mConfigDisplay);
        mDut.setServiceSpecificInfo(mSelfSsi);
        mDut.onMatch(TEST_PEER_ID, mConfigDisplay, mPeerSsi);
        mDut.startAutoPairingAsPublisher(TEST_PEER_ID, mCallbackMock, mPeerSsi);

        java.io.StringWriter sw = new java.io.StringWriter();
        java.io.PrintWriter pw = new java.io.PrintWriter(sw);
        mDut.dump(null, pw, null);
        assertTrue(sw.toString().contains("WifiAwareAutoPairingManager:"));
        assertTrue(sw.toString().contains("mSelfSsi:"));
    }


}
