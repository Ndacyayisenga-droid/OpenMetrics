// A stand-in OpenID Connect provider for the load test (tools/load/README.md): it lets k6 call the backend's API with
// access tokens the backend accepts, without a Zitadel. Never use it outside the load test's own stack.
//
// Serves, for the issuer ISSUER (the URL under which the backend reaches it):
//   GET /.well-known/openid-configuration  the discovery document the backend reads the key set's address from
//   GET /keys                              the public signing key (JWKS)
//   GET /oidc/v1/userinfo                  a verified email address for every token, so the backend creates a profile
//   GET /token                             a new access token: RS256, issuer ISSUER, audience AUDIENCE, valid 2 hours
//
// Usage: ISSUER=http://load-issuer:8080 AUDIENCE=load-test [PORT=8080] node tools/load/issuer.mjs

import { createSign, generateKeyPairSync, randomUUID } from "node:crypto";
import { createServer } from "node:http";

const issuer = process.env.ISSUER;
const audience = process.env.AUDIENCE;
const port = Number(process.env.PORT ?? 8080);
if (!issuer || !audience) {
  console.error("Set ISSUER and AUDIENCE.");
  process.exit(2);
}

const { privateKey, publicKey } = generateKeyPairSync("rsa", { modulusLength: 2048 });
const kid = randomUUID();
const jwk = { ...publicKey.export({ format: "jwk" }), kid, alg: "RS256", use: "sig" };

const base64url = (value) => Buffer.from(typeof value === "string" ? value : JSON.stringify(value)).toString("base64url");

/** An access token (RFC 9068): it names its client with client_id and has none of the ID-token-only claims. */
export function token(subject = "load-test-user", now = Math.floor(Date.now() / 1000)) {
  const input = `${base64url({ alg: "RS256", typ: "JWT", kid })}.${base64url({
    iss: issuer, sub: subject, aud: [audience], client_id: "load-test", iat: now, nbf: now, exp: now + 7200, jti: randomUUID(),
  })}`;
  return `${input}.${createSign("RSA-SHA256").update(input).sign(privateKey).toString("base64url")}`;
}

const routes = {
  "/.well-known/openid-configuration": () => ({
    issuer, jwks_uri: `${issuer}/keys`, userinfo_endpoint: `${issuer}/oidc/v1/userinfo`,
    id_token_signing_alg_values_supported: ["RS256"], subject_types_supported: ["public"], response_types_supported: ["code"],
  }),
  "/keys": () => ({ keys: [jwk] }),
  "/oidc/v1/userinfo": () => ({ sub: "load-test-user", email: "load-test@example.org", email_verified: true, name: "Load test" }),
  "/token": () => ({ access_token: token() }),
};

createServer((request, response) => {
  const route = routes[new URL(request.url, "http://x").pathname];
  response.writeHead(route ? 200 : 404, { "Content-Type": "application/json" });
  response.end(route ? JSON.stringify(route()) : "{}");
}).listen(port, () => console.log(`Stand-in issuer ${issuer} on port ${port}`));
