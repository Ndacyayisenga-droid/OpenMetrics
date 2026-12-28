/**
 * The request cookies of `next/headers` in unit tests (vitest.setup.ts mocks `cookies()` with this jar, emptied after
 * each test): tests set a cookie the code under test reads, or check one it set.
 */
export const cookieJar = (() => {
  const values = new Map<string, string>();
  return {
    get: (name: string) => (values.has(name) ? { name, value: values.get(name)! } : undefined),
    has: (name: string) => values.has(name),
    set: (name: string, value: string) => {
      values.set(name, value);
    },
    delete: (name: string) => {
      values.delete(name);
    },
    clear: () => values.clear(),
  };
})();
