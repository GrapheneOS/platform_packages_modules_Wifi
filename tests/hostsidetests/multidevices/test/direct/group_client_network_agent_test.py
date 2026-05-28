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

from direct import callback_utils
from direct import constants
from direct import p2p_utils
from direct.flag_decorators import enable_compat_flag, requires_aconfig_flag
from direct.sdk_decorators import requires_sdk_full
from direct.wifi_direct_test_base import WifiDirectTestBase
import wifi_test_utils

_GROUP_OWNER_DISCOVER_RETRY = 3
NET_CAPABILITY_LOCAL_NETWORK = 36
NET_CAPABILITY_INTERNET = 12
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

    def _setup_p2p_group_and_discover(self) -> None:
        """Initializes Wi-Fi P2P, creates a group on GO, and discovers GO on Client."""
        logging.info('Initializing Wi-Fi p2p.')
        self.group_owner = p2p_utils.setup_wifi_p2p(self.group_owner_ad)
        self.client = p2p_utils.setup_wifi_p2p(self.client_ad)

        logging.info('Creating a p2p group on the GO.')
        p2p_utils.create_group(self.group_owner)

        logging.info('Discovering GO on the client.')
        p2p_utils.discover_group_owner(
            self.client, self.group_owner.p2p_device.device_address
        )

    def _connect_p2p_client(self) -> None:
        """Connects Client to the GO P2P group."""
        logging.info('Connecting to the group from the client.')
        config = constants.WifiP2pConfig(
            device_address=self.group_owner.p2p_device.device_address,
            wps_setup=constants.WpsInfo.PBC,
        )
        p2p_utils.p2p_connect(
            self.client, self.group_owner, config, self.current_test_info.output_path
        )

    @ApiTest([
        'android.net.wifi.p2p.WifiP2pManager#requestGroupInfo(android.net.wifi.p2p.WifiP2pManager.Channel, android.net.wifi.p2p.WifiP2pManager.GroupInfoListener)',
    ])
    @requires_sdk_full(37)
    @requires_aconfig_flag('com.android.wifi.flags.p2p_gc_network_agent')
    def test_gc_network_agent_local_network(self) -> None:
        """Verifies GC network agent has LOCAL_NETWORK capability."""
        self._setup_p2p_group_and_discover()

        # Register network callback on Client before connecting
        logging.info('Registering network callback on the client.')
        callback_handler = self.client_ad.wifi.connectivityRegisterNetworkCallback(
            {
                'transport_type': TRANSPORT_WIFI,
                'capability': NET_CAPABILITY_LOCAL_NETWORK,
            }
        )

        # Establish a connection from the Client to the GO.
        self._connect_p2p_client()

        # Step 5: Verify the GC network agent has NET_CAPABILITY_LOCAL_NETWORK
        callback_utils.eventually_expect_caps(self.client_ad, callback_handler, NET_CAPABILITY_LOCAL_NETWORK)

        # Cleanup network callback
        self.client_ad.wifi.connectivityUnregisterNetwork(callback_handler.callback_id)

    @ApiTest([
        'android.net.wifi.p2p.WifiP2pManager#setGroupExternalGateway(android.net.wifi.p2p.WifiP2pManager.Channel, java.net.InetAddress, android.net.wifi.p2p.WifiP2pManager.ActionListener)',
    ])
    @requires_sdk_full(37)
    @requires_aconfig_flag('com.android.wifi.flags.p2p_gc_network_agent')
    def test_gc_network_agent_external_gateway(self) -> None:
        """Verifies GC network agent capability upgrade and default route on setting external gateway."""
        # Disconnect connected wifi before test
        self.client_ad.wifi.wifiDisableAllSavedNetworks()
        self.group_owner_ad.wifi.wifiDisableAllSavedNetworks()

        self._setup_p2p_group_and_discover()

        # Register network callback on Client for local network before connecting
        logging.info('Registering local network callback on the client.')
        local_callback_handler = self.client_ad.wifi.connectivityRegisterNetworkCallback(
            {
                'transport_type': TRANSPORT_WIFI,
                'capability': NET_CAPABILITY_LOCAL_NETWORK,
            }
        )
        internet_callback_handler = self.client_ad.wifi.connectivityRegisterNetworkCallback(
            {
                'transport_type': TRANSPORT_WIFI,
                'capability': NET_CAPABILITY_INTERNET,
            }
        )

        # Establish a connection from the Client to the GO.
        self._connect_p2p_client()

        # Step 5: Verify the GC network agent has NET_CAPABILITY_LOCAL_NETWORK initially
        callback_utils.eventually_expect_caps(self.client_ad, local_callback_handler, NET_CAPABILITY_LOCAL_NETWORK)
        callback_utils.eventually_expect_link_properties_gateway(self.client_ad, local_callback_handler, None)

        # Step 6: Set external gateway on the client
        logging.info('Setting external gateway 192.168.49.2 on client.')
        self.client_ad.wifi.wifiP2pSetGroupExternalGateway('192.168.49.2', self.client.channel_ids[0])

        # Step 7: Verify the GC network agent gets NET_CAPABILITY_INTERNET and gateway route
        callback_utils.eventually_expect_caps(self.client_ad, internet_callback_handler, NET_CAPABILITY_INTERNET)
        callback_utils.eventually_expect_link_properties_gateway(self.client_ad, internet_callback_handler, '192.168.49.2')

        # Step 8: Clearing external gateway by passing None restores local capabilities
        logging.info('Clearing external gateway on client.')
        self.client_ad.wifi.wifiP2pSetGroupExternalGateway(None, self.client.channel_ids[0])

        callback_utils.eventually_expect_caps(self.client_ad, local_callback_handler, NET_CAPABILITY_LOCAL_NETWORK)
        callback_utils.eventually_expect_link_properties_gateway(self.client_ad, local_callback_handler, None)

        # Cleanup network callbacks
        self.client_ad.wifi.connectivityUnregisterNetwork(local_callback_handler.callback_id)
        self.client_ad.wifi.connectivityUnregisterNetwork(internet_callback_handler.callback_id)


if __name__ == '__main__':
    test_runner.main()
