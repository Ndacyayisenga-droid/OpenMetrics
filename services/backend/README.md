# backend

The OpenMetrics backend: one Spring Boot application (Java 25, Spring Boot 4) organized as a modular monolith. See [docs/ARCHITECTURE.md](../../docs/ARCHITECTURE.md), section 5.3.

It is a self-contained Maven project with its own wrapper (`mvnw`, Maven 3.10). The Spring Boot parent manages dependency and plugin versions; the build also writes a CycloneDX SBOM into the jar (`META-INF/sbom/application.cdx.json`).

## Build and run

Requires JDK 25 (see `.sdkmanrc` at the repository root). Run from `services/backend`:

```bash
./mvnw verify            # compile, test, build target/backend.jar
./mvnw spring-boot:run   # start on http://localhost:8080
curl http://localhost:8080/actuator/health
```

## Roles

The same application and image run in one of four roles, set with `openmetrics.role` (environment variable `OPENMETRICS_ROLE`):

| Role | Runs |
| --- | --- |
| `all` (default) | Every module in one process; the only role used in Phase 1 |
| `app` | The Management and Stats API for the dashboard |
| `ingest` | The tracking endpoint (`/t/v1`) only |
| `worker` | Background jobs only |

An unknown value stops the application at startup. The role is logged once the application is ready. Modules are switched on per role as they are added.

## Health

Only the health endpoint is exposed:

- `/actuator/health`: overall status (`UP` when the application is ready);
- `/actuator/health/liveness` and `/actuator/health/readiness`: probes for container orchestration.

## Container image

The multi-stage [`Dockerfile`](Dockerfile) builds the jar on a JDK image and runs it on a JRE (Alpine) image as an unprivileged user, with the jar split into layers so dependency layers are reused between builds. `.dockerignore` keeps the build context to the files the build needs.

```bash
docker build -t openmetrics-backend .
docker run -p 8080:8080 -e OPENMETRICS_ROLE=all openmetrics-backend
scripts/smoke-test.sh openmetrics-backend all   # waits for UP, as CI does
```

The image has a `HEALTHCHECK` on the liveness probe. Base images are pinned by digest.
