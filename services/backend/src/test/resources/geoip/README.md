# GeoIP test database

`GeoIP2-Country-Test.mmdb` is MaxMind's country test database from
[github.com/maxmind/MaxMind-DB](https://github.com/maxmind/MaxMind-DB/blob/a8e055abd49b91043f32f2494c39ebfbf0b54d08/test-data/GeoIP2-Country-Test.mmdb)
(commit `a8e055abd49b91043f32f2494c39ebfbf0b54d08`), licensed under the Apache License 2.0 or the MIT License.
It has the same layout as DB-IP IP to Country Lite (`country.iso_code`), which the backend uses in production.
The networks it contains are listed in that repository's `source-data/GeoIP2-Country-Test.json`.

SHA-256: `fc12d6470b35b70bd3e4534dd433d3e262a6c73f7682f85c344e832d4190f02b`

`OpenMetrics-City-Test.mmdb` is a city-level database with the layout of DB-IP City Lite, for the networks of the test visitors. It is written by `com.openmetrics.ingest.TestCityDatabase`, which lists its networks; `TestCityDatabaseTests` fails when the file is not what that class writes.
