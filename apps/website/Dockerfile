# syntax=docker/dockerfile:1
#
# Website image (Next.js standalone server). Build from the repository root, like the other images:
#   docker build -f apps/website/Dockerfile -t openmetrics-website .
# Runtime settings (apps/website/README.md): APP_URL, DOCS_URL, BACKEND_URL and STATUS_ORIGIN.

FROM node:24-alpine AS build
WORKDIR /workspace
RUN corepack enable

# Manifests first, so the dependency layer is reused while only source files change.
COPY package.json pnpm-lock.yaml pnpm-workspace.yaml ./
COPY apps/website/package.json apps/website/
RUN --mount=type=cache,target=/root/.local/share/pnpm/store \
    pnpm install --frozen-lockfile --filter @openmetrics/website...

COPY apps/website apps/website
RUN pnpm --filter @openmetrics/website build

# --- Runtime: the standalone server only, running as an unprivileged user. ---
FROM node:24-alpine
WORKDIR /app
ENV NODE_ENV=production HOSTNAME=0.0.0.0 PORT=3200

COPY --from=build --chown=node:node /workspace/apps/website/.next/standalone ./
COPY --from=build --chown=node:node /workspace/apps/website/.next/static ./apps/website/.next/static

USER node
EXPOSE 3200

HEALTHCHECK --interval=10s --timeout=3s --start-period=20s --retries=3 \
    CMD wget -qO /dev/null http://127.0.0.1:3200/ || exit 1

CMD ["node", "apps/website/server.js"]
