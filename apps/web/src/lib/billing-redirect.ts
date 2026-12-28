// Where Billing & Usage may send the browser after the backend returns a Checkout or portal address.

const STRIPE = /^https:\/\/([a-z0-9-]+\.)*stripe\.com\//;
const LOOPBACK_ORIGIN = /^http:\/\/(localhost|127\.0\.0\.1):\d{1,5}$/;

/**
 * Whether an address from the backend is one of Stripe's own pages: anything else would be a backend fault, not a
 * place to send the browser. The user journeys (tools/journeys.mjs) run a Stripe stub on this machine and name its
 * origin in `BILLING_REDIRECT_TEST_ORIGIN`; only a loopback origin (`http://localhost:<port>` or
 * `http://127.0.0.1:<port>`) is accepted there, so the setting can never send anyone to another host.
 */
export function isBillingRedirect(url: string, testOrigin: string | undefined = process.env.BILLING_REDIRECT_TEST_ORIGIN): boolean {
  if (STRIPE.test(url)) return true;
  return !!testOrigin && LOOPBACK_ORIGIN.test(testOrigin) && url.startsWith(`${testOrigin}/`);
}
