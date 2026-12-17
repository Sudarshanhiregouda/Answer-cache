package io.answercache.api;

import io.answercache.cache.KeyEncoder;
import io.answercache.embedding.Embedder;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class CacheConfig {
    @Bean
    KeyEncoder keyEncoder(Embedder embedder, CacheProperties props) {
        return new KeyEncoder(embedder, props.strategy());
    }
}
