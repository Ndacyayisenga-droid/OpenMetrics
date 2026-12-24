// Prepares the load test's site through the backend's API, as a new user would (tools/load/README.md): gets a token
// from the stand-in issuer, creates the user's profile (GET /me), creates a site in the user's personal organization
// and reads its production tracking key. Prints {"organizationId", "siteId", "trackingKey"} as JSON.
//
// Usage: ISSUER_URL=http://load-issuer:8080 API_URL=http://backend-blue:8080 node tools/load/setup.mjs

const issuer = process.env.ISSUER_URL;
const api = process.env.API_URL;
if (!issuer || !api) {
  console.error("Set ISSUER_URL and API_URL.");
  process.exit(2);
}

const { access_token: token } = await (await fetch(`${issuer}/token`)).json();

async function call(method, path, body) {
  const response = await fetch(`${api}${path}`, {
    method,
    headers: { Authorization: `Bearer ${token}`, ...(body ? { "Content-Type": "application/json" } : {}) },
    body: body ? JSON.stringify(body) : undefined,
  });
  const text = await response.text();
  if (!response.ok) throw new Error(`${method} ${path}: ${response.status} ${text}`);
  return JSON.parse(text);
}

await call("GET", "/api/v1/me");
const organizations = await call("GET", "/api/v1/organizations");
const organizationId = organizations.data[0].id;
const site = await call("POST", `/api/v1/organizations/${organizationId}/sites`, {
  name: "Load test",
  timezone: "UTC",
  hostnames: ["load.example"],
});
const keys = await call("GET", `/api/v1/sites/${site.id}/tracking-keys`);
const production = (keys.data ?? keys).find((key) => key.environment === "production");
console.log(JSON.stringify({ organizationId, siteId: site.id, trackingKey: production.key }));
