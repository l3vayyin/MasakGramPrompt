package edu.utem.ftmk.server.handlers;

import com.google.gson.Gson;
import edu.utem.ftmk.db.ExperimentRepository;
import edu.utem.ftmk.model.TranscriptInfo;
import edu.utem.ftmk.protocol.Request;
import edu.utem.ftmk.protocol.Response;
import edu.utem.ftmk.server.RequestHandler;

import java.util.List;

/**
 * ListTranscriptsHandler handles the "LIST_TRANSCRIPTS" action.
 *
 * Returns every transcript currently stored in the database as a JSON
 * array (encoded as a string in the response's "transcripts" data field),
 * so the Dashboard GUI can populate its transcript selection dropdown
 * with real data instead of requiring the user to type a transcript ID.
 *
 * Example response data:
 *   "transcripts": "[{\"transcriptId\":1,\"reelId\":1,\"fileName\":\"sample_transcript_001.txt\"}]"
 */
public class ListTranscriptsHandler implements RequestHandler {

    private final ExperimentRepository repository = new ExperimentRepository();
    private final Gson gson = new Gson();

    @Override
    public Response handle(Request request) {
        try {
            List<TranscriptInfo> transcripts = repository.listTranscripts();
            return Response.ok(transcripts.size() + " transcript(s) found")
                    .addData("transcripts", gson.toJson(transcripts));
        } catch (Exception e) {
            return Response.error("Failed to list transcripts: " + e.getMessage());
        }
    }
}