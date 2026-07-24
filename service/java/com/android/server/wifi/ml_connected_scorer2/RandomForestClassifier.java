/*
 * Copyright (C) 2025 The Android Open Source Project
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

package com.android.server.wifi.ml_connected_scorer2;

import com.android.server.wifi.ml_connected_scorer.MlModelParams.DecisionTreeModel;
import com.android.server.wifi.ml_connected_scorer.MlModelParams.RandomForestModel;

import android.util.Log;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Deque;
import java.util.List;

/** Random Forest Classifier implementation. */
final class RandomForestClassifier implements WifiUsabilityClassifier {
    private static final String TAG = "RandomForestClassifier";
    private static final boolean DEBUG = false;
    private List<DecisionTreeClassifier> mTrees;
    private final int mModelId;

    RandomForestClassifier(RandomForestModel modelParams, int modelId) {
        this.mModelId = modelId;
        this.mTrees = new ArrayList<>();
        for (DecisionTreeModel treeParams : modelParams.getDecisionTreesList()) {
            this.mTrees.add(new DecisionTreeClassifier(treeParams));
        }
    }

    /**
     * Uses a random forest to obtain the probability of a wifi usability event occurring soon, and
     * reports the inverse probability of that as a score.
     */
    @Override
    public double calculateScore(Deque<WifiUsabilityStatsEntryWrapper> data) {
        double[] features = FeatureUtils.extractFeatures(data);
        if (DEBUG) {
            Log.d(TAG, "features: " + Arrays.toString(features));
        }
        double probability = predictProbability(features);
        if (probability == Constants.UNCLASSIFIED_SCORE) {
            return Constants.UNCLASSIFIED_SCORE;
        }
        return 100 * (1.0f - probability);
    }

    private double predictProbability(double[] features) {
        double sum = 0;
        for (DecisionTreeClassifier tree : mTrees) {
            double probability = tree.predictProbability(features);
            if (probability == Constants.UNCLASSIFIED_SCORE) {
                Log.e(TAG, "Invalid probability from decision tree.");
                return Constants.UNCLASSIFIED_SCORE;
            }
            sum += probability;
        }
        return sum / mTrees.size();
    }

    @Override
    public int getModelId() {
        return mModelId;
    }
}
