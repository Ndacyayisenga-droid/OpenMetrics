/**
 * Central store for all user-facing strings (i18n-ready).
 * Keys follow `page.section.element`. Use `t(key, params)` for placeholders.
 */
export const messages = {
  "app.name": "Open Metrics",
  "nav.dashboard": "Dashboard",
  "nav.websites": "Websites",
  "nav.events": "Events",
  "nav.goals": "Goals",
  "nav.reports": "Reports",
  "nav.developers": "API & SDKs",
  "nav.billing": "Billing & Usage",
  "nav.settings": "Settings",
  "nav.documentation": "Documentation",
  "nav.community": "Community",
  "nav.primary": "Primary",
  "nav.resources": "Resources",
  "nav.menuTitle": "Navigation",
  "nav.openMenu": "Open navigation menu",
  "nav.closeMenu": "Close navigation menu",
  "plan.name": "Pro Plan",
  "plan.daysLeft": "{days} days left",
  "plan.upgrade": "Upgrade",
  "topbar.selectSite": "Select website",
  "topbar.notifications": "Notifications",
  "topbar.range.7": "Last 7 days",
  "topbar.range.30": "Last 30 days",
  "topbar.range.90": "Last 90 days",
  "topbar.accountMenuFor": "Account menu for",
  "topbar.signOut": "Sign out",
  "auth.signIn.pageTitle": "Sign in",
  "auth.signIn.title": "Sign in to Open Metrics",
  "auth.signIn.text": "Use your Open Metrics account. New here? You can create an account on the next page.",
  "auth.signIn.button": "Continue to sign in",
  "auth.signIn.fixtures":
    "Demo mode: no identity provider is configured, so you sign in as the example user and see example data.",
  "auth.error.SessionExpired": "Your session has expired. Please sign in again.",
  "auth.error.default": "Sign-in did not work. Please try again; if it keeps failing, contact support.",
  "common.viewAll": "View all",
  "common.comingSoon": "Coming soon",
  "common.comingSoonText": "We’re still building this section. Check back shortly.",
  "goalsPage.subtitle": "Track important actions and measure conversions.",
  "reportsPage.subtitle": "Create detailed reports and gain deeper insights.",
  "docsPage.subtitle": "Guides, API reference and integration docs.",
  "communityPage.subtitle": "Ask questions and share ideas with other Open Metrics users.",
  "common.backToDashboard": "Back to dashboard",
  "common.loading": "Loading…",
  "empty.install": "Install tracking script",
  "empty.noData.title": "No data for this period",
  "empty.noData.text": "Data appears here once your website receives visits in the selected period.",
  "empty.noEvents.title": "No events yet",
  "empty.noEvents.text": "Install the tracking script on your website to start collecting events.",
  "empty.noMatches.title": "No matching events",
  "empty.noMatches.text": "Try a different event name, time range or website.",
  "empty.noWebsites.title": "No websites yet",
  "empty.noWebsites.text": "Add your first website to start collecting privacy-friendly analytics.",
  "empty.noGoals.title": "No goals yet",
  "empty.noGoals.text": "Create a goal to measure important actions such as sign-ups or purchases.",
  "error.title": "Something went wrong",
  "error.text": "This page could not be loaded. Try again, or go back to the dashboard if the problem continues.",
  "error.retry": "Try again",
  "error.reference": "Error reference: {digest}",
  "error.api.forbidden.title": "You don't have access to this",
  "error.api.forbidden.text": "Your account is not allowed to see this page. Ask an owner of your organization for access.",
  "error.api.not_found.title": "Not found",
  "error.api.not_found.text": "What this page shows could not be found. It may have been deleted.",
  "error.api.rate_limited.title": "Too many requests",
  "error.api.rate_limited.text": "Open Metrics received too many requests from your account. Wait a moment, then try again.",
  "error.api.query_too_expensive.title": "This query is too large",
  "error.api.query_too_expensive.text": "Choose a shorter date range or fewer filters, then try again.",
  "error.api.unavailable.title": "Open Metrics is temporarily unavailable",
  "error.api.unavailable.text": "Your data could not be loaded right now. Try again in a moment.",
  "notFound.code": "404",
  "notFound.title": "Page not found",
  "notFound.text": "The page you are looking for does not exist or has been moved.",
  "common.cancel": "Cancel",
  "common.copy": "Copy",
  "common.copied": "Copied",
  "time.minutesAgo": "{count} min ago",

  "dashboard.welcome": "Welcome back, {name}!",
  "dashboard.subtitle": "Here’s what’s happening with your website.",
  "dashboard.status": "All systems operational",
  "stats.visitors": "Visitors",
  "stats.visitors.definition":
    "Sum of daily unique visitors over the selected range. A person who visits on three different days counts three times.",
  "stats.avgDailyVisitors": "Average daily visitors",
  "stats.avgDailyVisitors.definition":
    "Visitors divided by the number of days in the selected range.",
  "stats.pageviews": "Pageviews",
  "stats.pageviews.definition": "Number of pages viewed in the selected range. Bots are excluded.",
  "stats.customEvents": "Custom events",
  "stats.customEvents.definition":
    "Number of events other than pageviews, such as sign-ups or button clicks, in the selected range.",
  "stats.conversions": "Conversions",
  "stats.about": "About {metric}",
  "stats.changeLabel": "{change} compared to previous period",
  "traffic.title": "Traffic Overview",
  "traffic.visitors": "Visitors",
  "traffic.pageviews": "Pageviews",
  "countries.title": "Visitors by Country",
  "countries.others": "Others",
  "topPages.title": "Top Pages",
  "devices.title": "Devices",
  "devices.desktop": "Desktop",
  "devices.mobile": "Mobile",
  "devices.tablet": "Tablet",
  "events.title": "Recent Events",

  "eventsPage.title": "Events",
  "eventsPage.subtitle": "Track and explore the events captured on your website.",
  "eventsPage.totalEvents": "Total Events",
  "eventsPage.uniqueEvents": "Unique Events",
  "eventsPage.topEvent": "Top Event",
  "eventsPage.explorer": "Event Explorer",
  "eventsPage.search": "Search events…",
  "eventsPage.allEvents": "All Events",
  "eventsPage.colTime": "Time",
  "eventsPage.colName": "Event Name",
  "eventsPage.colProperties": "Properties",
  "eventsPage.breakdown": "Event Breakdown",
  "eventsPage.tabTopEvents": "Top Events",
  "eventsPage.tabTopPages": "Top Pages",
  "eventsPage.tabSources": "Sources",

  "websitesPage.title": "Websites",
  "websitesPage.subtitle": "Manage the websites you want to track.",
  "websitesPage.add": "Add Website",
  "websitesPage.active": "Active",
  "websitesPage.added": "Added: {date}",
  "websitesPage.events": "{count} events",
  "websitesPage.viewAnalytics": "View Analytics",
  "websitesPage.settings": "Settings",
  "websitesPage.more": "More actions",
  "websitesPage.remove": "Remove website",
  "websitesPage.addAnother": "Add Another Website",
  "websitesPage.addAnotherText": "Track another website in just a few clicks.",
  "websitesPage.dialogTitle": "Add a website",
  "websitesPage.dialogText": "Enter the domain you want to track. You’ll get a tracking script next.",
  "websitesPage.domainLabel": "Domain",
  "websitesPage.domainPlaceholder": "example.com",
  "websitesPage.domainInvalid": "Enter a valid domain, like example.com.",
  "websitesPage.domainExists": "This website is already being tracked.",
  "websitesPage.previewLabel": "Preview of {domain}",

  "settingsPage.title": "Settings",
  "settingsPage.subtitle": "Configure your account, privacy and preferences.",
  "settingsPage.tabGeneral": "General",
  "settingsPage.tabPrivacy": "Privacy",
  "settingsPage.tabTeam": "Team",
  "settingsPage.tabIntegrations": "Integrations",
  "settingsPage.tabNotifications": "Notifications",
  "settingsPage.account": "Account Details",
  "settingsPage.changeAvatar": "Change Avatar",
  "settingsPage.privacy": "Privacy & Data",
  "settingsPage.anonymizeIp": "Anonymize IP addresses",
  "settingsPage.respectDnt": "Respect “Do Not Track”",
  "settingsPage.cookieless": "Cookieless tracking",
  "settingsPage.retention": "Data retention period",
  "settingsPage.retentionMonths": "{count} months",
  "settingsPage.privacyLink": "Learn more about our privacy policy",
  "settingsPage.team": "Team Members",
  "settingsPage.invite": "Invite Member",
  "settingsPage.integrations": "Integrations",
  "settingsPage.connect": "Connect",
  "settingsPage.connected": "Connected",
  "settingsPage.notifications": "Email Notifications",

  "devPage.title": "Developer Tools",
  "devPage.subtitle": "Integrate, test and build with Open Metrics.",
  "devPage.apiDocs": "API Docs",
  "devPage.github": "View on GitHub",
  "devPage.quickStart": "Quick Start",
  "devPage.step1": "Create an account and add your website.",
  "devPage.step2": "Copy the tracking script below.",
  "devPage.step3": "Paste it into your website.",
  "devPage.step4": "Start seeing data in minutes!",
  "devPage.endpoints": "API Endpoints",
  "devPage.fullDocs": "View full API documentation",
  "devPage.snippetLabel": "Tracking snippet",

  "billingPage.title": "Billing & Usage",
  "billingPage.subtitle": "Monitor your usage and manage your subscription.",
  "billingPage.currentPlan": "Current Plan",
  "billingPage.perMonth": "/ month",
  "billingPage.renews": "Renews on {date}",
  "billingPage.manage": "Manage Subscription",
  "billingPage.usage": "Usage This Month",
  "billingPage.events": "Events",
  "billingPage.websites": "Websites",
  "billingPage.history": "Usage History",
  "billingPage.ofQuota": "{used} / {total}",

  "nav.explorer": "Event Explorer",
  "common.export": "Export",
  "common.exportCsv": "Export as CSV",
  "common.exportJson": "Export as JSON",
  "common.save": "Save",

  "eventsPage.sendTest": "Send Test Event",
  "eventsPage.testSent": "Test event sent to {site}.",
  "eventsPage.trend": "Events Trend",
  "eventsPage.recent": "Recent Events",

  "explorerPage.title": "Event Explorer",
  "explorerPage.subtitle": "Search, filter and inspect events in real-time.",
  "explorerPage.live": "Live",
  "explorerPage.range.1h": "Last hour",
  "explorerPage.range.24h": "Last 24 hours",
  "explorerPage.range.7d": "Last 7 days",
  "explorerPage.range.all": "All time",
  "explorerPage.filter": "Filter",
  "explorerPage.filterWebsites": "Websites",
  "explorerPage.colWebsite": "Website",
  "explorerPage.details": "Event Details",
  "explorerPage.payload": "Payload",
  "explorerPage.headers": "Headers",
  "explorerPage.selectHint": "Select an event to inspect its payload.",
  "explorerPage.count": "{count} events",

  "goalsPage.title": "Goals",
  "goalsPage.newGoal": "New Goal",
  "goalsPage.totalGoals": "Total Goals",
  "goalsPage.conversions": "Goal Conversions",
  "goalsPage.rate": "Conversion Rate",
  "goalsPage.overview": "Goals Overview",
  "goalsPage.seriesConversions": "Conversions",
  "goalsPage.seriesRate": "Conversion Rate",
  "goalsPage.yourGoals": "Your Goals",
  "goalsPage.goalConversions": "{count} conversions",
  "goalsPage.dialogTitle": "Create a goal",
  "goalsPage.dialogText": "Goals count each time a visitor completes an action.",
  "goalsPage.nameLabel": "Goal name",
  "goalsPage.namePlaceholder": "e.g. Newsletter signup",
  "goalsPage.typeLabel": "Goal type",
  "goalsPage.type.signup": "Sign up",
  "goalsPage.type.purchase": "Purchase",
  "goalsPage.type.download": "Download",
  "goalsPage.type.video": "Video",
  "goalsPage.type.custom": "Custom event",
  "goalsPage.nameRequired": "Give your goal a name.",

  "reportsPage.title": "Reports",
  "reportsPage.tabOverview": "Overview",
  "reportsPage.tabAcquisition": "Acquisition",
  "reportsPage.tabEngagement": "Engagement",
  "reportsPage.tabConversions": "Conversions",
  "reportsPage.tabCustom": "Custom",
  "reportsPage.avgDuration": "Avg. Visit Duration",
  "reportsPage.trend": "Overview Trend",
  "reportsPage.sources": "Traffic Sources",
  "reportsPage.referrers": "Top Referrers",
  "reportsPage.bounceRate": "Bounce Rate",
  "reportsPage.pagesPerVisit": "Pages per Visit",
  "reportsPage.customTitle": "Build a custom report",
  "reportsPage.customText": "Pick metrics, filters and a schedule. Custom reports are coming soon.",

  "devPage.docs": "Docs",
  "devPage.apiReference": "API Reference",
  "devPage.trackingScript": "Tracking Script",
  "devPage.scriptReady": "Script ready! You can now track your website.",
  "devPage.qs1": "Create an account",
  "devPage.qs2": "Add a website",
  "devPage.qs3": "Copy the tracking script",
  "devPage.qs4": "Paste it into your site",
  "devPage.qs5": "Start seeing data",
  "devPage.viewApiDocs": "View API Docs",

  "billingPage.upgrade": "Upgrade Plan",
  "billingPage.onTrack": "You’re on track!",
  "billingPage.onTrackText": "You have plenty of quota this month.",
  "billingPage.needMore": "Need more?",
  "billingPage.needMoreText": "Upgrade to a higher plan for more websites and events.",
  "billingPage.viewPlans": "View Plans",
} as const;

export type MessageKey = keyof typeof messages;

export function t(key: MessageKey, params?: Record<string, string | number>): string {
  const template: string = messages[key];
  if (!params) return template;
  return template.replace(/\{(\w+)\}/g, (match, name: string) =>
    name in params ? String(params[name]) : match,
  );
}

const LOCALE = "en-US";

export const formatNumber = (value: number): string => new Intl.NumberFormat(LOCALE).format(value);

export const formatCompact = (value: number): string =>
  new Intl.NumberFormat(LOCALE, { notation: "compact", maximumFractionDigits: 1 }).format(value);

export const formatPercent = (value: number): string =>
  new Intl.NumberFormat(LOCALE, {
    style: "percent",
    minimumFractionDigits: 1,
    maximumFractionDigits: 1,
  }).format(value / 100);

export const formatShortDate = (iso: string): string =>
  new Intl.DateTimeFormat(LOCALE, { month: "short", day: "numeric", timeZone: "UTC" }).format(
    new Date(iso),
  );

export const formatLongDate = (iso: string): string =>
  new Intl.DateTimeFormat(LOCALE, {
    month: "short",
    day: "numeric",
    year: "numeric",
    timeZone: "UTC",
  }).format(new Date(iso));

export const formatDateTime = (iso: string): string =>
  new Intl.DateTimeFormat(LOCALE, {
    month: "short",
    day: "numeric",
    hour: "2-digit",
    minute: "2-digit",
    second: "2-digit",
    hour12: false,
    timeZone: "UTC",
  }).format(new Date(iso));

export const formatMonth = (iso: string): string =>
  new Intl.DateTimeFormat(LOCALE, { month: "short", timeZone: "UTC" }).format(new Date(iso));

export const formatCurrency = (value: number, currency = "USD"): string =>
  new Intl.NumberFormat(LOCALE, { style: "currency", currency, maximumFractionDigits: 0 }).format(
    value,
  );

/** 204 → "3m 24s" */
export const formatDuration = (seconds: number): string => {
  const m = Math.floor(seconds / 60);
  const s = Math.round(seconds % 60);
  return m > 0 ? `${m}m ${s}s` : `${s}s`;
};
