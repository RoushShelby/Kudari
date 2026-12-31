# Convoy relay

A small server that passes messages between the phones of one convoy, so that friends see each other on the map. It is written for Cloudflare Workers with Durable Objects and is **not running anywhere yet**.

- It can't read the messages. The phones lock them with a key that the relay never gets (see [docs/convoy-format.md](../docs/convoy-format.md)).
- It keeps only the newest message of each car, and forgets everything when the convoy ends: when the host ends it, 2 hours after the last phone disconnected, or after 12 hours.
- It writes no logs. Cloudflare can still see internet addresses, message sizes and times.
- It is meant to fit Cloudflare's free plan. Phones send one message every 5 seconds, 20 of which count as one request.

## Testing

Needs Node 22.19 or newer. Nothing is put online and no account is needed.

```
npm ci
npm test
```

`npm run local` runs it on this computer at `http://127.0.0.1:8787`. With `KUDARI_RELAY` set to that address, the app's `ConvoyRealRelayTest` drives three simulated cars through it.

## Connecting

A WebSocket to `/v1/convoy/<room>`, with the header `Kudari-Convoy: <role> <token>`. The room and the token are 16 random bytes as 32 lowercase hex digits. The role is `create` for the host's first connection, `host` when it comes back, and `guest` for everyone else. The token is made up by the phone and is how the relay knows it again.

| Refused with | Meaning |
|---|---|
| 400, 426 | Not a request this relay understands |
| 403 | Joining is closed, or this phone was removed |
| 404 | No such convoy, or it is over |
| 409 | Full: 10 cars, or 5 phones already waiting |
| 429 | Expected from Cloudflare when the daily limit is used up |

## Messages

Binary, at most 1024 bytes: one byte for the kind, then the content. Each car has a slot number. The host is 0, and a number is never used twice in one convoy. Numbers are big-endian.

| Phone sends | Content | |
|---|---|---|
| `01` share | locked message | To every other car. Ignored until the phone is let in. |
| `02` to | slot, message | The host to anyone, guests only to the host. |
| `03` door | 1 open, 0 closed | Host. Closing it also turns away phones that are waiting. |
| `04` admit | slot | Host |
| `05` remove | slot | Host |
| `06` end | | Host |
| `07` leave | | Guests |

| Phone receives | Content |
|---|---|
| `81` share | slot, seconds the relay has held it (4 bytes), locked message |
| `82` direct | slot, message |
| `83` gone | slot, 1 when removed and 0 when it left |
| `84` hello | own slot, 1 when let in, seconds until the convoy ends (4 bytes), the slots in it as bits (8 bytes) |
| `85` admitted | slot |

Hello comes first on every connection, and again when the phone is let in. A phone that was let in then gets the newest message of every other car.

Closing codes: 1000 left, 4001 ended, 4002 removed, 4003 replaced by a newer connection of the same phone, 4004 bad message, 4005 too many messages (more than 30 at once or 2 a second). The text `ping` is answered with `pong` for free, and so are WebSocket pings.
