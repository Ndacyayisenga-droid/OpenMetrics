-- The euro reference rates of the European Central Bank (docs/ARCHITECTURE.md section 8.5): per date and currency,
-- how many units of the currency one euro buys. Revenue reports convert each amount at the rate of its event's local
-- date, or of the last earlier date with rates (weekends and holidays have none), with an ASOF JOIN.
--
-- Written only by the job `fx-rates` (stats FxRates), which loads the ECB's files: the last 90 days on every run, the
-- whole history when the table is empty. A rate loaded again replaces the earlier one (ReplacingMergeTree by
-- loaded_at); queries take the latest with argMax, so a correction applies before the parts are merged.
--
-- Not a ClickHouse dictionary, as section 8.5 first planned: a dictionary over a ClickHouse table needs the
-- credentials of a database user in its definition, and the table is small (about 30 currencies per working day).
--
-- Data lifecycle (section 9): public reference data without personal or customer data, kept without a TTL (reports
-- of old days need their rates). Not site data, so not part of deletions. Backed up with the database.

CREATE TABLE IF NOT EXISTS fx_rates
(
    -- The ECB's reference date.
    date      Date,
    -- ISO 4217 code; never EUR, whose rate is 1.
    currency  LowCardinality(String),
    -- Units of the currency per euro.
    rate      Decimal(18, 6),
    loaded_at DateTime64(3, 'UTC')
)
ENGINE = ReplacingMergeTree(loaded_at)
ORDER BY (currency, date);
