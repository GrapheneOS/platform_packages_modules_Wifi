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

package com.android.server.wifi.ml_connected_scorer2;

import static org.junit.Assert.assertNull;
import static org.mockito.Mockito.when;

import android.net.wifi.WifiContext;

import androidx.test.filters.SmallTest;

import com.android.server.wifi.MockResources;

import org.junit.Before;
import org.junit.Test;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

/**
 * Unit tests for {@link com.android.server.wifi.ml_connected_scorer2.RandomForestModule}.
 */
@SmallTest
public final class RandomForestModuleTest {
    private RandomForestModule mRandomForestModule;

    @Mock
    WifiContext mMockWifiContext;

    @Before
    public void setUp() {
        MockitoAnnotations.initMocks(this);
        mRandomForestModule = new RandomForestModule();
        when(mMockWifiContext.getResources()).thenReturn(new MockResources());
    }

    @Test
    public void getRandomForestParams_returnNull() {
        assertNull(mRandomForestModule.getRandomForestParams(mMockWifiContext));
    }
}
