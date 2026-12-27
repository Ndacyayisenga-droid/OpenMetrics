-- The job runner (Phase 4, #335; ADR 021): background jobs that need retries and a visible history, such as
-- exports, imports and granular deletions. A worker claims due jobs with FOR UPDATE SKIP LOCKED and holds each for a
-- lease that it renews while the job runs; a job whose lease runs out (its instance stopped) is claimed again.
CREATE TABLE jobs (
    id           uuid PRIMARY KEY,
    -- The handler that runs the job, for example 'export'.
    type         text NOT NULL CHECK (type ~ '^[a-z][a-z0-9-]{0,62}$'),
    -- The job's input, read by its handler. No personal data beyond what the job needs.
    payload      jsonb NOT NULL DEFAULT '{}',
    -- Enqueueing a key that is already taken returns the existing job, so a job is enqueued at most once.
    key          text UNIQUE CHECK (length(key) BETWEEN 1 AND 200),
    status       text NOT NULL DEFAULT 'queued'
                 CHECK (status IN ('queued', 'running', 'succeeded', 'failed', 'cancelled')),
    attempts     integer NOT NULL DEFAULT 0 CHECK (attempts >= 0),
    max_attempts integer NOT NULL CHECK (max_attempts BETWEEN 1 AND 100),
    -- When a queued job is due: on enqueue, or later for a retry.
    run_at       timestamptz NOT NULL DEFAULT now(),
    -- The claim of a running job: a random token per claim, and when the claim lapses unless it is renewed.
    locked_by    text,
    locked_until timestamptz,
    -- The class of the last exception, never its message (which could hold personal data); error tracking has more.
    last_error   text,
    created_at   timestamptz NOT NULL DEFAULT now(),
    started_at   timestamptz,
    finished_at  timestamptz,
    CHECK ((status = 'running') = (locked_by IS NOT NULL AND locked_until IS NOT NULL)),
    CHECK ((status IN ('succeeded', 'failed', 'cancelled')) = (finished_at IS NOT NULL))
);

CREATE INDEX jobs_due ON jobs (type, run_at) WHERE status = 'queued';
CREATE INDEX jobs_running ON jobs (locked_until) WHERE status = 'running';
CREATE INDEX jobs_finished ON jobs (finished_at) WHERE status IN ('succeeded', 'failed', 'cancelled');
