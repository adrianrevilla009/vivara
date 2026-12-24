# Contracts

The single source of truth for what crosses a service boundary. A change to an
API or event starts here.

- `openapi/<service>/v<n>.yaml`: the HTTP API. The service's build fails when
  its operations differ from the document.
- `events/<service>/<event>/v<n>/<revision>.avsc`: every revision of an event's
  Avro schema. Never edit a published revision: add the next number. A revision
  must be able to read its predecessor (checked when the service starts and in
  its tests); a breaking change is a new `v<n>` and a new topic.

An operation with `x-api-key: true` is part of the public API: programs of a tenant may call it with a key (ADR 0018). Changing it
breaks tools that we do not know, so only add to it. `webhooks:` in the contract of `integration` describes what those tools hear.

`events/privacy/` belongs to `platform-privacy`: every service that holds personal data reads the wish to be forgotten and
answers it, and offers `GET /v1/me/data`. A new service does the same.

`events/audit/` is written by services through `platform-audit` (today `tenant`, `food-catalog`, `data-loader`, `nutrition`, `query-service`, `booking`, `notification`, `billing`, `video-sessions`, `chat`, `training` and `integration`) and read by
the audit service only.
