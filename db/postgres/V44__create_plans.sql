-- Plans, their entitlements and each organization's subscriptions (docs/ARCHITECTURE.md sections 11.3 and 18;
-- C6, C7). Read only by the plans module's Entitlements service: every feature gate and allowance goes through it.
--
-- A plan maps features to entitlements. A row in `entitlements` means the plan includes the feature; its
-- `quantity` is the limit (events per billing period, members, API keys, shared links per site), or null for no
-- limit or a feature without a number. A feature without a row is not included.
--
-- `subscriptions` records which plan an organization is on, day by day: `starts_on` is the first UTC day,
-- `ends_on` the first day after it (null while it is in force). Stripe is not involved yet (#390). Every
-- organization gets the default plan when it is created (trigger below); existing ones get early access.
--
-- Data lifecycle (section 9): plans and entitlements are configuration. Subscriptions go with their
-- organization; the usage periods billed from them are kept (usage_periods).

CREATE TABLE plans (
    id         varchar(40)  PRIMARY KEY CHECK (id ~ '^[a-z][a-z0-9_]{0,39}$'),
    name       varchar(100) NOT NULL CHECK (name <> ''),
    -- The plan new organizations get; at most one.
    is_default boolean      NOT NULL DEFAULT false,
    created_at timestamptz  NOT NULL DEFAULT now()
);

CREATE UNIQUE INDEX plans_one_default_idx ON plans (is_default) WHERE is_default;

CREATE TABLE entitlements (
    plan_id  varchar(40) NOT NULL REFERENCES plans (id) ON DELETE CASCADE,
    feature  varchar(40) NOT NULL CHECK (feature ~ '^[a-z][a-z0-9_]{0,39}$'),
    quantity bigint      CHECK (quantity >= 0),
    PRIMARY KEY (plan_id, feature)
);

CREATE TABLE subscriptions (
    id              uuid        PRIMARY KEY DEFAULT uuidv7(),
    organization_id uuid        NOT NULL REFERENCES organizations (id) ON DELETE CASCADE,
    plan_id         varchar(40) NOT NULL REFERENCES plans (id),
    starts_on       date        NOT NULL,
    ends_on         date,
    created_at      timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT subscriptions_dates_check CHECK (ends_on IS NULL OR ends_on > starts_on)
);

-- One subscription in force per organization.
CREATE UNIQUE INDEX subscriptions_one_current_idx ON subscriptions (organization_id) WHERE ends_on IS NULL;

CREATE INDEX subscriptions_organization_idx ON subscriptions (organization_id, starts_on);

-- Early access: what Open Metrics offers before plans and prices are decided (#382). The limits are the ones that
-- applied before plans existed; events have no allowance.
INSERT INTO plans (id, name, is_default) VALUES ('early_access', 'Early access', true);

INSERT INTO entitlements (plan_id, feature, quantity) VALUES
    ('early_access', 'events', NULL),
    ('early_access', 'non_production_events', NULL),
    ('early_access', 'team_members', 500),
    ('early_access', 'api_keys', 50),
    ('early_access', 'shared_links', 50),
    ('early_access', 'require_mfa', NULL);

INSERT INTO subscriptions (organization_id, plan_id, starts_on)
SELECT id, 'early_access', (created_at AT TIME ZONE 'UTC')::date FROM organizations;

CREATE FUNCTION subscriptions_default_plan() RETURNS trigger
    LANGUAGE plpgsql AS
$$
BEGIN
    INSERT INTO subscriptions (organization_id, plan_id, starts_on)
    SELECT NEW.id, p.id, (NEW.created_at AT TIME ZONE 'UTC')::date FROM plans p WHERE p.is_default;
    RETURN NULL;
END;
$$;

CREATE TRIGGER organizations_default_plan AFTER INSERT ON organizations
    FOR EACH ROW EXECUTE FUNCTION subscriptions_default_plan();
