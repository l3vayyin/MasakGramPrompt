package edu.utem.ftmk.server.handlers;

import edu.utem.ftmk.db.ExperimentRepository;
import edu.utem.ftmk.protocol.Request;
import edu.utem.ftmk.protocol.Response;
import edu.utem.ftmk.server.RequestHandler;

/**
 * Handles the FLAG_ALL_HALLUCINATIONS action.
 *
 * Backfills is_hallucinated for every ingredient_result row in the
 * database by comparing each LLM-extracted ingredient name against
 * the ground truth for that transcript. Transcripts without ground
 * truth are skipped silently.
 *
 * This is a one-time bulk operation triggered from the Fact Sheet tab's
 * "Auto-Flag All Hallucinations" button.
 */
public class FlagAllHallucinationsHandler implements RequestHandler {

    private final ExperimentRepository repository = new ExperimentRepository();

    @Override
    public Response handle(Request request) {
        try {
            int updated = repository.backfillAllHallucinationFlags();
            return Response.ok("Auto-flagging complete. " + updated + " ingredient(s) updated.")
                    .addData("updatedCount", String.valueOf(updated));
        } catch (Exception e) {
            return Response.error("Auto-flag failed: " + e.getMessage());
        }
    }
}