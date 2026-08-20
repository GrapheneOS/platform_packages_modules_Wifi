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

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assume.assumeTrue;

import android.net.MacAddress;
import android.net.wifi.WifiAvailableChannel;
import android.net.wifi.util.Environment;

import androidx.test.filters.SmallTest;

import com.android.server.wifi.WifiBaseTest;

import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

@SmallTest
public class AwareScheduleManagerTest extends WifiBaseTest {
    private static final byte[] PEER_MAC = MacAddress.fromString("01:23:45:67:00:00")
            .toByteArray();
    private AwareScheduleManager mDut;

    @Before
    public void setUp() throws Exception {
        assumeTrue(Environment.isSdkAtLeastC());
        mDut = new AwareScheduleManager();
    }

    @Test
    public void testGetLocalScheduleNonDbsNoPeer() {
        mDut.setDbsSupported(false);
        List<WifiAvailableChannel> channels = new ArrayList<>();
        channels.add(new WifiAvailableChannel(2437, WifiAvailableChannel.OP_MODE_WIFI_AWARE));
        mDut.setUsableChannels(channels);

        NDLSchedule[] schedules = mDut.getLocalSchedule();
        assertNotNull(schedules);
        assertEquals(1, schedules.length);
        assertEquals(2437, schedules[0].mCommittedSchedules[0].mChannelFrequency);
        assertEquals("02000000", schedules[0].mCommittedSchedules[0].mBitmap);
        assertNull(schedules[0].mPotentialSchedules);
    }

    @Test
    public void testGetLocalScheduleNonDbsLocal36Peer36() {
        mDut.setDbsSupported(false);
        List<WifiAvailableChannel> channels = new ArrayList<>();
        channels.add(new WifiAvailableChannel(2437, WifiAvailableChannel.OP_MODE_WIFI_AWARE));
        channels.add(new WifiAvailableChannel(5180, WifiAvailableChannel.OP_MODE_WIFI_AWARE));
        channels.add(new WifiAvailableChannel(5745, WifiAvailableChannel.OP_MODE_WIFI_AWARE));
        mDut.setUsableChannels(channels);

        NDLSchedule peerNdl = new NDLSchedule();
        ScheduleBitmap committed2g = new ScheduleBitmap();
        committed2g.mChannelFrequency = 2437;
        committed2g.mBitmap = "01000000";
        ScheduleBitmap committed5g = new ScheduleBitmap();
        committed5g.mChannelFrequency = 5745;
        committed5g.mBitmap = "00FF0000";
        ScheduleBitmap potential = new ScheduleBitmap();
        potential.mChannelFrequency = 5180;
        potential.mIsFrequencySet = true;
        potential.mPreference = 3;
        peerNdl.mCommittedSchedules = new ScheduleBitmap[] {committed2g, committed5g};
        peerNdl.mPotentialSchedules = new ScheduleBitmap[] {potential};
        mDut.addPeerSchedule(MacAddress.fromBytes(PEER_MAC).toString(), peerNdl);
        mDut.setStaFrequency(5180);


        NDLSchedule[] schedules = mDut.getLocalSchedule();
        assertNotNull(schedules);
        assertEquals(1, schedules.length);
        assertEquals(2437, schedules[0].mCommittedSchedules[0].mChannelFrequency);
        assertEquals("02000000", schedules[0].mCommittedSchedules[0].mBitmap);
        assertEquals(5180, schedules[0].mCommittedSchedules[1].mChannelFrequency);
        assertEquals("fc00ffff", schedules[0].mCommittedSchedules[1].mBitmap);
        assertEquals(5745, schedules[0].mCommittedSchedules[2].mChannelFrequency);
        assertEquals("00fe0000", schedules[0].mCommittedSchedules[2].mBitmap);
    }

    @Test
    public void testGetLocalScheduleNonDbsLocal100Peer36() {
        mDut.setDbsSupported(false);
        List<WifiAvailableChannel> channels = new ArrayList<>();
        channels.add(new WifiAvailableChannel(2437, WifiAvailableChannel.OP_MODE_WIFI_AWARE));
        channels.add(new WifiAvailableChannel(5180, WifiAvailableChannel.OP_MODE_WIFI_AWARE));
        channels.add(new WifiAvailableChannel(5745, WifiAvailableChannel.OP_MODE_WIFI_AWARE));
        mDut.setUsableChannels(channels);

        NDLSchedule peerNdl = new NDLSchedule();
        ScheduleBitmap committed2g = new ScheduleBitmap();
        committed2g.mChannelFrequency = 2437;
        committed2g.mBitmap = "01000000";
        ScheduleBitmap committed5g = new ScheduleBitmap();
        committed5g.mChannelFrequency = 5745;
        committed5g.mBitmap = "00FF0000";
        ScheduleBitmap potential = new ScheduleBitmap();
        potential.mChannelFrequency = 5180;
        potential.mIsFrequencySet = true;
        potential.mPreference = 3;
        peerNdl.mCommittedSchedules = new ScheduleBitmap[] {committed2g, committed5g};
        peerNdl.mPotentialSchedules = new ScheduleBitmap[] {potential};
        mDut.addPeerSchedule(MacAddress.fromBytes(PEER_MAC).toString(), peerNdl);
        mDut.setStaFrequency(5500);


        NDLSchedule[] schedules = mDut.getLocalSchedule();
        assertNotNull(schedules);
        assertEquals(1, schedules.length);
        assertEquals(2437, schedules[0].mCommittedSchedules[0].mChannelFrequency);
        assertEquals("02000000", schedules[0].mCommittedSchedules[0].mBitmap);
        assertEquals(5745, schedules[0].mCommittedSchedules[1].mChannelFrequency);
        assertEquals("fcfe0000", schedules[0].mCommittedSchedules[1].mBitmap);
    }

    @Test
    public void testGetLocalScheduleNonDbsLocal36Peer100() {
        mDut.setDbsSupported(false);
        List<WifiAvailableChannel> channels = new ArrayList<>();
        channels.add(new WifiAvailableChannel(2437, WifiAvailableChannel.OP_MODE_WIFI_AWARE));
        channels.add(new WifiAvailableChannel(5180, WifiAvailableChannel.OP_MODE_WIFI_AWARE));
        channels.add(new WifiAvailableChannel(5745, WifiAvailableChannel.OP_MODE_WIFI_AWARE));
        mDut.setUsableChannels(channels);

        NDLSchedule peerNdl = new NDLSchedule();
        ScheduleBitmap committed2g = new ScheduleBitmap();
        committed2g.mChannelFrequency = 2437;
        committed2g.mBitmap = "01000000";
        ScheduleBitmap committed5g = new ScheduleBitmap();
        committed5g.mChannelFrequency = 5745;
        committed5g.mBitmap = "00FF0000";
        ScheduleBitmap potential = new ScheduleBitmap();
        potential.mChannelFrequency = 5500;
        potential.mIsFrequencySet = true;
        potential.mPreference = 3;
        peerNdl.mCommittedSchedules = new ScheduleBitmap[] {committed2g, committed5g};
        peerNdl.mPotentialSchedules = new ScheduleBitmap[] {potential};
        mDut.addPeerSchedule(MacAddress.fromBytes(PEER_MAC).toString(), peerNdl);
        mDut.setStaFrequency(5180);


        NDLSchedule[] schedules = mDut.getLocalSchedule();
        assertNotNull(schedules);
        assertEquals(1, schedules.length);
        assertEquals(2437, schedules[0].mCommittedSchedules[0].mChannelFrequency);
        assertEquals("02000000", schedules[0].mCommittedSchedules[0].mBitmap);
        assertEquals(5745, schedules[0].mCommittedSchedules[1].mChannelFrequency);
        assertEquals("fcfe0000", schedules[0].mCommittedSchedules[1].mBitmap);
    }

    @Test
    public void testGetLocalScheduleNonDbsLocal36Peer161() {
        mDut.setDbsSupported(false);
        List<WifiAvailableChannel> channels = new ArrayList<>();
        channels.add(new WifiAvailableChannel(2437, WifiAvailableChannel.OP_MODE_WIFI_AWARE));
        channels.add(new WifiAvailableChannel(5805, WifiAvailableChannel.OP_MODE_WIFI_AWARE));
        channels.add(new WifiAvailableChannel(5180, WifiAvailableChannel.OP_MODE_WIFI_AWARE));
        channels.add(new WifiAvailableChannel(5745, WifiAvailableChannel.OP_MODE_WIFI_AWARE));
        mDut.setUsableChannels(channels);

        NDLSchedule peerNdl = new NDLSchedule();
        ScheduleBitmap committed2g = new ScheduleBitmap();
        committed2g.mChannelFrequency = 2437;
        committed2g.mBitmap = "01000000";
        ScheduleBitmap committed5g = new ScheduleBitmap();
        committed5g.mChannelFrequency = 5745;
        committed5g.mBitmap = "00FF0000";
        ScheduleBitmap potential = new ScheduleBitmap();
        potential.mChannelFrequency = 5805;
        potential.mIsFrequencySet = true;
        potential.mPreference = 3;
        peerNdl.mCommittedSchedules = new ScheduleBitmap[] {committed2g, committed5g};
        peerNdl.mPotentialSchedules = new ScheduleBitmap[] {potential};
        mDut.addPeerSchedule(MacAddress.fromBytes(PEER_MAC).toString(), peerNdl);
        mDut.setStaFrequency(5180);

        NDLSchedule[] schedules = mDut.getLocalSchedule();
        assertNotNull(schedules);
        assertEquals(1, schedules.length);
        assertEquals(2437, schedules[0].mCommittedSchedules[0].mChannelFrequency);
        assertEquals("02000000", schedules[0].mCommittedSchedules[0].mBitmap);
        assertEquals(5180, schedules[0].mCommittedSchedules[1].mChannelFrequency);
        assertEquals("0000ff00", schedules[0].mCommittedSchedules[1].mBitmap);
        assertEquals(5745, schedules[0].mCommittedSchedules[2].mChannelFrequency);
        assertEquals("fcfe0000", schedules[0].mCommittedSchedules[2].mBitmap);
        assertEquals(5805, schedules[0].mCommittedSchedules[3].mChannelFrequency);
        assertEquals("000000ff", schedules[0].mCommittedSchedules[3].mBitmap);
    }

    @Test
    public void testGetLocalScheduleDbsLocal36Peer36() {
        mDut.setDbsSupported(true);
        List<WifiAvailableChannel> channels = new ArrayList<>();
        channels.add(new WifiAvailableChannel(2437, WifiAvailableChannel.OP_MODE_WIFI_AWARE));
        channels.add(new WifiAvailableChannel(5180, WifiAvailableChannel.OP_MODE_WIFI_AWARE));
        channels.add(new WifiAvailableChannel(5745, WifiAvailableChannel.OP_MODE_WIFI_AWARE));
        mDut.setUsableChannels(channels);

        NDLSchedule peerNdl = new NDLSchedule();
        ScheduleBitmap committed2g = new ScheduleBitmap();
        committed2g.mChannelFrequency = 2437;
        committed2g.mBitmap = "01000000";
        ScheduleBitmap committed5g = new ScheduleBitmap();
        committed5g.mChannelFrequency = 5745;
        committed5g.mBitmap = "00FF0000";
        ScheduleBitmap potential = new ScheduleBitmap();
        potential.mChannelFrequency = 5180;
        potential.mIsFrequencySet = true;
        potential.mPreference = 3;
        peerNdl.mCommittedSchedules = new ScheduleBitmap[] {committed2g, committed5g};
        peerNdl.mPotentialSchedules = new ScheduleBitmap[] {potential};
        mDut.addPeerSchedule(MacAddress.fromBytes(PEER_MAC).toString(), peerNdl);
        mDut.setStaFrequency(5180);


        NDLSchedule[] schedules = mDut.getLocalSchedule();
        assertNotNull(schedules);
        assertEquals(2, schedules.length);
        assertEquals(2437, schedules[0].mCommittedSchedules[0].mChannelFrequency);
        assertEquals("feffffff", schedules[0].mCommittedSchedules[0].mBitmap);
        assertEquals(5180, schedules[1].mCommittedSchedules[0].mChannelFrequency);
        assertEquals("ff00ffff", schedules[1].mCommittedSchedules[0].mBitmap);
        assertEquals(5745, schedules[1].mCommittedSchedules[1].mChannelFrequency);
        assertEquals("00fe0000", schedules[1].mCommittedSchedules[1].mBitmap);
    }

    @Test
    public void testGetLocalScheduleDbsLocal36Peer161() {
        mDut.setDbsSupported(true);
        List<WifiAvailableChannel> channels = new ArrayList<>();
        channels.add(new WifiAvailableChannel(2437, WifiAvailableChannel.OP_MODE_WIFI_AWARE));
        channels.add(new WifiAvailableChannel(5805, WifiAvailableChannel.OP_MODE_WIFI_AWARE));
        channels.add(new WifiAvailableChannel(5180, WifiAvailableChannel.OP_MODE_WIFI_AWARE));
        channels.add(new WifiAvailableChannel(5745, WifiAvailableChannel.OP_MODE_WIFI_AWARE));
        mDut.setUsableChannels(channels);

        NDLSchedule peerNdl = new NDLSchedule();
        ScheduleBitmap committed2g = new ScheduleBitmap();
        committed2g.mChannelFrequency = 2437;
        committed2g.mBitmap = "01000000";
        ScheduleBitmap committed5g = new ScheduleBitmap();
        committed5g.mChannelFrequency = 5745;
        committed5g.mBitmap = "00FF0000";
        ScheduleBitmap potential = new ScheduleBitmap();
        potential.mChannelFrequency = 5805;
        potential.mIsFrequencySet = true;
        potential.mPreference = 3;
        peerNdl.mCommittedSchedules = new ScheduleBitmap[] {committed2g, committed5g};
        peerNdl.mPotentialSchedules = new ScheduleBitmap[] {potential};
        mDut.addPeerSchedule(MacAddress.fromBytes(PEER_MAC).toString(), peerNdl);
        mDut.setStaFrequency(5180);

        NDLSchedule[] schedules = mDut.getLocalSchedule();
        assertNotNull(schedules);
        assertEquals(2, schedules.length);
        assertEquals(2437, schedules[0].mCommittedSchedules[0].mChannelFrequency);
        assertEquals("feffffff", schedules[0].mCommittedSchedules[0].mBitmap);
        assertEquals(5180, schedules[1].mCommittedSchedules[0].mChannelFrequency);
        assertEquals("0000ff00", schedules[1].mCommittedSchedules[0].mBitmap);
        assertEquals(5745, schedules[1].mCommittedSchedules[1].mChannelFrequency);
        assertEquals("fffe0000", schedules[1].mCommittedSchedules[1].mBitmap);
        assertEquals(5805, schedules[1].mCommittedSchedules[2].mChannelFrequency);
        assertEquals("000000ff", schedules[1].mCommittedSchedules[2].mBitmap);
    }

    @Test
    public void testGetLocalScheduleDbsLocal100Peer36() {
        mDut.setDbsSupported(true);
        List<WifiAvailableChannel> channels = new ArrayList<>();
        channels.add(new WifiAvailableChannel(2437, WifiAvailableChannel.OP_MODE_WIFI_AWARE));
        channels.add(new WifiAvailableChannel(5180, WifiAvailableChannel.OP_MODE_WIFI_AWARE));
        channels.add(new WifiAvailableChannel(5745, WifiAvailableChannel.OP_MODE_WIFI_AWARE));
        mDut.setUsableChannels(channels);

        NDLSchedule peerNdl = new NDLSchedule();
        ScheduleBitmap committed2g = new ScheduleBitmap();
        committed2g.mChannelFrequency = 2437;
        committed2g.mBitmap = "01000000";
        ScheduleBitmap committed5g = new ScheduleBitmap();
        committed5g.mChannelFrequency = 5745;
        committed5g.mBitmap = "00FF0000";
        ScheduleBitmap potential = new ScheduleBitmap();
        potential.mChannelFrequency = 5180;
        potential.mIsFrequencySet = true;
        potential.mPreference = 3;
        peerNdl.mCommittedSchedules = new ScheduleBitmap[] {committed2g, committed5g};
        peerNdl.mPotentialSchedules = new ScheduleBitmap[] {potential};
        mDut.addPeerSchedule(MacAddress.fromBytes(PEER_MAC).toString(), peerNdl);
        mDut.setStaFrequency(5500);


        NDLSchedule[] schedules = mDut.getLocalSchedule();
        assertNotNull(schedules);
        assertEquals(2, schedules.length);
        assertEquals(2437, schedules[0].mCommittedSchedules[0].mChannelFrequency);
        assertEquals("feffffff", schedules[0].mCommittedSchedules[0].mBitmap);
        assertEquals(5745, schedules[1].mCommittedSchedules[0].mChannelFrequency);
        assertEquals("fffe0000", schedules[1].mCommittedSchedules[0].mBitmap);
    }

    @Test
    public void testGetLocalScheduleDbsLocal36Peer100() {
        mDut.setDbsSupported(true);
        List<WifiAvailableChannel> channels = new ArrayList<>();
        channels.add(new WifiAvailableChannel(2437, WifiAvailableChannel.OP_MODE_WIFI_AWARE));
        channels.add(new WifiAvailableChannel(5180, WifiAvailableChannel.OP_MODE_WIFI_AWARE));
        channels.add(new WifiAvailableChannel(5745, WifiAvailableChannel.OP_MODE_WIFI_AWARE));
        mDut.setUsableChannels(channels);

        NDLSchedule peerNdl = new NDLSchedule();
        ScheduleBitmap committed2g = new ScheduleBitmap();
        committed2g.mChannelFrequency = 2437;
        committed2g.mBitmap = "01000000";
        ScheduleBitmap committed5g = new ScheduleBitmap();
        committed5g.mChannelFrequency = 5745;
        committed5g.mBitmap = "00FF0000";
        ScheduleBitmap potential = new ScheduleBitmap();
        potential.mChannelFrequency = 5500;
        potential.mIsFrequencySet = true;
        potential.mPreference = 3;
        peerNdl.mCommittedSchedules = new ScheduleBitmap[] {committed2g, committed5g};
        peerNdl.mPotentialSchedules = new ScheduleBitmap[] {potential};
        mDut.addPeerSchedule(MacAddress.fromBytes(PEER_MAC).toString(), peerNdl);
        mDut.setStaFrequency(5180);


        NDLSchedule[] schedules = mDut.getLocalSchedule();
        assertNotNull(schedules);
        assertEquals(2, schedules.length);
        assertEquals(2437, schedules[0].mCommittedSchedules[0].mChannelFrequency);
        assertEquals("feffffff", schedules[0].mCommittedSchedules[0].mBitmap);
        assertEquals(5745, schedules[1].mCommittedSchedules[0].mChannelFrequency);
        assertEquals("fffe0000", schedules[1].mCommittedSchedules[0].mBitmap);
    }



    @Test
    public void testGetLocalScheduleDbsNoPeer() {
        mDut.setDbsSupported(true);
        List<WifiAvailableChannel> channels = new ArrayList<>();
        channels.add(new WifiAvailableChannel(2437, WifiAvailableChannel.OP_MODE_WIFI_AWARE));
        channels.add(new WifiAvailableChannel(5745, WifiAvailableChannel.OP_MODE_WIFI_AWARE));
        mDut.setUsableChannels(channels);

        NDLSchedule[] schedules = mDut.getLocalSchedule();
        assertNotNull(schedules);
        assertEquals(2, schedules.length);
        assertEquals(0, schedules[0].mMapId);
        assertEquals(2437, schedules[0].mCommittedSchedules[0].mChannelFrequency);
        assertEquals("02000000", schedules[0].mCommittedSchedules[0].mBitmap);
        assertNull(schedules[0].mPotentialSchedules);
        assertEquals(1, schedules[1].mMapId);
        assertEquals(5745, schedules[1].mCommittedSchedules[0].mChannelFrequency);
        assertEquals("00fe0000", schedules[1].mCommittedSchedules[0].mBitmap);
        assertNull(schedules[1].mPotentialSchedules);
    }

    @Test
    public void testAddAndRemovePeerSchedule() {
        String peerMac = "00:01:02:03:04:05";
        NDLSchedule schedule = new NDLSchedule();
        mDut.addPeerSchedule(peerMac, schedule);
        mDut.removePeerSchedule(peerMac);
        // No crash/exception means it's working as expected
    }

    /**
     * Test potential schedule generation when device does not support DBS.
     * Potential schedule should be added to mapId 1 regardless of STA band.
     */
    @Test
    public void testGetLocalSchedulePotentialScheduleNonDbs() {
        mDut.setDbsSupported(false);
        List<WifiAvailableChannel> channels = new ArrayList<>();
        channels.add(new WifiAvailableChannel(2437, WifiAvailableChannel.OP_MODE_WIFI_AWARE));
        channels.add(new WifiAvailableChannel(5180, WifiAvailableChannel.OP_MODE_WIFI_AWARE));
        mDut.setUsableChannels(channels);
        mDut.setStaFrequency(5180);

        NDLSchedule[] schedules = mDut.getLocalSchedule();
        assertNotNull(schedules);
        assertEquals(1, schedules.length);
        assertEquals(1, schedules[0].mMapId);
        assertNotNull(schedules[0].mPotentialSchedules);
        assertEquals(1, schedules[0].mPotentialSchedules.length);
        assertEquals(5180, schedules[0].mPotentialSchedules[0].mChannelFrequency);
        assertEquals(3, schedules[0].mPotentialSchedules[0].mPreference);
        assertTrue(schedules[0].mPotentialSchedules[0].mIsFrequencySet);
    }

    /**
     * Test potential schedule generation when device supports DBS and STA is on 2.4GHz.
     * Potential schedule should be added to mapId 0 (2.4GHz), and mapId 1 should have no potential
     * schedule.
     */
    @Test
    public void testGetLocalSchedulePotentialScheduleDbsSta2g() {
        mDut.setDbsSupported(true);
        List<WifiAvailableChannel> channels = new ArrayList<>();
        channels.add(new WifiAvailableChannel(2437, WifiAvailableChannel.OP_MODE_WIFI_AWARE));
        channels.add(new WifiAvailableChannel(5180, WifiAvailableChannel.OP_MODE_WIFI_AWARE));
        mDut.setUsableChannels(channels);
        mDut.setStaFrequency(2437);

        NDLSchedule[] schedules = mDut.getLocalSchedule();
        assertNotNull(schedules);
        assertEquals(2, schedules.length);
        assertEquals(0, schedules[0].mMapId);
        assertNotNull(schedules[0].mPotentialSchedules);
        assertEquals(1, schedules[0].mPotentialSchedules.length);
        assertEquals(2437, schedules[0].mPotentialSchedules[0].mChannelFrequency);
        assertEquals(3, schedules[0].mPotentialSchedules[0].mPreference);
        assertTrue(schedules[0].mPotentialSchedules[0].mIsFrequencySet);

        assertEquals(1, schedules[1].mMapId);
        assertNull(schedules[1].mPotentialSchedules);
    }

    /**
     * Test potential schedule generation when device supports DBS and STA is on 5GHz.
     * Potential schedule should be added to mapId 1 (5GHz), and mapId 0 should have no potential
     * schedule.
     */
    @Test
    public void testGetLocalSchedulePotentialScheduleDbsSta5g() {
        mDut.setDbsSupported(true);
        List<WifiAvailableChannel> channels = new ArrayList<>();
        channels.add(new WifiAvailableChannel(2437, WifiAvailableChannel.OP_MODE_WIFI_AWARE));
        channels.add(new WifiAvailableChannel(5180, WifiAvailableChannel.OP_MODE_WIFI_AWARE));
        mDut.setUsableChannels(channels);
        mDut.setStaFrequency(5180);

        NDLSchedule[] schedules = mDut.getLocalSchedule();
        assertNotNull(schedules);
        assertEquals(2, schedules.length);
        assertEquals(0, schedules[0].mMapId);
        assertNull(schedules[0].mPotentialSchedules);

        assertEquals(1, schedules[1].mMapId);
        assertNotNull(schedules[1].mPotentialSchedules);
        assertEquals(1, schedules[1].mPotentialSchedules.length);
        assertEquals(5180, schedules[1].mPotentialSchedules[0].mChannelFrequency);
        assertEquals(3, schedules[1].mPotentialSchedules[0].mPreference);
        assertTrue(schedules[1].mPotentialSchedules[0].mIsFrequencySet);
    }

    @Test
    public void testGetLocalSchedulePotentialScheduleNonDbsSta2g() {
        mDut.setDbsSupported(false);
        List<WifiAvailableChannel> channels = new ArrayList<>();
        channels.add(new WifiAvailableChannel(2437, WifiAvailableChannel.OP_MODE_WIFI_AWARE));
        mDut.setUsableChannels(channels);
        mDut.setStaFrequency(2437);

        NDLSchedule[] schedules = mDut.getLocalSchedule();
        assertNotNull(schedules);
        assertEquals(1, schedules.length);
        assertEquals(1, schedules[0].mMapId);
        assertNotNull(schedules[0].mPotentialSchedules);
        assertEquals(1, schedules[0].mPotentialSchedules.length);
        assertEquals(2437, schedules[0].mPotentialSchedules[0].mChannelFrequency);
        assertEquals(3, schedules[0].mPotentialSchedules[0].mPreference);
        assertTrue(schedules[0].mPotentialSchedules[0].mIsFrequencySet);
    }

    @Test
    public void testGetLocalSchedulePotentialScheduleDisconnected() {
        mDut.setDbsSupported(true);

        // Test -1
        mDut.setStaFrequency(-1);
        NDLSchedule[] schedules = mDut.getLocalSchedule();
        assertNotNull(schedules);
        for (NDLSchedule schedule : schedules) {
            assertNull(schedule.mPotentialSchedules);
        }

        // Test 0
        mDut.setStaFrequency(0);
        schedules = mDut.getLocalSchedule();
        assertNotNull(schedules);
        for (NDLSchedule schedule : schedules) {
            assertNull(schedule.mPotentialSchedules);
        }
    }

    @Test
    public void testClear() {
        mDut.setDbsSupported(false);
        List<WifiAvailableChannel> channels = new ArrayList<>();
        channels.add(new WifiAvailableChannel(2437, WifiAvailableChannel.OP_MODE_WIFI_AWARE));
        channels.add(new WifiAvailableChannel(5745, WifiAvailableChannel.OP_MODE_WIFI_AWARE));
        mDut.setUsableChannels(channels);
        mDut.setStaFrequency(5745);

        NDLSchedule peerNdl = new NDLSchedule();
        ScheduleBitmap committed2g = new ScheduleBitmap();
        committed2g.mChannelFrequency = 2437;
        committed2g.mBitmap = "01000000";
        peerNdl.mCommittedSchedules = new ScheduleBitmap[] {committed2g};
        mDut.addPeerSchedule(MacAddress.fromBytes(PEER_MAC).toString(), peerNdl);

        mDut.clear();

        NDLSchedule[] schedules = mDut.getLocalSchedule();
        assertNotNull(schedules);
        assertEquals(1, schedules.length);
        assertEquals(2437, schedules[0].mCommittedSchedules[0].mChannelFrequency);
        assertEquals("02000000", schedules[0].mCommittedSchedules[0].mBitmap);
        assertEquals(5745, schedules[0].mCommittedSchedules[1].mChannelFrequency);
        assertEquals("00fe0000", schedules[0].mCommittedSchedules[1].mBitmap);
    }
}
