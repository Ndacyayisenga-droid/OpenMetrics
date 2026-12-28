// A stand-in for the backend and the public origin in the end-to-end tests (playwright.config.ts): the public plans,
// and the answers the status page expects from a working service. `/t/v1/events` answers 503 when the environment
// variable MOCK_INGEST_DOWN is set, so a test can see a component down.
import { createServer } from "node:http";

const port = Number(process.env.MOCK_PORT ?? 4401);

const PLANS = {
  data: [
    {
      id: "early_access",
      name: "Early access",
      entitlements: {
        events: { included: true, limit: null },
        non_production_events: { included: true, limit: null },
        team_members: { included: true, limit: 500 },
        api_keys: { included: true, limit: 50 },
        shared_links: { included: true, limit: 50 },
        require_mfa: { included: true, limit: null },
      },
    },
  ],
};

createServer((request, response) => {
  const path = new URL(request.url ?? "/", "http://localhost").pathname;
  if (path === "/api/v1/public/plans") {
    response.writeHead(200, { "Content-Type": "application/json" }).end(JSON.stringify(PLANS));
  } else if (path === "/t/v1/events") {
    response.writeHead(process.env.MOCK_INGEST_DOWN ? 503 : 400).end();
  } else if (path.startsWith("/api/v1/sites/")) {
    response.writeHead(401).end();
  } else if (path === "/login") {
    response.writeHead(200, { "Content-Type": "text/html" }).end("<!doctype html><title>Sign in</title>");
  } else {
    response.writeHead(404).end();
  }
}).listen(port, () => console.log(`mock backend on ${port}`));
