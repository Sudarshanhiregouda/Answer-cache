package io.answercache.policy;

import io.answercache.cache.Entry;

/** The usual semantic cache rule: serve when similarity is at least one global threshold. */
public class FixedThresholdPolicy implements ThresholdPolicy {
    private final double threshold;

    public FixedThresholdPolicy(double threshold) {
        if (threshold < -1 || threshold > 1) {
            throw new IllegalArgumentException("threshold must be a cosine similarity between -1 and 1");
        }
        this.threshold = threshold;
    }

    @Override
    public Decision decide(Entry nearest, double similarity) {
        return similarity >= threshold ? Decision.SERVE : Decision.MISS;
    }

    @Override
    public void observe(Entry nearest, double similarity, boolean correct) {
        // a fixed threshold learns nothing
    }

    @Override
    public String describe() {
        return String.format("fixed(%.2f)", threshold);
    }
}
