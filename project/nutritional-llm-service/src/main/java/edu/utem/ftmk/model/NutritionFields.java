package edu.utem.ftmk.model;

/**
 * NutritionFields holds the 13 nutritional values that appear in three
 * places within the LLM's JSON output: "amount_per_serving",
 * "nutrition_total", and (with extra fields) each entry in "ingredients".
 *
 * Field names match the JSON keys exactly (snake_case) so Gson can map
 * the LLM's JSON response directly onto this class without extra
 * annotations.
 *
 * Design note (OOP - inheritance):
 *   IngredientEntry extends this class, since each ingredient has these
 *   same 13 nutritional fields PLUS extra fields describing the ingredient
 *   itself (name, quantity, unit). This avoids repeating the 13 fields
 *   in two places.
 */
public class NutritionFields {

    public double calories;
    public double total_fat_g;
    public double saturated_fat_g;
    public double cholesterol_mg;
    public double sodium_mg;
    public double total_carbohydrate_g;
    public double dietary_fiber_g;
    public double total_sugars_g;
    public double protein_g;
    public double vitamin_d_mcg;
    public double calcium_mg;
    public double iron_mg;
    public double potassium_mg;
}
