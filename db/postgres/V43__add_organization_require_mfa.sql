-- Organizations can require two-factor authentication (Phase 5, #387, C5): members without a second factor at the
-- identity provider are refused from the organization's operations until they set one up. Off by default.
ALTER TABLE organizations ADD COLUMN require_mfa boolean NOT NULL DEFAULT false;
