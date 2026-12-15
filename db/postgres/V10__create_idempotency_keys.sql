-- Idempotency keys of Management API writes (contracts/openapi.yaml, "Idempotency"): a write repeated with
-- the same Idempotency-Key and the same request within 24 hours gets the first response again instead of
-- running twice. Keys are scoped to the user.
--
-- A row is claimed (state `running`, no response) before the request runs and completed with the
-- response afterwards. A request that fails with a server error releases its key, so it can be retried.
--
-- Data lifecycle (section 9): the stored response is what the user was shown; rows expire after 24 hours
-- (`expires_at`) and are deleted with the user (ON DELETE CASCADE). Expired rows of a user are removed
-- when that user sends the next keyed request.

CREATE TABLE idempotency_keys (
    user_id               uuid         NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    -- The header's rule in the contract: 1 to 255 visible ASCII characters.
    key                   varchar(255) NOT NULL CHECK (key ~ '^[\x21-\x7E]{1,255}$'),
    -- SHA-256 of method, path, query and body: the same key for another request is refused.
    request_hash          bytea        NOT NULL CHECK (octet_length(request_hash) = 32),
    state                 varchar(10)  NOT NULL DEFAULT 'running' CHECK (state IN ('running', 'completed')),
    response_status       smallint     CHECK (response_status BETWEEN 100 AND 599),
    response_content_type varchar(255),
    response_location     varchar(2048),
    response_body         bytea,
    created_at            timestamptz  NOT NULL DEFAULT now(),
    expires_at            timestamptz  NOT NULL DEFAULT now() + interval '24 hours',
    PRIMARY KEY (user_id, key),
    CONSTRAINT idempotency_keys_response_check CHECK ((state = 'completed') = (response_status IS NOT NULL))
);

CREATE INDEX idempotency_keys_expires_at_idx ON idempotency_keys (expires_at);
