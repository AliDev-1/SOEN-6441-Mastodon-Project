package services;

import com.typesafe.config.Config;
import java.net.URI;
import java.net.URLEncoder;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.LinkedHashMap;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.TimeoutException;
import javax.inject.Inject;
import javax.inject.Singleton;
import models.Post;
import play.libs.ws.WSClient;
import play.libs.ws.WSRequest;
import play.libs.ws.WSResponse;

/**
 * Retrieves one bounded Mastodon timeline page using non-blocking Play WS calls.
 *
 * <p>AI assistance: implementation support for Phase 4 asynchronous requests,
 * external configuration, controlled failures, and D2 live timeline pagination.</p>
 * @author Nabeel Ali
 */
@Singleton
public final class MastodonClient {
    /** Play owns this client's lifecycle. */
    private final WSClient ws;
    /** Maps response bodies to domain values. */
    private final MastodonPostMapper mapper;
    /** The externally configured instance origin. */
    private final String instance;
    /** The externally configured user token; never logged. */
    private final String token;

    /**
     * Injects the HTTP client, external settings, and post mapper.
     * @param ws the Play-managed HTTP client
     * @param config the application configuration
     * @param mapper the post response mapper
     * @author Nabeel Ali
     */
    @Inject
    public MastodonClient(WSClient ws, Config config, MastodonPostMapper mapper) {
        this.ws = ws;
        this.mapper = mapper;
        // Missing credentials must not prevent the home page from starting.
        instance = setting(config, "mastodon.instance");
        token = setting(config, "mastodon.accessToken");
    }

    /**
     * Fetches at most 40 posts without waiting for the network response.
     * The search service will apply full hashtag validation and caching.
     *
     * @param hashtag the hashtag without its leading hash
     * @param maxId an optional pagination cursor; null or blank means the first page
     * @return an asynchronous post list or a failed stage containing a safe error
     * @author Nabeel Ali
     */
    public CompletionStage<List<Post>> fetchPosts(String hashtag, String maxId) {
        return requestPage(hashtag, "max_id", maxId, 40);
    }

    /**
     * Loads the initial live results in Mastodon's newest-first order.
     * @param hashtag the validated hashtag
     * @return up to ten current posts
     * @author Nabeel Ali
     */
    public CompletionStage<List<Post>> fetchLatest(String hashtag) {
        return requestPage(hashtag, "min_id", null, 10);
    }

    /**
     * Collects updates after a known post in append order, oldest first.
     * Each invocation owns its partial results, so a failure can be retried
     * from the caller's original cursor.
     * @param hashtag the validated hashtag
     * @param newestId the opaque ID last delivered to the caller
     * @return the complete ordered batch
     * @author Nabeel Ali
     */
    public CompletionStage<List<Post>> fetchNewer(String hashtag, String newestId) {
        if (newestId == null || newestId.isBlank()) {
            return CompletableFuture.failedFuture(new MastodonException(400, "A live update cursor is required."));
        }
        return collectNewer(hashtag, newestId, newestId, new LinkedHashMap<>());
    }

    /**
     * Walks forward one asynchronous request at a time until the server has no more updates.
     * @param hashtag the validated hashtag
     * @param initialId the already delivered boundary
     * @param cursor the current page boundary
     * @param updates posts accumulated in append order
     * @return the complete batch
     * @author Nabeel Ali
     */
    private CompletionStage<List<Post>> collectNewer(String hashtag, String initialId, String cursor,
                                                      LinkedHashMap<String, Post> updates) {
        return requestPage(hashtag, "min_id", cursor, 40).thenCompose(page -> {
            // An empty or repeated page ends the scan, including on overlapping responses.
            if (page.isEmpty()) {
                return CompletableFuture.completedFuture(List.copyOf(updates.values()));
            }
            String next = page.getFirst().getId();
            if (next.equals(initialId) || updates.containsKey(next)) {
                return CompletableFuture.completedFuture(List.copyOf(updates.values()));
            }
            // Each page arrives newest first. Append its unseen posts in reverse order.
            for (Post post : page.reversed()) {
                if (!post.getId().equals(initialId)) {
                    updates.putIfAbsent(post.getId(), post);
                }
            }
            return collectNewer(hashtag, initialId, next, updates);
        });
    }

    /**
     * Builds a bounded timeline request with an optional pagination boundary.
     * @param hashtag the search term
     * @param direction the Mastodon cursor parameter
     * @param cursor the optional boundary
     * @param limit maximum accepted posts
     * @return a validated response page
     * @author Nabeel Ali
     */
    private CompletionStage<List<Post>> requestPage(String hashtag, String direction, String cursor, int limit) {
        try {
            if (hashtag == null || hashtag.isBlank()) {
                throw new MastodonException(400, "Enter a hashtag before searching.");
            }
            // Encode the path segment; user input cannot alter the API endpoint.
            String tag = URLEncoder.encode(hashtag, StandardCharsets.UTF_8).replace("+", "%20");
            WSRequest request = ws.url(origin() + "/api/v1/timelines/tag/" + tag)
                    .addHeader("Authorization", "Bearer " + token)
                    .addHeader("Accept", "application/json")
                    .addQueryParameter("limit", Integer.toString(limit))
                    .setRequestTimeout(Duration.ofSeconds(10))
                    .setFollowRedirects(false);
            if (cursor != null && !cursor.isBlank()) {
                request = request.addQueryParameter(direction, cursor);
            }
            // Redirects are disabled so credentials stay on the configured origin.
            return request.get().thenApply(response -> readResponse(response, limit)).exceptionally(failure -> {
                throw safeFailure(failure);
            });
        } catch (RuntimeException failure) {
            // Even a synchronous setup failure follows the asynchronous contract.
            return CompletableFuture.failedFuture(safeFailure(failure));
        }
    }

    /**
     * Reads an optional configuration string without printing its value.
     * @param config the application configuration
     * @param key the setting name
     * @return a trimmed setting or an empty string
     * @author Nabeel Ali
     */
    private String setting(Config config, String key) {
        return config.hasPath(key) ? config.getString(key).strip() : "";
    }

    /**
     * Validates the configured HTTPS origin before attaching authorization.
     * @return the instance origin without a trailing slash
     * @author Nabeel Ali
     */
    private String origin() {
        try {
            URI uri = URI.create(instance);
            if (token.isEmpty() || !"https".equalsIgnoreCase(uri.getScheme())
                    || uri.getHost() == null || uri.getRawUserInfo() != null
                    || uri.getRawQuery() != null || uri.getRawFragment() != null
                    || !List.of("", "/").contains(uri.getPath())) {
                throw new IllegalArgumentException();
            }
            return instance.endsWith("/") ? instance.substring(0, instance.length() - 1) : instance;
        } catch (IllegalArgumentException failure) {
            // Do not retain configuration values in the exception or its cause.
            throw new MastodonException(503, "Configure a valid Mastodon HTTPS instance and access token.", false, Duration.ZERO);
        }
    }

    /**
     * Maps successful content and translates upstream status codes.
     * @param response the completed HTTP response
     * @param limit the maximum requested page size
     * @return the parsed posts
     * @author Nabeel Ali
     */
    private List<Post> readResponse(WSResponse response, int limit) {
        // A timeline success is HTTP 200; other responses must not reach the mapper.
        switch (response.getStatus()) {
            case 200:
                try {
                    List<Post> posts = mapper.parse(response.getBody());
                    if (posts.size() > limit) {
                        throw new IllegalArgumentException();
                    }
                    return posts;
                } catch (IllegalArgumentException failure) {
                    throw new MastodonException(502, "Mastodon returned invalid post data.");
                }
            case 401:
            case 403:
                throw new MastodonException(502, "Mastodon authentication failed. Check the access token and read:statuses permission.", false, Duration.ZERO);
            case 429:
                throw new MastodonException(503, "Mastodon is rate limiting requests. Please try again later.",
                        true, retryDelay(response));
            case 503:
                throw new MastodonException(503, "Mastodon is temporarily unavailable. Please try again later.");
            case 504:
                throw new MastodonException(504, "Mastodon took too long to respond. Please try again later.");
            default:
                throw new MastodonException(502, "Unable to retrieve posts from Mastodon. Please try again later.");
        }
    }

    /** Reads Retry-After as seconds or an HTTP date.
     * @param response rate-limited response
     * @return minimum wait, or zero when the header is absent or invalid
     * @author Nabeel Ali */
    private Duration retryDelay(WSResponse response) {
        return response.getSingleHeader("Retry-After").map(value -> {
            try {
                return Duration.ofSeconds(Math.max(0, Long.parseLong(value)));
            } catch (NumberFormatException dateHeader) {
                try {
                    var date = java.time.ZonedDateTime.parse(value, java.time.format.DateTimeFormatter.RFC_1123_DATE_TIME);
                    return Duration.ofSeconds(Math.max(0, date.toEpochSecond() - java.time.Instant.now().getEpochSecond()));
                } catch (java.time.format.DateTimeParseException invalid) {
                    return Duration.ZERO;
                }
            }
        }).orElse(Duration.ZERO);
    }

    /**
     * Unwraps asynchronous failures and discards potentially sensitive raw details.
     * @param failure the failed operation
     * @return a controlled application error
     * @author Nabeel Ali
     */
    private MastodonException safeFailure(Throwable failure) {
        // CompletionStage can wrap the original failure in CompletionException.
        for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
            if (cause instanceof MastodonException known) {
                return known;
            }
            if (cause instanceof TimeoutException || cause instanceof SocketTimeoutException) {
                return new MastodonException(504, "Mastodon took too long to respond. Please try again later.");
            }
        }
        return new MastodonException(503, "Unable to connect to Mastodon. Please try again later.");
    }
}
