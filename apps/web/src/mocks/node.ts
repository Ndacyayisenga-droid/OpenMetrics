import { setupServer } from "msw/node";
import { handlers } from "@/mocks/handlers";

/**
 * The mock API for the tests (vitest.setup.ts): it answers code that calls `fetch` itself, and the data
 * layer takes its handlers from it (src/mocks/fetch.ts), so `server.use(...)` overrides apply to both.
 */
export const server = setupServer(...handlers);
