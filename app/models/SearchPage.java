package models;

import java.util.Comparator;
import java.util.List;
import java.util.Objects;

/**
 * An immutable snapshot shared by result display and later analyses.
 * <p>AI assistance: implementation support for Phase 5 cached page values and Phase 7 pagination.</p>
 * @author Nabeel Ali
 */
public final class SearchPage {
    /** Identifies this particular response, even after the same query is refreshed. */
    private final String id;
    /** Stores the normalized search term. */
    private final String hashtag;
    /** Stores the requested cursor; empty means the first page. */
    private final String cursor;
    /** Boundary used to browse posts older than this snapshot. */
    private final String oldestId;
    /** Snapshot from which this older page was requested. */
    private final String parentId;
    /** Stores the posts in display order. */
    private final List<Post> posts;

    /**
     * Creates a snapshot with a defensive copy of the posts.
     * @param id the unique snapshot identifier
     * @param hashtag the normalized term
     * @param cursor the requested cursor
     * @param posts the retrieved posts
     * @author Nabeel Ali
     */
    public SearchPage(String id, String hashtag, String cursor, List<Post> posts) {
        this(id, hashtag, cursor, newestFirst(posts), posts.isEmpty() ? "" : posts.getLast().getId(), "");
    }

    /** Creates an immutable revision with explicit navigation boundaries.
     * @param id snapshot identifier
     * @param hashtag normalized search
     * @param cursor requested boundary
     * @param posts posts in display order
     * @param oldestId oldest post even when newer posts have been appended
     * @param parentId originating snapshot for backward navigation
     * @author Nabeel Ali */
    public SearchPage(String id, String hashtag, String cursor, List<Post> posts, String oldestId, String parentId) {
        this.oldestId = oldestId;
        this.parentId = parentId;
        // Immutable values prevent callers from changing a shared result.
        this.id = Objects.requireNonNull(id, "id");
        this.hashtag = Objects.requireNonNull(hashtag, "hashtag");
        this.cursor = Objects.requireNonNull(cursor, "cursor");
        this.posts = List.copyOf(posts);
    }

    /** Orders one incoming batch by publication time.
     * @param posts posts from the timeline
     * @return posts ordered newest first
     * @author Nabeel Ali */
    public static List<Post> newestFirst(List<Post> posts) {
        return posts.stream()
                .sorted(Comparator.comparing(Post::getCreatedAt).reversed()).toList();
    }

    /** Returns the snapshot identifier.
     * @return the snapshot identifier
     * @author Nabeel Ali
     */
    public String getId() { return id; }

    /** Returns the normalized hashtag.
     * @return the normalized hashtag
     * @author Nabeel Ali
     */
    public String getHashtag() { return hashtag; }

    /** Returns the requested cursor.
     * @return the requested cursor
     * @author Nabeel Ali
     */
    public String getCursor() { return cursor; }

    /** Returns the cached posts.
     * @return the unmodifiable posts in newest-first display order
     * @author Nabeel Ali
     */
    public List<Post> getPosts() { return posts; }
    /**
     * Returns the last post ID as the older-page cursor, unless no progress is possible.
     * @return an opaque cursor, or an empty string when navigation should stop
     * @author Nabeel Ali
     */
    public String getNextCursor() {
        return oldestId.equals(cursor) ? "" : oldestId;
    }

    /** Returns the originating snapshot for an older page.
     * @return parent snapshot identifier, or empty for a first page
     * @author Nabeel Ali */
    public String getParentId() { return parentId; }
}
