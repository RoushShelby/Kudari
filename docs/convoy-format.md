# Convoy format

How phones in a convoy lock their messages. **Draft:** nothing uses it in the released app, and the QR kind number has to be agreed with the iPhone app. The code is in `app/src/main/java/com/kudari/app/data/convoy`, and the relay's own messages are in [relay/README.md](../relay/README.md).

Numbers are big-endian. `+` puts bytes one after another, and quoted text is ASCII. *Seal* is AES-256-GCM: a random 12-byte nonce, the locked content, then the 16-byte tag. All parts are built into Android 7 and newer, and into Apple's CryptoKit.

## The QR code

`KUDARI:` and Base45 text, like friend cards. The bytes:

| Bytes | Content |
|---|---|
| 1 | Format, 1 |
| 1 | Kind, **5 (provisional)**. 4 is for friend crews. |
| 16 | Room, random |
| 16 | Secret, random, new each time joining opens |
| 65 | The host's P-256 public key: 4, x, y. New each time joining opens |

There is no key to the convoy in it. When joining closes, the host's phone forgets the secret and the private key, and a photo of the code is worth nothing.

## Joining

1. The guest makes a P-256 key pair and works out the shared secret with the host's key (ECDH, the x coordinate).
2. Both sides derive two keys with HKDF-SHA256: input the shared secret, salt the QR code's secret, info `"kudari convoy to host"` or `"kudari convoy to guest"` + room + host key + guest key, 32 bytes out.
3. The guest sends the host: `01 01` + guest key + seal(to host, context `01`, its fields with name and car only).
4. If that opens, the host answers: `01 02` + seal(to guest, context `02`, key number (2 bytes) + convoy key (32 bytes)). Then it lets the guest in. If not, it removes the guest.

A guest that gets no answer asks again every 5 seconds. The same message asks for the newest key after a dead zone. A guest only takes a key with a higher number than the one it has.

The host makes a new convoy key, numbered one higher, whenever a car leaves or is removed, and hands it to everyone who is left.

## What cars share

`01` + key number (2 bytes) + seal(convoy key, context, content)

- **Context:** `"kudari convoy car"` + `01` + key number (2 bytes) + room + the sender's slot (1 byte).
- **Content:** order (8 bytes) + fields. The order goes up with every message, and starts from the time in milliseconds. Receivers ignore a message that isn't newer than the last one from that slot.

Every message holds everything, so only the newest matters. A field is a tag (1 byte), a length (2 bytes) and a value. Skip unknown tags.

| Tag | Field | Value |
|---|---|---|
| 1 | Name | UTF-8, at most 24 characters |
| 2 | Garage preset | UTF-8, at most 32 |
| 3 | Place | latitude and longitude in 1/100000 degree (4 bytes each, signed), heading in degrees (2 bytes, 65535 for unknown) |
| 4 | Parked | empty |
| 5 | Needs a stop | empty |
| 6 | Destination | latitude and longitude as above, then a name of at most 40 characters |
| 7 | Regroup here | same as 6 |

6 and 7 count only from slot 0, the host. There is no speed, on purpose.

Send every 5 seconds, every 30 when parked, and at once when anything but the place changes. Show a car as lost after 30 seconds of silence, or 90 when it was parked.

## Test values

HKDF: test case 1 of RFC 5869, first 32 bytes.

Fields of name `Kai`, preset `sedan-blue`, place 35.46661, -83.91923 heading 270, needs a stop, destination `Overlook` at 35.6, -83.9:

```
0100034b616902000a736564616e2d626c756503000a00361e25ff7ff30d010e05000006001000365240ff7ffa904f7665726c6f6f6b
```

## What it doesn't protect against

- Someone who scans the code while joining is open gets in. They show up on everyone's list, and the host can remove them.
- Everyone in a convoy has the same key. Pretending to be another car would also take a dishonest relay, because the relay stamps each message with its sender's slot.
- The relay's operator can see internet addresses, message sizes and times, and could hold messages back.
- A friend can take a screenshot.
