/**
 * Mock data for pages that are not built on the API yet. Phase 1 pages read their data through
 * src/lib/data; each remaining page carries a TODO naming the phase that replaces its mocks.
 */

// ── Event Explorer (P3) ────────────────────────────────────────────────────────────
export interface TrackedEvent {
  id: string;
  time: string;
  name: string;
  website: string;
  properties: Record<string, string>;
  referrer: string;
}


export const trackedEvents: TrackedEvent[] = [
  { id: "t1", time: "2026-12-30T14:32:12Z", name: "page_view", website: "open-metrics.com", properties: { url: "/pricing" }, referrer: "https://google.com" },
  { id: "t2", time: "2026-12-30T14:31:47Z", name: "button_click", website: "open-metrics.com", properties: { text: "Get Started" }, referrer: "https://open-metrics.com/pricing" },
  { id: "t3", time: "2026-12-30T14:31:20Z", name: "sign_up", website: "open-metrics.com", properties: { plan: "starter" }, referrer: "https://open-metrics.com/pricing" },
  { id: "t4", time: "2026-12-30T14:30:55Z", name: "page_view", website: "docs.open-metrics.com", properties: { url: "/docs" }, referrer: "https://github.com" },
  { id: "t5", time: "2026-12-30T14:30:33Z", name: "download", website: "docs.open-metrics.com", properties: { file: "guide.pdf" }, referrer: "https://docs.open-metrics.com/docs" },
  { id: "t6", time: "2026-12-30T14:29:58Z", name: "purchase", website: "open-metrics.com", properties: { plan: "pro" }, referrer: "https://open-metrics.com/pricing" },
  { id: "t7", time: "2026-12-30T13:29:14Z", name: "page_view", website: "blog.open-metrics.com", properties: { url: "/blog" }, referrer: "https://mastodon.social" },
  { id: "t8", time: "2026-12-30T09:28:41Z", name: "button_click", website: "open-metrics.com", properties: { text: "Book a demo" }, referrer: "https://open-metrics.com/" },
  { id: "t9", time: "2026-12-29T18:27:09Z", name: "page_view", website: "open-metrics.com", properties: { url: "/" }, referrer: "" },
  { id: "t10", time: "2026-12-27T11:02:44Z", name: "sign_up", website: "open-metrics.com", properties: { plan: "pro" }, referrer: "https://google.com" },
];

// ── Settings ──────────────────────────────────────────────────────────────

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
export const apiEndpoints = [
  { method: "GET", path: "/api/v1/sites", description: "List your websites" },
  { method: "GET", path: "/api/v1/stats", description: "Get website statistics" },
  { method: "GET", path: "/api/v1/events", description: "Query events" },
  { method: "POST", path: "/api/v1/events", description: "Send custom events" },
] as const;

// ── Billing ───────────────────────────────────────────────────────────────
// ── Reports ───────────────────────────────────────────────────────────────
export const reportStats = {
  visitors: { value: 48750, change: 12.5 },
  pageviews: { value: 142320, change: 16.8 },
  avgDurationSeconds: { value: 204, change: 8.4 },
};

export const trafficSources = [
  { key: "organic", label: "Organic Search", share: 48.2, color: "var(--chart-1)" },
  { key: "direct", label: "Direct", share: 28.7, color: "var(--chart-3)" },
  { key: "referrals", label: "Referrals", share: 14.1, color: "var(--chart-2)" },
  { key: "social", label: "Social Media", share: 8.9, color: "var(--chart-4)" },
];

