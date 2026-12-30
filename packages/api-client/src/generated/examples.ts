// This file is generated from contracts/openapi.yaml by packages/api-client/scripts/generate.mjs.
// Do not edit it by hand. Run `pnpm --filter @openmetrics/api-client generate` after changing the contract.

import type { operations } from "./schema";

/** The JSON body of an operation's response with the given status. */
export type JsonBody<Op extends keyof operations, Status extends keyof operations[Op]["responses"]> =
  operations[Op]["responses"][Status] extends { content: { "application/json": infer Body } } ? Body : never;

/**
 * Every operation of the contract with its method, path (OpenAPI template, for example
 * `/api/v1/sites/{site_id}`), success status, whether secret API keys may call it (the
 * `apiKey` security scheme) and the example bodies of that response, keyed by example name.
 * Operations without a response body (for example `204`) have no `examples`.
 */
export const operationExamples = {
  getMe: {
    method: "get",
    path: "/api/v1/me",
    status: 200,
    apiKey: false,
    examples: {
      "user": {
        "id": "0193b9e8-3c2a-7b10-8a21-9f0e1d2c3b4a",
        "email": "ada@example.com",
        "display_name": "Ada Lovelace",
        "locale": "en",
        "account_management_url": "https://auth.open-metrics.com/ui/console/users/me",
        "terms": {
          "version": "2027-01-15",
          "accepted_at": "2027-01-15T10:00:00Z"
        },
        "created_at": "2026-12-13T09:00:00Z"
      } satisfies JsonBody<"getMe", 200>,
    },
  },
  updateMe: {
    method: "patch",
    path: "/api/v1/me",
    status: 200,
    apiKey: false,
    examples: {
      "user": {
        "id": "0193b9e8-3c2a-7b10-8a21-9f0e1d2c3b4a",
        "email": "ada@example.com",
        "display_name": "Ada Lovelace",
        "locale": "de",
        "account_management_url": "https://auth.open-metrics.com/ui/console/users/me",
        "terms": {
          "version": "2027-01-15",
          "accepted_at": "2027-01-15T10:00:00Z"
        },
        "created_at": "2026-12-13T09:00:00Z"
      } satisfies JsonBody<"updateMe", 200>,
    },
  },
  deleteMe: {
    method: "delete",
    path: "/api/v1/me",
    status: 202,
    apiKey: false,
    examples: {
      "account": {
        "id": "0193ba10-7e8f-7a90-8b1c-2d3e4f5a6b70",
        "scope": "account",
        "site_id": null,
        "criteria": null,
        "status": "requested",
        "requested_at": "2026-12-13T12:00:00Z",
        "delete_by": "2026-12-20T12:00:00Z",
        "completed_at": null
      } satisfies JsonBody<"deleteMe", 202>,
    },
  },
  acceptTerms: {
    method: "post",
    path: "/api/v1/me/terms",
    status: 200,
    apiKey: false,
    examples: {
      "user": {
        "id": "0193b9e8-3c2a-7b10-8a21-9f0e1d2c3b4a",
        "email": "ada@example.com",
        "display_name": "Ada Lovelace",
        "locale": "en",
        "account_management_url": "https://auth.open-metrics.com/ui/console/users/me",
        "terms": {
          "version": "2027-01-15",
          "accepted_at": "2027-01-20T08:30:00Z"
        },
        "created_at": "2026-12-13T09:00:00Z"
      } satisfies JsonBody<"acceptTerms", 200>,
    },
  },
  listNotifications: {
    method: "get",
    path: "/api/v1/me/notifications",
    status: 200,
    apiKey: false,
    examples: {
      "notifications": {
        "data": [
          {
            "id": "0193bb10-1a2b-7c3d-8e4f-5a6b7c8d9e01",
            "kind": "usage_soft",
            "organization_id": "0193b9e8-4f10-7a21-9b32-0c4d5e6f7a80",
            "title": "Acme: 80% of the production event allowance used",
            "body": "812,000 of 1,000,000 billable events this month.",
            "link": "/billing",
            "created_at": "2026-12-20T05:10:00Z",
            "read_at": null
          },
          {
            "id": "0193bb10-1a2b-7c3d-8e4f-5a6b7c8d9e02",
            "kind": "alert_traffic",
            "organization_id": "0193b9e8-4f10-7a21-9b32-0c4d5e6f7a80",
            "title": "Shop: visitors down 62% on 18 December 2026",
            "body": "Shop had 1,204 visitors on 18 December 2026, against a daily mean of 3,170 in the seven days before. The rule fires at 50% below the mean.",
            "link": "/?site=0193b9f0-1c2d-7e3f-8a4b-5c6d7e8f9a0b",
            "created_at": "2026-12-19T05:00:00Z",
            "read_at": "2026-12-19T08:31:00Z"
          }
        ],
        "unread_count": 1
      } satisfies JsonBody<"listNotifications", 200>,
    },
  },
  markNotificationsRead: {
    method: "post",
    path: "/api/v1/me/notifications/read",
    status: 204,
    apiKey: false,
  },
  getNotificationSettings: {
    method: "get",
    path: "/api/v1/me/notification-settings",
    status: 200,
    apiKey: false,
    examples: {
      "settings": {
        "settings": [
          {
            "kind": "usage_soft",
            "email": true,
            "in_app": true,
            "required": false
          },
          {
            "kind": "usage_grace",
            "email": true,
            "in_app": true,
            "required": false
          },
          {
            "kind": "usage_hard",
            "email": true,
            "in_app": true,
            "required": true
          },
          {
            "kind": "billing_trial_ending",
            "email": true,
            "in_app": true,
            "required": true
          },
          {
            "kind": "billing_early_access_ending",
            "email": true,
            "in_app": true,
            "required": true
          },
          {
            "kind": "billing_payment_failed",
            "email": true,
            "in_app": true,
            "required": true
          },
          {
            "kind": "billing_ended",
            "email": true,
            "in_app": true,
            "required": true
          },
          {
            "kind": "team_invited",
            "email": false,
            "in_app": true,
            "required": false
          },
          {
            "kind": "team_role_changed",
            "email": true,
            "in_app": true,
            "required": false
          },
          {
            "kind": "alert_traffic",
            "email": false,
            "in_app": true,
            "required": false
          },
          {
            "kind": "alert_goal",
            "email": true,
            "in_app": true,
            "required": false
          }
        ]
      } satisfies JsonBody<"getNotificationSettings", 200>,
    },
  },
  updateNotificationSettings: {
    method: "put",
    path: "/api/v1/me/notification-settings",
    status: 200,
    apiKey: false,
    examples: {
      "settings": {
        "settings": [
          {
            "kind": "usage_soft",
            "email": true,
            "in_app": true,
            "required": false
          },
          {
            "kind": "usage_grace",
            "email": true,
            "in_app": true,
            "required": false
          },
          {
            "kind": "usage_hard",
            "email": true,
            "in_app": true,
            "required": true
          },
          {
            "kind": "billing_trial_ending",
            "email": true,
            "in_app": true,
            "required": true
          },
          {
            "kind": "billing_early_access_ending",
            "email": true,
            "in_app": true,
            "required": true
          },
          {
            "kind": "billing_payment_failed",
            "email": true,
            "in_app": true,
            "required": true
          },
          {
            "kind": "billing_ended",
            "email": true,
            "in_app": true,
            "required": true
          },
          {
            "kind": "team_invited",
            "email": false,
            "in_app": true,
            "required": false
          },
          {
            "kind": "team_role_changed",
            "email": true,
            "in_app": true,
            "required": false
          },
          {
            "kind": "alert_traffic",
            "email": false,
            "in_app": true,
            "required": false
          },
          {
            "kind": "alert_goal",
            "email": true,
            "in_app": true,
            "required": false
          }
        ]
      } satisfies JsonBody<"updateNotificationSettings", 200>,
    },
  },
  listSessions: {
    method: "get",
    path: "/api/v1/me/sessions",
    status: 200,
    apiKey: false,
    examples: {
      "sessions": {
        "data": [
          {
            "id": "301234567890123456",
            "device": "Mozilla/5.0 (Macintosh; Intel Mac OS X 14_6) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/18.0 Safari/605.1.15",
            "created_at": "2026-12-27T08:00:00Z",
            "last_used_at": "2026-12-28T09:15:00Z"
          },
          {
            "id": "301234567890123457",
            "device": "Mozilla/5.0 (X11; Linux x86_64; rv:133.0) Gecko/20100101 Firefox/133.0",
            "created_at": "2026-12-20T17:30:00Z",
            "last_used_at": "2026-12-21T07:45:00Z"
          }
        ]
      } satisfies JsonBody<"listSessions", 200>,
    },
  },
  endSessions: {
    method: "delete",
    path: "/api/v1/me/sessions",
    status: 204,
    apiKey: false,
  },
  endSession: {
    method: "delete",
    path: "/api/v1/me/sessions/{session_id}",
    status: 204,
    apiKey: false,
  },
  listOrganizations: {
    method: "get",
    path: "/api/v1/organizations",
    status: 200,
    apiKey: false,
    examples: {
      "organizations": {
        "data": [
          {
            "id": "0193b9e8-4f10-7a21-9b32-0c4d5e6f7a80",
            "name": "Example Ltd",
            "role": "owner",
            "require_mfa": false,
            "created_at": "2026-12-13T09:00:00Z"
          }
        ],
        "next_cursor": null
      } satisfies JsonBody<"listOrganizations", 200>,
    },
  },
  createOrganization: {
    method: "post",
    path: "/api/v1/organizations",
    status: 201,
    apiKey: false,
    examples: {
      "client": {
        "id": "0193c2a0-1b2c-7d3e-8f4a-5b6c7d8e9f01",
        "name": "Client Ltd",
        "role": "owner",
        "require_mfa": false,
        "created_at": "2026-12-28T12:00:00Z"
      } satisfies JsonBody<"createOrganization", 201>,
    },
  },
  getOrganization: {
    method: "get",
    path: "/api/v1/organizations/{organization_id}",
    status: 200,
    apiKey: false,
    examples: {
      "organization": {
        "id": "0193b9e8-4f10-7a21-9b32-0c4d5e6f7a80",
        "name": "Example Ltd",
        "role": "owner",
        "require_mfa": false,
        "created_at": "2026-12-13T09:00:00Z"
      } satisfies JsonBody<"getOrganization", 200>,
    },
  },
  updateOrganization: {
    method: "patch",
    path: "/api/v1/organizations/{organization_id}",
    status: 200,
    apiKey: false,
    examples: {
      "require_mfa": {
        "id": "0193b9e8-4f10-7a21-9b32-0c4d5e6f7a80",
        "name": "Example Ltd",
        "role": "owner",
        "require_mfa": true,
        "created_at": "2026-12-13T09:00:00Z"
      } satisfies JsonBody<"updateOrganization", 200>,
    },
  },
  deleteOrganization: {
    method: "delete",
    path: "/api/v1/organizations/{organization_id}",
    status: 202,
    apiKey: false,
    examples: {
      "organization": {
        "id": "0193ba11-8f90-7ab1-9c2d-3e4f5a6b7c81",
        "scope": "organization",
        "site_id": null,
        "criteria": null,
        "status": "requested",
        "requested_at": "2026-12-13T12:00:00Z",
        "delete_by": "2026-12-20T12:00:00Z",
        "completed_at": null
      } satisfies JsonBody<"deleteOrganization", 202>,
    },
  },
  listSites: {
    method: "get",
    path: "/api/v1/organizations/{organization_id}/sites",
    status: 200,
    apiKey: false,
    examples: {
      "sites": {
        "data": [
          {
            "id": "0193b9f2-5d6e-7f80-9a1b-2c3d4e5f6a02",
            "organization_id": "0193b9e8-4f10-7a21-9b32-0c4d5e6f7a80",
            "name": "Blog",
            "timezone": "UTC",
            "reporting_currency": "USD",
            "personal_data_guard": "warn",
            "retention_months": 24,
            "hostnames": [
              "blog.example.com"
            ],
            "environments": [
              "production"
            ],
            "created_at": "2026-12-13T09:35:00Z",
            "updated_at": "2026-12-13T09:35:00Z"
          },
          {
            "id": "0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01",
            "organization_id": "0193b9e8-4f10-7a21-9b32-0c4d5e6f7a80",
            "name": "Shop",
            "timezone": "Europe/Berlin",
            "reporting_currency": "EUR",
            "personal_data_guard": "warn",
            "retention_months": 24,
            "hostnames": [
              "shop.example.com",
              "www.shop.example.com"
            ],
            "environments": [
              "production"
            ],
            "created_at": "2026-12-13T09:30:00Z",
            "updated_at": "2026-12-13T09:40:00Z"
          }
        ],
        "next_cursor": "eyJuIjoic2hvcCIsImlkIjoiMDE5M2I5ZjAifQ"
      } satisfies JsonBody<"listSites", 200>,
    },
  },
  createSite: {
    method: "post",
    path: "/api/v1/organizations/{organization_id}/sites",
    status: 201,
    apiKey: false,
    examples: {
      "shop": {
        "id": "0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01",
        "organization_id": "0193b9e8-4f10-7a21-9b32-0c4d5e6f7a80",
        "name": "Shop",
        "timezone": "Europe/Berlin",
        "reporting_currency": "EUR",
        "personal_data_guard": "warn",
        "retention_months": 24,
        "hostnames": [
          "shop.example.com"
        ],
        "environments": [
          "production"
        ],
        "created_at": "2026-12-13T09:30:00Z",
        "updated_at": "2026-12-13T09:30:00Z"
      } satisfies JsonBody<"createSite", 201>,
    },
  },
  getSite: {
    method: "get",
    path: "/api/v1/sites/{site_id}",
    status: 200,
    apiKey: false,
    examples: {
      "shop": {
        "id": "0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01",
        "organization_id": "0193b9e8-4f10-7a21-9b32-0c4d5e6f7a80",
        "name": "Shop",
        "timezone": "Europe/Berlin",
        "reporting_currency": "EUR",
        "personal_data_guard": "warn",
        "retention_months": 24,
        "hostnames": [
          "shop.example.com"
        ],
        "environments": [
          "production"
        ],
        "created_at": "2026-12-13T09:30:00Z",
        "updated_at": "2026-12-13T09:30:00Z"
      } satisfies JsonBody<"getSite", 200>,
    },
  },
  updateSite: {
    method: "patch",
    path: "/api/v1/sites/{site_id}",
    status: 200,
    apiKey: false,
    examples: {
      "timezone": {
        "id": "0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01",
        "organization_id": "0193b9e8-4f10-7a21-9b32-0c4d5e6f7a80",
        "name": "Shop",
        "timezone": "Europe/Lisbon",
        "reporting_currency": "EUR",
        "personal_data_guard": "warn",
        "retention_months": 24,
        "hostnames": [
          "shop.example.com",
          "www.shop.example.com"
        ],
        "environments": [
          "production",
          "staging"
        ],
        "created_at": "2026-12-13T09:30:00Z",
        "updated_at": "2026-12-13T10:05:00Z"
      } satisfies JsonBody<"updateSite", 200>,
    },
  },
  deleteSite: {
    method: "delete",
    path: "/api/v1/sites/{site_id}",
    status: 202,
    apiKey: false,
    examples: {
      "site": {
        "id": "0193ba12-0a1b-7c2d-9e3f-4a5b6c7d8e90",
        "scope": "site",
        "site_id": "0193b9f2-5d6e-7f80-9a1b-2c3d4e5f6a02",
        "criteria": null,
        "status": "requested",
        "requested_at": "2026-12-13T12:05:00Z",
        "delete_by": "2026-12-20T12:05:00Z",
        "completed_at": null
      } satisfies JsonBody<"deleteSite", 202>,
    },
  },
  getSitePrivacy: {
    method: "get",
    path: "/api/v1/sites/{site_id}/privacy",
    status: 200,
    apiKey: false,
    examples: {
      "default": {
        "excluded_paths": [
          "/admin/**",
          "/preview/*"
        ],
        "excluded_ip_ranges": [
          "203.0.113.0/24",
          "2001:db8:1234::/48"
        ],
        "respect_dnt": true,
        "location_precision": "country"
      } satisfies JsonBody<"getSitePrivacy", 200>,
    },
  },
  updateSitePrivacy: {
    method: "patch",
    path: "/api/v1/sites/{site_id}/privacy",
    status: 200,
    apiKey: false,
    examples: {
      "default": {
        "excluded_paths": [
          "/admin/**",
          "/preview/*"
        ],
        "excluded_ip_ranges": [
          "203.0.113.0/24",
          "2001:db8:1234::/48"
        ],
        "respect_dnt": true,
        "location_precision": "country"
      } satisfies JsonBody<"updateSitePrivacy", 200>,
    },
  },
  listHostnames: {
    method: "get",
    path: "/api/v1/sites/{site_id}/hostnames",
    status: 200,
    apiKey: false,
    examples: {
      "hostnames": {
        "data": [
          {
            "hostname": "shop.example.com",
            "created_at": "2026-12-13T09:30:00Z"
          },
          {
            "hostname": "www.shop.example.com",
            "created_at": "2026-12-13T09:40:00Z"
          }
        ]
      } satisfies JsonBody<"listHostnames", 200>,
    },
  },
  addHostname: {
    method: "post",
    path: "/api/v1/sites/{site_id}/hostnames",
    status: 201,
    apiKey: false,
    examples: {
      "www": {
        "hostname": "www.shop.example.com",
        "created_at": "2026-12-13T09:40:00Z"
      } satisfies JsonBody<"addHostname", 201>,
    },
  },
  removeHostname: {
    method: "delete",
    path: "/api/v1/sites/{site_id}/hostnames/{hostname}",
    status: 204,
    apiKey: false,
  },
  listTrackingKeys: {
    method: "get",
    path: "/api/v1/sites/{site_id}/tracking-keys",
    status: 200,
    apiKey: false,
    examples: {
      "production": {
        "data": [
          {
            "environment": "production",
            "key": "om_pk_7Hq2Lx9RtV4mNc8Ws3Jd",
            "created_at": "2026-12-13T09:30:00Z",
            "previous_key": null
          }
        ]
      } satisfies JsonBody<"listTrackingKeys", 200>,
    },
  },
  listEnvironments: {
    method: "get",
    path: "/api/v1/sites/{site_id}/environments",
    status: 200,
    apiKey: false,
    examples: {
      "default": {
        "data": [
          {
            "name": "production",
            "validation_mode": "off",
            "created_at": "2026-12-13T09:30:00Z"
          },
          {
            "name": "staging",
            "validation_mode": "enforce",
            "created_at": "2026-12-25T09:00:00Z"
          }
        ]
      } satisfies JsonBody<"listEnvironments", 200>,
    },
  },
  createEnvironment: {
    method: "post",
    path: "/api/v1/sites/{site_id}/environments",
    status: 201,
    apiKey: false,
    examples: {
      "staging": {
        "environment": "staging",
        "key": "om_pk_K2wP8sQd4Lm7Xr9Tb3Vn6Hc5Jy1Fg0Za",
        "created_at": "2026-12-25T09:00:00Z",
        "previous_key": null
      } satisfies JsonBody<"createEnvironment", 201>,
    },
  },
  updateEnvironment: {
    method: "patch",
    path: "/api/v1/sites/{site_id}/environments/{environment}",
    status: 200,
    apiKey: false,
    examples: {
      "enforce": {
        "name": "staging",
        "validation_mode": "enforce",
        "created_at": "2026-12-25T09:00:00Z"
      } satisfies JsonBody<"updateEnvironment", 200>,
    },
  },
  deleteEnvironment: {
    method: "delete",
    path: "/api/v1/sites/{site_id}/environments/{environment}",
    status: 202,
    apiKey: false,
    examples: {
      "staging": {
        "id": "0193ba15-3d4e-7f50-8b6c-7d8e9f0a1b23",
        "scope": "data",
        "site_id": "0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01",
        "criteria": {
          "environment": "staging"
        },
        "status": "requested",
        "requested_at": "2026-12-27T09:00:00Z",
        "delete_by": "2027-01-03T09:00:00Z",
        "completed_at": null
      } satisfies JsonBody<"deleteEnvironment", 202>,
    },
  },
  rotateTrackingKey: {
    method: "post",
    path: "/api/v1/sites/{site_id}/tracking-keys/{environment}/rotate",
    status: 200,
    apiKey: false,
    examples: {
      "rotated": {
        "environment": "production",
        "key": "om_pk_Bz5Kp1Yf6Gt0Xa2Ue9Qr",
        "created_at": "2026-12-14T08:00:00Z",
        "previous_key": {
          "key": "om_pk_7Hq2Lx9RtV4mNc8Ws3Jd",
          "expires_at": "2026-12-15T08:00:00Z"
        }
      } satisfies JsonBody<"rotateTrackingKey", 200>,
    },
  },
  getInstallation: {
    method: "get",
    path: "/api/v1/sites/{site_id}/installation",
    status: 200,
    apiKey: false,
    examples: {
      "waiting": {
        "status": "waiting_for_events",
        "first_event_at": null,
        "last_event_at": null,
        "events_last_24_hours": 0,
        "checked_at": "2026-12-13T09:31:00Z"
      } satisfies JsonBody<"getInstallation", 200>,
      "receiving": {
        "status": "receiving",
        "first_event_at": "2026-12-13T09:33:12Z",
        "last_event_at": "2026-12-13T11:02:47Z",
        "events_last_24_hours": 412,
        "checked_at": "2026-12-13T11:03:00Z"
      } satisfies JsonBody<"getInstallation", 200>,
    },
  },
  getStatsAggregate: {
    method: "get",
    path: "/api/v1/sites/{site_id}/stats/aggregate",
    status: 200,
    apiKey: true,
    examples: {
      "last30": {
        "site_id": "0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01",
        "environment": "production",
        "range": {
          "preset": "30d",
          "from": "2026-11-14",
          "to": "2026-12-13",
          "timezone": "Europe/Berlin",
          "days": 30
        },
        "results": {
          "pageviews": {
            "value": 128430
          },
          "visitors": {
            "value": 48750
          },
          "average_daily_visitors": {
            "value": 1625
          },
          "custom_events": {
            "value": 9120
          },
          "visits": {
            "value": 61240
          },
          "bounce_rate": {
            "value": 0.412
          },
          "visit_duration": {
            "value": 154
          },
          "views_per_visit": {
            "value": 2.1
          }
        }
      } satisfies JsonBody<"getStatsAggregate", 200>,
      "compared": {
        "site_id": "0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01",
        "environment": "production",
        "range": {
          "preset": "7d",
          "from": "2026-12-07",
          "to": "2026-12-13",
          "timezone": "Europe/Berlin",
          "days": 7
        },
        "results": {
          "visitors": {
            "value": 11840
          },
          "pageviews": {
            "value": 30210
          }
        },
        "comparison": {
          "range": {
            "preset": "custom",
            "from": "2026-11-30",
            "to": "2026-12-06",
            "timezone": "Europe/Berlin",
            "days": 7
          },
          "results": {
            "visitors": {
              "value": 10975
            },
            "pageviews": {
              "value": 28890
            }
          }
        }
      } satisfies JsonBody<"getStatsAggregate", 200>,
    },
  },
  getStatsTimeseries: {
    method: "get",
    path: "/api/v1/sites/{site_id}/stats/timeseries",
    status: 200,
    apiKey: true,
    examples: {
      "days": {
        "site_id": "0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01",
        "environment": "production",
        "range": {
          "preset": "custom",
          "from": "2026-12-11",
          "to": "2026-12-13",
          "timezone": "Europe/Berlin",
          "days": 3
        },
        "interval": "day",
        "points": [
          {
            "start": "2026-12-11T00:00:00+01:00",
            "pageviews": 4310,
            "visitors": 1702,
            "custom_events": 301,
            "visits": 2051,
            "bounce_rate": 0.398
          },
          {
            "start": "2026-12-12T00:00:00+01:00",
            "pageviews": 3988,
            "visitors": 1588,
            "custom_events": 276,
            "visits": 1903,
            "bounce_rate": 0.421
          },
          {
            "start": "2026-12-13T00:00:00+01:00",
            "pageviews": 1204,
            "visitors": 611,
            "custom_events": 88,
            "visits": 702,
            "bounce_rate": 0.437
          }
        ]
      } satisfies JsonBody<"getStatsTimeseries", 200>,
    },
  },
  getStatsBreakdown: {
    method: "get",
    path: "/api/v1/sites/{site_id}/stats/breakdown",
    status: 200,
    apiKey: true,
    examples: {
      "pages": {
        "site_id": "0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01",
        "environment": "production",
        "range": {
          "preset": "7d",
          "from": "2026-12-07",
          "to": "2026-12-13",
          "timezone": "Europe/Berlin",
          "days": 7
        },
        "dimension": "page",
        "rows": [
          {
            "value": "/",
            "visitors": 6120,
            "pageviews": 9840
          },
          {
            "value": "/pricing",
            "visitors": 2210,
            "pageviews": 2731
          }
        ],
        "next_cursor": "eyJyIjoyLCJ2IjoiL3ByaWNpbmcifQ"
      } satisfies JsonBody<"getStatsBreakdown", 200>,
      "countries": {
        "site_id": "0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01",
        "environment": "production",
        "range": {
          "preset": "today",
          "from": "2026-12-13",
          "to": "2026-12-13",
          "timezone": "Europe/Berlin",
          "days": 1
        },
        "dimension": "country",
        "rows": [
          {
            "value": "DE",
            "visitors": 402,
            "pageviews": 811
          },
          {
            "value": "KE",
            "visitors": 133,
            "pageviews": 240
          },
          {
            "value": null,
            "visitors": 12,
            "pageviews": 15
          }
        ],
        "next_cursor": null
      } satisfies JsonBody<"getStatsBreakdown", 200>,
    },
  },
  getStatsEvents: {
    method: "get",
    path: "/api/v1/sites/{site_id}/stats/events",
    status: 200,
    apiKey: true,
    examples: {
      "events": {
        "site_id": "0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01",
        "environment": "production",
        "range": {
          "preset": "30d",
          "from": "2026-11-14",
          "to": "2026-12-13",
          "timezone": "Europe/Berlin",
          "days": 30
        },
        "rows": [
          {
            "name": "signup",
            "custom_events": 412,
            "visitors": 398
          },
          {
            "name": "button_click",
            "custom_events": 120,
            "visitors": 77
          }
        ],
        "next_cursor": null
      } satisfies JsonBody<"getStatsEvents", 200>,
    },
  },
  getStatsPages: {
    method: "get",
    path: "/api/v1/sites/{site_id}/stats/pages",
    status: 200,
    apiKey: true,
    examples: {
      "pages": {
        "site_id": "0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01",
        "environment": "production",
        "range": {
          "preset": "7d",
          "from": "2026-12-07",
          "to": "2026-12-13",
          "timezone": "Europe/Berlin",
          "days": 7
        },
        "sort": "entries",
        "rows": [
          {
            "page": "/",
            "entries": 3410,
            "bounce_rate": 0.412,
            "exits": 1980,
            "pageviews": 5230,
            "time_on_page": 48,
            "scroll_depth": 46
          },
          {
            "page": "/pricing",
            "entries": 640,
            "bounce_rate": 0.305,
            "exits": 1120,
            "pageviews": 2731,
            "time_on_page": 71,
            "scroll_depth": 68
          }
        ],
        "next_cursor": "eyJyIjoyLCJ2IjoiL3ByaWNpbmcifQ"
      } satisfies JsonBody<"getStatsPages", 200>,
    },
  },
  getStatsRealtime: {
    method: "get",
    path: "/api/v1/sites/{site_id}/stats/realtime",
    status: 200,
    apiKey: true,
    examples: {
      "now": {
        "visitors_now": 7,
        "window_minutes": 5,
        "as_of": "2026-12-13T11:02:50Z"
      } satisfies JsonBody<"getStatsRealtime", 200>,
    },
  },
  getStatsLive: {
    method: "get",
    path: "/api/v1/sites/{site_id}/stats/live",
    status: 200,
    apiKey: true,
    examples: {
      "live": {
        "visitors_now": 7,
        "window_minutes": 5,
        "recent_minutes": 30,
        "as_of": "2026-12-13T11:02:50Z",
        "minutes": [
          {
            "minute": "2026-12-13T10:33:00Z",
            "pageviews": 3,
            "visitors": 2
          },
          {
            "minute": "2026-12-13T10:34:00Z",
            "pageviews": 5,
            "visitors": 3
          },
          {
            "minute": "2026-12-13T10:35:00Z",
            "pageviews": 2,
            "visitors": 2
          },
          {
            "minute": "2026-12-13T10:36:00Z",
            "pageviews": 4,
            "visitors": 3
          },
          {
            "minute": "2026-12-13T10:37:00Z",
            "pageviews": 6,
            "visitors": 4
          },
          {
            "minute": "2026-12-13T10:38:00Z",
            "pageviews": 3,
            "visitors": 2
          },
          {
            "minute": "2026-12-13T10:39:00Z",
            "pageviews": 1,
            "visitors": 1
          },
          {
            "minute": "2026-12-13T10:40:00Z",
            "pageviews": 4,
            "visitors": 3
          },
          {
            "minute": "2026-12-13T10:41:00Z",
            "pageviews": 5,
            "visitors": 3
          },
          {
            "minute": "2026-12-13T10:42:00Z",
            "pageviews": 7,
            "visitors": 4
          },
          {
            "minute": "2026-12-13T10:43:00Z",
            "pageviews": 2,
            "visitors": 2
          },
          {
            "minute": "2026-12-13T10:44:00Z",
            "pageviews": 3,
            "visitors": 2
          },
          {
            "minute": "2026-12-13T10:45:00Z",
            "pageviews": 4,
            "visitors": 3
          },
          {
            "minute": "2026-12-13T10:46:00Z",
            "pageviews": 6,
            "visitors": 4
          },
          {
            "minute": "2026-12-13T10:47:00Z",
            "pageviews": 5,
            "visitors": 3
          },
          {
            "minute": "2026-12-13T10:48:00Z",
            "pageviews": 3,
            "visitors": 2
          },
          {
            "minute": "2026-12-13T10:49:00Z",
            "pageviews": 2,
            "visitors": 2
          },
          {
            "minute": "2026-12-13T10:50:00Z",
            "pageviews": 4,
            "visitors": 3
          },
          {
            "minute": "2026-12-13T10:51:00Z",
            "pageviews": 5,
            "visitors": 3
          },
          {
            "minute": "2026-12-13T10:52:00Z",
            "pageviews": 6,
            "visitors": 4
          },
          {
            "minute": "2026-12-13T10:53:00Z",
            "pageviews": 8,
            "visitors": 5
          },
          {
            "minute": "2026-12-13T10:54:00Z",
            "pageviews": 4,
            "visitors": 3
          },
          {
            "minute": "2026-12-13T10:55:00Z",
            "pageviews": 3,
            "visitors": 2
          },
          {
            "minute": "2026-12-13T10:56:00Z",
            "pageviews": 5,
            "visitors": 3
          },
          {
            "minute": "2026-12-13T10:57:00Z",
            "pageviews": 6,
            "visitors": 4
          },
          {
            "minute": "2026-12-13T10:58:00Z",
            "pageviews": 4,
            "visitors": 3
          },
          {
            "minute": "2026-12-13T10:59:00Z",
            "pageviews": 3,
            "visitors": 2
          },
          {
            "minute": "2026-12-13T11:00:00Z",
            "pageviews": 5,
            "visitors": 3
          },
          {
            "minute": "2026-12-13T11:01:00Z",
            "pageviews": 7,
            "visitors": 5
          },
          {
            "minute": "2026-12-13T11:02:00Z",
            "pageviews": 4,
            "visitors": 3
          }
        ],
        "pages": [
          {
            "page": "/",
            "visitors": 18,
            "pageviews": 26
          },
          {
            "page": "/pricing",
            "visitors": 9,
            "pageviews": 12
          },
          {
            "page": "/blog/launch",
            "visitors": 6,
            "pageviews": 7
          }
        ],
        "sources": [
          {
            "source": null,
            "visitors": 14
          },
          {
            "source": "google.com",
            "visitors": 11
          },
          {
            "source": "newsletter",
            "visitors": 4
          }
        ]
      } satisfies JsonBody<"getStatsLive", 200>,
    },
  },
  getStatsConversions: {
    method: "get",
    path: "/api/v1/sites/{site_id}/stats/conversions",
    status: 200,
    apiKey: true,
    examples: {
      "conversions": {
        "site_id": "0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01",
        "environment": "production",
        "range": {
          "preset": "30d",
          "from": "2026-11-14",
          "to": "2026-12-13",
          "timezone": "Europe/Berlin",
          "days": 30
        },
        "reporting_currency": "EUR",
        "goals": [
          {
            "goal_id": "0193ba21-6f7a-7b8c-9d0e-2f3a4b5c6d7e",
            "name": "Saw pricing",
            "type": "pageview",
            "count_by": "visitors",
            "conversions": 6420,
            "total": 48750,
            "conversion_rate": 0.132,
            "revenue": null
          },
          {
            "goal_id": "0193ba20-5e6f-7a8b-9c0d-1e2f3a4b5c6d",
            "name": "Signup",
            "type": "event",
            "count_by": "visits",
            "conversions": 1290,
            "total": 61200,
            "conversion_rate": 0.021,
            "revenue": null
          }
        ]
      } satisfies JsonBody<"getStatsConversions", 200>,
    },
  },
  getStatsRevenue: {
    method: "get",
    path: "/api/v1/sites/{site_id}/stats/revenue",
    status: 200,
    apiKey: true,
    examples: {
      "revenue": {
        "site_id": "0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01",
        "environment": "production",
        "range": {
          "preset": "7d",
          "from": "2026-12-07",
          "to": "2026-12-13",
          "timezone": "Europe/Berlin",
          "days": 7
        },
        "reporting_currency": "EUR",
        "gross": "3692.85",
        "refunds": "120.00",
        "net": "3572.85",
        "revenue_events": 119,
        "refund_events": 3,
        "rates": {
          "source": "ecb",
          "first_date": "2026-12-07",
          "last_date": "2026-12-11"
        },
        "currencies": [
          {
            "currency": "EUR",
            "gross": "2980.50",
            "refunds": "120.00",
            "net": "2860.50",
            "revenue_events": 98,
            "refund_events": 3,
            "unconverted_events": 0
          },
          {
            "currency": "USD",
            "gross": "750.00",
            "refunds": "0.00",
            "net": "750.00",
            "revenue_events": 21,
            "refund_events": 0,
            "unconverted_events": 0
          }
        ],
        "days": [
          {
            "date": "2026-12-07",
            "gross": "512.40",
            "refunds": "0.00",
            "net": "512.40"
          },
          {
            "date": "2026-12-08",
            "gross": "498.10",
            "refunds": "40.00",
            "net": "458.10"
          },
          {
            "date": "2026-12-09",
            "gross": "530.25",
            "refunds": "0.00",
            "net": "530.25"
          },
          {
            "date": "2026-12-10",
            "gross": "601.30",
            "refunds": "0.00",
            "net": "601.30"
          },
          {
            "date": "2026-12-11",
            "gross": "455.80",
            "refunds": "80.00",
            "net": "375.80"
          },
          {
            "date": "2026-12-12",
            "gross": "570.00",
            "refunds": "0.00",
            "net": "570.00"
          },
          {
            "date": "2026-12-13",
            "gross": "525.00",
            "refunds": "0.00",
            "net": "525.00"
          }
        ]
      } satisfies JsonBody<"getStatsRevenue", 200>,
    },
  },
  getReportResults: {
    method: "get",
    path: "/api/v1/sites/{site_id}/stats/reports/{report_id}",
    status: 200,
    apiKey: true,
    examples: {
      "countries": {
        "report_id": "0193ba60-1c2d-7e3f-8a4b-5c6d7e8f9a0b",
        "name": "Visitors by country",
        "definition": {
          "type": "breakdown",
          "dimension": "country",
          "metrics": [
            "visitors",
            "pageviews"
          ],
          "filters": [
            "page:contains:/docs"
          ],
          "range": {
            "preset": "30d"
          },
          "environment": "production",
          "limit": 10,
          "chart": "bar"
        },
        "breakdown": {
          "site_id": "0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01",
          "environment": "production",
          "range": {
            "preset": "30d",
            "from": "2026-11-28",
            "to": "2026-12-27",
            "timezone": "Europe/Berlin",
            "days": 30
          },
          "dimension": "country",
          "rows": [
            {
              "value": "DE",
              "visitors": 412,
              "pageviews": 1290
            },
            {
              "value": "US",
              "visitors": 187,
              "pageviews": 455
            },
            {
              "value": null,
              "visitors": 12,
              "pageviews": 20
            }
          ],
          "next_cursor": null
        }
      } satisfies JsonBody<"getReportResults", 200>,
    },
  },
  previewReport: {
    method: "post",
    path: "/api/v1/sites/{site_id}/stats/report-preview",
    status: 200,
    apiKey: false,
    examples: {
      "countries": {
        "definition": {
          "type": "breakdown",
          "dimension": "country",
          "metrics": [
            "visitors",
            "pageviews"
          ],
          "filters": [],
          "range": {
            "preset": "30d"
          },
          "environment": "production",
          "limit": 10,
          "chart": "bar"
        },
        "breakdown": {
          "site_id": "0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01",
          "environment": "production",
          "range": {
            "preset": "30d",
            "from": "2026-11-28",
            "to": "2026-12-27",
            "timezone": "Europe/Berlin",
            "days": 30
          },
          "dimension": "country",
          "rows": [
            {
              "value": "DE",
              "visitors": 530,
              "pageviews": 1810
            },
            {
              "value": "US",
              "visitors": 241,
              "pageviews": 602
            }
          ],
          "next_cursor": null
        }
      } satisfies JsonBody<"previewReport", 200>,
    },
  },
  getStatsFunnel: {
    method: "get",
    path: "/api/v1/sites/{site_id}/stats/funnels/{funnel_id}",
    status: 200,
    apiKey: true,
    examples: {
      "funnel": {
        "site_id": "0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01",
        "environment": "production",
        "range": {
          "preset": "30d",
          "from": "2026-11-14",
          "to": "2026-12-13",
          "timezone": "Europe/Berlin",
          "days": 30
        },
        "funnel_id": "0193ba30-7a8b-7c9d-8e0f-3a4b5c6d7e8f",
        "name": "Signup funnel",
        "steps": [
          {
            "type": "pageview",
            "path": "/",
            "event_name": null,
            "visits": 24180,
            "conversion_rate": 1,
            "drop_off": 0,
            "drop_off_rate": null
          },
          {
            "type": "pageview",
            "path": "/pricing*",
            "event_name": null,
            "visits": 5320,
            "conversion_rate": 0.22,
            "drop_off": 18860,
            "drop_off_rate": 0.78
          },
          {
            "type": "event",
            "path": null,
            "event_name": "signup",
            "visits": 912,
            "conversion_rate": 0.038,
            "drop_off": 4408,
            "drop_off_rate": 0.829
          }
        ]
      } satisfies JsonBody<"getStatsFunnel", 200>,
    },
  },
  listAlertRules: {
    method: "get",
    path: "/api/v1/sites/{site_id}/alert-rules",
    status: 200,
    apiKey: false,
    examples: {
      "rules": {
        "data": [
          {
            "id": "0193bb20-5e6f-7a8b-9c0d-1e2f3a4b5c6d",
            "type": "traffic_drop",
            "metric": "visitors",
            "goal_id": null,
            "threshold": 50,
            "created_at": "2026-12-10T09:00:00Z"
          },
          {
            "id": "0193bb20-5e6f-7a8b-9c0d-1e2f3a4b5c6e",
            "type": "goal_below",
            "metric": null,
            "goal_id": "0193ba20-5e6f-7a8b-9c0d-1e2f3a4b5c6d",
            "threshold": 5,
            "created_at": "2026-12-11T09:00:00Z"
          }
        ]
      } satisfies JsonBody<"listAlertRules", 200>,
    },
  },
  createAlertRule: {
    method: "post",
    path: "/api/v1/sites/{site_id}/alert-rules",
    status: 201,
    apiKey: false,
    examples: {
      "drop": {
        "id": "0193bb20-5e6f-7a8b-9c0d-1e2f3a4b5c6d",
        "type": "traffic_drop",
        "metric": "visitors",
        "goal_id": null,
        "threshold": 50,
        "created_at": "2026-12-10T09:00:00Z"
      } satisfies JsonBody<"createAlertRule", 201>,
    },
  },
  deleteAlertRule: {
    method: "delete",
    path: "/api/v1/sites/{site_id}/alert-rules/{alert_rule_id}",
    status: 204,
    apiKey: false,
  },
  listGoals: {
    method: "get",
    path: "/api/v1/sites/{site_id}/goals",
    status: 200,
    apiKey: false,
    examples: {
      "goals": {
        "data": [
          {
            "id": "0193ba21-6f7a-7b8c-9d0e-2f3a4b5c6d7e",
            "name": "Saw pricing",
            "type": "pageview",
            "path": "/pricing*",
            "event_name": null,
            "count_by": "visitors",
            "created_at": "2026-12-14T10:25:00Z"
          },
          {
            "id": "0193ba20-5e6f-7a8b-9c0d-1e2f3a4b5c6d",
            "name": "Signup",
            "type": "event",
            "path": null,
            "event_name": "signup",
            "count_by": "visits",
            "created_at": "2026-12-14T10:20:00Z"
          }
        ]
      } satisfies JsonBody<"listGoals", 200>,
    },
  },
  createGoal: {
    method: "post",
    path: "/api/v1/sites/{site_id}/goals",
    status: 201,
    apiKey: false,
    examples: {
      "signup": {
        "id": "0193ba20-5e6f-7a8b-9c0d-1e2f3a4b5c6d",
        "name": "Signup",
        "type": "event",
        "path": null,
        "event_name": "signup",
        "count_by": "visits",
        "created_at": "2026-12-14T10:20:00Z"
      } satisfies JsonBody<"createGoal", 201>,
    },
  },
  updateGoal: {
    method: "put",
    path: "/api/v1/sites/{site_id}/goals/{goal_id}",
    status: 200,
    apiKey: false,
    examples: {
      "signup": {
        "id": "0193ba20-5e6f-7a8b-9c0d-1e2f3a4b5c6d",
        "name": "Signup",
        "type": "event",
        "path": null,
        "event_name": "signup",
        "count_by": "visits",
        "created_at": "2026-12-14T10:20:00Z"
      } satisfies JsonBody<"updateGoal", 200>,
    },
  },
  deleteGoal: {
    method: "delete",
    path: "/api/v1/sites/{site_id}/goals/{goal_id}",
    status: 204,
    apiKey: false,
  },
  listFunnels: {
    method: "get",
    path: "/api/v1/sites/{site_id}/funnels",
    status: 200,
    apiKey: false,
    examples: {
      "funnels": {
        "data": [
          {
            "id": "0193ba30-7a8b-7c9d-8e0f-3a4b5c6d7e8f",
            "name": "Signup funnel",
            "steps": [
              {
                "type": "pageview",
                "path": "/",
                "event_name": null
              },
              {
                "type": "pageview",
                "path": "/pricing*",
                "event_name": null
              },
              {
                "type": "event",
                "path": null,
                "event_name": "signup"
              }
            ],
            "created_at": "2026-12-14T10:30:00Z"
          }
        ]
      } satisfies JsonBody<"listFunnels", 200>,
    },
  },
  createFunnel: {
    method: "post",
    path: "/api/v1/sites/{site_id}/funnels",
    status: 201,
    apiKey: false,
    examples: {
      "signup": {
        "id": "0193ba30-7a8b-7c9d-8e0f-3a4b5c6d7e8f",
        "name": "Signup funnel",
        "steps": [
          {
            "type": "pageview",
            "path": "/",
            "event_name": null
          },
          {
            "type": "pageview",
            "path": "/pricing*",
            "event_name": null
          },
          {
            "type": "event",
            "path": null,
            "event_name": "signup"
          }
        ],
        "created_at": "2026-12-14T10:30:00Z"
      } satisfies JsonBody<"createFunnel", 201>,
    },
  },
  updateFunnel: {
    method: "put",
    path: "/api/v1/sites/{site_id}/funnels/{funnel_id}",
    status: 200,
    apiKey: false,
    examples: {
      "signup": {
        "id": "0193ba30-7a8b-7c9d-8e0f-3a4b5c6d7e8f",
        "name": "Signup funnel",
        "steps": [
          {
            "type": "pageview",
            "path": "/",
            "event_name": null
          },
          {
            "type": "pageview",
            "path": "/pricing*",
            "event_name": null
          },
          {
            "type": "event",
            "path": null,
            "event_name": "signup"
          }
        ],
        "created_at": "2026-12-14T10:30:00Z"
      } satisfies JsonBody<"updateFunnel", 200>,
    },
  },
  deleteFunnel: {
    method: "delete",
    path: "/api/v1/sites/{site_id}/funnels/{funnel_id}",
    status: 204,
    apiKey: false,
  },
  listAnnotations: {
    method: "get",
    path: "/api/v1/sites/{site_id}/annotations",
    status: 200,
    apiKey: false,
    examples: {
      "annotations": {
        "data": [
          {
            "id": "0193ba30-6f7a-7b8c-9d0e-1f2a3b4c5d6e",
            "date": "2026-12-09",
            "text": "Released the new pricing page",
            "editable": true,
            "created_at": "2026-12-09T08:30:00Z"
          },
          {
            "id": "0193ba31-7a8b-7c9d-8e0f-2a3b4c5d6e7f",
            "date": "2026-12-11",
            "text": "Newsletter campaign",
            "editable": false,
            "created_at": "2026-12-11T14:00:00Z"
          }
        ]
      } satisfies JsonBody<"listAnnotations", 200>,
    },
  },
  createAnnotation: {
    method: "post",
    path: "/api/v1/sites/{site_id}/annotations",
    status: 201,
    apiKey: false,
    examples: {
      "release": {
        "id": "0193ba30-6f7a-7b8c-9d0e-1f2a3b4c5d6e",
        "date": "2026-12-09",
        "text": "Released the new pricing page",
        "editable": true,
        "created_at": "2026-12-09T08:30:00Z"
      } satisfies JsonBody<"createAnnotation", 201>,
    },
  },
  updateAnnotation: {
    method: "patch",
    path: "/api/v1/sites/{site_id}/annotations/{annotation_id}",
    status: 200,
    apiKey: false,
    examples: {
      "release": {
        "id": "0193ba30-6f7a-7b8c-9d0e-1f2a3b4c5d6e",
        "date": "2026-12-09",
        "text": "Released the new pricing page",
        "editable": true,
        "created_at": "2026-12-09T08:30:00Z"
      } satisfies JsonBody<"updateAnnotation", 200>,
    },
  },
  deleteAnnotation: {
    method: "delete",
    path: "/api/v1/sites/{site_id}/annotations/{annotation_id}",
    status: 204,
    apiKey: false,
  },
  listReports: {
    method: "get",
    path: "/api/v1/sites/{site_id}/reports",
    status: 200,
    apiKey: false,
    examples: {
      "reports": {
        "data": [
          {
            "id": "0193ba61-2d3e-7f4a-8b5c-6d7e8f9a0b1c",
            "name": "Daily visits",
            "definition": {
              "type": "timeseries",
              "interval": "day",
              "metrics": [
                "visits",
                "bounce_rate"
              ],
              "filters": [],
              "range": {
                "preset": "30d"
              },
              "environment": "production",
              "chart": "line"
            },
            "editable": false,
            "created_at": "2026-12-26T14:00:00Z",
            "updated_at": "2026-12-26T14:00:00Z"
          },
          {
            "id": "0193ba60-1c2d-7e3f-8a4b-5c6d7e8f9a0b",
            "name": "Visitors by country",
            "definition": {
              "type": "breakdown",
              "dimension": "country",
              "metrics": [
                "visitors",
                "pageviews"
              ],
              "filters": [
                "page:contains:/docs"
              ],
              "range": {
                "preset": "30d"
              },
              "environment": "production",
              "limit": 10,
              "chart": "bar"
            },
            "editable": true,
            "created_at": "2026-12-27T09:30:00Z",
            "updated_at": "2026-12-27T09:30:00Z"
          }
        ]
      } satisfies JsonBody<"listReports", 200>,
    },
  },
  createReport: {
    method: "post",
    path: "/api/v1/sites/{site_id}/reports",
    status: 201,
    apiKey: false,
    examples: {
      "countries": {
        "id": "0193ba60-1c2d-7e3f-8a4b-5c6d7e8f9a0b",
        "name": "Visitors by country",
        "definition": {
          "type": "breakdown",
          "dimension": "country",
          "metrics": [
            "visitors",
            "pageviews"
          ],
          "filters": [
            "page:contains:/docs"
          ],
          "range": {
            "preset": "30d"
          },
          "environment": "production",
          "limit": 10,
          "chart": "bar"
        },
        "editable": true,
        "created_at": "2026-12-27T09:30:00Z",
        "updated_at": "2026-12-27T09:30:00Z"
      } satisfies JsonBody<"createReport", 201>,
    },
  },
  getReport: {
    method: "get",
    path: "/api/v1/sites/{site_id}/reports/{report_id}",
    status: 200,
    apiKey: false,
    examples: {
      "countries": {
        "id": "0193ba60-1c2d-7e3f-8a4b-5c6d7e8f9a0b",
        "name": "Visitors by country",
        "definition": {
          "type": "breakdown",
          "dimension": "country",
          "metrics": [
            "visitors",
            "pageviews"
          ],
          "filters": [
            "page:contains:/docs"
          ],
          "range": {
            "preset": "30d"
          },
          "environment": "production",
          "limit": 10,
          "chart": "bar"
        },
        "editable": true,
        "created_at": "2026-12-27T09:30:00Z",
        "updated_at": "2026-12-27T09:30:00Z"
      } satisfies JsonBody<"getReport", 200>,
    },
  },
  updateReport: {
    method: "put",
    path: "/api/v1/sites/{site_id}/reports/{report_id}",
    status: 200,
    apiKey: false,
    examples: {
      "countries": {
        "id": "0193ba60-1c2d-7e3f-8a4b-5c6d7e8f9a0b",
        "name": "Visitors by country",
        "definition": {
          "type": "breakdown",
          "dimension": "country",
          "metrics": [
            "visitors",
            "pageviews"
          ],
          "filters": [
            "page:contains:/docs"
          ],
          "range": {
            "preset": "30d"
          },
          "environment": "production",
          "limit": 10,
          "chart": "bar"
        },
        "editable": true,
        "created_at": "2026-12-27T09:30:00Z",
        "updated_at": "2026-12-27T09:30:00Z"
      } satisfies JsonBody<"updateReport", 200>,
    },
  },
  deleteReport: {
    method: "delete",
    path: "/api/v1/sites/{site_id}/reports/{report_id}",
    status: 204,
    apiKey: false,
  },
  listReportSchedules: {
    method: "get",
    path: "/api/v1/sites/{site_id}/report-schedules",
    status: 200,
    apiKey: false,
    examples: {
      "data": {
        "data": [
          {
            "id": "0193bd70-2e3f-7a4b-8c5d-6e7f8a9b0c1d",
            "site_id": "0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01",
            "standard_report": "overview",
            "report_id": null,
            "report_name": "Overview",
            "frequency": "weekly",
            "recipients": [
              {
                "email": "ana@example.com",
                "status": "active"
              },
              {
                "email": "partner@example.org",
                "status": "pending"
              }
            ],
            "next_run_at": "2027-01-04T05:00:00Z",
            "last_sent_at": null,
            "created_at": "2026-12-28T09:00:00Z",
            "updated_at": "2026-12-28T09:00:00Z"
          },
          {
            "id": "0193bd71-3f4a-7b5c-8d6e-7f8a9b0c1d2e",
            "site_id": "0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01",
            "standard_report": null,
            "report_id": "0193ba60-1c2d-7e3f-8a4b-5c6d7e8f9a0b",
            "report_name": "Visitors by country",
            "frequency": "monthly",
            "recipients": [
              {
                "email": "ana@example.com",
                "status": "active"
              }
            ],
            "next_run_at": "2027-01-01T05:00:00Z",
            "last_sent_at": "2026-12-01T05:00:12Z",
            "created_at": "2026-11-20T14:00:00Z",
            "updated_at": "2026-11-20T14:00:00Z"
          }
        ]
      } satisfies JsonBody<"listReportSchedules", 200>,
    },
  },
  createReportSchedule: {
    method: "post",
    path: "/api/v1/sites/{site_id}/report-schedules",
    status: 201,
    apiKey: false,
    examples: {
      "weekly": {
        "id": "0193bd70-2e3f-7a4b-8c5d-6e7f8a9b0c1d",
        "site_id": "0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01",
        "standard_report": "overview",
        "report_id": null,
        "report_name": "Overview",
        "frequency": "weekly",
        "recipients": [
          {
            "email": "ana@example.com",
            "status": "active"
          },
          {
            "email": "partner@example.org",
            "status": "pending"
          }
        ],
        "next_run_at": "2027-01-04T05:00:00Z",
        "last_sent_at": null,
        "created_at": "2026-12-28T09:00:00Z",
        "updated_at": "2026-12-28T09:00:00Z"
      } satisfies JsonBody<"createReportSchedule", 201>,
    },
  },
  updateReportSchedule: {
    method: "put",
    path: "/api/v1/sites/{site_id}/report-schedules/{report_schedule_id}",
    status: 200,
    apiKey: false,
    examples: {
      "weekly": {
        "id": "0193bd70-2e3f-7a4b-8c5d-6e7f8a9b0c1d",
        "site_id": "0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01",
        "standard_report": "overview",
        "report_id": null,
        "report_name": "Overview",
        "frequency": "weekly",
        "recipients": [
          {
            "email": "ana@example.com",
            "status": "active"
          },
          {
            "email": "partner@example.org",
            "status": "pending"
          }
        ],
        "next_run_at": "2027-01-04T05:00:00Z",
        "last_sent_at": null,
        "created_at": "2026-12-28T09:00:00Z",
        "updated_at": "2026-12-28T09:00:00Z"
      } satisfies JsonBody<"updateReportSchedule", 200>,
    },
  },
  deleteReportSchedule: {
    method: "delete",
    path: "/api/v1/sites/{site_id}/report-schedules/{report_schedule_id}",
    status: 204,
    apiKey: false,
  },
  confirmReportEmails: {
    method: "post",
    path: "/api/v1/public/report-emails/confirm",
    status: 200,
    apiKey: false,
    examples: {
      "confirmed": {
        "email": "partner@example.org",
        "site_name": "example.com",
        "report_name": "Overview",
        "frequency": "weekly",
        "status": "active"
      } satisfies JsonBody<"confirmReportEmails", 200>,
    },
  },
  unsubscribeReportEmails: {
    method: "post",
    path: "/api/v1/public/report-emails/unsubscribe",
    status: 200,
    apiKey: false,
    examples: {
      "unsubscribed": {
        "email": "partner@example.org",
        "site_name": "example.com",
        "report_name": "Overview",
        "frequency": "weekly",
        "status": "unsubscribed"
      } satisfies JsonBody<"unsubscribeReportEmails", 200>,
    },
  },
  listSharedLinks: {
    method: "get",
    path: "/api/v1/sites/{site_id}/shared-links",
    status: 200,
    apiKey: false,
    examples: {
      "data": {
        "data": [
          {
            "id": "0193be10-4a5b-7c6d-8e7f-9a0b1c2d3e4f",
            "site_id": "0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01",
            "name": "Board",
            "sections": [
              "traffic",
              "sources"
            ],
            "password_protected": true,
            "expires_at": "2027-03-31T22:00:00Z",
            "created_at": "2026-12-27T09:00:00Z",
            "last_viewed_at": "2026-12-27T15:42:00Z"
          },
          {
            "id": "0193be11-5b6c-7d8e-9f0a-1b2c3d4e5f60",
            "site_id": "0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01",
            "name": "Public stats page",
            "sections": [
              "traffic",
              "pages",
              "locations"
            ],
            "password_protected": false,
            "expires_at": null,
            "created_at": "2026-12-20T11:30:00Z",
            "last_viewed_at": null
          }
        ]
      } satisfies JsonBody<"listSharedLinks", 200>,
    },
  },
  createSharedLink: {
    method: "post",
    path: "/api/v1/sites/{site_id}/shared-links",
    status: 201,
    apiKey: false,
    examples: {
      "created": {
        "link": {
          "id": "0193be10-4a5b-7c6d-8e7f-9a0b1c2d3e4f",
          "site_id": "0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01",
          "name": "Board",
          "sections": [
            "traffic",
            "sources"
          ],
          "password_protected": true,
          "expires_at": "2027-03-31T22:00:00Z",
          "created_at": "2026-12-27T09:00:00Z",
          "last_viewed_at": null
        },
        "token": "kq3V9xZr1mT8pW2sY6bN4cH0fJ7dL5aQ9eR3uI1oP2g"
      } satisfies JsonBody<"createSharedLink", 201>,
    },
  },
  revokeSharedLink: {
    method: "delete",
    path: "/api/v1/sites/{site_id}/shared-links/{shared_link_id}",
    status: 204,
    apiKey: false,
  },
  describeSharedDashboard: {
    method: "post",
    path: "/api/v1/public/shared-dashboards/describe",
    status: 200,
    apiKey: false,
    examples: {
      "link": {
        "site_name": "example.com",
        "sections": [
          "traffic",
          "sources",
          "pages",
          "locations",
          "devices",
          "goals"
        ],
        "password_required": false,
        "expires_at": null
      } satisfies JsonBody<"describeSharedDashboard", 200>,
    },
  },
  viewSharedDashboard: {
    method: "post",
    path: "/api/v1/public/shared-dashboards/view",
    status: 200,
    apiKey: false,
    examples: {
      "week": {
        "site_name": "example.com",
        "sections": [
          "traffic",
          "sources",
          "pages",
          "locations",
          "devices",
          "goals"
        ],
        "range": {
          "preset": "7d",
          "from": "2026-12-21",
          "to": "2026-12-27",
          "timezone": "Europe/Berlin",
          "days": 7
        },
        "grant": null,
        "grant_expires_at": null,
        "aggregate": {
          "site_id": "0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01",
          "environment": "production",
          "range": {
            "preset": "7d",
            "from": "2026-12-21",
            "to": "2026-12-27",
            "timezone": "Europe/Berlin",
            "days": 7
          },
          "results": {
            "visitors": {
              "value": 11840
            },
            "visits": {
              "value": 14620
            },
            "pageviews": {
              "value": 30210
            },
            "bounce_rate": {
              "value": 0.418
            },
            "visit_duration": {
              "value": 151
            }
          },
          "comparison": {
            "range": {
              "preset": "custom",
              "from": "2026-12-14",
              "to": "2026-12-20",
              "timezone": "Europe/Berlin",
              "days": 7
            },
            "results": {
              "visitors": {
                "value": 10975
              },
              "visits": {
                "value": 13510
              },
              "pageviews": {
                "value": 28890
              },
              "bounce_rate": {
                "value": 0.431
              },
              "visit_duration": {
                "value": 146
              }
            }
          }
        },
        "timeseries": {
          "site_id": "0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01",
          "environment": "production",
          "range": {
            "preset": "7d",
            "from": "2026-12-21",
            "to": "2026-12-27",
            "timezone": "Europe/Berlin",
            "days": 7
          },
          "interval": "day",
          "points": [
            {
              "start": "2026-12-21T00:00:00+01:00",
              "pageviews": 4180,
              "visitors": 1602
            },
            {
              "start": "2026-12-22T00:00:00+01:00",
              "pageviews": 4390,
              "visitors": 1710
            },
            {
              "start": "2026-12-23T00:00:00+01:00",
              "pageviews": 4302,
              "visitors": 1688
            },
            {
              "start": "2026-12-24T00:00:00+01:00",
              "pageviews": 4610,
              "visitors": 1820
            },
            {
              "start": "2026-12-25T00:00:00+01:00",
              "pageviews": 4420,
              "visitors": 1745
            },
            {
              "start": "2026-12-26T00:00:00+01:00",
              "pageviews": 3980,
              "visitors": 1490
            },
            {
              "start": "2026-12-27T00:00:00+01:00",
              "pageviews": 4328,
              "visitors": 1785
            }
          ]
        },
        "breakdowns": [
          {
            "site_id": "0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01",
            "environment": "production",
            "range": {
              "preset": "7d",
              "from": "2026-12-21",
              "to": "2026-12-27",
              "timezone": "Europe/Berlin",
              "days": 7
            },
            "dimension": "channel",
            "rows": [
              {
                "value": "organic_search",
                "visitors": 4980,
                "pageviews": 12410
              },
              {
                "value": "direct",
                "visitors": 3620,
                "pageviews": 9120
              },
              {
                "value": "referral",
                "visitors": 1840,
                "pageviews": 4790
              },
              {
                "value": "social",
                "visitors": 1400,
                "pageviews": 3890
              }
            ],
            "next_cursor": null
          },
          {
            "site_id": "0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01",
            "environment": "production",
            "range": {
              "preset": "7d",
              "from": "2026-12-21",
              "to": "2026-12-27",
              "timezone": "Europe/Berlin",
              "days": 7
            },
            "dimension": "source",
            "rows": [
              {
                "value": "google.com",
                "visitors": 4610,
                "pageviews": 11530
              },
              {
                "value": "news.ycombinator.com",
                "visitors": 1210,
                "pageviews": 3150
              },
              {
                "value": "github.com",
                "visitors": 630,
                "pageviews": 1640
              }
            ],
            "next_cursor": null
          },
          {
            "site_id": "0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01",
            "environment": "production",
            "range": {
              "preset": "7d",
              "from": "2026-12-21",
              "to": "2026-12-27",
              "timezone": "Europe/Berlin",
              "days": 7
            },
            "dimension": "page",
            "rows": [
              {
                "value": "/",
                "visitors": 6120,
                "pageviews": 9840
              },
              {
                "value": "/pricing",
                "visitors": 2210,
                "pageviews": 2731
              },
              {
                "value": "/docs",
                "visitors": 1480,
                "pageviews": 3920
              }
            ],
            "next_cursor": null
          },
          {
            "site_id": "0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01",
            "environment": "production",
            "range": {
              "preset": "7d",
              "from": "2026-12-21",
              "to": "2026-12-27",
              "timezone": "Europe/Berlin",
              "days": 7
            },
            "dimension": "country",
            "rows": [
              {
                "value": "DE",
                "visitors": 4210,
                "pageviews": 10850
              },
              {
                "value": "US",
                "visitors": 2930,
                "pageviews": 7410
              },
              {
                "value": "FR",
                "visitors": 1120,
                "pageviews": 2870
              }
            ],
            "next_cursor": null
          },
          {
            "site_id": "0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01",
            "environment": "production",
            "range": {
              "preset": "7d",
              "from": "2026-12-21",
              "to": "2026-12-27",
              "timezone": "Europe/Berlin",
              "days": 7
            },
            "dimension": "device",
            "rows": [
              {
                "value": "desktop",
                "visitors": 7340,
                "pageviews": 19820
              },
              {
                "value": "mobile",
                "visitors": 4120,
                "pageviews": 9610
              },
              {
                "value": "tablet",
                "visitors": 380,
                "pageviews": 780
              }
            ],
            "next_cursor": null
          },
          {
            "site_id": "0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01",
            "environment": "production",
            "range": {
              "preset": "7d",
              "from": "2026-12-21",
              "to": "2026-12-27",
              "timezone": "Europe/Berlin",
              "days": 7
            },
            "dimension": "browser",
            "rows": [
              {
                "value": "Chrome",
                "visitors": 6010,
                "pageviews": 15730
              },
              {
                "value": "Safari",
                "visitors": 3420,
                "pageviews": 8510
              },
              {
                "value": "Firefox",
                "visitors": 1650,
                "pageviews": 4370
              }
            ],
            "next_cursor": null
          },
          {
            "site_id": "0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01",
            "environment": "production",
            "range": {
              "preset": "7d",
              "from": "2026-12-21",
              "to": "2026-12-27",
              "timezone": "Europe/Berlin",
              "days": 7
            },
            "dimension": "os",
            "rows": [
              {
                "value": "Windows",
                "visitors": 4180,
                "pageviews": 11420
              },
              {
                "value": "macOS",
                "visitors": 3060,
                "pageviews": 8150
              },
              {
                "value": "iOS",
                "visitors": 2410,
                "pageviews": 5630
              }
            ],
            "next_cursor": null
          }
        ],
        "conversions": {
          "site_id": "0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01",
          "environment": "production",
          "range": {
            "preset": "7d",
            "from": "2026-12-21",
            "to": "2026-12-27",
            "timezone": "Europe/Berlin",
            "days": 7
          },
          "reporting_currency": "EUR",
          "goals": [
            {
              "goal_id": "0193bb10-2a3b-7c4d-8e5f-6a7b8c9d0e1f",
              "name": "Signup",
              "type": "event",
              "count_by": "visits",
              "conversions": 412,
              "total": 14620,
              "conversion_rate": 0.028,
              "revenue": null
            }
          ]
        }
      } satisfies JsonBody<"viewSharedDashboard", 200>,
    },
  },
  listSegments: {
    method: "get",
    path: "/api/v1/sites/{site_id}/segments",
    status: 200,
    apiKey: false,
    examples: {
      "segments": {
        "data": [
          {
            "id": "0193ba10-4c5d-7e6f-8a9b-0c1d2e3f4a5b",
            "name": "German docs readers",
            "filters": [
              "country:is:DE",
              "page:contains:/docs"
            ],
            "deletable": true,
            "created_at": "2026-12-14T10:15:00Z"
          },
          {
            "id": "0193ba11-5d6e-7f8a-9b0c-1d2e3f4a5b6c",
            "name": "Search traffic",
            "filters": [
              "channel:is:organic_search"
            ],
            "deletable": false,
            "created_at": "2026-12-14T11:00:00Z"
          }
        ]
      } satisfies JsonBody<"listSegments", 200>,
    },
  },
  createSegment: {
    method: "post",
    path: "/api/v1/sites/{site_id}/segments",
    status: 201,
    apiKey: false,
    examples: {
      "germany": {
        "id": "0193ba10-4c5d-7e6f-8a9b-0c1d2e3f4a5b",
        "name": "German docs readers",
        "filters": [
          "country:is:DE",
          "page:contains:/docs"
        ],
        "deletable": true,
        "created_at": "2026-12-14T10:15:00Z"
      } satisfies JsonBody<"createSegment", 201>,
    },
  },
  deleteSegment: {
    method: "delete",
    path: "/api/v1/sites/{site_id}/segments/{segment_id}",
    status: 204,
    apiKey: false,
  },
  listDiagnostics: {
    method: "get",
    path: "/api/v1/sites/{site_id}/diagnostics",
    status: 200,
    apiKey: false,
    examples: {
      "diagnostics": {
        "data": [
          {
            "id": "0193f0a1-7c00-7000-8000-00000000d001",
            "received_at": "2026-12-25T10:15:02.120Z",
            "environment": "production",
            "outcome": "rejected",
            "code": "schema_violation",
            "event_index": 0,
            "event_id": "0193f0a1-7bf0-7c4a-9f2e-6a1d2b3c4d5e",
            "event_name": "signup",
            "pointer": "/events/0/properties/plan",
            "detail": "The property plan has a value that schema version 2 does not allow.",
            "payload": "{\"event_id\":\"0193f0a1-7bf0-7c4a-9f2e-6a1d2b3c4d5e\",\"name\":\"signup\",\"url\":\"https://shop.example.com/signup\",\"properties\":{\"plan\":\"enterprise\"}}"
          },
          {
            "id": "0193f0a1-6a00-7000-8000-00000000d002",
            "received_at": "2026-12-25T10:14:40.007Z",
            "environment": "production",
            "outcome": "warned",
            "code": "value_truncated",
            "event_index": 1,
            "event_id": "0193f0a1-69f0-7c4a-9f2e-6a1d2b3c4d5f",
            "event_name": "search",
            "pointer": "/events/1/properties/query",
            "detail": "The value was cut to 1024 characters.",
            "payload": "{\"event_id\":\"0193f0a1-69f0-7c4a-9f2e-6a1d2b3c4d5f\",\"name\":\"search\",\"properties\":{\"query\":\"…"
          }
        ],
        "next_cursor": null
      } satisfies JsonBody<"listDiagnostics", 200>,
    },
  },
  listEvents: {
    method: "get",
    path: "/api/v1/sites/{site_id}/events",
    status: 200,
    apiKey: false,
    examples: {
      "events": {
        "data": [
          {
            "event_id": "0193f0a1-7bf0-7c4a-9f2e-6a1d2b3c4d5e",
            "name": "signup",
            "environment": "production",
            "timestamp": "2026-12-25T10:14:58.000Z",
            "received_at": "2026-12-25T10:15:02.120Z",
            "page": {
              "hostname": "shop.example.com",
              "path": "/signup"
            },
            "referrer": {
              "hostname": "",
              "path": ""
            },
            "channel": "direct",
            "utm": {
              "source": "",
              "medium": "",
              "campaign": "",
              "term": "",
              "content": ""
            },
            "country": "DE",
            "region": "",
            "city": "",
            "browser": "Firefox",
            "browser_version": "133",
            "os": "Linux",
            "os_version": "",
            "device_type": "desktop",
            "is_bot": false,
            "properties": {
              "plan": "pro",
              "seats": 3,
              "trial": false
            },
            "revenue": {
              "amount": "49.9900",
              "currency": "EUR"
            },
            "schema_version": 2,
            "validation_status": "valid"
          },
          {
            "event_id": "0193f0a1-69f0-7c4a-9f2e-6a1d2b3c4d5f",
            "name": "pageview",
            "environment": "production",
            "timestamp": "2026-12-25T10:14:40.007Z",
            "received_at": "2026-12-25T10:14:40.007Z",
            "page": {
              "hostname": "shop.example.com",
              "path": "/pricing"
            },
            "referrer": {
              "hostname": "www.google.com",
              "path": "/"
            },
            "channel": "organic_search",
            "utm": {
              "source": "",
              "medium": "",
              "campaign": "",
              "term": "",
              "content": ""
            },
            "country": "FR",
            "region": "",
            "city": "",
            "browser": "Chrome",
            "browser_version": "131",
            "os": "Android",
            "os_version": "14",
            "device_type": "mobile",
            "is_bot": false,
            "properties": {},
            "revenue": null,
            "schema_version": null,
            "validation_status": "unvalidated"
          }
        ],
        "next_cursor": "MTc2NjY1NzY4MDAwN3wwMTkzZjBhMS02OWYwLTdjNGEtOWYyZS02YTFkMmIzYzRkNWY"
      } satisfies JsonBody<"listEvents", 200>,
    },
  },
  streamEvents: {
    method: "get",
    path: "/api/v1/sites/{site_id}/events/stream",
    status: 200,
    apiKey: false,
  },
  listEventSchemas: {
    method: "get",
    path: "/api/v1/sites/{site_id}/event-schemas",
    status: 200,
    apiKey: true,
    examples: {
      "schemas": {
        "data": [
          {
            "event_name": "checkout",
            "version": 1,
            "description": null,
            "properties": [
              {
                "path": "cart.items",
                "type": "integer",
                "required": false,
                "allowed_values": null,
                "description": null
              },
              {
                "path": "cart.total",
                "type": "decimal",
                "required": true,
                "allowed_values": null,
                "description": null
              }
            ],
            "created_at": "2026-12-25T09:05:00Z"
          },
          {
            "event_name": "signup",
            "version": 2,
            "description": "A visitor created an account.",
            "properties": [
              {
                "path": "plan",
                "type": "string",
                "required": true,
                "allowed_values": [
                  "free",
                  "pro",
                  "team"
                ],
                "description": null
              }
            ],
            "created_at": "2026-12-26T10:00:00Z"
          }
        ],
        "next_cursor": null
      } satisfies JsonBody<"listEventSchemas", 200>,
    },
  },
  createEventSchema: {
    method: "post",
    path: "/api/v1/sites/{site_id}/event-schemas",
    status: 201,
    apiKey: false,
    examples: {
      "signup": {
        "event_name": "signup",
        "version": 1,
        "description": "A visitor created an account.",
        "properties": [
          {
            "path": "plan",
            "type": "string",
            "required": true,
            "allowed_values": [
              "free",
              "pro",
              "team"
            ],
            "description": null
          },
          {
            "path": "referral_code",
            "type": "string",
            "required": false,
            "allowed_values": null,
            "description": null
          }
        ],
        "created_at": "2026-12-25T09:00:00Z"
      } satisfies JsonBody<"createEventSchema", 201>,
    },
  },
  getEventSchema: {
    method: "get",
    path: "/api/v1/sites/{site_id}/event-schemas/{event_name}",
    status: 200,
    apiKey: true,
    examples: {
      "signup": {
        "event_name": "signup",
        "version": 2,
        "description": "A visitor created an account.",
        "properties": [
          {
            "path": "plan",
            "type": "string",
            "required": true,
            "allowed_values": [
              "free",
              "pro",
              "team"
            ],
            "description": null
          },
          {
            "path": "referral_code",
            "type": "string",
            "required": false,
            "allowed_values": null,
            "description": null
          },
          {
            "path": "seats",
            "type": "integer",
            "required": false,
            "allowed_values": null,
            "description": "Seats bought with a team plan."
          }
        ],
        "created_at": "2026-12-26T10:00:00Z"
      } satisfies JsonBody<"getEventSchema", 200>,
    },
  },
  updateEventSchema: {
    method: "put",
    path: "/api/v1/sites/{site_id}/event-schemas/{event_name}",
    status: 200,
    apiKey: false,
    examples: {
      "signup": {
        "event_name": "signup",
        "version": 2,
        "description": "A visitor created an account.",
        "properties": [
          {
            "path": "plan",
            "type": "string",
            "required": true,
            "allowed_values": [
              "free",
              "pro",
              "team"
            ],
            "description": null
          },
          {
            "path": "referral_code",
            "type": "string",
            "required": false,
            "allowed_values": null,
            "description": null
          },
          {
            "path": "seats",
            "type": "integer",
            "required": false,
            "allowed_values": null,
            "description": "Seats bought with a team plan."
          }
        ],
        "created_at": "2026-12-26T10:00:00Z"
      } satisfies JsonBody<"updateEventSchema", 200>,
    },
  },
  deleteEventSchema: {
    method: "delete",
    path: "/api/v1/sites/{site_id}/event-schemas/{event_name}",
    status: 204,
    apiKey: false,
  },
  listEventSchemaVersions: {
    method: "get",
    path: "/api/v1/sites/{site_id}/event-schemas/{event_name}/versions",
    status: 200,
    apiKey: true,
    examples: {
      "versions": {
        "data": [
          {
            "event_name": "signup",
            "version": 2,
            "description": "A visitor created an account.",
            "properties": [
              {
                "path": "plan",
                "type": "string",
                "required": true,
                "allowed_values": [
                  "free",
                  "pro",
                  "team"
                ],
                "description": null
              }
            ],
            "created_at": "2026-12-26T10:00:00Z"
          },
          {
            "event_name": "signup",
            "version": 1,
            "description": "A visitor created an account.",
            "properties": [
              {
                "path": "plan",
                "type": "string",
                "required": true,
                "allowed_values": [
                  "free",
                  "pro",
                  "team"
                ],
                "description": null
              }
            ],
            "created_at": "2026-12-25T09:00:00Z"
          }
        ],
        "next_cursor": null
      } satisfies JsonBody<"listEventSchemaVersions", 200>,
    },
  },
  getEventSchemaVersion: {
    method: "get",
    path: "/api/v1/sites/{site_id}/event-schemas/{event_name}/versions/{version}",
    status: 200,
    apiKey: true,
    examples: {
      "signup": {
        "event_name": "signup",
        "version": 1,
        "description": "A visitor created an account.",
        "properties": [
          {
            "path": "plan",
            "type": "string",
            "required": true,
            "allowed_values": [
              "free",
              "pro",
              "team"
            ],
            "description": null
          },
          {
            "path": "referral_code",
            "type": "string",
            "required": false,
            "allowed_values": null,
            "description": null
          }
        ],
        "created_at": "2026-12-25T09:00:00Z"
      } satisfies JsonBody<"getEventSchemaVersion", 200>,
    },
  },
  listObservedEvents: {
    method: "get",
    path: "/api/v1/sites/{site_id}/observed-events",
    status: 200,
    apiKey: false,
    examples: {
      "default": {
        "data": [
          {
            "event_name": "pageview",
            "first_seen_at": "2026-12-10T09:12:40Z",
            "last_seen_at": "2026-12-26T10:15:02Z",
            "property_count": 0
          },
          {
            "event_name": "signup",
            "first_seen_at": "2026-12-12T14:03:11Z",
            "last_seen_at": "2026-12-26T09:58:47Z",
            "property_count": 3
          }
        ]
      } satisfies JsonBody<"listObservedEvents", 200>,
    },
  },
  getObservedEvent: {
    method: "get",
    path: "/api/v1/sites/{site_id}/observed-events/{event_name}",
    status: 200,
    apiKey: false,
    examples: {
      "default": {
        "event_name": "signup",
        "first_seen_at": "2026-12-12T14:03:11Z",
        "last_seen_at": "2026-12-26T09:58:47Z",
        "properties": [
          {
            "path": "plan",
            "types": [
              "string"
            ],
            "first_seen_at": "2026-12-12T14:03:11Z",
            "last_seen_at": "2026-12-26T09:58:47Z"
          },
          {
            "path": "referral.code",
            "types": [
              "string",
              "null"
            ],
            "first_seen_at": "2026-12-20T08:00:00Z",
            "last_seen_at": "2026-12-26T09:58:47Z"
          },
          {
            "path": "seats",
            "types": [
              "integer"
            ],
            "first_seen_at": "2026-12-12T14:03:11Z",
            "last_seen_at": "2026-12-25T17:20:05Z"
          }
        ]
      } satisfies JsonBody<"getObservedEvent", 200>,
    },
  },
  getDataQuality: {
    method: "get",
    path: "/api/v1/sites/{site_id}/data-quality",
    status: 200,
    apiKey: false,
    examples: {
      "default": {
        "environment": "production",
        "from": "2026-12-20",
        "to": "2026-12-26",
        "totals": {
          "stored": 18452,
          "warned": 37,
          "rejected": 112,
          "duplicates": 64
        },
        "events": [
          {
            "event_name": "signup",
            "stored": 812,
            "warned": 37,
            "rejected": 96,
            "duplicates": 12
          },
          {
            "event_name": "pageview",
            "stored": 17240,
            "warned": 0,
            "rejected": 0,
            "duplicates": 52
          },
          {
            "event_name": null,
            "stored": 0,
            "warned": 0,
            "rejected": 16,
            "duplicates": 0
          },
          {
            "event_name": "purchase",
            "stored": 400,
            "warned": 0,
            "rejected": 0,
            "duplicates": 0
          }
        ],
        "codes": [
          {
            "outcome": "rejected",
            "code": "schema_violation",
            "count": 96
          },
          {
            "outcome": "warned",
            "code": "personal_data_suspected",
            "count": 37
          },
          {
            "outcome": "rejected",
            "code": "invalid_event_name",
            "count": 16
          }
        ],
        "days": [
          {
            "day": "2026-12-20",
            "billable": 2611,
            "duplicates": 9,
            "rejected": 14
          },
          {
            "day": "2026-12-21",
            "billable": 2702,
            "duplicates": 11,
            "rejected": 18
          },
          {
            "day": "2026-12-22",
            "billable": 2580,
            "duplicates": 8,
            "rejected": 15
          },
          {
            "day": "2026-12-23",
            "billable": 2655,
            "duplicates": 10,
            "rejected": 17
          },
          {
            "day": "2026-12-24",
            "billable": 2590,
            "duplicates": 9,
            "rejected": 16
          }
        ]
      } satisfies JsonBody<"getDataQuality", 200>,
    },
  },
  listTrafficSpikes: {
    method: "get",
    path: "/api/v1/sites/{site_id}/traffic-spikes",
    status: 200,
    apiKey: false,
    examples: {
      "default": {
        "environment": "production",
        "timezone": "Europe/Berlin",
        "from": "2026-11-27",
        "to": "2026-12-26",
        "spikes": [
          {
            "date": "2026-12-19",
            "events": 14820,
            "expected": 2640,
            "ratio": 5.6,
            "peak_hour": 3,
            "peak_hour_events": 11904
          }
        ]
      } satisfies JsonBody<"listTrafficSpikes", 200>,
    },
  },
  getUsage: {
    method: "get",
    path: "/api/v1/organizations/{organization_id}/usage",
    status: 200,
    apiKey: false,
    examples: {
      "december": {
        "organization_id": "0193b9e8-4f10-7a21-9b32-0c4d5e6f7a80",
        "from": "2026-12-01",
        "to": "2026-12-31",
        "ledger_complete_through": "2026-12-02",
        "totals": {
          "billable_events": 20110,
          "duplicate_events": 31,
          "rejected_events": 112
        },
        "days": [
          {
            "date": "2026-12-01",
            "billable_events": 9870,
            "duplicate_events": 14,
            "rejected_events": 60
          },
          {
            "date": "2026-12-02",
            "billable_events": 10240,
            "duplicate_events": 17,
            "rejected_events": 52
          }
        ],
        "sites": [
          {
            "site_id": "0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01",
            "site_name": "Shop",
            "billable_events": 17600,
            "duplicate_events": 29,
            "rejected_events": 100
          },
          {
            "site_id": "0193b9f2-5d6e-7f80-9a1b-2c3d4e5f6a02",
            "site_name": null,
            "billable_events": 2510,
            "duplicate_events": 2,
            "rejected_events": 12
          }
        ],
        "current_period": {
          "starts_on": "2026-12-01",
          "ends_on": "2026-12-31",
          "complete_through": "2026-12-02",
          "plan": {
            "id": "early_access",
            "name": "Early access"
          },
          "production_events": 18000,
          "non_production_events": 2110,
          "production_allowance": null,
          "non_production_allowance": null,
          "production_forecast": 279000
        }
      } satisfies JsonBody<"getUsage", 200>,
    },
  },
  getQuota: {
    method: "get",
    path: "/api/v1/organizations/{organization_id}/quota",
    status: 200,
    apiKey: false,
    examples: {
      "grace": {
        "organization_id": "0193b9e8-4f10-7a21-9b32-0c4d5e6f7a80",
        "period_starts_on": "2026-12-01",
        "period_ends_on": "2026-12-31",
        "production": {
          "state": "grace",
          "events": 1012000,
          "allowance": 1000000,
          "grace_ends_at": "2026-12-27T04:10:00Z",
          "refused_until": null
        },
        "non_production": {
          "state": "normal",
          "events": 2110,
          "allowance": 100000,
          "grace_ends_at": null,
          "refused_until": null
        }
      } satisfies JsonBody<"getQuota", 200>,
    },
  },
  getBilling: {
    method: "get",
    path: "/api/v1/organizations/{organization_id}/billing",
    status: 200,
    apiKey: false,
    examples: {
      "trialing": {
        "organization_id": "0193b9e8-4f10-7a21-9b32-0c4d5e6f7a80",
        "enabled": true,
        "plan": {
          "id": "team",
          "name": "Team",
          "entitlements": {
            "events": {
              "included": true,
              "limit": 1000000
            },
            "non_production_events": {
              "included": true,
              "limit": 100000
            },
            "team_members": {
              "included": true,
              "limit": 10
            },
            "api_keys": {
              "included": true,
              "limit": 50
            },
            "shared_links": {
              "included": true,
              "limit": 50
            },
            "require_mfa": {
              "included": true,
              "limit": null
            }
          }
        },
        "status": "trialing",
        "trial_ends_at": "2027-01-11T09:30:00Z",
        "current_period_ends_at": "2027-01-11T09:30:00Z",
        "cancel_at_period_end": false,
        "trial_available": false,
        "can_manage": true,
        "plans": [
          {
            "id": "team",
            "name": "Team",
            "entitlements": {
              "events": {
                "included": true,
                "limit": 1000000
              },
              "non_production_events": {
                "included": true,
                "limit": 100000
              },
              "team_members": {
                "included": true,
                "limit": 10
              },
              "api_keys": {
                "included": true,
                "limit": 50
              },
              "shared_links": {
                "included": true,
                "limit": 50
              },
              "require_mfa": {
                "included": true,
                "limit": null
              }
            }
          },
          {
            "id": "business",
            "name": "Business",
            "entitlements": {
              "events": {
                "included": true,
                "limit": 10000000
              },
              "non_production_events": {
                "included": true,
                "limit": 1000000
              },
              "team_members": {
                "included": true,
                "limit": 50
              },
              "api_keys": {
                "included": true,
                "limit": 50
              },
              "shared_links": {
                "included": true,
                "limit": 50
              },
              "require_mfa": {
                "included": true,
                "limit": null
              }
            }
          }
        ]
      } satisfies JsonBody<"getBilling", 200>,
    },
  },
  createCheckoutSession: {
    method: "post",
    path: "/api/v1/organizations/{organization_id}/billing/checkout",
    status: 201,
    apiKey: false,
    examples: {
      "checkout": {
        "url": "https://checkout.stripe.com/c/pay/cs_test_a1b2c3"
      } satisfies JsonBody<"createCheckoutSession", 201>,
    },
  },
  createPortalSession: {
    method: "post",
    path: "/api/v1/organizations/{organization_id}/billing/portal",
    status: 201,
    apiKey: false,
    examples: {
      "portal": {
        "url": "https://billing.stripe.com/p/session/test_a1b2c3"
      } satisfies JsonBody<"createPortalSession", 201>,
    },
  },
  listInvoices: {
    method: "get",
    path: "/api/v1/organizations/{organization_id}/billing/invoices",
    status: 200,
    apiKey: false,
    examples: {
      "invoices": {
        "data": [
          {
            "id": "in_1QabcdEFGHijkl",
            "number": "4F2A1B3C-0002",
            "status": "open",
            "created_at": "2027-02-11T09:31:00Z",
            "total": 5950,
            "currency": "eur",
            "hosted_invoice_url": "https://invoice.stripe.com/i/acct_1Qabc/test_YWNjdF8x",
            "pdf_url": "https://pay.stripe.com/invoice/acct_1Qabc/test_YWNjdF8x/pdf"
          },
          {
            "id": "in_1QabcdEFGHijkm",
            "number": "4F2A1B3C-0001",
            "status": "paid",
            "created_at": "2027-01-11T09:31:00Z",
            "total": 5950,
            "currency": "eur",
            "hosted_invoice_url": "https://invoice.stripe.com/i/acct_1Qabc/test_YWNjdF8y",
            "pdf_url": "https://pay.stripe.com/invoice/acct_1Qabc/test_YWNjdF8y/pdf"
          }
        ]
      } satisfies JsonBody<"listInvoices", 200>,
    },
  },
  listPublicPlans: {
    method: "get",
    path: "/api/v1/public/plans",
    status: 200,
    apiKey: false,
    examples: {
      "plans": {
        "data": [
          {
            "id": "early_access",
            "name": "Early access",
            "entitlements": {
              "events": {
                "included": true,
                "limit": null
              },
              "non_production_events": {
                "included": true,
                "limit": null
              },
              "team_members": {
                "included": true,
                "limit": 500
              },
              "api_keys": {
                "included": true,
                "limit": 50
              },
              "shared_links": {
                "included": true,
                "limit": 50
              },
              "require_mfa": {
                "included": true,
                "limit": null
              }
            }
          },
          {
            "id": "team",
            "name": "Team",
            "entitlements": {
              "events": {
                "included": true,
                "limit": 1000000
              },
              "non_production_events": {
                "included": true,
                "limit": 100000
              },
              "team_members": {
                "included": true,
                "limit": 10
              },
              "api_keys": {
                "included": true,
                "limit": 50
              },
              "shared_links": {
                "included": true,
                "limit": 50
              },
              "require_mfa": {
                "included": true,
                "limit": null
              }
            }
          }
        ]
      } satisfies JsonBody<"listPublicPlans", 200>,
    },
  },
  receiveStripeEvent: {
    method: "post",
    path: "/api/v1/public/billing/stripe-events",
    status: 200,
    apiKey: false,
    examples: {
      "received": {
        "received": true
      } satisfies JsonBody<"receiveStripeEvent", 200>,
    },
  },
  receiveEmailEvent: {
    method: "post",
    path: "/api/v1/public/email/events",
    status: 200,
    apiKey: false,
    examples: {
      "received": {
        "received": true
      } satisfies JsonBody<"receiveEmailEvent", 200>,
    },
  },
  listMembers: {
    method: "get",
    path: "/api/v1/organizations/{organization_id}/members",
    status: 200,
    apiKey: false,
    examples: {
      "members": {
        "data": [
          {
            "user_id": "0193b9e8-3c2a-7b10-8a21-9f0e1d2c3b4a",
            "email": "ada@example.com",
            "display_name": "Ada Lovelace",
            "role": "owner",
            "joined_at": "2026-12-13T09:00:00Z"
          },
          {
            "user_id": "0193ba02-7c1d-7e2f-8a3b-4c5d6e7f8a9b",
            "email": "grace@example.com",
            "display_name": null,
            "role": "editor",
            "joined_at": "2026-12-20T14:12:00Z"
          }
        ]
      } satisfies JsonBody<"listMembers", 200>,
    },
  },
  updateMember: {
    method: "patch",
    path: "/api/v1/organizations/{organization_id}/members/{user_id}",
    status: 200,
    apiKey: false,
    examples: {
      "member": {
        "user_id": "0193ba02-7c1d-7e2f-8a3b-4c5d6e7f8a9b",
        "email": "grace@example.com",
        "display_name": "Grace Hopper",
        "role": "editor",
        "joined_at": "2026-12-20T14:12:00Z"
      } satisfies JsonBody<"updateMember", 200>,
    },
  },
  removeMember: {
    method: "delete",
    path: "/api/v1/organizations/{organization_id}/members/{user_id}",
    status: 204,
    apiKey: false,
  },
  leaveOrganization: {
    method: "post",
    path: "/api/v1/organizations/{organization_id}/leave",
    status: 204,
    apiKey: false,
  },
  listInvitations: {
    method: "get",
    path: "/api/v1/organizations/{organization_id}/invitations",
    status: 200,
    apiKey: false,
    examples: {
      "invitations": {
        "data": [
          {
            "id": "0193bc01-1a2b-7c3d-8e4f-5a6b7c8d9e0f",
            "email": "grace@example.com",
            "role": "editor",
            "invited_by": "Ada Lovelace",
            "status": "pending",
            "expires_at": "2027-01-04T10:00:00Z",
            "created_at": "2026-12-28T10:00:00Z"
          },
          {
            "id": "0193bb40-5c6d-7e8f-9a0b-1c2d3e4f5a6b",
            "email": "alan@example.com",
            "role": "viewer",
            "invited_by": null,
            "status": "expired",
            "expires_at": "2026-12-26T08:00:00Z",
            "created_at": "2026-12-19T08:00:00Z"
          }
        ]
      } satisfies JsonBody<"listInvitations", 200>,
    },
  },
  createInvitation: {
    method: "post",
    path: "/api/v1/organizations/{organization_id}/invitations",
    status: 201,
    apiKey: false,
    examples: {
      "invitation": {
        "id": "0193bc01-1a2b-7c3d-8e4f-5a6b7c8d9e0f",
        "email": "grace@example.com",
        "role": "editor",
        "invited_by": "Ada Lovelace",
        "status": "pending",
        "expires_at": "2027-01-04T10:00:00Z",
        "created_at": "2026-12-28T10:00:00Z"
      } satisfies JsonBody<"createInvitation", 201>,
    },
  },
  revokeInvitation: {
    method: "delete",
    path: "/api/v1/organizations/{organization_id}/invitations/{invitation_id}",
    status: 204,
    apiKey: false,
  },
  resendInvitation: {
    method: "post",
    path: "/api/v1/organizations/{organization_id}/invitations/{invitation_id}/resend",
    status: 200,
    apiKey: false,
    examples: {
      "invitation": {
        "id": "0193bc01-1a2b-7c3d-8e4f-5a6b7c8d9e0f",
        "email": "grace@example.com",
        "role": "editor",
        "invited_by": "Ada Lovelace",
        "status": "pending",
        "expires_at": "2027-01-04T10:00:00Z",
        "created_at": "2026-12-28T10:00:00Z"
      } satisfies JsonBody<"resendInvitation", 200>,
    },
  },
  describeInvitation: {
    method: "post",
    path: "/api/v1/invitations/describe",
    status: 200,
    apiKey: false,
    examples: {
      "invitation": {
        "organization_name": "Example Ltd",
        "role": "editor",
        "email": "grace@example.com",
        "invited_by": "Ada Lovelace",
        "expires_at": "2027-01-04T10:00:00Z"
      } satisfies JsonBody<"describeInvitation", 200>,
    },
  },
  acceptInvitation: {
    method: "post",
    path: "/api/v1/invitations/accept",
    status: 200,
    apiKey: false,
    examples: {
      "organization": {
        "id": "0193b9e8-4f10-7a21-9b32-0c4d5e6f7a80",
        "name": "Example Ltd",
        "role": "editor",
        "require_mfa": false,
        "created_at": "2026-12-13T09:00:00Z"
      } satisfies JsonBody<"acceptInvitation", 200>,
    },
  },
  listApiKeys: {
    method: "get",
    path: "/api/v1/organizations/{organization_id}/api-keys",
    status: 200,
    apiKey: false,
    examples: {
      "keys": {
        "data": [
          {
            "id": "0193bb12-4e5f-7a6b-8c7d-8e9f0a1b2c3d",
            "name": "Reporting job",
            "prefix": "om_sk_Pw4xC8vN",
            "scopes": [
              "stats:read"
            ],
            "created_at": "2026-12-25T11:00:00Z",
            "last_used_at": null,
            "previous_key_expires_at": null
          },
          {
            "id": "0193bb10-2c3d-7e4f-8a5b-6c7d8e9f0a1b",
            "name": "Checkout service",
            "prefix": "om_sk_7Hq2LmZ9",
            "scopes": [
              "events:write"
            ],
            "created_at": "2026-12-25T09:30:00Z",
            "last_used_at": "2026-12-25T10:42:00Z",
            "previous_key_expires_at": null
          }
        ]
      } satisfies JsonBody<"listApiKeys", 200>,
    },
  },
  createApiKey: {
    method: "post",
    path: "/api/v1/organizations/{organization_id}/api-keys",
    status: 201,
    apiKey: false,
    examples: {
      "created": {
        "api_key": {
          "id": "0193bb10-2c3d-7e4f-8a5b-6c7d8e9f0a1b",
          "name": "Checkout service",
          "prefix": "om_sk_7Hq2LmZ9",
          "scopes": [
            "events:write"
          ],
          "created_at": "2026-12-25T09:30:00Z",
          "last_used_at": null,
          "previous_key_expires_at": null
        },
        "secret": "om_sk_7Hq2LmZ9aB3cD4eF5gH6iJ7kL8mN9oP0qR1sT2uV"
      } satisfies JsonBody<"createApiKey", 201>,
    },
  },
  revokeApiKey: {
    method: "delete",
    path: "/api/v1/organizations/{organization_id}/api-keys/{api_key_id}",
    status: 204,
    apiKey: false,
  },
  rotateApiKey: {
    method: "post",
    path: "/api/v1/organizations/{organization_id}/api-keys/{api_key_id}/rotate",
    status: 200,
    apiKey: false,
    examples: {
      "rotated": {
        "api_key": {
          "id": "0193bb10-2c3d-7e4f-8a5b-6c7d8e9f0a1b",
          "name": "Checkout service",
          "prefix": "om_sk_Xe5Rt1Yu",
          "scopes": [
            "events:write"
          ],
          "created_at": "2026-12-25T09:30:00Z",
          "last_used_at": "2026-12-25T10:42:00Z",
          "previous_key_expires_at": "2026-12-26T12:00:00Z"
        },
        "secret": "om_sk_Xe5Rt1YuvW6xY7zA8bC9dE0fG1hI2jK3lM4nO5pQ"
      } satisfies JsonBody<"rotateApiKey", 200>,
    },
  },
  listAuditRecords: {
    method: "get",
    path: "/api/v1/organizations/{organization_id}/audit-log",
    status: 200,
    apiKey: false,
    examples: {
      "data": {
        "data": [
          {
            "id": "0193bd10-1a2b-7c3d-8e4f-5a6b7c8d9e01",
            "occurred_at": "2026-12-20T10:15:00Z",
            "actor": {
              "type": "user",
              "id": "0193b9e0-1a2b-7c3d-8e4f-5a6b7c8d9e00",
              "name": "Ada Lovelace"
            },
            "action": "site.retention_changed",
            "target": {
              "type": "site",
              "id": "0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01"
            },
            "details": {
              "from": "24",
              "to": "6"
            },
            "request_id": "01JFH2W8YQ7Z5M3N4P6R8T0V2X"
          },
          {
            "id": "0193bd0f-1a2b-7c3d-8e4f-5a6b7c8d9e02",
            "occurred_at": "2026-12-20T09:01:12Z",
            "actor": {
              "type": "system",
              "id": null,
              "name": null
            },
            "action": "export.succeeded",
            "target": {
              "type": "export",
              "id": "0193bc20-1a2b-7c3d-8e4f-5a6b7c8d9e0f"
            },
            "details": {
              "site_id": "0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01",
              "rows": "184213"
            },
            "request_id": null
          }
        ],
        "next_cursor": null
      } satisfies JsonBody<"listAuditRecords", 200>,
    },
  },
  listSupportGrants: {
    method: "get",
    path: "/api/v1/organizations/{organization_id}/support-access",
    status: 200,
    apiKey: false,
    examples: {
      "grants": {
        "data": [
          {
            "id": "0193cc20-5a6b-7c8d-9e0f-1a2b3c4d5e6f",
            "site_id": "0193b8f0-1a2b-7c3d-8e4f-5a6b7c8d9e0f",
            "note": "Ticket 4711, numbers since the redesign",
            "granted_by": "0193b8e0-0a1b-7c2d-8e3f-4a5b6c7d8e9f",
            "created_at": "2026-12-28T09:00:00Z",
            "expires_at": "2026-12-30T09:00:00Z",
            "revoked_at": null,
            "in_force": true,
            "views": 2,
            "last_viewed_at": "2026-12-28T10:12:00Z"
          },
          {
            "id": "0193cb10-4f5a-7b6c-8d7e-9f0a1b2c3d4e",
            "site_id": null,
            "note": null,
            "granted_by": "0193b8e0-0a1b-7c2d-8e3f-4a5b6c7d8e9f",
            "created_at": "2026-12-20T14:00:00Z",
            "expires_at": "2026-12-27T14:00:00Z",
            "revoked_at": "2026-12-21T08:30:00Z",
            "in_force": false,
            "views": 0,
            "last_viewed_at": null
          }
        ]
      } satisfies JsonBody<"listSupportGrants", 200>,
    },
  },
  createSupportGrant: {
    method: "post",
    path: "/api/v1/organizations/{organization_id}/support-access",
    status: 201,
    apiKey: false,
    examples: {
      "created": {
        "id": "0193cc20-5a6b-7c8d-9e0f-1a2b3c4d5e6f",
        "site_id": "0193b8f0-1a2b-7c3d-8e4f-5a6b7c8d9e0f",
        "note": "Ticket 4711, numbers since the redesign",
        "granted_by": "0193b8e0-0a1b-7c2d-8e3f-4a5b6c7d8e9f",
        "created_at": "2026-12-28T09:00:00Z",
        "expires_at": "2026-12-30T09:00:00Z",
        "revoked_at": null,
        "in_force": true,
        "views": 0,
        "last_viewed_at": null
      } satisfies JsonBody<"createSupportGrant", 201>,
    },
  },
  revokeSupportGrant: {
    method: "post",
    path: "/api/v1/organizations/{organization_id}/support-access/{grant_id}/revoke",
    status: 200,
    apiKey: false,
    examples: {
      "revoked": {
        "id": "0193cc20-5a6b-7c8d-9e0f-1a2b3c4d5e6f",
        "site_id": "0193b8f0-1a2b-7c3d-8e4f-5a6b7c8d9e0f",
        "note": "Ticket 4711, numbers since the redesign",
        "granted_by": "0193b8e0-0a1b-7c2d-8e3f-4a5b6c7d8e9f",
        "created_at": "2026-12-28T09:00:00Z",
        "expires_at": "2026-12-30T09:00:00Z",
        "revoked_at": "2026-12-28T11:00:00Z",
        "in_force": false,
        "views": 2,
        "last_viewed_at": "2026-12-28T10:12:00Z"
      } satisfies JsonBody<"revokeSupportGrant", 200>,
    },
  },
  listSuspensions: {
    method: "get",
    path: "/api/v1/organizations/{organization_id}/suspensions",
    status: 200,
    apiKey: false,
    examples: {
      "suspended": {
        "data": [
          {
            "id": "0193cc30-6b7c-7d8e-9f0a-1b2c3d4e5f6a",
            "site_id": "0193b8f0-1a2b-7c3d-8e4f-5a6b7c8d9e0f",
            "notice": "The site sends automated spam traffic. Reply to support to have collection resumed.",
            "created_at": "2026-12-28T12:00:00Z",
            "lifted_at": null,
            "in_force": true
          }
        ]
      } satisfies JsonBody<"listSuspensions", 200>,
    },
  },
  listDeletionRequests: {
    method: "get",
    path: "/api/v1/sites/{site_id}/deletion-requests",
    status: 200,
    apiKey: false,
    examples: {
      "data": {
        "data": [
          {
            "id": "0193ba14-2c3d-7e4f-8a5b-6c7d8e9f0a12",
            "scope": "data",
            "site_id": "0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01",
            "criteria": {
              "environment": "production",
              "from": "2026-12-10",
              "to": "2026-12-11"
            },
            "status": "completed",
            "requested_at": "2026-12-13T12:10:00Z",
            "delete_by": "2026-12-20T12:10:00Z",
            "completed_at": "2026-12-14T03:40:00Z"
          }
        ],
        "next_cursor": null
      } satisfies JsonBody<"listDeletionRequests", 200>,
    },
  },
  createDeletionRequest: {
    method: "post",
    path: "/api/v1/sites/{site_id}/deletion-requests",
    status: 202,
    apiKey: false,
    examples: {
      "data": {
        "id": "0193ba14-2c3d-7e4f-8a5b-6c7d8e9f0a12",
        "scope": "data",
        "site_id": "0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01",
        "criteria": {
          "environment": "production",
          "from": "2026-12-10",
          "to": "2026-12-11"
        },
        "status": "requested",
        "requested_at": "2026-12-13T12:10:00Z",
        "delete_by": "2026-12-20T12:10:00Z",
        "completed_at": null
      } satisfies JsonBody<"createDeletionRequest", 202>,
    },
  },
  getDeletionRequest: {
    method: "get",
    path: "/api/v1/deletion-requests/{deletion_request_id}",
    status: 200,
    apiKey: false,
    examples: {
      "running": {
        "id": "0193ba12-0a1b-7c2d-9e3f-4a5b6c7d8e90",
        "scope": "site",
        "site_id": "0193b9f2-5d6e-7f80-9a1b-2c3d4e5f6a02",
        "criteria": null,
        "status": "running",
        "requested_at": "2026-12-13T12:05:00Z",
        "delete_by": "2026-12-20T12:05:00Z",
        "completed_at": null
      } satisfies JsonBody<"getDeletionRequest", 200>,
      "completed": {
        "id": "0193ba12-0a1b-7c2d-9e3f-4a5b6c7d8e90",
        "scope": "site",
        "site_id": "0193b9f2-5d6e-7f80-9a1b-2c3d4e5f6a02",
        "criteria": null,
        "status": "completed",
        "requested_at": "2026-12-13T12:05:00Z",
        "delete_by": "2026-12-20T12:05:00Z",
        "completed_at": "2026-12-14T03:12:40Z"
      } satisfies JsonBody<"getDeletionRequest", 200>,
    },
  },
  listExports: {
    method: "get",
    path: "/api/v1/sites/{site_id}/exports",
    status: 200,
    apiKey: false,
    examples: {
      "data": {
        "data": [
          {
            "id": "0193bc20-1a2b-7c3d-8e4f-5a6b7c8d9e0f",
            "site_id": "0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01",
            "dataset": "events",
            "format": "csv",
            "environment": null,
            "from": "2026-12-01",
            "to": "2026-12-31",
            "status": "succeeded",
            "error": null,
            "rows": 184213,
            "size_bytes": 41943040,
            "requested_at": "2027-01-02T09:00:00Z",
            "finished_at": "2027-01-02T09:01:12Z",
            "expires_at": "2027-01-09T09:01:12Z",
            "download_url": "https://storage.example.com/openmetrics-exports/sites/0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01/exports/0193bc20-1a2b-7c3d-8e4f-5a6b7c8d9e0f.csv?X-Amz-Algorithm=AWS4-HMAC-SHA256&X-Amz-Expires=86400&X-Amz-Signature=0f1e",
            "download_expires_at": "2027-01-03T09:05:00Z",
            "schedule_id": null
          }
        ],
        "next_cursor": null
      } satisfies JsonBody<"listExports", 200>,
    },
  },
  createExport: {
    method: "post",
    path: "/api/v1/sites/{site_id}/exports",
    status: 202,
    apiKey: false,
    examples: {
      "queued": {
        "id": "0193bc20-1a2b-7c3d-8e4f-5a6b7c8d9e0f",
        "site_id": "0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01",
        "dataset": "events",
        "format": "parquet",
        "environment": "production",
        "from": "2026-12-01",
        "to": "2026-12-31",
        "status": "queued",
        "error": null,
        "rows": null,
        "size_bytes": null,
        "requested_at": "2027-01-02T09:00:00Z",
        "finished_at": null,
        "expires_at": null,
        "download_url": null,
        "download_expires_at": null,
        "schedule_id": null
      } satisfies JsonBody<"createExport", 202>,
    },
  },
  getExport: {
    method: "get",
    path: "/api/v1/exports/{export_id}",
    status: 200,
    apiKey: false,
    examples: {
      "queued": {
        "id": "0193bc20-1a2b-7c3d-8e4f-5a6b7c8d9e0f",
        "site_id": "0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01",
        "dataset": "events",
        "format": "parquet",
        "environment": "production",
        "from": "2026-12-01",
        "to": "2026-12-31",
        "status": "queued",
        "error": null,
        "rows": null,
        "size_bytes": null,
        "requested_at": "2027-01-02T09:00:00Z",
        "finished_at": null,
        "expires_at": null,
        "download_url": null,
        "download_expires_at": null,
        "schedule_id": null
      } satisfies JsonBody<"getExport", 200>,
      "succeeded": {
        "id": "0193bc20-1a2b-7c3d-8e4f-5a6b7c8d9e0f",
        "site_id": "0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01",
        "dataset": "events",
        "format": "parquet",
        "environment": "production",
        "from": "2026-12-01",
        "to": "2026-12-31",
        "status": "succeeded",
        "error": null,
        "rows": 184213,
        "size_bytes": 9437184,
        "requested_at": "2027-01-02T09:00:00Z",
        "finished_at": "2027-01-02T09:01:12Z",
        "expires_at": "2027-01-09T09:01:12Z",
        "download_url": "https://storage.example.com/openmetrics-exports/sites/0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01/exports/0193bc20-1a2b-7c3d-8e4f-5a6b7c8d9e0f.parquet?X-Amz-Algorithm=AWS4-HMAC-SHA256&X-Amz-Expires=86400&X-Amz-Signature=0f1e",
        "download_expires_at": "2027-01-03T09:05:00Z",
        "schedule_id": null
      } satisfies JsonBody<"getExport", 200>,
    },
  },
  deleteExport: {
    method: "delete",
    path: "/api/v1/exports/{export_id}",
    status: 204,
    apiKey: false,
  },
  listExportSchedules: {
    method: "get",
    path: "/api/v1/sites/{site_id}/export-schedules",
    status: 200,
    apiKey: false,
    examples: {
      "data": {
        "data": [
          {
            "id": "0193bc30-4d5e-7f6a-8b7c-9d0e1f2a3b4c",
            "site_id": "0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01",
            "dataset": "events",
            "format": "parquet",
            "environment": null,
            "frequency": "weekly",
            "next_run_at": "2027-01-04T05:00:00Z",
            "last_export_id": null,
            "created_at": "2027-01-02T09:00:00Z"
          }
        ]
      } satisfies JsonBody<"listExportSchedules", 200>,
    },
  },
  createExportSchedule: {
    method: "post",
    path: "/api/v1/sites/{site_id}/export-schedules",
    status: 201,
    apiKey: false,
    examples: {
      "weekly": {
        "id": "0193bc30-4d5e-7f6a-8b7c-9d0e1f2a3b4c",
        "site_id": "0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01",
        "dataset": "events",
        "format": "parquet",
        "environment": null,
        "frequency": "weekly",
        "next_run_at": "2027-01-04T05:00:00Z",
        "last_export_id": null,
        "created_at": "2027-01-02T09:00:00Z"
      } satisfies JsonBody<"createExportSchedule", 201>,
    },
  },
  deleteExportSchedule: {
    method: "delete",
    path: "/api/v1/export-schedules/{export_schedule_id}",
    status: 204,
    apiKey: false,
  },
  listImports: {
    method: "get",
    path: "/api/v1/sites/{site_id}/imports",
    status: 200,
    apiKey: false,
    examples: {
      "data": {
        "data": [
          {
            "id": "0193bc40-5e6f-7a8b-9c0d-1e2f3a4b5c6d",
            "site_id": "0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01",
            "source": "csv",
            "environment": "production",
            "file_name": "history.csv",
            "size_bytes": 1048576,
            "status": "failed",
            "error": "invalid_rows",
            "error_detail": "2 rows are invalid. Nothing was imported.",
            "rows": 12000,
            "imported_rows": null,
            "row_errors": [
              {
                "row": 17,
                "field": "timestamp",
                "message": "Not a date and time with an offset, such as 2026-03-01T12:00:00Z."
              },
              {
                "row": 4211,
                "field": "name",
                "message": "Required."
              }
            ],
            "row_error_count": 2,
            "first_date": null,
            "last_date": null,
            "upload_url": null,
            "upload_expires_at": null,
            "created_at": "2027-01-02T09:00:00Z",
            "finished_at": "2027-01-02T09:00:41Z"
          }
        ],
        "next_cursor": null
      } satisfies JsonBody<"listImports", 200>,
    },
  },
  createImport: {
    method: "post",
    path: "/api/v1/sites/{site_id}/imports",
    status: 201,
    apiKey: false,
    examples: {
      "awaitingUpload": {
        "id": "0193bc40-5e6f-7a8b-9c0d-1e2f3a4b5c6d",
        "site_id": "0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01",
        "source": "ga4",
        "environment": "production",
        "file_name": "events_2026.json",
        "size_bytes": 73400320,
        "status": "awaiting_upload",
        "error": null,
        "error_detail": null,
        "rows": null,
        "imported_rows": null,
        "row_errors": [],
        "row_error_count": 0,
        "first_date": null,
        "last_date": null,
        "upload_url": "https://storage.example.com/openmetrics-exports/sites/0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01/imports/0193bc40-5e6f-7a8b-9c0d-1e2f3a4b5c6d?X-Amz-Algorithm=AWS4-HMAC-SHA256&X-Amz-Expires=3600&X-Amz-SignedHeaders=content-length%3Bhost&X-Amz-Signature=9a8b",
        "upload_expires_at": "2027-01-02T10:00:00Z",
        "created_at": "2027-01-02T09:00:00Z",
        "finished_at": null
      } satisfies JsonBody<"createImport", 201>,
    },
  },
  getImport: {
    method: "get",
    path: "/api/v1/imports/{import_id}",
    status: 200,
    apiKey: false,
    examples: {
      "awaitingUpload": {
        "id": "0193bc40-5e6f-7a8b-9c0d-1e2f3a4b5c6d",
        "site_id": "0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01",
        "source": "ga4",
        "environment": "production",
        "file_name": "events_2026.json",
        "size_bytes": 73400320,
        "status": "awaiting_upload",
        "error": null,
        "error_detail": null,
        "rows": null,
        "imported_rows": null,
        "row_errors": [],
        "row_error_count": 0,
        "first_date": null,
        "last_date": null,
        "upload_url": "https://storage.example.com/openmetrics-exports/sites/0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01/imports/0193bc40-5e6f-7a8b-9c0d-1e2f3a4b5c6d?X-Amz-Algorithm=AWS4-HMAC-SHA256&X-Amz-Expires=3600&X-Amz-SignedHeaders=content-length%3Bhost&X-Amz-Signature=9a8b",
        "upload_expires_at": "2027-01-02T10:00:00Z",
        "created_at": "2027-01-02T09:00:00Z",
        "finished_at": null
      } satisfies JsonBody<"getImport", 200>,
      "succeeded": {
        "id": "0193bc40-5e6f-7a8b-9c0d-1e2f3a4b5c6d",
        "site_id": "0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01",
        "source": "ga4",
        "environment": "production",
        "file_name": "events_2026.json",
        "size_bytes": 73400320,
        "status": "succeeded",
        "error": null,
        "error_detail": null,
        "rows": 412933,
        "imported_rows": 301120,
        "row_errors": [],
        "row_error_count": 0,
        "first_date": "2026-01-01",
        "last_date": "2026-11-30",
        "upload_url": null,
        "upload_expires_at": null,
        "created_at": "2027-01-02T09:00:00Z",
        "finished_at": "2027-01-02T09:03:10Z"
      } satisfies JsonBody<"getImport", 200>,
    },
  },
  deleteImport: {
    method: "delete",
    path: "/api/v1/imports/{import_id}",
    status: 204,
    apiKey: false,
  },
  startImport: {
    method: "post",
    path: "/api/v1/imports/{import_id}/start",
    status: 202,
    apiKey: false,
    examples: {
      "succeeded": {
        "id": "0193bc40-5e6f-7a8b-9c0d-1e2f3a4b5c6d",
        "site_id": "0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01",
        "source": "ga4",
        "environment": "production",
        "file_name": "events_2026.json",
        "size_bytes": 73400320,
        "status": "succeeded",
        "error": null,
        "error_detail": null,
        "rows": 412933,
        "imported_rows": 301120,
        "row_errors": [],
        "row_error_count": 0,
        "first_date": "2026-01-01",
        "last_date": "2026-11-30",
        "upload_url": null,
        "upload_expires_at": null,
        "created_at": "2027-01-02T09:00:00Z",
        "finished_at": "2027-01-02T09:03:10Z"
      } satisfies JsonBody<"startImport", 202>,
    },
  },
} as const;

/** The success body of every operation; `never` for operations without a body. */
export type OperationSuccessBody = {
  getMe: JsonBody<"getMe", 200>;
  updateMe: JsonBody<"updateMe", 200>;
  deleteMe: JsonBody<"deleteMe", 202>;
  acceptTerms: JsonBody<"acceptTerms", 200>;
  listNotifications: JsonBody<"listNotifications", 200>;
  markNotificationsRead: never;
  getNotificationSettings: JsonBody<"getNotificationSettings", 200>;
  updateNotificationSettings: JsonBody<"updateNotificationSettings", 200>;
  listSessions: JsonBody<"listSessions", 200>;
  endSessions: never;
  endSession: never;
  listOrganizations: JsonBody<"listOrganizations", 200>;
  createOrganization: JsonBody<"createOrganization", 201>;
  getOrganization: JsonBody<"getOrganization", 200>;
  updateOrganization: JsonBody<"updateOrganization", 200>;
  deleteOrganization: JsonBody<"deleteOrganization", 202>;
  listSites: JsonBody<"listSites", 200>;
  createSite: JsonBody<"createSite", 201>;
  getSite: JsonBody<"getSite", 200>;
  updateSite: JsonBody<"updateSite", 200>;
  deleteSite: JsonBody<"deleteSite", 202>;
  getSitePrivacy: JsonBody<"getSitePrivacy", 200>;
  updateSitePrivacy: JsonBody<"updateSitePrivacy", 200>;
  listHostnames: JsonBody<"listHostnames", 200>;
  addHostname: JsonBody<"addHostname", 201>;
  removeHostname: never;
  listTrackingKeys: JsonBody<"listTrackingKeys", 200>;
  listEnvironments: JsonBody<"listEnvironments", 200>;
  createEnvironment: JsonBody<"createEnvironment", 201>;
  updateEnvironment: JsonBody<"updateEnvironment", 200>;
  deleteEnvironment: JsonBody<"deleteEnvironment", 202>;
  rotateTrackingKey: JsonBody<"rotateTrackingKey", 200>;
  getInstallation: JsonBody<"getInstallation", 200>;
  getStatsAggregate: JsonBody<"getStatsAggregate", 200>;
  getStatsTimeseries: JsonBody<"getStatsTimeseries", 200>;
  getStatsBreakdown: JsonBody<"getStatsBreakdown", 200>;
  getStatsEvents: JsonBody<"getStatsEvents", 200>;
  getStatsPages: JsonBody<"getStatsPages", 200>;
  getStatsRealtime: JsonBody<"getStatsRealtime", 200>;
  getStatsLive: JsonBody<"getStatsLive", 200>;
  getStatsConversions: JsonBody<"getStatsConversions", 200>;
  getStatsRevenue: JsonBody<"getStatsRevenue", 200>;
  getReportResults: JsonBody<"getReportResults", 200>;
  previewReport: JsonBody<"previewReport", 200>;
  getStatsFunnel: JsonBody<"getStatsFunnel", 200>;
  listAlertRules: JsonBody<"listAlertRules", 200>;
  createAlertRule: JsonBody<"createAlertRule", 201>;
  deleteAlertRule: never;
  listGoals: JsonBody<"listGoals", 200>;
  createGoal: JsonBody<"createGoal", 201>;
  updateGoal: JsonBody<"updateGoal", 200>;
  deleteGoal: never;
  listFunnels: JsonBody<"listFunnels", 200>;
  createFunnel: JsonBody<"createFunnel", 201>;
  updateFunnel: JsonBody<"updateFunnel", 200>;
  deleteFunnel: never;
  listAnnotations: JsonBody<"listAnnotations", 200>;
  createAnnotation: JsonBody<"createAnnotation", 201>;
  updateAnnotation: JsonBody<"updateAnnotation", 200>;
  deleteAnnotation: never;
  listReports: JsonBody<"listReports", 200>;
  createReport: JsonBody<"createReport", 201>;
  getReport: JsonBody<"getReport", 200>;
  updateReport: JsonBody<"updateReport", 200>;
  deleteReport: never;
  listReportSchedules: JsonBody<"listReportSchedules", 200>;
  createReportSchedule: JsonBody<"createReportSchedule", 201>;
  updateReportSchedule: JsonBody<"updateReportSchedule", 200>;
  deleteReportSchedule: never;
  confirmReportEmails: JsonBody<"confirmReportEmails", 200>;
  unsubscribeReportEmails: JsonBody<"unsubscribeReportEmails", 200>;
  listSharedLinks: JsonBody<"listSharedLinks", 200>;
  createSharedLink: JsonBody<"createSharedLink", 201>;
  revokeSharedLink: never;
  describeSharedDashboard: JsonBody<"describeSharedDashboard", 200>;
  viewSharedDashboard: JsonBody<"viewSharedDashboard", 200>;
  listSegments: JsonBody<"listSegments", 200>;
  createSegment: JsonBody<"createSegment", 201>;
  deleteSegment: never;
  listDiagnostics: JsonBody<"listDiagnostics", 200>;
  listEvents: JsonBody<"listEvents", 200>;
  streamEvents: never;
  listEventSchemas: JsonBody<"listEventSchemas", 200>;
  createEventSchema: JsonBody<"createEventSchema", 201>;
  getEventSchema: JsonBody<"getEventSchema", 200>;
  updateEventSchema: JsonBody<"updateEventSchema", 200>;
  deleteEventSchema: never;
  listEventSchemaVersions: JsonBody<"listEventSchemaVersions", 200>;
  getEventSchemaVersion: JsonBody<"getEventSchemaVersion", 200>;
  listObservedEvents: JsonBody<"listObservedEvents", 200>;
  getObservedEvent: JsonBody<"getObservedEvent", 200>;
  getDataQuality: JsonBody<"getDataQuality", 200>;
  listTrafficSpikes: JsonBody<"listTrafficSpikes", 200>;
  getUsage: JsonBody<"getUsage", 200>;
  getQuota: JsonBody<"getQuota", 200>;
  getBilling: JsonBody<"getBilling", 200>;
  createCheckoutSession: JsonBody<"createCheckoutSession", 201>;
  createPortalSession: JsonBody<"createPortalSession", 201>;
  listInvoices: JsonBody<"listInvoices", 200>;
  listPublicPlans: JsonBody<"listPublicPlans", 200>;
  receiveStripeEvent: JsonBody<"receiveStripeEvent", 200>;
  receiveEmailEvent: JsonBody<"receiveEmailEvent", 200>;
  listMembers: JsonBody<"listMembers", 200>;
  updateMember: JsonBody<"updateMember", 200>;
  removeMember: never;
  leaveOrganization: never;
  listInvitations: JsonBody<"listInvitations", 200>;
  createInvitation: JsonBody<"createInvitation", 201>;
  revokeInvitation: never;
  resendInvitation: JsonBody<"resendInvitation", 200>;
  describeInvitation: JsonBody<"describeInvitation", 200>;
  acceptInvitation: JsonBody<"acceptInvitation", 200>;
  listApiKeys: JsonBody<"listApiKeys", 200>;
  createApiKey: JsonBody<"createApiKey", 201>;
  revokeApiKey: never;
  rotateApiKey: JsonBody<"rotateApiKey", 200>;
  listAuditRecords: JsonBody<"listAuditRecords", 200>;
  listSupportGrants: JsonBody<"listSupportGrants", 200>;
  createSupportGrant: JsonBody<"createSupportGrant", 201>;
  revokeSupportGrant: JsonBody<"revokeSupportGrant", 200>;
  listSuspensions: JsonBody<"listSuspensions", 200>;
  listDeletionRequests: JsonBody<"listDeletionRequests", 200>;
  createDeletionRequest: JsonBody<"createDeletionRequest", 202>;
  getDeletionRequest: JsonBody<"getDeletionRequest", 200>;
  listExports: JsonBody<"listExports", 200>;
  createExport: JsonBody<"createExport", 202>;
  getExport: JsonBody<"getExport", 200>;
  deleteExport: never;
  listExportSchedules: JsonBody<"listExportSchedules", 200>;
  createExportSchedule: JsonBody<"createExportSchedule", 201>;
  deleteExportSchedule: never;
  listImports: JsonBody<"listImports", 200>;
  createImport: JsonBody<"createImport", 201>;
  getImport: JsonBody<"getImport", 200>;
  deleteImport: never;
  startImport: JsonBody<"startImport", 202>;
};
