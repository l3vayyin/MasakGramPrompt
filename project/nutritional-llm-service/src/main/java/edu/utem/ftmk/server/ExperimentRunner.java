package edu.utem.ftmk.server;

import com.google.gson.Gson;
import com.google.gson.JsonSyntaxException;
import edu.utem.ftmk.db.ExperimentRepository;
import edu.utem.ftmk.db.ExperimentRepository.TechniqueInfo;
import edu.utem.ftmk.llm.LLMService;
import edu.utem.ftmk.llm.PromptBuilder;
import edu.utem.ftmk.model.ExperimentRunResult;
import edu.utem.ftmk.model.IngredientEntry;
import edu.utem.ftmk.model.LlmNutritionResponse;
import edu.utem.ftmk.model.NutritionFields;
import edu.utem.ftmk.util.LenientGsonFactory;

import java.nio.file.Files;
import java.nio.file.Path;

/**
 * ExperimentRunner contains the CORE pipeline logic for running one
 * experiment task: transcript -> prompt -> LLM -> parsed JSON -> saved
 * to database.
 *
 * Change 3: after saving ingredients, automatically flags is_hallucinated
 * by comparing each extracted ingredient against ground truth.
 */
public class ExperimentRunner {

    private final LLMService llmService;
    private final ExperimentRepository repository;
    private final PromptBuilder promptBuilder = new PromptBuilder();

    private final Gson gson = new Gson();
    private final Gson parsingGson = LenientGsonFactory.create();

    public ExperimentRunner(LLMService llmService) {
        this.llmService = llmService;
        this.repository = new ExperimentRepository();
    }

    public ExperimentRunResult run(int transcriptId, String modelTag, String techniqueName) {
        try {
            // ---- Look up technique and model from the database ----
            TechniqueInfo technique = repository.findTechniqueByName(techniqueName);
            if (technique == null) {
                return ExperimentRunResult.failure("Unknown technique: " + techniqueName);
            }

            int modelId = repository.findModelIdByTag(modelTag);
            if (modelId == -1) {
                return ExperimentRunResult.failure("Unknown model tag: " + modelTag);
            }

            // ---- Load the transcript text from disk ----
            String transcriptFilePath = repository.findTranscriptFilePath(transcriptId);
            if (transcriptFilePath == null) {
                return ExperimentRunResult.failure("No transcript found with transcriptId=" + transcriptId);
            }

            String transcriptText;
            try {
                transcriptText = Files.readString(Path.of(transcriptFilePath));
            } catch (Exception e) {
                return ExperimentRunResult.failure("Could not read transcript file '"
                        + transcriptFilePath + "': " + e.getMessage());
            }

            // ---- Build the prompt from the technique's template files ----
            String systemPrompt = promptBuilder.loadFile(technique.systemPromptFile);
            String userPromptTemplate = promptBuilder.loadFile(technique.userPromptFile);
            String userPrompt = promptBuilder.buildUserPrompt(userPromptTemplate, transcriptText);

            System.out.println("\n========== SENDING PROMPT TO " + modelTag + " ==========");
            System.out.println(userPrompt);
            System.out.println("======================================================\n");

            // ---- Create the experiment row (status='running') ----
            int experimentId = repository.createExperiment(transcriptId, modelId, technique.techniqueId);

            // ---- Call the LLM ----
            String rawOutput;
            try {
                rawOutput = llmService.promptWithSystem(modelTag, systemPrompt, userPrompt);
            } catch (Exception e) {
                repository.updateExperimentStatus(experimentId, "failed");
                ExperimentRunResult result = ExperimentRunResult.failure("LLM request failed: " + e.getMessage());
                result.experimentId = experimentId;
                return result;
            }

            // ---- Parse the LLM's response as JSON ----
            String cleanedJson = sanitizeLlmOutput(rawOutput);
            LlmNutritionResponse parsed;
            try {
                parsed = parsingGson.fromJson(cleanedJson, LlmNutritionResponse.class);
                if (parsed == null || parsed.amount_per_serving == null) {
                    throw new JsonSyntaxException("Missing required fields in JSON response");
                }
            } catch (Exception e) {
                int resultId = repository.saveInvalidResult(experimentId, rawOutput);
                repository.updateExperimentStatus(experimentId, "failed");

                ExperimentRunResult result = ExperimentRunResult.failure("LLM output was not valid JSON");
                result.experimentId = experimentId;
                result.resultId = resultId;
                result.jsonValid = false;
                return result;
            }

            // ---- Fallback: compute nutrition_total from ingredients if the LLM omitted it ----
            if (parsed.nutrition_total == null) {
                parsed.nutrition_total = computeTotalsFromIngredients(parsed);
            }

            // ---- Save the parsed result and mark experiment completed ----
            int resultId = repository.saveNutritionResult(experimentId, parsed, rawOutput);
            repository.updateExperimentStatus(experimentId, "completed");

            // ✅ Change 3: auto-flag hallucinations by comparing against ground truth.
            // Runs silently — if no ground truth exists for this transcript, it skips.
            try {
                repository.autoFlagHallucinations(resultId, transcriptId);
            } catch (Exception e) {
                // Never let hallucination flagging break a successful experiment result.
                System.out.println("[WARN] autoFlagHallucinations failed for resultId="
                        + resultId + ": " + e.getMessage());
            }

            ExperimentRunResult result = new ExperimentRunResult();
            result.success = true;
            result.experimentId = experimentId;
            result.resultId = resultId;
            result.jsonValid = true;
            result.recipeName = parsed.recipe_name;
            result.totalCalories = parsed.nutrition_total.calories;
            result.fullResultJson = gson.toJson(parsed);
            return result;

        } catch (Exception e) {
            return ExperimentRunResult.failure("Unexpected error: " + e.getMessage());
        }
    }

    private NutritionFields computeTotalsFromIngredients(LlmNutritionResponse parsed) {
        NutritionFields total = new NutritionFields();
        if (parsed.ingredients == null) return total;
        for (IngredientEntry ing : parsed.ingredients) {
            total.calories += ing.calories;
            total.total_fat_g += ing.total_fat_g;
            total.saturated_fat_g += ing.saturated_fat_g;
            total.cholesterol_mg += ing.cholesterol_mg;
            total.sodium_mg += ing.sodium_mg;
            total.total_carbohydrate_g += ing.total_carbohydrate_g;
            total.dietary_fiber_g += ing.dietary_fiber_g;
            total.total_sugars_g += ing.total_sugars_g;
            total.protein_g += ing.protein_g;
            total.vitamin_d_mcg += ing.vitamin_d_mcg;
            total.calcium_mg += ing.calcium_mg;
            total.iron_mg += ing.iron_mg;
            total.potassium_mg += ing.potassium_mg;
        }
        return total;
    }

    private String sanitizeLlmOutput(String text) {
        String json = text.trim();
        int firstBrace = json.indexOf('{');
        if (firstBrace != -1) json = json.substring(firstBrace);
        json = json.replaceAll(",\\s*}", "}");
        json = json.replaceAll(",\\s*]", "]");
        json = json.replaceAll("\\}\\s*\\{", "},{");
        json = json.replaceAll("\\\\u[0-9a-fA-F]{4}", "");

        int braceCount = 0;
        int lastValid = -1;
        boolean inString = false;
        char prev = 0;
        for (int i = 0; i < json.length(); i++) {
            char c = json.charAt(i);
            if (c == '"' && prev != '\\') inString = !inString;
            if (!inString) {
                if (c == '{') braceCount++;
                else if (c == '}') {
                    braceCount--;
                    if (braceCount == 0) { lastValid = i; break; }
                }
            }
            prev = c;
        }
        if (lastValid != -1) json = json.substring(0, lastValid + 1);
        return json;
    }
}