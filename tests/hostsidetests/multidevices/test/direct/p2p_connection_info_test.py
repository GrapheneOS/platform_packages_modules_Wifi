#  Copyright (C) 2026 The Android Open Source Project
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

from collections.abc import Sequence
import logging

from android.platform.test.annotations import ApiTest
from mobly import asserts
from mobly import base_test
from mobly import signals
from mobly import test_runner
from mobly import utils
from mobly.controllers import android_device
from net_tests_utils.host.python import assert_utils

from direct import constants
from direct import p2p_utils
import wifi_test_utils

_GROUP_OWNER_DISCOVER_RETRY = 3

class P2pConnectionInfoTest(base_test.BaseTestClass):
    """Tests for verifying Wi-Fi P2P connection information matches.

    This test sets up a P2P connection between a Group Owner (GO) and a Client,
    and ensures that the connection info (like Wi-Fi standard, channel width, etc.)
    reported by both devices matches.
    """

    ads: Sequence[android_device.AndroidDevice]
    group_owner_ad: android_device.AndroidDevice
    client_ad: android_device.AndroidDevice

    def setup_class(self) -> None:
        super().setup_class()
        self.ads = self.register_controller(android_device, min_number=2)
        utils.concurrent_exec(
            self._setup_device,
            param_list=[[ad] for ad in self.ads],
            raise_on_exception=True,
        )
        self.group_owner_ad, self.client_ad, *_ = self.ads
        self.group_owner_ad.debug_tag = (
            f'{self.group_owner_ad.serial}-GroupOwner'
        )
        self.client_ad.debug_tag = f'{self.client_ad.serial}-Client'

    def _setup_device(self, ad: android_device.AndroidDevice) -> None:
        ad.load_snippet('wifi', constants.WIFI_SNIPPET_PACKAGE_NAME)
        ad.wifi.utilityBringToForeground()
        wifi_test_utils.enable_wifi_verbose_logging(ad)
        wifi_test_utils.set_screen_on_and_unlock(ad)
        wifi_test_utils.restart_wifi_and_disable_connection_scan(ad)

    @ApiTest([
        'android.net.wifi.p2p.WifiP2pManager#requestGroupInfo(android.net.wifi.p2p.WifiP2pManager.Channel, android.net.wifi.p2p.WifiP2pManager.GroupInfoListener)',
        'android.net.wifi.p2p.WifiP2pGroup#getWifiP2pGroupClientConnectionInfo()',
        'android.net.wifi.p2p.WifiP2pDevice#getWifiP2pConnectionInfo()',
        'android.net.wifi.p2p.WifiP2pConnectionInfo#getWifiStandard()',
        'android.net.wifi.p2p.WifiP2pConnectionInfo#getChannelWidth()',
        'android.net.wifi.p2p.WifiP2pConnectionInfo#getTxNss()',
        'android.net.wifi.p2p.WifiP2pConnectionInfo#getRxNss()',
    ])
    def test_p2p_connection_info_matches(self) -> None:
        """Verifies P2P connection info matching between GO and Client."""
        wifi_test_utils.skip_if_not_meet_min_sdk_level(self.group_owner_ad, 37)
        wifi_test_utils.skip_if_not_meet_min_sdk_level(self.client_ad, 37)
        wifi_test_utils.skip_if_supplicant_hal_aidl_version_less_than(
            self.group_owner_ad, 5
        )
        wifi_test_utils.skip_if_supplicant_hal_aidl_version_less_than(
            self.client_ad, 5
        )

        # Step 1: Initialize Wi-Fi P2P on both devices.
        logging.info('Initializing Wi-Fi p2p.')
        self.group_owner = p2p_utils.setup_wifi_p2p(self.group_owner_ad)
        self.client = p2p_utils.setup_wifi_p2p(self.client_ad)

        # Step 2: Create a P2P group with the first device acting as the Group Owner (GO).
        logging.info('Creating a p2p group on the GO.')
        p2p_utils.create_group(self.group_owner)

        # Step 3: Use the second device (Client) to discover the newly created GO.
        logging.info('Discovering GO on the client.')

        def discover_go() -> bool:
            try:
                p2p_utils.discover_group_owner(
                    self.client, self.group_owner.p2p_device.device_address
                )
                return True
            except signals.TestFailure:
                logging.info('GO not found, retrying discovery...')
                return False

        # Adding a retry because GC might fail to discover GO in one scan attempt.
        # GO is operating on channel 149, P2P protocol scans channel 149 only once
        # as a part of full scan in P2P_FIND.
        assert_utils.expect_with_retry(
            predicate=discover_go,
            max_retries=_GROUP_OWNER_DISCOVER_RETRY,
            retry_interval_sec=2,
        )

        # Step 4: Establish a connection from the Client to the GO.
        logging.info('Connecting to the group from the client.')
        config = constants.WifiP2pConfig(
            device_address=self.group_owner.p2p_device.device_address,
            wps_setup=constants.WpsInfo.PBC,
        )
        # p2p_connect waits for connection success before returning.
        p2p_utils.p2p_connect(
            self.client, self.group_owner, config, self.current_test_info.output_path
        )

        # Step 5: Verify the P2P connection info on the Client side.
        logging.info('Verifying P2P connection info on the client.')
        group_info_client = p2p_utils.request_group_info(self.client_ad)
        asserts.assert_is_not_none(
            group_info_client.client_connection_info,
            f'P2P client connection info not available on {self.client_ad}',
        )
        # The Group Client always check tx/rx_nss between 1~4.
        p2p_utils.verify_p2p_connection_info(
            self.client_ad, group_info_client.client_connection_info, check_nss=True
        )

        # Step 6: Verify the P2P connection info on the GO side for the connected client.
        logging.info('Verifying P2P connection info on the GO.')
        group_info_go = p2p_utils.request_group_info(self.group_owner_ad)
        asserts.assert_equal(
            len(group_info_go.client_list),
            1,
            f'{self.group_owner_ad} should have exactly one client',
        )
        client_on_go = group_info_go.client_list[0]
        asserts.assert_is_not_none(
            client_on_go.connection_info,
            f'P2P connection info for client not available on {self.group_owner_ad}',
        )
        # See the comment in Step 7 for why NSS is not checked on the GO side.
        p2p_utils.verify_p2p_connection_info(
            self.group_owner_ad, client_on_go.connection_info, check_nss=False
        )

        # Step 7: Cross-check that the connection info reported by both sides is identical.
        # Note: tx_nss and rx_nss are not matched because the WPA supplicant does not
        # support reporting NSS for connected clients on the GO side.
        asserts.assert_equal(
            group_info_client.client_connection_info.wifi_standard,
            client_on_go.connection_info.wifi_standard,
            'WiFi standard should match between GO and Client',
        )
        asserts.assert_equal(
            group_info_client.client_connection_info.channel_width,
            client_on_go.connection_info.channel_width,
            'Channel width should match between GO and Client',
        )

    def teardown_test(self) -> None:
        utils.concurrent_exec(
            p2p_utils.teardown_wifi_p2p,
            param_list=[[ad] for ad in self.ads],
            raise_on_exception=True,
        )

    def teardown_class(self):
        utils.concurrent_exec(
            wifi_test_utils.restore_wifi_auto_join,
            param_list=[[ad] for ad in self.ads],
            raise_on_exception=True,
        )

if __name__ == '__main__':
    test_runner.main()
