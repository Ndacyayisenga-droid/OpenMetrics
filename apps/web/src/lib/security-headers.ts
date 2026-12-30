/**
 * Security headers of the web app (docs/ARCHITECTURE.md section 15.1; issue #79; ADR 020).
 *
 * - The Content Security Policy is set by the proxy (src/proxy.ts) on every page, because it names the identity
 *   provider, which is a runtime setting: one image serves every environment.
 * - The other headers are the same everywhere and are set in next.config.ts.
 */

/**
 * The Content Security Policy of a page.
 *
 * - Scripts: only from this site. Inline scripts are allowed, because the pages are partially prerendered
 *   (`cacheComponents`): their static shells are built before any request, so they cannot carry a per-request nonce,
 *   and Next.js streams the rest of the page as inline scripts (ADR 020). Development adds `'unsafe-eval'`, which
 *   React uses there for error stacks.
 * - Images: from this site, and the user's profile picture from the identity provider.
 * - Styles: inline styles are allowed. Charts and popovers position themselves with style attributes.
 * - Requests (fetch, server actions) only to this site; the browser never calls the backend directly. The one exception
 *   is the object storage, where Settings → Data uploads files to import with presigned links (`OBJECT_STORAGE_URL`).
 * - Forms may only be sent to this site and to the identity provider, where sign-in and sign-out redirect.
 * - No plugins, no `<base>` from elsewhere, and no framing by other sites.
 *
 * @param options whether this is the development server, the identity provider's issuer URL, and the object storage's
 *     URL, where files to import are uploaded
 */
export function contentSecurityPolicy(options: { development: boolean; issuer?: string; objectStorage?: string }): string {
  const formTargets = ["'self'", origin(options.issuer)].filter(Boolean).join(" ");
  const imageSources = ["'self'", "data:", "blob:", origin(options.issuer)].filter(Boolean).join(" ");
  const requestTargets = ["'self'", origin(options.objectStorage)].filter(Boolean).join(" ");
  return [
    "default-src 'self'",
    `script-src 'self' 'unsafe-inline'${options.development ? " 'unsafe-eval'" : ""}`,
    "style-src 'self' 'unsafe-inline'",
    `img-src ${imageSources}`,
    "font-src 'self'",
    `connect-src ${requestTargets}`,
    "object-src 'none'",
    "base-uri 'self'",
    `form-action ${formTargets}`,
    "frame-ancestors 'none'",
    ...(options.development ? [] : ["upgrade-insecure-requests"]),
  ].join("; ");
}

function origin(url: string | undefined): string | undefined {
  if (!url) return undefined;
  try {
    return new URL(url).origin;
  } catch {
    return undefined;
  }
}

/**
 * Headers for every response, set in next.config.ts.
 *
 * - HSTS for a year; browsers ignore it on plain HTTP, so it is harmless in development.
 * - No MIME sniffing, no framing (also for browsers without `frame-ancestors`), and only the origin as referrer
 *   for other sites.
 * - Browser features the app does not use are switched off.
 * - The opener policy keeps windows of other sites from scripting this one.
 */
export const STATIC_SECURITY_HEADERS: ReadonlyArray<{ key: string; value: string }> = [
  { key: "Strict-Transport-Security", value: "max-age=31536000; includeSubDomains" },
  { key: "X-Content-Type-Options", value: "nosniff" },
  { key: "X-Frame-Options", value: "DENY" },
  { key: "Referrer-Policy", value: "strict-origin-when-cross-origin" },
  { key: "Permissions-Policy", value: "camera=(), microphone=(), geolocation=(), payment=(), usb=()" },
  { key: "Cross-Origin-Opener-Policy", value: "same-origin" },
];
