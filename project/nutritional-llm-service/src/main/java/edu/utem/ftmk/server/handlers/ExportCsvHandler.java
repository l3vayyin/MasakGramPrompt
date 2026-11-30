package edu.utem.ftmk.server.handlers;

import edu.utem.ftmk.db.ExperimentRepository;
import edu.utem.ftmk.protocol.Request;
import edu.utem.ftmk.protocol.Response;
import edu.utem.ftmk.server.RequestHandler;

/**
 * ExportCsvHandler handles the "EXPORT_CSV" action (spec 5.5 — data export).
 *
 * The client sends which query layer to run (e.g. "LAYER 1A", "LAYER 2B"),
 * and this handler runs the corresponding SQL query and returns the result
 * as a CSV string in the response's "csv" data field.
 *
 * The ten query labels match exactly those in Table 1 of the spec:
 *   LAYER 1A, LAYER 1B, LAYER 2A, LAYER 2B, LAYER 2C,
 *   LAYER 3A, LAYER 3B, LAYER 3C, LAYER 4, LAYER 5
 *
 * The SQL for each layer uses the REAL schema column names (verified
 * against masakgramprompt_7_.sql), not the stale aliases in the
 * draft metrics_evaluation_queries.sql file.
 *
 * Example request:
 *   { "action": "EXPORT_CSV", "params": { "layer": "LAYER 2B" } }
 */
public class ExportCsvHandler implements RequestHandler {

    private final ExperimentRepository repository = new ExperimentRepository();

    @Override
    public Response handle(Request request) {
        String layer = request.getParam("layer");
        if (layer == null || layer.isBlank()) {
            return Response.error("Missing required parameter: layer");
        }

        try {
            String csv = repository.runExportQuery(layer.trim().toUpperCase());
            if (csv == null) {
                return Response.error("Unknown export layer: '" + layer
                        + "'. Valid values: LAYER 1A, LAYER 1B, LAYER 2A, LAYER 2B, LAYER 2C,"
                        + " LAYER 3A, LAYER 3B, LAYER 3C, LAYER 4, LAYER 5");
            }
            return Response.ok("Export ready: " + layer)
                    .addData("csv", csv)
                    .addData("layer", layer.trim().toUpperCase());
        } catch (Exception e) {
            return Response.error("Export failed for " + layer + ": " + e.getMessage());
        }
    }
}
