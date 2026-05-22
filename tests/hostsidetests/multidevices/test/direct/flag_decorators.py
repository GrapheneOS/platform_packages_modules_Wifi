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


def requires_aconfig_flag(flag_name: str):
    """Decorator to skip a test or test class if an aconfig flag is disabled.

    Can be applied to either a test class or a test method.
    """
    def decorator(target):
        if isinstance(target, type):
            orig_setup_class = getattr(target, 'setup_class', None)

            def wrapped_setup_class(self):
                if orig_setup_class:
                    orig_setup_class(self)
                from mobly import signals
                for ad in getattr(self, 'ads', []):
                    flag_output = ad.adb.shell(f'aflags list | grep {flag_name}').decode('utf-8')
                    if 'disabled' in flag_output:
                        raise signals.TestSkip(f'Aconfig flag {flag_name} is disabled on {ad.serial}')

            target.setup_class = wrapped_setup_class
            return target
        else:
            @functools.wraps(target)
            def wrapper(self, *args, **kwargs):
                from mobly import signals
                for ad in getattr(self, 'ads', []):
                    flag_output = ad.adb.shell(f'aflags list | grep {flag_name}').decode('utf-8')
                    if 'disabled' in flag_output:
                        raise signals.TestSkip(f'Aconfig flag {flag_name} is disabled on {ad.serial}')
                return target(self, *args, **kwargs)

            return wrapper

    return decorator
