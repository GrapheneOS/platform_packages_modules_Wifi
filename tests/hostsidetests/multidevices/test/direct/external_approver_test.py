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

# Lint as: python3
"""Test cases for Wi-Fi Direct External Approver."""

import logging

from android.platform.test.annotations import ApiTest
from mobly import asserts
from mobly import test_runner
from mobly.controllers import android_device

from direct import constants
from direct import p2p_utils
from direct import wifi_direct_test_base
import wifi_test_utils


class ExternalApproverTest(wifi_direct_test_base.WifiDirectTestBase):
    """Test cases for Wi-Fi Direct External Approver."""

    approver_ad: android_device.AndroidDevice
    client_ad: android_device.AndroidDevice

    def setup_roles(self) -> None:
        self.approver_ad, self.client_ad, *_ = self.ads
        self.approver_ad.debug_tag = f'{self.approver_ad.serial}-Approver'
        self.client_ad.debug_tag = f'{self.client_ad.serial}-Client'

    @ApiTest([
        'android.net.wifi.p2p.WifiP2pManager#addExternalApprover(android.net.wifi.p2p.WifiP2pManager.Channel, android.net.MacAddress, android.net.wifi.p2p.WifiP2pManager.ExternalApproverRequestListener)',
        'android.net.wifi.p2p.WifiP2pManager#setConnectionRequestResult(android.net.wifi.p2p.WifiP2pManager.Channel, android.net.MacAddress, int, android.net.wifi.p2p.WifiP2pManager.ActionListener)',
    ])
    def test_connect_with_external_approver_accept(self) -> None:
        """Test p2p connection accepted by external approver.

        Steps:
          1. Initialize Wi-Fi p2p on both devices.
          2. Get Client's MAC address.
          3. Approver adds Client as external approver.
          4. Create group on Approver (acting as GO).
          5. Client discovers Approver.
          6. Client connects to Approver.
          7. Approver receives connection request event.
          8. Approver accepts the request.
          9. Verify both devices show connection established status.
        """
        # Step 1. Initialize Wi-Fi p2p on both devices.
        logging.info('Initializing Wi-Fi p2p.')
        approver = p2p_utils.setup_wifi_p2p(self.approver_ad)
        client = p2p_utils.setup_wifi_p2p(self.client_ad)

        # Step 2. Get Client's MAC address.
        client_device = p2p_utils._get_p2p_device(self.client_ad)
        client_mac = client_device.device_address
        logging.info(f'Client MAC address: {client_mac}')

        # Step 3. Approver adds Client as external approver.
        logging.info(f'Adding external approver on Approver for Client MAC: {client_mac}')
        approver_callback = approver.ad.wifi.wifiP2pAddExternalApprover(client_mac)

        # Step 4. Create a p2p group on the Approver.
        approver.ad.log.debug('Creating a p2p group.')
        frequency = p2p_utils.create_group(approver, config=None)

        # Step 5. Client discovers Approver.
        client.ad.log.info('Searching for the target group owner.')
        peer_p2p_device = p2p_utils.discover_group_owner(
            client=client,
            group_owner_address=approver.p2p_device.device_address,
        )

        # Step 6. Client connects to Approver.
        p2p_config = constants.WifiP2pConfig(
            device_address=approver.p2p_device.device_address,
            wps_setup=constants.WpsInfo.PBC,
        )
        client.ad.log.info(f'Client connecting with config: {p2p_config}')

        # Start connection asynchronously because we need to handle approval on GO
        client.ad.wifi.startWifiP2pConnectTime(p2p_config.to_dict())

        # Step 7. Approver receives connection request event.
        logging.info('Waiting for connection request on Approver...')
        event = approver_callback.waitAndGet('onConnectionRequested', timeout=10)
        logging.info(f'Received event: {event.data}')

        # Step 8. Approver accepts the request.
        logging.info('Accepting connection request...')
        approver.ad.wifi.wifiP2pSetConnectionRequestResult(
            client_mac, constants.ConnectionRequestResponse.ACCEPT
        )

        # Step 9. Verify connection is established on both side.
        # We wait for connection changed broadcast.

        # Wait for connection on client
        client_connected = client.broadcast_receiver.waitForEvent(
            event_name=constants.WIFI_P2P_CONNECTION_CHANGED_ACTION,
            predicate=lambda event: event.data.get('isConnected', False),
            timeout=15,
        )
        asserts.assert_true(client_connected.data['isConnected'], 'Client failed to connect')

        # Wait for connection on approver
        approver_connected = approver.broadcast_receiver.waitForEvent(
            event_name=constants.WIFI_P2P_CONNECTION_CHANGED_ACTION,
            predicate=lambda event: event.data.get('isConnected', False),
            timeout=15,
        )
        asserts.assert_true(approver_connected.data['isConnected'], 'Approver failed to connect')

        # Clean up
        logging.info('Disconnecting...')
        p2p_utils.remove_group_and_verify_disconnected(
            client, approver, is_group_negotiation=False
        )

        # Remove external approver
        approver.ad.wifi.wifiP2pRemoveExternalApprover(client_mac)




if __name__ == '__main__':
    test_runner.main()
