-- Addresses that get no more email (issue #400; docs/production.md, "Email"): the email provider reported a hard
-- bounce, an invalid address, a block or a spam complaint for them (receiveEmailEvent). The email job drops a message
-- to a suppressed address instead of sending it, so that bad addresses do not hurt the sending domain's reputation.
--
-- Only a hash of the address is kept: SHA-256 of the address in lower case without surrounding spaces, as hex. It
-- answers "is this address suppressed?" and nothing else, and it stays after an account is deleted, because sending to
-- an address that complained must not start again (Article 6(1)(f) GDPR, docs/legal/privacy-assessment.md). Lifting a
-- suppression is a DELETE by that hash (docs/runbooks.md).

CREATE TABLE email_suppressions (
    address_hash char(64)    PRIMARY KEY,
    reason       varchar(20) NOT NULL,
    created_at   timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT email_suppressions_reason_check CHECK (reason IN ('hard_bounce', 'invalid_email', 'blocked', 'spam')),
    CONSTRAINT email_suppressions_hash_check CHECK (address_hash ~ '^[0-9a-f]{64}$')
);
