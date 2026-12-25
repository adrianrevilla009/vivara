# Runbook: try Vivara in a free codespace, also from a phone (owner)

It runs in [GitHub Codespaces](https://docs.github.com/en/codespaces) with your GitHub account ([ADR 0021](../adr/0021-preview-in-a-codespace.md)).

## Make sure that it costs nothing

1. Open <https://github.com/settings/billing/payment_information>. Without a payment method GitHub
   [blocks further use](https://docs.github.com/en/billing/concepts/product-billing/github-codespaces) when the free amount is used up, and charges nothing.
2. If there is a payment method, open <https://github.com/settings/billing/budgets> and set a budget of 0 for Codespaces with
   "Stop usage when budget limit is reached".

Free each month: 120 core hours, which is 30 hours on the 4 cores that this needs, and 15 GB of storage.

## Start

1. Open <https://codespaces.new/adrianrevilla009/vivara?quickstart=1> in the browser of the phone, not in the GitHub app, and
   choose **Create codespace**.
2. An editor opens. Its address is `https://<name>.github.dev`. Put `-8080.app` after the name and `/start` at the end, in a new tab:
   `https://<name>-8080.app.github.dev/start`. The terminal of the editor also shows this link.
3. The start page tells how far it is. The first start takes about 15 minutes. When Vivara is ready it has a button to open it, and the password.
4. Sign in as `demo@vivara.localhost`. This account is the administrator of the centre "Vivara Demo".

Until the first minutes are over the address may not answer: reload it. Keep the tab of the editor open. Only what happens there counts
as use, and after 30 minutes without it the codespace pauses. You can choose up to 240 minutes at <https://github.com/settings/codespaces>.

## Pause, go on, throw away

At <https://github.com/codespaces>, in the menu of the codespace: **Stop codespace** when you are done, because running time counts even if you do
nothing. Open it again to go on, which takes about five minutes: accounts
and data are still there, only the mails are gone. **Delete** it when you no longer need it, because its storage counts as
well. GitHub deletes it itself after 30 days without use.

## What is off

Monitoring, backups and the open food databases: food search finds only what you create. Appointments can be made, but a video session has no
sound or picture. Payments, food photos and mails go to stand-ins inside the codespace. Do not write real health data into it.

## When something is wrong

- The page says that it did not start: stop the codespace and open it again. Or type `tools/scripts/preview.sh up` in its terminal.
- The app says that it is offline: the session of GitHub at this address ended. Open the start page again.
- A new version: delete the codespace and create one. A running one keeps what it has.
- **Never make a port public.** The start page shows passwords.
