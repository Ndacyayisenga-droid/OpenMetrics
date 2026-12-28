# Support

How customers get help, what they can expect, and how support uses access to their analytics. The website's
[support page](../apps/website/src/app/support/page.tsx) and the dashboard's documentation page
[/docs/support](../apps/web/src/app/[lang]/(docs)/docs/support/page.tsx) say the same to customers; change all three
together. The expectations match [runbooks.md](runbooks.md), "On-call, honestly".

## Contact

- **Email:** `support@open-metrics.com`, the only support channel. There is no phone line and no chat.
- **Outages:** the status page (`/status` on the website) first; incidents are posted there.
- **Security vulnerabilities:** privately through GitHub, as [SECURITY.md](../SECURITY.md) describes, not by email to
  support.
- **Exports and deletions:** customers do these themselves in the dashboard (Settings → Data); support helps when that
  does not work.

Customers are asked to include the website's name, what they expected and what happened, and the *request ID* of an
error message: every error the API returns carries one (`request_id`), and the backend's logs are searchable by it.

## Response times

One developer runs Open Metrics, so these are stated honestly and are the same for every plan until paid plans say
otherwise (#382):

| | Expectation |
| --- | --- |
| Hours | Working days, 09:00 to 18:00 Central European Time |
| An outage (event collection, the dashboard or sign-in down) | First answer within 4 working hours |
| Anything else | First answer within 2 working days |
| Absences | Announced on the status page beforehand; paid customers get an email a week ahead |

A first answer says what happens next; it does not promise a fix by a time.

## Support access

Support does not see a customer's analytics unless the customer allows it (#395):

1. Support asks for access only when it needs to see the numbers to help, and says what it will look at.
2. An owner grants it in Settings → General → *Support access*: for one website or all of them, for 1 hour up to
   7 days, with a note. Owners can revoke it at any time.
3. With a grant, staff see a website's totals and top rows through the admin console, read-only. They cannot change
   settings, see members' details beyond what the console shows, export data, or act as the customer.
4. Every view is recorded in the customer's audit log (Settings → Audit log), with the staff member and the time.
5. The grant ends by itself. Support does not ask for a longer one than the question needs.

Support never asks for passwords, two-factor codes or API keys. A customer who is asked for one
should not send it, and should report the message.

Suspending event collection (for example after abuse) is separate: the owners get a
required notification and email with the reason ([admin.md](admin.md)).

## Handling a request

1. Answer from the support mailbox, never from a personal address.
2. Reproduce with the request ID: search the backend's logs for it ([operations.md](operations.md), "Logs").
3. If an outage, follow [runbooks.md](runbooks.md) and post on the status page before answering individually.
4. If a request needs data deletion or an export the customer cannot do themselves, ask an owner of the organization
   to confirm from their account's address, then use the admin console. Nothing is deleted on a request from an address
   that is not an owner's.
5. Close the request with what was done. Requests that show a bug become GitHub issues without the customer's personal
   data.

## Setting it up

The mailbox, its forwarding and who reads it are the owner's (issues.md). Until it exists, the support address does
not receive mail.
