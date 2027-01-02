// Keeps a verified copy of the published game cores and the latest APK, and serves it to phones on the home network.
// Usage: node mirror.mjs   (reads config.json next to it: port, repo, key)
import { createHash, createPublicKey, verify } from 'node:crypto';
import { createReadStream, createWriteStream } from 'node:fs';
import { mkdir, readdir, readFile, rename, rm, stat, writeFile } from 'node:fs/promises';
import { createSocket } from 'node:dgram';
import { createServer } from 'node:http';
import { join } from 'node:path';
import { Readable } from 'node:stream';
import { pipeline } from 'node:stream/promises';
import { setTimeout as delay } from 'node:timers/promises';
import { fileURLToPath, pathToFileURL } from 'node:url';

const MANIFEST = /^qijian-core-([0-9a-f]{12})\.json$/;
const APK_MANIFEST = 'qijian-update.json';
const FILE = /^(qijian-core-[0-9a-f]{12}\.json|qijian-core-[1-9][0-9]{0,9}\.jar|qijian-update\.json|qijian-[1-9][0-9]{0,9}\.apk)$/;
const TYPES = { json: 'application/json', jar: 'application/java-archive', apk: 'application/vnd.android.package-archive' };
const MAX_JAR = 32 * 1024 * 1024;
const MAX_APK = 256 * 1024 * 1024;
const FINDER_PORT = 8840;

// NTFS can refuse to replace an open file, even one opened for reading by this process.
// Retry only the atomic swap; never unlink the working copy or write into it in place.
async function publishFile(partial, destination) {
  for (let attempt = 0; ; attempt++) {
    try {
      await rename(partial, destination);
      return;
    } catch (error) {
      if (attempt >= 6 || !['EPERM', 'EBUSY', 'EACCES'].includes(error.code)) throw error;
      await delay(40 * 2 ** attempt);
    }
  }
}

function matchesJar(core, bytes) {
  return bytes.length === core.size && createHash('sha256').update(bytes).digest('hex') === core.sha256;
}

export class Mirror {
  #running = new Map();
  #started = -Infinity;
  #etag = null;
  status = { lastSync: null, error: null };
  apkStatus = { lastSync: null, error: null };

  constructor({ dir, repo, key, api = 'https://api.github.com', site = 'https://github.com' }) {
    this.dir = dir;
    this.releases = `${site}/${repo}/releases`;
    this.url = `${api}/repos/${repo}/releases/tags/qijian-core`;
    this.key = createPublicKey({ key: Buffer.from(key, 'hex'), format: 'der', type: 'spki' });
  }

  /** Throws unless the release workflow signed this text for this shell. */
  open(text, host) {
    const { release, signature } = JSON.parse(text);
    // Buffer.from(..., 'hex') silently truncates invalid input, unlike the phone's verifier.
    if (typeof release !== 'string' || typeof signature !== 'string' || !/^(?:[0-9a-fA-F]{2})+$/.test(signature) ||
        !verify('sha256', Buffer.from(release), this.key, Buffer.from(signature, 'hex'))) throw new Error('bad signature');
    const core = JSON.parse(release);
    if (core.schema !== 1 || core.host !== host || !Number.isInteger(core.versionCode) ||
        core.versionCode < 1 || core.versionCode > 2_100_000_000 || !/^[0-9]{1,9}(\.[0-9]{1,9}){2}$/.test(core.versionName) ||
        !Number.isInteger(core.size) || core.size < 1 || core.size > MAX_JAR || !/^[0-9a-f]{64}$/.test(core.sha256)) throw new Error('bad manifest');
    return { ...core, jar: `qijian-core-${core.versionCode}.jar` };
  }

  /** What phones can get right now, by shell. */
  async cores() {
    const found = [];
    for (const name of await readdir(this.dir)) {
      const host = MANIFEST.exec(name)?.[1];
      if (!host) continue;
      try { found.push(this.open(await readFile(join(this.dir, name), 'utf8'), host)); } catch { /* Phones would refuse it too. */ }
    }
    return found;
  }

  /** Nobody signed this text. The phone only installs an APK that is signed like the app it has, so here it only has to be complete. */
  openApk(text) {
    const { schema, tag, versionCode, size, sha256 } = JSON.parse(text);
    if (schema !== 1 || !/^v[0-9]{1,9}(\.[0-9]{1,9}){2}$/.test(tag) || !/^[0-9a-f]{64}$/.test(sha256) ||
      !(Number.isInteger(versionCode) && versionCode > 0) || !(Number.isInteger(size) && size > 0 && size <= MAX_APK)) throw new Error('bad APK manifest');
    return { text, tag, versionCode, size, sha256, file: `qijian-${versionCode}.apk` };
  }

  /** The APK phones can get right now, or null. */
  async apk() {
    try {
      const apk = this.openApk(await readFile(join(this.dir, APK_MANIFEST), 'utf8'));
      return (await stat(join(this.dir, apk.file))).size === apk.size ? apk : null;
    } catch {
      return null;
    }
  }

  /** The APK is large, so it goes its own way and never holds up a game core. */
  sync() {
    this.#started = performance.now();
    return Promise.all([this.#once(this.status, () => this.#syncCores()), this.#once(this.apkStatus, () => this.#syncApk())]);
  }

  /** One sync of each kind at a time; later callers join the one that is running. */
  #once(status, work) {
    if (!this.#running.has(status)) {
      this.#running.set(status, work()
        .then(() => Object.assign(status, { lastSync: new Date().toISOString(), error: null }))
        .catch(error => Object.assign(status, { error: String(error?.message ?? error) }))
        .finally(() => this.#running.delete(status)));
    }
    return this.#running.get(status);
  }

  async #get(url, { headers = {}, timeout = 60_000 } = {}) {
    const signal = AbortSignal.timeout(timeout);
    const request = () => fetch(url, { headers: { 'User-Agent': 'qijian-mirror', ...headers }, signal });
    // One retry for a dropped connection, within the same deadline. Never retry a bad signature.
    const response = await request().catch(async error => {
      if (signal.aborted || !error.cause) throw error;
      await delay(1000, undefined, { signal });
      return request();
    });
    if (!response.ok && response.status !== 304 && response.status !== 404) throw new Error(`${response.status} from ${new URL(url).host}`);
    return response;
  }

  async #store(name, data) {
    const partial = join(this.dir, `${name}.partial`);
    await writeFile(partial, data);
    await publishFile(partial, join(this.dir, name));
  }

  // If the process stopped or Windows kept a manifest locked, the verified JAR may
  // already be in place. Recheck both files before contacting GitHub, even offline.
  async #resumeCores(current) {
    for (const file of await readdir(this.dir)) {
      if (!file.endsWith('.partial')) continue;
      const name = file.slice(0, -'.partial'.length);
      const host = MANIFEST.exec(name)?.[1];
      if (!host) continue;
      const partial = join(this.dir, file);
      let core;
      try {
        core = this.open(await readFile(partial, 'utf8'), host);
        if (core.versionCode <= (current.get(host)?.versionCode ?? 0)) continue;
        const path = join(this.dir, core.jar);
        if ((await stat(path)).size !== core.size || !matchesJar(core, await readFile(path))) continue;
      } catch {
        // An incomplete download cannot supersede the live manifest. Normal sync can repair it.
        continue;
      }
      await publishFile(partial, join(this.dir, name));
      current.set(host, core);
    }
  }

  async #syncCores() {
    await mkdir(this.dir, { recursive: true });
    const current = new Map((await this.cores()).map(core => [core.host, core]));
    await this.#resumeCores(current);
    const listing = await this.#get(this.url, { headers: { Accept: 'application/vnd.github+json', ...(this.#etag && { 'If-None-Match': this.#etag }) } });
    // Nothing changed, or nothing has been published yet.
    if (listing.status !== 200) return;
    const assets = new Map((await listing.json()).assets.map(asset => [asset.name, asset.browser_download_url]));
    for (const [name, url] of assets) {
      const host = MANIFEST.exec(name)?.[1];
      if (!host) continue;
      const text = await (await this.#get(url)).text();
      const core = this.open(text, host);
      if (core.versionCode <= (current.get(host)?.versionCode ?? 0)) continue;
      if (!assets.has(core.jar)) throw new Error(`${core.jar} is not published`);
      const jar = Buffer.from(await (await this.#get(assets.get(core.jar))).arrayBuffer());
      if (!matchesJar(core, jar)) throw new Error(`${core.jar} is damaged`);
      // The manifest names the jar, so the jar has to be there first.
      await this.#store(core.jar, jar);
      await this.#store(name, text);
      current.set(host, core);
    }
    const needed = new Set([...current.values()].map(core => core.jar));
    for (const name of await readdir(this.dir)) if (name.endsWith('.jar') && !needed.has(name)) await rm(join(this.dir, name));
    this.#etag = listing.headers.get('etag');
  }

  async #syncApk() {
    await mkdir(this.dir, { recursive: true });
    const listing = await this.#get(`${this.releases}/latest/download/${APK_MANIFEST}`);
    if (listing.status !== 200) return;
    const apk = this.openApk(await listing.text());
    if ((await this.apk())?.text !== apk.text) {
      // The manifest names the APK, so the APK has to be there first.
      await this.#download(`${this.releases}/download/${apk.tag}/qijian-release.apk`, apk);
      await this.#store(APK_MANIFEST, apk.text);
    }
    for (const name of await readdir(this.dir)) if (name.endsWith('.apk') && name !== apk.file) await rm(join(this.dir, name));
  }

  async #download(url, { tag, file, size, sha256 }) {
    const partial = join(this.dir, `${file}.partial`);
    try {
      const response = await this.#get(url, { timeout: 20 * 60_000 });
      if (response.status !== 200) throw new Error(`the APK of ${tag} is not published`);
      const digest = createHash('sha256');
      let bytes = 0;
      await pipeline(Readable.fromWeb(response.body), async function* (chunks) {
        for await (const chunk of chunks) {
          bytes += chunk.length;
          if (bytes > size) throw new Error(`the APK of ${tag} is damaged`);
          digest.update(chunk);
          yield chunk;
        }
      }, createWriteStream(partial));
      if (bytes !== size || digest.digest('hex') !== sha256) throw new Error(`the APK of ${tag} is damaged`);
      await publishFile(partial, join(this.dir, file));
    } finally {
      await rm(partial, { force: true });
    }
  }

  async handle(request, response) {
    const send = (code, type, body) => response.writeHead(code, { 'Content-Type': type, 'Content-Length': Buffer.byteLength(body), 'Cache-Control': 'no-store' })
      .end(request.method === 'HEAD' ? undefined : body);
    if (request.method !== 'GET' && request.method !== 'HEAD') return send(405, 'text/plain', '');
    const name = request.url.split('?')[0].slice(1);
    if (name === 'api/health') {
      const cores = (await this.cores()).map(({ host, versionName, versionCode }) => ({ host, versionName, versionCode }));
      const { tag = null, versionCode = null } = await this.apk() ?? {};
      return send(200, 'application/json', JSON.stringify({
        ok: !this.status.error && !this.apkStatus.error, ...this.status, cores, apk: { tag, versionCode, ...this.apkStatus } }));
    }
    if (!FILE.test(name)) return send(404, 'text/plain', '');
    // A phone is asking, so look for something newer soon rather than at the next round.
    const path = join(this.dir, name);
    if (name.endsWith('.json')) {
      if (performance.now() - this.#started > 60_000) this.sync();
      // Read and close before sending headers. A slow or aborted phone request must not
      // hold the file open. Length and body also come from the same manifest revision.
      const data = await readFile(path).catch(error => {
        if (error.code !== 'ENOENT') throw error;
        return null;
      });
      if (response.destroyed) return;
      return data === null ? send(404, 'text/plain', '') : send(200, TYPES.json, data);
    }
    const info = await stat(path).catch(() => null);
    if (response.destroyed) return;
    if (!info?.isFile()) return send(404, 'text/plain', '');
    response.writeHead(200, { 'Content-Type': TYPES[name.split('.').pop()], 'Content-Length': info.size, 'Cache-Control': 'no-store' });
    if (request.method === 'HEAD') return response.end();
    await pipeline(createReadStream(path), response).catch(() => response.destroy());
  }
}

/** Phones broadcast a question to find this server, so nobody has to type its address. */
export function answerPhones(port, finderPort = FINDER_PORT) {
  const socket = createSocket('udp4');
  socket.on('message', (message, from) => {
    if (message.toString('latin1') === 'qijian-mirror?') socket.send(`qijian-mirror ${port}`, from.port, from.address, () => {});
  });
  // Typing the address still works without this, so it must never take the server down.
  socket.on('error', error => console.error(`finder: ${error.message}`));
  socket.bind(finderPort, '0.0.0.0');
  return socket;
}

if (import.meta.url === pathToFileURL(process.argv[1] ?? '').href) {
  const here = fileURLToPath(new URL('.', import.meta.url));
  const { port, repo, key } = JSON.parse(await readFile(join(here, 'config.json'), 'utf8'));
  const mirror = new Mirror({ dir: join(here, 'data'), repo, key });
  await mkdir(mirror.dir, { recursive: true });
  createServer((request, response) => mirror.handle(request, response).catch(() => response.destroy())).listen(port, '0.0.0.0');
  answerPhones(port);
  setInterval(() => mirror.sync(), 10 * 60_000);
  await mirror.sync();
}
