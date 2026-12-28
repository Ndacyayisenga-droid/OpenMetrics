import { describe, expect, it } from "vitest";
import { isBillingRedirect } from "@/lib/billing-redirect";

describe("isBillingRedirect", () => {
  it("accepts Stripe's Checkout and portal pages", () => {
    expect(isBillingRedirect("https://checkout.stripe.com/c/pay/cs_test_1", undefined)).toBe(true);
    expect(isBillingRedirect("https://billing.stripe.com/p/session/test_1", undefined)).toBe(true);
  });

  it("refuses other hosts, look-alikes and plain HTTP", () => {
    expect(isBillingRedirect("https://stripe.com.example.org/pay", undefined)).toBe(false);
    expect(isBillingRedirect("https://evilstripe.com/pay", undefined)).toBe(false);
    expect(isBillingRedirect("http://checkout.stripe.com/pay", undefined)).toBe(false);
    expect(isBillingRedirect("https://example.org/", undefined)).toBe(false);
  });

  it("accepts the journeys' stub only under a loopback test origin", () => {
    expect(isBillingRedirect("http://localhost:12111/checkout/cs_1", "http://localhost:12111")).toBe(true);
    expect(isBillingRedirect("http://127.0.0.1:12111/portal/cus_1", "http://127.0.0.1:12111")).toBe(true);
    expect(isBillingRedirect("http://localhost:12111/checkout/cs_1", undefined)).toBe(false);
    expect(isBillingRedirect("http://localhost:12111/checkout/cs_1", "http://localhost:9999")).toBe(false);
    expect(isBillingRedirect("http://localhost:121110/x", "http://localhost:12111")).toBe(false);
  });

  it("ignores a test origin that is not a loopback address", () => {
    expect(isBillingRedirect("https://example.org/pay", "https://example.org")).toBe(false);
    expect(isBillingRedirect("http://localhost.example.org:80/pay", "http://localhost.example.org:80")).toBe(false);
    expect(isBillingRedirect("http://10.0.0.1:80/pay", "http://10.0.0.1:80")).toBe(false);
  });
});
