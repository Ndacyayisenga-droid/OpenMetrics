# db

Flyway migrations:

- `postgres/`: PostgreSQL (transactional data)
- `clickhouse/`: ClickHouse (analytics data)

Schema changes follow the expand → migrate → contract pattern. See [docs/ARCHITECTURE.md](../docs/ARCHITECTURE.md), section 8.
