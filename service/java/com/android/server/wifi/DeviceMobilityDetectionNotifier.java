/*
 * Copyright (C) 2026 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.android.server.wifi;

import android.app.Notification;
import android.app.PendingIntent;
import android.content.Intent;
import android.graphics.drawable.Icon;
import android.net.wifi.WifiContext;
import android.provider.Settings;

import com.android.wifi.resources.R;

/**
 * Helper class to generate device mobility detection notification
 */
public class DeviceMobilityDetectionNotifier {

    private static final String TAG = "DeviceMobilityDetectionNotifier";
    private final WifiContext mContext;
    private final FrameworkFacade mFrameworkFacade;
    private final WifiNotificationManager mNotificationManager;
    private static final int NOTIFICATION_ID = 10_000; // hardcoded ID for testing purposes

    public DeviceMobilityDetectionNotifier(WifiContext context, FrameworkFacade framework,
            WifiNotificationManager wifiNotificationManager) {
        mContext = context;
        mFrameworkFacade = framework;
        mNotificationManager = wifiNotificationManager;
    }

    /**
     * Show notification
     */
    public void showDeviceMobilityNotification(int oldMobilityState, int newMobilityState) {
        String strOldMobility = "OldState = " + convertMovementState(oldMobilityState);
        String strNewMobility = "NewState = " + convertMovementState(newMobilityState);
        showMobilityNotification(strOldMobility, strNewMobility);
    }

    /**
     * Dismiss notification
     */
    public void dismissDeviceMobilityNotification() {
        mNotificationManager.cancel(NOTIFICATION_ID);
    }

    private String convertMovementState(int state) {
        switch (state) {
            case 0: return "Unknown";
            case 1: return "HighMovement";
            case 2: return "LowMovement";
            case 3: return "Stationary";
            default: return "abnormalState: " + state;
        }
    }

    private void showMobilityNotification(String strOldMobility, String strNewMobility) {
        String settingsPackage = mFrameworkFacade.getSettingsPackageName(mContext);
        if (settingsPackage == null) return;
        Intent intent = new Intent(Settings.ACTION_WIRELESS_SETTINGS)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                .setPackage(settingsPackage);

        String title = "Mobility State Changed";
        String message = strOldMobility + " to " + strNewMobility;
        Notification.Builder builder = mFrameworkFacade.makeNotificationBuilder(mContext,
                WifiService.NOTIFICATION_NETWORK_ALERTS)
                .setAutoCancel(true)
                .setShowWhen(false)
                .setLocalOnly(true)
                .setColor(mContext.getResources().getColor(
                        android.R.color.system_notification_accent_color, mContext.getTheme()))
                .setContentTitle(title)
                .setTicker(title)
                .setContentText(message)
                .setStyle(new Notification.BigTextStyle().bigText(message))
                .setSmallIcon(Icon.createWithResource(mContext.getWifiOverlayApkPkgName(),
                        R.drawable.stat_notify_wifi_in_range))
                .setContentIntent(mFrameworkFacade.getActivity(
                        mContext, 0, intent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE));
        mNotificationManager.notify(NOTIFICATION_ID, builder.build());
    }
}
