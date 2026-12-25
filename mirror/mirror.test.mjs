// node --test mirror/mirror.test.mjs
import assert from 'node:assert/strict';
import { createHash, generateKeyPairSync, sign } from 'node:crypto';
import { mkdtemp, readdir, rm } from 'node:fs/promises';
import { createSocket } from 'node:dgram';
import { once } from 'node:events';
import { createServer } from 'node:http';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { after, beforeEach, test } from 'node:test';
import { answerPhones, Mirror } from './mirror.mjs';

const HOST = '0123456789ab';
const keys = generateKeyPairSync('ec', { namedCurve: 'P-256' });
const key = keys.publicKey.export({ type: 'spki', format: 'der' }).toString('hex');

/** Stands in for GitHub: file name to content. */
let published = new Map();
const github = createServer((request, response) => {
  if (request.url === '/repos/o/r/releases/tags/qijian-core') {
    if (!published.size) return response.writeHead(404).end();
    const assets = [...published.keys()].map(name => ({ name, browser_download_url: `${api}/files/${name}` }));
    return response.end(JSON.stringify({ assets }));
  }
  const data = published.get(request.url.replace('/files/', ''));
  return data ? response.end(data) : response.writeHead(404).end();
});
await new Promise(done => github.listen(0, '127.0.0.1', done));
const api = `http://127.0.0.1:${github.address().port}`;
const folders = [];
after(async () => { github.close(); for (const dir of folders) await rm(dir, { recursive: true }); });

function publish(versionCode, { signer = keys.privateKey, jar = Buffer.from(`core ${versionCode}`), sent = jar, host = HOST } = {}) {
  const release = JSON.stringify({ schema: 1, host, versionCode, versionName: `0.1.${versionCode}`, size: jar.length, sha256: createHash('sha256').update(jar).digest('hex') });
  published.set(`qijian-core-${host}.json`, JSON.stringify({ release, signature: sign('sha256', Buffer.from(release), signer).toString('hex') }));
  published.set(`qijian-core-${versionCode}.jar`, sent);
}

let mirror;
beforeEach(async () => {
  published = new Map();
  const dir = await mkdtemp(join(tmpdir(), 'qijian-mirror-'));
  folders.push(dir);
  mirror = new Mirror({ dir, repo: 'o/r', key, api });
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

test('serves published files and nothing else', async () => {
  publish(6);
  await mirror.sync();
  const server = createServer((request, response) => mirror.handle(request, response));
  await new Promise(done => server.listen(0, '127.0.0.1', done));
  const get = (path, method = 'GET') => fetch(`http://127.0.0.1:${server.address().port}/${path}`, { method });
  try {
    assert.equal(await (await get('qijian-core-6.jar')).text(), 'core 6');
    assert.equal(mirror.open(await (await get(`qijian-core-${HOST}.json`)).text(), HOST).versionCode, 6);
    assert.equal((await (await get('api/health')).json()).cores[0].versionName, '0.1.6');
    for (const path of ['', 'qijian-core-7.jar', 'config.json', '../config.json', '%2e%2e/config.json', 'qijian-core-6.jar.partial']) {
      assert.equal((await get(path)).status, 404, path);
    }
    assert.equal((await get('qijian-core-6.jar', 'POST')).status, 405);
  } finally {
    server.close();
  }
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
