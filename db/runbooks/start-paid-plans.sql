-- Starts paid plans ([ADR 022](../../docs/adr/022-plans-limits-and-prices.md), #382): Free becomes the plan new
-- organizations get, and the plan an organization returns to when its paid subscription ends. Organizations already
-- on early access keep it; they move to Free with db/runbooks/end-early-access.sql once their notice has run out.
-- Run it once, in one transaction, on the day the Stripe prices are live (docs/production.md, "Billing"):
--
--   psql "$DATABASE_URL" -1 -f db/runbooks/start-paid-plans.sql
\set ON_ERROR_STOP on

UPDATE plans SET is_default = false WHERE is_default AND id <> 'free';
UPDATE plans SET is_default = true WHERE id = 'free';

SELECT 'default plan', id FROM plans WHERE is_default;
