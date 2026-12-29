import assert from 'node:assert/strict';
import { createServer } from 'node:http';
import { after, before, beforeEach, test } from 'node:test';
import { unstable_startWorker } from 'wrangler';
import { clean, issue } from '../src/wishes.js';

let server, github, broken = false;
const issues = [];

before(async () => {
  // stands in for GitHub: the tests never reach the real one
  github = createServer(async (req, res) => {
    let raw = '';
    for await (const part of req) raw += part;
    if (broken) return res.writeHead(500).end('{}');
    issues.push({ url: req.url, key: req.headers.authorization, ...JSON.parse(raw) });
    res.writeHead(201, { 'Content-Type': 'application/json' }).end(JSON.stringify({ number: issues.length }));
  });
  await new Promise((done) => github.listen(0, '127.0.0.1', done));
  const plain = (value) => ({ type: 'plain_text', value });
  server = await unstable_startWorker({
    config: new URL('../wrangler.jsonc', import.meta.url).pathname,
    bindings: { DASHBOARD_PASSWORD: plain('p'), GITHUB_TOKEN: plain('secret'), GITHUB_API: plain(`http://127.0.0.1:${github.address().port}`) },
    dev: { persist: false, watch: false, server: { port: 0 }, inspector: false, logLevel: 'error' },
  });
  await server.ready;
});
after(async () => { await server.dispose(); github.close(); });
beforeEach(() => { issues.length = 0; broken = false; });

// each request from an address of its own, unless a test is about the limit
let address = 0;
const from = (ip) => ({ 'CF-Connecting-IP': ip ?? `10.0.${address >> 8}.${address++ & 255}` });
const post = (path, body, headers = {}) => server.fetch('http://x' + path, { method: 'POST', headers: { ...from(), 'Content-Type': 'application/json', ...headers }, body: JSON.stringify(body) });
const password = { Authorization: 'Basic ' + Buffer.from('me:p').toString('base64') };
const page = (path, body) => (body ? post(path, body, password) : server.fetch('http://x' + path, { headers: { ...from(), ...password } }));
const list = async () => (await page('/wishes')).json();
const make = (text, more) => ({ id: crypto.randomUUID(), text, lang: 'ru', version: '0.9.0', ...more });
async function linkTv() {
  const { code } = await (await page('/wishes/code', {})).json();
  return (await (await post('/link', { code })).json()).key;
}

test('a stranger’s wish waits for the author and becomes one issue', async () => {
  const wish = make('Хочу таймер сна');
  const r = await post('/wish', wish);
  assert.equal(r.status, 201);
  assert.deepEqual(await r.json(), { author: false, issue: null });
  assert.equal((await post('/wish', wish)).status, 201); // the app didn't hear the answer and sent it again
  assert.equal(issues.length, 0);
  const found = (await list()).wishes.filter((w) => w.text === wish.text);
  assert.equal(found.length, 1);

  const both = await Promise.all([1, 2].map(() => page('/wishes/issue', { id: found[0].id, text: 'Таймер сна' })));
  assert.ok(both.some((x) => x.status === 201));
  assert.equal(issues.length, 1);
  assert.equal(issues[0].url, '/repos/nindzyago/torrento-drive/issues');
  assert.equal(issues[0].key, 'Bearer secret');
  assert.equal(issues[0].title, 'Таймер сна');
  assert.deepEqual(issues[0].labels, ['wish']);
});

test('the author’s TV goes straight to GitHub, until it is unlinked', async () => {
  const key = await linkTv();
  const auth = { Authorization: `Bearer ${key}` };
  const wish = make('Мой запрос');
  assert.deepEqual(await (await post('/wish', wish, auth)).json(), { author: true, issue: 1 });
  assert.deepEqual(await (await post('/wish', wish, auth)).json(), { author: true, issue: 1 });
  assert.equal(issues.length, 1);

  broken = true;
  assert.deepEqual(await (await post('/wish', make('Пока GitHub лежит'), auth)).json(), { author: true, issue: null });
  broken = false;
  const kept = (await list()).wishes.find((w) => w.text === 'Пока GitHub лежит');
  assert.equal((await page('/wishes/issue', { id: kept.id, text: kept.text })).status, 201);

  await page('/wishes/unlink', {});
  assert.deepEqual(await (await post('/wish', make('После отключения'), auth)).json(), { author: false, issue: null });
});

test('a code works once and can’t be guessed at length', async () => {
  const { code } = await (await page('/wishes/code', {})).json();
  assert.match(code, /^\d{6}$/);
  assert.equal((await post('/link', { code })).status, 201);
  assert.equal((await post('/link', { code })).status, 403);

  const next = (await (await page('/wishes/code', {})).json()).code;
  const wrong = next === '000000' ? '000001' : '000000';
  for (let i = 0; i < 5; i++) assert.equal((await post('/link', { code: wrong })).status, 403);
  assert.equal((await post('/link', { code: next })).status, 403);
});

test('the list needs the password, and other sites can’t use the browser’s', async () => {
  for (const path of ['/wishes', '/wishes/issue']) assert.equal((await server.fetch('http://x' + path, { headers: from() })).status, 401);
  assert.equal((await post('/wishes/delete', { id: 1 })).status, 401);
  assert.equal((await post('/wishes/unlink', {}, { ...password, 'Content-Type': 'text/plain' })).status, 415);
});

test('what isn’t a wish is refused', async () => {
  for (const bad of [make(''), make(' \u200b '), make('я'.repeat(501)), make('x', { id: 'short' }), make('x', { lang: 'russian' }), make('x', { version: 'x' }), null, []]) {
    assert.equal((await post('/wish', bad)).status, 400);
  }
  assert.equal((await post('/wish', make('x'.repeat(20_000)))).status, 400);
  assert.equal((await server.fetch('http://x/wish', { headers: from() })).status, 405);
});

test('deleted wishes are gone', async () => {
  await post('/wish', make('Лишнее'));
  const { id } = (await list()).wishes.find((w) => w.text === 'Лишнее');
  assert.equal((await page('/wishes/delete', { id })).status, 200);
  assert.ok(!(await list()).wishes.some((w) => w.id === id));
  assert.equal((await page('/wishes/issue', { id, text: 'x' })).status, 404);
});

test('strangers together have a daily limit, one address has one a minute', async () => {
  const same = from('10.9.9.9');
  const quick = [];
  for (let i = 0; i < 7; i++) quick.push((await post('/wish', make('часто'), same)).status);
  assert.ok(quick.includes(429));

  let last;
  for (let i = 0; i < 101; i++) last = await post('/wish', make('много ' + i));
  assert.equal(last.status, 429);
  const key = await linkTv();
  assert.equal((await post('/wish', make('автору можно'), { Authorization: `Bearer ${key}` })).status, 201);
});

test('text from strangers stays text', () => {
  assert.equal(clean('a\u0000b\u202ec\n\n d\u{e0041}'), 'abc d');
  const { title, body } = issue({ text: '<!-- x --> @bob ![i](http://e.com) #1 ' + 'слово '.repeat(30), lang: 'ru', version: '0.9.0' });
  assert.ok(title.length <= 81);
  assert.ok(!/<!--|@bob|!\[|\]\(|[^\\]#1/.test(body), body);
});
