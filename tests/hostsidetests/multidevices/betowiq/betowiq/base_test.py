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

"""Base test class for BetoWiQ."""

import logging

from mobly import base_test
from mobly import records
from mobly.controllers import android_device


class BaseTestClass(base_test.BaseTestClass):
  """Base test class for BetoWiQ.

  NOTE: This should be a thin layer that only contains methods common to all
  tests. Be careful not to hide any test related logic in this layer.
  """

  ads: list[android_device.AndroidDevice]

  def register_ads(self, min_number: int):
    """Registers Android devices for the test."""
    self.ads = self.register_controller(android_device, min_number=min_number)

  def on_fail(self, record: records.TestResult) -> None:
    """Performs actions on test failure."""
    del record  # Unused.
    logging.info('Collecting bugreports...')
    android_device.take_bug_reports(
        self.ads, destination=self.current_test_info.output_path
    )
