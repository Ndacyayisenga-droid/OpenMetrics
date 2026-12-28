-- Billing through Stripe (docs/ARCHITECTURE.md section 11.3; C6). Payment data stays at Stripe: these tables hold
-- Stripe's identifiers, the subscription state Stripe last reported, and the ids of the webhook events handled.
--
-- billing_customers: the Stripe customer of an organization, created when an owner first opens checkout.
-- trial_used: the organization had a trial, so checkout offers no further one.
--
-- billing_subscriptions: the state of the organization's Stripe subscription, as fetched from Stripe after each
-- webhook event (so events arriving out of order or twice cannot leave an older state). The plan the organization is
-- on is kept by the plans module (subscriptions); the billing module changes it from this state.
--
-- stripe_events: the webhook events handled, each once (a replayed event changes nothing). Deleted after
-- openmetrics.billing.event-retention by the worker; Stripe retries an event for at most three days.
--
-- Data lifecycle (section 9): customers and subscriptions go with their organization; no personal data is stored
-- (Stripe collects the billing details).

CREATE TABLE billing_customers (
    organization_id    uuid        PRIMARY KEY REFERENCES organizations (id) ON DELETE CASCADE,
    stripe_customer_id varchar(255) NOT NULL UNIQUE,
    trial_used         boolean     NOT NULL DEFAULT false,
    created_at         timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE billing_subscriptions (
    organization_id        uuid         PRIMARY KEY REFERENCES organizations (id) ON DELETE CASCADE,
    stripe_subscription_id varchar(255) NOT NULL UNIQUE,
    -- Stripe's status: trialing, active, past_due, unpaid, canceled, incomplete, incomplete_expired or paused.
    status                 varchar(40)  NOT NULL,
    stripe_price_id        varchar(255),
    trial_ends_at          timestamptz,
    current_period_ends_at timestamptz,
    cancel_at_period_end   boolean      NOT NULL DEFAULT false,
    updated_at             timestamptz  NOT NULL DEFAULT now()
);

CREATE TABLE stripe_events (
    id          varchar(255) PRIMARY KEY,
    type        varchar(100) NOT NULL,
    received_at timestamptz  NOT NULL DEFAULT now()
);

CREATE INDEX stripe_events_received_idx ON stripe_events (received_at);
