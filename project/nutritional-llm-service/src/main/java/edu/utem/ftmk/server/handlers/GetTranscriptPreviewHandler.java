package edu.utem.ftmk.server.handlers;

import edu.utem.ftmk.db.ExperimentRepository;
import edu.utem.ftmk.protocol.Request;
import edu.utem.ftmk.protocol.Response;
import edu.utem.ftmk.server.RequestHandler;

/**
 * GetTranscriptPreviewHandler handles the "GET_TRANSCRIPT_PREVIEW" action
 * (spec 5.3.b - transcript preview with code-switched Malay terms
 * visually distinguished from English terms).
 *
 * Returns the raw transcript text only; the actual Malay/English
 * highlighting is done client-side in the dashboard, keeping the server
 * presentation-agnostic (consistent with how this codebase already
 * separates data access from display).
 *
 * Example request:
 *   { "action": "GET_TRANSCRIPT_PREVIEW", "params": { "transcriptId": "3" } }
 */
public class GetTranscriptPreviewHandler implements RequestHandler {

    private final ExperimentRepository repository = new ExperimentRepository();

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
            String text = repository.getTranscriptText(transcriptId);
            if (text == null) {
                return Response.error("No transcript found with transcriptId=" + transcriptId);
            }
            return Response.ok("Transcript loaded").addData("text", text);
        } catch (Exception e) {
            return Response.error("Failed to load transcript: " + e.getMessage());
        }
    }
}
