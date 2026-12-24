# Architecture note: notification

```mermaid
flowchart LR
  bookings[[vivara.booking.booking.v1]] --> listener[BookingListener] --> plan[PlanMessages] --> db[(message)]
  appointments[[vivara.video-sessions.appointment.v1]] --> appointed[AppointmentListener] --> plan
  conversations[[vivara.chat.conversation.v1]] --> conversed[ConversationListener] --> plan
  web[web app] -->|PUT /v1/me/contact, own token| keep[KeepContacts] --> contact[(contact, subscription)]
  clock((every 5 s)) --> send[SendMessages] -->|claim, send, note| db
  send --> smtp[mail server]
  send --> push[push service of the browser]
  operator -->|/v1/root/failed-messages| operate[OperateMessages] --> db
```

- **A message is a row** with its due time. A reminder is simply a message that is due later.
- **Claim, send, note.** An instance takes a message for five minutes, sends it outside
  any transaction and notes what came of it. A crash in between sends it again: at
  least once, never lost.
- **Five attempts** with pauses of 1, 10, 45 and 150 minutes; then `FAILED`, which is the dead
  letter. No attempt is made when the class has begun (a cancelled class: a day later).
- **An appointment concerns two people**, and whoever changed it themselves is not told.
- **Messages of the chat** are announced with who wrote, never with what, and are not sent any more after a day.
- **Preferences are asked when a message leaves**, so a change holds for what is planned already.
- **The revision of a booking or an appointment** tells repeated and old events apart; no inbox table is needed.
- **Texts** live in `Wording`, in Spanish and English. Times are those of the place of the class.
- **One turn per channel**: a mail server that hangs does not hold back web push.

## Threats

| Threat | Answer |
| --- | --- |
| Messages sent to somebody else's address | The address is the verified email of the person's own token; the request cannot name one |
| A browser address that points into the cluster | Only the push services of known browsers, HTTPS, no redirects; checked when stored and when used |
| Push services read what people do | Every message is encrypted for the browser (RFC 8291) |
| Staff or operators read addresses | No endpoint returns one; operators see tenant, kind and reason only |
| Two people share a computer | A browser belongs to the last who subscribed in the tenant; the web app unsubscribes at sign-out |
| Somebody who left is known again through a token that still works | The newest word of the tenant service about a person is kept and asked |
| Addresses in logs | `EmailAddress` and `Subscription` never print themselves; errors keep their kind only; calls to push services are not traced |
| Header injection through names of classes | The mail library encodes headers; addresses with line breaks are refused |
| Old messages tell where somebody was | Deleted 30 days after the class; contacts go when the person leaves the tenant |
| Contacts of another tenant | Row-level security; the policy across tenants covers messages only, for reading |
