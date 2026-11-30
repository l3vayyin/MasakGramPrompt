package edu.utem.ftmk.server.handlers;

import com.google.gson.Gson;
import edu.utem.ftmk.db.ExperimentRepository;
import edu.utem.ftmk.model.GroundTruthData;
import edu.utem.ftmk.model.IngredientEntry;
import edu.utem.ftmk.protocol.Request;
import edu.utem.ftmk.protocol.Response;
import edu.utem.ftmk.server.RequestHandler;

import java.util.List;

/**
 * GetFactSheetHandler handles the "GET_FACT_SHEET" action (spec 5.4.a/b/c).
 *
 * Two modes, selected by the resultId parameter:
 *
 * LIST MODE (resultId = 0):
 *   Returns a semicolon-separated list of completed results for the
 *   given transcript, formatted "resultId | modelName | technique".
 *   Used to populate the result dropdown in the Fact Sheet tab.
 *
 * LOAD MODE (resultId > 0):
 *   Returns both the human-annotated ground truth ingredients and the
 *   LLM's extracted ingredients for side-by-side display (spec 5.4.b).
 *
 * Example requests:
 *   { "action": "GET_FACT_SHEET", "params": { "transcriptId": "3", "resultId": "0" } }
 *   { "action": "GET_FACT_SHEET", "params": { "transcriptId": "3", "resultId": "12" } }
 */
public class GetFactSheetHandler implements RequestHandler {

    private final ExperimentRepository repository = new ExperimentRepository();
    private final Gson gson = new Gson();

    @Override
    public Response handle(Request request) {
        String transcriptIdStr = request.getParam("transcriptId");
        String resultIdStr = request.getParam("resultId");

        if (transcriptIdStr == null || resultIdStr == null) {
            return Response.error("Missing required parameters: transcriptId, resultId");
        }

        int transcriptId, resultId;
        try {
            transcriptId = Integer.parseInt(transcriptIdStr.trim());
            resultId = Integer.parseInt(resultIdStr.trim());
        } catch (NumberFormatException e) {
            return Response.error("transcriptId and resultId must be integers");
        }

        try {
            // LIST MODE: resultId=0 means "just give me the list of results"
            if (resultId == 0) {
                List<String> results = repository.getCompletedResultsForTranscript(transcriptId);
                String joined = String.join(";", results);
                return Response.ok("Found " + results.size() + " result(s).")
                        .addData("resultList", joined);
            }

            // LOAD MODE: fetch both GT and LLM ingredients
            GroundTruthData gt = repository.getGroundTruth(transcriptId);
            List<IngredientEntry> llmIngredients = repository.getIngredientResults(resultId);

            Response response = Response.ok("Fact sheet loaded: "
                    + (gt != null ? gt.ingredients.size() : 0) + " GT ingredient(s), "
                    + llmIngredients.size() + " LLM ingredient(s).");

            response.addData("hasGroundTruth", gt != null ? "true" : "false");
            if (gt != null) {
                response.addData("groundTruth", gson.toJson(gt));
            }
            response.addData("llmIngredients", gson.toJson(llmIngredients));
            return response;

        } catch (Exception e) {
            return Response.error("Failed to load fact sheet: " + e.getMessage());
        }
    }
}
