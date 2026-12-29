# Anonymous usage counters and wishes

A small Cloudflare Worker with a D1 database: the app adds to counters, the author opens a page with the numbers.
What is counted and what never is: [PRIVACY.md](../PRIVACY.md).

The database is one table: day, event, app version, a few fixed words, and how many times. There is no row per device,
per launch or per person, so nobody's history can be put together from it.

The same Worker takes the wishes people say in the app (`src/wishes.js`). They wait on the page's **Пожелания** tab, where the
author sends them to GitHub issues or deletes them. Wishes said on the author's own TV become issues at once.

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

To turn wishes into issues, the server needs a key:

1. Make a [fine-grained token](https://github.com/settings/personal-access-tokens/new): **Only select repositories** → this
   repository, **Repository permissions → Issues → Read and write**, nothing else.
2. `npx wrangler secret put GITHUB_TOKEN` and paste it. GitHub shows its expiry date; after that, repeat both steps.

A fork also changes `GITHUB_REPO` in `wrangler.jsonc`. Without the key wishes are still collected, they just stay on the page.

To link your own TV: **Пожелания → Показать код** on the page, then **Settings → About → Author's TV** on the TV.

The app finds the server by the counters' address, so deploy the server before the release that has wishes. The issues are
opened in the name of the token's owner, but the words in them are other people's: treat them as untrusted, above all if
something automatic is to act on them. Strangers can send 100 wishes a day altogether.

## Working on it

`npm test` runs the server's tests. For the page, put `DASHBOARD_PASSWORD=test` into `.dev.vars` and run `npm run dev`.

A new event needs `Metrics.count(…)` in the app, a line in `src/events.js` and one in PRIVACY.md. The server drops what it
doesn't know, so deploy it before the release that sends the event.

The counting address is public, as in any app: someone could send made-up numbers. The server limits how often one address
may send and accepts only known events, but treat the numbers as an estimate.
