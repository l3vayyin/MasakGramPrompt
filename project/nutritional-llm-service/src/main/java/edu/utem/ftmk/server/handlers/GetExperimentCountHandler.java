package edu.utem.ftmk.server.handlers;

import edu.utem.ftmk.db.ExperimentRepository;
import edu.utem.ftmk.protocol.Request;
import edu.utem.ftmk.protocol.Response;
import edu.utem.ftmk.server.RequestHandler;

/**
 * GetExperimentCountHandler handles the "GET_EXPERIMENT_COUNT" action.
 *
 * Returns the total number of experiment rows currently stored in the
 * database, so the Dashboard GUI can show the user how many experiments
 * are available right now (capped at 1000 per lecturer's requirement).
 *
 * Example response data:
 *   "experimentCount": "742"
 */
public class GetExperimentCountHandler implements RequestHandler {

    private final ExperimentRepository repository = new ExperimentRepository();

    @Override
    public Response handle(Request request) {
        try {
            int count = repository.countExperiments();
            return Response.ok(count + " experiment(s) in database")
                    .addData("experimentCount", String.valueOf(count));
        } catch (Exception e) {
            return Response.error("Failed to count experiments: " + e.getMessage());
        }
    }
}
