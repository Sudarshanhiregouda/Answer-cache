package io.answercache.eval;

import io.answercache.embedding.Embedder;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;

/** Embeds each distinct text once, so sweeping many policies over one stream stays fast. */
public class CachingEmbedder implements Embedder {
    private final Embedder delegate;
    private final Map<String, float[]> cache = new HashMap<>();

    public CachingEmbedder(Embedder delegate) {
        this.delegate = delegate;
    }

    public void warm(List<String> texts) {
        List<String> missing = new ArrayList<>(new LinkedHashSet<>(texts));
        missing.removeIf(cache::containsKey);
        List<float[]> vectors = delegate.embedAll(missing);
        for (int i = 0; i < missing.size(); i++) {
            cache.put(missing.get(i), vectors.get(i));
        }
    }

    @Override
    public int dimensions() {
        return delegate.dimensions();
    }

    @Override
    public float[] embed(String text) {
        return cache.computeIfAbsent(text, delegate::embed);
    }

    @Override
    public List<float[]> embedAll(List<String> texts) {
        warm(texts);
        return texts.stream().map(cache::get).toList();
    }
}
