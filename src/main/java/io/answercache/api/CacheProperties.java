package io.answercache.api;

import io.answercache.cache.KeyStrategy;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * @param strategy    what the cache key is built from
 * @param delta       target share of wrong answers served from the cache
 * @param exploreRate share of would-be hits that are still checked against the model
 * @param seed        seed for exploration, for reproducible runs
 */
@ConfigurationProperties("answercache")
public record CacheProperties(KeyStrategy strategy, double delta, double exploreRate, long seed) {
    public CacheProperties {
        if (strategy == null) {
            strategy = KeyStrategy.BLEND;
        }
        if (delta == 0) {
            delta = 0.02;
        }
    }
}
