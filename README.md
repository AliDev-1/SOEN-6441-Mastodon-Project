# MAWA · Mastodon Analysis Web App

SOEN 6441, Delivery 2. Search a hashtag to see its ten latest available posts.
Keep the tab open to receive newer posts over the same WebSocket. Nabeel Ali
owns the group live-search implementation, the individual readability task,
and the additional word-statistics task.

## Run MAWA

Use JDK 21 and sbt. Create a private local `.env` with the HTTPS instance in
`MASTODON_INSTANCE` and a project-account token with `read:statuses` in
`MASTODON_ACCESS_TOKEN`. See [setup](docs/SETUP.md) for the full procedure.
From the project root, load that file and start Play:

```sh
set -a
source ./.env
set +a
sbt run
```

Open <http://localhost:9000>. Submit `java` without the hash sign. The server
checks for newer posts after each completed fetch (five seconds by default).
A quiet hashtag can keep the same post count for several polls. Change hashtags
in the same tab to see the connection's search history. Closing the connection
ends its session. A fresh connection starts a new history.

## Explore a revision

- **Open saved results** opens the exact displayed posts at that moment.
  Copy the link to revisit that revision even after the live feed grows.
- **Post details and readability** shows the post and an English Flesch estimate.
  The syllable count is approximate. Unknown languages receive a labeled estimate.
- **Word statistics** counts words across the displayed revision and sorts by
  descending frequency, then by word for ties.
- **Older posts** opens the next historical page. Previous returns to the
  revision that opened it. Snapshots share an in-memory cache of up to 100
  entries with a ten-minute lifetime. Eviction, expiry or restart can produce 410.

## Architecture and verification

Play accepts same-origin WebSockets at `/ws/search`. Each connection owns a
typed user session. A supervisor schedules Mastodon REST fetches and retries.
Two additional typed actors handle readability and word statistics. The
ordinary HTTP routes serve saved pages, analyses and the GET search fallback.

```sh
sbt -batch clean test jacoco javadoc
```

The suite uses JUnit, Mockito and Java Pekko Typed TestKit. The socket integration
test starts a local Play server and uses simulated Mastodon responses. Tests run
without an access token. Open the [coverage report](docs/generated/coverage/html/index.html)
and [private-inclusive Javadoc](docs/generated/javadoc/index.html) locally after extraction.

| Project guide | What it covers |
| --- | --- |
| [Architecture](docs/ARCHITECTURE.md) and [design](docs/DESIGN.md) | Actor ownership, REST cursors, snapshots, failure handling and analysis rules |
| [Requirements](docs/REQUIREMENTS.md) and [progress](docs/PROGRESS.md) | Assignment conditions, ownership and checkpoints |
| [Testing](docs/TESTING.md) and [verification](docs/VERIFICATION.md) | Test strategy and recorded results |
| [Generated reports](docs/GENERATED_REPORTS.md) and [AI usage](docs/AI_USAGE.md) | Reproduction commands and assistance record |
