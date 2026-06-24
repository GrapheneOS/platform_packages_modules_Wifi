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

package com.android.server.wifi.util;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import android.os.WorkSource;

import androidx.test.filters.SmallTest;

import com.android.server.wifi.WifiBaseTest;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.JUnit4;

import java.util.Arrays;
import java.util.List;

/**
 * Unit tests for {@link WorkSourceUtil}.
 */
@RunWith(JUnit4.class)
@SmallTest
public class WorkSourceUtilTest extends WifiBaseTest {
    private static final int TEST_UID = 100;
    private static final String TEST_PACKAGE = "com.test.package.1";

    /**
     * Verifies that validateWorkSource returns true for a valid WorkSource.
     */
    @Test
    public void testValidateWorkSource_valid() {
        WorkSource ws = new WorkSource();
        ws.add(TEST_UID, TEST_PACKAGE);
        assertTrue(WorkSourceUtil.validateWorkSource(ws));
    }

    /**
     * Verifies that validateWorkSource returns false for a null WorkSource.
     */
    @Test
    public void testValidateWorkSource_null() {
        assertFalse(WorkSourceUtil.validateWorkSource(null));
    }

    /**
     * Verifies that validateWorkSource returns false for an empty WorkSource.
     */
    @Test
    public void testValidateWorkSource_empty() {
        assertFalse(WorkSourceUtil.validateWorkSource(new WorkSource()));
    }

    /**
     * Verifies that validateWorkSource returns false when getUid throws
     * ArrayIndexOutOfBoundsException.
     */
    @Test
    public void testValidateWorkSource_getUidOutOfBounds() {
        WorkSource mockWorkSource = mock(WorkSource.class);
        when(mockWorkSource.size()).thenReturn(1);
        when(mockWorkSource.getUid(anyInt())).thenThrow(new ArrayIndexOutOfBoundsException());
        assertFalse(WorkSourceUtil.validateWorkSource(mockWorkSource));
    }

    /**
     * Verifies that validateWorkSource returns false when getPackageName throws
     * ArrayIndexOutOfBoundsException.
     */
    @Test
    public void testValidateWorkSource_getPackageNameOutOfBounds() {
        WorkSource mockWorkSource = mock(WorkSource.class);
        when(mockWorkSource.size()).thenReturn(1);
        when(mockWorkSource.getUid(anyInt())).thenReturn(TEST_UID);
        when(mockWorkSource.getPackageName(anyInt()))
                .thenThrow(new ArrayIndexOutOfBoundsException());
        assertFalse(WorkSourceUtil.validateWorkSource(mockWorkSource));
    }

    /**
     * Verifies that validateWorkSource returns false when the WorkSource contains a null WorkChain.
     */
    @Test
    public void testValidateWorkSource_nullWorkChain() {
        WorkSource mockWorkSource = mock(WorkSource.class);
        // Size must be greater than 0 to pass the empty check.
        when(mockWorkSource.size()).thenReturn(1);
        when(mockWorkSource.getUid(anyInt())).thenReturn(TEST_UID);
        when(mockWorkSource.getPackageName(anyInt())).thenReturn(TEST_PACKAGE);

        // WorkSource contains one valid and one null WorkChain.
        List<WorkSource.WorkChain> workChains =
                Arrays.asList(mock(WorkSource.WorkChain.class), null);
        when(mockWorkSource.getWorkChains()).thenReturn(workChains);

        assertFalse(WorkSourceUtil.validateWorkSource(mockWorkSource));
    }
}
