import { setupServer } from "msw/node";
import { handlers } from "@/mocks/handlers";

/** The mock API for the tests (vitest.setup.ts). The Next.js server uses src/mocks/fetch.ts instead. */
export const server = setupServer(...handlers);
