/**
 * A UUIDv7 (RFC 9562): 48 bits of Unix time in milliseconds, then random bits, with the version and variant set. The
 * same algorithm as the tracker's (packages/tracker/src/uuid.ts), for events the app composes itself: the playground and
 * the Event Explorer's test event.
 */
export function uuidv7(now: number = Date.now()): string {
  const b = crypto.getRandomValues(new Uint8Array(16));
  for (let i = 5; i >= 0; i--) {
    b[i] = now % 256;
    now = Math.floor(now / 256);
  }
  b[6] = (b[6]! & 15) | 112;
  b[8] = (b[8]! & 63) | 128;
  let s = "";
  for (let i = 0; i < 16; i++) {
    s += (b[i]! + 256).toString(16).slice(1) + (i == 3 || i == 5 || i == 7 || i == 9 ? "-" : "");
  }
  return s;
}

/** The tracking protocol's pattern of an `event_id` (contracts/tracking-protocol.schema.json). */
export const UUID_V7 = /^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-7[0-9a-fA-F]{3}-[89abAB][0-9a-fA-F]{3}-[0-9a-fA-F]{12}$/;
