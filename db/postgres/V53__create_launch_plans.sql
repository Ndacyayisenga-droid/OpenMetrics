-- The plans Open Metrics sells once paid plans start ([ADR 022](../../docs/adr/022-plans-limits-and-prices.md),
-- issue #382). Prices are not stored here: they are Stripe's (OPENMETRICS_BILLING_PRICES maps each plan to its
-- Stripe price), and the website lists them (apps/website/src/lib/launch-plans.ts, checked against this file).
--
-- Early access stays the default plan until the owner starts paid plans with db/runbooks/start-paid-plans.sql,
-- which makes Free the default and moves early-access organizations to it after their notice period.
--
-- Allowances are per calendar month. `non_production_events` is a tenth of `events` (decision 8: other
-- environments are counted separately, with a smaller allowance). Null means no limit.

INSERT INTO plans (id, name) VALUES
    ('free', 'Free'),
    ('starter', 'Starter'),
    ('team', 'Team'),
    ('business', 'Business');

INSERT INTO entitlements (plan_id, feature, quantity) VALUES
    ('free', 'events', 10000),
    ('free', 'non_production_events', 1000),
    ('free', 'team_members', 2),
    ('free', 'api_keys', 2),
    ('free', 'shared_links', 1),

    ('starter', 'events', 100000),
    ('starter', 'non_production_events', 10000),
    ('starter', 'team_members', 5),
    ('starter', 'api_keys', 5),
    ('starter', 'shared_links', 10),

    ('team', 'events', 1000000),
    ('team', 'non_production_events', 100000),
    ('team', 'team_members', 20),
    ('team', 'api_keys', 20),
    ('team', 'shared_links', 50),
    ('team', 'require_mfa', NULL),

    ('business', 'events', 5000000),
    ('business', 'non_production_events', 500000),
    ('business', 'team_members', NULL),
    ('business', 'api_keys', 50),
    ('business', 'shared_links', NULL),
    ('business', 'require_mfa', NULL);
