package io.answercache.eval;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import io.answercache.cache.KeyEncoder;
import io.answercache.cache.KeyStrategy;
import io.answercache.embedding.Embedder;
import io.answercache.policy.FixedThresholdPolicy;
import io.answercache.policy.LearnedThresholdPolicy;
import io.answercache.policy.ThresholdPolicy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.function.LongFunction;

/**
 * Compares key strategies and threshold policies on a request stream.
 *
 * <pre>
 * java -jar answercache.jar --spring.profiles.active=eval --eval.requests=datasets/multiturn/requests.json
 * </pre>
 * Every fixed threshold from 0.50 to 0.99 is tried, so the fixed baseline is tuned with hindsight on
 * the test stream itself, which flatters it. Learned policies get no tuning.
 */
@Component
@Profile("eval")
public class EvalRunner implements ApplicationRunner {
    private static final Logger log = LoggerFactory.getLogger(EvalRunner.class);

    private final Embedder embedder;
    private final ObjectMapper json;

    public EvalRunner(Embedder embedder, ObjectMapper json) {
        this.embedder = embedder;
        this.json = json.copy().enable(SerializationFeature.INDENT_OUTPUT);
    }

    @Override
    public void run(ApplicationArguments args) throws IOException {
        Path in = Path.of(required(args, "eval.requests"));
        Path out = Path.of(optional(args, "eval.out", "eval-results.json"));
        int orders = Integer.parseInt(optional(args, "eval.orders", "3"));
        List<Double> deltas = new ArrayList<>();
        for (String d : optional(args, "eval.deltas", "0.01,0.02,0.05,0.10").split(",")) {
            deltas.add(Double.parseDouble(d.trim()));
        }
        double explore = Double.parseDouble(optional(args, "eval.explore", "0.05"));
        List<EvalRequest> requests = json.readValue(in.toFile(), new TypeReference<>() {
        });
        Map<String, Object> report = evaluate(requests, deltas, explore, orders);
        json.writeValue(out.toFile(), report);
        System.out.println(markdown(report));
        log.info("Wrote {}", out.toAbsolutePath());
    }

    @SuppressWarnings("unchecked")
    public Map<String, Object> evaluate(List<EvalRequest> requests, List<Double> deltas, double explore, int orders) {
        CachingEmbedder cached = new CachingEmbedder(embedder);
        List<String> texts = new ArrayList<>();
        for (EvalRequest r : requests) {
            texts.add(r.query());
            texts.add(KeyEncoder.contextText(r.context(), r.query()));
        }
        cached.warm(texts);

        List<Map<String, Object>> rows = new ArrayList<>();
        for (KeyStrategy strategy : KeyStrategy.values()) {
            KeyEncoder encoder = new KeyEncoder(cached, strategy);
            List<List<EvalRequest>> streams = new ArrayList<>();
            List<List<float[]>> keys = new ArrayList<>();
            for (int o = 0; o < orders; o++) {
                List<EvalRequest> stream = new ArrayList<>(requests);
                if (o > 0) {
                    Collections.shuffle(stream, new Random(o));
                }
                streams.add(stream);
                keys.add(stream.stream().map(r -> encoder.encode(r.context(), r.query())).toList());
            }
            for (int t = 50; t <= 99; t++) {
                double threshold = t / 100.0;
                rows.add(row(strategy, "fixed", threshold, streams, keys, seed -> new FixedThresholdPolicy(threshold)));
            }
            for (double delta : deltas) {
                rows.add(row(strategy, "learned", delta, streams, keys,
                        seed -> new LearnedThresholdPolicy(delta, explore, seed)));
            }
            log.info("{} done", strategy);
        }
        Map<String, Object> report = new LinkedHashMap<>();
        report.put("requests", requests.size());
        report.put("intents", requests.stream().map(EvalRequest::intent).distinct().count());
        report.put("orders", orders);
        report.put("explore", explore);
        report.put("deltas", deltas);
        report.put("rows", rows);
        return report;
    }

    private static Map<String, Object> row(KeyStrategy strategy, String policy, double param,
                                           List<List<EvalRequest>> streams, List<List<float[]>> keys,
                                           LongFunction<ThresholdPolicy> factory) {
        double hit = 0, err = 0, calls = 0;
        Map<String, double[]> kinds = new LinkedHashMap<>();
        for (int o = 0; o < streams.size(); o++) {
            Simulator.Result r = Simulator.run(streams.get(o), keys.get(o), factory.apply(o + 1L));
            hit += r.hitRate();
            err += r.errorRate();
            calls += r.modelCalls();
            r.byKind().forEach((kind, c) -> {
                double[] acc = kinds.computeIfAbsent(kind, x -> new double[2]);
                acc[0] += (double) c[1] / c[0];
                acc[1] += (double) c[2] / c[0];
            });
        }
        int n = streams.size();
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("strategy", strategy.name().toLowerCase(Locale.ROOT));
        row.put("policy", policy);
        row.put(policy.equals("fixed") ? "threshold" : "delta", param);
        row.put("hitRate", round(hit / n));
        row.put("errorRate", round(err / n));
        row.put("modelCalls", round(calls / n));
        Map<String, Object> byKind = new LinkedHashMap<>();
        kinds.forEach((k, v) -> byKind.put(k, Map.of("hitRate", round(v[0] / n), "errorRate", round(v[1] / n))));
        row.put("byKind", byKind);
        return row;
    }

    /** For each strategy and target: the best hindsight-tuned fixed threshold against the learned policy. */
    @SuppressWarnings("unchecked")
    static String markdown(Map<String, Object> report) {
        List<Map<String, Object>> rows = (List<Map<String, Object>>) report.get("rows");
        List<Double> deltas = (List<Double>) report.get("deltas");
        StringBuilder sb = new StringBuilder();
        sb.append("| Key | Target error | Best fixed threshold | Fixed: hit / error | Learned: hit / error |\n");
        sb.append("|---|---|---|---|---|\n");
        for (KeyStrategy s : KeyStrategy.values()) {
            String name = s.name().toLowerCase(Locale.ROOT);
            for (double delta : deltas) {
                Map<String, Object> bestFixed = null;
                for (Map<String, Object> r : rows) {
                    if (r.get("strategy").equals(name) && r.get("policy").equals("fixed")
                            && (double) r.get("errorRate") <= delta
                            && (bestFixed == null || (double) r.get("hitRate") > (double) bestFixed.get("hitRate"))) {
                        bestFixed = r;
                    }
                }
                Map<String, Object> learned = rows.stream()
                        .filter(r -> r.get("strategy").equals(name) && r.get("policy").equals("learned")
                                && (double) r.get("delta") == delta)
                        .findFirst().orElseThrow();
                sb.append(String.format(Locale.ROOT, "| %s | %.0f%% | %s | %s | %s |%n", name, delta * 100,
                        bestFixed == null ? "none qualifies" : String.format(Locale.ROOT, "%.2f", (double) bestFixed.get("threshold")),
                        bestFixed == null ? "-" : pct(bestFixed), pct(learned)));
            }
        }
        return sb.toString();
    }

    private static String pct(Map<String, Object> r) {
        return String.format(Locale.ROOT, "%.1f%% / %.2f%%", (double) r.get("hitRate") * 100,
                (double) r.get("errorRate") * 100);
    }

    private static double round(double v) {
        return Math.round(v * 10000) / 10000.0;
    }

    private static String required(ApplicationArguments args, String name) {
        List<String> v = args.getOptionValues(name);
        if (v == null || v.isEmpty()) {
            throw new IllegalArgumentException("Missing --" + name);
        }
        return v.get(0);
    }

    private static String optional(ApplicationArguments args, String name, String fallback) {
        List<String> v = args.getOptionValues(name);
        return v == null || v.isEmpty() ? fallback : v.get(0);
    }
}
