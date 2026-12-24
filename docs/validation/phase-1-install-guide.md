# Observed install: session guide (Phase 1)

For the observed installs of [phase-1.md](phase-1.md), section 1. About 30 minutes per session, remote with screen sharing, one observer. Follow the privacy rules of [README.md](README.md): a code instead of a name, no recording without explicit consent, raw notes kept privately and deleted after the summary.

## Before the session

- [ ] The participant has a site they can change (their own, a staging copy, or a plain HTML page on any host) and a browser.
- [ ] They have not seen the code, the architecture document or a demo.
- [ ] The production deployment is up (the uptime workflow shows no open alert).
- [ ] The observer has a timer and the notes table of phase-1.md ready, and checks that the participant's email address can sign up.

## Opening (2 minutes)

Say, in your own words:
- "We are testing the product, not you. Anything that is hard is our problem, and that is what we want to find."
- "Please think aloud: what you look at, what you expect, what surprises you."
- "I will not help unless you are completely stuck. If you would give up in real life, say so."
- Ask for consent to take notes and, if wanted, to record. Note the answer.

## The task (up to 20 minutes)

Read out exactly this, then start the timer:

> "Here is the address of Open Metrics. Please sign up, add your website and get it to send its first page view to Open Metrics. Tell me when you think you are done."

Note the time at each of these points:

| Point | Time |
| --- | --- |
| Opened the sign-in page | 0:00 |
| Account created and signed in | |
| Site created (name, hostname, timezone) | |
| Snippet or npm package copied | |
| Snippet deployed on their site | |
| The onboarding page confirms the first event | |

**While they work:**
- Do not point at anything.
- If they ask a question, answer "What would you try?" first.
- Help only after two minutes without progress, and note exactly what you said.
- Write down every hesitation over 30 seconds: where, what they expected, what they did instead.

## After the task (8 minutes)

1. "What was the hardest part?"
2. "Was there anything you expected to see or do that was not there?"
3. Open their dashboard together: "What do you think 'Visitors' means here?" Note their words; compare with the definition in docs/metrics.md.
4. "Would you install this on a real site? What would stop you?"
5. Ask whether they agree to be contacted again for early access, and note the answer.

## After the session

- Fill in their row in the table of phase-1.md section 1, and list each problem with its cost in minutes.
- Open a GitHub issue for every problem that cost more than a minute, and link it in the decisions table.
- Delete the raw notes once the phase summary is written, at the latest after 6 months.
