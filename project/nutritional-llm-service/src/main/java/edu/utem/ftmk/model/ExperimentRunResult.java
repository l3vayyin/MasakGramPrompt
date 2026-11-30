package edu.utem.ftmk.model;

/**
 * ExperimentRunResult is the outcome of running ONE experiment task
 * (one transcript x model x technique combination), returned by
 * ExperimentRunner.run(...).
 *
 * JobManager copies these fields onto the corresponding TaskStatus so
 * the dashboard can display them once the task finishes.
 */
public class ExperimentRunResult {

    public boolean success;
    public Integer experimentId;
    public Integer resultId;
    public boolean jsonValid;
    public String recipeName;
    public Double totalCalories;
    public String errorMessage;
    public String fullResultJson; // only set when success && jsonValid

    public static ExperimentRunResult failure(String errorMessage) {
        ExperimentRunResult r = new ExperimentRunResult();
        r.success = false;
        r.errorMessage = errorMessage;
        return r;
    }
}