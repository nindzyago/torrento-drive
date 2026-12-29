// POST /count  the app adds to the counters
// GET  /       the page with the numbers (password: the DASHBOARD_PASSWORD secret, any user name)
// GET  /data   the numbers for it
// /wish, /link, /wishes…   wishes said in the app, see wishes.js
import { rows } from './events.js';
import { link, manage, wish } from './wishes.js';
import page from './dashboard.html';

const TABLE = `CREATE TABLE IF NOT EXISTS counts (
  day TEXT NOT NULL, name TEXT NOT NULL, version TEXT NOT NULL, props TEXT NOT NULL, n INTEGER NOT NULL,
  PRIMARY KEY (day, name, version, props)
) WITHOUT ROWID`;
const ADD = `INSERT INTO counts (day, name, version, props, n) VALUES (?1, ?2, ?3, ?4, ?5)
  ON CONFLICT DO UPDATE SET n = n + excluded.n`;
const MAX_BODY = 32 * 1024;
const DAY = 24 * 60 * 60 * 1000;

const iso = (time) => new Date(time).toISOString().slice(0, 10);
const text = (status, message, headers) => new Response(message, { status, headers });

let tableReady = false;
async function table(db) {
  if (!tableReady) await db.prepare(TABLE).run();
  tableReady = true;
}

/** The sender's address only limits how often it may ask. It is not stored or logged. */
async function tooOften(request, env, what, limiter = env.LIMITER) {
  if (!limiter) return false;
  const { success } = await limiter.limit({ key: `${what}:${request.headers.get('CF-Connecting-IP')}` });
  return !success;
}

async function count(request, env) {
  if (await tooOften(request, env, 'count')) return text(429, 'too often');
  if (Number(request.headers.get('Content-Length') ?? 0) > MAX_BODY) return text(413, 'too big');
  const raw = await request.text();
  if (raw.length > MAX_BODY) return text(413, 'too big');
  let body;
  try { body = JSON.parse(raw); } catch { return text(400, 'not JSON'); }
  const add = rows(body);
  if (!add) return text(400, 'not a report');
  if (add.length) {
    await table(env.DB);
    const day = iso(Date.now());
    const statement = env.DB.prepare(ADD);
    await env.DB.batch(add.map((r) => statement.bind(day, r.name, r.version, r.props, r.n)));
  }
  return new Response(null, { status: 204 });
}

async function allowed(request, env) {
  const [scheme, value] = (request.headers.get('Authorization') ?? '').split(' ');
  if (scheme !== 'Basic' || !value) return false;
  let given;
  try { given = new TextDecoder().decode(Uint8Array.from(atob(value), (c) => c.charCodeAt(0))); } catch { return false; }
  const hash = (s) => crypto.subtle.digest('SHA-256', new TextEncoder().encode(s));
  const [a, b] = await Promise.all([hash(given.slice(given.indexOf(':') + 1)), hash(env.DASHBOARD_PASSWORD)]);
  return crypto.subtle.timingSafeEqual(a, b);
}

async function data(url, env) {
  const days = [7, 30, 90, 365].find((d) => d === Number(url.searchParams.get('days'))) ?? 30;
  await table(env.DB);
  const today = iso(Date.now());
  const from = iso(Date.now() - (days - 1) * DAY);
  const monday = iso(Date.now() - ((new Date().getUTCDay() + 6) % 7) * DAY);
  const [daily, events, totals] = await env.DB.batch([
    env.DB.prepare(`SELECT day, name, SUM(n) AS n FROM counts WHERE day >= ? AND name IN ('install', 'active_day', 'play', 'play_error') GROUP BY day, name`).bind(from),
    env.DB.prepare('SELECT name, version, props, SUM(n) AS n FROM counts WHERE day >= ? GROUP BY name, version, props').bind(from),
    env.DB.prepare(`SELECT
      (SELECT COALESCE(SUM(n), 0) FROM counts WHERE name = 'install') AS installs,
      (SELECT COALESCE(SUM(n), 0) FROM counts WHERE name = 'active_day' AND day = ?1) AS today,
      (SELECT COALESCE(SUM(n), 0) FROM counts WHERE name = 'active_week' AND day >= ?2) AS week,
      (SELECT COALESCE(SUM(n), 0) FROM counts WHERE name = 'active_month' AND day >= ?3) AS month`).bind(today, monday, `${today.slice(0, 7)}-01`),
  ]);
  return Response.json({
    from, today, days,
    totals: totals.results[0],
    daily: daily.results,
    events: events.results.map((r) => ({ ...r, props: JSON.parse(r.props) })),
  }, { headers: { 'Cache-Control': 'no-store' } });
}

export default {
  async fetch(request, env) {
    const url = new URL(request.url);
    if (url.pathname === '/count') return request.method === 'POST' ? count(request, env) : text(405, 'POST only');
    if (url.pathname === '/wish' || url.pathname === '/link') {
      if (request.method !== 'POST') return text(405, 'POST only');
      if (await tooOften(request, env, url.pathname, env.WISH_LIMITER)) return text(429, 'too often');
      return url.pathname === '/wish' ? wish(request, env) : link(request, env);
    }
    const wishes = url.pathname === '/wishes' || url.pathname.startsWith('/wishes/');
    if (!wishes && (request.method !== 'GET' || !['/', '/data'].includes(url.pathname))) return text(404, 'not found');
    if (!env.DASHBOARD_PASSWORD) return text(503, 'Set a password first: npx wrangler secret put DASHBOARD_PASSWORD');
    if (await tooOften(request, env, 'page')) return text(429, 'too often');
    if (!(await allowed(request, env))) return text(401, 'password needed', { 'WWW-Authenticate': 'Basic realm="Torrento Drive", charset="UTF-8"' });
    if (wishes) return manage(url.pathname, request, env);
    if (url.pathname === '/data') return data(url, env);
    return new Response(page, {
      headers: {
        'Content-Type': 'text/html; charset=utf-8',
        'Cache-Control': 'no-store',
        'Referrer-Policy': 'no-referrer',
        'Content-Security-Policy': "default-src 'none'; style-src 'unsafe-inline'; script-src 'unsafe-inline'; connect-src 'self'; frame-ancestors 'none'",
      },
    });
  },
};
