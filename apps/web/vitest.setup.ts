import "@testing-library/jest-dom/vitest";
import { cleanup } from "@testing-library/react";
import { RequestHandler } from "msw";
import { afterAll, afterEach, beforeAll, vi } from "vitest";
import { cookieJar } from "@/mocks/cookie-jar";
import { setMockHandlerSource } from "@/mocks/fetch";
import { server } from "@/mocks/node";

// `connection()` marks code as request-time for Next.js and throws outside a request. Unit tests run
// outside Next.js, where nothing is prerendered, so it does nothing here.
vi.mock("next/server", async (importOriginal) => ({
  ...(await importOriginal<typeof import("next/server")>()),
  connection: async () => {},
}));

// `cookies()` needs a request too: tests share one jar, emptied after each test. A test file can still mock
// `next/headers` itself.
vi.mock("next/headers", async (importOriginal) => ({
  ...(await importOriginal<typeof import("next/headers")>()),
  cookies: async () => cookieJar,
}));
afterEach(() => cookieJar.clear());

// Tests use the same mock API as `pnpm dev`: the MSW handlers generated from the contract.
beforeAll(() => server.listen({ onUnhandledFrame: "error" }));
setMockHandlerSource(() => server.listHandlers().filter((handler) => handler instanceof RequestHandler));
afterEach(() => server.resetHandlers());
afterAll(() => server.close());

// Unmount rendered components between tests (automatic only with `globals: true`).
afterEach(() => {
  cleanup();
});
