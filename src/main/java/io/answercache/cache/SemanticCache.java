package io.answercache.cache;

import io.answercache.policy.Decision;
import io.answercache.policy.ThresholdPolicy;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.locks.ReadWriteLock;
import java.util.concurrent.locks.ReentrantReadWriteLock;

/**
 * An in-memory semantic cache with exact nearest-neighbour search. Exact search keeps results
 * reproducible; at tens of thousands of entries an ANN index (pgvector HNSW, Redis) takes over.
 * Past {@code maxEntries} the oldest entry is dropped, so memory stays bounded.
 */
public class SemanticCache {
    private final ThresholdPolicy policy;
    private final int maxEntries;
    private final Map<Long, Entry> entries = new LinkedHashMap<>();
    private final ReadWriteLock lock = new ReentrantReadWriteLock();
    private final AtomicLong ids = new AtomicLong();
    private final AtomicLong lookups = new AtomicLong();
    private final AtomicLong served = new AtomicLong();
    private final AtomicLong explored = new AtomicLong();

    public record Lookup(Entry nearest, double similarity, Decision decision) {
        public boolean hit() {
            return decision == Decision.SERVE;
        }
    }

    /** What happened when the model's real answer was recorded. */
    public record Recorded(Entry entry, boolean matchedNearest, boolean inserted) {
    }

    public SemanticCache(ThresholdPolicy policy) {
        this(policy, Integer.MAX_VALUE);
    }

    public SemanticCache(ThresholdPolicy policy, int maxEntries) {
        if (maxEntries < 1) {
            throw new IllegalArgumentException("maxEntries must be at least 1");
        }
        this.policy = policy;
        this.maxEntries = maxEntries;
    }

    public ThresholdPolicy policy() {
        return policy;
    }

    public Lookup lookup(float[] key) {
        lookups.incrementAndGet();
        Entry best = null;
        double bestSim = Double.NEGATIVE_INFINITY;
        lock.readLock().lock();
        try {
            for (Entry e : entries.values()) {
                double s = Vectors.dot(key, e.key());
                if (s > bestSim) {
                    bestSim = s;
                    best = e;
                }
            }
        } finally {
            lock.readLock().unlock();
        }
        if (best == null) {
            return new Lookup(null, 0, Decision.MISS);
        }
        Decision d = policy.decide(best, bestSim);
        if (d == Decision.SERVE) {
            served.incrementAndGet();
            best.markServed();
        } else if (d == Decision.EXPLORE) {
            explored.incrementAndGet();
        }
        return new Lookup(best, bestSim, d);
    }

    /**
     * Records the model's answer after a miss or an exploration. If the nearest entry already gave the
     * same answer, that is a positive example for its threshold and nothing new is stored; otherwise it
     * is a negative example and the new answer gets its own entry.
     */
    public Recorded record(float[] key, String answer, Entry nearest, double similarity) {
        if (answer == null || answer.isBlank()) {
            throw new IllegalArgumentException("answer must not be blank");
        }
        if (nearest != null) {
            boolean same = sameAnswer(nearest.answer(), answer);
            policy.observe(nearest, similarity, same);
            if (same) {
                return new Recorded(nearest, true, false);
            }
        }
        return new Recorded(insert(key, answer), false, true);
    }

    public Entry insert(float[] key, String answer) {
        Entry e = new Entry(ids.incrementAndGet(), key, answer);
        lock.writeLock().lock();
        try {
            entries.put(e.id(), e);
            if (entries.size() > maxEntries) {
                entries.remove(entries.keySet().iterator().next());
            }
        } finally {
            lock.writeLock().unlock();
        }
        return e;
    }

    public Entry find(long id) {
        lock.readLock().lock();
        try {
            return entries.get(id);
        } finally {
            lock.readLock().unlock();
        }
    }

    public int size() {
        lock.readLock().lock();
        try {
            return entries.size();
        } finally {
            lock.readLock().unlock();
        }
    }

    public long lookups() {
        return lookups.get();
    }

    public long served() {
        return served.get();
    }

    public long explored() {
        return explored.get();
    }

    /**
     * Whether two model answers count as the same. Exact match after trimming and case folding;
     * real model output needs an embedding or judge comparison, which is on the roadmap.
     */
    static boolean sameAnswer(String a, String b) {
        return normalize(a).equals(normalize(b));
    }

    private static String normalize(String s) {
        return s.strip().replaceAll("\\s+", " ").toLowerCase(Locale.ROOT);
    }
}
