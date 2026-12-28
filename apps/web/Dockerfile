# syntax=docker/dockerfile:1
#
# Web app image (Next.js standalone server). Build from the repository root, because the app uses the
# workspace packages @openmetrics/api-client and @openmetrics/tracker (served at /om.js and /s/om.<hash>.js):
#   docker build -f apps/web/Dockerfile -t openmetrics-web .
# Runtime settings (docs/identity.md, README "Data in the web app"): AUTH_URL, AUTH_SECRET,
# AUTH_ZITADEL_ISSUER, AUTH_ZITADEL_ID, AUTH_ZITADEL_SECRET, BACKEND_URL or API_MOCKING=enabled, and for
# the tracking snippet TRACKING_API_URL and TRACKER_CDN_URL.

FROM node:26-alpine AS build
WORKDIR /workspace
# Node 25 and later no longer bundle corepack; install it to use the pnpm version pinned in package.json.
RUN npm install -g corepack@0.37.0 && corepack enable

# Manifests first, so the dependency layer is reused while only source files change.
COPY package.json pnpm-lock.yaml pnpm-workspace.yaml ./
COPY apps/web/package.json apps/web/
COPY packages/api-client/package.json packages/api-client/
COPY packages/tracker/package.json packages/tracker/
COPY contracts/package.json contracts/
RUN --mount=type=cache,target=/root/.local/share/pnpm/store \
    pnpm install --frozen-lockfile --filter @openmetrics/web...

COPY packages/api-client packages/api-client
COPY packages/tracker packages/tracker
COPY apps/web apps/web
RUN pnpm --filter @openmetrics/web build

# --- Runtime: the standalone server only, running as an unprivileged user. ---
FROM node:26-alpine
WORKDIR /app
ENV NODE_ENV=production HOSTNAME=0.0.0.0 PORT=3000

COPY --from=build --chown=node:node /workspace/apps/web/.next/standalone ./
COPY --from=build --chown=node:node /workspace/apps/web/.next/static ./apps/web/.next/static
COPY --from=build --chown=node:node /workspace/apps/web/public ./apps/web/public

USER node
EXPOSE 3000

HEALTHCHECK --interval=10s --timeout=3s --start-period=20s --retries=3 \
    CMD wget -qO /dev/null http://127.0.0.1:3000/login || exit 1

CMD ["node", "apps/web/server.js"]
