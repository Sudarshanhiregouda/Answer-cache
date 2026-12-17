package io.answercache.policy;

import io.answercache.cache.Entry;
import io.answercache.cache.Entry.Observation;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Random;

/**
 * Learns where to set the similarity threshold from the cache's own traffic, aiming for a target
 * wrong-answer rate delta: the share of all requests that get a wrong cached answer.
 *
 * <p>Every time the model is called anyway, the cache learns how similar the request was to its
 * nearest entry and whether that entry's answer would have been right. Two rules use those labels:
 * <ol>
 *   <li><b>Global threshold.</b> The lowest similarity t such that the one-sided 95% Wilson upper bound
 *   on the share of requests at or above t whose nearest answer was wrong is at most delta. It starts
 *   above 1 (serve nothing), so early traffic is all misses and every miss is a label.</li>
 *   <li><b>Per-entry veto.</b> An entry whose answer was ever wrong for a request at similarity s will
 *   not serve at s or below. An entry that was wrong for a near-identical key never serves again.
 *   This is what catches "and in Go?": the same words that need a different answer in each
 *   conversation.</li>
 * </ol>
 * Above the threshold a share {@code exploreRate} of would-be hits is still sent to the model.
 * Those labels are weighted by 1 / exploreRate, because they stand for all the hits not checked.
 *
 * <p>vCache (Schroeder et al., ICLR 2026) fits a per-entry sigmoid with a formal error guarantee
 * under independent requests. This policy is simpler and makes no formal guarantee; the evaluation
 * reports how close it gets to the target.
 */
public class LearnedThresholdPolicy implements ThresholdPolicy {
    private static final int MIN_LABELS = 30;
    private static final int REFIT_EVERY = 10;
    private static final double Z = 1.645;
    private static final double VETO_MARGIN = 0.005;
    private static final double NEAR_IDENTICAL = 0.995;

    private final double delta;
    private final double exploreRate;
    private final Random random;
    private final int maxLabels;
    private final Deque<double[]> labels = new ArrayDeque<>(); // {similarity, correct ? 1 : 0, weight}
    private double globalThreshold = 1.0 + 1e-9;
    private int sinceRefit;

    private record Veto(double above) {
    }

    public LearnedThresholdPolicy(double delta, double exploreRate, long seed) {
        this(delta, exploreRate, seed, Integer.MAX_VALUE);
    }

    /** Keeps only the newest {@code maxLabels} labels, so memory and refit time stay bounded. */
    public LearnedThresholdPolicy(double delta, double exploreRate, long seed, int maxLabels) {
        if (maxLabels < MIN_LABELS) {
            throw new IllegalArgumentException("maxLabels must be at least " + MIN_LABELS);
        }
        this.maxLabels = maxLabels;
        if (delta <= 0 || delta >= 1) {
            throw new IllegalArgumentException("delta must be between 0 and 1");
        }
        if (exploreRate <= 0 || exploreRate > 1) {
            throw new IllegalArgumentException("exploreRate must be above 0 and at most 1");
        }
        this.delta = delta;
        this.exploreRate = exploreRate;
        this.random = new Random(seed);
    }

    @Override
    public synchronized Decision decide(Entry nearest, double similarity) {
        if (similarity < servingThreshold(nearest)) {
            return Decision.MISS;
        }
        return random.nextDouble() < exploreRate ? Decision.EXPLORE : Decision.SERVE;
    }

    /** The lowest similarity at which this entry's answer is served (above 1 means never). */
    public synchronized double servingThreshold(Entry entry) {
        double t = globalThreshold;
        if (entry.policyState() instanceof Veto v) {
            t = Math.max(t, v.above());
        }
        return t;
    }

    @Override
    public synchronized void observe(Entry nearest, double similarity, boolean correct) {
        boolean wasExplore = similarity >= servingThreshold(nearest);
        nearest.addObservation(similarity, correct);
        labels.addLast(new double[]{similarity, correct ? 1 : 0, wasExplore ? 1 / exploreRate : 1});
        if (labels.size() > maxLabels) {
            labels.removeFirst();
        }
        if (!correct) {
            double above = similarity >= NEAR_IDENTICAL ? 2.0 : similarity + VETO_MARGIN;
            double current = nearest.policyState() instanceof Veto v ? v.above() : Double.NEGATIVE_INFINITY;
            nearest.policyState(new Veto(Math.max(current, above)));
        }
        if (++sinceRefit >= REFIT_EVERY) {
            sinceRefit = 0;
            globalThreshold = fitGlobal(new ArrayList<>(labels), delta);
        }
    }

    /**
     * Scans labels from most to least similar and returns the lowest similarity t for which the upper
     * bound on the weighted share of all labelled requests that would get a wrong answer (similarity at
     * or above t, wrong label) is at most delta, or just above 1 if none is. Weights make the labels
     * stand for all traffic: misses are labelled every time, hits only when explored.
     */
    static double fitGlobal(List<double[]> labels, double delta) {
        if (labels.size() < MIN_LABELS) {
            return 1.0 + 1e-9;
        }
        double total = 0, total2 = 0;
        for (double[] l : labels) {
            total += l[2];
            total2 += l[2] * l[2];
        }
        double effectiveN = total * total / total2;
        List<double[]> sorted = new ArrayList<>(labels);
        sorted.sort((a, b) -> Double.compare(b[0], a[0]));
        double wrong = 0;
        double best = 1.0 + 1e-9;
        for (int i = 0; i < sorted.size(); i++) {
            double[] l = sorted.get(i);
            wrong += l[2] * (1 - l[1]);
            boolean lastOfTies = i + 1 == sorted.size() || sorted.get(i + 1)[0] < l[0];
            if (lastOfTies) {
                if (wilsonUpper(wrong / total, effectiveN) > delta) {
                    break;
                }
                best = l[0];
            }
        }
        return best;
    }

    /** One-sided 95% Wilson score upper bound for a proportion p seen over n trials. */
    static double wilsonUpper(double p, double n) {
        double z2 = Z * Z;
        double centre = p + z2 / (2 * n);
        double margin = Z * Math.sqrt(p * (1 - p) / n + z2 / (4 * n * n));
        return (centre + margin) / (1 + z2 / n);
    }

    public synchronized double globalThreshold() {
        return globalThreshold;
    }

    public synchronized int labelCount() {
        return labels.size();
    }

    @Override
    public String describe() {
        return String.format("learned(delta=%.2f, explore=%.2f)", delta, exploreRate);
    }
}
