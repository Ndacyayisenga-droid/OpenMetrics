import type { MessageKey } from "@/lib/messages";

/**
 * The metric glossary (docs/metrics.md, ARCHITECTURE.md section 6.4) as the product shows it: on the glossary
 * page and in each metric's info popover. The texts are in the message catalogue under `glossary.*`;
 * src/lib/glossary.test.ts checks that they say what docs/metrics.md says.
 */

/** Glossary entries, in the order of the docs' Definitions table; each is an anchor on the glossary page. */
export const GLOSSARY_IDS = [
  "pageviews",
  "daily-unique-visitors",
  "visitors",
  "average-daily-visitors",
  "custom-events",
  "visits",
  "bounce-rate",
  "visit-duration",
  "views-per-visit",
  "visitors-now",
  "live-activity",
  "custom-events-by-name",
  "breakdowns",
  "channel",
  "acquisition-breakdowns",
  "entry-pages",
  "exit-pages",
  "time-on-page",
  "scroll-depth",
  "locations",
  "filters",
  "comparison",
  "conversions",
  "conversion-rate",
  "funnel-steps",
  "revenue",
] as const;

export type GlossaryId = (typeof GLOSSARY_IDS)[number];

/** The rules every metric follows, in the order of the docs' Ground rules. */
export const GROUND_RULES = ["site", "range", "bots", "duplicates"] as const;

/** The known limitations of visitor counts, in the order of the docs' table. */
export const LIMITATIONS = ["days", "sharedIp", "changingIp", "devices", "midnightRestart"] as const;

export const GLOSSARY_PATH = "/glossary";

export const glossaryHref = (id: GlossaryId) => `${GLOSSARY_PATH}#${id}`;

export const glossaryTerm = (id: GlossaryId): MessageKey => `glossary.${id}.term`;
export const glossaryDefinition = (id: GlossaryId): MessageKey => `glossary.${id}.definition`;
export const glossaryShownOn = (id: GlossaryId): MessageKey => `glossary.${id}.shownOn`;
