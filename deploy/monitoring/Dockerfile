# The monitoring images of production (docs/operations.md, "Monitoring"), with their configuration baked in, so the
# Compose file needs no bind mounts. Built from the repository root: docker build -f deploy/monitoring/Dockerfile
# --target prometheus|alertmanager|grafana .

FROM prom/prometheus:v3.17.0 AS prometheus
COPY deploy/monitoring/prometheus.yml deploy/monitoring/alerts.yml /etc/prometheus/

FROM prom/alertmanager:v0.35.1 AS alertmanager
COPY deploy/monitoring/alertmanager.sh /usr/local/bin/alertmanager.sh
ENTRYPOINT ["/bin/sh", "/usr/local/bin/alertmanager.sh"]

FROM grafana/grafana:13.4.1 AS grafana
COPY deploy/monitoring/grafana/provisioning /etc/grafana/provisioning
# Not under /var/lib/grafana: production mounts its data volume there, which would hide a newer image's dashboards.
COPY deploy/monitoring/grafana/dashboards /etc/grafana/dashboards
