package actors;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import models.Post;
import models.Readability;
import models.SearchPage;
import org.apache.pekko.actor.testkit.typed.javadsl.ActorTestKit;
import org.apache.pekko.pattern.StatusReply;
import org.junit.Test;
import services.MastodonException;
import services.ReadabilityService;
import static org.junit.Assert.*;

/** Checks asynchronous overview and detail replies with Java Typed TestKit. AI assistance with test design.
 * @author Nabeel Ali */
public class ReadabilityActorTest {
    /** Creates the JUnit fixture.
     * @author Nabeel Ali */
    public ReadabilityActorTest() { }

    /** Uses an independently scored sentence and checks recovery after a missing ID.
     * @author Nabeel Ali */
    @Test public void scoresTheRequestedSnapshot() {
        var kit = ActorTestKit.create();
        try {
            var actor = kit.spawn(ReadabilityActor.create(new ReadabilityService()));
            var overview = kit.<Map<String, Readability>>createTestProbe();
            var details = kit.<StatusReply<ReadabilityActor.ScoredPost>>createTestProbe();
            var post = new Post("p", "Author", "author", Instant.EPOCH, "en",
                    "The cat sat on the mat.", "https://example.org/post", "public");
            var page = new SearchPage("snapshot", "java", "", List.of(post));

            actor.tell(new ReadabilityActor.Overview(page, overview.ref()));
            var scores = overview.receiveMessage();
            assertEquals(1, scores.size());
            assertEquals(116.145, scores.get("p").getReadingEase(), 0.000001);

            actor.tell(new ReadabilityActor.Detail(page, "missing", details.ref()));
            assertEquals(404, ((MastodonException) details.receiveMessage().getError()).getStatus());
            actor.tell(new ReadabilityActor.Detail(page, "p", details.ref()));
            var detail = details.receiveMessage().getValue();
            assertSame(post, detail.post());
            assertEquals(6, detail.score().getWords());
            assertEquals(1, detail.score().getSentences());
            assertEquals(6, detail.score().getSyllables());
            assertEquals(-1.45, detail.score().getGradeLevel(), 0.000001);
        } finally {
            kit.shutdownTestKit();
        }
    }
}
