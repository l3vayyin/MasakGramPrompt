package edu.utem.ftmk.model;

/**
 * GroundTruthIngredient represents one row of human-annotated ground
 * truth ingredient data (spec 5.4.a), matching the columns of the
 * ground_truth_ingredient table.
 *
 * Used both for CSV import (one CSV row -> one instance) and for
 * displaying ground truth in the Nutritional Fact Sheet (spec 5.4.b).
 */
public class GroundTruthIngredient {

    /** Set by the database after insert; 0 for new/unsaved rows. */
    public int gtIngredientId;

    /**
     * FK to ground_truth_reel.gt_reel_id — set by the import process,
     * not expected directly in the CSV (the CSV uses transcriptId instead,
     * see GroundTruthImportRow).
     */
    public int gtReelId;

    public String nameOriginal;

    /** "MY", "EN", or "OT" */
    public String languageMentioned;

    public String nameEn;
    public String quantityExpression;
    public String quantityCategory;

    /** Standardised culinary unit from controlled vocabulary (Appendix B). */
    public String quantityUnitCulinary;

    public Double quantityValueCulinary;
    public Double estimatedWeightG;
    public Double calories;
    public Double totalFatG;
    public Double saturatedFatG;
    public Double cholesterolMg;
    public Double sodiumMg;
    public Double totalCarbohydrateG;
    public Double dietaryFiberG;
    public Double totalSugarsG;
    public Double proteinG;
    public Double vitaminDMcg;
    public Double calciumMg;
    public Double ironMg;
    public Double potassiumMg;

    /** "layer1" = faithful transcription; "layer2" = standardised unit conversion */
    public String annotationLayer;

    public String annotatorMatric;
    public String annotatorName;
}
