"""Utility functions for general test related operations."""

from mobly import asserts
from mobly.controllers import android_device


def set_screen_on_and_unlock(device: android_device.AndroidDevice):
  """Sets the screen to stay on and unlocks the device.

  Args:
      device: AndroidDevice instance.
  """
  device.adb.shell('input keyevent KEYCODE_WAKEUP')
  device.adb.shell('wm dismiss-keyguard')
  device.adb.shell('svc power stayon true')


def enable_wifi_verbose_logging(device: android_device.AndroidDevice):
  """Sets the Wi-Fi verbose logging developer option to Enable."""
  device.adb.shell('cmd wifi set-verbose-logging enabled')


def set_location_mode_on(device: android_device.AndroidDevice):
  """Sets the location mode to on."""
  device.adb.shell(
      'settings put secure location_mode 3'  # LOCATION_MODE_HIGH_ACCURACY
  )
  location_mode = device.adb.shell('settings get secure location_mode')
  location_mode = int(location_mode.decode('utf-8').strip())
  asserts.assert_equal(
      location_mode,
      3,  # LOCATION_MODE_HIGH_ACCURACY
      'Failed to enable location mode.',
  )
