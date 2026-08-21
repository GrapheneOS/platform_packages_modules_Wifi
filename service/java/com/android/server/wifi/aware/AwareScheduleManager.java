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

import android.net.wifi.ScanResult;
import android.net.wifi.WifiAvailableChannel;
import android.os.Build;
import android.util.ArrayMap;
import android.util.ArraySet;
import android.util.SparseLongArray;

import com.android.internal.annotations.VisibleForTesting;
import java.util.List;
import java.util.Map;
import java.util.Set;

public class AwareScheduleManager {

    private static final int CHANNEL_2G = 2437;
    private static final int TOTAL_SLOTS_NUM = 32;
    private static final int STA_POTENTIAL_SCHEDULE_PREFERENCE = 3;
    private boolean mIsDbsSupported;
    private int mStaFrequency;
    private final Set<Integer> mChannels = new ArraySet<>();

    private final Map<String, NDLSchedule> mAwareScheduleMap = new ArrayMap<>();
    private int mSocialChannel = CHANNEL_2G;
    private boolean mIs5gSupported = false;

    /**
     * Set whether device supports DBS.
     */
    public void setDbsSupported(boolean isDbsSupported) {
        mIsDbsSupported = isDbsSupported;
    }

    /**
     * Set the usable channels of the device.
     */
    public void setUsableChannels(List<WifiAvailableChannel> channels) {
        if (channels == null) {
            return;
        }
        mChannels.clear();
        channels.forEach(a -> {
            if (a != null) mChannels.add(a.getFrequencyMhz());
        });
        if (mChannels.contains(5745)) {
            mSocialChannel = 5745;
            mIs5gSupported = true;
        } else if (mChannels.contains(5180)) {
            mSocialChannel = 5180;
            mIs5gSupported = true;
        } else {
            mSocialChannel = CHANNEL_2G;
            mIs5gSupported = false;
        }
    }

    /**
     * Check if the device supports 5G.
     */
    public boolean is5gSupported() {
        return mIs5gSupported;
    }

    /**
     * Get the social channel of the device.
     */
    public int getSocialChannel() {
        return mSocialChannel;
    }

    /**
     * Add a peer schedule to the map.
     */
    public void addPeerSchedule(String peerMac, NDLSchedule schedule) {
        mAwareScheduleMap.put(peerMac, schedule);
    }

    /**
     * Update a peer schedule.
     */
    public void updatePeerSchedule(String peerMac, NDLSchedule schedule) {
        if (!mAwareScheduleMap.containsKey(peerMac)) return;
        mAwareScheduleMap.put(peerMac, schedule);
    }

    /**
     * Remove a peer schedule.
     */
    public void removePeerSchedule(String peerMac) {
        mAwareScheduleMap.remove(peerMac);
    }

    /**
     * Clear all peer schedules.
     */
    public void clear() {
        mAwareScheduleMap.clear();
    }

    /**
     * Get the number of tracked peer schedules for testing.
     */
    @VisibleForTesting
    public int getNumPeerSchedules() {
        return mAwareScheduleMap.size();
    }

    /**
     * Set the current connected STA frequency.
     */
    public void setStaFrequency(int frequency) {
        mStaFrequency = frequency;
    }

    /**
     * Get the local schedule
     */
    public NDLSchedule[] getLocalSchedule() {
        if (mIsDbsSupported) {
            return getLocalScheduleForDbs();
        } else {
            return getLocalScheduleForNonDbs();
        }
    }

    /**
     * If device does not support DBS, only one schedule is formed.
     */
    private NDLSchedule[] getLocalScheduleForNonDbs() {
        int[] schedule = new int[TOTAL_SLOTS_NUM];
        int total = TOTAL_SLOTS_NUM;
        total -= fillInChannel(CHANNEL_2G, schedule, 6, 8);
        if (mIs5gSupported) {
            total -= fillInChannel(mSocialChannel, schedule, 8, 16);
        }
        if (mAwareScheduleMap.isEmpty()) {
            schedule[7] = 0;
            schedule[15] = 0;
            return new NDLSchedule[] {formatOutput(schedule, 1)};
        }

        BitmapForDifferentBand bitMaps = getBitMaps();
        Set<ScheduleBitmap> committed = new ArraySet<>();
        committed.addAll(bitMaps.mCommitted2g);
        committed.addAll(bitMaps.mCommitted5g);
        Set<ScheduleBitmap> potential = new ArraySet<>();
        potential.addAll(bitMaps.mPotential5g);
        potential.addAll(bitMaps.mPotential2g);

        total -= updateCommitted(schedule, committed, mStaFrequency);
        if (total > 0) {
            total -= updatePotential(schedule, potential, mStaFrequency);
        }
        if (total > 0) {
            fillInChannel(mSocialChannel, schedule, 0, TOTAL_SLOTS_NUM);
        }
        schedule[7] = 0;
        schedule[15] = 0;
        return new NDLSchedule[] {formatOutput(schedule, 1)};
    }

    /**
     * If device supports DBS, two schedule will be formed, one is for 2G and the other is for 5G.
     */
    private NDLSchedule[] getLocalScheduleForDbs() {
        NDLSchedule[] result = new NDLSchedule[2];
        boolean hasPeerDevices = !mAwareScheduleMap.isEmpty();
        BitmapForDifferentBand bitMaps = hasPeerDevices ? getBitMaps() : null;

        int[] schedule2g = new int[TOTAL_SLOTS_NUM];
        int total = TOTAL_SLOTS_NUM;
        total -= fillInChannel(CHANNEL_2G, schedule2g, 6, 8);
        if (hasPeerDevices) {
            total -= updateCommitted(schedule2g, bitMaps.mCommitted2g,
                    ScanResult.is24GHz(mStaFrequency) ? mStaFrequency : 0);
            if (!mAwareScheduleMap.isEmpty()) {
                if (total > 0) {
                    total -= updatePotential(schedule2g, bitMaps.mPotential2g,
                            ScanResult.is24GHz(mStaFrequency) ? mStaFrequency : 0);
                }
                if (total > 0) {
                    fillInChannel(CHANNEL_2G, schedule2g, 0, 32);
                }
            }
        }
        schedule2g[7] = 0;
        result[0] = formatOutput(schedule2g, 0);

        int[] schedule5g = new int[TOTAL_SLOTS_NUM];
        total = TOTAL_SLOTS_NUM;
        if (mIs5gSupported) {
            total -= fillInChannel(mSocialChannel, schedule5g, 8, 16);
        }
        if (hasPeerDevices) {
            total -= updateCommitted(schedule5g, bitMaps.mCommitted5g,
                    ScanResult.is24GHz(mStaFrequency) ? 0 : mStaFrequency);
            if (total > 0) {
                total -= updatePotential(schedule5g, bitMaps.mPotential5g,
                        ScanResult.is24GHz(mStaFrequency) ? 0 : mStaFrequency);
            }
            if (total > 0 && mIs5gSupported) {
                fillInChannel(mSocialChannel, schedule5g, 0, TOTAL_SLOTS_NUM);
            }
        }
        schedule5g[15] = 0;
        result[1] = formatOutput(schedule5g, 1);
        return result;
    }

    private int fillInChannel(int channel, int[] schedule, int start, int end) {
        int numSlots = 0;
        for (int i = start; i < end; i++) {
            if (schedule[i] == 0) {
                schedule[i] = channel;
                numSlots++;
            }
        }
        return numSlots;
    }

    /**
     * Will always follow the committed schedule from peers
     * @return number of slots filled
     */
    private int updateCommitted(int[] schedule, Set<ScheduleBitmap> committed, int staChannel) {
        if (staChannel == 0) {
            return 0;
        }
        int numSlots = 0;
        for (ScheduleBitmap bitmap : committed) {
            long value = bitmap.getValue();
            for (int i = 0; i < TOTAL_SLOTS_NUM; i++) {
                if ((value & (1L << i)) != 0 && schedule[TOTAL_SLOTS_NUM - 1 - i] == 0
                        && bitmap.mChannelFrequency == staChannel
                        && mChannels.contains(bitmap.mChannelFrequency)) {
                    schedule[TOTAL_SLOTS_NUM - 1 - i] = bitmap.mChannelFrequency;
                    numSlots++;
                }
            }
        }
        return numSlots;
    }

    /**
     * Potential schedule represents the channel of the peer device's STA channel.
     * @return number of slots filled
     */
    private int updatePotential(int[] schedule,
            Set<ScheduleBitmap> potentialWithFrequency, int staChannel) {
        if (!mChannels.contains(staChannel) && staChannel > 0) {
            // Local connects to non-support channel, allocate 16 slots for it
            return fillInChannel(staChannel, schedule, 16, TOTAL_SLOTS_NUM);
        }
        if (potentialWithFrequency.isEmpty()) {
            // All peer has no other STA channel fill in STA channel if possible
            if (staChannel <= 0) {
                return 0;
            }
            return fillInChannel(staChannel, schedule, 0, TOTAL_SLOTS_NUM);
        }
        if (potentialWithFrequency.size() == 1) {
            int channel = potentialWithFrequency.iterator().next().mChannelFrequency;

            if (!mChannels.contains(channel)) {
                // If peer is connected to non-support channel, assign 16 slots for it.
                return fillInChannel(channel, schedule, 16, TOTAL_SLOTS_NUM);
            }

            if (staChannel <= 0) {
                return fillInChannel(channel, schedule, 0, TOTAL_SLOTS_NUM);
            } else {
                // Other peer has single STA channel, will fill half-and-half
                if (staChannel > channel) {
                    return fillInChannel(channel, schedule, 16, 24)
                            + fillInChannel(staChannel, schedule, 24, 32);
                } else {
                    return fillInChannel(staChannel, schedule, 16, 24)
                            + fillInChannel(channel, schedule, 24, 32);
                }
            }
        }
        if (staChannel <= 0) {
            return 0;
        }
        // Other peer has multiple STA channel, will fill the last 8 slot with local STA channel
        return fillInChannel(staChannel, schedule, 24, 32);
    }

    private NDLSchedule formatOutput(int[] slots, int mapId) {
        SparseLongArray finalMap = new SparseLongArray();
        for (int i = 0; i < TOTAL_SLOTS_NUM; i++) {
            int channel = slots[i];
            if (!mChannels.contains(channel) || channel == 0) {
                // Ignore the channel that is not in the usable channel list.
                continue;
            }
            long currentBits = finalMap.get(channel, 0L);
            finalMap.put(channel, currentBits | (1L << (TOTAL_SLOTS_NUM - 1 - i)));
        }

        ScheduleBitmap[] bitmaps = new ScheduleBitmap[finalMap.size()];
        for (int i = 0; i < finalMap.size(); i++) {
            int channel = finalMap.keyAt(i);
            long val = finalMap.valueAt(i);
            bitmaps[i] = new ScheduleBitmap(val, true, channel, 0, 0);
        }
        NDLSchedule schedule = new NDLSchedule();
        schedule.mCommittedSchedules = bitmaps;
        schedule.mMapId = mapId;
        // Add potential schedule for local STA channel if present.
        // For DBS devices, mapId 0 corresponds to 2.4GHz and mapId 1 corresponds to 5GHz.
        // For non-DBS devices, mapId 1 is used for both bands.
        if (mStaFrequency > 0) {
            boolean addPotential = false;
            if (mIsDbsSupported) {
                if (mapId == 0 && ScanResult.is24GHz(mStaFrequency)) {
                    addPotential = true;
                } else if (mapId == 1 && !ScanResult.is24GHz(mStaFrequency)) {
                    addPotential = true;
                }
            } else if (mapId == 1) {
                addPotential = true;
            }
            if (addPotential) {
                ScheduleBitmap potential = new ScheduleBitmap();
                potential.mChannelFrequency = mStaFrequency;
                potential.mIsFrequencySet = true;
                potential.mPreference = STA_POTENTIAL_SCHEDULE_PREFERENCE;
                schedule.mPotentialSchedules = new ScheduleBitmap[] {potential};
            }
        }
        return schedule;
    }

    private BitmapForDifferentBand getBitMaps() {
        Set<ScheduleBitmap> committed5g = new ArraySet<>();
        Set<ScheduleBitmap> committed2g = new ArraySet<>();
        Set<ScheduleBitmap> potentialWithFrequency5g = new ArraySet<>();
        Set<ScheduleBitmap> potentialWithFrequency2g = new ArraySet<>();
        for (NDLSchedule peerSchedule : mAwareScheduleMap.values()) {
            if (peerSchedule == null) continue;
            if (peerSchedule.mCommittedSchedules != null) {
                for (ScheduleBitmap bitmap : peerSchedule.mCommittedSchedules) {
                    if (bitmap == null) continue;
                    if (!bitmap.mIsFrequencySet) continue;
                    if (ScanResult.is24GHz(bitmap.mChannelFrequency)) {
                        committed2g.add(bitmap);
                    } else if (mIs5gSupported) {
                        committed5g.add(bitmap);
                    }
                }
            }
            if (peerSchedule.mPotentialSchedules != null) {
                for (ScheduleBitmap bitmap : peerSchedule.mPotentialSchedules) {
                    if (bitmap == null) continue;
                    // Currently only take preference == 3 into consideration
                    if (bitmap.mPreference != STA_POTENTIAL_SCHEDULE_PREFERENCE) continue;
                    if (bitmap.mIsFrequencySet) {
                        if (bitmap.mChannelFrequency == mStaFrequency) continue;
                        if (ScanResult.is24GHz(bitmap.mChannelFrequency)) {
                            potentialWithFrequency2g.add(bitmap);
                        } else if (mIs5gSupported) {
                            potentialWithFrequency5g.add(bitmap);
                        }
                    }
                }
            }
        }
        return new BitmapForDifferentBand(committed5g, committed2g,
                potentialWithFrequency5g, potentialWithFrequency2g);
    }

    private static final class BitmapForDifferentBand {
        final Set<ScheduleBitmap> mCommitted5g;
        final Set<ScheduleBitmap> mCommitted2g;
        final Set<ScheduleBitmap> mPotential5g;
        final Set<ScheduleBitmap> mPotential2g;

        BitmapForDifferentBand(
                Set<ScheduleBitmap> committed5g,
                Set<ScheduleBitmap> committed2g,
                Set<ScheduleBitmap> potential5g,
                Set<ScheduleBitmap> potential2g) {
            mCommitted5g = committed5g;
            mCommitted2g = committed2g;
            mPotential5g = potential5g;
            mPotential2g = potential2g;
        }
    }
}
