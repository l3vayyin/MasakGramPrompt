package edu.utem.ftmk.server.handlers;

import com.google.gson.Gson;
import edu.utem.ftmk.model.JobSummary;
import edu.utem.ftmk.protocol.Request;
import edu.utem.ftmk.protocol.Response;
import edu.utem.ftmk.server.JobManager;
import edu.utem.ftmk.server.RequestHandler;

/**
 * GetJobStatusHandler handles the "GET_JOB_STATUS" action.
 *
 * Used by the dashboard to poll the live progress of a job started via
 * RUN_SELECTED or START_BATCH - both produce a jobId that this handler
 * looks up. The full JobSummary (including the live state of every
 * individual task) is returned as a JSON string in the "summary" data
 * field.
 *
 * Example request:
 *   { "action": "GET_JOB_STATUS", "params": { "jobId": "..." } }
 */
public class GetJobStatusHandler implements RequestHandler {

    private final JobManager jobManager;
    private final Gson gson = new Gson();

    public GetJobStatusHandler(JobManager jobManager) {
        this.jobManager = jobManager;
    }

    @Override
    public Response handle(Request request) {
        String jobId = request.getParam("jobId");
        if (jobId == null || jobId.isBlank()) {
            return Response.error("Missing required parameter: jobId");
        }

        JobSummary summary = jobManager.getStatus(jobId);
        if (summary == null) {
            return Response.error("No job found with id: " + jobId);
        }

        return Response.ok("Job status retrieved")
                .addData("summary", gson.toJson(summary));
    }
}