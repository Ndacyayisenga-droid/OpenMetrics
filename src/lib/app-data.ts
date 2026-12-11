/** Mock data for the secondary pages. Replace with API calls once a backend exists. */

// ── Events ────────────────────────────────────────────────────────────────
export const eventStats = {
  total: { value: 324829, change: 18.7 },
  unique: { value: 271320, change: 16.1 },
  top: { name: "page_view", share: 62.4 },
};

export interface TrackedEvent {
  id: string;
  time: string;
  name: string;
  website: string;
  properties: Record<string, string>;
  referrer: string;
  userAgent: string;
  ip: string;
}

const UA_MAC = "Mozilla/5.0 (Macintosh; Intel Mac OS X 14_5) AppleWebKit/605.1.15 Safari/605.1.15";
const UA_WIN = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) Chrome/131.0 Safari/537.36";
const UA_IOS = "Mozilla/5.0 (iPhone; CPU iPhone OS 18_1 like Mac OS X) Mobile/15E148 Safari/604.1";

export const trackedEvents: TrackedEvent[] = [
  { id: "t1", time: "2026-12-30T14:32:12Z", name: "page_view", website: "open-metrics.com", properties: { url: "/pricing" }, referrer: "https://google.com", userAgent: UA_MAC, ip: "203.0.113.0" },
  { id: "t2", time: "2026-12-30T14:31:47Z", name: "button_click", website: "open-metrics.com", properties: { text: "Get Started" }, referrer: "https://open-metrics.com/pricing", userAgent: UA_WIN, ip: "198.51.100.0" },
  { id: "t3", time: "2026-12-30T14:31:20Z", name: "sign_up", website: "open-metrics.com", properties: { plan: "starter" }, referrer: "https://open-metrics.com/pricing", userAgent: UA_WIN, ip: "198.51.100.0" },
  { id: "t4", time: "2026-12-30T14:30:55Z", name: "page_view", website: "docs.open-metrics.com", properties: { url: "/docs" }, referrer: "https://github.com", userAgent: UA_IOS, ip: "192.0.2.0" },
  { id: "t5", time: "2026-12-30T14:30:33Z", name: "download", website: "docs.open-metrics.com", properties: { file: "guide.pdf" }, referrer: "https://docs.open-metrics.com/docs", userAgent: UA_IOS, ip: "192.0.2.0" },
  { id: "t6", time: "2026-12-30T14:29:58Z", name: "purchase", website: "open-metrics.com", properties: { plan: "pro" }, referrer: "https://open-metrics.com/pricing", userAgent: UA_MAC, ip: "203.0.113.0" },
  { id: "t7", time: "2026-12-30T13:29:14Z", name: "page_view", website: "blog.open-metrics.com", properties: { url: "/blog" }, referrer: "https://mastodon.social", userAgent: UA_MAC, ip: "203.0.113.0" },
  { id: "t8", time: "2026-12-30T09:28:41Z", name: "button_click", website: "open-metrics.com", properties: { text: "Book a demo" }, referrer: "https://open-metrics.com/", userAgent: UA_WIN, ip: "198.51.100.0" },
  { id: "t9", time: "2026-12-29T18:27:09Z", name: "page_view", website: "open-metrics.com", properties: { url: "/" }, referrer: "", userAgent: UA_IOS, ip: "192.0.2.0" },
  { id: "t10", time: "2026-12-27T11:02:44Z", name: "sign_up", website: "open-metrics.com", properties: { plan: "pro" }, referrer: "https://google.com", userAgent: UA_MAC, ip: "203.0.113.0" },
];

/** Daily totals for the Events Trend chart (Dec 1–30). */
const totalEventSeries = [
  52, 61, 66, 64, 70, 68, 75, 88, 101, 112, 108, 99, 104, 118, 131, 145, 152, 149, 161, 170,
  176, 192, 215, 228, 236, 251, 274, 301, 318, 297,
].map((v) => v * 1000);
export const eventTrend = totalEventSeries.map((total, i) => ({
  date: `2026-12-${String(i + 1).padStart(2, "0")}`,
  total,
  unique: Math.round(total * (0.78 + ((i * 7) % 5) / 100)),
}));

export interface Share {
  label: string;
  share: number;
}

export const eventBreakdown: Record<"events" | "pages" | "sources", Share[]> = {
  events: [
    { label: "page_view", share: 62.4 },
    { label: "button_click", share: 16.8 },
    { label: "sign_up", share: 8.2 },
    { label: "download", share: 6.1 },
    { label: "purchase", share: 3.5 },
  ],
  pages: [
    { label: "/", share: 34.2 },
    { label: "/docs", share: 21.1 },
    { label: "/pricing", share: 16.7 },
    { label: "/blog", share: 14.6 },
    { label: "/about", share: 13.4 },
  ],
  sources: [
    { label: "Direct", share: 41.3 },
    { label: "Google", share: 28.9 },
    { label: "GitHub", share: 12.4 },
    { label: "Newsletter", share: 9.8 },
    { label: "Mastodon", share: 7.6 },
  ],
};

// ── Websites ──────────────────────────────────────────────────────────────
export interface Website {
  domain: string;
  addedOn: string;
  events: number;
  active: boolean;
}

export const initialWebsites: Website[] = [
  { domain: "open-metrics.com", addedOn: "2026-12-10", events: 2_400_000, active: true },
];

// ── Settings ──────────────────────────────────────────────────────────────
export const account = { name: "Noah Tayebwa", email: "noah@example.com", initial: "N" };

export const retentionOptions = [6, 14, 26, 38] as const;

export const teamMembers = [
  { name: "Noah Tayebwa", email: "noah@example.com", role: "Owner" },
  { name: "Amara Okello", email: "amara@example.com", role: "Admin" },
  { name: "Jonas Weber", email: "jonas@example.com", role: "Viewer" },
];

export const integrations = [
  { id: "slack", name: "Slack", description: "Get weekly reports and alerts in a channel.", connected: true },
  { id: "github", name: "GitHub", description: "Annotate charts with your releases.", connected: false },
  { id: "search-console", name: "Search Console", description: "See the search terms that bring visitors.", connected: false },
  { id: "webhooks", name: "Webhooks", description: "Send events to your own endpoint.", connected: false },
];

export const notificationSettings = [
  { id: "weekly", label: "Weekly traffic report", enabled: true },
  { id: "spikes", label: "Traffic spike alerts", enabled: true },
  { id: "goals", label: "Goal completions", enabled: false },
  { id: "product", label: "Product updates", enabled: false },
];

// ── Developers ────────────────────────────────────────────────────────────
const SCRIPT_URL = "https://open-metrics.com/js/script.js";
const SITE_ID = "om_123456";

export const codeSnippets = [
  {
    id: "js",
    label: "JavaScript",
    code: `<script defer\n  data-website-id="${SITE_ID}"\n  src="${SCRIPT_URL}">\n</script>`,
  },
  {
    id: "react",
    label: "React",
    code: `import { useEffect } from "react";\n\nexport function Analytics() {\n  useEffect(() => {\n    const s = document.createElement("script");\n    s.defer = true;\n    s.dataset.websiteId = "${SITE_ID}";\n    s.src = "${SCRIPT_URL}";\n    document.head.appendChild(s);\n  }, []);\n  return null;\n}`,
  },
  {
    id: "next",
    label: "Next.js",
    code: `import Script from "next/script";\n\n<Script\n  defer\n  data-website-id="${SITE_ID}"\n  src="${SCRIPT_URL}"\n/>`,
  },
  {
    id: "vue",
    label: "Vue",
    code: `// main.ts\nconst s = document.createElement("script");\ns.defer = true;\ns.dataset.websiteId = "${SITE_ID}";\ns.src = "${SCRIPT_URL}";\ndocument.head.appendChild(s);`,
  },
  {
    id: "wordpress",
    label: "WordPress",
    code: `// functions.php\nadd_action('wp_head', function () {\n  echo '<script defer data-website-id="${SITE_ID}"\n    src="${SCRIPT_URL}"></script>';\n});`,
  },
];

export const apiEndpoints = [
  { method: "GET", path: "/api/v1/sites", description: "List your websites" },
  { method: "GET", path: "/api/v1/stats", description: "Get website statistics" },
  { method: "GET", path: "/api/v1/events", description: "Query events" },
  { method: "POST", path: "/api/v1/events", description: "Send custom events" },
] as const;

// ── Billing ───────────────────────────────────────────────────────────────
export const billing = {
  plan: "Starter Plan",
  price: 7,
  renewsOn: "2027-01-30",
  events: { used: 640_000, limit: 1_000_000 },
  websites: { used: 3, limit: 3 },
  history: [
    { month: "2026-08-01", events: 520_000 },
    { month: "2026-09-01", events: 600_000 },
    { month: "2026-10-01", events: 650_000 },
    { month: "2026-11-01", events: 690_000 },
    { month: "2026-12-01", events: 770_000 },
  ],
};

// ── Goals ─────────────────────────────────────────────────────────────────
export type GoalKind = "signup" | "purchase" | "download" | "video" | "custom";

export interface Goal {
  id: string;
  name: string;
  kind: GoalKind;
  conversions: number;
  change: number;
}

export const initialGoals: Goal[] = [
  { id: "g1", name: "Sign Up", kind: "signup", conversions: 4120, change: 22.4 },
  { id: "g2", name: "Purchase", kind: "purchase", conversions: 672, change: 18.7 },
  { id: "g3", name: "Download Resource", kind: "download", conversions: 1204, change: 16.3 },
  { id: "g4", name: "Watch Video", kind: "video", conversions: 882, change: 12.1 },
];

export const goalStats = { conversions: 4892, conversionsChange: 20.1, rate: 10.2, rateChange: 0.8 };

const conversionSeries = [
  820, 910, 980, 1010, 960, 1040, 1120, 1260, 1390, 1450, 1380, 1330, 1410, 1560, 1690, 1780,
  1820, 1760, 1880, 1950, 2010, 2140, 2260, 2140, 2380, 2510, 2690, 2870, 3060, 2940,
];
export const goalTrend = conversionSeries.map((conversions, i) => ({
  date: `2026-12-${String(i + 1).padStart(2, "0")}`,
  conversions,
  rate: Number((7.2 + i * 0.12 + ((i * 3) % 4) * 0.15).toFixed(1)),
}));

// ── Reports ───────────────────────────────────────────────────────────────
export const reportStats = {
  visitors: { value: 48750, change: 12.5 },
  pageviews: { value: 142320, change: 16.8 },
  conversions: { value: 4892, change: 20.1 },
  avgDurationSeconds: { value: 204, change: 8.4 },
};

export const trafficSources = [
  { key: "organic", label: "Organic Search", share: 48.2, color: "var(--chart-1)" },
  { key: "direct", label: "Direct", share: 28.7, color: "var(--chart-3)" },
  { key: "referrals", label: "Referrals", share: 14.1, color: "var(--chart-2)" },
  { key: "social", label: "Social Media", share: 8.9, color: "var(--chart-4)" },
];

export const topReferrers = [
  { label: "google.com", share: 41.6 },
  { label: "github.com", share: 18.2 },
  { label: "news.ycombinator.com", share: 11.4 },
  { label: "mastodon.social", share: 7.9 },
  { label: "duckduckgo.com", share: 6.3 },
];

export const engagementStats = {
  bounceRate: { value: 38.4, change: -2.1 },
  pagesPerVisit: { value: 2.9, change: 4.6 },
  avgDurationSeconds: { value: 204, change: 8.4 },
};

export const billingFeatures = ["3 websites", "1M events/month", "Email support"];
