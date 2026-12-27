import { expect, test } from "@playwright/test";
import { emailHeaders, emailTo } from "./support";

// The backend sends transactional email (exports, deletions, scheduled reports) through a job to its SMTP server. The
// journeys run it with openmetrics.mail.test-to set (tools/journeys.mjs), so it sends the test email at startup.

test("sends the test email with a plain-text and an HTML body", async () => {
  const email = await emailTo("operator@journeys.test");

  expect(email.Subject).toBe("Open Metrics can send email");
  expect(email.From.Address).toBe("no-reply@journeys.test");
  expect(email.Text).toContain("this is a test email from Open Metrics");
  expect(email.Text).not.toContain("<p>");
  expect(email.HTML).toContain("<p>");
  expect(email.HTML).toContain("this is a test email from Open Metrics");
  const headers = await emailHeaders(email);
  expect(headers["Content-Type"]?.[0]).toMatch(/^multipart\//);
  expect(headers["Auto-Submitted"]).toEqual(["auto-generated"]);
});
