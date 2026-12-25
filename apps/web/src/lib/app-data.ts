/**
 * Mock data for pages that are not built on the API yet. Phase 1 pages read their data through
 * src/lib/data; each remaining page carries a TODO naming the phase that replaces its mocks.
 */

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
