import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { after, before, test } from 'node:test';
import { unstable_startWorker } from 'wrangler';
import { EVENTS } from '../src/events.js';

const report = JSON.parse(readFileSync(new URL('app-request.json', import.meta.url)));
let server;

before(async () => {
  // the real wrangler.jsonc, with a database in memory
  server = await unstable_startWorker({
    config: new URL('../wrangler.jsonc', import.meta.url).pathname,
    bindings: { DASHBOARD_PASSWORD: { type: 'plain_text', value: 'пароль:1' } },
    dev: { persist: false, watch: false, server: { port: 0 }, inspector: false, logLevel: 'error' },
  });
  await server.ready;
});
after(() => server.dispose());

const post = (body) => server.fetch('http://x/count', { method: 'POST', body: typeof body === 'string' ? body : JSON.stringify(body) });
const get = (path, password = 'пароль:1') => server.fetch('http://x' + path, { headers: { Authorization: 'Basic ' + Buffer.from('me:' + password).toString('base64') } });

test('what the app sends is counted, and adds up', async () => {
  assert.equal((await post(report)).status, 204);
  assert.equal((await post(report)).status, 204);
  const data = await (await get('/data?days=7')).json();
  assert.deepEqual(data.totals, { installs: 2, today: 2, week: 0, month: 0 });
  // every event of the app's report is known to the server
  assert.equal(data.events.length, report.events.length);
  for (const e of report.events) {
    const got = data.events.find((x) => x.name === e.name);
    assert.deepEqual(got.props, e.props);
    assert.equal(got.n, e.n * 2);
  }
  assert.deepEqual(new Set([...report.events.map((e) => e.name), 'active_week', 'active_month']), new Set(Object.keys(EVENTS)));
});

test('free text and unknown events are dropped', async () => {
  const before = await (await get('/data')).json();
  const r = await post({ version: '0.8.0', events: [
    { name: 'search', props: { source: 'typed', result: 'found', query: 'secret film' }, n: 1 },
    { name: 'search', props: { source: 'secret film', result: 'found' }, n: 1 },
    { name: 'crash', props: { error: 'secret film', place: 'App.kt:1' }, n: 1 },
    { name: 'title', props: {}, n: 1 },
    { name: 'constructor', props: {}, n: 1 },
    { name: 'launch', props: {}, n: -5 },
    null,
  ] });
  assert.equal(r.status, 204);
  assert.deepEqual((await (await get('/data')).json()).events, before.events);
});

test('requests that are not reports are refused', async () => {
  assert.equal((await post('{')).status, 400);
  assert.equal((await post({ version: 'x', events: [] })).status, 400);
  assert.equal((await post({ version: '1.0', events: Array(101).fill(report.events[0]) })).status, 400);
  assert.equal((await post(' '.repeat(40_000))).status, 413);
  assert.equal((await server.fetch('http://x/count')).status, 405);
});

test('the numbers need the password', async () => {
  for (const path of ['/', '/data']) {
    assert.equal((await server.fetch('http://x' + path)).status, 401);
    assert.equal((await get(path, 'wrong')).status, 401);
    assert.equal((await get(path)).status, 200);
  }
});
