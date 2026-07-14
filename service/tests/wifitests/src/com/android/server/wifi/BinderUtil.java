/*
 * Copyright (C) 2016 The Android Open Source Project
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

import android.os.Binder;

/**
 * Utilities for faking the calling uid in Binder.
 */
public class BinderUtil {
    private static final ThreadLocal<Long> sOriginalIdentity = new ThreadLocal<>();

    /**
     * Fake the calling uid in Binder.
     * @param uid the calling uid that Binder should return from now on
     */
    public static void setUid(int uid) {
        // Save the real thread identity only on the first mock call
        if (sOriginalIdentity.get() == null) {
            sOriginalIdentity.set(Binder.clearCallingIdentity());
        }

        Binder.restoreCallingIdentity((((long) uid) << 32) | Binder.getCallingPid());
    }

    /** Restores the thread's original identity back to its pre-mocked state. */
    public static void restore() {
        Long original = sOriginalIdentity.get();
        if (original != null) {
            Binder.restoreCallingIdentity(original);
            sOriginalIdentity.remove();
        }
    }

    /**
     * Functional interface for a runnable that can throw an exception.
     */
    @FunctionalInterface
    public interface ThrowingRunnable {
        /**
         * Run the action.
         * @throws Exception if any error occurs
         */
        void run() throws Exception;
    }

    /**
     * Run the action with the faked calling uid in Binder.
     * @param uid the calling uid that Binder should return during the action
     * @param action the action to run
     * @throws Exception if the action throws an exception
     */
    public static void runWithUid(int uid, ThrowingRunnable action) throws Exception {
        setUid(uid);
        try {
            action.run();
        } finally {
            restore();
        }
    }
}
