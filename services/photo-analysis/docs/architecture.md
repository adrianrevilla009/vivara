# Architecture note: photo-analysis

```mermaid
flowchart LR
  person -->|photo or sentence| ask[AskAboutFood] -->|one transaction| db[(analysis, job, photo, usage)]
  db --> read[ReadFood, every second] -->|no transaction| model[(Ollama or Claude)]
  read -->|answer in, photo out| db
  person -->|looks every second| ask
  person -->|confirms| nutrition[[nutrition]]
  person -->|what was right| ask
  identity[[vivara.identity.user.v1]] --> follow[FollowOthers] --> db
  tenant[[vivara.tenant.tenant.v1]] --> follow
  db -->|write-ahead log| debezium --> out[[vivara.photo-analysis.analysis.v1]]
```

- **A question waits in a table**, because a model takes seconds to minutes. One instance asks one question at
  a time. A job is claimed for ten minutes, tried three times, then given up. An outage does not count as a question; a useless answer does, and it is not worth a second try when it was too long.
- **No transaction is open while a model thinks.**
- **The photo is drawn anew** at 768 pixels, so nothing else of the file survives, and it is deleted in the
  transaction that keeps the answer.
- **Guesses never reach the diary by themselves.** The app logs what the person confirmed with the nutrition API;
  this service does not know the diary.
- **The same question gets the same answer** as long as model and prompt are the same. It costs nothing and does not count.
- **Counting is strict**: the row of the tenant's month is locked, so two at once cannot both take the last question.
- **Money**: a model that costs some is asked only when its highest price still fits into the month's
  budget for all tenants, which is zero unless somebody sets it. Every answer adds what it really cost, also one that is no use; one that was lost on the way adds the highest price.
  While a new version is rolled out two instances work, so the month can end one answer above the budget.

## Threats

| Threat | Answer |
| --- | --- |
| Photos show more than food: people, places, papers | Explained before the choice; metadata removed in the browser and again here; deleted after the answer |
| Staff or other centres see what somebody eats | Row-level security by tenant and person on every table; events and logs hold numbers only |
| Somebody uses up everybody's allowance or money | 30 questions per person and day, a month's number per plan, one budget for the platform |
| Text on a photo or in a sentence gives the model orders | It is data beside the prompt, the answer has a fixed shape, and all it can do is suggest foods to the same person |
| A small file that unpacks into a huge picture | Only with a consent; the size is read before the pixels, at most 4 megapixels, one photo at a time |
| The key of Claude leaks, or costs money by accident | From a secret, never logged; off unless `MODEL_PROVIDER` says so and a budget is set |
| Withdrawn consent | Everything of the person goes, in every tenant; a question that is being asked waits for the same lock, so none survives; old analyses go after 90 days |
