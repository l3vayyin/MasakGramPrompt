package edu.utem.ftmk.model;

/**
 * TaskState represents the lifecycle status of one experiment task
 * (one transcript x model x technique combination) as it moves through
 * the system.
 *
 * This directly satisfies the project requirement that the dashboard
 * "must display the execution status of each selected model and
 * technique combination in real time, indicating whether the condition
 * is pending, running, or completed."
 */
public enum TaskState {
    PENDING,
    RUNNING,
    COMPLETED,
    FAILED
}