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

import static org.junit.Assert.assertEquals;
import static org.mockito.Mockito.when;

import android.app.ActivityManager;
import android.view.Display;

import androidx.test.filters.SmallTest;

import org.junit.Before;
import org.junit.Test;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

import java.lang.reflect.Field;
import java.util.Collections;

/**
 * Unit tests for {@link FocusedDisplayRepository}.
 */
@SmallTest
public class FocusedDisplayRepositoryTest extends WifiBaseTest {
    @Mock ActivityManager mActivityManager;
    private FocusedDisplayRepository mFocusedDisplayRepository;

    @Before
    public void setUp() throws Exception {
        MockitoAnnotations.initMocks(this);
        mFocusedDisplayRepository = new FocusedDisplayRepository(mActivityManager);
    }

    @Test
    public void testGetFocusedDisplayId_returnsDefaultDisplayWhenNoTasks() {
        when(mActivityManager.getRunningTasks(1)).thenReturn(null);
        assertEquals(Display.DEFAULT_DISPLAY, mFocusedDisplayRepository.getFocusedDisplayId());

        when(mActivityManager.getRunningTasks(1)).thenReturn(Collections.emptyList());
        assertEquals(Display.DEFAULT_DISPLAY, mFocusedDisplayRepository.getFocusedDisplayId());
    }

    @Test
    public void testGetFocusedDisplayId_returnsDisplayIdFromTopTask() throws Exception {
        ActivityManager.RunningTaskInfo taskInfo = new ActivityManager.RunningTaskInfo();
        int testDisplayId = 2;

        // Use reflection to set the hidden displayId field
        Field field = ActivityManager.RunningTaskInfo.class.getField("displayId");
        field.setInt(taskInfo, testDisplayId);

        when(mActivityManager.getRunningTasks(1)).thenReturn(Collections.singletonList(taskInfo));
        assertEquals(testDisplayId, mFocusedDisplayRepository.getFocusedDisplayId());
    }
}
