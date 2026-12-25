import { afterEach, describe, expect, it, vi } from "vitest";
import { NEWEST_STORED } from "@/mocks/explorer";
import { MOCK_STREAM_INTERVAL_MS, mockExplorerStream } from "@/mocks/explorer-stream";

afterEach(() => vi.useRealTimers());

async function messages(query: { environment: string | null; eventName: string | null }, count: number) {
  vi.useFakeTimers();
  const controller = new AbortController();
  const reader = mockExplorerStream(query, controller.signal).getReader();
  const decoder = new TextDecoder();
  const read = async () => decoder.decode((await reader.read()).value);
  const out = [await read()];
  for (let i = 0; i < count; i++) {
    vi.advanceTimersByTime(MOCK_STREAM_INTERVAL_MS);
    out.push(await read());
  }
  controller.abort();
  return { out, done: (await reader.read()).done };
}

describe("mockExplorerStream", () => {
  it("sends server-sent events like the backend, one per interval, until the client goes away", async () => {
    // WHEN
    const { out, done } = await messages({ environment: null, eventName: null }, 2);

    // THEN
    expect(out[0]).toBe(": connected\n\n");
    const [type, id, data] = out[1].trimEnd().split("\n");
    expect(type).toBe("event: event");
    const event = JSON.parse(data.slice("data: ".length));
    expect(id).toBe(`id: ${event.event_id}`);
    expect(event).toMatchObject({ name: "pageview", environment: "production" });
    expect(out[2]).toContain('"name":"signup"');
    // After the seeded events, even when they are dated ahead of the clock.
    expect(Date.parse(event.received_at)).toBeGreaterThan(NEWEST_STORED);
    expect(done).toBe(true);
  });

  it("sends only the environment's events of the name asked for", async () => {
    // WHEN
    const { out } = await messages({ environment: "staging", eventName: "purchase" }, 2);

    // THEN
    for (const message of out.slice(1)) {
      expect(message).toContain('"name":"purchase"');
      expect(message).toContain('"environment":"staging"');
    }
  });

  it("sends heartbeats when no template has the name", async () => {
    const { out } = await messages({ environment: null, eventName: "unknown" }, 1);
    expect(out[1]).toBe(": heartbeat\n\n");
  });
});
