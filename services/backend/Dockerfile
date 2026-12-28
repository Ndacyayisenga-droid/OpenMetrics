# syntax=docker/dockerfile:1
#
# Backend image. Build from the repository root, because the API interfaces are generated from
# contracts/openapi.yaml and contracts/admin-openapi.yaml, and the Flyway migrations come from db/:
#   docker build -f services/backend/Dockerfile -t openmetrics-backend .
# Run in a role (all, app, ingest, worker; default all), with PostgreSQL and ClickHouse (the
# migrations run on startup); scripts/smoke-test.sh does this against deploy/docker-compose.yml:
#   docker run -p 8080:8080 -e OPENMETRICS_ROLE=all \
#     -e SPRING_DATASOURCE_URL=jdbc:postgresql://<host>:5432/openmetrics \
#     -e OPENMETRICS_CLICKHOUSE_URL=jdbc:clickhouse://<host>:8123/openmetrics openmetrics-backend

# --- Build: compile the executable jar and split it into layers. ---
FROM eclipse-temurin:25-jdk-noble@sha256:e1a6ad3d4280bd8c0e501c240b51c85534caf2322a2ae9156fc64ed263f3892f AS build
WORKDIR /workspace

# The Maven wrapper verifies the checksum of the .zip distribution, which needs unzip
# (without it, the wrapper falls back to the .tar.gz, whose checksum differs).
RUN apt-get update \
 && apt-get install -y --no-install-recommends unzip \
 && rm -rf /var/lib/apt/lists/*

# The same layout as the repository, so pom.xml finds ../../contracts and ../../db.
COPY contracts/openapi.yaml contracts/admin-openapi.yaml contracts/problem-details.schema.json contracts/
COPY db/postgres db/postgres
COPY db/clickhouse db/clickhouse
WORKDIR /workspace/services/backend
COPY services/backend/.mvn .mvn
COPY services/backend/mvnw services/backend/pom.xml ./
COPY services/backend/src src

# Tests run in CI (./mvnw verify), not in the image build. The cache mount keeps the
# Maven repository between builds.
RUN --mount=type=cache,target=/root/.m2 \
    ./mvnw -B -q package -DskipTests \
 && java -Djarmode=tools -jar target/backend.jar \
        extract --layers --launcher --destination /workspace/extracted

# --- GeoIP: the DB-IP country database, pinned by release and checksum (#50). ---
# DB-IP Country Lite, CC BY 4.0 (https://db-ip.com/db/lite.php): pages that show country data
# link to https://db-ip.com. A new release comes out each month: .github/workflows/geoip-update.yml opens a pull
# request that changes both arguments (the SHA-256 of the .mmdb.gz); by hand, `node tools/geoip-update.mjs`.
# `pnpm geoip:download` reads them here for local runs.
FROM eclipse-temurin:25-jre-alpine@sha256:69c2a26e9894016e274c880fa542956d005b3755f84db765145185e87405bd89 AS geoip
ARG DBIP_RELEASE=2026-12
ARG DBIP_SHA256=377db6bea7629904eace4bfc84291d1bf9008bc05c71a1b24af2ffa37b10c521
ADD --checksum=sha256:${DBIP_SHA256} \
    https://download.db-ip.com/free/dbip-country-lite-${DBIP_RELEASE}.mmdb.gz /geoip/dbip-country-lite.mmdb.gz
# ADD writes the file for root only; the application runs as an unprivileged user.
RUN gunzip /geoip/dbip-country-lite.mmdb.gz && chmod 0444 /geoip/dbip-country-lite.mmdb

# --- Runtime: a JRE only, running as an unprivileged user. ---
FROM eclipse-temurin:25-jre-alpine@sha256:69c2a26e9894016e274c880fa542956d005b3755f84db765145185e87405bd89

RUN addgroup -S openmetrics && adduser -S -G openmetrics openmetrics
WORKDIR /app

# Least to most frequently changing, so dependency layers are reused between builds.
COPY --from=build /workspace/extracted/dependencies/ ./
COPY --from=build /workspace/extracted/spring-boot-loader/ ./
COPY --from=build /workspace/extracted/snapshot-dependencies/ ./
COPY --from=build /workspace/extracted/application/ ./
COPY --from=geoip /geoip/dbip-country-lite.mmdb geoip/

USER openmetrics
ENV OPENMETRICS_ROLE=all \
    OPENMETRICS_INGEST_GEOIP_DATABASE=/app/geoip/dbip-country-lite.mmdb
EXPOSE 8080

HEALTHCHECK --interval=10s --timeout=3s --start-period=30s --retries=3 \
    CMD wget -qO- http://127.0.0.1:8080/actuator/health/liveness || exit 1

# Native access: the ClickHouse driver's LZ4 compression loads a native library.
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75", "--enable-native-access=ALL-UNNAMED", "org.springframework.boot.loader.launch.JarLauncher"]
