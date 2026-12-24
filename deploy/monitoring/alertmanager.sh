#!/bin/sh
# Starts Alertmanager with a configuration written from the environment (docs/operations.md, "Alerts"): alerts are
# emailed to ALERTS_EMAIL_TO through the SMTP server Zitadel uses (SMTP_HOST, SMTP_USER, SMTP_PASSWORD; Brevo in
# production). Without ALERTS_EMAIL_TO or SMTP_PASSWORD no email is sent, and the alerts show only in Prometheus and
# Grafana. The configuration, with the password, stays inside the container.
set -eu

config=/tmp/alertmanager.yml
quote() { printf "'%s'" "$(printf '%s' "$1" | sed "s/'/''/g")"; }

if [ -n "${ALERTS_EMAIL_TO:-}" ] && [ -n "${SMTP_PASSWORD:-}" ] && [ -n "${SMTP_HOST:-}" ]; then
  umask 077
  printf '%s' "$SMTP_PASSWORD" > /tmp/smtp-password
  cat > "$config" <<YAML
global:
  smtp_smarthost: $(quote "$SMTP_HOST")
  smtp_from: $(quote "${SMTP_SENDER_ADDRESS:-noreply@open-metrics.com}")
  smtp_auth_username: $(quote "${SMTP_USER:-}")
  smtp_auth_password_file: /tmp/smtp-password
  smtp_require_tls: true
route:
  receiver: email
  group_by: [alertname]
  group_wait: 30s
  group_interval: 5m
  repeat_interval: 4h
receivers:
  - name: email
    email_configs:
      - to: $(quote "$ALERTS_EMAIL_TO")
        send_resolved: true
YAML
  echo "Alertmanager: alerts are emailed"
else
  cat > "$config" <<YAML
route:
  receiver: none
receivers:
  - name: none
YAML
  echo "Alertmanager: no email (ALERTS_EMAIL_TO or SMTP_* unset); alerts show in Prometheus and Grafana only"
fi

exec /bin/alertmanager --config.file="$config" --storage.path=/alertmanager "$@"
