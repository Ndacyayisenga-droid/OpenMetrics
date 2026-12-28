import type { Metadata } from "next";
import Link from "next/link";

export const metadata: Metadata = { title: "Accessibility" };

// The accessibility statement (#402). It states what was checked and how, and what is known not to work yet; the
// audit record behind it is docs/accessibility.md. Change both together.

const SUPPORT_EMAIL = "support@open-metrics.com";

/** How accessible Open Metrics is, how it was checked, what is known not to work, and how to report a problem. */
export default function Accessibility() {
  return (
    <main id="main" className="container prose">
      <h1>Accessibility</h1>
      <p className="lead">
        Open Metrics aims to meet the Web Content Accessibility Guidelines (WCAG) 2.2 at level AA, in the dashboard and on this
        website.
      </p>

      <h2 id="status">How far it meets them</h2>
      <p>
        Open Metrics <strong>partially conforms</strong> to WCAG 2.2 AA: the checks below pass, but the manual checks with screen
        readers are not finished, so we do not claim full conformance yet.
      </p>

      <h2 id="checks">How it is checked</h2>
      <ul>
        <li>Every pull request runs automated checks (axe) on every page of the dashboard and this website, at desktop and phone sizes.</li>
        <li>
          Automated keyboard tests go through the main journeys (onboarding, the dashboard, reports, billing and settings): a
          skip link comes first, and every element you reach with Tab shows where the focus is.
        </li>
        <li>The pages do not scroll sideways at 320 pixels wide, the width of a phone at 400% zoom.</li>
        <li>Every chart has a name and its values in a table for screen readers.</li>
        <li>Manual checks with VoiceOver and NVDA of each journey are planned before the commercial launch.</li>
      </ul>

      <h2 id="known-issues">Known issues</h2>
      <ul>
        <li>
          Signing in and signing up happen on the sign-in service&apos;s pages (Zitadel), which we do not build ourselves. Their
          accessibility depends on that service.
        </li>
        <li>In the event explorer, each event is a separate stop for the Tab key, so a long list takes many key presses to get past.</li>
      </ul>

      <h2 id="feedback">Report a problem</h2>
      <p>
        If something in Open Metrics does not work for you, email <a href={`mailto:${SUPPORT_EMAIL}`}>{SUPPORT_EMAIL}</a> with the
        page and what happened. We answer within 2 working days (<Link href="/support">support</Link>) and fix accessibility
        problems before other bugs of the same size.
      </p>

      <p className="muted">This statement was last reviewed on 28 December 2026.</p>
    </main>
  );
}
