package edu.utem.ftmk.model;

import java.util.List;

/**
 * JobSummary is a serializable snapshot of one Job's progress, sent to
 * the dashboard in response to a GET_JOB_STATUS request.
 *
 * A "Job" is a group of one or more experiment tasks started together -
 * either:
 *   - a single reel run with 1-4 selected techniques (RUN_SELECTED), or
 *   - a full batch run across many/all transcripts (START_BATCH)
 *
 * The dashboard polls GET_JOB_STATUS periodically (e.g. every 2 seconds)
 * while a job is in progress, using this object to update its progress
 * bar, status table, and live log.
 */
public class JobSummary {

    public String jobId;
    public int totalTasks;
    public int completedTasks;   // terminal tasks: COMPLETED + FAILED
    public int succeededTasks;
    public int failedTasks;
    public boolean finished;
    public long startedAtEpochMillis;
    public List<TaskStatus> tasks;

    public JobSummary() {
    }
}