# Event catalog: reference

| Event | Topic | Key | Schema | Consumers |
| --- | --- | --- | --- | --- |
| `ItemRegistered` | `vivara.reference.item.v1` | item id | [`item-registered/v1`](../../../contracts/events/reference/item-registered/v1/) | `reference-item-view` (this service) |

Headers: `id` (event id), `tenant_id`, `type`, `traceparent`. The payload is Avro in
single-object encoding. Delivery is at least once and ordered per key; failed
messages go to `vivara.reference.item.v1-dlt`.
