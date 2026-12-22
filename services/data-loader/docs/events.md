# Event catalog: data-loader

| Event | Topic | Key | Schema | Consumers |
| --- | --- | --- | --- | --- |
| `FoodsLoaded` | `vivara.data-loader.foods.v1` | event id | [`foods-loaded/v1`](../../../contracts/events/data-loader/foods-loaded/v1/) | `food-catalog-import` (food-catalog) |

One event holds up to 100 foods of one source. Batches need no order: for one food
the newest `loadedAt` counts. Starts of loads go to the audit log as `load.started`.

Headers: `id` (event id), `tenant_id`, `type`, `traceparent`. The payload is Avro in
single-object encoding. Delivery is at least once.
