package edu.utem.ftmk.server.handlers;

import com.google.gson.Gson;
import edu.utem.ftmk.db.ExperimentRepository;
import edu.utem.ftmk.model.GroundTruthData;
import edu.utem.ftmk.protocol.Request;
import edu.utem.ftmk.protocol.Response;
import edu.utem.ftmk.server.RequestHandler;

/**
 * GetGroundTruthHandler handles the "GET_GROUND_TRUTH" action
 * (spec 5.4.a/b — load human-annotated reference ingredients for
 * display in the Nutritional Fact Sheet).
 *
 * Returns a JSON-serialised GroundTruthData object in the "data" field,
 * or a clear error if the transcript has no ground truth yet.
 *
 * Example request:
 *   { "action": "GET_GROUND_TRUTH", "params": { "transcriptId": "3" } }
 */
public class GetGroundTruthHandler implements RequestHandler {

    private final ExperimentRepository repository = new ExperimentRepository();
    private final Gson gson = new Gson();

    @Override
    public Response handle(Request request) {
        String transcriptIdStr = request.getParam("transcriptId");
        if (transcriptIdStr == null || transcriptIdStr.isBlank()) {
            return Response.error("Missing required parameter: transcriptId");
        }

        int transcriptId;
        try {
            transcriptId = Integer.parseInt(transcriptIdStr.trim());
        } catch (NumberFormatException e) {
            return Response.error("transcriptId must be an integer");
        }

        try {
            GroundTruthData data = repository.getGroundTruth(transcriptId);
            if (data == null) {
                return Response.error("No ground truth found for transcriptId=" + transcriptId);
            }
            return Response.ok("Ground truth loaded: " + data.ingredients.size() + " ingredient(s).")
                    .addData("groundTruth", gson.toJson(data));
        } catch (Exception e) {
            return Response.error("Failed to load ground truth: " + e.getMessage());
        }
    }
}
