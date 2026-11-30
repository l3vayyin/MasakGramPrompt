package edu.utem.ftmk.server.handlers;

import edu.utem.ftmk.protocol.Request;
import edu.utem.ftmk.protocol.Response;
import edu.utem.ftmk.server.JobManager;
import edu.utem.ftmk.server.JobManager.TaskSpec;
import edu.utem.ftmk.server.RequestHandler;

import java.util.ArrayList;
import java.util.List;

/**
 * RunSelectedHandler handles the "RUN_SELECTED" action - this matches
 * the project specification exactly: for a single execution, the user
 * selects ONE transcript/reel, ONE LLM model, and ONE OR MORE prompt
 * techniques.
 *
 * Each selected technique is run as a SEPARATE CONCURRENT TASK via
 * JobManager (one thread per technique, up to 4 at once since there are
 * only 4 techniques). The handler returns immediately with a jobId;
 * the dashboard then polls GET_JOB_STATUS to watch each technique's
 * status move from pending -> running -> completed in real time.
 *
 * Example request:
 *   {
 *     "action": "RUN_SELECTED",
 *     "params": {
 *       "transcriptId": "1",
 *       "modelTag": "llama3.1:8b",
 *       "techniques": "zero-shot,chain-of-thought"
 *     }
 *   }
 *
 * Example response:
 *   { "status":"OK", "message":"Job started", "data": { "jobId": "..." } }
 */
public class RunSelectedHandler implements RequestHandler {

    private final JobManager jobManager;

    public RunSelectedHandler(JobManager jobManager) {
        this.jobManager = jobManager;
    }

    @Override
    public Response handle(Request request) {
        String transcriptIdStr = request.getParam("transcriptId");
        String modelTag = request.getParam("modelTag");
        String techniquesParam = request.getParam("techniques"); // comma-separated

        if (transcriptIdStr == null || modelTag == null || techniquesParam == null
                || techniquesParam.isBlank()) {
            return Response.error("Missing required parameters: transcriptId, modelTag, techniques "
                    + "(comma-separated, e.g. 'zero-shot,few-shot')");
        }

        int transcriptId;
        try {
            transcriptId = Integer.parseInt(transcriptIdStr.trim());
        } catch (NumberFormatException e) {
            return Response.error("transcriptId must be an integer");
        }

        String[] techniqueNames = techniquesParam.split(",");
        List<TaskSpec> tasks = new ArrayList<>();
        for (String name : techniqueNames) {
            String trimmed = name.trim();
            if (!trimmed.isEmpty()) {
                tasks.add(new TaskSpec(transcriptId, modelTag, trimmed));
            }
        }

        if (tasks.isEmpty()) {
            return Response.error("No valid techniques were specified");
        }

        // One thread per selected technique (max 4, since there are only
        // 4 techniques) - they all run concurrently against the same
        // transcript and model.
        String jobId = jobManager.submitJob(tasks, tasks.size());

        return Response.ok("Job started: " + tasks.size() + " technique(s) running concurrently")
                .addData("jobId", jobId)
                .addData("taskCount", String.valueOf(tasks.size()));
    }
}