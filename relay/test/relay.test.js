import assert from 'node:assert/strict';
import { randomBytes } from 'node:crypto';
import { after, before, test } from 'node:test';
import WebSocket from 'ws';
import { startRelay } from './start.js';

const hex = () => randomBytes(16).toString('hex');
let relay;
let base;
before(async () => {
  relay = startRelay();
  base = (await relay.ready).href.replace('http', 'ws');
});
after(() => relay.dispose());

/** One phone. [next] waits for the next message of a kind and skips the others. */
class Phone {
  static async open(room, role, token = hex()) {
    const phone = new Phone();
    phone.token = token;
    phone.inbox = [];
    phone.ws = new WebSocket(`${base}v1/convoy/${room}`, { headers: { 'Kudari-Convoy': `${role} ${token}` } });
    phone.closed = new Promise((done) => phone.ws.on('close', done));
    phone.ws.on('message', (data) => {
      phone.inbox.push(data);
      phone.wake?.();
    });
    await new Promise((done, fail) => {
      phone.ws.on('open', done);
      phone.ws.on('unexpected-response', (_, response) => fail(new Error(String(response.statusCode))));
      phone.ws.on('error', fail);
    });
    phone.hello = await phone.next(0x84);
    phone.slot = phone.hello[1];
    return phone;
  }
  send(...bytes) {
    this.ws.send(Buffer.concat(bytes.map((b) => (typeof b === 'number' ? Buffer.of(b) : Buffer.from(b)))));
  }
  async next(kind) {
    const until = Date.now() + 3000;
    for (;;) {
      const i = this.inbox.findIndex((m) => m[0] === kind);
      if (i >= 0) return this.inbox.splice(i, 1)[0];
      if (Date.now() > until) throw new Error(`no message of kind ${kind}`);
      await new Promise((done) => {
        this.wake = done;
        setTimeout(done, 100);
      });
    }
  }
  async quiet(kind, ms = 200) {
    await new Promise((done) => setTimeout(done, ms));
    assert.equal(this.inbox.some((m) => m[0] === kind), false, `unexpected message of kind ${kind}`);
  }
}

const refused = (promise, status) => assert.rejects(promise, { message: String(status) });

async function convoy(guests) {
  const room = hex();
  const host = await Phone.open(room, 'create');
  host.send(0x03, 1);
  const cars = [];
  for (let i = 0; i < guests; i++) {
    const car = await joining(room);
    host.send(0x04, car.slot);
    await car.next(0x84);
    await host.next(0x85);
    cars.push(car);
  }
  return { room, host, cars };
}

/** The door may still be opening. */
async function joining(room, token) {
  for (let i = 0; ; i++) {
    try {
      return await Phone.open(room, 'guest', token);
    } catch (e) {
      if (e.message !== '403' || i > 20) throw e;
      await new Promise((done) => setTimeout(done, 25));
    }
  }
}

test('passes places to everyone but the sender', async () => {
  const { host, cars: [a, b] } = await convoy(2);
  a.send(0x01, 'here');
  for (const other of [host, b]) {
    const m = await other.next(0x81);
    assert.equal(m[1], a.slot);
    assert.equal(m.subarray(6).toString(), 'here');
  }
  await a.quiet(0x81);
});

test('a phone that was not let in sees and says nothing', async () => {
  const { room, host, cars: [a] } = await convoy(1);
  const stranger = await joining(room);
  assert.equal(stranger.hello[2], 0);
  assert.equal(stranger.hello.readBigUInt64BE(7), 0n);
  host.send(0x01, 'secret');
  await a.next(0x81);
  stranger.send(0x01, 'fake');
  await stranger.quiet(0x81);
  await a.quiet(0x81);
  // But it can knock.
  stranger.send(0x02, 0, 'let me in');
  assert.equal((await host.next(0x82)).subarray(2).toString(), 'let me in');
});

test('everyone hears about a new car, and it catches up', async () => {
  const { room, host, cars: [a] } = await convoy(1);
  host.send(0x01, 'host place');
  await a.next(0x81);
  const b = await joining(room);
  host.send(0x04, b.slot);
  assert.equal((await a.next(0x85))[1], b.slot);
  const hello = await b.next(0x84);
  assert.equal(hello[2], 1);
  assert.equal(hello.readBigUInt64BE(7), 0b111n);
  assert.equal((await b.next(0x81)).subarray(6).toString(), 'host place');
});

test('joining is refused while the door is closed, but coming back is not', async () => {
  const { room, host, cars: [a] } = await convoy(1);
  const waiting = await joining(room);
  host.send(0x03, 0);
  assert.equal(await waiting.closed, 4002);
  await refused(Phone.open(room, 'guest'), 403);
  a.ws.terminate();
  const back = await Phone.open(room, 'guest', a.token);
  assert.equal(back.slot, a.slot);
  assert.equal(back.hello[2], 1);
});

test('a lost phone keeps its last place, with its age', async () => {
  const { room, host, cars: [a, b] } = await convoy(2);
  a.send(0x01, 'last seen');
  await host.next(0x81);
  a.ws.terminate();
  b.ws.terminate();
  await new Promise((done) => setTimeout(done, 1600));
  const back = await Phone.open(room, 'guest', b.token);
  const m = await back.next(0x81);
  assert.equal(m.subarray(6).toString(), 'last seen');
  assert.ok(m.readUInt32BE(2) >= 1);
});

test('a removed car is out for good', async () => {
  const { room, host, cars: [a, b] } = await convoy(2);
  host.send(0x03, 0);
  host.send(0x05, a.slot);
  assert.equal(await a.closed, 4002);
  assert.deepEqual([...(await b.next(0x83))], [0x83, a.slot, 1]);
  await refused(Phone.open(room, 'guest', a.token), 403);
});

test('leaving takes the last place away', async () => {
  const { room, host, cars: [a, b] } = await convoy(2);
  a.send(0x01, 'here');
  await b.next(0x81);
  a.send(0x07);
  assert.deepEqual([...(await b.next(0x83))], [0x83, a.slot, 0]);
  await host.next(0x83);
  b.ws.terminate();
  const back = await Phone.open(room, 'guest', b.token);
  assert.equal(back.hello.readBigUInt64BE(7), 0b101n);
  await back.quiet(0x81);
});

test('ending it closes everyone and forgets the convoy', async () => {
  const { room, host, cars: [a] } = await convoy(1);
  host.send(0x06);
  assert.equal(await a.closed, 4001);
  assert.equal(await host.closed, 4001);
  await refused(Phone.open(room, 'guest', a.token), 404);
  await refused(Phone.open(room, 'host', host.token), 404);
});

test('only the host can use the host messages', async () => {
  for (const message of [[0x03, 1], [0x04, 1], [0x05, 0], [0x06], [0x02, 2, 9]]) {
    const { host, cars: [a] } = await convoy(1);
    a.send(...message);
    assert.equal(await a.closed, 4004);
    host.ws.terminate();
  }
});

test('nobody can take over a convoy', async () => {
  const { room, cars: [a] } = await convoy(1);
  await refused(Phone.open(room, 'create'), 403);
  await refused(Phone.open(room, 'host'), 403);
  await refused(Phone.open(room, 'host', a.token), 403);
});

test('ten cars fit, an eleventh does not', async () => {
  const { room } = await convoy(9);
  await refused(joining(room), 409);
});

test('a phone that floods or sends too much is cut off', async () => {
  const { cars: [a, b] } = await convoy(2);
  for (let i = 0; i < 60; i++) a.send(0x01, 'x');
  assert.equal(await a.closed, 4005);
  b.send(0x01, Buffer.alloc(1024));
  assert.equal(await b.closed, 4004);
});

test('a second connection of the same phone replaces the first', async () => {
  const { room, host, cars: [a] } = await convoy(1);
  a.send(0x01, 'before');
  await host.next(0x81);
  const again = await Phone.open(room, 'guest', a.token);
  assert.equal(await a.closed, 4003);
  again.send(0x01, 'after');
  assert.equal((await host.next(0x81)).subarray(6).toString(), 'after');
  await host.quiet(0x81);
});

test('anything else is turned away', async () => {
  await refused(Phone.open('nope', 'create'), 404);
  await refused(Phone.open(hex(), 'boss'), 400);
  await refused(Phone.open(hex(), 'guest'), 404);
});
