import "@testing-library/jest-dom/vitest";
import { cleanup } from "@testing-library/react";
import { afterAll, afterEach, beforeAll } from "vitest";
import { server } from "@/mocks/node";

// Tests use the same mock API as `pnpm dev`: the MSW handlers generated from the contract.
beforeAll(() => server.listen({ onUnhandledFrame: "error" }));
afterEach(() => server.resetHandlers());
afterAll(() => server.close());

// Unmount rendered components between tests (automatic only with `globals: true`).
afterEach(() => {
  cleanup();
});
