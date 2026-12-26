# Keys

Open Metrics has two kinds of keys. Knowing which one to use keeps your data safe.

| | Tracking key | API key |
| --- | --- | --- |
| **Looks like** | `om_pk_…` | `om_sk_…` |
| **Public?** | Yes. It goes into your web pages. | **No. Keep it secret.** |
| **Can** | Only send events for one website and environment | What its permissions allow |
| **Where to find it** | The website's settings, or **API & SDKs** | Created on **API & SDKs** |

## Tracking keys

Each website has one tracking key per environment. It can only send events, never read them, so it is safe in your
HTML. If you want a new one, **rotate** it in the website's settings and update your snippet.

## API keys

An owner or admin of your organization creates API keys on **API & SDKs**. Give each key only the permissions it
needs:

| Permission | Lets the key | Used by |
| --- | --- | --- |
| **Send events** (`events:write`) | Send events from a server | [Node.js package](../integrate/server.md), [proxy](../integrate/proxy.md), `openmetrics send` |
| **Read statistics** (`stats:read`) | Read your numbers | [Stats API](stats-api.md) |
| **Read event schemas** (`schemas:read`) | Read your event schemas | `openmetrics validate` and `pull-types` ([CLI](cli.md)) |

The secret is shown **only once**, when you create the key. Store it in your server's environment or your CI's
secrets. Never put it in a web page, a mobile app or a code repository.

- **Revoke** a key on the same page: it stops working right away.
- **Rotate** a key to get a new secret. The old secret keeps working for the grace period you choose, so you can
  update your servers without downtime.
