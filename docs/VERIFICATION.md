# Delivery verification

## Delivery 2 phase 7 — Final build and package

Verified release source `4edfbaa` from a fresh export of the Git tree on
December 4, 2026. The export contained no repository metadata, prior build
outputs or local environment file. On JDK 21, `sbt -batch clean test jacoco
javadoc` passed. Both test runs reported 100 passing cases. The measured
totals were 354/354 lines, 146/146 branches and 91/91 methods. Strict Javadoc
generation succeeded, including the private helpers and test sources.

The source ZIP includes application code, tests, configuration, build files,
static assets, the README, the project guides and copies of the reports from
this build. Validated the ZIP member contents against the workspace, checked local documentation links, and compared all 95 Javadoc files and 84 coverage files with the build outputs. Extracting the package into a separate directory and running `sbt -batch 'testOnly controllers.LiveSocketTest'` passed the real HTTP/WebSocket integration scenario. Moodle upload and TA attendance are team actions.

## Archived Delivery 1 phase 10 — Coverage and full-flow verification

This records verified behavior of the working tree after Phase 9 (Word statistics) commit `689e944`.
Phase 10 (Coverage and full-flow verification) adds integration tests and documentation; it does not change production
behavior. No commit or push was performed by the assistant.

## Executed checks

Using Homebrew JDK 21:

```sh
sbt -batch test jacoco javadoc
```

- 88 JUnit tests passed with no failures or errors.
- All 14 handwritten production classes are included in JaCoCo.
- Line coverage: 286/286; branch coverage: 146/146; method coverage: 55/55.
- Only compiler-generated routing and Twirl code are excluded. Rendered templates
  are exercised by route tests, including their success, empty, and error states.
- Strict Javadoc generation passed. All 187 generated method/constructor detail
  sections, including private helpers and tests, contain rendered author entries.
- All 28 handwritten Java source classes contain author and assistance disclosures.
- `git diff --check` passed.

Reports are generated under `target/scala-2.13/jacoco/report/` and
`target/site/javadoc/`. Phase 11 (Documentation and generated reports) adds delivery copies under `docs/generated/`; see
[GENERATED_REPORTS.md](GENERATED_REPORTS.md) for regeneration and inspection.

## Full-flow integration evidence

`ApplicationFlowTest` mocks Play WS at the outbound HTTP boundary. The application
controller, client, JSON mapper, HTML-to-text converter, cache, analysis services,
routes, and templates remain real. Responses and credentials are synthetic.

| Scenario | Evidence asserted |
| --- | --- |
| First page with 40 JSON posts | 40 rendered cards; normalized text/metadata; `limit=40` on each request |
| Details and statistics from that page | Exact scores/counts; 80 words split into `cat:40`, `dog:40`; no extra HTTP call |
| Older page | Last first-page ID `61` used as `max_id`; page 2 shows its distinct content |
| Analysis of older page | Only `bird:1`, rather than aggregation with page 1 |
| Previous and repeated older navigation | Exact prior HTML; two HTTP calls total for the two pages |
| Upstream 401/403/429/503/504/500 | Appropriate 502/503/504 browser status; controlled message, no raw body or dummy token |
| Malformed JSON or 41 returned posts | 502, no partial results |
| Retry after failure | Same query reaches the API again; success is subsequently cached |
| Pending transport with equivalent searches | Actions return incomplete stages; one shared request; identical completed pages |
| Ten-minute expiry | Cached, older, details, and statistics links return 410 without HTTP calls |
| Explicit search after expiry | A new request and a new snapshot ID |

Other unit and route tests cover input boundaries, Unicode, model immutability,
concurrent loads, eviction, cancellation, timeouts, missing posts, formulas, word
ordering, and escaping. See [the testing strategy](TESTING.md) for the partitions.

## Source and repository audit

- One handwritten application controller delegates retrieval and analysis to services.
- All six controller actions return `CompletionStage<Result>`.
- Production sources contain no blocking future `join`, future `get`, or sleeps.
  The `get` calls present are asynchronous WS requests, atomic cache loading, and
  map lookup in a template; they are not blocking future waits.
- No application actors, WebSockets, or streaming API implementation are present.
- `.env` is ignored, and neither `.env` nor `conf/application.local.conf` appears
  in the available Git history. No local credential contents were opened or printed.
  This is a filename/history check, not a comprehensive secret-scanning guarantee.
- Repository docs retain the assistance record.

## Remaining delivery checks

Browser visual inspection, final clean-checkout run, dependency resolution in that
checkout, submission archive inspection, and the signed originality form remain
outstanding delivery checks. Phase 11 (Documentation and generated reports) is the
final project phase; its diagram and report copies are prepared. Account ownership, external team-information
submission, and signature authenticity cannot be established by these automated
tests. This verification used no live Mastodon API requests and did not restart or
stop the developer's running server.

## Phase 11 — Documentation and generated reports: report refresh

Re-ran `sbt -batch jacoco javadoc` against the Phase 10 (Coverage and full-flow verification) Java sources. All 88 tests
passed with the same full coverage counters. Copied 66 Javadoc files and 57 coverage
report files into `docs/generated/`, verified every copied file against its source,
and checked local report/documentation file links. No missing targets were found.
The Java implementation and tests were not changed in Phase 11 (Documentation and generated reports).

## Delivery 2 phase 1 — D1 baseline and actor dependencies

On December 4, 2026, the current working tree passed `sbt -batch test jacoco javadoc`
before the dependency change. Play 3.0.12 resolved Pekko Typed 1.0.3. After adding
an explicit Typed runtime dependency and its matching test-scoped Java actor test
kit, `sbt -batch update test jacoco javadoc` succeeded.

| Check | Result |
| --- | --- |
| Existing JUnit cases | 88 passed, zero failures or errors |
| Handwritten line coverage | 286 of 286 |
| Handwritten branch coverage | 146 of 146 |
| Handwritten method coverage | 55 of 55 |
| Production and test Javadoc | Generated successfully |

These results establish the starting point for live search. TA feedback from
Delivery 1 still needs confirmation and any reported issues need regression checks.

## Delivery 2 phase 2 — Initial results and newer timeline posts

The client requests ten posts for a fresh search and preserves their API order.
Given the latest delivered ID, it pages forward with Mastodon's `min_id` in
requests of up to 40 posts. It returns the accumulated updates oldest first.
A failed catch-up discards partial results so the caller can retry from its
previous cursor. The five-second poll setting is for the Phase 3 worker.

Three new Mockito tests exercise fresh seeds of 0, 3, 10 and 11 posts
(the oversized response fails), a 41-post burst spanning overlapping pages,
pending responses, invalid cursors, empty or repeated pages, and a failed
second request followed by a successful retry. All 91 tests passed under
`sbt -batch test jacoco javadoc`. Line, method and branch coverage were 100%,
and Javadoc generation succeeded. Verification used simulated HTTP responses.

## Delivery 2 phase 3 — Session actors and supervision

Ran `sbt -batch test jacoco javadoc`. All 96 cases passed in both test runs.
JaCoCo reported 314/314 measured lines, 150/150 branches and 73/73 methods.
Javadoc generation succeeded. The Java Typed TestKit suite runs all three
actors in a real ActorSystem with a mocked API and manual scheduler. It checks
session isolation, history, stale replies, cursor advancement, duplicate
suppression, disconnect cleanup, transient recovery, rate-limit timing and
permanent errors. A separate client test checks Retry-After header parsing.
Socket creation and browser delivery are tracked under D2 phase 5.

## Delivery 2 phase 4 — Individual analysis actors

Ran `sbt -batch test jacoco javadoc`. All 98 tests passed in both runs.
JaCoCo reported 332/332 measured lines, 150/150 branches and 84/84 methods.
Javadoc generation succeeded. Java Typed TestKit verified the six-word
readability example, a missing post followed by a successful reply from
the same actor, and exact frequencies for “Cat cat dog” followed by an empty
snapshot. Controller and application-flow tests exercised the real actors
through results, details and statistics routes with simulated Mastodon data.

## Delivery 2 phase 5 — WebSocket and live interface

Ran `sbt -batch test jacoco javadoc`. All 99 tests passed in both runs.
Measured coverage was 349/349 lines, 150/150 branches and 89/89 methods.
Javadoc succeeded. LiveSocketTest used a real Play server and Java WebSocket
client with a Guice-injected simulated Mastodon client. The server pushed a
new unique post without a second search and rejected a foreign browser origin.
Invalid input and switching hashtags were also exercised on the same connection.

A separate headless Chrome check submitted java and music through the home form
on localhost. Each displayed ten posts, the history showed both searches, and
Chrome observed one WebSocket connection and zero page errors.

## Delivery 2 phase 6 — Saved revisions and live analysis links

Ran `sbt -batch test jacoco javadoc`. All 100 tests passed in each run.
Measured coverage was 354/354 lines, 146/146 branches and 91/91 methods.
Javadoc generation succeeded. LiveSocketTest received ten seed posts followed
by two unique updates over one WebSocket, then followed the emitted URLs over
HTTP. The original revision still showed ten posts; the later revision showed
twelve and included the new word and post detail. Both older-page links
returned to their respective parent revisions and shared one upstream fetch.
A controllable-clock test verified independent expiry and empty-feed handling.

Chrome opened the saved results, statistics, readability details and older
results from a live java search on localhost. Each link returned HTTP 200.
