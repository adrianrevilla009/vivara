# Contracts

The single source of truth for what crosses a service boundary. A change to an
API or event starts here.

- `openapi/<service>/v<n>.yaml`: the HTTP API. The service's build fails when
  its operations differ from the document.
- `events/<service>/<event>/v<n>/<revision>.avsc`: every revision of an event's
  Avro schema. Never edit a published revision: add the next number. A revision
  must be able to read its predecessor (checked when the service starts and in
  its tests); a breaking change is a new `v<n>` and a new topic.

`events/audit/` is written by services through `platform-audit` (today `tenant`, `food-catalog`, `data-loader`, `nutrition`, `query-service`, `booking`, `notification`, `billing`, `video-sessions` and `chat`) and read by
the audit service only.
