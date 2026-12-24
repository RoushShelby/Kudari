import { startRelay } from './start.js';

const relay = startRelay(Number(process.env.PORT ?? 8787));
console.log(`Relay running at ${await relay.ready}`);
