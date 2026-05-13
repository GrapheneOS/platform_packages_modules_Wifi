/*
 * Copyright (C) 2024 The Android Open Source Project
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

import static com.android.dx.mockito.inline.extended.ExtendedMockito.mockitoSession;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

import android.content.ContentResolver;
import android.content.Context;
import android.net.wifi.WifiContext;
import android.provider.Settings;

import androidx.test.filters.SmallTest;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.MockitoAnnotations;
import org.mockito.MockitoSession;
import org.mockito.quality.Strictness;

import com.android.wifi.resources.R;

/**
 * Unit tests for {@link FrameworkFacade}.
 */
@SmallTest
public class FrameworkFacadeTest extends WifiBaseTest {
    @Mock private WifiContext mContext;
    @Mock private ContentResolver mContentResolver;

    private FrameworkFacade mFrameworkFacade;
    private MockitoSession mSession;
    private MockResourceCache mResourceCache;

    @Before
    public void setUp() throws Exception {
        MockitoAnnotations.initMocks(this);
        mSession = mockitoSession()
                .mockStatic(Settings.Global.class)
                .strictness(Strictness.LENIENT)
                .startMocking();
        mFrameworkFacade = new FrameworkFacade();
        mResourceCache = new MockResourceCache(mContext);
        when(mContext.getResourceCache()).thenReturn(mResourceCache);
        when(mContext.getContentResolver()).thenReturn(mContentResolver);
    }

    @After
    public void tearDown() throws Exception {
        mSession.finishMocking();
    }

    /**
     * Verify isRestrictedMode returns true when the configured tethered_config_state is 3.
     */
    @Test
    public void testIsRestrictedModeTrue() {
        mResourceCache.setString(R.string.config_wifiTetheringConfigStateSettingName,
                "tethered_config_state");
        mResourceCache.setInteger(R.integer.config_wifiTetheringConfigRestrictedValue, 3);

        when(Settings.Global.getInt(eq(mContentResolver), eq("tethered_config_state"), anyInt()))
                .thenReturn(3);
        assertTrue(mFrameworkFacade.isRestrictedMode(mContext));
    }

    /**
     * Verify isRestrictedMode returns false when tethered_config_state is not 3.
     */
    @Test
    public void testIsRestrictedModeFalse() {
        mResourceCache.setString(R.string.config_wifiTetheringConfigStateSettingName,
                "tethered_config_state");
        mResourceCache.setInteger(R.integer.config_wifiTetheringConfigRestrictedValue, 3);

        when(Settings.Global.getInt(eq(mContentResolver), eq("tethered_config_state"), anyInt()))
                .thenReturn(0);
        assertFalse(mFrameworkFacade.isRestrictedMode(mContext));
    }

    /**
     * Verify isRestrictedMode returns false when no setting name is configured.
     */
    @Test
    public void testIsRestrictedModeFalseWithNoConfig() {
        mResourceCache.setString(R.string.config_wifiTetheringConfigStateSettingName, "");

        assertFalse(mFrameworkFacade.isRestrictedMode(mContext));
    }
}
