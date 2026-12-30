// What people ask for from the app: said into the remote, read by the author on the page or by Claude Code
// (tools/wishes.js), and made into GitHub issues from the author's own browser, so the server holds no key to GitHub.
//
// POST /wish            the app sends one wish
// GET  /wishes          the list for the page           \
// POST /wishes/done     {id, done} dealt with, or not    |  these need the page's password
// POST /wishes/delete   {id}                            /
import { VERSION } from './events.js';

// uid: made by the app for each wish, so that sending it twice doesn't store it twice. It says nothing about the device.
const TABLE = `CREATE TABLE IF NOT EXISTS wishes (
  id INTEGER PRIMARY KEY, uid TEXT NOT NULL UNIQUE, created INTEGER NOT NULL, text TEXT NOT NULL, lang TEXT NOT NULL,
  version TEXT NOT NULL, done INTEGER NOT NULL DEFAULT 0
)`;
const MAX_TEXT = 500;
const MAX_BODY = 8 * 1024;
/** From everybody together. */
const MAX_A_DAY = 100;
const DAY = 24 * 60 * 60 * 1000;

let ready = false;
async function table(db) {
  if (!ready) await db.prepare(TABLE).run();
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

/** GitHub's form for a new issue, filled in. The wish is shown exactly as said: nothing in it becomes a mention, a link, a picture or hidden markup. */
export function issueForm(repo, { text, lang, version }) {
  const short = text.length <= 80 ? text : text.slice(0, 80).replace(/\s+\S*$/, '') + '…';
  const plain = text.replace(/[\\`*_{}[\]()<>#+\-.!|~:&$]/g, '\\$&').replace(/@/g, '@\u200b');
  const body = `> ${plain}\n\nSaid in the app, version ${version}, language: ${lang}.`;
  return `https://github.com/${repo}/issues/new?${new URLSearchParams({ title: short, body })}`;
}

/** POST /wish {id, text, lang, version} */
export async function wish(request, env) {
  const body = await read(request);
  const text = clean(body?.text);
  if (!text || text.length > MAX_TEXT || !/^[\w-]{16,64}$/.test(body.id) || !/^[a-z]{2}$/.test(body.lang) || !VERSION.test(body.version)) return error(400, 'not a wish');
  await table(env.DB);
  const now = Date.now();
  // counted and stored in one statement, so that many at once can't get past the limit
  await env.DB.prepare(`INSERT INTO wishes (uid, created, text, lang, version) SELECT ?1, ?2, ?3, ?4, ?5
    WHERE (SELECT COUNT(*) FROM wishes WHERE created > ?6) < ?7
    ON CONFLICT (uid) DO NOTHING`).bind(body.id, now, text, body.lang, body.version, now - DAY, MAX_A_DAY).run();
  const stored = await env.DB.prepare('SELECT 1 FROM wishes WHERE uid = ?').bind(body.id).first();
  return stored ? json(201, {}) : error(429, 'too many today');
}

/** The page's own requests; the caller has checked the password. */
export async function manage(path, request, env) {
  await table(env.DB);
  if (path === '/wishes') {
    if (request.method !== 'GET') return error(405, 'GET only');
    const [list, waiting] = await env.DB.batch([
      env.DB.prepare('SELECT id, created, text, lang, version, done FROM wishes ORDER BY done, created DESC LIMIT 200'),
      env.DB.prepare('SELECT COUNT(*) AS n FROM wishes WHERE done = 0'),
    ]);
    return json(200, { wishes: list.results.map((w) => ({ ...w, form: issueForm(env.GITHUB_REPO, w) })), waiting: waiting.results[0].n });
  }
  if (request.method !== 'POST') return error(405, 'POST only');
  // the browser adds the password to requests other sites make too; those can't send JSON here
  if (!request.headers.get('Content-Type')?.startsWith('application/json')) return error(415, 'JSON only');
  const body = await read(request);
  if (!Number.isInteger(body?.id)) return error(400, 'which one?');
  if (path === '/wishes/delete') await env.DB.prepare('DELETE FROM wishes WHERE id = ?').bind(body.id).run();
  else if (path === '/wishes/done') await env.DB.prepare('UPDATE wishes SET done = ? WHERE id = ?').bind(body.done ? 1 : 0, body.id).run();
  else return error(404, 'not found');
  return json(200, {});
}
