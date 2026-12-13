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

| Role | Runs | Modules |
| --- | --- | --- |
| `all` (default) | Every module in one process; the only role used in Phase 1 | all |
| `app` | The Management and Stats API for the dashboard | audit, identity, organizations, privacy, sites, stats, usage |
| `ingest` | The tracking endpoint (`/t/v1`) | ingest, plus sites (tracking keys) and privacy (salts) |
| `worker` | Background jobs (rollups, metering, retention, deletion) | audit, privacy, stats, usage |

An unknown value stops the application at startup. The role is logged once the application is ready.

Each module has one Spring configuration annotated with `@EnabledForRoles(...)`, which loads it (and, as the module grows, its beans) only in those roles. The mapping is a stub until the modules have content; `RoleWiringTests` pins it.

## Modules

The backend is a modular monolith (docs/ARCHITECTURE.md, section 5.3). Each module is a direct subpackage of `com.openelements.openmetrics` with a `package-info.java` annotated with `@ApplicationModule`:

| Module | Responsibility |
| --- | --- |
| `ingest` | Tracking endpoint (`/t/v1`), protocol validation, abuse controls, enrichment, visitor hashing, event storage (`EventWriter`) |
| `identity` | OIDC resource server, user profile mapping, identity-provider admin integration |
| `organizations` | Organizations, memberships, roles, authorization decisions |
| `sites` | Sites, hostnames, timezones, tracking keys |
| `stats` | Query builder, metric definitions, rollup jobs |
| `usage` | Usage ledger: metering job and reconciliation |
| `privacy` | Retention enforcement, deletion lifecycle, salts |
| `audit` | Audit records |

Rules, verified by [Spring Modulith](https://spring.io/projects/spring-modulith) in `ModuleBoundaryTests`:

- Public types in a module's package are its published interface. Subpackages are internal: no other module may use them.
- A subpackage annotated with `@NamedInterface` is published under that name: `sites :: tracking-keys` and `privacy :: salts`.
- `ingest` stays extractable: it may only use `sites :: tracking-keys` and `privacy :: salts` (`allowedDependencies`).
- Modules must not depend on each other in a cycle.

`ModuleBoundaryTests` also runs the rules against small fixtures in `src/test/java/com/openelements/boundaryfixtures`, to show that using another module's internal class, or a module outside `allowedDependencies`, fails the build.

The generated module overview (table and Mermaid diagram) is [docs/modules.md](docs/modules.md). `ModuleDocumentationTests` rewrites it when the modules change, and fails on CI when the committed file is out of date. The same test writes the Spring Modulith PlantUML diagrams and module canvases to `target/spring-modulith-docs`.

To add a module: create the package with a `package-info.java` (`@ApplicationModule`, `@NullMarked`), add a package-private `<Name>Configuration` annotated with `@EnabledForRoles`, add it to the module lists in `ModuleBoundaryTests` and `RoleWiringTests`, and run `./mvnw test` to regenerate `docs/modules.md`.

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
