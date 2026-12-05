# Architecture overview

## Delivery 2 request flow

```mermaid
flowchart TD
    Browser <-->|WebSocket| Bridge[LiveSocketBridge]
    Bridge --> Session[UserSessionActor per connection]
    Session --> Supervisor[LiveSearchSupervisor per active search]
    Supervisor --> Worker[TimelineWorker per fetch]
    Worker --> Client[MastodonClient]
    Client -->|HTTPS GET| API[Mastodon hashtag timeline]
    Client --> Mapper[JSON mapper and HTML text extraction]
    Bridge --> Cache[SearchService immutable revisions]
    Browser -->|saved page or analysis GET| Controller[ApplicationController]
    Controller --> Cache
    Controller --> Readers[ReadabilityActor and WordStatisticsActor]
    Readers --> Services[D1 local analysis services]
    Controller --> Views[Twirl HTML response]
```

The bridge forwards accepted search events to the browser and publishes live
revisions into the HTTP routes' shared cache. The phase sections below explain
the actor messages and ownership in detail.

## Delivery 1 foundation

MAWA uses one Java Play application controller, server-rendered Twirl pages,
a nonblocking REST adapter, and an in-memory page cache. This diagram represents
the implemented Delivery 1 application.

```mermaid
flowchart TD
    Browser[Browser: search, pagination, details, statistics]
    Routes[Play routes]
    Controller[ApplicationController: asynchronous actions]
    Views[Twirl templates and CSS: escaped HTML]
    Search[SearchService: validation and snapshot navigation]
    Input[SearchInput: hashtag and cursor rules]
    Cache[(Caffeine async cache: 100 pages, 10-minute expiry)]
    Client[MastodonClient: Play WS, limit 40, timeout 10 seconds]
    API[Mastodon hashtag REST API]
    Mapper[MastodonPostMapper and HtmlText]
    Models[Immutable Post and SearchPage snapshots]
    Readability[ReadabilityService: Flesch estimates]
    Words[WordStatisticsService: Java Streams counts]

    Browser --> Routes --> Controller
    Controller --> Search
    Search --> Input
    Search <--> Cache
    Search -->|cache miss only| Client
    Client -->|HTTPS GET| API
    API -->|JSON response| Client
    Client --> Mapper --> Models
    Models --> Cache
    Cache -->|exact retained snapshot| Controller
    Controller --> Readability
    Controller --> Words
    Readability --> Views
    Words --> Views
    Controller --> Views -->|HTML response| Browser
```

## Responsibilities

| Component | Responsibility |
| --- | --- |
| `ApplicationController` | Bind routes, compose asynchronous work, render views, map controlled failures to HTTP responses |
| `SearchService` and `SearchInput` | Normalize/validate searches, share loads, retain snapshots, navigate using opaque cursors |
| `MastodonClient` | Authenticate direct REST requests using external configuration; enforce request limit, timeout and safe errors |
| Mapper and text converter | Validate full responses and turn post HTML into readable text |
| Domain models | Hold immutable post metadata, snapshots, scores, and frequency results without REST dependencies |
| Analysis services | Compute from already-cached post text without HTTP calls |
| Twirl views | Display escaped values, forms, numbered navigation, analyses and errors |

## Request paths

1. **Search:** validate → cache lookup → asynchronous API request only on a miss →
   map the full response → retain the snapshot → render results and readability.
2. **Older results:** retrieve the source snapshot → use its last post ID as
   `max_id` → reuse or fetch the older page → redirect to its saved-page URL.
3. **Details or statistics:** retrieve the exact snapshot → compute locally →
   render the analysis. Expired snapshots return 410 and are never silently refetched.

The cache key is instance + normalized hashtag + cursor. Failed loads are removed;
concurrent identical queries share a pending request. Analysis is limited to the
page being viewed. Numbered navigation is display context, not a total-result count.
No database or user session is required. Restarting the app discards cached pages.

## Routes

| Method and path | Purpose |
| --- | --- |
| `GET /` | Search form |
| `GET /search?hashtag=java` | First search page |
| `GET /results/:id` | Exact saved snapshot |
| `GET /results/:id/older` | Retrieve older results and redirect |
| `GET /results/:id/posts/:postId` | One saved post and its readability |
| `GET /results/:id/words` | Word statistics for the saved page |
| `GET /assets/*file` | Play's built-in static asset handler |

Saved-page, older-page, details and statistics routes accept an optional
`pageNumber`, defaulting to 1. The application controller is the sole handwritten
controller; Play provides its own asset controller.

## Delivery 2 evolution

The current `Post` model and analyzers contain no REST response types. A future
streaming adapter can map new events into the same domain values. Subscription
lifecycle, event ordering, incremental aggregation, and browser updates would need
new components; replacing one request method alone would not provide streaming.
Immutable snapshots can continue to define a stable analysis context while a
separate live view changes. Delivery 1 implements no application actors, WebSockets,
or streaming API. Play's internal runtime is not an application actor design.

See [the detailed design](DESIGN.md) for validation, failure mapping, cache policy,
counting rules, formulas, and limitations.

## Delivery 2 phase 3 — Live search actors

Each connection will spawn a UserSessionActor with its own event recipient.
It validates Search messages, records normalized terms, and starts a supervisor
for the active hashtag. Starting another valid search stops the previous
supervisor, clears delivered IDs, and advances a generation counter that
filters late replies. Session events carry history, ordered posts, or a safe
error. Stopping the session terminates its children and cancels their timers.

LiveSearchSupervisor starts one TimelineWorker for each fetch. The worker
sends an asynchronous result through its mailbox and terminates after reporting
the outcome. The supervisor owns the cursor and schedules the next worker
after completion. On transient failures it retains the cursor and doubles
the retry delay up to 32 polling intervals, respecting longer Retry-After
values. Authentication or configuration errors stop that search. The user
session remains available for further searches.

## Delivery 2 phase 4 — Individual analysis actors

Play injects one AnalysisActors instance per application. It starts the typed
ReadabilityActor and WordStatisticsActor inside Play's ActorSystem. The controller
first obtains a SearchPage, then asynchronously asks for an analysis of that
snapshot. Results and cached-page views request per-post scores. Post details
request a post and its score together. A missing ID gets a controlled 404 reply
and the actor can answer the next request. The statistics view requests counts
for the supplied snapshot. Both actors reuse their D1 calculators, including
the Java Streams word-counting pipeline. A five-second ask timeout bounds the
controller's wait for a local actor reply.

## Delivery 2 phase 5 — Live browser search

Submitting the hashtag form opens a same-origin text WebSocket at
`/ws/search`. Further searches reuse that connection. Play's ActorFlow
creates a bridge and typed session for each accepted socket. The browser
sends the hashtag as a text frame. The bridge returns JSON events:

| Event | Browser behavior |
| --- | --- |
| started | Show the normalized hashtag and session history and clear the previous feed. |
| posts | Render the initial batch or place the entire update above existing cards, newest first within the batch. |
| problem | Display the safe error and indicate when the supervisor is retrying. |

Post content and author fields render as DOM text. The bridge forwards original
links validated by the server mapper. Closing the stream stops its actors.
Submitting another search after a disconnect opens a new session. The ordinary
GET form remains available when JavaScript is disabled. Phase 6 connects incoming batches to saved revisions and analysis links.

## Delivery 2 phase 6 — Saved live revisions

The connection bridge retains the current feed in display order. Each initial
or subsequent batch publishes an immutable SearchPage in the shared cache and
includes its saved-page, word-statistics and older-page URLs in the socket
event. The browser updates all detail links to the displayed revision. A copied
URL continues to identify its original revision until cache expiry or eviction.

Older navigation uses the oldest post in the seed, or the first incoming post
after an empty seed. Inserting new posts preserves that boundary. Older pages
share the underlying hashtag/cursor fetch; each navigation entry retains its
exact parent ID for the Previous link. Live revisions and navigation entries
share the existing 100-entry, ten-minute cache with ordinary searches.
