# Analytics Hub

`GET /api/analytics/hub` lists the modules and pages the caller may open.
`GET /api/analytics/hub/{module}/{page}?from=&to=` returns one page as KPIs, things needing attention, charts and
tables. The web app draws every page from that answer (`/analytics/:module/:page`), so a new module needs no web code.

## Adding a module

1. Add `analytics/hub/provider/<Name>AnalyticsProvider.java`. `HelpdeskAnalyticsProvider` is the example to follow.
2. Add `<Name>AnalyticsProviderTest` extending `AnalyticsProviderTestBase`, which runs every page's SQL. Add tests with
   records of two societies (or two people) that check the main figures and that the other's records are not counted.

Nothing is registered anywhere else, so modules can be written side by side without touching the same files.

## Rules

- **Read only.** No migrations, no writes, no changes to the module's own code.
- **Scope every query.** COMMUNITY pages filter on `:communityId`, PERSONAL pages on `:userId`. If a table has no
  community column, join to one that has. If nothing links it to a society, leave it out and say so in a note.
- **Permissions.** List permissions held by the people who run the module, not ones every resident has.
- **Only recorded figures.** Read the entity and the code that writes the column first: a column nobody fills in, or a
  status nobody sets, makes a page of zeros. Leave such a figure out. Never estimate or use sample numbers.
- **No personal details beyond need.** Totals and groups by default. No health records, chat text, individual votes,
  salaries of named people, or payment references. Do not show a group so small that it identifies someone in
  health, wellness or ballot figures.
- **SQL** must run on PostgreSQL and on H2 in PostgreSQL mode: `CAST(x AS DATE)`, `CASE WHEN` inside `SUM`,
  `EXTRACT(EPOCH FROM (a - b))`, `LOCALTIMESTAMP`. No `FILTER`, `DATE_TRUNC`, `::` casts or JSON operators. Name tables
  with the `manacommunity.` prefix. Limit table rows to 100.
- **Dates.** Use `created_at >= :from AND created_at < :to`, not a cast of the column, so that indexes are used.
- **Links** go to screens that exist in the web app's routes.
- 3 to 6 pages for each module, each answering a question its managers ask; at most 6 KPIs and 4 charts on a page.
