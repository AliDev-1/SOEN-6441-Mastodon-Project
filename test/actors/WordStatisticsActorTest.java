package actors;

import java.time.Instant;
import java.util.List;
import models.Post;
import models.SearchPage;
import models.WordStatistics;
import org.apache.pekko.actor.testkit.typed.javadsl.ActorTestKit;
import org.junit.Test;
import services.WordStatisticsService;
import static org.junit.Assert.*;

/** Checks word-count replies and isolation between snapshots. AI assistance with test design.
 * @author Nabeel Ali */
public class WordStatisticsActorTest {
    /** Creates the JUnit fixture.
     * @author Nabeel Ali */
    public WordStatisticsActorTest() { }

    /** Checks exact counts and that the next request starts from its own page.
     * @author Nabeel Ali */
    @Test public void countsOnlyTheRequestedPage() {
        var kit = ActorTestKit.create();
        try {
            var actor = kit.spawn(WordStatisticsActor.create(new WordStatisticsService()));
            var replies = kit.<WordStatistics>createTestProbe();
            var post = new Post("p", "Author", "author", Instant.EPOCH, "en",
                    "Cat cat dog", "https://example.org/post", "public");
            actor.tell(new WordStatisticsActor.Analyze(new SearchPage("one", "java", "", List.of(post)), replies.ref()));
            var result = replies.receiveMessage();
            assertEquals(3, result.getTotalWords());
            assertEquals(2, result.getUniqueWords());
            assertEquals("cat", result.getFrequencies().getFirst().getWord());
            assertEquals(2, result.getFrequencies().getFirst().getCount());
            assertEquals("dog", result.getFrequencies().getLast().getWord());
            assertEquals(1, result.getFrequencies().getLast().getCount());

            actor.tell(new WordStatisticsActor.Analyze(new SearchPage("two", "java", "", List.of()), replies.ref()));
            assertEquals(0, replies.receiveMessage().getTotalWords());
        } finally {
            kit.shutdownTestKit();
        }
    }
}
