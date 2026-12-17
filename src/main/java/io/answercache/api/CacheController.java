package io.answercache.api;

import io.answercache.cache.Entry;
import io.answercache.cache.KeyEncoder;
import io.answercache.cache.SemanticCache;
import io.answercache.policy.LearnedThresholdPolicy;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * The two calls a chat backend makes around its model call:
 * lookup before it, and record after it when the cache did not serve.
 */
@RestController
@RequestMapping("/api/cache")
public class CacheController {
    private final KeyEncoder encoder;
    private final SemanticCache cache;

    public CacheController(KeyEncoder encoder, SemanticCache cache) {
        this.encoder = encoder;
        this.cache = cache;
    }

    /** {@code context} is the earlier user turns of the conversation, oldest first. */
    public record LookupRequest(@Size(max = 50) List<@Size(max = 8000) String> context,
                                @NotBlank @Size(max = 8000) String query) {
    }

    public record RecordRequest(@Size(max = 50) List<@Size(max = 8000) String> context,
                                @NotBlank @Size(max = 8000) String query,
                                @NotBlank @Size(max = 100_000) String answer,
                                Long nearestEntryId,
                                Double similarity) {
    }

    @PostMapping("/lookup")
    public Map<String, Object> lookup(@Valid @RequestBody LookupRequest req) {
        SemanticCache.Lookup l = cache.lookup(encoder.encode(req.context(), req.query()));
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("hit", l.hit());
        out.put("decision", l.decision().name().toLowerCase(Locale.ROOT));
        if (l.nearest() != null) {
            out.put("nearestEntryId", l.nearest().id());
            out.put("similarity", l.similarity());
        }
        if (l.hit()) {
            out.put("answer", l.nearest().answer());
        }
        return out;
    }

    @PostMapping("/record")
    public Map<String, Object> record(@Valid @RequestBody RecordRequest req) {
        Entry nearest = null;
        if (req.nearestEntryId() != null) {
            nearest = cache.find(req.nearestEntryId());
            if (nearest == null) {
                throw new IllegalArgumentException("Unknown entry " + req.nearestEntryId());
            }
            if (req.similarity() == null) {
                throw new IllegalArgumentException("similarity is required with nearestEntryId");
            }
        }
        float[] key = encoder.encode(req.context(), req.query());
        double similarity = req.similarity() == null ? 0 : req.similarity();
        SemanticCache.Recorded r = cache.record(key, req.answer(), nearest, similarity);
        return Map.of("entryId", r.entry().id(), "matchedNearest", r.matchedNearest(), "inserted", r.inserted());
    }

    @GetMapping("/stats")
    public Map<String, Object> stats() {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("strategy", encoder.strategy().name().toLowerCase(Locale.ROOT));
        out.put("policy", cache.policy().describe());
        out.put("entries", cache.size());
        out.put("lookups", cache.lookups());
        out.put("served", cache.served());
        out.put("explored", cache.explored());
        if (cache.policy() instanceof LearnedThresholdPolicy p) {
            out.put("globalThreshold", p.globalThreshold());
            out.put("labels", p.labelCount());
        }
        return out;
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<Map<String, String>> badRequest(IllegalArgumentException e) {
        return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
    }
}
