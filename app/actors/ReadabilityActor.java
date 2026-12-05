package actors;

import java.util.Map;
import models.Post;
import models.Readability;
import models.SearchPage;
import org.apache.pekko.actor.typed.ActorRef;
import org.apache.pekko.actor.typed.Behavior;
import org.apache.pekko.actor.typed.javadsl.Behaviors;
import org.apache.pekko.pattern.StatusReply;
import services.MastodonException;
import services.ReadabilityService;

/** Calculates readability from the requested snapshot.
 * @author Nabeel Ali */
public final class ReadabilityActor {
    /** Provides a behavior through the factory.
     * @author Nabeel Ali */
    private ReadabilityActor() { }

    /** Requests accepted by the readability actor.
     * @author Nabeel Ali */
    public interface Command { }

    /** Requests scores indexed by post ID.
     * @param page cached snapshot
     * @param replyTo recipient of the scores
     * @author Nabeel Ali */
    public record Overview(SearchPage page, ActorRef<Map<String, Readability>> replyTo) implements Command { }

    /** Requests one post and its score.
     * @param page cached snapshot
     * @param postId selected post ID
     * @param replyTo recipient of the result or lookup failure
     * @author Nabeel Ali */
    public record Detail(SearchPage page, String postId, ActorRef<StatusReply<ScoredPost>> replyTo) implements Command { }

    /** Holds the selected post with its calculated score.
     * @param post cached post
     * @param score calculated score
     * @author Nabeel Ali */
    public record ScoredPost(Post post, Readability score) { }

    /** Reuses the D1 calculator for both views.
     * @param service local readability calculator
     * @return typed actor behavior
     * @author Nabeel Ali */
    public static Behavior<Command> create(ReadabilityService service) {
        return Behaviors.receive(Command.class)
                .onMessage(Overview.class, request -> {
                    request.replyTo().tell(service.analyzePage(request.page()));
                    return Behaviors.same();
                })
                .onMessage(Detail.class, request -> {
                    // A missing post is an ordinary lookup failure. Keep serving the next request.
                    try {
                        Post post = service.findPost(request.page(), request.postId());
                        request.replyTo().tell(StatusReply.success(new ScoredPost(post, service.analyze(post))));
                    } catch (MastodonException missing) {
                        request.replyTo().tell(StatusReply.error(missing));
                    }
                    return Behaviors.same();
                }).build();
    }
}
