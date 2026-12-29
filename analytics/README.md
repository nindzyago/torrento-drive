# Anonymous usage counters

A small Cloudflare Worker with a D1 database: the app adds to counters, the author opens a page with the numbers.
What is counted and what never is: [PRIVACY.md](../PRIVACY.md).

The database is one table: day, event, app version, a few fixed words, and how many times. There is no row per device,
per launch or per person, so nobody's history can be put together from it.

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

## Working on it

`npm test` runs the server's tests. For the page, put `DASHBOARD_PASSWORD=test` into `.dev.vars` and run `npm run dev`.

A new event needs `Metrics.count(…)` in the app, a line in `src/events.js` and one in PRIVACY.md. The server drops what it
doesn't know, so deploy it before the release that sends the event.

The counting address is public, as in any app: someone could send made-up numbers. The server limits how often one address
may send and accepts only known events, but treat the numbers as an estimate.
