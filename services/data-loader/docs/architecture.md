# Architecture note: data-loader

```mermaid
flowchart LR
  operator -->|POST /v1/root/loads| api[LoadController] --> uc[LoadFoods]
  schedule --> uc
  sources[(USDA, Open Food Facts)] -->|file, read as a stream| uc
  uc -->|wrong records| rejected[(rejected)]
  uc -->|good records| staged[(staged_food)]
  staged -->|new or changed, 100 per event| outbox[(outbox)] --> debezium --> topic[[vivara.data-loader.foods.v1]] --> catalog[food-catalog]
```

- **Two parts.** First the whole source goes to the staging table, then each food
  whose content differs from what was sent last goes out. Either part can be
  repeated, so an interrupted load is simply started again.
- **Big files.** A file is downloaded to `/tmp` and read as a stream; the largest
  is about 3 GB unpacked, and memory use stays the same whatever the size.
- **Editions.** USDA lists a product once per label change. The highest edition
  wins, whatever the order of the file.
- **One load per source**, enforced by a unique index. A run shows a sign of life
  every 30 seconds; after two silent minutes the next start gives it up.
- **Tenancy.** Everything here belongs to the platform (tenant id all zeros).

## Threats

| Threat | Answer |
| --- | --- |
| A member starts loads | Only tokens of the operators' realm, checked at the gateway and in the service; no other path is routed |
| A source sends harmful values | Amounts bounded before any arithmetic, ids checked, text cut and freed of control characters, bad records set aside |
| A huge, endless or stalled download | 1.9 GB and one hour per file; `/tmp` is limited to 2 GiB |
| A small file that unpacks into something huge | Read as a stream, at most 8 MiB per record |
| Requests to internal addresses | Addresses come from the configuration, never from a request |
| Nobody knows who loaded what | Each start is in the audit log |
