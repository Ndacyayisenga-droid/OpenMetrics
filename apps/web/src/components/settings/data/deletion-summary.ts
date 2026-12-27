import type { Schemas } from "@openmetrics/api-client";
import { formatLongDate, t } from "@/lib/messages";

/**
 * One sentence on what a data deletion deletes, for the confirmation and the list: for example "Events of the
 * production environment, named signup, from Dec 1, 2026 to Dec 3, 2026, whose property plan is "pro"."
 */
export function deletionSummary(criteria: Schemas["DeletionCriteria"]): string {
  const parts: string[] = [];
  if (criteria.environment) parts.push(t("dataDeletions.summaryEnvironment", { environment: criteria.environment }));
  if (criteria.event_name) parts.push(t("dataDeletions.summaryEvent", { name: criteria.event_name }));
  if (criteria.from && criteria.to) {
    parts.push(
      criteria.from === criteria.to
        ? t("dataDeletions.summaryOn", { date: formatLongDate(criteria.from) })
        : t("dataDeletions.summaryBetween", { from: formatLongDate(criteria.from), to: formatLongDate(criteria.to) }),
    );
  } else if (criteria.from) parts.push(t("dataDeletions.summaryFrom", { date: formatLongDate(criteria.from) }));
  else if (criteria.to) parts.push(t("dataDeletions.summaryUntil", { date: formatLongDate(criteria.to) }));
  if (criteria.property) {
    parts.push(
      criteria.property.value === null
        ? t("dataDeletions.summaryPropertyRemoved", { path: criteria.property.path })
        : t("dataDeletions.summaryProperty", { path: criteria.property.path, value: criteria.property.value }),
    );
  }
  return parts.length === 0
    ? t("dataDeletions.summaryAll")
    : t("dataDeletions.summary", { criteria: parts.join(", ") });
}
