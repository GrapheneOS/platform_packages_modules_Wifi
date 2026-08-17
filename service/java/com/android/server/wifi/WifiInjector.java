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

package com.android.server.wifi;

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.annotation.SuppressLint;
import android.app.ActivityManager;
import android.app.AlarmManager;
import android.app.AppOpsManager;
import android.app.BroadcastOptions;
import android.app.StatsManager;
import android.content.Context;
import android.net.IpMemoryStore;
import android.net.LinkProperties;
import android.net.MatchAllNetworkSpecifier;
import android.net.NetworkAgentConfig;
import android.net.NetworkCapabilities;
import android.net.NetworkProvider;
import android.net.wifi.IWifiScanResultInterceptor;
import android.net.wifi.WifiContext;
import android.net.wifi.WifiScanner;
import android.net.wifi.WifiTwtSession;
import android.net.wifi.nl80211.WifiNl80211Manager;
import android.net.wifi.util.Environment;
import android.os.BatteryManager;
import android.os.BatteryStatsManager;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.os.Process;
import android.os.SystemProperties;
import android.os.UserManager;
import android.os.WorkSource;
import android.provider.Settings.Secure;
import android.security.keystore.AndroidKeyStoreProvider;
import android.telephony.CarrierConfigManager;
import android.telephony.SubscriptionManager;
import android.telephony.TelephonyManager;
import android.util.LocalLog;
import android.util.Log;

import androidx.annotation.Keep;

import com.android.internal.annotations.VisibleForTesting;
import com.android.internal.telephony.flags.Flags;
import com.android.modules.utils.BackgroundThread;
import com.android.modules.utils.build.SdkLevel;
import com.android.server.wifi.aware.PairingConfigManager;
import com.android.server.wifi.aware.WifiAwareMetrics;
import com.android.server.wifi.b2b.WifiRoamingModeManager;
import com.android.server.wifi.coex.CoexManager;
import com.android.server.wifi.hotspot2.PasspointManager;
import com.android.server.wifi.hotspot2.PasspointNetworkNominateHelper;
import com.android.server.wifi.hotspot2.PasspointObjectFactory;
import com.android.server.wifi.ml_connected_scorer.MlConnectedScorer;
import com.android.server.wifi.ml_connected_scorer2.MlConnectedScorer2;
import com.android.server.wifi.ml_connected_scorer.MlConnectedScorerHelper;
import com.android.server.wifi.ml_connected_scorer.RandomForestModule;
import com.android.server.wifi.ml_connected_scorer.WifiUsabilityClassifierFactory;
import com.android.server.wifi.mockwifi.MockWifiServiceUtil;
import com.android.server.wifi.nl80211.Nl80211Native;
import com.android.server.wifi.nl80211.Nl80211Proxy;
import com.android.server.wifi.nl80211.Nl80211Utils;
import com.android.server.wifi.p2p.SupplicantP2pIfaceHal;
import com.android.server.wifi.p2p.WifiP2pMetrics;
import com.android.server.wifi.p2p.WifiP2pMonitor;
import com.android.server.wifi.p2p.WifiP2pNative;
import com.android.server.wifi.rtt.RttMetrics;
import com.android.server.wifi.rtt.RttServiceImpl;
import com.android.server.wifi.usd.UsdRequestManager;
import com.android.server.wifi.util.KeystoreWrapper;
import com.android.server.wifi.util.LastCallerInfoManager;
import com.android.server.wifi.util.LruConnectionTracker;
import com.android.server.wifi.util.NetdWrapper;
import com.android.server.wifi.util.SettingsMigrationDataHolder;
import com.android.server.wifi.util.WifiPermissionsUtil;
import com.android.server.wifi.util.WifiPermissionsWrapper;
import com.android.server.wifi.util.WorkSourceHelper;
import com.android.wifi.flags.FeatureFlags;
import com.android.wifi.resources.R;

import java.io.BufferedReader;
import java.io.FileNotFoundException;
import java.io.FileReader;
import java.security.KeyStore;
import java.security.KeyStoreException;
import java.security.NoSuchProviderException;
import java.util.Random;

/**
 *  WiFi dependency injector. To be used for accessing various WiFi class instances and as a
 *  handle for mock injection.
 *
 *  Some WiFi class instances currently depend on having a Looper from a HandlerThread that has
 *  been started. To accommodate this, we have a two-phased approach to initialize and retrieve
 *  an instance of the WifiInjector.
 */
public class WifiInjector {
    private static final String TAG = "WifiInjector";
    private static final String BOOT_DEFAULT_WIFI_COUNTRY_CODE = "ro.boot.wificountrycode";
    /**
     * Maximum number in-memory store network connection order;
     */
    private static final int MAX_RECENTLY_CONNECTED_NETWORK = 100;

    private final WifiDeviceStateChangeManager mWifiDeviceStateChangeManager;
    private final WifiDevicePolicyChangeManager mWifiDevicePolicyChangeManager;
    private final PasspointNetworkNominateHelper mNominateHelper;
    private final AlarmManager mAlarmManager;

    private static NetworkCapabilities.Builder makeBaseNetworkCapatibilitiesFilterBuilder() {
        NetworkCapabilities.Builder builder = new NetworkCapabilities.Builder()
                .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
                .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                .addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
                .addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_ROAMING)
                .addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_CONGESTED)
                .addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_SUSPENDED)
                .setLinkUpstreamBandwidthKbps(1024 * 1024)
                .setLinkDownstreamBandwidthKbps(1024 * 1024)
                .setNetworkSpecifier(new MatchAllNetworkSpecifier());
        if (SdkLevel.isAtLeastS()) {
            builder.addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VCN_MANAGED);
        }
        return builder;
    }

    @VisibleForTesting
    public static final NetworkCapabilities REGULAR_NETWORK_CAPABILITIES_FILTER =
            makeBaseNetworkCapatibilitiesFilterBuilder()
                    .addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_RESTRICTED)
                    .build();

    private static NetworkCapabilities makeOemNetworkCapatibilitiesFilter() {
        NetworkCapabilities.Builder builder =
                makeBaseNetworkCapatibilitiesFilterBuilder()
                .addCapability(NetworkCapabilities.NET_CAPABILITY_OEM_PAID);
        if (SdkLevel.isAtLeastS()) {
            // OEM_PRIVATE capability was only added in Android S.
            builder.addCapability(NetworkCapabilities.NET_CAPABILITY_OEM_PRIVATE);
        }
        return builder.build();
    }

    private static final NetworkCapabilities OEM_NETWORK_CAPABILITIES_FILTER =
            makeOemNetworkCapatibilitiesFilter();

    private static final NetworkCapabilities RESTRICTED_NETWORK_CAPABILITIES_FILTER =
            makeBaseNetworkCapatibilitiesFilterBuilder()
                    .removeCapability(NetworkCapabilities.NET_CAPABILITY_NOT_RESTRICTED)
                    .build();


    static WifiInjector sWifiInjector = null;

    private final WifiContext mContext;
    private final BatteryStatsManager mBatteryStats;
    private final FrameworkFacade mFrameworkFacade = new FrameworkFacade();
    private final DeviceConfigFacade mDeviceConfigFacade;
    private final FeatureFlags mFeatureFlags;
    private final UserManager mUserManager;
    private final HandlerThread mWifiHandlerThread;
    private final HandlerThread mPasspointProvisionerHandlerThread;
    private final HandlerThread mWifiDiagnosticsHandlerThread;
    private final WifiTrafficPoller mWifiTrafficPoller;
    private final WifiCountryCode mCountryCode;
    private final BackupManagerProxy mBackupManagerProxy = new BackupManagerProxy();
    private final WifiApConfigStore mWifiApConfigStore;
    private final WifiNative mWifiNative;
    private final WifiMonitor mWifiMonitor;
    private final WifiP2pNative mWifiP2pNative;
    private final WifiP2pMonitor mWifiP2pMonitor;
    private final SupplicantStaIfaceHal mSupplicantStaIfaceHal;
    private final SupplicantP2pIfaceHal mSupplicantP2pIfaceHal;
    private final HostapdHal mHostapdHal;
    private final WifiVendorHal mWifiVendorHal;
    private final ScoringParams mScoringParams;
    private final ActiveModeWarden mActiveModeWarden;
    private final WifiSettingsStore mSettingsStore;
    private final OpenNetworkNotifier mOpenNetworkNotifier;
    private final WifiLockManager mLockManager;
    private final Nl80211Native mNl80211Native;
    private final Clock mClock = new Clock();
    private final WifiMetrics mWifiMetrics;
    private final WifiP2pMetrics mWifiP2pMetrics;
    private final WifiLastResortWatchdog mWifiLastResortWatchdog;
    private final PropertyService mPropertyService = new SystemPropertyService();
    private final BuildProperties mBuildProperties = new SystemBuildProperties();
    private final WifiBackupRestore mWifiBackupRestore;
    private final BackupRestoreController mBackupRestoreController;
    // This will only be null if SdkLevel is not at least S
    @Nullable private final CoexManager mCoexManager;
    private final SoftApBackupRestore mSoftApBackupRestore;
    private final WifiSettingsBackupRestore mWifiSettingsBackupRestore;
    private final WifiMulticastLockManager mWifiMulticastLockManager;
    private final WifiConfigStore mWifiConfigStore;
    private final WifiKeyStore mWifiKeyStore;
    private final WifiConfigManager mWifiConfigManager;
    private final WifiConnectivityHelper mWifiConnectivityHelper;
    private final LocalLog mConnectivityLocalLog;
    private final LocalLog mWifiHandlerLocalLog;
    private final ThroughputScorer mThroughputScorer;
    private final WifiNetworkSelector mWifiNetworkSelector;
    private final SavedNetworkNominator mSavedNetworkNominator;
    private final NetworkSuggestionNominator mNetworkSuggestionNominator;
    private final ClientModeManagerBroadcastQueue mBroadcastQueue;
    private WifiScanner mWifiScanner;
    private MockWifiServiceUtil mMockWifiModem;
    private final WifiPermissionsWrapper mWifiPermissionsWrapper;
    private final WifiPermissionsUtil mWifiPermissionsUtil;
    private final PasspointManager mPasspointManager;
    private final HalDeviceManager mHalDeviceManager;
    private final WifiStateTracker mWifiStateTracker;
    private final SelfRecovery mSelfRecovery;
    private final WakeupController mWakeupController;
    private final ScanRequestProxy mScanRequestProxy;
    private final SarManager mSarManager;
    private final WifiDiagnostics mWifiDiagnostics;
    private final WifiDataStall mWifiDataStall;
    private final NetworkPreEvaluationManager mNetworkPreEvaluationManager;
    private final WifiScoreCard mWifiScoreCard;
    private final WifiNetworkSuggestionsManager mWifiNetworkSuggestionsManager;
    private final DppMetrics mDppMetrics;
    private final DppManager mDppManager;
    private final WifiPulledAtomLogger mWifiPulledAtomLogger;
    private IpMemoryStore mIpMemoryStore;
    private final WifiThreadRunner mWifiThreadRunner;
    private final WifiBlocklistMonitor mWifiBlocklistMonitor;
    private final MacAddressUtil mMacAddressUtil = new MacAddressUtil(new KeystoreWrapper());
    private final MboOceController mMboOceController;
    private final WifiPseudonymManager mWifiPseudonymManager;
    private final WifiCarrierInfoManager mWifiCarrierInfoManager;
    private final WifiChannelUtilization mWifiChannelUtilizationScan;
    private final KeyStore mKeyStore;
    private final ConnectionFailureNotificationBuilder mConnectionFailureNotificationBuilder;
    private final ThroughputPredictor mThroughputPredictor;
    private NetdWrapper mNetdWrapper;
    private final WifiHealthMonitor mWifiHealthMonitor;
    private final WifiSettingsConfigStore mSettingsConfigStore;
    private final WifiScanAlwaysAvailableSettingsCompatibility
            mWifiScanAlwaysAvailableSettingsCompatibility;
    private final SettingsMigrationDataHolder mSettingsMigrationDataHolder;
    private final LruConnectionTracker mLruConnectionTracker;
    private final WifiConnectivityManager mWifiConnectivityManager;
    private final ConnectedScorerHelper mConnectedScorerHelper;
    private final ExternalPnoScanRequestManager mExternalPnoScanRequestManager;
    private final ConnectHelper mConnectHelper;
    private final ConnectionFailureNotifier mConnectionFailureNotifier;
    private final WifiNetworkFactory mWifiNetworkFactory;
    private final UntrustedWifiNetworkFactory mUntrustedWifiNetworkFactory;
    private final OemWifiNetworkFactory mOemWifiNetworkFactory;
    private final RestrictedWifiNetworkFactory mRestrictedWifiNetworkFactory;
    private final MultiInternetWifiNetworkFactory mMultiInternetWifiNetworkFactory;
    private final WifiP2pConnection mWifiP2pConnection;
    private final WifiGlobals mWifiGlobals;
    private final SimRequiredNotifier mSimRequiredNotifier;
    private final WrongPasswordNotifier mWrongPasswordNotifier;
    private final DefaultClientModeManager mDefaultClientModeManager;
    private final AdaptiveConnectivityEnabledSettingObserver
            mAdaptiveConnectivityEnabledSettingObserver;
    private final MakeBeforeBreakManager mMakeBeforeBreakManager;
    private final MultiInternetManager mMultiInternetManager;
    private final ClientModeImplMonitor mCmiMonitor = new ClientModeImplMonitor();
    private final ExternalScoreUpdateObserverProxy mExternalScoreUpdateObserverProxy;
    private final WifiNotificationManager mWifiNotificationManager;
    private final LastCallerInfoManager mLastCallerInfoManager;
    private final InterfaceConflictManager mInterfaceConflictManager;
    private final AfcManager mAfcManager;
    private final WifiContext mContextWithAttributionTag;
    private final AfcLocationUtil mAfcLocationUtil;
    private final AfcClient mAfcClient;
    @NonNull private final WifiDialogManager mWifiDialogManager;
    @NonNull private final FocusedDisplayRepository mFocusedDisplayRepository;
    @NonNull private final SsidTranslator mSsidTranslator;
    @NonNull private final ApplicationQosPolicyRequestHandler mApplicationQosPolicyRequestHandler;
    private final WifiRoamingModeManager mWifiRoamingModeManager;
    private final TwtManager mTwtManager;
    private final WifiVoipDetector mWifiVoipDetector;
    private final boolean mHasActiveModem;
    private final RunnerHandler mWifiHandler;
    private boolean mVerboseLoggingEnabled;
    private WifiUsabilityClassifierFactory mWifiUsabilityClassifierFactory;
    private final PairingConfigManager mPairingConfigManager;
    private final MainlineSupplicantAidlManager mMainlineSupplicant;
    private RttServiceImpl mRttServiceImpl;
    private UsdRequestManager mUsdRequestManager;
    private final WifiPowerStatsManager mWifiPowerStatsManager;
    private final DeviceMobilityDetectionNotifier mDeviceMobilityDetectionNotifier;

    public WifiInjector(WifiContext context) {
        if (context == null) {
            throw new IllegalStateException(
                    "WifiInjector should not be initialized with a null Context.");
        }
        com.android.net.module.util.ModuleFlagProvider.setFlagProvider(
                new com.android.server.wifi.util.WifiModuleFlagProvider());

        if (sWifiInjector != null) {
            throw new IllegalStateException(
                    "WifiInjector was already created, use getInstance instead.");
        }

        sWifiInjector = this;
        mLastCallerInfoManager = new LastCallerInfoManager();
        mContext = context;
        mAlarmManager = mContext.getSystemService(AlarmManager.class);

        // Now create and start handler threads
        mWifiHandlerThread = new HandlerThread("WifiHandlerThread");
        mWifiHandlerThread.start();
        Looper wifiLooper = mWifiHandlerThread.getLooper();
        mWifiHandlerLocalLog = new LocalLog(1024);
        WifiAwareMetrics awareMetrics = new WifiAwareMetrics(mClock);
        RttMetrics rttMetrics = new RttMetrics(mClock);
        mDppMetrics = new DppMetrics();
        mWifiMonitor = new WifiMonitor();
        mBatteryStats = context.getSystemService(BatteryStatsManager.class);
        mWifiP2pMetrics = new WifiP2pMetrics(mClock, mContext);
        mWifiHandler = new RunnerHandler(wifiLooper, context.getResources().getInteger(
                R.integer.config_wifiConfigurationWifiRunnerThresholdInMs),
                mWifiHandlerLocalLog);
        mWifiThreadRunner = new WifiThreadRunner(mWifiHandler);
        mWifiDeviceStateChangeManager = new WifiDeviceStateChangeManager(context, mWifiThreadRunner,
                this);
        mWifiGlobals = new WifiGlobals(mContext);
        mWifiUsabilityClassifierFactory =
                new WifiUsabilityClassifierFactory(mContext, new RandomForestModule());
        mWifiMetrics = new WifiMetrics(mContext, mFrameworkFacade, mClock, wifiLooper,
                awareMetrics, rttMetrics, new WifiPowerMetrics(mBatteryStats), mWifiP2pMetrics,
                mDppMetrics, mWifiMonitor, mWifiDeviceStateChangeManager, mWifiGlobals);

        mWifiDiagnosticsHandlerThread = new HandlerThread("WifiDiagnostics");
        mWifiDiagnosticsHandlerThread.start();


        mWifiNotificationManager = new WifiNotificationManager(mContext);
        mScoringParams = new ScoringParams(mContext);
        mWifiChannelUtilizationScan = new WifiChannelUtilization(mClock, mContext);
        mSettingsMigrationDataHolder = new SettingsMigrationDataHolder(mContext);
        mConnectionFailureNotificationBuilder = new ConnectionFailureNotificationBuilder(
                mContext, mFrameworkFacade);

        mWifiPermissionsWrapper = new WifiPermissionsWrapper(mContext);
        mUserManager = mContext.getSystemService(UserManager.class);
        mWifiPermissionsUtil = new WifiPermissionsUtil(mWifiPermissionsWrapper, mContext,
                mUserManager, this);
        mWifiBackupRestore = new WifiBackupRestore(mWifiPermissionsUtil);
        mSoftApBackupRestore = new SoftApBackupRestore(mContext, mSettingsMigrationDataHolder);
        mWifiStateTracker = new WifiStateTracker(mBatteryStats);
        mFocusedDisplayRepository = new FocusedDisplayRepository(
                mContext.getSystemService(ActivityManager.class));
        mWifiDialogManager = new WifiDialogManager(mContext, mWifiThreadRunner, mFrameworkFacade,
                this);
        mSsidTranslator = new SsidTranslator(mContext, mWifiHandler);
        mPasspointProvisionerHandlerThread =
                new HandlerThread("PasspointProvisionerHandlerThread");
        mPasspointProvisionerHandlerThread.start();
        mDeviceConfigFacade = new DeviceConfigFacade(mContext, mWifiHandler, mWifiMetrics);
        mFeatureFlags = mDeviceConfigFacade.getFeatureFlags();
        // TODO(b/410797147): Change to SdkLevel.isAtLeastD() once the D SDK is available.
        if (SdkLevel.isAtLeastC()
                && android.app.admin.flags.Flags.policyStreamliningSubscriptions()) {
            mWifiDevicePolicyChangeManager =
                    new WifiDevicePolicyChangeManager(
                            mContext, mWifiThreadRunner, this);
        } else {
            mWifiDevicePolicyChangeManager = null;
        }
        mAdaptiveConnectivityEnabledSettingObserver =
                new AdaptiveConnectivityEnabledSettingObserver(mWifiHandler, mWifiMetrics,
                        mFrameworkFacade, mContext);
        // Modules interacting with Native.
        mHalDeviceManager = new HalDeviceManager(mContext, mClock, this, mWifiHandler);
        mMainlineSupplicant = new MainlineSupplicantAidlManager(this);
        mInterfaceConflictManager = new InterfaceConflictManager(this, mContext, mFrameworkFacade,
                mHalDeviceManager, mWifiThreadRunner, mWifiDialogManager, new LocalLog(
                mContext.getSystemService(ActivityManager.class).isLowRamDevice() ? 128 : 256));
        mWifiVendorHal = new WifiVendorHal(mContext, mHalDeviceManager, mWifiHandler, mWifiGlobals,
                mSsidTranslator);
        mSupplicantStaIfaceHal = new SupplicantStaIfaceHal(
                mContext, mWifiMonitor, mFrameworkFacade, mWifiHandler, mClock, mWifiMetrics,
                mWifiGlobals, mSsidTranslator, this);
        mHostapdHal = new HostapdHal(mContext, mWifiHandler);
        Nl80211Proxy nl80211Proxy = new Nl80211Proxy(mWifiHandler, mWifiMetrics);
        boolean isWificondMigrationEnabled = Environment.isSdkAtLeastC()
                && mContext.getResources().getBoolean(R.bool.config_wificondMigrationEnabled);
        // Force enable the wificond migration if wificond is already disabled.
        if (!isWificondMigrationEnabled
                && SystemProperties.get("init.svc.wificond").isEmpty()) {
            Log.i(TAG, "Force enabling wificond migration due to wificond disabled.");
            isWificondMigrationEnabled = true;
        }
        mNl80211Native = new Nl80211Native(
                nl80211Proxy,
                new Nl80211Utils(nl80211Proxy),
                makeNetdWrapper(),
                (WifiNl80211Manager) mContext.getSystemService(Context.WIFI_NL80211_SERVICE),
                this,
                /* useWificond */ !isWificondMigrationEnabled);
        mWifiNative = new WifiNative(
                mWifiVendorHal, mSupplicantStaIfaceHal, mHostapdHal, mNl80211Native,
                mWifiMonitor, mPropertyService, mWifiMetrics,
                mWifiHandler, new Random(), mBuildProperties, this);
        mWifiP2pMonitor = new WifiP2pMonitor();
        mSupplicantP2pIfaceHal = new SupplicantP2pIfaceHal(mWifiP2pMonitor, mWifiGlobals, this);
        mWifiP2pNative = new WifiP2pNative(mNl80211Native, mWifiNative, mWifiMetrics,
                mWifiVendorHal, mSupplicantP2pIfaceHal, mHalDeviceManager, mPropertyService, this);
        SubscriptionManager subscriptionManager =
                mContext.getSystemService(SubscriptionManager.class);
        if (SdkLevel.isAtLeastS()) {
            mCoexManager = new CoexManager(mContext, mWifiNative, makeTelephonyManager(),
                    subscriptionManager, mContext.getSystemService(CarrierConfigManager.class),
                    mWifiHandler);
        } else {
            mCoexManager = null;
        }

        // Now get instances of all the objects that depend on the HandlerThreads
        mWifiTrafficPoller = new WifiTrafficPoller(mContext);
        // WifiConfigManager/Store objects and their dependencies.
        KeyStore keyStore = null;
        try {
            keyStore = AndroidKeyStoreProvider.getKeyStoreForUid(Process.WIFI_UID);
        } catch (KeyStoreException | NoSuchProviderException e) {
            Log.wtf(TAG, "Failed to load keystore", e);
        }
        mKeyStore = keyStore;
        mWifiKeyStore = new WifiKeyStore(mContext, mKeyStore, mFrameworkFacade);
        // New config store
        mWifiConfigStore = new WifiConfigStore(mClock, mWifiMetrics,
                WifiConfigStore.createSharedFiles(mFrameworkFacade.isNiapModeOn(mContext)));
        mWifiPseudonymManager =
                new WifiPseudonymManager(
                        mContext,
                        this,
                        mClock,
                        mAlarmManager,
                        wifiLooper);
        mWifiCarrierInfoManager = new WifiCarrierInfoManager(makeTelephonyManager(),
                subscriptionManager, this, mFrameworkFacade, mContext,
                mWifiConfigStore, mWifiHandler, mWifiMetrics, mClock, mWifiPseudonymManager);
        mPairingConfigManager = new PairingConfigManager(this);
        String l2KeySeed = Secure.getString(mContext.getContentResolver(), Secure.ANDROID_ID);
        mWifiScoreCard = new WifiScoreCard(mClock, l2KeySeed, mDeviceConfigFacade,
                mContext, mWifiGlobals, mScoringParams);
        mWifiMetrics.setWifiScoreCard(mWifiScoreCard);
        mLruConnectionTracker = new LruConnectionTracker(MAX_RECENTLY_CONNECTED_NETWORK,
                mContext);
        mWifiConnectivityHelper = new WifiConnectivityHelper(this);
        int maxLinesLowRam = mContext.getResources().getInteger(
                R.integer.config_wifiConnectivityLocalLogMaxLinesLowRam);
        int maxLinesHighRam = mContext.getResources().getInteger(
                R.integer.config_wifiConnectivityLocalLogMaxLinesHighRam);
        mConnectivityLocalLog = new LocalLog(
                mContext.getSystemService(ActivityManager.class).isLowRamDevice() ? maxLinesLowRam
                        : maxLinesHighRam);
        mWifiDiagnostics = new WifiDiagnostics(
                mContext, this, mWifiNative, mBuildProperties,
                new LastMileLogger(this), mClock,
                mWifiDiagnosticsHandlerThread.getLooper());
        mWifiLastResortWatchdog = new WifiLastResortWatchdog(this, mContext, mClock,
                mWifiMetrics, mWifiDiagnostics, wifiLooper,
                mDeviceConfigFacade, mWifiThreadRunner, mWifiMonitor);
        mWifiBlocklistMonitor =
                new WifiBlocklistMonitor(
                        mContext,
                        mWifiConnectivityHelper,
                        mWifiLastResortWatchdog,
                        mClock,
                        new LocalLog(
                                mContext.getSystemService(ActivityManager.class).isLowRamDevice()
                                        ? 128
                                        : 256),
                        mWifiScoreCard,
                        mScoringParams,
                        mWifiMetrics,
                        mWifiPermissionsUtil,
                        mWifiGlobals);
        mWifiMetrics.setWifiBlocklistMonitor(mWifiBlocklistMonitor);
        // Config Manager
        mWifiConfigManager =
                new WifiConfigManager(
                        mContext,
                        mWifiKeyStore,
                        mWifiConfigStore,
                        new NetworkListSharedStoreData(mContext, mWifiPermissionsUtil),
                        new NetworkListUserStoreData(mContext, mWifiPermissionsUtil),
                        new RandomizedMacStoreData(),
                        mLruConnectionTracker,
                        this,
                        mWifiHandler);
        mSettingsConfigStore = new WifiSettingsConfigStore(context, mWifiHandler,
                mSettingsMigrationDataHolder, mWifiConfigManager, mWifiConfigStore, mFeatureFlags,
                mFrameworkFacade, mUserManager);
        mWifiSettingsBackupRestore = new WifiSettingsBackupRestore(mSettingsConfigStore);
        mSettingsStore = new WifiSettingsStore(mContext, mSettingsConfigStore, mWifiThreadRunner,
                mFrameworkFacade, mWifiNotificationManager, mDeviceConfigFacade,
                mWifiMetrics, mClock);
        mWifiMetrics.setWifiConfigManager(mWifiConfigManager);
        mWifiMetrics.setWifiSettingsStore(mSettingsStore);

        mWifiMetrics.setScoringParams(mScoringParams);
        mThroughputPredictor = new ThroughputPredictor(mContext);
        mScanRequestProxy = new ScanRequestProxy(mContext,
                mContext.getSystemService(AppOpsManager.class),
                mContext.getSystemService(ActivityManager.class),
                this, mWifiConfigManager, mWifiPermissionsUtil, mWifiMetrics, mClock,
                mWifiThreadRunner, mSettingsConfigStore);
        mWifiBlocklistMonitor.setScanRequestProxy(mScanRequestProxy);
        mSarManager = new SarManager(mContext, makeTelephonyManager(), wifiLooper,
                mWifiNative, mWifiDeviceStateChangeManager);
        mWifiNetworkSelector = new WifiNetworkSelector(mContext, mWifiScoreCard, mScoringParams,
                mWifiConfigManager, mClock, mConnectivityLocalLog, mWifiMetrics, this,
                mThroughputPredictor, mWifiChannelUtilizationScan, mWifiGlobals,
                mScanRequestProxy, mWifiNative);
        CompatibilityScorer compatibilityScorer = new CompatibilityScorer(mScoringParams);
        mWifiNetworkSelector.registerCandidateScorer(compatibilityScorer);
        ScoreCardBasedScorer scoreCardBasedScorer = new ScoreCardBasedScorer(mScoringParams);
        mWifiNetworkSelector.registerCandidateScorer(scoreCardBasedScorer);
        BubbleFunScorer bubbleFunScorer = new BubbleFunScorer(mScoringParams);
        mWifiNetworkSelector.registerCandidateScorer(bubbleFunScorer);
        mThroughputScorer = new ThroughputScorer(mContext, mScoringParams);
        mWifiNetworkSelector.registerCandidateScorer(mThroughputScorer);
        mWifiMetrics.setWifiNetworkSelector(mWifiNetworkSelector);
        mWifiNetworkSuggestionsManager = new WifiNetworkSuggestionsManager(mContext, mWifiHandler,
                this, mWifiPermissionsUtil, mWifiConfigManager, mWifiConfigStore, mWifiMetrics,
                mWifiCarrierInfoManager, mWifiKeyStore, mLruConnectionTracker,
                mClock);
        mPasspointManager = new PasspointManager(mContext, this,
                mWifiHandler, mWifiNative, mWifiKeyStore, mClock, new PasspointObjectFactory(),
                mWifiConfigManager, mWifiConfigStore, mSettingsStore, mWifiMetrics,
                mWifiCarrierInfoManager, mMacAddressUtil, mWifiPermissionsUtil);
        mNominateHelper =
                new PasspointNetworkNominateHelper(mPasspointManager, mWifiConfigManager,
                        mConnectivityLocalLog, mWifiCarrierInfoManager, mContext.getResources(),
                        mClock);
        mPasspointManager.setPasspointNetworkNominateHelper(mNominateHelper);
        mSavedNetworkNominator = new SavedNetworkNominator(
                mWifiConfigManager, mConnectivityLocalLog, mWifiCarrierInfoManager,
                mWifiPseudonymManager, mWifiPermissionsUtil, mWifiNetworkSuggestionsManager,
                mWifiDeviceStateChangeManager);
        mNetworkSuggestionNominator = new NetworkSuggestionNominator(mWifiNetworkSuggestionsManager,
                mWifiConfigManager, mConnectivityLocalLog, mWifiCarrierInfoManager,
                mWifiPseudonymManager, mWifiMetrics, mWifiDeviceStateChangeManager);

        mWifiMetrics.setPasspointManager(mPasspointManager);
        WifiChannelUtilization wifiChannelUtilizationConnected =
                new WifiChannelUtilization(mClock, mContext);
        mWifiMetrics.setWifiChannelUtilization(wifiChannelUtilizationConnected);
        mDefaultClientModeManager = new DefaultClientModeManager();
        mExternalScoreUpdateObserverProxy =
                new ExternalScoreUpdateObserverProxy(mWifiThreadRunner);
        mDppManager = new DppManager(this, mWifiHandler, mWifiNative,
                mWifiConfigManager, mContext, mDppMetrics, mScanRequestProxy, mWifiPermissionsUtil);
        mActiveModeWarden = new ActiveModeWarden(this, wifiLooper,
                mWifiNative, mDefaultClientModeManager, mBatteryStats, mWifiDiagnostics,
                mContext, mSettingsStore, mFrameworkFacade, mWifiPermissionsUtil, mWifiMetrics,
                mExternalScoreUpdateObserverProxy, mDppManager, mWifiGlobals);
        mWifiMetrics.setActiveModeWarden(mActiveModeWarden);
        mWifiBlocklistMonitor.setActiveModeWarden(mActiveModeWarden);
        mWifiHealthMonitor = new WifiHealthMonitor(mContext, this, mClock, mWifiConfigManager,
            mWifiScoreCard, mWifiHandler, mWifiNative, l2KeySeed, mDeviceConfigFacade,
            mActiveModeWarden);
        if (SdkLevel.isAtLeastV() && Flags.passCopiedCallStateList()
                && (mContext.getResources().getBoolean(R.bool.config_wifiVoipDetectionEnabled)
                        || (Environment.isSdkAtLeastC()
                                && mFeatureFlags.enableWifiVoipDetectionByDefault()))) {
            mWifiVoipDetector = new WifiVoipDetector(mContext, mWifiHandler, this,
                    mWifiCarrierInfoManager);
        } else {
            mWifiVoipDetector = null;
        }
        mWifiDataStall = new WifiDataStall(mWifiMetrics, mContext,
                mDeviceConfigFacade, wifiChannelUtilizationConnected, mClock, mWifiHandler,
                mThroughputPredictor, mActiveModeWarden, mCmiMonitor, mWifiGlobals,
                new WifiDataStallHelper(mDeviceConfigFacade), mWifiVoipDetector, mFeatureFlags);
        mWifiMetrics.setWifiDataStall(mWifiDataStall);
        mNetworkPreEvaluationManager = new NetworkPreEvaluationManager(mClock, mWifiDataStall,
                mWifiGlobals, mWifiHandler);
        mWifiMetrics.setWifiHealthMonitor(mWifiHealthMonitor);
        mWifiP2pConnection = new WifiP2pConnection(mContext, wifiLooper, mActiveModeWarden);
        mConnectHelper = new ConnectHelper(mActiveModeWarden, mWifiConfigManager);
        mBroadcastQueue = new ClientModeManagerBroadcastQueue(mActiveModeWarden, mContext);
        mMakeBeforeBreakManager = new MakeBeforeBreakManager(mActiveModeWarden, mFrameworkFacade,
                mContext, mCmiMonitor, mBroadcastQueue, mWifiMetrics);
        mOpenNetworkNotifier = new OpenNetworkNotifier(mContext,
                wifiLooper, mFrameworkFacade, mClock, mWifiMetrics,
                mWifiConfigManager, mWifiConfigStore, mConnectHelper,
                new ConnectToNetworkNotificationBuilder(mContext, mFrameworkFacade),
                mMakeBeforeBreakManager, mWifiNotificationManager, mWifiPermissionsUtil,
                mSettingsConfigStore, mFeatureFlags);
        mMultiInternetManager = new MultiInternetManager(mActiveModeWarden, mFrameworkFacade,
                mContext, mCmiMonitor, mSettingsStore, mWifiHandler, mClock);
        mExternalPnoScanRequestManager = new ExternalPnoScanRequestManager(mWifiHandler, mContext);
        mCountryCode = new WifiCountryCode(mContext, mActiveModeWarden, mWifiP2pMetrics,
                mCmiMonitor, mWifiNative, mSettingsConfigStore, mClock, mWifiPermissionsUtil,
                mWifiCarrierInfoManager);
        mWifiConnectivityManager = new WifiConnectivityManager(
                mContext, mScoringParams, mWifiConfigManager,
                mWifiNetworkSuggestionsManager, mWifiNetworkSelector,
                mWifiConnectivityHelper, mWifiLastResortWatchdog, mOpenNetworkNotifier,
                mWifiMetrics, mWifiHandler,
                mClock, mConnectivityLocalLog, mWifiScoreCard, mWifiBlocklistMonitor,
                mWifiChannelUtilizationScan, mPasspointManager, mMultiInternetManager,
                mDeviceConfigFacade, mActiveModeWarden, mFrameworkFacade, mWifiGlobals,
                mExternalPnoScanRequestManager, mSsidTranslator, mWifiPermissionsUtil,
                mWifiCarrierInfoManager, mCountryCode, mWifiDialogManager,
                mWifiDeviceStateChangeManager, mWifiNative);
        mConnectedScorerHelper = new ConnectedScorerHelper(mScoringParams, mWifiGlobals,
            mWifiConnectivityManager, mActiveModeWarden);
        mMboOceController = new MboOceController(makeTelephonyManager(), mActiveModeWarden,
                mWifiThreadRunner);
        mConnectionFailureNotifier = new ConnectionFailureNotifier(
                mContext, mFrameworkFacade, mWifiConfigManager,
                mWifiConnectivityManager, mWifiHandler,
                mWifiNotificationManager, mConnectionFailureNotificationBuilder,
                mWifiDialogManager);
        mWifiNetworkFactory = new WifiNetworkFactory(
                wifiLooper, mContext, REGULAR_NETWORK_CAPABILITIES_FILTER,
                (ActivityManager) mContext.getSystemService(Context.ACTIVITY_SERVICE),
                (AlarmManager) mContext.getSystemService(Context.ALARM_SERVICE),
                (AppOpsManager) mContext.getSystemService(Context.APP_OPS_SERVICE),
                mClock, this, mWifiConnectivityManager, mWifiConfigManager,
                mWifiConfigStore, mWifiPermissionsUtil, mWifiMetrics, mWifiNative,
                mActiveModeWarden, mConnectHelper, mCmiMonitor, mFrameworkFacade,
                mMultiInternetManager);
        // We can't filter untrusted network in the capabilities filter because a trusted
        // network would still satisfy a request that accepts untrusted ones.
        // We need a second network factory for untrusted network requests because we need a
        // different score filter for these requests.
        mUntrustedWifiNetworkFactory = new UntrustedWifiNetworkFactory(
                wifiLooper, mContext, REGULAR_NETWORK_CAPABILITIES_FILTER,
                mWifiConnectivityManager);
        mOemWifiNetworkFactory = new OemWifiNetworkFactory(
                wifiLooper, mContext, OEM_NETWORK_CAPABILITIES_FILTER,
                mWifiConnectivityManager);
        mRestrictedWifiNetworkFactory = new RestrictedWifiNetworkFactory(
                wifiLooper, mContext, RESTRICTED_NETWORK_CAPABILITIES_FILTER,
                mWifiConnectivityManager);
        mMultiInternetWifiNetworkFactory = new MultiInternetWifiNetworkFactory(
                wifiLooper, mContext, REGULAR_NETWORK_CAPABILITIES_FILTER,
                mFrameworkFacade, mAlarmManager,
                mWifiPermissionsUtil, mMultiInternetManager, mWifiConnectivityManager,
                mConnectivityLocalLog);
        mWifiScanAlwaysAvailableSettingsCompatibility =
                new WifiScanAlwaysAvailableSettingsCompatibility(mContext, mWifiHandler,
                        mSettingsStore, mActiveModeWarden, mFrameworkFacade);
        mWifiApConfigStore = new WifiApConfigStore(
                mContext, this, mWifiHandler, mBackupManagerProxy,
                mWifiConfigStore, mWifiConfigManager, mActiveModeWarden, mWifiMetrics);
        WakeupNotificationFactory wakeupNotificationFactory =
                new WakeupNotificationFactory(mContext, mFrameworkFacade);
        WakeupOnboarding wakeupOnboarding = new WakeupOnboarding(mContext, mWifiConfigManager,
                mWifiHandler, mFrameworkFacade, wakeupNotificationFactory,
                mWifiNotificationManager);
        mWakeupController = new WakeupController(mContext, mWifiHandler,
                new WakeupLock(mWifiConfigManager, mWifiMetrics.getWakeupMetrics(), mClock),
                new WakeupEvaluator(mScoringParams), wakeupOnboarding, mWifiConfigManager,
                mWifiConfigStore, mWifiNetworkSuggestionsManager, mWifiMetrics.getWakeupMetrics(),
                this, mFrameworkFacade, mClock, mActiveModeWarden, mFeatureFlags);
        mLockManager = new WifiLockManager(mContext, mBatteryStats, mActiveModeWarden,
                mFrameworkFacade, mWifiThreadRunner, mClock, mWifiMetrics, mDeviceConfigFacade,
                mWifiPermissionsUtil, mWifiDeviceStateChangeManager);
        mSelfRecovery = new SelfRecovery(mContext, mActiveModeWarden, mClock, mWifiNative,
                mWifiGlobals);
        mWifiMulticastLockManager = new WifiMulticastLockManager(mActiveModeWarden, mBatteryStats,
                wifiLooper, mContext, mClock, mWifiMetrics, mWifiPermissionsUtil);
        mApplicationQosPolicyRequestHandler = new ApplicationQosPolicyRequestHandler(
                mActiveModeWarden, mWifiNative, mWifiHandlerThread, mContext);
        mWifiPowerStatsManager = new WifiPowerStatsManager(mNl80211Native, mActiveModeWarden);
        mWifiMetrics.setWifiPowerStatsManager(mWifiPowerStatsManager);

        // Register the various network Nominators with the network selector.
        mWifiNetworkSelector.registerNetworkNominator(mSavedNetworkNominator);
        mWifiNetworkSelector.registerNetworkNominator(mNetworkSuggestionNominator);

        mSimRequiredNotifier = new SimRequiredNotifier(mContext, mFrameworkFacade,
                mWifiNotificationManager);
        mWrongPasswordNotifier = new WrongPasswordNotifier(mContext, mFrameworkFacade,
                mWifiNotificationManager);
        mWifiPulledAtomLogger = new WifiPulledAtomLogger(
                mContext.getSystemService(StatsManager.class), mWifiHandler,
                mContext, this);
        mAfcLocationUtil = new AfcLocationUtil();
        mAfcClient = new AfcClient(BackgroundThread.getHandler());
        mContextWithAttributionTag = new WifiContext(
                mContext.createAttributionContext("WifiService"));
        // The context needs to have an Attribution Tag set to get the current location using
        // {@link LocationManager#getCurrentLocation}, so we need to pass mContextWithAttributionTag
        // instead of mContext to the AfcManager.
        mAfcManager = new AfcManager(mContextWithAttributionTag, this);
        mWifiRoamingModeManager = new WifiRoamingModeManager(mWifiNative,
                mActiveModeWarden, new WifiRoamingConfigStore(mWifiConfigManager,
                mWifiConfigStore));

        mTwtManager = new TwtManager(this, mCmiMonitor, mWifiNative, mWifiHandler, mClock,
                WifiTwtSession.MAX_TWT_SESSIONS, 1);
        mBackupRestoreController =
                new BackupRestoreController(mWifiSettingsBackupRestore, mClock);
        mDeviceMobilityDetectionNotifier = new DeviceMobilityDetectionNotifier(mContext,
                mFrameworkFacade, mWifiNotificationManager);
        mHasActiveModem = makeTelephonyManager().getActiveModemCount() > 0;

    }

    /**
     * Obtain an instance of the WifiInjector class.
     *
     * This is the generic method to get an instance of the class. The first instance should be
     * retrieved using the getInstanceWithContext method.
     */
    @Keep
    public static WifiInjector getInstance() {
        if (sWifiInjector == null) {
            throw new IllegalStateException(
                    "Attempted to retrieve a WifiInjector instance before constructor was called.");
        }
        return sWifiInjector;
    }

    /**
     * Enable verbose logging in Injector objects. Called from the WifiServiceImpl (based on
     * binder call).
     */
    public void enableVerboseLogging(boolean verboseEnabled, boolean halVerboseEnabled) {
        Log.i(TAG, "enableVerboseLogging " + verboseEnabled + " hal " + halVerboseEnabled);
        mVerboseLoggingEnabled = verboseEnabled;
        mWifiLastResortWatchdog.enableVerboseLogging(verboseEnabled);
        mWifiBackupRestore.enableVerboseLogging(verboseEnabled);
        mHalDeviceManager.enableVerboseLogging(verboseEnabled);
        mScanRequestProxy.enableVerboseLogging(verboseEnabled);
        mInterfaceConflictManager.enableVerboseLogging(verboseEnabled);
        mWakeupController.enableVerboseLogging(verboseEnabled);
        mWifiNetworkSuggestionsManager.enableVerboseLogging(verboseEnabled);
        LogcatLog.enableVerboseLogging(verboseEnabled);
        mDppManager.enableVerboseLogging(verboseEnabled);
        mWifiCarrierInfoManager.enableVerboseLogging(verboseEnabled);
        mWifiPseudonymManager.enableVerboseLogging(verboseEnabled);
        mCountryCode.enableVerboseLogging(verboseEnabled);
        mWifiDiagnostics.enableVerboseLogging(verboseEnabled, halVerboseEnabled);
        mWifiMonitor.enableVerboseLogging(verboseEnabled);
        mWifiNative.enableVerboseLogging(verboseEnabled, halVerboseEnabled);
        mWifiConfigManager.enableVerboseLogging(verboseEnabled);
        mPasspointManager.enableVerboseLogging(verboseEnabled);
        mWifiNetworkFactory.enableVerboseLogging(verboseEnabled);
        mMboOceController.enableVerboseLogging(verboseEnabled);
        mWifiScoreCard.enableVerboseLogging(verboseEnabled);
        mWifiHealthMonitor.enableVerboseLogging(verboseEnabled);
        mThroughputPredictor.enableVerboseLogging(verboseEnabled);
        mWifiDataStall.enableVerboseLogging(verboseEnabled);
        mNetworkPreEvaluationManager.enableVerboseLogging(verboseEnabled);
        mWifiPowerStatsManager.enableVerboseLogging(verboseEnabled);
        mWifiConnectivityManager.enableVerboseLogging(verboseEnabled);
        mThroughputScorer.enableVerboseLogging(verboseEnabled);
        mWifiNetworkSelector.enableVerboseLogging(verboseEnabled);
        mMakeBeforeBreakManager.setVerboseLoggingEnabled(verboseEnabled);
        mMultiInternetManager.setVerboseLoggingEnabled(verboseEnabled);
        mBroadcastQueue.setVerboseLoggingEnabled(verboseEnabled);
        if (SdkLevel.isAtLeastS()) {
            mCoexManager.enableVerboseLogging(verboseEnabled);
        }
        mWifiPermissionsUtil.enableVerboseLogging(verboseEnabled);
        mWifiDialogManager.enableVerboseLogging(verboseEnabled);
        mExternalPnoScanRequestManager.enableVerboseLogging(verboseEnabled);
        mMultiInternetWifiNetworkFactory.enableVerboseLogging(verboseEnabled);
        mWifiRoamingModeManager.enableVerboseLogging(verboseEnabled);
        mWifiHandler.enableVerboseLogging(verboseEnabled);
        mWifiApConfigStore.enableVerboseLogging(verboseEnabled);
        mSettingsConfigStore.enableVerboseLogging(verboseEnabled);
    }

    public UserManager getUserManager() {
        return mUserManager;
    }

    public WifiMetrics getWifiMetrics() {
        return mWifiMetrics;
    }

    public WifiP2pMetrics getWifiP2pMetrics() {
        return mWifiP2pMetrics;
    }

    public SupplicantStaIfaceHal getSupplicantStaIfaceHal() {
        return mSupplicantStaIfaceHal;
    }

    public BackupManagerProxy getBackupManagerProxy() {
        return mBackupManagerProxy;
    }

    public FrameworkFacade getFrameworkFacade() {
        return mFrameworkFacade;
    }

    public HandlerThread getPasspointProvisionerHandlerThread() {
        return mPasspointProvisionerHandlerThread;
    }

    public HandlerThread getWifiHandlerThread() {
        return mWifiHandlerThread;
    }

    public MockWifiServiceUtil getMockWifiServiceUtil() {
        return mMockWifiModem;
    }

    public void setMockWifiServiceUtil(MockWifiServiceUtil mockWifiServiceUtil) {
        mMockWifiModem = mockWifiServiceUtil;
    }

    public WifiTrafficPoller getWifiTrafficPoller() {
        return mWifiTrafficPoller;
    }

    public WifiCountryCode getWifiCountryCode() {
        return mCountryCode;
    }

    public WifiApConfigStore getWifiApConfigStore() {
        return mWifiApConfigStore;
    }

    public SarManager getSarManager() {
        return mSarManager;
    }
    @Keep
    public ActiveModeWarden getActiveModeWarden() {
        return mActiveModeWarden;
    }

    public WifiSettingsStore getWifiSettingsStore() {
        return mSettingsStore;
    }

    public WifiLockManager getWifiLockManager() {
        return mLockManager;
    }

    public WifiLastResortWatchdog getWifiLastResortWatchdog() {
        return mWifiLastResortWatchdog;
    }

    public Clock getClock() {
        return mClock;
    }

    public WifiBackupRestore getWifiBackupRestore() {
        return mWifiBackupRestore;
    }

    public SoftApBackupRestore getSoftApBackupRestore() {
        return mSoftApBackupRestore;
    }

    public WifiMulticastLockManager getWifiMulticastLockManager() {
        return mWifiMulticastLockManager;
    }
    @Keep
    public WifiConfigManager getWifiConfigManager() {
        return mWifiConfigManager;
    }

    public PasspointManager getPasspointManager() {
        return mPasspointManager;
    }

    public WakeupController getWakeupController() {
        return mWakeupController;
    }

    public ScoringParams getScoringParams() {
        return mScoringParams;
    }

    public WifiScoreCard getWifiScoreCard() {
        return mWifiScoreCard;
    }

    public TelephonyManager makeTelephonyManager() {
        return mContext.getSystemService(TelephonyManager.class);
    }

    /**
     * Returns BatteryManager service
     */
    public BatteryManager makeBatteryManager() {
        return mContext.getSystemService(BatteryManager.class);
    }

    @Keep
    public WifiCarrierInfoManager getWifiCarrierInfoManager() {
        return mWifiCarrierInfoManager;
    }

    public WifiPseudonymManager getWifiPseudonymManager() {
        return mWifiPseudonymManager;
    }

    public DppManager getDppManager() {
        return mDppManager;
    }

    public WrongPasswordNotifier getWrongPasswordNotifier() {
        return mWrongPasswordNotifier;
    }

    /**
     * Create a WifiShellCommand.
     *
     * @param wifiService WifiServiceImpl object shell commands get sent to.
     * @return an instance of WifiShellCommand
     */
    public WifiShellCommand makeWifiShellCommand(WifiServiceImpl wifiService) {
        return new WifiShellCommand(this, wifiService, mContext,
                mWifiGlobals, mWifiThreadRunner);
    }

    /**
     * Create a SoftApManager.
     *
     * @param config SoftApModeConfiguration object holding the config and mode
     * @return an instance of SoftApManager
     */
    public SoftApManager makeSoftApManager(
            @NonNull ActiveModeManager.Listener<SoftApManager> listener,
            @NonNull WifiServiceImpl.SoftApCallbackInternal callback,
            @NonNull SoftApModeConfiguration config,
            @NonNull WorkSource requestorWs,
            @NonNull ActiveModeManager.SoftApRole role,
            boolean verboseLoggingEnabled) {
        return new SoftApManager(mContext, mWifiHandlerThread.getLooper(), mFrameworkFacade,
                mWifiNative, this, mCoexManager, mInterfaceConflictManager,
                listener, callback, mWifiApConfigStore,
                config, mWifiMetrics, mSarManager, mWifiDiagnostics,
                new SoftApNotifier(mContext, mFrameworkFacade, mWifiNotificationManager),
                mCmiMonitor, mActiveModeWarden, mClock.getElapsedSinceBootMillis(),
                requestorWs, role, verboseLoggingEnabled);
    }

    /**
     * Create a ClientModeImpl
     * @param ifaceName interface name for the ClientModeImpl
     * @param clientModeManager ClientModeManager that will own the ClientModeImpl
     */
    public ClientModeImpl makeClientModeImpl(
            @NonNull String ifaceName,
            @NonNull ConcreteClientModeManager clientModeManager,
            boolean verboseLoggingEnabled) {
        ExtendedWifiInfo wifiInfo = new ExtendedWifiInfo(mWifiGlobals, ifaceName);
        SupplicantStateTracker supplicantStateTracker = new SupplicantStateTracker(
                mContext, mWifiConfigManager, mBatteryStats, mWifiHandlerThread.getLooper(),
                mWifiMonitor, ifaceName, clientModeManager, mBroadcastQueue);
        supplicantStateTracker.enableVerboseLogging(verboseLoggingEnabled);
        MlConnectedScorer mlConnectedScorer = new MlConnectedScorer(mWifiUsabilityClassifierFactory,
                new MlConnectedScorerHelper(), mFeatureFlags);
        MlConnectedScorer2 mlConnectedScorer2 = null;
        if (mFeatureFlags.newMlScorer()) {
            com.android.server.wifi.ml_connected_scorer2.MlConnectedScorerHelper helper =
                    new com.android.server.wifi.ml_connected_scorer2.MlConnectedScorerHelper();
            com.android.server.wifi.ml_connected_scorer2.RandomForestModule randomForestModule =
                    new com.android.server.wifi.ml_connected_scorer2.RandomForestModule();
            com.android.server.wifi.ml_connected_scorer2.WifiUsabilityClassifierFactory factory =
                    new com.android.server.wifi.ml_connected_scorer2.WifiUsabilityClassifierFactory(
                            mContext, randomForestModule);
            mlConnectedScorer2 = new MlConnectedScorer2(factory,
                    helper, mScoringParams, mWifiVoipDetector, mWifiGlobals);
        }
        return new ClientModeImpl(mContext, mWifiMetrics, mClock,
                mWifiScoreCard, mWifiStateTracker, mWifiPermissionsUtil, mWifiConfigManager,
                mPasspointManager, mWifiMonitor, mWifiDiagnostics,
                mWifiDataStall, mScoringParams, mWifiThreadRunner,
                mWifiNetworkSuggestionsManager, mWifiHealthMonitor, mThroughputPredictor,
                mDeviceConfigFacade, mScanRequestProxy, wifiInfo, mWifiConnectivityManager,
                mWifiBlocklistMonitor, mConnectionFailureNotifier,
                REGULAR_NETWORK_CAPABILITIES_FILTER, mWifiNetworkFactory,
                mUntrustedWifiNetworkFactory, mOemWifiNetworkFactory, mRestrictedWifiNetworkFactory,
                mMultiInternetManager, mWifiLastResortWatchdog, mWakeupController,
                mLockManager, mFrameworkFacade, mWifiHandlerThread.getLooper(),
                mWifiNative, mWrongPasswordNotifier,
                mWifiTrafficPoller, mClock.getElapsedSinceBootMillis(),
                mBatteryStats, supplicantStateTracker, mMboOceController, mWifiCarrierInfoManager,
                mWifiPseudonymManager,
                new EapFailureNotifier(mContext, mFrameworkFacade, mWifiCarrierInfoManager,
                        mWifiNotificationManager, mWifiGlobals),
                mSimRequiredNotifier,
                new WifiScoreReport(mScoringParams, mClock, mWifiMetrics, wifiInfo,
                        mWifiNative, mWifiBlocklistMonitor, mWifiThreadRunner, mWifiScoreCard,
                        mDeviceConfigFacade, mContext, mAdaptiveConnectivityEnabledSettingObserver,
                        ifaceName, mExternalScoreUpdateObserverProxy, mSettingsStore, mWifiGlobals,
                        mActiveModeWarden, mWifiConnectivityManager, mWifiConfigManager,
                        mConnectedScorerHelper, mlConnectedScorer, mlConnectedScorer2,
                        mNetworkPreEvaluationManager),
                mWifiP2pConnection, mWifiGlobals, ifaceName, clientModeManager,
                mCmiMonitor, mBroadcastQueue, mWifiNetworkSelector, makeTelephonyManager(),
                this, mSettingsConfigStore, verboseLoggingEnabled, mWifiNotificationManager,
                mWifiConnectivityHelper, mNetworkPreEvaluationManager);
    }

    public WifiNetworkAgent makeWifiNetworkAgent(
            @NonNull NetworkCapabilities nc,
            @NonNull LinkProperties linkProperties,
            @NonNull NetworkAgentConfig naConfig,
            @Nullable NetworkProvider provider,
            @NonNull WifiNetworkAgent.Callback callback) {
        return new WifiNetworkAgent(mContext, mWifiHandlerThread.getLooper(),
                nc, linkProperties, naConfig, provider, callback);
    }

    /**
     * Create a ClientModeManager
     *
     * @param listener listener for ClientModeManager state changes
     * @return a new instance of ClientModeManager
     */
    public ConcreteClientModeManager makeClientModeManager(
            @NonNull ClientModeManager.Listener<ConcreteClientModeManager> listener,
            @NonNull WorkSource requestorWs,
            @NonNull ActiveModeManager.ClientRole role,
            boolean verboseLoggingEnabled) {
        return new ConcreteClientModeManager(
                mContext, mWifiHandlerThread.getLooper(), mClock,
                mWifiNative, listener, mWifiMetrics, mWakeupController,
                this, mSelfRecovery, mWifiGlobals, mDefaultClientModeManager,
                mClock.getElapsedSinceBootMillis(), requestorWs, role, mBroadcastQueue,
                verboseLoggingEnabled);
    }

    public ScanOnlyModeImpl makeScanOnlyModeImpl(@NonNull String ifaceName) {
        return new ScanOnlyModeImpl(mClock.getElapsedSinceBootMillis(), mWifiNative, ifaceName);
    }

    /**
     * Create a WifiLog instance.
     *
     * @param tag module name to include in all log messages
     */
    public WifiLog makeLog(String tag) {
        return new LogcatLog(tag);
    }

    /**
     * Obtain an instance of WifiScanner.
     * If it was not already created, then obtain an instance.  Note, this must be done lazily since
     * WifiScannerService is separate and created later.
     */
    public synchronized WifiScanner getWifiScanner() {
        if (mWifiScanner == null) {
            mWifiScanner = mContext.getSystemService(WifiScanner.class);
        }
        return mWifiScanner;
    }

    /**
     * Construct an instance of {@link NetworkRequestStoreData}.
     */
    public NetworkRequestStoreData makeNetworkRequestStoreData(
            NetworkRequestStoreData.DataSource dataSource) {
        return new NetworkRequestStoreData(dataSource);
    }

    /**
     * Construct an instance of {@link NetworkSuggestionStoreData}.
     */
    public NetworkSuggestionStoreData makeNetworkSuggestionStoreData(
            NetworkSuggestionStoreData.DataSource dataSource) {
        return new NetworkSuggestionStoreData(dataSource, mWifiPermissionsUtil);
    }

    /**
     * Construct an instance of {@link WifiCarrierInfoStoreManagerData}
     */
    public WifiCarrierInfoStoreManagerData makeWifiCarrierInfoStoreManagerData(
            WifiCarrierInfoStoreManagerData.DataSource dataSource) {
        return new WifiCarrierInfoStoreManagerData(dataSource);
    }

    /**
     * Construct an instance of {@link ImsiPrivacyProtectionExemptionStoreData}
     */
    public ImsiPrivacyProtectionExemptionStoreData makeImsiPrivacyProtectionExemptionStoreData(
            ImsiPrivacyProtectionExemptionStoreData.DataSource dataSource) {
        return new ImsiPrivacyProtectionExemptionStoreData(dataSource);
    }

    /**
     * Construct an instance of {@link SoftApStoreData.SharedStoreData}.
     */
    public SoftApStoreData makeSharedSoftApStoreData(
            SoftApStoreData.DataSource dataSource) {
        return new SoftApStoreData.SharedStoreData(mContext, mSettingsMigrationDataHolder,
                dataSource);
    }

    /**
     * Construct an instance of {@link SoftApStoreData.UserStoreData}.
     */
    public SoftApStoreData makeUserSoftApStoreData(
            SoftApStoreData.DataSource dataSource) {
        return new SoftApStoreData.UserStoreData(mContext, mSettingsMigrationDataHolder,
                dataSource);
    }

    public WifiPermissionsUtil getWifiPermissionsUtil() {
        return mWifiPermissionsUtil;
    }

    public WifiPermissionsWrapper getWifiPermissionsWrapper() {
        return mWifiPermissionsWrapper;
    }

    public MacAddressUtil getMacAddressUtil() {
        return mMacAddressUtil;
    }

    /**
     * Returns a single instance of HalDeviceManager for injection.
     */
    public HalDeviceManager getHalDeviceManager() {
        return mHalDeviceManager;
    }

    @Keep
    public WifiNative getWifiNative() {
        return mWifiNative;
    }

    @Keep
    public WifiMonitor getWifiMonitor() {
        return mWifiMonitor;
    }

    @Keep
    public WifiP2pNative getWifiP2pNative() {
        return mWifiP2pNative;
    }

    /**
     * Returns a single instance of CoexManager for injection.
     * This will be null if SdkLevel is not at least S.
     */
    @Nullable public CoexManager getCoexManager() {
        return mCoexManager;
    }

    public WifiP2pMonitor getWifiP2pMonitor() {
        return mWifiP2pMonitor;
    }

    public SelfRecovery getSelfRecovery() {
        return mSelfRecovery;
    }

    @Keep
    public ScanRequestProxy getScanRequestProxy() {
        return mScanRequestProxy;
    }

    public Runtime getJavaRuntime() {
        return Runtime.getRuntime();
    }

    public WifiDataStall getWifiDataStall() {
        return mWifiDataStall;
    }

    public NetworkPreEvaluationManager getNetworkPreEvaluationManager() {
        return mNetworkPreEvaluationManager;
    }

    public WifiPulledAtomLogger getWifiPulledAtomLogger() {
        return mWifiPulledAtomLogger;
    }

    public WifiNetworkSuggestionsManager getWifiNetworkSuggestionsManager() {
        return mWifiNetworkSuggestionsManager;
    }

    public IpMemoryStore getIpMemoryStore() {
        if (mIpMemoryStore == null) {
            mIpMemoryStore = IpMemoryStore.getMemoryStore(mContext);
        }
        return mIpMemoryStore;
    }

    public WifiBlocklistMonitor getWifiBlocklistMonitor() {
        return mWifiBlocklistMonitor;
    }

    public HostapdHal getHostapdHal() {
        return mHostapdHal;
    }

    @Keep
    public WifiThreadRunner getWifiThreadRunner() {
        return mWifiThreadRunner;
    }

    public NetdWrapper makeNetdWrapper() {
        if (mNetdWrapper == null) {
            mNetdWrapper = new NetdWrapper(mContext, new Handler(mWifiHandlerThread.getLooper()));
        }
        return mNetdWrapper;
    }

    public Nl80211Native getNl80211Native() {
        return mNl80211Native;
    }

    public WifiHealthMonitor getWifiHealthMonitor() {
        return mWifiHealthMonitor;
    }

    public WifiSettingsConfigStore getSettingsConfigStore() {
        return mSettingsConfigStore;
    }

    @NonNull
    public WifiSettingsBackupRestore getWifiSettingsBackupRestore() {
        return mWifiSettingsBackupRestore;
    }

    public WifiScanAlwaysAvailableSettingsCompatibility
            getWifiScanAlwaysAvailableSettingsCompatibility() {
        return mWifiScanAlwaysAvailableSettingsCompatibility;
    }

    public DeviceConfigFacade getDeviceConfigFacade() {
        return mDeviceConfigFacade;
    }

    public WifiConnectivityManager getWifiConnectivityManager() {
        return mWifiConnectivityManager;
    }

    public ConnectHelper getConnectHelper() {
        return mConnectHelper;
    }

    @Keep
    public WifiNetworkFactory getWifiNetworkFactory() {
        return mWifiNetworkFactory;
    }

    public UntrustedWifiNetworkFactory getUntrustedWifiNetworkFactory() {
        return mUntrustedWifiNetworkFactory;
    }

    public OemWifiNetworkFactory getOemWifiNetworkFactory() {
        return mOemWifiNetworkFactory;
    }

    public RestrictedWifiNetworkFactory getRestrictedWifiNetworkFactory() {
        return mRestrictedWifiNetworkFactory;
    }

    public MultiInternetWifiNetworkFactory getMultiInternetWifiNetworkFactory() {
        return mMultiInternetWifiNetworkFactory;
    }

    public WifiDiagnostics getWifiDiagnostics() {
        return mWifiDiagnostics;
    }

    public WifiP2pConnection getWifiP2pConnection() {
        return mWifiP2pConnection;
    }

    @Keep
    public WifiGlobals getWifiGlobals() {
        return mWifiGlobals;
    }

    public SimRequiredNotifier getSimRequiredNotifier() {
        return mSimRequiredNotifier;
    }

    /**
     * Useful for mocking {@link WorkSourceHelper} instance in {@link HalDeviceManager} unit tests.
     */
    public WorkSourceHelper makeWsHelper(@NonNull WorkSource ws) {
        return new WorkSourceHelper(ws, mWifiPermissionsUtil,
                mContext.getSystemService(ActivityManager.class), mContext.getPackageManager(),
                mContext.getResources());
    }

    public AdaptiveConnectivityEnabledSettingObserver
            getAdaptiveConnectivityEnabledSettingObserver() {
        return mAdaptiveConnectivityEnabledSettingObserver;
    }

    /**
     * Creates a BroadcastOptions.
     */
    // TODO(b/193460475): Remove when tooling supports SystemApi to public API.
    @SuppressLint("NewApi")
    public BroadcastOptions makeBroadcastOptions() {
        return BroadcastOptions.makeBasic();
    }

    public MakeBeforeBreakManager getMakeBeforeBreakManager() {
        return mMakeBeforeBreakManager;
    }

    public OpenNetworkNotifier getOpenNetworkNotifier() {
        return mOpenNetworkNotifier;
    }

    public WifiNotificationManager getWifiNotificationManager() {
        return mWifiNotificationManager;
    }

    public InterfaceConflictManager getInterfaceConflictManager() {
        return mInterfaceConflictManager;
    }

    public LastCallerInfoManager getLastCallerInfoManager() {
        return mLastCallerInfoManager;
    }

    @NonNull
    public WifiDialogManager getWifiDialogManager() {
        return mWifiDialogManager;
    }

    /**
     * Returns the FocusedDisplayRepository.
     */
    public FocusedDisplayRepository getFocusedDisplayRepository() {
        return mFocusedDisplayRepository;
    }

    @NonNull
    public SsidTranslator getSsidTranslator() {
        return mSsidTranslator;
    }

    public BuildProperties getBuildProperties() {
        return mBuildProperties;
    }

    public DefaultClientModeManager getDefaultClientModeManager() {
        return mDefaultClientModeManager;
    }

    public MultiInternetManager getMultiInternetManager() {
        return mMultiInternetManager;
    }

    public AfcManager getAfcManager() {
        return mAfcManager;
    }

    public WifiContext getContext() {
        return mContext;
    }

    public WifiContext getContextWithAttributionTag() {
        return mContextWithAttributionTag;
    }

    public AfcLocationUtil getAfcLocationUtil() {
        return mAfcLocationUtil;
    }

    public AfcClient getAfcClient() {
        return mAfcClient;
    }

    /**
     * Creates a BufferedReader for the given filename. Useful for unit tests that depend on IO.
     */
    @NonNull
    public BufferedReader createBufferedReader(String filename) throws FileNotFoundException {
        return new BufferedReader(new FileReader(filename));
    }

    @NonNull
    public LocalLog getWifiHandlerLocalLog() {
        return mWifiHandlerLocalLog;
    }

    @NonNull
    public WifiKeyStore getWifiKeyStore() {
        return mWifiKeyStore;
    }

    @NonNull
    public ApplicationQosPolicyRequestHandler getApplicationQosPolicyRequestHandler() {
        return mApplicationQosPolicyRequestHandler;
    }

    @NonNull
    public WifiDeviceStateChangeManager getWifiDeviceStateChangeManager() {
        return mWifiDeviceStateChangeManager;
    }

    @Nullable
    public WifiDevicePolicyChangeManager getWifiDevicePolicyChangeManager() {
        return mWifiDevicePolicyChangeManager;
    }

    @NonNull
    public PasspointNetworkNominateHelper getPasspointNetworkNominateHelper() {
        return mNominateHelper;
    }

    @NonNull
    public AlarmManager getAlarmManager() {
        return mAlarmManager;
    }

    public WifiRoamingModeManager getWifiRoamingModeManager() {
        return mWifiRoamingModeManager;
    }

    public TwtManager getTwtManager() {
        return mTwtManager;
    }

    public ClientModeImplMonitor getClientModeImplMonitor() {
        return mCmiMonitor;
    }

    public RttServiceImpl getRttServiceImpl() {
        return mRttServiceImpl;
    }

    public void setRttServiceImpl(RttServiceImpl rttServiceImpl) {
        mRttServiceImpl = rttServiceImpl;
    }

    public UsdRequestManager getUsdRequestManager() {
        return mUsdRequestManager;
    }

    public void setUsdRequestManager(UsdRequestManager usdRequestManager) {
        mUsdRequestManager = usdRequestManager;
    }

    @NonNull
    public BackupRestoreController getBackupRestoreController() {
        return mBackupRestoreController;
    }

    @Nullable
    public WifiVoipDetector getWifiVoipDetector() {
        return mWifiVoipDetector;
    }

    /**
     * Return true if there is any active modem on the device.
     */
    public boolean hasActiveModem() {
        return mHasActiveModem;
    }

    /**
     * Check if verbose logging enabled
     */
    public boolean isVerboseLoggingEnabled() {
        return mVerboseLoggingEnabled;
    }



    @NonNull
    public WifiConfigStore getWifiConfigStore() {
        return mWifiConfigStore;
    }

    @NonNull
    public PairingConfigManager getPairingConfigManager() {
        return mPairingConfigManager;
    }

    @NonNull
    public MainlineSupplicantAidlManager getMainlineSupplicantAidlManager() {
        return mMainlineSupplicant;
    }

    public WifiPowerStatsManager getWifiPowerStatsManager() {
        return mWifiPowerStatsManager;
    }

    public DeviceMobilityDetectionNotifier getDeviceMobilityDetectionNotifier() {
        return mDeviceMobilityDetectionNotifier;
    }

    private IWifiScanResultInterceptor mScanResultInterceptor;

    public IWifiScanResultInterceptor getScanResultInterceptor() {
        return mScanResultInterceptor;
    }

    public void setScanResultInterceptor(IWifiScanResultInterceptor interceptor) {
        mScanResultInterceptor = interceptor;
    }
}
