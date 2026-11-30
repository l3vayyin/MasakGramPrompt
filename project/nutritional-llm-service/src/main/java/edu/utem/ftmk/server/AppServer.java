package edu.utem.ftmk.server;

import edu.utem.ftmk.db.ExperimentRepository;
import edu.utem.ftmk.llm.LLMService;
import edu.utem.ftmk.server.handlers.ExportCsvHandler;
import edu.utem.ftmk.server.handlers.FlagAllHallucinationsHandler;
import edu.utem.ftmk.server.handlers.GetExperimentCountHandler;
import edu.utem.ftmk.server.handlers.GetFactSheetHandler;
import edu.utem.ftmk.server.handlers.GetGroundTruthHandler;

import edu.utem.ftmk.server.handlers.GetJobStatusHandler;
import edu.utem.ftmk.server.handlers.GetTranscriptPreviewHandler;
import edu.utem.ftmk.server.handlers.ListTranscriptsHandler;
import edu.utem.ftmk.server.handlers.PingHandler;
import edu.utem.ftmk.server.handlers.StartBatchHandler;

import java.io.IOException;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.HashMap;
import java.util.Map;

/**
 * AppServer is the main entry point for the "Application Logic" component
 * of MasakGramPrompt.
 *
 * Architecture:
 *   [DashboardGUI] --TCP socket--> [AppServer/ClientHandler] --> [JobManager: thread pool]
 *                                                                      |
 *                                                          each task --> [ExperimentRunner]
 *                                                                          --> [LLMService -> Ollama]
 *                                                                          --> [ExperimentRepository -> MySQL]
 *
 * Available actions (see server/handlers/):
 *   PING                       - connectivity test
 *   LIST_TRANSCRIPTS           - list transcripts in the database
 *   START_BATCH                - bulk: run all transcripts x ONE model x 1+ techniques (spec 5.2.a)
 *   GET_JOB_STATUS             - poll live progress of a running batch job
 *   GET_TRANSCRIPT_PREVIEW     - fetch raw transcript text for preview (spec 5.3.b)
 *   IMPORT_GROUND_TRUTH        - bulk-import human-annotated ground truth from CSV (spec 5.4.a)
 *   GET_GROUND_TRUTH           - load existing ground truth for a transcript (spec 5.4.a/b)
 *   GET_FACT_SHEET             - load fact sheet data for a result (spec 5.4)
 *   EXPORT_CSV                 - run one of the ten metric export queries (spec 5.5)
 *   FLAG_ALL_HALLUCINATIONS    - backfill is_hallucinated for all existing results (Change 3)
 *   GET_EXPERIMENT_COUNT       - total experiments currently stored in the database
 */

public class AppServer {

    public static final int PORT = 5000;

    public static void main(String[] args) {
        try {
            int recovered = new ExperimentRepository().resetOrphanedRunningExperiments();
            if (recovered > 0) {
                System.out.println("Recovered " + recovered
                        + " orphaned 'running' experiment(s) -> marked 'failed'.");
            }
        } catch (Exception e) {
            System.out.println("Warning: could not check for orphaned experiments: " + e.getMessage());
        }

        Map<String, RequestHandler> handlers = buildHandlers();
        System.out.println("Registered actions: " + handlers.keySet());

        try (ServerSocket serverSocket = new ServerSocket(PORT)) {
            System.out.println("AppServer listening on port " + PORT + "...");
            while (true) {
                Socket clientSocket = serverSocket.accept();
                Thread clientThread = new Thread(new ClientHandler(clientSocket, handlers));
                clientThread.start();
            }
        } catch (IOException e) {
            System.out.println("Failed to start server on port " + PORT + ": " + e.getMessage());
        }
    }

    private static Map<String, RequestHandler> buildHandlers() {
        LLMService llmService = new LLMService();
        ExperimentRunner experimentRunner = new ExperimentRunner(llmService);
        JobManager jobManager = new JobManager(experimentRunner);

        Map<String, RequestHandler> handlers = new HashMap<>();
        handlers.put("PING", new PingHandler());
        handlers.put("LIST_TRANSCRIPTS", new ListTranscriptsHandler());
        // ✅ Change 1: RUN_SELECTED removed (Reel Analysis tab removed per lecturer feedback)
        handlers.put("START_BATCH", new StartBatchHandler(jobManager));
        handlers.put("GET_JOB_STATUS", new GetJobStatusHandler(jobManager));
        handlers.put("GET_TRANSCRIPT_PREVIEW", new GetTranscriptPreviewHandler());
        handlers.put("GET_GROUND_TRUTH", new GetGroundTruthHandler());
        handlers.put("GET_FACT_SHEET", new GetFactSheetHandler());
        handlers.put("GET_EXPERIMENT_COUNT", new GetExperimentCountHandler());

        handlers.put("EXPORT_CSV", new ExportCsvHandler());
        // ✅ Change 3: backfill hallucination flags for all existing results
        handlers.put("FLAG_ALL_HALLUCINATIONS", new FlagAllHallucinationsHandler());

        return handlers;
    }
}