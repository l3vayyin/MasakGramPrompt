package edu.utem.ftmk.model;

/**
 * TaskStatus tracks the live state of ONE experiment task (one
 * transcript x model x technique combination) within a Job.
 *
 * Instances are mutated by background worker threads as the task
 * progresses (PENDING -> RUNNING -> COMPLETED/FAILED) and read by the
 * GET_JOB_STATUS handler to report real-time progress to the dashboard.
 *
 * Thread-safety note: fields are written by exactly one worker thread
 * per task (each task only ever runs once, on one thread), and read by
 * other threads (the handler thread responding to GET_JOB_STATUS).
 * Marking fields 'volatile' ensures status changes become visible to
 * other threads promptly without needing heavier synchronization.
 */
public class TaskStatus {

    public final int transcriptId;
    public final String modelTag;
    public final String techniqueName;

    public volatile TaskState state = TaskState.PENDING;
    public volatile Integer experimentId;
    public volatile Integer resultId;
    public volatile Boolean jsonValid;
    public volatile String recipeName;
    public volatile Double totalCalories;
    public volatile String errorMessage;
    public volatile String fullResultJson; // populated when state=COMPLETED; lets the
                                            // dashboard show the full ingredient
                                            // breakdown on demand without a 2nd request

    public TaskStatus(int transcriptId, String modelTag, String techniqueName) {
        this.transcriptId = transcriptId;
        this.modelTag = modelTag;
        this.techniqueName = techniqueName;
    }
}