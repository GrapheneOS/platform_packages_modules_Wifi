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

"""Decorators for managing system compat overrides and runtime aconfig flags."""

import functools
import logging

from android.platform.test.flag import flag_value_provider
from direct import p2p_utils
from mobly import asserts


def enable_compat_flag(compat_id: int, package_name: str):
    """Class decorator to enable an Android compat override during Mobly lifecycle.

    Note: The target package (e.g., Mobly snippet package) must be loaded after
    enabling this flag. Because enabling a compat override force stops the app
    process, loading snippets prior to this setup will sever the RPC connection.
    """
    def decorator(cls):
        orig_setup_device = getattr(cls, '_setup_device', None)
        orig_teardown_class = getattr(cls, 'teardown_class', None)

        def wrapped_setup_device(self, ad):
            ad.adb.shell(f'am compat enable {compat_id} {package_name}')
            if orig_setup_device:
                orig_setup_device(self, ad)

        def wrapped_teardown_class(self):
            if orig_teardown_class:
                orig_teardown_class(self)
            for ad in getattr(self, 'ads', []):
                ad.adb.shell(f'am compat reset {compat_id} {package_name}')

        cls._setup_device = wrapped_setup_device
        cls.teardown_class = wrapped_teardown_class
        return cls

    return decorator


def device_conditional_skip(check_fn, decorator_name: str):
    """Helper to create a method-level decorator that skips if check_fn returns (True, reason)."""
    def decorator(target):
        if isinstance(target, type):
            raise TypeError(
                f'@{decorator_name} cannot be applied to a class. '
                'Use it on test methods instead to avoid TradeFed run failures.'
            )
        @functools.wraps(target)
        def wrapper(self, *args, **kwargs):
            for ad in getattr(self, 'ads', []):
                skip_cond, reason = check_fn(ad)
                asserts.skip_if(skip_cond, reason)
            return target(self, *args, **kwargs)
        return wrapper
    return decorator


def requires_aconfig_flag(flag_name: str):
    """Decorator to skip a test method if an aconfig flag is disabled.

    Note: Class-level decoration is not supported because raising TestSkip in
    setup_class causes TradeFed's Mobly parser to treat it as a run failure
    (b/519864838). Use method-level decoration instead.
    """
    return device_conditional_skip(
        lambda ad: (
            not flag_value_provider.FlagValueProvider(ad).get_boolean(flag_name),
            f'Aconfig flag {flag_name} is disabled on {ad.serial}',
        ),
        'requires_aconfig_flag',
    )


requires_p2p_r2 = device_conditional_skip(
    lambda ad: (
        not ad.wifi.wifiP2pIsWiFiDirectR2Supported(),
        f'Wi-Fi Direct R2 is not supported on {ad.serial}',
    ),
    'requires_p2p_r2',
)


requires_p2p_pcc_mode = device_conditional_skip(
    lambda ad: (
        not ad.wifi.wifiP2pIsPccModeSupported(),
        f'P2P PCC mode is not supported on {ad.serial}',
    ),
    'requires_p2p_pcc_mode',
)


requires_p2p_6g = device_conditional_skip(
    lambda ad: (
        not p2p_utils.is_6g_p2p_supported(ad),
        f'6 GHz P2P is not supported/allowed in the current regulatory domain of {ad.serial}',
    ),
    'requires_p2p_6g',
)
