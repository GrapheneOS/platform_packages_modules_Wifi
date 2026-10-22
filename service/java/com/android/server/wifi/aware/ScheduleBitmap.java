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

import java.util.Locale;
import java.util.Objects;

public class ScheduleBitmap {
    String mBitmap;
    long mBitmapValue;
    boolean mIsBitmapValueParsed = false;
    boolean mIsFrequencySet;
    int mChannelFrequency;
    int mBand;
    int mPreference;

    /**
     * Default constructor.
     */
    public ScheduleBitmap() {
        mBitmap = null;
        mBitmapValue = 0;
        mIsBitmapValueParsed = false;
        mIsFrequencySet = false;
        mChannelFrequency = 0;
        mBand = 0;
        mPreference = 0;
    }

    public ScheduleBitmap(long value, boolean isFrequencySet, int channelFrequency, int band,
            int preference) {
        mBitmapValue = value;
        mBitmap = toHexString(value);
        mIsBitmapValueParsed = true;
        mIsFrequencySet = isFrequencySet;
        mChannelFrequency = channelFrequency;
        mBand = band;
        mPreference = preference;
    }

    private String toHexString(long val) {
        String hex = Long.toHexString(val).toLowerCase(Locale.getDefault());
        if (hex.length() < 8) {
            StringBuilder sb = new StringBuilder(8);
            for (int k = 0; k < 8 - hex.length(); k++) sb.append('0');
            sb.append(hex);
            return sb.toString();
        }
        return hex;
    }

    /**
     * Get the long value of the bitmap. Parse from string if necessary.
     */
    public long getValue() {
        if (!mIsBitmapValueParsed) {
            if (mBitmap != null) {
                try {
                    mBitmapValue = Long.parseLong(mBitmap, 16);
                } catch (NumberFormatException e) {
                    mBitmapValue = 0;
                }
            }
            mIsBitmapValueParsed = true;
        }
        return mBitmapValue;
    }

    @Override
    public boolean equals(Object o) {
        if (!(o instanceof ScheduleBitmap)) return false;
        if (this == o) return true;
        ScheduleBitmap that = (ScheduleBitmap) o;
        return getValue() == that.getValue() && mIsFrequencySet == that.mIsFrequencySet
                && mChannelFrequency == that.mChannelFrequency
                && mBand == that.mBand && mPreference == that.mPreference;
    }

    @Override
    public int hashCode() {
        return Objects.hash(getValue(), mIsFrequencySet, mChannelFrequency, mBand, mPreference);
    }

    @Override
    public String toString() {
        return "ScheduleBitmap [bitmap="
                + mBitmap
                + ", isFrequencySet="
                + mIsFrequencySet
                + ", channelFrequency="
                + mChannelFrequency
                + ", band="
                + mBand
                + ", preference="
                + mPreference
                + "]";
    }
}
