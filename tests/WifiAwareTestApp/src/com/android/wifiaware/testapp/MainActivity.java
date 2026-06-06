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

package com.android.wifiaware.testapp;

import static android.net.wifi.ScanResult.WIFI_BAND_5_GHZ;
import static android.net.wifi.aware.Characteristics.WIFI_AWARE_CIPHER_SUITE_NCS_SK_128;

import static java.nio.charset.StandardCharsets.UTF_8;

import android.Manifest;
import android.annotation.SuppressLint;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.net.ConnectivityManager;
import android.net.MacAddress;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.NetworkRequest;
import android.net.wifi.aware.AttachCallback;
import android.net.wifi.aware.AwareDataPathRequest;
import android.net.wifi.aware.AwarePairingConfig;
import android.net.wifi.aware.Characteristics;
import android.net.wifi.aware.DiscoverySession;
import android.net.wifi.aware.DiscoverySessionCallback;
import android.net.wifi.aware.IdentityChangedListener;
import android.net.wifi.aware.PeerHandle;
import android.net.wifi.aware.WifiAwareNetworkInfo;
import android.net.wifi.aware.PublishConfig;
import android.net.wifi.aware.PublishDiscoverySession;
import android.net.wifi.aware.ServiceDiscoveryInfo;
import android.net.wifi.aware.SubscribeConfig;
import android.net.wifi.aware.SubscribeDiscoverySession;
import android.net.wifi.aware.WifiAwareDataPathSecurityConfig;
import android.net.wifi.aware.WifiAwareManager;
import android.net.wifi.aware.WifiAwareNetworkSpecifier;
import android.net.wifi.aware.WifiAwareSession;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.method.ScrollingMovementMethod;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.app.ActivityCompat;

import java.io.IOException;
import java.net.Inet6Address;
import java.util.HashMap;
import java.util.Map;
import java.net.ServerSocket;
import java.net.Socket;

@SuppressLint("MissingPermission")
public class MainActivity extends AppCompatActivity {

    private static final String TAG = "WifiAwareTestApp";

    private WifiAwareManager mWifiAwareManager;
    private WifiAwareSession mWifiAwareSession;
    private DiscoverySession mDiscoverySession;

    private RadioGroup mRoleRadioGroup;
    private RadioButton mPublisherRadioButton;
    private RadioButton mSubscriberRadioButton;
    private EditText mServiceNameEditText;
    private EditText mPasswordEditText;
    private Button mStartButton;
    private Button mStopButton;
    private Button mResetButton;
    private Button mInitiatePairingButton;
    private TextView mStatusTextView;
    private CheckBox mUseTxtRecordCheckbox;
    private CheckBox mSolicitedCheckbox;
    private CheckBox mInstantModeCheckbox;
    private CheckBox mIsNewApi;


    private Handler mHandler = new Handler(Looper.getMainLooper());

    private ConnectivityManager mConnectivityManager;
    private ConnectivityManager.NetworkCallback mNetworkCallback;

    private PeerHandle mPeerHandle;
    private String mPassword = "1234567890";
    private ServerSocket mServerSocket;

    private byte[] mSsi = null;
    private Characteristics mCharacteristics = null;
    private int mRetryCount = 0;

    private WifiAwareDataPathSecurityConfig mSecurityConfig = new WifiAwareDataPathSecurityConfig
            .Builder(WIFI_AWARE_CIPHER_SUITE_NCS_SK_128)
            .setPskPassphrase(mPassword)
            .build();

    private final BroadcastReceiver mWifiAwareReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (WifiAwareManager.ACTION_WIFI_AWARE_STATE_CHANGED.equals(intent.getAction())) {
                if (mWifiAwareManager.isAvailable()) {
                    log("Wi-Fi Aware is available");
                } else {
                    log("Wi-Fi Aware is not available");
                }
            }
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        mRoleRadioGroup = findViewById(R.id.role_radio_group);
        mPublisherRadioButton = findViewById(R.id.publisher_radio_button);
        mSubscriberRadioButton = findViewById(R.id.subscriber_radio_button);
        mServiceNameEditText = findViewById(R.id.service_name_edit_text);
        mPasswordEditText = findViewById(R.id.password_edit_text);
        mStartButton = findViewById(R.id.start_button);
        mStopButton = findViewById(R.id.stop_button);
        mResetButton = findViewById(R.id.reset_button);
        mInitiatePairingButton = findViewById(R.id.initiate_pairing_button);
        mStatusTextView = findViewById(R.id.status_text_view);
        mStatusTextView.setMovementMethod(new ScrollingMovementMethod());

        mStartButton.setOnClickListener(v -> startAware());
        mStopButton.setOnClickListener(v -> stopAware());
        mResetButton.setOnClickListener(v -> resetPairedDevices());
        mInitiatePairingButton.setOnClickListener(v -> initiatePairing());
        mUseTxtRecordCheckbox = findViewById(R.id.use_txt_record_checkbox);
        mSolicitedCheckbox = findViewById(R.id.solicited_checkbox);
        mInstantModeCheckbox = findViewById(R.id.instant_mode_checkbox);
        mIsNewApi = findViewById(R.id.new_api_checkbox);

        mConnectivityManager = getSystemService(ConnectivityManager.class);

        mWifiAwareManager = getSystemService(WifiAwareManager.class);
        IntentFilter filter = new IntentFilter(WifiAwareManager.ACTION_WIFI_AWARE_STATE_CHANGED);
        registerReceiver(mWifiAwareReceiver, filter);

        checkPermissions();
        HashMap<String, String> map = new HashMap<>();
        map.put("vendorName", "google");
        map.put("modelName", "pixel");
        map.put("pairingName", "test phone");
        mSsi = WifiAwareManager.createTxtRecordTlvBuffer(map);
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        unregisterReceiver(mWifiAwareReceiver);
        stopAware();
    }

    private void checkPermissions() {
        if (ActivityCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION)
                != PackageManager.PERMISSION_GRANTED
                || ActivityCompat.checkSelfPermission(this, Manifest.permission.NEARBY_WIFI_DEVICES)
                != PackageManager.PERMISSION_GRANTED) {
            ActivityCompat.requestPermissions(this, new String[]{
                    Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.NEARBY_WIFI_DEVICES
            }, 1);
        }
    }

    private void startAware() {
        if (mWifiAwareManager == null || !mWifiAwareManager.isAvailable()) {
            log("Wi-Fi Aware is not available.");
            return;
        }
        mHandler.post(() -> mStatusTextView.setText("Attaching to Wi-Fi Aware service...\n"));
        mWifiAwareManager.attach(new MyAttachCallback(), new MyIdentityChangedListener(), mHandler);
    }

    private void resetPairedDevices() {
        if (mWifiAwareManager != null && mWifiAwareManager.isAvailable()) {
            log("Resetting paired devices...");
            mWifiAwareManager.resetPairedDevices();
        } else {
            log("Wi-Fi Aware is not available.");
        }
    }

    private void initiatePairing() {
        if (mDiscoverySession == null || mPeerHandle == null) {
            log("Not ready to initiate pairing. "
                + "Discovery session or peer handle is not available.");
            return;
        }
        if (mSubscriberRadioButton.isChecked()) {
            String password = mPasswordEditText.getText().toString();
            log("Initiating pairing request manually...");
            mDiscoverySession.initiatePairingRequest(mPeerHandle, mPeerHandle.toString(),
                    Characteristics.WIFI_AWARE_CIPHER_SUITE_NCS_PK_PASN_128, password);
        } else {
            log("Initiate pairing is only available for Subscriber role.");
        }
    }

    private void stopAware() {
        if (mDiscoverySession != null) {
            mDiscoverySession.close();
            mDiscoverySession = null;
        }
        if (mWifiAwareSession != null) {
            mWifiAwareSession.close();
            mWifiAwareSession = null;
        }
        if (mNetworkCallback != null) {
            mConnectivityManager.unregisterNetworkCallback(mNetworkCallback);
            mNetworkCallback = null;
        }
        if (mServerSocket != null) {
            try {
                mServerSocket.close();
            } catch (IOException e) {
                log("Failed to close server socket: " + e.getMessage());
            }
            mServerSocket = null;
        }
        mRetryCount = 0;
        log("Wi-Fi Aware stopped.\n");
    }

    private void log(String message) {
        mHandler.post(() -> mStatusTextView.append(message + "\n"));
    }

    private class MyAttachCallback extends AttachCallback {
        @Override
        public void onAttached(WifiAwareSession session) {
            log("Attached to Wi-Fi Aware service.");
            mWifiAwareSession = session;
            mCharacteristics = mWifiAwareManager.getCharacteristics();
            log("Wi-Fi Aware characteristics: " + mCharacteristics.toString());
            if (mPublisherRadioButton.isChecked()) {
                startPublish();
            } else {
                startSubscribe();
            }
        }

        @Override
        public void onAttachFailed() {
            log("Failed to attach to Wi-Fi Aware service.");
        }
    }

    private class MyIdentityChangedListener extends IdentityChangedListener {
        @Override
        public void onIdentityChanged(byte[] newIdentity) {
            log("Identity changed to: " + toHexString(newIdentity));
        }

        @Override
        public void onClusterIdChanged(int clusterEventType, MacAddress clusterId) {
            log("Cluster ID changed to: " + clusterId.toString() + ", reason: " + clusterEventType);
        }
    }

    public static String toHexString(byte[] bytes) {
        StringBuilder hexString = new StringBuilder();
        for (int i = 0; i < bytes.length; i++) {
            String hex = Integer.toHexString(0xFF & bytes[i]);
            if (hex.length() == 1) {
                hexString.append('0');
            }
            hexString.append(hex);
        }

        return hexString.toString();
    }

    private void startPublish() {
        String serviceName = mServiceNameEditText.getText().toString();
        if (serviceName.isEmpty()) {
            log("Please enter a service name.");
            return;
        }

        AwarePairingConfig pairingConfig = new AwarePairingConfig.Builder()
                .setPairingSetupEnabled(true)
                .setPairingCacheEnabled(true)
                .setPairingVerificationEnabled(true)
                .setBootstrappingMethods(AwarePairingConfig.PAIRING_BOOTSTRAPPING_PIN_CODE_DISPLAY)
                .build();
        PublishConfig.Builder configBuilder = new PublishConfig.Builder()
                .setServiceName(serviceName)
                .setPairingConfig(pairingConfig);
        if (mSolicitedCheckbox.isChecked()) {
            configBuilder.setPublishType(PublishConfig.PUBLISH_TYPE_SOLICITED);
        } else {
            configBuilder.setPublishType(PublishConfig.PUBLISH_TYPE_UNSOLICITED);
        }
        if (mInstantModeCheckbox.isChecked()
                && mCharacteristics.isInstantCommunicationModeSupported()) {
            configBuilder.setInstantCommunicationModeEnabled(true, WIFI_BAND_5_GHZ);
        }
        if (mUseTxtRecordCheckbox.isChecked()) {
            configBuilder.setServiceSpecificInfo(mSsi);
        }
        PublishConfig config = configBuilder.build();

        log("Starting publish...");
        mWifiAwareSession.publish(config, new MyDiscoverySessionCallback(serviceName), mHandler);
    }

    private void startSubscribe() {
        String serviceName = mServiceNameEditText.getText().toString();
        if (serviceName.isEmpty()) {
            log("Please enter a service name.");
            return;
        }

        AwarePairingConfig pairingConfig = new AwarePairingConfig.Builder()
                .setPairingSetupEnabled(true)
                .setPairingCacheEnabled(true)
                .setPairingVerificationEnabled(true)
                .setBootstrappingMethods(AwarePairingConfig.PAIRING_BOOTSTRAPPING_PIN_CODE_KEYPAD)
                .build();

        SubscribeConfig.Builder configBuilder = new SubscribeConfig.Builder()
                .setServiceName(serviceName)
                .setPairingConfig(pairingConfig)
                .setSubscribeType(SubscribeConfig.SUBSCRIBE_TYPE_ACTIVE);

        if (mInstantModeCheckbox.isChecked()
                && mCharacteristics.isInstantCommunicationModeSupported()) {
            configBuilder.setInstantCommunicationModeEnabled(true, WIFI_BAND_5_GHZ);
        }

        log("Starting subscribe...");
        mWifiAwareSession.subscribe(configBuilder.build(),
                new MyDiscoverySessionCallback(serviceName), mHandler);
    }

    private class MyDiscoverySessionCallback extends DiscoverySessionCallback {
        private String mDiscoverySessionName = null;

        public MyDiscoverySessionCallback(String name) {
            mDiscoverySessionName = name;
        }

        @Override
        public void onPublishStarted(PublishDiscoverySession session) {
            log(mDiscoverySessionName + " - Publish started.");
            mDiscoverySession = session;
            requestNetwork();
        }

        @Override
        public void onSubscribeStarted(SubscribeDiscoverySession session) {
            log(mDiscoverySessionName + " - Subscribe started.");
            mDiscoverySession = session;
        }

        @Override
        public void onServiceDiscovered(ServiceDiscoveryInfo info) {
            log(mDiscoverySessionName + " - Service discovered from peer: " + info.getPeerHandle());
            PeerHandle peerHandle = info.getPeerHandle();
            if (mPeerHandle != null && mPeerHandle.equals(peerHandle)) {
                log(mDiscoverySessionName + " - Discovered with peer: " + peerHandle + ", alias: "
                        + info.getPairedAlias());
                return;
            }
            mPeerHandle = peerHandle;
            if (info.getPairedAlias() != null) {
                log("Already paired with peer: " + peerHandle + ", alias: "
                        + info.getPairedAlias());
                return;
            }

            if (mSubscriberRadioButton.isChecked()) {
                log("Initiating bootstrapping...");
                if (mUseTxtRecordCheckbox.isChecked()) {
                    mDiscoverySession.initiateBootstrappingRequest(mPeerHandle,
                            AwarePairingConfig.PAIRING_BOOTSTRAPPING_PIN_CODE_KEYPAD,
                            mSsi);
                } else {
                    mDiscoverySession.initiateBootstrappingRequest(mPeerHandle,
                            AwarePairingConfig.PAIRING_BOOTSTRAPPING_PIN_CODE_KEYPAD);
                }
            }
        }

        @Override
        public void onServiceLost(PeerHandle peerHandle, int reason) {
            mPeerHandle = null;
            log(mDiscoverySessionName + " - Service lost from peer: " + peerHandle.hashCode()
                    + ", reason: " + reason);
        }

        @Override
        public void onBootstrappingSucceeded(PeerHandle peerHandle, int method) {
            log(mDiscoverySessionName + " - Bootstrapping succeeded with peer: " + peerHandle);
            mPeerHandle = peerHandle;

            if (mSubscriberRadioButton.isChecked()) {
                log("Ready to initiate pairing. Press 'Initiate Pairing' button.");
            }
        }

        @Override
        public void onBootstrappingFailed(PeerHandle peerHandle) {
            log(mDiscoverySessionName + " - Bootstrapping failed with peer: " + peerHandle);
        }

        @Override
        public void onPairingSetupRequestReceived(PeerHandle peerHandle, int requestId) {
            log(mDiscoverySessionName + " - Pairing setup request received from peer: "
                    + peerHandle);
            mPeerHandle = peerHandle;

            if (mPublisherRadioButton.isChecked()) {
                String password = mPasswordEditText.getText().toString();
                log(mDiscoverySessionName + " - Accepting pairing request...");
                mDiscoverySession.acceptPairingRequest(requestId, peerHandle, peerHandle.toString(),
                        Characteristics.WIFI_AWARE_CIPHER_SUITE_NCS_PK_PASN_128, password);
            }
        }

        @Override
        public void onPairingSetupSucceeded(PeerHandle peerHandle, String alias) {
            log(mDiscoverySessionName + " - Pairing setup succeeded with peer: " + peerHandle
                    + ", alias: " + alias);
            mPeerHandle = peerHandle;
            if (mSubscriberRadioButton.isChecked()) {
                delayRequestNetwork();
                if (mIsNewApi.isChecked()) {
                    AwareDataPathRequest request = new AwareDataPathRequest.Builder()
                            .setDataPathSecurityConfig(mSecurityConfig)
                            .build();
                    ((SubscribeDiscoverySession) mDiscoverySession)
                            .initiateDataPathRequest(peerHandle, request);
                }
            }
        }

        @Override
        public void onPairingVerificationSucceed(PeerHandle peerHandle, String alias) {
            log(mDiscoverySessionName + " - Pairing verification succeeded with peer: "
                    + peerHandle + ", alias: " + alias);
            mPeerHandle = peerHandle;
            if (mSubscriberRadioButton.isChecked()) {
                delayRequestNetwork();
            }
        }

        @Override
        public void onPairingSetupFailed(@NonNull PeerHandle peerHandle) {
            log("Pairing setup failed with peer: " + peerHandle);
        }

        @Override
        public void onDataPathRequestReceived(@NonNull PeerHandle peerHandle) {
            log("Data path request received from peer: " + peerHandle);
            mPeerHandle = peerHandle;
            int port = 0;
            try {
                if (mServerSocket == null) {
                    mServerSocket = new ServerSocket(0);
                }
                port = mServerSocket.getLocalPort();
            } catch (IOException e) {
                log("Failed to create server socket: " + e.getMessage());
                return;
            }
            AwareDataPathRequest request = new AwareDataPathRequest.Builder()
                    .setDataPathSecurityConfig(mSecurityConfig)
                    .setPort(port)
                    .setTransportProtocol(6)
                    .build();
            ((PublishDiscoverySession) mDiscoverySession)
                    .acceptDataPathRequest(peerHandle, request);
        }

        @Override
        public void onDataPathConnected(@NonNull PeerHandle peerHandle,
                @NonNull WifiAwareNetworkInfo info) {
            log("Data path connected with peer: " + peerHandle);
            mPeerHandle = peerHandle;
            if (mPublisherRadioButton.isChecked()) {
                return;
            }
            mHandler.postDelayed(() -> {
                Inet6Address peerIpv6 = info.getPeerIpv6Addr();
                String peerIpv6String = peerIpv6.getHostAddress();
                int port = info.getPort();
                log("Peer IPv6 address: " + peerIpv6String);
                new Thread(() -> {
                    try {
                        Process p = Runtime.getRuntime().exec("ping6 -c 5 " + peerIpv6String);
                        String output = new String(p.getInputStream().readAllBytes(), UTF_8);
                        log("Ping output: " + output);
                    } catch (IOException e) {
                        log("Failed to execute command: " + e.getMessage());
                    }
                }).start();
            }, 1000);
        }

    }

    private void delayRequestNetwork() {
        mHandler.postDelayed(this::requestNetwork, 300);
    }

    private void requestNetwork() {
        if (mIsNewApi.isChecked()) {
            return;
        }
        if (mDiscoverySession == null) {
            log("Not ready to request network. Discovery session is not available.");
            return;
        }
        log("Requesting network...");
        WifiAwareNetworkSpecifier.Builder networkSpecifierBuilder = null;
        if (mPublisherRadioButton.isChecked()) {
            int port = 0;
            try {
                if (mServerSocket == null) {
                    mServerSocket = new ServerSocket(0);
                }
                port = mServerSocket.getLocalPort();
            } catch (IOException e) {
                log("Failed to create server socket: " + e.getMessage());
                return;
            }
            networkSpecifierBuilder = new WifiAwareNetworkSpecifier
                .Builder((PublishDiscoverySession)mDiscoverySession)
                .setPskPassphrase(mPassword).setPort(port).setTransportProtocol(6);
        } else {
            networkSpecifierBuilder = new WifiAwareNetworkSpecifier.Builder(
                    mDiscoverySession, mPeerHandle)
                    .setPskPassphrase(mPassword);
        }

        NetworkRequest networkRequest = new NetworkRequest.Builder()
                .addTransportType(NetworkCapabilities.TRANSPORT_WIFI_AWARE)
                .setNetworkSpecifier(networkSpecifierBuilder.build())
                .build();

        mNetworkCallback = new ConnectivityManager.NetworkCallback() {
            private Socket socket = null;
            @Override
            public void onCapabilitiesChanged(@NonNull Network network,
                    @NonNull NetworkCapabilities networkCapabilities) {
                log("Network available: " + network);
                if (mPublisherRadioButton.isChecked()) {
                    return;
                }
                WifiAwareNetworkInfo peerAwareInfo = (WifiAwareNetworkInfo) networkCapabilities
                        .getTransportInfo();
                Inet6Address peerIpv6 = peerAwareInfo.getPeerIpv6Addr();
                String peerIpv6String = peerIpv6.getHostAddress();
                int port = peerAwareInfo.getPort();
                log("Peer IPv6 address: " + peerIpv6String);
                new Thread(() -> {
                    try {
                        Process p = Runtime.getRuntime().exec("ping6 -c 5 " + peerIpv6String);
                        String output = new String(p.getInputStream().readAllBytes(), UTF_8);
                        log("Ping output: " + output);
                    } catch (IOException e) {
                        log("Failed to execute command: " + e.getMessage());
                    }
                }).start();
                try {
                    socket = network.getSocketFactory().createSocket(peerIpv6, port);
                } catch (IOException e) {
                    log("Failed to bind socket: " + e.getMessage());
                }
            }

            @Override
            public void onLost(@NonNull Network network) {
                log("Network lost: " + network);
                if (socket != null) {
                    try {
                        socket.close();
                    } catch (IOException e) {
                        log("Failed to close socket: " + e.getMessage());
                    }
                }
            }

            @Override
            public void onUnavailable() {
                log("Network unavailable");
                if (mRetryCount < 3) {
                    mRetryCount++;
                    requestNetwork();
                } else {
                    log("Network unavailable after 3 retries. Giving up.");
                }
            }
        };

        mConnectivityManager.requestNetwork(networkRequest, mNetworkCallback);
    }
}
