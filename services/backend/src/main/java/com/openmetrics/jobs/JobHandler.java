package com.openmetrics.jobs;

/**
 * Runs the jobs of one type. Implementations are beans of the module that owns the work; the worker runs each job
 * with the handler of its type, and only claims jobs of types it has a handler for.
 *
 * <p>A job can run more than once: after a failure (a retry) and after its instance stopped during a run (its claim
 * lapses and another worker claims it). So a handler must be idempotent: running it again after a partial run must
 * give the same result.
 */
public interface JobHandler {

    /**
     * Returns the type of the jobs this handler runs: lower-case letters, digits and hyphens, starting with a letter,
     * at most 63 characters, and unique among the handlers.
     *
     * @return the type, for example {@code export}
     */
    String type();

    /**
     * Runs one attempt of a job. Returning normally completes the job; an exception fails the attempt, and the job is
     * retried later unless it was the last attempt.
     *
     * @param job the attempt
     * @throws Exception if the attempt failed
     */
    void handle(Job job) throws Exception;
}
