package edu.utem.ftmk.model;

import java.util.ArrayList;
import java.util.List;

/**
 * GroundTruthData represents the complete ground truth annotation for one
 * transcript — the ground_truth_reel record plus every
 * ground_truth_ingredient row under it.
 *
 * Used to load and display ground truth (spec 5.4.a) in the Nutritional
 * Fact Sheet (5.4.b).
 */
public class GroundTruthData {

    public int gtReelId;
    public int transcriptId;
    public String annotatorMatric;
    public String annotatorName;
    public List<GroundTruthIngredient> ingredients = new ArrayList<>();

    public GroundTruthData() {
    }

    public GroundTruthData(int transcriptId) {
        this.transcriptId = transcriptId;
    }
}
