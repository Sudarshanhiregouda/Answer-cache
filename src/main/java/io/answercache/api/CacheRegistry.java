package io.answercache.api;

import io.answercache.cache.SemanticCache;
import io.answercache.policy.LearnedThresholdPolicy;
import org.springframework.stereotype.Component;

import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

/**
 * One cache per tenant, made on first use. A tenant only ever sees answers it recorded itself, so one
 * customer's cached answers can never be served to another.
 */
@Component
public class CacheRegistry {
    private final CacheProperties props;
    private final ConcurrentMap<String, SemanticCache> caches = new ConcurrentHashMap<>();

    public CacheRegistry(CacheProperties props) {
        this.props = props;
    }

    public SemanticCache forTenant(String tenant) {
        return caches.computeIfAbsent(tenant, t -> new SemanticCache(
                new LearnedThresholdPolicy(props.delta(), props.exploreRate(), props.seed(), props.maxLabels()),
                props.maxEntries()));
    }
}
