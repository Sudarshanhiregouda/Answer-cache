package io.answercache.eval;

import java.util.List;

/** One request in a test stream. Two requests deserve the same answer exactly when their intents match. */
public record EvalRequest(String id, List<String> context, String query, String intent, String kind) {
}
