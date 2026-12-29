// What people ask for from the app: said into the remote, read by the author, sent on to GitHub issues.
//
// POST /wish            the app sends one wish
// POST /link            the author's TV trades a code from the page for a key; wishes with that key go to GitHub at once
// GET  /wishes          the list for the page        \
// POST /wishes/issue    make an issue out of one      |  these need the page's password
// POST /wishes/delete   forget one                    |
// POST /wishes/code     a new code for a TV           |
// POST /wishes/unlink   forget every linked TV       /
import { VERSION } from './events.js';

const TABLES = [
  // uid: made by the app for each wish, so that sending it twice doesn't store it twice. It says nothing about the device.
  `CREATE TABLE IF NOT EXISTS wishes (
    id INTEGER PRIMARY KEY, uid TEXT NOT NULL UNIQUE, created INTEGER NOT NULL, text TEXT NOT NULL, lang TEXT NOT NULL,
    version TEXT NOT NULL, author INTEGER NOT NULL, claimed INTEGER NOT NULL DEFAULT 0, issue INTEGER
  )`,
  'CREATE TABLE IF NOT EXISTS author_keys (hash TEXT PRIMARY KEY, created INTEGER NOT NULL) WITHOUT ROWID',
  // one row at most: the code shown on the page last
  'CREATE TABLE IF NOT EXISTS link_code (id INTEGER PRIMARY KEY CHECK (id = 1), code TEXT NOT NULL, expires INTEGER NOT NULL, tries INTEGER NOT NULL)',
];
const MAX_TEXT = 500;
const MAX_BODY = 8 * 1024;
/** From everybody together, not counting the author. */
const MAX_A_DAY = 100;
const DAY = 24 * 60 * 60 * 1000;
const CODE_LIVES = 10 * 60 * 1000;
const CODE_TRIES = 5;
/** An issue being created for longer than this has failed without saying so. */
const CLAIM_LIVES = 60 * 1000;

let ready = false;
async function tables(db) {
  if (!ready) await db.batch(TABLES.map((sql) => db.prepare(sql)));
  ready = true;
}

const json = (status, body) => Response.json(body, { status, headers: { 'Cache-Control': 'no-store' } });
const error = (status, message) => json(status, { error: message });

async function read(request) {
  const raw = await request.text();
  if (raw.length > MAX_BODY) return null;
  try {
    const body = JSON.parse(raw);
    return body && typeof body === 'object' ? body : null;
  } catch { return null; }
}

/** One line of visible text: no control characters and none of the invisible ones that can hide words from a reader. */
export function clean(text) {
  if (typeof text !== 'string') return '';
  return text.normalize('NFC').replace(/\s+/g, ' ').replace(/[\p{Cc}\p{Cf}\p{Co}\p{Cn}\p{Cs}]/gu, '').trim();
}

const hex = (bytes) => [...new Uint8Array(bytes)].map((b) => b.toString(16).padStart(2, '0')).join('');
const hash = async (s) => hex(await crypto.subtle.digest('SHA-256', new TextEncoder().encode(s)));

async function fromAuthor(request, db) {
  const [scheme, key] = (request.headers.get('Authorization') ?? '').split(' ');
  if (scheme !== 'Bearer' || !key) return false;
  return !!(await db.prepare('SELECT 1 FROM author_keys WHERE hash = ?').bind(await hash(key)).first());
}

/** Issue text shows the wish exactly as said: nothing in it becomes a mention, a link, a picture or hidden markup. */
export function issue({ text, lang, version }) {
  const short = text.length <= 80 ? text : text.slice(0, 80).replace(/\s+\S*$/, '') + '…';
  const plain = text.replace(/[\\`*_{}[\]()<>#+\-.!|~:&$]/g, '\\$&').replace(/@/g, '@\u200b');
  return { title: short, body: `> ${plain}\n\nSaid in the app, version ${version}, language: ${lang}.`, labels: ['wish'] };
}

/** The new issue's number, or an error that can be shown to the author. */
async function createIssue(env, wish) {
  if (!env.GITHUB_TOKEN) return { error: 'no_token' };
  try {
    const r = await fetch(`${env.GITHUB_API ?? 'https://api.github.com'}/repos/${env.GITHUB_REPO}/issues`, {
      method: 'POST',
      headers: {
        Authorization: `Bearer ${env.GITHUB_TOKEN}`,
        Accept: 'application/vnd.github+json',
        'Content-Type': 'application/json',
        'X-GitHub-Api-Version': '2022-11-28',
        'User-Agent': 'torrento-drive-wishes',
      },
      body: JSON.stringify(issue(wish)),
      signal: AbortSignal.timeout(15_000),
    });
    if (r.status !== 201) return { error: `GitHub ${r.status}` };
    return { number: (await r.json()).number };
  } catch { return { error: 'GitHub does not answer' }; }
}

/** Two presses at once make one issue: whoever claims the wish first creates it. */
async function toGitHub(env, id) {
  const now = Date.now();
  const wish = await env.DB.prepare('UPDATE wishes SET claimed = ?1 WHERE id = ?2 AND issue IS NULL AND claimed < ?3 RETURNING *')
    .bind(now, id, now - CLAIM_LIVES).first();
  if (!wish) {
    const row = await env.DB.prepare('SELECT issue FROM wishes WHERE id = ?').bind(id).first();
    if (!row) return { error: 'gone' };
    return row.issue ? { number: row.issue } : { error: 'busy' };
  }
  const made = await createIssue(env, wish);
  await env.DB.prepare('UPDATE wishes SET claimed = 0, issue = ? WHERE id = ?').bind(made.number ?? null, id).run();
  return made;
}

/** POST /wish {id, text, lang, version}. The answer: author (is this TV linked), issue (its number, if there is one already). */
export async function wish(request, env) {
  const body = await read(request);
  const text = clean(body?.text);
  if (!text || text.length > MAX_TEXT || !/^[\w-]{16,64}$/.test(body.id) || !/^[a-z]{2}$/.test(body.lang) || !VERSION.test(body.version)) return error(400, 'not a wish');
  await tables(env.DB);
  const author = await fromAuthor(request, env.DB);
  const now = Date.now();
  // counted and stored in one statement, so that many at once can't get past the limit
  await env.DB.prepare(`INSERT INTO wishes (uid, created, text, lang, version, author) SELECT ?1, ?2, ?3, ?4, ?5, ?6
    WHERE ?6 = 1 OR (SELECT COUNT(*) FROM wishes WHERE author = 0 AND created > ?7) < ?8
    ON CONFLICT (uid) DO NOTHING`).bind(body.id, now, text, body.lang, body.version, author ? 1 : 0, now - DAY, MAX_A_DAY).run();
  const stored = await env.DB.prepare('SELECT id, author, issue FROM wishes WHERE uid = ?').bind(body.id).first();
  if (!stored) return error(429, 'too many today');
  // if GitHub fails, the wish waits on the page with the others
  const number = author && stored.author ? (await toGitHub(env, stored.id)).number : undefined;
  return json(201, { author, issue: number ?? null });
}

/** POST /link {code} → {key} */
export async function link(request, env) {
  const body = await read(request);
  if (!/^\d{6}$/.test(body?.code)) return error(400, 'not a code');
  await tables(env.DB);
  // every try is counted before it is compared: six digits are only safe if they can't be guessed at length
  const row = await env.DB.prepare('UPDATE link_code SET tries = tries + 1 WHERE expires > ? AND tries < ? RETURNING code')
    .bind(Date.now(), CODE_TRIES).first();
  if (row?.code !== body.code) return error(403, 'wrong code');
  const used = await env.DB.prepare('DELETE FROM link_code WHERE code = ? RETURNING id').bind(body.code).first();
  if (!used) return error(403, 'wrong code');
  const key = hex(crypto.getRandomValues(new Uint8Array(32)));
  await env.DB.prepare('INSERT INTO author_keys (hash, created) VALUES (?, ?)').bind(await hash(key), Date.now()).run();
  return json(201, { key });
}

/** The page's own requests; the caller has checked the password. */
export async function manage(path, request, env) {
  await tables(env.DB);
  if (path === '/wishes') {
    if (request.method !== 'GET') return error(405, 'GET only');
    const [list, waiting, linked] = await env.DB.batch([
      // the ones waiting for a decision first
      env.DB.prepare('SELECT id, created, text, lang, version, author, issue FROM wishes ORDER BY issue IS NOT NULL, created DESC LIMIT 200'),
      env.DB.prepare('SELECT COUNT(*) AS n FROM wishes WHERE issue IS NULL'),
      env.DB.prepare('SELECT COUNT(*) AS n FROM author_keys'),
    ]);
    return json(200, { wishes: list.results, waiting: waiting.results[0].n, linked: linked.results[0].n, repo: env.GITHUB_REPO, github: !!env.GITHUB_TOKEN });
  }
  if (request.method !== 'POST') return error(405, 'POST only');
  // the browser adds the password to requests other sites make too; those can't send JSON here
  if (!request.headers.get('Content-Type')?.startsWith('application/json')) return error(415, 'JSON only');
  const body = await read(request);
  if (!body) return error(400, 'not JSON');
  if (path === '/wishes/code') {
    // no modulo bias: values past the last full million are drawn again
    let n;
    do { [n] = crypto.getRandomValues(new Uint32Array(1)); } while (n >= 4_294_000_000);
    const code = String(n % 1_000_000).padStart(6, '0');
    await env.DB.prepare('INSERT OR REPLACE INTO link_code (id, code, expires, tries) VALUES (1, ?, ?, 0)').bind(code, Date.now() + CODE_LIVES).run();
    return json(201, { code });
  }
  if (path === '/wishes/unlink') {
    await env.DB.batch([env.DB.prepare('DELETE FROM author_keys'), env.DB.prepare('DELETE FROM link_code')]);
    return json(200, {});
  }
  if (!Number.isInteger(body.id)) return error(400, 'which one?');
  if (path === '/wishes/delete') {
    await env.DB.prepare('DELETE FROM wishes WHERE id = ?').bind(body.id).run();
    return json(200, {});
  }
  if (path === '/wishes/issue') {
    const text = clean(body.text);
    if (!text || text.length > MAX_TEXT) return error(400, 'no text, or too long');
    await env.DB.prepare('UPDATE wishes SET text = ? WHERE id = ? AND issue IS NULL AND claimed = 0').bind(text, body.id).run();
    const made = await toGitHub(env, body.id);
    return made.number ? json(201, { issue: made.number }) : error({ no_token: 503, gone: 404, busy: 409 }[made.error] ?? 502, made.error);
  }
  return error(404, 'not found');
}
