package actors;

import models.SearchPage;
import models.WordStatistics;
import org.apache.pekko.actor.typed.ActorRef;
import org.apache.pekko.actor.typed.Behavior;
import org.apache.pekko.actor.typed.javadsl.Behaviors;
import services.WordStatisticsService;

/** Computes word statistics for a single snapshot per message. AI assistance with D2 actor implementation.
 * @author Nabeel Ali */
public final class WordStatisticsActor {
    /** Provides a behavior through the factory.
     * @author Nabeel Ali */
    private WordStatisticsActor() { }

    /** Requests counts for the supplied page.
     * @param page cached snapshot
     * @param replyTo recipient of the ordered statistics */
    public record Analyze(SearchPage page, ActorRef<WordStatistics> replyTo) { }

    /** Delegates word counting to the D1 Streams implementation.
     * @param service local word statistics calculator
     * @return typed actor behavior
     * @author Nabeel Ali */
    public static Behavior<Analyze> create(WordStatisticsService service) {
        return Behaviors.receiveMessage(request -> {
            request.replyTo().tell(service.analyze(request.page()));
            return Behaviors.same();
        });
    }
}
