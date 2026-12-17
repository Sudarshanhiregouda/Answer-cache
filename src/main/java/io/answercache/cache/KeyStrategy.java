package io.answercache.cache;

/** What a cache key is built from. */
public enum KeyStrategy {
    /** The latest user message only, as most semantic caches do. Blind to "and in Go?" follow-ups. */
    QUERY,
    /** The latest message with the previous user turns in front of it, embedded as one text. */
    CONTEXT,
    /** The mean of the QUERY and CONTEXT similarities, so wording and context both count. */
    BLEND
}
