package io.answercache.web;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ApiKeyFilterTest {
    @Test
    void refusesToStartWithoutKeys() {
        assertThatThrownBy(() -> ApiKeyFilter.parse("")).hasMessageContaining("No API keys");
        assertThatThrownBy(() -> ApiKeyFilter.parse(null)).hasMessageContaining("No API keys");
    }

    @Test
    void refusesShortOrMalformedKeys() {
        assertThatThrownBy(() -> ApiKeyFilter.parse("acme:short")).hasMessageContaining("shorter");
        assertThatThrownBy(() -> ApiKeyFilter.parse("no-colon-here-at-all")).hasMessageContaining("tenant:key");
        assertThatThrownBy(() -> ApiKeyFilter.parse("bad tenant:0123456789abcdef")).hasMessageContaining("Tenant names");
    }

    @Test
    void parsesSeveralTenants() {
        assertThat(ApiKeyFilter.parse(" a:0123456789abcdef , b:fedcba9876543210 ")).hasSize(2);
    }
}
