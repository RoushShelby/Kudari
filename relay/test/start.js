import { convertV4MiniflareOptions, Miniflare } from 'miniflare';
import { fileURLToPath } from 'node:url';

/** Runs the relay on this computer, in the same engine that Cloudflare uses. */
export function startRelay(port = 0) {
  return new Miniflare(convertV4MiniflareOptions({
    port,
    modules: true,
    scriptPath: fileURLToPath(new URL('../src/index.js', import.meta.url)),
    compatibilityDate: '2026-12-01',
    durableObjects: { CONVOY: { className: 'Convoy', useSQLite: true } },
  }));
}
