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

import android.app.ActivityManager;
import android.util.Log;
import android.view.Display;

import java.lang.reflect.Field;
import java.util.List;

/**
 * Repository to track the focused display ID.
 * TODO(b/508166938): Remove this class completely when system context defaults to focused display.
 */
public class FocusedDisplayRepository {
    private static final String TAG = "FocusedDisplayRepository";
    private static final Field sDisplayIdField;

    static {
        Field field = null;
        try {
            // displayId is defined in TaskInfo, which RunningTaskInfo extends.
            // It is marked as @hide, so it's not visible to the compiler in all modules.
            field = ActivityManager.RunningTaskInfo.class.getField("displayId");
        } catch (NoSuchFieldException e) {
            Log.e(TAG, "Failed to find displayId field", e);
        }
        sDisplayIdField = field;
    }

    private final ActivityManager mActivityManager;

    public FocusedDisplayRepository(ActivityManager activityManager) {
        mActivityManager = activityManager;
    }

    /**
     * Returns the currently focused display ID.
     */
    public int getFocusedDisplayId() {
        if (sDisplayIdField == null) {
            return Display.DEFAULT_DISPLAY;
        }
        try {
            // ActivityManager.getRunningTasks(1) returns the top-most task, which is usually
            // on the focused display.
            List<ActivityManager.RunningTaskInfo> tasks = mActivityManager.getRunningTasks(1);
            if (tasks != null && !tasks.isEmpty()) {
                return sDisplayIdField.getInt(tasks.get(0));
            }
        } catch (Exception e) {
            Log.e(TAG, "Failed to get top task displayId", e);
        }
        return Display.DEFAULT_DISPLAY;
    }
}
