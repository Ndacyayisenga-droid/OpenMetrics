# Security Policy

Open Metrics processes website analytics data for other organizations, so we take security reports seriously. Thank you for helping keep the project and its users safe.

## Supported versions

Open Metrics is in early development and has no stable release yet. Security fixes are made on the `main` branch only. This section will list supported release lines once releases exist.

## Reporting a vulnerability

**Please do not report security vulnerabilities through public GitHub issues, discussions or pull requests.**

Report them privately through GitHub:

1. Go to the repository's **Security** tab.
2. Click **Report a vulnerability**.
3. Fill in the form.

The report is visible only to the maintainers.

Please include as much of the following as you can:

- The type of issue (for example authentication bypass, cross-tenant data access, injection, exposure of IP addresses or other personal data)
- The affected component (dashboard, backend API, tracking endpoint `/t/v1`, tracker script, SDK, deployment configuration)
- The affected file paths, commit or version
- Step-by-step instructions to reproduce the issue
- A proof of concept, if you have one
- The impact, including how an attacker could exploit it

## What to expect

- **Acknowledgement** within 5 working days.
- **Initial assessment** (whether we can confirm the issue, and its severity) within 10 working days.
- **Regular updates** while we work on a fix.
- **Coordinated disclosure:** we publish a GitHub security advisory once a fix is available, and credit you unless you prefer to stay anonymous.

Open Metrics is currently maintained by a small team, so these are targets, not guarantees. We will tell you if we expect to miss them.

## Scope

In scope:

- The code in this repository
- Official Open Metrics container images and packages built from it

Out of scope:

- Vulnerabilities in third-party dependencies that are already publicly known. Report those upstream. You are welcome to tell us if Open Metrics is affected in a way that needs a specific fix.
- Denial-of-service attacks that only rely on sending a high volume of traffic
- Reports from automated scanners with no demonstrated impact
- Social engineering of maintainers or users

## Safe harbour

We will not take legal action against people who, in good faith:

- Follow this policy
- Avoid privacy violations, data destruction and service disruption
- Only interact with accounts and sites they own or have explicit permission to test
- Give us reasonable time to fix the issue before disclosing it publicly
