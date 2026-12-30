import type { operations, Schemas } from "@openmetrics/api-client";
import { connection } from "next/server";
import { backendUrl, createBackendClient } from "@/lib/api/backend";
import { createApiSource } from "@/lib/data/api-source";

type Query<Op extends keyof operations> = NonNullable<operations[Op]["parameters"]["query"]>;

export type AggregateQuery = Query<"getStatsAggregate">;
export type TimeseriesQuery = Query<"getStatsTimeseries">;
export type BreakdownQuery = Query<"getStatsBreakdown">;
export type EventsQuery = Query<"getStatsEvents">;
export type PagesQuery = Query<"getStatsPages">;
export type ConversionsQuery = Query<"getStatsConversions">;
export type RevenueQuery = Query<"getStatsRevenue">;
export type FunnelQuery = Query<"getStatsFunnel">;
export type UsageQuery = Query<"getUsage">;
export type ExplorerEventsQuery = Query<"listEvents">;
export type DiagnosticsQuery = Query<"listDiagnostics">;
export type DataQualityQuery = Query<"getDataQuality">;
export type TrafficSpikesQuery = Query<"listTrafficSpikes">;
export type AuditQuery = Query<"listAuditRecords">;

/**
 * Where the data functions get their data from. Every method returns contract types, so
 * components never depend on the API's shapes.
 */
export interface DataSource {
  getMe(): Promise<Schemas["User"]>;
  updateMe(update: Schemas["UserUpdate"]): Promise<Schemas["User"]>;
  /** Creates another organization with the caller as its owner. */
  createOrganization(organization: Schemas["OrganizationCreate"], idempotencyKey: string): Promise<Schemas["Organization"]>;
  updateOrganization(organizationId: string, update: Schemas["OrganizationUpdate"], idempotencyKey: string): Promise<Schemas["Organization"]>;
  deleteOrganization(organizationId: string, idempotencyKey: string): Promise<Schemas["DeletionRequest"]>;
  /** The user's sessions at the identity provider, most recently used first. */
  listSessions(): Promise<Schemas["Session"][]>;
  endSession(sessionId: string, idempotencyKey: string): Promise<void>;
  /** Ends every session of the user except `except`. */
  endSessions(except: string | undefined, idempotencyKey: string): Promise<void>;
  /** The user's 50 newest notifications of the notification centre and how many are unread (Notifications tag). */
  listNotifications(): Promise<Schemas["NotificationList"]>;
  /** Marks the listed notifications of the user read, or all of them. */
  markNotificationsRead(read: Schemas["NotificationsRead"], idempotencyKey: string): Promise<void>;
  /** The user's channels for every kind of notification. */
  getNotificationSettings(): Promise<Schemas["NotificationSettings"]>;
  /** Changes the channels of the kinds listed; returns every kind's. */
  updateNotificationSettings(update: Schemas["NotificationSettingsUpdate"], idempotencyKey: string): Promise<Schemas["NotificationSettings"]>;
  /** All organizations of the user, every page. */
  listOrganizations(): Promise<Schemas["Organization"][]>;
  /** All sites of the organization, every page. */
  listSites(organizationId: string): Promise<Schemas["Site"][]>;
  /** Creates a site; the same `idempotencyKey` with the same input creates it only once. */
  createSite(organizationId: string, site: Schemas["SiteCreate"], idempotencyKey: string): Promise<Schemas["Site"]>;
  getSite(siteId: string): Promise<Schemas["Site"]>;
  /** Changes the members sent; the same `idempotencyKey` with the same input applies it once. */
  updateSite(siteId: string, update: Schemas["SiteUpdate"], idempotencyKey: string): Promise<Schemas["Site"]>;
  addHostname(siteId: string, hostname: string, idempotencyKey: string): Promise<Schemas["Hostname"]>;
  removeHostname(siteId: string, hostname: string, idempotencyKey: string): Promise<void>;
  listTrackingKeys(siteId: string): Promise<Schemas["TrackingKey"][]>;
  /** Adds an environment with its own tracking key. Owners and admins only. */
  createEnvironment(siteId: string, name: string, idempotencyKey: string): Promise<Schemas["TrackingKey"]>;
  /** Deletes an environment with its key and requests the deletion of its data. Not production. Owners and admins only. */
  deleteEnvironment(siteId: string, environment: string, idempotencyKey: string): Promise<Schemas["DeletionRequest"]>;
  /** Issues a new key; the previous one keeps working for `previousKeyGraceHours`. */
  rotateTrackingKey(
    siteId: string,
    environment: string,
    previousKeyGraceHours: number,
    idempotencyKey: string,
  ): Promise<Schemas["TrackingKey"]>;
  /** Requests the deletion of the signed-in user's account, which is blocked at once. */
  deleteMe(idempotencyKey: string): Promise<Schemas["DeletionRequest"]>;
  /** Records that the user accepted this version of the terms of service. */
  acceptTerms(version: string): Promise<Schemas["User"]>;
  /** The site's privacy settings: its excluded paths and IP ranges. */
  getSitePrivacy(siteId: string): Promise<Schemas["SitePrivacy"]>;
  /** Replaces the lists sent; the same `idempotencyKey` with the same input applies it once. */
  updateSitePrivacy(
    siteId: string,
    update: Schemas["SitePrivacyUpdate"],
    idempotencyKey: string,
  ): Promise<Schemas["SitePrivacy"]>;
  /** Requests the deletion of a site; the site disappears at once. */
  deleteSite(siteId: string, idempotencyKey: string): Promise<Schemas["DeletionRequest"]>;
  getInstallation(siteId: string): Promise<Schemas["Installation"]>;
  getAggregate(siteId: string, query: AggregateQuery): Promise<Schemas["StatsAggregate"]>;
  getTimeseries(siteId: string, query: TimeseriesQuery): Promise<Schemas["StatsTimeseries"]>;
  getBreakdown(siteId: string, query: BreakdownQuery): Promise<Schemas["StatsBreakdown"]>;
  /** One page of custom events by name. */
  getEvents(siteId: string, query: EventsQuery): Promise<Schemas["StatsEvents"]>;
  /** One page of the entry pages, exit pages, time on page and scroll depth of the visits in the range. */
  getPages(siteId: string, query: PagesQuery): Promise<Schemas["StatsPages"]>;
  /** Visitors now in the environment, production if omitted. */
  getRealtime(siteId: string, environment?: string): Promise<Schemas["StatsRealtime"]>;
  /** Visitors now, and the pageviews per minute, top pages and top sources of the last 30 minutes. */
  getLive(siteId: string, environment?: string, filter?: string[]): Promise<Schemas["StatsLive"]>;
  /** The site's saved segments, sorted by name. */
  listSegments(siteId: string): Promise<Schemas["Segment"][]>;
  /** Saves a filter combination; the same `idempotencyKey` with the same input saves it once. */
  createSegment(siteId: string, segment: Schemas["SegmentCreate"], idempotencyKey: string): Promise<Schemas["Segment"]>;
  deleteSegment(siteId: string, segmentId: string, idempotencyKey: string): Promise<void>;
  /** The site's annotations, sorted by date. */
  listAnnotations(siteId: string): Promise<Schemas["Annotation"][]>;
  /** Adds an annotation; the same `idempotencyKey` with the same input adds it once. */
  createAnnotation(
    siteId: string,
    annotation: Schemas["AnnotationCreate"],
    idempotencyKey: string,
  ): Promise<Schemas["Annotation"]>;
  updateAnnotation(
    siteId: string,
    annotationId: string,
    update: Schemas["AnnotationUpdate"],
    idempotencyKey: string,
  ): Promise<Schemas["Annotation"]>;
  deleteAnnotation(siteId: string, annotationId: string, idempotencyKey: string): Promise<void>;
  /** The conversions of each goal of the site in the range, in the order of the goal list. */
  getConversions(siteId: string, query: ConversionsQuery): Promise<Schemas["StatsConversions"]>;
  /** The revenue of the range in the site's reporting currency, with totals per original currency. */
  getRevenue(siteId: string, query: RevenueQuery): Promise<Schemas["StatsRevenue"]>;
  /** The organization's API keys that are not revoked, newest first, without their secrets (API keys tag). */
  listApiKeys(organizationId: string): Promise<Schemas["ApiKey"][]>;
  /** Creates an API key and returns its secret, shown only once. Owners and admins only; no Idempotency-Key. */
  createApiKey(organizationId: string, key: Schemas["ApiKeyCreate"]): Promise<Schemas["ApiKeySecret"]>;
  /** Replaces an API key's secret; the previous one works for `graceHours`. Owners and admins only. */
  rotateApiKey(organizationId: string, keyId: string, graceHours: number): Promise<Schemas["ApiKeySecret"]>;
  /** Revokes an API key at once. Owners and admins only. */
  revokeApiKey(organizationId: string, keyId: string, idempotencyKey: string): Promise<void>;
  /** The site's goals, sorted by name. */
  listGoals(siteId: string): Promise<Schemas["Goal"][]>;
  /** Creates a goal; the same `idempotencyKey` with the same input creates it once. Owners and admins only. */
  createGoal(siteId: string, goal: Schemas["GoalInput"], idempotencyKey: string): Promise<Schemas["Goal"]>;
  /** Replaces a goal's definition. Owners and admins only. */
  updateGoal(siteId: string, goalId: string, goal: Schemas["GoalInput"], idempotencyKey: string): Promise<Schemas["Goal"]>;
  deleteGoal(siteId: string, goalId: string, idempotencyKey: string): Promise<void>;
  /** The site's traffic and goal alert rules, oldest first (Alerts tag). */
  listAlertRules(siteId: string): Promise<Schemas["AlertRule"][]>;
  /** Adds an alert rule. Owners, admins and editors only. */
  createAlertRule(siteId: string, rule: Schemas["AlertRuleInput"], idempotencyKey: string): Promise<Schemas["AlertRule"]>;
  deleteAlertRule(siteId: string, ruleId: string, idempotencyKey: string): Promise<void>;
  /** The visits at each step of a funnel in the range (contracts/openapi.yaml, `getStatsFunnel`). */
  getFunnelStats(siteId: string, funnelId: string, query: FunnelQuery): Promise<Schemas["StatsFunnel"]>;
  /** The site's funnels, sorted by name (Funnels tag). */
  listFunnels(siteId: string): Promise<Schemas["Funnel"][]>;
  /** Creates a funnel; owners and admins only. */
  createFunnel(siteId: string, funnel: Schemas["FunnelInput"], idempotencyKey: string): Promise<Schemas["Funnel"]>;
  /** Replaces a funnel's name and steps; owners and admins only. */
  updateFunnel(
    siteId: string,
    funnelId: string,
    funnel: Schemas["FunnelInput"],
    idempotencyKey: string,
  ): Promise<Schemas["Funnel"]>;
  /** Deletes a funnel; owners and admins only. */
  deleteFunnel(siteId: string, funnelId: string, idempotencyKey: string): Promise<void>;
  /** The site's custom reports, sorted by name (Reports tag). */
  listReports(siteId: string): Promise<Schemas["Report"][]>;
  /** Saves a custom report; every member may. */
  createReport(siteId: string, report: Schemas["ReportInput"], idempotencyKey: string): Promise<Schemas["Report"]>;
  /** Replaces a report's name and definition; its creator, admins and owners only. */
  updateReport(
    siteId: string,
    reportId: string,
    report: Schemas["ReportInput"],
    idempotencyKey: string,
  ): Promise<Schemas["Report"]>;
  /** Deletes a report; its creator, admins and owners only. */
  deleteReport(siteId: string, reportId: string, idempotencyKey: string): Promise<void>;
  /** The site's email report schedules, with each recipient's status; owners and admins only. */
  listReportSchedules(siteId: string): Promise<Schemas["ReportSchedule"][]>;
  /** Schedules a report by email; addresses that are not members get a confirmation email first. */
  createReportSchedule(
    siteId: string,
    schedule: Schemas["ReportScheduleInput"],
    idempotencyKey: string,
  ): Promise<Schemas["ReportSchedule"]>;
  /** Replaces a schedule's report, frequency and recipients. */
  updateReportSchedule(
    siteId: string,
    scheduleId: string,
    schedule: Schemas["ReportScheduleInput"],
    idempotencyKey: string,
  ): Promise<Schemas["ReportSchedule"]>;
  /** Stops a schedule. */
  deleteReportSchedule(siteId: string, scheduleId: string, idempotencyKey: string): Promise<void>;
  /** Confirms an address with the token of its confirmation email; no session needed. */
  confirmReportEmails(token: string): Promise<Schemas["ReportEmailSubscription"]>;
  /** Stops a schedule's emails to an address with the token of its unsubscribe link; no session needed. */
  unsubscribeReportEmails(token: string): Promise<Schemas["ReportEmailSubscription"]>;
  /** The site's shared dashboard links, newest first; owners and admins only (Sharing tag). */
  listSharedLinks(siteId: string): Promise<Schemas["SharedLink"][]>;
  /** Creates a shared link; its token is in this answer only. */
  createSharedLink(
    siteId: string,
    link: Schemas["SharedLinkInput"],
    idempotencyKey: string,
  ): Promise<Schemas["SharedLinkCreated"]>;
  /** Revokes a shared link; it stops working at once. */
  revokeSharedLink(siteId: string, linkId: string, idempotencyKey: string): Promise<void>;
  /** What a shared link shows, without numbers; no session needed. */
  describeSharedDashboard(token: string): Promise<Schemas["SharedDashboardInfo"]>;
  /** The numbers of a shared link's views; no session needed. */
  viewSharedDashboard(request: Schemas["SharedDashboardRequest"]): Promise<Schemas["SharedDashboard"]>;
  /** The numbers of an unsaved definition, as the matching Stats API operation gives them (`previewReport`). */
  previewReport(
    siteId: string,
    definition: Schemas["ReportDefinition"],
    idempotencyKey: string,
  ): Promise<Schemas["ReportResults"]>;
  getUsage(organizationId: string, query: UsageQuery): Promise<Schemas["Usage"]>;
  getQuota(organizationId: string): Promise<Schemas["Quota"]>;
  getBilling(organizationId: string): Promise<Schemas["Billing"]>;
  createCheckoutSession(organizationId: string, planId: string, idempotencyKey: string): Promise<Schemas["BillingRedirect"]>;
  createPortalSession(organizationId: string, idempotencyKey: string): Promise<Schemas["BillingRedirect"]>;
  listInvoices(organizationId: string): Promise<Schemas["InvoiceList"]>;
  /** One page of the events of an environment received in the last 7 days, newest first (Event Explorer tag). */
  listExplorerEvents(siteId: string, query: ExplorerEventsQuery): Promise<Schemas["ExplorerEventPage"]>;
  /** One page of the rejected and warned events of an environment, newest first (Diagnostics tag). */
  listDiagnostics(siteId: string, query: DiagnosticsQuery): Promise<Schemas["DiagnosticPage"]>;
  /** The latest version of every event schema of the site, by event name, every page (Event schemas tag). */
  listEventSchemas(siteId: string): Promise<Schemas["EventSchema"][]>;
  /** The latest version of an event schema. */
  getEventSchema(siteId: string, eventName: string): Promise<Schemas["EventSchema"]>;
  /** Every version of an event schema, newest first, every page. */
  listEventSchemaVersions(siteId: string, eventName: string): Promise<Schemas["EventSchema"][]>;
  /** Creates an event schema, version 1. Owners and admins only. */
  createEventSchema(siteId: string, schema: Schemas["EventSchemaCreate"], idempotencyKey: string): Promise<Schemas["EventSchema"]>;
  /** Changes an event schema, which adds a version. Owners and admins only. */
  updateEventSchema(
    siteId: string,
    eventName: string,
    update: Schemas["EventSchemaUpdate"],
    idempotencyKey: string,
  ): Promise<Schemas["EventSchema"]>;
  /** Deletes an event schema with all its versions. Owners and admins only. */
  deleteEventSchema(siteId: string, eventName: string, idempotencyKey: string): Promise<void>;
  /** The site's environments with their validation modes, by name. */
  listEnvironments(siteId: string): Promise<Schemas["Environment"][]>;
  /** Sets an environment's validation mode. Owners and admins only. */
  updateEnvironment(
    siteId: string,
    environment: string,
    validationMode: Schemas["ValidationMode"],
    idempotencyKey: string,
  ): Promise<Schemas["Environment"]>;
  /** The event names the site sent, of every environment (Observed events tag). */
  listObservedEvents(siteId: string): Promise<Schemas["ObservedEventSummary"][]>;
  /** The properties seen with an event name, of every environment. */
  getObservedEvent(siteId: string, eventName: string): Promise<Schemas["ObservedEvent"]>;
  /** An environment's stored, warned, rejected and duplicate events per event name and its metered days (Data quality tag). */
  getDataQuality(siteId: string, query: DataQualityQuery): Promise<Schemas["DataQuality"]>;
  /** The local dates of the last days on which an environment stored far more events than normal (Data quality tag). */
  listTrafficSpikes(siteId: string, query: TrafficSpikesQuery): Promise<Schemas["TrafficSpikes"]>;
  /** Requests the deletion of the site's events that match the criteria; they are hidden within a minute. */
  createDeletionRequest(
    siteId: string,
    criteria: Schemas["DeletionCriteria"],
    idempotencyKey: string,
  ): Promise<Schemas["DeletionRequest"]>;
  /** The site's newest data deletions (at most 100): the open ones, and those that ended less than 90 days ago. */
  listDeletionRequests(siteId: string): Promise<Schemas["DeletionRequest"][]>;
  /** The site's newest exports (at most 100). */
  listExports(siteId: string): Promise<Schemas["Export"][]>;
  /** Queues an export; owners and admins only. */
  createExport(siteId: string, body: Schemas["ExportCreate"], idempotencyKey: string): Promise<Schemas["Export"]>;
  /** Cancels a queued or running export, or deletes the file of a finished one. */
  deleteExport(exportId: string, idempotencyKey: string): Promise<void>;
  listExportSchedules(siteId: string): Promise<Schemas["ExportSchedule"][]>;
  createExportSchedule(
    siteId: string,
    body: Schemas["ExportScheduleCreate"],
    idempotencyKey: string,
  ): Promise<Schemas["ExportSchedule"]>;
  deleteExportSchedule(scheduleId: string, idempotencyKey: string): Promise<void>;
  /** The site's newest imports (at most 100). */
  listImports(siteId: string): Promise<Schemas["Import"][]>;
  /** Creates an import awaiting its upload; the answer carries the upload link. */
  createImport(siteId: string, body: Schemas["ImportCreate"], idempotencyKey: string): Promise<Schemas["Import"]>;
  /** Queues an uploaded import. */
  startImport(importId: string, idempotencyKey: string): Promise<Schemas["Import"]>;
  /** Cancels an import that is not running. */
  deleteImport(importId: string, idempotencyKey: string): Promise<void>;
  /** A page of the organization's audit records, newest first; owners and admins only. */
  listAuditRecords(organizationId: string, query: AuditQuery): Promise<Schemas["AuditRecordPage"]>;
  /** The organization's support access grants of the last 90 days, newest first. Owners and admins. */
  listSupportGrants(organizationId: string): Promise<Schemas["SupportGrant"][]>;
  /** Grants staff read-only access to one site or every site for a number of hours. Owners only. */
  createSupportGrant(organizationId: string, grant: Schemas["SupportGrantCreate"], idempotencyKey: string): Promise<Schemas["SupportGrant"]>;
  /** Ends a grant at once. Owners only. */
  revokeSupportGrant(organizationId: string, grantId: string, idempotencyKey: string): Promise<Schemas["SupportGrant"]>;
  /** Suspensions of event collection, those in force first. Every member. */
  listSuspensions(organizationId: string): Promise<Schemas["Suspension"][]>;
  /** The organization's members, owners first (Team tag). */
  listMembers(organizationId: string): Promise<Schemas["Member"][]>;
  /** Gives a member another role; owners and admins only. */
  updateMember(organizationId: string, userId: string, role: Schemas["Role"], idempotencyKey: string): Promise<Schemas["Member"]>;
  /** Removes a member from the organization; owners and admins only. */
  removeMember(organizationId: string, userId: string, idempotencyKey: string): Promise<void>;
  /** Ends the caller's own membership. */
  leaveOrganization(organizationId: string, idempotencyKey: string): Promise<void>;
  /** The organization's open invitations, newest first; owners and admins only. */
  listInvitations(organizationId: string): Promise<Schemas["Invitation"][]>;
  /** Invites an address; the backend emails the link. */
  createInvitation(organizationId: string, invitation: Schemas["InvitationCreate"], idempotencyKey: string): Promise<Schemas["Invitation"]>;
  /** Sends an invitation again with a new link, valid for another 7 days. */
  resendInvitation(organizationId: string, invitationId: string, idempotencyKey: string): Promise<Schemas["Invitation"]>;
  /** Ends an invitation; its link stops working. */
  revokeInvitation(organizationId: string, invitationId: string, idempotencyKey: string): Promise<void>;
  /** What an invitation link offers, for the signed-in user. */
  describeInvitation(token: string): Promise<Schemas["InvitationPreview"]>;
  /** Accepts an invitation as the signed-in user, whose verified email must be the invited address. */
  acceptInvitation(token: string, idempotencyKey: string): Promise<Schemas["Organization"]>;
}

let source: DataSource | undefined;
let publicSource: DataSource | undefined;

/**
 * The data source: the backend at `BACKEND_URL` with the signed-in user's access token, through the
 * client generated from the contract. With API_MOCKING=enabled (`pnpm dev`, `pnpm start`, the tests)
 * the MSW handlers in src/mocks answer instead (src/mocks/fetch.ts). Both go through the same client
 * wrapper (src/lib/api/backend.ts), so logging and error handling are the same.
 *
 * Data belongs to the signed-in user, so it is loaded per request: `connection()` tells Next.js, so a
 * build never reads `BACKEND_URL` or calls the backend, and the mock's random request id is allowed.
 */
export async function getDataSource(): Promise<DataSource> {
  await connection();
  if (!source) {
    const client =
      process.env.API_MOCKING === "enabled"
        ? createBackendClient({ baseUrl: "http://api.mock", fetch: (await import("@/mocks/fetch")).mockFetch })
        : createBackendClient({ baseUrl: backendUrl(), getAccessToken: accessToken });
    source = createApiSource(client);
  }
  return source;
}

/**
 * The data source for the pages anyone may open, such as the links in report emails: the same backend, never with an
 * access token, so a signed-in visitor's expired session cannot fail a call that needs none.
 */
export async function getPublicDataSource(): Promise<DataSource> {
  await connection();
  if (!publicSource) {
    const client =
      process.env.API_MOCKING === "enabled"
        ? createBackendClient({ baseUrl: "http://api.mock", fetch: (await import("@/mocks/fetch")).mockFetch })
        : createBackendClient({ baseUrl: backendUrl() });
    publicSource = createApiSource(client);
  }
  return publicSource;
}

/** The signed-in user's access token, read from the session cookie of the current request. */
async function accessToken(): Promise<string | undefined> {
  const { getAccessToken } = await import("@/lib/auth/session");
  return (await getAccessToken()) ?? undefined;
}
