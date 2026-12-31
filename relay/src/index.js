import { DurableObject } from 'cloudflare:workers';

// Kudari's convoy relay: passes locked messages between the phones of one convoy. It can't read them,
// writes no logs, and forgets a convoy when it ends. README.md describes the messages.

const HOUR = 3_600_000;
const LIFETIME = 12 * HOUR;
/** A convoy with nobody connected ends this long after the last phone left. */
const EMPTY = 2 * HOUR;

const MAX_CARS = 10;
/** Phones that connected but were not let in yet. */
const MAX_WAITING = 5;
/** Slots are never used twice in one convoy, so an old message can't pass for someone else's. */
const MAX_SLOTS = 64;
const MAX_BYTES = 1024;

/** Messages a phone may send at once, and then per second. Phones send one every 5 seconds. */
const BURST = 30;
const PER_SECOND = 2;

const HOST = 0;

/** What phones send: one byte, then the content. */
const Send = { SHARE: 0x01, TO: 0x02, DOOR: 0x03, ADMIT: 0x04, REMOVE: 0x05, END: 0x06, LEAVE: 0x07 };
/** What phones receive. */
const Receive = { SHARE: 0x81, DIRECT: 0x82, GONE: 0x83, HELLO: 0x84, ADMITTED: 0x85 };
/** Why the relay closed a connection. A phone tries again after any other code. */
const Close = { ENDED: 4001, REMOVED: 4002, REPLACED: 4003, BAD_MESSAGE: 4004, TOO_FAST: 4005 };

const refuse = (status, text) => new Response(text, { status });

export default {
  async fetch(request, env) {
    const { pathname } = new URL(request.url);
    const room = /^\/v1\/convoy\/([0-9a-f]{32})$/.exec(pathname)?.[1];
    if (!room) return refuse(404, 'Not found');
    if (request.headers.get('Upgrade')?.toLowerCase() !== 'websocket') return refuse(426, 'WebSocket only');
    if (!/^(create|host|guest) [0-9a-f]{32}$/.test(request.headers.get('Kudari-Convoy') ?? '')) {
      return refuse(400, 'Bad request');
    }
    return env.CONVOY.get(env.CONVOY.idFromName(room)).fetch(request);
  },
};

export class Convoy extends DurableObject {
  constructor(ctx, env) {
    super(ctx, env);
    this.sql = ctx.storage.sql;
    // Answered without waking the convoy up, so it costs nothing.
    ctx.setWebSocketAutoResponse(new WebSocketRequestResponsePair('ping', 'pong'));
  }

  async fetch(request) {
    const [role, token] = request.headers.get('Kudari-Convoy').split(' ');
    this.sql.exec('CREATE TABLE IF NOT EXISTS room (ends INTEGER, door INTEGER, next INTEGER)');
    this.sql.exec(
      'CREATE TABLE IF NOT EXISTS car (slot INTEGER PRIMARY KEY, token TEXT, admitted INTEGER, last BLOB, at INTEGER)',
    );
    let room = this.room();
    if (room && room.ends <= Date.now()) {
      await this.end();
      return refuse(404, 'No such convoy');
    }

    if (!room) {
      if (role !== 'create') {
        await this.ctx.storage.deleteAll();
        return refuse(404, 'No such convoy');
      }
      this.sql.exec('INSERT INTO room VALUES (?, 0, 1)', Date.now() + LIFETIME);
      this.sql.exec('INSERT INTO car VALUES (?, ?, 1, NULL, 0)', HOST, token);
      room = this.room();
    }

    let car = this.sql.exec('SELECT * FROM car WHERE token = ?', token).toArray()[0];
    // A phone that lost its answer to "create" may ask again.
    if (car && (car.slot === HOST) !== (role !== 'guest')) car = undefined;
    if (!car) {
      if (role !== 'guest' || !room.door) return refuse(403, 'Joining is closed');
      const cars = this.sql.exec('SELECT admitted FROM car').toArray();
      const waiting = cars.filter((c) => !c.admitted).length;
      if (cars.length - waiting >= MAX_CARS || waiting >= MAX_WAITING || room.next >= MAX_SLOTS) {
        return refuse(409, 'Convoy is full');
      }
      car = { slot: room.next, admitted: 0, last: null, at: 0 };
      this.sql.exec('INSERT INTO car VALUES (?, ?, 0, NULL, 0)', car.slot, token);
      this.sql.exec('UPDATE room SET next = next + 1');
    }

    // The same phone coming back before its old connection was noticed to be dead.
    let { last, at } = car;
    for (const old of this.sockets(car.slot)) {
      const known = old.deserializeAttachment();
      if (known.last) ({ last, at } = known);
      old.serializeAttachment({ ...known, over: true });
      old.close(Close.REPLACED, 'Replaced');
    }

    const [client, server] = Object.values(new WebSocketPair());
    this.ctx.acceptWebSocket(server);
    server.serializeAttachment({
      slot: car.slot,
      admitted: !!car.admitted,
      last: last ? new Uint8Array(last) : null,
      at,
      tokens: BURST,
      filled: Date.now(),
    });
    await this.ctx.storage.setAlarm(room.ends);
    this.hello(server, room);
    if (car.admitted) this.catchUp(server);
    return new Response(null, { status: 101, webSocket: client });
  }

  async webSocketMessage(ws, message) {
    const me = ws.deserializeAttachment();
    if (me.over) return;

    const now = Date.now();
    me.tokens = Math.min(BURST, me.tokens + ((now - me.filled) / 1000) * PER_SECOND);
    me.filled = now;
    if (me.tokens < 1) return ws.close(Close.TOO_FAST, 'Too fast');
    me.tokens -= 1;

    if (typeof message === 'string' || message.byteLength < 1 || message.byteLength > MAX_BYTES) {
      return ws.close(Close.BAD_MESSAGE, 'Bad message');
    }
    const bytes = new Uint8Array(message);
    const [kind, first] = bytes;
    const host = me.slot === HOST;

    if (kind === Send.SHARE) {
      // Not let in yet: dropped, not punished, because the phone may not know that it isn't.
      if (me.admitted) {
        me.last = bytes.slice(1);
        me.at = now;
        this.toCars(share(me.slot, 0, me.last), me.slot);
      }
    } else if (kind === Send.TO && bytes.length > 2 && (host ? first !== HOST : first === HOST)) {
      this.toSlot(first, frame(Receive.DIRECT, me.slot, bytes.slice(2)));
    } else if (kind === Send.LEAVE && !host) {
      ws.serializeAttachment(me);
      this.drop(me.slot, false);
      return;
    } else if (kind === Send.DOOR && host && bytes.length === 2 && first <= 1) {
      this.sql.exec('UPDATE room SET door = ?', first);
      // Closing it also turns away anyone who was still waiting.
      if (!first) {
        for (const { slot } of this.sql.exec('SELECT slot FROM car WHERE admitted = 0').toArray()) this.drop(slot, true);
      }
    } else if (kind === Send.ADMIT && host && bytes.length === 2) {
      this.admit(first);
    } else if (kind === Send.REMOVE && host && bytes.length === 2 && first !== HOST) {
      this.drop(first, true);
    } else if (kind === Send.END && host) {
      await this.end();
      return;
    } else {
      return ws.close(Close.BAD_MESSAGE, 'Bad message');
    }
    ws.serializeAttachment(me);
  }

  async webSocketClose(ws, code) {
    try {
      ws.close(code === 1005 || code === 1006 ? 1000 : code);
    } catch {
      // Already closed.
    }
    await this.lost(ws);
  }

  async webSocketError(ws) {
    await this.lost(ws);
  }

  /** 12 hours are over, or nobody came back. */
  async alarm() {
    const room = this.room();
    if (room && Date.now() < room.ends && this.sockets().length > 0) {
      await this.ctx.storage.setAlarm(room.ends);
    } else {
      await this.end();
    }
  }

  /** Keeps the newest place of a phone that lost its signal, for the others and for when it is back. */
  async lost(ws) {
    const me = ws.deserializeAttachment();
    if (me.over) return;
    ws.serializeAttachment({ ...me, over: true });
    const room = this.room();
    if (!room) return;
    if (me.last) this.sql.exec('UPDATE car SET last = ?, at = ? WHERE slot = ?', me.last, me.at, me.slot);
    if (this.sockets().length === 0) await this.ctx.storage.setAlarm(Math.min(room.ends, Date.now() + EMPTY));
  }

  admit(slot) {
    const cars = this.sql.exec('SELECT slot, admitted FROM car').toArray();
    const car = cars.find((c) => c.slot === slot);
    if (!car || car.admitted || cars.filter((c) => c.admitted).length >= MAX_CARS) return;
    this.sql.exec('UPDATE car SET admitted = 1 WHERE slot = ?', slot);
    // Everyone is told, so nobody can watch without being on the list.
    this.toCars(Uint8Array.of(Receive.ADMITTED, slot));
    for (const ws of this.sockets(slot)) {
      ws.serializeAttachment({ ...ws.deserializeAttachment(), admitted: true });
      this.hello(ws, this.room());
      this.catchUp(ws);
    }
  }

  /** Takes a car out for good. Its token stops working. */
  drop(slot, removed) {
    const car = this.sql.exec('SELECT admitted FROM car WHERE slot = ?', slot).toArray()[0];
    if (!car) return;
    this.sql.exec('DELETE FROM car WHERE slot = ?', slot);
    for (const ws of this.sockets(slot)) {
      ws.serializeAttachment({ slot, over: true });
      if (removed) ws.close(Close.REMOVED, 'Removed');
      else ws.close(1000, 'Left');
    }
    if (car.admitted) this.toCars(Uint8Array.of(Receive.GONE, slot, removed ? 1 : 0));
  }

  async end() {
    for (const ws of this.sockets()) {
      ws.serializeAttachment({ over: true });
      ws.close(Close.ENDED, 'Ended');
    }
    await this.ctx.storage.deleteAlarm();
    await this.ctx.storage.deleteAll();
  }

  room() {
    const known = this.sql.exec("SELECT 1 FROM sqlite_master WHERE name = 'room'").toArray().length > 0;
    return known ? this.sql.exec('SELECT * FROM room').toArray()[0] : undefined;
  }

  /** The live connections, of everyone or of one car. */
  sockets(slot) {
    return this.ctx.getWebSockets().filter((ws) => {
      const at = ws.deserializeAttachment();
      return at && !at.over && (slot === undefined || at.slot === slot);
    });
  }

  /** The phone's own slot, whether it was let in, the seconds left, and which slots are in the convoy. */
  hello(ws, room) {
    const me = ws.deserializeAttachment();
    const out = new DataView(new ArrayBuffer(15));
    out.setUint8(0, Receive.HELLO);
    out.setUint8(1, me.slot);
    out.setUint8(2, me.admitted ? 1 : 0);
    out.setUint32(3, Math.max(0, Math.round((room.ends - Date.now()) / 1000)));
    let cars = 0n;
    if (me.admitted) {
      for (const { slot } of this.sql.exec('SELECT slot FROM car WHERE admitted = 1')) cars |= 1n << BigInt(slot);
    }
    out.setBigUint64(7, cars);
    send(ws, out.buffer);
  }

  /** Where everyone else was last, with how long ago that was. */
  catchUp(ws) {
    const { slot: mine } = ws.deserializeAttachment();
    const now = Date.now();
    for (const car of this.sql.exec('SELECT slot, last, at FROM car WHERE admitted = 1 AND slot != ?', mine).toArray()) {
      const live = this.sockets(car.slot)[0]?.deserializeAttachment();
      const { last, at } = live?.last ? live : car;
      if (last) send(ws, share(car.slot, now - at, new Uint8Array(last)));
    }
  }

  toCars(bytes, except) {
    for (const ws of this.sockets()) {
      const to = ws.deserializeAttachment();
      if (to.admitted && to.slot !== except) send(ws, bytes);
    }
  }

  toSlot(slot, bytes) {
    for (const ws of this.sockets(slot)) send(ws, bytes);
  }
}

function frame(kind, slot, content) {
  const out = new Uint8Array(2 + content.length);
  out.set([kind, slot]);
  out.set(content, 2);
  return out;
}

/** A car's newest message, and how many seconds the relay has held it. */
function share(slot, heldMs, content) {
  const out = new Uint8Array(6 + content.length);
  out.set([Receive.SHARE, slot]);
  new DataView(out.buffer).setUint32(2, Math.max(0, Math.round(heldMs / 1000)));
  out.set(content, 6);
  return out;
}

function send(ws, bytes) {
  try {
    ws.send(bytes);
  } catch {
    // It is closing; the phone will come back and catch up.
  }
}
