package controllers;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import java.net.http.WebSocket;
import java.net.http.WebSocketHandshakeException;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import com.fasterxml.jackson.databind.JsonNode;
import models.Post;
import org.junit.Test;
import play.inject.guice.GuiceApplicationBuilder;
import play.libs.Json;
import play.test.TestServer;
import services.MastodonClient;
import static org.junit.Assert.*;
import static org.mockito.Mockito.*;
import static play.inject.Bindings.bind;

/** Exercises the real browser socket endpoint with a Guice-injected API double.
 * AI assistance with WebSocket test design.
 * @author Nabeel Ali */
public class LiveSocketTest {
    /** Creates an isolated test fixture.
     * @author Nabeel Ali */
    public LiveSocketTest() { }

    /** Collects complete JSON messages with a bounded wait.
     * @author Nabeel Ali */
    private static final class Inbox implements WebSocket.Listener {
        /** Queue for complete frames. */
        private final BlockingQueue<String> frames = new LinkedBlockingQueue<>();
        /** Accumulates fragments until the message is complete. */
        private final StringBuilder text = new StringBuilder();
        /** Creates a socket listener.
         * @author Nabeel Ali */
        private Inbox() { }
        /** Receives text fragments and requests the next one.
         * @param socket client socket
         * @param data text fragment
         * @param last whether this completes the message
         * @return completed processing signal
         * @author Nabeel Ali */
        @Override public CompletableFuture<Void> onText(WebSocket socket, CharSequence data, boolean last) {
            text.append(data);
            if (last) {
                frames.add(text.toString());
                text.setLength(0);
            }
            socket.request(1);
            return CompletableFuture.completedFuture(null);
        }
        /** Reads the next event.
         * @return JSON event
         * @throws InterruptedException if interrupted
         * @author Nabeel Ali */
        private JsonNode next() throws InterruptedException {
            String frame = frames.poll(5, TimeUnit.SECONDS);
            assertNotNull("Timed out waiting for a server push", frame);
            return Json.parse(frame);
        }
    }

    /** Checks origin rejection, spontaneous updates, validation and search switching.
     * @throws Exception if transport or event delivery fails
     * @author Nabeel Ali */
    @Test public void receivesUpdatesOnOneSocket() throws Exception {
        var api = mock(MastodonClient.class);
        var seed = new Post("1", "Alice", "alice", Instant.EPOCH, "en", "<script>text</script>",
                "https://example.org/1", "public");
        var newer = new Post("2", "Bob", "bob", Instant.EPOCH.minusSeconds(1), "en", "New", "https://example.org/2", "public");
        var seeds = new java.util.ArrayList<Post>();
        seeds.add(seed);
        for (int index = 1; index < 10; index++) {
            seeds.add(new Post("older-" + index, "A", "a", Instant.EPOCH.minusSeconds(2), "en", "Cat", "https://example.org", "public"));
        }
        var last = new Post("3", "C", "c", Instant.EPOCH.plusSeconds(1), "en", "Bird", "https://example.org/3", "public");
        when(api.fetchLatest("java")).thenReturn(CompletableFuture.completedFuture(seeds));
        when(api.fetchNewer("java", "1")).thenReturn(CompletableFuture.completedFuture(List.of(seed, newer, last)));
        when(api.fetchNewer("java", "3")).thenReturn(new CompletableFuture<>());
        when(api.fetchPosts("java", "older-9")).thenReturn(CompletableFuture.completedFuture(List.of()));
        when(api.fetchLatest("music")).thenReturn(CompletableFuture.completedFuture(List.of()));
        when(api.fetchNewer("music", "0")).thenReturn(new CompletableFuture<>());
        var app = new GuiceApplicationBuilder().configure("mastodon.live.poll-interval", "100 ms")
                .overrides(bind(MastodonClient.class).toInstance(api)).build();
        var server = new TestServer(0, app);
        server.start();
        try (var http = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NORMAL).build()) {
            String host = "localhost:" + server.getRunningHttpPort().orElseThrow();
            URI uri = URI.create("ws://" + host + "/ws/search");
            var inbox = new Inbox();
            var rejected = assertThrows(CompletionException.class, () -> http.newWebSocketBuilder()
                    .header("Origin", "http://elsewhere.example").buildAsync(uri, inbox).join());
            assertEquals(403, ((WebSocketHandshakeException) rejected.getCause()).getResponse().statusCode());
            var socket = http.newWebSocketBuilder().header("Origin", "http://" + host).buildAsync(uri, inbox).join();
            try {
                socket.sendText("Java", true).join();
                assertEquals("java", inbox.next().get("hashtag").asText());
                var initial = inbox.next();
                assertTrue(initial.get("initial").asBoolean());
                assertEquals(seed.getContent(), initial.at("/posts/0/content").asText());
                var pushed = inbox.next();
                assertFalse(pushed.get("initial").asBoolean());
                assertEquals(10, initial.get("posts").size());
                assertEquals(2, pushed.get("posts").size());
                assertEquals("3", pushed.at("/posts/0/id").asText());
                assertEquals(0, pushed.at("/posts/0/position").intValue());
                assertEquals("2", pushed.at("/posts/1/id").asText());
                assertEquals(2, pushed.at("/posts/1/position").intValue());
                // Follow actual links after the push; the earlier revision still has its original ten posts.
                URI base = URI.create("http://" + host);
                var before = get(http, base.resolve(initial.get("savedUrl").asText()));
                var after = get(http, base.resolve(pushed.get("savedUrl").asText()));
                assertEquals(10, before.select("article.post").size());
                assertEquals(12, after.select("article.post").size());
                assertEquals("Bird", after.select(".post-content").first().text());
                var words = get(http, base.resolve(pushed.get("wordsUrl").asText()));
                assertTrue(words.select("tbody th").eachText().contains("bird"));
                assertFalse(get(http, base.resolve(initial.get("wordsUrl").asText()))
                        .select("tbody th").eachText().contains("bird"));
                var detail = get(http, base.resolve(after.select(".details-link").first().attr("href")));
                assertEquals("Bird", detail.selectFirst(".post-content").text());
                for (var revision : List.of(initial, pushed)) {
                    var older = get(http, base.resolve(revision.get("olderUrl").asText()));
                    assertEquals(revision.get("savedUrl").asText(), older.selectFirst(".previous-page").attr("href"));
                }
                verify(api, times(1)).fetchPosts("java", "older-9");
                socket.sendText("#", true).join();
                assertEquals("problem", inbox.next().get("type").asText());
                socket.sendText("Music", true).join();
                assertEquals(Json.toJson(List.of("java", "music")), inbox.next().get("history"));
                assertEquals(0, inbox.next().get("posts").size());
            } finally {
                socket.abort();
            }
        } finally {
            server.stop();
        }
    }

    /** Loads a saved route over HTTP, following older-page redirects.
     * @param client test HTTP client
     * @param uri URL from the server
     * @return parsed successful response
     * @throws Exception if the request fails
     * @author Nabeel Ali */
    private Document get(HttpClient client, URI uri) throws Exception {
        var response = client.send(HttpRequest.newBuilder(uri).GET().build(), HttpResponse.BodyHandlers.ofString());
        assertEquals(200, response.statusCode());
        return Jsoup.parse(response.body());
    }
}
