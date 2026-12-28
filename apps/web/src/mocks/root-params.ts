/**
 * The root params of `next/root-params` in unit tests (vitest.setup.ts mocks the module with these): pages render in
 * English unless a test sets `rootParams.lang`; reset after each test.
 */
export const rootParams = { lang: "en" };
