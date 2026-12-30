#!/usr/bin/env node
// `pnpm test:journeys`: the user journeys (apps/web/journeys/) against the full stack.
//
// 1. Starts deploy/docker-compose.yml as its own Compose project (openmetrics-journeys) on its own ports, so a
//    running `pnpm dev:all` is not touched, and configures its Zitadel (deploy/zitadel/setup.mjs) with an env
//    file in a temporary directory.
// 2. Builds the backend jar and the web app (JOURNEYS_SKIP_BUILD=1 reuses the last builds) and starts both: the
//    backend on the stack's databases and Zitadel, billing through a Stripe stub (tools/stripe-stub.mjs), the web app
//    with `next start`, signed in with that Zitadel and reading from that backend.
// 3. Runs Playwright with apps/web/playwright.journeys.config.ts; further arguments go to Playwright.
// 4. Stops the web app, the backend and the stub and removes the stack with its volumes. Their logs are in
//    apps/web/journeys-logs/.
//
// No dependencies: Node.js built-ins only. Runs on Windows too: commands go through the shell there (pnpm.cmd,
// mvnw.cmd), and the children are stopped with `taskkill /t`, as tools/dev-all.mjs does.

import { execFileSync, spawn } from "node:child_process";
import { randomBytes } from "node:crypto";
import { closeSync, mkdirSync, mkdtempSync, openSync, readFileSync, rmSync } from "node:fs";
import { createConnection } from "node:net";
import { tmpdir } from "node:os";
import { dirname, join } from "node:path";
import { fileURLToPath } from "node:url";

const root = join(dirname(fileURLToPath(import.meta.url)), "..");
const web = join(root, "apps", "web");
// Not in test-results-journeys: Playwright empties its output folder when it starts, which would remove the logs.
const logs = join(web, "journeys-logs");

const PORTS = { web: 3200, backend: 18080, postgres: 15432, clickhouseHttp: 18123, clickhouseNative: 19000, zitadel: 18081, mailpitUi: 18025, mailpitSmtp: 11025, objectStorage: 19100, stripe: 12111 };
const webUrl = `http://localhost:${PORTS.web}`;
const backendUrl = `http://localhost:${PORTS.backend}`;
const zitadelUrl = `http://localhost:${PORTS.zitadel}`;
const stripeUrl = `http://localhost:${PORTS.stripe}`;

// Every docker compose call below, also the ones setup.mjs makes, uses this project and these ports.
const stackEnv = {
  ...process.env,
  COMPOSE_PROJECT_NAME: "openmetrics-journeys",
  POSTGRES_PORT: String(PORTS.postgres),
  CLICKHOUSE_HTTP_PORT: String(PORTS.clickhouseHttp),
  CLICKHOUSE_NATIVE_PORT: String(PORTS.clickhouseNative),
  ZITADEL_PORT: String(PORTS.zitadel),
  MAILPIT_UI_PORT: String(PORTS.mailpitUi),
  MAILPIT_SMTP_PORT: String(PORTS.mailpitSmtp),
  OBJECT_STORAGE_PORT: String(PORTS.objectStorage),
  OBJECT_STORAGE_CORS_ORIGIN: `http://localhost:${PORTS.web}`,
};
const compose = ["compose", "-f", join(root, "deploy", "docker-compose.yml")];

function step(message) {
  console.log(`\n\x1b[1m▸ ${message}\x1b[0m`);
}

const windows = process.platform === "win32";

function sh(command, args, options = {}) {
  execFileSync(command, args, { stdio: "inherit", env: stackEnv, shell: windows, ...options });
}

function portInUse(port) {
  return new Promise((resolve) => {
    const socket = createConnection({ port, host: "127.0.0.1" });
    socket.once("connect", () => socket.end(() => resolve(true)));
    socket.once("error", () => resolve(false));
  });
}

async function waitFor(name, url, child) {
  const deadline = Date.now() + 3 * 60_000;
  while (Date.now() < deadline) {
    if (child.exitCode !== null) throw new Error(`${name} exited with code ${child.exitCode}; see ${join(logs, `${name}.log`)}.`);
    try {
      if ((await fetch(url, { signal: AbortSignal.timeout(2000) })).ok) return;
    } catch {
      // Not up yet.
    }
    await new Promise((resolve) => setTimeout(resolve, 1000));
  }
  throw new Error(`${name} did not answer at ${url} within 3 minutes; see ${join(logs, `${name}.log`)}.`);
}

const children = [];

function start(name, command, args, options) {
  // The child writes to the file itself: the journeys run with execFileSync, which blocks this process, so output
  // piped through it would not reach the file until the end, and a full pipe would block the child.
  const log = openSync(join(logs, `${name}.log`), "w");
  const child = spawn(command, args, { ...options, shell: windows, stdio: ["ignore", log, log], detached: !windows });
  closeSync(log);
  children.push(child);
  return child;
}

function readEnvFile(file) {
  return Object.fromEntries(
    readFileSync(file, "utf8")
      .split("\n")
      .map((line) => line.match(/^([A-Z_]+)=(.*)$/))
      .filter(Boolean)
      .map(([, key, value]) => [key, value.replace(/^"(.*)"$/, "$1")]),
  );
}

let exitCode = 1;
const temp = mkdtempSync(join(tmpdir(), "openmetrics-journeys-"));
try {
  for (const [name, port] of Object.entries(PORTS)) {
    if (await portInUse(port)) throw new Error(`Port ${port} (${name}) is already in use; the journeys need it.`);
  }
  rmSync(logs, { recursive: true, force: true });
  mkdirSync(logs, { recursive: true });

  step("Starting the stack (Compose project openmetrics-journeys)");
  sh("docker", [...compose, "up", "-d", "--wait", "--wait-timeout", "300"]);

  step("Configuring Zitadel");
  const envFile = join(temp, "web.env");
  sh(process.execPath, [join(root, "deploy", "zitadel", "setup.mjs")], {
    env: { ...stackEnv, ZITADEL_URL: zitadelUrl, WEB_URL: webUrl, EXTRA_WEB_URLS: "", ENV_FILE: envFile },
    stdio: ["ignore", "ignore", "inherit"],
  });
  const identity = readEnvFile(envFile);

  if (process.env.JOURNEYS_SKIP_BUILD !== "1") {
    step("Building the backend and the web app");
    sh(join(root, "services", "backend", windows ? "mvnw.cmd" : "mvnw"), ["-B", "-q", "package", "-DskipTests"], {
      cwd: join(root, "services", "backend"),
    });
    sh("pnpm", ["--filter", "@openmetrics/web", "build"], { cwd: root });
  }

  step("Starting the Stripe stub, the backend and the web app");
  // Billing goes to tools/stripe-stub.mjs, which plays Stripe's API, Checkout and customer portal for the billing
  // journey and sends the webhook events signed with this secret.
  const stripeWebhookSecret = `whsec_${randomBytes(24).toString("hex")}`;
  const stripe = start("stripe", process.execPath, [join(root, "tools", "stripe-stub.mjs")], {
    env: {
      ...process.env,
      STRIPE_STUB_PORT: String(PORTS.stripe),
      STRIPE_STUB_WEBHOOK_URL: `${backendUrl}/api/v1/public/billing/stripe-events`,
      STRIPE_STUB_WEBHOOK_SECRET: stripeWebhookSecret,
    },
  });
  // The deletion and retention runs happen every few seconds instead of daily or hourly, so the data management
  // journey sees a deletion complete and a lowered retention period enforced.
  const schedules = [
    "--openmetrics.privacy.deletion-scheduling-interval=5s",
    "--openmetrics.privacy.deletion-execution-cron=*/10 * * * * *",
    "--openmetrics.privacy.deletion-verification-interval=5s",
    "--openmetrics.privacy.retention-scheduling-interval=10s",
    "--openmetrics.privacy.retention-scheduling-initial-delay=10s",
    // Quotas are evaluated every few seconds and the grace period is short, so the quota journey sees the soft
    // limit, the grace period and the hard limit in turn.
    "--openmetrics.usage.metering-interval=5s",
    "--openmetrics.usage.quota.grace-period=20s",
  ];
  const backend = start("backend", "java", ["-jar", join(root, "services", "backend", "target", "backend.jar"), ...schedules], {
    env: {
      ...process.env,
      SERVER_PORT: String(PORTS.backend),
      SPRING_DATASOURCE_URL: `jdbc:postgresql://localhost:${PORTS.postgres}/openmetrics`,
      OPENMETRICS_CLICKHOUSE_URL: `jdbc:clickhouse://localhost:${PORTS.clickhouseHttp}/openmetrics`,
      OPENMETRICS_IDENTITY_ISSUER: zitadelUrl,
      OPENMETRICS_IDENTITY_AUDIENCE: identity.AUTH_ZITADEL_PROJECT_ID,
      // Email goes to the journeys' Mailpit; the test email at startup is the transactional-email journey's.
      SPRING_MAIL_HOST: "localhost",
      SPRING_MAIL_PORT: String(PORTS.mailpitSmtp),
      OPENMETRICS_MAIL_FROM: "Open Metrics <no-reply@journeys.test>",
      OPENMETRICS_MAIL_TEST_TO: "operator@journeys.test",
      // Invitation links point at the journeys' web app, so the team journey follows the link from the email.
      OPENMETRICS_TEAMS_APP_URL: webUrl,
      // The billing journey's plan (it creates the plan) and the Stripe stub.
      OPENMETRICS_BILLING_APP_URL: webUrl,
      // The stub listens on IPv4 only; Java may resolve localhost to ::1 first.
      OPENMETRICS_BILLING_STRIPE_API_URL: `http://127.0.0.1:${PORTS.stripe}`,
      OPENMETRICS_BILLING_STRIPE_SECRET_KEY: "sk_test_journeys",
      OPENMETRICS_BILLING_STRIPE_WEBHOOK_SECRET: stripeWebhookSecret,
      OPENMETRICS_BILLING_PRICES: "journey_team:price_journey_team",
      // Exports go to the journeys' object storage; ClickHouse reaches it inside the Compose project.
      OPENMETRICS_STORAGE_ENDPOINT: `http://localhost:${PORTS.objectStorage}`,
      OPENMETRICS_STORAGE_CLICKHOUSE_ENDPOINT: "http://object-storage:7070",
      OPENMETRICS_STORAGE_BUCKET: "openmetrics-exports",
      OPENMETRICS_STORAGE_ACCESS_KEY_ID: "openmetrics",
      OPENMETRICS_STORAGE_SECRET_ACCESS_KEY: "openmetrics-dev-secret",
    },
  });
  const nextServer = start("web", "pnpm", ["exec", "next", "start", "--port", String(PORTS.web)], {
    cwd: web,
    env: {
      ...process.env,
      ...identity,
      // Not apps/web/.env.local's values (Next.js keeps variables that are already set).
      API_MOCKING: "disabled",
      AUTH_MOCKING: "disabled",
      AUTH_SECRET: randomBytes(32).toString("base64url"),
      AUTH_URL: webUrl,
      BACKEND_URL: backendUrl,
      TRACKING_API_URL: backendUrl,
      // The Stripe stub's pages are where Billing may send the browser (src/lib/billing-redirect.ts).
      BILLING_REDIRECT_TEST_ORIGIN: stripeUrl,
      OBJECT_STORAGE_URL: `http://localhost:${PORTS.objectStorage}`,
      TZ: "UTC",
    },
  });
  await waitFor("stripe", `${stripeUrl}/health`, stripe);
  await waitFor("backend", `${backendUrl}/actuator/health/readiness`, backend);
  await waitFor("web", `${webUrl}/login`, nextServer);

  step("Running the journeys");
  try {
    sh("pnpm", ["exec", "playwright", "test", "-c", "playwright.journeys.config.ts", ...process.argv.slice(2)], {
      cwd: web,
      env: {
        ...process.env,
        JOURNEYS_WEB_URL: webUrl,
        JOURNEYS_BACKEND_URL: backendUrl,
        JOURNEYS_MAILPIT_URL: `http://localhost:${PORTS.mailpitUi}`,
      },
    });
    exitCode = 0;
  } catch {
    console.error(`\nThe journeys failed. Logs: ${logs}; report: pnpm --filter @openmetrics/web exec playwright show-report playwright-report-journeys`);
  }
} catch (error) {
  console.error(`\n✖ ${error.message}`);
} finally {
  for (const child of children) {
    try {
      // The process group (on Windows the process tree), so Next.js's workers stop too.
      if (windows) execFileSync("taskkill", ["/pid", String(child.pid), "/t", "/f"], { stdio: "ignore" });
      else process.kill(-child.pid, "SIGTERM");
    } catch {
      // Already gone.
    }
  }
  step("Removing the stack");
  try {
    sh("docker", [...compose, "down", "-v", "--remove-orphans"], { stdio: "ignore" });
  } catch {
    console.error("The stack could not be removed: COMPOSE_PROJECT_NAME=openmetrics-journeys docker compose -f deploy/docker-compose.yml down -v");
  }
  rmSync(temp, { recursive: true, force: true });
  process.exit(exitCode);
}
