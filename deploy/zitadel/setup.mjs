#!/usr/bin/env node
// `pnpm identity:setup`: configures the local Zitadel (deploy/docker-compose.yml) for Open Metrics.
//
// Idempotent: run it again at any time. It creates or updates
//   1. the project "OpenMetrics" (its ID is the API audience the backend checks),
//   2. the OIDC application "web" for the Next.js BFF: Authorization Code with PKCE, a client
//      secret, refresh tokens and JWT access tokens,
//   3. the organization's login policy: self-registration with email verification, password reset,
//      passkeys, and TOTP and security keys as second factors,
//   4. the branding of the hosted login pages (colours and texts),
// and writes the client ID and secret to apps/web/.env.local (not committed; ENV_FILE changes it).
//
// See docs/identity.md. No dependencies: Node.js built-ins only.
//
// Environment (all optional):
//   ZITADEL_URL           default http://localhost:${ZITADEL_PORT:-8081}
//   WEB_URL               default http://localhost:3000; the redirect URIs are derived from it
//   EXTRA_WEB_URLS        further origins, comma-separated; default http://localhost:3100 (Playwright)
//                         when WEB_URL is http://localhost
//   ZITADEL_SETUP_TOKEN   a token with instance-owner rights; default: read from the local container
//   ROTATE_SECRET=1       issue a new client secret even if the env file already has one
//   ENV_FILE              where to write the values; default apps/web/.env.local

import { execFileSync } from "node:child_process";
import { randomBytes } from "node:crypto";
import { existsSync, readFileSync, writeFileSync } from "node:fs";
import { dirname, join } from "node:path";
import { fileURLToPath } from "node:url";

const root = join(dirname(fileURLToPath(import.meta.url)), "..", "..");
const zitadelUrl = (process.env.ZITADEL_URL ?? `http://localhost:${process.env.ZITADEL_PORT ?? 8081}`).replace(/\/$/, "");
const webUrl = (process.env.WEB_URL ?? "http://localhost:3000").replace(/\/$/, "");
// Further origins of the web app that may sign in. Locally also the port of the Playwright server (3100),
// so the sign-in can be tested end to end next to a running `pnpm dev`; never for a non-local WEB_URL.
const extraWebUrls = (process.env.EXTRA_WEB_URLS ?? (/^http:\/\/localhost(:\d+)?$/.test(webUrl) ? "http://localhost:3100" : ""))
  .split(",")
  .map((url) => url.trim().replace(/\/$/, ""))
  .filter((url) => url && url !== webUrl);
const webUrls = [webUrl, ...extraWebUrls];
const envFile = process.env.ENV_FILE ?? join(root, "apps", "web", ".env.local");

const PROJECT = "OpenMetrics";
const APP = "web";

// Branding of the hosted login pages, from the dashboard's theme (apps/web/src/app/globals.css).
const BRANDING = {
  primaryColor: "#8b5cf6",
  backgroundColor: "#f6f7fb",
  fontColor: "#2b3142",
  warnColor: "#dc2626",
  primaryColorDark: "#a78bfa",
  backgroundColorDark: "#111827",
  fontColorDark: "#f3f4f6",
  warnColorDark: "#f87171",
  hideLoginNameSuffix: true,
  disableWatermark: true,
};

// Texts of the hosted login pages that name the provider instead of the product (English; the
// dashboard is English-only for now).
const LOGIN_TEXTS = {
  common: { title: "Sign in to Open Metrics" },
  register: { description: "Create your Open Metrics account." },
};

// Sign-up, verification and MFA (ADR 010). Zitadel verifies the email address of self-registered
// users with a code; password reset stays available.
const LOGIN_POLICY = {
  allowUsernamePassword: true,
  allowRegister: true,
  allowExternalIdp: true,
  forceMfa: false,
  passwordlessType: "PASSWORDLESS_TYPE_ALLOWED",
  hidePasswordReset: false,
  ignoreUnknownUsernames: true,
  defaultRedirectUri: webUrl,
  passwordCheckLifetime: "864000s",
  externalLoginCheckLifetime: "864000s",
  mfaInitSkipLifetime: "2592000s",
  secondFactorCheckLifetime: "64800s",
  multiFactorCheckLifetime: "43200s",
  allowDomainDiscovery: true,
};
const SECOND_FACTORS = ["SECOND_FACTOR_TYPE_OTP", "SECOND_FACTOR_TYPE_U2F"];
const MULTI_FACTORS = ["MULTI_FACTOR_TYPE_U2F_WITH_VERIFICATION"];

function setupToken() {
  if (process.env.ZITADEL_SETUP_TOKEN) return process.env.ZITADEL_SETUP_TOKEN.trim();
  try {
    return execFileSync(
      "docker",
      ["compose", "-f", join(root, "deploy", "docker-compose.yml"), "exec", "-T", "zitadel-login", "cat", "/zitadel/bootstrap/setup.pat"],
      { encoding: "utf8", stdio: ["ignore", "pipe", "pipe"] },
    ).trim();
  } catch {
    console.error(`✖ Could not read the setup token from the local Zitadel.
  Is the stack running (pnpm stack:up)? Stacks created before the setup user existed have no
  token: reset Zitadel with \`docker compose -f deploy/docker-compose.yml down -v\` (this deletes
  the local databases) and start again. See docs/identity.md.`);
    process.exit(1);
  }
}

const localContainer = !process.env.ZITADEL_SETUP_TOKEN;
const token = setupToken();

async function api(method, path, body) {
  const response = await fetch(`${zitadelUrl}${path}`, {
    method,
    headers: { Authorization: `Bearer ${token}`, "Content-Type": "application/json", Accept: "application/json" },
    body: body === undefined ? undefined : JSON.stringify(body),
  });
  const text = await response.text();
  if (!response.ok) {
    const error = new Error(`${method} ${path}: HTTP ${response.status} ${text}`);
    error.status = response.status;
    throw error;
  }
  return text ? JSON.parse(text) : {};
}

// Zitadel answers 400 ("Errors.Org.LoginPolicy.NotChanged", "... has not been changed", "No changes") when an
// update would not change anything; that is success for an idempotent setup.
async function unlessUnchanged(request) {
  try {
    await request;
  } catch (error) {
    if (error.status !== 400 || !/NotChanged|not (been )?changed|no changes/i.test(error.message)) throw error;
  }
}

async function ensureProject() {
  const { result = [] } = await api("POST", "/management/v1/projects/_search", {
    queries: [{ nameQuery: { name: PROJECT, method: "TEXT_QUERY_METHOD_EQUALS" } }],
  });
  if (result.length > 0) return { id: result[0].id, created: false };
  const { id } = await api("POST", "/management/v1/projects", { name: PROJECT });
  return { id, created: true };
}

function oidcConfig() {
  return {
    redirectUris: webUrls.map((url) => `${url}/api/auth/callback/zitadel`),
    postLogoutRedirectUris: webUrls.map((url) => `${url}/`),
    responseTypes: ["OIDC_RESPONSE_TYPE_CODE"],
    grantTypes: ["OIDC_GRANT_TYPE_AUTHORIZATION_CODE", "OIDC_GRANT_TYPE_REFRESH_TOKEN"],
    appType: "OIDC_APP_TYPE_WEB",
    // Confidential client (the BFF runs on the server) that also sends PKCE.
    authMethodType: "OIDC_AUTH_METHOD_TYPE_BASIC",
    // JWT access tokens, so the backend validates them with the JWKS instead of introspection.
    accessTokenType: "OIDC_TOKEN_TYPE_JWT",
    idTokenUserinfoAssertion: true,
    // Allows http:// redirect URIs; only for local development.
    devMode: webUrl.startsWith("http://"),
  };
}

function readEnvFile() {
  if (!existsSync(envFile)) return new Map();
  const entries = new Map();
  for (const line of readFileSync(envFile, "utf8").split("\n")) {
    const match = line.match(/^([A-Z0-9_]+)=(.*)$/);
    if (match) entries.set(match[1], match[2]);
  }
  return entries;
}

async function ensureWebApp(projectId, env) {
  const { result = [] } = await api("POST", `/management/v1/projects/${projectId}/apps/_search`, {
    queries: [{ nameQuery: { name: APP, method: "TEXT_QUERY_METHOD_EQUALS" } }],
  });
  if (result.length === 0) {
    const created = await api("POST", `/management/v1/projects/${projectId}/apps/oidc`, { name: APP, ...oidcConfig() });
    return { clientId: created.clientId, clientSecret: created.clientSecret, created: true };
  }
  const app = result[0];
  const clientId = app.oidcConfig.clientId;
  await unlessUnchanged(api("PUT", `/management/v1/projects/${projectId}/apps/${app.id}/oidc_config`, oidcConfig()));
  const keepSecret = process.env.ROTATE_SECRET !== "1" && env.get("AUTH_ZITADEL_ID") === clientId && env.get("AUTH_ZITADEL_SECRET");
  if (keepSecret) return { clientId, clientSecret: env.get("AUTH_ZITADEL_SECRET"), created: false };
  const { clientSecret } = await api(
    "POST",
    `/management/v1/projects/${projectId}/apps/${app.id}/oidc_config/_generate_client_secret`,
    {},
  );
  return { clientId, clientSecret, created: false, rotated: true };
}

async function ensureLoginPolicy() {
  const { policy } = await api("GET", "/management/v1/policies/login");
  if (policy.isDefault) {
    await api("POST", "/management/v1/policies/login", {
      ...LOGIN_POLICY,
      secondFactors: SECOND_FACTORS,
      multiFactors: MULTI_FACTORS,
    });
    return;
  }
  await unlessUnchanged(api("PUT", "/management/v1/policies/login", LOGIN_POLICY));
  for (const type of SECOND_FACTORS.filter((factor) => !(policy.secondFactors ?? []).includes(factor))) {
    await api("POST", "/management/v1/policies/login/second_factors", { type });
  }
  for (const type of MULTI_FACTORS.filter((factor) => !(policy.multiFactors ?? []).includes(factor))) {
    await api("POST", "/management/v1/policies/login/multi_factors", { type });
  }
}

async function ensureBranding() {
  const { policy } = await api("GET", "/management/v1/policies/label");
  await unlessUnchanged(api(policy.isDefault ? "POST" : "PUT", "/management/v1/policies/label", BRANDING));
  await api("POST", "/management/v1/policies/label/_activate", {});
  // Instance level: the first login pages have no organization context yet.
  const { translations: current } = await api("POST", "/zitadel.settings.v2.SettingsService/GetHostedLoginTranslation", {
    instance: true,
    locale: "en",
  });
  const changed = Object.entries(LOGIN_TEXTS).some(([group, texts]) =>
    Object.entries(texts).some(([key, value]) => current?.[group]?.[key] !== value));
  if (!changed) return;
  await api("POST", "/zitadel.settings.v2.SettingsService/SetHostedLoginTranslation", {
    instance: true,
    locale: "en",
    translations: LOGIN_TEXTS,
  });
  // The login UI caches its texts until it restarts.
  if (localContainer) {
    execFileSync("docker", ["compose", "-f", join(root, "deploy", "docker-compose.yml"), "restart", "zitadel-login"], { stdio: "ignore" });
  } else {
    console.log("  Restart the login UI to show the changed texts.");
  }
}

function writeEnvFile(env, values) {
  const lines = existsSync(envFile) ? readFileSync(envFile, "utf8").split("\n") : [];
  for (const [key, value] of Object.entries(values)) {
    const index = lines.findIndex((line) => line.startsWith(`${key}=`));
    if (index >= 0) lines[index] = `${key}=${value}`;
    else lines.splice(lines.length && lines.at(-1) === "" ? lines.length - 1 : lines.length, 0, `${key}=${value}`);
  }
  if (lines.at(-1) !== "") lines.push("");
  writeFileSync(envFile, lines.join("\n"), { mode: 0o600 });
}

const env = readEnvFile();
const project = await ensureProject();
const app = await ensureWebApp(project.id, env);
// Written before the policies, so a new client secret is never lost if a later step fails.
writeEnvFile(env, {
  AUTH_ZITADEL_ISSUER: zitadelUrl,
  AUTH_ZITADEL_ID: app.clientId,
  AUTH_ZITADEL_SECRET: app.clientSecret,
  AUTH_ZITADEL_PROJECT_ID: project.id,
  // Auth.js encrypts its session cookie with this secret; generated once.
  AUTH_SECRET: env.get("AUTH_SECRET") || randomBytes(32).toString("base64url"),
});
await ensureLoginPolicy();
await ensureBranding();

console.log(`✔ Zitadel at ${zitadelUrl} is configured for Open Metrics.

  Project "${PROJECT}"     ${project.id} ${project.created ? "(created)" : ""}
                         (the API audience: the backend accepts tokens whose aud contains it)
  OIDC application "${APP}"  client ID ${app.clientId} ${app.created ? "(created)" : app.rotated ? "(new secret)" : ""}
  Redirect URIs          ${webUrls.map((url) => `${url}/api/auth/callback/zitadel`).join(", ")}
  Login policy           self-registration with email verification, password reset, passkeys, TOTP, security keys
  Branding               Open Metrics colours on the hosted login pages

  Wrote the client ID and secret to ${envFile} (keep it out of Git).
  Emails (verification codes, password reset) arrive in Mailpit: http://localhost:8025`);
