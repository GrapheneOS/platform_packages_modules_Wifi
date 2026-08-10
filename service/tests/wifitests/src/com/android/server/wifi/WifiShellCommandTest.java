/*
 * Copyright (C) 2020 The Android Open Source Project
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

import static android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET;
import static android.net.NetworkCapabilities.NET_CAPABILITY_OEM_PAID;
import static android.net.NetworkCapabilities.NET_CAPABILITY_OEM_PRIVATE;
import static android.net.NetworkCapabilities.NET_CAPABILITY_TRUSTED;
import static android.net.NetworkCapabilities.TRANSPORT_WIFI;
import static android.net.wifi.WifiManager.ACTION_REMOVE_SUGGESTION_DISCONNECT;
import static android.net.wifi.WifiManager.ROAMING_MODE_AGGRESSIVE;
import static android.net.wifi.WifiManager.ROAMING_MODE_NONE;
import static android.net.wifi.WifiManager.ROAMING_MODE_NORMAL;
import static android.net.wifi.WifiManager.WIFI_STATE_ENABLED;

import static com.android.server.wifi.WifiShellCommand.SHELL_PACKAGE_NAME;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assume.assumeFalse;
import static org.junit.Assume.assumeTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.validateMockitoUsage;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import android.content.pm.PackageManager;
import android.net.ConnectivityDiagnosticsManager;
import android.net.ConnectivityManager;
import android.net.MacAddress;
import android.net.NetworkRequest;
import android.net.TetheringManager;
import android.net.TetheringManager.TetheringRequest;
import android.net.wifi.ILocalOnlyDisconnectionStatusListener;
import android.net.wifi.ScanResult;
import android.net.wifi.SoftApConfiguration;
import android.net.wifi.SupplicantState;
import android.net.wifi.WifiAvailableChannel;
import android.net.wifi.WifiConfiguration;
import android.net.wifi.WifiContext;
import android.net.wifi.WifiInfo;
import android.net.wifi.WifiNetworkSpecifier;
import android.net.wifi.WifiNetworkSuggestion;
import android.net.wifi.WifiScanner;
import android.net.wifi.WifiSsid;
import android.net.wifi.util.HexEncoding;
import android.net.wifi.util.WifiResourceCache;
import android.os.Binder;
import android.os.Bundle;
import android.os.Handler;
import android.os.PatternMatcher;
import android.os.Process;
import android.os.test.TestLooper;

import androidx.test.filters.SmallTest;

import com.android.modules.utils.ParceledListSlice;
import com.android.modules.utils.build.SdkLevel;
import com.android.server.wifi.coex.CoexManager;
import com.android.server.wifi.nl80211.DeviceWiphyCapabilities;
import com.android.server.wifi.nl80211.NativeScanResult;
import com.android.server.wifi.nl80211.Nl80211Native;
import com.android.server.wifi.nl80211.Nl80211Utils;
import com.android.server.wifi.nl80211.PnoNetwork;
import com.android.server.wifi.nl80211.PnoSettings;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

import java.io.FileDescriptor;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;

/**
 * Unit tests for {@link com.android.server.wifi.WifiShellCommand}.
 */
@SmallTest
public class WifiShellCommandTest extends WifiBaseTest {
    private static final String TEST_PACKAGE = "com.android.test";

    @Mock WifiInjector mWifiInjector;
    @Mock ActiveModeWarden mActiveModeWarden;
    @Mock ClientModeManager mPrimaryClientModeManager;
    @Mock WifiLockManager mWifiLockManager;
    @Mock WifiNetworkSuggestionsManager mWifiNetworkSuggestionsManager;
    @Mock WifiConfigManager mWifiConfigManager;
    @Mock WifiNative mWifiNative;
    @Mock CoexManager mCoexManager;
    @Mock HostapdHal mHostapdHal;
    @Mock WifiCountryCode mWifiCountryCode;
    @Mock WifiLastResortWatchdog mWifiLastResortWatchdog;
    @Mock WifiServiceImpl mWifiService;
    @Mock WifiContext mContext;
    @Mock ConnectivityManager mConnectivityManager;
    @Mock ConnectivityDiagnosticsManager mConnectivityDiagnosticsManager;
    @Mock TetheringManager mTetheringManager;
    @Mock WifiCarrierInfoManager mWifiCarrierInfoManager;
    @Mock WifiNetworkFactory mWifiNetworkFactory;
    @Mock WifiGlobals mWifiGlobals;
    @Mock ScanRequestProxy mScanRequestProxy;
    @Mock WifiDiagnostics mWifiDiagnostics;
    @Mock DeviceConfigFacade mDeviceConfig;
    @Mock WifiDialogManager mWifiDialogManager;
    @Mock WifiDialogManager.SimpleDialogBuilder mDialogBuilder;
    @Mock WifiDialogManager.DialogHandle mDialogHandle;
    @Mock WifiDialogManager.DialogHandle mLegacyDialogHandle;
    @Mock WifiScanner mWifiScanner;
    @Mock Nl80211Native mNl80211Native;
    @Mock WifiResourceCache mWifiResourceCache;
    @Mock PackageManager mPackageManager;
    WifiShellCommand mWifiShellCommand;
    TestLooper mLooper;

    @Before
    public void setUp() throws Exception {
        MockitoAnnotations.initMocks(this);
        mLooper = new TestLooper();

        when(mWifiInjector.getActiveModeWarden()).thenReturn(mActiveModeWarden);
        when(mActiveModeWarden.getPrimaryClientModeManager()).thenReturn(mPrimaryClientModeManager);
        when(mActiveModeWarden.getClientModeManagers())
                .thenReturn(Arrays.asList(mPrimaryClientModeManager));
        when(mWifiInjector.getWifiLockManager()).thenReturn(mWifiLockManager);
        when(mWifiInjector.getWifiNetworkSuggestionsManager())
                .thenReturn(mWifiNetworkSuggestionsManager);
        when(mWifiInjector.getWifiConfigManager()).thenReturn(mWifiConfigManager);
        when(mWifiInjector.getHostapdHal()).thenReturn(mHostapdHal);
        when(mWifiInjector.getWifiNative()).thenReturn(mWifiNative);
        when(mWifiInjector.getCoexManager()).thenReturn(mCoexManager);
        when(mWifiInjector.getWifiCountryCode()).thenReturn(mWifiCountryCode);
        when(mWifiInjector.getWifiLastResortWatchdog()).thenReturn(mWifiLastResortWatchdog);
        when(mWifiInjector.getWifiCarrierInfoManager()).thenReturn(mWifiCarrierInfoManager);
        when(mWifiInjector.getWifiNetworkFactory()).thenReturn(mWifiNetworkFactory);
        when(mWifiInjector.getScanRequestProxy()).thenReturn(mScanRequestProxy);
        when(mContext.getSystemService(ConnectivityManager.class)).thenReturn(mConnectivityManager);
        when(mContext.getSystemService(ConnectivityDiagnosticsManager.class))
                .thenReturn(mConnectivityDiagnosticsManager);
        when(mContext.getSystemService(TetheringManager.class)).thenReturn(mTetheringManager);
        when(mWifiInjector.getWifiDiagnostics()).thenReturn(mWifiDiagnostics);
        when(mWifiInjector.getDeviceConfigFacade()).thenReturn(mDeviceConfig);
        when(mWifiInjector.getWifiDialogManager()).thenReturn(mWifiDialogManager);
        when(mWifiInjector.getNl80211Native()).thenReturn(mNl80211Native);
        when(mWifiDialogManager.createSimpleDialogBuilder()).thenReturn(mDialogBuilder);
        when(mWifiDialogManager.createLegacySimpleDialogWithUrl(any(), any(), any(), anyInt(),
                anyInt(), any(), any(), any(), any(), any())).thenReturn(mLegacyDialogHandle);
        when(mDialogBuilder.build()).thenReturn(mDialogHandle);
        when(mDialogBuilder.setTitle(any())).thenReturn(mDialogBuilder);
        when(mDialogBuilder.setMessage(any())).thenReturn(mDialogBuilder);
        when(mDialogBuilder.setMessageUrl(any(), anyInt(), anyInt())).thenReturn(mDialogBuilder);
        when(mDialogBuilder.setPositiveButtonText(any())).thenReturn(mDialogBuilder);
        when(mDialogBuilder.setNegativeButtonText(any())).thenReturn(mDialogBuilder);
        when(mDialogBuilder.setNeutralButtonText(any())).thenReturn(mDialogBuilder);
        when(mDialogBuilder.setPositiveButtonId(any())).thenReturn(mDialogBuilder);
        when(mDialogBuilder.setCallback(any(), any())).thenReturn(mDialogBuilder);
        when(mContext.getSystemService(WifiScanner.class)).thenReturn(mWifiScanner);
        when(mContext.getResourceCache()).thenReturn(mWifiResourceCache);
        when(mContext.getPackageManager()).thenReturn(mPackageManager);
        when(mPackageManager.hasSystemFeature(anyString())).thenReturn(true);
        when(mScanRequestProxy.getScanResults()).thenReturn(new ArrayList<>());

        mWifiShellCommand = new WifiShellCommand(mWifiInjector, mWifiService, mContext,
                mWifiGlobals, new WifiThreadRunner(new Handler(mLooper.getLooper())));

        // by default emulate shell uid.
        BinderUtil.setUid(Process.SHELL_UID);
    }

    @After
    public void tearDown() throws Exception {
        validateMockitoUsage();
    }

    @Test
    public void testGetWiphyInfo_success() {
        BinderUtil.setUid(Process.ROOT_UID);
        Nl80211Utils.WiphyInfo wiphyInfo = mock(Nl80211Utils.WiphyInfo.class);
        when(mNl80211Native.getWiphyInfo(0)).thenReturn(wiphyInfo);

        assertEquals(0, mWifiShellCommand.exec(
                new Binder(), new FileDescriptor(), new FileDescriptor(), new FileDescriptor(),
                new String[]{"get-wiphy-info", "0"}));
        verify(mNl80211Native).getWiphyInfo(0);
    }

    @Test
    public void testGetWiphyInfo_failure() {
        BinderUtil.setUid(Process.ROOT_UID);
        when(mNl80211Native.getWiphyInfo(0)).thenReturn(null);

        assertEquals(-1, mWifiShellCommand.exec(
                new Binder(), new FileDescriptor(), new FileDescriptor(), new FileDescriptor(),
                new String[]{"get-wiphy-info", "0"}));
        verify(mNl80211Native).getWiphyInfo(0);
    }

    @Test
    public void testSetIpReachDisconnect() {
        mWifiShellCommand.exec(
                new Binder(), new FileDescriptor(), new FileDescriptor(), new FileDescriptor(),
                new String[]{"set-ipreach-disconnect", "enabled"});
        verify(mWifiGlobals).setIpReachabilityDisconnectEnabled(true);

        mWifiShellCommand.exec(
                new Binder(), new FileDescriptor(), new FileDescriptor(), new FileDescriptor(),
                new String[]{"set-ipreach-disconnect", "disabled"});
        verify(mWifiGlobals).setIpReachabilityDisconnectEnabled(false);

        // invalid arg
        mWifiShellCommand.exec(
                new Binder(), new FileDescriptor(), new FileDescriptor(), new FileDescriptor(),
                new String[]{"set-ipreach-disconnect", "yes"});
        verifyNoMoreInteractions(mWifiGlobals);
        assertFalse(mWifiShellCommand.getErrPrintWriter().toString().isEmpty());
    }

    @Test
    public void testGetIpReachDisconnect() {
        when(mWifiGlobals.getIpReachabilityDisconnectEnabled()).thenReturn(true);
        mWifiShellCommand.exec(
                new Binder(), new FileDescriptor(), new FileDescriptor(), new FileDescriptor(),
                new String[]{"get-ipreach-disconnect"});
        verify(mWifiGlobals).getIpReachabilityDisconnectEnabled();

        when(mWifiGlobals.getIpReachabilityDisconnectEnabled()).thenReturn(false);
        mWifiShellCommand.exec(
                new Binder(), new FileDescriptor(), new FileDescriptor(), new FileDescriptor(),
                new String[]{"get-ipreach-disconnect"});
        verify(mWifiGlobals, times(2)).getIpReachabilityDisconnectEnabled();
    }

    @Test
    public void testSetPollRssiIntervalMsecs() {
        // not allowed for unrooted shell.
        mWifiShellCommand.exec(
                new Binder(), new FileDescriptor(), new FileDescriptor(), new FileDescriptor(),
                new String[]{"set-poll-rssi-interval-msecs", "5"});
        verify(mPrimaryClientModeManager, never()).setLinkLayerStatsPollingInterval(anyInt());
        assertFalse(mWifiShellCommand.getErrPrintWriter().toString().isEmpty());

        BinderUtil.setUid(Process.ROOT_UID);

        mWifiShellCommand.exec(
                new Binder(), new FileDescriptor(), new FileDescriptor(), new FileDescriptor(),
                new String[]{"set-poll-rssi-interval-msecs", "5"});
        verify(mPrimaryClientModeManager).setLinkLayerStatsPollingInterval(5);

        // invalid arg
        mWifiShellCommand.exec(
                new Binder(), new FileDescriptor(), new FileDescriptor(), new FileDescriptor(),
                new String[]{"set-poll-rssi-interval-msecs", "0"});
        verifyNoMoreInteractions(mWifiGlobals);
        verifyNoMoreInteractions(mPrimaryClientModeManager);
        assertFalse(mWifiShellCommand.getErrPrintWriter().toString().isEmpty());

        mWifiShellCommand.exec(
                new Binder(), new FileDescriptor(), new FileDescriptor(), new FileDescriptor(),
                new String[]{"set-poll-rssi-interval-msecs", "4", "8"});
        verify(mWifiGlobals).setPollRssiShortIntervalMillis(4);
        verify(mWifiGlobals).setPollRssiLongIntervalMillis(8);
        verify(mWifiGlobals).setPollRssiIntervalMillis(4);
        verify(mPrimaryClientModeManager).setLinkLayerStatsPollingInterval(0);

        // invalid arg
        mWifiShellCommand.exec(
                new Binder(), new FileDescriptor(), new FileDescriptor(), new FileDescriptor(),
                new String[]{"set-poll-rssi-interval-msecs", "8", "4"});
        verifyNoMoreInteractions(mWifiGlobals);
        verifyNoMoreInteractions(mPrimaryClientModeManager);
        assertFalse(mWifiShellCommand.getErrPrintWriter().toString().isEmpty());

        // invalid arg
        mWifiShellCommand.exec(
                new Binder(), new FileDescriptor(), new FileDescriptor(), new FileDescriptor(),
                new String[]{"set-poll-rssi-interval-msecs", "4", "8", "12"});
        verifyNoMoreInteractions(mWifiGlobals);
        verifyNoMoreInteractions(mPrimaryClientModeManager);
        assertFalse(mWifiShellCommand.getErrPrintWriter().toString().isEmpty());
    }

    @Test
    public void testGetPollRssiIntervalMsecs() {
        // not allowed for unrooted shell.
        mWifiShellCommand.exec(
                new Binder(), new FileDescriptor(), new FileDescriptor(), new FileDescriptor(),
                new String[]{"get-poll-rssi-interval-msecs"});
        verify(mWifiGlobals, never()).getPollRssiIntervalMillis();
        assertFalse(mWifiShellCommand.getErrPrintWriter().toString().isEmpty());

        BinderUtil.setUid(Process.ROOT_UID);

        when(mWifiGlobals.getPollRssiIntervalMillis()).thenReturn(5);
        mWifiShellCommand.exec(
                new Binder(), new FileDescriptor(), new FileDescriptor(), new FileDescriptor(),
                new String[]{"get-poll-rssi-interval-msecs"});
        verify(mWifiGlobals).getPollRssiIntervalMillis();
    }

    @Test
    public void testForceHiPerfMode() {
        // not allowed for unrooted shell.
        mWifiShellCommand.exec(
                new Binder(), new FileDescriptor(), new FileDescriptor(), new FileDescriptor(),
                new String[]{"force-hi-perf-mode", "enabled"});
        verify(mWifiLockManager, never()).forceHiPerfMode(anyBoolean());
        assertFalse(mWifiShellCommand.getErrPrintWriter().toString().isEmpty());

        BinderUtil.setUid(Process.ROOT_UID);

        mWifiShellCommand.exec(
                new Binder(), new FileDescriptor(), new FileDescriptor(), new FileDescriptor(),
                new String[]{"force-hi-perf-mode", "enabled"});
        verify(mWifiLockManager).forceHiPerfMode(true);

        mWifiShellCommand.exec(
                new Binder(), new FileDescriptor(), new FileDescriptor(), new FileDescriptor(),
                new String[]{"force-hi-perf-mode", "disabled"});
        verify(mWifiLockManager).forceHiPerfMode(false);
    }

    @Test
    public void testAddFakeScans() {
        // not allowed for unrooted shell.
        mWifiShellCommand.exec(new Binder(), new FileDescriptor(), new FileDescriptor(),
                new FileDescriptor(),
                new String[]{"add-fake-scan", "ssid", "80:01:02:03:04:05", "\"[ESS]\"", "2412",
                        "-55"});
        verify(mWifiNative, never()).addFakeScanDetail(any());
        assertFalse(mWifiShellCommand.getErrPrintWriter().toString().isEmpty());

        BinderUtil.setUid(Process.ROOT_UID);
        String ssid = "ssid";
        String bssid = "80:01:02:03:04:05";
        String capabilities = "\"[ESS]\"";
        String freq = "2412";
        String dbm = "-55";
        mWifiShellCommand.exec(new Binder(), new FileDescriptor(), new FileDescriptor(),
                new FileDescriptor(),
                new String[]{"add-fake-scan", ssid, bssid, capabilities, freq, dbm});

        ArgumentCaptor<ScanDetail> scanDetailCaptor = ArgumentCaptor.forClass(ScanDetail.class);
        verify(mWifiNative).addFakeScanDetail(scanDetailCaptor.capture());
        ScanDetail sd = scanDetailCaptor.getValue();
        assertEquals(capabilities, sd.getScanResult().capabilities);
        assertEquals(ssid, sd.getSSID());
        assertEquals(bssid, sd.getBSSIDString());
        assertEquals(2412, sd.getScanResult().frequency);
        assertEquals(-55, sd.getScanResult().level);

        // Test with "hello world" SSID encoded in hexadecimal UTF-8
        String hexSsid = "68656c6c6f20776f726c64";
        mWifiShellCommand.exec(new Binder(), new FileDescriptor(), new FileDescriptor(),
                new FileDescriptor(),
                new String[]{"add-fake-scan", "-x", hexSsid, bssid, capabilities, freq, dbm});
        verify(mWifiNative, times(2)).addFakeScanDetail(scanDetailCaptor.capture());
        sd = scanDetailCaptor.getValue();
        assertEquals("hello world", sd.getScanResult().SSID);
    }

    @Test
    public void testForceLowLatencyMode() {
        // not allowed for unrooted shell.
        mWifiShellCommand.exec(
                new Binder(), new FileDescriptor(), new FileDescriptor(), new FileDescriptor(),
                new String[]{"force-low-latency-mode", "enabled"});
        verify(mWifiLockManager, never()).forceLowLatencyMode(anyBoolean());
        assertFalse(mWifiShellCommand.getErrPrintWriter().toString().isEmpty());

        BinderUtil.setUid(Process.ROOT_UID);

        mWifiShellCommand.exec(
                new Binder(), new FileDescriptor(), new FileDescriptor(), new FileDescriptor(),
                new String[]{"force-low-latency-mode", "enabled"});
        verify(mWifiLockManager).forceLowLatencyMode(true);

        mWifiShellCommand.exec(
                new Binder(), new FileDescriptor(), new FileDescriptor(), new FileDescriptor(),
                new String[]{"force-low-latency-mode", "disabled"});
        verify(mWifiLockManager).forceLowLatencyMode(false);
    }

    @Test
    public void testNetworkSuggestionsSetUserApproved() {
        // not allowed for unrooted shell.
        mWifiShellCommand.exec(
                new Binder(), new FileDescriptor(), new FileDescriptor(), new FileDescriptor(),
                new String[]{"network-suggestions-set-user-approved", TEST_PACKAGE, "yes"});
        mLooper.dispatchAll();
        verify(mWifiNetworkSuggestionsManager, never()).setHasUserApprovedForApp(
                anyBoolean(), anyInt(), anyString());
        assertFalse(mWifiShellCommand.getErrPrintWriter().toString().isEmpty());

        BinderUtil.setUid(Process.ROOT_UID);

        mWifiShellCommand.exec(
                new Binder(), new FileDescriptor(), new FileDescriptor(), new FileDescriptor(),
                new String[]{"network-suggestions-set-user-approved", TEST_PACKAGE, "yes"});
        mLooper.dispatchAll();
        verify(mWifiNetworkSuggestionsManager).setHasUserApprovedForApp(
                eq(true), anyInt(), eq(TEST_PACKAGE));

        mWifiShellCommand.exec(
                new Binder(), new FileDescriptor(), new FileDescriptor(), new FileDescriptor(),
                new String[]{"network-suggestions-set-user-approved", TEST_PACKAGE, "no"});
        mLooper.dispatchAll();
        verify(mWifiNetworkSuggestionsManager).setHasUserApprovedForApp(
                eq(false), anyInt(), eq(TEST_PACKAGE));
    }

    @Test
    public void testNetworkSuggestionsHasUserApproved() {
        // not allowed for unrooted shell.
        mWifiShellCommand.exec(
                new Binder(), new FileDescriptor(), new FileDescriptor(), new FileDescriptor(),
                new String[]{"network-suggestions-has-user-approved", TEST_PACKAGE});
        verify(mWifiNetworkSuggestionsManager, never()).hasUserApprovedForApp(anyString());
        assertFalse(mWifiShellCommand.getErrPrintWriter().toString().isEmpty());

        BinderUtil.setUid(Process.ROOT_UID);

        when(mWifiNetworkSuggestionsManager.hasUserApprovedForApp(TEST_PACKAGE))
                .thenReturn(true);
        mWifiShellCommand.exec(
                new Binder(), new FileDescriptor(), new FileDescriptor(), new FileDescriptor(),
                new String[]{"network-suggestions-has-user-approved", TEST_PACKAGE});
        verify(mWifiNetworkSuggestionsManager).hasUserApprovedForApp(TEST_PACKAGE);

        when(mWifiNetworkSuggestionsManager.hasUserApprovedForApp(TEST_PACKAGE))
                .thenReturn(false);
        mWifiShellCommand.exec(
                new Binder(), new FileDescriptor(), new FileDescriptor(), new FileDescriptor(),
                new String[]{"network-suggestions-has-user-approved", TEST_PACKAGE});
        verify(mWifiNetworkSuggestionsManager, times(2)).hasUserApprovedForApp(TEST_PACKAGE);
    }

    @Test
    public void testImsiProtectionExemptionsSetUserApproved() {
        // not allowed for unrooted shell.
        mWifiShellCommand.exec(
                new Binder(), new FileDescriptor(), new FileDescriptor(), new FileDescriptor(),
                new String[]{"imsi-protection-exemption-set-user-approved-for-carrier", "5",
                        "yes"});
        verify(mWifiCarrierInfoManager, never()).setHasUserApprovedImsiPrivacyExemptionForCarrier(
                anyBoolean(), anyInt());
        assertFalse(mWifiShellCommand.getErrPrintWriter().toString().isEmpty());

        BinderUtil.setUid(Process.ROOT_UID);

        mWifiShellCommand.exec(
                new Binder(), new FileDescriptor(), new FileDescriptor(), new FileDescriptor(),
                new String[]{"imsi-protection-exemption-set-user-approved-for-carrier", "5",
                        "yes"});
        verify(mWifiCarrierInfoManager).setHasUserApprovedImsiPrivacyExemptionForCarrier(
                true, 5);

        mWifiShellCommand.exec(
                new Binder(), new FileDescriptor(), new FileDescriptor(), new FileDescriptor(),
                new String[]{"imsi-protection-exemption-set-user-approved-for-carrier", "5",
                        "no"});
        verify(mWifiCarrierInfoManager).setHasUserApprovedImsiPrivacyExemptionForCarrier(
                false, 5);
    }

    @Test
    public void testImsiProtectionExemptionsHasUserApproved() {
        // not allowed for unrooted shell.
        mWifiShellCommand.exec(
                new Binder(), new FileDescriptor(), new FileDescriptor(), new FileDescriptor(),
                new String[]{"imsi-protection-exemption-has-user-approved-for-carrier", "5"});
        verify(mWifiCarrierInfoManager, never()).hasUserApprovedImsiPrivacyExemptionForCarrier(
                anyInt());
        assertFalse(mWifiShellCommand.getErrPrintWriter().toString().isEmpty());

        BinderUtil.setUid(Process.ROOT_UID);

        when(mWifiCarrierInfoManager.hasUserApprovedImsiPrivacyExemptionForCarrier(5))
                .thenReturn(true);
        mWifiShellCommand.exec(
                new Binder(), new FileDescriptor(), new FileDescriptor(), new FileDescriptor(),
                new String[]{"imsi-protection-exemption-has-user-approved-for-carrier", "5"});
        verify(mWifiCarrierInfoManager).hasUserApprovedImsiPrivacyExemptionForCarrier(5);

        when(mWifiCarrierInfoManager.hasUserApprovedImsiPrivacyExemptionForCarrier(5))
                .thenReturn(false);
        mWifiShellCommand.exec(
                new Binder(), new FileDescriptor(), new FileDescriptor(), new FileDescriptor(),
                new String[]{"imsi-protection-exemption-has-user-approved-for-carrier", "5"});
        verify(mWifiCarrierInfoManager, times(2)).hasUserApprovedImsiPrivacyExemptionForCarrier(5);
    }

    @Test
    public void testNetworkRequestsSetUserApproved() {
        // not allowed for unrooted shell.
        mWifiShellCommand.exec(
                new Binder(), new FileDescriptor(), new FileDescriptor(), new FileDescriptor(),
                new String[]{"network-requests-set-user-approved", TEST_PACKAGE, "yes"});
        verify(mWifiNetworkFactory, never()).setUserApprovedApp(
                anyString(), anyBoolean());
        assertFalse(mWifiShellCommand.getErrPrintWriter().toString().isEmpty());

        BinderUtil.setUid(Process.ROOT_UID);

        mWifiShellCommand.exec(
                new Binder(), new FileDescriptor(), new FileDescriptor(), new FileDescriptor(),
                new String[]{"network-requests-set-user-approved", TEST_PACKAGE, "yes"});
        verify(mWifiNetworkFactory).setUserApprovedApp(TEST_PACKAGE, true);

        mWifiShellCommand.exec(
                new Binder(), new FileDescriptor(), new FileDescriptor(), new FileDescriptor(),
                new String[]{"network-requests-set-user-approved", TEST_PACKAGE, "no"});
        verify(mWifiNetworkFactory).setUserApprovedApp(TEST_PACKAGE, false);
    }

    @Test
    public void testNetworkRequestsHasUserApproved() {
        // not allowed for unrooted shell.
        mWifiShellCommand.exec(
                new Binder(), new FileDescriptor(), new FileDescriptor(), new FileDescriptor(),
                new String[]{"network-requests-has-user-approved", TEST_PACKAGE});
        verify(mWifiNetworkFactory, never()).hasUserApprovedApp(anyString());
        assertFalse(mWifiShellCommand.getErrPrintWriter().toString().isEmpty());

        BinderUtil.setUid(Process.ROOT_UID);

        when(mWifiNetworkFactory.hasUserApprovedApp(TEST_PACKAGE))
                .thenReturn(true);
        mWifiShellCommand.exec(
                new Binder(), new FileDescriptor(), new FileDescriptor(), new FileDescriptor(),
                new String[]{"network-requests-has-user-approved", TEST_PACKAGE});
        verify(mWifiNetworkFactory).hasUserApprovedApp(TEST_PACKAGE);

        when(mWifiNetworkFactory.hasUserApprovedApp(TEST_PACKAGE))
                .thenReturn(false);
        mWifiShellCommand.exec(
                new Binder(), new FileDescriptor(), new FileDescriptor(), new FileDescriptor(),
                new String[]{"network-requests-has-user-approved", TEST_PACKAGE});
        verify(mWifiNetworkFactory, times(2)).hasUserApprovedApp(TEST_PACKAGE);
    }

    @Test
    public void testSetCoexCellChannels() {
        assumeTrue(SdkLevel.isAtLeastS());
        mWifiShellCommand.exec(
                new Binder(), new FileDescriptor(), new FileDescriptor(), new FileDescriptor(),
                new String[]{"set-coex-cell-channels"});
        verify(mCoexManager, never()).setMockCellChannels(any());
        assertFalse(mWifiShellCommand.getErrPrintWriter().toString().isEmpty());

        BinderUtil.setUid(Process.ROOT_UID);

        // invalid arg
        mWifiShellCommand.exec(
                new Binder(), new FileDescriptor(), new FileDescriptor(), new FileDescriptor(),
                new String[]{"set-coex-cell-channel",
                        "invalid_band", "40", "2300_000", "2000", "2300000", "2000"});
        verify(mCoexManager, never()).setMockCellChannels(any());
        assertFalse(mWifiShellCommand.getErrPrintWriter().toString().isEmpty());

        // invalid arg
        mWifiShellCommand.exec(
                new Binder(), new FileDescriptor(), new FileDescriptor(), new FileDescriptor(),
                new String[]{"set-coex-cell-channels",
                        "invalid_band", "40", "-2300000", "2000", "2300000", "2000"});
        verify(mCoexManager, never()).setMockCellChannels(any());
        assertFalse(mWifiShellCommand.getErrPrintWriter().toString().isEmpty());

        mWifiShellCommand.exec(
                new Binder(), new FileDescriptor(), new FileDescriptor(), new FileDescriptor(),
                new String[]{"set-coex-cell-channels",
                        "lte", "40", "2300000", "2000", "2300000", "2000"});
        verify(mCoexManager, times(1)).setMockCellChannels(any());

        mWifiShellCommand.exec(
                new Binder(), new FileDescriptor(), new FileDescriptor(), new FileDescriptor(),
                new String[]{"set-coex-cell-channels",
                        "lte", "40", "2300000", "2000", "2300000", "2000",
                        "lte", "46", "5000000", "2000", "5000000", "2000",
                        "nr", "20", "700000", "2000", "700000", "2000"});
        verify(mCoexManager, times(2)).setMockCellChannels(any());

        mWifiShellCommand.exec(
                new Binder(), new FileDescriptor(), new FileDescriptor(), new FileDescriptor(),
                new String[]{"set-coex-cell-channels"});
        verify(mCoexManager, times(3)).setMockCellChannels(any());
    }

    @Test
    public void testResetCoexCellChannel() {
        assumeTrue(SdkLevel.isAtLeastS());
        mWifiShellCommand.exec(
                new Binder(), new FileDescriptor(), new FileDescriptor(), new FileDescriptor(),
                new String[]{"reset-coex-cell-channels"});
        verify(mCoexManager, never()).resetMockCellChannels();
        assertFalse(mWifiShellCommand.getErrPrintWriter().toString().isEmpty());

        BinderUtil.setUid(Process.ROOT_UID);

        mWifiShellCommand.exec(
                new Binder(), new FileDescriptor(), new FileDescriptor(), new FileDescriptor(),
                new String[]{"reset-coex-cell-channels"});
        verify(mCoexManager).resetMockCellChannels();
    }

    @Test
    public void testStartSoftAp() {
        BinderUtil.setUid(Process.ROOT_UID);
        mWifiShellCommand.exec(
                new Binder(), new FileDescriptor(), new FileDescriptor(), new FileDescriptor(),
                new String[]{"start-softap", "ap1", "wpa2", "xyzabc321", "-b", "5"});
        final SoftApConfiguration softApConfig;
        if (SdkLevel.isAtLeastB()) {
            ArgumentCaptor<TetheringRequest> requestCaptor =
                    ArgumentCaptor.forClass(TetheringRequest.class);
            verify(mTetheringManager).startTethering(requestCaptor.capture(), any(), any());
            softApConfig = requestCaptor.getValue().getSoftApConfiguration();
        } else {
            ArgumentCaptor<SoftApConfiguration> softApConfigurationCaptor = ArgumentCaptor.forClass(
                    SoftApConfiguration.class);
            verify(mWifiService).startTetheredHotspot(
                    softApConfigurationCaptor.capture(), eq(SHELL_PACKAGE_NAME));
            softApConfig = softApConfigurationCaptor.getValue();
        }

        assertEquals(SoftApConfiguration.BAND_5GHZ,
                softApConfig.getBand());
        assertEquals(SoftApConfiguration.SECURITY_TYPE_WPA2_PSK,
                softApConfig.getSecurityType());
        assertEquals("ap1", softApConfig.getWifiSsid().getUtf8Text());
        assertEquals("xyzabc321", softApConfig.getPassphrase());
    }

    @Test
    public void testStopSoftAp() {
        BinderUtil.setUid(Process.ROOT_UID);
        mWifiShellCommand.exec(
                new Binder(), new FileDescriptor(), new FileDescriptor(), new FileDescriptor(),
                new String[]{"stop-softap"});
        verify(mWifiService).stopSoftAp();
    }

    @Test
    public void testStartLohs() {
        BinderUtil.setUid(Process.ROOT_UID);
        mWifiShellCommand.exec(
                new Binder(), new FileDescriptor(), new FileDescriptor(), new FileDescriptor(),
                new String[]{"start-lohs", "ap1", "wpa2", "xyzabc321", "-b", "5"});
        ArgumentCaptor<SoftApConfiguration> softApConfigurationCaptor = ArgumentCaptor.forClass(
                SoftApConfiguration.class);
        verify(mWifiService).startLocalOnlyHotspot(any(), eq(SHELL_PACKAGE_NAME), any(),
                softApConfigurationCaptor.capture(), any(), eq(false));
        assertEquals(SoftApConfiguration.BAND_5GHZ,
                softApConfigurationCaptor.getValue().getBand());
        assertEquals(SoftApConfiguration.SECURITY_TYPE_WPA2_PSK,
                softApConfigurationCaptor.getValue().getSecurityType());
        assertEquals("ap1", softApConfigurationCaptor.getValue().getSsid());
        assertEquals("xyzabc321", softApConfigurationCaptor.getValue().getPassphrase());
    }

    @Test
    public void testStopLohs() {
        BinderUtil.setUid(Process.ROOT_UID);
        mWifiShellCommand.exec(
                new Binder(), new FileDescriptor(), new FileDescriptor(), new FileDescriptor(),
                new String[]{"stop-lohs"});
        verify(mWifiService).stopLocalOnlyHotspot();
    }

    @Test
    public void testSetScanAlwaysAvailable() {
        mWifiShellCommand.exec(
                new Binder(), new FileDescriptor(), new FileDescriptor(), new FileDescriptor(),
                new String[]{"set-scan-always-available", "enabled"});
        verify(mWifiService).setScanAlwaysAvailable(true, SHELL_PACKAGE_NAME);

        mWifiShellCommand.exec(
                new Binder(), new FileDescriptor(), new FileDescriptor(), new FileDescriptor(),
                new String[]{"set-scan-always-available", "disabled"});
        verify(mWifiService).setScanAlwaysAvailable(false, SHELL_PACKAGE_NAME);
    }

    @Test
    public void testAddSuggestionWithUntrusted() {
        mWifiShellCommand.exec(
                new Binder(), new FileDescriptor(), new FileDescriptor(), new FileDescriptor(),
                new String[]{"add-suggestion", "ssid1234", "open", "-u"});
        verify(mWifiService).addNetworkSuggestions(argThat(sL -> {
            return (sL.size() == 1)
                    && (sL.get(0).getSsid().equals("ssid1234"))
                    && (sL.get(0).isUntrusted());
        }), eq(SHELL_PACKAGE_NAME), any());
        verify(mConnectivityManager).requestNetwork(argThat(nR -> {
            return (nR.hasTransport(TRANSPORT_WIFI))
                    && (!nR.hasCapability(NET_CAPABILITY_TRUSTED));
        }), any(ConnectivityManager.NetworkCallback.class));

        when(mWifiService.getNetworkSuggestions(any()))
                .thenReturn(new ParceledListSlice<>(List.of(
                        new WifiNetworkSuggestion.Builder()
                                .setSsid("ssid1234")
                                .setUntrusted(true)
                                .build())));
        mWifiShellCommand.exec(
                new Binder(), new FileDescriptor(), new FileDescriptor(), new FileDescriptor(),
                new String[]{"remove-suggestion", "ssid1234"});
        verify(mWifiService).removeNetworkSuggestions(argThat(sL -> {
            return (sL.size() == 1)
                    && (sL.get(0).getSsid().equals("ssid1234"))
                    && (sL.get(0).isUntrusted());
        }), eq(SHELL_PACKAGE_NAME), eq(ACTION_REMOVE_SUGGESTION_DISCONNECT));
        verify(mConnectivityManager).unregisterNetworkCallback(
                any(ConnectivityManager.NetworkCallback.class));
    }

    @Test
    public void testAddSuggestionWithOemPaid() {
        assumeTrue(SdkLevel.isAtLeastS());

        mWifiShellCommand.exec(
                new Binder(), new FileDescriptor(), new FileDescriptor(), new FileDescriptor(),
                new String[]{"add-suggestion", "ssid1234", "open", "-o"});
        verify(mWifiService).addNetworkSuggestions(argThat(sL -> {
            return (sL.size() == 1)
                    && (sL.get(0).getSsid().equals("ssid1234"))
                    && (sL.get(0).isOemPaid());
        }), eq(SHELL_PACKAGE_NAME), any());
        verify(mConnectivityManager).requestNetwork(argThat(nR -> {
            return (nR.hasTransport(TRANSPORT_WIFI))
                    && (nR.hasCapability(NET_CAPABILITY_OEM_PAID));
        }), any(ConnectivityManager.NetworkCallback.class));

        when(mWifiService.getNetworkSuggestions(any()))
                .thenReturn(new ParceledListSlice<>(List.of(
                        new WifiNetworkSuggestion.Builder()
                                .setSsid("ssid1234")
                                .setOemPaid(true)
                                .build())));
        mWifiShellCommand.exec(
                new Binder(), new FileDescriptor(), new FileDescriptor(), new FileDescriptor(),
                new String[]{"remove-suggestion", "ssid1234"});
        verify(mWifiService).removeNetworkSuggestions(argThat(sL -> {
            return (sL.size() == 1)
                    && (sL.get(0).getSsid().equals("ssid1234"))
                    && (sL.get(0).isOemPaid());
        }), eq(SHELL_PACKAGE_NAME), eq(ACTION_REMOVE_SUGGESTION_DISCONNECT));
        verify(mConnectivityManager).unregisterNetworkCallback(
                any(ConnectivityManager.NetworkCallback.class));
    }

    @Test
    public void testAddSuggestionWithOemPrivate() {
        assumeTrue(SdkLevel.isAtLeastS());

        mWifiShellCommand.exec(
                new Binder(), new FileDescriptor(), new FileDescriptor(), new FileDescriptor(),
                new String[]{"add-suggestion", "ssid1234", "open", "-p"});
        verify(mWifiService).addNetworkSuggestions(argThat(sL -> {
            return (sL.size() == 1)
                    && (sL.get(0).getSsid().equals("ssid1234"))
                    && (sL.get(0).isOemPrivate());
        }), eq(SHELL_PACKAGE_NAME), any());
        verify(mConnectivityManager).requestNetwork(argThat(nR -> {
            return (nR.hasTransport(TRANSPORT_WIFI))
                    && (nR.hasCapability(NET_CAPABILITY_OEM_PRIVATE));
        }), any(ConnectivityManager.NetworkCallback.class));

        when(mWifiService.getNetworkSuggestions(any()))
                .thenReturn(new ParceledListSlice<>(List.of(
                        new WifiNetworkSuggestion.Builder()
                                .setSsid("ssid1234")
                                .setOemPrivate(true)
                                .build())));
        mWifiShellCommand.exec(
                new Binder(), new FileDescriptor(), new FileDescriptor(), new FileDescriptor(),
                new String[]{"remove-suggestion", "ssid1234"});
        verify(mWifiService).removeNetworkSuggestions(argThat(sL -> {
            return (sL.size() == 1)
                    && (sL.get(0).getSsid().equals("ssid1234"))
                    && (sL.get(0).isOemPrivate());
        }), eq(SHELL_PACKAGE_NAME), eq(ACTION_REMOVE_SUGGESTION_DISCONNECT));
        verify(mConnectivityManager).unregisterNetworkCallback(
                any(ConnectivityManager.NetworkCallback.class));
    }

    @Test
    public void testAddSuggestionWithNonPersistentMacRandomization() {
        // default
        mWifiShellCommand.exec(
                new Binder(), new FileDescriptor(), new FileDescriptor(), new FileDescriptor(),
                new String[]{"add-suggestion", "ssid1234", "open"});
        verify(mWifiService).addNetworkSuggestions(argThat(sL -> {
            return (sL.size() == 1)
                    && (sL.get(0).getSsid().equals("ssid1234"))
                    && (sL.get(0).getWifiConfiguration().macRandomizationSetting
                    == WifiConfiguration.RANDOMIZATION_PERSISTENT);
        }), eq(SHELL_PACKAGE_NAME), any());

        // using non-persistent MAC randomization.
        if (SdkLevel.isAtLeastS()) {
            mWifiShellCommand.exec(
                    new Binder(), new FileDescriptor(), new FileDescriptor(), new FileDescriptor(),
                    new String[]{"add-suggestion", "ssid1234", "open", "-r"});
            verify(mWifiService).addNetworkSuggestions(argThat(sL -> {
                return (sL.size() == 1)
                        && (sL.get(0).getSsid().equals("ssid1234"))
                        && (sL.get(0).getWifiConfiguration().macRandomizationSetting
                        == WifiConfiguration.RANDOMIZATION_NON_PERSISTENT);
            }), eq(SHELL_PACKAGE_NAME), any());
        }
    }

    @Test
    public void testStatus() {
        when(mWifiService.getWifiEnabledState()).thenReturn(WIFI_STATE_ENABLED);

        // unrooted shell.
        mWifiShellCommand.exec(
                new Binder(), new FileDescriptor(), new FileDescriptor(), new FileDescriptor(),
                new String[]{"status"});
        verify(mWifiService).getWifiEnabledState();
        verify(mWifiService).isScanAlwaysAvailable();
        verify(mWifiService).getConnectionInfo(SHELL_PACKAGE_NAME, null);

        verify(mPrimaryClientModeManager, never()).getConnectionInfo();
        verify(mActiveModeWarden, never()).getClientModeManagers();

        // rooted shell.
        BinderUtil.setUid(Process.ROOT_UID);

        ClientModeManager additionalClientModeManager = mock(ClientModeManager.class);
        when(mActiveModeWarden.getClientModeManagers()).thenReturn(
                Arrays.asList(mPrimaryClientModeManager, additionalClientModeManager));

        WifiInfo wifiInfo = new WifiInfo();
        wifiInfo.setSupplicantState(SupplicantState.COMPLETED);
        when(mPrimaryClientModeManager.getConnectionInfo()).thenReturn(wifiInfo);
        when(additionalClientModeManager.getConnectionInfo()).thenReturn(wifiInfo);

        mWifiShellCommand.exec(
                new Binder(), new FileDescriptor(), new FileDescriptor(), new FileDescriptor(),
                new String[]{"status"});
        verify(mActiveModeWarden).getClientModeManagers();
        verify(mPrimaryClientModeManager).getConnectionInfo();
        verify(mPrimaryClientModeManager).getCurrentNetwork();
        verify(additionalClientModeManager).getConnectionInfo();
        verify(additionalClientModeManager).getCurrentNetwork();
    }

    @Test
    public void testEnableEmergencyCallbackMode() {
        mWifiShellCommand.exec(
                new Binder(), new FileDescriptor(), new FileDescriptor(), new FileDescriptor(),
                new String[]{"set-emergency-callback-mode", "enabled"});
        verify(mActiveModeWarden, never()).emergencyCallbackModeChanged(anyBoolean());

        BinderUtil.setUid(Process.ROOT_UID);

        mWifiShellCommand.exec(
                new Binder(), new FileDescriptor(), new FileDescriptor(), new FileDescriptor(),
                new String[]{"set-emergency-callback-mode", "enabled"});
        verify(mActiveModeWarden).emergencyCallbackModeChanged(true);
    }

    @Test
    public void testDisableEmergencyCallbackMode() {
        mWifiShellCommand.exec(
                new Binder(), new FileDescriptor(), new FileDescriptor(), new FileDescriptor(),
                new String[]{"set-emergency-callback-mode", "disabled"});
        verify(mActiveModeWarden, never()).emergencyCallbackModeChanged(anyBoolean());

        BinderUtil.setUid(Process.ROOT_UID);

        mWifiShellCommand.exec(
                new Binder(), new FileDescriptor(), new FileDescriptor(), new FileDescriptor(),
                new String[]{"set-emergency-callback-mode", "disabled"});
        verify(mActiveModeWarden).emergencyCallbackModeChanged(false);
    }

    @Test
    public void testEnableEmergencyCallState() {
        mWifiShellCommand.exec(
                new Binder(), new FileDescriptor(), new FileDescriptor(), new FileDescriptor(),
                new String[]{"set-emergency-call-state", "enabled"});
        verify(mActiveModeWarden, never()).emergencyCallStateChanged(anyBoolean());

        BinderUtil.setUid(Process.ROOT_UID);

        mWifiShellCommand.exec(
                new Binder(), new FileDescriptor(), new FileDescriptor(), new FileDescriptor(),
                new String[]{"set-emergency-call-state", "enabled"});
        verify(mActiveModeWarden).emergencyCallStateChanged(true);
    }

    @Test
    public void testDisableEmergencyCallState() {
        mWifiShellCommand.exec(
                new Binder(), new FileDescriptor(), new FileDescriptor(), new FileDescriptor(),
                new String[]{"set-emergency-call-state", "disabled"});
        verify(mActiveModeWarden, never()).emergencyCallStateChanged(anyBoolean());

        BinderUtil.setUid(Process.ROOT_UID);

        mWifiShellCommand.exec(
                new Binder(), new FileDescriptor(), new FileDescriptor(), new FileDescriptor(),
                new String[]{"set-emergency-call-state", "disabled"});
        verify(mActiveModeWarden).emergencyCallStateChanged(false);
    }

    @Test
    public void testConnectNetworkWithNoneMacRandomization() {
        BinderUtil.setUid(Process.ROOT_UID);
        mWifiShellCommand.exec(
                new Binder(), new FileDescriptor(), new FileDescriptor(), new FileDescriptor(),
                new String[]{"connect-network", "ssid1234", "open", "-r", "none"});
        verify(mWifiService).connect(argThat(wifiConfiguration -> {
            return (wifiConfiguration.SSID.equals("\"ssid1234\"")
                    && wifiConfiguration.macRandomizationSetting
                    == WifiConfiguration.RANDOMIZATION_NONE);
        }), eq(-1), any(), any(), any());
    }

    @Test
    public void testConnectNetworkWithNonPersistentMacRandomizationOnSAndAbove() {
        assumeTrue(SdkLevel.isAtLeastS());

        BinderUtil.setUid(Process.ROOT_UID);
        mWifiShellCommand.exec(
                new Binder(), new FileDescriptor(), new FileDescriptor(), new FileDescriptor(),
                new String[]{"connect-network", "ssid1234", "open", "-r", "non_persistent"});
        verify(mWifiService).connect(argThat(wifiConfiguration -> {
            return (wifiConfiguration.SSID.equals("\"ssid1234\"")
                    && wifiConfiguration.macRandomizationSetting
                    == WifiConfiguration.RANDOMIZATION_NON_PERSISTENT);
        }), eq(-1), any(), any(), any());
    }

    @Test
    public void testConnectNetworkWithNonPersistentMacRandomizationOnR() {
        assumeFalse(SdkLevel.isAtLeastS());

        BinderUtil.setUid(Process.ROOT_UID);
        assertEquals(-1, mWifiShellCommand.exec(
                new Binder(), new FileDescriptor(), new FileDescriptor(), new FileDescriptor(),
                new String[]{"connect-network", "ssid1234", "open", "-r", "non_persistent"}));
    }

    @Test
    public void testConnectNetworkWithHexSsid() {
        mWifiShellCommand.exec(
                new Binder(), new FileDescriptor(), new FileDescriptor(), new FileDescriptor(),
                new String[]{"connect-network", "012345", "open", "-x"});
        verify(mWifiService).connect(argThat(wifiConfiguration ->
                (wifiConfiguration.SSID.equals("012345"))), eq(-1), any(), any(), any());
    }

    @Test
    public void testAddNetworkWithHexSsid() {
        mWifiShellCommand.exec(
                new Binder(), new FileDescriptor(), new FileDescriptor(), new FileDescriptor(),
                new String[]{"add-network", "012345", "open", "-x"});
        verify(mWifiService).save(argThat(wifiConfiguration ->
                (wifiConfiguration.SSID.equals("012345"))), any(), any());
    }

    @Test
    public void testEnableScanning() {
        BinderUtil.setUid(Process.ROOT_UID);
        mWifiShellCommand.exec(
                new Binder(), new FileDescriptor(), new FileDescriptor(), new FileDescriptor(),
                new String[]{"enable-scanning", "enabled"});
        verify(mScanRequestProxy).enableScanning(true, false);
    }

    @Test
    public void testEnableScanningWithHiddenNetworkOption() {
        BinderUtil.setUid(Process.ROOT_UID);
        mWifiShellCommand.exec(
                new Binder(), new FileDescriptor(), new FileDescriptor(), new FileDescriptor(),
                new String[]{"enable-scanning", "enabled", "-h"});
        verify(mScanRequestProxy).enableScanning(true, true);
    }

    @Test
    public void testAddNetworkRequest() {
        BinderUtil.setUid(Process.ROOT_UID);
        final String testSsid = "ssid";
        final String testBssid = "80:01:02:03:04:05";
        final String testPassphrase = "password";

        // Open
        mWifiShellCommand.exec(
                new Binder(), new FileDescriptor(), new FileDescriptor(), new FileDescriptor(),
                new String[]{"add-request", testSsid, "open"});
        mLooper.dispatchAll();
        verify(mConnectivityManager).requestNetwork(eq(
                new NetworkRequest.Builder()
                        .addTransportType(TRANSPORT_WIFI)
                        .removeCapability(NET_CAPABILITY_INTERNET)
                        .setNetworkSpecifier(new WifiNetworkSpecifier.Builder()
                                .setSsid(testSsid)
                                .build())
                        .build()),
                any(ConnectivityManager.NetworkCallback.class));

        // OWE
        mWifiShellCommand.exec(
                new Binder(), new FileDescriptor(), new FileDescriptor(), new FileDescriptor(),
                new String[]{"add-request", testSsid, "owe"});
        mLooper.dispatchAll();
        verify(mConnectivityManager).requestNetwork(eq(
                new NetworkRequest.Builder()
                        .addTransportType(TRANSPORT_WIFI)
                        .removeCapability(NET_CAPABILITY_INTERNET)
                        .setNetworkSpecifier(new WifiNetworkSpecifier.Builder()
                                .setSsid(testSsid)
                                .setIsEnhancedOpen(true)
                                .build())
                        .build()),
                any(ConnectivityManager.NetworkCallback.class));

        // WPA2
        mWifiShellCommand.exec(
                new Binder(), new FileDescriptor(), new FileDescriptor(), new FileDescriptor(),
                new String[]{"add-request", testSsid, "wpa2", testPassphrase});
        mLooper.dispatchAll();
        verify(mConnectivityManager).requestNetwork(eq(
                new NetworkRequest.Builder()
                        .addTransportType(TRANSPORT_WIFI)
                        .removeCapability(NET_CAPABILITY_INTERNET)
                        .setNetworkSpecifier(new WifiNetworkSpecifier.Builder()
                                .setSsid(testSsid)
                                .setWpa2Passphrase(testPassphrase)
                                .build())
                        .build()),
                any(ConnectivityManager.NetworkCallback.class));

        // WPA3
        mWifiShellCommand.exec(
                new Binder(), new FileDescriptor(), new FileDescriptor(), new FileDescriptor(),
                new String[]{"add-request", testSsid, "wpa3", testPassphrase});
        mLooper.dispatchAll();
        verify(mConnectivityManager).requestNetwork(eq(
                new NetworkRequest.Builder()
                        .addTransportType(TRANSPORT_WIFI)
                        .removeCapability(NET_CAPABILITY_INTERNET)
                        .setNetworkSpecifier(new WifiNetworkSpecifier.Builder()
                                .setSsid(testSsid)
                                .setWpa3Passphrase(testPassphrase)
                                .build())
                        .build()),
                any(ConnectivityManager.NetworkCallback.class));

        // Test bssid flag
        mWifiShellCommand.exec(
                new Binder(), new FileDescriptor(), new FileDescriptor(), new FileDescriptor(),
                new String[]{"add-request", testSsid, "open", "-b", testBssid});
        mLooper.dispatchAll();
        verify(mConnectivityManager).requestNetwork(eq(
                new NetworkRequest.Builder()
                        .addTransportType(TRANSPORT_WIFI)
                        .removeCapability(NET_CAPABILITY_INTERNET)
                        .setNetworkSpecifier(new WifiNetworkSpecifier.Builder()
                                .setSsid(testSsid)
                                .setBssid(MacAddress.fromString(testBssid))
                                .build())
                        .build()),
                any(ConnectivityManager.NetworkCallback.class));

        // Test glob flag
        mWifiShellCommand.exec(
                new Binder(), new FileDescriptor(), new FileDescriptor(), new FileDescriptor(),
                new String[]{"add-request", "-g", testSsid, "open"});
        mLooper.dispatchAll();
        verify(mConnectivityManager).requestNetwork(eq(
                new NetworkRequest.Builder()
                        .addTransportType(TRANSPORT_WIFI)
                        .removeCapability(NET_CAPABILITY_INTERNET)
                        .setNetworkSpecifier(new WifiNetworkSpecifier.Builder()
                                .setSsidPattern(new PatternMatcher(
                                        testSsid, PatternMatcher.PATTERN_ADVANCED_GLOB))
                                .build())
                        .build()),
                any(ConnectivityManager.NetworkCallback.class));
    }

    @Test
    public void testAddConnectivityDiagnosticCallback() {
        // not allowed for unrooted shell.
        mWifiShellCommand.exec(
                new Binder(), new FileDescriptor(), new FileDescriptor(), new FileDescriptor(),
                new String[]{"add-connectivity-diagnostic-callback"});
        mLooper.dispatchAll();
        verify(mConnectivityDiagnosticsManager, never())
                .registerConnectivityDiagnosticsCallback(any(), any(), any());
        assertFalse(mWifiShellCommand.getErrPrintWriter().toString().isEmpty());

        BinderUtil.setUid(Process.ROOT_UID);

        mWifiShellCommand.exec(
                new Binder(), new FileDescriptor(), new FileDescriptor(), new FileDescriptor(),
                new String[]{"add-connectivity-diagnostic-callback"});
        mLooper.dispatchAll();
        verify(mConnectivityDiagnosticsManager)
                .registerConnectivityDiagnosticsCallback(any(), any(), any());
    }

    @Test
    public void testRemoveConnectivityDiagnosticCallback() {
        // not allowed for unrooted shell.
        mWifiShellCommand.exec(
                new Binder(), new FileDescriptor(), new FileDescriptor(), new FileDescriptor(),
                new String[]{"remove-connectivity-diagnostic-callback"});
        mLooper.dispatchAll();
        verify(mConnectivityDiagnosticsManager, never())
                .unregisterConnectivityDiagnosticsCallback(any());
        assertFalse(mWifiShellCommand.getErrPrintWriter().toString().isEmpty());

        BinderUtil.setUid(Process.ROOT_UID);

        mWifiShellCommand.exec(
                new Binder(), new FileDescriptor(), new FileDescriptor(), new FileDescriptor(),
                new String[]{"remove-connectivity-diagnostic-callback"});
        mLooper.dispatchAll();
        verify(mConnectivityDiagnosticsManager)
                .unregisterConnectivityDiagnosticsCallback(any());
    }

    private int runShellCommand(String... args) {
        return mWifiShellCommand.exec(
                new Binder(), new FileDescriptor(), new FileDescriptor(), new FileDescriptor(),
                args);
    }

    @Test
    public void testAddLocalDisconnectionStatusListener_nonRootFails() {
        // not allowed for unrooted shell.
        runShellCommand("add-local-disconnection-status-listener");
        mLooper.dispatchAll();
        verify(mWifiService, never()).addLocalOnlyDisconnectionStatusListener(
                any(ILocalOnlyDisconnectionStatusListener.class), anyString());
        assertFalse(mWifiShellCommand.getErrPrintWriter().toString().isEmpty());
    }

    @Test
    public void testAddLocalDisconnectionStatusListener_rootSucceeds() {
        BinderUtil.setUid(Process.ROOT_UID);

        runShellCommand("add-local-disconnection-status-listener");
        mLooper.dispatchAll();
        verify(mWifiService).addLocalOnlyDisconnectionStatusListener(
                any(ILocalOnlyDisconnectionStatusListener.class),
                eq(WifiShellCommand.WIFI_SERVICE_PACKAGE_NAME));
    }

    @Test
    public void testRemoveLocalDisconnectionStatusListener_nonRootFails() {
        // not allowed for unrooted shell.
        runShellCommand("remove-local-disconnection-status-listener");
        mLooper.dispatchAll();
        verify(mWifiService, never()).removeLocalOnlyDisconnectionStatusListener(
                any(ILocalOnlyDisconnectionStatusListener.class), anyString());
        assertFalse(mWifiShellCommand.getErrPrintWriter().toString().isEmpty());
    }

    @Test
    public void testRemoveLocalDisconnectionStatusListener_rootSucceeds() {
        BinderUtil.setUid(Process.ROOT_UID);

        runShellCommand("remove-local-disconnection-status-listener");
        mLooper.dispatchAll();
        verify(mWifiService).removeLocalOnlyDisconnectionStatusListener(
                any(ILocalOnlyDisconnectionStatusListener.class),
                eq(WifiShellCommand.WIFI_SERVICE_PACKAGE_NAME));
    }

    @Test
    public void testTakeBugreport() {
        when(mDeviceConfig.isInterfaceFailureBugreportEnabled()).thenReturn(true);
        mWifiShellCommand.exec(new Binder(), new FileDescriptor(), new FileDescriptor(),
                new FileDescriptor(), new String[]{"take-bugreport"});
        verify(mWifiDiagnostics).takeBugReport("Wifi bugreport test", "");
    }

    @Test
    public void testGetAllowedChannel() {
        assumeTrue(SdkLevel.isAtLeastS());
        BinderUtil.setUid(Process.ROOT_UID);
        doThrow(UnsupportedOperationException.class).when(mWifiService).getUsableChannels(
                eq(WifiScanner.WIFI_BAND_24_5_WITH_DFS_6_GHZ), eq(WifiAvailableChannel.OP_MODE_STA),
                eq(WifiAvailableChannel.FILTER_REGULATORY), eq(SHELL_PACKAGE_NAME), any());
        mWifiShellCommand.exec(new Binder(), new FileDescriptor(), new FileDescriptor(),
                new FileDescriptor(), new String[]{"get-allowed-channel", "-b",
                        String.valueOf(WifiScanner.WIFI_BAND_24_GHZ)});
        verify(mWifiScanner).getAvailableChannels(eq(WifiScanner.WIFI_BAND_24_GHZ));

        when(mWifiService.getUsableChannels(eq(WifiScanner.WIFI_BAND_24_5_WITH_DFS_6_GHZ),
                eq(WifiAvailableChannel.OP_MODE_STA), eq(WifiAvailableChannel.FILTER_REGULATORY),
                eq(SHELL_PACKAGE_NAME), any())).thenReturn(null);
        doThrow(IllegalArgumentException.class).when(mWifiService).getUsableChannels(
                eq(WifiScanner.WIFI_BAND_BOTH), anyInt(),
                eq(WifiAvailableChannel.FILTER_REGULATORY), eq(SHELL_PACKAGE_NAME), any());
        mWifiShellCommand.exec(new Binder(), new FileDescriptor(), new FileDescriptor(),
                new FileDescriptor(), new String[]{"get-allowed-channel", "-b",
                        String.valueOf(WifiScanner.WIFI_BAND_BOTH)});
        verify(mWifiService, never()).getUsableChannels(eq(WifiScanner.WIFI_BAND_BOTH),
                eq(WifiAvailableChannel.OP_MODE_SAP), eq(WifiAvailableChannel.FILTER_REGULATORY),
                eq(SHELL_PACKAGE_NAME), any());

        mWifiShellCommand.exec(new Binder(), new FileDescriptor(), new FileDescriptor(),
                new FileDescriptor(), new String[]{"get-allowed-channel", "-b",
                        String.valueOf(WifiScanner.WIFI_BAND_BOTH_WITH_DFS)});
        verify(mWifiService, times(6)).getUsableChannels(eq(WifiScanner.WIFI_BAND_BOTH_WITH_DFS),
                anyInt(), eq(WifiAvailableChannel.FILTER_REGULATORY), eq(SHELL_PACKAGE_NAME),
                any());
    }

    @Test
    public void testDumpNativeScans() {
        BinderUtil.setUid(Process.ROOT_UID);
        final String ifaceName = "wlan0";
        List<NativeScanResult> nativeResults = new ArrayList<>();
        nativeResults.add(new NativeScanResult());
        when(mNl80211Native.getScanResults(eq(ifaceName), anyInt()))
                .thenReturn(nativeResults);
        mWifiShellCommand.exec(new Binder(), new FileDescriptor(), new FileDescriptor(),
                new FileDescriptor(), new String[]{"dump-native-scans", ifaceName});
        verify(mNl80211Native).getScanResults(eq(ifaceName), anyInt());
        assertFalse(mWifiShellCommand.getOutPrintWriter().toString().isEmpty());
    }

    @Test
    public void testDumpNativeScansWithNl80211Override() {
        BinderUtil.setUid(Process.ROOT_UID);
        final String ifaceName = "wlan0";
        List<NativeScanResult> nativeResults = new ArrayList<>();
        nativeResults.add(new NativeScanResult());
        when(mNl80211Native.getScanResults(eq(ifaceName), anyInt()))
                .thenReturn(nativeResults);
        mWifiShellCommand.exec(new Binder(), new FileDescriptor(), new FileDescriptor(),
                new FileDescriptor(), new String[]{"dump-native-scans", ifaceName, "-n"});
        verify(mNl80211Native).setUseNl80211Override(true);
        verify(mNl80211Native).getScanResults(eq(ifaceName), anyInt());
        verify(mNl80211Native).setUseNl80211Override(false);
        assertFalse(mWifiShellCommand.getOutPrintWriter().toString().isEmpty());
    }

    @Test
    public void testSetSsidRoamingMode() {
        BinderUtil.setUid(Process.ROOT_UID);
        final String testSsid = "testssid";
        final String hexSsid = "68656c6c6f20776f726c64";
        ArgumentCaptor<WifiSsid> wifiSsidCaptor = ArgumentCaptor.forClass(
                WifiSsid.class);

        // Unsupported mode
        mWifiShellCommand.exec(
                new Binder(), new FileDescriptor(), new FileDescriptor(), new FileDescriptor(),
                new String[]{"set-ssid-roaming-mode", testSsid, "abcd"});
        verify(mWifiService, never()).setPerSsidRoamingMode(any(), anyInt(), anyString());

        // None mode
        mWifiShellCommand.exec(
                new Binder(), new FileDescriptor(), new FileDescriptor(), new FileDescriptor(),
                new String[]{"set-ssid-roaming-mode", testSsid, "none"});
        verify(mWifiService).setPerSsidRoamingMode(
                wifiSsidCaptor.capture(), eq(ROAMING_MODE_NONE), eq(SHELL_PACKAGE_NAME));
        assertEquals("\"" + testSsid + "\"", wifiSsidCaptor.getValue().toString());

        // Normal mode
        mWifiShellCommand.exec(
                new Binder(), new FileDescriptor(), new FileDescriptor(), new FileDescriptor(),
                new String[]{"set-ssid-roaming-mode", testSsid, "normal"});
        verify(mWifiService).setPerSsidRoamingMode(
                wifiSsidCaptor.capture(), eq(ROAMING_MODE_NORMAL), eq(SHELL_PACKAGE_NAME));
        assertEquals("\"" + testSsid + "\"", wifiSsidCaptor.getValue().toString());

        // Aggressive mode
        mWifiShellCommand.exec(
                new Binder(), new FileDescriptor(), new FileDescriptor(), new FileDescriptor(),
                new String[]{"set-ssid-roaming-mode", testSsid, "aggressive"});
        verify(mWifiService).setPerSsidRoamingMode(
                wifiSsidCaptor.capture(), eq(ROAMING_MODE_AGGRESSIVE), eq(SHELL_PACKAGE_NAME));
        assertEquals("\"" + testSsid + "\"", wifiSsidCaptor.getValue().toString());

        // Test with "hello world" SSID encoded in hexadecimal UTF-8
        mWifiShellCommand.exec(
                new Binder(), new FileDescriptor(), new FileDescriptor(), new FileDescriptor(),
                new String[]{"set-ssid-roaming-mode", hexSsid, "aggressive", "-x"});
        verify(mWifiService, times(2)).setPerSsidRoamingMode(
                wifiSsidCaptor.capture(), eq(ROAMING_MODE_AGGRESSIVE), eq(SHELL_PACKAGE_NAME));
        assertEquals("\"hello world\"", wifiSsidCaptor.getValue().toString());
    }

    @Test
    public void testLaunchDialogSimpleArgs() {
        BinderUtil.setUid(Process.ROOT_UID);
        final String title = "title";
        final String message = "message";
        final String url = "www.google.com";
        final int urlStart = 0;
        final int urlEnd = message.length();
        final String positive = "positive";
        final String negative = "negative";
        final String neutral = "neutral";
        final String positiveId = "positive_id";

        mWifiShellCommand.exec(
                new Binder(), new FileDescriptor(), new FileDescriptor(), new FileDescriptor(),
                new String[] {
                        "launch-dialog-simple",
                        "-t", title,
                        "-m", message,
                        "-l", url, String.valueOf(urlStart), String.valueOf(urlEnd),
                        "-y", positive,
                        "-n", negative,
                        "-x", neutral,
                        "-b", positiveId,
                        "-c", "0"
                });
        verify(mWifiDialogManager).createSimpleDialogBuilder();
        verify(mDialogBuilder).setTitle(title);
        verify(mDialogBuilder).setMessage(message);
        verify(mDialogBuilder).setMessageUrl(url, urlStart, urlEnd);
        verify(mDialogBuilder).setPositiveButtonText(positive);
        verify(mDialogBuilder).setNegativeButtonText(negative);
        verify(mDialogBuilder).setNeutralButtonText(neutral);
        verify(mDialogBuilder).setPositiveButtonId(positiveId);
        verify(mDialogBuilder).build();
        verify(mDialogHandle).launchDialog();
    }

    @Test
    public void testLaunchDialogSimpleLegacyArgs() {
        BinderUtil.setUid(Process.ROOT_UID);
        final String title = "title";
        final String message = "message";
        final String url = "www.google.com";
        final int urlStart = 0;
        final int urlEnd = message.length();
        final String positive = "positive";
        final String negative = "negative";
        final String neutral = "neutral";

        mWifiShellCommand.exec(
                new Binder(), new FileDescriptor(), new FileDescriptor(), new FileDescriptor(),
                new String[] {
                        "launch-dialog-simple-legacy",
                        "-t", title,
                        "-m", message,
                        "-l", url, String.valueOf(urlStart), String.valueOf(urlEnd),
                        "-y", positive,
                        "-n", negative,
                        "-x", neutral,
                        "-c", "0"
                });
        verify(mWifiDialogManager).createLegacySimpleDialogWithUrl(
                eq(title),
                eq(message),
                eq(url),
                eq(urlStart),
                eq(urlEnd),
                eq(positive),
                eq(negative),
                eq(neutral),
                any(),
                any());
        verify(mLegacyDialogHandle).launchDialog();
    }

    @Test
    public void testGetMaxScanSsids_success() {
        BinderUtil.setUid(Process.ROOT_UID);
        when(mNl80211Native.getMaxSsidsPerScan("wlan0")).thenReturn(10);
        assertEquals(
                0,
                mWifiShellCommand.exec(
                        new Binder(),
                        new FileDescriptor(),
                        new FileDescriptor(),
                        new FileDescriptor(),
                        new String[] {"get-max-scan-ssids", "wlan0"}));
        verify(mNl80211Native).getMaxSsidsPerScan("wlan0");
    }

    @Test
    public void testGetMaxScanSsids_withNl80211Override() {
        BinderUtil.setUid(Process.ROOT_UID);
        when(mNl80211Native.getMaxSsidsPerScan("wlan0")).thenReturn(10);
        assertEquals(
                0,
                mWifiShellCommand.exec(
                        new Binder(),
                        new FileDescriptor(),
                        new FileDescriptor(),
                        new FileDescriptor(),
                        new String[] {"get-max-scan-ssids", "wlan0", "-n"}));
        verify(mNl80211Native).setUseNl80211Override(true);
        verify(mNl80211Native).getMaxSsidsPerScan("wlan0");
        verify(mNl80211Native).setUseNl80211Override(false);
    }

    @Test
    public void testTearDownClientInterface_success() {
        BinderUtil.setUid(Process.ROOT_UID);
        final String ifaceName = "wlan0";
        when(mNl80211Native.tearDownClientInterface(ifaceName)).thenReturn(true);
        assertEquals(
                0,
                mWifiShellCommand.exec(
                        new Binder(),
                        new FileDescriptor(),
                        new FileDescriptor(),
                        new FileDescriptor(),
                        new String[] {"teardown-client-interface", ifaceName}));
        verify(mNl80211Native).tearDownClientInterface(ifaceName);
    }

    @Test
    public void testGetMaxScanSsids_failed() {
        BinderUtil.setUid(Process.ROOT_UID);
        when(mNl80211Native.getMaxSsidsPerScan("wlan0")).thenReturn(-1);
        assertEquals(
                0,
                mWifiShellCommand.exec(
                        new Binder(),
                        new FileDescriptor(),
                        new FileDescriptor(),
                        new FileDescriptor(),
                        new String[] {"get-max-scan-ssids", "wlan0"}));
        verify(mNl80211Native).getMaxSsidsPerScan("wlan0");
    }

    @Test
    public void testGetMaxScanSsids_missingArg() {
        BinderUtil.setUid(Process.ROOT_UID);
        assertEquals(
                -1,
                mWifiShellCommand.exec(
                        new Binder(),
                        new FileDescriptor(),
                        new FileDescriptor(),
                        new FileDescriptor(),
                        new String[] {"get-max-scan-ssids"}));
        verify(mNl80211Native, never()).getMaxSsidsPerScan(any());
    }

    @Test
    public void testListInterfaceNames_success() {
        BinderUtil.setUid(Process.ROOT_UID);
        when(mNl80211Native.getInterfaceNames()).thenReturn(List.of("wlan0"));
        assertEquals(
                0,
                mWifiShellCommand.exec(
                        new Binder(),
                        new FileDescriptor(),
                        new FileDescriptor(),
                        new FileDescriptor(),
                        new String[] {"list-interface-names"}));
        verify(mNl80211Native).getInterfaceNames();
    }

    @Test
    public void testListInterfaceNames_failed() {
        BinderUtil.setUid(Process.ROOT_UID);
        when(mNl80211Native.getInterfaceNames()).thenReturn(null);
        assertEquals(
                -1,
                mWifiShellCommand.exec(
                        new Binder(),
                        new FileDescriptor(),
                        new FileDescriptor(),
                        new FileDescriptor(),
                        new String[] {"list-interface-names"}));
        verify(mNl80211Native).getInterfaceNames();
    }

    @Test
    public void testGetSoftApSupportedFeatures() throws Exception {
        assumeTrue(SdkLevel.isAtLeastS());
        List<WifiAvailableChannel> WifiAvailableChannels24G = new ArrayList<>();
        WifiAvailableChannels24G.add(mock(WifiAvailableChannel.class));
        List<WifiAvailableChannel> WifiAvailableChannels5G = new ArrayList<>();
        WifiAvailableChannels5G.add(mock(WifiAvailableChannel.class));

        when(mWifiService.isFeatureSupported(anyInt())).thenReturn(true);
        when(mWifiService.getUsableChannels(eq(WifiScanner.WIFI_BAND_24_GHZ),
                eq(WifiAvailableChannel.OP_MODE_SAP),
                eq(WifiAvailableChannel.FILTER_REGULATORY), any(), any()))
                .thenReturn(WifiAvailableChannels24G);
        when(mWifiService.getUsableChannels(eq(WifiScanner.WIFI_BAND_5_GHZ_WITH_DFS),
                eq(WifiAvailableChannel.OP_MODE_SAP),
                eq(WifiAvailableChannel.FILTER_REGULATORY), any(), any()))
                .thenReturn(WifiAvailableChannels5G);
        assertEquals(0,
                mWifiShellCommand.exec(
                        new Binder(),
                        new FileDescriptor(),
                        new FileDescriptor(),
                        new FileDescriptor(),
                        new String[]{"get-softap-supported-features"}));
        verify(mWifiService, times(1)).getUsableChannels(
                eq(WifiScanner.WIFI_BAND_24_GHZ),
                eq(WifiAvailableChannel.OP_MODE_SAP),
                eq(WifiAvailableChannel.FILTER_REGULATORY), any(), any());
        verify(mWifiService, times(1)).getUsableChannels(
                eq(WifiScanner.WIFI_BAND_5_GHZ_WITH_DFS),
                eq(WifiAvailableChannel.OP_MODE_SAP),
                eq(WifiAvailableChannel.FILTER_REGULATORY), any(), any());
    }

    @Test
    public void testGetDeviceWiphyCapabilities_success() {
        BinderUtil.setUid(Process.ROOT_UID);
        final String ifaceName = "wlan0";
        DeviceWiphyCapabilities caps = new DeviceWiphyCapabilities.Builder()
                .setWifiStandardSupport(ScanResult.WIFI_STANDARD_11AX, true)
                .build();
        when(mNl80211Native.getDeviceWiphyCapabilities(ifaceName)).thenReturn(caps);
        assertEquals(
                0,
                mWifiShellCommand.exec(
                        new Binder(),
                        new FileDescriptor(),
                        new FileDescriptor(),
                        new FileDescriptor(),
                        new String[] {"get-device-wiphy-capabilities", ifaceName}));
        verify(mNl80211Native).getDeviceWiphyCapabilities(ifaceName);
    }

    @Test
    public void testGetDeviceWiphyCapabilities_failed() {
        BinderUtil.setUid(Process.ROOT_UID);
        final String ifaceName = "wlan0";
        when(mNl80211Native.getDeviceWiphyCapabilities(ifaceName)).thenReturn(null);
        assertEquals(
                -1,
                mWifiShellCommand.exec(
                        new Binder(),
                        new FileDescriptor(),
                        new FileDescriptor(),
                        new FileDescriptor(),
                        new String[] {"get-device-wiphy-capabilities", ifaceName}));
        verify(mNl80211Native).getDeviceWiphyCapabilities(ifaceName);
    }

    @Test
    public void testGetDeviceWiphyCapabilities_missingArg() {
        BinderUtil.setUid(Process.ROOT_UID);
        assertEquals(
                -1,
                mWifiShellCommand.exec(
                        new Binder(),
                        new FileDescriptor(),
                        new FileDescriptor(),
                        new FileDescriptor(),
                        new String[] {"get-device-wiphy-capabilities"}));
        verify(mNl80211Native, never()).getDeviceWiphyCapabilities(any());
    }

    @Test
    public void testGetInterfaces() {
        BinderUtil.setUid(Process.ROOT_UID);
        final int wiphyIndex = 0;
        final String ifaceName = "wlan0";
        final int ifaceIndex = 2;
        final byte[] macAddress = new byte[] {0x00, 0x11, 0x22, 0x33, 0x44, 0x55};
        List<Nl80211Utils.InterfaceInfo> interfaces = new ArrayList<>();
        interfaces.add(new Nl80211Utils.InterfaceInfo(
                ifaceIndex, wiphyIndex, ifaceName, macAddress));
        when(mNl80211Native.getInterfaces()).thenReturn(interfaces);

        assertEquals(
                0,
                mWifiShellCommand.exec(
                        new Binder(),
                        new FileDescriptor(),
                        new FileDescriptor(),
                        new FileDescriptor(),
                        new String[] {"get-interfaces"}));
        verify(mNl80211Native).getInterfaces();
    }

    @Test
    public void testGetInterfaces_noInterfaces() {
        BinderUtil.setUid(Process.ROOT_UID);
        final int wiphyIndex = 0;
        when(mNl80211Native.getInterfaces()).thenReturn(null);

        assertEquals(
                0,
                mWifiShellCommand.exec(
                        new Binder(),
                        new FileDescriptor(),
                        new FileDescriptor(),
                        new FileDescriptor(),
                        new String[] {"get-interfaces"}));
        verify(mNl80211Native).getInterfaces();
    }

    @Test
    public void testSetupClientInterface_success() {
        BinderUtil.setUid(Process.ROOT_UID);
        final String ifaceName = "wlan0";
        when(mNl80211Native.setupInterfaceForClientMode(
                eq(ifaceName), any(), any(), any())).thenReturn(true);
        assertEquals(
                0,
                mWifiShellCommand.exec(
                        new Binder(),
                        new FileDescriptor(),
                        new FileDescriptor(),
                        new FileDescriptor(),
                        new String[] {"setup-client-interface", ifaceName}));
        verify(mNl80211Native).setupInterfaceForClientMode(eq(ifaceName), any(), any(), any());
    }

    @Test
    public void testSetupClientInterface_withNl80211Override() {
        BinderUtil.setUid(Process.ROOT_UID);
        final String ifaceName = "wlan0";
        when(mNl80211Native.setupInterfaceForClientMode(
                eq(ifaceName), any(), any(), any())).thenReturn(true);
        assertEquals(
                0,
                mWifiShellCommand.exec(
                        new Binder(),
                        new FileDescriptor(),
                        new FileDescriptor(),
                        new FileDescriptor(),
                        new String[] {"setup-client-interface", ifaceName, "-n"}));
        verify(mNl80211Native).setUseNl80211Override(true);
        verify(mNl80211Native).setupInterfaceForClientMode(eq(ifaceName), any(), any(), any());
        verify(mNl80211Native).setUseNl80211Override(false);
    }

    @Test
    public void testGetNl80211ChannelsMhz_InvalidInput() {
        BinderUtil.setUid(Process.ROOT_UID);

        int result = mWifiShellCommand.exec(new Binder(), new FileDescriptor(),
                new FileDescriptor(), new FileDescriptor(),
                new String[]{"get-nl80211-channels-mhz", "invalid"});

        assertEquals(-1, result);
        verify(mNl80211Native, never()).getChannelsMhzForBand(anyInt());
    }

    private void testGetNl80211ChannelsMhz_success(String bandArg, int expectedBand) {
        BinderUtil.setUid(Process.ROOT_UID);

        int result = mWifiShellCommand.exec(new Binder(), new FileDescriptor(),
                new FileDescriptor(), new FileDescriptor(),
                new String[]{"get-nl80211-channels-mhz", bandArg});

        assertEquals(0, result);
        verify(mNl80211Native).getChannelsMhzForBand(expectedBand);
        verify(mNl80211Native, times(2)).setUseNl80211Override(false);
    }

    @Test
    public void testGetNl80211ChannelsMhz_Band2GHz() {
        testGetNl80211ChannelsMhz_success("2", WifiScanner.WIFI_BAND_24_GHZ);
    }

    @Test
    public void testGetNl80211ChannelsMhz_Band5GHz() {
        testGetNl80211ChannelsMhz_success("5", WifiScanner.WIFI_BAND_5_GHZ);
    }

    @Test
    public void testGetNl80211ChannelsMhz_Band5GHzDfs() {
        testGetNl80211ChannelsMhz_success("dfs", WifiScanner.WIFI_BAND_5_GHZ_DFS_ONLY);
    }

    @Test
    public void testGetNl80211ChannelsMhz_Band6GHz() {
        testGetNl80211ChannelsMhz_success("6", WifiScanner.WIFI_BAND_6_GHZ);
    }

    @Test
    public void testGetNl80211ChannelsMhz_Band60GHz() {
        testGetNl80211ChannelsMhz_success("60", WifiScanner.WIFI_BAND_60_GHZ);
    }

    @Test
    public void testGetNl80211ChannelsMhz_withNl80211Override() {
        BinderUtil.setUid(Process.ROOT_UID);

        int result = mWifiShellCommand.exec(new Binder(), new FileDescriptor(),
                new FileDescriptor(), new FileDescriptor(),
                new String[]{"get-nl80211-channels-mhz", "2", "-n"});

        assertEquals(0, result);
        verify(mNl80211Native).getChannelsMhzForBand(WifiScanner.WIFI_BAND_24_GHZ);
        verify(mNl80211Native).setUseNl80211Override(true);
        verify(mNl80211Native).setUseNl80211Override(false);
    }

    @Test
    public void testStartNl80211Scan() {
        BinderUtil.setUid(Process.ROOT_UID);
        final String ifaceName = "wlan0";
        final String freq1 = "2412";
        final String freq2 = "5180";
        final String ssid1 = "hidden1";
        final String ssid2 = "hidden2";
        final String vendorIe = "010203";

        ArgumentCaptor<String> ifaceNameCaptor = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<Integer> scanTypeCaptor = ArgumentCaptor.forClass(Integer.class);
        ArgumentCaptor<Set<Integer>> freqsCaptor = ArgumentCaptor.forClass(Set.class);
        ArgumentCaptor<List<byte[]>> ssidsCaptor = ArgumentCaptor.forClass(List.class);
        ArgumentCaptor<Bundle> bundleCaptor = ArgumentCaptor.forClass(Bundle.class);

        when(mNl80211Native.startScan(ifaceNameCaptor.capture(), scanTypeCaptor.capture(),
                freqsCaptor.capture(), ssidsCaptor.capture(), bundleCaptor.capture()))
                .thenReturn(WifiScanner.REASON_SUCCEEDED);

        assertEquals(0, mWifiShellCommand.exec(
                new Binder(), new FileDescriptor(), new FileDescriptor(), new FileDescriptor(),
                new String[]{"start-nl80211-scan", ifaceName,
                        "-t", "low_power",
                        "-h", ssid1, ssid2,
                        "-r",
                        "-v", vendorIe,
                        "-f", freq1, freq2
                }));

        assertEquals(ifaceName, ifaceNameCaptor.getValue());
        assertEquals(WifiScanner.SCAN_TYPE_LOW_POWER, (int) scanTypeCaptor.getValue());
        assertEquals(Set.of(Integer.parseInt(freq1), Integer.parseInt(freq2)),
                freqsCaptor.getValue());
        assertEquals(2, ssidsCaptor.getValue().size());
        assertEquals(ssid1, new String(ssidsCaptor.getValue().get(0)));
        assertEquals(ssid2, new String(ssidsCaptor.getValue().get(1)));
        Bundle capturedBundle = bundleCaptor.getValue();
        assertTrue(capturedBundle.getBoolean(Nl80211Native.SCANNING_PARAM_ENABLE_6GHZ_RNR));
        assertEquals(vendorIe,
                String.copyValueOf(HexEncoding.encode(capturedBundle.getByteArray(
                        Nl80211Native.EXTRA_SCANNING_PARAM_VENDOR_IES))));
    }

    @Test
    public void testStopNl80211Scan() {
        BinderUtil.setUid(Process.ROOT_UID);
        final String ifaceName = "wlan0";

        assertEquals(0, mWifiShellCommand.exec(
                new Binder(), new FileDescriptor(), new FileDescriptor(), new FileDescriptor(),
                new String[]{"stop-nl80211-scan", ifaceName}));

        verify(mNl80211Native).abortScan(ifaceName);
    }

    @Test
    public void testStartNl80211PnoScan() {
        BinderUtil.setUid(Process.ROOT_UID);
        final String ifaceName = "wlan0";
        final String interval = "10000";
        final String iterations = "5";
        final String multiplier = "2";
        final String min2gRssi = "-70";
        final String min5gRssi = "-80";
        final String ssid1 = "hidden1";
        final String freq1 = "2412";
        final String freq2 = "2417";
        final String ssid2 = "public2";
        final String freq3 = "5180";

        ArgumentCaptor<String> ifaceNameCaptor = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<PnoSettings> pnoSettingsCaptor = ArgumentCaptor.forClass(PnoSettings.class);
        ArgumentCaptor<Nl80211Native.PnoScanRequestCallback> callbackCaptor =
                ArgumentCaptor.forClass(Nl80211Native.PnoScanRequestCallback.class);

        when(mNl80211Native.startPnoScan(ifaceNameCaptor.capture(), pnoSettingsCaptor.capture(),
                any(), callbackCaptor.capture()))
                .thenReturn(true);

        assertEquals(0, mWifiShellCommand.exec(
                new Binder(), new FileDescriptor(), new FileDescriptor(), new FileDescriptor(),
                new String[]{"start-nl80211-pno-scan",
                        "-i", ifaceName,
                        "-v", interval,
                        "-k", iterations,
                        "-m", multiplier,
                        "-2", min2gRssi,
                        "-5", min5gRssi,
                        "-n",
                        "-p", ssid1, "hidden", freq1, freq2,
                        "-p", ssid2, freq3
                }));

        assertEquals(ifaceName, ifaceNameCaptor.getValue());
        PnoSettings pnoSettings = pnoSettingsCaptor.getValue();
        assertEquals(Integer.parseInt(interval), pnoSettings.getIntervalMillis());
        assertEquals(Integer.parseInt(iterations), pnoSettings.getScanIterations());
        assertEquals(Integer.parseInt(multiplier), pnoSettings.getScanIntervalMultiplier());
        assertEquals(Integer.parseInt(min2gRssi), pnoSettings.getMin2gRssiDbm());
        assertEquals(Integer.parseInt(min5gRssi), pnoSettings.getMin5gRssiDbm());

        List<PnoNetwork> pnoNetworks = pnoSettings.getPnoNetworks();
        assertEquals(2, pnoNetworks.size());
        // First network
        assertEquals(ssid1, new String(pnoNetworks.get(0).getSsid()));
        assertTrue(pnoNetworks.get(0).isHidden());
        int[] ssid1Freqs = pnoNetworks.get(0).getFrequenciesMhz();
        assertEquals(2, ssid1Freqs.length);
        assertEquals(Integer.parseInt(freq1), ssid1Freqs[0]);
        assertEquals(Integer.parseInt(freq2), ssid1Freqs[1]);
        // Second network
        assertEquals(ssid2, new String(pnoNetworks.get(1).getSsid()));
        assertFalse(pnoNetworks.get(1).isHidden());
        int[] ssid2Freqs = pnoNetworks.get(1).getFrequenciesMhz();
        assertEquals(1, ssid2Freqs.length);
        assertEquals(Integer.parseInt(freq3), ssid2Freqs[0]);
    }

    @Test
    public void testStopNl80211PnoScan() {
        BinderUtil.setUid(Process.ROOT_UID);
        final String ifaceName = "wlan0";

        assertEquals(0, mWifiShellCommand.exec(
                new Binder(), new FileDescriptor(), new FileDescriptor(), new FileDescriptor(),
                new String[]{"stop-nl80211-pno-scan", ifaceName}));

        verify(mNl80211Native).stopPnoScan(ifaceName);
    }

    @Test
    public void testRegisterNl80211ApCallback() {
        BinderUtil.setUid(Process.ROOT_UID);
        final String ifaceName = "wlan0";
        when(mNl80211Native.setupInterfaceForSoftApMode(eq(ifaceName))).thenReturn(true);

        // Since there isn't a good way to interrupt the latch from unit testing, forcefully exit
        // the try-catch block with an uncaught exception.
        RuntimeException blockingException = new RuntimeException(
                "Test Exception: Simulating interrupt/failure");
        when(mNl80211Native.registerApCallback(eq(ifaceName), any(), any()))
                .thenThrow(blockingException);

        mWifiShellCommand.exec(
                new Binder(), new FileDescriptor(), new FileDescriptor(), new FileDescriptor(),
                new String[]{"register-nl80211-ap-callback", ifaceName, "-n"});

        verify(mNl80211Native).setUseNl80211Override(true);
        verify(mNl80211Native).setupInterfaceForSoftApMode(ifaceName);
        verify(mNl80211Native).registerApCallback(eq(ifaceName), any(), any());

        verify(mNl80211Native).tearDownSoftApInterface(ifaceName);
        verify(mNl80211Native).setUseNl80211Override(false);
    }

    @Test
    public void testRegisterNl80211CcListener() {
        BinderUtil.setUid(Process.ROOT_UID);

        // Since there isn't a good way to interrupt the latch from unit testing, forcefully exit
        // the try-catch block with an uncaught exception.
        RuntimeException blockingException = new RuntimeException(
                "Test Exception: Simulating interrupt/failure");
        when(mNl80211Native.registerCountryCodeChangedListener(any(), any()))
                .thenThrow(blockingException);

        mWifiShellCommand.exec(
                new Binder(), new FileDescriptor(), new FileDescriptor(), new FileDescriptor(),
                new String[]{"register-nl80211-cc-listener", "-n"});

        verify(mNl80211Native).setUseNl80211Override(true);
        verify(mNl80211Native).registerCountryCodeChangedListener(any(), any());
        verify(mNl80211Native).unregisterCountryCodeChangedListener(any());
        verify(mNl80211Native).setUseNl80211Override(false);
    }

    @Test
    public void testNl80211SignalPoll_success() {
        BinderUtil.setUid(Process.ROOT_UID);
        final String ifaceName = "wlan0";
        when(mNl80211Native.signalPoll(any()))
                .thenReturn(mock(Nl80211Native.SignalPollResult.class));

        assertEquals(0, mWifiShellCommand.exec(
                new Binder(), new FileDescriptor(), new FileDescriptor(), new FileDescriptor(),
                new String[]{"nl80211-signal-poll", ifaceName}));
        verify(mNl80211Native).signalPoll(eq(ifaceName));
    }

    @Test
    public void testNl80211SignalPoll_failureNoInterfaceName() {
        BinderUtil.setUid(Process.ROOT_UID);
        when(mNl80211Native.signalPoll(any()))
                .thenReturn(mock(Nl80211Native.SignalPollResult.class));

        assertEquals(-1, mWifiShellCommand.exec(
                new Binder(), new FileDescriptor(), new FileDescriptor(), new FileDescriptor(),
                new String[]{"nl80211-signal-poll"}));
        verify(mNl80211Native, never()).signalPoll(any());
    }

    @Test
    public void testNl80211SignalPoll_failureNoResult() {
        BinderUtil.setUid(Process.ROOT_UID);
        final String ifaceName = "wlan0";
        when(mNl80211Native.signalPoll(any())).thenReturn(null);

        assertEquals(-1, mWifiShellCommand.exec(
                new Binder(), new FileDescriptor(), new FileDescriptor(), new FileDescriptor(),
                new String[]{"nl80211-signal-poll", ifaceName}));
        verify(mNl80211Native).signalPoll(eq(ifaceName));
    }

    @Test
    public void testNl80211SignalPoll_withNl80211Override() {
        BinderUtil.setUid(Process.ROOT_UID);
        final String ifaceName = "wlan0";
        when(mNl80211Native.signalPoll(any()))
                .thenReturn(mock(Nl80211Native.SignalPollResult.class));

        assertEquals(0, mWifiShellCommand.exec(
                new Binder(), new FileDescriptor(), new FileDescriptor(), new FileDescriptor(),
                new String[]{"nl80211-signal-poll", ifaceName, "-n"}));
        verify(mNl80211Native).setUseNl80211Override(true);
        verify(mNl80211Native).signalPoll(eq(ifaceName));
        verify(mNl80211Native).setUseNl80211Override(false);
    }

    @Test
    public void testGetPowerStats() throws Exception {
        WifiPowerStatsManager powerStatsManager = mock(WifiPowerStatsManager.class);
        when(mWifiInjector.getWifiPowerStatsManager()).thenReturn(powerStatsManager);
        WifiChipStats chipStats = mock(WifiChipStats.class);
        when(powerStatsManager.getPowerStatsForMetrics()).thenReturn(chipStats);

        assertEquals(0, mWifiShellCommand.exec(
                new Binder(), new FileDescriptor(), new FileDescriptor(), new FileDescriptor(),
                new String[]{"get-power-stats"}));
        verify(powerStatsManager).getPowerStatsForMetrics();
    }

    @Test
    public void testSetMobilityDetectionNotificationEnabled() throws Exception {
        BinderUtil.setUid(Process.ROOT_UID);
        assertEquals(0, mWifiShellCommand.exec(
                new Binder(), new FileDescriptor(), new FileDescriptor(), new FileDescriptor(),
                new String[]{"set-mobility-detection-notification-enabled", "enabled"}));
        verify(mWifiService).setMobilityDetectionNotificationEnabled(true);

        assertEquals(0, mWifiShellCommand.exec(
                new Binder(), new FileDescriptor(), new FileDescriptor(), new FileDescriptor(),
                new String[]{"set-mobility-detection-notification-enabled", "disabled"}));
        verify(mWifiService).setMobilityDetectionNotificationEnabled(false);
    }

    @Test
    public void testAddNetworkManaged() {
        mWifiShellCommand.exec(
                new android.os.Binder(), new java.io.FileDescriptor(), new java.io.FileDescriptor(),
                new java.io.FileDescriptor(),
                new String[]{"add-network", "012345", "open", "-M"});
        verify(mWifiService).save(argThat(wifiConfiguration ->
                (wifiConfiguration.isManaged())), any(), any());
    }

    @Test
    public void testSetBeaconMissTimeoutSeconds_success() {
        BinderUtil.setUid(Process.ROOT_UID);
        final String ifaceName = "wlan0";
        final int timeoutSeconds = 6;
        when(mWifiNative.setBeaconMissTimeoutSeconds(eq(ifaceName), eq(timeoutSeconds)))
                .thenReturn(true);

        assertEquals(0, mWifiShellCommand.exec(
                new Binder(), new FileDescriptor(), new FileDescriptor(), new FileDescriptor(),
                new String[]{"set-bcn-miss-timeout", ifaceName, String.valueOf(timeoutSeconds)}));
        verify(mWifiNative).setBeaconMissTimeoutSeconds(eq(ifaceName), eq(timeoutSeconds));
    }

    @Test
    public void testSetBeaconMissTimeoutSeconds_failure() {
        BinderUtil.setUid(Process.ROOT_UID);
        final String ifaceName = "wlan0";
        final int timeoutSeconds = 6;
        when(mWifiNative.setBeaconMissTimeoutSeconds(eq(ifaceName), eq(timeoutSeconds)))
                .thenReturn(false);

        assertEquals(-1, mWifiShellCommand.exec(
                new Binder(), new FileDescriptor(), new FileDescriptor(), new FileDescriptor(),
                new String[]{"set-bcn-miss-timeout", ifaceName, String.valueOf(timeoutSeconds)}));
        verify(mWifiNative).setBeaconMissTimeoutSeconds(eq(ifaceName), eq(timeoutSeconds));
    }

    @Test
    public void testGetBeaconMissTimeoutSeconds_success() {
        BinderUtil.setUid(Process.ROOT_UID);
        final String ifaceName = "wlan0";
        final int timeoutSeconds = 6;
        when(mWifiNative.getBeaconMissTimeoutSeconds(eq(ifaceName))).thenReturn(timeoutSeconds);

        assertEquals(0, mWifiShellCommand.exec(
                new Binder(), new FileDescriptor(), new FileDescriptor(), new FileDescriptor(),
                new String[]{"get-bcn-miss-timeout", ifaceName}));
        verify(mWifiNative).getBeaconMissTimeoutSeconds(eq(ifaceName));
    }

    @Test
    public void testGetBeaconMissTimeoutSeconds_failure() {
        BinderUtil.setUid(Process.ROOT_UID);
        final String ifaceName = "wlan0";
        when(mWifiNative.getBeaconMissTimeoutSeconds(eq(ifaceName))).thenReturn(-1);

        assertEquals(-1, mWifiShellCommand.exec(
                new Binder(), new FileDescriptor(), new FileDescriptor(), new FileDescriptor(),
                new String[]{"get-bcn-miss-timeout", ifaceName}));
        verify(mWifiNative).getBeaconMissTimeoutSeconds(eq(ifaceName));
    }
}
