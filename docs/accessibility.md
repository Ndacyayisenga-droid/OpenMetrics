# Accessibility audit

The audit of the main journeys before the commercial launch (#402; docs/ARCHITECTURE.md, E10): WCAG 2.2 AA for
sign-up, onboarding, the dashboard, reports, billing and settings. The public statement is the website's
[/accessibility](../apps/website/src/app/accessibility/page.tsx) page; change both together.

## Method

| Check | How | Where |
| --- | --- | --- |
| Automated rules | axe (WCAG 2.0/2.1/2.2 A and AA tags), no serious or critical violations, on every page at desktop and phone size | `apps/web/e2e/pages.spec.ts`, `apps/website/e2e/website.spec.ts`, the full-stack journeys (`apps/web/journeys`) |
| Keyboard | A skip link first on pages with navigation; every Tab stop has a visible focus indicator, through the whole page | `apps/web/e2e/keyboard.spec.ts` (20 pages of the journeys), `apps/website/e2e/website.spec.ts` |
| Reflow (1.4.10) | No sideways scrolling at 320 CSS pixels; wide tables and charts scroll in their own container | `apps/web/e2e/reflow.spec.ts` (16 pages) |
| Charts | Every chart has a name and its values in a table | `apps/web/e2e/keyboard.spec.ts` |
| Contrast | axe's colour-contrast rule on every page; submit buttons use `primaryButton` because the theme's `bg-primary` fails at 14 px | as above |
| Screen readers | VoiceOver (macOS, Safari) and NVDA (Windows, Firefox) through each journey | Manual, by the owner (below) |

## Journeys and pages

| Journey | Pages checked automatically |
| --- | --- |
| Sign-up | Zitadel's hosted pages (not ours), then `/terms` and `/onboarding` |
| Onboarding | `/onboarding`, `/docs/installation` |
| Dashboard | `/`, `/goals`, `/funnels`, `/events`, `/explorer` |
| Reports | `/reports` |
| Billing | `/billing` |
| Settings | `/settings` with the General, Team, Notifications, Data and Privacy tabs, a website's settings |
| Before the dashboard | `/terms`, `/mfa-required` |
| Help | `/docs`, `/docs/support` |

## Findings

| # | Finding | WCAG | Outcome |
| --- | --- | --- | --- |
| 1 | The event explorer's rows (events and rejected events) could be focused with Tab but showed only a faint background, no visible focus indicator | 2.4.7 | Fixed: a 2 px outline inside the row (`ExplorerEvents.tsx`, `RejectedEvents.tsx`) |
| 2 | Every row of the event explorer is a Tab stop, so getting past a long list takes many presses | 2.4.1 (not a failure) | Recorded: the skip link and the filters before the list help; a roving focus (arrow keys within the list) is a later improvement |
| 3 | `/terms` and `/mfa-required` have no skip link | 2.4.1 | No change needed: they have no navigation or other repeated block to skip |
| 4 | Sign-in and sign-up run on Zitadel's hosted pages | — | Outside this code; the statement says so. Checked by the owner with screen readers (below) |
| 5 | The confirm buttons of removals and revocations (Team, Sharing, Goals, Funnels) used red text on a light red tint, below 4.5:1 at 14 px. Found by the team journey (`apps/web/journeys/teams.spec.ts`, #405) | 1.4.3 | Fixed: the `destructive` button variant uses a darker red in light mode (`components/ui/button.tsx`) |

## Manual checks (owner)

Not done yet (issues.md). For each journey, with VoiceOver and NVDA: every control has a name and role that say what
it does, headings and landmarks give the page's structure, errors and status messages are announced, dialogs and menus
take and return the focus, and nothing needs a mouse. Record each finding in the table above with its outcome, then
update the statement's status from "partially conforms" if nothing remains open.
