package edu.utem.ftmk.server.handlers;

import edu.utem.ftmk.db.ExperimentRepository;
import edu.utem.ftmk.model.TranscriptInfo;
import edu.utem.ftmk.protocol.Request;
import edu.utem.ftmk.protocol.Response;
import edu.utem.ftmk.server.JobManager;
import edu.utem.ftmk.server.JobManager.TaskSpec;
import edu.utem.ftmk.server.RequestHandler;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * StartBatchHandler handles the "START_BATCH" action - runs ALL
 * transcripts currently in the database against ONE model and one or
 * more techniques in a single execution (spec 5.2.a).
 *
 * Thread count is decided internally by the system (Change 2 — lecturer
 * feedback: user should only select model and technique, nothing else).
 */
public class StartBatchHandler implements RequestHandler {

    // ✅ Change 2: thread count decided by system, not user.
    // Set to 4 — safe default for a mid-range laptop with a dedicated GPU.
    private static final int THREAD_COUNT = 4;

    private static final String[] ALL_MODEL_TAGS = {
            "llama3.2:3b", "phi4-mini", "qwen2.5:3b",
            "aisingapore/Gemma-SEA-LION-v4-4B-VL", "medgemma:4b"
    };
    private static final String[] ALL_TECHNIQUES = {
            "zero-shot", "few-shot", "chain-of-thought", "structured-output"
    };

    private final JobManager jobManager;
    private final ExperimentRepository repository = new ExperimentRepository();

    public StartBatchHandler(JobManager jobManager) {
        this.jobManager = jobManager;
    }

    @Override
    public Response handle(Request request) {
        String[] modelTags = parseListOrDefault(request.getParam("modelTags"), ALL_MODEL_TAGS);
        String[] techniques = parseListOrDefault(request.getParam("techniques"), ALL_TECHNIQUES);

        List<TranscriptInfo> transcripts;
        try {
            transcripts = repository.listTranscripts();
        } catch (Exception e) {
            return Response.error("Could not load transcripts: " + e.getMessage());
        }

        if (transcripts.isEmpty()) {
            return Response.error("No transcripts found in the database yet");
        }

        // Build the full cross product: every transcript x every selected
        // model x every selected technique.
        List<TaskSpec> tasks = new ArrayList<>();
        for (TranscriptInfo t : transcripts) {
            for (String model : modelTags) {
                for (String technique : techniques) {
                    tasks.add(new TaskSpec(t.transcriptId, model, technique));
                }
            }
        }

        String jobId = jobManager.submitJob(tasks, THREAD_COUNT);

        return Response.ok("Batch started: " + tasks.size() + " total experiment(s) queued "
                        + "across " + transcripts.size() + " transcript(s), running "
                        + THREAD_COUNT + " at a time")
                .addData("jobId", jobId)
                .addData("taskCount", String.valueOf(tasks.size()))
                .addData("transcriptCount", String.valueOf(transcripts.size()));
    }

    private String[] parseListOrDefault(String value, String[] defaultValue) {
        if (value == null || value.isBlank()) {
            return defaultValue;
        }
        return Arrays.stream(value.split(","))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .toArray(String[]::new);
    }
}