// node --test mirror/mirror.test.mjs
import assert from 'node:assert/strict';
import { createHash, generateKeyPairSync, sign } from 'node:crypto';
import { renameSync } from 'node:fs';
import { mkdtemp, open, readFile, readdir, rm, writeFile } from 'node:fs/promises';
import { createSocket } from 'node:dgram';
import { once } from 'node:events';
import { createServer } from 'node:http';
import { tmpdir } from 'node:os';
import { setTimeout as delay } from 'node:timers/promises';
import { join } from 'node:path';
import { after, beforeEach, test } from 'node:test';
import { answerPhones, Mirror } from './mirror.mjs';

const HOST = '0123456789ab';
const keys = generateKeyPairSync('ec', { namedCurve: 'P-256' });
const key = keys.publicKey.export({ type: 'spki', format: 'der' }).toString('hex');

/** Stands in for GitHub: file name to content. */
let published = new Map();
let dropListing = false;
const github = createServer((request, response) => {
  if (request.url === '/repos/o/r/releases/tags/qijian-core') {
    if (dropListing) { dropListing = false; return response.destroy(); }
    if (!published.size) return response.writeHead(404).end();
    const assets = [...published.keys()].map(name => ({ name, browser_download_url: `${api}/files/${name}` }));
    return response.end(JSON.stringify({ assets }));
  }
  const data = published.get(request.url.replace('/files/', '').replace('/o/r/releases/', ''));
  return data ? response.end(data) : response.writeHead(404).end();
});
await new Promise(done => github.listen(0, '127.0.0.1', done));
const api = `http://127.0.0.1:${github.address().port}`;
const folders = [];
after(async () => { github.close(); for (const dir of folders) await rm(dir, { recursive: true }); });

function publish(versionCode, { signer = keys.privateKey, jar = Buffer.from(`core ${versionCode}`), sent = jar, host = HOST, versionName = `0.1.${versionCode}` } = {}) {
  const release = JSON.stringify({ schema: 1, host, versionCode, versionName, size: jar.length, sha256: createHash('sha256').update(jar).digest('hex') });
  published.set(`qijian-core-${host}.json`, JSON.stringify({ release, signature: sign('sha256', Buffer.from(release), signer).toString('hex') }));
  published.set(`qijian-core-${versionCode}.jar`, sent);
}

function publishApk(versionCode, { apk = Buffer.from(`apk ${versionCode}`), sent = apk } = {}) {
  const tag = `v0.1.${versionCode}`;
  published.set('latest/download/qijian-update.json', JSON.stringify({ schema: 1, tag, versionCode, size: apk.length, sha256: createHash('sha256').update(apk).digest('hex') }));
  published.set(`download/${tag}/qijian-release.apk`, sent);
}

let mirror;
beforeEach(async () => {
  published = new Map();
  dropListing = false;
  const dir = await mkdtemp(join(tmpdir(), 'qijian-mirror-'));
  folders.push(dir);
  mirror = new Mirror({ dir, repo: 'o/r', key, api, site: api });
});

const versions = async () => (await mirror.cores()).map(core => core.versionCode);

test('has nothing to do before the first release', async () => {
  await mirror.sync();
  assert.equal(mirror.status.error, null);
  assert.deepEqual(await versions(), []);
});

test('follows new releases and drops files nobody needs', async () => {
  publish(6);
  await mirror.sync();
  publish(7);
  publish(5, { host: 'ba9876543210' });
  await mirror.sync();
  assert.deepEqual((await versions()).sort(), [5, 7]);
  assert.deepEqual((await readdir(mirror.dir)).filter(name => name.endsWith('.jar')).sort(), ['qijian-core-5.jar', 'qijian-core-7.jar']);
});

test('keeps the last good core when the new one is forged, damaged or older', async () => {
  publish(6);
  await mirror.sync();
  publish(7, { signer: generateKeyPairSync('ec', { namedCurve: 'P-256' }).privateKey });
  await mirror.sync();
  assert.match(mirror.status.error, /signature/);
  publish(7, { sent: Buffer.from('core X') });
  await mirror.sync();
  assert.match(mirror.status.error, /damaged/);
  publish(5);
  await mirror.sync();
  assert.equal(mirror.status.error, null);
  assert.deepEqual(await versions(), [6]);
});

test('does not promote a manifest the phone would reject', async () => {
  publish(8, { versionName: 'invalid' });
  const name = `qijian-core-${HOST}.json`;
  assert.throws(() => mirror.open(published.get(name), HOST), /manifest/);
  publish(8);
  const envelope = JSON.parse(published.get(name));
  for (const suffix of ['0', 'zz']) {
    const text = JSON.stringify({ ...envelope, signature: envelope.signature + suffix });
    assert.throws(() => mirror.open(text, HOST), /signature/);
  }
});

test('follows the latest APK and keeps only that one', async () => {
  publishApk(6);
  await mirror.sync();
  assert.equal(mirror.apkStatus.error, null);
  assert.equal((await mirror.apk()).tag, 'v0.1.6');
  publishApk(7);
  await mirror.sync();
  assert.equal((await mirror.apk()).versionCode, 7);
  assert.deepEqual((await readdir(mirror.dir)).sort(), ['qijian-7.apk', 'qijian-update.json']);
});

test('keeps the last good APK when the new one is damaged, missing or badly described', async () => {
  publishApk(6);
  await mirror.sync();
  for (const sent of ['apk X', 'apk', 'apk 7 and more']) {
    publishApk(7, { sent: Buffer.from(sent) });
    await mirror.sync();
    assert.match(mirror.apkStatus.error, /damaged/, sent);
  }
  published.delete('download/v0.1.7/qijian-release.apk');
  await mirror.sync();
  assert.match(mirror.apkStatus.error, /not published/);
  published.set('latest/download/qijian-update.json', JSON.stringify({ schema: 1, tag: '../evil', versionCode: 8, size: 1, sha256: '0'.repeat(64) }));
  await mirror.sync();
  assert.match(mirror.apkStatus.error, /manifest/);
  assert.equal((await mirror.apk()).versionCode, 6);
  assert.deepEqual((await readdir(mirror.dir)).sort(), ['qijian-6.apk', 'qijian-update.json']);
});

test('a broken APK does not hold up game cores', async () => {
  publish(6);
  publishApk(6, { sent: Buffer.from('apk X') });
  await mirror.sync();
  assert.deepEqual(await versions(), [6]);
  assert.equal(mirror.status.error, null);
  assert.equal(await mirror.apk(), null);
});

test('gets an APK that went missing here again', async () => {
  publishApk(6);
  await mirror.sync();
  await rm(join(mirror.dir, 'qijian-6.apk'));
  assert.equal(await mirror.apk(), null);
  await mirror.sync();
  assert.equal((await mirror.apk()).versionCode, 6);
});

test('serves published files and nothing else', async () => {
  publish(6);
  publishApk(6);
  await mirror.sync();
  const server = createServer((request, response) => mirror.handle(request, response));
  await new Promise(done => server.listen(0, '127.0.0.1', done));
  const get = (path, method = 'GET') => fetch(`http://127.0.0.1:${server.address().port}/${path}`, { method });
  try {
    assert.equal(await (await get('qijian-core-6.jar')).text(), 'core 6');
    assert.equal(mirror.open(await (await get(`qijian-core-${HOST}.json`)).text(), HOST).versionCode, 6);
    assert.equal(await (await get('qijian-6.apk')).text(), 'apk 6');
    assert.equal((await (await get('qijian-update.json')).json()).tag, 'v0.1.6');
    const health = await (await get('api/health')).json();
    assert.equal(health.ok, true);
    assert.equal(health.cores[0].versionName, '0.1.6');
    assert.equal(health.apk.tag, 'v0.1.6');
    for (const path of ['', 'qijian-core-7.jar', 'qijian-7.apk', 'config.json', '../config.json', '%2e%2e/config.json', 'qijian-core-6.jar.partial']) {
      assert.equal((await get(path)).status, 404, path);
    }
    assert.equal((await get('qijian-core-6.jar', 'POST')).status, 405);
  } finally {
    server.close();
  }
});

test('retries a dropped listing connection during the same sync', async () => {
  publish(8);
  dropListing = true;
  await mirror.sync();
  assert.equal(dropListing, false);
  assert.equal(mirror.status.error, null);
  assert.deepEqual(await versions(), [8]);
});

test('the manifest is closed before sending and a concurrent replacement cannot change its body', async () => {
  publish(7);
  publishApk(7);
  await mirror.sync();
  for (const name of [`qijian-core-${HOST}.json`, 'qijian-update.json']) {
    const path = join(mirror.dir, name);
    const expected = await readFile(path);
    const replacement = Buffer.concat([expected, Buffer.from('\n')]);
    await writeFile(`${path}.partial`, replacement);
    let sent;
    await mirror.handle({ method: 'GET', url: `/${name}` }, {
      writeHead(code, headers) {
        assert.equal(code, 200);
        assert.equal(headers['Content-Length'], expected.length);
        assert.equal(headers['Cache-Control'], 'no-store');
        // Replace between headers and body. On Windows this also detects a leaked reader.
        renameSync(`${path}.partial`, path);
        return this;
      },
      end(body) { sent = body; },
    });
    assert.deepEqual(await readFile(path), replacement);
    assert.deepEqual(sent, expected);
    await mirror.handle({ method: 'GET', url: `/${name}` }, { destroyed: true });
  }
  publish(8);
  publishApk(8);
  await mirror.sync();
  assert.equal(mirror.status.error, null);
  assert.equal(mirror.apkStatus.error, null);
  assert.deepEqual(await versions(), [8]);
  assert.equal((await mirror.apk()).versionCode, 8);
});

test('a transient Windows reader does not lose the update or remove the active manifest', async () => {
  publish(7);
  await mirror.sync();
  const name = `qijian-core-${HOST}.json`;
  const reader = await open(join(mirror.dir, name), 'r');
  publish(8);
  const updating = mirror.sync();
  try {
    if (process.platform === 'win32') {
      for (let i = 0; i < 100 && !(await readdir(mirror.dir)).includes(`${name}.partial`); i++) await delay(10);
      await delay(100);
      assert.deepEqual(await versions(), [7]);
      assert.ok((await readdir(mirror.dir)).includes(`${name}.partial`));
    }
  } finally { await reader.close(); }
  await updating;
  assert.equal(mirror.status.error, null);
  assert.deepEqual(await versions(), [8]);
  assert.ok(!(await readdir(mirror.dir)).includes(`${name}.partial`));
});

test('a restart finishes a verified pending core before contacting the upstream', async () => {
  publish(7);
  await mirror.sync();
  publish(8);
  const name = `qijian-core-${HOST}.json`;
  await writeFile(join(mirror.dir, 'qijian-core-8.jar'), published.get('qijian-core-8.jar'));
  await writeFile(join(mirror.dir, `${name}.partial`), published.get(name));
  published.clear(); // No remote release available to repair the interrupted update.
  const restarted = new Mirror({ dir: mirror.dir, repo: 'o/r', key, api, site: api });
  await restarted.sync();
  assert.equal(restarted.status.error, null);
  assert.deepEqual(await versions(), [8]);
  assert.ok(!(await readdir(mirror.dir)).includes(`${name}.partial`));
});

test('recovery rejects unsigned, older, mismatched, incomplete and damaged pending cores', async () => {
  publish(7);
  await mirror.sync();
  const name = `qijian-core-${HOST}.json`;
  const partial = join(mirror.dir, `${name}.partial`);
  const stage = async (version, options = {}) => {
    published.clear();
    publish(version, options);
    const jar = `qijian-core-${version}.jar`;
    await writeFile(join(mirror.dir, jar), published.get(jar));
    await writeFile(partial, published.get(`qijian-core-${options.host ?? HOST}.json`));
    published.clear();
    await mirror.sync();
    assert.deepEqual(await versions(), [7]);
  };
  await stage(6);
  await stage(8, { signer: generateKeyPairSync('ec', { namedCurve: 'P-256' }).privateKey });
  await stage(8, { host: 'ba9876543210' });
  await stage(8, { sent: Buffer.from('core X') });
  await stage(8, { sent: Buffer.from('short') });
  await writeFile(partial, '{');
  await mirror.sync();
  assert.deepEqual(await versions(), [7]);
  publish(8);
  await mirror.sync();
  assert.deepEqual(await versions(), [8]);
});

test('answers phones that look for it and nobody else', async () => {
  const finder = answerPhones(8840, 0);
  const phone = createSocket('udp4');
  try {
    await once(finder, 'listening');
    for (const text of ['hello', 'qijian-mirror', 'qijian-mirror?']) phone.send(text, finder.address().port, '127.0.0.1');
    const [reply] = await once(phone, 'message');
    assert.equal(reply.toString(), 'qijian-mirror 8840');
  } finally {
    phone.close();
    finder.close();
  }
});
