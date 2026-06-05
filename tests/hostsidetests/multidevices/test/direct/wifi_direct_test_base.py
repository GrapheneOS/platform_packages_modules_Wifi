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
"""Base class for Wi-Fi Direct multi-device tests."""

from collections.abc import Sequence
import logging
import time

from mobly import base_test
from mobly import records
from mobly import utils
from mobly.controllers import android_device

from direct import constants
from direct import p2p_utils
import wifi_test_utils


class WifiDirectTestBase(base_test.BaseTestClass):
    """Base class for Wi-Fi Direct multi-device tests."""

    ads: Sequence[android_device.AndroidDevice]

    def setup_class(self) -> None:
        super().setup_class()
        self.ads = self.register_controller(android_device, min_number=2)
        utils.concurrent_exec(
            self._setup_device,
            param_list=[[ad] for ad in self.ads],
            raise_on_exception=True,
        )
        self.setup_roles()

    def setup_roles(self) -> None:
        """Assign roles to devices. Override in subclasses if needed."""
        pass

    def _setup_device(self, ad: android_device.AndroidDevice) -> None:
        ad.load_snippet('wifi', constants.WIFI_SNIPPET_PACKAGE_NAME)
        ad.wifi.utilityBringToForeground()
        wifi_test_utils.enable_wifi_verbose_logging(ad)
        wifi_test_utils.set_screen_on_and_unlock(ad)
        wifi_test_utils.restart_wifi_and_disable_connection_scan(ad)

    def _teardown_wifi_p2p(self, ad: android_device.AndroidDevice):
        try:
            p2p_utils.teardown_wifi_p2p(ad)
        finally:
            ad.services.create_output_excerpts_all(self.current_test_info)

    def teardown_test(self) -> None:
        try:
            utils.concurrent_exec(
                self._teardown_wifi_p2p,
                param_list=[[ad] for ad in self.ads],
                raise_on_exception=True,
            )
        except Exception as e:
            logging.debug('Teardown failed, ignoring exception: %s', e)
        time.sleep(5)

    def teardown_class(self):
        utils.concurrent_exec(
            wifi_test_utils.restore_wifi_auto_join,
            param_list=[[ad] for ad in self.ads],
            raise_on_exception=True,
        )

    def on_fail(self, record: records.TestResult) -> None:
        wifi_test_utils.take_bug_reports(
            self.ads, destination=self.current_test_info.output_path
        )
