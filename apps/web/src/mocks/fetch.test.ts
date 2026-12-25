// @vitest-environment node
import { http, HttpResponse } from "msw";
import { afterEach, describe, expect, it, vi } from "vitest";
import { createApiClient } from "@openmetrics/api-client";
import { createApiSource } from "@/lib/data/api-source";
import { mockFetch } from "@/mocks/fetch";
import { server } from "@/mocks/node";
import { seeds } from "@/mocks/seeds";

describe("mockFetch", () => {
  afterEach(() => {
    vi.unstubAllGlobals();
  });

  it("answers API requests from the handlers without the global fetch", async () => {
    // As after a reload in `next dev`: the global fetch is not MSW's and must not be called.
    const globalFetch = vi.fn(() => Promise.reject(new Error("the global fetch was called")));
    vi.stubGlobal("fetch", globalFetch);

    const source = createApiSource(createApiClient({ baseUrl: "http://localhost:8080", fetch: mockFetch }));

    await expect(source.getMe()).resolves.toEqual(seeds.getMe?.({ params: {} } as never));
    await expect(source.listOrganizations()).resolves.toHaveLength(1);
    expect(globalFetch).not.toHaveBeenCalled();
  });

  it("throws a network error for HttpResponse.error(), as fetch does", async () => {
    server.use(http.get("*/api/v1/me", () => HttpResponse.error()));
    await expect(mockFetch(new Request("http://localhost:8080/api/v1/me"))).rejects.toThrow(TypeError);
  });

  it("refuses a request no handler covers instead of reaching a real server", async () => {
    await expect(mockFetch(new Request("http://localhost:8080/api/v1/not-in-the-contract"))).rejects.toThrow(
      "API mocking: no handler for GET /api/v1/not-in-the-contract",
    );
  });
});
