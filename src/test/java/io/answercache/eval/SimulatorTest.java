package io.answercache.eval;

import io.answercache.cache.Vectors;
import io.answercache.policy.FixedThresholdPolicy;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class SimulatorTest {
    @Test
    void identicalWordsWithDifferentIntentsBecomeWrongAnswers() {
        // two conversations ask "and in Go?" after different questions; a query-only key cannot tell them apart
        List<EvalRequest> stream = List.of(
                new EvalRequest("1", List.of("sort a list in Python"), "and in Go?", "sort:Go", "switch_subject"),
                new EvalRequest("2", List.of("read a file in Python"), "and in Go?", "read:Go", "switch_subject"),
                new EvalRequest("3", List.of(), "sort a list in Go", "sort:Go", "standalone"));
        float[] same = Vectors.normalize(new float[]{1, 0});
        float[] other = Vectors.normalize(new float[]{0, 1});
        Simulator.Result r = Simulator.run(stream, List.of(same, same, other), new FixedThresholdPolicy(0.9));
        assertThat(r.served()).isEqualTo(1);
        assertThat(r.wrong()).isEqualTo(1);
        assertThat(r.modelCalls()).isEqualTo(2);
        assertThat(r.errorRate()).isEqualTo(1 / 3.0);
        assertThat(r.byKind().get("switch_subject")).containsExactly(2, 1, 1);
    }
}
