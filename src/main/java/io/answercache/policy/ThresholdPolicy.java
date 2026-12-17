package io.answercache.policy;

import io.answercache.cache.Entry;

/** Decides whether the nearest cached answer is good enough for a request at a given similarity. */
public interface ThresholdPolicy {
    Decision decide(Entry nearest, double similarity);

    /** Called when the model was asked anyway, with whether the nearest entry's answer matched it. */
    void observe(Entry nearest, double similarity, boolean correct);

    String describe();
}
