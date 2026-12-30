// This file is generated from contracts/openapi.yaml by packages/api-client/scripts/generate.mjs.
// Do not edit it by hand. Run `pnpm --filter @openmetrics/api-client generate` after changing the contract.

export interface paths {
    "/api/v1/me": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        /**
         * Get the signed-in user
         * @description Returns the profile of the signed-in user. On the first call after sign-up, the profile
         *     is created from the identity provider's userinfo claims; email and name are refreshed from
         *     the provider periodically. Accounts whose email address is not verified are refused, and
         *     so are accounts whose deletion was requested: they get `403 account_disabled` from every
         *     endpoint.
         */
        get: operations["getMe"];
        put?: never;
        post?: never;
        /**
         * Delete the signed-in user's account
         * @description Starts the deletion of the caller's account through a deletion request
         *     (docs/ARCHITECTURE.md, section 9.2).
         *
         *     - Immediately: the account is blocked. Every request of the user is refused with
         *       `403 account_disabled`, so the data is invisible; the dashboard ends the session.
         *     - Grace period of 24 hours: the request stays `requested`, and support can cancel it
         *       when the user asks, which unblocks the account. Nothing is deleted yet.
         *     - Then every site of the organizations in which the user is the only member is deleted
         *       through its own site deletion request. Once those are done, the request deletes these
         *       organizations and the user's profile and memberships.
         *     - Data is deleted from live systems within 7 days and gone from backups when the backup
         *       retention period ends. Aggregated usage records without personal data are kept for
         *       billing.
         *     - The sign-in at the identity provider is not deleted yet. Signing in again after the
         *       deletion is completed starts a new, empty account.
         *
         *     The account cannot be deleted while the user is the only owner of an organization that
         *     has other members (`409 conflict`): another member must be made owner first, or the
         *     organization must be deleted. This only becomes possible with teams in Phase 5.
         *
         *     Nor while an organization deleted with the account (one the user is the only member of)
         *     has a subscription that renews (`409 subscription_active`): cancel it under Billing &
         *     Usage first. A subscription set to end at the end of its period does not stop the deletion.
         */
        delete: operations["deleteMe"];
        options?: never;
        head?: never;
        /**
         * Change the signed-in user's settings
         * @description Changes the user's own settings. Today the language (`locale`), which the dashboard uses
         *     when this browser has no language chosen, and which emails to the user are written in.
         *     Sending the same settings again changes nothing.
         */
        patch: operations["updateMe"];
        trace?: never;
    };
    "/api/v1/me/terms": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        get?: never;
        put?: never;
        /**
         * Accept the current terms of service
         * @description Records that the signed-in user accepted the current version of the terms of service
         *     (with the privacy policy and, for organizations, the data processing agreement they
         *     refer to), and when. The dashboard asks for it after sign-up and whenever the version
         *     changes. Accepting a version again keeps the first time it was accepted.
         */
        post: operations["acceptTerms"];
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/v1/me/notifications": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        /**
         * List the signed-in user's notifications
         * @description The user's 50 most recent in-app notifications, newest first, with the number of unread
         *     ones (docs/ARCHITECTURE.md feature C8). Notifications are kept for 90 days. `link` is a
         *     path in the web app to the notification's cause.
         */
        get: operations["listNotifications"];
        put?: never;
        post?: never;
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/v1/me/notifications/read": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        get?: never;
        put?: never;
        /**
         * Mark notifications as read
         * @description Marks the listed notifications, or with `all` every notification of the user, as read.
         *     Notifications already read, and IDs that are not the user's, are left as they are.
         */
        post: operations["markNotificationsRead"];
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/v1/me/notification-settings": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        /**
         * Get the signed-in user's notification settings
         * @description For every kind of notification, whether the user gets it by email and in the app.
         *     `required` kinds (billing, and the hard event limit) are always sent by both.
         */
        get: operations["getNotificationSettings"];
        /**
         * Change the signed-in user's notification settings
         * @description Sets the channels of the kinds listed; kinds left out keep theirs. Turning a `required`
         *     kind off, listing a kind twice or turning email on for `team_invited` (its invitation
         *     email is always sent, so the notification is in the app only) answers `422 validation_failed`.
         */
        put: operations["updateNotificationSettings"];
        post?: never;
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/v1/me/sessions": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        /**
         * List the signed-in user's sessions
         * @description The browsers in which the user is signed in at the identity provider. The dashboard
         *     marks its own session itself, with the session ID of its sign-in.
         */
        get: operations["listSessions"];
        put?: never;
        post?: never;
        /**
         * End the signed-in user's sessions
         * @description Ends every session of the user at the identity provider, except the one named in
         *     `except`. A dashboard signed in with an ended session signs out within a minute.
         *     Recorded in the audit log.
         */
        delete: operations["endSessions"];
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/v1/me/sessions/{session_id}": {
        parameters: {
            query?: never;
            header?: never;
            path: {
                session_id: components["schemas"]["SessionId"];
            };
            cookie?: never;
        };
        get?: never;
        put?: never;
        post?: never;
        /**
         * End one of the signed-in user's sessions
         * @description Ends the session at the identity provider. A dashboard signed in with it signs out
         *     within a minute. Recorded in the audit log.
         */
        delete: operations["endSession"];
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/v1/organizations": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        /**
         * List the user's organizations
         * @description Lists the organizations the caller is a member of, with the caller's role in each,
         *     sorted by name: the personal organization created at sign-up, the ones the caller created
         *     (`createOrganization`) and the ones they joined by invitation.
         */
        get: operations["listOrganizations"];
        put?: never;
        /**
         * Create an organization
         * @description Creates another organization with the caller as its owner, for example for a client. A user can be the
         *     owner of at most 20 organizations, their personal one included (`409 conflict` beyond that).
         */
        post: operations["createOrganization"];
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/v1/organizations/{organization_id}": {
        parameters: {
            query?: never;
            header?: never;
            path: {
                /**
                 * @description The organization's ID.
                 * @example 0193b9e8-4f10-7a21-9b32-0c4d5e6f7a80
                 */
                organization_id: components["parameters"]["OrganizationId"];
            };
            cookie?: never;
        };
        /** Get an organization */
        get: operations["getOrganization"];
        put?: never;
        post?: never;
        /**
         * Delete an organization and its data
         * @description Starts the deletion of the organization through a deletion request (section 9.2).
         *
         *     - Immediately: every member loses access (the organization is gone from
         *       `listOrganizations`, `404` from now on), open invitations are withdrawn, and each of
         *       its sites gets its own site deletion request, so its tracking keys stop working.
         *     - Once the sites are deleted, the request deletes the organization with its settings,
         *       plan and billing customer. Data is deleted from live systems within 7 days and gone
         *       from backups when the backup retention period ends. Aggregated usage records without
         *       personal data are kept for billing, and so is the audit log.
         *
         *     Refused while the organization has a subscription that renews (`409
         *     subscription_active`): cancel it under Billing & Usage first. A subscription set to end at
         *     the end of its period does not stop the deletion. Also refused for the caller's only
         *     organization (`409 conflict`): delete the account instead.
         *
         *     This cannot be undone.
         */
        delete: operations["deleteOrganization"];
        options?: never;
        head?: never;
        /**
         * Update an organization's settings
         * @description Changes only the members sent. A new name shows at once for every member; leading and
         *     trailing spaces are removed. Requiring two-factor authentication applies at once:
         *     members without a second factor get `403 mfa_required` until they set one up at the
         *     identity provider. The owner who turns it on must have a second factor already, so
         *     they do not lock themselves out. Each change is recorded in the audit log.
         */
        patch: operations["updateOrganization"];
        trace?: never;
    };
    "/api/v1/organizations/{organization_id}/sites": {
        parameters: {
            query?: never;
            header?: never;
            path: {
                /**
                 * @description The organization's ID.
                 * @example 0193b9e8-4f10-7a21-9b32-0c4d5e6f7a80
                 */
                organization_id: components["parameters"]["OrganizationId"];
            };
            cookie?: never;
        };
        /**
         * List an organization's sites
         * @description Sorted by name, case-insensitively. Sites being deleted are not listed.
         */
        get: operations["listSites"];
        put?: never;
        /**
         * Create a site
         * @description Creates a site with its `production` environment and tracking key. Get the key with
         *     `listTrackingKeys` to build the tracker snippet.
         */
        post: operations["createSite"];
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/v1/sites/{site_id}": {
        parameters: {
            query?: never;
            header?: never;
            path: {
                /**
                 * @description The site's ID.
                 * @example 0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01
                 */
                site_id: components["parameters"]["SiteId"];
            };
            cookie?: never;
        };
        /** Get a site */
        get: operations["getSite"];
        put?: never;
        post?: never;
        /**
         * Delete a site and its data
         * @description Starts the deletion of the site through a deletion request (section 9.2).
         *
         *     - Immediately: the site disappears from the API (`404` from now on) and its tracking
         *       keys stop working, so the tracker receives `invalid_key`.
         *     - Its events, rollups and settings are deleted from live systems within 7 days and are
         *       gone from backups when the backup retention period ends. Aggregated usage records
         *       without personal data are kept for billing.
         *
         *     This cannot be undone.
         */
        delete: operations["deleteSite"];
        options?: never;
        head?: never;
        /**
         * Update a site's settings
         * @description Changes only the members sent. A new timezone applies to events received from now on.
         *     Events already stored keep their local date, so past daily numbers do not change, and
         *     the day of the change can be shorter or longer than 24 hours (section 6.3). A new
         *     reporting currency applies to every revenue report, past days included: amounts are
         *     stored in their original currency and converted when a report is made. A lower
         *     `retention_months` hides older data at once and deletes it at the next daily retention
         *     run; this cannot be undone once the data is deleted. Each change is recorded in the
         *     audit log.
         */
        patch: operations["updateSite"];
        trace?: never;
    };
    "/api/v1/sites/{site_id}/privacy": {
        parameters: {
            query?: never;
            header?: never;
            path: {
                /**
                 * @description The site's ID.
                 * @example 0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01
                 */
                site_id: components["parameters"]["SiteId"];
            };
            cookie?: never;
        };
        /**
         * Get a site's privacy settings
         * @description The site's exclusions: the page paths and client IP ranges whose events ingest drops
         *     before storage (feature T10), how precisely it stores visitors' locations (feature P8), and
         *     whether it honours the Do-Not-Track and Global Privacy Control signals of browsers (feature
         *     T11). Excluded events are acknowledged to the sender
         *     like stored ones, so that it does not send them again, but they are never stored, metered
         *     or billed, and the client address is only compared, never stored or logged.
         */
        get: operations["getSitePrivacy"];
        put?: never;
        post?: never;
        delete?: never;
        options?: never;
        head?: never;
        /**
         * Update a site's privacy settings
         * @description Changes only the members sent; a list sent replaces the list stored. Ingest applies a
         *     change within a minute (its tracking key cache). Duplicates are dropped, and IP ranges
         *     are stored in canonical CIDR notation: `10.1.2.3/8` becomes `10.0.0.0/8`, and a single
         *     address `192.0.2.7` becomes `192.0.2.7/32`. Each change is recorded in the audit log.
         *
         *     - `excluded_paths`: patterns of page paths, matched against the whole path of an event's
         *       `url` (without query string or fragment), case-sensitively. They start with `/`; `*`
         *       stands for any characters within one path segment and `**` for any characters
         *       including `/`; a trailing `/**` also matches the path without it. For example
         *       `/admin/**` excludes `/admin` and every page under it, and `/preview/*` excludes
         *       `/preview/a` but neither `/preview` nor `/preview/a/b`. Events without `url` are
         *       never excluded by path.
         *     - `excluded_ip_ranges`: IPv4 or IPv6 ranges in CIDR notation. Browser events are
         *       matched by the client address (or the visitor address a first-party proxy forwards),
         *       server events by their `context.ip`; server events without it are never excluded by
         *       address.
         *     - `location_precision`: `city` (the default) stores the country, region and city of new
         *       events, `region` leaves the city empty and `country` leaves region and city empty. Events
         *       stored before a change keep what they have.
         *     - `respect_dnt`: off by default. When on, ingest drops every event of a request with the
         *       header `DNT: 1` or `Sec-GPC: 1`, and the tracking snippet gets `data-dnt`, with which
         *       the tracking script sends nothing from a browser that has Do-Not-Track or Global
         *       Privacy Control on. A first-party proxy forwards both headers unchanged.
         */
        patch: operations["updateSitePrivacy"];
        trace?: never;
    };
    "/api/v1/sites/{site_id}/hostnames": {
        parameters: {
            query?: never;
            header?: never;
            path: {
                /**
                 * @description The site's ID.
                 * @example 0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01
                 */
                site_id: components["parameters"]["SiteId"];
            };
            cookie?: never;
        };
        /**
         * List a site's allowed hostnames
         * @description Sorted alphabetically. A site has between 1 and 20 hostnames, so the list is not paged.
         */
        get: operations["listHostnames"];
        put?: never;
        /**
         * Allow another hostname
         * @description Adds a hostname to the site. Returns `409 conflict` if the hostname is already allowed
         *     for this site or another site of the organization, or if the site already has 20.
         */
        post: operations["addHostname"];
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/v1/sites/{site_id}/hostnames/{hostname}": {
        parameters: {
            query?: never;
            header?: never;
            path: {
                /**
                 * @description The site's ID.
                 * @example 0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01
                 */
                site_id: components["parameters"]["SiteId"];
                /**
                 * @description The hostname to remove, matched case-insensitively.
                 * @example www.shop.example.com
                 */
                hostname: components["schemas"]["HostnameValue"];
            };
            cookie?: never;
        };
        get?: never;
        put?: never;
        post?: never;
        /**
         * Stop allowing a hostname
         * @description Browser events from this hostname are rejected from now on. A site needs at least one
         *     hostname, so removing the last one returns `409 conflict`.
         */
        delete: operations["removeHostname"];
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/v1/sites/{site_id}/tracking-keys": {
        parameters: {
            query?: never;
            header?: never;
            path: {
                /**
                 * @description The site's ID.
                 * @example 0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01
                 */
                site_id: components["parameters"]["SiteId"];
            };
            cookie?: never;
        };
        /**
         * List a site's tracking keys
         * @description One key per environment, sorted by environment. Every site has `production`; more
         *     environments, such as `staging` or `development`, are added with
         *     `POST /api/v1/sites/{site_id}/environments`.
         */
        get: operations["listTrackingKeys"];
        put?: never;
        post?: never;
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/v1/sites/{site_id}/environments": {
        parameters: {
            query?: never;
            header?: never;
            path: {
                /**
                 * @description The site's ID.
                 * @example 0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01
                 */
                site_id: components["parameters"]["SiteId"];
            };
            cookie?: never;
        };
        /**
         * List a site's environments
         * @description Every environment of the site with its schema validation mode, sorted by name.
         */
        get: operations["listEnvironments"];
        put?: never;
        /**
         * Add an environment
         * @description Adds an environment, such as `staging` or `development`, with its own tracking key.
         *     Events sent with that key are stored and reported for that environment only, apart from
         *     `production`; choose it with the `environment` parameter of the Stats API. The site's
         *     allowed hostnames apply to every environment.
         *
         *     Returns `409 conflict` if the site already has an environment with this name, already
         *     has 10 environments, or the data of a deleted environment with this name is still being
         *     hidden (a few minutes after `deleteEnvironment`).
         */
        post: operations["createEnvironment"];
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/v1/sites/{site_id}/environments/{environment}": {
        parameters: {
            query?: never;
            header?: never;
            path: {
                /**
                 * @description The site's ID.
                 * @example 0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01
                 */
                site_id: components["parameters"]["SiteId"];
                /**
                 * @description The environment to change or delete. An environment the site does not have returns `404`.
                 * @example production
                 */
                environment: components["schemas"]["EnvironmentName"];
            };
            cookie?: never;
        };
        get?: never;
        put?: never;
        post?: never;
        /**
         * Delete an environment and its data
         * @description Deletes the environment through a data deletion request (see the Deletion requests tag).
         *
         *     - Immediately: the environment and its tracking key are removed. Ingest stops accepting
         *       the key within a minute; events it still accepts are deleted with the rest.
         *     - Within a few minutes: the environment's events are hidden everywhere. Until then an
         *       environment with the same name cannot be created (`409 conflict`).
         *     - Within 7 days: its events and diagnostics are deleted from live systems, and gone from
         *       backups when the backup retention period ends.
         *
         *     `production` cannot be deleted (`409 conflict`); delete the site instead. This cannot be
         *     undone.
         */
        delete: operations["deleteEnvironment"];
        options?: never;
        head?: never;
        /**
         * Change an environment's validation mode
         * @description Sets how events sent with the environment's key are checked against the site's event
         *     schemas (see the Event schemas tag):
         *
         *     - `off`: events are not checked (`validation_status` `unvalidated`).
         *     - `warn`: an event that breaks its schema is stored, marked `warned` and reported with
         *       the warning `schema_warning`. Events without a schema are stored unchecked.
         *     - `enforce`: an event that breaks its schema is rejected with `schema_violation`, and an
         *       event whose name has no schema with `unknown_event`. Pageviews are never checked.
         *
         *     An event is checked against the schema version in its `schema_version`, or the latest
         *     version if it has none. Ingest picks up a new mode or a changed schema within a minute.
         */
        patch: operations["updateEnvironment"];
        trace?: never;
    };
    "/api/v1/sites/{site_id}/tracking-keys/{environment}/rotate": {
        parameters: {
            query?: never;
            header?: never;
            path: {
                /**
                 * @description The site's ID.
                 * @example 0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01
                 */
                site_id: components["parameters"]["SiteId"];
                /**
                 * @description The environment whose key is replaced. An environment the site does not have returns `404`.
                 * @example production
                 */
                environment: components["schemas"]["EnvironmentName"];
            };
            cookie?: never;
        };
        get?: never;
        put?: never;
        /**
         * Replace a tracking key
         * @description Issues a new key for the environment. Use it when someone else sends events with the
         *     site's key. The previous key keeps working for `previous_key_grace_hours` (default 24),
         *     so the site can deploy the new snippet without losing events; `0` disables it at once.
         *
         *     Only one previous key is kept: rotating again while a previous key is still in its
         *     grace period disables that older key immediately.
         */
        post: operations["rotateTrackingKey"];
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/v1/sites/{site_id}/installation": {
        parameters: {
            query?: never;
            header?: never;
            path: {
                /**
                 * @description The site's ID.
                 * @example 0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01
                 */
                site_id: components["parameters"]["SiteId"];
            };
            cookie?: never;
        };
        /**
         * Check whether the site sends events
         * @description Reports whether accepted events arrive for the site's `production` environment. An
         *     accepted event is stored before the Tracking API answers (section 7.3), so it shows up
         *     here within seconds. The onboarding page polls this endpoint while it waits for the
         *     first event; poll at most every 5 seconds.
         *
         *     | `status` | Meaning |
         *     | --- | --- |
         *     | `waiting_for_events` | No event has ever been accepted for the site |
         *     | `receiving` | At least one event was accepted in the last 24 hours |
         *     | `no_recent_events` | Events were accepted before, but none in the last 24 hours |
         *
         *     Rejected events are not counted. If the tracker is installed but this stays
         *     `waiting_for_events`, check the hostnames and the browser console.
         */
        get: operations["getInstallation"];
        put?: never;
        post?: never;
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/v1/sites/{site_id}/stats/aggregate": {
        parameters: {
            query?: never;
            header?: never;
            path: {
                /**
                 * @description The site's ID.
                 * @example 0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01
                 */
                site_id: components["parameters"]["SiteId"];
            };
            cookie?: never;
        };
        /**
         * Get totals for a range
         * @description The numbers on the dashboard cards over the range: Pageviews, Visitors, Average daily
         *     visitors, Custom events, Visits and Bounce rate, and also Visit duration and Views per
         *     visit. Use `metrics` to ask for fewer.
         *
         *     The visit metrics count the visits (sessions) that started in the range. A visit that
         *     goes on past the range's last day is counted whole.
         */
        get: operations["getStatsAggregate"];
        put?: never;
        post?: never;
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/v1/sites/{site_id}/stats/timeseries": {
        parameters: {
            query?: never;
            header?: never;
            path: {
                /**
                 * @description The site's ID.
                 * @example 0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01
                 */
                site_id: components["parameters"]["SiteId"];
            };
            cookie?: never;
        };
        /**
         * Get a metric over time
         * @description The traffic chart: one point per local day or hour in the range, oldest first. Every
         *     interval in the range up to now is present, with zeros where there were no events.
         *
         *     - `day`: Visitors of a point is the daily unique visitors of that date.
         *     - `hour`: Visitors of a point is the distinct visitors in that hour, so the hours of a
         *       day do not add up to the day. Allowed for ranges (and comparisons) of at most 7 local
         *       dates.
         *
         *     Visits and Bounce rate of a point are for the visits that started in that interval.
         *
         *     `start` carries the site's UTC offset at that moment. On a daylight-saving change the
         *     repeated hour appears twice with different offsets, and the skipped hour is absent.
         */
        get: operations["getStatsTimeseries"];
        put?: never;
        post?: never;
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/v1/sites/{site_id}/stats/breakdown": {
        parameters: {
            query?: never;
            header?: never;
            path: {
                /**
                 * @description The site's ID.
                 * @example 0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01
                 */
                site_id: components["parameters"]["SiteId"];
            };
            cookie?: never;
        };
        /**
         * Get top values of a dimension
         * @description The breakdown cards: Pageviews and Visitors grouped by one dimension, counted over
         *     pageview events. Rows are sorted by Visitors, then Pageviews, both descending, then by
         *     value. Each row counts on its own: a visitor who used two browsers on one day appears
         *     in both rows, so rows do not add up to the total.
         *
         *     | `dimension` | `value` | `null` means |
         *     | --- | --- | --- |
         *     | `page` | URL path without query string, for example `/pricing` | never null |
         *     | `referrer` | Hostname of the referring page | No referrer (direct) |
         *     | `source` | `utm_source` if the URL had one, otherwise the referrer hostname | Direct |
         *     | `channel` | `paid`, `email`, `social`, `organic_search`, `referral` or `direct`, classified when the event is received (see the metric glossary) | never null |
         *     | `medium` | `utm_medium` | The URL had none |
         *     | `campaign` | `utm_campaign` | The URL had none |
         *     | `term` | `utm_term` | The URL had none |
         *     | `content` | `utm_content` | The URL had none |
         *     | `country` | ISO 3166-1 alpha-2 code, for example `DE` | Unknown |
         *     | `region` | English name of the region (state, province) and the country code, for example `Bavaria, DE` | Unknown, or the server has no city-level GeoIP database |
         *     | `city` | English name of the city, its region and the country code, for example `Munich, Bavaria, DE` | Unknown, or the server has no city-level GeoIP database |
         *     | `device` | `desktop`, `mobile` or `tablet` | Unknown |
         *     | `browser` | Browser name, for example `Firefox` | Unknown |
         *     | `os` | Operating system name, for example `Android` | Unknown |
         *
         *     The pageview's own hostname is excluded from `referrer` and `source`, so internal
         *     navigation does not show up as a source.
         *
         *     Region and city come from the visitor's IP address and are approximate: often the
         *     location of the network provider rather than the visitor (see the privacy documentation).
         *
         *     A site's location precision (`updateSitePrivacy`) can stop region and city from being
         *     stored. A breakdown by a dimension the site no longer collects has `not_collected: true`;
         *     its rows hold only events stored before the change.
         *
         *     With `count=visits` (only for `channel`, `source`, `medium`, `campaign`, `term` and
         *     `content`), visits are grouped instead of pageviews: each visit that started in the range
         *     counts once, under the value of its first event, so a visit that arrives from a search engine
         *     and then opens more pages counts only under Organic search. Rows then also have `visits`,
         *     `visitors` are the visitors of those visits (per day, as for the totals) and `pageviews` all
         *     pageviews of those visits; rows are sorted by Visits, then Visitors, both descending, then by
         *     value, and add up to the totals. With filters, a visit counts if one of its events matches
         *     them.
         */
        get: operations["getStatsBreakdown"];
        put?: never;
        post?: never;
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/v1/sites/{site_id}/stats/events": {
        parameters: {
            query?: never;
            header?: never;
            path: {
                /**
                 * @description The site's ID.
                 * @example 0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01
                 */
                site_id: components["parameters"]["SiteId"];
            };
            cookie?: never;
        };
        /**
         * Get custom events by name
         * @description The Events page: Custom events and Visitors grouped by event name, for every name other
         *     than `pageview`. Rows are sorted by Custom events, then Visitors, both descending, then
         *     by name. Each row counts on its own: a visitor who sent two event names on one day
         *     appears in both rows, so rows do not add up to the total.
         */
        get: operations["getStatsEvents"];
        put?: never;
        post?: never;
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/v1/sites/{site_id}/stats/pages": {
        parameters: {
            query?: never;
            header?: never;
            path: {
                /**
                 * @description The site's ID.
                 * @example 0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01
                 */
                site_id: components["parameters"]["SiteId"];
            };
            cookie?: never;
        };
        /**
         * Get entry pages, exit pages, time on page and scroll depth
         * @description Reports → Engagement: the pages of the visits that started in the range (see the metric
         *     glossary). For each page:
         *
         *     - `entries`: visits whose first pageview was this page;
         *     - `bounce_rate`: the share of those visits that bounced, null without entries;
         *     - `exits`: visits whose last pageview was this page;
         *     - `pageviews`: pageviews of this page in those visits;
         *     - `time_on_page`: the average time in whole seconds from a pageview of this page to the
         *       next pageview of the same visit, over the pageviews that have one; null if none has;
         *     - `scroll_depth`: the average of the deepest `scroll_depth` each visit that viewed this
         *       page reached on it, in percent (a visit without one counts as 0); null if no visit has
         *       one, as on a site that does not track scroll depth.
         *
         *     A visit without a pageview has no entry or exit page. Rows are sorted by `sort`
         *     descending, then by pageviews descending, then by page.
         */
        get: operations["getStatsPages"];
        put?: never;
        post?: never;
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/v1/sites/{site_id}/stats/realtime": {
        parameters: {
            query?: never;
            header?: never;
            path: {
                /**
                 * @description The site's ID.
                 * @example 0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01
                 */
                site_id: components["parameters"]["SiteId"];
            };
            cookie?: never;
        };
        /**
         * Get visitors right now
         * @description Visitors now: distinct visitors with at least one event in the last 5 minutes. The
         *     result is cached for up to 10 seconds; poll at most every 10 seconds.
         */
        get: operations["getStatsRealtime"];
        put?: never;
        post?: never;
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/v1/sites/{site_id}/stats/live": {
        parameters: {
            query?: never;
            header?: never;
            path: {
                /**
                 * @description The site's ID.
                 * @example 0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01
                 */
                site_id: components["parameters"]["SiteId"];
            };
            cookie?: never;
        };
        /**
         * Get the live activity
         * @description What is happening on the site now: visitors now (distinct visitors with an event in the
         *     last 5 minutes, as in `stats/realtime`), and for the last 30 minutes the pageviews and
         *     visitors of each minute, the top 10 pages and the top 10 sources by visitors. Bots and
         *     repeated events are left out, as in every report. With filters, every number counts the
         *     events that match them, as the breakdowns do: visitors now and each minute's visitors are
         *     the visitors with a matching event, and the pages and sources count the matching
         *     pageviews. The result is cached for up to 5 seconds; poll at most every 5 seconds.
         */
        get: operations["getStatsLive"];
        put?: never;
        post?: never;
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/v1/sites/{site_id}/stats/conversions": {
        parameters: {
            query?: never;
            header?: never;
            path: {
                /**
                 * @description The site's ID.
                 * @example 0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01
                 */
                site_id: components["parameters"]["SiteId"];
            };
            cookie?: never;
        };
        /**
         * Get the conversions of each goal
         * @description For each goal of the site (see the Goals tag), in the order of the goal list:
         *
         *     - `conversions`: the visits (or visitors, as the goal's `count_by` says) in the range
         *       with at least one event that completes the goal. A visit counts on the date it started.
         *     - `total`: all visits (or visitors) in the range, the denominator;
         *     - `conversion_rate`: conversions ÷ total, from 0 to 1, rounded to three decimal places;
         *       null when `total` is 0.
         *
         *     Filters narrow both numbers: the event that completes the goal must then also match the
         *     filters, and the total counts only the visits (or visitors) with an event that matches
         *     them. Conversions read the raw events, never rollups. A site without goals gets an empty
         *     list. With `compare`, `comparison` has the same numbers for the comparison range, per goal,
         *     filtered the same way.
         */
        get: operations["getStatsConversions"];
        put?: never;
        post?: never;
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/v1/sites/{site_id}/stats/revenue": {
        parameters: {
            query?: never;
            header?: never;
            path: {
                /**
                 * @description The site's ID.
                 * @example 0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01
                 */
                site_id: components["parameters"]["SiteId"];
            };
            cookie?: never;
        };
        /**
         * Get the revenue in the site's reporting currency
         * @description Revenue of the events in the range that carry `revenue` (section 8.5), duplicates removed
         *     and bots left out:
         *
         *     - `refunds`: the amounts of the events named `refund` and the negative amounts of other
         *       events, as positive amounts, on the refund's date;
         *     - `gross`: the other amounts;
         *     - `net`: gross − refunds.
         *
         *     Amounts are stored in their original currency and converted to the site's
         *     `reporting_currency` when the report is made, at the European Central Bank's euro reference
         *     rate of each event's local date (or of the last earlier date with rates, up to 7 days
         *     before). `rates` says which rates were used. An amount without such a rate is not in the
         *     converted amounts; `currencies` lists the totals in every original currency and how many
         *     events were left out. Revenue figures are analytics, not accounting records.
         *
         *     Filters narrow the events: an event with revenue counts only if it matches them. With
         *     `compare`, `comparison` has the totals of the comparison range, filtered and converted the
         *     same way.
         */
        get: operations["getStatsRevenue"];
        put?: never;
        post?: never;
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/v1/sites/{site_id}/stats/reports/{report_id}": {
        parameters: {
            query?: never;
            header?: never;
            path: {
                /**
                 * @description The site's ID.
                 * @example 0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01
                 */
                site_id: components["parameters"]["SiteId"];
                /**
                 * @description The custom report's ID.
                 * @example 0193ba60-1c2d-7e3f-8a4b-5c6d7e8f9a0b
                 */
                report_id: components["parameters"]["ReportId"];
            };
            cookie?: never;
        };
        /**
         * Get the numbers of a custom report
         * @description Runs the saved report (see the Reports tag) as the matching Stats API operation, with the
         *     same queries, cache and cost limits, so its numbers are the ones that operation gives for
         *     the same parameters: `totals` fills `aggregate` like `getStatsAggregate`, `timeseries`
         *     fills `timeseries` like `getStatsTimeseries`, and `breakdown` fills `breakdown` like the
         *     first page of `getStatsBreakdown`. The range rule is resolved on today's date in the
         *     site's timezone. A custom range that no longer lies in the site's retention period, or an
         *     environment the site no longer has, answers `422 validation_failed` with a pointer under
         *     `/definition`.
         */
        get: operations["getReportResults"];
        put?: never;
        post?: never;
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/v1/sites/{site_id}/stats/report-preview": {
        parameters: {
            query?: never;
            header?: never;
            path: {
                /**
                 * @description The site's ID.
                 * @example 0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01
                 */
                site_id: components["parameters"]["SiteId"];
            };
            cookie?: never;
        };
        get?: never;
        put?: never;
        /**
         * Get the numbers of an unsaved report
         * @description Like `getReportResults`, for a definition that is not saved yet, such as one being built:
         *     it is checked under the same rules as saving a report, with pointers relative to the
         *     body, and nothing is stored. Only with a user's session; API keys do not send bodies.
         */
        post: operations["previewReport"];
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/v1/sites/{site_id}/stats/funnels/{funnel_id}": {
        parameters: {
            query?: never;
            header?: never;
            path: {
                /**
                 * @description The site's ID.
                 * @example 0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01
                 */
                site_id: components["parameters"]["SiteId"];
                /**
                 * @description The funnel's ID.
                 * @example 0193ba30-7a8b-7c9d-8e0f-3a4b5c6d7e8f
                 */
                funnel_id: components["parameters"]["FunnelId"];
            };
            cookie?: never;
        };
        /**
         * Get the visits at each step of a funnel
         * @description For each step of the funnel (see the Funnels tag), in order:
         *
         *     - `visits`: the visits that started in the range and reached the step. A visit counts
         *       on the date it started.
         *     - `conversion_rate`: visits ÷ the visits of the first step, from 0 to 1, rounded to
         *       three decimal places; null when the first step has no visits.
         *     - `drop_off`: the visits of the step before that did not reach this one; 0 for the
         *       first step.
         *     - `drop_off_rate`: drop-off ÷ the visits of the step before, rounded to three decimal
         *       places; null for the first step and when the step before has no visits.
         *
         *     With filters, every event that completes a step must also match them. Funnels read the
         *     raw events, never rollups.
         */
        get: operations["getStatsFunnel"];
        put?: never;
        post?: never;
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/v1/sites/{site_id}/alert-rules": {
        parameters: {
            query?: never;
            header?: never;
            path: {
                /**
                 * @description The site's ID.
                 * @example 0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01
                 */
                site_id: components["parameters"]["SiteId"];
            };
            cookie?: never;
        };
        /**
         * List a site's alert rules
         * @description The site's traffic and goal alerts, oldest first. A site has at most 20. Each rule is
         *     checked once a day, after 06:00 in the site's timezone, on the day before, in the
         *     `production` environment; the organization's members are notified (kind `alert_traffic`
         *     or `alert_goal`) at most once a day per rule.
         *
         *     - `traffic_spike` / `traffic_drop`: the day's `metric` is at least `threshold` percent
         *       above / below the average of the 7 days before. Days whose average is below 10 are
         *       not compared.
         *     - `goal_below`: the goal had fewer than `threshold` conversions that day.
         */
        get: operations["listAlertRules"];
        put?: never;
        /**
         * Add an alert rule
         * @description Adds a traffic or goal alert to the site. Returns `409 conflict` if the site has 20
         *     rules, and `422 validation_failed` for a goal of another site or a rule whose fields do
         *     not fit its type (a traffic rule has a `metric` and no `goal_id`; a goal rule a
         *     `goal_id` and no `metric`).
         */
        post: operations["createAlertRule"];
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/v1/sites/{site_id}/alert-rules/{alert_rule_id}": {
        parameters: {
            query?: never;
            header?: never;
            path: {
                /**
                 * @description The site's ID.
                 * @example 0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01
                 */
                site_id: components["parameters"]["SiteId"];
                /**
                 * @description The alert rule's ID.
                 * @example 0193bb20-5e6f-7a8b-9c0d-1e2f3a4b5c6d
                 */
                alert_rule_id: components["schemas"]["Id"];
            };
            cookie?: never;
        };
        get?: never;
        put?: never;
        post?: never;
        /**
         * Delete an alert rule
         * @description The rule is no longer checked. Notifications it sent are kept.
         */
        delete: operations["deleteAlertRule"];
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/v1/sites/{site_id}/goals": {
        parameters: {
            query?: never;
            header?: never;
            path: {
                /**
                 * @description The site's ID.
                 * @example 0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01
                 */
                site_id: components["parameters"]["SiteId"];
            };
            cookie?: never;
        };
        /**
         * List a site's goals
         * @description Sorted by name, regardless of case. A site has at most 20, so the list is not paged.
         */
        get: operations["listGoals"];
        put?: never;
        /**
         * Create a goal
         * @description A `pageview` goal needs `path` and no `event_name`; an `event` or `revenue` goal needs
         *     `event_name` and no `path`. Returns `409 conflict` if the site already has a goal with
         *     this name, regardless of case, or already has 20.
         */
        post: operations["createGoal"];
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/v1/sites/{site_id}/goals/{goal_id}": {
        parameters: {
            query?: never;
            header?: never;
            path: {
                /**
                 * @description The site's ID.
                 * @example 0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01
                 */
                site_id: components["parameters"]["SiteId"];
                /**
                 * @description The goal's ID.
                 * @example 0193ba20-5e6f-7a8b-9c0d-1e2f3a4b5c6d
                 */
                goal_id: components["schemas"]["Id"];
            };
            cookie?: never;
        };
        get?: never;
        /**
         * Change a goal
         * @description Replaces the goal's definition with the one sent, under the same rules as creating it;
         *     a `count_by` left out becomes `visits`. Conversions are always computed from the events,
         *     so past numbers follow the new definition. Returns `409 conflict` if another goal of the
         *     site has this name, regardless of case.
         */
        put: operations["updateGoal"];
        post?: never;
        /**
         * Delete a goal
         * @description Deletes the goal; its conversions are no longer reported. The events stay.
         */
        delete: operations["deleteGoal"];
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/v1/sites/{site_id}/funnels": {
        parameters: {
            query?: never;
            header?: never;
            path: {
                /**
                 * @description The site's ID.
                 * @example 0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01
                 */
                site_id: components["parameters"]["SiteId"];
            };
            cookie?: never;
        };
        /**
         * List a site's funnels
         * @description Sorted by name, regardless of case. A site has at most 20, so the list is not paged.
         */
        get: operations["listFunnels"];
        put?: never;
        /**
         * Create a funnel
         * @description A `pageview` step needs `path` and no `event_name`; an `event` step needs `event_name`
         *     and no `path`. Returns `409 conflict` if the site already has a funnel with this name,
         *     regardless of case, or already has 20.
         */
        post: operations["createFunnel"];
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/v1/sites/{site_id}/funnels/{funnel_id}": {
        parameters: {
            query?: never;
            header?: never;
            path: {
                /**
                 * @description The site's ID.
                 * @example 0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01
                 */
                site_id: components["parameters"]["SiteId"];
                /**
                 * @description The funnel's ID.
                 * @example 0193ba30-7a8b-7c9d-8e0f-3a4b5c6d7e8f
                 */
                funnel_id: components["parameters"]["FunnelId"];
            };
            cookie?: never;
        };
        get?: never;
        /**
         * Change a funnel
         * @description Replaces the funnel's name and steps with the ones sent, under the same rules as
         *     creating it. Funnels are always computed from the events, so past numbers follow the new
         *     steps. Returns `409 conflict` if another funnel of the site has this name, regardless of
         *     case.
         */
        put: operations["updateFunnel"];
        post?: never;
        /**
         * Delete a funnel
         * @description Deletes the funnel; the events stay.
         */
        delete: operations["deleteFunnel"];
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/v1/sites/{site_id}/annotations": {
        parameters: {
            query?: never;
            header?: never;
            path: {
                /**
                 * @description The site's ID.
                 * @example 0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01
                 */
                site_id: components["parameters"]["SiteId"];
            };
            cookie?: never;
        };
        /**
         * List a site's annotations
         * @description Sorted by date, then by when they were added. A site has at most 500, so the list is not
         *     paged.
         */
        get: operations["listAnnotations"];
        put?: never;
        /**
         * Add an annotation
         * @description Returns `409 conflict` if the site already has 500 annotations.
         */
        post: operations["createAnnotation"];
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/v1/sites/{site_id}/annotations/{annotation_id}": {
        parameters: {
            query?: never;
            header?: never;
            path: {
                /**
                 * @description The site's ID.
                 * @example 0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01
                 */
                site_id: components["parameters"]["SiteId"];
                /**
                 * @description The annotation's ID.
                 * @example 0193ba30-6f7a-7b8c-9d0e-1f2a3b4c5d6e
                 */
                annotation_id: components["schemas"]["Id"];
            };
            cookie?: never;
        };
        get?: never;
        put?: never;
        post?: never;
        /**
         * Delete an annotation
         * @description Members delete the annotations they added; editors, admins and owners delete any. A viewer deleting
         *     another member's annotation gets `403 forbidden`.
         */
        delete: operations["deleteAnnotation"];
        options?: never;
        head?: never;
        /**
         * Change an annotation
         * @description Changes the date, the text or both. Members change the annotations they added; editors,
         *     admins and owners change any. A viewer changing another member's annotation gets `403 forbidden`.
         */
        patch: operations["updateAnnotation"];
        trace?: never;
    };
    "/api/v1/sites/{site_id}/reports": {
        parameters: {
            query?: never;
            header?: never;
            path: {
                /**
                 * @description The site's ID.
                 * @example 0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01
                 */
                site_id: components["parameters"]["SiteId"];
            };
            cookie?: never;
        };
        /**
         * List a site's custom reports
         * @description Sorted by name, regardless of case. A site has at most 100, so the list is not paged.
         */
        get: operations["listReports"];
        put?: never;
        /**
         * Save a custom report
         * @description The definition is checked against the allow-lists of `ReportDefinition`: a metric,
         *     dimension, filter, interval or chart the report type does not allow is refused with
         *     `422 validation_failed` and a field error under `/definition`. Returns `409 conflict` if
         *     the site already has a report with this name, regardless of case, or already has 100.
         */
        post: operations["createReport"];
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/v1/sites/{site_id}/reports/{report_id}": {
        parameters: {
            query?: never;
            header?: never;
            path: {
                /**
                 * @description The site's ID.
                 * @example 0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01
                 */
                site_id: components["parameters"]["SiteId"];
                /**
                 * @description The custom report's ID.
                 * @example 0193ba60-1c2d-7e3f-8a4b-5c6d7e8f9a0b
                 */
                report_id: components["parameters"]["ReportId"];
            };
            cookie?: never;
        };
        /**
         * Get a custom report
         * @description The report's name and definition; its numbers come from `getReportResults`.
         */
        get: operations["getReport"];
        /**
         * Change a custom report
         * @description Replaces the report's name and definition with the ones sent, under the same rules as
         *     saving it; renaming sends the same definition with the new name. Members change the
         *     reports they saved, editors, admins and owners any (`403 forbidden` otherwise). Returns
         *     `409 conflict` if another report of the site has this name, regardless of case.
         */
        put: operations["updateReport"];
        post?: never;
        /**
         * Delete a custom report
         * @description Deletes the report; the events stay. Members delete the reports they saved, editors, admins and
         *     owners any (`403 forbidden` otherwise).
         */
        delete: operations["deleteReport"];
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/v1/sites/{site_id}/report-schedules": {
        parameters: {
            query?: never;
            header?: never;
            path: {
                /**
                 * @description The site's ID.
                 * @example 0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01
                 */
                site_id: components["parameters"]["SiteId"];
            };
            cookie?: never;
        };
        /**
         * List a site's scheduled email reports
         * @description The site's report schedules with their recipients, oldest first.
         */
        get: operations["listReportSchedules"];
        put?: never;
        /**
         * Schedule an email report
         * @description Emails a standard report (a tab of Reports: `standard_report`) or a custom report
         *     (`report_id`) after every past period: `daily` the previous day, `weekly` the previous
         *     Monday to Sunday, `monthly` the previous calendar month, in the site's timezone, at
         *     06:00 local time. Each email holds the report's key numbers for that period and a link
         *     to the report. Every period is sent once, also across daylight-saving changes; after an
         *     outage, only the latest period.
         *
         *     Recipients (1 to 10 addresses): members of the site's organization get the emails
         *     while they are members. Anyone else first gets a confirmation email and receives the
         *     reports only after confirming (`confirmReportEmails`). Every report email has an
         *     unsubscribe link (`unsubscribeReportEmails`). A site has at most 20 schedules
         *     (`409 conflict`).
         */
        post: operations["createReportSchedule"];
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/v1/sites/{site_id}/report-schedules/{report_schedule_id}": {
        parameters: {
            query?: never;
            header?: never;
            path: {
                /**
                 * @description The site's ID.
                 * @example 0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01
                 */
                site_id: components["parameters"]["SiteId"];
                /**
                 * @description The report schedule's ID.
                 * @example 0193bd70-2e3f-7a4b-8c5d-6e7f8a9b0c1d
                 */
                report_schedule_id: components["parameters"]["ReportScheduleId"];
            };
            cookie?: never;
        };
        get?: never;
        /**
         * Change a scheduled email report
         * @description Replaces the schedule's report, frequency and recipients. Recipients that stay keep
         *     their state; new ones are added as when creating; removed ones get no more emails. A
         *     recipient who unsubscribed stays unsubscribed when sent again. A new frequency starts
         *     with its next period.
         */
        put: operations["updateReportSchedule"];
        post?: never;
        /**
         * Stop a scheduled email report
         * @description Deletes the schedule and its recipients; no more emails are sent.
         */
        delete: operations["deleteReportSchedule"];
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/v1/public/report-emails/confirm": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        get?: never;
        put?: never;
        /**
         * Confirm receiving a scheduled report
         * @description Confirms an address that is not a member's, with the token of the confirmation email's
         *     link, so the schedule's reports are sent to it. Confirming again changes nothing. A
         *     confirmation link works for 14 days; an unknown or expired token answers `404`.
         */
        post: operations["confirmReportEmails"];
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/v1/public/report-emails/unsubscribe": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        get?: never;
        put?: never;
        /**
         * Stop receiving a scheduled report
         * @description Stops a schedule's emails to an address, with the token of an email's unsubscribe link.
         *     Unsubscribing again changes nothing, and an admin who adds the address to the schedule
         *     again does not resume the emails. An unknown token answers `404`.
         */
        post: operations["unsubscribeReportEmails"];
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/v1/sites/{site_id}/shared-links": {
        parameters: {
            query?: never;
            header?: never;
            path: {
                /**
                 * @description The site's ID.
                 * @example 0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01
                 */
                site_id: components["parameters"]["SiteId"];
            };
            cookie?: never;
        };
        /**
         * List a site's shared links
         * @description The site's shared links that work, newest first. Revoked links are gone; expired ones are listed until revoked.
         */
        get: operations["listSharedLinks"];
        put?: never;
        /**
         * Share a site's dashboard
         * @description Creates a read-only link to the site's dashboard with the chosen views, for people
         *     without an account. The answer holds the link's token once; only its hash is stored, so
         *     a lost link cannot be shown again (revoke it and create another). A password (8 to 128
         *     characters) is stored as a hash too, and the link then asks for it. With `expires_at`,
         *     the link stops working at that time; it is at most one year ahead. A site has at most 50
         *     links (`409 conflict`).
         */
        post: operations["createSharedLink"];
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/v1/sites/{site_id}/shared-links/{shared_link_id}": {
        parameters: {
            query?: never;
            header?: never;
            path: {
                /**
                 * @description The site's ID.
                 * @example 0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01
                 */
                site_id: components["parameters"]["SiteId"];
                /**
                 * @description The shared link's ID.
                 * @example 0193be10-4a5b-7c6d-8e7f-9a0b1c2d3e4f
                 */
                shared_link_id: components["parameters"]["SharedLinkId"];
            };
            cookie?: never;
        };
        get?: never;
        put?: never;
        post?: never;
        /**
         * Revoke a shared link
         * @description Deletes the link; it answers `404` from the next request on.
         */
        delete: operations["revokeSharedLink"];
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/v1/public/shared-dashboards/describe": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        get?: never;
        put?: never;
        /**
         * What a shared link shows
         * @description The site's name, the shared views and whether the link asks for a password, without
         *     numbers. An unknown, revoked or expired token answers `404`.
         */
        post: operations["describeSharedDashboard"];
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/v1/public/shared-dashboards/view": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        get?: never;
        put?: never;
        /**
         * The numbers of a shared link
         * @description The numbers of the link's views for a range of the site's production environment:
         *     `traffic` gives the totals with the previous period and visitors and pageviews over time
         *     (per hour for `today` and `yesterday`, else per day); `sources` the top channels and
         *     sources; `pages` the top pages; `locations` the top countries; `devices` the top
         *     devices, browsers and operating systems; `goals` the goals' conversions. Breakdowns have
         *     up to 10 rows. Nothing else of the site can be read with the link.
         *
         *     A link with a password needs `password` or a `grant` from an earlier answer: a correct
         *     password answers with a grant that works for 12 hours, so the password is sent once. A
         *     missing or wrong password, or a grant that no longer works, answers `403 forbidden`.
         *     Password attempts are limited per link (`429`).
         */
        post: operations["viewSharedDashboard"];
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/v1/sites/{site_id}/segments": {
        parameters: {
            query?: never;
            header?: never;
            path: {
                /**
                 * @description The site's ID.
                 * @example 0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01
                 */
                site_id: components["parameters"]["SiteId"];
            };
            cookie?: never;
        };
        /**
         * List a site's saved segments
         * @description Sorted by name, regardless of case. A site has at most 50, so the list is not paged.
         */
        get: operations["listSegments"];
        put?: never;
        /**
         * Save a segment
         * @description Saves a filter combination under a name. An invalid filter returns `422 validation_failed`
         *     with a pointer to it (`/filters/0`). Returns `409 conflict` if the site already has a
         *     segment with this name, regardless of case, or already has 50.
         */
        post: operations["createSegment"];
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/v1/sites/{site_id}/segments/{segment_id}": {
        parameters: {
            query?: never;
            header?: never;
            path: {
                /**
                 * @description The site's ID.
                 * @example 0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01
                 */
                site_id: components["parameters"]["SiteId"];
                /**
                 * @description The segment's ID.
                 * @example 0193ba10-4c5d-7e6f-8a9b-0c1d2e3f4a5b
                 */
                segment_id: components["schemas"]["Id"];
            };
            cookie?: never;
        };
        get?: never;
        put?: never;
        post?: never;
        /**
         * Delete a saved segment
         * @description Members delete the segments they saved; editors, admins and owners delete any. A viewer deleting
         *     another member's segment gets `403 forbidden`.
         */
        delete: operations["deleteSegment"];
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/v1/sites/{site_id}/diagnostics": {
        parameters: {
            query?: never;
            header?: never;
            path: {
                /**
                 * @description The site's ID.
                 * @example 0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01
                 */
                site_id: components["parameters"]["SiteId"];
            };
            cookie?: never;
        };
        /**
         * List rejected and warned events
         * @description The events of one environment that ingest rejected or stored with a warning, newest
         *     first, for 14 days. An event appears within a few seconds of its request. Each entry
         *     has the reason code, pointer and detail of the tracking response and the event as sent,
         *     with the query and fragment of `url` and `referrer` removed and cut to 1,024 characters.
         */
        get: operations["listDiagnostics"];
        put?: never;
        post?: never;
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/v1/sites/{site_id}/events": {
        parameters: {
            query?: never;
            header?: never;
            path: {
                /**
                 * @description The site's ID.
                 * @example 0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01
                 */
                site_id: components["parameters"]["SiteId"];
            };
            cookie?: never;
        };
        /**
         * List the latest raw events
         * @description The events of one environment received in the last 7 days (or the shorter `window`),
         *     newest first by the time they were received, with their enrichment. Events that ingest
         *     rejected are not stored and are listed by `listDiagnostics` instead. Bots are included
         *     and marked with `is_bot`. A retried event that was stored twice is listed twice. With
         *     several filters an event must match all of them.
         */
        get: operations["listEvents"];
        put?: never;
        post?: never;
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/v1/sites/{site_id}/events/stream": {
        parameters: {
            query?: never;
            header?: never;
            path: {
                /**
                 * @description The site's ID.
                 * @example 0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01
                 */
                site_id: components["parameters"]["SiteId"];
            };
            cookie?: never;
        };
        /**
         * Stream new events
         * @description Server-sent events: each event that one environment of the site stores from now on,
         *     within a few seconds, as an SSE message named `event` whose `id` is the `event_id` and
         *     whose `data` is an `ExplorerEvent` in JSON. A comment line is sent every 15 seconds to
         *     keep the connection open. The stream ends after 10 minutes, or when the server shuts
         *     down; reconnect then, and fill any gap with `listEvents`. Events are not replayed:
         *     `Last-Event-ID` is ignored. A user may have at most 5 streams open at a time
         *     (`429 rate_limited` beyond). The filters are those of `listEvents`, and an event must
         *     match all of them.
         */
        get: operations["streamEvents"];
        put?: never;
        post?: never;
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/v1/sites/{site_id}/event-schemas": {
        parameters: {
            query?: never;
            header?: never;
            path: {
                /**
                 * @description The site's ID.
                 * @example 0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01
                 */
                site_id: components["parameters"]["SiteId"];
            };
            cookie?: never;
        };
        /**
         * List a site's event schemas
         * @description The latest version of each schema, sorted by event name (byte order).
         */
        get: operations["listEventSchemas"];
        put?: never;
        /**
         * Create an event schema
         * @description Creates version 1 of the schema of an event name. Returns `409 conflict` if the site
         *     already has a schema for this event name, or already has 500 schemas.
         */
        post: operations["createEventSchema"];
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/v1/sites/{site_id}/event-schemas/{event_name}": {
        parameters: {
            query?: never;
            header?: never;
            path: {
                /**
                 * @description The site's ID.
                 * @example 0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01
                 */
                site_id: components["parameters"]["SiteId"];
                /**
                 * @description The event name the schema describes.
                 * @example signup
                 */
                event_name: components["parameters"]["EventSchemaName"];
            };
            cookie?: never;
        };
        /** Get the latest version of an event schema */
        get: operations["getEventSchema"];
        /**
         * Change an event schema
         * @description Adds a version with the description and properties sent, under the same rules as
         *     creating the schema. Earlier versions stay readable. Returns `409 conflict` if the
         *     schema has 1,000 versions already; delete it and create it again to start over.
         */
        put: operations["updateEventSchema"];
        post?: never;
        /**
         * Delete an event schema
         * @description Deletes the schema with all its versions. The events stay.
         */
        delete: operations["deleteEventSchema"];
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/v1/sites/{site_id}/event-schemas/{event_name}/versions": {
        parameters: {
            query?: never;
            header?: never;
            path: {
                /**
                 * @description The site's ID.
                 * @example 0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01
                 */
                site_id: components["parameters"]["SiteId"];
                /**
                 * @description The event name the schema describes.
                 * @example signup
                 */
                event_name: components["parameters"]["EventSchemaName"];
            };
            cookie?: never;
        };
        /**
         * List the versions of an event schema
         * @description Every version of the schema, newest first.
         */
        get: operations["listEventSchemaVersions"];
        put?: never;
        post?: never;
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/v1/sites/{site_id}/event-schemas/{event_name}/versions/{version}": {
        parameters: {
            query?: never;
            header?: never;
            path: {
                /**
                 * @description The site's ID.
                 * @example 0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01
                 */
                site_id: components["parameters"]["SiteId"];
                /**
                 * @description The event name the schema describes.
                 * @example signup
                 */
                event_name: components["parameters"]["EventSchemaName"];
                /**
                 * @description The version number, from 1.
                 * @example 1
                 */
                version: number;
            };
            cookie?: never;
        };
        /** Get a version of an event schema */
        get: operations["getEventSchemaVersion"];
        put?: never;
        post?: never;
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/v1/sites/{site_id}/observed-events": {
        parameters: {
            query?: never;
            header?: never;
            path: {
                /**
                 * @description The site's ID.
                 * @example 0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01
                 */
                site_id: components["parameters"]["SiteId"];
            };
            cookie?: never;
        };
        /**
         * List the event names a site sent
         * @description Every event name the site's environments sent (at most 500, so in one response), sorted by
         *     name (byte order), with when it was first and last seen and how many property paths were
         *     seen with it. Pageviews are included.
         */
        get: operations["listObservedEvents"];
        put?: never;
        post?: never;
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/v1/sites/{site_id}/observed-events/{event_name}": {
        parameters: {
            query?: never;
            header?: never;
            path: {
                /**
                 * @description The site's ID.
                 * @example 0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01
                 */
                site_id: components["parameters"]["SiteId"];
                /**
                 * @description The event name. A name the site never sent returns `404`.
                 * @example signup
                 */
                event_name: components["schemas"]["EventSchemaEventName"];
            };
            cookie?: never;
        };
        /**
         * Get the properties seen with an event name
         * @description Each property path seen with the event name, sorted by path (byte order), with the types
         *     of its values (a path sent with different types has several, `null` included) and when it
         *     was first and last seen.
         */
        get: operations["getObservedEvent"];
        put?: never;
        post?: never;
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/v1/sites/{site_id}/data-quality": {
        parameters: {
            query?: never;
            header?: never;
            path: {
                /**
                 * @description The site's ID.
                 * @example 0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01
                 */
                site_id: components["parameters"]["SiteId"];
            };
            cookie?: never;
        };
        /**
         * Get the data quality of an environment
         * @description The events of one environment received (by receipt time) from the start of the UTC day
         *     `days - 1` days ago until now, per event name:
         *
         *     - `stored`: distinct `event_id`s stored, bots left out (warned events included);
         *     - `duplicates`: the further stored copies of those events, bots left out;
         *     - `warned` and `rejected`: the entries of `listDiagnostics` (bots included). A rejected
         *       event whose `name` was not a string has the name `null`.
         *
         *     Names are sorted by `rejected + warned + duplicates`, then by `stored`, both descending,
         *     then by name; at most 500 are listed, while `totals` count every name. `codes` counts
         *     the diagnostics per outcome and reason code. `days` holds the metered rows of the usage
         *     ledger for the closed UTC days of the range (section 11.2): its duplicates also count the
         *     retries ingest acknowledged without storing them, and its rejected events also count
         *     requests refused as a whole. A day without a row has not been metered yet or had no
         *     events.
         */
        get: operations["getDataQuality"];
        put?: never;
        post?: never;
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/v1/sites/{site_id}/traffic-spikes": {
        parameters: {
            query?: never;
            header?: never;
            path: {
                /**
                 * @description The site's ID.
                 * @example 0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01
                 */
                site_id: components["parameters"]["SiteId"];
            };
            cookie?: never;
        };
        /**
         * List the days of an environment with far more traffic than normal
         * @description The local dates (the site's timezone) of the last `days` days, today included, on which
         *     an environment stored far more events than normal, oldest first. Bots are left out.
         *
         *     A day is flagged when its events are at least 3 times the expected events and at least
         *     100 more. The expected events are the larger of two medians, both over days that have
         *     events: the median of the 28 days before it, and the median of the same weekday in the
         *     4 weeks before it. Days with events on fewer than 7 of the 28 days before them are not
         *     judged. Steady growth and weekly patterns therefore do not raise flags, and an earlier
         *     spike barely moves the medians.
         *
         *     `peak_hour` is the local hour with the most events of the day. A flagged day can be
         *     removed with `createDeletionRequest`, using its date as `from` and `to`.
         */
        get: operations["listTrafficSpikes"];
        put?: never;
        post?: never;
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/v1/organizations/{organization_id}/usage": {
        parameters: {
            query?: never;
            header?: never;
            path: {
                /**
                 * @description The organization's ID.
                 * @example 0193b9e8-4f10-7a21-9b32-0c4d5e6f7a80
                 */
                organization_id: components["parameters"]["OrganizationId"];
            };
            cookie?: never;
        };
        /**
         * Get event usage
         * @description Billable, duplicate and rejected events per UTC day and per site, from the usage
         *     ledger. Days count by the time Open Metrics received each event, not by event time,
         *     and use UTC, not the sites' timezones.
         *
         *     The ledger is written by a daily job after each UTC day closes (with a grace period
         *     of a few hours), so the current day and possibly the previous day are not included
         *     yet; `ledger_complete_through` says which days are. Closed days never change; a
         *     correction is a separate adjustment, already included in the totals. Deleted sites
         *     stay in the usage of the days on which they sent events.
         *
         *     The range is `from` to `to` in UTC dates, both included, at most 366 days. The default
         *     is the current calendar month.
         *
         *     `current_period` is the billing period that includes today, with the plan's
         *     allowances and a forecast, whatever the range is.
         */
        get: operations["getUsage"];
        put?: never;
        post?: never;
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/v1/organizations/{organization_id}/quota": {
        parameters: {
            query?: never;
            header?: never;
            path: {
                /**
                 * @description The organization's ID.
                 * @example 0193b9e8-4f10-7a21-9b32-0c4d5e6f7a80
                 */
                organization_id: components["parameters"]["OrganizationId"];
            };
            cookie?: never;
        };
        /**
         * Get the quota state
         * @description Where the organization stands against its plan's allowances in the current billing
         *     period, for production events and for the events of every other environment
         *     (docs/ARCHITECTURE.md section 11.3). `normal`: below the soft limit, without an
         *     allowance, or without events. `soft`: most of the allowance is used; the owners were
         *     emailed. `grace`: the allowance is reached; events are still accepted until
         *     `grace_ends_at`, and the owners were emailed. `hard`: the grace period ended above the
         *     allowance; the Tracking API refuses the scope's events with `429 quota_exceeded` until
         *     `refused_until`, the start of the next period, or until a plan with a larger allowance.
         *
         *     The states are evaluated after the usage ledger is updated, about every hour; the
         *     Tracking API follows a change within a minute.
         */
        get: operations["getQuota"];
        put?: never;
        post?: never;
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/v1/organizations/{organization_id}/billing": {
        parameters: {
            query?: never;
            header?: never;
            path: {
                /**
                 * @description The organization's ID.
                 * @example 0193b9e8-4f10-7a21-9b32-0c4d5e6f7a80
                 */
                organization_id: components["parameters"]["OrganizationId"];
            };
            cookie?: never;
        };
        /**
         * Get the billing state
         * @description The organization's plan, its Stripe subscription as Stripe last reported it, and the
         *     plans an owner can subscribe to (docs/ARCHITECTURE.md section 11.3). `enabled` is false
         *     when this server does not bill through Stripe (for example a self-hosted server, or
         *     before the prices are set up): then `plans` is empty and checkout and the portal answer
         *     `409 conflict`. `status` is `none` before the first subscription. `can_manage` says
         *     whether the caller may open checkout and the portal (owners only).
         */
        get: operations["getBilling"];
        put?: never;
        post?: never;
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/v1/organizations/{organization_id}/billing/checkout": {
        parameters: {
            query?: never;
            header?: never;
            path: {
                /**
                 * @description The organization's ID.
                 * @example 0193b9e8-4f10-7a21-9b32-0c4d5e6f7a80
                 */
                organization_id: components["parameters"]["OrganizationId"];
            };
            cookie?: never;
        };
        get?: never;
        put?: never;
        /**
         * Start a subscription at Stripe
         * @description Creates a Stripe Checkout session for a plan and returns its address; the web app sends
         *     the owner there. Stripe collects the payment method, the billing address, the tax ID and
         *     VAT; no card or bank data passes through Open Metrics. An organization that never had a
         *     trial gets one. The plan changes when Stripe reports the subscription, not when the
         *     session is created. Returns `409 conflict` if billing is not enabled or the organization
         *     already has a subscription (change plans in the portal instead), and `422
         *     validation_failed` for a plan that cannot be bought.
         */
        post: operations["createCheckoutSession"];
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/v1/organizations/{organization_id}/billing/portal": {
        parameters: {
            query?: never;
            header?: never;
            path: {
                /**
                 * @description The organization's ID.
                 * @example 0193b9e8-4f10-7a21-9b32-0c4d5e6f7a80
                 */
                organization_id: components["parameters"]["OrganizationId"];
            };
            cookie?: never;
        };
        get?: never;
        put?: never;
        /**
         * Open the Stripe customer portal
         * @description Creates a Stripe customer portal session and returns its address. In the portal an owner
         *     changes the plan (Stripe prorates the price), the payment method and the billing
         *     details, downloads invoices and cancels at the end of the period. Returns `409
         *     conflict` if billing is not enabled or the organization has no Stripe customer yet.
         */
        post: operations["createPortalSession"];
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/v1/organizations/{organization_id}/billing/invoices": {
        parameters: {
            query?: never;
            header?: never;
            path: {
                /**
                 * @description The organization's ID.
                 * @example 0193b9e8-4f10-7a21-9b32-0c4d5e6f7a80
                 */
                organization_id: components["parameters"]["OrganizationId"];
            };
            cookie?: never;
        };
        /**
         * List the invoices
         * @description The organization's 24 most recent Stripe invoices, newest first, with links to Stripe's
         *     invoice page and PDF. Owners only: invoices show the billing details. Empty when billing
         *     is not enabled or the organization never subscribed.
         */
        get: operations["listInvoices"];
        put?: never;
        post?: never;
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/v1/public/plans": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        /**
         * List the plans offered
         * @description The plans anyone can see on the website's pricing page: the plan new organizations get,
         *     then the plans checkout offers when this server bills through Stripe, each with what it
         *     includes. Prices are Stripe's and not part of the answer. Needs no sign-in.
         */
        get: operations["listPublicPlans"];
        put?: never;
        post?: never;
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/v1/public/billing/stripe-events": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        get?: never;
        put?: never;
        /**
         * Receive a Stripe webhook event
         * @description Stripe's webhook endpoint. The `Stripe-Signature` header must be a valid signature of
         *     the body with the webhook's signing secret, made within the last 5 minutes (`400
         *     bad_request` otherwise). Each event is handled once: a replayed event answers `200` and
         *     changes nothing. For subscription, checkout and invoice events the subscription is
         *     fetched from Stripe, so events arriving out of order cannot leave an older state. Other
         *     event types are acknowledged and ignored. Answers `503` while billing is not enabled,
         *     so Stripe retries.
         */
        post: operations["receiveStripeEvent"];
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/v1/public/email/events": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        get?: never;
        put?: never;
        /**
         * Receive an event from the email provider
         * @description The email provider's webhook (Brevo's transactional events). The `X-Webhook-Token`
         *     header must be the token set in `OPENMETRICS_MAIL_WEBHOOK_TOKEN` (`401
         *     unauthenticated` otherwise); without that setting the endpoint does not exist (`404`).
         *     A `hard_bounce`, `invalid_email`, `blocked` or `spam` (a complaint) suppresses the
         *     address: emails to it are dropped instead of sent. Only a hash of the address is kept.
         *     Other events, such as `soft_bounce` or `delivered`, are acknowledged and ignored.
         */
        post: operations["receiveEmailEvent"];
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/v1/organizations/{organization_id}/members": {
        parameters: {
            query?: never;
            header?: never;
            path: {
                /**
                 * @description The organization's ID.
                 * @example 0193b9e8-4f10-7a21-9b32-0c4d5e6f7a80
                 */
                organization_id: components["parameters"]["OrganizationId"];
            };
            cookie?: never;
        };
        /**
         * List an organization's members
         * @description Every member with their role, owners first, then by name and email. An organization
         *     has at most 500 members.
         */
        get: operations["listMembers"];
        put?: never;
        post?: never;
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/v1/organizations/{organization_id}/members/{user_id}": {
        parameters: {
            query?: never;
            header?: never;
            path: {
                /**
                 * @description The organization's ID.
                 * @example 0193b9e8-4f10-7a21-9b32-0c4d5e6f7a80
                 */
                organization_id: components["parameters"]["OrganizationId"];
                /**
                 * @description The member's user ID. A user who is not a member of the organization returns `404`.
                 * @example 0193ba02-7c1d-7e2f-8a3b-4c5d6e7f8a9b
                 */
                user_id: components["parameters"]["MemberUserId"];
            };
            cookie?: never;
        };
        get?: never;
        put?: never;
        post?: never;
        /**
         * Remove a member
         * @description Removes the member from the organization; their account stays. Only owners remove an
         *     owner (`403 forbidden` otherwise), and the last owner can't be removed
         *     (`409 conflict`). What the member saved, such as reports and segments, stays.
         */
        delete: operations["removeMember"];
        options?: never;
        head?: never;
        /**
         * Change a member's role
         * @description Gives the member another role. Owners and admins change roles, but only owners make
         *     someone an owner or change an owner's role (`403 forbidden` otherwise). An organization
         *     always keeps at least one owner: demoting the last owner returns `409 conflict`.
         */
        patch: operations["updateMember"];
        trace?: never;
    };
    "/api/v1/organizations/{organization_id}/leave": {
        parameters: {
            query?: never;
            header?: never;
            path: {
                /**
                 * @description The organization's ID.
                 * @example 0193b9e8-4f10-7a21-9b32-0c4d5e6f7a80
                 */
                organization_id: components["parameters"]["OrganizationId"];
            };
            cookie?: never;
        };
        get?: never;
        put?: never;
        /**
         * Leave an organization
         * @description Removes the caller from the organization. The last owner can't leave
         *     (`409 conflict`): make another member an owner first.
         */
        post: operations["leaveOrganization"];
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/v1/organizations/{organization_id}/invitations": {
        parameters: {
            query?: never;
            header?: never;
            path: {
                /**
                 * @description The organization's ID.
                 * @example 0193b9e8-4f10-7a21-9b32-0c4d5e6f7a80
                 */
                organization_id: components["parameters"]["OrganizationId"];
            };
            cookie?: never;
        };
        /**
         * List an organization's open invitations
         * @description The invitations that are neither accepted nor revoked, newest first, including expired
         *     ones until they are deleted 30 days after they expired.
         */
        get: operations["listInvitations"];
        put?: never;
        /**
         * Invite someone
         * @description Invites an email address with a role and emails it a link that works for 7 days. The
         *     role can't be higher than the inviter's (`403 forbidden`). Returns `409 conflict` if the
         *     address belongs to a member, already has an open invitation that has not expired (resend
         *     it instead), or the organization has 50 open invitations. An expired invitation to the
         *     same address is replaced. When the identity provider can create accounts, an address
         *     without an account gets one, with an email from the provider to set it up; otherwise
         *     the person signs up through the link.
         */
        post: operations["createInvitation"];
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/v1/organizations/{organization_id}/invitations/{invitation_id}": {
        parameters: {
            query?: never;
            header?: never;
            path: {
                /**
                 * @description The organization's ID.
                 * @example 0193b9e8-4f10-7a21-9b32-0c4d5e6f7a80
                 */
                organization_id: components["parameters"]["OrganizationId"];
                /**
                 * @description The invitation's ID. An invitation of another organization, an accepted or a revoked one returns `404`.
                 * @example 0193bc01-1a2b-7c3d-8e4f-5a6b7c8d9e0f
                 */
                invitation_id: components["parameters"]["InvitationId"];
            };
            cookie?: never;
        };
        get?: never;
        put?: never;
        post?: never;
        /**
         * Revoke an invitation
         * @description The invitation's link is refused from now on.
         */
        delete: operations["revokeInvitation"];
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/v1/organizations/{organization_id}/invitations/{invitation_id}/resend": {
        parameters: {
            query?: never;
            header?: never;
            path: {
                /**
                 * @description The organization's ID.
                 * @example 0193b9e8-4f10-7a21-9b32-0c4d5e6f7a80
                 */
                organization_id: components["parameters"]["OrganizationId"];
                /**
                 * @description The invitation's ID. An invitation of another organization, an accepted or a revoked one returns `404`.
                 * @example 0193bc01-1a2b-7c3d-8e4f-5a6b7c8d9e0f
                 */
                invitation_id: components["parameters"]["InvitationId"];
            };
            cookie?: never;
        };
        get?: never;
        put?: never;
        /**
         * Send an invitation again
         * @description Emails a new link that works for 7 days; the previous link stops working. Works for an
         *     expired invitation too. Only owners resend an invitation to become an owner
         *     (`403 forbidden` otherwise).
         */
        post: operations["resendInvitation"];
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/v1/invitations/describe": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        get?: never;
        put?: never;
        /**
         * Describe an invitation
         * @description What an invitation link offers, for the page that accepts it: the organization, the
         *     role and the address it was sent to. The link's token is sent in the body, never in a
         *     URL. An unknown, expired, revoked or accepted invitation returns `404 not_found`.
         */
        post: operations["describeInvitation"];
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/v1/invitations/accept": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        get?: never;
        put?: never;
        /**
         * Accept an invitation
         * @description Makes the caller a member of the invitation's organization with its role. The caller's
         *     verified email must be the address the invitation was sent to (`403 forbidden`
         *     otherwise). An unknown, expired, revoked or already accepted invitation returns
         *     `404 not_found`, and a caller who is already a member gets `409 conflict`.
         */
        post: operations["acceptInvitation"];
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/v1/organizations/{organization_id}/api-keys": {
        parameters: {
            query?: never;
            header?: never;
            path: {
                /**
                 * @description The organization's ID.
                 * @example 0193b9e8-4f10-7a21-9b32-0c4d5e6f7a80
                 */
                organization_id: components["parameters"]["OrganizationId"];
            };
            cookie?: never;
        };
        /**
         * List an organization's API keys
         * @description The keys that are not revoked, newest first, without their secrets. `last_used_at` is
         *     updated at most once a minute.
         */
        get: operations["listApiKeys"];
        put?: never;
        /**
         * Create an API key
         * @description Creates a key with a name and its scopes, and returns its secret. The secret is shown
         *     only in this response: store it in the server's secrets. A repeated request creates
         *     another key, so this operation takes no `Idempotency-Key`. Returns `409 conflict` when
         *     the organization has 50 keys.
         */
        post: operations["createApiKey"];
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/v1/organizations/{organization_id}/api-keys/{api_key_id}": {
        parameters: {
            query?: never;
            header?: never;
            path: {
                /**
                 * @description The organization's ID.
                 * @example 0193b9e8-4f10-7a21-9b32-0c4d5e6f7a80
                 */
                organization_id: components["parameters"]["OrganizationId"];
                /**
                 * @description The API key's ID. A key of another organization, or a revoked key, returns `404`.
                 * @example 0193bb10-2c3d-7e4f-8a5b-6c7d8e9f0a1b
                 */
                api_key_id: components["parameters"]["ApiKeyId"];
            };
            cookie?: never;
        };
        get?: never;
        put?: never;
        post?: never;
        /**
         * Revoke an API key
         * @description Revokes the key: its secret, and a previous secret still in its grace period, are
         *     refused from now on. The key is no longer listed. A revoked key cannot be restored.
         */
        delete: operations["revokeApiKey"];
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/v1/organizations/{organization_id}/api-keys/{api_key_id}/rotate": {
        parameters: {
            query?: never;
            header?: never;
            path: {
                /**
                 * @description The organization's ID.
                 * @example 0193b9e8-4f10-7a21-9b32-0c4d5e6f7a80
                 */
                organization_id: components["parameters"]["OrganizationId"];
                /**
                 * @description The API key's ID. A key of another organization, or a revoked key, returns `404`.
                 * @example 0193bb10-2c3d-7e4f-8a5b-6c7d8e9f0a1b
                 */
                api_key_id: components["parameters"]["ApiKeyId"];
            };
            cookie?: never;
        };
        get?: never;
        put?: never;
        /**
         * Replace an API key's secret
         * @description Issues a new secret for the key, with the same name and scopes, and returns it. The
         *     previous secret keeps working for `previous_key_grace_hours` (default 24), so servers
         *     can be updated without failing requests; `0` refuses it at once. Rotating again while
         *     a previous secret is in its grace period refuses that older secret immediately. Like
         *     creating, rotating takes no `Idempotency-Key`.
         */
        post: operations["rotateApiKey"];
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/v1/organizations/{organization_id}/audit-log": {
        parameters: {
            query?: never;
            header?: never;
            path: {
                /**
                 * @description The organization's ID.
                 * @example 0193b9e8-4f10-7a21-9b32-0c4d5e6f7a80
                 */
                organization_id: components["parameters"]["OrganizationId"];
            };
            cookie?: never;
        };
        /**
         * List an organization's audit records
         * @description Who did what to which resource of the organization, and when, newest first: changes to
         *     sites, retention and privacy settings, API keys, exports and their download links,
         *     imports, deletion requests and the steps of their processing. A record exists exactly
         *     when the action took effect. Records name the actor and the resource by ID; `details`
         *     never holds personal data, IP addresses or secrets.
         *
         *     Filter with `action` (an action such as `export.requested`, or its first part, such as
         *     `export`, for all of its actions), `target_type` and `target_id`, `actor_id`, and a
         *     time range. Owners and admins only.
         */
        get: operations["listAuditRecords"];
        put?: never;
        post?: never;
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/v1/organizations/{organization_id}/support-access": {
        parameters: {
            query?: never;
            header?: never;
            path: {
                /**
                 * @description The organization's ID.
                 * @example 0193b9e8-4f10-7a21-9b32-0c4d5e6f7a80
                 */
                organization_id: components["parameters"]["OrganizationId"];
            };
            cookie?: never;
        };
        /**
         * List the organization's support access grants
         * @description The grants of the last 90 days, newest first, each with whether it is in force, how
         *     often staff viewed data through it and when they last did. Every view is also a
         *     `support_access.viewed` record in the audit log. Owners and admins.
         */
        get: operations["listSupportGrants"];
        put?: never;
        /**
         * Grant support access
         * @description Lets Open Metrics staff see the analytics of one site (`site_id`), or of every site of
         *     the organization (`site_id` null), read-only, for `hours` hours (at most 168, seven
         *     days). Staff never see more than the Stats API shows, and never change anything. The
         *     grant can be revoked at any time. Owners only.
         */
        post: operations["createSupportGrant"];
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/v1/organizations/{organization_id}/support-access/{grant_id}/revoke": {
        parameters: {
            query?: never;
            header?: never;
            path: {
                /**
                 * @description The organization's ID.
                 * @example 0193b9e8-4f10-7a21-9b32-0c4d5e6f7a80
                 */
                organization_id: components["parameters"]["OrganizationId"];
                /**
                 * @description The grant's ID. A grant of another organization returns `404`.
                 * @example 0193cc20-5a6b-7c8d-9e0f-1a2b3c4d5e6f
                 */
                grant_id: components["parameters"]["SupportGrantId"];
            };
            cookie?: never;
        };
        get?: never;
        put?: never;
        /**
         * Revoke support access
         * @description Ends the grant at once: staff calls that need it are refused from now on. Revoking a
         *     grant that has already ended changes nothing. Owners only.
         */
        post: operations["revokeSupportGrant"];
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/v1/organizations/{organization_id}/suspensions": {
        parameters: {
            query?: never;
            header?: never;
            path: {
                /**
                 * @description The organization's ID.
                 * @example 0193b9e8-4f10-7a21-9b32-0c4d5e6f7a80
                 */
                organization_id: components["parameters"]["OrganizationId"];
            };
            cookie?: never;
        };
        /**
         * List the organization's suspensions
         * @description Suspensions of event collection that staff put in place for abuse, newest first, with
         *     the notice the owners were sent; those in force first. While a site, or the whole
         *     organization, is suspended, the Tracking API answers `403 ingest_suspended` for its
         *     events. Signing in, reading, exporting and deleting data keep working. Every member.
         */
        get: operations["listSuspensions"];
        put?: never;
        post?: never;
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/v1/sites/{site_id}/deletion-requests": {
        parameters: {
            query?: never;
            header?: never;
            path: {
                /**
                 * @description The site's ID.
                 * @example 0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01
                 */
                site_id: components["parameters"]["SiteId"];
            };
            cookie?: never;
        };
        /**
         * List a site's data deletions
         * @description The site's deletions of part of its data (`scope` `data`), newest first: the open ones,
         *     and those that ended less than 90 days ago.
         */
        get: operations["listDeletionRequests"];
        put?: never;
        /**
         * Delete part of a site's data
         * @description Deletes the site's events that match every given criterion and were received before the
         *     request: an environment, a range of local dates in the site's timezone, an event name, a
         *     property value. Give at least one criterion; to delete all of a site's data, delete the
         *     site.
         *
         *     - Within about a minute: the matching events are gone from every report, the Event
         *       Explorer and exports, and the daily rollups and sessions of the affected days are
         *       computed again without them. Totals of other days and other events do not change.
         *     - Within 7 days: they are deleted from live systems and the deletion is verified.
         *       Rejected and warned events in the diagnostics that match the environment, dates and
         *       event name are deleted too, whatever their properties, because their raw payload
         *       cannot be matched reliably.
         *     - When the backup retention period ends: they are gone from backups. A restore applies
         *       the deletion again.
         *
         *     A property matches when its value equals `property.value`: a string property with that
         *     text, an array that contains it, a number equal to it (`"49.9"`), or a boolean (`"true"`,
         *     `"false"`). Events received after the request are kept, even when they match.
         *
         *     This cannot be undone or cancelled: the data is hidden as soon as the request is
         *     accepted. The usage already counted for billing is kept. A site has at most 20 open
         *     deletion requests (`409 conflict`).
         */
        post: operations["createDeletionRequest"];
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/v1/deletion-requests/{deletion_request_id}": {
        parameters: {
            query?: never;
            header?: never;
            path: {
                /**
                 * @description The deletion request's ID, from the `202` response or its `Location` header.
                 * @example 0193ba12-0a1b-7c2d-9e3f-4a5b6c7d8e90
                 */
                deletion_request_id: components["schemas"]["Id"];
            };
            cookie?: never;
        };
        /**
         * Get a deletion request's status
         * @description Site deletions and data deletions are visible to every member of the organization the
         *     site belongs or belonged to, until 90 days after they are completed or cancelled. An account deletion disables the
         *     account at once, so its request cannot be read through this API afterwards; ask
         *     support with the request ID instead.
         *
         *     Statuses, in order: `requested` → `scheduled` → `running` → `verifying` → `completed`.
         *     `failed` means a store could not be cleaned; the operator is alerted and retries, and
         *     the request moves on from there. `cancelled` is only possible before `running`.
         */
        get: operations["getDeletionRequest"];
        put?: never;
        post?: never;
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/v1/sites/{site_id}/exports": {
        parameters: {
            query?: never;
            header?: never;
            path: {
                /**
                 * @description The site's ID.
                 * @example 0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01
                 */
                site_id: components["parameters"]["SiteId"];
            };
            cookie?: never;
        };
        /**
         * List a site's exports
         * @description The site's exports, newest first: the open ones, and those that ended less than 30 days
         *     ago. Succeeded exports whose file still exists carry a fresh `download_url`.
         */
        get: operations["listExports"];
        put?: never;
        /**
         * Export a site's data
         * @description Exports the site's raw events, or its sessions, of a range of local dates as one CSV or
         *     Parquet file. The export runs in the background (`queued` → `running` → `succeeded`);
         *     when it has succeeded, the requester gets an email and `download_url` holds a link that
         *     expires (`download_expires_at`). Read the export again for a new link. The file is
         *     deleted at `expires_at`, 7 days after it was ready.
         *
         *     - Events: one row per event, with its custom properties as JSON objects per type
         *       (`props_string`, `props_number`, `props_bool`, `props_array`) and the list of paths
         *       sent as null (`props_null`). Bots are included and marked (`is_bot`). Data deleted
         *       with a deletion request is left out.
         *     - Sessions: one row per session of the closed days (sessions of today are built at
         *       night).
         *     - CSV files have a header row and use UTF-8; lists and objects are JSON text.
         *
         *     Limits: an organization has at most 2 open exports (`409 conflict`), and an export has at
         *     most 50 million rows (it fails with `error` `too_large`; export a shorter range).
         *     `409 conflict` too when this server has no object storage for exports.
         */
        post: operations["createExport"];
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/v1/exports/{export_id}": {
        parameters: {
            query?: never;
            header?: never;
            path: {
                /**
                 * @description The export's ID, from the `202` response or its `Location` header.
                 * @example 0193bc20-1a2b-7c3d-8e4f-5a6b7c8d9e0f
                 */
                export_id: components["schemas"]["Id"];
            };
            cookie?: never;
        };
        /**
         * Get an export
         * @description The export's status and, once it has succeeded and until its file is deleted, a download
         *     link that expires. Each read returns a new link.
         *
         *     Statuses: `queued` → `running` → `succeeded`, then `expired` when the file has been
         *     deleted. `failed` with an `error`: `too_large` (more than 50 million rows) or `internal`
         *     (retried several times first). `cancelled` by a member.
         */
        get: operations["getExport"];
        put?: never;
        post?: never;
        /**
         * Cancel an export or delete its file
         * @description Cancels a queued or running export, or deletes the file of a succeeded one before it
         *     expires. The export stays in the list as `cancelled` or `expired`. Repeating the call
         *     changes nothing.
         */
        delete: operations["deleteExport"];
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/v1/sites/{site_id}/export-schedules": {
        parameters: {
            query?: never;
            header?: never;
            path: {
                /**
                 * @description The site's ID.
                 * @example 0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01
                 */
                site_id: components["parameters"]["SiteId"];
            };
            cookie?: never;
        };
        /**
         * List a site's export schedules
         * @description The site's export schedules, oldest first.
         */
        get: operations["listExportSchedules"];
        put?: never;
        /**
         * Schedule a recurring export
         * @description Exports the site's data of every past period on its own: `daily` the previous day,
         *     `weekly` the previous Monday to Sunday, `monthly` the previous calendar month, in the
         *     site's timezone. Each run creates an ordinary export at 06:00 local time after its period
         *     ended, and its creator gets the usual email with a download link. A run is postponed
         *     while the organization has 2 open exports.
         *
         *     A site has at most 5 schedules (`409 conflict`); `409 conflict` too when this server
         *     has no object storage for exports.
         */
        post: operations["createExportSchedule"];
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/v1/export-schedules/{export_schedule_id}": {
        parameters: {
            query?: never;
            header?: never;
            path: {
                /**
                 * @description The schedule's ID.
                 * @example 0193bc30-4d5e-7f6a-8b7c-9d0e1f2a3b4c
                 */
                export_schedule_id: components["schemas"]["Id"];
            };
            cookie?: never;
        };
        get?: never;
        put?: never;
        post?: never;
        /**
         * Stop a recurring export
         * @description Deletes the schedule. Exports it already created are kept until they expire.
         */
        delete: operations["deleteExportSchedule"];
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/v1/sites/{site_id}/imports": {
        parameters: {
            query?: never;
            header?: never;
            path: {
                /**
                 * @description The site's ID.
                 * @example 0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01
                 */
                site_id: components["parameters"]["SiteId"];
            };
            cookie?: never;
        };
        /**
         * List a site's imports
         * @description The site's imports, newest first.
         */
        get: operations["listImports"];
        put?: never;
        /**
         * Start an import into a site
         * @description Creates an import and returns `upload_url`, a link to upload the file to with one HTTP
         *     `PUT` of exactly `size_bytes` bytes, until `upload_expires_at` (1 hour). Then start it
         *     with `POST /api/v1/imports/{import_id}/start`.
         *
         *     - `ga4`: a Google Analytics 4 BigQuery export as newline-delimited JSON (one event per
         *       line, as `bq extract --destination_format NEWLINE_DELIMITED_JSON` writes it).
         *     - `csv`: the documented CSV format (`docs-site`, "Import data"): a header row with
         *       `timestamp`, `name` and `visitor_id`, and optional columns for the page, referrer,
         *       location, device, revenue and properties.
         *
         *     Rows must lie within the site's retention, not after today, before the first day the
         *     site has tracked data in the environment, and outside the dates of earlier imports into
         *     it, so nothing is counted twice. Imported events are marked as imported, and retention
         *     and deletion requests apply to them like to tracked events.
         *
         *     Limits: files of at most 512 MiB and 10 million rows, and an organization has at most
         *     one open import (`409 conflict`). `409 conflict` too when this server has no object
         *     storage for imports.
         */
        post: operations["createImport"];
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/v1/imports/{import_id}": {
        parameters: {
            query?: never;
            header?: never;
            path: {
                /**
                 * @description The import's ID.
                 * @example 0193bc40-5e6f-7a8b-9c0d-1e2f3a4b5c6d
                 */
                import_id: components["parameters"]["ImportId"];
            };
            cookie?: never;
        };
        /**
         * Get an import
         * @description The import's status: `awaiting_upload` → `queued` → `running` → `succeeded`, or `failed`
         *     with an `error`, or `cancelled`.
         *
         *     Errors: `file_missing` (the upload is gone), `too_large` (the file is larger than
         *     announced or than 512 MiB), `unreadable` (not CSV or JSON lines, or a missing or unknown
         *     CSV column; `error_detail` says which), `too_many_rows` (more than 10 million),
         *     `invalid_rows` (`row_errors` lists the first 100 bad rows, `row_error_count` counts
         *     them all) or `internal`. A failed import has imported nothing.
         */
        get: operations["getImport"];
        put?: never;
        post?: never;
        /**
         * Cancel an import
         * @description Cancels an import that is awaiting its upload or queued, and deletes the uploaded file.
         *     A running import cannot be cancelled (`409 conflict`). A finished import is left as it
         *     is: remove imported data with a deletion request. Repeating the call changes nothing.
         */
        delete: operations["deleteImport"];
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/v1/imports/{import_id}/start": {
        parameters: {
            query?: never;
            header?: never;
            path: {
                /**
                 * @description The import's ID.
                 * @example 0193bc40-5e6f-7a8b-9c0d-1e2f3a4b5c6d
                 */
                import_id: components["parameters"]["ImportId"];
            };
            cookie?: never;
        };
        get?: never;
        put?: never;
        /**
         * Start an uploaded import
         * @description Queues the import once its file is uploaded. It runs in the background: every row is
         *     read and checked into a staging area first, and only when all rows are valid are they
         *     added to the site's data. Starting a queued or later import again returns it unchanged.
         *     `409 conflict` if the file is not uploaded, its size differs from `size_bytes`, or the
         *     import was cancelled.
         */
        post: operations["startImport"];
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
}
export type webhooks = Record<string, never>;
export interface components {
    schemas: {
        /**
         * Format: uuid
         * @description A UUID, generated by the server.
         * @example 0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01
         */
        Id: string;
        /**
         * Format: date-time
         * @description RFC 3339 date and time in UTC.
         * @example 2026-12-13T09:30:00Z
         */
        Timestamp: string;
        /**
         * @description A member's role in an organization, from the most to the least access. Clients must accept unknown roles and treat them like `viewer`.
         * @enum {string}
         */
        Role: "owner" | "admin" | "editor" | "viewer";
        /** @description The application profile of a user. Passwords, MFA and sign-in methods are managed by the identity provider. */
        User: {
            id: components["schemas"]["Id"];
            /**
             * Format: email
             * @description Taken from the identity provider at sign-in. Change it on the identity provider's account page.
             */
            email: string;
            /** @description Taken from the identity provider at sign-in, or null if it has none. */
            display_name: string | null;
            /**
             * @description BCP 47 language tag of the user's preferred language for the dashboard.
             * @example en
             * @example de-DE
             */
            locale: string;
            /**
             * Format: uri
             * @description The identity provider's account page, where the user changes their password, MFA and email. The dashboard's security section links here.
             */
            account_management_url: string;
            /**
             * @description The terms of service the user must accept, and whether they have; null where the
             *     service requires none.
             */
            terms: components["schemas"]["TermsStatus"] | null;
            created_at: components["schemas"]["Timestamp"];
        };
        /** @description The current version of the terms of service, and when the user accepted it. */
        TermsStatus: {
            /**
             * @description The current version, as published with the terms (for example their date).
             * @example 2027-01-15
             */
            version: string;
            /** @description When the user accepted this version, or null if they have not yet. */
            accepted_at: components["schemas"]["Timestamp"] | null;
        };
        /** @description The version of the terms of service the user accepts. */
        TermsAcceptance: {
            /** @description The version the user was shown. It must be the current one. */
            version: string;
        };
        /** @description A customer account that owns sites. Members and their roles are managed by Open Metrics. */
        Organization: {
            id: components["schemas"]["Id"];
            name: string;
            /** @description The caller's role in this organization. */
            role: components["schemas"]["Role"];
            /**
             * @description Whether members must have two-factor authentication (an authenticator app, a security
             *     key or a passkey) set up at the identity provider. Members without it get
             *     `403 mfa_required` from the organization's operations until they set it up.
             */
            require_mfa: boolean;
            created_at: components["schemas"]["Timestamp"];
        };
        OrganizationUpdate: {
            /** @description The organization's new name; leading and trailing spaces are removed. */
            name?: string;
            /** @description Whether members must have two-factor authentication set up. */
            require_mfa?: boolean;
        };
        /** @description A signed-in browser of the user at the identity provider. */
        Session: {
            id: components["schemas"]["SessionId"];
            /** @description The browser's user agent as the identity provider recorded it, or null if it has none. */
            device: string | null;
            /** @description When the user signed in. */
            created_at: components["schemas"]["Timestamp"];
            /** @description When the session last changed at the identity provider, for example by a sign-in check. */
            last_used_at: components["schemas"]["Timestamp"];
        };
        /** @description The identity provider's ID of a session. */
        SessionId: string;
        SessionList: {
            /** @description The user's sessions, most recently used first. */
            data: components["schemas"]["Session"][];
        };
        OrganizationCreate: {
            /** @description The organization's name; leading and trailing spaces are removed. */
            name: string;
        };
        OrganizationPage: {
            data: components["schemas"]["Organization"][];
            next_cursor: components["schemas"]["NextCursor"];
        };
        /** @description Pass as `cursor` to get the next page; null on the last page. */
        NextCursor: string | null;
        /**
         * @description Display name of the site.
         * @example Shop
         */
        SiteName: string;
        /**
         * @description IANA timezone name, for example `Europe/Berlin` or `UTC`. Days in reports start at
         *     midnight in this timezone. The server checks the name against its timezone database and
         *     returns `invalid_format` for unknown names.
         * @example Europe/Berlin
         * @example UTC
         */
        Timezone: string;
        /**
         * @description A hostname without scheme, port or path, for example `shop.example.com`. Matching is
         *     exact: `example.com` does not allow `www.example.com`, so add both if the site uses
         *     both. The port is ignored. Internationalized names are sent in their ASCII form
         *     (`xn--...`). `localhost` is allowed for testing. Stored in lowercase.
         * @example shop.example.com
         */
        HostnameValue: string;
        Hostname: {
            hostname: components["schemas"]["HostnameValue"];
            created_at: components["schemas"]["Timestamp"];
        };
        HostnameCreate: {
            hostname: components["schemas"]["HostnameValue"];
        };
        HostnameList: {
            data: components["schemas"]["Hostname"][];
        };
        /**
         * @description An event name as the tracking protocol allows it.
         * @example signup
         */
        EventSchemaEventName: string;
        /** @description What the event or property means, for the people who send or read it. */
        EventSchemaDescription: string;
        /**
         * @description A property's flattened path: up to 3 segments joined with dots, each starting with a
         *     letter or `_` and having up to 64 letters, digits and `_`.
         * @example cart.total
         */
        PropertyPath: string;
        /**
         * @description The type of a property's value; `[]` marks an array of that type.
         * @enum {string}
         */
        PropertyType: "string" | "integer" | "decimal" | "boolean" | "string[]" | "integer[]" | "decimal[]" | "boolean[]";
        /**
         * @description A value a property may have: a string for `string` and `string[]` properties, an integer
         *     for `integer` and `integer[]`, a number for `decimal` and `decimal[]`.
         */
        AllowedValue: string | number;
        PropertyDefinitionInput: {
            path: components["schemas"]["PropertyPath"];
            type: components["schemas"]["PropertyType"];
            /**
             * @description Whether every event must have the property. `false` if omitted.
             * @default false
             */
            required: boolean;
            /**
             * @description The values the property may have; any value of its type if omitted or empty. Not for
             *     `boolean` and `boolean[]` properties. Each value at most once.
             */
            allowed_values?: components["schemas"]["AllowedValue"][];
            description?: components["schemas"]["EventSchemaDescription"];
        };
        PropertyDefinition: {
            path: components["schemas"]["PropertyPath"];
            type: components["schemas"]["PropertyType"];
            /** @description Whether every event must have the property. */
            required: boolean;
            /** @description The values the property may have, in the order sent; null for any value of its type. */
            allowed_values: components["schemas"]["AllowedValue"][] | null;
            description: components["schemas"]["EventSchemaDescription"] | null;
        };
        /**
         * @description The event's properties, at most 50, each path at most once; none if omitted. A path
         *     cannot also be the start of another one (`cart` and `cart.total`): an object has no value
         *     of its own.
         */
        EventSchemaProperties: components["schemas"]["PropertyDefinitionInput"][];
        EventSchemaCreate: {
            event_name: components["schemas"]["EventSchemaEventName"];
            description?: components["schemas"]["EventSchemaDescription"];
            properties?: components["schemas"]["EventSchemaProperties"];
        };
        EventSchemaUpdate: {
            description?: components["schemas"]["EventSchemaDescription"];
            properties?: components["schemas"]["EventSchemaProperties"];
        };
        /** @description One version of an event's schema. */
        EventSchema: {
            event_name: components["schemas"]["EventSchemaEventName"];
            /**
             * Format: int32
             * @description The version number, from 1; each change adds one.
             */
            version: number;
            description: components["schemas"]["EventSchemaDescription"] | null;
            /** @description The properties, sorted by path. */
            properties: components["schemas"]["PropertyDefinition"][];
            /** @description When this version was created. */
            created_at: components["schemas"]["Timestamp"];
        };
        /**
         * @description `rejected`: the event was not stored. `warned`: it was stored and marked warned.
         * @enum {string}
         */
        DiagnosticOutcome: "rejected" | "warned";
        /**
         * @description A reason code from contracts/reason-codes.yaml.
         * @example schema_violation
         */
        ReasonCode: string;
        Diagnostic: {
            id: components["schemas"]["Id"];
            received_at: components["schemas"]["Timestamp"];
            environment: components["schemas"]["EnvironmentName"];
            outcome: components["schemas"]["DiagnosticOutcome"];
            code: components["schemas"]["ReasonCode"];
            /**
             * Format: int32
             * @description The event's zero-based position in its request.
             */
            event_index: number;
            /** @description The event's `event_id` as sent, if it was a string; at most 64 characters. */
            event_id: string | null;
            /** @description The event's `name` as sent, if it was a string; at most 120 characters. */
            event_name: string | null;
            /** @description JSON Pointer to the offending member of the request; names fields, never values. */
            pointer: string | null;
            /** @description What is wrong, without echoing values. */
            detail: string | null;
            /** @description The event as sent, as JSON text, with the query and fragment of `url` and `referrer` removed; cut to 1,024 characters, so it may not be valid JSON. */
            payload: string;
        };
        DiagnosticPage: {
            data: components["schemas"]["Diagnostic"][];
            next_cursor: components["schemas"]["NextCursor"];
        };
        /** Format: int64 */
        DataQualityCount: number;
        DataQualityCounts: {
            stored: components["schemas"]["DataQualityCount"];
            warned: components["schemas"]["DataQualityCount"];
            rejected: components["schemas"]["DataQualityCount"];
            duplicates: components["schemas"]["DataQualityCount"];
        };
        DataQualityEvent: {
            /** @description The event name; `null` for rejected events whose `name` was not a string. */
            event_name: string | null;
            stored: components["schemas"]["DataQualityCount"];
            warned: components["schemas"]["DataQualityCount"];
            rejected: components["schemas"]["DataQualityCount"];
            duplicates: components["schemas"]["DataQualityCount"];
        };
        DataQualityCode: {
            outcome: components["schemas"]["DiagnosticOutcome"];
            code: components["schemas"]["ReasonCode"];
            count: components["schemas"]["DataQualityCount"];
        };
        DataQualityDay: {
            /**
             * Format: date
             * @description The UTC day.
             */
            day: string;
            /** @description Distinct accepted events, bots left out. */
            billable: components["schemas"]["DataQualityCount"];
            /** @description Further stored copies and retries acknowledged without storing. */
            duplicates: components["schemas"]["DataQualityCount"];
            /** @description Events refused with a reason code, including requests refused as a whole. */
            rejected: components["schemas"]["DataQualityCount"];
        };
        DataQuality: {
            environment: components["schemas"]["EnvironmentName"];
            /**
             * Format: date
             * @description The first UTC day of the range.
             */
            from: string;
            /**
             * Format: date
             * @description The last UTC day of the range (today).
             */
            to: string;
            totals: components["schemas"]["DataQualityCounts"];
            events: components["schemas"]["DataQualityEvent"][];
            codes: components["schemas"]["DataQualityCode"][];
            /** @description The usage ledger's metered rows of the closed days, oldest first. */
            days: components["schemas"]["DataQualityDay"][];
        };
        TrafficSpike: {
            /**
             * Format: date
             * @description The local date (the site's timezone).
             */
            date: string;
            /**
             * Format: int64
             * @description The events stored on the date, bots left out.
             */
            events: number;
            /**
             * Format: int64
             * @description The events expected on the date (see `listTrafficSpikes`).
             */
            expected: number;
            /**
             * Format: double
             * @description `events` divided by `expected`, rounded to one decimal.
             */
            ratio: number;
            /**
             * Format: int32
             * @description The local hour with the most events, 0 to 23.
             */
            peak_hour: number;
            /**
             * Format: int64
             * @description The events of that hour.
             */
            peak_hour_events: number;
        };
        TrafficSpikes: {
            environment: components["schemas"]["EnvironmentName"];
            /** @description The site's timezone (an IANA name), in which the dates and hours are given. */
            timezone: string;
            /**
             * Format: date
             * @description The first local date checked.
             */
            from: string;
            /**
             * Format: date
             * @description The last local date checked (today).
             */
            to: string;
            /** @description The flagged dates, oldest first. */
            spikes: components["schemas"]["TrafficSpike"][];
        };
        /** @description A pattern of page paths; see `updateSitePrivacy`. */
        ExcludedPathPattern: string;
        /** @description An IPv4 or IPv6 range in CIDR notation, or a single address. */
        ExcludedIpRange: string;
        SitePrivacy: {
            excluded_paths: components["schemas"]["ExcludedPathPattern"][];
            /** @description In canonical CIDR notation. */
            excluded_ip_ranges: components["schemas"]["ExcludedIpRange"][];
            /**
             * @description Whether ingest drops the events of browsers that send Do-Not-Track or Global Privacy
             *     Control. Off for a new site.
             */
            respect_dnt: boolean;
            location_precision: components["schemas"]["LocationPrecision"];
        };
        /** @description A member left out (or `null`) stays as it is; a list sent replaces the list stored. */
        SitePrivacyUpdate: {
            excluded_paths?: components["schemas"]["ExcludedPathPattern"][] | null;
            excluded_ip_ranges?: components["schemas"]["ExcludedIpRange"][] | null;
            respect_dnt?: boolean | null;
            location_precision?: components["schemas"]["LocationPrecision"] | null;
        };
        /**
         * @description How precisely ingest stores where a visitor is: `city` stores the country, region and
         *     city; `region` the country and region; `country` the country only. `city` for a new site.
         * @enum {string}
         */
        LocationPrecision: "city" | "region" | "country";
        /**
         * @description A type seen in a property's values; `null` for a null value, `[]` for an array of that type.
         * @enum {string}
         */
        ObservedPropertyType: "string" | "integer" | "decimal" | "boolean" | "null" | "string[]" | "integer[]" | "decimal[]" | "boolean[]";
        ObservedEventSummary: {
            event_name: components["schemas"]["EventSchemaEventName"];
            first_seen_at: components["schemas"]["Timestamp"];
            last_seen_at: components["schemas"]["Timestamp"];
            /**
             * Format: int32
             * @description How many distinct property paths were seen with the name.
             */
            property_count: number;
        };
        ObservedEventList: {
            data: components["schemas"]["ObservedEventSummary"][];
        };
        ObservedProperty: {
            path: components["schemas"]["PropertyPath"];
            /** @description The types seen, in the order of the enum, each once. */
            types: components["schemas"]["ObservedPropertyType"][];
            first_seen_at: components["schemas"]["Timestamp"];
            last_seen_at: components["schemas"]["Timestamp"];
        };
        ObservedEvent: {
            event_name: components["schemas"]["EventSchemaEventName"];
            first_seen_at: components["schemas"]["Timestamp"];
            last_seen_at: components["schemas"]["Timestamp"];
            properties: components["schemas"]["ObservedProperty"][];
        };
        /** @description An event name as sent by the tracker or SDK (tracking protocol, `name`). */
        ExplorerEventName: string;
        /** @description A page or referrer, split into host and path; the query and fragment are not stored. Empty strings when there is none. */
        ExplorerUrlPart: {
            hostname: string;
            path: string;
        };
        ExplorerEvent: {
            event_id: components["schemas"]["Id"];
            name: components["schemas"]["ExplorerEventName"];
            environment: components["schemas"]["EnvironmentName"];
            /** @description When the event happened. The receive time for browser events; the event's own `timestamp` for server events that sent one. */
            timestamp: components["schemas"]["Timestamp"];
            /** @description When ingest received the event. */
            received_at: components["schemas"]["Timestamp"];
            page: components["schemas"]["ExplorerUrlPart"];
            referrer: components["schemas"]["ExplorerUrlPart"];
            /** @description The acquisition channel derived from the referrer and UTM parameters (docs/metrics.md). */
            channel: string;
            /** @description The UTM parameters of the page's URL; empty strings when absent. */
            utm: {
                source: string;
                medium: string;
                campaign: string;
                term: string;
                content: string;
            };
            /** @description ISO 3166-1 alpha-2 country code, or an empty string when unknown. */
            country: string;
            /** @description Region code, or an empty string when unknown or when the server has no city-level database. */
            region: string;
            /** @description City name, or an empty string when unknown or when the server has no city-level database. */
            city: string;
            browser: string;
            browser_version: string;
            os: string;
            os_version: string;
            /** @description `desktop`, `mobile` or `tablet`, or an empty string when unknown. */
            device_type: string;
            /** @description Whether the event came from a bot; bots are excluded from metrics. */
            is_bot: boolean;
            /**
             * @description The event's properties as stored: nested objects flattened to dotted paths, each
             *     value a string, a number, a boolean, an array of strings or null.
             */
            properties: {
                [key: string]: unknown;
            };
            /** @description The revenue sent with the event, in its original currency, or null. */
            revenue: {
                /** @description The amount as a decimal string with up to 4 decimal places. */
                amount: string;
                /** @description ISO 4217 currency code. */
                currency: string;
            } | null;
            /**
             * Format: int64
             * @description The schema version the event named, or null.
             */
            schema_version: number | null;
            /**
             * @description `unvalidated`: no schema check ran; `valid`: it passed; `warned`: it was stored with a warning (see `listDiagnostics`).
             * @enum {string}
             */
            validation_status: "unvalidated" | "valid" | "warned";
        };
        ExplorerEventPage: {
            data: components["schemas"]["ExplorerEvent"][];
            next_cursor: components["schemas"]["NextCursor"];
        };
        EventSchemaPage: {
            data: components["schemas"]["EventSchema"][];
            next_cursor: components["schemas"]["NextCursor"];
        };
        /**
         * @description 1 to 60 characters, not only spaces; leading and trailing spaces are removed.
         * @example Signup
         */
        GoalName: string;
        /**
         * @description What completes the goal (see the Goals tag).
         * @enum {string}
         */
        GoalType: "pageview" | "event" | "revenue";
        /**
         * @description Whether a conversion is a visit or a visitor.
         * @enum {string}
         */
        GoalCountBy: "visits" | "visitors";
        /**
         * @description The page of a `pageview` goal: a pathname starting with `/`, compared exactly and with
         *     case; `*` matches any characters, `/` included.
         * @example /pricing
         * @example /blog/*
         */
        GoalPath: string;
        /**
         * @description The custom event of an `event` or `revenue` goal, as the tracking protocol names it; not `pageview`.
         * @example signup
         */
        GoalEventName: string;
        GoalInput: {
            name: components["schemas"]["GoalName"];
            type: components["schemas"]["GoalType"];
            path?: components["schemas"]["GoalPath"];
            event_name?: components["schemas"]["GoalEventName"];
            count_by?: components["schemas"]["GoalCountBy"];
        };
        /** @description A goal of a site. */
        Goal: {
            id: components["schemas"]["Id"];
            name: components["schemas"]["GoalName"];
            type: components["schemas"]["GoalType"];
            /** @description The page of a `pageview` goal; null for the other types. */
            path: components["schemas"]["GoalPath"] | null;
            /** @description The custom event of an `event` or `revenue` goal; null for a `pageview` goal. */
            event_name: components["schemas"]["GoalEventName"] | null;
            count_by: components["schemas"]["GoalCountBy"];
            created_at: components["schemas"]["Timestamp"];
        };
        GoalList: {
            data: components["schemas"]["Goal"][];
        };
        StatsConversions: {
            site_id: components["schemas"]["Id"];
            environment: components["schemas"]["EnvironmentName"];
            range: components["schemas"]["ResolvedRange"];
            /** @description The site's reporting currency, in which the revenue goals' `revenue` is given. */
            reporting_currency: components["schemas"]["ReportingCurrency"];
            goals: components["schemas"]["GoalConversions"][];
            /** @description The comparison range's conversions, in the order of `goals`; present only with `compare`. */
            comparison?: {
                range: components["schemas"]["ResolvedRange"];
                goals: components["schemas"]["GoalConversionsCompared"][];
            };
        };
        /** @description The conversions of one goal in the comparison range. */
        GoalConversionsCompared: {
            goal_id: components["schemas"]["Id"];
            /**
             * Format: int64
             * @description Visits (or visitors) of the comparison range that completed the goal.
             */
            conversions: number;
            /**
             * Format: int64
             * @description All visits (or visitors) in the comparison range.
             */
            total: number;
            /** @description Conversions ÷ total, from 0 to 1, rounded to three decimal places; null when total is 0. */
            conversion_rate: number | null;
            /**
             * @description For a revenue goal, the revenue of the events that completed it (not refunds), in the
             *     reporting currency, converted as `getStatsRevenue` converts it; null for other goals.
             */
            revenue: components["schemas"]["Amount"] | null;
        };
        /**
         * @description An amount of money as a decimal string, for example `"1234.50"`; negative for a net
         *     revenue below zero. Converted amounts are rounded to the reporting currency's minor unit
         *     (two decimal places for most currencies, none for `JPY`, `KRW`, `ISK` and `IDR`...).
         *     Amounts in an original currency are exact.
         * @example 1234.50
         */
        Amount: string;
        StatsRevenue: {
            site_id: components["schemas"]["Id"];
            environment: components["schemas"]["EnvironmentName"];
            range: components["schemas"]["ResolvedRange"];
            reporting_currency: components["schemas"]["ReportingCurrency"];
            /** @description Revenue of the events that are not refunds, in the reporting currency. */
            gross: components["schemas"]["Amount"];
            /**
             * @description Refunds in the reporting currency: the amounts of the events named `refund` and the
             *     negative amounts of other events, as positive amounts.
             */
            refunds: components["schemas"]["Amount"];
            /** @description Gross revenue − refunds. */
            net: components["schemas"]["Amount"];
            /**
             * Format: int64
             * @description Events with revenue that are not refunds, in any currency.
             */
            revenue_events: number;
            /**
             * Format: int64
             * @description Refunds (events named `refund`, and negative amounts), in any currency.
             */
            refund_events: number;
            /**
             * @description The reference rates the amounts were converted with; null when no amount needed a
             *     conversion (all of them were in the reporting currency, or there were none).
             */
            rates: components["schemas"]["RevenueRates"] | null;
            /** @description The totals in each original currency, sorted by currency code. */
            currencies: components["schemas"]["RevenueCurrencyTotal"][];
            /** @description Each local date of the range, oldest first, in the reporting currency. */
            days: components["schemas"]["RevenueDay"][];
            /** @description The comparison range's totals in the reporting currency; present only with `compare`. */
            comparison?: {
                range: components["schemas"]["ResolvedRange"];
                gross: components["schemas"]["Amount"];
                refunds: components["schemas"]["Amount"];
                net: components["schemas"]["Amount"];
                /** Format: int64 */
                revenue_events: number;
                /** Format: int64 */
                refund_events: number;
            };
        };
        /**
         * @description The euro reference rates of the European Central Bank used for a revenue report: each
         *     amount is converted at the rate of its event's local date, or of the last earlier date
         *     with rates (weekends and holidays have none).
         */
        RevenueRates: {
            /** @enum {string} */
            source: "ecb";
            /**
             * Format: date
             * @description The earliest date of a rate used.
             */
            first_date: string;
            /**
             * Format: date
             * @description The latest date of a rate used.
             */
            last_date: string;
        };
        /** @description The revenue of one original currency in the range. */
        RevenueCurrencyTotal: {
            /** @description The ISO 4217 code the events were sent with. */
            currency: string;
            gross: components["schemas"]["Amount"];
            refunds: components["schemas"]["Amount"];
            net: components["schemas"]["Amount"];
            /** Format: int64 */
            revenue_events: number;
            /** Format: int64 */
            refund_events: number;
            /**
             * Format: int64
             * @description Events of this currency left out of the converted amounts: no reference rate of the
             *     currency within 7 days before the event's date (a currency the European Central Bank
             *     does not publish, or a date before the first rate loaded).
             */
            unconverted_events: number;
        };
        /** @description The revenue of one local date, in the reporting currency. */
        RevenueDay: {
            /** Format: date */
            date: string;
            gross: components["schemas"]["Amount"];
            refunds: components["schemas"]["Amount"];
            net: components["schemas"]["Amount"];
        };
        /** @description The conversions of one goal in the range. */
        GoalConversions: {
            goal_id: components["schemas"]["Id"];
            name: components["schemas"]["GoalName"];
            type: components["schemas"]["GoalType"];
            count_by: components["schemas"]["GoalCountBy"];
            /**
             * Format: int64
             * @description Visits (or visitors) that completed the goal.
             */
            conversions: number;
            /**
             * Format: int64
             * @description All visits (or visitors) in the range.
             */
            total: number;
            /** @description Conversions ÷ total, from 0 to 1, rounded to three decimal places; null when total is 0. */
            conversion_rate: number | null;
            /**
             * @description For a revenue goal, the revenue of the events that completed it (not refunds), in the
             *     reporting currency, converted as `getStatsRevenue` converts it; null for other goals.
             */
            revenue: components["schemas"]["Amount"] | null;
        };
        /**
         * @description 1 to 60 characters, not only spaces; leading and trailing spaces are removed.
         * @example Signup funnel
         */
        FunnelName: string;
        /**
         * @description What completes the step (see the Funnels tag).
         * @enum {string}
         */
        FunnelStepType: "pageview" | "event";
        FunnelStepInput: {
            type: components["schemas"]["FunnelStepType"];
            path?: components["schemas"]["GoalPath"];
            event_name?: components["schemas"]["GoalEventName"];
        };
        FunnelInput: {
            name: components["schemas"]["FunnelName"];
            steps: components["schemas"]["FunnelStepInput"][];
        };
        /** @description A step of a funnel. */
        FunnelStep: {
            type: components["schemas"]["FunnelStepType"];
            /** @description The page of a `pageview` step; null for an `event` step. */
            path: components["schemas"]["GoalPath"] | null;
            /** @description The custom event of an `event` step; null for a `pageview` step. */
            event_name: components["schemas"]["GoalEventName"] | null;
        };
        /** @description A funnel of a site. */
        Funnel: {
            id: components["schemas"]["Id"];
            name: components["schemas"]["FunnelName"];
            steps: components["schemas"]["FunnelStep"][];
            created_at: components["schemas"]["Timestamp"];
        };
        FunnelList: {
            data: components["schemas"]["Funnel"][];
        };
        StatsFunnel: {
            site_id: components["schemas"]["Id"];
            environment: components["schemas"]["EnvironmentName"];
            range: components["schemas"]["ResolvedRange"];
            funnel_id: components["schemas"]["Id"];
            name: components["schemas"]["FunnelName"];
            steps: components["schemas"]["FunnelStepResult"][];
        };
        /** @description The visits at one step of a funnel in the range. */
        FunnelStepResult: {
            type: components["schemas"]["FunnelStepType"];
            /** @description The page of a `pageview` step; null for an `event` step. */
            path: components["schemas"]["GoalPath"] | null;
            /** @description The custom event of an `event` step; null for a `pageview` step. */
            event_name: components["schemas"]["GoalEventName"] | null;
            /**
             * Format: int64
             * @description Visits that reached the step.
             */
            visits: number;
            /** @description Visits ÷ the visits of the first step, from 0 to 1, rounded to three decimal places; null when the first step has none. */
            conversion_rate: number | null;
            /**
             * Format: int64
             * @description Visits of the step before that did not reach this one; 0 for the first step.
             */
            drop_off: number;
            /** @description Drop-off ÷ the visits of the step before, rounded to three decimal places; null for the first step and when the step before has none. */
            drop_off_rate: number | null;
        };
        /**
         * Format: date
         * @description The day of the annotation, a date in the site's timezone, from 2000-01-01 to 2099-12-31.
         * @example 2026-12-09
         */
        AnnotationDate: string;
        /**
         * @description 1 to 120 characters, not only spaces; leading and trailing spaces are removed.
         * @example Released the new pricing page
         */
        AnnotationText: string;
        /** @description A note on one day of a site's charts. */
        Annotation: {
            id: components["schemas"]["Id"];
            date: components["schemas"]["AnnotationDate"];
            text: components["schemas"]["AnnotationText"];
            /** @description Whether the caller may change and delete the annotation. */
            editable: boolean;
            created_at: components["schemas"]["Timestamp"];
        };
        AnnotationCreate: {
            date: components["schemas"]["AnnotationDate"];
            text: components["schemas"]["AnnotationText"];
        };
        /** @description At least one of `date` and `text`. */
        AnnotationUpdate: {
            date?: components["schemas"]["AnnotationDate"];
            text?: components["schemas"]["AnnotationText"];
        };
        AnnotationList: {
            data: components["schemas"]["Annotation"][];
        };
        /**
         * @description 1 to 60 characters, not only spaces; leading and trailing spaces are removed.
         * @example Visitors by country
         */
        ReportName: string;
        /**
         * @description What a report shows: `totals`, metrics over the range (like `getStatsAggregate`);
         *     `timeseries`, metrics per day or hour (like `getStatsTimeseries`); or `breakdown`, the
         *     top values of a dimension (like `getStatsBreakdown`).
         * @enum {string}
         */
        ReportType: "totals" | "timeseries" | "breakdown";
        /**
         * @description How a report is drawn: `totals` allow `number` and `table`; `timeseries` allow `line`,
         *     `bar` and `table`; `breakdown` allow `bar` and `table`.
         * @enum {string}
         */
        ReportChart: "number" | "line" | "bar" | "table";
        /**
         * @description The date range rule, resolved on the day the report is run: a preset such as `30d`, or
         *     `custom` with fixed dates, which must lie in the site's retention period.
         */
        ReportRange: {
            preset: components["schemas"]["RangePreset"];
            /**
             * Format: date
             * @description First local date; required with `custom` and allowed only with it.
             */
            from?: string;
            /**
             * Format: date
             * @description Last local date, not before `from`; required with `custom` and allowed only with it.
             */
            to?: string;
        };
        /**
         * @description What a custom report shows. Every member is checked against an allow-list for the type:
         *
         *     | `type` | `metrics` | `dimension` | `interval` | `limit` | `chart` |
         *     | --- | --- | --- | --- | --- | --- |
         *     | `totals` | any `AggregateMetric` | not allowed | not allowed | not allowed | `number`, `table` |
         *     | `timeseries` | any `TimeseriesMetric` | not allowed | `day` (default) or `hour` | not allowed | `line`, `bar`, `table` |
         *     | `breakdown` | `visitors`, `pageviews` | required | not allowed | 1 to 100, default 10 | `bar`, `table` |
         *
         *     `interval: hour` needs a range of at most 7 days: `today`, `yesterday`, `7d`, or a
         *     `custom` range that short. `filters` are the Stats API `filter` values, checked like them.
         *     `environment` must be one of the site's; it defaults to `production`. In responses the
         *     defaults are filled in.
         */
        ReportDefinition: {
            type: components["schemas"]["ReportType"];
            dimension?: components["schemas"]["Dimension"];
            /** @enum {string} */
            interval?: "day" | "hour";
            metrics: components["schemas"]["AggregateMetric"][];
            /** @description The Stats API `filter` values, `dimension:operator:value`, all of which must match. */
            filters?: string[];
            range: components["schemas"]["ReportRange"];
            environment?: components["schemas"]["EnvironmentName"];
            limit?: number;
            chart: components["schemas"]["ReportChart"];
        };
        ReportInput: {
            name: components["schemas"]["ReportName"];
            definition: components["schemas"]["ReportDefinition"];
        };
        /** @description A custom report of a site. */
        Report: {
            id: components["schemas"]["Id"];
            name: components["schemas"]["ReportName"];
            definition: components["schemas"]["ReportDefinition"];
            /** @description Whether the caller may change and delete the report. */
            editable: boolean;
            created_at: components["schemas"]["Timestamp"];
            updated_at: components["schemas"]["Timestamp"];
        };
        ReportList: {
            data: components["schemas"]["Report"][];
        };
        /**
         * @description A report's numbers: exactly one of `aggregate` (type `totals`), `timeseries` (type
         *     `timeseries`) and `breakdown` (type `breakdown`), each as the matching Stats API
         *     operation returns it.
         */
        ReportResults: {
            /** @description The saved report; absent in a preview. */
            report_id?: components["schemas"]["Id"];
            /** @description The saved report's name; absent in a preview. */
            name?: components["schemas"]["ReportName"];
            definition: components["schemas"]["ReportDefinition"];
            aggregate?: components["schemas"]["StatsAggregate"];
            timeseries?: components["schemas"]["StatsTimeseries"];
            breakdown?: components["schemas"]["StatsBreakdown"];
        };
        /**
         * @description 1 to 60 characters, not only spaces; leading and trailing spaces are removed.
         * @example German docs readers
         */
        SegmentName: string;
        /** @description A saved filter combination of a site. */
        Segment: {
            id: components["schemas"]["Id"];
            name: components["schemas"]["SegmentName"];
            filters: components["schemas"]["SegmentFilters"];
            /** @description Whether the caller may delete the segment. */
            deletable: boolean;
            created_at: components["schemas"]["Timestamp"];
        };
        /**
         * @description The Stats API `filter` values, `dimension:operator:value`, all of which must match.
         * @example [
         *       "country:is:DE",
         *       "page:contains:/docs"
         *     ]
         */
        SegmentFilters: string[];
        SegmentCreate: {
            name: components["schemas"]["SegmentName"];
            filters: components["schemas"]["SegmentFilters"];
        };
        SegmentList: {
            data: components["schemas"]["Segment"][];
        };
        /** @description A website or app that sends events. */
        Site: {
            id: components["schemas"]["Id"];
            organization_id: components["schemas"]["Id"];
            name: components["schemas"]["SiteName"];
            timezone: components["schemas"]["Timezone"];
            reporting_currency: components["schemas"]["ReportingCurrency"];
            personal_data_guard: components["schemas"]["PersonalDataGuard"];
            retention_months: components["schemas"]["RetentionMonths"];
            /** @description The allowed hostnames, sorted. Change them with the Hostnames endpoints. */
            hostnames: components["schemas"]["HostnameValue"][];
            /** @description The names of the site's environments, sorted; `production` is always one of them. Add one with `createEnvironment`; read one environment's data with the `environment` parameter of the stats endpoints. */
            readonly environments: components["schemas"]["EnvironmentName"][];
            created_at: components["schemas"]["Timestamp"];
            updated_at: components["schemas"]["Timestamp"];
        };
        SitePage: {
            data: components["schemas"]["Site"][];
            next_cursor: components["schemas"]["NextCursor"];
        };
        SiteCreate: {
            name: components["schemas"]["SiteName"];
            timezone: components["schemas"]["Timezone"];
            /** @description The currency revenue is reported in; `EUR` when left out. */
            reporting_currency?: components["schemas"]["ReportingCurrency"];
            /** @description Between 1 and 20 hostnames, none of them used by another site of the organization. */
            hostnames: components["schemas"]["HostnameValue"][];
        };
        /** @description The members to change; at least one. */
        SiteUpdate: {
            name?: components["schemas"]["SiteName"];
            timezone?: components["schemas"]["Timezone"];
            reporting_currency?: components["schemas"]["ReportingCurrency"];
            personal_data_guard?: components["schemas"]["PersonalDataGuard"];
            retention_months?: components["schemas"]["RetentionMonths"];
        };
        /**
         * Format: int32
         * @description How many months of the site's data are kept: 1, 3, 6, 12 or 24 (the default). Reports and
         *     the Stats API never return older data. Lowering it hides older data at once, and the daily
         *     retention job deletes it from every table (raw events, sessions and rollups) at its next
         *     run; raising it keeps only the data that still exists. Aggregated usage records are kept
         *     regardless, for invoices.
         * @example 24
         * @enum {integer}
         */
        RetentionMonths: 1 | 3 | 6 | 12 | 24;
        /**
         * @description What ingest does with an event whose string property values look like personal data:
         *     an email address, a phone number in international or grouped form, a payment card number
         *     (Luhn check), an IBAN (checksum) or an IPv4 address. `warn` (the default) stores the event,
         *     marks it warned and reports `personal_data_suspected` for each such property; `block`
         *     rejects it with `personal_data_blocked`. Responses and diagnostics never contain the value.
         * @example warn
         * @enum {string}
         */
        PersonalDataGuard: "warn" | "block";
        /**
         * @description A tab of Reports, as a scheduled email (ARCHITECTURE.md A18).
         * @enum {string}
         */
        StandardReport: "overview" | "acquisition" | "engagement" | "locations" | "conversions";
        /** @description Exactly one of `standard_report` and `report_id`. */
        ReportScheduleInput: {
            standard_report?: components["schemas"]["StandardReport"] | null;
            /** @description A custom report of the site. */
            report_id?: components["schemas"]["Id"] | null;
            frequency: components["schemas"]["ExportFrequency"];
            recipients: string[];
        };
        ReportRecipient: {
            /** Format: email */
            email: string;
            /**
             * @description `active`: gets the emails (a member of the organization, or a confirmed address).
             *     `pending`: was sent a confirmation email and gets nothing until confirming.
             *     `unsubscribed`: stopped the emails with an email's link.
             * @enum {string}
             */
            status: "active" | "pending" | "unsubscribed";
        };
        /** @description A scheduled email report of a site. */
        ReportSchedule: {
            id: components["schemas"]["Id"];
            site_id: components["schemas"]["Id"];
            standard_report: components["schemas"]["StandardReport"] | null;
            report_id: components["schemas"]["Id"] | null;
            /** @description The custom report's name, or the tab's name. */
            report_name: string;
            frequency: components["schemas"]["ExportFrequency"];
            recipients: components["schemas"]["ReportRecipient"][];
            /**
             * Format: date-time
             * @description When the next email is sent.
             */
            next_run_at: string;
            /**
             * Format: date-time
             * @description When the last email was sent, or null before the first.
             */
            last_sent_at: string | null;
            created_at: components["schemas"]["Timestamp"];
            updated_at: components["schemas"]["Timestamp"];
        };
        ReportScheduleList: {
            data: components["schemas"]["ReportSchedule"][];
        };
        ReportEmailToken: {
            /** @description The token of the email's link. */
            token: string;
        };
        /** @description What the address gets, after confirming or unsubscribing. */
        ReportEmailSubscription: {
            /** Format: email */
            email: string;
            site_name: string;
            report_name: string;
            frequency: components["schemas"]["ExportFrequency"];
            /** @enum {string} */
            status: "active" | "unsubscribed";
        };
        /**
         * @description A view of a shared link: `traffic` (totals and the traffic chart), `sources`, `pages`,
         *     `locations`, `devices` or `goals`.
         * @enum {string}
         */
        SharedSection: "traffic" | "sources" | "pages" | "locations" | "devices" | "goals";
        SharedSections: components["schemas"]["SharedSection"][];
        SharedLinkInput: {
            /** @description What the link is for, shown only to the site's admins and owners. */
            name: string;
            sections: components["schemas"]["SharedSections"];
            /** @description A password the link asks for, or null for none. */
            password?: string | null;
            /**
             * Format: date-time
             * @description When the link stops working, at most one year ahead; null for never.
             */
            expires_at?: string | null;
        };
        SharedLink: {
            id: components["schemas"]["Id"];
            site_id: components["schemas"]["Id"];
            name: string;
            sections: components["schemas"]["SharedSections"];
            password_protected: boolean;
            /** Format: date-time */
            expires_at: string | null;
            created_at: components["schemas"]["Timestamp"];
            /**
             * Format: date-time
             * @description When the link's numbers were last shown, to the minute; null for never.
             */
            last_viewed_at: string | null;
        };
        SharedLinkCreated: {
            link: components["schemas"]["SharedLink"];
            /** @description The link's token, shown only in this answer. The link is the web app's `/share/{token}`. */
            token: string;
        };
        SharedLinkList: {
            data: components["schemas"]["SharedLink"][];
        };
        SharedDashboardToken: {
            /** @description The token of the shared link. */
            token: string;
        };
        /**
         * @description The ranges a shared link offers.
         * @default 30d
         * @enum {string}
         */
        SharedRange: "today" | "yesterday" | "7d" | "30d" | "90d" | "month" | "last_month";
        SharedDashboardInfo: {
            site_name: string;
            sections: components["schemas"]["SharedSections"];
            password_required: boolean;
            /** Format: date-time */
            expires_at: string | null;
        };
        SharedDashboardRequest: {
            /** @description The token of the shared link. */
            token: string;
            range?: components["schemas"]["SharedRange"];
            /** @description The link's password, for a link that has one and no grant yet. */
            password?: string | null;
            /** @description The grant of an earlier answer, instead of the password. */
            grant?: string | null;
        };
        SharedDashboard: {
            site_name: string;
            sections: components["schemas"]["SharedSections"];
            range: components["schemas"]["ResolvedRange"];
            /** @description For a link with a password, what to send instead of it for 12 hours; else null. */
            grant: string | null;
            /** Format: date-time */
            grant_expires_at: string | null;
            /** @description With `traffic`, the totals with the previous period, where the site has data for it; else null. */
            aggregate: components["schemas"]["StatsAggregate"] | null;
            /** @description With `traffic`, visitors and pageviews over time; else null. */
            timeseries: components["schemas"]["StatsTimeseries"] | null;
            /** @description The breakdowns of `sources`, `pages`, `locations` and `devices`, in that order. */
            breakdowns: components["schemas"]["StatsBreakdown"][];
            /** @description With `goals`, the goals' conversions; else null. */
            conversions: components["schemas"]["StatsConversions"] | null;
        };
        /**
         * @description The currency a site's revenue is reported in (ISO 4217): the euro or one of the
         *     currencies of the European Central Bank's euro reference rates, which revenue is
         *     converted with.
         * @example EUR
         * @enum {string}
         */
        ReportingCurrency: "EUR" | "AUD" | "BRL" | "CAD" | "CHF" | "CNY" | "CZK" | "DKK" | "GBP" | "HKD" | "HUF" | "IDR" | "ILS" | "INR" | "ISK" | "JPY" | "KRW" | "MXN" | "MYR" | "NOK" | "NZD" | "PHP" | "PLN" | "RON" | "SEK" | "SGD" | "THB" | "TRY" | "USD" | "ZAR";
        /**
         * @description Name of an environment of a site. Every site has `production`; others are added per site.
         * @example production
         */
        EnvironmentName: string;
        EnvironmentCreate: {
            name: components["schemas"]["EnvironmentName"];
        };
        /**
         * @description How events of an environment are checked against the site's event schemas: `off` (not checked), `warn` (stored and marked warned) or `enforce` (rejected). See `updateEnvironment`.
         * @enum {string}
         */
        ValidationMode: "off" | "warn" | "enforce";
        Environment: {
            name: components["schemas"]["EnvironmentName"];
            validation_mode: components["schemas"]["ValidationMode"];
            created_at: components["schemas"]["Timestamp"];
        };
        EnvironmentList: {
            data: components["schemas"]["Environment"][];
        };
        EnvironmentUpdate: {
            validation_mode: components["schemas"]["ValidationMode"];
        };
        /**
         * @description A public tracking key. It identifies the site and environment; it is not a secret.
         * @example om_pk_7Hq2Lx9RtV4mNc8Ws3Jd
         */
        TrackingKeyValue: string;
        TrackingKey: {
            environment: components["schemas"]["EnvironmentName"];
            key: components["schemas"]["TrackingKeyValue"];
            created_at: components["schemas"]["Timestamp"];
            /** @description The key this one replaced, while it still works after a rotation; otherwise null. */
            previous_key: null | {
                key: components["schemas"]["TrackingKeyValue"];
                /** @description When the previous key stops working. */
                expires_at: components["schemas"]["Timestamp"];
            };
        };
        TrackingKeyList: {
            data: components["schemas"]["TrackingKey"][];
        };
        /**
         * @description What a key may do. `events:write` sends events to `POST /t/v1/events`; `stats:read`
         *     reads the statistics of the organization's sites; `schemas:read` reads their event
         *     schemas (the openmetrics CLI's `validate` and `pull-types`).
         * @enum {string}
         */
        ApiKeyScope: "events:write" | "stats:read" | "schemas:read";
        ApiKey: {
            id: components["schemas"]["Id"];
            /** @description What the key is for, as its creator named it. */
            name: string;
            /** @description The first 14 characters of the secret, which identify the key. */
            prefix: string;
            scopes: components["schemas"]["ApiKeyScope"][];
            created_at: components["schemas"]["Timestamp"];
            /**
             * Format: date-time
             * @description When the key was last accepted, to the minute, or null if never.
             */
            last_used_at: string | null;
            /**
             * Format: date-time
             * @description When the previous secret stops working after a rotation, or null if it no longer works.
             */
            previous_key_expires_at: string | null;
        };
        /** @description Read-only access of Open Metrics staff to analytics, given by an owner. */
        SupportGrant: {
            id: components["schemas"]["Id"];
            /**
             * Format: uuid
             * @description The site staff may see; null for every site of the organization.
             */
            site_id: string | null;
            /** @description Why access was granted, for example a ticket number. */
            note: string | null;
            /**
             * Format: uuid
             * @description The owner who granted it; null once their account is deleted.
             */
            granted_by: string | null;
            created_at: components["schemas"]["Timestamp"];
            /**
             * Format: date-time
             * @description When the grant ends by itself.
             */
            expires_at: string;
            /**
             * Format: date-time
             * @description When an owner ended it early; null if not revoked.
             */
            revoked_at: string | null;
            /** @description Whether staff may see data through it now. */
            in_force: boolean;
            /** @description How often staff viewed data through it. */
            views: number;
            /**
             * Format: date-time
             * @description When staff last viewed data through it; null if never.
             */
            last_viewed_at: string | null;
        };
        SupportGrantList: {
            data: components["schemas"]["SupportGrant"][];
        };
        SupportGrantCreate: {
            /**
             * Format: uuid
             * @description A site of the organization; null for every site.
             */
            site_id: string | null;
            /** @description How long the grant lasts, from 1 hour to 168 hours (seven days). */
            hours: number;
            /** @description Why access is granted, for example a ticket number; shown to staff. */
            note?: string | null;
        };
        /** @description Event collection stopped by staff for abuse. */
        Suspension: {
            id: components["schemas"]["Id"];
            /**
             * Format: uuid
             * @description The suspended site; null when every site of the organization is suspended.
             */
            site_id: string | null;
            /** @description What staff told the owners, and what to do. */
            notice: string;
            created_at: components["schemas"]["Timestamp"];
            /**
             * Format: date-time
             * @description When collection resumed; null while in force.
             */
            lifted_at: string | null;
            in_force: boolean;
        };
        SuspensionList: {
            data: components["schemas"]["Suspension"][];
        };
        ApiKeyList: {
            data: components["schemas"]["ApiKey"][];
        };
        ApiKeyCreate: {
            /** @description What the key is for; leading and trailing spaces are removed. */
            name: string;
            scopes: components["schemas"]["ApiKeyScope"][];
        };
        /** @description A member of an organization. */
        Member: {
            user_id: components["schemas"]["Id"];
            /** Format: email */
            email: string;
            /** @description The name from the identity provider, or null if it has none. */
            display_name: string | null;
            role: components["schemas"]["Role"];
            joined_at: components["schemas"]["Timestamp"];
        };
        MemberList: {
            data: components["schemas"]["Member"][];
        };
        MemberUpdate: {
            role: components["schemas"]["Role"];
        };
        /** @description An open invitation to an organization. */
        Invitation: {
            id: components["schemas"]["Id"];
            /**
             * Format: email
             * @description The address the invitation was sent to, lowercased.
             */
            email: string;
            role: components["schemas"]["Role"];
            /** @description The name or, without one, the email of the member who invited or last resent it; null if their account was deleted. */
            invited_by: string | null;
            /**
             * @description `pending` until `expires_at`, then `expired`; resending makes it pending again.
             * @enum {string}
             */
            status: "pending" | "expired";
            expires_at: components["schemas"]["Timestamp"];
            created_at: components["schemas"]["Timestamp"];
        };
        InvitationList: {
            data: components["schemas"]["Invitation"][];
        };
        InvitationCreate: {
            /**
             * Format: email
             * @description The address to invite; stored lowercased, without surrounding spaces.
             */
            email: string;
            role: components["schemas"]["Role"];
        };
        InvitationToken: {
            /** @description The token from the invitation link. */
            token: string;
        };
        /** @description What an invitation link offers. */
        InvitationPreview: {
            organization_name: string;
            role: components["schemas"]["Role"];
            /**
             * Format: email
             * @description The address the invitation was sent to; only a user with this verified address can accept it.
             */
            email: string;
            /** @description The name or email of the member who invited, or null if their account was deleted. */
            invited_by: string | null;
            expires_at: components["schemas"]["Timestamp"];
        };
        ApiKeySecret: {
            api_key: components["schemas"]["ApiKey"];
            /** @description The key's secret, shown only in this response. Send it as `Authorization: Bearer <secret>`. */
            secret: string;
        };
        ApiKeyRotate: {
            /**
             * @description Hours the previous secret keeps working, from 0 (refused at once) to 168 (7 days).
             * @default 24
             */
            previous_key_grace_hours: number;
        };
        TrackingKeyRotate: {
            /**
             * @description Hours the previous key keeps working, from 0 (disabled at once) to 168 (7 days).
             * @default 24
             */
            previous_key_grace_hours: number;
        };
        Installation: {
            /** @enum {string} */
            status: "waiting_for_events" | "receiving" | "no_recent_events";
            /**
             * Format: date-time
             * @description When the first event was accepted, or null.
             */
            first_event_at: string | null;
            /**
             * Format: date-time
             * @description When the most recent event was accepted, or null.
             */
            last_event_at: string | null;
            /**
             * Format: int64
             * @description Events accepted in the last 24 hours, bots excluded.
             */
            events_last_24_hours: number;
            checked_at: components["schemas"]["Timestamp"];
        };
        /** @description The user's own settings to change; members left out stay as they are. */
        UserUpdate: {
            /**
             * @description The language of the dashboard and of emails to the user. The app has English and German.
             * @enum {string}
             */
            locale?: "en" | "de";
        };
        /**
         * @description A request to delete data, processed in the background (docs/ARCHITECTURE.md, section
         *     9.2). Statuses: `requested`, `scheduled`, `running`, `verifying`, then `completed`;
         *     or `failed` (retried, then handled by the operator) or `cancelled`.
         */
        DeletionRequest: {
            id: components["schemas"]["Id"];
            /**
             * @description What is deleted: an `account`, an `organization` (after its sites), a `site` with all
             *     its data, or part of a site's `data` (the events that match `criteria`).
             * @enum {string}
             */
            scope: "account" | "organization" | "site" | "data";
            /**
             * Format: uuid
             * @description The site whose data is deleted; null for an account or organization deletion.
             */
            site_id: string | null;
            /** @description What a `data` deletion deletes; null for the other scopes. */
            criteria: components["schemas"]["DeletionCriteria"] | null;
            /** @enum {string} */
            status: "requested" | "scheduled" | "running" | "verifying" | "completed" | "failed" | "cancelled";
            requested_at: components["schemas"]["Timestamp"];
            /** @description The promised deadline for deletion from live systems, 7 days after `requested_at`. */
            delete_by: components["schemas"]["Timestamp"];
            /**
             * Format: date-time
             * @description When deletion from live systems was verified, or null.
             */
            completed_at: string | null;
        };
        /**
         * @description Which of a site's events a data deletion deletes: those that match every given
         *     criterion. At least one is required.
         */
        DeletionCriteria: {
            environment?: components["schemas"]["EnvironmentName"];
            /**
             * Format: date
             * @description The first local date to delete, in the site's timezone. Without it, from the first event.
             */
            from?: string;
            /**
             * Format: date
             * @description The last local date to delete, in the site's timezone, on or after `from`. Without it, up to the request.
             */
            to?: string;
            event_name?: components["schemas"]["EventSchemaEventName"];
            property?: components["schemas"]["DeletionPropertyCriterion"];
        };
        /** @description Events whose custom property at `path` has this value. */
        DeletionPropertyCriterion: {
            path: components["schemas"]["PropertyPath"];
            /**
             * @description The value as text. Shown until the backup retention period has passed after the
             *     deletion completed; null afterwards, because it may be personal data.
             */
            value: string | null;
        };
        DeletionRequestPage: {
            data: components["schemas"]["DeletionRequest"][];
            next_cursor: components["schemas"]["NextCursor"];
        };
        /** @description What to export. */
        ExportCreate: {
            dataset: components["schemas"]["ExportDataset"];
            format: components["schemas"]["ExportFormat"];
            /** @description Only this environment. Without it, every environment, with an `environment` column. */
            environment?: components["schemas"]["EnvironmentName"];
            /**
             * Format: date
             * @description The first local date, in the site's timezone.
             */
            from: string;
            /**
             * Format: date
             * @description The last local date, on or after `from` and not after today in the site's timezone.
             */
            to: string;
        };
        /**
         * @description `events`: the raw events. `sessions`: the sessions of the closed days.
         * @enum {string}
         */
        ExportDataset: "events" | "sessions";
        /**
         * @description `csv`: comma-separated values with a header row, UTF-8. `parquet`: Apache Parquet.
         * @enum {string}
         */
        ExportFormat: "csv" | "parquet";
        Export: {
            id: components["schemas"]["Id"];
            site_id: components["schemas"]["Id"];
            dataset: components["schemas"]["ExportDataset"];
            format: components["schemas"]["ExportFormat"];
            /** @description The environment, or null for every environment. */
            environment: string | null;
            /** Format: date */
            from: string;
            /** Format: date */
            to: string;
            /** @enum {string} */
            status: "queued" | "running" | "succeeded" | "failed" | "cancelled" | "expired";
            /**
             * @description Why it failed: `too_large` (more than 50 million rows) or `internal`. Null otherwise.
             * @enum {string|null}
             */
            error: "too_large" | "internal" | null;
            /**
             * Format: int64
             * @description Rows in the file, once it has succeeded.
             */
            rows: number | null;
            /**
             * Format: int64
             * @description Size of the file, once it has succeeded.
             */
            size_bytes: number | null;
            /** Format: date-time */
            requested_at: string;
            /**
             * Format: date-time
             * @description When it succeeded, failed or was cancelled.
             */
            finished_at: string | null;
            /**
             * Format: date-time
             * @description When the file is deleted (succeeded exports).
             */
            expires_at: string | null;
            /**
             * Format: uri
             * @description A link that downloads the file without signing in, until `download_expires_at`.
             *     Only for succeeded exports whose file still exists. Do not share it.
             */
            download_url: string | null;
            /** Format: date-time */
            download_expires_at: string | null;
            /** @description The schedule that created the export, or null for one created through the API. */
            schedule_id: components["schemas"]["Id"] | null;
        };
        ExportPage: {
            data: components["schemas"]["Export"][];
            next_cursor: components["schemas"]["NextCursor"];
        };
        /** @description One action, as it took effect. */
        AuditRecord: {
            id: components["schemas"]["Id"];
            occurred_at: components["schemas"]["Timestamp"];
            actor: components["schemas"]["AuditActor"];
            /** @description Dotted and in the past tense, for example `site.retention_changed` or `export.link_issued`. */
            action: string;
            target: components["schemas"]["AuditTarget"];
            /** @description What changed, as text values, for example `{"from": "24", "to": "6"}`. */
            details: {
                [key: string]: string;
            };
            /** @description The `X-Request-Id` of the request that took the action; null for background jobs. */
            request_id: string | null;
        };
        /** @description Who took the action. */
        AuditActor: {
            /**
             * @description `user`, `staff` (support, with the organization's consent) or `system` (a background job).
             * @enum {string}
             */
            type: "user" | "staff" | "system";
            /**
             * Format: uuid
             * @description The user or staff member; null for the system.
             */
            id: string | null;
            /** @description The user's display name or email; null for the system, staff and deleted accounts. */
            name: string | null;
        };
        /** @description The resource acted on. */
        AuditTarget: {
            /** @description The kind of resource, for example `site`, `export`, `api_key` or `deletion_request`. */
            type: string;
            /**
             * Format: uuid
             * @description The resource; null when the action concerns the kind of resource as a whole.
             */
            id: string | null;
        };
        AuditRecordPage: {
            data: components["schemas"]["AuditRecord"][];
            next_cursor: components["schemas"]["NextCursor"];
        };
        /** @description The file to import. */
        ImportCreate: {
            source: components["schemas"]["ImportSource"];
            /** @description The environment the events go into; `production` without it. */
            environment?: components["schemas"]["EnvironmentName"];
            /** @description The file's name, shown in the list. */
            file_name: string;
            /**
             * Format: int64
             * @description The file's exact size; the upload must have it.
             */
            size_bytes: number;
        };
        /**
         * @description `ga4`: a Google Analytics 4 BigQuery export as JSON lines. `csv`: the documented CSV format.
         * @enum {string}
         */
        ImportSource: "ga4" | "csv";
        /** @description Why one row cannot be imported. */
        ImportRowError: {
            /**
             * Format: int64
             * @description The row's number in the file, counting from 1; a CSV file's header row is not counted.
             */
            row: number;
            /** @description The column or JSON member at fault, or null for the row as a whole. */
            field: string | null;
            message: string;
        };
        Import: {
            id: components["schemas"]["Id"];
            site_id: components["schemas"]["Id"];
            source: components["schemas"]["ImportSource"];
            environment: string;
            file_name: string;
            /** Format: int64 */
            size_bytes: number;
            /** @enum {string} */
            status: "awaiting_upload" | "queued" | "running" | "succeeded" | "failed" | "cancelled";
            /**
             * @description Why it failed (see `getImport`); null otherwise.
             * @enum {string|null}
             */
            error: "file_missing" | "too_large" | "unreadable" | "too_many_rows" | "invalid_rows" | "internal" | null;
            /** @description A sentence on the error, for people. */
            error_detail: string | null;
            /**
             * Format: int64
             * @description Rows read from the file, once it has been read.
             */
            rows: number | null;
            /**
             * Format: int64
             * @description Events added to the site, once it has succeeded. GA4 events that have no counterpart (such as `session_start`) are skipped.
             */
            imported_rows: number | null;
            /** @description The first 100 rows that cannot be imported. */
            row_errors: components["schemas"]["ImportRowError"][];
            /**
             * Format: int64
             * @description All rows that cannot be imported.
             */
            row_error_count: number;
            /**
             * Format: date
             * @description The first local date of the imported events, once it has succeeded.
             */
            first_date: string | null;
            /**
             * Format: date
             * @description The last local date of the imported events, once it has succeeded.
             */
            last_date: string | null;
            /**
             * Format: uri
             * @description Where to upload the file with one `PUT` of exactly `size_bytes` bytes, while the
             *     import is awaiting its upload. Do not share it.
             */
            upload_url: string | null;
            /** Format: date-time */
            upload_expires_at: string | null;
            /** Format: date-time */
            created_at: string;
            /**
             * Format: date-time
             * @description When it succeeded, failed or was cancelled.
             */
            finished_at: string | null;
        };
        ImportPage: {
            data: components["schemas"]["Import"][];
            next_cursor: components["schemas"]["NextCursor"];
        };
        /** @description What to export, and how often. */
        ExportScheduleCreate: {
            dataset: components["schemas"]["ExportDataset"];
            format: components["schemas"]["ExportFormat"];
            /** @description Only this environment. Without it, every environment. */
            environment?: components["schemas"]["EnvironmentName"];
            frequency: components["schemas"]["ExportFrequency"];
        };
        /**
         * @description `daily`: the previous day. `weekly`: the previous Monday to Sunday. `monthly`: the previous calendar month.
         * @enum {string}
         */
        ExportFrequency: "daily" | "weekly" | "monthly";
        ExportSchedule: {
            id: components["schemas"]["Id"];
            site_id: components["schemas"]["Id"];
            dataset: components["schemas"]["ExportDataset"];
            format: components["schemas"]["ExportFormat"];
            /** @description The environment, or null for every environment. */
            environment: string | null;
            frequency: components["schemas"]["ExportFrequency"];
            /**
             * Format: date-time
             * @description When the next export is created.
             */
            next_run_at: string;
            /** @description The export the last run created, or null before the first run. */
            last_export_id: components["schemas"]["Id"] | null;
            /** Format: date-time */
            created_at: string;
        };
        ExportScheduleList: {
            data: components["schemas"]["ExportSchedule"][];
        };
        /**
         * @description A metric of docs/metrics.md that can be totalled over a range.
         * @enum {string}
         */
        AggregateMetric: "pageviews" | "visitors" | "average_daily_visitors" | "custom_events" | "visits" | "bounce_rate" | "visit_duration" | "views_per_visit";
        /**
         * @description A metric of docs/metrics.md that can be shown per day or hour.
         * @enum {string}
         */
        TimeseriesMetric: "pageviews" | "visitors" | "custom_events" | "visits" | "bounce_rate";
        /**
         * @default 30d
         * @enum {string}
         */
        RangePreset: "today" | "yesterday" | "7d" | "30d" | "90d" | "month" | "last_month" | "custom";
        /**
         * @description A dimension of the breakdown; the values are explained on `getStatsBreakdown`.
         * @enum {string}
         */
        Dimension: "page" | "referrer" | "source" | "channel" | "medium" | "campaign" | "term" | "content" | "country" | "region" | "city" | "device" | "browser" | "os";
        /** @description The range the numbers are for, as resolved by the server. */
        ResolvedRange: {
            preset: components["schemas"]["RangePreset"];
            /**
             * Format: date
             * @description First local date.
             */
            from: string;
            /**
             * Format: date
             * @description Last local date, included.
             */
            to: string;
            /** @description The site's timezone used to resolve the dates. */
            timezone: components["schemas"]["Timezone"];
            /** @description Number of local dates in the range. Average daily visitors divides by this. */
            days: number;
        };
        StatsAggregate: {
            site_id: components["schemas"]["Id"];
            environment: components["schemas"]["EnvironmentName"];
            range: components["schemas"]["ResolvedRange"];
            results: components["schemas"]["AggregateResults"];
            /** @description The comparison range's numbers; present only with `compare`. */
            comparison?: {
                range: components["schemas"]["ResolvedRange"];
                results: components["schemas"]["AggregateResults"];
            };
        };
        /** @description One entry per requested metric. */
        AggregateResults: {
            pageviews?: components["schemas"]["CountResult"];
            visitors?: components["schemas"]["CountResult"];
            /** @description Visitors divided by the number of local dates, rounded to one decimal place. */
            average_daily_visitors?: {
                value: number;
            };
            custom_events?: components["schemas"]["CountResult"];
            visits?: components["schemas"]["CountResult"];
            /**
             * @description The share of visits whose only event is one pageview, from 0 to 1, rounded to three
             *     decimal places. Null without visits.
             */
            bounce_rate?: {
                value: number | null;
            };
            /**
             * @description The average duration of the visits with more than one event, in seconds, rounded to
             *     the second. Single-event visits are left out. Null without such visits.
             */
            visit_duration?: {
                value: number | null;
            };
            /** @description Pageviews in visits divided by visits, rounded to two decimal places. Null without visits. */
            views_per_visit?: {
                value: number | null;
            };
        };
        CountResult: {
            /** Format: int64 */
            value: number;
        };
        StatsTimeseries: {
            site_id: components["schemas"]["Id"];
            environment: components["schemas"]["EnvironmentName"];
            range: components["schemas"]["ResolvedRange"];
            /** @enum {string} */
            interval: "day" | "hour";
            points: components["schemas"]["TimeseriesPoint"][];
            /** @description The comparison range's points, oldest first; present only with `compare`. */
            comparison?: {
                range: components["schemas"]["ResolvedRange"];
                points: components["schemas"]["TimeseriesPoint"][];
            };
        };
        /** @description One day or hour. Only the requested metrics are present. */
        TimeseriesPoint: {
            /**
             * Format: date-time
             * @description Start of the interval in the site's local time, with its UTC offset.
             */
            start: string;
            /** Format: int64 */
            pageviews?: number;
            /** Format: int64 */
            visitors?: number;
            /** Format: int64 */
            custom_events?: number;
            /** Format: int64 */
            visits?: number;
            /**
             * @description The share of the interval's visits whose only event is one pageview, from 0 to 1,
             *     rounded to three decimal places. Absent for an interval without visits.
             */
            bounce_rate?: number;
        };
        StatsBreakdown: {
            site_id: components["schemas"]["Id"];
            environment: components["schemas"]["EnvironmentName"];
            range: components["schemas"]["ResolvedRange"];
            dimension: components["schemas"]["Dimension"];
            /**
             * @description Present and `true` when the site no longer stores this dimension (`region` or `city`,
             *     by its location precision); the rows then hold only events stored before the change.
             */
            not_collected?: boolean;
            rows: components["schemas"]["BreakdownRow"][];
            next_cursor: components["schemas"]["NextCursor"];
        };
        BreakdownRow: {
            /** @description The dimension value, or null for none or unknown (see `getStatsBreakdown`). */
            value: string | null;
            /** Format: int64 */
            visitors: number;
            /** Format: int64 */
            pageviews: number;
            /**
             * Format: int64
             * @description With `count=visits`, the visits that started with this value; absent otherwise.
             */
            visits?: number;
        };
        StatsEvents: {
            site_id: components["schemas"]["Id"];
            environment: components["schemas"]["EnvironmentName"];
            range: components["schemas"]["ResolvedRange"];
            rows: components["schemas"]["EventRow"][];
            next_cursor: components["schemas"]["NextCursor"];
        };
        EventRow: {
            /** @description The event name, as sent by the tracker or SDK (tracking protocol, `name`). */
            name: string;
            /**
             * Format: int64
             * @description Distinct events with this name.
             */
            custom_events: number;
            /** Format: int64 */
            visitors: number;
        };
        /**
         * @description The column of `getStatsPages` to sort by.
         * @default entries
         * @enum {string}
         */
        PageSort: "entries" | "exits" | "pageviews";
        StatsPages: {
            site_id: components["schemas"]["Id"];
            environment: components["schemas"]["EnvironmentName"];
            range: components["schemas"]["ResolvedRange"];
            sort: components["schemas"]["PageSort"];
            rows: components["schemas"]["PageRow"][];
            next_cursor: components["schemas"]["NextCursor"];
        };
        PageRow: {
            /** @description URL path without query string, for example `/pricing`. */
            page: string;
            /**
             * Format: int64
             * @description Visits whose first pageview was this page.
             */
            entries: number;
            /** @description Share of the entries that bounced, to three decimal places; null without entries. */
            bounce_rate: number | null;
            /**
             * Format: int64
             * @description Visits whose last pageview was this page.
             */
            exits: number;
            /**
             * Format: int64
             * @description Pageviews of this page in the visits.
             */
            pageviews: number;
            /** @description Average seconds to the next pageview of the same visit; null if no pageview has one. */
            time_on_page: number | null;
            /** @description Average of the deepest `scroll_depth` the visits that viewed this page reached on it, in whole percent; a visit without one on the page counts as 0. Null if no visit has a `scroll_depth` event on the page, as when the site does not track scroll depth (`data-scroll`). */
            scroll_depth: number | null;
        };
        StatsRealtime: {
            /**
             * Format: int64
             * @description Distinct visitors with at least one event in the window.
             */
            visitors_now: number;
            /**
             * @description Length of the window. Always 5 in Phase 1.
             * @constant
             */
            window_minutes: 5;
            /** @description End of the window. */
            as_of: components["schemas"]["Timestamp"];
        };
        StatsLive: {
            /**
             * Format: int64
             * @description Distinct visitors with at least one event in the last `window_minutes`.
             */
            visitors_now: number;
            /**
             * @description Length of the window of `visitors_now`.
             * @constant
             */
            window_minutes: 5;
            /**
             * @description Length of the window of `minutes`, `pages` and `sources`.
             * @constant
             */
            recent_minutes: 30;
            /** @description End of both windows. */
            as_of: components["schemas"]["Timestamp"];
            /**
             * @description Every minute of the last `recent_minutes`, oldest first; the last one is the minute of
             *     `as_of`, so it is still running.
             */
            minutes: components["schemas"]["LiveMinute"][];
            /** @description The pages with the most visitors in the last `recent_minutes`, at most 10. */
            pages: components["schemas"]["LivePage"][];
            /**
             * @description The sources with the most visitors in the last `recent_minutes`, at most 10, as the
             *     `source` dimension of `stats/breakdown`; `null` is direct traffic.
             */
            sources: components["schemas"]["LiveSource"][];
        };
        LiveMinute: {
            /** @description Start of the minute. */
            minute: components["schemas"]["Timestamp"];
            /** Format: int64 */
            pageviews: number;
            /**
             * Format: int64
             * @description Distinct visitors with an event in the minute.
             */
            visitors: number;
        };
        LivePage: {
            /** @description The pathname. */
            page: string;
            /** Format: int64 */
            visitors: number;
            /** Format: int64 */
            pageviews: number;
        };
        LiveSource: {
            /** @description The UTM source or referring domain; `null` for direct traffic. */
            source: string | null;
            /** Format: int64 */
            visitors: number;
        };
        UsageCounts: {
            /**
             * Format: int64
             * @description Events accepted and stored, excluding bots and duplicates.
             */
            billable_events: number;
            /**
             * Format: int64
             * @description Events sent again with an `event_id` that was already counted. Not billed.
             */
            duplicate_events: number;
            /**
             * Format: int64
             * @description Events the Tracking API rejected. Not billed and not stored.
             */
            rejected_events: number;
        };
        Usage: {
            organization_id: components["schemas"]["Id"];
            /** Format: date */
            from: string;
            /** Format: date */
            to: string;
            /**
             * Format: date
             * @description The last UTC day the ledger has closed, or null if none is in the range yet. Later days in the range are not included.
             */
            ledger_complete_through: string | null;
            /** @description Sums over the closed days in the range. */
            totals: components["schemas"]["UsageCounts"];
            /** @description One entry per closed UTC day in the range, oldest first. */
            days: (components["schemas"]["UsageCounts"] & {
                /** Format: date */
                date: string;
            })[];
            /** @description One entry per site with usage in the range, highest billable events first. */
            sites: (components["schemas"]["UsageCounts"] & {
                site_id: components["schemas"]["Id"];
                /** @description The site's name, or null if the site has been deleted. */
                site_name: string | null;
            })[];
            /** @description The billing period that includes today, whatever `from` and `to` are. */
            current_period: components["schemas"]["UsagePeriod"];
        };
        /**
         * @description A billing period: a calendar month in UTC. Billable events in the `production`
         *     environment and in every other environment are counted separately, each against its
         *     own allowance. Only closed days are counted, as in the rest of the usage.
         *
         *     The allowances come from the plan in force on each day of the period: after a plan
         *     change during the period, each plan counts for its share of the days. A null allowance
         *     means no limit.
         */
        UsagePeriod: {
            /**
             * Format: date
             * @description The first UTC day of the period.
             */
            starts_on: string;
            /**
             * Format: date
             * @description The last UTC day of the period, included.
             */
            ends_on: string;
            /**
             * Format: date
             * @description The last closed day of the period, or null if none is closed yet.
             */
            complete_through: string | null;
            /** @description The plan in force today. */
            plan: components["schemas"]["PlanSummary"];
            /**
             * Format: int64
             * @description Billable events in the `production` environment on the closed days of the period.
             */
            production_events: number;
            /**
             * Format: int64
             * @description Billable events in every other environment on the closed days of the period.
             */
            non_production_events: number;
            /**
             * Format: int64
             * @description Billable events the plan includes in the `production` environment for the period, or null for no limit.
             */
            production_allowance: number | null;
            /**
             * Format: int64
             * @description Billable events the plan includes in the other environments for the period, or null for no limit.
             */
            non_production_allowance: number | null;
            /**
             * Format: int64
             * @description The production events the period will have at the current daily average of its
             *     closed days, or null if none is closed yet.
             */
            production_forecast: number | null;
        };
        Quota: {
            organization_id: components["schemas"]["Id"];
            /**
             * Format: date
             * @description The first UTC day of the current billing period.
             */
            period_starts_on: string;
            /**
             * Format: date
             * @description The last UTC day of the current billing period, included.
             */
            period_ends_on: string;
            /** @description Production events against the production allowance. */
            production: components["schemas"]["QuotaScope"];
            /** @description The events of every other environment against their allowance. */
            non_production: components["schemas"]["QuotaScope"];
        };
        QuotaScope: {
            /** @enum {string} */
            state: "normal" | "soft" | "grace" | "hard";
            /**
             * Format: int64
             * @description Billable events of the period when the state was last evaluated.
             */
            events: number;
            /**
             * Format: int64
             * @description The allowance for the period, or null for no limit.
             */
            allowance: number | null;
            /**
             * Format: date-time
             * @description When the grace period ends or ended, in `grace` and `hard`; otherwise null.
             */
            grace_ends_at: string | null;
            /**
             * Format: date-time
             * @description In `hard`, when events are accepted again (the start of the next period); otherwise null.
             */
            refused_until: string | null;
        };
        PlanSummary: {
            id: string;
            name: string;
        };
        Billing: {
            /** Format: uuid */
            organization_id: string;
            /** @description Whether this server bills through Stripe. */
            enabled: boolean;
            plan: components["schemas"]["BillingPlan"];
            /**
             * @description The Stripe subscription's status, `none` before the first one.
             * @enum {string}
             */
            status: "none" | "trialing" | "active" | "past_due" | "unpaid" | "canceled" | "incomplete" | "incomplete_expired" | "paused";
            /** Format: date-time */
            trial_ends_at: string | null;
            /** Format: date-time */
            current_period_ends_at: string | null;
            /** @description The subscription ends, and the organization returns to the default plan, at `current_period_ends_at`. */
            cancel_at_period_end: boolean;
            /** @description Checkout would start with a trial. */
            trial_available: boolean;
            /** @description The caller may open checkout and the portal. */
            can_manage: boolean;
            /** @description The plans checkout offers. */
            plans: components["schemas"]["BillingPlan"][];
        };
        /** @description The plans offered, the default plan first. */
        PlanList: {
            data: components["schemas"]["BillingPlan"][];
        };
        /** @description A plan with what it includes, for comparing plans. */
        BillingPlan: {
            id: string;
            name: string;
            entitlements: components["schemas"]["PlanEntitlements"];
        };
        /** @description What a plan includes of each feature. Events are per billing period; the others at any time. */
        PlanEntitlements: {
            events: components["schemas"]["Entitlement"];
            non_production_events: components["schemas"]["Entitlement"];
            team_members: components["schemas"]["Entitlement"];
            api_keys: components["schemas"]["Entitlement"];
            shared_links: components["schemas"]["Entitlement"];
            require_mfa: components["schemas"]["Entitlement"];
        };
        Entitlement: {
            included: boolean;
            /**
             * Format: int64
             * @description How much is included, null for no limit (or for a feature that is not included).
             */
            limit: number | null;
        };
        /**
         * @description `usage_*`: the organization's event allowance (owners). `billing_*`: its subscription
         *     and the end of early access (owners). `team_invited`: an invitation to the user's address. `team_role_changed`: the
         *     user's role. `alert_*`: a site's alert rules (every member). `suspension`: staff
         *     suspended or resumed event collection for abuse (owners).
         * @enum {string}
         */
        NotificationKind: "usage_soft" | "usage_grace" | "usage_hard" | "billing_trial_ending" | "billing_early_access_ending" | "billing_payment_failed" | "billing_ended" | "team_invited" | "team_role_changed" | "alert_traffic" | "alert_goal" | "suspension";
        Notification: {
            /** Format: uuid */
            id: string;
            kind: components["schemas"]["NotificationKind"];
            /** Format: uuid */
            organization_id: string | null;
            title: string;
            body: string;
            /** @description A path in the web app to the notification's cause. */
            link: string | null;
            /** Format: date-time */
            created_at: string;
            /** Format: date-time */
            read_at: string | null;
        };
        NotificationList: {
            data: components["schemas"]["Notification"][];
            unread_count: number;
        };
        /**
         * @description Either `ids` (at least one) or `"all": true`; both, neither or `"all": false` answer
         *     `422 validation_failed`.
         */
        NotificationsRead: {
            ids?: string[];
            /** @description `true` marks every notification of the user read. */
            all?: boolean;
        };
        NotificationSetting: {
            kind: components["schemas"]["NotificationKind"];
            email: boolean;
            in_app: boolean;
            /** @description The kind is always sent by email and in the app. */
            required: boolean;
        };
        NotificationSettings: {
            settings: components["schemas"]["NotificationSetting"][];
        };
        NotificationSettingsUpdate: {
            settings: {
                kind: components["schemas"]["NotificationKind"];
                email: boolean;
                in_app: boolean;
            }[];
        };
        /** @enum {string} */
        AlertRuleType: "traffic_spike" | "traffic_drop" | "goal_below";
        /** @enum {string} */
        AlertRuleMetric: "visitors" | "pageviews";
        AlertRuleInput: {
            type: components["schemas"]["AlertRuleType"];
            metric?: components["schemas"]["AlertRuleMetric"];
            /** Format: uuid */
            goal_id?: string;
            /** @description Percent for traffic rules (1 to 1000), conversions for goal rules. */
            threshold: number;
        };
        AlertRule: {
            /** Format: uuid */
            id: string;
            type: components["schemas"]["AlertRuleType"];
            metric: components["schemas"]["AlertRuleMetric"] | null;
            /** Format: uuid */
            goal_id: string | null;
            threshold: number;
            /** Format: date-time */
            created_at: string;
        };
        AlertRuleList: {
            data: components["schemas"]["AlertRule"][];
        };
        InvoiceList: {
            data: components["schemas"]["Invoice"][];
        };
        Invoice: {
            id: string;
            number: string | null;
            /** @enum {string} */
            status: "draft" | "open" | "paid" | "uncollectible" | "void";
            /** Format: date-time */
            created_at: string;
            /**
             * Format: int64
             * @description The total in the currency's smallest unit, for example cents, VAT included.
             */
            total: number;
            currency: string;
            /**
             * Format: uri
             * @description Stripe's page of the invoice, where an open invoice can be paid.
             */
            hosted_invoice_url: string | null;
            /** Format: uri */
            pdf_url: string | null;
        };
        CheckoutCreate: {
            plan_id: string;
        };
        BillingRedirect: {
            /** Format: uri */
            url: string;
        };
        /**
         * @description A Stripe event object (https://docs.stripe.com/api/events/object), passed through as
         *     Stripe sends it: the signature covers the exact bytes. Only `id`, `type` and
         *     `data.object` are read.
         */
        StripeEvent: {
            [key: string]: unknown;
        };
        StripeEventReceived: {
            received: boolean;
        };
        /**
         * @description A transactional email event as Brevo sends it
         *     (https://developers.brevo.com/docs/transactional-webhooks). Only `event` and `email`
         *     are read; the other fields are ignored.
         */
        EmailProviderEvent: {
            /** @description The kind of event, for example `hard_bounce`, `spam` or `delivered`. */
            event: string;
            /** @description The recipient's address. */
            email: string;
        } & {
            [key: string]: unknown;
        };
        EmailEventReceived: {
            received: boolean;
        };
        /**
         * @description A code from reason-codes.yaml. Clients must treat unknown codes like the generic code for the HTTP status, because new codes can be added in a minor release.
         * @example nesting_too_deep
         * @example quota_exceeded
         */
        "$defs-ReasonCode": string;
        /** @description One invalid field of a Management, Stats or Admin API request. */
        FieldError: {
            /** @description JSON Pointer (RFC 6901) to the field in the request body, with its JSON names (for example /hostnames/0), or #/query/<name>, #/header/<name> or #/path/<name> for parameters. */
            pointer: string;
            code: components["schemas"]["$defs-ReasonCode"];
            /** @description Human-readable explanation. Never echoes the submitted value. */
            detail?: string;
        };
        /** @description One event of a tracking request that was rejected or accepted with a warning. */
        EventIssue: {
            /** @description Zero-based position of the event in the request's events array. Always present, so clients can match issues even when event_id is missing or invalid. */
            index: number;
            /**
             * Format: uuid
             * @description The event_id of the event, if it was present and a valid UUID.
             */
            event_id?: string;
            code: components["schemas"]["$defs-ReasonCode"];
            /** @description JSON Pointer (RFC 6901) to the offending member, relative to the request body, for example /events/2/properties/cart/items. Names fields only, never values. */
            pointer?: string;
            /** @description Human-readable explanation, for example the limit that was exceeded. Never echoes property values. */
            detail?: string;
        };
        /** @description Sent with Content-Type application/problem+json for every 4xx and 5xx response. Unknown members must be ignored (RFC 9457 section 3.2). */
        ProblemDetails: {
            /**
             * Format: uri
             * @description Stable URI identifying the problem type: type_base from reason-codes.yaml followed by the code. It also links to the documentation page of the code.
             * @example https://docs.open-metrics.com/problems/quota_exceeded
             */
            type: string;
            /** @description The title of the code in reason-codes.yaml. Constant for a type; never contains request data. */
            title: string;
            /** @description The HTTP status code, repeated for convenience. Must equal the response status. */
            status: number;
            /** @description Human-readable explanation of this occurrence. Never contains property values, IP addresses, tokens or other submitted data; it may name fields and limits. */
            detail?: string;
            /**
             * Format: uri-reference
             * @description URI reference of this occurrence, if useful (for example the resource path).
             */
            instance?: string;
            /** @description The reason code. Equals the last path segment of type; provided so clients can switch on it without parsing URIs. */
            code: components["schemas"]["$defs-ReasonCode"];
            /** @description Identifier of the request in server logs, for support requests. Also sent in the X-Request-Id header. */
            request_id?: string;
            /** @description Field-level errors. Present with validation_failed. */
            errors?: components["schemas"]["FieldError"][];
            /**
             * @description Tracking API only, with events_rejected (422): always 0.
             * @constant
             */
            accepted?: 0;
            /** @description Tracking API only, with events_rejected (422): every event of the request, each with its event-level reason code. */
            rejected?: components["schemas"]["EventIssue"][];
            /** @description Tracking API only, with events_rejected (422): always empty, because warnings are only returned for accepted events. */
            warnings?: unknown[];
        };
    };
    responses: {
        /** @description `bad_request`: the request could not be parsed, for example invalid JSON or an unknown query parameter. */
        BadRequest: {
            headers: {
                "X-Request-Id": components["headers"]["X-Request-Id"];
                [name: string]: unknown;
            };
            content: {
                "application/problem+json": components["schemas"]["ProblemDetails"];
            };
        };
        /** @description `unauthenticated`: no valid access token was sent, or a tracking key was used. */
        Unauthenticated: {
            headers: {
                "X-Request-Id": components["headers"]["X-Request-Id"];
                [name: string]: unknown;
            };
            content: {
                "application/problem+json": components["schemas"]["ProblemDetails"];
            };
        };
        /** @description `forbidden`: the caller is a member of the organization, but their role does not allow this action. */
        Forbidden: {
            headers: {
                "X-Request-Id": components["headers"]["X-Request-Id"];
                [name: string]: unknown;
            };
            content: {
                "application/problem+json": components["schemas"]["ProblemDetails"];
            };
        };
        /** @description `insufficient_scope`: the secret API key does not have the `stats:read` scope. */
        InsufficientScope: {
            headers: {
                "X-Request-Id": components["headers"]["X-Request-Id"];
                [name: string]: unknown;
            };
            content: {
                "application/problem+json": components["schemas"]["ProblemDetails"];
            };
        };
        /** @description `not_found`: the resource does not exist, or the caller is not a member of its organization. */
        NotFound: {
            headers: {
                "X-Request-Id": components["headers"]["X-Request-Id"];
                [name: string]: unknown;
            };
            content: {
                "application/problem+json": components["schemas"]["ProblemDetails"];
            };
        };
        /** @description `conflict`: the request contradicts the current state, as described for the operation. Or `idempotency_key_in_use`: a request with the same `Idempotency-Key` is still being processed; send it again after a moment. */
        Conflict: {
            headers: {
                "X-Request-Id": components["headers"]["X-Request-Id"];
                [name: string]: unknown;
            };
            content: {
                "application/problem+json": components["schemas"]["ProblemDetails"];
            };
        };
        /** @description `idempotency_key_in_use`: a request with the same `Idempotency-Key` is still being processed; send it again after a moment. */
        IdempotencyKeyInUse: {
            headers: {
                "X-Request-Id": components["headers"]["X-Request-Id"];
                [name: string]: unknown;
            };
            content: {
                "application/problem+json": components["schemas"]["ProblemDetails"];
            };
        };
        /**
         * @description `validation_failed`: one or more members of the body are invalid; `errors` lists each
         *     one. Or `idempotency_key_reused`: the `Idempotency-Key` was used with a different body.
         */
        InvalidBody: {
            headers: {
                "X-Request-Id": components["headers"]["X-Request-Id"];
                [name: string]: unknown;
            };
            content: {
                "application/problem+json": components["schemas"]["ProblemDetails"];
            };
        };
        /** @description `validation_failed`: a query parameter is invalid, for example an expired cursor or a limit above 100. */
        InvalidQuery: {
            headers: {
                "X-Request-Id": components["headers"]["X-Request-Id"];
                [name: string]: unknown;
            };
            content: {
                "application/problem+json": components["schemas"]["ProblemDetails"];
            };
        };
        /**
         * @description `validation_failed`: the report definition is not allowed, for example a metric its type
         *     does not allow, or its range no longer fits the site's retention period; `errors` lists
         *     each problem with a pointer into the definition. Or `query_too_expensive`: the query would
         *     read too much data. Or `idempotency_key_reused` (`previewReport`).
         */
        InvalidReport: {
            headers: {
                "X-Request-Id": components["headers"]["X-Request-Id"];
                [name: string]: unknown;
            };
            content: {
                "application/problem+json": components["schemas"]["ProblemDetails"];
            };
        };
        /**
         * @description `validation_failed`: a query parameter is invalid, for example `from` without
         *     `range=custom`, a date outside retention, a comparison before the retention period, or
         *     `interval=hour` on a range longer than 7 days. Or `query_too_expensive`: the query would read too much data.
         */
        InvalidStatsQuery: {
            headers: {
                "X-Request-Id": components["headers"]["X-Request-Id"];
                [name: string]: unknown;
            };
            content: {
                "application/problem+json": components["schemas"]["ProblemDetails"];
            };
        };
        /** @description `idempotency_key_reused`: the `Idempotency-Key` was already used for a different request. */
        IdempotencyKeyReused: {
            headers: {
                "X-Request-Id": components["headers"]["X-Request-Id"];
                [name: string]: unknown;
            };
            content: {
                "application/problem+json": components["schemas"]["ProblemDetails"];
            };
        };
        /** @description `rate_limited`: too many requests from this user or API key, or too many queries of one API key at a time. Retry after `Retry-After` seconds. */
        TooManyRequests: {
            headers: {
                "X-Request-Id": components["headers"]["X-Request-Id"];
                "Retry-After": components["headers"]["Retry-After"];
                "RateLimit-Limit": components["headers"]["RateLimit-Limit"];
                "RateLimit-Remaining": components["headers"]["RateLimit-Remaining"];
                "RateLimit-Reset": components["headers"]["RateLimit-Reset"];
                [name: string]: unknown;
            };
            content: {
                "application/problem+json": components["schemas"]["ProblemDetails"];
            };
        };
        /** @description `internal_error`: an unexpected error. The body has a `request_id` and no internal details. */
        InternalError: {
            headers: {
                "X-Request-Id": components["headers"]["X-Request-Id"];
                [name: string]: unknown;
            };
            content: {
                "application/problem+json": components["schemas"]["ProblemDetails"];
            };
        };
        /** @description `service_unavailable`: a database or the identity provider is temporarily unavailable. Retry after `Retry-After` seconds. */
        ServiceUnavailable: {
            headers: {
                "X-Request-Id": components["headers"]["X-Request-Id"];
                "Retry-After": components["headers"]["Retry-After"];
                [name: string]: unknown;
            };
            content: {
                "application/problem+json": components["schemas"]["ProblemDetails"];
            };
        };
    };
    parameters: {
        /**
         * @description The organization's ID.
         * @example 0193b9e8-4f10-7a21-9b32-0c4d5e6f7a80
         */
        OrganizationId: components["schemas"]["Id"];
        /**
         * @description The API key's ID. A key of another organization, or a revoked key, returns `404`.
         * @example 0193bb10-2c3d-7e4f-8a5b-6c7d8e9f0a1b
         */
        ApiKeyId: components["schemas"]["Id"];
        /**
         * @description The grant's ID. A grant of another organization returns `404`.
         * @example 0193cc20-5a6b-7c8d-9e0f-1a2b3c4d5e6f
         */
        SupportGrantId: components["schemas"]["Id"];
        /**
         * @description The member's user ID. A user who is not a member of the organization returns `404`.
         * @example 0193ba02-7c1d-7e2f-8a3b-4c5d6e7f8a9b
         */
        MemberUserId: components["schemas"]["Id"];
        /**
         * @description The invitation's ID. An invitation of another organization, an accepted or a revoked one returns `404`.
         * @example 0193bc01-1a2b-7c3d-8e4f-5a6b7c8d9e0f
         */
        InvitationId: components["schemas"]["Id"];
        /**
         * @description The import's ID.
         * @example 0193bc40-5e6f-7a8b-9c0d-1e2f3a4b5c6d
         */
        ImportId: components["schemas"]["Id"];
        /**
         * @description The site's ID.
         * @example 0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01
         */
        SiteId: components["schemas"]["Id"];
        /**
         * @description The report schedule's ID.
         * @example 0193bd70-2e3f-7a4b-8c5d-6e7f8a9b0c1d
         */
        ReportScheduleId: components["schemas"]["Id"];
        /**
         * @description The shared link's ID.
         * @example 0193be10-4a5b-7c6d-8e7f-9a0b1c2d3e4f
         */
        SharedLinkId: components["schemas"]["Id"];
        /**
         * @description The custom report's ID.
         * @example 0193ba60-1c2d-7e3f-8a4b-5c6d7e8f9a0b
         */
        ReportId: components["schemas"]["Id"];
        /**
         * @description The funnel's ID.
         * @example 0193ba30-7a8b-7c9d-8e0f-3a4b5c6d7e8f
         */
        FunnelId: components["schemas"]["Id"];
        /** @description Maximum number of items on the page. */
        Limit: number;
        /**
         * @description The event name the schema describes.
         * @example signup
         */
        EventSchemaName: components["schemas"]["EventSchemaEventName"];
        /**
         * @description Only events whose page path contains this text, ignoring case.
         * @example /pricing
         */
        ExplorerPath: string;
        /**
         * @description Only events from this country (ISO 3166-1 alpha-2 code, upper case).
         * @example DE
         */
        ExplorerCountry: string;
        /**
         * @description Only events with a property of this value, as `name:value`: the dotted name before the first colon, the value after it. The value matches a string property equal to it, an array that contains it, a number property equal to it if it is a number, and a boolean property if it is `true` or `false`.
         * @example plan:pro
         */
        ExplorerProperty: string;
        /** @description The `next_cursor` of the previous page. Omit it for the first page. */
        Cursor: string;
        /** @description Only what this environment sent; every environment if omitted. An environment the site does not have returns `404`. */
        ObservedEnvironment: components["schemas"]["EnvironmentName"];
        /** @description The environment to report on; `production` if omitted. An environment the site does not have returns `404`. */
        Environment: components["schemas"]["EnvironmentName"];
        /** @description The range of local dates; see the Stats tag. With `custom`, `from` and `to` are required. */
        Range: components["schemas"]["RangePreset"];
        /**
         * @description First local date of a `custom` range. Not allowed with other ranges.
         * @example 2026-11-14
         */
        From: string;
        /**
         * @description Last local date of a `custom` range, included. Not allowed with other ranges.
         * @example 2026-12-13
         */
        To: string;
        /**
         * @description Also return the numbers of a comparison range; see the Stats tag. With `custom`,
         *     `compare_from` and `compare_to` are required.
         */
        Compare: "previous_period" | "previous_year" | "custom";
        /**
         * @description First local date of a `custom` comparison. Not allowed with other comparisons.
         * @example 2025-11-14
         */
        CompareFrom: string;
        /**
         * @description Last local date of a `custom` comparison, included. Not allowed with other comparisons.
         * @example 2025-12-13
         */
        CompareTo: string;
        /**
         * @description A filter, `dimension:operator:value`; repeat for more, all of which must match. See the
         *     Stats tag for the dimensions, operators and what a filter counts.
         * @example [
         *       "country:is:DE",
         *       "page:contains:/docs"
         *     ]
         */
        Filter: string[];
        /** @description Maximum number of rows on the page. */
        BreakdownLimit: number;
        /**
         * @description A unique value for this request, for example a UUID. Send the same value when retrying
         *     after a timeout or network error, so the change happens only once. Kept for 24 hours.
         * @example 6f1c2b8e-3d4a-4e5f-9a0b-1c2d3e4f5a6b
         */
        "Idempotency-Key": string;
    };
    requestBodies: never;
    headers: {
        /**
         * @description Identifier of the request in the server logs. Quote it in support requests.
         * @example 01JF3Q8Z5K2M7N9P4R6T8V0X40
         */
        "X-Request-Id": string;
        /** @description Present and `true` when the response is a replay of an earlier request with the same `Idempotency-Key`. */
        "Idempotency-Replayed": boolean;
        /**
         * @description Seconds to wait before retrying.
         * @example 30
         */
        "Retry-After": number;
        /**
         * @description Requests allowed in the current window.
         * @example 600
         */
        "RateLimit-Limit": number;
        /**
         * @description Requests left in the current window.
         * @example 0
         */
        "RateLimit-Remaining": number;
        /**
         * @description Seconds until the window resets.
         * @example 30
         */
        "RateLimit-Reset": number;
    };
    pathItems: never;
}
export type $defs = Record<string, never>;
export interface operations {
    getMe: {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description The user's profile. */
            200: {
                headers: {
                    "X-Request-Id": components["headers"]["X-Request-Id"];
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["User"];
                };
            };
            401: components["responses"]["Unauthenticated"];
            /**
             * @description `forbidden`: the email address of the account is not verified yet.
             *     `account_disabled`: the account's deletion was requested (`DELETE /api/v1/me`).
             */
            403: {
                headers: {
                    "X-Request-Id": components["headers"]["X-Request-Id"];
                    [name: string]: unknown;
                };
                content: {
                    "application/problem+json": components["schemas"]["ProblemDetails"];
                };
            };
            429: components["responses"]["TooManyRequests"];
            500: components["responses"]["InternalError"];
            503: components["responses"]["ServiceUnavailable"];
        };
    };
    deleteMe: {
        parameters: {
            query?: never;
            header?: {
                /**
                 * @description A unique value for this request, for example a UUID. Send the same value when retrying
                 *     after a timeout or network error, so the change happens only once. Kept for 24 hours.
                 * @example 6f1c2b8e-3d4a-4e5f-9a0b-1c2d3e4f5a6b
                 */
                "Idempotency-Key"?: components["parameters"]["Idempotency-Key"];
            };
            path?: never;
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description The deletion request was created. The account is already blocked. */
            202: {
                headers: {
                    "X-Request-Id": components["headers"]["X-Request-Id"];
                    "Idempotency-Replayed": components["headers"]["Idempotency-Replayed"];
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["DeletionRequest"];
                };
            };
            401: components["responses"]["Unauthenticated"];
            /** @description `account_disabled`: the account's deletion was requested already. */
            403: {
                headers: {
                    "X-Request-Id": components["headers"]["X-Request-Id"];
                    [name: string]: unknown;
                };
                content: {
                    "application/problem+json": components["schemas"]["ProblemDetails"];
                };
            };
            /**
             * @description `conflict`: the caller is the only owner of an organization that has other members, or
             *     the account is already being deleted. `subscription_active`: an organization deleted
             *     with the account has a subscription that renews. Or `idempotency_key_in_use`: a request
             *     with the same `Idempotency-Key` is still being processed.
             */
            409: {
                headers: {
                    "X-Request-Id": components["headers"]["X-Request-Id"];
                    [name: string]: unknown;
                };
                content: {
                    "application/problem+json": components["schemas"]["ProblemDetails"];
                };
            };
            422: components["responses"]["IdempotencyKeyReused"];
            429: components["responses"]["TooManyRequests"];
            500: components["responses"]["InternalError"];
            503: components["responses"]["ServiceUnavailable"];
        };
    };
    updateMe: {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        requestBody: {
            content: {
                "application/json": components["schemas"]["UserUpdate"];
            };
        };
        responses: {
            /** @description The user's profile with the new settings. */
            200: {
                headers: {
                    "X-Request-Id": components["headers"]["X-Request-Id"];
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["User"];
                };
            };
            400: components["responses"]["BadRequest"];
            401: components["responses"]["Unauthenticated"];
            403: components["responses"]["Forbidden"];
            422: components["responses"]["InvalidBody"];
            429: components["responses"]["TooManyRequests"];
            500: components["responses"]["InternalError"];
            503: components["responses"]["ServiceUnavailable"];
        };
    };
    acceptTerms: {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        requestBody: {
            content: {
                "application/json": components["schemas"]["TermsAcceptance"];
            };
        };
        responses: {
            /** @description The user's profile with the acceptance. */
            200: {
                headers: {
                    "X-Request-Id": components["headers"]["X-Request-Id"];
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["User"];
                };
            };
            400: components["responses"]["BadRequest"];
            401: components["responses"]["Unauthenticated"];
            403: components["responses"]["Forbidden"];
            /**
             * @description `conflict`: the version is not the current one (the terms changed while the page was
             *     open; reload and read them again), or the service requires no terms.
             */
            409: {
                headers: {
                    "X-Request-Id": components["headers"]["X-Request-Id"];
                    [name: string]: unknown;
                };
                content: {
                    "application/problem+json": components["schemas"]["ProblemDetails"];
                };
            };
            422: components["responses"]["InvalidBody"];
            429: components["responses"]["TooManyRequests"];
            500: components["responses"]["InternalError"];
            503: components["responses"]["ServiceUnavailable"];
        };
    };
    listNotifications: {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description The notifications. */
            200: {
                headers: {
                    "X-Request-Id": components["headers"]["X-Request-Id"];
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["NotificationList"];
                };
            };
            401: components["responses"]["Unauthenticated"];
            429: components["responses"]["TooManyRequests"];
            500: components["responses"]["InternalError"];
            503: components["responses"]["ServiceUnavailable"];
        };
    };
    markNotificationsRead: {
        parameters: {
            query?: never;
            header?: {
                /**
                 * @description A unique value for this request, for example a UUID. Send the same value when retrying
                 *     after a timeout or network error, so the change happens only once. Kept for 24 hours.
                 * @example 6f1c2b8e-3d4a-4e5f-9a0b-1c2d3e4f5a6b
                 */
                "Idempotency-Key"?: components["parameters"]["Idempotency-Key"];
            };
            path?: never;
            cookie?: never;
        };
        requestBody: {
            content: {
                "application/json": components["schemas"]["NotificationsRead"];
            };
        };
        responses: {
            /** @description The notifications are read. */
            204: {
                headers: {
                    "X-Request-Id": components["headers"]["X-Request-Id"];
                    [name: string]: unknown;
                };
                content?: never;
            };
            400: components["responses"]["BadRequest"];
            401: components["responses"]["Unauthenticated"];
            409: components["responses"]["IdempotencyKeyInUse"];
            422: components["responses"]["InvalidBody"];
            429: components["responses"]["TooManyRequests"];
            500: components["responses"]["InternalError"];
            503: components["responses"]["ServiceUnavailable"];
        };
    };
    getNotificationSettings: {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description The settings. */
            200: {
                headers: {
                    "X-Request-Id": components["headers"]["X-Request-Id"];
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["NotificationSettings"];
                };
            };
            401: components["responses"]["Unauthenticated"];
            429: components["responses"]["TooManyRequests"];
            500: components["responses"]["InternalError"];
            503: components["responses"]["ServiceUnavailable"];
        };
    };
    updateNotificationSettings: {
        parameters: {
            query?: never;
            header?: {
                /**
                 * @description A unique value for this request, for example a UUID. Send the same value when retrying
                 *     after a timeout or network error, so the change happens only once. Kept for 24 hours.
                 * @example 6f1c2b8e-3d4a-4e5f-9a0b-1c2d3e4f5a6b
                 */
                "Idempotency-Key"?: components["parameters"]["Idempotency-Key"];
            };
            path?: never;
            cookie?: never;
        };
        requestBody: {
            content: {
                "application/json": components["schemas"]["NotificationSettingsUpdate"];
            };
        };
        responses: {
            /** @description The settings now. */
            200: {
                headers: {
                    "X-Request-Id": components["headers"]["X-Request-Id"];
                    "Idempotency-Replayed": components["headers"]["Idempotency-Replayed"];
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["NotificationSettings"];
                };
            };
            400: components["responses"]["BadRequest"];
            401: components["responses"]["Unauthenticated"];
            409: components["responses"]["IdempotencyKeyInUse"];
            422: components["responses"]["InvalidBody"];
            429: components["responses"]["TooManyRequests"];
            500: components["responses"]["InternalError"];
            503: components["responses"]["ServiceUnavailable"];
        };
    };
    listSessions: {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description The sessions. */
            200: {
                headers: {
                    "X-Request-Id": components["headers"]["X-Request-Id"];
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["SessionList"];
                };
            };
            401: components["responses"]["Unauthenticated"];
            429: components["responses"]["TooManyRequests"];
            500: components["responses"]["InternalError"];
            /**
             * @description `service_unavailable`: the identity provider cannot be reached, or Open Metrics has no
             *     admin access to it, so sessions cannot be managed.
             */
            503: {
                headers: {
                    "X-Request-Id": components["headers"]["X-Request-Id"];
                    [name: string]: unknown;
                };
                content: {
                    "application/problem+json": components["schemas"]["ProblemDetails"];
                };
            };
        };
    };
    endSessions: {
        parameters: {
            query?: {
                /** @description A session to keep, usually the caller's own. */
                except?: components["schemas"]["SessionId"];
            };
            header?: {
                /**
                 * @description A unique value for this request, for example a UUID. Send the same value when retrying
                 *     after a timeout or network error, so the change happens only once. Kept for 24 hours.
                 * @example 6f1c2b8e-3d4a-4e5f-9a0b-1c2d3e4f5a6b
                 */
                "Idempotency-Key"?: components["parameters"]["Idempotency-Key"];
            };
            path?: never;
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description The sessions were ended. */
            204: {
                headers: {
                    "X-Request-Id": components["headers"]["X-Request-Id"];
                    [name: string]: unknown;
                };
                content?: never;
            };
            400: components["responses"]["BadRequest"];
            401: components["responses"]["Unauthenticated"];
            409: components["responses"]["IdempotencyKeyInUse"];
            422: components["responses"]["IdempotencyKeyReused"];
            429: components["responses"]["TooManyRequests"];
            500: components["responses"]["InternalError"];
            /**
             * @description `service_unavailable`: the identity provider cannot be reached, or Open Metrics has no
             *     admin access to it, so sessions cannot be managed.
             */
            503: {
                headers: {
                    "X-Request-Id": components["headers"]["X-Request-Id"];
                    [name: string]: unknown;
                };
                content: {
                    "application/problem+json": components["schemas"]["ProblemDetails"];
                };
            };
        };
    };
    endSession: {
        parameters: {
            query?: never;
            header?: {
                /**
                 * @description A unique value for this request, for example a UUID. Send the same value when retrying
                 *     after a timeout or network error, so the change happens only once. Kept for 24 hours.
                 * @example 6f1c2b8e-3d4a-4e5f-9a0b-1c2d3e4f5a6b
                 */
                "Idempotency-Key"?: components["parameters"]["Idempotency-Key"];
            };
            path: {
                session_id: components["schemas"]["SessionId"];
            };
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description The session was ended. */
            204: {
                headers: {
                    "X-Request-Id": components["headers"]["X-Request-Id"];
                    [name: string]: unknown;
                };
                content?: never;
            };
            400: components["responses"]["BadRequest"];
            401: components["responses"]["Unauthenticated"];
            404: components["responses"]["NotFound"];
            409: components["responses"]["IdempotencyKeyInUse"];
            422: components["responses"]["IdempotencyKeyReused"];
            429: components["responses"]["TooManyRequests"];
            500: components["responses"]["InternalError"];
            /**
             * @description `service_unavailable`: the identity provider cannot be reached, or Open Metrics has no
             *     admin access to it, so sessions cannot be managed.
             */
            503: {
                headers: {
                    "X-Request-Id": components["headers"]["X-Request-Id"];
                    [name: string]: unknown;
                };
                content: {
                    "application/problem+json": components["schemas"]["ProblemDetails"];
                };
            };
        };
    };
    listOrganizations: {
        parameters: {
            query?: {
                /** @description Maximum number of items on the page. */
                limit?: components["parameters"]["Limit"];
                /** @description The `next_cursor` of the previous page. Omit it for the first page. */
                cursor?: components["parameters"]["Cursor"];
            };
            header?: never;
            path?: never;
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description One page of organizations. */
            200: {
                headers: {
                    "X-Request-Id": components["headers"]["X-Request-Id"];
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["OrganizationPage"];
                };
            };
            400: components["responses"]["BadRequest"];
            401: components["responses"]["Unauthenticated"];
            422: components["responses"]["InvalidQuery"];
            429: components["responses"]["TooManyRequests"];
            500: components["responses"]["InternalError"];
            503: components["responses"]["ServiceUnavailable"];
        };
    };
    createOrganization: {
        parameters: {
            query?: never;
            header?: {
                /**
                 * @description A unique value for this request, for example a UUID. Send the same value when retrying
                 *     after a timeout or network error, so the change happens only once. Kept for 24 hours.
                 * @example 6f1c2b8e-3d4a-4e5f-9a0b-1c2d3e4f5a6b
                 */
                "Idempotency-Key"?: components["parameters"]["Idempotency-Key"];
            };
            path?: never;
            cookie?: never;
        };
        requestBody: {
            content: {
                "application/json": components["schemas"]["OrganizationCreate"];
            };
        };
        responses: {
            /** @description The organization was created; the caller is its owner. */
            201: {
                headers: {
                    "X-Request-Id": components["headers"]["X-Request-Id"];
                    /** @description Path of the new organization. */
                    Location?: string;
                    "Idempotency-Replayed": components["headers"]["Idempotency-Replayed"];
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["Organization"];
                };
            };
            400: components["responses"]["BadRequest"];
            401: components["responses"]["Unauthenticated"];
            409: components["responses"]["Conflict"];
            422: components["responses"]["InvalidBody"];
            429: components["responses"]["TooManyRequests"];
            500: components["responses"]["InternalError"];
            503: components["responses"]["ServiceUnavailable"];
        };
    };
    getOrganization: {
        parameters: {
            query?: never;
            header?: never;
            path: {
                /**
                 * @description The organization's ID.
                 * @example 0193b9e8-4f10-7a21-9b32-0c4d5e6f7a80
                 */
                organization_id: components["parameters"]["OrganizationId"];
            };
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description The organization, with the caller's role in it. */
            200: {
                headers: {
                    "X-Request-Id": components["headers"]["X-Request-Id"];
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["Organization"];
                };
            };
            401: components["responses"]["Unauthenticated"];
            404: components["responses"]["NotFound"];
            429: components["responses"]["TooManyRequests"];
            500: components["responses"]["InternalError"];
            503: components["responses"]["ServiceUnavailable"];
        };
    };
    deleteOrganization: {
        parameters: {
            query?: never;
            header?: {
                /**
                 * @description A unique value for this request, for example a UUID. Send the same value when retrying
                 *     after a timeout or network error, so the change happens only once. Kept for 24 hours.
                 * @example 6f1c2b8e-3d4a-4e5f-9a0b-1c2d3e4f5a6b
                 */
                "Idempotency-Key"?: components["parameters"]["Idempotency-Key"];
            };
            path: {
                /**
                 * @description The organization's ID.
                 * @example 0193b9e8-4f10-7a21-9b32-0c4d5e6f7a80
                 */
                organization_id: components["parameters"]["OrganizationId"];
            };
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description The deletion request was created. The members have lost access. */
            202: {
                headers: {
                    "X-Request-Id": components["headers"]["X-Request-Id"];
                    "Idempotency-Replayed": components["headers"]["Idempotency-Replayed"];
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["DeletionRequest"];
                };
            };
            401: components["responses"]["Unauthenticated"];
            403: components["responses"]["Forbidden"];
            404: components["responses"]["NotFound"];
            /**
             * @description `conflict`: it is the caller's only organization. `subscription_active`: the
             *     organization has a subscription that renews. Or `idempotency_key_in_use`: a request
             *     with the same `Idempotency-Key` is still being processed.
             */
            409: {
                headers: {
                    "X-Request-Id": components["headers"]["X-Request-Id"];
                    [name: string]: unknown;
                };
                content: {
                    "application/problem+json": components["schemas"]["ProblemDetails"];
                };
            };
            422: components["responses"]["IdempotencyKeyReused"];
            429: components["responses"]["TooManyRequests"];
            500: components["responses"]["InternalError"];
            503: components["responses"]["ServiceUnavailable"];
        };
    };
    updateOrganization: {
        parameters: {
            query?: never;
            header?: {
                /**
                 * @description A unique value for this request, for example a UUID. Send the same value when retrying
                 *     after a timeout or network error, so the change happens only once. Kept for 24 hours.
                 * @example 6f1c2b8e-3d4a-4e5f-9a0b-1c2d3e4f5a6b
                 */
                "Idempotency-Key"?: components["parameters"]["Idempotency-Key"];
            };
            path: {
                /**
                 * @description The organization's ID.
                 * @example 0193b9e8-4f10-7a21-9b32-0c4d5e6f7a80
                 */
                organization_id: components["parameters"]["OrganizationId"];
            };
            cookie?: never;
        };
        requestBody: {
            content: {
                "application/json": components["schemas"]["OrganizationUpdate"];
            };
        };
        responses: {
            /** @description The updated organization. */
            200: {
                headers: {
                    "X-Request-Id": components["headers"]["X-Request-Id"];
                    "Idempotency-Replayed": components["headers"]["Idempotency-Replayed"];
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["Organization"];
                };
            };
            400: components["responses"]["BadRequest"];
            401: components["responses"]["Unauthenticated"];
            403: components["responses"]["Forbidden"];
            404: components["responses"]["NotFound"];
            /**
             * @description `conflict`: two-factor authentication cannot be required, because the organization's
             *     plan does not include it, because the caller has no second factor, or because Open
             *     Metrics cannot check members' second factors (no identity provider admin access is
             *     configured). Or `idempotency_key_in_use`: a request
             *     with the same `Idempotency-Key` is still being processed.
             */
            409: {
                headers: {
                    "X-Request-Id": components["headers"]["X-Request-Id"];
                    [name: string]: unknown;
                };
                content: {
                    "application/problem+json": components["schemas"]["ProblemDetails"];
                };
            };
            422: components["responses"]["InvalidBody"];
            429: components["responses"]["TooManyRequests"];
            500: components["responses"]["InternalError"];
            503: components["responses"]["ServiceUnavailable"];
        };
    };
    listSites: {
        parameters: {
            query?: {
                /** @description Maximum number of items on the page. */
                limit?: components["parameters"]["Limit"];
                /** @description The `next_cursor` of the previous page. Omit it for the first page. */
                cursor?: components["parameters"]["Cursor"];
            };
            header?: never;
            path: {
                /**
                 * @description The organization's ID.
                 * @example 0193b9e8-4f10-7a21-9b32-0c4d5e6f7a80
                 */
                organization_id: components["parameters"]["OrganizationId"];
            };
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description One page of sites. */
            200: {
                headers: {
                    "X-Request-Id": components["headers"]["X-Request-Id"];
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["SitePage"];
                };
            };
            400: components["responses"]["BadRequest"];
            401: components["responses"]["Unauthenticated"];
            404: components["responses"]["NotFound"];
            422: components["responses"]["InvalidQuery"];
            429: components["responses"]["TooManyRequests"];
            500: components["responses"]["InternalError"];
            503: components["responses"]["ServiceUnavailable"];
        };
    };
    createSite: {
        parameters: {
            query?: never;
            header?: {
                /**
                 * @description A unique value for this request, for example a UUID. Send the same value when retrying
                 *     after a timeout or network error, so the change happens only once. Kept for 24 hours.
                 * @example 6f1c2b8e-3d4a-4e5f-9a0b-1c2d3e4f5a6b
                 */
                "Idempotency-Key"?: components["parameters"]["Idempotency-Key"];
            };
            path: {
                /**
                 * @description The organization's ID.
                 * @example 0193b9e8-4f10-7a21-9b32-0c4d5e6f7a80
                 */
                organization_id: components["parameters"]["OrganizationId"];
            };
            cookie?: never;
        };
        requestBody: {
            content: {
                "application/json": components["schemas"]["SiteCreate"];
            };
        };
        responses: {
            /** @description The site was created. */
            201: {
                headers: {
                    "X-Request-Id": components["headers"]["X-Request-Id"];
                    /** @description Path of the new site. */
                    Location?: string;
                    "Idempotency-Replayed": components["headers"]["Idempotency-Replayed"];
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["Site"];
                };
            };
            400: components["responses"]["BadRequest"];
            401: components["responses"]["Unauthenticated"];
            403: components["responses"]["Forbidden"];
            404: components["responses"]["NotFound"];
            409: components["responses"]["Conflict"];
            422: components["responses"]["InvalidBody"];
            429: components["responses"]["TooManyRequests"];
            500: components["responses"]["InternalError"];
            503: components["responses"]["ServiceUnavailable"];
        };
    };
    getSite: {
        parameters: {
            query?: never;
            header?: never;
            path: {
                /**
                 * @description The site's ID.
                 * @example 0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01
                 */
                site_id: components["parameters"]["SiteId"];
            };
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description The site. */
            200: {
                headers: {
                    "X-Request-Id": components["headers"]["X-Request-Id"];
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["Site"];
                };
            };
            401: components["responses"]["Unauthenticated"];
            404: components["responses"]["NotFound"];
            429: components["responses"]["TooManyRequests"];
            500: components["responses"]["InternalError"];
            503: components["responses"]["ServiceUnavailable"];
        };
    };
    deleteSite: {
        parameters: {
            query?: never;
            header?: {
                /**
                 * @description A unique value for this request, for example a UUID. Send the same value when retrying
                 *     after a timeout or network error, so the change happens only once. Kept for 24 hours.
                 * @example 6f1c2b8e-3d4a-4e5f-9a0b-1c2d3e4f5a6b
                 */
                "Idempotency-Key"?: components["parameters"]["Idempotency-Key"];
            };
            path: {
                /**
                 * @description The site's ID.
                 * @example 0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01
                 */
                site_id: components["parameters"]["SiteId"];
            };
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description The deletion request was created. The site is already hidden and its keys disabled. */
            202: {
                headers: {
                    "X-Request-Id": components["headers"]["X-Request-Id"];
                    /** @description Path of the deletion request, to follow its progress. */
                    Location?: string;
                    "Idempotency-Replayed": components["headers"]["Idempotency-Replayed"];
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["DeletionRequest"];
                };
            };
            401: components["responses"]["Unauthenticated"];
            403: components["responses"]["Forbidden"];
            404: components["responses"]["NotFound"];
            409: components["responses"]["IdempotencyKeyInUse"];
            422: components["responses"]["IdempotencyKeyReused"];
            429: components["responses"]["TooManyRequests"];
            500: components["responses"]["InternalError"];
            503: components["responses"]["ServiceUnavailable"];
        };
    };
    updateSite: {
        parameters: {
            query?: never;
            header?: {
                /**
                 * @description A unique value for this request, for example a UUID. Send the same value when retrying
                 *     after a timeout or network error, so the change happens only once. Kept for 24 hours.
                 * @example 6f1c2b8e-3d4a-4e5f-9a0b-1c2d3e4f5a6b
                 */
                "Idempotency-Key"?: components["parameters"]["Idempotency-Key"];
            };
            path: {
                /**
                 * @description The site's ID.
                 * @example 0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01
                 */
                site_id: components["parameters"]["SiteId"];
            };
            cookie?: never;
        };
        requestBody: {
            content: {
                "application/json": components["schemas"]["SiteUpdate"];
            };
        };
        responses: {
            /** @description The updated site. */
            200: {
                headers: {
                    "X-Request-Id": components["headers"]["X-Request-Id"];
                    "Idempotency-Replayed": components["headers"]["Idempotency-Replayed"];
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["Site"];
                };
            };
            400: components["responses"]["BadRequest"];
            401: components["responses"]["Unauthenticated"];
            403: components["responses"]["Forbidden"];
            404: components["responses"]["NotFound"];
            409: components["responses"]["IdempotencyKeyInUse"];
            422: components["responses"]["InvalidBody"];
            429: components["responses"]["TooManyRequests"];
            500: components["responses"]["InternalError"];
            503: components["responses"]["ServiceUnavailable"];
        };
    };
    getSitePrivacy: {
        parameters: {
            query?: never;
            header?: never;
            path: {
                /**
                 * @description The site's ID.
                 * @example 0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01
                 */
                site_id: components["parameters"]["SiteId"];
            };
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description The site's privacy settings. */
            200: {
                headers: {
                    "X-Request-Id": components["headers"]["X-Request-Id"];
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["SitePrivacy"];
                };
            };
            401: components["responses"]["Unauthenticated"];
            404: components["responses"]["NotFound"];
            429: components["responses"]["TooManyRequests"];
            500: components["responses"]["InternalError"];
            503: components["responses"]["ServiceUnavailable"];
        };
    };
    updateSitePrivacy: {
        parameters: {
            query?: never;
            header?: {
                /**
                 * @description A unique value for this request, for example a UUID. Send the same value when retrying
                 *     after a timeout or network error, so the change happens only once. Kept for 24 hours.
                 * @example 6f1c2b8e-3d4a-4e5f-9a0b-1c2d3e4f5a6b
                 */
                "Idempotency-Key"?: components["parameters"]["Idempotency-Key"];
            };
            path: {
                /**
                 * @description The site's ID.
                 * @example 0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01
                 */
                site_id: components["parameters"]["SiteId"];
            };
            cookie?: never;
        };
        requestBody: {
            content: {
                "application/json": components["schemas"]["SitePrivacyUpdate"];
            };
        };
        responses: {
            /** @description The updated privacy settings. */
            200: {
                headers: {
                    "X-Request-Id": components["headers"]["X-Request-Id"];
                    "Idempotency-Replayed": components["headers"]["Idempotency-Replayed"];
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["SitePrivacy"];
                };
            };
            400: components["responses"]["BadRequest"];
            401: components["responses"]["Unauthenticated"];
            403: components["responses"]["Forbidden"];
            404: components["responses"]["NotFound"];
            409: components["responses"]["IdempotencyKeyInUse"];
            422: components["responses"]["InvalidBody"];
            429: components["responses"]["TooManyRequests"];
            500: components["responses"]["InternalError"];
            503: components["responses"]["ServiceUnavailable"];
        };
    };
    listHostnames: {
        parameters: {
            query?: never;
            header?: never;
            path: {
                /**
                 * @description The site's ID.
                 * @example 0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01
                 */
                site_id: components["parameters"]["SiteId"];
            };
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description The site's hostnames. */
            200: {
                headers: {
                    "X-Request-Id": components["headers"]["X-Request-Id"];
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["HostnameList"];
                };
            };
            401: components["responses"]["Unauthenticated"];
            404: components["responses"]["NotFound"];
            429: components["responses"]["TooManyRequests"];
            500: components["responses"]["InternalError"];
            503: components["responses"]["ServiceUnavailable"];
        };
    };
    addHostname: {
        parameters: {
            query?: never;
            header?: {
                /**
                 * @description A unique value for this request, for example a UUID. Send the same value when retrying
                 *     after a timeout or network error, so the change happens only once. Kept for 24 hours.
                 * @example 6f1c2b8e-3d4a-4e5f-9a0b-1c2d3e4f5a6b
                 */
                "Idempotency-Key"?: components["parameters"]["Idempotency-Key"];
            };
            path: {
                /**
                 * @description The site's ID.
                 * @example 0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01
                 */
                site_id: components["parameters"]["SiteId"];
            };
            cookie?: never;
        };
        requestBody: {
            content: {
                "application/json": components["schemas"]["HostnameCreate"];
            };
        };
        responses: {
            /** @description The hostname was added. */
            201: {
                headers: {
                    "X-Request-Id": components["headers"]["X-Request-Id"];
                    "Idempotency-Replayed": components["headers"]["Idempotency-Replayed"];
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["Hostname"];
                };
            };
            400: components["responses"]["BadRequest"];
            401: components["responses"]["Unauthenticated"];
            403: components["responses"]["Forbidden"];
            404: components["responses"]["NotFound"];
            409: components["responses"]["Conflict"];
            422: components["responses"]["InvalidBody"];
            429: components["responses"]["TooManyRequests"];
            500: components["responses"]["InternalError"];
            503: components["responses"]["ServiceUnavailable"];
        };
    };
    removeHostname: {
        parameters: {
            query?: never;
            header?: {
                /**
                 * @description A unique value for this request, for example a UUID. Send the same value when retrying
                 *     after a timeout or network error, so the change happens only once. Kept for 24 hours.
                 * @example 6f1c2b8e-3d4a-4e5f-9a0b-1c2d3e4f5a6b
                 */
                "Idempotency-Key"?: components["parameters"]["Idempotency-Key"];
            };
            path: {
                /**
                 * @description The site's ID.
                 * @example 0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01
                 */
                site_id: components["parameters"]["SiteId"];
                /**
                 * @description The hostname to remove, matched case-insensitively.
                 * @example www.shop.example.com
                 */
                hostname: components["schemas"]["HostnameValue"];
            };
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description The hostname was removed. */
            204: {
                headers: {
                    "X-Request-Id": components["headers"]["X-Request-Id"];
                    "Idempotency-Replayed": components["headers"]["Idempotency-Replayed"];
                    [name: string]: unknown;
                };
                content?: never;
            };
            401: components["responses"]["Unauthenticated"];
            403: components["responses"]["Forbidden"];
            404: components["responses"]["NotFound"];
            409: components["responses"]["Conflict"];
            422: components["responses"]["IdempotencyKeyReused"];
            429: components["responses"]["TooManyRequests"];
            500: components["responses"]["InternalError"];
            503: components["responses"]["ServiceUnavailable"];
        };
    };
    listTrackingKeys: {
        parameters: {
            query?: never;
            header?: never;
            path: {
                /**
                 * @description The site's ID.
                 * @example 0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01
                 */
                site_id: components["parameters"]["SiteId"];
            };
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description The site's tracking keys. */
            200: {
                headers: {
                    "X-Request-Id": components["headers"]["X-Request-Id"];
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["TrackingKeyList"];
                };
            };
            401: components["responses"]["Unauthenticated"];
            404: components["responses"]["NotFound"];
            429: components["responses"]["TooManyRequests"];
            500: components["responses"]["InternalError"];
            503: components["responses"]["ServiceUnavailable"];
        };
    };
    listEnvironments: {
        parameters: {
            query?: never;
            header?: never;
            path: {
                /**
                 * @description The site's ID.
                 * @example 0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01
                 */
                site_id: components["parameters"]["SiteId"];
            };
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description The site's environments. */
            200: {
                headers: {
                    "X-Request-Id": components["headers"]["X-Request-Id"];
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["EnvironmentList"];
                };
            };
            401: components["responses"]["Unauthenticated"];
            404: components["responses"]["NotFound"];
            429: components["responses"]["TooManyRequests"];
            500: components["responses"]["InternalError"];
            503: components["responses"]["ServiceUnavailable"];
        };
    };
    createEnvironment: {
        parameters: {
            query?: never;
            header?: {
                /**
                 * @description A unique value for this request, for example a UUID. Send the same value when retrying
                 *     after a timeout or network error, so the change happens only once. Kept for 24 hours.
                 * @example 6f1c2b8e-3d4a-4e5f-9a0b-1c2d3e4f5a6b
                 */
                "Idempotency-Key"?: components["parameters"]["Idempotency-Key"];
            };
            path: {
                /**
                 * @description The site's ID.
                 * @example 0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01
                 */
                site_id: components["parameters"]["SiteId"];
            };
            cookie?: never;
        };
        requestBody: {
            content: {
                "application/json": components["schemas"]["EnvironmentCreate"];
            };
        };
        responses: {
            /** @description The environment was added; this is its tracking key. */
            201: {
                headers: {
                    "X-Request-Id": components["headers"]["X-Request-Id"];
                    "Idempotency-Replayed": components["headers"]["Idempotency-Replayed"];
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["TrackingKey"];
                };
            };
            400: components["responses"]["BadRequest"];
            401: components["responses"]["Unauthenticated"];
            403: components["responses"]["Forbidden"];
            404: components["responses"]["NotFound"];
            409: components["responses"]["Conflict"];
            422: components["responses"]["InvalidBody"];
            429: components["responses"]["TooManyRequests"];
            500: components["responses"]["InternalError"];
            503: components["responses"]["ServiceUnavailable"];
        };
    };
    deleteEnvironment: {
        parameters: {
            query?: never;
            header?: {
                /**
                 * @description A unique value for this request, for example a UUID. Send the same value when retrying
                 *     after a timeout or network error, so the change happens only once. Kept for 24 hours.
                 * @example 6f1c2b8e-3d4a-4e5f-9a0b-1c2d3e4f5a6b
                 */
                "Idempotency-Key"?: components["parameters"]["Idempotency-Key"];
            };
            path: {
                /**
                 * @description The site's ID.
                 * @example 0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01
                 */
                site_id: components["parameters"]["SiteId"];
                /**
                 * @description The environment to change or delete. An environment the site does not have returns `404`.
                 * @example production
                 */
                environment: components["schemas"]["EnvironmentName"];
            };
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description The environment was deleted and the deletion of its data requested. */
            202: {
                headers: {
                    "X-Request-Id": components["headers"]["X-Request-Id"];
                    /** @description Path of the deletion request, to follow its progress. */
                    Location?: string;
                    "Idempotency-Replayed": components["headers"]["Idempotency-Replayed"];
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["DeletionRequest"];
                };
            };
            401: components["responses"]["Unauthenticated"];
            403: components["responses"]["Forbidden"];
            404: components["responses"]["NotFound"];
            409: components["responses"]["Conflict"];
            422: components["responses"]["IdempotencyKeyReused"];
            429: components["responses"]["TooManyRequests"];
            500: components["responses"]["InternalError"];
            503: components["responses"]["ServiceUnavailable"];
        };
    };
    updateEnvironment: {
        parameters: {
            query?: never;
            header?: {
                /**
                 * @description A unique value for this request, for example a UUID. Send the same value when retrying
                 *     after a timeout or network error, so the change happens only once. Kept for 24 hours.
                 * @example 6f1c2b8e-3d4a-4e5f-9a0b-1c2d3e4f5a6b
                 */
                "Idempotency-Key"?: components["parameters"]["Idempotency-Key"];
            };
            path: {
                /**
                 * @description The site's ID.
                 * @example 0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01
                 */
                site_id: components["parameters"]["SiteId"];
                /**
                 * @description The environment to change or delete. An environment the site does not have returns `404`.
                 * @example production
                 */
                environment: components["schemas"]["EnvironmentName"];
            };
            cookie?: never;
        };
        requestBody: {
            content: {
                "application/json": components["schemas"]["EnvironmentUpdate"];
            };
        };
        responses: {
            /** @description The updated environment. */
            200: {
                headers: {
                    "X-Request-Id": components["headers"]["X-Request-Id"];
                    "Idempotency-Replayed": components["headers"]["Idempotency-Replayed"];
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["Environment"];
                };
            };
            400: components["responses"]["BadRequest"];
            401: components["responses"]["Unauthenticated"];
            403: components["responses"]["Forbidden"];
            404: components["responses"]["NotFound"];
            422: components["responses"]["InvalidBody"];
            429: components["responses"]["TooManyRequests"];
            500: components["responses"]["InternalError"];
            503: components["responses"]["ServiceUnavailable"];
        };
    };
    rotateTrackingKey: {
        parameters: {
            query?: never;
            header?: {
                /**
                 * @description A unique value for this request, for example a UUID. Send the same value when retrying
                 *     after a timeout or network error, so the change happens only once. Kept for 24 hours.
                 * @example 6f1c2b8e-3d4a-4e5f-9a0b-1c2d3e4f5a6b
                 */
                "Idempotency-Key"?: components["parameters"]["Idempotency-Key"];
            };
            path: {
                /**
                 * @description The site's ID.
                 * @example 0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01
                 */
                site_id: components["parameters"]["SiteId"];
                /**
                 * @description The environment whose key is replaced. An environment the site does not have returns `404`.
                 * @example production
                 */
                environment: components["schemas"]["EnvironmentName"];
            };
            cookie?: never;
        };
        requestBody?: {
            content: {
                "application/json": components["schemas"]["TrackingKeyRotate"];
            };
        };
        responses: {
            /** @description The new key, and the previous key while it still works. */
            200: {
                headers: {
                    "X-Request-Id": components["headers"]["X-Request-Id"];
                    "Idempotency-Replayed": components["headers"]["Idempotency-Replayed"];
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["TrackingKey"];
                };
            };
            400: components["responses"]["BadRequest"];
            401: components["responses"]["Unauthenticated"];
            403: components["responses"]["Forbidden"];
            404: components["responses"]["NotFound"];
            409: components["responses"]["IdempotencyKeyInUse"];
            422: components["responses"]["InvalidBody"];
            429: components["responses"]["TooManyRequests"];
            500: components["responses"]["InternalError"];
            503: components["responses"]["ServiceUnavailable"];
        };
    };
    getInstallation: {
        parameters: {
            query?: never;
            header?: never;
            path: {
                /**
                 * @description The site's ID.
                 * @example 0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01
                 */
                site_id: components["parameters"]["SiteId"];
            };
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description The installation status. */
            200: {
                headers: {
                    "X-Request-Id": components["headers"]["X-Request-Id"];
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["Installation"];
                };
            };
            401: components["responses"]["Unauthenticated"];
            404: components["responses"]["NotFound"];
            429: components["responses"]["TooManyRequests"];
            500: components["responses"]["InternalError"];
            503: components["responses"]["ServiceUnavailable"];
        };
    };
    getStatsAggregate: {
        parameters: {
            query?: {
                /** @description The environment to report on; `production` if omitted. An environment the site does not have returns `404`. */
                environment?: components["parameters"]["Environment"];
                /** @description The range of local dates; see the Stats tag. With `custom`, `from` and `to` are required. */
                range?: components["parameters"]["Range"];
                /**
                 * @description First local date of a `custom` range. Not allowed with other ranges.
                 * @example 2026-11-14
                 */
                from?: components["parameters"]["From"];
                /**
                 * @description Last local date of a `custom` range, included. Not allowed with other ranges.
                 * @example 2026-12-13
                 */
                to?: components["parameters"]["To"];
                /**
                 * @description A filter, `dimension:operator:value`; repeat for more, all of which must match. See the
                 *     Stats tag for the dimensions, operators and what a filter counts.
                 * @example [
                 *       "country:is:DE",
                 *       "page:contains:/docs"
                 *     ]
                 */
                filter?: components["parameters"]["Filter"];
                /**
                 * @description Also return the numbers of a comparison range; see the Stats tag. With `custom`,
                 *     `compare_from` and `compare_to` are required.
                 */
                compare?: components["parameters"]["Compare"];
                /**
                 * @description First local date of a `custom` comparison. Not allowed with other comparisons.
                 * @example 2025-11-14
                 */
                compare_from?: components["parameters"]["CompareFrom"];
                /**
                 * @description Last local date of a `custom` comparison, included. Not allowed with other comparisons.
                 * @example 2025-12-13
                 */
                compare_to?: components["parameters"]["CompareTo"];
                /**
                 * @description Comma-separated metrics to return. Default all.
                 * @example [
                 *       "visitors",
                 *       "pageviews"
                 *     ]
                 */
                metrics?: components["schemas"]["AggregateMetric"][];
            };
            header?: never;
            path: {
                /**
                 * @description The site's ID.
                 * @example 0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01
                 */
                site_id: components["parameters"]["SiteId"];
            };
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description The totals. */
            200: {
                headers: {
                    "X-Request-Id": components["headers"]["X-Request-Id"];
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["StatsAggregate"];
                };
            };
            400: components["responses"]["BadRequest"];
            401: components["responses"]["Unauthenticated"];
            403: components["responses"]["InsufficientScope"];
            404: components["responses"]["NotFound"];
            422: components["responses"]["InvalidStatsQuery"];
            429: components["responses"]["TooManyRequests"];
            500: components["responses"]["InternalError"];
            503: components["responses"]["ServiceUnavailable"];
        };
    };
    getStatsTimeseries: {
        parameters: {
            query?: {
                /** @description The environment to report on; `production` if omitted. An environment the site does not have returns `404`. */
                environment?: components["parameters"]["Environment"];
                /** @description The range of local dates; see the Stats tag. With `custom`, `from` and `to` are required. */
                range?: components["parameters"]["Range"];
                /**
                 * @description First local date of a `custom` range. Not allowed with other ranges.
                 * @example 2026-11-14
                 */
                from?: components["parameters"]["From"];
                /**
                 * @description Last local date of a `custom` range, included. Not allowed with other ranges.
                 * @example 2026-12-13
                 */
                to?: components["parameters"]["To"];
                /**
                 * @description A filter, `dimension:operator:value`; repeat for more, all of which must match. See the
                 *     Stats tag for the dimensions, operators and what a filter counts.
                 * @example [
                 *       "country:is:DE",
                 *       "page:contains:/docs"
                 *     ]
                 */
                filter?: components["parameters"]["Filter"];
                /**
                 * @description Also return the numbers of a comparison range; see the Stats tag. With `custom`,
                 *     `compare_from` and `compare_to` are required.
                 */
                compare?: components["parameters"]["Compare"];
                /**
                 * @description First local date of a `custom` comparison. Not allowed with other comparisons.
                 * @example 2025-11-14
                 */
                compare_from?: components["parameters"]["CompareFrom"];
                /**
                 * @description Last local date of a `custom` comparison, included. Not allowed with other comparisons.
                 * @example 2025-12-13
                 */
                compare_to?: components["parameters"]["CompareTo"];
                /** @description Length of each point. `hour` is allowed for ranges of at most 7 local dates. */
                interval?: "day" | "hour";
                /**
                 * @description Comma-separated metrics to return. Default all.
                 * @example [
                 *       "visitors",
                 *       "pageviews"
                 *     ]
                 */
                metrics?: components["schemas"]["TimeseriesMetric"][];
            };
            header?: never;
            path: {
                /**
                 * @description The site's ID.
                 * @example 0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01
                 */
                site_id: components["parameters"]["SiteId"];
            };
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description The points. */
            200: {
                headers: {
                    "X-Request-Id": components["headers"]["X-Request-Id"];
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["StatsTimeseries"];
                };
            };
            400: components["responses"]["BadRequest"];
            401: components["responses"]["Unauthenticated"];
            403: components["responses"]["InsufficientScope"];
            404: components["responses"]["NotFound"];
            422: components["responses"]["InvalidStatsQuery"];
            429: components["responses"]["TooManyRequests"];
            500: components["responses"]["InternalError"];
            503: components["responses"]["ServiceUnavailable"];
        };
    };
    getStatsBreakdown: {
        parameters: {
            query: {
                /** @description The environment to report on; `production` if omitted. An environment the site does not have returns `404`. */
                environment?: components["parameters"]["Environment"];
                /** @description The range of local dates; see the Stats tag. With `custom`, `from` and `to` are required. */
                range?: components["parameters"]["Range"];
                /**
                 * @description First local date of a `custom` range. Not allowed with other ranges.
                 * @example 2026-11-14
                 */
                from?: components["parameters"]["From"];
                /**
                 * @description Last local date of a `custom` range, included. Not allowed with other ranges.
                 * @example 2026-12-13
                 */
                to?: components["parameters"]["To"];
                /**
                 * @description A filter, `dimension:operator:value`; repeat for more, all of which must match. See the
                 *     Stats tag for the dimensions, operators and what a filter counts.
                 * @example [
                 *       "country:is:DE",
                 *       "page:contains:/docs"
                 *     ]
                 */
                filter?: components["parameters"]["Filter"];
                /**
                 * @description The dimension to group by.
                 * @example page
                 */
                dimension: components["schemas"]["Dimension"];
                /**
                 * @description What is grouped: `pageviews` (the default), or `visits` by the value of their first event,
                 *     for the acquisition dimensions only (see the description). Another dimension with `visits`
                 *     is refused with `validation_failed`.
                 */
                count?: "pageviews" | "visits";
                /** @description Maximum number of rows on the page. */
                limit?: components["parameters"]["BreakdownLimit"];
                /** @description The `next_cursor` of the previous page. Omit it for the first page. */
                cursor?: components["parameters"]["Cursor"];
            };
            header?: never;
            path: {
                /**
                 * @description The site's ID.
                 * @example 0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01
                 */
                site_id: components["parameters"]["SiteId"];
            };
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description One page of rows. */
            200: {
                headers: {
                    "X-Request-Id": components["headers"]["X-Request-Id"];
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["StatsBreakdown"];
                };
            };
            400: components["responses"]["BadRequest"];
            401: components["responses"]["Unauthenticated"];
            403: components["responses"]["InsufficientScope"];
            404: components["responses"]["NotFound"];
            422: components["responses"]["InvalidStatsQuery"];
            429: components["responses"]["TooManyRequests"];
            500: components["responses"]["InternalError"];
            503: components["responses"]["ServiceUnavailable"];
        };
    };
    getStatsEvents: {
        parameters: {
            query?: {
                /** @description The environment to report on; `production` if omitted. An environment the site does not have returns `404`. */
                environment?: components["parameters"]["Environment"];
                /** @description The range of local dates; see the Stats tag. With `custom`, `from` and `to` are required. */
                range?: components["parameters"]["Range"];
                /**
                 * @description First local date of a `custom` range. Not allowed with other ranges.
                 * @example 2026-11-14
                 */
                from?: components["parameters"]["From"];
                /**
                 * @description Last local date of a `custom` range, included. Not allowed with other ranges.
                 * @example 2026-12-13
                 */
                to?: components["parameters"]["To"];
                /**
                 * @description A filter, `dimension:operator:value`; repeat for more, all of which must match. See the
                 *     Stats tag for the dimensions, operators and what a filter counts.
                 * @example [
                 *       "country:is:DE",
                 *       "page:contains:/docs"
                 *     ]
                 */
                filter?: components["parameters"]["Filter"];
                /** @description Maximum number of rows on the page. */
                limit?: components["parameters"]["BreakdownLimit"];
                /** @description The `next_cursor` of the previous page. Omit it for the first page. */
                cursor?: components["parameters"]["Cursor"];
            };
            header?: never;
            path: {
                /**
                 * @description The site's ID.
                 * @example 0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01
                 */
                site_id: components["parameters"]["SiteId"];
            };
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description One page of rows. */
            200: {
                headers: {
                    "X-Request-Id": components["headers"]["X-Request-Id"];
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["StatsEvents"];
                };
            };
            400: components["responses"]["BadRequest"];
            401: components["responses"]["Unauthenticated"];
            403: components["responses"]["InsufficientScope"];
            404: components["responses"]["NotFound"];
            422: components["responses"]["InvalidStatsQuery"];
            429: components["responses"]["TooManyRequests"];
            500: components["responses"]["InternalError"];
            503: components["responses"]["ServiceUnavailable"];
        };
    };
    getStatsPages: {
        parameters: {
            query?: {
                /** @description The environment to report on; `production` if omitted. An environment the site does not have returns `404`. */
                environment?: components["parameters"]["Environment"];
                /** @description The range of local dates; see the Stats tag. With `custom`, `from` and `to` are required. */
                range?: components["parameters"]["Range"];
                /**
                 * @description First local date of a `custom` range. Not allowed with other ranges.
                 * @example 2026-11-14
                 */
                from?: components["parameters"]["From"];
                /**
                 * @description Last local date of a `custom` range, included. Not allowed with other ranges.
                 * @example 2026-12-13
                 */
                to?: components["parameters"]["To"];
                /**
                 * @description A filter, `dimension:operator:value`; repeat for more, all of which must match. See the
                 *     Stats tag for the dimensions, operators and what a filter counts.
                 * @example [
                 *       "country:is:DE",
                 *       "page:contains:/docs"
                 *     ]
                 */
                filter?: components["parameters"]["Filter"];
                /** @description The column to sort by. */
                sort?: components["schemas"]["PageSort"];
                /** @description Maximum number of rows on the page. */
                limit?: components["parameters"]["BreakdownLimit"];
                /** @description The `next_cursor` of the previous page. Omit it for the first page. */
                cursor?: components["parameters"]["Cursor"];
            };
            header?: never;
            path: {
                /**
                 * @description The site's ID.
                 * @example 0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01
                 */
                site_id: components["parameters"]["SiteId"];
            };
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description One page of rows. */
            200: {
                headers: {
                    "X-Request-Id": components["headers"]["X-Request-Id"];
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["StatsPages"];
                };
            };
            400: components["responses"]["BadRequest"];
            401: components["responses"]["Unauthenticated"];
            403: components["responses"]["InsufficientScope"];
            404: components["responses"]["NotFound"];
            422: components["responses"]["InvalidStatsQuery"];
            429: components["responses"]["TooManyRequests"];
            500: components["responses"]["InternalError"];
            503: components["responses"]["ServiceUnavailable"];
        };
    };
    getStatsRealtime: {
        parameters: {
            query?: {
                /** @description The environment to report on; `production` if omitted. An environment the site does not have returns `404`. */
                environment?: components["parameters"]["Environment"];
            };
            header?: never;
            path: {
                /**
                 * @description The site's ID.
                 * @example 0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01
                 */
                site_id: components["parameters"]["SiteId"];
            };
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description The current number. */
            200: {
                headers: {
                    "X-Request-Id": components["headers"]["X-Request-Id"];
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["StatsRealtime"];
                };
            };
            400: components["responses"]["BadRequest"];
            401: components["responses"]["Unauthenticated"];
            403: components["responses"]["InsufficientScope"];
            404: components["responses"]["NotFound"];
            422: components["responses"]["InvalidQuery"];
            429: components["responses"]["TooManyRequests"];
            500: components["responses"]["InternalError"];
            503: components["responses"]["ServiceUnavailable"];
        };
    };
    getStatsLive: {
        parameters: {
            query?: {
                /** @description The environment to report on; `production` if omitted. An environment the site does not have returns `404`. */
                environment?: components["parameters"]["Environment"];
                /**
                 * @description A filter, `dimension:operator:value`; repeat for more, all of which must match. See the
                 *     Stats tag for the dimensions, operators and what a filter counts.
                 * @example [
                 *       "country:is:DE",
                 *       "page:contains:/docs"
                 *     ]
                 */
                filter?: components["parameters"]["Filter"];
            };
            header?: never;
            path: {
                /**
                 * @description The site's ID.
                 * @example 0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01
                 */
                site_id: components["parameters"]["SiteId"];
            };
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description The live activity. */
            200: {
                headers: {
                    "X-Request-Id": components["headers"]["X-Request-Id"];
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["StatsLive"];
                };
            };
            400: components["responses"]["BadRequest"];
            401: components["responses"]["Unauthenticated"];
            403: components["responses"]["InsufficientScope"];
            404: components["responses"]["NotFound"];
            422: components["responses"]["InvalidQuery"];
            429: components["responses"]["TooManyRequests"];
            500: components["responses"]["InternalError"];
            503: components["responses"]["ServiceUnavailable"];
        };
    };
    getStatsConversions: {
        parameters: {
            query?: {
                /** @description The environment to report on; `production` if omitted. An environment the site does not have returns `404`. */
                environment?: components["parameters"]["Environment"];
                /** @description The range of local dates; see the Stats tag. With `custom`, `from` and `to` are required. */
                range?: components["parameters"]["Range"];
                /**
                 * @description First local date of a `custom` range. Not allowed with other ranges.
                 * @example 2026-11-14
                 */
                from?: components["parameters"]["From"];
                /**
                 * @description Last local date of a `custom` range, included. Not allowed with other ranges.
                 * @example 2026-12-13
                 */
                to?: components["parameters"]["To"];
                /**
                 * @description A filter, `dimension:operator:value`; repeat for more, all of which must match. See the
                 *     Stats tag for the dimensions, operators and what a filter counts.
                 * @example [
                 *       "country:is:DE",
                 *       "page:contains:/docs"
                 *     ]
                 */
                filter?: components["parameters"]["Filter"];
                /**
                 * @description Also return the numbers of a comparison range; see the Stats tag. With `custom`,
                 *     `compare_from` and `compare_to` are required.
                 */
                compare?: components["parameters"]["Compare"];
                /**
                 * @description First local date of a `custom` comparison. Not allowed with other comparisons.
                 * @example 2025-11-14
                 */
                compare_from?: components["parameters"]["CompareFrom"];
                /**
                 * @description Last local date of a `custom` comparison, included. Not allowed with other comparisons.
                 * @example 2025-12-13
                 */
                compare_to?: components["parameters"]["CompareTo"];
            };
            header?: never;
            path: {
                /**
                 * @description The site's ID.
                 * @example 0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01
                 */
                site_id: components["parameters"]["SiteId"];
            };
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description The conversions of each goal. */
            200: {
                headers: {
                    "X-Request-Id": components["headers"]["X-Request-Id"];
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["StatsConversions"];
                };
            };
            400: components["responses"]["BadRequest"];
            401: components["responses"]["Unauthenticated"];
            403: components["responses"]["InsufficientScope"];
            404: components["responses"]["NotFound"];
            422: components["responses"]["InvalidStatsQuery"];
            429: components["responses"]["TooManyRequests"];
            500: components["responses"]["InternalError"];
            503: components["responses"]["ServiceUnavailable"];
        };
    };
    getStatsRevenue: {
        parameters: {
            query?: {
                /** @description The environment to report on; `production` if omitted. An environment the site does not have returns `404`. */
                environment?: components["parameters"]["Environment"];
                /** @description The range of local dates; see the Stats tag. With `custom`, `from` and `to` are required. */
                range?: components["parameters"]["Range"];
                /**
                 * @description First local date of a `custom` range. Not allowed with other ranges.
                 * @example 2026-11-14
                 */
                from?: components["parameters"]["From"];
                /**
                 * @description Last local date of a `custom` range, included. Not allowed with other ranges.
                 * @example 2026-12-13
                 */
                to?: components["parameters"]["To"];
                /**
                 * @description A filter, `dimension:operator:value`; repeat for more, all of which must match. See the
                 *     Stats tag for the dimensions, operators and what a filter counts.
                 * @example [
                 *       "country:is:DE",
                 *       "page:contains:/docs"
                 *     ]
                 */
                filter?: components["parameters"]["Filter"];
                /**
                 * @description Also return the numbers of a comparison range; see the Stats tag. With `custom`,
                 *     `compare_from` and `compare_to` are required.
                 */
                compare?: components["parameters"]["Compare"];
                /**
                 * @description First local date of a `custom` comparison. Not allowed with other comparisons.
                 * @example 2025-11-14
                 */
                compare_from?: components["parameters"]["CompareFrom"];
                /**
                 * @description Last local date of a `custom` comparison, included. Not allowed with other comparisons.
                 * @example 2025-12-13
                 */
                compare_to?: components["parameters"]["CompareTo"];
            };
            header?: never;
            path: {
                /**
                 * @description The site's ID.
                 * @example 0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01
                 */
                site_id: components["parameters"]["SiteId"];
            };
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description The revenue of the range. */
            200: {
                headers: {
                    "X-Request-Id": components["headers"]["X-Request-Id"];
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["StatsRevenue"];
                };
            };
            400: components["responses"]["BadRequest"];
            401: components["responses"]["Unauthenticated"];
            403: components["responses"]["InsufficientScope"];
            404: components["responses"]["NotFound"];
            422: components["responses"]["InvalidStatsQuery"];
            429: components["responses"]["TooManyRequests"];
            500: components["responses"]["InternalError"];
            503: components["responses"]["ServiceUnavailable"];
        };
    };
    getReportResults: {
        parameters: {
            query?: never;
            header?: never;
            path: {
                /**
                 * @description The site's ID.
                 * @example 0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01
                 */
                site_id: components["parameters"]["SiteId"];
                /**
                 * @description The custom report's ID.
                 * @example 0193ba60-1c2d-7e3f-8a4b-5c6d7e8f9a0b
                 */
                report_id: components["parameters"]["ReportId"];
            };
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description The report's numbers. */
            200: {
                headers: {
                    "X-Request-Id": components["headers"]["X-Request-Id"];
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["ReportResults"];
                };
            };
            401: components["responses"]["Unauthenticated"];
            403: components["responses"]["InsufficientScope"];
            404: components["responses"]["NotFound"];
            422: components["responses"]["InvalidReport"];
            429: components["responses"]["TooManyRequests"];
            500: components["responses"]["InternalError"];
            503: components["responses"]["ServiceUnavailable"];
        };
    };
    previewReport: {
        parameters: {
            query?: never;
            header?: {
                /**
                 * @description A unique value for this request, for example a UUID. Send the same value when retrying
                 *     after a timeout or network error, so the change happens only once. Kept for 24 hours.
                 * @example 6f1c2b8e-3d4a-4e5f-9a0b-1c2d3e4f5a6b
                 */
                "Idempotency-Key"?: components["parameters"]["Idempotency-Key"];
            };
            path: {
                /**
                 * @description The site's ID.
                 * @example 0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01
                 */
                site_id: components["parameters"]["SiteId"];
            };
            cookie?: never;
        };
        requestBody: {
            content: {
                "application/json": components["schemas"]["ReportDefinition"];
            };
        };
        responses: {
            /** @description The definition's numbers. */
            200: {
                headers: {
                    "X-Request-Id": components["headers"]["X-Request-Id"];
                    "Idempotency-Replayed": components["headers"]["Idempotency-Replayed"];
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["ReportResults"];
                };
            };
            400: components["responses"]["BadRequest"];
            401: components["responses"]["Unauthenticated"];
            404: components["responses"]["NotFound"];
            422: components["responses"]["InvalidReport"];
            429: components["responses"]["TooManyRequests"];
            500: components["responses"]["InternalError"];
            503: components["responses"]["ServiceUnavailable"];
        };
    };
    getStatsFunnel: {
        parameters: {
            query?: {
                /** @description The environment to report on; `production` if omitted. An environment the site does not have returns `404`. */
                environment?: components["parameters"]["Environment"];
                /** @description The range of local dates; see the Stats tag. With `custom`, `from` and `to` are required. */
                range?: components["parameters"]["Range"];
                /**
                 * @description First local date of a `custom` range. Not allowed with other ranges.
                 * @example 2026-11-14
                 */
                from?: components["parameters"]["From"];
                /**
                 * @description Last local date of a `custom` range, included. Not allowed with other ranges.
                 * @example 2026-12-13
                 */
                to?: components["parameters"]["To"];
                /**
                 * @description A filter, `dimension:operator:value`; repeat for more, all of which must match. See the
                 *     Stats tag for the dimensions, operators and what a filter counts.
                 * @example [
                 *       "country:is:DE",
                 *       "page:contains:/docs"
                 *     ]
                 */
                filter?: components["parameters"]["Filter"];
            };
            header?: never;
            path: {
                /**
                 * @description The site's ID.
                 * @example 0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01
                 */
                site_id: components["parameters"]["SiteId"];
                /**
                 * @description The funnel's ID.
                 * @example 0193ba30-7a8b-7c9d-8e0f-3a4b5c6d7e8f
                 */
                funnel_id: components["parameters"]["FunnelId"];
            };
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description The visits at each step. */
            200: {
                headers: {
                    "X-Request-Id": components["headers"]["X-Request-Id"];
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["StatsFunnel"];
                };
            };
            400: components["responses"]["BadRequest"];
            401: components["responses"]["Unauthenticated"];
            403: components["responses"]["InsufficientScope"];
            404: components["responses"]["NotFound"];
            422: components["responses"]["InvalidStatsQuery"];
            429: components["responses"]["TooManyRequests"];
            500: components["responses"]["InternalError"];
            503: components["responses"]["ServiceUnavailable"];
        };
    };
    listAlertRules: {
        parameters: {
            query?: never;
            header?: never;
            path: {
                /**
                 * @description The site's ID.
                 * @example 0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01
                 */
                site_id: components["parameters"]["SiteId"];
            };
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description The site's alert rules. */
            200: {
                headers: {
                    "X-Request-Id": components["headers"]["X-Request-Id"];
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["AlertRuleList"];
                };
            };
            401: components["responses"]["Unauthenticated"];
            404: components["responses"]["NotFound"];
            429: components["responses"]["TooManyRequests"];
            500: components["responses"]["InternalError"];
            503: components["responses"]["ServiceUnavailable"];
        };
    };
    createAlertRule: {
        parameters: {
            query?: never;
            header?: {
                /**
                 * @description A unique value for this request, for example a UUID. Send the same value when retrying
                 *     after a timeout or network error, so the change happens only once. Kept for 24 hours.
                 * @example 6f1c2b8e-3d4a-4e5f-9a0b-1c2d3e4f5a6b
                 */
                "Idempotency-Key"?: components["parameters"]["Idempotency-Key"];
            };
            path: {
                /**
                 * @description The site's ID.
                 * @example 0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01
                 */
                site_id: components["parameters"]["SiteId"];
            };
            cookie?: never;
        };
        requestBody: {
            content: {
                "application/json": components["schemas"]["AlertRuleInput"];
            };
        };
        responses: {
            /** @description The rule. */
            201: {
                headers: {
                    "X-Request-Id": components["headers"]["X-Request-Id"];
                    "Idempotency-Replayed": components["headers"]["Idempotency-Replayed"];
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["AlertRule"];
                };
            };
            400: components["responses"]["BadRequest"];
            401: components["responses"]["Unauthenticated"];
            403: components["responses"]["Forbidden"];
            404: components["responses"]["NotFound"];
            409: components["responses"]["Conflict"];
            422: components["responses"]["InvalidBody"];
            429: components["responses"]["TooManyRequests"];
            500: components["responses"]["InternalError"];
            503: components["responses"]["ServiceUnavailable"];
        };
    };
    deleteAlertRule: {
        parameters: {
            query?: never;
            header?: {
                /**
                 * @description A unique value for this request, for example a UUID. Send the same value when retrying
                 *     after a timeout or network error, so the change happens only once. Kept for 24 hours.
                 * @example 6f1c2b8e-3d4a-4e5f-9a0b-1c2d3e4f5a6b
                 */
                "Idempotency-Key"?: components["parameters"]["Idempotency-Key"];
            };
            path: {
                /**
                 * @description The site's ID.
                 * @example 0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01
                 */
                site_id: components["parameters"]["SiteId"];
                /**
                 * @description The alert rule's ID.
                 * @example 0193bb20-5e6f-7a8b-9c0d-1e2f3a4b5c6d
                 */
                alert_rule_id: components["schemas"]["Id"];
            };
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description The rule was deleted. */
            204: {
                headers: {
                    "X-Request-Id": components["headers"]["X-Request-Id"];
                    [name: string]: unknown;
                };
                content?: never;
            };
            401: components["responses"]["Unauthenticated"];
            403: components["responses"]["Forbidden"];
            404: components["responses"]["NotFound"];
            409: components["responses"]["IdempotencyKeyInUse"];
            422: components["responses"]["IdempotencyKeyReused"];
            429: components["responses"]["TooManyRequests"];
            500: components["responses"]["InternalError"];
            503: components["responses"]["ServiceUnavailable"];
        };
    };
    listGoals: {
        parameters: {
            query?: never;
            header?: never;
            path: {
                /**
                 * @description The site's ID.
                 * @example 0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01
                 */
                site_id: components["parameters"]["SiteId"];
            };
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description The site's goals. */
            200: {
                headers: {
                    "X-Request-Id": components["headers"]["X-Request-Id"];
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["GoalList"];
                };
            };
            401: components["responses"]["Unauthenticated"];
            404: components["responses"]["NotFound"];
            429: components["responses"]["TooManyRequests"];
            500: components["responses"]["InternalError"];
            503: components["responses"]["ServiceUnavailable"];
        };
    };
    createGoal: {
        parameters: {
            query?: never;
            header?: {
                /**
                 * @description A unique value for this request, for example a UUID. Send the same value when retrying
                 *     after a timeout or network error, so the change happens only once. Kept for 24 hours.
                 * @example 6f1c2b8e-3d4a-4e5f-9a0b-1c2d3e4f5a6b
                 */
                "Idempotency-Key"?: components["parameters"]["Idempotency-Key"];
            };
            path: {
                /**
                 * @description The site's ID.
                 * @example 0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01
                 */
                site_id: components["parameters"]["SiteId"];
            };
            cookie?: never;
        };
        requestBody: {
            content: {
                "application/json": components["schemas"]["GoalInput"];
            };
        };
        responses: {
            /** @description The goal was created. */
            201: {
                headers: {
                    "X-Request-Id": components["headers"]["X-Request-Id"];
                    "Idempotency-Replayed": components["headers"]["Idempotency-Replayed"];
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["Goal"];
                };
            };
            400: components["responses"]["BadRequest"];
            401: components["responses"]["Unauthenticated"];
            403: components["responses"]["Forbidden"];
            404: components["responses"]["NotFound"];
            409: components["responses"]["Conflict"];
            422: components["responses"]["InvalidBody"];
            429: components["responses"]["TooManyRequests"];
            500: components["responses"]["InternalError"];
            503: components["responses"]["ServiceUnavailable"];
        };
    };
    updateGoal: {
        parameters: {
            query?: never;
            header?: {
                /**
                 * @description A unique value for this request, for example a UUID. Send the same value when retrying
                 *     after a timeout or network error, so the change happens only once. Kept for 24 hours.
                 * @example 6f1c2b8e-3d4a-4e5f-9a0b-1c2d3e4f5a6b
                 */
                "Idempotency-Key"?: components["parameters"]["Idempotency-Key"];
            };
            path: {
                /**
                 * @description The site's ID.
                 * @example 0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01
                 */
                site_id: components["parameters"]["SiteId"];
                /**
                 * @description The goal's ID.
                 * @example 0193ba20-5e6f-7a8b-9c0d-1e2f3a4b5c6d
                 */
                goal_id: components["schemas"]["Id"];
            };
            cookie?: never;
        };
        requestBody: {
            content: {
                "application/json": components["schemas"]["GoalInput"];
            };
        };
        responses: {
            /** @description The changed goal. */
            200: {
                headers: {
                    "X-Request-Id": components["headers"]["X-Request-Id"];
                    "Idempotency-Replayed": components["headers"]["Idempotency-Replayed"];
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["Goal"];
                };
            };
            400: components["responses"]["BadRequest"];
            401: components["responses"]["Unauthenticated"];
            403: components["responses"]["Forbidden"];
            404: components["responses"]["NotFound"];
            409: components["responses"]["Conflict"];
            422: components["responses"]["InvalidBody"];
            429: components["responses"]["TooManyRequests"];
            500: components["responses"]["InternalError"];
            503: components["responses"]["ServiceUnavailable"];
        };
    };
    deleteGoal: {
        parameters: {
            query?: never;
            header?: {
                /**
                 * @description A unique value for this request, for example a UUID. Send the same value when retrying
                 *     after a timeout or network error, so the change happens only once. Kept for 24 hours.
                 * @example 6f1c2b8e-3d4a-4e5f-9a0b-1c2d3e4f5a6b
                 */
                "Idempotency-Key"?: components["parameters"]["Idempotency-Key"];
            };
            path: {
                /**
                 * @description The site's ID.
                 * @example 0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01
                 */
                site_id: components["parameters"]["SiteId"];
                /**
                 * @description The goal's ID.
                 * @example 0193ba20-5e6f-7a8b-9c0d-1e2f3a4b5c6d
                 */
                goal_id: components["schemas"]["Id"];
            };
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description The goal was deleted. */
            204: {
                headers: {
                    "X-Request-Id": components["headers"]["X-Request-Id"];
                    "Idempotency-Replayed": components["headers"]["Idempotency-Replayed"];
                    [name: string]: unknown;
                };
                content?: never;
            };
            401: components["responses"]["Unauthenticated"];
            403: components["responses"]["Forbidden"];
            404: components["responses"]["NotFound"];
            422: components["responses"]["IdempotencyKeyReused"];
            429: components["responses"]["TooManyRequests"];
            500: components["responses"]["InternalError"];
            503: components["responses"]["ServiceUnavailable"];
        };
    };
    listFunnels: {
        parameters: {
            query?: never;
            header?: never;
            path: {
                /**
                 * @description The site's ID.
                 * @example 0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01
                 */
                site_id: components["parameters"]["SiteId"];
            };
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description The site's funnels. */
            200: {
                headers: {
                    "X-Request-Id": components["headers"]["X-Request-Id"];
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["FunnelList"];
                };
            };
            401: components["responses"]["Unauthenticated"];
            404: components["responses"]["NotFound"];
            429: components["responses"]["TooManyRequests"];
            500: components["responses"]["InternalError"];
            503: components["responses"]["ServiceUnavailable"];
        };
    };
    createFunnel: {
        parameters: {
            query?: never;
            header?: {
                /**
                 * @description A unique value for this request, for example a UUID. Send the same value when retrying
                 *     after a timeout or network error, so the change happens only once. Kept for 24 hours.
                 * @example 6f1c2b8e-3d4a-4e5f-9a0b-1c2d3e4f5a6b
                 */
                "Idempotency-Key"?: components["parameters"]["Idempotency-Key"];
            };
            path: {
                /**
                 * @description The site's ID.
                 * @example 0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01
                 */
                site_id: components["parameters"]["SiteId"];
            };
            cookie?: never;
        };
        requestBody: {
            content: {
                "application/json": components["schemas"]["FunnelInput"];
            };
        };
        responses: {
            /** @description The funnel was created. */
            201: {
                headers: {
                    "X-Request-Id": components["headers"]["X-Request-Id"];
                    "Idempotency-Replayed": components["headers"]["Idempotency-Replayed"];
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["Funnel"];
                };
            };
            400: components["responses"]["BadRequest"];
            401: components["responses"]["Unauthenticated"];
            403: components["responses"]["Forbidden"];
            404: components["responses"]["NotFound"];
            409: components["responses"]["Conflict"];
            422: components["responses"]["InvalidBody"];
            429: components["responses"]["TooManyRequests"];
            500: components["responses"]["InternalError"];
            503: components["responses"]["ServiceUnavailable"];
        };
    };
    updateFunnel: {
        parameters: {
            query?: never;
            header?: {
                /**
                 * @description A unique value for this request, for example a UUID. Send the same value when retrying
                 *     after a timeout or network error, so the change happens only once. Kept for 24 hours.
                 * @example 6f1c2b8e-3d4a-4e5f-9a0b-1c2d3e4f5a6b
                 */
                "Idempotency-Key"?: components["parameters"]["Idempotency-Key"];
            };
            path: {
                /**
                 * @description The site's ID.
                 * @example 0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01
                 */
                site_id: components["parameters"]["SiteId"];
                /**
                 * @description The funnel's ID.
                 * @example 0193ba30-7a8b-7c9d-8e0f-3a4b5c6d7e8f
                 */
                funnel_id: components["parameters"]["FunnelId"];
            };
            cookie?: never;
        };
        requestBody: {
            content: {
                "application/json": components["schemas"]["FunnelInput"];
            };
        };
        responses: {
            /** @description The changed funnel. */
            200: {
                headers: {
                    "X-Request-Id": components["headers"]["X-Request-Id"];
                    "Idempotency-Replayed": components["headers"]["Idempotency-Replayed"];
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["Funnel"];
                };
            };
            400: components["responses"]["BadRequest"];
            401: components["responses"]["Unauthenticated"];
            403: components["responses"]["Forbidden"];
            404: components["responses"]["NotFound"];
            409: components["responses"]["Conflict"];
            422: components["responses"]["InvalidBody"];
            429: components["responses"]["TooManyRequests"];
            500: components["responses"]["InternalError"];
            503: components["responses"]["ServiceUnavailable"];
        };
    };
    deleteFunnel: {
        parameters: {
            query?: never;
            header?: {
                /**
                 * @description A unique value for this request, for example a UUID. Send the same value when retrying
                 *     after a timeout or network error, so the change happens only once. Kept for 24 hours.
                 * @example 6f1c2b8e-3d4a-4e5f-9a0b-1c2d3e4f5a6b
                 */
                "Idempotency-Key"?: components["parameters"]["Idempotency-Key"];
            };
            path: {
                /**
                 * @description The site's ID.
                 * @example 0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01
                 */
                site_id: components["parameters"]["SiteId"];
                /**
                 * @description The funnel's ID.
                 * @example 0193ba30-7a8b-7c9d-8e0f-3a4b5c6d7e8f
                 */
                funnel_id: components["parameters"]["FunnelId"];
            };
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description The funnel was deleted. */
            204: {
                headers: {
                    "X-Request-Id": components["headers"]["X-Request-Id"];
                    "Idempotency-Replayed": components["headers"]["Idempotency-Replayed"];
                    [name: string]: unknown;
                };
                content?: never;
            };
            401: components["responses"]["Unauthenticated"];
            403: components["responses"]["Forbidden"];
            404: components["responses"]["NotFound"];
            422: components["responses"]["IdempotencyKeyReused"];
            429: components["responses"]["TooManyRequests"];
            500: components["responses"]["InternalError"];
            503: components["responses"]["ServiceUnavailable"];
        };
    };
    listAnnotations: {
        parameters: {
            query?: never;
            header?: never;
            path: {
                /**
                 * @description The site's ID.
                 * @example 0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01
                 */
                site_id: components["parameters"]["SiteId"];
            };
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description The site's annotations. */
            200: {
                headers: {
                    "X-Request-Id": components["headers"]["X-Request-Id"];
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["AnnotationList"];
                };
            };
            401: components["responses"]["Unauthenticated"];
            404: components["responses"]["NotFound"];
            429: components["responses"]["TooManyRequests"];
            500: components["responses"]["InternalError"];
            503: components["responses"]["ServiceUnavailable"];
        };
    };
    createAnnotation: {
        parameters: {
            query?: never;
            header?: {
                /**
                 * @description A unique value for this request, for example a UUID. Send the same value when retrying
                 *     after a timeout or network error, so the change happens only once. Kept for 24 hours.
                 * @example 6f1c2b8e-3d4a-4e5f-9a0b-1c2d3e4f5a6b
                 */
                "Idempotency-Key"?: components["parameters"]["Idempotency-Key"];
            };
            path: {
                /**
                 * @description The site's ID.
                 * @example 0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01
                 */
                site_id: components["parameters"]["SiteId"];
            };
            cookie?: never;
        };
        requestBody: {
            content: {
                "application/json": components["schemas"]["AnnotationCreate"];
            };
        };
        responses: {
            /** @description The annotation was added. */
            201: {
                headers: {
                    "X-Request-Id": components["headers"]["X-Request-Id"];
                    "Idempotency-Replayed": components["headers"]["Idempotency-Replayed"];
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["Annotation"];
                };
            };
            400: components["responses"]["BadRequest"];
            401: components["responses"]["Unauthenticated"];
            404: components["responses"]["NotFound"];
            409: components["responses"]["Conflict"];
            422: components["responses"]["InvalidBody"];
            429: components["responses"]["TooManyRequests"];
            500: components["responses"]["InternalError"];
            503: components["responses"]["ServiceUnavailable"];
        };
    };
    deleteAnnotation: {
        parameters: {
            query?: never;
            header?: {
                /**
                 * @description A unique value for this request, for example a UUID. Send the same value when retrying
                 *     after a timeout or network error, so the change happens only once. Kept for 24 hours.
                 * @example 6f1c2b8e-3d4a-4e5f-9a0b-1c2d3e4f5a6b
                 */
                "Idempotency-Key"?: components["parameters"]["Idempotency-Key"];
            };
            path: {
                /**
                 * @description The site's ID.
                 * @example 0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01
                 */
                site_id: components["parameters"]["SiteId"];
                /**
                 * @description The annotation's ID.
                 * @example 0193ba30-6f7a-7b8c-9d0e-1f2a3b4c5d6e
                 */
                annotation_id: components["schemas"]["Id"];
            };
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description The annotation was deleted. */
            204: {
                headers: {
                    "X-Request-Id": components["headers"]["X-Request-Id"];
                    "Idempotency-Replayed": components["headers"]["Idempotency-Replayed"];
                    [name: string]: unknown;
                };
                content?: never;
            };
            401: components["responses"]["Unauthenticated"];
            403: components["responses"]["Forbidden"];
            404: components["responses"]["NotFound"];
            422: components["responses"]["IdempotencyKeyReused"];
            429: components["responses"]["TooManyRequests"];
            500: components["responses"]["InternalError"];
            503: components["responses"]["ServiceUnavailable"];
        };
    };
    updateAnnotation: {
        parameters: {
            query?: never;
            header?: {
                /**
                 * @description A unique value for this request, for example a UUID. Send the same value when retrying
                 *     after a timeout or network error, so the change happens only once. Kept for 24 hours.
                 * @example 6f1c2b8e-3d4a-4e5f-9a0b-1c2d3e4f5a6b
                 */
                "Idempotency-Key"?: components["parameters"]["Idempotency-Key"];
            };
            path: {
                /**
                 * @description The site's ID.
                 * @example 0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01
                 */
                site_id: components["parameters"]["SiteId"];
                /**
                 * @description The annotation's ID.
                 * @example 0193ba30-6f7a-7b8c-9d0e-1f2a3b4c5d6e
                 */
                annotation_id: components["schemas"]["Id"];
            };
            cookie?: never;
        };
        requestBody: {
            content: {
                "application/json": components["schemas"]["AnnotationUpdate"];
            };
        };
        responses: {
            /** @description The changed annotation. */
            200: {
                headers: {
                    "X-Request-Id": components["headers"]["X-Request-Id"];
                    "Idempotency-Replayed": components["headers"]["Idempotency-Replayed"];
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["Annotation"];
                };
            };
            400: components["responses"]["BadRequest"];
            401: components["responses"]["Unauthenticated"];
            403: components["responses"]["Forbidden"];
            404: components["responses"]["NotFound"];
            422: components["responses"]["InvalidBody"];
            429: components["responses"]["TooManyRequests"];
            500: components["responses"]["InternalError"];
            503: components["responses"]["ServiceUnavailable"];
        };
    };
    listReports: {
        parameters: {
            query?: never;
            header?: never;
            path: {
                /**
                 * @description The site's ID.
                 * @example 0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01
                 */
                site_id: components["parameters"]["SiteId"];
            };
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description The site's reports. */
            200: {
                headers: {
                    "X-Request-Id": components["headers"]["X-Request-Id"];
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["ReportList"];
                };
            };
            401: components["responses"]["Unauthenticated"];
            404: components["responses"]["NotFound"];
            429: components["responses"]["TooManyRequests"];
            500: components["responses"]["InternalError"];
            503: components["responses"]["ServiceUnavailable"];
        };
    };
    createReport: {
        parameters: {
            query?: never;
            header?: {
                /**
                 * @description A unique value for this request, for example a UUID. Send the same value when retrying
                 *     after a timeout or network error, so the change happens only once. Kept for 24 hours.
                 * @example 6f1c2b8e-3d4a-4e5f-9a0b-1c2d3e4f5a6b
                 */
                "Idempotency-Key"?: components["parameters"]["Idempotency-Key"];
            };
            path: {
                /**
                 * @description The site's ID.
                 * @example 0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01
                 */
                site_id: components["parameters"]["SiteId"];
            };
            cookie?: never;
        };
        requestBody: {
            content: {
                "application/json": components["schemas"]["ReportInput"];
            };
        };
        responses: {
            /** @description The report was saved. */
            201: {
                headers: {
                    "X-Request-Id": components["headers"]["X-Request-Id"];
                    "Idempotency-Replayed": components["headers"]["Idempotency-Replayed"];
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["Report"];
                };
            };
            400: components["responses"]["BadRequest"];
            401: components["responses"]["Unauthenticated"];
            404: components["responses"]["NotFound"];
            409: components["responses"]["Conflict"];
            422: components["responses"]["InvalidBody"];
            429: components["responses"]["TooManyRequests"];
            500: components["responses"]["InternalError"];
            503: components["responses"]["ServiceUnavailable"];
        };
    };
    getReport: {
        parameters: {
            query?: never;
            header?: never;
            path: {
                /**
                 * @description The site's ID.
                 * @example 0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01
                 */
                site_id: components["parameters"]["SiteId"];
                /**
                 * @description The custom report's ID.
                 * @example 0193ba60-1c2d-7e3f-8a4b-5c6d7e8f9a0b
                 */
                report_id: components["parameters"]["ReportId"];
            };
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description The report. */
            200: {
                headers: {
                    "X-Request-Id": components["headers"]["X-Request-Id"];
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["Report"];
                };
            };
            401: components["responses"]["Unauthenticated"];
            404: components["responses"]["NotFound"];
            429: components["responses"]["TooManyRequests"];
            500: components["responses"]["InternalError"];
            503: components["responses"]["ServiceUnavailable"];
        };
    };
    updateReport: {
        parameters: {
            query?: never;
            header?: {
                /**
                 * @description A unique value for this request, for example a UUID. Send the same value when retrying
                 *     after a timeout or network error, so the change happens only once. Kept for 24 hours.
                 * @example 6f1c2b8e-3d4a-4e5f-9a0b-1c2d3e4f5a6b
                 */
                "Idempotency-Key"?: components["parameters"]["Idempotency-Key"];
            };
            path: {
                /**
                 * @description The site's ID.
                 * @example 0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01
                 */
                site_id: components["parameters"]["SiteId"];
                /**
                 * @description The custom report's ID.
                 * @example 0193ba60-1c2d-7e3f-8a4b-5c6d7e8f9a0b
                 */
                report_id: components["parameters"]["ReportId"];
            };
            cookie?: never;
        };
        requestBody: {
            content: {
                "application/json": components["schemas"]["ReportInput"];
            };
        };
        responses: {
            /** @description The changed report. */
            200: {
                headers: {
                    "X-Request-Id": components["headers"]["X-Request-Id"];
                    "Idempotency-Replayed": components["headers"]["Idempotency-Replayed"];
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["Report"];
                };
            };
            400: components["responses"]["BadRequest"];
            401: components["responses"]["Unauthenticated"];
            403: components["responses"]["Forbidden"];
            404: components["responses"]["NotFound"];
            409: components["responses"]["Conflict"];
            422: components["responses"]["InvalidBody"];
            429: components["responses"]["TooManyRequests"];
            500: components["responses"]["InternalError"];
            503: components["responses"]["ServiceUnavailable"];
        };
    };
    deleteReport: {
        parameters: {
            query?: never;
            header?: {
                /**
                 * @description A unique value for this request, for example a UUID. Send the same value when retrying
                 *     after a timeout or network error, so the change happens only once. Kept for 24 hours.
                 * @example 6f1c2b8e-3d4a-4e5f-9a0b-1c2d3e4f5a6b
                 */
                "Idempotency-Key"?: components["parameters"]["Idempotency-Key"];
            };
            path: {
                /**
                 * @description The site's ID.
                 * @example 0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01
                 */
                site_id: components["parameters"]["SiteId"];
                /**
                 * @description The custom report's ID.
                 * @example 0193ba60-1c2d-7e3f-8a4b-5c6d7e8f9a0b
                 */
                report_id: components["parameters"]["ReportId"];
            };
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description The report was deleted. */
            204: {
                headers: {
                    "X-Request-Id": components["headers"]["X-Request-Id"];
                    "Idempotency-Replayed": components["headers"]["Idempotency-Replayed"];
                    [name: string]: unknown;
                };
                content?: never;
            };
            401: components["responses"]["Unauthenticated"];
            403: components["responses"]["Forbidden"];
            404: components["responses"]["NotFound"];
            422: components["responses"]["IdempotencyKeyReused"];
            429: components["responses"]["TooManyRequests"];
            500: components["responses"]["InternalError"];
            503: components["responses"]["ServiceUnavailable"];
        };
    };
    listReportSchedules: {
        parameters: {
            query?: never;
            header?: never;
            path: {
                /**
                 * @description The site's ID.
                 * @example 0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01
                 */
                site_id: components["parameters"]["SiteId"];
            };
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description The schedules. */
            200: {
                headers: {
                    "X-Request-Id": components["headers"]["X-Request-Id"];
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["ReportScheduleList"];
                };
            };
            401: components["responses"]["Unauthenticated"];
            403: components["responses"]["Forbidden"];
            404: components["responses"]["NotFound"];
            429: components["responses"]["TooManyRequests"];
            500: components["responses"]["InternalError"];
            503: components["responses"]["ServiceUnavailable"];
        };
    };
    createReportSchedule: {
        parameters: {
            query?: never;
            header?: {
                /**
                 * @description A unique value for this request, for example a UUID. Send the same value when retrying
                 *     after a timeout or network error, so the change happens only once. Kept for 24 hours.
                 * @example 6f1c2b8e-3d4a-4e5f-9a0b-1c2d3e4f5a6b
                 */
                "Idempotency-Key"?: components["parameters"]["Idempotency-Key"];
            };
            path: {
                /**
                 * @description The site's ID.
                 * @example 0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01
                 */
                site_id: components["parameters"]["SiteId"];
            };
            cookie?: never;
        };
        requestBody: {
            content: {
                "application/json": components["schemas"]["ReportScheduleInput"];
            };
        };
        responses: {
            /** @description The schedule was created. */
            201: {
                headers: {
                    "X-Request-Id": components["headers"]["X-Request-Id"];
                    "Idempotency-Replayed": components["headers"]["Idempotency-Replayed"];
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["ReportSchedule"];
                };
            };
            400: components["responses"]["BadRequest"];
            401: components["responses"]["Unauthenticated"];
            403: components["responses"]["Forbidden"];
            404: components["responses"]["NotFound"];
            409: components["responses"]["Conflict"];
            422: components["responses"]["InvalidBody"];
            429: components["responses"]["TooManyRequests"];
            500: components["responses"]["InternalError"];
            503: components["responses"]["ServiceUnavailable"];
        };
    };
    updateReportSchedule: {
        parameters: {
            query?: never;
            header?: {
                /**
                 * @description A unique value for this request, for example a UUID. Send the same value when retrying
                 *     after a timeout or network error, so the change happens only once. Kept for 24 hours.
                 * @example 6f1c2b8e-3d4a-4e5f-9a0b-1c2d3e4f5a6b
                 */
                "Idempotency-Key"?: components["parameters"]["Idempotency-Key"];
            };
            path: {
                /**
                 * @description The site's ID.
                 * @example 0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01
                 */
                site_id: components["parameters"]["SiteId"];
                /**
                 * @description The report schedule's ID.
                 * @example 0193bd70-2e3f-7a4b-8c5d-6e7f8a9b0c1d
                 */
                report_schedule_id: components["parameters"]["ReportScheduleId"];
            };
            cookie?: never;
        };
        requestBody: {
            content: {
                "application/json": components["schemas"]["ReportScheduleInput"];
            };
        };
        responses: {
            /** @description The changed schedule. */
            200: {
                headers: {
                    "X-Request-Id": components["headers"]["X-Request-Id"];
                    "Idempotency-Replayed": components["headers"]["Idempotency-Replayed"];
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["ReportSchedule"];
                };
            };
            400: components["responses"]["BadRequest"];
            401: components["responses"]["Unauthenticated"];
            403: components["responses"]["Forbidden"];
            404: components["responses"]["NotFound"];
            422: components["responses"]["InvalidBody"];
            429: components["responses"]["TooManyRequests"];
            500: components["responses"]["InternalError"];
            503: components["responses"]["ServiceUnavailable"];
        };
    };
    deleteReportSchedule: {
        parameters: {
            query?: never;
            header?: {
                /**
                 * @description A unique value for this request, for example a UUID. Send the same value when retrying
                 *     after a timeout or network error, so the change happens only once. Kept for 24 hours.
                 * @example 6f1c2b8e-3d4a-4e5f-9a0b-1c2d3e4f5a6b
                 */
                "Idempotency-Key"?: components["parameters"]["Idempotency-Key"];
            };
            path: {
                /**
                 * @description The site's ID.
                 * @example 0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01
                 */
                site_id: components["parameters"]["SiteId"];
                /**
                 * @description The report schedule's ID.
                 * @example 0193bd70-2e3f-7a4b-8c5d-6e7f8a9b0c1d
                 */
                report_schedule_id: components["parameters"]["ReportScheduleId"];
            };
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description The schedule was deleted. */
            204: {
                headers: {
                    "X-Request-Id": components["headers"]["X-Request-Id"];
                    "Idempotency-Replayed": components["headers"]["Idempotency-Replayed"];
                    [name: string]: unknown;
                };
                content?: never;
            };
            401: components["responses"]["Unauthenticated"];
            403: components["responses"]["Forbidden"];
            404: components["responses"]["NotFound"];
            422: components["responses"]["IdempotencyKeyReused"];
            429: components["responses"]["TooManyRequests"];
            500: components["responses"]["InternalError"];
            503: components["responses"]["ServiceUnavailable"];
        };
    };
    confirmReportEmails: {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        requestBody: {
            content: {
                "application/json": components["schemas"]["ReportEmailToken"];
            };
        };
        responses: {
            /** @description The address now gets the reports. */
            200: {
                headers: {
                    "X-Request-Id": components["headers"]["X-Request-Id"];
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["ReportEmailSubscription"];
                };
            };
            400: components["responses"]["BadRequest"];
            404: components["responses"]["NotFound"];
            422: components["responses"]["InvalidBody"];
            429: components["responses"]["TooManyRequests"];
            500: components["responses"]["InternalError"];
            503: components["responses"]["ServiceUnavailable"];
        };
    };
    unsubscribeReportEmails: {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        requestBody: {
            content: {
                "application/json": components["schemas"]["ReportEmailToken"];
            };
        };
        responses: {
            /** @description The address gets no more of these reports. */
            200: {
                headers: {
                    "X-Request-Id": components["headers"]["X-Request-Id"];
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["ReportEmailSubscription"];
                };
            };
            400: components["responses"]["BadRequest"];
            404: components["responses"]["NotFound"];
            422: components["responses"]["InvalidBody"];
            429: components["responses"]["TooManyRequests"];
            500: components["responses"]["InternalError"];
            503: components["responses"]["ServiceUnavailable"];
        };
    };
    listSharedLinks: {
        parameters: {
            query?: never;
            header?: never;
            path: {
                /**
                 * @description The site's ID.
                 * @example 0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01
                 */
                site_id: components["parameters"]["SiteId"];
            };
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description The links. */
            200: {
                headers: {
                    "X-Request-Id": components["headers"]["X-Request-Id"];
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["SharedLinkList"];
                };
            };
            401: components["responses"]["Unauthenticated"];
            403: components["responses"]["Forbidden"];
            404: components["responses"]["NotFound"];
            429: components["responses"]["TooManyRequests"];
            500: components["responses"]["InternalError"];
            503: components["responses"]["ServiceUnavailable"];
        };
    };
    createSharedLink: {
        parameters: {
            query?: never;
            header?: {
                /**
                 * @description A unique value for this request, for example a UUID. Send the same value when retrying
                 *     after a timeout or network error, so the change happens only once. Kept for 24 hours.
                 * @example 6f1c2b8e-3d4a-4e5f-9a0b-1c2d3e4f5a6b
                 */
                "Idempotency-Key"?: components["parameters"]["Idempotency-Key"];
            };
            path: {
                /**
                 * @description The site's ID.
                 * @example 0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01
                 */
                site_id: components["parameters"]["SiteId"];
            };
            cookie?: never;
        };
        requestBody: {
            content: {
                "application/json": components["schemas"]["SharedLinkInput"];
            };
        };
        responses: {
            /** @description The link was created. Its token is in this answer only. */
            201: {
                headers: {
                    "X-Request-Id": components["headers"]["X-Request-Id"];
                    "Idempotency-Replayed": components["headers"]["Idempotency-Replayed"];
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["SharedLinkCreated"];
                };
            };
            400: components["responses"]["BadRequest"];
            401: components["responses"]["Unauthenticated"];
            403: components["responses"]["Forbidden"];
            404: components["responses"]["NotFound"];
            409: components["responses"]["Conflict"];
            422: components["responses"]["InvalidBody"];
            429: components["responses"]["TooManyRequests"];
            500: components["responses"]["InternalError"];
            503: components["responses"]["ServiceUnavailable"];
        };
    };
    revokeSharedLink: {
        parameters: {
            query?: never;
            header?: {
                /**
                 * @description A unique value for this request, for example a UUID. Send the same value when retrying
                 *     after a timeout or network error, so the change happens only once. Kept for 24 hours.
                 * @example 6f1c2b8e-3d4a-4e5f-9a0b-1c2d3e4f5a6b
                 */
                "Idempotency-Key"?: components["parameters"]["Idempotency-Key"];
            };
            path: {
                /**
                 * @description The site's ID.
                 * @example 0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01
                 */
                site_id: components["parameters"]["SiteId"];
                /**
                 * @description The shared link's ID.
                 * @example 0193be10-4a5b-7c6d-8e7f-9a0b1c2d3e4f
                 */
                shared_link_id: components["parameters"]["SharedLinkId"];
            };
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description The link was revoked. */
            204: {
                headers: {
                    "X-Request-Id": components["headers"]["X-Request-Id"];
                    "Idempotency-Replayed": components["headers"]["Idempotency-Replayed"];
                    [name: string]: unknown;
                };
                content?: never;
            };
            401: components["responses"]["Unauthenticated"];
            403: components["responses"]["Forbidden"];
            404: components["responses"]["NotFound"];
            422: components["responses"]["IdempotencyKeyReused"];
            429: components["responses"]["TooManyRequests"];
            500: components["responses"]["InternalError"];
            503: components["responses"]["ServiceUnavailable"];
        };
    };
    describeSharedDashboard: {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        requestBody: {
            content: {
                "application/json": components["schemas"]["SharedDashboardToken"];
            };
        };
        responses: {
            /** @description The link. */
            200: {
                headers: {
                    "X-Request-Id": components["headers"]["X-Request-Id"];
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["SharedDashboardInfo"];
                };
            };
            400: components["responses"]["BadRequest"];
            404: components["responses"]["NotFound"];
            422: components["responses"]["InvalidBody"];
            429: components["responses"]["TooManyRequests"];
            500: components["responses"]["InternalError"];
            503: components["responses"]["ServiceUnavailable"];
        };
    };
    viewSharedDashboard: {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        requestBody: {
            content: {
                "application/json": components["schemas"]["SharedDashboardRequest"];
            };
        };
        responses: {
            /** @description The numbers. */
            200: {
                headers: {
                    "X-Request-Id": components["headers"]["X-Request-Id"];
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["SharedDashboard"];
                };
            };
            400: components["responses"]["BadRequest"];
            403: components["responses"]["Forbidden"];
            404: components["responses"]["NotFound"];
            422: components["responses"]["InvalidBody"];
            429: components["responses"]["TooManyRequests"];
            500: components["responses"]["InternalError"];
            503: components["responses"]["ServiceUnavailable"];
        };
    };
    listSegments: {
        parameters: {
            query?: never;
            header?: never;
            path: {
                /**
                 * @description The site's ID.
                 * @example 0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01
                 */
                site_id: components["parameters"]["SiteId"];
            };
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description The site's segments. */
            200: {
                headers: {
                    "X-Request-Id": components["headers"]["X-Request-Id"];
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["SegmentList"];
                };
            };
            401: components["responses"]["Unauthenticated"];
            404: components["responses"]["NotFound"];
            429: components["responses"]["TooManyRequests"];
            500: components["responses"]["InternalError"];
            503: components["responses"]["ServiceUnavailable"];
        };
    };
    createSegment: {
        parameters: {
            query?: never;
            header?: {
                /**
                 * @description A unique value for this request, for example a UUID. Send the same value when retrying
                 *     after a timeout or network error, so the change happens only once. Kept for 24 hours.
                 * @example 6f1c2b8e-3d4a-4e5f-9a0b-1c2d3e4f5a6b
                 */
                "Idempotency-Key"?: components["parameters"]["Idempotency-Key"];
            };
            path: {
                /**
                 * @description The site's ID.
                 * @example 0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01
                 */
                site_id: components["parameters"]["SiteId"];
            };
            cookie?: never;
        };
        requestBody: {
            content: {
                "application/json": components["schemas"]["SegmentCreate"];
            };
        };
        responses: {
            /** @description The segment was saved. */
            201: {
                headers: {
                    "X-Request-Id": components["headers"]["X-Request-Id"];
                    "Idempotency-Replayed": components["headers"]["Idempotency-Replayed"];
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["Segment"];
                };
            };
            400: components["responses"]["BadRequest"];
            401: components["responses"]["Unauthenticated"];
            404: components["responses"]["NotFound"];
            409: components["responses"]["Conflict"];
            422: components["responses"]["InvalidBody"];
            429: components["responses"]["TooManyRequests"];
            500: components["responses"]["InternalError"];
            503: components["responses"]["ServiceUnavailable"];
        };
    };
    deleteSegment: {
        parameters: {
            query?: never;
            header?: {
                /**
                 * @description A unique value for this request, for example a UUID. Send the same value when retrying
                 *     after a timeout or network error, so the change happens only once. Kept for 24 hours.
                 * @example 6f1c2b8e-3d4a-4e5f-9a0b-1c2d3e4f5a6b
                 */
                "Idempotency-Key"?: components["parameters"]["Idempotency-Key"];
            };
            path: {
                /**
                 * @description The site's ID.
                 * @example 0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01
                 */
                site_id: components["parameters"]["SiteId"];
                /**
                 * @description The segment's ID.
                 * @example 0193ba10-4c5d-7e6f-8a9b-0c1d2e3f4a5b
                 */
                segment_id: components["schemas"]["Id"];
            };
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description The segment was deleted. */
            204: {
                headers: {
                    "X-Request-Id": components["headers"]["X-Request-Id"];
                    "Idempotency-Replayed": components["headers"]["Idempotency-Replayed"];
                    [name: string]: unknown;
                };
                content?: never;
            };
            401: components["responses"]["Unauthenticated"];
            403: components["responses"]["Forbidden"];
            404: components["responses"]["NotFound"];
            422: components["responses"]["IdempotencyKeyReused"];
            429: components["responses"]["TooManyRequests"];
            500: components["responses"]["InternalError"];
            503: components["responses"]["ServiceUnavailable"];
        };
    };
    listDiagnostics: {
        parameters: {
            query?: {
                /** @description The environment to report on; `production` if omitted. An environment the site does not have returns `404`. */
                environment?: components["parameters"]["Environment"];
                /** @description Only rejected, or only warned, events. */
                outcome?: components["schemas"]["DiagnosticOutcome"];
                /**
                 * @description Only events with this reason code.
                 * @example schema_violation
                 */
                code?: components["schemas"]["ReasonCode"];
                /**
                 * @description Only events with this name.
                 * @example signup
                 */
                event_name?: components["schemas"]["EventSchemaEventName"];
                /** @description Maximum number of items on the page. */
                limit?: components["parameters"]["Limit"];
                /** @description The `next_cursor` of the previous page. Omit it for the first page. */
                cursor?: components["parameters"]["Cursor"];
            };
            header?: never;
            path: {
                /**
                 * @description The site's ID.
                 * @example 0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01
                 */
                site_id: components["parameters"]["SiteId"];
            };
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description A page of rejected and warned events. */
            200: {
                headers: {
                    "X-Request-Id": components["headers"]["X-Request-Id"];
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["DiagnosticPage"];
                };
            };
            400: components["responses"]["BadRequest"];
            401: components["responses"]["Unauthenticated"];
            404: components["responses"]["NotFound"];
            422: components["responses"]["InvalidQuery"];
            429: components["responses"]["TooManyRequests"];
            500: components["responses"]["InternalError"];
            503: components["responses"]["ServiceUnavailable"];
        };
    };
    listEvents: {
        parameters: {
            query?: {
                /** @description The environment to report on; `production` if omitted. An environment the site does not have returns `404`. */
                environment?: components["parameters"]["Environment"];
                /**
                 * @description Only events with this name; `pageview` for page views.
                 * @example signup
                 */
                event_name?: components["schemas"]["ExplorerEventName"];
                /**
                 * @description Only events whose page path contains this text, ignoring case.
                 * @example /pricing
                 */
                path?: components["parameters"]["ExplorerPath"];
                /**
                 * @description Only events from this country (ISO 3166-1 alpha-2 code, upper case).
                 * @example DE
                 */
                country?: components["parameters"]["ExplorerCountry"];
                /**
                 * @description Only events with a property of this value, as `name:value`: the dotted name before the first colon, the value after it. The value matches a string property equal to it, an array that contains it, a number property equal to it if it is a number, and a boolean property if it is `true` or `false`.
                 * @example plan:pro
                 */
                property?: components["parameters"]["ExplorerProperty"];
                /** @description How far back events are listed, by the time they were received. */
                window?: "1h" | "24h" | "7d";
                /** @description Maximum number of items on the page. */
                limit?: components["parameters"]["Limit"];
                /** @description The `next_cursor` of the previous page. Omit it for the first page. */
                cursor?: components["parameters"]["Cursor"];
            };
            header?: never;
            path: {
                /**
                 * @description The site's ID.
                 * @example 0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01
                 */
                site_id: components["parameters"]["SiteId"];
            };
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description A page of events. */
            200: {
                headers: {
                    "X-Request-Id": components["headers"]["X-Request-Id"];
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["ExplorerEventPage"];
                };
            };
            400: components["responses"]["BadRequest"];
            401: components["responses"]["Unauthenticated"];
            404: components["responses"]["NotFound"];
            422: components["responses"]["InvalidQuery"];
            429: components["responses"]["TooManyRequests"];
            500: components["responses"]["InternalError"];
            503: components["responses"]["ServiceUnavailable"];
        };
    };
    streamEvents: {
        parameters: {
            query?: {
                /** @description The environment to report on; `production` if omitted. An environment the site does not have returns `404`. */
                environment?: components["parameters"]["Environment"];
                /**
                 * @description Only events with this name; `pageview` for page views.
                 * @example signup
                 */
                event_name?: components["schemas"]["ExplorerEventName"];
                /**
                 * @description Only events whose page path contains this text, ignoring case.
                 * @example /pricing
                 */
                path?: components["parameters"]["ExplorerPath"];
                /**
                 * @description Only events from this country (ISO 3166-1 alpha-2 code, upper case).
                 * @example DE
                 */
                country?: components["parameters"]["ExplorerCountry"];
                /**
                 * @description Only events with a property of this value, as `name:value`: the dotted name before the first colon, the value after it. The value matches a string property equal to it, an array that contains it, a number property equal to it if it is a number, and a boolean property if it is `true` or `false`.
                 * @example plan:pro
                 */
                property?: components["parameters"]["ExplorerProperty"];
            };
            header?: never;
            path: {
                /**
                 * @description The site's ID.
                 * @example 0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01
                 */
                site_id: components["parameters"]["SiteId"];
            };
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description The stream of new events, open until the server ends it. */
            200: {
                headers: {
                    "X-Request-Id": components["headers"]["X-Request-Id"];
                    [name: string]: unknown;
                };
                content: {
                    "text/event-stream": string;
                };
            };
            400: components["responses"]["BadRequest"];
            401: components["responses"]["Unauthenticated"];
            404: components["responses"]["NotFound"];
            422: components["responses"]["InvalidQuery"];
            429: components["responses"]["TooManyRequests"];
            500: components["responses"]["InternalError"];
            503: components["responses"]["ServiceUnavailable"];
        };
    };
    listEventSchemas: {
        parameters: {
            query?: {
                /** @description Maximum number of items on the page. */
                limit?: components["parameters"]["Limit"];
                /** @description The `next_cursor` of the previous page. Omit it for the first page. */
                cursor?: components["parameters"]["Cursor"];
            };
            header?: never;
            path: {
                /**
                 * @description The site's ID.
                 * @example 0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01
                 */
                site_id: components["parameters"]["SiteId"];
            };
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description A page of the site's schemas. */
            200: {
                headers: {
                    "X-Request-Id": components["headers"]["X-Request-Id"];
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["EventSchemaPage"];
                };
            };
            400: components["responses"]["BadRequest"];
            401: components["responses"]["Unauthenticated"];
            403: components["responses"]["InsufficientScope"];
            404: components["responses"]["NotFound"];
            422: components["responses"]["InvalidQuery"];
            429: components["responses"]["TooManyRequests"];
            500: components["responses"]["InternalError"];
            503: components["responses"]["ServiceUnavailable"];
        };
    };
    createEventSchema: {
        parameters: {
            query?: never;
            header?: {
                /**
                 * @description A unique value for this request, for example a UUID. Send the same value when retrying
                 *     after a timeout or network error, so the change happens only once. Kept for 24 hours.
                 * @example 6f1c2b8e-3d4a-4e5f-9a0b-1c2d3e4f5a6b
                 */
                "Idempotency-Key"?: components["parameters"]["Idempotency-Key"];
            };
            path: {
                /**
                 * @description The site's ID.
                 * @example 0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01
                 */
                site_id: components["parameters"]["SiteId"];
            };
            cookie?: never;
        };
        requestBody: {
            content: {
                "application/json": components["schemas"]["EventSchemaCreate"];
            };
        };
        responses: {
            /** @description The schema was created as version 1. */
            201: {
                headers: {
                    "X-Request-Id": components["headers"]["X-Request-Id"];
                    "Idempotency-Replayed": components["headers"]["Idempotency-Replayed"];
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["EventSchema"];
                };
            };
            400: components["responses"]["BadRequest"];
            401: components["responses"]["Unauthenticated"];
            403: components["responses"]["Forbidden"];
            404: components["responses"]["NotFound"];
            409: components["responses"]["Conflict"];
            422: components["responses"]["InvalidBody"];
            429: components["responses"]["TooManyRequests"];
            500: components["responses"]["InternalError"];
            503: components["responses"]["ServiceUnavailable"];
        };
    };
    getEventSchema: {
        parameters: {
            query?: never;
            header?: never;
            path: {
                /**
                 * @description The site's ID.
                 * @example 0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01
                 */
                site_id: components["parameters"]["SiteId"];
                /**
                 * @description The event name the schema describes.
                 * @example signup
                 */
                event_name: components["parameters"]["EventSchemaName"];
            };
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description The latest version of the schema. */
            200: {
                headers: {
                    "X-Request-Id": components["headers"]["X-Request-Id"];
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["EventSchema"];
                };
            };
            400: components["responses"]["BadRequest"];
            401: components["responses"]["Unauthenticated"];
            403: components["responses"]["InsufficientScope"];
            404: components["responses"]["NotFound"];
            429: components["responses"]["TooManyRequests"];
            500: components["responses"]["InternalError"];
            503: components["responses"]["ServiceUnavailable"];
        };
    };
    updateEventSchema: {
        parameters: {
            query?: never;
            header?: {
                /**
                 * @description A unique value for this request, for example a UUID. Send the same value when retrying
                 *     after a timeout or network error, so the change happens only once. Kept for 24 hours.
                 * @example 6f1c2b8e-3d4a-4e5f-9a0b-1c2d3e4f5a6b
                 */
                "Idempotency-Key"?: components["parameters"]["Idempotency-Key"];
            };
            path: {
                /**
                 * @description The site's ID.
                 * @example 0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01
                 */
                site_id: components["parameters"]["SiteId"];
                /**
                 * @description The event name the schema describes.
                 * @example signup
                 */
                event_name: components["parameters"]["EventSchemaName"];
            };
            cookie?: never;
        };
        requestBody: {
            content: {
                "application/json": components["schemas"]["EventSchemaUpdate"];
            };
        };
        responses: {
            /** @description The new version of the schema. */
            200: {
                headers: {
                    "X-Request-Id": components["headers"]["X-Request-Id"];
                    "Idempotency-Replayed": components["headers"]["Idempotency-Replayed"];
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["EventSchema"];
                };
            };
            400: components["responses"]["BadRequest"];
            401: components["responses"]["Unauthenticated"];
            403: components["responses"]["Forbidden"];
            404: components["responses"]["NotFound"];
            409: components["responses"]["Conflict"];
            422: components["responses"]["InvalidBody"];
            429: components["responses"]["TooManyRequests"];
            500: components["responses"]["InternalError"];
            503: components["responses"]["ServiceUnavailable"];
        };
    };
    deleteEventSchema: {
        parameters: {
            query?: never;
            header?: {
                /**
                 * @description A unique value for this request, for example a UUID. Send the same value when retrying
                 *     after a timeout or network error, so the change happens only once. Kept for 24 hours.
                 * @example 6f1c2b8e-3d4a-4e5f-9a0b-1c2d3e4f5a6b
                 */
                "Idempotency-Key"?: components["parameters"]["Idempotency-Key"];
            };
            path: {
                /**
                 * @description The site's ID.
                 * @example 0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01
                 */
                site_id: components["parameters"]["SiteId"];
                /**
                 * @description The event name the schema describes.
                 * @example signup
                 */
                event_name: components["parameters"]["EventSchemaName"];
            };
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description The schema was deleted. */
            204: {
                headers: {
                    "X-Request-Id": components["headers"]["X-Request-Id"];
                    "Idempotency-Replayed": components["headers"]["Idempotency-Replayed"];
                    [name: string]: unknown;
                };
                content?: never;
            };
            400: components["responses"]["BadRequest"];
            401: components["responses"]["Unauthenticated"];
            403: components["responses"]["Forbidden"];
            404: components["responses"]["NotFound"];
            422: components["responses"]["IdempotencyKeyReused"];
            429: components["responses"]["TooManyRequests"];
            500: components["responses"]["InternalError"];
            503: components["responses"]["ServiceUnavailable"];
        };
    };
    listEventSchemaVersions: {
        parameters: {
            query?: {
                /** @description Maximum number of items on the page. */
                limit?: components["parameters"]["Limit"];
                /** @description The `next_cursor` of the previous page. Omit it for the first page. */
                cursor?: components["parameters"]["Cursor"];
            };
            header?: never;
            path: {
                /**
                 * @description The site's ID.
                 * @example 0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01
                 */
                site_id: components["parameters"]["SiteId"];
                /**
                 * @description The event name the schema describes.
                 * @example signup
                 */
                event_name: components["parameters"]["EventSchemaName"];
            };
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description A page of the schema's versions. */
            200: {
                headers: {
                    "X-Request-Id": components["headers"]["X-Request-Id"];
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["EventSchemaPage"];
                };
            };
            400: components["responses"]["BadRequest"];
            401: components["responses"]["Unauthenticated"];
            403: components["responses"]["InsufficientScope"];
            404: components["responses"]["NotFound"];
            422: components["responses"]["InvalidQuery"];
            429: components["responses"]["TooManyRequests"];
            500: components["responses"]["InternalError"];
            503: components["responses"]["ServiceUnavailable"];
        };
    };
    getEventSchemaVersion: {
        parameters: {
            query?: never;
            header?: never;
            path: {
                /**
                 * @description The site's ID.
                 * @example 0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01
                 */
                site_id: components["parameters"]["SiteId"];
                /**
                 * @description The event name the schema describes.
                 * @example signup
                 */
                event_name: components["parameters"]["EventSchemaName"];
                /**
                 * @description The version number, from 1.
                 * @example 1
                 */
                version: number;
            };
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description The version. */
            200: {
                headers: {
                    "X-Request-Id": components["headers"]["X-Request-Id"];
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["EventSchema"];
                };
            };
            400: components["responses"]["BadRequest"];
            401: components["responses"]["Unauthenticated"];
            403: components["responses"]["InsufficientScope"];
            404: components["responses"]["NotFound"];
            429: components["responses"]["TooManyRequests"];
            500: components["responses"]["InternalError"];
            503: components["responses"]["ServiceUnavailable"];
        };
    };
    listObservedEvents: {
        parameters: {
            query?: {
                /** @description Only what this environment sent; every environment if omitted. An environment the site does not have returns `404`. */
                environment?: components["parameters"]["ObservedEnvironment"];
            };
            header?: never;
            path: {
                /**
                 * @description The site's ID.
                 * @example 0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01
                 */
                site_id: components["parameters"]["SiteId"];
            };
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description The event names. */
            200: {
                headers: {
                    "X-Request-Id": components["headers"]["X-Request-Id"];
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["ObservedEventList"];
                };
            };
            400: components["responses"]["BadRequest"];
            401: components["responses"]["Unauthenticated"];
            404: components["responses"]["NotFound"];
            422: components["responses"]["InvalidQuery"];
            429: components["responses"]["TooManyRequests"];
            500: components["responses"]["InternalError"];
            503: components["responses"]["ServiceUnavailable"];
        };
    };
    getObservedEvent: {
        parameters: {
            query?: {
                /** @description Only what this environment sent; every environment if omitted. An environment the site does not have returns `404`. */
                environment?: components["parameters"]["ObservedEnvironment"];
            };
            header?: never;
            path: {
                /**
                 * @description The site's ID.
                 * @example 0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01
                 */
                site_id: components["parameters"]["SiteId"];
                /**
                 * @description The event name. A name the site never sent returns `404`.
                 * @example signup
                 */
                event_name: components["schemas"]["EventSchemaEventName"];
            };
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description The event name and its properties. */
            200: {
                headers: {
                    "X-Request-Id": components["headers"]["X-Request-Id"];
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["ObservedEvent"];
                };
            };
            400: components["responses"]["BadRequest"];
            401: components["responses"]["Unauthenticated"];
            404: components["responses"]["NotFound"];
            422: components["responses"]["InvalidQuery"];
            429: components["responses"]["TooManyRequests"];
            500: components["responses"]["InternalError"];
            503: components["responses"]["ServiceUnavailable"];
        };
    };
    getDataQuality: {
        parameters: {
            query?: {
                /** @description The environment to report on; `production` if omitted. An environment the site does not have returns `404`. */
                environment?: components["parameters"]["Environment"];
                /**
                 * @description The number of UTC days, today included; diagnostics are kept for 14 days.
                 * @example 7
                 */
                days?: number;
            };
            header?: never;
            path: {
                /**
                 * @description The site's ID.
                 * @example 0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01
                 */
                site_id: components["parameters"]["SiteId"];
            };
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description The data quality of the environment. */
            200: {
                headers: {
                    "X-Request-Id": components["headers"]["X-Request-Id"];
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["DataQuality"];
                };
            };
            400: components["responses"]["BadRequest"];
            401: components["responses"]["Unauthenticated"];
            404: components["responses"]["NotFound"];
            422: components["responses"]["InvalidQuery"];
            429: components["responses"]["TooManyRequests"];
            500: components["responses"]["InternalError"];
            503: components["responses"]["ServiceUnavailable"];
        };
    };
    listTrafficSpikes: {
        parameters: {
            query?: {
                /** @description The environment to report on; `production` if omitted. An environment the site does not have returns `404`. */
                environment?: components["parameters"]["Environment"];
                /**
                 * @description The number of local dates to check, today included.
                 * @example 30
                 */
                days?: number;
            };
            header?: never;
            path: {
                /**
                 * @description The site's ID.
                 * @example 0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01
                 */
                site_id: components["parameters"]["SiteId"];
            };
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description The flagged days of the environment. */
            200: {
                headers: {
                    "X-Request-Id": components["headers"]["X-Request-Id"];
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["TrafficSpikes"];
                };
            };
            400: components["responses"]["BadRequest"];
            401: components["responses"]["Unauthenticated"];
            404: components["responses"]["NotFound"];
            422: components["responses"]["InvalidQuery"];
            429: components["responses"]["TooManyRequests"];
            500: components["responses"]["InternalError"];
            503: components["responses"]["ServiceUnavailable"];
        };
    };
    getUsage: {
        parameters: {
            query?: {
                /**
                 * @description First UTC date. Default the first day of the current month.
                 * @example 2026-12-01
                 */
                from?: string;
                /**
                 * @description Last UTC date, included. Default today.
                 * @example 2026-12-31
                 */
                to?: string;
            };
            header?: never;
            path: {
                /**
                 * @description The organization's ID.
                 * @example 0193b9e8-4f10-7a21-9b32-0c4d5e6f7a80
                 */
                organization_id: components["parameters"]["OrganizationId"];
            };
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description Usage for the range. */
            200: {
                headers: {
                    "X-Request-Id": components["headers"]["X-Request-Id"];
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["Usage"];
                };
            };
            400: components["responses"]["BadRequest"];
            401: components["responses"]["Unauthenticated"];
            404: components["responses"]["NotFound"];
            422: components["responses"]["InvalidQuery"];
            429: components["responses"]["TooManyRequests"];
            500: components["responses"]["InternalError"];
            503: components["responses"]["ServiceUnavailable"];
        };
    };
    getQuota: {
        parameters: {
            query?: never;
            header?: never;
            path: {
                /**
                 * @description The organization's ID.
                 * @example 0193b9e8-4f10-7a21-9b32-0c4d5e6f7a80
                 */
                organization_id: components["parameters"]["OrganizationId"];
            };
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description The quota state. */
            200: {
                headers: {
                    "X-Request-Id": components["headers"]["X-Request-Id"];
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["Quota"];
                };
            };
            401: components["responses"]["Unauthenticated"];
            404: components["responses"]["NotFound"];
            429: components["responses"]["TooManyRequests"];
            500: components["responses"]["InternalError"];
            503: components["responses"]["ServiceUnavailable"];
        };
    };
    getBilling: {
        parameters: {
            query?: never;
            header?: never;
            path: {
                /**
                 * @description The organization's ID.
                 * @example 0193b9e8-4f10-7a21-9b32-0c4d5e6f7a80
                 */
                organization_id: components["parameters"]["OrganizationId"];
            };
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description The billing state. */
            200: {
                headers: {
                    "X-Request-Id": components["headers"]["X-Request-Id"];
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["Billing"];
                };
            };
            401: components["responses"]["Unauthenticated"];
            404: components["responses"]["NotFound"];
            429: components["responses"]["TooManyRequests"];
            500: components["responses"]["InternalError"];
            503: components["responses"]["ServiceUnavailable"];
        };
    };
    createCheckoutSession: {
        parameters: {
            query?: never;
            header?: {
                /**
                 * @description A unique value for this request, for example a UUID. Send the same value when retrying
                 *     after a timeout or network error, so the change happens only once. Kept for 24 hours.
                 * @example 6f1c2b8e-3d4a-4e5f-9a0b-1c2d3e4f5a6b
                 */
                "Idempotency-Key"?: components["parameters"]["Idempotency-Key"];
            };
            path: {
                /**
                 * @description The organization's ID.
                 * @example 0193b9e8-4f10-7a21-9b32-0c4d5e6f7a80
                 */
                organization_id: components["parameters"]["OrganizationId"];
            };
            cookie?: never;
        };
        requestBody: {
            content: {
                "application/json": components["schemas"]["CheckoutCreate"];
            };
        };
        responses: {
            /** @description The checkout session's address, valid for 24 hours. */
            201: {
                headers: {
                    "X-Request-Id": components["headers"]["X-Request-Id"];
                    "Idempotency-Replayed": components["headers"]["Idempotency-Replayed"];
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["BillingRedirect"];
                };
            };
            400: components["responses"]["BadRequest"];
            401: components["responses"]["Unauthenticated"];
            403: components["responses"]["Forbidden"];
            404: components["responses"]["NotFound"];
            409: components["responses"]["Conflict"];
            422: components["responses"]["InvalidBody"];
            429: components["responses"]["TooManyRequests"];
            500: components["responses"]["InternalError"];
            503: components["responses"]["ServiceUnavailable"];
        };
    };
    createPortalSession: {
        parameters: {
            query?: never;
            header?: {
                /**
                 * @description A unique value for this request, for example a UUID. Send the same value when retrying
                 *     after a timeout or network error, so the change happens only once. Kept for 24 hours.
                 * @example 6f1c2b8e-3d4a-4e5f-9a0b-1c2d3e4f5a6b
                 */
                "Idempotency-Key"?: components["parameters"]["Idempotency-Key"];
            };
            path: {
                /**
                 * @description The organization's ID.
                 * @example 0193b9e8-4f10-7a21-9b32-0c4d5e6f7a80
                 */
                organization_id: components["parameters"]["OrganizationId"];
            };
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description The portal session's address. */
            201: {
                headers: {
                    "X-Request-Id": components["headers"]["X-Request-Id"];
                    "Idempotency-Replayed": components["headers"]["Idempotency-Replayed"];
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["BillingRedirect"];
                };
            };
            401: components["responses"]["Unauthenticated"];
            403: components["responses"]["Forbidden"];
            404: components["responses"]["NotFound"];
            409: components["responses"]["Conflict"];
            422: components["responses"]["InvalidBody"];
            429: components["responses"]["TooManyRequests"];
            500: components["responses"]["InternalError"];
            503: components["responses"]["ServiceUnavailable"];
        };
    };
    listInvoices: {
        parameters: {
            query?: never;
            header?: never;
            path: {
                /**
                 * @description The organization's ID.
                 * @example 0193b9e8-4f10-7a21-9b32-0c4d5e6f7a80
                 */
                organization_id: components["parameters"]["OrganizationId"];
            };
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description The invoices. */
            200: {
                headers: {
                    "X-Request-Id": components["headers"]["X-Request-Id"];
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["InvoiceList"];
                };
            };
            401: components["responses"]["Unauthenticated"];
            403: components["responses"]["Forbidden"];
            404: components["responses"]["NotFound"];
            429: components["responses"]["TooManyRequests"];
            500: components["responses"]["InternalError"];
            503: components["responses"]["ServiceUnavailable"];
        };
    };
    listPublicPlans: {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description The plans. */
            200: {
                headers: {
                    "X-Request-Id": components["headers"]["X-Request-Id"];
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["PlanList"];
                };
            };
            429: components["responses"]["TooManyRequests"];
            500: components["responses"]["InternalError"];
            503: components["responses"]["ServiceUnavailable"];
        };
    };
    receiveStripeEvent: {
        parameters: {
            query?: never;
            header: {
                /**
                 * @description Stripe's signature of the body.
                 * @example t=1767225600,v1=5257a869e7ecebeda32affa62cdca3fa51cad7e77a0e56ff536d0ce8e108d8bd
                 */
                "Stripe-Signature": string;
            };
            path?: never;
            cookie?: never;
        };
        requestBody: {
            content: {
                "application/json": components["schemas"]["StripeEvent"];
            };
        };
        responses: {
            /** @description The event was handled, or had been handled before. */
            200: {
                headers: {
                    "X-Request-Id": components["headers"]["X-Request-Id"];
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["StripeEventReceived"];
                };
            };
            400: components["responses"]["BadRequest"];
            422: components["responses"]["InvalidBody"];
            429: components["responses"]["TooManyRequests"];
            500: components["responses"]["InternalError"];
            503: components["responses"]["ServiceUnavailable"];
        };
    };
    receiveEmailEvent: {
        parameters: {
            query?: never;
            header?: {
                /**
                 * @description The webhook token, which the provider sends as a custom header.
                 * @example 3f9c1a7e5b2d48c6a0e1f2b3c4d5e6f7
                 */
                "X-Webhook-Token"?: string;
            };
            path?: never;
            cookie?: never;
        };
        requestBody: {
            content: {
                "application/json": components["schemas"]["EmailProviderEvent"];
            };
        };
        responses: {
            /** @description The event was handled, or ignored. */
            200: {
                headers: {
                    "X-Request-Id": components["headers"]["X-Request-Id"];
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["EmailEventReceived"];
                };
            };
            400: components["responses"]["BadRequest"];
            401: components["responses"]["Unauthenticated"];
            404: components["responses"]["NotFound"];
            422: components["responses"]["InvalidBody"];
            429: components["responses"]["TooManyRequests"];
            500: components["responses"]["InternalError"];
            503: components["responses"]["ServiceUnavailable"];
        };
    };
    listMembers: {
        parameters: {
            query?: never;
            header?: never;
            path: {
                /**
                 * @description The organization's ID.
                 * @example 0193b9e8-4f10-7a21-9b32-0c4d5e6f7a80
                 */
                organization_id: components["parameters"]["OrganizationId"];
            };
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description The organization's members. */
            200: {
                headers: {
                    "X-Request-Id": components["headers"]["X-Request-Id"];
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["MemberList"];
                };
            };
            401: components["responses"]["Unauthenticated"];
            404: components["responses"]["NotFound"];
            429: components["responses"]["TooManyRequests"];
            500: components["responses"]["InternalError"];
            503: components["responses"]["ServiceUnavailable"];
        };
    };
    removeMember: {
        parameters: {
            query?: never;
            header?: {
                /**
                 * @description A unique value for this request, for example a UUID. Send the same value when retrying
                 *     after a timeout or network error, so the change happens only once. Kept for 24 hours.
                 * @example 6f1c2b8e-3d4a-4e5f-9a0b-1c2d3e4f5a6b
                 */
                "Idempotency-Key"?: components["parameters"]["Idempotency-Key"];
            };
            path: {
                /**
                 * @description The organization's ID.
                 * @example 0193b9e8-4f10-7a21-9b32-0c4d5e6f7a80
                 */
                organization_id: components["parameters"]["OrganizationId"];
                /**
                 * @description The member's user ID. A user who is not a member of the organization returns `404`.
                 * @example 0193ba02-7c1d-7e2f-8a3b-4c5d6e7f8a9b
                 */
                user_id: components["parameters"]["MemberUserId"];
            };
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description The member was removed. */
            204: {
                headers: {
                    "X-Request-Id": components["headers"]["X-Request-Id"];
                    "Idempotency-Replayed": components["headers"]["Idempotency-Replayed"];
                    [name: string]: unknown;
                };
                content?: never;
            };
            401: components["responses"]["Unauthenticated"];
            403: components["responses"]["Forbidden"];
            404: components["responses"]["NotFound"];
            409: components["responses"]["Conflict"];
            422: components["responses"]["IdempotencyKeyReused"];
            429: components["responses"]["TooManyRequests"];
            500: components["responses"]["InternalError"];
            503: components["responses"]["ServiceUnavailable"];
        };
    };
    updateMember: {
        parameters: {
            query?: never;
            header?: {
                /**
                 * @description A unique value for this request, for example a UUID. Send the same value when retrying
                 *     after a timeout or network error, so the change happens only once. Kept for 24 hours.
                 * @example 6f1c2b8e-3d4a-4e5f-9a0b-1c2d3e4f5a6b
                 */
                "Idempotency-Key"?: components["parameters"]["Idempotency-Key"];
            };
            path: {
                /**
                 * @description The organization's ID.
                 * @example 0193b9e8-4f10-7a21-9b32-0c4d5e6f7a80
                 */
                organization_id: components["parameters"]["OrganizationId"];
                /**
                 * @description The member's user ID. A user who is not a member of the organization returns `404`.
                 * @example 0193ba02-7c1d-7e2f-8a3b-4c5d6e7f8a9b
                 */
                user_id: components["parameters"]["MemberUserId"];
            };
            cookie?: never;
        };
        requestBody: {
            content: {
                "application/json": components["schemas"]["MemberUpdate"];
            };
        };
        responses: {
            /** @description The member with the new role. */
            200: {
                headers: {
                    "X-Request-Id": components["headers"]["X-Request-Id"];
                    "Idempotency-Replayed": components["headers"]["Idempotency-Replayed"];
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["Member"];
                };
            };
            400: components["responses"]["BadRequest"];
            401: components["responses"]["Unauthenticated"];
            403: components["responses"]["Forbidden"];
            404: components["responses"]["NotFound"];
            409: components["responses"]["Conflict"];
            422: components["responses"]["InvalidBody"];
            429: components["responses"]["TooManyRequests"];
            500: components["responses"]["InternalError"];
            503: components["responses"]["ServiceUnavailable"];
        };
    };
    leaveOrganization: {
        parameters: {
            query?: never;
            header?: {
                /**
                 * @description A unique value for this request, for example a UUID. Send the same value when retrying
                 *     after a timeout or network error, so the change happens only once. Kept for 24 hours.
                 * @example 6f1c2b8e-3d4a-4e5f-9a0b-1c2d3e4f5a6b
                 */
                "Idempotency-Key"?: components["parameters"]["Idempotency-Key"];
            };
            path: {
                /**
                 * @description The organization's ID.
                 * @example 0193b9e8-4f10-7a21-9b32-0c4d5e6f7a80
                 */
                organization_id: components["parameters"]["OrganizationId"];
            };
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description The caller left the organization. */
            204: {
                headers: {
                    "X-Request-Id": components["headers"]["X-Request-Id"];
                    "Idempotency-Replayed": components["headers"]["Idempotency-Replayed"];
                    [name: string]: unknown;
                };
                content?: never;
            };
            401: components["responses"]["Unauthenticated"];
            404: components["responses"]["NotFound"];
            409: components["responses"]["Conflict"];
            422: components["responses"]["IdempotencyKeyReused"];
            429: components["responses"]["TooManyRequests"];
            500: components["responses"]["InternalError"];
            503: components["responses"]["ServiceUnavailable"];
        };
    };
    listInvitations: {
        parameters: {
            query?: never;
            header?: never;
            path: {
                /**
                 * @description The organization's ID.
                 * @example 0193b9e8-4f10-7a21-9b32-0c4d5e6f7a80
                 */
                organization_id: components["parameters"]["OrganizationId"];
            };
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description The open invitations. */
            200: {
                headers: {
                    "X-Request-Id": components["headers"]["X-Request-Id"];
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["InvitationList"];
                };
            };
            401: components["responses"]["Unauthenticated"];
            403: components["responses"]["Forbidden"];
            404: components["responses"]["NotFound"];
            429: components["responses"]["TooManyRequests"];
            500: components["responses"]["InternalError"];
            503: components["responses"]["ServiceUnavailable"];
        };
    };
    createInvitation: {
        parameters: {
            query?: never;
            header?: {
                /**
                 * @description A unique value for this request, for example a UUID. Send the same value when retrying
                 *     after a timeout or network error, so the change happens only once. Kept for 24 hours.
                 * @example 6f1c2b8e-3d4a-4e5f-9a0b-1c2d3e4f5a6b
                 */
                "Idempotency-Key"?: components["parameters"]["Idempotency-Key"];
            };
            path: {
                /**
                 * @description The organization's ID.
                 * @example 0193b9e8-4f10-7a21-9b32-0c4d5e6f7a80
                 */
                organization_id: components["parameters"]["OrganizationId"];
            };
            cookie?: never;
        };
        requestBody: {
            content: {
                "application/json": components["schemas"]["InvitationCreate"];
            };
        };
        responses: {
            /** @description The invitation, as sent. */
            201: {
                headers: {
                    "X-Request-Id": components["headers"]["X-Request-Id"];
                    "Idempotency-Replayed": components["headers"]["Idempotency-Replayed"];
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["Invitation"];
                };
            };
            400: components["responses"]["BadRequest"];
            401: components["responses"]["Unauthenticated"];
            403: components["responses"]["Forbidden"];
            404: components["responses"]["NotFound"];
            409: components["responses"]["Conflict"];
            422: components["responses"]["InvalidBody"];
            429: components["responses"]["TooManyRequests"];
            500: components["responses"]["InternalError"];
            503: components["responses"]["ServiceUnavailable"];
        };
    };
    revokeInvitation: {
        parameters: {
            query?: never;
            header?: {
                /**
                 * @description A unique value for this request, for example a UUID. Send the same value when retrying
                 *     after a timeout or network error, so the change happens only once. Kept for 24 hours.
                 * @example 6f1c2b8e-3d4a-4e5f-9a0b-1c2d3e4f5a6b
                 */
                "Idempotency-Key"?: components["parameters"]["Idempotency-Key"];
            };
            path: {
                /**
                 * @description The organization's ID.
                 * @example 0193b9e8-4f10-7a21-9b32-0c4d5e6f7a80
                 */
                organization_id: components["parameters"]["OrganizationId"];
                /**
                 * @description The invitation's ID. An invitation of another organization, an accepted or a revoked one returns `404`.
                 * @example 0193bc01-1a2b-7c3d-8e4f-5a6b7c8d9e0f
                 */
                invitation_id: components["parameters"]["InvitationId"];
            };
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description The invitation was revoked. */
            204: {
                headers: {
                    "X-Request-Id": components["headers"]["X-Request-Id"];
                    "Idempotency-Replayed": components["headers"]["Idempotency-Replayed"];
                    [name: string]: unknown;
                };
                content?: never;
            };
            401: components["responses"]["Unauthenticated"];
            403: components["responses"]["Forbidden"];
            404: components["responses"]["NotFound"];
            422: components["responses"]["IdempotencyKeyReused"];
            429: components["responses"]["TooManyRequests"];
            500: components["responses"]["InternalError"];
            503: components["responses"]["ServiceUnavailable"];
        };
    };
    resendInvitation: {
        parameters: {
            query?: never;
            header?: {
                /**
                 * @description A unique value for this request, for example a UUID. Send the same value when retrying
                 *     after a timeout or network error, so the change happens only once. Kept for 24 hours.
                 * @example 6f1c2b8e-3d4a-4e5f-9a0b-1c2d3e4f5a6b
                 */
                "Idempotency-Key"?: components["parameters"]["Idempotency-Key"];
            };
            path: {
                /**
                 * @description The organization's ID.
                 * @example 0193b9e8-4f10-7a21-9b32-0c4d5e6f7a80
                 */
                organization_id: components["parameters"]["OrganizationId"];
                /**
                 * @description The invitation's ID. An invitation of another organization, an accepted or a revoked one returns `404`.
                 * @example 0193bc01-1a2b-7c3d-8e4f-5a6b7c8d9e0f
                 */
                invitation_id: components["parameters"]["InvitationId"];
            };
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description The invitation with its new expiry. */
            200: {
                headers: {
                    "X-Request-Id": components["headers"]["X-Request-Id"];
                    "Idempotency-Replayed": components["headers"]["Idempotency-Replayed"];
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["Invitation"];
                };
            };
            401: components["responses"]["Unauthenticated"];
            403: components["responses"]["Forbidden"];
            404: components["responses"]["NotFound"];
            422: components["responses"]["IdempotencyKeyReused"];
            429: components["responses"]["TooManyRequests"];
            500: components["responses"]["InternalError"];
            503: components["responses"]["ServiceUnavailable"];
        };
    };
    describeInvitation: {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        requestBody: {
            content: {
                "application/json": components["schemas"]["InvitationToken"];
            };
        };
        responses: {
            /** @description The invitation. */
            200: {
                headers: {
                    "X-Request-Id": components["headers"]["X-Request-Id"];
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["InvitationPreview"];
                };
            };
            400: components["responses"]["BadRequest"];
            401: components["responses"]["Unauthenticated"];
            404: components["responses"]["NotFound"];
            422: components["responses"]["InvalidBody"];
            429: components["responses"]["TooManyRequests"];
            500: components["responses"]["InternalError"];
            503: components["responses"]["ServiceUnavailable"];
        };
    };
    acceptInvitation: {
        parameters: {
            query?: never;
            header?: {
                /**
                 * @description A unique value for this request, for example a UUID. Send the same value when retrying
                 *     after a timeout or network error, so the change happens only once. Kept for 24 hours.
                 * @example 6f1c2b8e-3d4a-4e5f-9a0b-1c2d3e4f5a6b
                 */
                "Idempotency-Key"?: components["parameters"]["Idempotency-Key"];
            };
            path?: never;
            cookie?: never;
        };
        requestBody: {
            content: {
                "application/json": components["schemas"]["InvitationToken"];
            };
        };
        responses: {
            /** @description The organization the caller joined, with their role. */
            200: {
                headers: {
                    "X-Request-Id": components["headers"]["X-Request-Id"];
                    "Idempotency-Replayed": components["headers"]["Idempotency-Replayed"];
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["Organization"];
                };
            };
            400: components["responses"]["BadRequest"];
            401: components["responses"]["Unauthenticated"];
            403: components["responses"]["Forbidden"];
            404: components["responses"]["NotFound"];
            409: components["responses"]["Conflict"];
            422: components["responses"]["InvalidBody"];
            429: components["responses"]["TooManyRequests"];
            500: components["responses"]["InternalError"];
            503: components["responses"]["ServiceUnavailable"];
        };
    };
    listApiKeys: {
        parameters: {
            query?: never;
            header?: never;
            path: {
                /**
                 * @description The organization's ID.
                 * @example 0193b9e8-4f10-7a21-9b32-0c4d5e6f7a80
                 */
                organization_id: components["parameters"]["OrganizationId"];
            };
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description The organization's API keys. */
            200: {
                headers: {
                    "X-Request-Id": components["headers"]["X-Request-Id"];
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["ApiKeyList"];
                };
            };
            401: components["responses"]["Unauthenticated"];
            404: components["responses"]["NotFound"];
            429: components["responses"]["TooManyRequests"];
            500: components["responses"]["InternalError"];
            503: components["responses"]["ServiceUnavailable"];
        };
    };
    createApiKey: {
        parameters: {
            query?: never;
            header?: never;
            path: {
                /**
                 * @description The organization's ID.
                 * @example 0193b9e8-4f10-7a21-9b32-0c4d5e6f7a80
                 */
                organization_id: components["parameters"]["OrganizationId"];
            };
            cookie?: never;
        };
        requestBody: {
            content: {
                "application/json": components["schemas"]["ApiKeyCreate"];
            };
        };
        responses: {
            /** @description The new key and its secret. */
            201: {
                headers: {
                    "X-Request-Id": components["headers"]["X-Request-Id"];
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["ApiKeySecret"];
                };
            };
            400: components["responses"]["BadRequest"];
            401: components["responses"]["Unauthenticated"];
            403: components["responses"]["Forbidden"];
            404: components["responses"]["NotFound"];
            409: components["responses"]["Conflict"];
            422: components["responses"]["InvalidBody"];
            429: components["responses"]["TooManyRequests"];
            500: components["responses"]["InternalError"];
            503: components["responses"]["ServiceUnavailable"];
        };
    };
    revokeApiKey: {
        parameters: {
            query?: never;
            header?: {
                /**
                 * @description A unique value for this request, for example a UUID. Send the same value when retrying
                 *     after a timeout or network error, so the change happens only once. Kept for 24 hours.
                 * @example 6f1c2b8e-3d4a-4e5f-9a0b-1c2d3e4f5a6b
                 */
                "Idempotency-Key"?: components["parameters"]["Idempotency-Key"];
            };
            path: {
                /**
                 * @description The organization's ID.
                 * @example 0193b9e8-4f10-7a21-9b32-0c4d5e6f7a80
                 */
                organization_id: components["parameters"]["OrganizationId"];
                /**
                 * @description The API key's ID. A key of another organization, or a revoked key, returns `404`.
                 * @example 0193bb10-2c3d-7e4f-8a5b-6c7d8e9f0a1b
                 */
                api_key_id: components["parameters"]["ApiKeyId"];
            };
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description The key was revoked. */
            204: {
                headers: {
                    "X-Request-Id": components["headers"]["X-Request-Id"];
                    "Idempotency-Replayed": components["headers"]["Idempotency-Replayed"];
                    [name: string]: unknown;
                };
                content?: never;
            };
            401: components["responses"]["Unauthenticated"];
            403: components["responses"]["Forbidden"];
            404: components["responses"]["NotFound"];
            422: components["responses"]["IdempotencyKeyReused"];
            429: components["responses"]["TooManyRequests"];
            500: components["responses"]["InternalError"];
            503: components["responses"]["ServiceUnavailable"];
        };
    };
    rotateApiKey: {
        parameters: {
            query?: never;
            header?: never;
            path: {
                /**
                 * @description The organization's ID.
                 * @example 0193b9e8-4f10-7a21-9b32-0c4d5e6f7a80
                 */
                organization_id: components["parameters"]["OrganizationId"];
                /**
                 * @description The API key's ID. A key of another organization, or a revoked key, returns `404`.
                 * @example 0193bb10-2c3d-7e4f-8a5b-6c7d8e9f0a1b
                 */
                api_key_id: components["parameters"]["ApiKeyId"];
            };
            cookie?: never;
        };
        requestBody?: {
            content: {
                "application/json": components["schemas"]["ApiKeyRotate"];
            };
        };
        responses: {
            /** @description The key and its new secret. */
            200: {
                headers: {
                    "X-Request-Id": components["headers"]["X-Request-Id"];
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["ApiKeySecret"];
                };
            };
            400: components["responses"]["BadRequest"];
            401: components["responses"]["Unauthenticated"];
            403: components["responses"]["Forbidden"];
            404: components["responses"]["NotFound"];
            422: components["responses"]["InvalidBody"];
            429: components["responses"]["TooManyRequests"];
            500: components["responses"]["InternalError"];
            503: components["responses"]["ServiceUnavailable"];
        };
    };
    listAuditRecords: {
        parameters: {
            query?: {
                /**
                 * @description An action, or the part before its first dot for all of its actions.
                 * @example export
                 */
                action?: string;
                /** @description Only records about this kind of resource, for example `site` or `deletion_request`. */
                target_type?: string;
                /** @description Only records about this resource. */
                target_id?: components["schemas"]["Id"];
                /** @description Only records of this user. */
                actor_id?: components["schemas"]["Id"];
                /** @description Only records from this time on. */
                from?: string;
                /** @description Only records before this time. */
                to?: string;
                /** @description Maximum number of items on the page. */
                limit?: components["parameters"]["Limit"];
                /** @description The `next_cursor` of the previous page. Omit it for the first page. */
                cursor?: components["parameters"]["Cursor"];
            };
            header?: never;
            path: {
                /**
                 * @description The organization's ID.
                 * @example 0193b9e8-4f10-7a21-9b32-0c4d5e6f7a80
                 */
                organization_id: components["parameters"]["OrganizationId"];
            };
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description A page of audit records. */
            200: {
                headers: {
                    "X-Request-Id": components["headers"]["X-Request-Id"];
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["AuditRecordPage"];
                };
            };
            400: components["responses"]["BadRequest"];
            401: components["responses"]["Unauthenticated"];
            403: components["responses"]["Forbidden"];
            404: components["responses"]["NotFound"];
            422: components["responses"]["InvalidQuery"];
            429: components["responses"]["TooManyRequests"];
            500: components["responses"]["InternalError"];
            503: components["responses"]["ServiceUnavailable"];
        };
    };
    listSupportGrants: {
        parameters: {
            query?: never;
            header?: never;
            path: {
                /**
                 * @description The organization's ID.
                 * @example 0193b9e8-4f10-7a21-9b32-0c4d5e6f7a80
                 */
                organization_id: components["parameters"]["OrganizationId"];
            };
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description The grants. */
            200: {
                headers: {
                    "X-Request-Id": components["headers"]["X-Request-Id"];
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["SupportGrantList"];
                };
            };
            401: components["responses"]["Unauthenticated"];
            403: components["responses"]["Forbidden"];
            404: components["responses"]["NotFound"];
            429: components["responses"]["TooManyRequests"];
            500: components["responses"]["InternalError"];
            503: components["responses"]["ServiceUnavailable"];
        };
    };
    createSupportGrant: {
        parameters: {
            query?: never;
            header?: {
                /**
                 * @description A unique value for this request, for example a UUID. Send the same value when retrying
                 *     after a timeout or network error, so the change happens only once. Kept for 24 hours.
                 * @example 6f1c2b8e-3d4a-4e5f-9a0b-1c2d3e4f5a6b
                 */
                "Idempotency-Key"?: components["parameters"]["Idempotency-Key"];
            };
            path: {
                /**
                 * @description The organization's ID.
                 * @example 0193b9e8-4f10-7a21-9b32-0c4d5e6f7a80
                 */
                organization_id: components["parameters"]["OrganizationId"];
            };
            cookie?: never;
        };
        requestBody: {
            content: {
                "application/json": components["schemas"]["SupportGrantCreate"];
            };
        };
        responses: {
            /** @description The new grant. */
            201: {
                headers: {
                    "X-Request-Id": components["headers"]["X-Request-Id"];
                    "Idempotency-Replayed": components["headers"]["Idempotency-Replayed"];
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["SupportGrant"];
                };
            };
            400: components["responses"]["BadRequest"];
            401: components["responses"]["Unauthenticated"];
            403: components["responses"]["Forbidden"];
            404: components["responses"]["NotFound"];
            422: components["responses"]["InvalidBody"];
            429: components["responses"]["TooManyRequests"];
            500: components["responses"]["InternalError"];
            503: components["responses"]["ServiceUnavailable"];
        };
    };
    revokeSupportGrant: {
        parameters: {
            query?: never;
            header?: {
                /**
                 * @description A unique value for this request, for example a UUID. Send the same value when retrying
                 *     after a timeout or network error, so the change happens only once. Kept for 24 hours.
                 * @example 6f1c2b8e-3d4a-4e5f-9a0b-1c2d3e4f5a6b
                 */
                "Idempotency-Key"?: components["parameters"]["Idempotency-Key"];
            };
            path: {
                /**
                 * @description The organization's ID.
                 * @example 0193b9e8-4f10-7a21-9b32-0c4d5e6f7a80
                 */
                organization_id: components["parameters"]["OrganizationId"];
                /**
                 * @description The grant's ID. A grant of another organization returns `404`.
                 * @example 0193cc20-5a6b-7c8d-9e0f-1a2b3c4d5e6f
                 */
                grant_id: components["parameters"]["SupportGrantId"];
            };
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description The grant, ended. */
            200: {
                headers: {
                    "X-Request-Id": components["headers"]["X-Request-Id"];
                    "Idempotency-Replayed": components["headers"]["Idempotency-Replayed"];
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["SupportGrant"];
                };
            };
            401: components["responses"]["Unauthenticated"];
            403: components["responses"]["Forbidden"];
            404: components["responses"]["NotFound"];
            422: components["responses"]["IdempotencyKeyReused"];
            429: components["responses"]["TooManyRequests"];
            500: components["responses"]["InternalError"];
            503: components["responses"]["ServiceUnavailable"];
        };
    };
    listSuspensions: {
        parameters: {
            query?: never;
            header?: never;
            path: {
                /**
                 * @description The organization's ID.
                 * @example 0193b9e8-4f10-7a21-9b32-0c4d5e6f7a80
                 */
                organization_id: components["parameters"]["OrganizationId"];
            };
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description The suspensions. */
            200: {
                headers: {
                    "X-Request-Id": components["headers"]["X-Request-Id"];
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["SuspensionList"];
                };
            };
            401: components["responses"]["Unauthenticated"];
            404: components["responses"]["NotFound"];
            429: components["responses"]["TooManyRequests"];
            500: components["responses"]["InternalError"];
            503: components["responses"]["ServiceUnavailable"];
        };
    };
    listDeletionRequests: {
        parameters: {
            query?: {
                /** @description Maximum number of items on the page. */
                limit?: components["parameters"]["Limit"];
                /** @description The `next_cursor` of the previous page. Omit it for the first page. */
                cursor?: components["parameters"]["Cursor"];
            };
            header?: never;
            path: {
                /**
                 * @description The site's ID.
                 * @example 0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01
                 */
                site_id: components["parameters"]["SiteId"];
            };
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description A page of deletion requests. */
            200: {
                headers: {
                    "X-Request-Id": components["headers"]["X-Request-Id"];
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["DeletionRequestPage"];
                };
            };
            400: components["responses"]["BadRequest"];
            401: components["responses"]["Unauthenticated"];
            404: components["responses"]["NotFound"];
            422: components["responses"]["InvalidQuery"];
            429: components["responses"]["TooManyRequests"];
            500: components["responses"]["InternalError"];
            503: components["responses"]["ServiceUnavailable"];
        };
    };
    createDeletionRequest: {
        parameters: {
            query?: never;
            header?: {
                /**
                 * @description A unique value for this request, for example a UUID. Send the same value when retrying
                 *     after a timeout or network error, so the change happens only once. Kept for 24 hours.
                 * @example 6f1c2b8e-3d4a-4e5f-9a0b-1c2d3e4f5a6b
                 */
                "Idempotency-Key"?: components["parameters"]["Idempotency-Key"];
            };
            path: {
                /**
                 * @description The site's ID.
                 * @example 0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01
                 */
                site_id: components["parameters"]["SiteId"];
            };
            cookie?: never;
        };
        requestBody: {
            content: {
                "application/json": components["schemas"]["DeletionCriteria"];
            };
        };
        responses: {
            /** @description The deletion request was created. The matching events are being hidden. */
            202: {
                headers: {
                    "X-Request-Id": components["headers"]["X-Request-Id"];
                    /** @description Path of the deletion request, to follow its progress. */
                    Location?: string;
                    "Idempotency-Replayed": components["headers"]["Idempotency-Replayed"];
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["DeletionRequest"];
                };
            };
            400: components["responses"]["BadRequest"];
            401: components["responses"]["Unauthenticated"];
            403: components["responses"]["Forbidden"];
            404: components["responses"]["NotFound"];
            409: components["responses"]["Conflict"];
            422: components["responses"]["InvalidBody"];
            429: components["responses"]["TooManyRequests"];
            500: components["responses"]["InternalError"];
            503: components["responses"]["ServiceUnavailable"];
        };
    };
    getDeletionRequest: {
        parameters: {
            query?: never;
            header?: never;
            path: {
                /**
                 * @description The deletion request's ID, from the `202` response or its `Location` header.
                 * @example 0193ba12-0a1b-7c2d-9e3f-4a5b6c7d8e90
                 */
                deletion_request_id: components["schemas"]["Id"];
            };
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description The deletion request. */
            200: {
                headers: {
                    "X-Request-Id": components["headers"]["X-Request-Id"];
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["DeletionRequest"];
                };
            };
            401: components["responses"]["Unauthenticated"];
            404: components["responses"]["NotFound"];
            429: components["responses"]["TooManyRequests"];
            500: components["responses"]["InternalError"];
            503: components["responses"]["ServiceUnavailable"];
        };
    };
    listExports: {
        parameters: {
            query?: {
                /** @description Maximum number of items on the page. */
                limit?: components["parameters"]["Limit"];
                /** @description The `next_cursor` of the previous page. Omit it for the first page. */
                cursor?: components["parameters"]["Cursor"];
            };
            header?: never;
            path: {
                /**
                 * @description The site's ID.
                 * @example 0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01
                 */
                site_id: components["parameters"]["SiteId"];
            };
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description A page of exports. */
            200: {
                headers: {
                    "X-Request-Id": components["headers"]["X-Request-Id"];
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["ExportPage"];
                };
            };
            400: components["responses"]["BadRequest"];
            401: components["responses"]["Unauthenticated"];
            403: components["responses"]["Forbidden"];
            404: components["responses"]["NotFound"];
            422: components["responses"]["InvalidQuery"];
            429: components["responses"]["TooManyRequests"];
            500: components["responses"]["InternalError"];
            503: components["responses"]["ServiceUnavailable"];
        };
    };
    createExport: {
        parameters: {
            query?: never;
            header?: {
                /**
                 * @description A unique value for this request, for example a UUID. Send the same value when retrying
                 *     after a timeout or network error, so the change happens only once. Kept for 24 hours.
                 * @example 6f1c2b8e-3d4a-4e5f-9a0b-1c2d3e4f5a6b
                 */
                "Idempotency-Key"?: components["parameters"]["Idempotency-Key"];
            };
            path: {
                /**
                 * @description The site's ID.
                 * @example 0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01
                 */
                site_id: components["parameters"]["SiteId"];
            };
            cookie?: never;
        };
        requestBody: {
            content: {
                "application/json": components["schemas"]["ExportCreate"];
            };
        };
        responses: {
            /** @description The export was created and will run shortly. */
            202: {
                headers: {
                    "X-Request-Id": components["headers"]["X-Request-Id"];
                    /** @description Path of the export, to follow its progress. */
                    Location?: string;
                    "Idempotency-Replayed": components["headers"]["Idempotency-Replayed"];
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["Export"];
                };
            };
            400: components["responses"]["BadRequest"];
            401: components["responses"]["Unauthenticated"];
            403: components["responses"]["Forbidden"];
            404: components["responses"]["NotFound"];
            409: components["responses"]["Conflict"];
            422: components["responses"]["InvalidBody"];
            429: components["responses"]["TooManyRequests"];
            500: components["responses"]["InternalError"];
            503: components["responses"]["ServiceUnavailable"];
        };
    };
    getExport: {
        parameters: {
            query?: never;
            header?: never;
            path: {
                /**
                 * @description The export's ID, from the `202` response or its `Location` header.
                 * @example 0193bc20-1a2b-7c3d-8e4f-5a6b7c8d9e0f
                 */
                export_id: components["schemas"]["Id"];
            };
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description The export. */
            200: {
                headers: {
                    "X-Request-Id": components["headers"]["X-Request-Id"];
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["Export"];
                };
            };
            401: components["responses"]["Unauthenticated"];
            403: components["responses"]["Forbidden"];
            404: components["responses"]["NotFound"];
            429: components["responses"]["TooManyRequests"];
            500: components["responses"]["InternalError"];
            503: components["responses"]["ServiceUnavailable"];
        };
    };
    deleteExport: {
        parameters: {
            query?: never;
            header?: {
                /**
                 * @description A unique value for this request, for example a UUID. Send the same value when retrying
                 *     after a timeout or network error, so the change happens only once. Kept for 24 hours.
                 * @example 6f1c2b8e-3d4a-4e5f-9a0b-1c2d3e4f5a6b
                 */
                "Idempotency-Key"?: components["parameters"]["Idempotency-Key"];
            };
            path: {
                /**
                 * @description The export's ID, from the `202` response or its `Location` header.
                 * @example 0193bc20-1a2b-7c3d-8e4f-5a6b7c8d9e0f
                 */
                export_id: components["schemas"]["Id"];
            };
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description The export is cancelled, or its file deleted. */
            204: {
                headers: {
                    "X-Request-Id": components["headers"]["X-Request-Id"];
                    "Idempotency-Replayed": components["headers"]["Idempotency-Replayed"];
                    [name: string]: unknown;
                };
                content?: never;
            };
            401: components["responses"]["Unauthenticated"];
            403: components["responses"]["Forbidden"];
            404: components["responses"]["NotFound"];
            422: components["responses"]["IdempotencyKeyReused"];
            429: components["responses"]["TooManyRequests"];
            500: components["responses"]["InternalError"];
            503: components["responses"]["ServiceUnavailable"];
        };
    };
    listExportSchedules: {
        parameters: {
            query?: never;
            header?: never;
            path: {
                /**
                 * @description The site's ID.
                 * @example 0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01
                 */
                site_id: components["parameters"]["SiteId"];
            };
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description The schedules. */
            200: {
                headers: {
                    "X-Request-Id": components["headers"]["X-Request-Id"];
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["ExportScheduleList"];
                };
            };
            401: components["responses"]["Unauthenticated"];
            403: components["responses"]["Forbidden"];
            404: components["responses"]["NotFound"];
            429: components["responses"]["TooManyRequests"];
            500: components["responses"]["InternalError"];
            503: components["responses"]["ServiceUnavailable"];
        };
    };
    createExportSchedule: {
        parameters: {
            query?: never;
            header?: {
                /**
                 * @description A unique value for this request, for example a UUID. Send the same value when retrying
                 *     after a timeout or network error, so the change happens only once. Kept for 24 hours.
                 * @example 6f1c2b8e-3d4a-4e5f-9a0b-1c2d3e4f5a6b
                 */
                "Idempotency-Key"?: components["parameters"]["Idempotency-Key"];
            };
            path: {
                /**
                 * @description The site's ID.
                 * @example 0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01
                 */
                site_id: components["parameters"]["SiteId"];
            };
            cookie?: never;
        };
        requestBody: {
            content: {
                "application/json": components["schemas"]["ExportScheduleCreate"];
            };
        };
        responses: {
            /** @description The schedule was created. */
            201: {
                headers: {
                    "X-Request-Id": components["headers"]["X-Request-Id"];
                    "Idempotency-Replayed": components["headers"]["Idempotency-Replayed"];
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["ExportSchedule"];
                };
            };
            400: components["responses"]["BadRequest"];
            401: components["responses"]["Unauthenticated"];
            403: components["responses"]["Forbidden"];
            404: components["responses"]["NotFound"];
            409: components["responses"]["Conflict"];
            422: components["responses"]["InvalidBody"];
            429: components["responses"]["TooManyRequests"];
            500: components["responses"]["InternalError"];
            503: components["responses"]["ServiceUnavailable"];
        };
    };
    deleteExportSchedule: {
        parameters: {
            query?: never;
            header?: {
                /**
                 * @description A unique value for this request, for example a UUID. Send the same value when retrying
                 *     after a timeout or network error, so the change happens only once. Kept for 24 hours.
                 * @example 6f1c2b8e-3d4a-4e5f-9a0b-1c2d3e4f5a6b
                 */
                "Idempotency-Key"?: components["parameters"]["Idempotency-Key"];
            };
            path: {
                /**
                 * @description The schedule's ID.
                 * @example 0193bc30-4d5e-7f6a-8b7c-9d0e1f2a3b4c
                 */
                export_schedule_id: components["schemas"]["Id"];
            };
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description The schedule was deleted. */
            204: {
                headers: {
                    "X-Request-Id": components["headers"]["X-Request-Id"];
                    "Idempotency-Replayed": components["headers"]["Idempotency-Replayed"];
                    [name: string]: unknown;
                };
                content?: never;
            };
            401: components["responses"]["Unauthenticated"];
            403: components["responses"]["Forbidden"];
            404: components["responses"]["NotFound"];
            422: components["responses"]["IdempotencyKeyReused"];
            429: components["responses"]["TooManyRequests"];
            500: components["responses"]["InternalError"];
            503: components["responses"]["ServiceUnavailable"];
        };
    };
    listImports: {
        parameters: {
            query?: {
                /** @description Maximum number of items on the page. */
                limit?: components["parameters"]["Limit"];
                /** @description The `next_cursor` of the previous page. Omit it for the first page. */
                cursor?: components["parameters"]["Cursor"];
            };
            header?: never;
            path: {
                /**
                 * @description The site's ID.
                 * @example 0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01
                 */
                site_id: components["parameters"]["SiteId"];
            };
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description A page of imports. */
            200: {
                headers: {
                    "X-Request-Id": components["headers"]["X-Request-Id"];
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["ImportPage"];
                };
            };
            400: components["responses"]["BadRequest"];
            401: components["responses"]["Unauthenticated"];
            403: components["responses"]["Forbidden"];
            404: components["responses"]["NotFound"];
            422: components["responses"]["InvalidQuery"];
            429: components["responses"]["TooManyRequests"];
            500: components["responses"]["InternalError"];
            503: components["responses"]["ServiceUnavailable"];
        };
    };
    createImport: {
        parameters: {
            query?: never;
            header?: {
                /**
                 * @description A unique value for this request, for example a UUID. Send the same value when retrying
                 *     after a timeout or network error, so the change happens only once. Kept for 24 hours.
                 * @example 6f1c2b8e-3d4a-4e5f-9a0b-1c2d3e4f5a6b
                 */
                "Idempotency-Key"?: components["parameters"]["Idempotency-Key"];
            };
            path: {
                /**
                 * @description The site's ID.
                 * @example 0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01
                 */
                site_id: components["parameters"]["SiteId"];
            };
            cookie?: never;
        };
        requestBody: {
            content: {
                "application/json": components["schemas"]["ImportCreate"];
            };
        };
        responses: {
            /** @description The import was created; upload the file to `upload_url`. */
            201: {
                headers: {
                    "X-Request-Id": components["headers"]["X-Request-Id"];
                    /** @description Path of the import. */
                    Location?: string;
                    "Idempotency-Replayed": components["headers"]["Idempotency-Replayed"];
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["Import"];
                };
            };
            400: components["responses"]["BadRequest"];
            401: components["responses"]["Unauthenticated"];
            403: components["responses"]["Forbidden"];
            404: components["responses"]["NotFound"];
            409: components["responses"]["Conflict"];
            422: components["responses"]["InvalidBody"];
            429: components["responses"]["TooManyRequests"];
            500: components["responses"]["InternalError"];
            503: components["responses"]["ServiceUnavailable"];
        };
    };
    getImport: {
        parameters: {
            query?: never;
            header?: never;
            path: {
                /**
                 * @description The import's ID.
                 * @example 0193bc40-5e6f-7a8b-9c0d-1e2f3a4b5c6d
                 */
                import_id: components["parameters"]["ImportId"];
            };
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description The import. */
            200: {
                headers: {
                    "X-Request-Id": components["headers"]["X-Request-Id"];
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["Import"];
                };
            };
            401: components["responses"]["Unauthenticated"];
            403: components["responses"]["Forbidden"];
            404: components["responses"]["NotFound"];
            429: components["responses"]["TooManyRequests"];
            500: components["responses"]["InternalError"];
            503: components["responses"]["ServiceUnavailable"];
        };
    };
    deleteImport: {
        parameters: {
            query?: never;
            header?: {
                /**
                 * @description A unique value for this request, for example a UUID. Send the same value when retrying
                 *     after a timeout or network error, so the change happens only once. Kept for 24 hours.
                 * @example 6f1c2b8e-3d4a-4e5f-9a0b-1c2d3e4f5a6b
                 */
                "Idempotency-Key"?: components["parameters"]["Idempotency-Key"];
            };
            path: {
                /**
                 * @description The import's ID.
                 * @example 0193bc40-5e6f-7a8b-9c0d-1e2f3a4b5c6d
                 */
                import_id: components["parameters"]["ImportId"];
            };
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description The import is cancelled, or had already ended. */
            204: {
                headers: {
                    "X-Request-Id": components["headers"]["X-Request-Id"];
                    "Idempotency-Replayed": components["headers"]["Idempotency-Replayed"];
                    [name: string]: unknown;
                };
                content?: never;
            };
            401: components["responses"]["Unauthenticated"];
            403: components["responses"]["Forbidden"];
            404: components["responses"]["NotFound"];
            409: components["responses"]["Conflict"];
            422: components["responses"]["IdempotencyKeyReused"];
            429: components["responses"]["TooManyRequests"];
            500: components["responses"]["InternalError"];
            503: components["responses"]["ServiceUnavailable"];
        };
    };
    startImport: {
        parameters: {
            query?: never;
            header?: {
                /**
                 * @description A unique value for this request, for example a UUID. Send the same value when retrying
                 *     after a timeout or network error, so the change happens only once. Kept for 24 hours.
                 * @example 6f1c2b8e-3d4a-4e5f-9a0b-1c2d3e4f5a6b
                 */
                "Idempotency-Key"?: components["parameters"]["Idempotency-Key"];
            };
            path: {
                /**
                 * @description The import's ID.
                 * @example 0193bc40-5e6f-7a8b-9c0d-1e2f3a4b5c6d
                 */
                import_id: components["parameters"]["ImportId"];
            };
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description The import is queued. */
            202: {
                headers: {
                    "X-Request-Id": components["headers"]["X-Request-Id"];
                    "Idempotency-Replayed": components["headers"]["Idempotency-Replayed"];
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["Import"];
                };
            };
            401: components["responses"]["Unauthenticated"];
            403: components["responses"]["Forbidden"];
            404: components["responses"]["NotFound"];
            409: components["responses"]["Conflict"];
            422: components["responses"]["IdempotencyKeyReused"];
            429: components["responses"]["TooManyRequests"];
            500: components["responses"]["InternalError"];
            503: components["responses"]["ServiceUnavailable"];
        };
    };
}
