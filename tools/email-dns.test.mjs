// node --test tools/email-dns.test.mjs: the email DNS check against a stand-in resolver.

import assert from "node:assert/strict";
import { execFile } from "node:child_process";
import { dirname, join } from "node:path";
import { test } from "node:test";
import { fileURLToPath } from "node:url";
import { promisify } from "node:util";
import { check, checkDkim, checkDmarc, checkSpf, report, tags } from "./email-dns.mjs";

/** A resolver answering from a table: TXT records as arrays of strings (as DNS splits long ones), CNAMEs as names. */
function resolver({ txt = {}, cname = {} }) {
  const missing = () => Object.assign(new Error("not found"), { code: "ENOTFOUND" });
  return {
    resolveTxt: async (name) => {
      if (!(name in txt)) throw missing();
      return txt[name];
    },
    resolveCname: async (name) => {
      if (!(name in cname)) throw Object.assign(new Error("no data"), { code: "ENODATA" });
      return cname[name];
    },
  };
}

const GOOD = {
  txt: {
    // One SPF record of two strings: DNS splits long TXT records, and the check joins them.
    "example.com": [["v=spf1 include:_spf.google.com ", "include:spf.brevo.com ~all"], ["brevo-code:abc"]],
    "_dmarc.example.com": [["v=DMARC1; p=quarantine; rua=mailto:dmarc@example.com"]],
  },
  cname: {
    "brevo1._domainkey.example.com": ["b1.example-com.dkim.brevo.com"],
    "brevo2._domainkey.example.com": ["b2.example-com.dkim.brevo.com"],
  },
};

test("a domain with SPF, DKIM and DMARC passes", async () => {
  const results = await check("example.com", { resolver: resolver(GOOD) });

  assert.deepEqual(results.map((r) => [r.name, r.record, r.ok, r.warning ?? false]), [
    ["SPF", "example.com", true, false],
    ["DKIM", "brevo1._domainkey.example.com", true, false],
    ["DKIM", "brevo2._domainkey.example.com", true, false],
    ["DMARC", "_dmarc.example.com", true, false],
  ]);
});

test("a domain without records fails every check", async () => {
  const results = await check("example.org", { resolver: resolver({}) });

  assert.equal(results.length, 4);
  assert.ok(results.every((r) => !r.ok));
  assert.match(results[0].detail, /no TXT record starting with v=spf1/);
  assert.match(results[1].detail, /no CNAME and no TXT record with a public key/);
  assert.match(results[3].detail, /no TXT record starting with v=DMARC1/);
});

test("other resolver errors are not taken for a missing record", async () => {
  const failing = { resolveTxt: async () => Promise.reject(Object.assign(new Error("timeout"), { code: "ETIMEOUT" })) };

  await assert.rejects(check("example.com", { resolver: failing }), /timeout/);
});

test("SPF must be one record, include the provider and end in ~all or -all", () => {
  assert.equal(checkSpf(["v=spf1 include:spf.brevo.com -all"], "spf.brevo.com").ok, true);
  assert.equal(checkSpf(["v=spf1 INCLUDE:SPF.Brevo.com ~all"], "spf.brevo.com").ok, true);
  assert.equal(checkSpf(["v=spf1 redirect=_spf.example.com include:spf.brevo.com"], "spf.brevo.com").ok, true);

  assert.match(checkSpf(["v=spf1 include:spf.brevo.com ~all", "v=spf1 -all"], "spf.brevo.com").detail, /2 SPF records/);
  assert.match(checkSpf(["v=spf1 include:_spf.google.com ~all"], "spf.brevo.com").detail, /does not include spf.brevo.com/);
  assert.match(checkSpf(["v=spf1 include:spf.brevo.com +all"], "spf.brevo.com").detail, /not \+all/);
  assert.match(checkSpf(["v=spf1 include:spf.brevo.com ?all"], "spf.brevo.com").detail, /not \?all/);
  assert.equal(checkSpf(["v=spf10 include:spf.brevo.com ~all"], "spf.brevo.com").ok, false);
  // An include that only starts with the provider's name is another domain.
  assert.equal(checkSpf(["v=spf1 include:spf.brevo.com.evil.test ~all"], "spf.brevo.com").ok, false);
});

test("DKIM passes with a CNAME or a TXT key, and fails with a revoked key", () => {
  assert.equal(checkDkim("s1", ["s1.dkim.provider.test"], []).ok, true);
  assert.equal(checkDkim("s1", [], ["v=DKIM1; k=rsa; p=MIIBIjANBg"]).ok, true);
  assert.equal(checkDkim("s1", [], ["v=DKIM1; k=rsa; p="]).ok, false);
  assert.match(checkDkim("s1", [], ["v=DKIM1; p="]).detail, /revoked/);
  assert.equal(checkDkim("s1", [], ["some other record"]).ok, false);
});

test("DMARC needs one record with a policy; p=none passes with a warning", () => {
  assert.deepEqual(checkDmarc(["v=DMARC1; p=reject"]), { ok: true, detail: "v=DMARC1; p=reject" });
  const none = checkDmarc(["v=DMARC1; p=none; rua=mailto:r@example.com"]);
  assert.equal(none.ok, true);
  assert.equal(none.warning, true);
  assert.match(none.detail, /move to p=quarantine/);

  assert.match(checkDmarc(["v=DMARC1; rua=mailto:r@example.com"]).detail, /no valid policy/);
  assert.match(checkDmarc(["v=DMARC1; p=sometimes"]).detail, /no valid policy/);
  assert.match(checkDmarc(["v=DMARC1; p=none", "v=DMARC1; p=reject"]).detail, /2 DMARC records/);
  assert.equal(checkDmarc(["v=spf1 -all"]).ok, false);
});

test("tags reads a record's tags with lowercase names", () => {
  assert.deepEqual(tags("v=DMARC1; P=Quarantine ;rua=mailto:a@b.test;"), { v: "DMARC1", p: "Quarantine", rua: "mailto:a@b.test" });
});

test("other selectors and providers can be checked", async () => {
  const results = await check("example.net", {
    selectors: ["s1"],
    include: "_spf.provider.test",
    resolver: resolver({
      txt: {
        "example.net": [["v=spf1 include:_spf.provider.test -all"]],
        "s1._domainkey.example.net": [["v=DKIM1; p=KEY"]],
        "_dmarc.example.net": [["v=DMARC1; p=none"]],
      },
    }),
  });

  assert.deepEqual(results.map((r) => r.ok), [true, true, true]);
  assert.equal(results[2].warning, true);
});

test("the report is a Markdown table with one row per check", () => {
  const table = report([
    { name: "SPF", record: "example.com", ok: true, detail: "v=spf1 -all" },
    { name: "DMARC", record: "_dmarc.example.com", ok: true, warning: true, detail: "p=none | only reports" },
    { name: "DKIM", record: "s._domainkey.example.com", ok: false, detail: "missing" },
  ]);

  assert.equal(table.split("\n").length, 5);
  assert.match(table, /\| ✅ SPF \| example.com \| v=spf1 -all \|/);
  assert.match(table, /\| ⚠️ DMARC \| _dmarc.example.com \| p=none \\\| only reports \|/);
  assert.match(table, /\| ❌ DKIM \|/);
});

test("the command needs a domain", async () => {
  const script = join(dirname(fileURLToPath(import.meta.url)), "email-dns.mjs");

  await assert.rejects(promisify(execFile)(process.execPath, [script]), (error) => {
    assert.equal(error.code, 2);
    assert.match(error.stderr, /Usage: node tools\/email-dns.mjs <domain>/);
    return true;
  });
});
