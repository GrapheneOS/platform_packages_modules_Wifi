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

import logging
import time
from mobly import asserts


def eventually_expect_network_callback(
    handler, callback_name: str, predicate, timeout: int = 30
):
    end_time = time.monotonic() + timeout
    while time.monotonic() < end_time:
        try:
            handler.waitForEvent(
                event_name='NetworkCallback',
                predicate=lambda e: e.data['callbackName'] == callback_name,
                timeout=5,
            )
        except Exception as e:
            logging.info('waitForEvent waiting for %s timed out or failed: %s', callback_name, e)
        try:
            ret = predicate()
            if ret is not False and ret is not None:
                return ret
        except Exception as e:
            logging.exception('Exception while verifying %s predicate: %s', callback_name, e)
    return None


def eventually_expect_caps(client_ad, callback_handler, expected_capability: int) -> None:
    """Verifies GC network agent eventually has the expected capability."""
    logging.info('Verifying GC network agent has capability: %d', expected_capability)
    callback_id = callback_handler.callback_id

    def verify_caps():
        if client_ad.wifi.connectivityHasCapability(callback_id, expected_capability):
            return True
        return False

    if not eventually_expect_network_callback(
        callback_handler, 'onCapabilitiesChanged', verify_caps
    ):
        asserts.fail(f'Client network agent should have capability {expected_capability}')


def eventually_expect_link_properties_gateway(
    client_ad, callback_handler, expected_gateway: str | None
):
    """Verifies GC network agent eventually has the expected gateway in LinkProperties."""
    logging.info('Verifying GC network agent has gateway: %s', expected_gateway)
    callback_id = callback_handler.callback_id

    def verify_gateway():
        lp = client_ad.wifi.connectivityGetLinkProperties(callback_id)
        logging.info('connectivityGetLinkProperties lp: %s', lp)
        has_default_route = False
        for route in lp.get('routes', []):
            if route.get('defaultRoute') or route.get('isDefaultRoute'):
                has_default_route = True
                gateway_ip = route.get('gateway')
                logging.info('Found default route with gateway_ip: %s', gateway_ip)
                if gateway_ip == expected_gateway:
                    return lp
        if expected_gateway is None and not has_default_route:
            return lp
        return False

    res = eventually_expect_network_callback(
        callback_handler, 'onLinkPropertiesChanged', verify_gateway
    )
    if res is False or res is None:
        asserts.fail(f'Client network agent should have gateway {expected_gateway}')
    return res
