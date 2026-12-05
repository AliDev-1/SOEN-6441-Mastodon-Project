package actors;

import java.time.Duration;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import models.Post;
import org.apache.pekko.actor.typed.ActorRef;
import org.apache.pekko.actor.typed.Behavior;
import org.apache.pekko.actor.typed.javadsl.Behaviors;
import services.MastodonClient;
import services.MastodonException;
import services.SearchInput;

/** Holds one connection's search history and delivered IDs.
 * @author Nabeel Ali */
public final class UserSessionActor {
    /** Used by the behavior factory.
     * @author Nabeel Ali */
    private UserSessionActor() { }

    /** Messages accepted by the session.
     * @author Nabeel Ali */
    public interface Command { }
    /** Starts a new search.
     * @param hashtag browser input
     * @author Nabeel Ali */
    public record Search(String hashtag) implements Command { }
    /** Events for the connection.
     * @author Nabeel Ali */
    public interface Event { }
    /** Opens a fresh feed with a snapshot of this connection's history.
     * @param hashtag normalized tag
     * @param history successful search terms in submission order
     * @author Nabeel Ali */
    public record Started(String hashtag, List<String> history) implements Event { }
    /** Delivers the initial results or newly appended posts.
     * @param initial whether this is the initial batch
     * @param posts ordered posts
     * @author Nabeel Ali */
    public record Posts(boolean initial, List<Post> posts) implements Event { }
    /** Reports a safe error.
     * @param message explanation
     * @param retrying whether polling will resume
     * @author Nabeel Ali */
    public record Problem(String message, boolean retrying) implements Event { }
    /** Tags worker events with their originating search.
     * @param generation search sequence
     * @param event outbound event
     * @author Nabeel Ali */
    record Update(long generation, Event event) implements Command { }

    /** Normalized hashtags in submission order. */
    private final List<String> history = new ArrayList<>();
    /** IDs already emitted for this search. */
    private final Set<String> delivered = new HashSet<>();
    /** Sequence for rejecting superseded replies. */
    private long generation;
    /** Current child supervisor. */
    private ActorRef<LiveSearchSupervisor.Command> active;

    /** Creates a session using the polling interval configured for the application.
     * @param client injected API client
     * @param output connection's event recipient
     * @return session behavior
     * @author Nabeel Ali */
    public static Behavior<Command> create(MastodonClient client, ActorRef<Event> output) {
        return Behaviors.setup(context -> create(client,
                context.getSystem().settings().config().getDuration("mastodon.live.poll-interval"), output));
    }

    /** Creates state inside each spawned behavior.
     * @param client API client
     * @param interval normal poll delay
     * @param output connection's event recipient
     * @return session behavior
     * @author Nabeel Ali */
    static Behavior<Command> create(MastodonClient client, Duration interval, ActorRef<Event> output) {
        return Behaviors.setup(context -> {
            var session = new UserSessionActor();
            var input = new SearchInput();
            return Behaviors.receive(Command.class)
                    .onMessage(Search.class, search -> {
                        try {
                            String tag = input.hashtag(search.hashtag());
                            if (session.active != null) {
                                context.stop(session.active);
                            }
                            session.history.add(tag);
                            session.delivered.clear();
                            output.tell(new Started(tag, List.copyOf(session.history)));
                            session.active = context.spawnAnonymous(LiveSearchSupervisor.create(
                                    client, interval, tag, ++session.generation, context.getSelf()));
                        } catch (MastodonException invalid) {
                            output.tell(new Problem(invalid.getMessage(), false));
                        }
                        return Behaviors.same();
                    })
                    .onMessage(Update.class, update -> {
                        // Late replies from a previous search must never enter the new feed.
                        if (update.generation() == session.generation) {
                            if (update.event() instanceof Posts batch) {
                                var unseen = batch.posts().stream()
                                        .filter(post -> session.delivered.add(post.getId())).toList();
                                if (batch.initial() || !unseen.isEmpty()) {
                                    output.tell(new Posts(batch.initial(), unseen));
                                }
                            } else {
                                output.tell(update.event());
                            }
                        }
                        return Behaviors.same();
                    }).build();
        });
    }
}
