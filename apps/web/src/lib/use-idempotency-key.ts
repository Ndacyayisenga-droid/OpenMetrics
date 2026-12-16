import { useRef } from "react";

/**
 * An Idempotency-Key per input: `keyFor` returns the same key while the input stays the same, so a double
 * click or a retry after a network error applies a write once, and a new key once the input changes.
 * Call `reset` after a success, so the same input sent again later is a new write.
 */
export function useIdempotencyKey(): { keyFor: (input: unknown) => string; reset: () => void } {
  const last = useRef<{ input: string; key: string } | null>(null);
  return {
    keyFor(input) {
      const serialized = JSON.stringify(input);
      if (last.current?.input !== serialized) last.current = { input: serialized, key: crypto.randomUUID() };
      return last.current.key;
    },
    reset() {
      last.current = null;
    },
  };
}
