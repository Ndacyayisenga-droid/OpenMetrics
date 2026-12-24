#!/usr/bin/env node
// Sends tracking requests without pause until it gets SIGTERM or SIGINT, then prints what came back as JSON and exits
// with 1 if any request did not get 202 with its event accepted: a 5xx, another status, or a connection error. Used by
// deploy/test-deploy.sh to check that a deploy loses no request (issue #75).
//
// Each request carries one custom event with a new UUIDv7. The connections are kept alive, as a browser's are, so
// the test also covers connections that are open while Caddy switches colors.
//
// Usage: node deploy/send-events.mjs <url> <tracking-key> [concurrency]
//   INSECURE=1  accepts any certificate (Caddy's local authority for DOMAIN=localhost)

import { randomBytes } from 'node:crypto';
import http from 'node:http';
import https from 'node:https';

const [url, key, concurrencyArg = '8'] = process.argv.slice(2);
if (!url || !key) {
  console.error('usage: node deploy/send-events.mjs <url> <tracking-key> [concurrency]');
  process.exit(2);
}
const target = new URL(url);
const client = target.protocol === 'https:' ? https : http;
const agent = new client.Agent({ keepAlive: true, rejectUnauthorized: process.env.INSECURE !== '1' });
const concurrency = Number(concurrencyArg);

/** A UUIDv7: 48 bits of Unix milliseconds, the version, then random bits (RFC 9562). */
function uuidv7(now = Date.now()) {
  const bytes = randomBytes(16);
  bytes.writeUIntBE(now, 0, 6);
  bytes[6] = 0x70 | (bytes[6] & 0x0f);
  bytes[8] = 0x80 | (bytes[8] & 0x3f);
  const hex = bytes.toString('hex');
  return `${hex.slice(0, 8)}-${hex.slice(8, 12)}-${hex.slice(12, 16)}-${hex.slice(16, 20)}-${hex.slice(20)}`;
}

function send() {
  const body = JSON.stringify({ events: [{ event_id: uuidv7(), name: 'deploy_test' }] });
  return new Promise((resolve, reject) => {
    const request = client.request(
      target,
      {
        method: 'POST',
        agent,
        headers: { 'content-type': 'application/json', 'content-length': Buffer.byteLength(body), 'x-om-key': key },
        timeout: 30_000,
      },
      (response) => {
        let text = '';
        response.setEncoding('utf8');
        response.on('data', (chunk) => (text += chunk));
        response.on('end', () => resolve({ status: response.statusCode, text }));
        response.on('error', reject);
      },
    );
    request.on('timeout', () => request.destroy(new Error('timeout')));
    request.on('error', reject);
    request.end(body);
  });
}

const result = { requests: 0, accepted: 0, statuses: {}, errors: {}, failures: [] };
let stopping = false;

function failure(description) {
  if (result.failures.length < 20) result.failures.push({ at: new Date().toISOString(), ...description });
}

async function worker() {
  while (!stopping) {
    result.requests++;
    try {
      const { status, text } = await send();
      result.statuses[status] = (result.statuses[status] ?? 0) + 1;
      const accepted = status === 202 ? JSON.parse(text).accepted : 0;
      result.accepted += accepted;
      if (status !== 202 || accepted !== 1) failure({ status, body: text.slice(0, 300) });
    } catch (error) {
      const code = error.code ?? error.message;
      result.errors[code] = (result.errors[code] ?? 0) + 1;
      failure({ error: code });
    }
  }
}

const workers = Array.from({ length: concurrency }, worker);
const stop = async () => {
  stopping = true;
  await Promise.all(workers);
  agent.destroy();
  const ok = result.requests > 0 && result.accepted === result.requests;
  console.log(JSON.stringify(result));
  process.exit(ok ? 0 : 1);
};
process.on('SIGTERM', stop);
process.on('SIGINT', stop);
