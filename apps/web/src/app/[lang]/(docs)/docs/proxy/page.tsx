import type { Metadata } from "next";
import Link from "next/link";
import { connection } from "next/server";
import { Suspense } from "react";
import { CodeBlock, Prose } from "@/components/docs/Prose";
import { cloudflareWorker, nextConfig, nextRoute, nginx, PROXY_KEY_VARIABLE } from "@/components/docs/proxy";
import { Skeleton } from "@/components/ui/skeleton";
import { initLocale } from "@/lib/i18n/request-locale";
import { t } from "@/lib/messages";
import { PROXY_PREFIX, proxySetup } from "@/lib/tracking-snippet";

export async function generateMetadata(): Promise<Metadata> {
  await initLocale();
  return { title: t("docs.proxy.title") };
}

// The first-party proxy of docs/ARCHITECTURE.md (T8, section 15.2): the script and the tracking endpoint on the
// website's own domain, with a secret API key that lets ingest trust the visitor's address the proxy forwards.

const KEY = "om_pk_YOUR_KEY";

/** The snippet and the setups with this deployment's addresses, read at request time (src/lib/tracking-snippet.ts). */
async function Setups() {
  await connection();
  const { scriptOrigin, ingestOrigin, snippet } = proxySetup(KEY);
  return (
    <>
      <h2 id="snippet">1. Load the script through your domain</h2>
      <p>
        Use this snippet instead of the regular one. Its script and its events go to <code>{PROXY_PREFIX}</code> on your own
        domain:
      </p>
      <CodeBlock label="Snippet through your domain">{snippet}</CodeBlock>
      <p>
        If <code>{PROXY_PREFIX}</code> is taken on your website, choose another prefix and use it in the snippet and the proxy
        alike.
      </p>

      <h2 id="key">2. Create a proxy key</h2>
      <p>
        On <Link href="/developers">API &amp; SDKs</Link>, an owner or admin creates a key with the scope <code>events:write</code>{" "}
        and keeps the secret (<code>om_sk_…</code>) on the proxy only, for example in the environment variable{" "}
        <code>{PROXY_KEY_VARIABLE}</code>. The key tells Open Metrics that the visitor&apos;s address the proxy forwards can be
        trusted. It is never sent to the browser.
      </p>

      <h2 id="forward">3. Forward the requests</h2>
      <p>
        The proxy forwards <code>{PROXY_PREFIX}/s/</code> to the script files and <code>{PROXY_PREFIX}/t/v1/events</code> to the
        tracking endpoint, with the browser&apos;s <code>User-Agent</code>, <code>Origin</code> and <code>Referer</code>, and
        adds two headers: <code>X-OM-Proxy-Key</code> with the key, and <code>X-OM-Client-IP</code> with the visitor&apos;s IP
        address. It does not forward your website&apos;s cookies.
      </p>

      <h3 id="nextjs">Next.js</h3>
      <p>A rewrite serves the script; a route handler forwards events, because a rewrite cannot add the headers.</p>
      <CodeBlock label="next.config.ts">{nextConfig(scriptOrigin)}</CodeBlock>
      <CodeBlock label="Route handler">{nextRoute(ingestOrigin)}</CodeBlock>

      <h3 id="nginx">Nginx</h3>
      <p>
        <code>$remote_addr</code> is the visitor when Nginx receives the connection from the browser. Behind a load balancer,
        set it from the balancer&apos;s header with the <code>realip</code> module first. Replace <code>om_sk_…</code> with the
        key, and keep the file readable only by Nginx.
      </p>
      <CodeBlock label="Nginx">{nginx(scriptOrigin, ingestOrigin)}</CodeBlock>

      <h3 id="cloudflare">Cloudflare</h3>
      <p>
        A Worker on your website&apos;s route forwards both. Store the key as a secret of the Worker with{" "}
        <code>wrangler secret put {PROXY_KEY_VARIABLE}</code>.
      </p>
      <CodeBlock label="Cloudflare Worker">{cloudflareWorker(scriptOrigin, ingestOrigin)}</CodeBlock>
    </>
  );
}

export default async function ProxyPage() {
  await initLocale();
  return (
    <Prose>
      <h1 className="text-[28px] leading-tight font-medium">{t("docs.proxy.title")}</h1>
      <p className="text-muted-foreground">{t("docs.proxy.summary")}</p>
      <p>
        Some ad blockers stop scripts and requests to analytics services by their address. Served from your own domain, the
        script and its events are part of your website. A proxy on your domain passes them on to Open Metrics. It changes
        nothing about what is collected: the script sends the same events, and the same{" "}
        <Link href="/docs/privacy">privacy rules</Link> apply.
      </p>

      <Suspense fallback={<Skeleton className="h-96 w-full" />}>
        <Setups />
      </Suspense>

      <h2 id="check">4. Check it</h2>
      <p>
        Open your website with the <Link href="/docs/installation#debug">debug build</Link> (its file name with{" "}
        <code>{PROXY_PREFIX}/s/</code> in front): the console shows each event sent to <code>{PROXY_PREFIX}/t/v1/events</code>{" "}
        and the answer. The <Link href="/explorer">Event Explorer</Link> then lists the events.
      </p>
      <ul>
        <li>
          <code>401 invalid_key</code>: the proxy key is unknown, revoked, or belongs to another organization than the
          website&apos;s tracking key. A revoked key stops working within a minute.
        </li>
        <li>
          <code>403 insufficient_scope</code>: the key does not have <code>events:write</code>.
        </li>
        <li>
          <code>403 origin_not_allowed</code>: the proxy did not forward the browser&apos;s <code>Origin</code>, or your domain
          is not an allowed hostname of the website.
        </li>
      </ul>

      <h2 id="without-key">Without the key</h2>
      <p>
        A proxy that forwards requests without the key still works, but Open Metrics then sees the proxy&apos;s address for every
        visitor: visitors are counted as one, their countries are the proxy&apos;s, and the limit of requests per visitor is
        shared by all of them. With the key, that limit applies to each visitor, and the limit of the website&apos;s tracking key
        to all of them together.
      </p>
    </Prose>
  );
}
