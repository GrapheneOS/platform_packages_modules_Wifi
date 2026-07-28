import dataclasses


@dataclasses.dataclass
class ScanResult:
  """Represents the android.net.wifi.ScanResult class."""

  BSSID: str
  SSID: str
  capabilities: str
  centerFreq0: int
  centerFreq1: int
  channelWidth: int
  frequency: int
  level: int
  operatorFriendlyName: str
  timestamp: int
  venueName: str
  scan_result_parcel: str


@dataclasses.dataclass
class WifiInfo:
  """Represents the android.net.wifi.WifiInfo class."""

  ssid: str
  bssid: str
  isPrimary: int
