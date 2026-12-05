package controllers;

import java.net.URI;
import java.net.http.HttpClient;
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
        var newer = new Post("2", "Bob", "bob", Instant.EPOCH, "en", "New", "https://example.org/2", "public");
        when(api.fetchLatest("java")).thenReturn(CompletableFuture.completedFuture(List.of(seed)));
        when(api.fetchNewer("java", "1")).thenReturn(CompletableFuture.completedFuture(List.of(seed, newer)));
        when(api.fetchNewer("java", "2")).thenReturn(new CompletableFuture<>());
        when(api.fetchLatest("music")).thenReturn(CompletableFuture.completedFuture(List.of()));
        when(api.fetchNewer("music", "0")).thenReturn(new CompletableFuture<>());
        var app = new GuiceApplicationBuilder().configure("mastodon.live.poll-interval", "100 ms")
                .overrides(bind(MastodonClient.class).toInstance(api)).build();
        var server = new TestServer(0, app);
        server.start();
        try (var http = HttpClient.newHttpClient()) {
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
                assertEquals(1, pushed.get("posts").size());
                assertEquals("2", pushed.at("/posts/0/id").asText());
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
}
