package actors;

import java.time.Duration;
import java.util.concurrent.CompletionException;
import org.apache.pekko.actor.typed.ActorRef;
import org.apache.pekko.actor.typed.Behavior;
import org.apache.pekko.actor.typed.javadsl.Behaviors;
import services.MastodonClient;
import services.MastodonException;

/** Supervises timeline fetches and preserves the cursor across retries.
 * @author Nabeel Ali */
final class LiveSearchSupervisor {
    /** Used by the behavior factory.
     * @author Nabeel Ali */
    private LiveSearchSupervisor() { }

    /** Internal polling and completion messages.
     * @author Nabeel Ali */
    interface Command { }
    /** Starts the next worker after the previous request completes.
     * @author Nabeel Ali */
    private enum Poll implements Command {
        /** Trigger the next fetch. */
        NOW
    }

    /** Newest ID accepted by this search. */
    private String cursor;
    /** Consecutive retries, capped at five doublings. */
    private int failures;

    /** Creates the owner of a single search and its timers.
     * @param client injected API client
     * @param interval configured polling interval
     * @param tag normalized hashtag
     * @param generation search sequence
     * @param session user session
     * @return supervisor behavior
     * @author Nabeel Ali */
    static Behavior<Command> create(MastodonClient client, Duration interval, String tag,
                                    long generation, ActorRef<UserSessionActor.Command> session) {
        return Behaviors.setup(context -> Behaviors.withTimers(timers -> {
            var state = new LiveSearchSupervisor();
            context.getSelf().tell(Poll.NOW);
            return Behaviors.receive(Command.class)
                    .onMessage(Poll.class, poll -> {
                        context.spawnAnonymous(TimelineWorker.create(client, tag, state.cursor, context.getSelf()));
                        return Behaviors.same();
                    })
                    .onMessage(TimelineWorker.Result.class, result -> {
                        Throwable failure = result.failure();
                        while (failure instanceof CompletionException && failure.getCause() != null) {
                            failure = failure.getCause();
                        }
                        Duration delay = interval;
                        UserSessionActor.Event event;
                        if (failure == null) {
                            boolean initial = state.cursor == null;
                            var posts = result.posts();
                            event = new UserSessionActor.Posts(initial, posts);
                            if (!posts.isEmpty()) {
                                state.cursor = (initial ? posts.getFirst() : posts.getLast()).getId();
                            } else if (initial) {
                                // Mastodon's lower bound lets an initially empty feed catch up in batches.
                                state.cursor = "0";
                            }
                            state.failures = 0;
                        } else {
                            var error = failure instanceof MastodonException known ? known :
                                    new MastodonException(503, "Unable to retrieve live posts.");
                            event = new UserSessionActor.Problem(error.getMessage(), error.retryable());
                            if (!error.retryable()) {
                                session.tell(new UserSessionActor.Update(generation, event));
                                return Behaviors.stopped();
                            }
                            delay = interval.multipliedBy(1L << Math.min(state.failures, 5));
                            state.failures = Math.min(state.failures + 1, 5);
                            if (error.retryAfter().compareTo(delay) > 0) {
                                delay = error.retryAfter();
                            }
                        }
                        timers.startSingleTimer(Poll.NOW, delay);
                        session.tell(new UserSessionActor.Update(generation, event));
                        return Behaviors.same();
                    }).build();
        }));
    }
}
