package actors;

import com.fasterxml.jackson.databind.node.ObjectNode;
import models.Post;
import services.SearchService;
import controllers.routes;
import java.util.ArrayList;
import java.util.List;
import java.util.HashSet;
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

    /** Cache shared with HTTP navigation and analysis routes. */
    private final SearchService searches;
    /** Per-connection feed, copied by SearchPage on publication. */
    private final List<Post> displayed = new ArrayList<>();
    /** Current normalized search term. */
    private String hashtag;
    /** Oldest post in this feed, retained as newer batches arrive. */
    private String oldestId = "";

    /** Constructs a socket bridge and its session child.
     * @param output Play's outgoing stream
     * @param client application API client
     * @param searches shared snapshot cache
     * @author Nabeel Ali */
    private LiveSocketBridge(ActorRef output, MastodonClient client, SearchService searches) {
        this.output = output;
        this.searches = searches;
        session = Adapter.spawn(getContext(), UserSessionActor.create(client, Adapter.toTyped(getSelf())), "session");
    }

    /** Creates fresh actors for each accepted connection.
     * @param output outgoing stream
     * @param client API client
     * @param searches shared snapshot cache
     * @return actor factory
     * @author Nabeel Ali */
    public static Props props(ActorRef output, MastodonClient client, SearchService searches) {
        return Props.create(LiveSocketBridge.class, () -> new LiveSocketBridge(output, client, searches));
    }

    /** Translates text searches and session events into the wire protocol.
     * @return message handlers
     * @author Nabeel Ali */
    @Override public Receive createReceive() {
        return receiveBuilder()
                .match(String.class, tag -> session.tell(new UserSessionActor.Search(tag)))
                .match(UserSessionActor.Started.class, event -> {
                    displayed.clear();
                    oldestId = "";
                    hashtag = event.hashtag();
                    var json = Json.newObject().put("type", "started").put("hashtag", event.hashtag());
                    json.set("history", Json.toJson(event.history()));
                    send(json);
                })
                .match(UserSessionActor.Posts.class, event -> {
                    var json = Json.newObject().put("type", "posts").put("initial", event.initial());
                    // Seeds are newest first. Updates after an empty seed arrive oldest first.
                    if (displayed.isEmpty() && !event.posts().isEmpty()) {
                        oldestId = (event.initial() ? event.posts().getLast() : event.posts().getFirst()).getId();
                    }
                    // For equal publication times, prefer the newer timeline entry.
                    displayed.addAll(0, event.initial() ? event.posts() : event.posts().reversed());
                    var revision = searches.saveLive(hashtag, displayed, oldestId);
                    json.put("savedUrl", routes.ApplicationController.cached(revision.getId(), 1).url());
                    json.put("wordsUrl", routes.ApplicationController.words(revision.getId(), 1).url());
                    json.put("olderUrl", routes.ApplicationController.older(revision.getId(), 1).url());
                    var posts = json.putArray("posts");
                    // Send only new cards, with their positions in the sorted snapshot.
                    var incoming = new HashSet<>(event.posts());
                    for (int index = 0; index < revision.getPosts().size(); index++) {
                        Post post = revision.getPosts().get(index);
                        if (!incoming.contains(post)) continue;
                        posts.addObject().put("position", index).put("id", post.getId()).put("author", post.getAuthorName())
                                .put("handle", post.getAuthorHandle()).put("date", post.getCreatedAt().toString())
                                .put("publicationLabel", post.getPublicationLabel())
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
