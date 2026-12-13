# Phase 0 interview guide

For the Phase 0 user interviews ([phase-0.md](phase-0.md); [ARCHITECTURE.md](../ARCHITECTURE.md), section 14.1). About **45 minutes**, one interviewer, ideally a second person taking notes. Notes follow [interview-notes-template.md](interview-notes-template.md).

## Goals

The interviews inform three decisions:

1. **Phase 1 scope:** which reports and capabilities people need before they would switch or install a second tool.
2. **Metric labels:** whether "Visitors" (sum of daily unique visitors) and "Average daily visitors" are understood as intended (section 4.3, [docs/metrics.md](../metrics.md)).
3. **Phase 2 vs Phase 3 priority:** complete analytics (sessions, goals, funnels, segments) versus developer analytics (schemas, validation, environments, Explorer).

## Principles

- Ask about **past behaviour**, not opinions about the future: "Tell me about the last time you …" beats "Would you use …?".
- **Do not pitch.** Describe Open Metrics only in section 6, after the participant has talked about their own work.
- Follow up on specifics: "What did you do then?", "How often?", "What did it cost you?", "Can you show me?".
- Silence is fine. Let the participant fill it.
- Note exact words for pain points and for how people name metrics.

## 0. Before the call (5 minutes of preparation)

- Confirm the participant's role and segment ([phase-0.md](phase-0.md), recruiting table).
- Have the [docs/metrics.md](../metrics.md) definitions for Visitors and Average daily visitors ready to show in section 5.
- Prepare a blank notes file with the participant code.

## 1. Introduction and consent (3 minutes)

> Thanks for taking the time. We're building a web analytics product and want to understand how people like you work with analytics today. There are no right or wrong answers, and we're not selling anything in this call. I'll take notes; nothing you say will be published with your name or company. **May I record the call for my notes only? I'll delete the recording once I've written them up.** You can skip any question or stop at any time.

Record the answer to the consent question in the notes.

## 2. Background (5 minutes)

1. What's your role, and what websites or products are you responsible for?
2. Roughly how much traffic do they get? (Order of magnitude is enough.)
3. Who else in your organization looks at analytics, and for what?

## 3. Current tools and habits (10 minutes)

4. Which analytics tools do you use today? How did you end up with them?
5. Walk me through the last time you opened your analytics. What were you trying to find out? Did you find it?
6. Which numbers or reports do you look at **every week**? Which ones do you report to someone else?
7. What do you do with those numbers? Tell me about a decision you made based on them recently.
8. Are there reports you set up but never look at?

## 4. Pain points (10 minutes)

9. What is frustrating about your current setup? Tell me about the last time it got in your way.
10. Have you ever not trusted a number? What happened, and what did you do?
11. How do you deal with cookie banners or consent for analytics? What does that cost you (time, legal advice, lost data)?
12. Have you ever considered switching tools? What stopped you or made you switch?
13. **For developers:** How do you add custom events today? Tell me about the last time an event was missing, misnamed or had wrong data. How did you find out, and how long did it take?
14. **For developers:** Do you have separate staging or development data? How do you keep test traffic out of production numbers?

## 5. Metric labels (5 minutes)

Show two cards without explanation: **"Visitors: 12,400"** and **"Average daily visitors: 410"** for a 30-day range.

15. What do you think each number means?
16. If one person visits the site on three different days in this range, how many times do you think they're counted in "Visitors"?

Then show the glossary definition ("A person who visits on three different days counts three times").

17. Is that what you expected? Would this definition be a problem for how you use the number? What would you call it?

Note the participant's own words for these numbers.

## 6. Open Metrics concepts (5 minutes)

Describe briefly: privacy-focused analytics without cookies or stored IP addresses, EU-hosted or self-hosted, with published metric definitions; and for developers, typed events with schemas, validation and clear reasons when an event is rejected, separate environments and a live event explorer.

18. Which of these, if any, would solve a problem you described earlier? Which wouldn't matter to you?
19. **Priority exercise:** here are six capabilities. If you could have only three in the next version, which three? Why?
    - Visits, bounce rate and visit duration
    - Goals and conversion rates
    - Funnels
    - Event schemas with validation and rejected-event reasons
    - Separate production, staging and development environments
    - A live event explorer for debugging
20. What would have to be true for you to try it on one of your sites? What would stop you?

## 7. Wrap-up (2 minutes)

21. Is there anything I should have asked but didn't?
22. Who else should I talk to? (Ask for an introduction, not contact details in the notes.)
23. May we contact you for early access and the Phase 1 installation test (section 14.1)?

Thank the participant. Write up the notes within 24 hours.
