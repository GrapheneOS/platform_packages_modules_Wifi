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

package com.android.wifi.testapp;

import androidx.annotation.NonNull;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * In-memory thread-safe repository to store historical Wi-Fi score entries.
 */
public class ScorerHistoryRepository {

    private static final ScorerHistoryRepository sInstance = new ScorerHistoryRepository();
    private static final int MAX_ENTRIES = 1000;

    /**
     * Listener for repository update events.
     */
    public interface HistoryUpdateListener {
        void onHistoryChanged();
    }

    private final List<ScorerHistoryEntry> mEntries = new ArrayList<>();
    private final List<HistoryUpdateListener> mListeners = new ArrayList<>();

    public static ScorerHistoryRepository getInstance() {
        return sInstance;
    }

    private ScorerHistoryRepository() {}

    /**
     * Adds a new score entry to history.
     */
    public synchronized void addEntry(@NonNull ScorerHistoryEntry entry) {
        if (mEntries.size() >= MAX_ENTRIES) {
            mEntries.remove(0);
        }
        mEntries.add(entry);
        notifyListeners();
    }

    /**
     * Returns a copy of the history entries in reverse chronological order (newest first).
     */
    public synchronized List<ScorerHistoryEntry> getEntriesNewestFirst() {
        List<ScorerHistoryEntry> copy = new ArrayList<>(mEntries);
        Collections.reverse(copy);
        return copy;
    }

    /**
     * Returns the total count of recorded entries.
     */
    public synchronized int getCount() {
        return mEntries.size();
    }

    /**
     * Clears all recorded history entries.
     */
    public synchronized void clear() {
        mEntries.clear();
        notifyListeners();
    }

    /**
     * Registers a listener for history change notifications.
     */
    public synchronized void addListener(@NonNull HistoryUpdateListener listener) {
        if (!mListeners.contains(listener)) {
            mListeners.add(listener);
        }
    }

    /**
     * Unregisters a history change listener.
     */
    public synchronized void removeListener(@NonNull HistoryUpdateListener listener) {
        mListeners.remove(listener);
    }

    private void notifyListeners() {
        for (HistoryUpdateListener listener : mListeners) {
            listener.onHistoryChanged();
        }
    }
}
