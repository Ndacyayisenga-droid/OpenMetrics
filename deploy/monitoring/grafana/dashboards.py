# Generates the dashboards in deploy/monitoring/grafana/dashboards: python3 deploy/monitoring/grafana/dashboards.py deploy/monitoring/grafana/dashboards
import json, sys, os
DS = {"type": "prometheus", "uid": "prometheus"}
STATS = 'uri=~"/api/v1/sites/.+/stats/.+"'
TRACK = 'uri="/t/v1/events"'

def panel(pid, title, exprs, unit, x, y, w=12, h=8, kind="timeseries", description=""):
    p = {"id": pid, "type": kind, "title": title, "datasource": DS, "description": description,
         "gridPos": {"x": x, "y": y, "w": w, "h": h},
         "fieldConfig": {"defaults": {"unit": unit}, "overrides": []},
         "targets": [{"refId": chr(65 + i), "datasource": DS, "expr": e, "legendFormat": l}
                     for i, (e, l) in enumerate(exprs)]}
    if kind == "table":
        p["targets"][0]["instant"] = True
        p["targets"][0]["format"] = "table"
    return p

def dashboard(uid, title, description, panels):
    return {"uid": uid, "title": title, "description": description, "tags": ["openmetrics"], "timezone": "utc",
            "schemaVersion": 41, "version": 1, "editable": False, "refresh": "1m",
            "time": {"from": "now-6h", "to": "now"}, "panels": panels}

ingest = dashboard("openmetrics-ingest", "Ingest", "Tracking requests and received events (docs/operations.md).", [
    panel(1, "Events received per minute, by outcome",
          [("sum by (outcome) (rate(openmetrics_ingest_events_total[5m])) * 60", "{{outcome}}")], "short", 0, 0,
          description="stored, bot, retried (duplicates of stored events) and rejected"),
    panel(2, "Tracking requests per minute, by status",
          [(f"sum by (status) (rate(http_server_requests_seconds_count{{{TRACK}}}[5m])) * 60", "{{status}}")],
          "short", 12, 0),
    panel(3, "Rejected and retried events (alert above 10 % and 5 %)",
          [('(sum(rate(openmetrics_ingest_events_total{outcome="rejected"}[5m])) or vector(0)) / sum(rate(openmetrics_ingest_events_total[5m]))', "rejected"),
           ('(sum(rate(openmetrics_ingest_events_total{outcome="retried"}[5m])) or vector(0)) / sum(rate(openmetrics_ingest_events_total[5m]))', "retried")],
          "percentunit", 0, 8),
    panel(4, "Tracking requests answered 503 (alert above 1 %)",
          [(f'(sum(rate(http_server_requests_seconds_count{{{TRACK}, status="503"}}[5m])) or vector(0)) / sum(rate(http_server_requests_seconds_count{{{TRACK}}}[5m]))', "503")],
          "percentunit", 12, 8),
    panel(5, "Tracking request duration",
          [(f"histogram_quantile(0.5, sum by (le) (rate(http_server_requests_seconds_bucket{{{TRACK}}}[5m])))", "p50"),
           (f"histogram_quantile(0.95, sum by (le) (rate(http_server_requests_seconds_bucket{{{TRACK}}}[5m])))", "p95")],
          "s", 0, 16),
    panel(6, "Firing alerts", [('ALERTS{alertstate="firing"}', "")], "short", 12, 16, kind="table",
          description="The rules in deploy/monitoring/alerts.yml that fire now"),
])

queries = dashboard("openmetrics-queries", "Queries", "The stats API's requests, which run the ClickHouse queries.", [
    panel(1, "Stats requests, p95 duration by endpoint",
          [(f"histogram_quantile(0.95, sum by (le, uri) (rate(http_server_requests_seconds_bucket{{{STATS}}}[5m])))", "{{uri}}")],
          "s", 0, 0, w=24, description="The query budgets on synthetic data: tools/benchmark/README.md"),
    panel(2, "Stats requests per minute, by endpoint",
          [(f"sum by (uri) (rate(http_server_requests_seconds_count{{{STATS}}}[5m])) * 60", "{{uri}}")], "short", 0, 8),
    panel(3, "Stats requests that failed (5xx), per minute",
          [(f'sum by (uri, status) (rate(http_server_requests_seconds_count{{{STATS}, status=~"5.."}}[5m])) * 60', "{{uri}} {{status}}")],
          "short", 12, 8),
    panel(4, "All API requests, p95 duration",
          [('histogram_quantile(0.95, sum by (le) (rate(http_server_requests_seconds_bucket{uri=~"/api/.+"}[5m])))', "p95")],
          "s", 0, 16),
    panel(5, "PostgreSQL connections (pool)",
          [("sum by (pool) (hikaricp_connections_active)", "{{pool}} active"),
           ("sum by (pool) (hikaricp_connections_pending)", "{{pool}} pending")], "short", 12, 16),
    panel(6, "JVM heap",
          [('sum(jvm_memory_used_bytes{area="heap"})', "used"), ('sum(jvm_memory_max_bytes{area="heap"})', "max")],
          "bytes", 0, 24),
    panel(7, "Disk in use (alert above 85 %)",
          [("max(1 - disk_free_bytes / disk_total_bytes)", "in use")], "percentunit", 12, 24),
])

jobs = dashboard("openmetrics-jobs", "Jobs", "Scheduled jobs: rollups, usage metering, reference rates, cleanups.", [
    panel(1, "Runs per hour, by job and outcome",
          [("sum by (task, outcome) (increase(openmetrics_job_duration_seconds_count[1h]))", "{{task}} {{outcome}}")],
          "short", 0, 0),
    panel(2, "Average run duration, by job",
          [("sum by (task) (rate(openmetrics_job_duration_seconds_sum[1h])) / sum by (task) (rate(openmetrics_job_duration_seconds_count[1h]))", "{{task}}")],
          "s", 12, 0),
    panel(3, "Longest run in the last minutes, by job",
          [("max by (task) (openmetrics_job_duration_seconds_max)", "{{task}}")], "s", 0, 8),
    panel(4, "Failed runs in the last 24 hours",
          [('sum by (task) (increase(openmetrics_job_duration_seconds_count{outcome="failure"}[24h])) > 0', "")],
          "short", 12, 8, kind="table", description="Empty when every job succeeded; the alert job_failed fires on each"),
])

out = sys.argv[1]
for name, d in [("ingest", ingest), ("queries", queries), ("jobs", jobs)]:
    with open(os.path.join(out, f"{name}.json"), "w") as f:
        f.write(json.dumps(d, indent=2) + "\n")
