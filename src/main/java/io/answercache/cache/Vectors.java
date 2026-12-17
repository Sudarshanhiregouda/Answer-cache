package io.answercache.cache;

/** Small vector helpers. Keys are unit length, so cosine similarity is a dot product. */
public final class Vectors {
    private Vectors() {
    }

    public static float[] normalize(float[] v) {
        double norm = 0;
        for (float x : v) {
            norm += x * x;
        }
        norm = Math.sqrt(norm);
        float[] out = new float[v.length];
        if (norm == 0) {
            return out;
        }
        for (int i = 0; i < v.length; i++) {
            out[i] = (float) (v[i] / norm);
        }
        return out;
    }

    public static double dot(float[] a, float[] b) {
        if (a.length != b.length) {
            throw new IllegalArgumentException("Vector sizes differ: " + a.length + " and " + b.length);
        }
        double s = 0;
        for (int i = 0; i < a.length; i++) {
            s += a[i] * b[i];
        }
        return s;
    }

    /** Concatenates two unit vectors and rescales, so the dot product of two results is the mean of both cosines. */
    public static float[] blend(float[] a, float[] b) {
        float[] out = new float[a.length + b.length];
        float scale = (float) (1 / Math.sqrt(2));
        for (int i = 0; i < a.length; i++) {
            out[i] = a[i] * scale;
        }
        for (int i = 0; i < b.length; i++) {
            out[a.length + i] = b[i] * scale;
        }
        return out;
    }
}
