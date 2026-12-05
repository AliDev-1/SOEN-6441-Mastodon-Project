package actors;

import com.fasterxml.jackson.databind.node.ObjectNode;
import models.Post;
import org.apache.pekko.actor.AbstractActor;
import org.apache.pekko.actor.ActorRef;
import org.apache.pekko.actor.Props;
import org.apache.pekko.actor.typed.javadsl.Adapter;
import play.libs.Json;
import services.MastodonClient;

/** Connects Play's ActorFlow to one typed session per socket. AI assistance with D2 WebSocket wiring.
 * @author Nabeel Ali */
public final class LiveSocketBridge extends AbstractActor {
    /** The stream actor serializes outgoing text frames in mailbox order. */
    private final ActorRef output;
    /** This child and its polling workers stop when ActorFlow closes the connection. */
    private final org.apache.pekko.actor.typed.ActorRef<UserSessionActor.Command> session;

    /** Constructs a socket bridge and its session child.
     * @param output Play's outgoing stream
     * @param client application API client
     * @author Nabeel Ali */
    private LiveSocketBridge(ActorRef output, MastodonClient client) {
        this.output = output;
        session = Adapter.spawn(getContext(), UserSessionActor.create(client, Adapter.toTyped(getSelf())), "session");
    }

    /** Creates fresh actors for each accepted connection.
     * @param output outgoing stream
     * @param client API client
     * @return actor factory
     * @author Nabeel Ali */
    public static Props props(ActorRef output, MastodonClient client) {
        return Props.create(LiveSocketBridge.class, () -> new LiveSocketBridge(output, client));
    }

    /** Translates text searches and session events into the wire protocol.
     * @return message handlers
     * @author Nabeel Ali */
    @Override public Receive createReceive() {
        return receiveBuilder()
                .match(String.class, tag -> session.tell(new UserSessionActor.Search(tag)))
                .match(UserSessionActor.Started.class, event -> {
                    var json = Json.newObject().put("type", "started").put("hashtag", event.hashtag());
                    json.set("history", Json.toJson(event.history()));
                    send(json);
                })
                .match(UserSessionActor.Posts.class, event -> {
                    var json = Json.newObject().put("type", "posts").put("initial", event.initial());
                    var posts = json.putArray("posts");
                    for (Post post : event.posts()) {
                        posts.addObject().put("id", post.getId()).put("author", post.getAuthorName())
                                .put("handle", post.getAuthorHandle()).put("date", post.getCreatedAt().toString())
                                .put("language", post.getLanguage()).put("visibility", post.getVisibility())
                                .put("content", post.getContent()).put("url", post.getUrl());
                    }
                    send(json);
                })
                .match(UserSessionActor.Problem.class, event -> send(Json.newObject().put("type", "problem")
                        .put("message", event.message()).put("retrying", event.retrying())))
                .build();
    }

    /** Emits one JSON text frame.
     * @param event serialized event fields
     * @author Nabeel Ali */
    private void send(ObjectNode event) {
        output.tell(event.toString(), getSelf());
    }
}
