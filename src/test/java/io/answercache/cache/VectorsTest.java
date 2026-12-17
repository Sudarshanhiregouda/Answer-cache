package io.answercache.cache;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

class VectorsTest {
    @Test
    void blendedDotIsMeanOfBothCosines() {
        float[] q1 = Vectors.normalize(new float[]{1, 0});
        float[] q2 = Vectors.normalize(new float[]{1, 1});
        float[] c1 = Vectors.normalize(new float[]{0, 1});
        float[] c2 = Vectors.normalize(new float[]{0, 1});
        double expected = (Vectors.dot(q1, q2) + Vectors.dot(c1, c2)) / 2;
        assertThat(Vectors.dot(Vectors.blend(q1, c1), Vectors.blend(q2, c2))).isCloseTo(expected, within(1e-6));
    }

    @Test
    void normalizeHandlesZero() {
        assertThat(Vectors.normalize(new float[]{0, 0})).containsExactly(0f, 0f);
    }

    @Test
    void contextTextKeepsTheLastTwoUserTurns() {
        assertThat(KeyEncoder.contextText(List.of("a", "b", "c"), "and in Go?")).isEqualTo("b c and in Go?");
        assertThat(KeyEncoder.contextText(List.of(), "hello")).isEqualTo("hello");
        assertThat(KeyEncoder.contextText(null, "hello")).isEqualTo("hello");
    }
}
