package edu.utem.ftmk.server;

import edu.utem.ftmk.model.ExperimentRunResult;
import edu.utem.ftmk.model.JobSummary;
import edu.utem.ftmk.model.TaskState;
import edu.utem.ftmk.model.TaskStatus;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * JobManager is the THREAD POOL ORCHESTRATOR for running multiple
 * experiment tasks concurrently.
 *
 * This is the class that satisfies the project's multithreading needs:
 * given a list of tasks (transcriptId x modelTag x techniqueName
 * combinations), it submits each one to a fixed-size thread pool
 * (java.util.concurrent.ExecutorService) so several LLM calls can be
 * in flight at the same time, instead of running strictly one after
 * another.
 *
 * It also tracks live progress for each task (PENDING -> RUNNING ->
 * COMPLETED/FAILED) so the dashboard can poll GET_JOB_STATUS and show
 * real-time status, as required by the project specification.
 *
 * Design note (OOP - encapsulation): callers (the RUN_SELECTED and
 * START_BATCH handlers) never touch ExecutorService or TaskStatus
 * directly - they just call submitJob(...) and getStatus(jobId).
 *
 * Note on concurrency vs. speed: increasing the thread pool size lets
 * more requests be IN FLIGHT at once, but if your machine only has one
 * Ollama instance doing CPU inference, the actual LLM computations may
 * still serialize at the hardware level - Ollama can only use the CPU
 * cores it has. Multithreading here demonstrably satisfies the
 * concurrent-execution / real-time-status requirement and DOES help
 * when tasks spend time waiting on I/O (database, file reads), but it
 * is not a guarantee of N-times-faster LLM inference on limited
 * hardware. Keep the thread pool size modest (2-4) on a single laptop.
 */
public class JobManager {

    /** One Job groups together all the tasks started in a single
     *  RUN_SELECTED or START_BATCH request. */
    private static class Job {
        final String jobId;
        final List<TaskStatus> tasks = new CopyOnWriteArrayList<>();
        final AtomicInteger completedCount = new AtomicInteger(0);
        final AtomicInteger succeededCount = new AtomicInteger(0);
        final AtomicInteger failedCount = new AtomicInteger(0);
        final long startedAtEpochMillis = System.currentTimeMillis();
        volatile boolean finished = false;

        Job(String jobId) {
            this.jobId = jobId;
        }
    }

    private final ExperimentRunner experimentRunner;

    /** All jobs ever started, keyed by jobId, so GET_JOB_STATUS can find
     *  them later. In a long-running server this map would eventually
     *  need cleanup of old jobs - out of scope for this project. */
    private final Map<String, Job> jobs = new ConcurrentHashMap<>();

    public JobManager(ExperimentRunner experimentRunner) {
        this.experimentRunner = experimentRunner;
    }

    /**
     * Simple value object describing one task to run, used as input to
     * submitJob(...).
     */
    public static class TaskSpec {
        public final int transcriptId;
        public final String modelTag;
        public final String techniqueName;

        public TaskSpec(int transcriptId, String modelTag, String techniqueName) {
            this.transcriptId = transcriptId;
            this.modelTag = modelTag;
            this.techniqueName = techniqueName;
        }
    }

    /**
     * Starts a new job: submits every task in the list to a thread pool
     * of the given size, and returns immediately with a jobId the caller
     * can use to poll progress via getStatus(jobId).
     *
     * @param taskSpecs  the tasks to run (one per transcript/model/technique combination)
     * @param threadPoolSize how many tasks may run concurrently (keep modest, e.g. 2-4,
     *                       on a single CPU-only machine)
     * @return the generated jobId
     */
    public String submitJob(List<TaskSpec> taskSpecs, int threadPoolSize) {
        String jobId = UUID.randomUUID().toString();
        Job job = new Job(jobId);
        jobs.put(jobId, job);

        // Pre-create a TaskStatus (state=PENDING) for every task up front,
        // so GET_JOB_STATUS immediately shows the full list even before
        // any worker thread has picked up the first one.
        for (TaskSpec spec : taskSpecs) {
            job.tasks.add(new TaskStatus(spec.transcriptId, spec.modelTag, spec.techniqueName));
        }

        // The actual thread pool that runs the experiments concurrently.
        ExecutorService executor = Executors.newFixedThreadPool(Math.max(1, threadPoolSize));

        for (int i = 0; i < taskSpecs.size(); i++) {
            TaskSpec spec = taskSpecs.get(i);
            TaskStatus status = job.tasks.get(i);

            executor.submit(() -> runOneTask(job, status, spec));
        }

        // No more tasks will be submitted to this executor - it will
        // shut down automatically once all submitted tasks finish.
        executor.shutdown();

        // A lightweight watcher thread marks the job "finished" once
        // every task has completed, without blocking the caller
        // (submitJob returns immediately so the handler can reply to
        // the dashboard right away with the jobId).
        Thread watcher = new Thread(() -> {
            try {
                executor.awaitTermination(24, java.util.concurrent.TimeUnit.HOURS);
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
            }
            job.finished = true;
        }, "job-watcher-" + jobId);
        watcher.setDaemon(true);
        watcher.start();

        return jobId;
    }

    /**
     * Executed on a worker thread from the pool: runs one experiment
     * task and updates its TaskStatus as it progresses.
     */
    private void runOneTask(Job job, TaskStatus status, TaskSpec spec) {
        status.state = TaskState.RUNNING;
        try {
            ExperimentRunResult result = experimentRunner.run(
                    spec.transcriptId, spec.modelTag, spec.techniqueName);

            status.experimentId = result.experimentId;
            status.resultId = result.resultId;
            status.jsonValid = result.jsonValid;
            status.recipeName = result.recipeName;
            status.totalCalories = result.totalCalories;
            status.errorMessage = result.errorMessage;
            status.fullResultJson = result.fullResultJson; // needed for the
                                                             // double-click ingredient
                                                             // details dialog - was
                                                             // missing, causing every
                                                             // completed task to show
                                                             // "No details available yet"

            if (result.success) {
                status.state = TaskState.COMPLETED;
                job.succeededCount.incrementAndGet();
            } else {
                status.state = TaskState.FAILED;
                job.failedCount.incrementAndGet();
            }
        } catch (Exception e) {
            // Safety net: a worker thread must never die silently -
            // any unexpected exception still marks the task FAILED.
            status.state = TaskState.FAILED;
            status.errorMessage = "Worker thread error: " + e.getMessage();
            job.failedCount.incrementAndGet();
        } finally {
            job.completedCount.incrementAndGet();
        }
    }

    /**
     * Returns a snapshot of the given job's current progress, or null
     * if no job with that ID exists.
     */
    public JobSummary getStatus(String jobId) {
        Job job = jobs.get(jobId);
        if (job == null) {
            return null;
        }

        JobSummary summary = new JobSummary();
        summary.jobId = job.jobId;
        summary.totalTasks = job.tasks.size();
        summary.completedTasks = job.completedCount.get();
        summary.succeededTasks = job.succeededCount.get();
        summary.failedTasks = job.failedCount.get();
        summary.finished = job.finished;
        summary.startedAtEpochMillis = job.startedAtEpochMillis;
        summary.tasks = job.tasks; // CopyOnWriteArrayList - safe to read while others write
        return summary;
    }
}