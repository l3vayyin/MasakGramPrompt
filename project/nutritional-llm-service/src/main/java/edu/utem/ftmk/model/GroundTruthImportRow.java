package edu.utem.ftmk.model;

/**
 * GroundTruthImportRow represents one row of a ground truth CSV import
 * (spec 5.4.a). The CSV is flat — one row per ingredient — but the
 * database stores ground truth in two levels (one ground_truth_reel row
 * per transcript, with many ground_truth_ingredient rows under it).
 *
 * This class carries the extra transcriptId field so the import process
 * can group rows by transcript and create/reuse the right
 * ground_truth_reel row before inserting each ingredient.
 *
 * Expected CSV header (case-insensitive, column order does not matter):
 *   transcript_id, name_original, language_mentioned, name_en,
 *   quantity_expression, quantity_category, quantity_unit_culinary,
 *   quantity_value_culinary, estimated_weight_g, calories, total_fat_g,
 *   saturated_fat_g, cholesterol_mg, sodium_mg, total_carbohydrate_g,
 *   dietary_fiber_g, total_sugars_g, protein_g, vitamin_d_mcg,
 *   calcium_mg, iron_mg, potassium_mg, annotation_layer,
 *   annotator_matric, annotator_name
 *
 * Required columns: transcript_id, name_original, language_mentioned,
 * annotation_layer, annotator_matric, annotator_name.
 * All nutrition value columns are optional (NULL-able in the schema).
 */
public class GroundTruthImportRow {
    public int transcriptId;
    public GroundTruthIngredient ingredient = new GroundTruthIngredient();
}
