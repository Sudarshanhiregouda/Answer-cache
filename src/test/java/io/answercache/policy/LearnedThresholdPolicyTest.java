package io.answercache.policy;

import io.answercache.cache.Entry;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;

class LearnedThresholdPolicyTest {
    private static Entry entry(long id) {
        return new Entry(id, new float[]{1}, "a" + id);
    }

    @Test
    void servesNothingUntilItHasEvidence() {
        LearnedThresholdPolicy p = new LearnedThresholdPolicy(0.02, 0.05, 1);
        assertThat(p.decide(entry(1), 1.0)).isEqualTo(Decision.MISS);
    }

    @Test
    void thresholdSitsWhereWrongAnswersStayUnderTarget() {
        // above 0.9 the nearest answer is always right, below it always wrong; 2,000 requests
        List<double[]> labels = new ArrayList<>();
        for (int i = 0; i < 2000; i++) {
            double s = 0.80 + 0.2 * (i % 200) / 200.0;
            labels.add(new double[]{s, s >= 0.9 ? 1 : 0, 1});
        }
        double strict = LearnedThresholdPolicy.fitGlobal(labels, 0.005);
        double loose = LearnedThresholdPolicy.fitGlobal(labels, 0.05);
        assertThat(strict).isBetween(0.89, 0.91);
        assertThat(loose).isLessThan(strict).isGreaterThan(0.85);
    }

    @Test
    void policyLearnsToServeWhileKeepingWrongAnswersUnderTarget() {
        // requests arrive with similarity uniform in [0.8, 1.0]; the nearest answer is right iff s >= 0.9
        LearnedThresholdPolicy p = new LearnedThresholdPolicy(0.02, 0.05, 1);
        java.util.Random rnd = new java.util.Random(7);
        int served = 0, wrong = 0, n = 20_000;
        for (int i = 0; i < n; i++) {
            double s = 0.8 + 0.2 * rnd.nextDouble();
            Entry e = entry(1000 + i);
            Decision d = p.decide(e, s);
            if (d == Decision.SERVE) {
                served++;
                if (s < 0.9) {
                    wrong++;
                }
            } else {
                p.observe(e, s, s >= 0.9);
            }
        }
        assertThat((double) wrong / n).isLessThanOrEqualTo(0.02);
        assertThat((double) served / n).isGreaterThan(0.3); // the best possible is 0.5
        assertThat(p.globalThreshold()).isBetween(0.88, 1.0);
    }

    @Test
    void entryThatWasWrongForANearIdenticalRequestNeverServesAgain() {
        LearnedThresholdPolicy p = new LearnedThresholdPolicy(0.5, 0.05, 1);
        for (int i = 0; i < 40; i++) {
            p.observe(entry(100 + i), 0.95, true);
        }
        Entry ambiguous = entry(1);
        assertThat(p.servingThreshold(ambiguous)).isLessThanOrEqualTo(0.95);
        p.observe(ambiguous, 0.999, false);
        assertThat(p.servingThreshold(ambiguous)).isGreaterThan(1.0);
        assertThat(p.decide(ambiguous, 1.0)).isEqualTo(Decision.MISS);

        Entry other = entry(2);
        p.observe(other, 0.96, false);
        assertThat(p.servingThreshold(other)).isCloseTo(0.965, within(1e-9));
    }

    @Test
    void wilsonUpperBoundIsAboveTheObservedRateAndShrinksWithData() {
        double small = LearnedThresholdPolicy.wilsonUpper(0.01, 50);
        double large = LearnedThresholdPolicy.wilsonUpper(0.01, 5000);
        assertThat(small).isGreaterThan(large).isGreaterThan(0.01);
        assertThat(LearnedThresholdPolicy.wilsonUpper(0, 1000)).isBetween(0.0, 0.005);
    }

    @Test
    void exploredLabelsCountForTheHitsThatWereNotChecked() {
        List<double[]> labels = new ArrayList<>();
        for (int i = 0; i < 1000; i++) {
            labels.add(new double[]{0.5, 1, 1}); // misses, irrelevant to the high band
        }
        labels.add(new double[]{0.95, 0, 20}); // one explored wrong answer stands for 20 requests
        for (int i = 0; i < 60; i++) {
            labels.add(new double[]{0.95, 1, 20});
        }
        // 20 wrong out of ~2220 weighted requests is about 0.9%, so a 1% target is not met but 5% is
        assertThat(LearnedThresholdPolicy.fitGlobal(labels, 0.01)).isGreaterThan(1.0);
        assertThat(LearnedThresholdPolicy.fitGlobal(labels, 0.05)).isLessThanOrEqualTo(0.95);
    }

    @Test
    void validatesArguments() {
        assertThatThrownBy(() -> new LearnedThresholdPolicy(0, 0.05, 1)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new LearnedThresholdPolicy(0.02, 0, 1)).isInstanceOf(IllegalArgumentException.class);
    }
}
