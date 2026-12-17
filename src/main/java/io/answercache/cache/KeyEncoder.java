package io.answercache.cache;

import io.answercache.embedding.Embedder;

import java.util.List;

/** Turns a conversation turn into a unit-length cache key. */
public class KeyEncoder {
    /** How many earlier user turns go into the key. Older turns rarely change what the latest one means. */
    public static final int CONTEXT_TURNS = 2;

    private final Embedder embedder;
    private final KeyStrategy strategy;

    public KeyEncoder(Embedder embedder, KeyStrategy strategy) {
        this.embedder = embedder;
        this.strategy = strategy;
    }

    public KeyStrategy strategy() {
        return strategy;
    }

    public float[] encode(List<String> priorUserTurns, String query) {
        if (query == null || query.isBlank()) {
            throw new IllegalArgumentException("query must not be blank");
        }
        return switch (strategy) {
            case QUERY -> Vectors.normalize(embedder.embed(query));
            case CONTEXT -> Vectors.normalize(embedder.embed(contextText(priorUserTurns, query)));
            case BLEND -> Vectors.blend(Vectors.normalize(embedder.embed(query)),
                    Vectors.normalize(embedder.embed(contextText(priorUserTurns, query))));
        };
    }

    /** The last {@link #CONTEXT_TURNS} user turns and the query, oldest first. */
    public static String contextText(List<String> priorUserTurns, String query) {
        if (priorUserTurns == null || priorUserTurns.isEmpty()) {
            return query;
        }
        List<String> recent = priorUserTurns.subList(Math.max(0, priorUserTurns.size() - CONTEXT_TURNS),
                priorUserTurns.size());
        return String.join(" ", recent) + " " + query;
    }
}
