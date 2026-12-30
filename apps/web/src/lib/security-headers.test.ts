import { describe, expect, it } from "vitest";
import { contentSecurityPolicy, STATIC_SECURITY_HEADERS } from "@/lib/security-headers";

function directives(policy: string) {
  return Object.fromEntries(policy.split("; ").map((directive) => [directive.split(" ")[0], directive]));
}

describe("contentSecurityPolicy", () => {
  it("allows scripts, requests and frames from this site only in production", () => {
    const policy = directives(contentSecurityPolicy({ development: false, issuer: "https://auth.example.com" }));
    expect(policy["default-src"]).toBe("default-src 'self'");
    expect(policy["script-src"]).toBe("script-src 'self' 'unsafe-inline'");
    expect(policy["connect-src"]).toBe("connect-src 'self'");
    expect(policy["object-src"]).toBe("object-src 'none'");
    expect(policy["base-uri"]).toBe("base-uri 'self'");
    expect(policy["frame-ancestors"]).toBe("frame-ancestors 'none'");
    expect(policy["upgrade-insecure-requests"]).toBe("upgrade-insecure-requests");
  });

  it("lets forms go to the identity provider's origin only", () => {
    const policy = directives(contentSecurityPolicy({ development: false, issuer: "https://auth.example.com/oauth/v2" }));
    expect(policy["form-action"]).toBe("form-action 'self' https://auth.example.com");
  });

  it("lets images come from this site and the identity provider's origin, for the profile picture", () => {
    const policy = directives(contentSecurityPolicy({ development: false, issuer: "https://auth.example.com/oauth/v2" }));
    expect(policy["img-src"]).toBe("img-src 'self' data: blob: https://auth.example.com");
    expect(directives(contentSecurityPolicy({ development: false }))["img-src"]).toBe("img-src 'self' data: blob:");
  });

  it("ignores a missing or malformed issuer", () => {
    expect(directives(contentSecurityPolicy({ development: false }))["form-action"]).toBe("form-action 'self'");
    expect(directives(contentSecurityPolicy({ development: false, issuer: "not a url" }))["form-action"]).toBe("form-action 'self'");
  });

  it("lets the browser upload files to import to the object storage's origin only", () => {
    const policy = directives(
      contentSecurityPolicy({ development: false, objectStorage: "https://fsn1.your-objectstorage.com/bucket" }),
    );
    expect(policy["connect-src"]).toBe("connect-src 'self' https://fsn1.your-objectstorage.com");
    expect(directives(contentSecurityPolicy({ development: false, objectStorage: "not a url" }))["connect-src"]).toBe(
      "connect-src 'self'",
    );
  });

  it("allows eval and plain HTTP only on the development server", () => {
    const policy = directives(contentSecurityPolicy({ development: true }));
    expect(policy["script-src"]).toBe("script-src 'self' 'unsafe-inline' 'unsafe-eval'");
    expect(policy["upgrade-insecure-requests"]).toBeUndefined();
  });
});

describe("STATIC_SECURITY_HEADERS", () => {
  it("sends HSTS, nosniff, no framing and a referrer policy", () => {
    const headers = Object.fromEntries(STATIC_SECURITY_HEADERS.map(({ key, value }) => [key, value]));
    expect(headers["Strict-Transport-Security"]).toBe("max-age=31536000; includeSubDomains");
    expect(headers["X-Content-Type-Options"]).toBe("nosniff");
    expect(headers["X-Frame-Options"]).toBe("DENY");
    expect(headers["Referrer-Policy"]).toBe("strict-origin-when-cross-origin");
  });
});
