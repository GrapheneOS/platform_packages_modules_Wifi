#  Copyright (C) 2024 The Android Open Source Project
#
#  Licensed under the Apache License, Version 2.0 (the "License");
#  you may not use this file except in compliance with the License.
#  You may obtain a copy of the License at
#
#       http://www.apache.org/licenses/LICENSE-2.0
#
#  Unless required by applicable law or agreed to in writing, software
#  distributed under the License is distributed on an "AS IS" BASIS,
#  WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
#  See the License for the specific language governing permissions and
#  limitations under the License.

# Lint as: python3

from collections.abc import Sequence
import logging

from android.platform.test.annotations import ApiTest
from mobly import asserts
from mobly import records
from mobly import test_runner
from mobly import utils
from mobly.controllers import android_device
from snippet_uiautomator import uiautomator
import wifi_test_utils

from direct import constants
from direct import p2p_utils
from direct.wifi_direct_test_base import WifiDirectTestBase
from direct.flag_decorators import requires_p2p_r2
from direct.sdk_decorators import requires_sdk_full


class GroupOwnerNegotiationTest(WifiDirectTestBase):
    """Group owner negotiation tests."""

    requester_ad: android_device.AndroidDevice
    responder_ad: android_device.AndroidDevice

    def setup_roles(self) -> None:
        self.responder_ad, self.requester_ad, *_ = self.ads
        self.responder_ad.debug_tag = f'{self.responder_ad.serial}-Responder'
        self.requester_ad.debug_tag = f'{self.requester_ad.serial}-Requester'

    @ApiTest([
        'android.net.wifi.p2p.WifiP2pManager#connect(android.net.wifi.p2p.WifiP2pManager.Channel, android.net.wifi.p2p.WifiP2pConfig, android.net.wifi.p2p.WifiP2pManager.ActionListener)',
        'android.net.wifi.p2p.WifiP2pManager#discoverPeers(android.net.wifi.p2p.WifiP2pManager.Channel, android.net.wifi.p2p.WifiP2pManager.ActionListener)',
    ])
    def test_group_owner_negotiation_with_push_button(self) -> None:
        """Test against group owner negotiation and WPS PBC (push button).

        Steps:
            1. Initialize Wi-Fi p2p on both responder and requester device.
            2. Initiate p2p discovery. Verify that the requester finds the
               responder.
            3. Establish a p2p connection with WPS PBC (push button
               configuration). Verify both devices show connection established
               status.
            4. Stop the connection. Verify both devices show connection stopped
               status.
        """
        logging.info('Initializing Wi-Fi p2p.')
        responder = p2p_utils.setup_wifi_p2p(self.responder_ad)
        requester = p2p_utils.setup_wifi_p2p(self.requester_ad)

        requester.ad.log.info('Searching for target device.')
        requester_peer_p2p_device = p2p_utils.discover_p2p_peer(
            requester, responder
        )
        # Make sure that peer is not a group owner (GO) as this is testing
        # against GO negotiation.
        asserts.assert_false(
            requester_peer_p2p_device.is_group_owner,
            f'{requester.ad} found target responder device with invalid role.'
            ' It should not be group owner.',
        )

        requester.ad.log.info('Trying to connect the peer device with WPS PBC.')
        p2p_config = constants.WifiP2pConfig(
            device_address=responder.p2p_device.device_address,
            wps_setup=constants.WpsInfo.PBC,
        )
        p2p_utils.p2p_connect(
            requester,
            responder,
            p2p_config,
            hsv_output_path=self.current_test_info.output_path,
        )

        requester.ad.log.info('Disconnecting the peer device.')
        p2p_utils.remove_group_and_verify_disconnected(
            requester, responder, is_group_negotiation=True
        )

    @ApiTest([
        'android.net.wifi.p2p.WifiP2pManager#connect(android.net.wifi.p2p.WifiP2pManager.Channel, android.net.wifi.p2p.WifiP2pConfig, android.net.wifi.p2p.WifiP2pManager.ActionListener)',
        'android.net.wifi.p2p.WifiP2pManager#discoverPeers(android.net.wifi.p2p.WifiP2pManager.Channel, android.net.wifi.p2p.WifiP2pManager.ActionListener)',
    ])
    def test_group_owner_negotiation_with_pin_button(self) -> None:
        """Test against group owner negotiation and WPS PIN.

        Steps:
            1. Initialize Wi-Fi p2p on both responder and requester devices.
            2. Initiate p2p discovery. Verify that the requester finds the
               responder.
            3. Establish a p2p connection using WPS PIN configuration. Verify
               both devices show connection established status.
            4. Stop the connection. Verify both devices show connection stopped
               status.
        """
        logging.info('Initializing Wi-Fi p2p.')
        responder = p2p_utils.setup_wifi_p2p(self.responder_ad)
        requester = p2p_utils.setup_wifi_p2p(self.requester_ad)

        requester.ad.log.info('Searching for target device.')
        requester_peer_p2p_device = p2p_utils.discover_p2p_peer(
            requester, responder
        )
        # Make sure that peer is not a group owner (GO) as this is testing
        # against GO negotiation.
        asserts.assert_false(
            requester_peer_p2p_device.is_group_owner,
            f'{requester.ad} found target responder device with invalid role.'
            ' It should not be group owner.',
        )

        requester.ad.log.info('Trying to connect the peer device with WPS PIN.')
        p2p_config = constants.WifiP2pConfig(
            device_address=responder.p2p_device.device_address,
            wps_setup=constants.WpsInfo.DISPLAY,
        )
        p2p_utils.p2p_connect(
            requester,
            responder,
            p2p_config,
            hsv_output_path=self.current_test_info.output_path,
        )

        requester.ad.log.info('Disconnecting the peer device.')
        p2p_utils.remove_group_and_verify_disconnected(
            requester, responder, is_group_negotiation=True
        )




    @ApiTest([
        'android.net.wifi.p2p.WifiP2pManager#connect(android.net.wifi.p2p.WifiP2pManager.Channel, android.net.wifi.p2p.WifiP2pConfig, android.net.wifi.p2p.WifiP2pManager.ActionListener)',
        'android.net.wifi.p2p.WifiP2pManager#discoverUsdBasedServices(android.net.wifi.p2p.WifiP2pManager.Channel, android.net.wifi.p2p.WifiP2pUsdBasedServiceDiscoveryConfig, android.net.wifi.p2p.WifiP2pManager.ActionListener)',
        'android.net.wifi.p2p.WifiP2pManager#addServiceRequest(android.net.wifi.p2p.WifiP2pManager.Channel, android.net.wifi.p2p.WifiP2pManager.WifiP2pServiceRequest, android.net.wifi.p2p.WifiP2pManager.ActionListener)',
        'android.net.wifi.p2p.WifiP2pManager#setServiceResponseListener(android.net.wifi.p2p.WifiP2pManager.Channel, android.net.wifi.p2p.WifiP2pManager.ServiceResponseListener)',
        'android.net.wifi.p2p.WifiP2pManager#startUsdBasedLocalServiceAdvertisement(android.net.wifi.p2p.WifiP2pManager.Channel, android.net.wifi.p2p.nsd.WifiP2pServiceInfo, android.net.wifi.p2p.WifiP2pUsdBasedLocalServiceAdvertisementConfig, android.net.wifi.p2p.WifiP2pManager.ActionListener)',
        'android.net.wifi.p2p.WifiP2pManager#requestGroupInfo(android.net.wifi.p2p.WifiP2pManager.Channel, android.net.wifi.p2p.WifiP2pManager.GroupInfoListener)',
    ])
    @requires_p2p_r2
    # WifiP2pPairingBootstrappingConfig API requires Baklava (SDK 36.0) or newer.
    @requires_sdk_full(36.0)
    def test_p2p_v2_negotiated_connection(self) -> None:
        """Tests a V2 group owner negotiation using WPA3/SAE.

        Steps:
            1. Initialize Wi-Fi p2p on both responder and requester devices.
            2. Responder advertises the USD service.
            3. Requester starts USD discovery to find the responder.
            4. Establish a p2p connection using a V2-only configuration (WPA3/SAE).
               Verify both devices show connection established status.
            5. Verify the established connection security type is WPA3 (SAE) on both devices.
            6. Stop the connection. Verify both devices show connection stopped.
        """
        # Step 1: Initialize devices
        logging.info('Initializing Wi-Fi p2p for V2 negotiation test.')
        responder = p2p_utils.setup_wifi_p2p(self.responder_ad)
        requester = p2p_utils.setup_wifi_p2p(self.requester_ad)

        # Step 2: Responder advertises the USD service
        p2p_utils.add_usd_service(responder, 2437)

        # Step 3: Requester starts USD discovery to find the responder
        usd_handler = p2p_utils.discover_usd_service(requester, 2437)

        try:
            event = usd_handler.waitAndGet(
                event_name='onUsdBasedServiceAvailable', timeout=30
            )
            requester.ad.log.info('Discovered USD service: %s', event.data)
            asserts.assert_equal(
                event.data['src_device_address'],
                responder.p2p_device.device_address
            )
        except Exception as e:
            asserts.fail(f'{requester.ad} USD service discovery failed: {e}')

        # Step 4: Establish connection
        requester.ad.log.info(
            'Trying to connect the peer device with V2 pairing (WPA3).'
        )
        # For P2P V2 (WPA3) negotiated connection, we must use pairing_bootstrapping_config
        # (e.g. OPPORTUNISTIC) to initiate SAE pairing. Pre-shared passphrase must be
        # removed because it is incompatible with the dynamic key negotiation of WPA3-SAE.
        p2p_config = constants.WifiP2pConfig(
            device_address=responder.p2p_device.device_address,
            pairing_bootstrapping_config={
                'pairing_bootstrapping_method': constants.WifiP2pPairingBootstrappingMethod.OPPORTUNISTIC
            },
            pcc_mode=constants.PccMode.CONNECTION_TYPE_R2_ONLY,
        )
        p2p_utils.p2p_connect(
            requester,
            responder,
            p2p_config,
            hsv_output_path=self.current_test_info.output_path,
        )

        # Step 5: Verify security type on both devices
        requester.ad.log.info('Verifying security type on Requester.')
        req_security_type = requester.ad.wifi.wifiP2pGetSecurityType()
        asserts.assert_equal(
            req_security_type,
            constants.WifiP2pGroupSecurity.WPA3_SAE,
            'Requester security type is not WPA3.',
        )

        responder.ad.log.info('Verifying security type on Responder.')
        res_security_type = responder.ad.wifi.wifiP2pGetSecurityType()
        asserts.assert_equal(
            res_security_type,
            constants.WifiP2pGroupSecurity.WPA3_SAE,
            'Responder security type is not WPA3.',
        )

        # Step 6: Disconnect
        requester.ad.log.info('Disconnecting the peer device.')
        p2p_utils.remove_group_and_verify_disconnected(
            requester, responder, is_group_negotiation=True
        )

if __name__ == '__main__':
    test_runner.main()
