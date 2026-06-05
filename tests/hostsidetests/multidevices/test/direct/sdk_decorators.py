#  Copyright (C) 2026 The Android Open Source Project
#
#  Licensed under the Apache License, Version 2.0 (the "License");
#  you may not use this file except in compliance with.
#  You may obtain a copy of the License at
#
#       http://www.apache.org/licenses/LICENSE-2.0
#
#  Unless required by applicable law or agreed to in writing, software
#  distributed under the License is distributed on an "AS IS" BASIS,
#  WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
#  See the License for the specific language governing permissions and
#  limitations under the License.

"""Decorators for enforcing minimum full SDK version requirements in Mobly tests."""

import functools
import logging
from mobly import asserts


def _check_sdk_full(devices, min_sdk_full: float) -> None:
    for ad in devices:
        sdk_full_str = ad.adb.shell('getprop ro.build.version.sdk_full').decode('utf-8').strip()
        if not sdk_full_str:
            sdk_full_str = ad.adb.shell('getprop ro.build.version.sdk').decode('utf-8').strip()

        try:
            sdk_full = float(sdk_full_str)
        except ValueError:
            asserts.skip(f'{ad.serial} cannot determine float SDK level from string "{sdk_full_str}".')

        if sdk_full < min_sdk_full:
            asserts.skip(
                f'{ad.serial} SDK level {sdk_full} is less than required minimum {min_sdk_full}.'
            )


def requires_sdk_full(min_sdk_full: float):
    """Decorator to skip test method if devices do not meet min full SDK int.

    Compares against ro.build.version.sdk_full (e.g., 37.1 for CINNAMON_BUN_1).

    Note: Class-level decoration is not supported because raising TestSkip in
    setup_class (or during setup_class via _setup_device) causes TradeFed's
    Mobly parser to treat it as a run failure (b/519864838). Use method-level
    decoration instead.
    """
    def decorator(target):
        if isinstance(target, type):
            raise TypeError(
                '@requires_sdk_full cannot be applied to a class. '
                'Use it on test methods instead to avoid TradeFed run failures.'
            )
        @functools.wraps(target)
        def wrapper(self, *args, **kwargs):
            _check_sdk_full(getattr(self, 'ads', []), min_sdk_full)
            return target(self, *args, **kwargs)

        return wrapper

    return decorator
