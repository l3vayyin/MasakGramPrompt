package edu.utem.ftmk.model;

import java.util.List;

/**
 * LlmNutritionResponse represents the complete JSON object returned by
 * the LLM for one experiment (one transcript x model x prompt technique
 * combination).
 *
 * This matches the JSON structure defined in all 4 prompt templates
 * (prompts/*_user.txt), e.g.:
 *
 * {
 *   "recipe_name": "...",
 *   "servings_estimated": 2,
 *   "amount_per_serving": { ...13 NutritionFields... },
 *   "ingredients": [ { ...IngredientEntry... }, ... ],
 *   "nutrition_total": { ...13 NutritionFields... }
 * }
 *
 * Gson maps this directly from the LLM's raw JSON text using
 * new Gson().fromJson(json, LlmNutritionResponse.class).
 */
public class LlmNutritionResponse {

    public String recipe_name;
    public int servings_estimated;
    public NutritionFields amount_per_serving;
    public List<IngredientEntry> ingredients;
    public NutritionFields nutrition_total;
}
