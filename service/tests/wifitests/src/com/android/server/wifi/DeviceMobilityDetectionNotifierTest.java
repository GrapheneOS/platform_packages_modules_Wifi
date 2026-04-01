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

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.app.Notification;
import android.content.res.Resources;
import android.net.wifi.WifiContext;

import androidx.test.filters.SmallTest;

import org.junit.Before;
import org.junit.Test;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

/**
 * Unit tests for {@link DeviceMobilityDetectionNotifier}.
 */
@SmallTest
public class DeviceMobilityDetectionNotifierTest extends WifiBaseTest {
    private static final int NOTIFICATION_ID = 10_000;

    @Mock private WifiContext mContext;
    @Mock private FrameworkFacade mFrameworkFacade;
    @Mock private WifiNotificationManager mNotificationManager;
    @Mock private Resources mResources;
    @Mock private Notification.Builder mNotificationBuilder;

    private DeviceMobilityDetectionNotifier mNotifier;
    private static final String NOTIFICATION_TITLE = "Mobility State Changed";

    @Before
    public void setUp() throws Exception {
        MockitoAnnotations.initMocks(this);

        when(mContext.getResources()).thenReturn(mResources);
        when(mContext.getWifiOverlayApkPkgName()).thenReturn("test.com.android.wifi.resources");
        when(mFrameworkFacade.getSettingsPackageName(any())).thenReturn("com.android.settings");
        when(mFrameworkFacade.makeNotificationBuilder(any(), anyString()))
                .thenReturn(mNotificationBuilder);

        // Stub builder methods to return the same builder instance for chaining
        when(mNotificationBuilder.setAutoCancel(anyBoolean())).thenReturn(mNotificationBuilder);
        when(mNotificationBuilder.setShowWhen(anyBoolean())).thenReturn(mNotificationBuilder);
        when(mNotificationBuilder.setLocalOnly(anyBoolean())).thenReturn(mNotificationBuilder);
        when(mNotificationBuilder.setColor(anyInt())).thenReturn(mNotificationBuilder);
        when(mNotificationBuilder.setContentTitle(any())).thenReturn(mNotificationBuilder);
        when(mNotificationBuilder.setTicker(any())).thenReturn(mNotificationBuilder);
        when(mNotificationBuilder.setContentText(any())).thenReturn(mNotificationBuilder);
        when(mNotificationBuilder.setStyle(any())).thenReturn(mNotificationBuilder);
        when(mNotificationBuilder.setSmallIcon(any())).thenReturn(mNotificationBuilder);
        when(mNotificationBuilder.setContentIntent(any())).thenReturn(mNotificationBuilder);
        when(mNotificationBuilder.build()).thenReturn(mock(Notification.class));

        mNotifier = new DeviceMobilityDetectionNotifier(mContext, mFrameworkFacade,
                mNotificationManager);
    }

    @Test
    public void testShowDeviceMobilityNotification() {
        int oldState = 3; // Stationary
        int newState = 1; // HighMovement
        mNotifier.showDeviceMobilityNotification(oldState, newState);

        verify(mNotificationBuilder).setContentTitle(NOTIFICATION_TITLE);
        verify(mNotificationBuilder).setContentText("OldState = Stationary to "
                + "NewState = HighMovement");
        verify(mNotificationManager).notify(eq(NOTIFICATION_ID), any());
    }

    @Test
    public void testShowDeviceMobilityNotificationAllStates() {
        // Test LowMovement (2)
        mNotifier.showDeviceMobilityNotification(1, 2);
        verify(mNotificationBuilder).setContentTitle(NOTIFICATION_TITLE);
        verify(mNotificationBuilder).setContentText("OldState = HighMovement to "
                + "NewState = LowMovement");
        verify(mNotificationManager).notify(eq(NOTIFICATION_ID), any());
    }

    @Test
    public void testShowDeviceMobilityNotificationAbnormalState() {
        int oldState = 0; // Unknown
        int newState = 5; // abnormal
        mNotifier.showDeviceMobilityNotification(oldState, newState);

        verify(mNotificationBuilder).setContentText("OldState = Unknown to "
                + "NewState = abnormalState: 5");
        verify(mNotificationManager).notify(eq(NOTIFICATION_ID), any());
    }

    @Test
    public void testDismissDeviceMobilityNotification() {
        mNotifier.dismissDeviceMobilityNotification();
        verify(mNotificationManager).cancel(NOTIFICATION_ID);
    }

    @Test
    public void testShowDeviceMobilityNotificationNoSettingsPackage() {
        when(mFrameworkFacade.getSettingsPackageName(any())).thenReturn(null);
        mNotifier.showDeviceMobilityNotification(1, 2);
        verify(mNotificationManager, never()).notify(anyInt(), any());
    }
}
