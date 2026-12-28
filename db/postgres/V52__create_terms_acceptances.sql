-- Which version of the terms of service each user accepted, and when (issue #401; docs/legal/README.md). The current
-- version is configuration (openmetrics.terms.version); a user without a row for it is asked to accept it, and the
-- organization's operations answer 403 terms_not_accepted until they do. A new version asks everyone again, and the
-- rows of earlier versions stay as the record of what was accepted when.
--
-- The rows go with the account (ON DELETE CASCADE): once an account is deleted, there is no contract left to prove.

CREATE TABLE terms_acceptances (
    user_id     uuid        NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    version     varchar(40) NOT NULL,
    accepted_at timestamptz NOT NULL DEFAULT now(),
    PRIMARY KEY (user_id, version),
    CONSTRAINT terms_acceptances_version_check CHECK (length(version) > 0)
);
