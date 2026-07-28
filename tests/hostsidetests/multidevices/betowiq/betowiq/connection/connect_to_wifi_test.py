"""Mobly test for connecting Android device to a programmable AP."""

import logging
import time
from typing import Any

from betowiq.connection import test_utils
from betowiq.connection import types
from mobly import asserts
from mobly import base_test
from mobly import test_runner
from mobly.controllers import android_device
from mobly.controllers.wifi import openwrt_device
from mobly.controllers.wifi.lib import wifi_configs as wifi_configs_lib
from mobly.controllers.wifi.lib.encryption import open as open_encryption

APK_PACKAGE = 'com.google.snippet.wifi'


def assert_wifi_connection_correct(
    scan_results: list[types.ScanResult],
    current_connection_info: types.WifiInfo,
    expected_ssid: str,
    expected_bssid: str,
):
  """Asserts that the Wi-Fi connection is correct."""
  logging.info('Checking whether the current wifi connection info is expected.')
  logging.info('Scan results: %s', scan_results)
  logging.info('Current connection info: %s', current_connection_info)
  asserts.assert_equal(
      current_connection_info.ssid,
      expected_ssid,
      'The SSID of the current connection info does not match the expected'
      ' SSID.',
  )
  asserts.assert_equal(
      current_connection_info.bssid,
      expected_bssid,
      'The BSSID of the current connection info does not match the expected'
      ' BSSID.',
  )


class ConnectToWifiTest(base_test.BaseTestClass):
  """Test class for connecting Android DUT to OpenWrt AP."""

  ad: android_device.AndroidDevice
  ap: openwrt_device.OpenWrtDevice

  def _setup_android_device(self, ad: android_device.AndroidDevice):
    """Sets up the Android device controller."""
    test_utils.enable_wifi_verbose_logging(ad)
    test_utils.set_screen_on_and_unlock(ad)
    # Make sure location mode is on before triggering any Wi-Fi scan.
    test_utils.set_location_mode_on(ad)

    # Make sure the screen is on before loading the snippet.
    # Otherwise, the snippet loading might fail on some devices.
    self.ad.load_snippet('wifi', APK_PACKAGE)

  def setup_class(self):
    """Sets up Android device and OpenWrt device controllers.

    Steps:
    1. Initialize the AndroidDevice controller to acquire the Android DUT.
    2. Initialize the OpenWrtDevice controller to acquire the programmable AP.
    """
    # Step 1: Initialize the AndroidDevice controller to acquire the Android DUT.
    self.ad = self.register_controller(android_device)[0]
    self._setup_android_device(self.ad)

    # Step 2: Initialize the OpenWrtDevice controller to acquire the programmable AP.
    self.ap = self.register_controller(openwrt_device)[0]

  def setup_test(self):
    """Sets up the test by enabling Wi-Fi on the Android DUT.

    Steps:
    1. On the Android DUT, enable Wi-Fi.
    """
    # Step 1: On the Android DUT, factory reset and enable Wi-Fi.
    self.ad.log.info('Enabling Wi-Fi.')
    self.ad.wifi.wifiFactoryReset()
    self.ad.wifi.wifiSetScanThrottleState(False)
    self.ad.wifi.wifiToggleEnable()

  def test_connect_to_open_wifi(self):
    """Tests starting an open Wi-Fi network and connecting the Android DUT to it.

    Test Steps:
    1. Start an open Wi-Fi network on the programmable AP (OpenWrtDevice) with a
    unique SSID. Verify: The Wi-Fi network is successfully started on the AP.
    2. Connect the Android DUT to the Wi-Fi network using the unique SSID.
    Verify: The Android DUT is successfully connected to the open Wi-Fi network.
    """
    # Step 1: Start an open Wi-Fi network on the programmable AP (OpenWrtDevice)
    # with a unique SSID. Verify: The Wi-Fi network is successfully started on
    # the AP.
    self.ssid = 'TestOpenWifi_' + str(int(time.time()))
    self.ad.log.info('Starting open Wi-Fi network with SSID %s', self.ssid)

    wifi_config = wifi_configs_lib.WiFiConfig(
        ssid=self.ssid,
        encryption_config=open_encryption.Open(),
        channel=6,
    )
    wifi_info = self.ap.start_wifi(config=wifi_config)
    asserts.assert_equal(
        wifi_info.ssid,
        self.ssid,
        'The SSID of the started Wi-Fi does not match the expected SSID.',
    )

    scan_results_raw = self.ad.wifi.wifiScanAndGetResultsWithShellPermission()
    scan_results = [types.ScanResult(**sr) for sr in scan_results_raw]

    # Step 2: Connect the Android DUT to the Wi-Fi network using the unique SSID
    self.ad.log.info('Connecting to Wi-Fi network %s', self.ssid)
    ad_wifi_connect_config = {'SSID': self.ssid}
    self.ad.wifi.wifiConnecting(ad_wifi_connect_config)

    # Get the current Wi-Fi connection info from the Android DUT.
    current_connection_info_raw = self.ad.wifi.wifiGetCurrentConnectionInfo()
    current_connection_info = types.WifiInfo(**current_connection_info_raw)

    # Verify the Android DUT is successfully connected to the open Wi-Fi network
    assert_wifi_connection_correct(
        scan_results,
        current_connection_info,
        expected_ssid=wifi_info.ssid,
        expected_bssid=wifi_info.bssid,
    )
    self.ad.log.info('Successfully connected to %s', self.ssid)

  def teardown_test(self):
    """Tears down the test by forgetting the Wi-Fi network and stopping the AP.

    Steps:
    1. Forget the Wi-Fi network on the Android DUT to remove the network
    configuration.
    2. Stop the Wi-Fi network on the programmable AP (OpenWrtDevice).
    """
    # Step 1: Forget the saved Wi-Fi network on the Android DUT.
    self.ad.wifi.wifiClearConfiguredNetworks()

    # Step 2: Stop the Wi-Fi network on the programmable AP.
    self.ap.stop_all_wifi()

    # Collect excerpts
    self.ad.services.create_output_excerpts_all(self.current_test_info)
    self.ap.services.create_output_excerpts_all(self.current_test_info)


if __name__ == '__main__':
  test_runner.main()
