// node tools/email-dns.mjs <domain> [--selectors brevo1,brevo2] [--spf-include spf.brevo.com]: checks that the domain
// emails are sent from has the DNS records that let mailbox providers trust them (docs/production.md, "Email"):
//
// - SPF: exactly one TXT record starting with v=spf1, which includes the provider and ends in ~all or -all;
// - DKIM: a CNAME or a TXT record with a public key at <selector>._domainkey.<domain> for every selector;
// - DMARC: exactly one TXT record starting with v=DMARC1 at _dmarc.<domain>, with a policy. p=none passes with a
//   warning: it only reports, and the next step is p=quarantine.
//
// Run weekly by .github/workflows/email-dns.yml. Exits 1 when a check fails. DNS answers say what is published, not
// that a message passed: the test email of docs/production.md shows that.

import { promises as dns } from "node:dns";
import { appendFileSync } from "node:fs";
import { pathToFileURL } from "node:url";

export const DEFAULT_SELECTORS = ["brevo1", "brevo2"];
export const DEFAULT_SPF_INCLUDE = "spf.brevo.com";

const NOT_FOUND = new Set(["ENOTFOUND", "ENODATA", "ENONAME"]);

/** The TXT records of a name, each joined from its strings; none when the name has none. */
async function txt(resolver, name) {
  try {
    return (await resolver.resolveTxt(name)).map((parts) => parts.join(""));
  } catch (error) {
    if (NOT_FOUND.has(error?.code)) return [];
    throw error;
  }
}

async function cname(resolver, name) {
  try {
    return await resolver.resolveCname(name);
  } catch (error) {
    if (NOT_FOUND.has(error?.code)) return [];
    throw error;
  }
}

/** The tags of a DMARC or DKIM record (`v=DMARC1; p=none` → `{ v: "DMARC1", p: "none" }`), names lowercased. */
export function tags(record) {
  const result = {};
  for (const part of record.split(";")) {
    const index = part.indexOf("=");
    if (index > 0) result[part.slice(0, index).trim().toLowerCase()] = part.slice(index + 1).trim();
  }
  return result;
}

export function checkSpf(records, include) {
  const spf = records.filter((record) => /^v=spf1(\s|$)/i.test(record.trim()));
  if (spf.length === 0) return { ok: false, detail: "no TXT record starting with v=spf1" };
  if (spf.length > 1) return { ok: false, detail: `${spf.length} SPF records: a domain may have one, merge them` };
  const terms = spf[0].trim().split(/\s+/).map((term) => term.toLowerCase());
  if (!terms.includes(`include:${include.toLowerCase()}`)) {
    return { ok: false, detail: `does not include ${include}: ${spf[0]}` };
  }
  const all = terms.at(-1);
  if (all !== "~all" && all !== "-all" && !terms.some((term) => term.startsWith("redirect="))) {
    return { ok: false, detail: `should end in ~all or -all, not ${all}: ${spf[0]}` };
  }
  return { ok: true, detail: spf[0] };
}

export function checkDkim(selector, cnames, records) {
  if (cnames.length > 0) return { ok: true, detail: `${selector}: CNAME to ${cnames[0]}` };
  const key = records.map(tags).find((record) => record.p !== undefined);
  if (key === undefined) return { ok: false, detail: `${selector}: no CNAME and no TXT record with a public key` };
  if (key.p === "") return { ok: false, detail: `${selector}: the key is revoked (empty p=)` };
  return { ok: true, detail: `${selector}: TXT record with a public key` };
}

export function checkDmarc(records) {
  const dmarc = records.filter((record) => /^v=DMARC1\s*(;|$)/i.test(record.trim()));
  if (dmarc.length === 0) return { ok: false, detail: "no TXT record starting with v=DMARC1" };
  if (dmarc.length > 1) return { ok: false, detail: `${dmarc.length} DMARC records: mailbox providers ignore them all` };
  const policy = tags(dmarc[0]).p?.toLowerCase();
  if (!["none", "quarantine", "reject"].includes(policy)) {
    return { ok: false, detail: `no valid policy (p=none, quarantine or reject): ${dmarc[0]}` };
  }
  if (policy === "none") {
    return { ok: true, warning: true, detail: `p=none only reports; move to p=quarantine once the reports are clean: ${dmarc[0]}` };
  }
  return { ok: true, detail: dmarc[0] };
}

/** Checks a domain's SPF, DKIM and DMARC records; throws only when DNS fails, not for a missing record. */
export async function check(domain, { selectors = DEFAULT_SELECTORS, include = DEFAULT_SPF_INCLUDE, resolver = dns } = {}) {
  const results = [{ name: "SPF", record: domain, ...checkSpf(await txt(resolver, domain), include) }];
  for (const selector of selectors) {
    const record = `${selector}._domainkey.${domain}`;
    const cnames = await cname(resolver, record);
    results.push({ name: "DKIM", record, ...checkDkim(selector, cnames, cnames.length > 0 ? [] : await txt(resolver, record)) });
  }
  const record = `_dmarc.${domain}`;
  results.push({ name: "DMARC", record, ...checkDmarc(await txt(resolver, record)) });
  return results;
}

/** A Markdown table of the results, for the job summary. */
export function report(results) {
  const cell = (text) => text.replaceAll("|", "\\|");
  return [
    "| Check | Name | Result |",
    "| --- | --- | --- |",
    ...results.map((r) => `| ${r.ok ? (r.warning ? "⚠️" : "✅") : "❌"} ${r.name} | ${r.record} | ${cell(r.detail)} |`),
  ].join("\n");
}

function parse(argv) {
  const options = {};
  const rest = [];
  for (let i = 0; i < argv.length; i++) {
    if (argv[i] === "--selectors") options.selectors = argv[++i].split(",").map((s) => s.trim()).filter(Boolean);
    else if (argv[i] === "--spf-include") options.include = argv[++i];
    else rest.push(argv[i]);
  }
  return { domain: rest[0], options };
}

if (import.meta.url === pathToFileURL(process.argv[1] ?? "").href) {
  const { domain, options } = parse(process.argv.slice(2));
  if (!domain) {
    console.error("Usage: node tools/email-dns.mjs <domain> [--selectors brevo1,brevo2] [--spf-include spf.brevo.com]");
    process.exit(2);
  }
  let results;
  try {
    results = await check(domain, options);
  } catch (error) {
    results = [{ name: "DNS", record: error?.hostname ?? domain, ok: false, detail: `lookup failed: ${error?.code ?? error}` }];
  }
  const table = report(results);
  console.log(table);
  if (process.env.GITHUB_STEP_SUMMARY) appendFileSync(process.env.GITHUB_STEP_SUMMARY, `${table}\n`);
  process.exit(results.every((r) => r.ok) ? 0 : 1);
}
