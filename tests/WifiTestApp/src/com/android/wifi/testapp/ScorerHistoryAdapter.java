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

import android.content.Context;
import android.content.res.ColorStateList;
import android.net.wifi.WifiUsabilityStatsEntry;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;

/**
 * Adapter to render historical Wi-Fi score entries in a ListView.
 */
public class ScorerHistoryAdapter extends BaseAdapter {

    private static final DateTimeFormatter TIME_FORMAT =
            DateTimeFormatter.ofPattern("HH:mm:ss.SSS", Locale.US)
                    .withZone(ZoneId.systemDefault());

    private final Context mContext;
    private final LayoutInflater mInflater;
    private List<ScorerHistoryEntry> mEntries;

    public ScorerHistoryAdapter(
            @NonNull Context context, @NonNull List<ScorerHistoryEntry> entries) {
        mContext = context;
        mInflater = LayoutInflater.from(context);
        mEntries = entries;
    }

    public void updateData(@NonNull List<ScorerHistoryEntry> entries) {
        mEntries = entries;
        notifyDataSetChanged();
    }

    @Override
    public int getCount() {
        return mEntries.size();
    }

    @Override
    public ScorerHistoryEntry getItem(int position) {
        return mEntries.get(position);
    }

    @Override
    public long getItemId(int position) {
        return position;
    }

    @Override
    public View getView(int position, @Nullable View convertView, @NonNull ViewGroup parent) {
        ViewHolder holder;
        if (convertView == null) {
            convertView = mInflater.inflate(R.layout.item_scorer_history, parent, false);
            holder = new ViewHolder();
            holder.tvScoreBadge = convertView.findViewById(R.id.item_score_badge);
            holder.tvSeqNum = convertView.findViewById(R.id.item_seq_num);
            holder.tvScorerTypeBadge = convertView.findViewById(R.id.item_scorer_type_badge);
            holder.tvSameApBadge = convertView.findViewById(R.id.item_same_ap_badge);
            holder.tvTimestamp = convertView.findViewById(R.id.item_timestamp);
            holder.tvMetricsInfo = convertView.findViewById(R.id.item_metrics_info);
            holder.tvTrafficInfo = convertView.findViewById(R.id.item_traffic_info);
            convertView.setTag(holder);
        } else {
            holder = (ViewHolder) convertView.getTag();
        }

        ScorerHistoryEntry entry = getItem(position);
        bindViewHolder(holder, entry);
        return convertView;
    }

    private void bindViewHolder(@NonNull ViewHolder holder, @NonNull ScorerHistoryEntry entry) {
        int score = entry.getScore();
        holder.tvScoreBadge.setText(String.valueOf(score));
        if (score >= 60) {
            holder.tvScoreBadge.setBackgroundTintList(
                    ColorStateList.valueOf(
                            ContextCompat.getColor(mContext, R.color.score_high)));
        } else if (score >= 50) {
            holder.tvScoreBadge.setBackgroundTintList(
                    ColorStateList.valueOf(
                            ContextCompat.getColor(mContext, R.color.score_medium)));
        } else {
            holder.tvScoreBadge.setBackgroundTintList(
                    ColorStateList.valueOf(
                            ContextCompat.getColor(mContext, R.color.score_low)));
        }

        holder.tvSeqNum.setText(mContext.getString(R.string.format_seq_num, entry.getSeqNum()));

        holder.tvScorerTypeBadge.setText(
                StatsFormatter.scorerTypeToShortLabel(entry.getScorerType()));
        if (entry.getScorerType() == WifiUsabilityStatsEntry.SCORER_TYPE_ML) {
            holder.tvScorerTypeBadge.setTextColor(
                    ContextCompat.getColor(mContext, R.color.badge_ml_text));
        } else if (entry.getScorerType() == WifiUsabilityStatsEntry.SCORER_TYPE_VELOCITY) {
            holder.tvScorerTypeBadge.setTextColor(
                    ContextCompat.getColor(mContext, R.color.badge_velocity_text));
        } else {
            holder.tvScorerTypeBadge.setTextColor(
                    ContextCompat.getColor(mContext, R.color.text_secondary));
        }

        holder.tvSameApBadge.setText(
                mContext.getString(
                        R.string.format_same_ap,
                        entry.isSameBssidAndFreq()
                                ? mContext.getString(R.string.yes)
                                : mContext.getString(R.string.no)));
        holder.tvTimestamp.setText(
                mContext.getString(
                        R.string.format_time,
                        TIME_FORMAT.format(
                                Instant.ofEpochMilli(entry.getTimestampMillis()))));

        holder.tvMetricsInfo.setText(
                mContext.getString(
                        R.string.format_metrics_info,
                        entry.getRssi(),
                        entry.getTxLinkSpeedMbps(),
                        entry.getRxLinkSpeedMbps(),
                        entry.getChannelUtilizationRatio()));

        holder.tvTrafficInfo.setText(
                mContext.getString(
                        R.string.format_traffic_info,
                        entry.getTotalTxSuccess(),
                        entry.getTotalTxRetries(),
                        entry.getTotalTxBad(),
                        entry.getTotalRxSuccess()));
    }

    private static class ViewHolder {
        TextView tvScoreBadge;
        TextView tvSeqNum;
        TextView tvScorerTypeBadge;
        TextView tvSameApBadge;
        TextView tvTimestamp;
        TextView tvMetricsInfo;
        TextView tvTrafficInfo;
    }
}
