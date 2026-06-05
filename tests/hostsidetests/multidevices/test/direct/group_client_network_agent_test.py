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
import time

from android.platform.test.annotations import ApiTest
from mobly import asserts
from mobly import signals
from mobly import test_runner
from mobly import utils
from mobly.controllers import android_device
from net_tests_utils.host.python import assert_utils

from direct import constants
from direct import p2p_utils
from direct.flag_decorators import enable_compat_flag, requires_aconfig_flag
from direct.sdk_decorators import requires_sdk_full
from direct.wifi_direct_test_base import WifiDirectTestBase
import wifi_test_utils

_GROUP_OWNER_DISCOVER_RETRY = 3
NET_CAPABILITY_LOCAL_NETWORK = 36
NET_CAPABILITY_NOT_RESTRICTED = 13
TRANSPORT_WIFI = 1

# Copied from android.net.connectivity.ConnectivityCompatChanges.ENABLE_MATCH_NON_THREAD_LOCAL_NETWORKS
ENABLE_MATCH_NON_THREAD_LOCAL_NETWORKS = 349487600

@enable_compat_flag(ENABLE_MATCH_NON_THREAD_LOCAL_NETWORKS, constants.WIFI_SNIPPET_PACKAGE_NAME)
class GroupClientNetworkAgentTest(WifiDirectTestBase):
    """Tests for verifying GC network agent capabilities."""

    group_owner_ad: android_device.AndroidDevice
    client_ad: android_device.AndroidDevice

    def setup_roles(self) -> None:
        self.group_owner_ad, self.client_ad, *_ = self.ads
        self.group_owner_ad.debug_tag = (
            f'{self.group_owner_ad.serial}-GroupOwner'
        )
        self.client_ad.debug_tag = f'{self.client_ad.serial}-Client'

    def _eventually_expect_caps(self, callback_handler, expected_capability: int) -> None:
        """Verifies GC network agent eventually has the expected capability."""
        logging.info('Verifying GC network agent has capability: %d', expected_capability)
        callback_id = callback_handler.callback_id

        end_time = time.monotonic() + 30
        while time.monotonic() < end_time:
            try:
                callback_handler.waitForEvent(
                    event_name='NetworkCallback',
                    predicate=lambda e: e.data['callbackName'] == 'onCapabilitiesChanged',
                    timeout=5,
                )
            except Exception:
                pass
            try:
                if self.client_ad.wifi.connectivityHasCapability(callback_id, expected_capability):
                    return
            except Exception:
                pass

        asserts.fail(f'Client network agent should have capability {expected_capability}')

    @ApiTest([
        'android.net.wifi.p2p.WifiP2pManager#requestGroupInfo(android.net.wifi.p2p.WifiP2pManager.Channel, android.net.wifi.p2p.WifiP2pManager.GroupInfoListener)',
    ])
    @requires_sdk_full(37.1)
    @requires_aconfig_flag('com.android.wifi.flags.p2p_gc_network_agent')
    def test_gc_network_agent_local_network(self) -> None:
        """Verifies GC network agent has LOCAL_NETWORK capability."""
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

        assert_utils.expect_with_retry(
            predicate=discover_go,
            max_retries=_GROUP_OWNER_DISCOVER_RETRY,
            retry_interval_sec=2,
        )

        # Register network callback on Client before connecting
        logging.info('Registering network callback on the client.')
        callback_handler = self.client_ad.wifi.connectivityRegisterNetworkCallback(
            {
                'transport_type': TRANSPORT_WIFI,
                'capability': NET_CAPABILITY_LOCAL_NETWORK,
                'remove_capability': NET_CAPABILITY_NOT_RESTRICTED,
            }
        )

        # Step 4: Establish a connection from the Client to the GO.
        logging.info('Connecting to the group from the client.')
        config = constants.WifiP2pConfig(
            device_address=self.group_owner.p2p_device.device_address,
            wps_setup=constants.WpsInfo.PBC,
        )
        p2p_utils.p2p_connect(
            self.client, self.group_owner, config, self.current_test_info.output_path
        )

        # Step 5: Verify the GC network agent has NET_CAPABILITY_LOCAL_NETWORK
        self._eventually_expect_caps(callback_handler, NET_CAPABILITY_LOCAL_NETWORK)

        # Cleanup network callback
        self.client_ad.wifi.connectivityUnregisterNetwork(callback_handler.callback_id)


if __name__ == '__main__':
    test_runner.main()
