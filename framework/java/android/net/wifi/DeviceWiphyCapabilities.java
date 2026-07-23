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

package android.net.wifi;

import android.annotation.FlaggedApi;
import android.annotation.NonNull;
import android.annotation.SystemApi;
import android.os.Parcel;
import android.os.Parcelable;

import com.android.wifi.flags.Flags;

import java.util.Arrays;
import java.util.Objects;

/**
 * Device Wiphy Capabilities.
 */
@SystemApi
@FlaggedApi(Flags.FLAG_WIFICOND_REPLACEMENT_APIS)
public final class DeviceWiphyCapabilities implements Parcelable {
    private final int[] mSupportedChannelWidths;
    private final int mMaxNumberAkms;
    private final int mMaxNumberRxSpatialStreams;
    private final int mMaxNumberTxSpatialStreams;

    private DeviceWiphyCapabilities(Builder builder) {
        mSupportedChannelWidths = builder.mSupportedChannelWidths.clone();
        mMaxNumberAkms = builder.mMaxNumberAkms;
        mMaxNumberRxSpatialStreams = builder.mMaxNumberRxSpatialStreams;
        mMaxNumberTxSpatialStreams = builder.mMaxNumberTxSpatialStreams;
    }

    /**
     * Get supported channel widths.
     */
    @NonNull
    public int[] getSupportedChannelWidths() {
        return mSupportedChannelWidths.clone();
    }

    /**
     * Get max number of AKMs.
     */
    public int getMaxNumberAkms() {
        return mMaxNumberAkms;
    }

    /**
     * Get max number of RX spatial streams.
     */
    public int getMaxNumberRxSpatialStreams() {
        return mMaxNumberRxSpatialStreams;
    }

    /**
     * Get max number of TX spatial streams.
     */
    public int getMaxNumberTxSpatialStreams() {
        return mMaxNumberTxSpatialStreams;
    }

    @Override
    public int describeContents() {
        return 0;
    }

    @Override
    public void writeToParcel(@NonNull Parcel dest, int flags) {
        dest.writeIntArray(mSupportedChannelWidths);
        dest.writeInt(mMaxNumberAkms);
        dest.writeInt(mMaxNumberRxSpatialStreams);
        dest.writeInt(mMaxNumberTxSpatialStreams);
    }

    public static final @NonNull Parcelable.Creator<DeviceWiphyCapabilities> CREATOR =
            new Parcelable.Creator<DeviceWiphyCapabilities>() {
                @Override
                public DeviceWiphyCapabilities createFromParcel(Parcel in) {
                    return new DeviceWiphyCapabilities(in);
                }

                @Override
                public DeviceWiphyCapabilities[] newArray(int size) {
                    return new DeviceWiphyCapabilities[size];
                }
            };

    private DeviceWiphyCapabilities(Parcel in) {
        int[] widths = in.createIntArray();
        mSupportedChannelWidths = (widths != null) ? widths : new int[0];
        mMaxNumberAkms = in.readInt();
        mMaxNumberRxSpatialStreams = in.readInt();
        mMaxNumberTxSpatialStreams = in.readInt();
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;
        DeviceWiphyCapabilities that = (DeviceWiphyCapabilities) o;
        return mMaxNumberAkms == that.mMaxNumberAkms
                && mMaxNumberRxSpatialStreams == that.mMaxNumberRxSpatialStreams
                && mMaxNumberTxSpatialStreams == that.mMaxNumberTxSpatialStreams
                && Arrays.equals(mSupportedChannelWidths, that.mSupportedChannelWidths);
    }

    @Override
    public int hashCode() {
        int result = Objects.hash(
                mMaxNumberAkms, mMaxNumberRxSpatialStreams, mMaxNumberTxSpatialStreams);
        result = 31 * result + Arrays.hashCode(mSupportedChannelWidths);
        return result;
    }

    @Override
    public String toString() {
        return "DeviceWiphyCapabilities{"
                + "mSupportedChannelWidths=" + Arrays.toString(mSupportedChannelWidths)
                + ", mMaxNumberAkms=" + mMaxNumberAkms
                + ", mMaxNumberRxSpatialStreams=" + mMaxNumberRxSpatialStreams
                + ", mMaxNumberTxSpatialStreams=" + mMaxNumberTxSpatialStreams
                + '}';
    }

    /**
     * Builder for {@link DeviceWiphyCapabilities}.
     */
    public static final class Builder {
        private int[] mSupportedChannelWidths = new int[0];
        private int mMaxNumberAkms;
        private int mMaxNumberRxSpatialStreams = 1;
        private int mMaxNumberTxSpatialStreams = 1;

        public Builder() {}

        /**
         * Set supported channel widths.
         */
        @NonNull
        public Builder setSupportedChannelWidths(@NonNull int[] supportedChannelWidths) {
            Objects.requireNonNull(supportedChannelWidths, "supportedChannelWidths cannot be null");
            mSupportedChannelWidths = supportedChannelWidths.clone();
            return this;
        }

        /**
         * Set max number of AKMs.
         */
        @NonNull
        public Builder setMaxNumberAkms(int maxNumberAkms) {
            mMaxNumberAkms = maxNumberAkms;
            return this;
        }

        /**
         * Set max number of RX spatial streams.
         */
        @NonNull
        public Builder setMaxNumberRxSpatialStreams(int maxNumberRxSpatialStreams) {
            mMaxNumberRxSpatialStreams = maxNumberRxSpatialStreams;
            return this;
        }

        /**
         * Set max number of TX spatial streams.
         */
        @NonNull
        public Builder setMaxNumberTxSpatialStreams(int maxNumberTxSpatialStreams) {
            mMaxNumberTxSpatialStreams = maxNumberTxSpatialStreams;
            return this;
        }

        /**
         * Build {@link DeviceWiphyCapabilities}.
         */
        @NonNull
        public DeviceWiphyCapabilities build() {
            return new DeviceWiphyCapabilities(this);
        }
    }
}
