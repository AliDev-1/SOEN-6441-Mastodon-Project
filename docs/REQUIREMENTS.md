# Delivery requirements

## Delivery 2 acceptance checklist

Delivery 2 continues the Java, testing, documentation, pagination and analysis
requirements recorded in the archived D1 section below. Its live search replaces the D1 restriction on application
actors and WebSockets. Implementation and verification evidence follows.

| Phase | Required outcome | Acceptance evidence |
| --- | --- | --- |
| 1. Baseline and feedback | Recheck D1 and fix issues identified in TA feedback. | Record the baseline and track each reported issue to a regression check. Feedback confirmation is pending. |
| 2. Timeline requests | Immediately request the latest ten matching posts on each new search. | Mock empty, short and full seed batches. Verify cursors and multi-batch catch-up. |
| 3. Session and supervision | One Pekko actor per WebSocket owns the user's search history. A supervisor handles failures. | Java Typed TestKit checks independent sessions, stale responses, duplicate IDs, retry behavior and cleanup on disconnect. |
| 4. Individual tasks | Use dedicated readability and word-statistics actors with explicit messages. | Java TestKit verifies both actors in an ActorSystem with independently calculated results. |
| 5. Browser push | Deliver the initial posts and insert new matching posts once in newest-first order through a Play WebSocket. | A browser receives an update without issuing another search or refreshing. |
| 6. Integration | Connect live search, analysis, and saved-page navigation. | Exercise a real application WebSocket against a Guice-injected simulated API. Verify saved revisions and older pages. |
| 7. Verification and delivery | Retain D1 coverage, Javadoc and AI disclosure, and prepare the demo and Moodle package. | Clean build and reports verified. See [verification](VERIFICATION.md) for the package. Include a newly signed originality form only if group membership changed. |

The upstream source is the Mastodon REST API. A server-side worker checks
for new posts and Play pushes them to the browser. Five seconds is the default
poll interval and is a configuration choice. Readability is Nabeel Ali's primary
individual task. Word statistics is the additional D1 feature continued in D2.

## Archived Delivery 1 requirements

This checklist tracks the requirements in **Project Delivery 1 v1.1**, supplied as
`SOEN 6441 D1 F26.docx`. Unchecked items are not yet verified. Implementation
choices are distinguished from assignment requirements below.

## Task allocation

| Member | Group responsibility | Primary individual task | Additional feature |
| --- | --- | --- | --- |
| Nabeel Ali | Complete group application | Readability | Word statistics |

## Group application

- [ ] Dedicated project Mastodon account and registered application, user token with `read:statuses` (section 3).
- [ ] External instance/token configuration; no credentials in source, Git history, or submission (sections 3 and 9).
- [ ] Java Play application built and run through sbt; dependencies resolved automatically (5.3).
- [x] Single application controller, with business logic in dedicated classes (5.3).
- [x] Hashtag input without `#`, using the direct `/api/v1/timelines/tag/{hashtag}` API without a Mastodon wrapper (4.1–4.2).
- [x] No more than 40 posts requested at a time (4.1); enforced by the Phase 4 (Mastodon REST client) client.
- [x] Author, date/time, language, readable content, original link, and visibility displayed (4.2).
- [x] API pagination for additional results (5.1); Phase 7 (Pagination) routes use the last post ID as `max_id`, with cached navigation.
- [x] Cached data reused between searches and individual analyses (5.3); verified by readability and statistics route tests.
- [x] Meaningful errors and appropriate status codes for invalid input, API unavailability, HTTP/authentication errors, and malformed data (5.2).
- [x] Empty successful searches display a clear no-results state (5.2).
- [x] All controller actions asynchronous; no blocking future waits or sleeps in production code (5.5).
- [x] No application actors, WebSockets, streaming API, or reactive streams (sections 1 and 7).
- [x] Domain posts independent of REST transport, allowing future Delivery 2 adaptation (8); implemented in Phase 3 (Post model and mapping).


## Readability and word statistics

- [x] Show Flesch Reading Ease and Flesch–Kincaid Grade Level for post content (4.3).
- [x] Clicking a result opens a post details page with readability information (4.3).
- [x] Link word statistics from the search term above the results (4.3).
- [x] Count unique words and display their frequencies in descending order (4.3).
- [x] Use Java Streams for word-content processing (4.3).

The assignment's term “overview's description” is interpreted as post content in
the results overview. Both scores appear there and on the details page.

## Testing and code documentation

- [x] Write JUnit tests alongside every production class and controller action (5.6).
- [x] Mock the API with Mockito or a factory-generated mock; no live API unit tests (5.6).
- [x] Document equivalence partitions and assert exact results (5.6).
- [x] Achieve 100% branch coverage of handwritten production code with JaCoCo (5.6).
- [x] Verify `sbt run`, `sbt test`, `sbt jacoco`, `sbt javadoc`, and `sbt clean` (5.3); verified for the Phase 2 (Play foundation) skeleton and to be rechecked for final submission.
- [x] Javadoc every class, constructor, and method, including private methods and tests (5.4).
- [x] Include `@author` on all classes and methods (5.4).
- [x] Disclose GenAI assistance in affected class documentation and retain prompt provenance (5.4).
- [x] Include generated HTML Javadoc covering private methods and tests (5.4); prepared in `docs/generated/javadoc/`.
- [x] Add concise explanatory comments above logical code blocks (developer preference).

Verified implementation/test items above are supported by the
[Phase 10 (Coverage and full-flow verification) verification record](VERIFICATION.md). Final packaging and external
submission items remain separate checks.

## Submission and demonstration

- [ ] Verify team-information submission: repository URL and individual task allocation (6).
- [ ] Include source, tests, Play configuration, templates/assets, build configuration, and README (9).
- [x] README explains installation/run, instance/token configuration, usage, tests, architecture, assumptions, and limitations (9.2).
- [x] Include architecture diagram showing browser, controller, service, client, REST API, cache, and analysis components (9.3).
- [x] Include short design document covering model, responsibilities, API isolation, Streams, and Delivery 2 evolution (9.4).
- [ ] Include the genuinely signed official Expectation of Originality form (6).


## Agreed implementation defaults

- Java 21, Play Java, Twirl templates, Play WS, Jackson, jsoup, JUnit, and Mockito.
- Ordinary HTTP responses with `CompletionStage<Result>`; one application controller.
- Bounded asynchronous page cache: 100 entries, ten-minute expiry, shared pending requests, no retained failures.
- Cache keys include instance, normalized hashtag, and pagination cursor.
- Analysis applies to the displayed result page; expired analysis context requests a new search.
- Readability uses a documented English syllable heuristic. Empty or known non-English text has unavailable scores; unknown language is labeled as an English-based estimate.
- Word counts normalize case and Unicode words, preserve internal apostrophes, exclude URLs/numbers/emoji, retain stop words, and break frequency ties alphabetically.
- No database, CI deployment, or automatic browser updates in this delivery.

These defaults are project decisions, not additional requirements quoted from the assignment.
