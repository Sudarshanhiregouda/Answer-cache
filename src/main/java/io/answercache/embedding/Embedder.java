package io.answercache.embedding;

import java.util.List;

/** Turns text into a fixed-size vector. Implementations must be thread-safe. */
public interface Embedder {
    int dimensions();

    float[] embed(String text);

    List<float[]> embedAll(List<String> texts);
}
