package edu.utem.ftmk.model;

/**
 * IngredientEntry represents one item in the "ingredients" array of the
 * LLM's JSON output.
 *
 * It extends NutritionFields (inheritance) because each ingredient carries
 * the same 13 nutritional values as amount_per_serving/nutrition_total,
 * plus identification fields (name, quantity, unit) specific to ingredients.
 *
 * Field names match the JSON keys exactly so Gson can deserialize directly.
 */
public class IngredientEntry extends NutritionFields {

    /** DB row id - only set when loaded FROM the database (e.g. for the
     *  Fact Sheet). Not present in LLM JSON output. */
    public int ingredientId;

    public String ingredient_name_original;
    public String ingredient_name_en;
    public double quantity_value;
    public String quantity_unit_original;
    public String quantity_unit_en;
    public double estimated_weight_g;
    public String quantity_expression;   // e.g. "dua cawan", "setengah cawan"
    public String quantity_category;     // e.g. "exact", "vague"

    // ---- spec 5.4.c fields ----
    /** Language tag for this ingredient name: "MY", "EN", or "OT".
     *  Extracted by the LLM alongside the ingredient. */
    public String language_tag;

    /** Hallucination flag: true if this ingredient was flagged as not
     *  appearing in the ground truth (spec 5.4.c). Set to false by
     *  default; can be updated manually via the Fact Sheet. */
    public boolean is_hallucinated = false;
}