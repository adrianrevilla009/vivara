# Step: a preview in a free codespace

Goal: the owner tries Vivara from a phone, without a computer, a credit card or anything public.

In scope: a profile that fits 16 GB, one address for app and sign-in, a start page, a demo centre, a test in CI, a runbook.
Out of scope: a server that is always on, sound and picture of video sessions, observability, backups, real foods, real users.

Acceptance criteria:
1. Opening a codespace is enough: nobody types a command.
2. The app, sign-in and payment pages work at the one private address of a forwarded port; the browser asks no other.
3. The demo account is the administrator of a centre from the start.
4. After a pause everything is there again, with its data (mails excepted).
5. No port is public, and nothing listens beyond the loopback interface.
6. A local cluster (`task cluster:up`) works as before.

Contracts touched: none.

Tests to write: `tools/tests/preview.bats`; `web/e2e-preview` at phone size against the dev container in the `preview` workflow.

Operational: [runbook](../../runbooks/preview.md).

Risks and ADRs needed: [ADR 0021](../../adr/0021-preview-in-a-codespace.md). A real codespace can differ from the dev container in CI.

Kotlin concepts introduced (for learning): none.
