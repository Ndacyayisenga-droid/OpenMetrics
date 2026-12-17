-- Which local dates a ClickHouse rollup holds (docs/ARCHITECTURE.md section 8.4): one row per rollup with the
-- first and last built date. The job advances it after each day it built; stats queries read the days in this
-- range from the rollup and every other day from the raw events, so a day is never read from the rollup before
-- it is complete. The range is contiguous: the job builds forward from the day after the last one.
--
-- Data lifecycle (section 9): dates only, no customer data; kept while the rollup exists. Backed up with the rest
-- of the database.

CREATE TABLE rollup_progress (
    rollup        varchar(64) PRIMARY KEY,
    built_from    date        NOT NULL,
    built_through date        NOT NULL,
    updated_at    timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT rollup_progress_range_check CHECK (built_through >= built_from)
);
