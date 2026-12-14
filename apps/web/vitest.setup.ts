import "@testing-library/jest-dom/vitest";
import { cleanup } from "@testing-library/react";
import { RequestHandler } from "msw";
import { afterAll, afterEach, beforeAll, vi } from "vitest";
import { setMockHandlerSource } from "@/mocks/fetch";
import { server } from "@/mocks/node";

// `connection()` marks code as request-time for Next.js and throws outside a request. Unit tests run
// outside Next.js, where nothing is prerendered, so it does nothing here.
vi.mock("next/server", async (importOriginal) => ({
  ...(await importOriginal<typeof import("next/server")>()),
  connection: async () => {},
}));

// Tests use the same mock API as `pnpm dev`: the MSW handlers generated from the contract.
beforeAll(() => server.listen({ onUnhandledFrame: "error" }));
setMockHandlerSource(() => server.listHandlers().filter((handler) => handler instanceof RequestHandler));
afterEach(() => server.resetHandlers());
afterAll(() => server.close());

// Unmount rendered components between tests (automatic only with `globals: true`).
afterEach(() => {
  cleanup();
});
