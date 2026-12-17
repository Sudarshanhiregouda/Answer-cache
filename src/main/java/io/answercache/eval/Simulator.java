package io.answercache.eval;

import io.answercache.cache.SemanticCache;
import io.answercache.policy.Decision;
import io.answercache.policy.ThresholdPolicy;

import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Replays a request stream through a cache. The "model" is an oracle that answers with the request's
 * intent, so a served answer is wrong exactly when the cached entry belongs to another intent.
 */
public final class Simulator {
    private Simulator() {
    }

    public record Result(int requests, int served, int wrong, int modelCalls, int explored, int entries,
                         Map<String, int[]> byKind) {
        /** Share of requests answered from the cache, i.e. model calls saved. */
        public double hitRate() {
            return (double) served / requests;
        }

        /** Share of all requests that got a wrong answer. */
        public double errorRate() {
            return (double) wrong / requests;
        }

        /** Share of served answers that were right. */
        public double precision() {
            return served == 0 ? 1 : 1 - (double) wrong / served;
        }
    }

    /** {@code keys.get(i)} is the cache key of {@code requests.get(i)}. */
    public static Result run(List<EvalRequest> requests, List<float[]> keys, ThresholdPolicy policy) {
        if (requests.size() != keys.size()) {
            throw new IllegalArgumentException("one key per request");
        }
        SemanticCache cache = new SemanticCache(policy);
        int served = 0, wrong = 0, calls = 0, explored = 0;
        Map<String, int[]> byKind = new TreeMap<>(); // kind -> {requests, served, wrong}
        for (int i = 0; i < requests.size(); i++) {
            EvalRequest r = requests.get(i);
            int[] k = byKind.computeIfAbsent(r.kind(), x -> new int[3]);
            k[0]++;
            SemanticCache.Lookup l = cache.lookup(keys.get(i));
            if (l.decision() == Decision.SERVE) {
                served++;
                k[1]++;
                if (!l.nearest().answer().equals(r.intent())) {
                    wrong++;
                    k[2]++;
                }
                continue;
            }
            calls++;
            if (l.decision() == Decision.EXPLORE) {
                explored++;
            }
            cache.record(keys.get(i), r.intent(), l.nearest(), l.similarity());
        }
        return new Result(requests.size(), served, wrong, calls, explored, cache.size(), byKind);
    }
}
