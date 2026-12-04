package actors;

import java.util.List;
import models.Post;
import org.apache.pekko.actor.typed.ActorRef;
import org.apache.pekko.actor.typed.Behavior;
import org.apache.pekko.actor.typed.javadsl.Behaviors;
import services.MastodonClient;

/** Executes one asynchronous fetch for its supervisor. AI assistance with D2 actor implementation.
 * @author Nabeel Ali */
final class TimelineWorker {
    /** Used by the behavior factory.
     * @author Nabeel Ali */
    private TimelineWorker() { }

    /** Receives the API completion in the worker mailbox.
     * @param posts returned posts on success
     * @param failure exception on failure */
    record Result(List<Post> posts, Throwable failure) implements LiveSearchSupervisor.Command { }

    /** Starts a request immediately and forwards its outcome to the supervisor.
     * @param client API client
     * @param tag normalized hashtag
     * @param cursor null for the seed, otherwise the last delivered ID
     * @param parent supervisor
     * @return one-request behavior
     * @author Nabeel Ali */
    static Behavior<Result> create(MastodonClient client, String tag, String cursor,
                                   ActorRef<LiveSearchSupervisor.Command> parent) {
        return Behaviors.setup(context -> {
            var request = cursor == null ? client.fetchLatest(tag) : client.fetchNewer(tag, cursor);
            context.pipeToSelf(request, Result::new);
            return Behaviors.receiveMessage(result -> {
                parent.tell(result);
                return Behaviors.stopped();
            });
        });
    }
}
