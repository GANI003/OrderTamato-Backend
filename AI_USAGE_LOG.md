# AI Usage Log

This project was built with substantial AI assistance (Claude). Disclosing this honestly, as most
hackathons now require.

## What AI was used for
- Generating the initial architecture plan and module breakdown
- Writing the majority of the Java source code (controllers, services, repositories, SQL)
- Writing integration and unit tests
- Writing deployment configuration (Docker, Caddy, CI)
- Writing this documentation

## What I (the submitter) did
- Reviewed and ran the generated code
- Fixed runtime issues (database connection config, Redis coordinate validation, Swagger content-type)
- Deployed the application
- Tested every endpoint manually and understand how dispatch, idempotency, and the webhook signature work
- Can explain the design decisions in ARCHITECTURE.md and answer the walkthrough questions in RUNBOOK.md §15

## Why I'm disclosing this
Transparency matters more than pretending otherwise. I used AI the way I'd use any engineering tool —
to move faster on boilerplate and structure — while taking responsibility for understanding, testing,
and fixing the result myself.