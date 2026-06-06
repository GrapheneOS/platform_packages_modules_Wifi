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
"""Wi-Fi Direct test suite."""

from mobly import base_suite
from mobly import suite_runner

from direct import external_approver_test
from direct import group_client_network_agent_test
from direct import group_owner_negotiation_test
from direct import group_owner_test
from direct import group_owner_with_config_test
from direct import p2p_connection_info_test
from direct import service_discovery_test


class CtsWifiDirectTests(base_suite.BaseSuite):
    """CTS Wi-Fi Direct test suite."""

    def setup_suite(self, config):
        del config  # unused
        self.add_test_class(
            group_owner_negotiation_test.GroupOwnerNegotiationTest
        )
        self.add_test_class(external_approver_test.ExternalApproverTest)
        self.add_test_class(group_owner_test.GroupOwnerTest)
        self.add_test_class(group_owner_with_config_test.GroupOwnerWithConfigTest)
        self.add_test_class(p2p_connection_info_test.P2pConnectionInfoTest)
        self.add_test_class(service_discovery_test.ServiceDiscoveryTest)
        self.add_test_class(group_client_network_agent_test.GroupClientNetworkAgentTest)


if __name__ == '__main__':
    suite_runner.run_suite_class()
