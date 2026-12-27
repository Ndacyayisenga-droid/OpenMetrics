/**
 * A UUIDv7 (RFC 9562): 48 bits of Unix time in milliseconds, then random bits, with the
 * version and variant set. Generated once per event and reused on every retry, so the
 * server can drop duplicates (docs/ARCHITECTURE.md section 7.4).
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
    // A dash after bytes 3, 5, 7 and 9: the bits of 680 (0b1010101000), shorter than four comparisons (size budget).
    s += (b[i]! + 256).toString(16).slice(1) + ((680 >> i) & 1 ? "-" : "");
  }
  return s;
}
