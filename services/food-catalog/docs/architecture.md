# Architecture note: food-catalog

```mermaid
flowchart LR
  person -->|GET /v1/foods, /v1/barcodes| api[FoodController] --> find[FindFoods]
  person -->|POST, DELETE /v1/foods| api --> manage[ManageOwnFoods]
  find --> global[(global_food)] & own[(own_food)]
  loader[[vivara.data-loader.foods.v1]] --> listener[FoodsLoadedListener] --> import[ImportFoods] --> global
  manage -->|one transaction| own & outbox[(outbox: audit entry when shared)]
```

- **Two tables**: `global_food` is readable by all and written by the platform
  only; `own_food` belongs to a person, or to their tenant when shared. They are
  apart because PostgreSQL does not use a search index below a row-level security
  policy that has to look at the row first.
- **Search** asks for the exact name and for names that begin like the text. Only if
  those are too few, it adds foods with all the words in any form (Spanish, English or
  as typed). The first kind ranks higher anyway, and the foods of a common word lie all
  over the table: reading them made the search miss its budget of 200 ms. Each way
  stops at a fixed number of candidates, and the exact name is never lost. Only if nothing is found, names that are spelled alike.
- **Ranking** needs no scores: exact name, beginning, foods without a brand, short
  names. The same name of the same brand is shown once.
- **Barcodes** are kept with 14 digits, so EAN-8, UPC-A and EAN-13 compare equal.

## Threats

| Threat | Answer |
| --- | --- |
| Reading or removing another's foods | Tenant and person only from the validated token; row-level security on both; a foreign id is a 404 |
| Changing foods everybody uses | No API for it; the policies accept writes for the platform tenant only; Kafka accepts Vivara namespaces only |
| Putting foods in front of a whole tenant | Permission `foods:manage`, and an audit entry |
| Costly searches | At most 8 words and 100 characters, 50 results, bounded candidates |
| Filling the catalog | At most 1000 own foods per person and tenant |
| Numbers that fill the memory when written out (`1e-999999999`) | Digits are counted before anything is calculated |
| Text that breaks a query | Words are letters and digits only and travel as parameters |
