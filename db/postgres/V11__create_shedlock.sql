-- Locks of the scheduled tasks (docs/ARCHITECTURE.md section 12; ADR 012): ShedLock's JDBC table, so that only one
-- backend instance runs a task at a time. A row per task name; lock_until bounds how long a crashed instance can
-- hold it. The times come from the database clock (usingDbTime), so instance clocks do not matter.
--
-- Data lifecycle (section 9): task names, times and the host name of the instance; no personal data. Rows are
-- reused, never deleted.

CREATE TABLE shedlock (
    name       varchar(64)  NOT NULL PRIMARY KEY,
    lock_until timestamptz  NOT NULL,
    locked_at  timestamptz  NOT NULL,
    locked_by  varchar(255) NOT NULL
);
