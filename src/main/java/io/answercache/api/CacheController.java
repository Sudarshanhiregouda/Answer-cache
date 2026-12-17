package io.answercache.api;

import io.answercache.cache.Entry;
import io.answercache.cache.KeyEncoder;
import io.answercache.cache.SemanticCache;
import io.answercache.cache.Vectors;
import io.answercache.policy.LearnedThresholdPolicy;
import io.answercache.web.ApiKeyFilter;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.NoSuchElementException;

/**
 * The two calls a chat backend makes around its model call:
 * lookup before it, and record after it when the cache did not serve. Each API key has its own cache.
 */
@RestController
@RequestMapping("/api/cache")
public class CacheController {
    private final KeyEncoder encoder;
    private final CacheRegistry caches;

    public CacheController(KeyEncoder encoder, CacheRegistry caches) {
        this.encoder = encoder;
        this.caches = caches;
    }

    /** {@code context} is the earlier user turns of the conversation, oldest first. */
    public record LookupRequest(@Size(max = 50) List<@Size(max = 8000) String> context,
                                @NotBlank @Size(max = 8000) String query) {
    }

    /**
     * {@code nearestEntryId} is the one lookup returned. The similarity is computed here from the
     * stored keys, never taken from the caller, so a client cannot skew the learned threshold.
     */
    public record RecordRequest(@Size(max = 50) List<@Size(max = 8000) String> context,
                                @NotBlank @Size(max = 8000) String query,
                                @NotBlank @Size(max = 100_000) String answer,
                                Long nearestEntryId) {
    }

    @PostMapping("/lookup")
    public Map<String, Object> lookup(@RequestAttribute(ApiKeyFilter.TENANT) String tenant,
                                      @Valid @RequestBody LookupRequest req) {
        SemanticCache.Lookup l = caches.forTenant(tenant).lookup(encoder.encode(req.context(), req.query()));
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
    public Map<String, Object> record(@RequestAttribute(ApiKeyFilter.TENANT) String tenant,
                                      @Valid @RequestBody RecordRequest req) {
        SemanticCache cache = caches.forTenant(tenant);
        Entry nearest = null;
        if (req.nearestEntryId() != null) {
            nearest = cache.find(req.nearestEntryId());
            if (nearest == null) {
                throw new NoSuchElementException("Unknown entry " + req.nearestEntryId());
            }
        }
        float[] key = encoder.encode(req.context(), req.query());
        double similarity = nearest == null ? 0 : Vectors.dot(key, nearest.key());
        SemanticCache.Recorded r = cache.record(key, req.answer(), nearest, similarity);
        return Map.of("entryId", r.entry().id(), "matchedNearest", r.matchedNearest(), "inserted", r.inserted());
    }

    @GetMapping("/stats")
    public Map<String, Object> stats(@RequestAttribute(ApiKeyFilter.TENANT) String tenant) {
        SemanticCache cache = caches.forTenant(tenant);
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
}
