# The documentation site: built with Zensical, served by Caddy on port 8080.
#   docker build -t openmetrics-docs docs-site
#   docker run --rm -p 8080:8080 openmetrics-docs   →  http://localhost:8080

FROM python:3.14-slim AS build
WORKDIR /docs
COPY requirements.txt .
RUN pip install --no-cache-dir -r requirements.txt
COPY zensical.toml .
COPY content content
# --strict fails the build on broken links or other warnings.
RUN zensical build --clean --strict

FROM caddy:2.11.9-alpine
COPY Caddyfile /etc/caddy/Caddyfile
COPY --from=build /docs/site /srv
# Caddy keeps its state under XDG paths; a non-root user can write them in /tmp.
ENV XDG_CONFIG_HOME=/tmp/config XDG_DATA_HOME=/tmp/data
USER 65534:65534
EXPOSE 8080
HEALTHCHECK --interval=30s --timeout=3s --start-period=5s CMD wget -q -O /dev/null http://127.0.0.1:8080/healthz || exit 1
