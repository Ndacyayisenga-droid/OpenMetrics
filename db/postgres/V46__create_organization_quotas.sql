-- Quota states (docs/ARCHITECTURE.md section 11.3; C7): soft limit -> notification -> grace period -> hard limit.
-- Written by the usage module's Quotas after each metering run, one row per organization and scope (production, or
-- every other environment), and read by ingest to refuse events at the hard limit with 429 quota_exceeded.
--
-- `normal`: below the soft limit (a share of the allowance) or no allowance. `soft`: at or above the soft limit, below
-- the allowance; the owners were notified. `grace`: at or above the allowance; events are still accepted until
-- grace_ends_at, and the owners were notified when it started. `hard`: still above the allowance when the grace
-- period ended; ingest refuses the scope's events until the period ends or the allowance is raised. A row belongs to
-- one billing period; a new period starts from `normal` again.
--
-- Data lifecycle (section 9): goes with its organization; holds counts and times only.

CREATE TABLE organization_quotas (
    organization_id  uuid        NOT NULL REFERENCES organizations (id) ON DELETE CASCADE,
    scope            varchar(20) NOT NULL CHECK (scope IN ('production', 'non_production')),
    period_starts_on date        NOT NULL,
    period_ends_on   date        NOT NULL,
    state            varchar(10) NOT NULL CHECK (state IN ('normal', 'soft', 'grace', 'hard')),
    -- Billable events of the scope in the period, and its allowance (null for no limit), when it was evaluated.
    events           bigint      NOT NULL CHECK (events >= 0),
    allowance        bigint      CHECK (allowance >= 0),
    soft_at          timestamptz,
    grace_started_at timestamptz,
    grace_ends_at    timestamptz,
    hard_at          timestamptz,
    updated_at       timestamptz NOT NULL DEFAULT now(),
    PRIMARY KEY (organization_id, scope),
    CONSTRAINT organization_quotas_period_check CHECK (period_ends_on >= period_starts_on),
    CONSTRAINT organization_quotas_grace_check CHECK (
        state NOT IN ('grace', 'hard') OR (grace_started_at IS NOT NULL AND grace_ends_at IS NOT NULL)),
    CONSTRAINT organization_quotas_hard_check CHECK (state <> 'hard' OR hard_at IS NOT NULL)
);

-- Ingest looks up the refused scopes.
CREATE INDEX organization_quotas_hard_idx ON organization_quotas (organization_id) WHERE state = 'hard';
