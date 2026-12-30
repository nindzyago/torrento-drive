import assert from 'node:assert/strict';
import { after, before, test } from 'node:test';
import { unstable_startWorker } from 'wrangler';
import { clean, issueForm } from '../src/wishes.js';

let server;
before(async () => {
  server = await unstable_startWorker({
    config: new URL('../wrangler.jsonc', import.meta.url).pathname,
    bindings: { DASHBOARD_PASSWORD: { type: 'plain_text', value: 'p' } },
    dev: { persist: false, watch: false, server: { port: 0 }, inspector: false, logLevel: 'error' },
  });
  await server.ready;
});
after(() => server.dispose());

// each request from an address of its own, unless a test is about the limit
let address = 0;
const from = (ip) => ({ 'CF-Connecting-IP': ip ?? `10.0.${address >> 8}.${address++ & 255}` });
const post = (path, body, headers = {}) => server.fetch('http://x' + path, { method: 'POST', headers: { ...from(), 'Content-Type': 'application/json', ...headers }, body: JSON.stringify(body) });
const password = { Authorization: 'Basic ' + Buffer.from('me:p').toString('base64') };
const page = (path, body) => (body ? post(path, body, password) : server.fetch('http://x' + path, { headers: { ...from(), ...password } }));
const list = async () => (await page('/wishes')).json();
const make = (text, more) => ({ id: crypto.randomUUID(), text, lang: 'ru', version: '0.9.0', ...more });

test('a wish is stored once and waits until it is dealt with', async () => {
  const wish = make('Хочу таймер сна');
  assert.equal((await post('/wish', wish)).status, 201);
  assert.equal((await post('/wish', wish)).status, 201); // the app didn't hear the answer and sent it again
  let data = await list();
  assert.equal(data.waiting, 1);
  assert.equal(data.wishes.length, 1);
  const form = new URL(data.wishes[0].form);
  assert.equal(form.origin + form.pathname, 'https://github.com/nindzyago/torrento-drive/issues/new');
  assert.equal(form.searchParams.get('title'), wish.text);

  assert.equal((await page('/wishes/done', { id: data.wishes[0].id, done: true })).status, 200);
  data = await list();
  assert.deepEqual([data.waiting, data.wishes[0].done], [0, 1]);
  await page('/wishes/done', { id: data.wishes[0].id, done: false });
  assert.equal((await list()).waiting, 1);
});

test('the list needs the password, and other sites can’t use the browser’s', async () => {
  assert.equal((await server.fetch('http://x/wishes', { headers: from() })).status, 401);
  assert.equal((await post('/wishes/delete', { id: 1 })).status, 401);
  assert.equal((await post('/wishes/delete', { id: 1 }, { ...password, 'Content-Type': 'text/plain' })).status, 415);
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
});

test('strangers together have a daily limit, one address has one a minute', async () => {
  const same = from('10.9.9.9');
  const quick = [];
  for (let i = 0; i < 7; i++) quick.push((await post('/wish', make('часто'), same)).status);
  assert.ok(quick.includes(429));

  let last;
  for (let i = 0; i < 101; i++) last = await post('/wish', make('много ' + i));
  assert.equal(last.status, 429);
});

test('text from strangers stays text', () => {
  assert.equal(clean('a\u0000b\u202ec\n\n d\u{e0041}'), 'abc d');
  const form = new URL(issueForm('a/b', { text: '<!-- x --> @bob ![i](http://e.com) #1 ' + 'слово '.repeat(30), lang: 'ru', version: '0.9.0' }));
  const title = form.searchParams.get('title'), body = form.searchParams.get('body');
  assert.ok(title.length <= 81);
  assert.ok(!/<!--|@bob|!\[|\]\(|[^\\]#1/.test(body), body);
});
