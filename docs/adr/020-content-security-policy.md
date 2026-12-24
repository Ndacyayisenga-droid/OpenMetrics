# 020. Content Security Policy without nonces while pages are partially prerendered

- **Status:** Accepted
- **Date:** 2026-12-24
- **Related:** [ARCHITECTURE.md](../ARCHITECTURE.md) sections 15.1 and 16; issue #79; [`apps/web/src/lib/security-headers.ts`](../../apps/web/src/lib/security-headers.ts)

## Context

Issue #79 asks for a nonce-based Content Security Policy for the web app. With a nonce, the policy allows only scripts that carry a random value that changes with every response, which blocks injected inline scripts.

The web app uses Next.js with `cacheComponents` and partial prefetching: each page's static shell is rendered at build time, and the parts that depend on the request are streamed into it. Next.js adds a nonce only to scripts it renders during a request. Its CSP guide says partial prerendering is incompatible with nonce-based CSP. When we tried it, the production build's pages were blocked: the scripts of the prebuilt shells have no nonce, and the browser refused every one of them.

Options considered:

1. **Nonces, with every page rendered on request:** turn off `cacheComponents`. Every navigation would render the whole page on the server, losing the instant static shells and the client cache the app was built around.
2. **Hashes with Subresource Integrity** (`experimental.sri`): covers the script files, but not the inline scripts in which Next.js streams page data; their content changes with every response.
3. **Scripts from this site, inline scripts allowed** (`script-src 'self' 'unsafe-inline'`), with every other directive strict.

## Decision

We use option 3 until Next.js supports nonces with partially prerendered pages:
- `default-src 'self'`; scripts and styles from this site, with inline ones allowed;
- requests (`connect-src`) only to this site: the browser never talks to the backend or anything else;
- forms only to this site and the identity provider;
- `object-src 'none'`, `base-uri 'self'`, `frame-ancestors 'none'`, `upgrade-insecure-requests`.

The proxy sets the policy on every page, because the identity provider's address is a runtime setting. The other security headers (HSTS, `nosniff`, `X-Frame-Options`, referrer and permissions policies, opener policy) come from `next.config.ts`.

Rules that keep the remaining risk small, checked in review:
- no `dangerouslySetInnerHTML` with data that comes from users, the API or URLs. The one use, shadcn's chart style, writes colours from code;
- no `eval`, `new Function` or HTML built from strings;
- no third-party scripts; anything that would need one is a decision of its own.

## Consequences

- The policy still stops scripts from other origins, data sent to other origins, framing (clickjacking), plugins and `<base>` hijacking. It does not stop a script injected inline into a page; for that we rely on React escaping all output and on the rules above.
- ZAP reports `script-src 'unsafe-inline'` as a medium finding (rule 10055). It is accepted here and stays visible in every scan report, so it is not forgotten.
- Revisit when Next.js can add nonces to partially prerendered pages, or when hash-based CSP covers its inline scripts. Switching then is a change to `security-headers.ts` and the proxy only. issues.md tracks this.
