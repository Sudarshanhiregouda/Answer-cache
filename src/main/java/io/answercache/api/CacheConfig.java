package io.answercache.api;

import io.answercache.cache.KeyEncoder;
import io.answercache.cache.SemanticCache;
import io.answercache.embedding.Embedder;
import io.answercache.policy.LearnedThresholdPolicy;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class CacheConfig {
    @Bean
    KeyEncoder keyEncoder(Embedder embedder, CacheProperties props) {
        return new KeyEncoder(embedder, props.strategy());
    }

    @Bean
    SemanticCache semanticCache(CacheProperties props) {
        return new SemanticCache(new LearnedThresholdPolicy(props.delta(), props.exploreRate(), props.seed()));
    }
}
