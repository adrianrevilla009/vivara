# Event catalog: notification

It publishes nothing but audit records: `message.retried`, when an operator sends a
failed message again, and `message.failed-listed` (access), when one looks at the list.

| Listens to | Group | Why |
| --- | --- | --- |
| `BookingChanged` on `vivara.booking.booking.v1` | `notification-bookings` | Confirmations, promotions, cancelled classes and reminders |
| `AppointmentChanged` on `vivara.video-sessions.appointment.v1` | `notification-appointments` | New and cancelled appointments, and reminders for both people |
| `MessagesWaiting` on `vivara.chat.conversation.v1` | `notification-conversations` | Somebody has unread messages in the chat |
| `MembershipChanged` on `vivara.tenant.membership.v1` | `notification-members` | Forgets the contact of who leaves |

A change of a booking or an appointment that this service does not know yet calls for no message.

To forget a person, it reads `ErasureRequested` on `vivara.privacy.erasure.v1` (group `notification-erasure`) and answers with `PersonErased` on
`vivara.privacy.answer.v1` ([ADR 0017](../../../docs/adr/0017-export-and-erasure.md)).
