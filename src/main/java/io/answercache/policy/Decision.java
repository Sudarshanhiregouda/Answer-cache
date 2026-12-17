package io.answercache.policy;

public enum Decision {
    /** Return the cached answer. */
    SERVE,
    /** Call the model; the cached answer is not trusted at this similarity. */
    MISS,
    /** The cached answer would be served, but call the model anyway to check it and learn. */
    EXPLORE
}
