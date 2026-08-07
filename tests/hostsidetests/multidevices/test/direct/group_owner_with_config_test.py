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
"""Test cases that create p2p group with group configurations."""

from collections.abc import Sequence
from typing import Optional
import dataclasses
import datetime
import logging

from mobly import asserts
from mobly import records
from mobly import signals
from mobly import test_runner
from mobly import utils
from mobly.controllers import android_device
from snippet_uiautomator import uiautomator

from direct import constants
from direct.constants import PccMode
from direct.constants import WifiP2pGroupSecurity
from direct import p2p_utils
import wifi_test_utils
from android.platform.test.annotations import ApiTest
from direct.wifi_direct_test_base import WifiDirectTestBase
from direct.flag_decorators import requires_p2p_pcc_mode, requires_p2p_6g

_FREQ_2G = 2447
_FREQ_5G = 5180
_FREQ_6G = 5975
_GROUP_OWNER_DISCOVER_RETRY = 3
_TEST_WPA2_NETWORK_NAME = 'DIRECT-WPA2-Test'
_TEST_WPA2_PASSPHRASE = 'wpa2password'
_TEST_WPA3_NETWORK_NAME = 'DIRECT-WPA3-Test'
_TEST_WPA3_PASSPHRASE = 'wpa3password'


class GroupOwnerWithConfigTest(WifiDirectTestBase):
    """Test cases that create p2p group with group configurations.

    All tests in this class share the same test steps and expected results.
    The difference is that they are testing against different p2p group
    configurations.

    Test Preconditions:
        Two Android phones that support Wi-Fi Direct.

    Test Steps:
        1. Initialize Wi-Fi p2p on both devices.
        2. Create a p2p group on one device (group owner device) with specific
           group configuration. Verify its p2p role is group owner.
        3. Initiate p2p device discovery on another device (client device).
           Verify that it discovers the group owner.
        4. The client connects the group owner with the same group
           configuration. Verify both devices show connection established
           status.
        5. Remove the p2p group on the client. Verify both devices show
           connection stopped status.
    """

    group_owner_ad: android_device.AndroidDevice
    client_ad: android_device.AndroidDevice

    def setup_roles(self) -> None:
        self.group_owner_ad, self.client_ad, *_ = self.ads
        self.group_owner_ad.debug_tag = (
            f'{self.group_owner_ad.serial}-GroupOwner'
        )
        self.client_ad.debug_tag = f'{self.client_ad.serial}-Client'

    @ApiTest([
        'android.net.wifi.p2p.WifiP2pManager#createGroup(android.net.wifi.p2p.WifiP2pManager.Channel, android.net.wifi.p2p.WifiP2pConfig, android.net.wifi.p2p.WifiP2pManager.ActionListener)',
        'android.net.wifi.p2p.WifiP2pManager#removeGroup(android.net.wifi.p2p.WifiP2pManager.Channel, android.net.wifi.p2p.WifiP2pManager.ActionListener)',
    ])
    def test_p2p_group_with_band_auto(self) -> None:
        """Tests p2p group without specifying band or frequency.

        See class docstring for the test steps and expected results.
        """
        self._test_create_and_join_p2p_group(
            constants.WifiP2pConfig(
                network_name='DIRECT-XY-HELLO-%s' % utils.rand_ascii_str(5),
                passphrase='PWD-%s' % utils.rand_ascii_str(5),
                group_operating_band=None,
                group_operating_frequency=None,
            )
        )

    @ApiTest([
        'android.net.wifi.p2p.WifiP2pManager#createGroup(android.net.wifi.p2p.WifiP2pManager.Channel, android.net.wifi.p2p.WifiP2pConfig, android.net.wifi.p2p.WifiP2pManager.ActionListener)',
        'android.net.wifi.p2p.WifiP2pManager#removeGroup(android.net.wifi.p2p.WifiP2pManager.Channel, android.net.wifi.p2p.WifiP2pManager.ActionListener)',
    ])
    def test_p2p_group_with_band_2g(self) -> None:
        """Tests p2p group by forcing the system to pick the frequency from
        the 2.4GHz band.

        See class docstring for the test steps and expected results.
        """
        network_name = 'DIRECT-XY-HELLO-2.4G-%s' % utils.rand_ascii_str(5)
        self._test_create_and_join_p2p_group(
            constants.WifiP2pConfig(
                network_name=network_name,
                passphrase='PWD-%s' % utils.rand_ascii_str(5),
                group_operating_band=constants.Band.GROUP_OWNER_BAND_2GHZ,
                group_operating_frequency=None,
            )
        )

    @ApiTest([
        'android.net.wifi.p2p.WifiP2pManager#createGroup(android.net.wifi.p2p.WifiP2pManager.Channel, android.net.wifi.p2p.WifiP2pConfig, android.net.wifi.p2p.WifiP2pManager.ActionListener)',
        'android.net.wifi.p2p.WifiP2pManager#removeGroup(android.net.wifi.p2p.WifiP2pManager.Channel, android.net.wifi.p2p.WifiP2pManager.ActionListener)',
    ])
    def test_p2p_group_with_fixed_frequency(self) -> None:
        """Tests p2p group by forcing the system to a fixed operating frequency.

        See class docstring for the test steps and expected results.
        """
        network_name = (
            'DIRECT-XY-HELLO-%dMHz-%s' % ( _FREQ_2G, utils.rand_ascii_str(5))
        )
        self._test_create_and_join_p2p_group(
            constants.WifiP2pConfig(
                network_name=network_name,
                passphrase='PWD-%s' % utils.rand_ascii_str(5),
                group_operating_band=None,
                group_operating_frequency=_FREQ_2G,
            )
        )

    def _test_create_and_join_p2p_group(
        self, p2p_config: constants.WifiP2pConfig
    ):
        # Step 1. Initialize Wi-Fi p2p on both devices.
        group_owner = p2p_utils.setup_wifi_p2p(self.group_owner_ad)
        client = p2p_utils.setup_wifi_p2p(self.client_ad)

        # Step 2. Create a p2p group on one device (group owner device) with
        # specific group configuration.
        p2p_utils.create_group(group_owner, config=p2p_config)

        # Step 3. Initiate p2p device discovery on the client device.
        # Adding a retry because GC might fail to discover GO in one scan
        # attempt. GO is operating on channel 149, P2P protocol scans channel
        # 149 only once as a part of full scan in P2P_FIND.
        for i in range(_GROUP_OWNER_DISCOVER_RETRY):
            try:
                peer_p2p_device = p2p_utils.discover_group_owner(
                    client=client,
                    group_owner_address=group_owner.p2p_device.device_address
                )
                break
            except signals.TestFailure:
                if i == _GROUP_OWNER_DISCOVER_RETRY - 1:
                    raise
                client.ad.log.exception(
                    'Failed to discover group owner %s. Trying again...',
                    group_owner.p2p_device.device_address
                )
        asserts.assert_true(
            peer_p2p_device.is_group_owner,
            f'P2p device {peer_p2p_device} should be group owner.',
        )

        # Step 4. The client connects the group owner with the same p2p group
        # configuration.
        p2p_utils.p2p_connect(
            client,
            group_owner,
            p2p_config,
            hsv_output_path=self.current_test_info.output_path,
        )

        # Step 5. Remove the p2p group on the client.
        p2p_utils.remove_group_and_verify_disconnected(
            client, group_owner, is_group_negotiation=False
        )




    def _test_p2p_v2_connection(
        self,
        config_security: WifiP2pGroupSecurity,
        expected_security: WifiP2pGroupSecurity,
        pcc_mode: Optional[PccMode] = None,
        frequency_mhz: Optional[int] = None,
    ):
        """Helper to test P2P V2 connection and security type verification.

        Args:
            config_security: The security type to configure the group with.
            expected_security: The expected security type of the established connection.
            pcc_mode: The PCC mode to set on the group owner configuration.
                If None, the PCC mode is not set (e.g. for standard legacy or
                auto-upgrade testing).
            frequency_mhz: The operating frequency of the group.
        """
        group_owner = p2p_utils.setup_wifi_p2p(self.group_owner_ad)
        client = p2p_utils.setup_wifi_p2p(self.client_ad)

        if config_security == WifiP2pGroupSecurity.WPA2_PSK:
            network_name = _TEST_WPA2_NETWORK_NAME
            passphrase = _TEST_WPA2_PASSPHRASE
        else:
            network_name = _TEST_WPA3_NETWORK_NAME
            passphrase = _TEST_WPA3_PASSPHRASE

        self.group_owner_ad.log.info(
            'Creating config with network_name=%s, pcc_mode=%s, frequency_mhz=%s',
            network_name,
            pcc_mode,
            frequency_mhz,
        )
        p2p_config_owner = constants.WifiP2pConfig(
            network_name=network_name,
            passphrase=passphrase,
            pcc_mode=pcc_mode,
            group_operating_frequency=frequency_mhz,
        )

        # Step 2: Create a p2p group on the group owner device.
        p2p_utils.create_group(group_owner, config=p2p_config_owner)

        # Verify the security type on the Group Owner.
        group_owner.ad.log.info('Verifying security type on Group Owner.')
        owner_security_type = group_owner.ad.wifi.wifiP2pGetSecurityType()
        asserts.assert_equal(
            owner_security_type,
            expected_security,
            f'Group Owner security type was not {expected_security} as expected.',
        )

        # Step 3: The client connects to the group owner
        p2p_config_client = constants.WifiP2pConfig(
            network_name=p2p_config_owner.network_name,
            passphrase=p2p_config_owner.passphrase,
            group_operating_frequency=frequency_mhz,
        )
        # Since we connect directly using network name and passphrase without prior
        # peer discovery, the peer list remains empty. Thus, we must skip waiting
        # for peer connection status.
        p2p_utils.p2p_connect(
            client,
            group_owner,
            p2p_config_client,
            hsv_output_path=self.current_test_info.output_path,
            wait_for_peer_connected=False,
        )

        # Step 4: Verify the security type on the Client.
        client.ad.log.info('Verifying security type on Client.')
        client_security_type = client.ad.wifi.wifiP2pGetSecurityType()
        asserts.assert_equal(
            client_security_type,
            expected_security,
            f'Client security type was not {expected_security} as expected.',
        )

        # Step 5: Remove the p2p group on the client.
        p2p_utils.remove_group_and_verify_disconnected(
            client, group_owner, is_group_negotiation=False, verify_peer_list=False
        )

    @ApiTest([
        'android.net.wifi.p2p.WifiP2pManager#createGroup(android.net.wifi.p2p.WifiP2pManager.Channel, android.net.wifi.p2p.WifiP2pConfig, android.net.wifi.p2p.WifiP2pManager.ActionListener)',
        'android.net.wifi.p2p.WifiP2pManager#removeGroup(android.net.wifi.p2p.WifiP2pManager.Channel, android.net.wifi.p2p.WifiP2pManager.ActionListener)',
    ])
    @requires_p2p_pcc_mode
    def test_p2p_v2_wpa3_connection_legacy_or_r2(self) -> None:
        """Tests P2P V2 WPA3 connection with PCC mode LEGACY_OR_R2."""
        self._test_p2p_v2_connection(
            config_security=WifiP2pGroupSecurity.WPA3_SAE,
            expected_security=WifiP2pGroupSecurity.WPA3_SAE,
            pcc_mode=PccMode.CONNECTION_TYPE_LEGACY_OR_R2,
        )

    @ApiTest([
        'android.net.wifi.p2p.WifiP2pManager#createGroup(android.net.wifi.p2p.WifiP2pManager.Channel, android.net.wifi.p2p.WifiP2pConfig, android.net.wifi.p2p.WifiP2pManager.ActionListener)',
        'android.net.wifi.p2p.WifiP2pManager#removeGroup(android.net.wifi.p2p.WifiP2pManager.Channel, android.net.wifi.p2p.WifiP2pManager.ActionListener)',
    ])
    @requires_p2p_pcc_mode
    def test_p2p_v2_wpa3_connection_r2_only(self) -> None:
        """Tests P2P V2 WPA3 connection with PCC mode R2_ONLY."""
        self._test_p2p_v2_connection(
            config_security=WifiP2pGroupSecurity.WPA3_SAE,
            expected_security=WifiP2pGroupSecurity.WPA3_SAE,
            pcc_mode=PccMode.CONNECTION_TYPE_R2_ONLY,
        )

    @ApiTest([
        'android.net.wifi.p2p.WifiP2pManager#createGroup(android.net.wifi.p2p.WifiP2pManager.Channel, android.net.wifi.p2p.WifiP2pConfig, android.net.wifi.p2p.WifiP2pManager.ActionListener)',
        'android.net.wifi.p2p.WifiP2pManager#removeGroup(android.net.wifi.p2p.WifiP2pManager.Channel, android.net.wifi.p2p.WifiP2pManager.ActionListener)',
    ])
    @requires_p2p_pcc_mode
    def test_p2p_wpa2_auto_upgrade_to_wpa3(self) -> None:
        """Tests the framework auto-upgrade feature from WPA2 to WPA3."""
        self._test_p2p_v2_connection(
            config_security=WifiP2pGroupSecurity.WPA2_PSK,
            expected_security=WifiP2pGroupSecurity.WPA3_SAE,
        )

    @ApiTest([
        'android.net.wifi.p2p.WifiP2pManager#createGroup(android.net.wifi.p2p.WifiP2pManager.Channel, android.net.wifi.p2p.WifiP2pConfig, android.net.wifi.p2p.WifiP2pManager.ActionListener)',
        'android.net.wifi.p2p.WifiP2pManager#removeGroup(android.net.wifi.p2p.WifiP2pManager.Channel, android.net.wifi.p2p.WifiP2pManager.ActionListener)',
    ])
    @requires_p2p_pcc_mode
    def test_p2p_v2_legacy_only_forced_upgrade_to_wpa3(self) -> None:
        """Tests that legacy-only PCC mode is upgraded to WPA3 on R2 devices."""
        # According to Wi-Fi Direct R2 Specification Section 3.10, a Group Owner
        # that supports R2 shall not be configured in WPA2-Personal Only Mode.
        # Thus, even if the connection type is explicitly set to LEGACY_ONLY, the
        # framework is required to upgrade it to LEGACY_OR_R2, resulting in WPA3.
        self._test_p2p_v2_connection(
            config_security=WifiP2pGroupSecurity.WPA2_PSK,
            expected_security=WifiP2pGroupSecurity.WPA3_SAE,
            pcc_mode=PccMode.CONNECTION_TYPE_LEGACY_ONLY,
        )

    @ApiTest([
        'android.net.wifi.p2p.WifiP2pManager#createGroup(android.net.wifi.p2p.WifiP2pManager.Channel, android.net.wifi.p2p.WifiP2pConfig, android.net.wifi.p2p.WifiP2pManager.ActionListener)',
        'android.net.wifi.p2p.WifiP2pManager#removeGroup(android.net.wifi.p2p.WifiP2pManager.Channel, android.net.wifi.p2p.WifiP2pManager.ActionListener)',
    ])
    @requires_p2p_pcc_mode
    def test_p2p_v2_wpa3_connection_r2_only_5g(self) -> None:
        """Tests P2P V2 WPA3 connection with PCC mode R2_ONLY on 5 GHz frequency."""
        self._test_p2p_v2_connection(
            config_security=WifiP2pGroupSecurity.WPA3_SAE,
            expected_security=WifiP2pGroupSecurity.WPA3_SAE,
            pcc_mode=PccMode.CONNECTION_TYPE_R2_ONLY,
            frequency_mhz=_FREQ_5G,
        )

    @ApiTest([
        'android.net.wifi.p2p.WifiP2pManager#createGroup(android.net.wifi.p2p.WifiP2pManager.Channel, android.net.wifi.p2p.WifiP2pConfig, android.net.wifi.p2p.WifiP2pManager.ActionListener)',
        'android.net.wifi.p2p.WifiP2pManager#removeGroup(android.net.wifi.p2p.WifiP2pManager.Channel, android.net.wifi.p2p.WifiP2pManager.ActionListener)',
    ])
    @requires_p2p_pcc_mode
    @requires_p2p_6g
    def test_p2p_v2_wpa3_connection_r2_only_6g(self) -> None:
        """Tests P2P V2 WPA3 connection with PCC mode R2_ONLY on 6 GHz frequency."""
        self._test_p2p_v2_connection(
            config_security=WifiP2pGroupSecurity.WPA3_SAE,
            expected_security=WifiP2pGroupSecurity.WPA3_SAE,
            pcc_mode=PccMode.CONNECTION_TYPE_R2_ONLY,
            frequency_mhz=_FREQ_6G,
        )


if __name__ == '__main__':
    test_runner.main()
