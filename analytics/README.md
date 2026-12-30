# Anonymous usage counters and wishes

A small Cloudflare Worker with a D1 database: the app adds to counters, the author opens a page with the numbers.
What is counted and what never is: [PRIVACY.md](../PRIVACY.md).

The database is one table: day, event, app version, a few fixed words, and how many times. There is no row per device,
per launch or per person, so nobody's history can be put together from it.

The same Worker takes the wishes people say in the app (`src/wishes.js`). They wait on the page's **Пожелания** tab.

## Setting it up

You need a free [Cloudflare account](https://dash.cloudflare.com/sign-up) and Node.js 22.

```bash
cd analytics
npm ci
npx wrangler login
npx wrangler deploy                              # also creates the database; prints the address
npx wrangler secret put DASHBOARD_PASSWORD       # a long password for the page
```

The page opens at the printed address with any user name and that password.

Releases of this repository send to the address in `.github/workflows/release.yml`. The repository variable `METRICS_URL`
(**Settings → Secrets and variables → Actions → Variables**) = `<the address>/count` replaces it; a fork needs it to have
counters of its own. Every other build (debug, `tools/lan.sh`) has none, unless built with `-PmetricsUrl=<the address>/count`.

The first deploy may write the database's id into `wrangler.jsonc`: commit it, it is not a secret.

### Wishes

No key to GitHub is needed. There are two ways to go through the wishes:

- on the page: **В GitHub** opens GitHub's form for a new issue, filled in, in your own browser;
- in Claude Code, on the computer where `npx wrangler login` was done: ask what wishes there are. It uses `npm run wishes`
  (the list) and `npm run wishes -- done 12` (number 12 is dealt with), see `.claude/skills/wishes`.

A fork changes `GITHUB_REPO` in `wrangler.jsonc`. The app finds the server by the counters' address, so deploy the server
before the release that has wishes. Strangers can send 100 wishes a day altogether.

## Working on it

`npm test` runs the server's tests. For the page, put `DASHBOARD_PASSWORD=test` into `.dev.vars` and run `npm run dev`.

A new event needs `Metrics.count(…)` in the app, a line in `src/events.js` and one in PRIVACY.md. The server drops what it
doesn't know, so deploy it before the release that sends the event.

The counting address is public, as in any app: someone could send made-up numbers. The server limits how often one address
may send and accepts only known events, but treat the numbers as an estimate.
