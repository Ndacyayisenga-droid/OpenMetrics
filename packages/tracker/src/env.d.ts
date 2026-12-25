/**
 * Whether this is the debug build (`om.debug.<hash>.js`). Replaced with a constant by esbuild (scripts/build.mjs) and by
 * the tests (vitest.config.ts), so the regular build contains none of the debug code.
 */
declare const DEBUG: boolean;
