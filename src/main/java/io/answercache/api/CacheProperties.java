package io.answercache.api;

import io.answercache.cache.KeyStrategy;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * @param strategy    what the cache key is built from
 * @param delta       target share of wrong answers served from the cache
 * @param exploreRate share of would-be hits that are still checked against the model
 * @param seed        seed for exploration, for reproducible runs
 * @param maxEntries  entries kept per tenant; the oldest is dropped past this
 * @param maxLabels   threshold labels kept per tenant; the oldest is dropped past this
 */
@ConfigurationProperties("answercache")
public record CacheProperties(KeyStrategy strategy, double delta, double exploreRate, long seed,
                              int maxEntries, int maxLabels) {
    public CacheProperties {
        if (maxEntries == 0) {
            maxEntries = 50_000;
        }
        if (maxLabels == 0) {
            maxLabels = 100_000;
        }
        if (strategy == null) {
            strategy = KeyStrategy.BLEND;
        }
        if (delta == 0) {
            delta = 0.02;
        }
    }
}
