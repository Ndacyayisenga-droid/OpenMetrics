#!/usr/bin/env node
// `pnpm dev:all`: starts the local stack (deploy/docker-compose.yml), the backend and the web app.
//
// 1. Checks the prerequisites (Node.js 24, Java 25, Docker), that the ports are free (3000 and 8080;
//    WEB_PORT and BACKEND_PORT change them) and that no other `next dev` runs the web app.
// 2. Starts the Compose stack, waits until every service is healthy and configures the identity
//    provider (deploy/zitadel/setup.mjs).
// 3. Runs the backend (services/backend, `mvnw spring-boot:run`) and the web app (`next dev`) side by
//    side with prefixed output, and prints the URLs once both answer. The backend gets the project ID
//    of the identity provider as its token audience, and the country database of `pnpm geoip:download`
//    if it was downloaded.
// 4. Ctrl+C stops the backend and the web app; the stack keeps running (`pnpm stack:down` stops it).
//
// Users sign in to the web app with the local Zitadel. The web app keeps answering from the contract
// fixtures (Mock Service Worker) until it calls the backend's API. No dependencies: Node.js built-ins only.

import { execFileSync, spawn, spawnSync } from "node:child_process";
import { existsSync, readFileSync } from "node:fs";
import { createConnection } from "node:net";
import { dirname, join } from "node:path";
import { fileURLToPath } from "node:url";

const root = join(dirname(fileURLToPath(import.meta.url)), "..");
const windows = process.platform === "win32";
const compose = ["compose", "-f", join(root, "deploy", "docker-compose.yml")];

const color = (code) => (text) => (process.stdout.isTTY ? `\x1b[${code}m${text}\x1b[0m` : text);
const bold = color("1");
const red = color("31");
const green = color("32");
const backendPort = Number(process.env.BACKEND_PORT ?? 8080);
const webPort = Number(process.env.WEB_PORT ?? 3000);
const services = {
  backend: { label: color("35")("[backend]"), port: backendPort, ready: `http://localhost:${backendPort}/actuator/health` },
  web: { label: color("36")("[web]    "), port: webPort, ready: `http://localhost:${webPort}/` },
};

function fail(message, hint) {
  console.error(`${red("✖")} ${message}`);
  if (hint) console.error(`  ${hint}`);
  console.error("  See README.md, \"Troubleshooting\".");
  process.exit(1);
}

// stdout and stderr together (Java prints its version on stderr), or null if the command is missing.
function output(command, args) {
  const result = spawnSync(command, args, { encoding: "utf8", stdio: ["ignore", "pipe", "pipe"], shell: windows });
  if (result.error?.code === "ENOENT" || (windows && result.status === 1 && /not recognized/.test(result.stderr))) return null;
  return `${result.stdout ?? ""}${result.stderr ?? ""}`;
}

function checkPrerequisites() {
  const node = Number(process.versions.node.split(".")[0]);
  const wantedNode = Number(readFileSync(join(root, ".nvmrc"), "utf8").trim());
  if (node < wantedNode) fail(`Node.js ${wantedNode} is required, found ${process.versions.node}.`, "Run `nvm use` or install it from https://nodejs.org.");

  const java = output("java", ["-version"]);
  if (java === null) fail("Java is not installed.", "Install JDK 25, for example with SDKMAN!: `sdk env install` in the repository root.");
  const javaMajor = Number(java.match(/version "(\d+)/)?.[1]);
  if (!(javaMajor >= 25)) fail(`JDK 25 is required, found: ${java.split("\n")[0]}`, "Install it, for example with SDKMAN!: `sdk env install`, or set JAVA_HOME.");

  const docker = output("docker", ["info", "--format", "{{.ServerVersion}}"]);
  if (docker === null) fail("Docker is not installed.", "Install Docker Desktop or Docker Engine with Compose v2.");
  if (!/^\d+\./.test(docker.trim())) fail("Docker is not running.", "Start Docker Desktop (or the Docker daemon) and try again.");
}

function portInUse(port) {
  return new Promise((resolve) => {
    const socket = createConnection({ port, host: "127.0.0.1" });
    socket.once("connect", () => socket.end(() => resolve(true)));
    socket.once("error", () => resolve(false));
  });
}

async function checkPorts() {
  for (const [name, { port }] of Object.entries(services)) {
    if (await portInUse(port)) {
      fail(`Port ${port} (${name}) is already in use.`, `Stop the process on it (macOS/Linux: \`lsof -nP -iTCP:${port} -sTCP:LISTEN\`), or pick another port with ${name === "web" ? "WEB_PORT" : "BACKEND_PORT"}.`);
    }
  }
}

// Next.js runs one `next dev` per app directory and records it in .next/dev/lock. A second one exits right
// away, even on another port, so find out before anything starts. A lock whose process is gone is stale.
function checkWebDevServer() {
  let lock;
  try {
    lock = JSON.parse(readFileSync(join(root, "apps", "web", ".next", "dev", "lock"), "utf8"));
  } catch {
    return;
  }
  if (!Number.isInteger(lock.pid)) return;
  try {
    process.kill(lock.pid, 0);
  } catch (error) {
    if (error.code === "ESRCH") return;
  }
  fail(
    `The web app already runs in another \`next dev\` (PID ${lock.pid}${lock.appUrl ? `, ${lock.appUrl}` : ""}).`,
    "Next.js allows one dev server per app, on any port. Stop it (Ctrl+C in its terminal) and run `pnpm dev:all` again.",
  );
}

function startStack() {
  console.log(bold("Starting the local stack (PostgreSQL, ClickHouse, Zitadel, Mailpit)…"));
  try {
    execFileSync("docker", [...compose, "up", "-d", "--wait", "--wait-timeout", "300"], { stdio: "inherit" });
  } catch {
    fail("The local stack did not become healthy.", `Check the logs: docker ${compose.join(" ")} logs`);
  }
}

// Idempotent and fast when nothing changed (deploy/zitadel/setup.mjs, docs/identity.md).
function configureIdentityProvider() {
  console.log(bold("Configuring the identity provider…"));
  try {
    execFileSync(process.execPath, [join(root, "deploy", "zitadel", "setup.mjs")], { stdio: ["ignore", "ignore", "inherit"] });
  } catch {
    console.error(`${red("!")} The identity provider could not be configured; sign-in will not work. See docs/identity.md.`);
  }
}

const children = new Map();
let stopping = false;

function run(name, command, args, options) {
  const { label } = services[name];
  const child = spawn(command, args, { ...options, shell: windows, stdio: ["ignore", "pipe", "pipe"], detached: !windows });
  children.set(name, child);
  for (const stream of [child.stdout, child.stderr]) {
    let rest = "";
    stream.setEncoding("utf8");
    stream.on("data", (chunk) => {
      const lines = (rest + chunk).split("\n");
      rest = lines.pop();
      for (const line of lines) console.log(`${label} ${line}`);
    });
  }
  child.on("exit", (code, signal) => {
    children.delete(name);
    if (!stopping) {
      console.error(`${label} ${red(`exited (${signal ?? `code ${code}`})`)}; stopping the others.`);
      stop(1);
    }
  });
}

function stop(exitCode = 0) {
  if (stopping) return;
  stopping = true;
  for (const child of children.values()) {
    try {
      // The process group, so Maven's forked JVM and Next.js's workers stop too.
      if (windows) execFileSync("taskkill", ["/pid", String(child.pid), "/t", "/f"], { stdio: "ignore" });
      else process.kill(-child.pid, "SIGTERM");
    } catch {
      // Already gone.
    }
  }
  console.log(`\nStopped the backend and the web app. The local stack is still running: ${bold("pnpm stack:down")} stops it.`);
  setTimeout(() => process.exit(exitCode), 500);
}

// The backend accepts only access tokens issued for the OpenMetrics project, whose ID the identity setup
// writes to the web app's env file next to the client credentials.
function identityAudience() {
  if (process.env.OPENMETRICS_IDENTITY_AUDIENCE) return process.env.OPENMETRICS_IDENTITY_AUDIENCE;
  let env;
  try {
    env = readFileSync(join(root, "apps", "web", ".env.local"), "utf8");
  } catch {
    // The identity setup writes this file; it fails only with a warning above.
    fail("apps/web/.env.local is missing: the identity provider is not configured.", "Run `pnpm identity:setup` and read its error.");
  }
  const projectId = env.match(/^AUTH_ZITADEL_PROJECT_ID=(.*)$/m)?.[1]?.trim().replace(/^"(.*)"$/, "$1");
  if (!projectId) fail("AUTH_ZITADEL_PROJECT_ID is missing in apps/web/.env.local.", "Run `pnpm identity:setup`.");
  return projectId;
}

async function waitUntilReady() {
  const pending = new Set(Object.keys(services));
  const deadline = Date.now() + 5 * 60_000;
  while (pending.size > 0 && !stopping) {
    for (const name of [...pending]) {
      try {
        const response = await fetch(services[name].ready, { signal: AbortSignal.timeout(2000) });
        if (response.ok) pending.delete(name);
      } catch {
        // Not up yet.
      }
    }
    if (Date.now() > deadline) fail(`Not ready after 5 minutes: ${[...pending].join(", ")}.`);
    await new Promise((resolve) => setTimeout(resolve, 1000));
  }
  if (stopping) return;
  console.log(`
${green("✔")} ${bold("Everything is running.")}

  Web app                      http://localhost:${webPort}   (sign in with Zitadel; data from the contract fixtures)
  Backend health               ${services.backend.ready}
  Zitadel console              http://localhost:8081/ui/console   (admin@openmetrics.localhost / Password1!)
  Mailpit                      http://localhost:8025
  PostgreSQL                   localhost:5432   ClickHouse  localhost:8123   (openmetrics / openmetrics)

  Press Ctrl+C to stop the backend and the web app.
`);
}

// The country database from `pnpm geoip:download`, if it was downloaded; without it, events have no country.
function geoipDatabase() {
  if (process.env.OPENMETRICS_INGEST_GEOIP_DATABASE !== undefined) return {};
  const file = join(root, "services", "backend", "geoip", "dbip-country-lite.mmdb");
  if (existsSync(file)) return { OPENMETRICS_INGEST_GEOIP_DATABASE: file };
  console.log("No country database: events get no country. `pnpm geoip:download` downloads it.");
  return {};
}

checkPrerequisites();
await checkPorts();
checkWebDevServer();
startStack();
configureIdentityProvider();

process.on("SIGINT", () => stop(0));
process.on("SIGTERM", () => stop(0));

console.log(bold("Starting the backend and the web app…"));
run("backend", windows ? "mvnw.cmd" : "./mvnw", ["-q", "spring-boot:run"], {
  cwd: join(root, "services", "backend"),
  env: {
    // Email goes to the stack's Mailpit (http://localhost:8025), unless the environment names another server.
    SPRING_MAIL_HOST: "localhost",
    SPRING_MAIL_PORT: "1025",
    // Exports go to the stack's object storage (deploy/docker-compose.yml); ClickHouse reaches it inside the stack.
    OPENMETRICS_STORAGE_ENDPOINT: "http://localhost:9100",
    OPENMETRICS_STORAGE_CLICKHOUSE_ENDPOINT: "http://object-storage:7070",
    OPENMETRICS_STORAGE_BUCKET: "openmetrics-exports",
    OPENMETRICS_STORAGE_ACCESS_KEY_ID: "openmetrics",
    OPENMETRICS_STORAGE_SECRET_ACCESS_KEY: "openmetrics-dev-secret",
    ...process.env,
    SERVER_PORT: String(backendPort),
    OPENMETRICS_IDENTITY_AUDIENCE: identityAudience(),
    ...geoipDatabase(),
  },
});
// The browser uploads files to import to the stack's object storage, which the Content Security Policy must allow.
run("web", "pnpm", ["--filter", "@openmetrics/web", "dev"], {
  cwd: root,
  env: { OBJECT_STORAGE_URL: "http://localhost:9100", ...process.env, PORT: String(webPort) },
});
await waitUntilReady();
