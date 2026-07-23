package android.net.wifi;

import android.net.wifi.DeviceWiphyCapabilities;

/** {@hide} */
oneway interface IDeviceWiphyCapabilitiesCallback {
    void onResult(in DeviceWiphyCapabilities capabilities);
    void onFailure(int errorCode);
}
