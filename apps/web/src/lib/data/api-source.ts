import type { ApiClient } from "@openmetrics/api-client";
import { callBackend } from "@/lib/api/backend";
import type { DataSource } from "@/lib/data/source";

/** Pages are followed up to this limit, so a broken cursor cannot loop forever. */
const MAX_PAGES = 50;

async function allPages<T>(
  fetchPage: (cursor: string | undefined) => Promise<{ data: T[]; next_cursor: string | null }>,
): Promise<T[]> {
  const items: T[] = [];
  let cursor: string | undefined;
  for (let page = 0; page < MAX_PAGES; page++) {
    const result = await fetchPage(cursor);
    items.push(...result.data);
    if (!result.next_cursor) return items;
    cursor = result.next_cursor;
  }
  throw new Error(`Stopped after ${MAX_PAGES} pages`);
}

/**
 * The data source over the API, through the client generated from contracts/openapi.yaml (made by
 * `createBackendClient`, which adds the access token and logging). Every call goes through
 * `callBackend`, which turns error responses into errors error.tsx can explain.
 */
export function createApiSource(client: ApiClient): DataSource {

  return {
    getMe: () => callBackend(client.GET("/api/v1/me")),
    updateMe: (update) => callBackend(client.PATCH("/api/v1/me", { body: update })),
    acceptTerms: (version) => callBackend(client.POST("/api/v1/me/terms", { body: { version } })),

    deleteMe: (idempotencyKey) =>
      callBackend(client.DELETE("/api/v1/me", { params: { header: { "Idempotency-Key": idempotencyKey } } })),

    listOrganizations: () =>
      allPages((cursor) => callBackend(client.GET("/api/v1/organizations", { params: { query: { cursor, limit: 100 } } }))),

    createOrganization: (organization, idempotencyKey) =>
      callBackend(
        client.POST("/api/v1/organizations", {
          params: { header: { "Idempotency-Key": idempotencyKey } },
          body: organization,
        }),
      ),

    updateOrganization: (organizationId, update, idempotencyKey) =>
      callBackend(
        client.PATCH("/api/v1/organizations/{organization_id}", {
          params: { path: { organization_id: organizationId }, header: { "Idempotency-Key": idempotencyKey } },
          body: update,
        }),
      ),

    deleteOrganization: (organizationId, idempotencyKey) =>
      callBackend(
        client.DELETE("/api/v1/organizations/{organization_id}", {
          params: { path: { organization_id: organizationId }, header: { "Idempotency-Key": idempotencyKey } },
        }),
      ),

    listSessions: async () => (await callBackend(client.GET("/api/v1/me/sessions"))).data,

    endSession: async (sessionId, idempotencyKey) => {
      await callBackend(
        client.DELETE("/api/v1/me/sessions/{session_id}", {
          params: { path: { session_id: sessionId }, header: { "Idempotency-Key": idempotencyKey } },
        }),
      );
    },

    endSessions: async (except, idempotencyKey) => {
      await callBackend(
        client.DELETE("/api/v1/me/sessions", {
          params: { query: except ? { except } : {}, header: { "Idempotency-Key": idempotencyKey } },
        }),
      );
    },

    listNotifications: () => callBackend(client.GET("/api/v1/me/notifications")),

    markNotificationsRead: async (read, idempotencyKey) => {
      await callBackend(
        client.POST("/api/v1/me/notifications/read", {
          params: { header: { "Idempotency-Key": idempotencyKey } },
          body: read,
        }),
      );
    },

    getNotificationSettings: () => callBackend(client.GET("/api/v1/me/notification-settings")),

    updateNotificationSettings: (update, idempotencyKey) =>
      callBackend(
        client.PUT("/api/v1/me/notification-settings", {
          params: { header: { "Idempotency-Key": idempotencyKey } },
          body: update,
        }),
      ),

    listSites: (organizationId) =>
      allPages((cursor) =>
        callBackend(
          client.GET("/api/v1/organizations/{organization_id}/sites", {
            params: { path: { organization_id: organizationId }, query: { cursor, limit: 100 } },
          }),
        ),
      ),

    createSite: (organizationId, site, idempotencyKey) =>
      callBackend(
        client.POST("/api/v1/organizations/{organization_id}/sites", {
          params: { path: { organization_id: organizationId }, header: { "Idempotency-Key": idempotencyKey } },
          body: site,
        }),
      ),

    getSite: (siteId) => callBackend(client.GET("/api/v1/sites/{site_id}", { params: { path: { site_id: siteId } } })),

    updateSite: (siteId, update, idempotencyKey) =>
      callBackend(
        client.PATCH("/api/v1/sites/{site_id}", {
          params: { path: { site_id: siteId }, header: { "Idempotency-Key": idempotencyKey } },
          body: update,
        }),
      ),

    addHostname: (siteId, hostname, idempotencyKey) =>
      callBackend(
        client.POST("/api/v1/sites/{site_id}/hostnames", {
          params: { path: { site_id: siteId }, header: { "Idempotency-Key": idempotencyKey } },
          body: { hostname },
        }),
      ),

    removeHostname: async (siteId, hostname, idempotencyKey) => {
      await callBackend(
        client.DELETE("/api/v1/sites/{site_id}/hostnames/{hostname}", {
          params: { path: { site_id: siteId, hostname }, header: { "Idempotency-Key": idempotencyKey } },
        }),
      );
    },

    listTrackingKeys: async (siteId) =>
      (await callBackend(client.GET("/api/v1/sites/{site_id}/tracking-keys", { params: { path: { site_id: siteId } } }))).data,

    createEnvironment: (siteId, name, idempotencyKey) =>
      callBackend(
        client.POST("/api/v1/sites/{site_id}/environments", {
          params: { path: { site_id: siteId }, header: { "Idempotency-Key": idempotencyKey } },
          body: { name },
        }),
      ),

    deleteEnvironment: (siteId, environment, idempotencyKey) =>
      callBackend(
        client.DELETE("/api/v1/sites/{site_id}/environments/{environment}", {
          params: { path: { site_id: siteId, environment }, header: { "Idempotency-Key": idempotencyKey } },
        }),
      ),

    rotateTrackingKey: (siteId, environment, previousKeyGraceHours, idempotencyKey) =>
      callBackend(
        client.POST("/api/v1/sites/{site_id}/tracking-keys/{environment}/rotate", {
          params: { path: { site_id: siteId, environment }, header: { "Idempotency-Key": idempotencyKey } },
          body: { previous_key_grace_hours: previousKeyGraceHours },
        }),
      ),

    deleteSite: (siteId, idempotencyKey) =>
      callBackend(
        client.DELETE("/api/v1/sites/{site_id}", {
          params: { path: { site_id: siteId }, header: { "Idempotency-Key": idempotencyKey } },
        }),
      ),

    getInstallation: (siteId) =>
      callBackend(client.GET("/api/v1/sites/{site_id}/installation", { params: { path: { site_id: siteId } } })),

    getAggregate: (siteId, query) =>
      callBackend(client.GET("/api/v1/sites/{site_id}/stats/aggregate", { params: { path: { site_id: siteId }, query } })),

    getTimeseries: (siteId, query) =>
      callBackend(client.GET("/api/v1/sites/{site_id}/stats/timeseries", { params: { path: { site_id: siteId }, query } })),

    getBreakdown: (siteId, query) =>
      callBackend(client.GET("/api/v1/sites/{site_id}/stats/breakdown", { params: { path: { site_id: siteId }, query } })),

    getEvents: (siteId, query) =>
      callBackend(client.GET("/api/v1/sites/{site_id}/stats/events", { params: { path: { site_id: siteId }, query } })),

    getPages: (siteId, query) =>
      callBackend(client.GET("/api/v1/sites/{site_id}/stats/pages", { params: { path: { site_id: siteId }, query } })),

    getRealtime: (siteId, environment) =>
      callBackend(
        client.GET("/api/v1/sites/{site_id}/stats/realtime", {
          params: { path: { site_id: siteId }, query: environment ? { environment } : {} },
        }),
      ),

    getLive: (siteId, environment, filter) =>
      callBackend(
        client.GET("/api/v1/sites/{site_id}/stats/live", {
          params: {
            path: { site_id: siteId },
            query: { ...(environment ? { environment } : {}), ...(filter?.length ? { filter } : {}) },
          },
        }),
      ),

    listSegments: async (siteId) =>
      (await callBackend(client.GET("/api/v1/sites/{site_id}/segments", { params: { path: { site_id: siteId } } }))).data,

    createSegment: (siteId, segment, idempotencyKey) =>
      callBackend(
        client.POST("/api/v1/sites/{site_id}/segments", {
          params: { path: { site_id: siteId }, header: { "Idempotency-Key": idempotencyKey } },
          body: segment,
        }),
      ),

    deleteSegment: async (siteId, segmentId, idempotencyKey) => {
      await callBackend(
        client.DELETE("/api/v1/sites/{site_id}/segments/{segment_id}", {
          params: { path: { site_id: siteId, segment_id: segmentId }, header: { "Idempotency-Key": idempotencyKey } },
        }),
      );
    },

    getSitePrivacy: (siteId) =>
      callBackend(client.GET("/api/v1/sites/{site_id}/privacy", { params: { path: { site_id: siteId } } })),

    updateSitePrivacy: (siteId, update, idempotencyKey) =>
      callBackend(
        client.PATCH("/api/v1/sites/{site_id}/privacy", {
          params: { path: { site_id: siteId }, header: { "Idempotency-Key": idempotencyKey } },
          body: update,
        }),
      ),

    listAnnotations: async (siteId) =>
      (await callBackend(client.GET("/api/v1/sites/{site_id}/annotations", { params: { path: { site_id: siteId } } })))
        .data,

    createAnnotation: (siteId, annotation, idempotencyKey) =>
      callBackend(
        client.POST("/api/v1/sites/{site_id}/annotations", {
          params: { path: { site_id: siteId }, header: { "Idempotency-Key": idempotencyKey } },
          body: annotation,
        }),
      ),

    updateAnnotation: (siteId, annotationId, update, idempotencyKey) =>
      callBackend(
        client.PATCH("/api/v1/sites/{site_id}/annotations/{annotation_id}", {
          params: {
            path: { site_id: siteId, annotation_id: annotationId },
            header: { "Idempotency-Key": idempotencyKey },
          },
          body: update,
        }),
      ),

    deleteAnnotation: async (siteId, annotationId, idempotencyKey) => {
      await callBackend(
        client.DELETE("/api/v1/sites/{site_id}/annotations/{annotation_id}", {
          params: {
            path: { site_id: siteId, annotation_id: annotationId },
            header: { "Idempotency-Key": idempotencyKey },
          },
        }),
      );
    },

    getConversions: (siteId, query) =>
      callBackend(client.GET("/api/v1/sites/{site_id}/stats/conversions", { params: { path: { site_id: siteId }, query } })),

    getRevenue: (siteId, query) =>
      callBackend(client.GET("/api/v1/sites/{site_id}/stats/revenue", { params: { path: { site_id: siteId }, query } })),

    listApiKeys: async (organizationId) =>
      (
        await callBackend(
          client.GET("/api/v1/organizations/{organization_id}/api-keys", {
            params: { path: { organization_id: organizationId } },
          }),
        )
      ).data,

    createApiKey: (organizationId, key) =>
      callBackend(
        client.POST("/api/v1/organizations/{organization_id}/api-keys", {
          params: { path: { organization_id: organizationId } },
          body: key,
        }),
      ),

    rotateApiKey: (organizationId, keyId, graceHours) =>
      callBackend(
        client.POST("/api/v1/organizations/{organization_id}/api-keys/{api_key_id}/rotate", {
          params: { path: { organization_id: organizationId, api_key_id: keyId } },
          body: { previous_key_grace_hours: graceHours },
        }),
      ),

    revokeApiKey: async (organizationId, keyId, idempotencyKey) => {
      await callBackend(
        client.DELETE("/api/v1/organizations/{organization_id}/api-keys/{api_key_id}", {
          params: {
            path: { organization_id: organizationId, api_key_id: keyId },
            header: { "Idempotency-Key": idempotencyKey },
          },
        }),
      );
    },

    listGoals: async (siteId) =>
      (await callBackend(client.GET("/api/v1/sites/{site_id}/goals", { params: { path: { site_id: siteId } } }))).data,

    createGoal: (siteId, goal, idempotencyKey) =>
      callBackend(
        client.POST("/api/v1/sites/{site_id}/goals", {
          params: { path: { site_id: siteId }, header: { "Idempotency-Key": idempotencyKey } },
          body: goal,
        }),
      ),

    updateGoal: (siteId, goalId, goal, idempotencyKey) =>
      callBackend(
        client.PUT("/api/v1/sites/{site_id}/goals/{goal_id}", {
          params: { path: { site_id: siteId, goal_id: goalId }, header: { "Idempotency-Key": idempotencyKey } },
          body: goal,
        }),
      ),

    deleteGoal: async (siteId, goalId, idempotencyKey) => {
      await callBackend(
        client.DELETE("/api/v1/sites/{site_id}/goals/{goal_id}", {
          params: { path: { site_id: siteId, goal_id: goalId }, header: { "Idempotency-Key": idempotencyKey } },
        }),
      );
    },

    listAlertRules: async (siteId) =>
      (await callBackend(client.GET("/api/v1/sites/{site_id}/alert-rules", { params: { path: { site_id: siteId } } }))).data,

    createAlertRule: (siteId, rule, idempotencyKey) =>
      callBackend(
        client.POST("/api/v1/sites/{site_id}/alert-rules", {
          params: { path: { site_id: siteId }, header: { "Idempotency-Key": idempotencyKey } },
          body: rule,
        }),
      ),

    deleteAlertRule: async (siteId, ruleId, idempotencyKey) => {
      await callBackend(
        client.DELETE("/api/v1/sites/{site_id}/alert-rules/{alert_rule_id}", {
          params: { path: { site_id: siteId, alert_rule_id: ruleId }, header: { "Idempotency-Key": idempotencyKey } },
        }),
      );
    },

    getFunnelStats: (siteId, funnelId, query) =>
      callBackend(
        client.GET("/api/v1/sites/{site_id}/stats/funnels/{funnel_id}", {
          params: { path: { site_id: siteId, funnel_id: funnelId }, query },
        }),
      ),

    listFunnels: async (siteId) =>
      (await callBackend(client.GET("/api/v1/sites/{site_id}/funnels", { params: { path: { site_id: siteId } } }))).data,

    createFunnel: (siteId, funnel, idempotencyKey) =>
      callBackend(
        client.POST("/api/v1/sites/{site_id}/funnels", {
          params: { path: { site_id: siteId }, header: { "Idempotency-Key": idempotencyKey } },
          body: funnel,
        }),
      ),

    updateFunnel: (siteId, funnelId, funnel, idempotencyKey) =>
      callBackend(
        client.PUT("/api/v1/sites/{site_id}/funnels/{funnel_id}", {
          params: { path: { site_id: siteId, funnel_id: funnelId }, header: { "Idempotency-Key": idempotencyKey } },
          body: funnel,
        }),
      ),

    deleteFunnel: async (siteId, funnelId, idempotencyKey) => {
      await callBackend(
        client.DELETE("/api/v1/sites/{site_id}/funnels/{funnel_id}", {
          params: { path: { site_id: siteId, funnel_id: funnelId }, header: { "Idempotency-Key": idempotencyKey } },
        }),
      );
    },

    listReports: async (siteId) =>
      (await callBackend(client.GET("/api/v1/sites/{site_id}/reports", { params: { path: { site_id: siteId } } }))).data,

    createReport: (siteId, report, idempotencyKey) =>
      callBackend(
        client.POST("/api/v1/sites/{site_id}/reports", {
          params: { path: { site_id: siteId }, header: { "Idempotency-Key": idempotencyKey } },
          body: report,
        }),
      ),

    updateReport: (siteId, reportId, report, idempotencyKey) =>
      callBackend(
        client.PUT("/api/v1/sites/{site_id}/reports/{report_id}", {
          params: { path: { site_id: siteId, report_id: reportId }, header: { "Idempotency-Key": idempotencyKey } },
          body: report,
        }),
      ),

    deleteReport: async (siteId, reportId, idempotencyKey) => {
      await callBackend(
        client.DELETE("/api/v1/sites/{site_id}/reports/{report_id}", {
          params: { path: { site_id: siteId, report_id: reportId }, header: { "Idempotency-Key": idempotencyKey } },
        }),
      );
    },

    listReportSchedules: async (siteId) =>
      (
        await callBackend(
          client.GET("/api/v1/sites/{site_id}/report-schedules", { params: { path: { site_id: siteId } } }),
        )
      ).data,

    createReportSchedule: (siteId, schedule, idempotencyKey) =>
      callBackend(
        client.POST("/api/v1/sites/{site_id}/report-schedules", {
          params: { path: { site_id: siteId }, header: { "Idempotency-Key": idempotencyKey } },
          body: schedule,
        }),
      ),

    updateReportSchedule: (siteId, scheduleId, schedule, idempotencyKey) =>
      callBackend(
        client.PUT("/api/v1/sites/{site_id}/report-schedules/{report_schedule_id}", {
          params: {
            path: { site_id: siteId, report_schedule_id: scheduleId },
            header: { "Idempotency-Key": idempotencyKey },
          },
          body: schedule,
        }),
      ),

    deleteReportSchedule: async (siteId, scheduleId, idempotencyKey) => {
      await callBackend(
        client.DELETE("/api/v1/sites/{site_id}/report-schedules/{report_schedule_id}", {
          params: {
            path: { site_id: siteId, report_schedule_id: scheduleId },
            header: { "Idempotency-Key": idempotencyKey },
          },
        }),
      );
    },

    confirmReportEmails: (token) => callBackend(client.POST("/api/v1/public/report-emails/confirm", { body: { token } })),

    unsubscribeReportEmails: (token) =>
      callBackend(client.POST("/api/v1/public/report-emails/unsubscribe", { body: { token } })),

    listSharedLinks: async (siteId) =>
      (await callBackend(client.GET("/api/v1/sites/{site_id}/shared-links", { params: { path: { site_id: siteId } } })))
        .data,

    createSharedLink: (siteId, link, idempotencyKey) =>
      callBackend(
        client.POST("/api/v1/sites/{site_id}/shared-links", {
          params: { path: { site_id: siteId }, header: { "Idempotency-Key": idempotencyKey } },
          body: link,
        }),
      ),

    revokeSharedLink: async (siteId, linkId, idempotencyKey) => {
      await callBackend(
        client.DELETE("/api/v1/sites/{site_id}/shared-links/{shared_link_id}", {
          params: {
            path: { site_id: siteId, shared_link_id: linkId },
            header: { "Idempotency-Key": idempotencyKey },
          },
        }),
      );
    },

    describeSharedDashboard: (token) =>
      callBackend(client.POST("/api/v1/public/shared-dashboards/describe", { body: { token } })),

    listMembers: async (organizationId) =>
      (
        await callBackend(
          client.GET("/api/v1/organizations/{organization_id}/members", { params: { path: { organization_id: organizationId } } }),
        )
      ).data,

    updateMember: (organizationId, userId, role, idempotencyKey) =>
      callBackend(
        client.PATCH("/api/v1/organizations/{organization_id}/members/{user_id}", {
          params: { path: { organization_id: organizationId, user_id: userId }, header: { "Idempotency-Key": idempotencyKey } },
          body: { role },
        }),
      ),

    removeMember: async (organizationId, userId, idempotencyKey) => {
      await callBackend(
        client.DELETE("/api/v1/organizations/{organization_id}/members/{user_id}", {
          params: { path: { organization_id: organizationId, user_id: userId }, header: { "Idempotency-Key": idempotencyKey } },
        }),
      );
    },

    leaveOrganization: async (organizationId, idempotencyKey) => {
      await callBackend(
        client.POST("/api/v1/organizations/{organization_id}/leave", {
          params: { path: { organization_id: organizationId }, header: { "Idempotency-Key": idempotencyKey } },
        }),
      );
    },

    listInvitations: async (organizationId) =>
      (
        await callBackend(
          client.GET("/api/v1/organizations/{organization_id}/invitations", {
            params: { path: { organization_id: organizationId } },
          }),
        )
      ).data,

    createInvitation: (organizationId, invitation, idempotencyKey) =>
      callBackend(
        client.POST("/api/v1/organizations/{organization_id}/invitations", {
          params: { path: { organization_id: organizationId }, header: { "Idempotency-Key": idempotencyKey } },
          body: invitation,
        }),
      ),

    resendInvitation: (organizationId, invitationId, idempotencyKey) =>
      callBackend(
        client.POST("/api/v1/organizations/{organization_id}/invitations/{invitation_id}/resend", {
          params: {
            path: { organization_id: organizationId, invitation_id: invitationId },
            header: { "Idempotency-Key": idempotencyKey },
          },
        }),
      ),

    revokeInvitation: async (organizationId, invitationId, idempotencyKey) => {
      await callBackend(
        client.DELETE("/api/v1/organizations/{organization_id}/invitations/{invitation_id}", {
          params: {
            path: { organization_id: organizationId, invitation_id: invitationId },
            header: { "Idempotency-Key": idempotencyKey },
          },
        }),
      );
    },

    describeInvitation: (token) => callBackend(client.POST("/api/v1/invitations/describe", { body: { token } })),

    acceptInvitation: (token, idempotencyKey) =>
      callBackend(
        client.POST("/api/v1/invitations/accept", {
          params: { header: { "Idempotency-Key": idempotencyKey } },
          body: { token },
        }),
      ),

    viewSharedDashboard: (request) => callBackend(client.POST("/api/v1/public/shared-dashboards/view", { body: request })),

    previewReport: (siteId, definition, idempotencyKey) =>
      callBackend(
        client.POST("/api/v1/sites/{site_id}/stats/report-preview", {
          params: { path: { site_id: siteId }, header: { "Idempotency-Key": idempotencyKey } },
          body: definition,
        }),
      ),

    getUsage: (organizationId, query) =>
      callBackend(
        client.GET("/api/v1/organizations/{organization_id}/usage", {
          params: { path: { organization_id: organizationId }, query },
        }),
      ),

    getQuota: (organizationId) =>
      callBackend(
        client.GET("/api/v1/organizations/{organization_id}/quota", {
          params: { path: { organization_id: organizationId } },
        }),
      ),

    getBilling: (organizationId) =>
      callBackend(
        client.GET("/api/v1/organizations/{organization_id}/billing", {
          params: { path: { organization_id: organizationId } },
        }),
      ),

    createCheckoutSession: (organizationId, planId, idempotencyKey) =>
      callBackend(
        client.POST("/api/v1/organizations/{organization_id}/billing/checkout", {
          params: { path: { organization_id: organizationId }, header: { "Idempotency-Key": idempotencyKey } },
          body: { plan_id: planId },
        }),
      ),

    listInvoices: (organizationId) =>
      callBackend(
        client.GET("/api/v1/organizations/{organization_id}/billing/invoices", {
          params: { path: { organization_id: organizationId } },
        }),
      ),

    createPortalSession: (organizationId, idempotencyKey) =>
      callBackend(
        client.POST("/api/v1/organizations/{organization_id}/billing/portal", {
          params: { path: { organization_id: organizationId }, header: { "Idempotency-Key": idempotencyKey } },
        }),
      ),

    listExplorerEvents: (siteId, query) =>
      callBackend(client.GET("/api/v1/sites/{site_id}/events", { params: { path: { site_id: siteId }, query } })),

    listDiagnostics: (siteId, query) =>
      callBackend(client.GET("/api/v1/sites/{site_id}/diagnostics", { params: { path: { site_id: siteId }, query } })),

    listEventSchemas: (siteId) =>
      allPages((cursor) =>
        callBackend(
          client.GET("/api/v1/sites/{site_id}/event-schemas", {
            params: { path: { site_id: siteId }, query: { cursor, limit: 100 } },
          }),
        ),
      ),

    getEventSchema: (siteId, eventName) =>
      callBackend(
        client.GET("/api/v1/sites/{site_id}/event-schemas/{event_name}", {
          params: { path: { site_id: siteId, event_name: eventName } },
        }),
      ),

    listEventSchemaVersions: (siteId, eventName) =>
      allPages((cursor) =>
        callBackend(
          client.GET("/api/v1/sites/{site_id}/event-schemas/{event_name}/versions", {
            params: { path: { site_id: siteId, event_name: eventName }, query: { cursor, limit: 100 } },
          }),
        ),
      ),

    createEventSchema: (siteId, schema, idempotencyKey) =>
      callBackend(
        client.POST("/api/v1/sites/{site_id}/event-schemas", {
          params: { path: { site_id: siteId }, header: { "Idempotency-Key": idempotencyKey } },
          body: schema,
        }),
      ),

    updateEventSchema: (siteId, eventName, update, idempotencyKey) =>
      callBackend(
        client.PUT("/api/v1/sites/{site_id}/event-schemas/{event_name}", {
          params: { path: { site_id: siteId, event_name: eventName }, header: { "Idempotency-Key": idempotencyKey } },
          body: update,
        }),
      ),

    deleteEventSchema: async (siteId, eventName, idempotencyKey) => {
      await callBackend(
        client.DELETE("/api/v1/sites/{site_id}/event-schemas/{event_name}", {
          params: { path: { site_id: siteId, event_name: eventName }, header: { "Idempotency-Key": idempotencyKey } },
        }),
      );
    },

    listEnvironments: async (siteId) =>
      (await callBackend(client.GET("/api/v1/sites/{site_id}/environments", { params: { path: { site_id: siteId } } }))).data,

    updateEnvironment: (siteId, environment, validationMode, idempotencyKey) =>
      callBackend(
        client.PATCH("/api/v1/sites/{site_id}/environments/{environment}", {
          params: { path: { site_id: siteId, environment }, header: { "Idempotency-Key": idempotencyKey } },
          body: { validation_mode: validationMode },
        }),
      ),

    listObservedEvents: async (siteId) =>
      (await callBackend(client.GET("/api/v1/sites/{site_id}/observed-events", { params: { path: { site_id: siteId } } })))
        .data,

    getObservedEvent: (siteId, eventName) =>
      callBackend(
        client.GET("/api/v1/sites/{site_id}/observed-events/{event_name}", {
          params: { path: { site_id: siteId, event_name: eventName } },
        }),
      ),

    getDataQuality: (siteId, query) =>
      callBackend(client.GET("/api/v1/sites/{site_id}/data-quality", { params: { path: { site_id: siteId }, query } })),

    listTrafficSpikes: (siteId, query) =>
      callBackend(client.GET("/api/v1/sites/{site_id}/traffic-spikes", { params: { path: { site_id: siteId }, query } })),

    createDeletionRequest: (siteId, criteria, idempotencyKey) =>
      callBackend(
        client.POST("/api/v1/sites/{site_id}/deletion-requests", {
          params: { path: { site_id: siteId }, header: { "Idempotency-Key": idempotencyKey } },
          body: criteria,
        }),
      ),

    listDeletionRequests: async (siteId) =>
      (
        await callBackend(
          client.GET("/api/v1/sites/{site_id}/deletion-requests", {
            params: { path: { site_id: siteId }, query: { limit: 100 } },
          }),
        )
      ).data,

    listExports: async (siteId) =>
      (
        await callBackend(
          client.GET("/api/v1/sites/{site_id}/exports", { params: { path: { site_id: siteId }, query: { limit: 100 } } }),
        )
      ).data,

    createExport: (siteId, body, idempotencyKey) =>
      callBackend(
        client.POST("/api/v1/sites/{site_id}/exports", {
          params: { path: { site_id: siteId }, header: { "Idempotency-Key": idempotencyKey } },
          body,
        }),
      ),

    deleteExport: async (exportId, idempotencyKey) => {
      await callBackend(
        client.DELETE("/api/v1/exports/{export_id}", {
          params: { path: { export_id: exportId }, header: { "Idempotency-Key": idempotencyKey } },
        }),
      );
    },

    listExportSchedules: async (siteId) =>
      (await callBackend(client.GET("/api/v1/sites/{site_id}/export-schedules", { params: { path: { site_id: siteId } } })))
        .data,

    createExportSchedule: (siteId, body, idempotencyKey) =>
      callBackend(
        client.POST("/api/v1/sites/{site_id}/export-schedules", {
          params: { path: { site_id: siteId }, header: { "Idempotency-Key": idempotencyKey } },
          body,
        }),
      ),

    deleteExportSchedule: async (scheduleId, idempotencyKey) => {
      await callBackend(
        client.DELETE("/api/v1/export-schedules/{export_schedule_id}", {
          params: { path: { export_schedule_id: scheduleId }, header: { "Idempotency-Key": idempotencyKey } },
        }),
      );
    },

    listImports: async (siteId) =>
      (
        await callBackend(
          client.GET("/api/v1/sites/{site_id}/imports", { params: { path: { site_id: siteId }, query: { limit: 100 } } }),
        )
      ).data,

    createImport: (siteId, body, idempotencyKey) =>
      callBackend(
        client.POST("/api/v1/sites/{site_id}/imports", {
          params: { path: { site_id: siteId }, header: { "Idempotency-Key": idempotencyKey } },
          body,
        }),
      ),

    startImport: (importId, idempotencyKey) =>
      callBackend(
        client.POST("/api/v1/imports/{import_id}/start", {
          params: { path: { import_id: importId }, header: { "Idempotency-Key": idempotencyKey } },
        }),
      ),

    deleteImport: async (importId, idempotencyKey) => {
      await callBackend(
        client.DELETE("/api/v1/imports/{import_id}", {
          params: { path: { import_id: importId }, header: { "Idempotency-Key": idempotencyKey } },
        }),
      );
    },

    listAuditRecords: (organizationId, query) =>
      callBackend(
        client.GET("/api/v1/organizations/{organization_id}/audit-log", {
          params: { path: { organization_id: organizationId }, query },
        }),
      ),

    listSupportGrants: async (organizationId) =>
      (
        await callBackend(
          client.GET("/api/v1/organizations/{organization_id}/support-access", {
            params: { path: { organization_id: organizationId } },
          }),
        )
      ).data,

    createSupportGrant: (organizationId, grant, idempotencyKey) =>
      callBackend(
        client.POST("/api/v1/organizations/{organization_id}/support-access", {
          params: { path: { organization_id: organizationId }, header: { "Idempotency-Key": idempotencyKey } },
          body: grant,
        }),
      ),

    revokeSupportGrant: (organizationId, grantId, idempotencyKey) =>
      callBackend(
        client.POST("/api/v1/organizations/{organization_id}/support-access/{grant_id}/revoke", {
          params: {
            path: { organization_id: organizationId, grant_id: grantId },
            header: { "Idempotency-Key": idempotencyKey },
          },
        }),
      ),

    listSuspensions: async (organizationId) =>
      (
        await callBackend(
          client.GET("/api/v1/organizations/{organization_id}/suspensions", {
            params: { path: { organization_id: organizationId } },
          }),
        )
      ).data,
  };
}
