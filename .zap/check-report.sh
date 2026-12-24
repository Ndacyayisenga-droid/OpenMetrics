#!/usr/bin/env sh
# Reads a ZAP baseline report (report_json.json) and fails if it has a High finding (issue #79: the baseline must have
# no high findings). Lists every finding by risk in the GitHub job summary, or on stdout outside GitHub Actions.
# Usage: .zap/check-report.sh [report_json.json]
set -eu

report="${1:-report_json.json}"
summary="${GITHUB_STEP_SUMMARY:-/dev/stdout}"
[ -r "$report" ] || { echo "No ZAP report at $report" >&2; exit 1; }

{
  echo "### ZAP baseline: $(jq -r '[.site[]."@name"] | join(", ")' "$report")"
  echo
  echo "| Risk | Finding | Rule | Instances |"
  echo "| --- | --- | --- | --- |"
  jq -r '[.site[].alerts[]] | sort_by(.riskcode | tonumber) | reverse | .[]
    | "| \(.riskdesc) | \(.name) | \(.pluginid) | \(.count) |"' "$report"
} >> "$summary"

high=$(jq '[.site[].alerts[] | select(.riskcode == "3")] | length' "$report")
if [ "$high" -gt 0 ]; then
  echo "✖ ZAP found $high high-risk finding(s):" >&2
  jq -r '.site[].alerts[] | select(.riskcode == "3") | "  - \(.name) (rule \(.pluginid))"' "$report" >&2
  exit 1
fi
echo "✔ No high-risk findings"
