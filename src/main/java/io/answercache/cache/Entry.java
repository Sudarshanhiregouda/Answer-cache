package io.answercache.cache;

import java.util.ArrayList;
import java.util.List;

/**
 * One cached answer. Besides the key and answer it keeps what the cache has learned about this entry:
 * every time a nearby request was checked against the real model, the similarity and whether this
 * entry's answer would have been right.
 */
public class Entry {
    private final long id;
    private final float[] key;
    private final String answer;
    private final List<Observation> observations = new ArrayList<>();
    private long served;
    /** Per-entry threshold state, owned by the policy. */
    private Object policyState;

    public record Observation(double similarity, boolean correct) {
    }

    public Entry(long id, float[] key, String answer) {
        this.id = id;
        this.key = key;
        this.answer = answer;
    }

    public long id() {
        return id;
    }

    public float[] key() {
        return key;
    }

    public String answer() {
        return answer;
    }

    public synchronized void addObservation(double similarity, boolean correct) {
        observations.add(new Observation(similarity, correct));
    }

    public synchronized List<Observation> observations() {
        return List.copyOf(observations);
    }

    public synchronized void markServed() {
        served++;
    }

    public synchronized long served() {
        return served;
    }

    public synchronized Object policyState() {
        return policyState;
    }

    public synchronized void policyState(Object state) {
        this.policyState = state;
    }
}
