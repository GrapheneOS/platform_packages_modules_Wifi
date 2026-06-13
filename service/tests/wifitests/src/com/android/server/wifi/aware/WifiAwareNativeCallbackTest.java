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

package com.android.server.wifi.aware;

import static org.junit.Assert.*;
import static org.mockito.Mockito.*;

import android.net.wifi.aware.WifiAwareChannelInfo;
import android.util.SparseArray;

import com.android.server.wifi.WifiBaseTest;

import org.junit.Before;
import org.junit.Test;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

public class WifiAwareNativeCallbackTest extends WifiBaseTest {
    private WifiAwareNativeCallback mDut;
    @Mock
    private WifiAwareStateManager mWifiAwareStateManager;

    @Before
    public void setUp() throws Exception {
        MockitoAnnotations.initMocks(this);
        mDut = new WifiAwareNativeCallback(mWifiAwareStateManager);
    }

    @Test
    public void testForwardCallbacks() {
        mDut.notifyDisableResponse((short) 1, 0);
        verify(mWifiAwareStateManager).onDisableResponse((short) 1, 0);

        mDut.eventDisabled(0);
        verify(mWifiAwareStateManager).onAwareDownNotification(0);
    }

    @Test
    public void testThreadSafetyCallbackCounter() throws Exception {
        int numThreads = 10;
        int numIterations = 1000;
        ExecutorService executor = Executors.newFixedThreadPool(numThreads);
        CountDownLatch latch = new CountDownLatch(numThreads);

        for (int i = 0; i < numThreads; i++) {
            executor.submit(() -> {
                try {
                    for (int j = 0; j < numIterations; j++) {
                        mDut.eventDisabled(0);
                    }
                } finally {
                    latch.countDown();
                }
            });
        }

        assertTrue(latch.await(5, TimeUnit.SECONDS));
        executor.shutdown();

        java.lang.reflect.Field field = WifiAwareNativeCallback.class
                .getDeclaredField("mCallbackCounter");
        field.setAccessible(true);
        android.util.SparseIntArray counter = (android.util.SparseIntArray) field.get(mDut);

        // CB_EV_DISABLED is 1
        assertEquals(numThreads * numIterations, counter.get(1));
    }

    @Test
    public void testThreadSafetyChannelInfo() throws Exception {
        int numThreads = 10;
        int numIterations = 100;
        ExecutorService executor = Executors.newFixedThreadPool(numThreads);
        CountDownLatch latch = new CountDownLatch(numThreads);

        for (int i = 0; i < numThreads; i++) {
            final int threadId = i;
            executor.submit(() -> {
                try {
                    for (int j = 0; j < numIterations; j++) {
                        int ndpId = threadId * numIterations + j;
                        List<WifiAwareChannelInfo> channels = new ArrayList<>();
                        channels.add(new WifiAwareChannelInfo(2412 + ndpId, 0, 1));
                        mDut.eventDataPathConfirm(0, ndpId, true, new byte[6], new byte[0],
                                channels, null);
                        mDut.eventDataPathTerminated(ndpId);
                    }
                } finally {
                    latch.countDown();
                }
            });
        }

        assertTrue(latch.await(5, TimeUnit.SECONDS));
        executor.shutdown();

        java.lang.reflect.Field field = WifiAwareNativeCallback.class
                .getDeclaredField("mChannelInfoPerNdp");
        field.setAccessible(true);
        SparseArray<List<WifiAwareChannelInfo>> channelInfo =
                (SparseArray<List<WifiAwareChannelInfo>>) field.get(mDut);

        assertEquals(0, channelInfo.size());
    }
}
