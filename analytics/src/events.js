// Everything the app may count. The server drops any event, property or value that isn't described here,
// so free text (queries, titles, addresses) can't end up in the database even by mistake.
export const VERSION = /^\d+(\.\d+){1,3}$/;
const word = /^[A-Za-z0-9_.:/+-]{1,64}$/;

export const EVENTS = {
  // each device reports these once: ever, per day, per ISO week, per month
  install: {}, active_day: {}, active_week: {}, active_month: {},
  launch: {},
  search: { source: ['typed', 'voice'], result: ['found', 'empty', 'failed'] },
  tracker: { id: word, result: ['ok', 'empty', 'timeout', 'login', 'error'] },
  open: { from: ['search', 'shelf', 'history'], result: ['ok', 'no_video', 'login', 'engine', 'tracker'] },
  play: { container: word, video: word, audio: word },
  play_error: {
    container: word, video: word, audio: word, code: word, cause: word,
    after: ['start', 'playing', 'seek', 'audio_track', 'subtitles', 'retry'],
    // shown: the viewer saw the error; retried: the player went on by itself
    outcome: ['shown', 'retried'],
  },
  // a long wait for data during playback
  stall: {},
  watched: { minutes: ['0-5', '5-30', '30-90', '90+'] },
  feature: { name: ['voice', 'settings', 'update', 'external_player', 'audio_track', 'subtitles'] },
  connection: { method: word, trackers: ['all', 'some', 'none'] },
  crash: { error: word, place: word },
};

const MAX_EVENTS = 100;
const MAX_COUNT = 1000;

/** The request as rows to add up, or null if it isn't one of ours. Unknown events are skipped: an app may be newer than the server. */
export function rows(body) {
  if (!body || typeof body.version !== 'string' || !VERSION.test(body.version)) return null;
  if (!Array.isArray(body.events) || body.events.length > MAX_EVENTS) return null;
  return body.events.flatMap((e) => {
    const allowed = e && Object.hasOwn(EVENTS, e.name) ? EVENTS[e.name] : null;
    if (!allowed || !Number.isInteger(e.n) || e.n < 1 || e.n > MAX_COUNT) return [];
    const props = e.props ?? {};
    if (typeof props !== 'object') return [];
    const names = Object.keys(allowed).sort();
    if (Object.keys(props).length !== names.length) return [];
    for (const name of names) {
      const value = props[name];
      const rule = allowed[name];
      if (typeof value !== 'string' || !(Array.isArray(rule) ? rule.includes(value) : rule.test(value))) return [];
    }
    // sorted, so that the same event is always the same row
    return [{ name: e.name, version: body.version, props: JSON.stringify(Object.fromEntries(names.map((k) => [k, props[k]]))), n: e.n }];
  });
}
