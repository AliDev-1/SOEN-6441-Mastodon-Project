package actors;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import models.Post;
import org.apache.pekko.actor.testkit.typed.javadsl.ActorTestKit;
import org.apache.pekko.actor.testkit.typed.javadsl.ManualTime;
import org.apache.pekko.actor.testkit.typed.javadsl.TestProbe;
import org.junit.After;
import org.junit.Test;
import services.MastodonClient;
import services.MastodonException;
import static org.junit.Assert.*;
import static org.mockito.Mockito.*;

/** Runs the three production actors in an isolated ActorSystem with a controlled clock.
 * AI assistance with actor test design.
 * @author Nabeel Ali */
public class LiveSessionTest {
    /** Normal polling interval. */
    private static final Duration INTERVAL = Duration.ofSeconds(5);
    /** ActorSystem owned by this test. */
    private final ActorTestKit kit = ActorTestKit.create(ManualTime.config().withFallback(
            com.typesafe.config.ConfigFactory.parseString("mastodon.live.poll-interval = 5 seconds")));
    /** Virtual timer scheduler. */
    private final ManualTime clock = ManualTime.get(kit.system());
    /** Synthetic network boundary. */
    private final MastodonClient client = mock(MastodonClient.class);
    /** Events destined for one browser. */
    private final TestProbe<UserSessionActor.Event> out = kit.createTestProbe();

    /** Creates an isolated fixture.
     * @author Nabeel Ali */
    public LiveSessionTest() { }

    /** Releases actors and scheduler after each case.
     * @author Nabeel Ali */
    @After public void close() { kit.shutdownTestKit(); }

    /** Builds a synthetic post.
     * @param id opaque cursor
     * @return fixture
     * @author Nabeel Ali */
    private Post post(String id) {
        return new Post(id, "Author", "author", Instant.EPOCH, "en", "Cat", "https://example.org", "public");
    }

    /** Checks per-connection history, validation, obsolete generations and disconnect.
     * @author Nabeel Ali */
    @Test public void isolatesSessionsAndSwitchesSearch() {
        var other = kit.<UserSessionActor.Event>createTestProbe();
        var a = kit.spawn(UserSessionActor.create(client, out.ref()));
        var b = kit.spawn(UserSessionActor.create(client, INTERVAL, other.ref()));
        var pending = new CompletableFuture<List<Post>>();
        when(client.fetchLatest(anyString())).thenReturn(pending);
        a.tell(new UserSessionActor.Search("#bad"));
        assertFalse(out.expectMessageClass(UserSessionActor.Problem.class).retrying());
        a.tell(new UserSessionActor.Search("Java"));
        out.expectMessage(new UserSessionActor.Started("java", List.of("java")));
        b.tell(new UserSessionActor.Search("cats"));
        other.expectMessage(new UserSessionActor.Started("cats", List.of("cats")));
        a.tell(new UserSessionActor.Search("birds"));
        var started = out.expectMessageClass(UserSessionActor.Started.class);
        assertEquals("birds", started.hashtag());
        assertEquals(List.of("java", "birds"), started.history());
        a.tell(new UserSessionActor.Update(1, new UserSessionActor.Problem("obsolete", false)));
        verify(client, timeout(2000)).fetchLatest("birds");
        clock.timePasses(INTERVAL.multipliedBy(4));
        verify(client, times(1)).fetchLatest("birds");
        kit.stop(b);
        pending.complete(List.of());
        out.expectMessage(new UserSessionActor.Posts(true, List.of()));
        other.expectNoMessage();
        kit.stop(a);
        clock.timePasses(INTERVAL.multipliedBy(2));
        verify(client, never()).fetchNewer(anyString(), anyString());
    }

    /** Verifies seed ordering, repeated IDs, cursor advancement and idle polls.
     * @author Nabeel Ali */
    @Test public void appendsOnlyNewIds() {
        var first = post("b");
        var older = post("a");
        var next = post("c");
        when(client.fetchLatest("java")).thenReturn(CompletableFuture.completedFuture(List.of(first, older)));
        when(client.fetchNewer("java", "b")).thenReturn(CompletableFuture.completedFuture(List.of(first, next)));
        when(client.fetchNewer("java", "c")).thenReturn(CompletableFuture.completedFuture(List.of()));
        var actor = kit.spawn(UserSessionActor.create(client, out.ref()));
        actor.tell(new UserSessionActor.Search("java"));
        out.expectMessageClass(UserSessionActor.Started.class);
        out.expectMessage(new UserSessionActor.Posts(true, List.of(first, older)));
        clock.timePasses(INTERVAL);
        out.expectMessage(new UserSessionActor.Posts(false, List.of(next)));
        clock.timePasses(INTERVAL);
        verify(client, timeout(2000)).fetchNewer("java", "c");
        out.expectNoMessage();
    }

    /** Resumes a failed update from the same cursor and allows a fresh search after authentication failure.
     * @author Nabeel Ali */
    @Test public void preservesCursorAndSessionAcrossFailures() {
        var old = post("opaque:start");
        var next = post("opaque:next");
        when(client.fetchLatest("java")).thenReturn(CompletableFuture.completedFuture(List.of(old)));
        when(client.fetchNewer("java", old.getId())).thenReturn(
                CompletableFuture.failedFuture(new MastodonException(504, "Timed out")),
                CompletableFuture.completedFuture(List.of(next)));
        when(client.fetchNewer("java", next.getId())).thenReturn(CompletableFuture.failedFuture(
                new MastodonException(502, "Check credentials", false, Duration.ZERO)));
        when(client.fetchLatest("music")).thenReturn(CompletableFuture.completedFuture(List.of()));
        var actor = kit.spawn(UserSessionActor.create(client, out.ref()));
        actor.tell(new UserSessionActor.Search("java"));
        out.expectMessageClass(UserSessionActor.Started.class);
        out.expectMessage(new UserSessionActor.Posts(true, List.of(old)));
        clock.timePasses(INTERVAL);
        out.expectMessage(new UserSessionActor.Problem("Timed out", true));
        clock.timePasses(INTERVAL);
        out.expectMessage(new UserSessionActor.Posts(false, List.of(next)));
        verify(client, times(2)).fetchNewer("java", old.getId());
        clock.timePasses(INTERVAL);
        out.expectMessage(new UserSessionActor.Problem("Check credentials", false));
        actor.tell(new UserSessionActor.Search("music"));
        out.expectMessage(new UserSessionActor.Started("music", List.of("java", "music")));
        out.expectMessage(new UserSessionActor.Posts(true, List.of()));
    }

    /** Checks backoff, server-directed waits, recovery and permanent failures.
     * @author Nabeel Ali */
    @Test public void supervisesFailedFetches() {
        var limited = new MastodonException(503, "Rate limited", true, INTERVAL.multipliedBy(3));
        when(client.fetchLatest("java")).thenReturn(
                CompletableFuture.failedFuture(new CompletionException(limited)),
                CompletableFuture.failedFuture(new IllegalStateException("private")),
                CompletableFuture.completedFuture(List.of()));
        when(client.fetchNewer("java", "0")).thenReturn(CompletableFuture.failedFuture(
                new MastodonException(502, "Check credentials", false, Duration.ZERO)));
        var actor = kit.spawn(UserSessionActor.create(client, out.ref()));
        actor.tell(new UserSessionActor.Search("java"));
        out.expectMessageClass(UserSessionActor.Started.class);
        var problem = out.expectMessageClass(UserSessionActor.Problem.class);
        assertTrue(problem.retrying());
        assertEquals("Rate limited", problem.message());
        clock.expectNoMessageFor(INTERVAL.multipliedBy(2), out);
        clock.timePasses(INTERVAL);
        out.expectMessage(new UserSessionActor.Problem("Unable to retrieve live posts.", true));
        clock.expectNoMessageFor(INTERVAL, out);
        clock.timePasses(INTERVAL);
        out.expectMessage(new UserSessionActor.Posts(true, List.of()));
        clock.timePasses(INTERVAL);
        out.expectMessage(new UserSessionActor.Problem("Check credentials", false));
        clock.expectNoMessageFor(INTERVAL.multipliedBy(32), out);
        verify(client).fetchNewer("java", "0");
    }
}
