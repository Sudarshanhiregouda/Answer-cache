package io.answercache.cache;

import io.answercache.policy.Decision;
import io.answercache.policy.FixedThresholdPolicy;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SemanticCacheTest {
    private static float[] key(float... v) {
        return Vectors.normalize(v);
    }

    @Test
    void servesNearestAnswerAboveThreshold() {
        SemanticCache cache = new SemanticCache(new FixedThresholdPolicy(0.9));
        assertThat(cache.lookup(key(1, 0)).decision()).isEqualTo(Decision.MISS);
        cache.record(key(1, 0), "answer A", null, 0);
        cache.record(key(0, 1), "answer B", null, 0);

        SemanticCache.Lookup near = cache.lookup(key(1, 0.1f));
        assertThat(near.hit()).isTrue();
        assertThat(near.nearest().answer()).isEqualTo("answer A");

        SemanticCache.Lookup far = cache.lookup(key(1, 1));
        assertThat(far.hit()).isFalse();
        assertThat(cache.served()).isEqualTo(1);
        assertThat(cache.lookups()).isEqualTo(3);
    }

    @Test
    void sameAnswerIsAPositiveLabelAndStoresNothingNew() {
        SemanticCache cache = new SemanticCache(new FixedThresholdPolicy(0.99));
        Entry a = cache.insert(key(1, 0), "Use sorted(xs)");
        SemanticCache.Recorded same = cache.record(key(1, 0.2f), "  use SORTED(xs) ", a, 0.98);
        assertThat(same.matchedNearest()).isTrue();
        assertThat(same.inserted()).isFalse();
        assertThat(cache.size()).isEqualTo(1);

        SemanticCache.Recorded different = cache.record(key(1, 0.2f), "Use Collections.sort(xs)", a, 0.98);
        assertThat(different.inserted()).isTrue();
        assertThat(cache.size()).isEqualTo(2);
        assertThat(cache.find(different.entry().id()).answer()).isEqualTo("Use Collections.sort(xs)");
    }

    @Test
    void rejectsBlankAnswers() {
        SemanticCache cache = new SemanticCache(new FixedThresholdPolicy(0.9));
        assertThatThrownBy(() -> cache.record(key(1, 0), " ", null, 0)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void dropsTheOldestEntryPastTheCap() {
        SemanticCache cache = new SemanticCache(new FixedThresholdPolicy(0.9), 2);
        Entry first = cache.insert(key(1, 0), "a");
        cache.insert(key(0, 1), "b");
        cache.insert(key(1, 1), "c");
        assertThat(cache.size()).isEqualTo(2);
        assertThat(cache.find(first.id())).isNull();
    }
}
