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
        assertEquals("01000000", schedules[0].mCommittedSchedules[0].mBitmap);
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
        assertEquals("01000000", schedules[0].mCommittedSchedules[0].mBitmap);
        assertEquals(5180, schedules[0].mCommittedSchedules[1].mChannelFrequency);
        assertEquals("fe00ffff", schedules[0].mCommittedSchedules[1].mBitmap);
        assertEquals(5745, schedules[0].mCommittedSchedules[2].mChannelFrequency);
        assertEquals("00ff0000", schedules[0].mCommittedSchedules[2].mBitmap);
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
        assertEquals("01000000", schedules[0].mCommittedSchedules[0].mBitmap);
        assertEquals(5745, schedules[0].mCommittedSchedules[1].mChannelFrequency);
        assertEquals("feff0000", schedules[0].mCommittedSchedules[1].mBitmap);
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
        assertEquals("01000000", schedules[0].mCommittedSchedules[0].mBitmap);
        assertEquals(5745, schedules[0].mCommittedSchedules[1].mChannelFrequency);
        assertEquals("feff0000", schedules[0].mCommittedSchedules[1].mBitmap);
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
        assertEquals("01000000", schedules[0].mCommittedSchedules[0].mBitmap);
        assertEquals(5180, schedules[0].mCommittedSchedules[1].mChannelFrequency);
        assertEquals("0000ff00", schedules[0].mCommittedSchedules[1].mBitmap);
        assertEquals(5745, schedules[0].mCommittedSchedules[2].mChannelFrequency);
        assertEquals("feff0000", schedules[0].mCommittedSchedules[2].mBitmap);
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
        assertEquals("ffffffff", schedules[0].mCommittedSchedules[0].mBitmap);
        assertEquals(5180, schedules[1].mCommittedSchedules[0].mChannelFrequency);
        assertEquals("ff00ffff", schedules[1].mCommittedSchedules[0].mBitmap);
        assertEquals(5745, schedules[1].mCommittedSchedules[1].mChannelFrequency);
        assertEquals("00ff0000", schedules[1].mCommittedSchedules[1].mBitmap);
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
        assertEquals("ffffffff", schedules[0].mCommittedSchedules[0].mBitmap);
        assertEquals(5180, schedules[1].mCommittedSchedules[0].mChannelFrequency);
        assertEquals("0000ff00", schedules[1].mCommittedSchedules[0].mBitmap);
        assertEquals(5745, schedules[1].mCommittedSchedules[1].mChannelFrequency);
        assertEquals("ffff0000", schedules[1].mCommittedSchedules[1].mBitmap);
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
        assertEquals("ffffffff", schedules[0].mCommittedSchedules[0].mBitmap);
        assertEquals(5745, schedules[1].mCommittedSchedules[0].mChannelFrequency);
        assertEquals("ffff0000", schedules[1].mCommittedSchedules[0].mBitmap);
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
        assertEquals("ffffffff", schedules[0].mCommittedSchedules[0].mBitmap);
        assertEquals(5745, schedules[1].mCommittedSchedules[0].mChannelFrequency);
        assertEquals("ffff0000", schedules[1].mCommittedSchedules[0].mBitmap);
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
        assertEquals("01000000", schedules[0].mCommittedSchedules[0].mBitmap);
        assertEquals(1, schedules[1].mMapId);
        assertEquals(5745, schedules[1].mCommittedSchedules[0].mChannelFrequency);
        assertEquals("00ff0000", schedules[1].mCommittedSchedules[0].mBitmap);
    }

    @Test
    public void testAddAndRemovePeerSchedule() {
        String peerMac = "00:01:02:03:04:05";
        NDLSchedule schedule = new NDLSchedule();
        mDut.addPeerSchedule(peerMac, schedule);
        mDut.removePeerSchedule(peerMac);
        // No crash/exception means it's working as expected
    }
}
