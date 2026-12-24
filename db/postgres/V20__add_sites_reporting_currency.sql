-- Revenue reporting (docs/ARCHITECTURE.md section 8.5): the currency a site's revenue is reported in. Amounts stay in
-- their original currency in ClickHouse and are converted when a report is made, so a change applies to past days
-- too. The allowed currencies (the euro and those of the ECB reference rates) are checked by the API, not here, so a
-- currency added to the list needs no migration.
--
-- Data lifecycle (section 9): a setting of the site, deleted with it.

ALTER TABLE sites ADD COLUMN reporting_currency char(3) NOT NULL DEFAULT 'EUR'
    CONSTRAINT sites_reporting_currency_check CHECK (reporting_currency ~ '^[A-Z]{3}$');
