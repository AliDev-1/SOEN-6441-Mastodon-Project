package actors;

import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.CompletionStage;
import models.Readability;
import models.SearchPage;
import models.WordStatistics;
import org.apache.pekko.actor.ActorSystem;
import org.apache.pekko.actor.typed.ActorRef;
import org.apache.pekko.actor.typed.Props;
import org.apache.pekko.actor.typed.Scheduler;
import org.apache.pekko.actor.typed.javadsl.Adapter;
import org.apache.pekko.actor.typed.javadsl.AskPattern;
import services.ReadabilityService;
import services.WordStatisticsService;

/** Connects Play requests to application-owned typed analysis actors. AI assistance with D2 wiring.
 * @author Nabeel Ali */
@Singleton
public final class AnalysisActors {
    /** Maximum wait for a local analysis reply. */
    private static final Duration TIMEOUT = Duration.ofSeconds(5);
    /** Play's scheduler manages request timeouts. */
    private final Scheduler scheduler;
    /** Processes readability requests. */
    private final ActorRef<ReadabilityActor.Command> readability;
    /** Processes word counting requests. */
    private final ActorRef<WordStatisticsActor.Analyze> statistics;

    /** Starts one stateless actor per task in Play's existing ActorSystem.
     * @param system Play-managed system
     * @param scores readability calculator
     * @param words word counter
     * @author Nabeel Ali */
    @Inject
    public AnalysisActors(ActorSystem system, ReadabilityService scores, WordStatisticsService words) {
        var typed = Adapter.toTyped(system);
        scheduler = typed.scheduler();
        readability = typed.systemActorOf(ReadabilityActor.create(scores), "readability", Props.empty());
        statistics = typed.systemActorOf(WordStatisticsActor.create(words), "word-statistics", Props.empty());
    }

    /** Requests scores for the results view.
     * @param page displayed snapshot
     * @return asynchronous scores by ID
     * @author Nabeel Ali */
    public CompletionStage<Map<String, Readability>> overview(SearchPage page) {
        return AskPattern.ask(readability, reply -> new ReadabilityActor.Overview(page, reply), TIMEOUT, scheduler);
    }

    /** Requests the selected post, propagating a controlled lookup error.
     * @param page displayed snapshot
     * @param id selected post
     * @return asynchronous detail
     * @author Nabeel Ali */
    public CompletionStage<ReadabilityActor.ScoredPost> detail(SearchPage page, String id) {
        return AskPattern.askWithStatus(readability, reply -> new ReadabilityActor.Detail(page, id, reply), TIMEOUT, scheduler);
    }

    /** Requests ordered frequencies for the statistics view.
     * @param page displayed snapshot
     * @return asynchronous counts
     * @author Nabeel Ali */
    public CompletionStage<WordStatistics> words(SearchPage page) {
        return AskPattern.ask(statistics, reply -> new WordStatisticsActor.Analyze(page, reply), TIMEOUT, scheduler);
    }
}
